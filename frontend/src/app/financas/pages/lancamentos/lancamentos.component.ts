import { HttpErrorResponse } from "@angular/common/http";
import { Component, DestroyRef, ElementRef, OnInit, QueryList, ViewChild, ViewChildren, inject } from "@angular/core";
import { takeUntilDestroyed } from "@angular/core/rxjs-interop";
import {
  AbstractControl,
  FormControl,
  FormGroup,
  ReactiveFormsModule,
  ValidationErrors,
  Validators,
} from "@angular/forms";
import { RouterLink } from "@angular/router";
import { Observable, forkJoin } from "rxjs";

import { CampoDataComponent } from "../../components/campo-data/campo-data.component";
import { CampoDinheiroComponent } from "../../components/campo-dinheiro/campo-dinheiro.component";
import { FinancasNavComponent } from "../../components/financas-nav/financas-nav.component";
import { dataApiValida, dataHojeApi, formatarDataApi } from "../../dominio/data";
import { formatarCentavos, normalizarMoeda } from "../../dominio/dinheiro";
import { chaveIdempotencia } from "../../dominio/idempotencia";
import { traduzirErroApi } from "../../dominio/problema-api";
import {
  LinhaLancamento,
  TransferenciaConsolidada,
  agruparLancamentos,
} from "../../dominio/transferencias";
import { CategoriaFinanceira } from "../../models/categoria-financeira";
import { ContaFinanceira } from "../../models/conta-financeira";
import {
  LancamentoFinanceiro,
  LancamentoFinanceiroAtualizacao,
  LancamentoFinanceiroCriacao,
  TIPOS_LANCAMENTO,
  TIPOS_LANCAMENTO_FINANCEIRO,
  TipoLancamentoFinanceiro,
} from "../../models/lancamento-financeiro";
import { TransferenciaCriacao, TransferenciaAtualizacao } from "../../models/transferencia";
import { CategoriaFinanceiraService } from "../../services/categoria-financeira.service";
import { ContaFinanceiraService } from "../../services/conta-financeira.service";
import { LancamentoFinanceiroService } from "../../services/lancamento-financeiro.service";
import { TransferenciaService } from "../../services/transferencia.service";

/** Limites do contrato (RC-05/§8.2); a autoridade continua no servidor. */
const MAX_DESCRICAO = 200;
const MAX_OBSERVACAO = 2000;

/** Teto de negócio por lançamento: R$ 100 bi em centavos (D89, `LimiteValorLancamento`). */
const TETO_CENTAVOS = 10_000_000_000_000;

/**
 * Mesma regra da borda: ao menos uma letra/número e nenhum controle/invisível/`<`/`>` (NFC fica para o servidor).
 *
 * A autoridade é o servidor; aqui é UX para o usuário não perder a viagem. Acentos e espaços continuam válidos.
 */
const DESCRICAO_VALIDA = /^(?=.*[\p{L}\p{N}])[^\p{Cc}\p{Cf}\p{Cs}\p{Co}<>]*$/u;

/** Observação: aceita `\n`/`\t`/`\r`, mas nenhum outro controle/invisível e nenhum `<`/`>` (RC-05/D93). */
const OBSERVACAO_VALIDA = /^[^\x00-\x08\x0B\x0C\x0E-\x1F\x7F-\x9F\p{Cf}\p{Cs}\p{Co}<>]*$/u;

/** Garante centavos inteiros, positivos e dentro do teto do lançamento (RC-05/D89). */
function centavosDoLancamento(controle: AbstractControl): ValidationErrors | null {
  const valor: unknown = controle.value;
  if (valor === null || valor === undefined) return null;
  if (typeof valor !== "number" || !Number.isInteger(valor) || !Number.isSafeInteger(valor)) {
    return { centavos: true };
  }
  if (valor <= 0) return { positivo: true };
  if (valor > TETO_CENTAVOS) return { teto: true };
  return null;
}

/** Garante `AAAA-MM-DD` existente mesmo quando o valor entra por código (`writeValue` da F0-T08). */
function dataCalendario(controle: AbstractControl): ValidationErrors | null {
  const valor: unknown = controle.value;
  if (valor === null || valor === undefined || valor === "") return null;
  return typeof valor === "string" && dataApiValida(valor) ? null : { dataCalendario: true };
}

interface FormularioLancamento {
  tipo: FormControl<TipoLancamentoFinanceiro>;
  descricao: FormControl<string>;
  valorCentavos: FormControl<number | null>;
  data: FormControl<string | null>;
  pago: FormControl<boolean>;
  pagoEm: FormControl<string | null>;
  contaId: FormControl<number | null>;
  contaDestinoId: FormControl<number | null>;
  categoriaId: FormControl<number | null>;
  observacao: FormControl<string>;
}

/**
 * Lançamentos financeiros no web (`/financas/lancamentos`, F1-T03-web; transferências na F1-T04-web).
 *
 * Lista receitas/despesas e transferências do espaço na ordem do servidor (`data desc`, `id desc`) e cria/edita com
 * o contrato da spec §8: `Idempotency-Key` por envio (RN-100), `versao` no `PUT` (RN-103) e `pagoEm` como status
 * (nulo = pendente). A transferência é uma **unidade** de duas pernas: a tela envia origem/destino e edita/exclui
 * pelo `grupoId`, exibindo as duas pernas como uma única linha (RF-03/D124). O espaço vem da sessão no servidor —
 * nenhum id de espaço/usuário é enviado. Dinheiro é inteiro de centavos + moeda: a tela só coleta e formata; o
 * sinal vem do tipo (RN-012), a transferência não recebe sinal e nenhum saldo/total é calculado aqui (F1-T05).
 */
@Component({
  selector: "app-lancamentos-financeiros",
  standalone: true,
  imports: [ReactiveFormsModule, CampoDinheiroComponent, CampoDataComponent, FinancasNavComponent, RouterLink],
  templateUrl: "./lancamentos.component.html",
  styleUrl: "./lancamentos.component.css",
})
export class LancamentosFinanceirosComponent implements OnInit {
  readonly rotulosTipo: Record<TipoLancamentoFinanceiro, string> = {
    DESPESA: "Despesa",
    RECEITA: "Receita",
    TRANSFERENCIA: "Transferência",
  };

  lancamentos: LancamentoFinanceiro[] = [];
  contas: ContaFinanceira[] = [];
  categorias: CategoriaFinanceira[] = [];
  carregando = true;
  salvando = false;
  ocupado = false;
  erro: string | null = null;
  erroDeCarga = false;
  feedback: string | null = null;
  errosServidor: Record<string, string> = {};
  lancamentoEditando: LancamentoFinanceiro | null = null;
  transferenciaEditando: TransferenciaConsolidada | null = null;
  confirmandoExclusao: number | null = null;
  confirmandoExclusaoTransferencia: string | null = null;

  @ViewChild("campoTipo") private campoTipo?: ElementRef<HTMLSelectElement>;
  @ViewChild("campoDescricao") private campoDescricao?: ElementRef<HTMLInputElement>;
  @ViewChild(CampoDinheiroComponent) private campoDinheiro?: CampoDinheiroComponent;
  @ViewChild("campoData") private campoData?: CampoDataComponent;
  @ViewChild("campoPagoEm") private campoPagoEm?: CampoDataComponent;
  @ViewChild("campoConta") private campoConta?: ElementRef<HTMLSelectElement>;
  @ViewChild("campoContaDestino") private campoContaDestino?: ElementRef<HTMLSelectElement>;
  @ViewChild("campoCategoria") private campoCategoria?: ElementRef<HTMLSelectElement>;
  @ViewChild("campoObservacao") private campoObservacao?: ElementRef<HTMLTextAreaElement>;
  @ViewChild("tituloFormulario") private tituloFormulario?: ElementRef<HTMLElement>;
  @ViewChild("tituloLista") private tituloLista?: ElementRef<HTMLElement>;

  /**
   * Aviso de erro focável (`tabindex="-1"`): quando o servidor não marca um campo que a tela conhece (429, 5xx,
   * rede), o foco vai para ele depois de entrar no DOM, para o leitor de tela anunciar a mensagem (CA-web-9).
   */
  @ViewChild("flashErro")
  private set flashErro(ref: ElementRef<HTMLElement> | undefined) {
    this.avisoErro = ref;
    if (!ref || !this.focoPendenteNoAviso) return;
    this.focoPendenteNoAviso = false;
    ref.nativeElement.focus();
  }

  /** Referência do aviso já montado (o `ViewChild` acima só recebe mudanças quando o bloco `@if` entra/sai). */
  private avisoErro?: ElementRef<HTMLElement>;

  /** Pedido de foco pendente no aviso de erro, consumido pelo setter do `ViewChild`. */
  private focoPendenteNoAviso = false;

  /**
   * Foco no "Confirmar" da exclusão de lançamento assim que ele entra no DOM: o botão "Excluir" sai do lugar e o
   * foco cairia no `body`. O setter do `ViewChild` roda na atualização da view, depois de o botão existir (WCAG
   * 2.4.3).
   */
  @ViewChild("confirmarExclusao")
  private set confirmarExclusao(ref: ElementRef<HTMLButtonElement> | undefined) {
    if (!ref || !this.focoPendenteNaConfirmacao) return;
    this.focoPendenteNaConfirmacao = false;
    ref.nativeElement.focus();
  }

  /** Mesmo foco no "Confirmar", na linha da transferência (F1-T04). */
  @ViewChild("confirmarExclusaoTransferencia")
  private set confirmarExclusaoTransferencia(ref: ElementRef<HTMLButtonElement> | undefined) {
    if (!ref || !this.focoPendenteNaConfirmacaoTransferencia) return;
    this.focoPendenteNaConfirmacaoTransferencia = false;
    ref.nativeElement.focus();
  }

  /**
   * Devolve o foco ao "Excluir" do mesmo lançamento quando a confirmação é cancelada (o botão focado é destruído).
   * Assim como o foco no "Confirmar", roda no setter da query, depois de o novo botão entrar no DOM.
   */
  @ViewChildren("excluirLancamento")
  private set botoesExcluir(refs: QueryList<ElementRef<HTMLButtonElement>>) {
    const lancamentoId = this.focoPendenteNoExcluir;
    if (lancamentoId === null) return;
    const alvo = refs.find((ref) => ref.nativeElement.id === `lancamento-excluir-${lancamentoId}`);
    if (!alvo) return;
    this.focoPendenteNoExcluir = null;
    alvo.nativeElement.focus();
  }

  /** Mesmo retorno de foco ao "Excluir" da transferência (F1-T04). */
  @ViewChildren("excluirTransferencia")
  private set botoesExcluirTransferencia(refs: QueryList<ElementRef<HTMLButtonElement>>) {
    const grupoId = this.focoPendenteNoExcluirTransferencia;
    if (grupoId === null) return;
    const alvo = refs.find((ref) => ref.nativeElement.id === `transferencia-excluir-${grupoId}`);
    if (!alvo) return;
    this.focoPendenteNoExcluirTransferencia = null;
    alvo.nativeElement.focus();
  }

  readonly form = new FormGroup<FormularioLancamento>({
    tipo: new FormControl<TipoLancamentoFinanceiro>("DESPESA", {
      nonNullable: true,
      validators: [Validators.required],
    }),
    descricao: new FormControl("", {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(MAX_DESCRICAO), Validators.pattern(DESCRICAO_VALIDA)],
    }),
    valorCentavos: new FormControl<number | null>(null, {
      validators: [Validators.required, centavosDoLancamento],
    }),
    data: new FormControl<string | null>(dataHojeApi(), {
      validators: [Validators.required, dataCalendario],
    }),
    pago: new FormControl(false, { nonNullable: true }),
    pagoEm: new FormControl<string | null>(null),
    contaId: new FormControl<number | null>(null, { validators: [Validators.required] }),
    // Obrigatória apenas no modo transferência; os validadores são trocados em `aplicarTipo` (D133).
    contaDestinoId: new FormControl<number | null>(null),
    categoriaId: new FormControl<number | null>(null, { validators: [Validators.required] }),
    observacao: new FormControl("", {
      nonNullable: true,
      validators: [Validators.maxLength(MAX_OBSERVACAO), Validators.pattern(OBSERVACAO_VALIDA)],
    }),
  });

  /** Chave pendente do envio: reusa em retentativa do mesmo payload e renova quando os dados mudam (D29/D111). */
  private chavePendente: { chave: string; impressao: string } | null = null;

  /** Pedido de foco pendente no "Confirmar" da exclusão, consumido pelo setter do `ViewChild`. */
  private focoPendenteNaConfirmacao = false;

  /** Lançamento cujo "Excluir" deve receber o foco ao sair da confirmação, consumido pelo `ViewChildren`. */
  private focoPendenteNoExcluir: number | null = null;

  /** Mesmos pedidos de foco para a linha da transferência (F1-T04). */
  private focoPendenteNaConfirmacaoTransferencia = false;
  private focoPendenteNoExcluirTransferencia: string | null = null;

  /**
   * Foco no título do formulário depois da recarga que segue um salvamento: o botão de envio fica desabilitado
   * durante a operação e o foco cairia no `body` (WCAG 2.4.3). O título continua montado durante a recarga; aplicar o
   * foco no `next` da carga funciona mesmo quando a resposta demora (antes o formulário era desmontado e o foco era
   * um no-op).
   */
  private focoPendenteNoFormulario = false;

  /** Descarta resposta de uma carga antiga quando outra já foi disparada (ex.: salvar e clicar em Atualizar). */
  private geracaoCarga = 0;

  private readonly destroyRef = inject(DestroyRef);

  constructor(
    private lancamentoService: LancamentoFinanceiroService,
    private transferenciaService: TransferenciaService,
    private contaService: ContaFinanceiraService,
    private categoriaService: CategoriaFinanceiraService,
  ) {
    // Erro do servidor/exibição some assim que o usuário mexe no formulário.
    this.form.valueChanges.pipe(takeUntilDestroyed()).subscribe(() => {
      this.errosServidor = {};
      this.erro = null;
    });

    // A categoria pertence a uma natureza e a transferência não tem categoria: trocar o tipo ajusta validadores e
    // limpa a seleção que deixou de ser compatível (RN-071/D133).
    this.form.controls.tipo.valueChanges.pipe(takeUntilDestroyed()).subscribe((tipo) => {
      this.aplicarTipo(tipo);
      const categoriaId = this.form.controls.categoriaId.value;
      if (categoriaId === null) return;
      const categoria = this.categorias.find((item) => item.id === categoriaId);
      if (tipo === "TRANSFERENCIA" || !categoria || categoria.natureza !== tipo) {
        this.form.controls.categoriaId.setValue(null, { emitEvent: false });
      }
    });

    // A conta de origem é metade da regra "origem ≠ destino": revalidar o destino quando ela muda (RN-022).
    this.form.controls.contaId.valueChanges.pipe(takeUntilDestroyed()).subscribe(() => {
      const destino = this.form.controls.contaDestinoId;
      if (destino.validator) destino.updateValueAndValidity({ emitEvent: false });
    });

    // "Pago" é um estado derivado de `pagoEm`: desmarcado não há data e o lançamento fica pendente (D75/D109).
    this.form.controls.pago.valueChanges.pipe(takeUntilDestroyed()).subscribe((pago) => {
      this.aplicarStatusPago(pago);
    });

    this.aplicarTipo(this.form.controls.tipo.value);
  }

  ngOnInit(): void {
    this.carregar();
  }

  /** Linhas da lista: transferências consolidadas em uma linha e lançamentos simples um por linha (RF-03). */
  get linhas(): LinhaLancamento[] {
    return agruparLancamentos(this.lancamentos);
  }

  /** Tipos oferecidos: a transferência em edição é a única opção; lançamento comum não vira transferência (D136). */
  get tiposDisponiveis(): readonly TipoLancamentoFinanceiro[] {
    if (this.transferenciaEditando) return ["TRANSFERENCIA"];
    return this.lancamentoEditando ? TIPOS_LANCAMENTO : TIPOS_LANCAMENTO_FINANCEIRO;
  }

  /** O formulário está no modo transferência (F1-T04). */
  get ehTransferencia(): boolean {
    return this.form.controls.tipo.value === "TRANSFERENCIA";
  }

  /** Linhas na ordem do servidor (`data desc`, `id desc`); transferência conta como uma linha (D134). */
  get resumoLancamentos(): string {
    const linhas = this.linhas;
    const total = linhas.length;
    const pagos = linhas.filter((linha) => this.estaPago(linha)).length;
    const pendentes = total - pagos;
    return `${total} ${total === 1 ? "lançamento" : "lançamentos"} · ${pagos} ${
      pagos === 1 ? "pago" : "pagos"
    } · ${pendentes} ${pendentes === 1 ? "pendente" : "pendentes"}`;
  }

  /** Operação em voo (salvamento ou ação da lista): todas as escritas e o envio ficam bloqueados (D38). */
  get bloqueado(): boolean {
    return this.salvando || this.ocupado;
  }

  /**
   * Ações da lista e envio que dependem de estado do servidor (listas e `versao`) ficam bloqueados também durante a
   * recarga: `ocupado` cai antes de `carregar()` terminar e editar com a `versao` velha geraria 409 espúrio (D42).
   */
  get acoesBloqueadas(): boolean {
    return this.bloqueado || this.carregando;
  }

  /**
   * Moeda exibida no campo de valor: a da conta de origem (na transferência) ou da conta selecionada, a do registro
   * em edição, a da primeira conta ou `BRL` (fallback explícito da D44 enquanto `espacos.moeda_padrao` só aceita
   * `BRL` — F4-T03).
   */
  get moeda(): string {
    const base = this.ehTransferencia
      ? this.contaSelecionada()?.moeda ?? this.transferenciaEditando?.moeda
      : this.contaSelecionada()?.moeda ?? this.lancamentoEditando?.moeda;
    return normalizarMoeda(base ?? this.contas[0]?.moeda ?? "BRL");
  }

  get contasAtivas(): ContaFinanceira[] {
    return this.contas.filter((conta) => !conta.arquivada);
  }

  /**
   * Contas oferecidas no formulário: só as ativas, mais as arquivadas que o registro em edição já usa (RF-09 —
   * trocar para uma arquivada é 409; manter a já usada continua permitido e o histórico editável). Na transferência,
   * as duas pontas já usadas continuam selecionáveis (D77/D137).
   */
  get contasDisponiveis(): ContaFinanceira[] {
    const atuais = new Set<number>();
    if (this.lancamentoEditando) atuais.add(this.lancamentoEditando.contaId);
    if (this.transferenciaEditando) {
      const { contaOrigemId, contaDestinoId } = this.transferenciaEditando;
      if (contaOrigemId !== null) atuais.add(contaOrigemId);
      if (contaDestinoId !== null) atuais.add(contaDestinoId);
    }
    return this.contas.filter((conta) => !conta.arquivada || atuais.has(conta.id));
  }

  /** Destino disponível: a origem não é oferecida de novo (RN-022); a arquivada já usada na edição permanece. */
  get contasDestinoDisponiveis(): ContaFinanceira[] {
    const origem = this.form.controls.contaId.value;
    return this.contasDisponiveis.filter((conta) => conta.id !== origem);
  }

  /**
   * Categorias oferecidas: as da natureza do tipo, ativas, mais a arquivada já usada pelo lançamento em edição
   * (RF-09/RN-070/RN-071). Raízes e filhas são aceitas; a pai só aparece como caminho no rótulo. A transferência não
   * tem categoria (RN-022), então a lista fica vazia nesse modo.
   */
  get categoriasDisponiveis(): CategoriaFinanceira[] {
    if (this.ehTransferencia) return [];
    const tipo = this.form.controls.tipo.value;
    const atual = this.lancamentoEditando?.categoriaId ?? null;
    return this.categorias.filter(
      (categoria) => categoria.natureza === tipo && (!categoria.arquivada || categoria.id === atual),
    );
  }

  /** Prévia do valor: assinada pelo tipo, neutra na transferência; só formatação do inteiro de centavos. */
  get valorPreview(): string | null {
    const valor = this.form.controls.valorCentavos.value;
    if (valor === null || !Number.isSafeInteger(valor) || valor <= 0) return null;
    try {
      const formatado = formatarCentavos(valor, this.moeda);
      return this.ehTransferencia ? formatado : `${this.form.controls.tipo.value === "RECEITA" ? "+" : "-"} ${formatado}`;
    } catch {
      return null;
    }
  }

  /** Aviso de que a transferência só é aceita entre contas da mesma moeda (RN-005); o servidor é a autoridade. */
  get avisoMoedasDiferentes(): string | null {
    if (!this.ehTransferencia) return null;
    const origem = this.contaSelecionada();
    const destinoId = this.form.controls.contaDestinoId.value;
    if (!origem || destinoId === null) return null;
    const destino = this.contas.find((conta) => conta.id === destinoId);
    if (!destino || origem.moeda === destino.moeda) return null;
    return "As contas escolhidas usam moedas diferentes. A transferência precisa ser entre contas da mesma moeda.";
  }

  /**
   * Aviso de RN-014: lançamento anterior à `dataSaldoInicial` da conta é aceito e não entra no saldo (F1-T05).
   * A comparação é lexicográfica em `AAAA-MM-DD` — datas civis válidas, sem `Date`/fuso — e **não bloqueia** o envio.
   * Não se aplica à transferência, que não tem categoria e move o saldo das duas contas (F1-T05).
   */
  get avisoSaldoInicial(): string | null {
    if (this.ehTransferencia) return null;
    const conta = this.contaSelecionada();
    const data = this.form.controls.data.value;
    if (!conta || !data || !dataApiValida(data)) return null;
    if (data >= conta.dataSaldoInicial) return null;
    const formatada = formatarDataApi(conta.dataSaldoInicial) ?? conta.dataSaldoInicial;
    return `Esta data é anterior ao saldo inicial da conta (${formatada}). O lançamento é aceito, mas não entra no saldo.`;
  }

  get erroTipo(): string | null {
    return this.erroDoServidor("tipo");
  }

  get erroDescricao(): string | null {
    const servidor = this.erroDoServidor("descricao");
    if (servidor) return servidor;

    const controle = this.form.controls.descricao;
    if (!controle.touched) return null;
    if (controle.hasError("required")) return "Informe a descrição.";
    if (controle.hasError("maxlength")) return `A descrição deve ter até ${MAX_DESCRICAO} caracteres.`;
    if (controle.hasError("pattern")) {
      return "Use ao menos uma letra ou número e não use caracteres invisíveis, de controle, '<' ou '>'.";
    }
    return null;
  }

  get erroValor(): string | null {
    const servidor = this.erroDoServidor("valorCentavos");
    if (servidor) return servidor;

    const controle = this.form.controls.valorCentavos;
    if (!controle.touched) return null;
    if (controle.hasError("required")) return "Informe o valor.";
    if (controle.hasError("centavos")) return "Informe o valor em centavos inteiros.";
    if (controle.hasError("positivo")) return "O valor deve ser maior que zero.";
    if (controle.hasError("teto")) return "O valor deve ser de no máximo R$ 100.000.000.000,00.";
    return null;
  }

  get valorInvalido(): boolean {
    const controle = this.form.controls.valorCentavos;
    return (controle.invalid && controle.touched) || !!this.erroDoServidor("valorCentavos");
  }

  get erroData(): string | null {
    const servidor = this.erroDoServidor("data");
    if (servidor) return servidor;

    const controle = this.form.controls.data;
    if (!controle.touched || !controle.invalid) return null;
    if (controle.hasError("required")) return "Informe a data do lançamento.";
    return "Data inválida.";
  }

  get dataInvalida(): boolean {
    const controle = this.form.controls.data;
    return (controle.invalid && controle.touched) || !!this.erroDoServidor("data");
  }

  get erroPagoEm(): string | null {
    if (!this.form.controls.pago.value) return null;

    const servidor = this.erroDoServidor("pagoEm");
    if (servidor) return servidor;

    const controle = this.form.controls.pagoEm;
    if (!controle.touched || !controle.invalid) return null;
    if (controle.hasError("required")) return "Informe a data do pagamento.";
    return "Data inválida.";
  }

  get pagoEmInvalida(): boolean {
    if (!this.form.controls.pago.value) return false;
    const controle = this.form.controls.pagoEm;
    return (controle.invalid && controle.touched) || !!this.erroDoServidor("pagoEm");
  }

  get erroConta(): string | null {
    const servidor =
      this.erroDoServidor("contaId") ?? (this.ehTransferencia ? this.erroDoServidor("contaOrigemId") : null);
    if (servidor) return servidor;

    const controle = this.form.controls.contaId;
    if (!controle.touched || !controle.hasError("required")) return null;
    return this.ehTransferencia ? "Escolha a conta de origem." : "Escolha a conta.";
  }

  get erroContaDestino(): string | null {
    if (!this.ehTransferencia) return null;

    const servidor = this.erroDoServidor("contaDestinoId");
    if (servidor) return servidor;

    const controle = this.form.controls.contaDestinoId;
    if (!controle.touched || !controle.invalid) return null;
    if (controle.hasError("required")) return "Escolha a conta de destino.";
    if (controle.hasError("mesmaConta")) return "Escolha contas diferentes.";
    return null;
  }

  get contaDestinoInvalida(): boolean {
    if (!this.ehTransferencia) return false;
    const controle = this.form.controls.contaDestinoId;
    return (controle.invalid && controle.touched) || !!this.erroDoServidor("contaDestinoId");
  }

  get erroCategoria(): string | null {
    if (this.ehTransferencia) return null;

    const servidor = this.erroDoServidor("categoriaId");
    if (servidor) return servidor;

    const controle = this.form.controls.categoriaId;
    return controle.touched && controle.hasError("required") ? "Escolha a categoria." : null;
  }

  get erroObservacao(): string | null {
    if (this.ehTransferencia) return null;

    const servidor = this.erroDoServidor("observacao");
    if (servidor) return servidor;

    const controle = this.form.controls.observacao;
    if (!controle.touched) return null;
    if (controle.hasError("maxlength")) return `A observação deve ter até ${MAX_OBSERVACAO} caracteres.`;
    if (controle.hasError("pattern")) {
      return "A observação não pode conter caracteres de controle, invisíveis, '<' ou '>'.";
    }
    return null;
  }

  get observacaoInvalida(): boolean {
    const controle = this.form.controls.observacao;
    return !this.ehTransferencia && ((controle.invalid && controle.touched) || !!this.erroDoServidor("observacao"));
  }

  rotuloDoTipo(tipo: TipoLancamentoFinanceiro | string): string {
    return this.rotulosTipo[tipo as TipoLancamentoFinanceiro] ?? tipo;
  }

  rotuloDaConta(conta: ContaFinanceira): string {
    return conta.arquivada ? `${conta.nome} (arquivada)` : conta.nome;
  }

  /** Rótulo da opção de categoria: caminho da raiz e marca de arquivada (a autoridade da regra é o servidor). */
  rotuloDaCategoria(categoria: CategoriaFinanceira): string {
    const caminho = this.caminhoDaCategoria(categoria);
    return categoria.arquivada ? `${caminho} (arquivada)` : caminho;
  }

  formatarData(lancamento: LancamentoFinanceiro): string {
    return formatarDataApi(lancamento.data) ?? lancamento.data;
  }

  /** Valor com o sinal de exibição do tipo; a transferência é neutra e não recebe `+`/`-` (RN-022). */
  formatarValor(lancamento: LancamentoFinanceiro): string {
    try {
      const formatado = formatarCentavos(lancamento.valorCentavos, lancamento.moeda);
      if (lancamento.tipo === "TRANSFERENCIA") return formatado;
      return `${lancamento.tipo === "RECEITA" ? "+" : "-"} ${formatado}`;
    } catch {
      return "—";
    }
  }

  /** Status exibido: a data efetiva do pagamento ou "Pendente" (`pagoEm` nulo, D75). */
  statusDoLancamento(lancamento: LancamentoFinanceiro): string {
    if (lancamento.pagoEm === null) return "Pendente";
    return `Pago em ${formatarDataApi(lancamento.pagoEm) ?? lancamento.pagoEm}`;
  }

  nomeDaConta(lancamento: LancamentoFinanceiro): string {
    return this.contaDoLancamento(lancamento)?.nome ?? "—";
  }

  nomeDaCategoria(lancamento: LancamentoFinanceiro): string {
    const categoria = this.categoriaDoLancamento(lancamento);
    return categoria ? this.caminhoDaCategoria(categoria) : "—";
  }

  contaArquivada(lancamento: LancamentoFinanceiro): boolean {
    return this.contaDoLancamento(lancamento)?.arquivada === true;
  }

  categoriaArquivada(lancamento: LancamentoFinanceiro): boolean {
    return this.categoriaDoLancamento(lancamento)?.arquivada === true;
  }

  /** Chave de `track` da linha (`LANCAMENTO-<id>` ou `TRANSFERENCIA-<grupoId>`), estável entre recargas. */
  chaveDaLinha(linha: LinhaLancamento): string {
    return linha.tipo === "LANCAMENTO"
      ? `LANCAMENTO-${linha.lancamento.id}`
      : `TRANSFERENCIA-${linha.transferencia.chave}`;
  }

  formatarDataDaTransferencia(transferencia: TransferenciaConsolidada): string {
    return formatarDataApi(transferencia.data) ?? transferencia.data;
  }

  /** Valor da transferência sem sinal: ela não é receita nem despesa (RN-022). */
  formatarValorDaTransferencia(transferencia: TransferenciaConsolidada): string {
    try {
      return formatarCentavos(transferencia.valorCentavos, transferencia.moeda);
    } catch {
      return "—";
    }
  }

  statusDaTransferencia(transferencia: TransferenciaConsolidada): string {
    if (transferencia.pagoEm === null) return "Pendente";
    return `Pago em ${formatarDataApi(transferencia.pagoEm) ?? transferencia.pagoEm}`;
  }

  /**
   * Nome acessível da linha da transferência: descrição + origem → destino + data. Duas transferências com a mesma
   * descrição ficam com rótulos diferentes, então "Editar"/"Excluir" não são ambíguos para o leitor de tela
   * (WCAG 2.5.3).
   */
  rotuloDaTransferencia(transferencia: TransferenciaConsolidada): string {
    const origem = this.nomeDaContaDaTransferencia(transferencia.contaOrigemId);
    const destino = this.nomeDaContaDaTransferencia(transferencia.contaDestinoId);
    return `${transferencia.descricao} (${origem} → ${destino}, ${this.formatarDataDaTransferencia(transferencia)})`;
  }

  nomeDaContaDaTransferencia(contaId: number | null): string {
    if (contaId === null) return "—";
    return this.contas.find((conta) => conta.id === contaId)?.nome ?? "—";
  }

  contaArquivadaNaTransferencia(transferencia: TransferenciaConsolidada): boolean {
    return [transferencia.contaOrigemId, transferencia.contaDestinoId].some(
      (contaId) => contaId !== null && this.contas.find((conta) => conta.id === contaId)?.arquivada === true,
    );
  }

  /** Edição/exclusão só com par completo e `grupoId` conhecido (D134): perna solta nunca quebra o par. */
  podeEditarTransferencia(transferencia: TransferenciaConsolidada): boolean {
    return transferencia.estado === "completa" && transferencia.grupoId !== null;
  }

  carregar(preservarErro = false): void {
    const geracao = ++this.geracaoCarga;
    this.carregando = true;
    this.erroDeCarga = false;
    if (!preservarErro) this.erro = null;

    forkJoin({
      lancamentos: this.lancamentoService.listar(),
      contas: this.contaService.listar(true),
      categorias: this.categoriaService.listar(true),
    })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: ({ lancamentos, contas, categorias }) => {
          if (geracao !== this.geracaoCarga) return;
          this.lancamentos = lancamentos;
          this.contas = contas;
          this.categorias = categorias;
          this.carregando = false;
          this.aplicarFocoDoSalvamento();
        },
        error: (erro: HttpErrorResponse) => {
          if (geracao !== this.geracaoCarga) return;
          this.carregando = false;
          this.erroDeCarga = true;
          // A recarga que segue um 409/404 não pode sobrescrever a mensagem da escrita que a motivou (D42).
          if (!preservarErro || this.erro === null) this.erro = traduzirErroApi(erro).mensagem;
          // Formulário e título continuam montados mesmo sem listas novas: o foco pendente do salvamento não
          // fica no `body` (WCAG 2.4.3).
          this.aplicarFocoDoSalvamento();
        },
      });
  }

  salvar(): void {
    if (this.acoesBloqueadas) return;
    if (this.transferenciaEditando) {
      this.salvarEdicaoTransferencia();
      return;
    }
    if (this.lancamentoEditando) {
      this.salvarEdicao();
      return;
    }
    if (this.ehTransferencia) {
      this.salvarCriacaoTransferencia();
      return;
    }
    this.salvarCriacao();
  }

  editar(lancamento: LancamentoFinanceiro): void {
    if (this.acoesBloqueadas || lancamento.tipo === "TRANSFERENCIA") return;

    this.transferenciaEditando = null;
    this.lancamentoEditando = lancamento;
    this.confirmandoExclusao = null;
    this.confirmandoExclusaoTransferencia = null;
    this.erro = null;
    this.feedback = null;
    this.errosServidor = {};
    this.form.controls.tipo.enable({ emitEvent: false });
    this.form.reset({
      tipo: lancamento.tipo,
      descricao: lancamento.descricao,
      valorCentavos: lancamento.valorCentavos,
      data: lancamento.data,
      pago: lancamento.pagoEm !== null,
      pagoEm: lancamento.pagoEm,
      contaId: lancamento.contaId,
      contaDestinoId: null,
      categoriaId: lancamento.categoriaId,
      observacao: lancamento.observacao ?? "",
    });
  }

  /** Edita a transferência como unidade: origem/destino/valor/data/`pagoEm`/descrição e o tipo travado (D136). */
  editarTransferencia(transferencia: TransferenciaConsolidada): void {
    if (this.acoesBloqueadas || !this.podeEditarTransferencia(transferencia)) return;
    if (transferencia.contaOrigemId === null || transferencia.contaDestinoId === null) return;

    this.lancamentoEditando = null;
    this.transferenciaEditando = transferencia;
    this.confirmandoExclusao = null;
    this.confirmandoExclusaoTransferencia = null;
    this.erro = null;
    this.feedback = null;
    this.errosServidor = {};
    this.form.controls.tipo.enable({ emitEvent: false });
    this.form.reset({
      tipo: "TRANSFERENCIA",
      descricao: transferencia.descricao,
      valorCentavos: transferencia.valorCentavos,
      data: transferencia.data,
      pago: transferencia.pagoEm !== null,
      pagoEm: transferencia.pagoEm,
      contaId: transferencia.contaOrigemId,
      contaDestinoId: transferencia.contaDestinoId,
      categoriaId: null,
      observacao: "",
    });
    // O tipo da unidade não muda: despesa/receita são outro recurso e o servidor recusa perna isolada (D123/D136).
    this.form.controls.tipo.disable({ emitEvent: false });
  }

  cancelarEdicao(): void {
    this.lancamentoEditando = null;
    this.transferenciaEditando = null;
    this.erro = null;
    this.feedback = null;
    this.errosServidor = {};
    this.resetarFormulario();
  }

  pedirExclusao(lancamento: LancamentoFinanceiro): void {
    if (this.acoesBloqueadas) return;
    this.focoPendenteNaConfirmacao = true;
    this.confirmandoExclusao = lancamento.id;
  }

  cancelarExclusao(): void {
    const lancamentoId = this.confirmandoExclusao;
    this.confirmandoExclusao = null;
    // O "Confirmar"/"Cancelar" sai do DOM ao cancelar; o setter do `ViewChildren` devolve o foco ao "Excluir".
    if (lancamentoId !== null) this.focoPendenteNoExcluir = lancamentoId;
  }

  excluir(lancamento: LancamentoFinanceiro): void {
    this.executarAcao(lancamento, "Lançamento excluído.", (id) => this.lancamentoService.excluir(id), true);
  }

  pedirExclusaoTransferencia(transferencia: TransferenciaConsolidada): void {
    if (this.acoesBloqueadas || !this.podeEditarTransferencia(transferencia)) return;
    this.focoPendenteNaConfirmacaoTransferencia = true;
    this.confirmandoExclusaoTransferencia = transferencia.grupoId;
  }

  cancelarExclusaoTransferencia(): void {
    const grupoId = this.confirmandoExclusaoTransferencia;
    this.confirmandoExclusaoTransferencia = null;
    if (grupoId !== null) this.focoPendenteNoExcluirTransferencia = grupoId;
  }

  /** Exclui as duas pernas pela unidade (`DELETE /transferencias/{grupoId}`), com confirmação e foco (D136). */
  excluirTransferencia(transferencia: TransferenciaConsolidada): void {
    if (this.acoesBloqueadas || !this.podeEditarTransferencia(transferencia)) return;
    const grupoId = transferencia.grupoId;
    if (grupoId === null) return;

    this.ocupado = true;
    this.erro = null;
    this.feedback = null;
    this.errosServidor = {};
    this.transferenciaService
      .excluir(grupoId)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.ocupado = false;
          this.confirmandoExclusaoTransferencia = null;
          this.removerEdicaoSeForTransferencia(grupoId);
          this.feedback = "Transferência excluída.";
          this.tituloLista?.nativeElement.focus();
          this.carregar();
        },
        error: (erro: HttpErrorResponse) => this.tratarErroDeAcaoTransferencia(erro, transferencia),
      });
  }

  private salvarCriacao(): void {
    const dados = this.dadosDoFormulario();
    if (!dados) return;

    this.salvando = true;
    this.erro = null;
    this.feedback = null;
    this.errosServidor = {};

    const chave = this.chaveDoEnvio(dados);
    this.lancamentoService
      .criar(dados, chave)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => this.concluirSalvamento("Lançamento criado."),
        error: (erro: HttpErrorResponse) => this.tratarErroDeEscrita(erro, false),
      });
  }

  private salvarCriacaoTransferencia(): void {
    const dados = this.dadosDaTransferencia();
    if (!dados) return;

    this.salvando = true;
    this.erro = null;
    this.feedback = null;
    this.errosServidor = {};

    const chave = this.chaveDoEnvio(dados);
    this.transferenciaService
      .criar(dados, chave)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => this.concluirSalvamento("Transferência criada."),
        error: (erro: HttpErrorResponse) => this.tratarErroDeEscrita(erro, false),
      });
  }

  private salvarEdicao(): void {
    const lancamento = this.lancamentoEditando;
    const dados = this.dadosDaAtualizacao();
    if (!lancamento || !dados) return;

    this.salvando = true;
    this.erro = null;
    this.feedback = null;
    this.errosServidor = {};

    this.lancamentoService
      .atualizar(lancamento.id, dados)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => this.concluirSalvamento("Lançamento atualizado."),
        error: (erro: HttpErrorResponse) => this.tratarErroDeEscrita(erro, true),
      });
  }

  private salvarEdicaoTransferencia(): void {
    const transferencia = this.transferenciaEditando;
    const dados = this.dadosDaAtualizacaoTransferencia();
    if (!transferencia || !dados || transferencia.grupoId === null) return;

    this.salvando = true;
    this.erro = null;
    this.feedback = null;
    this.errosServidor = {};

    this.transferenciaService
      .atualizar(transferencia.grupoId, dados)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => this.concluirSalvamento("Transferência atualizada."),
        error: (erro: HttpErrorResponse) => this.tratarErroDeEscrita(erro, true),
      });
  }

  private executarAcao(
    lancamento: LancamentoFinanceiro,
    mensagem: string,
    acao: (id: number) => Observable<unknown>,
    focarLista = false,
  ): void {
    if (this.acoesBloqueadas) return;

    this.ocupado = true;
    this.erro = null;
    this.feedback = null;
    this.errosServidor = {};
    acao(lancamento.id).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => {
        this.ocupado = false;
        this.confirmandoExclusao = null;
        this.removerEdicaoSeFor(lancamento.id);
        this.feedback = mensagem;
        // A linha excluída (e o botão focado) saiu do DOM: o foco vai para o título da lista (WCAG 2.4.3).
        if (focarLista) this.tituloLista?.nativeElement.focus();
        this.carregar();
      },
      error: (erro: HttpErrorResponse) => this.tratarErroDeAcao(erro, lancamento),
    });
  }

  private concluirSalvamento(mensagem: string): void {
    this.salvando = false;
    this.chavePendente = null;
    this.lancamentoEditando = null;
    this.transferenciaEditando = null;
    this.resetarFormulario();
    this.feedback = mensagem;
    // O botão de envio saiu do jogo enquanto `salvando`/`carregando`: o foco volta ao título do formulário quando
    // a recarga terminar, anunciando "Criar lançamento"/"Editar lançamento" antes do próximo Tab (WCAG 2.4.3).
    this.focoPendenteNoFormulario = true;
    this.carregar();
  }

  /** Consome o foco pedido pelo salvamento; roda no desfecho da carga, com o título do formulário já montado. */
  private aplicarFocoDoSalvamento(): void {
    if (!this.focoPendenteNoFormulario) return;
    this.focoPendenteNoFormulario = false;
    this.tituloFormulario?.nativeElement.focus();
  }

  private tratarErroDeEscrita(erro: HttpErrorResponse, ehEdicao: boolean): void {
    this.salvando = false;
    this.erro = null;
    this.errosServidor = {};

    // 401: a sessão já caiu; não deixa dado financeiro digitado nem a chave presa em memória, mesmo que o
    // interceptor ainda não tenha navegado para o login (defesa em profundidade, W4).
    if (erro.status === 401) {
      this.lancamentoEditando = null;
      this.transferenciaEditando = null;
      this.chavePendente = null;
      this.resetarFormulario();
    }

    // Versão vencida (409) ou registro excluído em outra sessão (404): a edição não continua com estado velho
    // (D32/D113/D136). Na CRIAÇÃO o formulário é preservado — um 409/404 ali pode ser conta arquivada ou a flag
    // desligada — e a chave pendente continua valendo para a retentativa do mesmo payload.
    if (ehEdicao && (erro.status === 409 || erro.status === 404)) {
      this.lancamentoEditando = null;
      this.transferenciaEditando = null;
      this.resetarFormulario();
      this.carregar(true);
    }

    // A mensagem é gravada depois do reset/recarga: `resetarFormulario` emite `valueChanges` (que limpa `erro`) e a
    // recarga preserva esta mensagem em vez de sobrescrevê-la com um erro de carga (D42).
    const problema = traduzirErroApi(erro);
    this.erro = problema.mensagem;
    this.errosServidor = problema.campos;
    // O servidor pode marcar um campo que a validação local não conhece (ex.: 422 do `contaOrigemId`/`contaDestinoId`):
    // o foco vai para o campo marcado; sem campo reconhecido, para o aviso (CA-web-9/D139).
    this.focarErroDaEscrita();
  }

  private tratarErroDeAcao(erro: HttpErrorResponse, lancamento: LancamentoFinanceiro): void {
    this.ocupado = false;
    const eraExclusao = this.confirmandoExclusao === lancamento.id;
    this.confirmandoExclusao = null;
    // A confirmação fechou e o botão focado saiu do DOM: o foco vai para o título da lista, como no sucesso. O
    // lançamento pode ter sido excluído em outra sessão e o "Excluir" não voltar — nada fica pendente para depois.
    this.focoPendenteNoExcluir = null;
    if (eraExclusao) this.tituloLista?.nativeElement.focus();

    if (erro.status === 409 || erro.status === 404) {
      this.removerEdicaoSeFor(lancamento.id);
      this.carregar(true);
    }

    this.erro = traduzirErroApi(erro).mensagem;
  }

  /** Sai da edição quando o lançamento mexido é o mesmo que está no formulário (excluído em outra sessão). */
  private removerEdicaoSeFor(lancamentoId: number): void {
    if (this.lancamentoEditando?.id !== lancamentoId) return;
    this.lancamentoEditando = null;
    this.resetarFormulario();
  }

  private tratarErroDeAcaoTransferencia(erro: HttpErrorResponse, transferencia: TransferenciaConsolidada): void {
    this.ocupado = false;
    const eraExclusao =
      transferencia.grupoId !== null && this.confirmandoExclusaoTransferencia === transferencia.grupoId;
    this.confirmandoExclusaoTransferencia = null;
    // A confirmação fechou e o botão focado saiu do DOM: o foco vai para o título da lista, como no sucesso. A
    // transferência pode ter sido excluída em outra sessão e o "Excluir" não voltar — nada fica pendente.
    this.focoPendenteNoExcluirTransferencia = null;
    if (eraExclusao) this.tituloLista?.nativeElement.focus();

    if (erro.status === 409 || erro.status === 404) {
      this.removerEdicaoSeForTransferencia(transferencia.grupoId);
      this.carregar(true);
    }

    this.erro = traduzirErroApi(erro).mensagem;
  }

  /** Sai da edição quando a transferência mexida é a mesma que está no formulário (excluída em outra sessão). */
  private removerEdicaoSeForTransferencia(grupoId: string | null): void {
    if (grupoId === null || this.transferenciaEditando?.grupoId !== grupoId) return;
    this.transferenciaEditando = null;
    this.resetarFormulario();
  }

  private dadosDoFormulario(): LancamentoFinanceiroCriacao | null {
    if (!this.validarFormulario()) return null;

    const valores = this.form.getRawValue();
    if (valores.tipo === "TRANSFERENCIA") return null;

    const valor = valores.valorCentavos;
    if (valor === null || !Number.isSafeInteger(valor) || valor <= 0 || valor > TETO_CENTAVOS) {
      this.invalidar("Confira os campos destacados.");
      return null;
    }
    if (valores.contaId === null || valores.categoriaId === null) {
      this.invalidar("Confira os campos destacados.");
      return null;
    }
    if (!valores.data || !dataApiValida(valores.data)) {
      this.invalidar("Confira os campos destacados.");
      return null;
    }

    const pagoEm = valores.pago ? valores.pagoEm : null;
    if (valores.pago && (!pagoEm || !dataApiValida(pagoEm))) {
      this.invalidar("Confira os campos destacados.");
      return null;
    }

    return {
      tipo: valores.tipo,
      descricao: valores.descricao.trim(),
      valorCentavos: valor,
      data: valores.data,
      pagoEm,
      contaId: valores.contaId,
      categoriaId: valores.categoriaId,
      observacao: valores.observacao.trim() ? valores.observacao.trim() : null,
    };
  }

  private dadosDaAtualizacao(): LancamentoFinanceiroAtualizacao | null {
    const lancamento = this.lancamentoEditando;
    if (!lancamento) return null;

    const dados = this.dadosDoFormulario();
    if (!dados) return null;
    return { ...dados, versao: lancamento.versao };
  }

  /**
   * Corpo da transferência: as duas pontas, valor, data, `pagoEm` e descrição. Sem `moeda` (vem da conta), sem
   * `observacao`/`categoria` e sem ids de espaço/usuário (D135). Origem e destino precisam ser diferentes.
   */
  private dadosDaTransferencia(): TransferenciaCriacao | null {
    if (!this.validarFormulario()) return null;

    const valores = this.form.getRawValue();
    const valor = valores.valorCentavos;
    if (valor === null || !Number.isSafeInteger(valor) || valor <= 0 || valor > TETO_CENTAVOS) {
      this.invalidar("Confira os campos destacados.");
      return null;
    }
    if (valores.contaId === null || valores.contaDestinoId === null || valores.contaId === valores.contaDestinoId) {
      this.invalidar("Confira os campos destacados.");
      return null;
    }
    if (!valores.data || !dataApiValida(valores.data)) {
      this.invalidar("Confira os campos destacados.");
      return null;
    }

    const pagoEm = valores.pago ? valores.pagoEm : null;
    if (valores.pago && (!pagoEm || !dataApiValida(pagoEm))) {
      this.invalidar("Confira os campos destacados.");
      return null;
    }

    return {
      contaOrigemId: valores.contaId,
      contaDestinoId: valores.contaDestinoId,
      valorCentavos: valor,
      data: valores.data,
      pagoEm,
      descricao: valores.descricao.trim(),
    };
  }

  private dadosDaAtualizacaoTransferencia(): TransferenciaAtualizacao | null {
    const transferencia = this.transferenciaEditando;
    if (!transferencia) return null;

    const dados = this.dadosDaTransferencia();
    if (!dados) return null;
    return { ...dados, versao: transferencia.versao };
  }

  /** Bloqueia o envio de um formulário inválido, marcando tudo e levando o foco ao primeiro campo com erro (D38). */
  private validarFormulario(): boolean {
    if (this.form.invalid) {
      this.invalidar("Confira os campos destacados.");
      return false;
    }
    return true;
  }

  private invalidar(mensagem: string): void {
    this.form.markAllAsTouched();
    this.focarPrimeiroInvalido();
    this.erro = mensagem;
  }

  private chaveDoEnvio(dados: object): string {
    const impressao = JSON.stringify(dados);
    if (!this.chavePendente || this.chavePendente.impressao !== impressao) {
      this.chavePendente = { chave: chaveIdempotencia(), impressao };
    }
    return this.chavePendente.chave;
  }

  /**
   * Foco no primeiro campo com erro, na ordem da tela: tipo (só o servidor o marca) → descrição → valor → data →
   * pagamento → conta → destino → categoria → observação. Considera os campos válidos localmente mas marcados pelo
   * servidor (`errors[]`), que é o caso dos 422 da transferência (CA-web-9/D139).
   *
   * @returns `true` quando algum campo recebeu o foco (o aviso só é focado quando nenhum campo foi).
   */
  private focarPrimeiroInvalido(): boolean {
    const controles = this.form.controls;
    const marcado = (campo: string) => this.erroDoServidor(campo) !== null;

    if (controles.tipo.invalid || marcado("tipo")) {
      this.campoTipo?.nativeElement.focus();
      return true;
    }
    if (controles.descricao.invalid || marcado("descricao")) {
      this.campoDescricao?.nativeElement.focus();
      return true;
    }
    if (controles.valorCentavos.invalid || marcado("valorCentavos")) {
      this.campoDinheiro?.focar();
      return true;
    }
    if (controles.data.invalid || marcado("data")) {
      this.campoData?.focar();
      return true;
    }
    if ((controles.pago.value && controles.pagoEm.invalid) || marcado("pagoEm")) {
      this.campoPagoEm?.focar();
      return true;
    }
    if (controles.contaId.invalid || marcado("contaId") || (this.ehTransferencia && marcado("contaOrigemId"))) {
      this.campoConta?.nativeElement.focus();
      return true;
    }
    if (this.ehTransferencia && (controles.contaDestinoId.invalid || marcado("contaDestinoId"))) {
      this.campoContaDestino?.nativeElement.focus();
      return true;
    }
    if (!this.ehTransferencia && (controles.categoriaId.invalid || marcado("categoriaId"))) {
      this.campoCategoria?.nativeElement.focus();
      return true;
    }
    if (!this.ehTransferencia && (controles.observacao.invalid || marcado("observacao"))) {
      this.campoObservacao?.nativeElement.focus();
      return true;
    }
    return false;
  }

  /** Foca o campo marcado pelo servidor; sem campo reconhecido, o aviso de erro (quando já montado). */
  private focarErroDaEscrita(): void {
    if (this.focarPrimeiroInvalido()) return;
    if (this.avisoErro) {
      this.avisoErro.nativeElement.focus();
      return;
    }
    // O aviso ainda não existe (primeiro erro da tela): o setter do `ViewChild` aplica o foco quando ele entra no DOM.
    this.focoPendenteNoAviso = true;
  }

  private resetarFormulario(): void {
    this.form.controls.tipo.enable({ emitEvent: false });
    this.form.reset({
      tipo: "DESPESA",
      descricao: "",
      valorCentavos: null,
      data: dataHojeApi(),
      pago: false,
      pagoEm: null,
      contaId: null,
      contaDestinoId: null,
      categoriaId: null,
      observacao: "",
    });
  }

  /**
   * Ajusta os validadores ao tipo escolhido: a transferência não tem categoria e exige a conta de destino, diferente
   * da origem (RN-022/D133); despesa/receita seguem exigindo categoria.
   */
  private aplicarTipo(tipo: TipoLancamentoFinanceiro): void {
    const categoria = this.form.controls.categoriaId;
    const destino = this.form.controls.contaDestinoId;

    if (tipo === "TRANSFERENCIA") {
      categoria.clearValidators();
      categoria.setValue(null, { emitEvent: false });
      destino.setValidators([Validators.required, (controle: AbstractControl) => this.validarDestino(controle)]);
      destino.setValue(this.transferenciaEditando ? destino.value : null, { emitEvent: false });
    } else {
      categoria.setValidators([Validators.required]);
      destino.clearValidators();
      destino.setValue(null, { emitEvent: false });
    }

    categoria.updateValueAndValidity({ emitEvent: false });
    destino.updateValueAndValidity({ emitEvent: false });
  }

  /** Origem e destino precisam ser contas diferentes (RN-022); o servidor repete a regra com 422. */
  private validarDestino(controle: AbstractControl): ValidationErrors | null {
    const origem = this.form.controls.contaId.value;
    return origem !== null && controle.value === origem ? { mesmaConta: true } : null;
  }

  /** "Pago" liga a data obrigatória (inicialmente a data do lançamento ou hoje); desligar volta a pendente. */
  private aplicarStatusPago(pago: boolean): void {
    const controle = this.form.controls.pagoEm;
    if (pago) {
      controle.setValidators([Validators.required, dataCalendario]);
      if (!controle.value) {
        const data = this.form.controls.data.value;
        controle.setValue(data && dataApiValida(data) ? data : dataHojeApi(), { emitEvent: false });
      }
    } else {
      controle.clearValidators();
      controle.setValue(null, { emitEvent: false });
    }
    controle.updateValueAndValidity({ emitEvent: false });
  }

  private contaSelecionada(): ContaFinanceira | null {
    const id = this.form.controls.contaId.value;
    if (id === null) return null;
    return this.contas.find((conta) => conta.id === id) ?? null;
  }

  private estaPago(linha: LinhaLancamento): boolean {
    return linha.tipo === "LANCAMENTO"
      ? linha.lancamento.pagoEm !== null
      : linha.transferencia.pagoEm !== null;
  }

  private contaDoLancamento(lancamento: LancamentoFinanceiro): ContaFinanceira | null {
    return this.contas.find((conta) => conta.id === lancamento.contaId) ?? null;
  }

  private categoriaDoLancamento(lancamento: LancamentoFinanceiro): CategoriaFinanceira | null {
    if (lancamento.categoriaId === null) return null;
    return this.categorias.find((categoria) => categoria.id === lancamento.categoriaId) ?? null;
  }

  private caminhoDaCategoria(categoria: CategoriaFinanceira): string {
    const pai =
      categoria.categoriaPaiId === null
        ? null
        : this.categorias.find((item) => item.id === categoria.categoriaPaiId) ?? null;
    return pai ? `${pai.nome} › ${categoria.nome}` : categoria.nome;
  }

  private erroDoServidor(campo: string): string | null {
    return Object.prototype.hasOwnProperty.call(this.errosServidor, campo) ? this.errosServidor[campo] : null;
  }
}
