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
import { CategoriaFinanceira } from "../../models/categoria-financeira";
import { ContaFinanceira } from "../../models/conta-financeira";
import {
  LancamentoFinanceiro,
  LancamentoFinanceiroAtualizacao,
  LancamentoFinanceiroCriacao,
  TIPOS_LANCAMENTO,
  TipoLancamento,
} from "../../models/lancamento-financeiro";
import { CategoriaFinanceiraService } from "../../services/categoria-financeira.service";
import { ContaFinanceiraService } from "../../services/conta-financeira.service";
import { LancamentoFinanceiroService } from "../../services/lancamento-financeiro.service";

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
  tipo: FormControl<TipoLancamento>;
  descricao: FormControl<string>;
  valorCentavos: FormControl<number | null>;
  data: FormControl<string | null>;
  pago: FormControl<boolean>;
  pagoEm: FormControl<string | null>;
  contaId: FormControl<number | null>;
  categoriaId: FormControl<number | null>;
  observacao: FormControl<string>;
}

/**
 * Lançamentos financeiros no web (`/financas/lancamentos`, F1-T03-web).
 *
 * Lista as receitas/despesas do espaço na ordem do servidor (`data desc`, `id desc`) e cria/edita com o contrato da
 * spec §8: `Idempotency-Key` por envio (RN-100), `versao` no `PUT` (RN-103) e `pagoEm` como status (nulo =
 * pendente). O espaço vem da sessão no servidor — nenhum id de espaço/usuário é enviado. Dinheiro é inteiro de
 * centavos + moeda: a tela só coleta e formata; o sinal vem do tipo (RN-012) e nenhum saldo/total é calculado aqui
 * (F1-T05).
 */
@Component({
  selector: "app-lancamentos-financeiros",
  standalone: true,
  imports: [ReactiveFormsModule, CampoDinheiroComponent, CampoDataComponent, FinancasNavComponent, RouterLink],
  templateUrl: "./lancamentos.component.html",
  styleUrl: "./lancamentos.component.css",
})
export class LancamentosFinanceirosComponent implements OnInit {
  readonly tipos = TIPOS_LANCAMENTO;
  readonly rotulosTipo: Record<TipoLancamento, string> = {
    DESPESA: "Despesa",
    RECEITA: "Receita",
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
  confirmandoExclusao: number | null = null;

  @ViewChild("campoDescricao") private campoDescricao?: ElementRef<HTMLInputElement>;
  @ViewChild(CampoDinheiroComponent) private campoDinheiro?: CampoDinheiroComponent;
  @ViewChild("campoData") private campoData?: CampoDataComponent;
  @ViewChild("campoPagoEm") private campoPagoEm?: CampoDataComponent;
  @ViewChild("campoConta") private campoConta?: ElementRef<HTMLSelectElement>;
  @ViewChild("campoCategoria") private campoCategoria?: ElementRef<HTMLSelectElement>;
  @ViewChild("campoObservacao") private campoObservacao?: ElementRef<HTMLTextAreaElement>;
  @ViewChild("tituloFormulario") private tituloFormulario?: ElementRef<HTMLElement>;
  @ViewChild("tituloLista") private tituloLista?: ElementRef<HTMLElement>;

  /**
   * Foco no "Confirmar" assim que ele entra no DOM: o botão "Excluir" sai do lugar e o foco cairia no `body`.
   * O setter do `ViewChild` roda na atualização da view, depois de o botão existir (WCAG 2.4.3).
   */
  @ViewChild("confirmarExclusao")
  private set confirmarExclusao(ref: ElementRef<HTMLButtonElement> | undefined) {
    if (!ref || !this.focoPendenteNaConfirmacao) return;
    this.focoPendenteNaConfirmacao = false;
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

  readonly form = new FormGroup<FormularioLancamento>({
    tipo: new FormControl<TipoLancamento>("DESPESA", { nonNullable: true, validators: [Validators.required] }),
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
    private contaService: ContaFinanceiraService,
    private categoriaService: CategoriaFinanceiraService,
  ) {
    // Erro do servidor/exibição some assim que o usuário mexe no formulário.
    this.form.valueChanges.pipe(takeUntilDestroyed()).subscribe(() => {
      this.errosServidor = {};
      this.erro = null;
    });

    // A categoria pertence a uma natureza: trocar o tipo limpa uma seleção que deixou de ser compatível (RN-071).
    this.form.controls.tipo.valueChanges.pipe(takeUntilDestroyed()).subscribe((tipo) => {
      const categoriaId = this.form.controls.categoriaId.value;
      if (categoriaId === null) return;
      const categoria = this.categorias.find((item) => item.id === categoriaId);
      if (!categoria || categoria.natureza !== tipo) {
        this.form.controls.categoriaId.setValue(null, { emitEvent: false });
      }
    });

    // "Pago" é um estado derivado de `pagoEm`: desmarcado não há data e o lançamento fica pendente (D75/D109).
    this.form.controls.pago.valueChanges.pipe(takeUntilDestroyed()).subscribe((pago) => {
      this.aplicarStatusPago(pago);
    });
  }

  ngOnInit(): void {
    this.carregar();
  }

  /** Lançamentos na ordem do servidor (`data desc`, `id desc`); a tela não reordena nem pagina (D112). */
  get resumoLancamentos(): string {
    const total = this.lancamentos.length;
    const pagos = this.lancamentos.filter((lancamento) => lancamento.pagoEm !== null).length;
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
   * Moeda exibida no campo de valor: a da conta selecionada, a do lançamento em edição, a da primeira conta ou
   * `BRL` (fallback explícito da D44 enquanto `espacos.moeda_padrao` só aceita `BRL` — F4-T03).
   */
  get moeda(): string {
    return normalizarMoeda(
      this.contaSelecionada()?.moeda ?? this.lancamentoEditando?.moeda ?? this.contas[0]?.moeda ?? "BRL",
    );
  }

  get contasAtivas(): ContaFinanceira[] {
    return this.contas.filter((conta) => !conta.arquivada);
  }

  /**
   * Contas oferecidas no formulário: só as ativas, mais a conta arquivada que o lançamento em edição já usa (RF-09 —
   * trocar para uma arquivada é 409; manter a já usada continua permitido e o histórico editável).
   */
  get contasDisponiveis(): ContaFinanceira[] {
    const atual = this.lancamentoEditando?.contaId ?? null;
    return this.contas.filter((conta) => !conta.arquivada || conta.id === atual);
  }

  /**
   * Categorias oferecidas: as da natureza do tipo, ativas, mais a arquivada já usada pelo lançamento em edição
   * (RF-09/RN-070/RN-071). Raízes e filhas são aceitas; a pai só aparece como caminho no rótulo.
   */
  get categoriasDisponiveis(): CategoriaFinanceira[] {
    const tipo = this.form.controls.tipo.value;
    const atual = this.lancamentoEditando?.categoriaId ?? null;
    return this.categorias.filter(
      (categoria) => categoria.natureza === tipo && (!categoria.arquivada || categoria.id === atual),
    );
  }

  /** Prévia assinada do valor (o campo da F0-T08 coleta só a magnitude; o sinal de exibição vem do tipo). */
  get valorPreview(): string | null {
    const valor = this.form.controls.valorCentavos.value;
    if (valor === null || !Number.isSafeInteger(valor) || valor <= 0) return null;
    try {
      return `${this.form.controls.tipo.value === "RECEITA" ? "+" : "-"} ${formatarCentavos(valor, this.moeda)}`;
    } catch {
      return null;
    }
  }

  /**
   * Aviso de RN-014: lançamento anterior à `dataSaldoInicial` da conta é aceito e não entra no saldo (F1-T05).
   * A comparação é lexicográfica em `AAAA-MM-DD` — datas civis válidas, sem `Date`/fuso — e **não bloqueia** o envio.
   */
  get avisoSaldoInicial(): string | null {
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
    const servidor = this.erroDoServidor("contaId");
    if (servidor) return servidor;

    const controle = this.form.controls.contaId;
    return controle.touched && controle.hasError("required") ? "Escolha a conta." : null;
  }

  get erroCategoria(): string | null {
    const servidor = this.erroDoServidor("categoriaId");
    if (servidor) return servidor;

    const controle = this.form.controls.categoriaId;
    return controle.touched && controle.hasError("required") ? "Escolha a categoria." : null;
  }

  get erroObservacao(): string | null {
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
    return (controle.invalid && controle.touched) || !!this.erroDoServidor("observacao");
  }

  rotuloDoTipo(tipo: TipoLancamento | string): string {
    return this.rotulosTipo[tipo as TipoLancamento] ?? tipo;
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

  /** Valor com o sinal de exibição do tipo; formatação só do inteiro de centavos, sem cálculo (ADR-0003/0009). */
  formatarValor(lancamento: LancamentoFinanceiro): string {
    try {
      const formatado = formatarCentavos(lancamento.valorCentavos, lancamento.moeda);
      return `${lancamento.tipo === "RECEITA" ? "+" : "-"} ${formatado}`;
    } catch {
      return "—";
    }
  }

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
    if (this.lancamentoEditando) {
      this.salvarEdicao();
      return;
    }
    this.salvarCriacao();
  }

  editar(lancamento: LancamentoFinanceiro): void {
    if (this.acoesBloqueadas) return;

    this.lancamentoEditando = lancamento;
    this.confirmandoExclusao = null;
    this.erro = null;
    this.feedback = null;
    this.errosServidor = {};
    this.form.reset({
      tipo: lancamento.tipo,
      descricao: lancamento.descricao,
      valorCentavos: lancamento.valorCentavos,
      data: lancamento.data,
      pago: lancamento.pagoEm !== null,
      pagoEm: lancamento.pagoEm,
      contaId: lancamento.contaId,
      categoriaId: lancamento.categoriaId,
      observacao: lancamento.observacao ?? "",
    });
  }

  cancelarEdicao(): void {
    this.lancamentoEditando = null;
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
      this.chavePendente = null;
      this.resetarFormulario();
    }

    // Versão vencida (409) ou lançamento excluído em outra sessão (404): a edição não continua com estado velho
    // (D32/D113). Na CRIAÇÃO o formulário é preservado — um 409/404 ali pode ser conta/categoria arquivada ou a
    // flag desligada — e a chave pendente continua valendo para a retentativa do mesmo payload.
    if (ehEdicao && (erro.status === 409 || erro.status === 404)) {
      this.lancamentoEditando = null;
      this.resetarFormulario();
      this.carregar(true);
    }

    // A mensagem é gravada depois do reset/recarga: `resetarFormulario` emite `valueChanges` (que limpa `erro`) e a
    // recarga preserva esta mensagem em vez de sobrescrevê-la com um erro de carga (D42).
    const problema = traduzirErroApi(erro);
    this.erro = problema.mensagem;
    this.errosServidor = problema.campos;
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

  private dadosDoFormulario(): LancamentoFinanceiroCriacao | null {
    if (!this.validarFormulario()) return null;

    const valores = this.form.getRawValue();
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

  private chaveDoEnvio(dados: LancamentoFinanceiroCriacao): string {
    const impressao = JSON.stringify(dados);
    if (!this.chavePendente || this.chavePendente.impressao !== impressao) {
      this.chavePendente = { chave: chaveIdempotencia(), impressao };
    }
    return this.chavePendente.chave;
  }

  /** Foco no primeiro campo com erro, na ordem visual: descrição → valor → data → pagamento → conta → categoria. */
  private focarPrimeiroInvalido(): void {
    const controles = this.form.controls;
    if (controles.descricao.invalid) {
      this.campoDescricao?.nativeElement.focus();
    } else if (controles.valorCentavos.invalid) {
      this.campoDinheiro?.focar();
    } else if (controles.data.invalid) {
      this.campoData?.focar();
    } else if (controles.pago.value && controles.pagoEm.invalid) {
      this.campoPagoEm?.focar();
    } else if (controles.contaId.invalid) {
      this.campoConta?.nativeElement.focus();
    } else if (controles.categoriaId.invalid) {
      this.campoCategoria?.nativeElement.focus();
    } else if (controles.observacao.invalid) {
      this.campoObservacao?.nativeElement.focus();
    }
  }

  private resetarFormulario(): void {
    this.form.reset({
      tipo: "DESPESA",
      descricao: "",
      valorCentavos: null,
      data: dataHojeApi(),
      pago: false,
      pagoEm: null,
      contaId: null,
      categoriaId: null,
      observacao: "",
    });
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

  private contaDoLancamento(lancamento: LancamentoFinanceiro): ContaFinanceira | null {
    return this.contas.find((conta) => conta.id === lancamento.contaId) ?? null;
  }

  private categoriaDoLancamento(lancamento: LancamentoFinanceiro): CategoriaFinanceira | null {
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
