import { HttpErrorResponse } from "@angular/common/http";
import { Component, DestroyRef, ElementRef, OnInit, QueryList, ViewChild, ViewChildren, inject } from "@angular/core";
import { takeUntilDestroyed } from "@angular/core/rxjs-interop";
import { AbstractControl, FormControl, FormGroup, ReactiveFormsModule, ValidationErrors, Validators } from "@angular/forms";
import { Observable } from "rxjs";

import { CampoDataComponent } from "../../components/campo-data/campo-data.component";
import { CampoDinheiroComponent } from "../../components/campo-dinheiro/campo-dinheiro.component";
import { FinancasNavComponent } from "../../components/financas-nav/financas-nav.component";
import { dataApiValida, dataHojeApi, formatarDataApi } from "../../dominio/data";
import { formatarCentavos, moedaValida, normalizarMoeda } from "../../dominio/dinheiro";
import { chaveIdempotencia } from "../../dominio/idempotencia";
import { traduzirErroApi } from "../../dominio/problema-api";
import {
  ContaFinanceira,
  ContaFinanceiraCriacao,
  TIPOS_CONTA,
  TipoConta,
} from "../../models/conta-financeira";
import { ContaSaldo, SaldosDoEspaco } from "../../models/saldo-financeiro";
import { ContaFinanceiraService } from "../../services/conta-financeira.service";
import { SaldoFinanceiroService } from "../../services/saldo-financeiro.service";

/** Cor sugerida para uma conta nova; o campo nativo de cor sempre devolve `#rrggbb`. */
const COR_PADRAO = "#2F6FED";

/** Cor aceita na exibição: só `#RRGGBB` (o mesmo contrato da API); qualquer outro valor cai no neutro. */
const COR_VALIDA = /^#[0-9A-Fa-f]{6}$/;

/**
 * Mesma regra da borda (RC-03): ao menos uma letra/número e nenhum controle/invisível/`<`/`>`.
 *
 * A autoridade é o servidor; aqui é UX para o usuário não perder a viagem. Acentos e espaços continuam válidos.
 */
const NOME_VALIDO = /^(?=.*[\p{L}\p{N}])[^\p{Cc}\p{Cf}\p{Cs}\p{Co}<>]*$/u;

/** Ícones oferecidos pela tela; a API aceita qualquer slug e o valor atual de uma conta é preservado (D34). */
const ICONES = [
  { valor: "", rotulo: "Sem ícone" },
  { valor: "bank", rotulo: "Banco" },
  { valor: "wallet", rotulo: "Carteira" },
  { valor: "piggy-bank", rotulo: "Poupança" },
  { valor: "chart", rotulo: "Investimento" },
  { valor: "cash", rotulo: "Dinheiro" },
  { valor: "card", rotulo: "Cartão" },
] as const;

/** Garante centavos inteiros e seguros no formulário (defesa em profundidade da F0-T08, RC-04). */
function centavosInteiros(controle: AbstractControl): ValidationErrors | null {
  const valor: unknown = controle.value;
  if (valor === null || valor === undefined) return null;
  return typeof valor === "number" && Number.isInteger(valor) && Number.isSafeInteger(valor)
    ? null
    : { centavos: true };
}

/** Garante `AAAA-MM-DD` existente mesmo quando o valor entra por código (`writeValue` da F0-T08). */
function dataCalendario(controle: AbstractControl): ValidationErrors | null {
  const valor: unknown = controle.value;
  if (valor === null || valor === undefined || valor === "") return null;
  return typeof valor === "string" && dataApiValida(valor) ? null : { dataCalendario: true };
}

function numeroInteiro(valor: unknown): valor is number {
  return typeof valor === "number" && Number.isInteger(valor);
}

/**
 * Confere o shape do contrato da §8.1 antes de a resposta virar valores na tela (defesa A4 da auditoria).
 *
 * O TypeScript não protege em runtime: uma resposta truncada/corrompida (`contas` nulo, centavos como texto) faria o
 * `Map` lançar dentro do `next`, deixando o card preso em "Carregando". Só os campos lidos pela tela são validados,
 * com inteiros de `number` (o `—` continua cuidando do intervalo seguro).
 */
function respostaDeSaldosValida(resposta: unknown): resposta is SaldosDoEspaco {
  if (typeof resposta !== "object" || resposta === null) return false;
  const saldos = resposta as SaldosDoEspaco;

  if (!Array.isArray(saldos.contas)) return false;
  if (typeof saldos.hoje !== "string" || typeof saldos.data !== "string" || typeof saldos.moeda !== "string") {
    return false;
  }
  if (!numeroInteiro(saldos.totalRealizadoCentavos) || !numeroInteiro(saldos.totalPrevistoCentavos)) return false;

  return saldos.contas.every(
    (conta) =>
      typeof conta === "object" &&
      conta !== null &&
      numeroInteiro(conta.contaId) &&
      typeof conta.moeda === "string" &&
      numeroInteiro(conta.saldoRealizadoCentavos) &&
      numeroInteiro(conta.saldoPrevistoCentavos),
  );
}

interface FormularioConta {
  nome: FormControl<string>;
  tipo: FormControl<TipoConta>;
  saldoInicialCentavos: FormControl<number | null>;
  saldoNegativo: FormControl<boolean>;
  dataSaldoInicial: FormControl<string | null>;
  usarCor: FormControl<boolean>;
  cor: FormControl<string>;
  icone: FormControl<string>;
}

interface FormularioSaldos {
  data: FormControl<string | null>;
  incluirArquivadas: FormControl<boolean>;
}

/**
 * Contas financeiras no web (`/financas/contas`, F1-T01-web) e, desde a F1-T05-web, o saldo realizado/previsto de
 * cada conta e os totais do espaço.
 *
 * Lista as contas ativas e arquivadas do espaço, cria com `Idempotency-Key` por envio (RN-100), edita com a
 * `versao` lida (RN-103) e arquiva/desarquiva/exclui pelo contrato da API. Os saldos vêm prontos de
 * `GET /api/financas/saldos` (F1-T05): o servidor calcula (ADR-0003) e esta tela só formata centavos e datas, sem
 * somar — inclusive porque o total da RN-015 é exatamente o das contas devolvidas. O espaço vem da sessão no
 * servidor — nenhum id de espaço/usuário é enviado.
 */
@Component({
  selector: "app-financas-contas",
  standalone: true,
  imports: [ReactiveFormsModule, CampoDinheiroComponent, CampoDataComponent, FinancasNavComponent],
  templateUrl: "./contas.component.html",
  styleUrl: "./contas.component.css",
})
export class ContasComponent implements OnInit {
  readonly tipos = TIPOS_CONTA;
  readonly rotulosTipo: Record<TipoConta, string> = {
    CORRENTE: "Conta corrente",
    POUPANCA: "Poupança",
    CARTEIRA: "Carteira",
    INVESTIMENTO: "Investimento",
    OUTRA: "Outra",
  };

  contas: ContaFinanceira[] = [];
  carregando = true;
  salvando = false;
  ocupado = false;
  erro: string | null = null;
  erroDeCarga = false;
  feedback: string | null = null;
  errosServidor: Record<string, string> = {};
  contaEditando: ContaFinanceira | null = null;
  confirmandoExclusao: number | null = null;

  /** Última leitura de saldos do servidor; `null` enquanto não há resposta (ou depois de um erro). */
  saldos: SaldosDoEspaco | null = null;
  saldosCarregando = true;
  /** Mensagem do Problem Details da leitura de saldos (a lista de contas continua utilizável). */
  erroSaldos: string | null = null;
  /** Erro de campo de `data` vindo do servidor (400 `VALOR_INVALIDO`), exibido no próprio campo. */
  erroSaldosCampo: string | null = null;

  @ViewChild("campoNome") private campoNome?: ElementRef<HTMLInputElement>;
  @ViewChild(CampoDinheiroComponent) private campoDinheiro?: CampoDinheiroComponent;
  @ViewChild("campoDataFormulario") private campoDataFormulario?: CampoDataComponent;
  @ViewChild("campoDataSaldo") private campoDataSaldo?: CampoDataComponent;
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
   * Devolve o foco ao "Excluir" da mesma conta quando a confirmação é cancelada (o botão focado é destruído).
   * Assim como o foco no "Confirmar", roda no setter da query, depois de o novo botão entrar no DOM.
   */
  @ViewChildren("excluirConta")
  private set botoesExcluir(refs: QueryList<ElementRef<HTMLButtonElement>>) {
    const contaId = this.focoPendenteNoExcluir;
    if (contaId === null) return;
    const alvo = refs.find((ref) => ref.nativeElement.id === `conta-excluir-${contaId}`);
    if (!alvo) return;
    this.focoPendenteNoExcluir = null;
    alvo.nativeElement.focus();
  }

  readonly form = new FormGroup<FormularioConta>({
    nome: new FormControl("", {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(80), Validators.pattern(NOME_VALIDO)],
    }),
    tipo: new FormControl<TipoConta>("CORRENTE", { nonNullable: true, validators: [Validators.required] }),
    saldoInicialCentavos: new FormControl<number | null>(null, {
      validators: [Validators.required, centavosInteiros],
    }),
    saldoNegativo: new FormControl(false, { nonNullable: true }),
    dataSaldoInicial: new FormControl<string | null>(dataHojeApi(), {
      validators: [Validators.required, dataCalendario],
    }),
    usarCor: new FormControl(true, { nonNullable: true }),
    cor: new FormControl(COR_PADRAO, { nonNullable: true }),
    icone: new FormControl("", { nonNullable: true }),
  });

  /**
   * Filtro da leitura de saldos: `data` é a digitação (o `Ver saldo` aplica; vazio nunca vira "hoje" no cliente) e
   * `incluirArquivadas` é o `incluirArquivadas` da API (RN-015). O campo da data é preenchido com o `hoje` que o
   * servidor devolveu, nunca com a data do navegador (D167/RN-080).
   */
  readonly formSaldos = new FormGroup<FormularioSaldos>({
    data: new FormControl<string | null>(null, { validators: [dataCalendario] }),
    incluirArquivadas: new FormControl(false, { nonNullable: true }),
  });

  /** Chave pendente do envio: reusa em retentativa do mesmo payload e renova quando os dados mudam (D29). */
  private chavePendente: { chave: string; impressao: string } | null = null;

  /** Pedido de foco pendente no "Confirmar" da exclusão, consumido pelo setter do `ViewChild`. */
  private focoPendenteNaConfirmacao = false;

  /** Conta cujo "Excluir" deve receber o foco ao sair da confirmação, consumido pelo setter do `ViewChildren`. */
  private focoPendenteNoExcluir: number | null = null;

  /** Descarta resposta de uma carga antiga quando outra já foi disparada (ex.: salvar e clicar em Atualizar). */
  private geracaoCarga = 0;

  /**
   * Data da última consulta **pedida** (`null` = "hoje" decidido pelo servidor), gravada no início de cada consulta.
   *
   * Retry e recargas em segundo plano repetem esta referência — inclusive enquanto a consulta explícita ainda está
   * em voo, para não descartarem um "Ver saldo" com uma data antiga (D171/D174). Depois de um sucesso, é atualizada
   * para a `data` efetiva devolvida pelo servidor.
   */
  private dataSolicitada: string | null = null;

  /** Data devolvida pelo servidor na última resposta com sucesso; usada só no rótulo "Realizado/Previsto em ...". */
  private dataAplicada: string | null = null;

  /** Descarta resposta de uma leitura de saldos antiga quando outra já foi disparada. */
  private geracaoSaldos = 0;

  /** Primeira leitura de saldos preenche o campo com o `hoje` do servidor (nunca a data da máquina). */
  private primeiraCargaSaldos = true;

  /** Saldos indexados por conta para a lista não varrer a resposta a cada linha. */
  private mapaSaldos = new Map<number, ContaSaldo>();

  private readonly destroyRef = inject(DestroyRef);

  constructor(
    private contasService: ContaFinanceiraService,
    private saldosService: SaldoFinanceiroService,
  ) {
    // Erro do servidor/exibição some assim que o usuário mexe no formulário.
    this.form.valueChanges.pipe(takeUntilDestroyed()).subscribe(() => {
      this.errosServidor = {};
      this.erro = null;
    });

    // Arquivadas mudam a lista e o total da RN-015; reconsulta com a última data pedida (não com a digitação).
    this.formSaldos.controls.incluirArquivadas.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe(() => this.carregarSaldos(this.dataSolicitada));

    // A mensagem de erro do campo pertence à data anterior; some quando o usuário edita.
    this.formSaldos.controls.data.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe(() => {
        this.erroSaldosCampo = null;
      });
  }

  ngOnInit(): void {
    this.carregar();
  }

  /** Contas não arquivadas, na ordem do servidor (nome). */
  get ativas(): ContaFinanceira[] {
    return this.contas.filter((conta) => !conta.arquivada);
  }

  /** Contas arquivadas: mantêm o histórico, não são editáveis e podem ser desarquivadas/excluídas (D7). */
  get arquivadas(): ContaFinanceira[] {
    return this.contas.filter((conta) => conta.arquivada);
  }

  /** Resumo do card da lista com plural correto em pt-BR. */
  get resumoContas(): string {
    const ativas = this.ativas.length;
    const arquivadas = this.arquivadas.length;
    return `${ativas} ${ativas === 1 ? "ativa" : "ativas"} · ${arquivadas} ${
      arquivadas === 1 ? "arquivada" : "arquivadas"
    }`;
  }

  /** Operação em voo (salvamento ou ação da lista): todas as escritas e o envio ficam bloqueados (D38). */
  get bloqueado(): boolean {
    return this.salvando || this.ocupado;
  }

  /**
   * Ações da lista e envio que dependem de estado do servidor (lista e `versao`) ficam bloqueados também durante a
   * recarga: `ocupado` cai antes de `carregar()` terminar e editar com a `versao` velha geraria 409 espúrio (D42).
   */
  get acoesBloqueadas(): boolean {
    return this.bloqueado || this.carregando;
  }

  /**
   * Moeda exibida no campo de saldo: a da conta em edição, a da primeira conta do espaço ou `BRL`.
   *
   * FALLBACK EXPLÍCITO (D44): `espacos.moeda_padrao` só aceita `BRL` até a F4-T03, então a tela não chama
   * `GET /api/financas/espaco` só para exibir a moeda e usa `BRL` quando a lista está vazia. Revisitar na primeira
   * moeda diferente de BRL / F4-T03 (ver `docs/auto/DECISOES-F1.md` e `docs/PROGRESS.md`).
   */
  get moeda(): string {
    return normalizarMoeda(this.contaEditando?.moeda ?? this.contas[0]?.moeda ?? "BRL");
  }

  get iconesDisponiveis(): { valor: string; rotulo: string }[] {
    const atual = this.form.controls.icone.value;
    if (!atual || ICONES.some((icone) => icone.valor === atual)) return [...ICONES];
    return [...ICONES, { valor: atual, rotulo: `Ícone atual (${atual})` }];
  }

  get saldoPreview(): string | null {
    const magnitude = this.form.controls.saldoInicialCentavos.value;
    if (magnitude === null || !Number.isSafeInteger(magnitude)) return null;

    const assinado =
      this.form.controls.saldoNegativo.value && magnitude > 0 ? -magnitude : magnitude;
    try {
      return formatarCentavos(assinado, this.moeda);
    } catch {
      return null;
    }
  }

  get erroNome(): string | null {
    const servidor = this.erroDoServidor("nome");
    if (servidor) return servidor;

    const controle = this.form.controls.nome;
    if (!controle.touched) return null;
    if (controle.hasError("required")) return "Informe o nome da conta.";
    if (controle.hasError("maxlength")) return "O nome deve ter até 80 caracteres.";
    if (controle.hasError("pattern")) {
      return "Use ao menos uma letra ou número e não use caracteres invisíveis, de controle, '<' ou '>'.";
    }
    return null;
  }

  get erroTipo(): string | null {
    const servidor = this.erroDoServidor("tipo");
    if (servidor) return servidor;
    return this.form.controls.tipo.touched && this.form.controls.tipo.invalid ? "Escolha o tipo da conta." : null;
  }

  get erroSaldo(): string | null {
    const servidor = this.erroDoServidor("saldoInicialCentavos");
    if (servidor) return servidor;

    const controle = this.form.controls.saldoInicialCentavos;
    if (!controle.touched) return null;
    if (controle.hasError("required")) return "Informe o saldo inicial.";
    if (controle.hasError("centavos")) return "Informe o valor em centavos inteiros.";
    return null;
  }

  get saldoInvalido(): boolean {
    const controle = this.form.controls.saldoInicialCentavos;
    return (controle.invalid && controle.touched) || !!this.erroDoServidor("saldoInicialCentavos");
  }

  get erroData(): string | null {
    const servidor = this.erroDoServidor("dataSaldoInicial");
    if (servidor) return servidor;

    const controle = this.form.controls.dataSaldoInicial;
    if (!controle.touched || !controle.invalid) return null;
    if (controle.hasError("required")) return "Informe a data do saldo inicial.";
    return "Data inválida.";
  }

  get dataInvalida(): boolean {
    const controle = this.form.controls.dataSaldoInicial;
    return (controle.invalid && controle.touched) || !!this.erroDoServidor("dataSaldoInicial");
  }

  get erroCor(): string | null {
    return this.erroDoServidor("cor");
  }

  get erroIcone(): string | null {
    return this.erroDoServidor("icone");
  }

  rotuloDoTipo(tipo: TipoConta | string): string {
    return this.rotulosTipo[tipo as TipoConta] ?? tipo;
  }

  formatarSaldo(conta: ContaFinanceira): string {
    try {
      // Valores fora do intervalo seguro de `number` (só alcançáveis por API) não são exibidos com precisão.
      return formatarCentavos(conta.saldoInicialCentavos, normalizarMoeda(conta.moeda));
    } catch {
      return "—";
    }
  }

  formatarData(conta: ContaFinanceira): string {
    return formatarDataApi(conta.dataSaldoInicial) ?? conta.dataSaldoInicial;
  }

  /** Cor do marcador: só `#RRGGBB` vira estilo; o resto usa o neutro (nada de `url()`/CSS arbitrário). */
  corDaConta(conta: ContaFinanceira): string {
    return conta.cor !== null && COR_VALIDA.test(conta.cor) ? conta.cor : "var(--surface-2)";
  }

  /** Saldo da conta na última leitura do servidor; `null` quando ela ficou fora (arquivada não pedida). */
  saldoDaConta(contaId: number): ContaSaldo | null {
    return this.mapaSaldos.get(contaId) ?? null;
  }

  /** Formata centavos + moeda do servidor; valor não seguro (só por API) não é exibido com precisão. */
  formatarValor(centavos: number, moeda: string): string {
    // Moeda válida de outra escala (ex.: JPY) não é trocada por BRL: sem centavos, a tela mostra "—" (F4-T03).
    const codigo = typeof moeda === "string" ? moeda.trim().toUpperCase() : "";
    if (!moedaValida(codigo)) return "—";
    try {
      return formatarCentavos(centavos, codigo);
    } catch {
      return "—";
    }
  }

  get totalRealizado(): string | null {
    return this.saldos
      ? this.formatarValor(this.saldos.totalRealizadoCentavos, this.saldos.moeda)
      : null;
  }

  get totalPrevisto(): string | null {
    return this.saldos
      ? this.formatarValor(this.saldos.totalPrevistoCentavos, this.saldos.moeda)
      : null;
  }

  /** Data de referência devolvida pelo servidor (nunca recalculada no cliente). */
  get dataReferencia(): string {
    return this.formatarDataDoServidor(this.dataAplicada);
  }

  /** "Hoje" no fuso do espaço, como o servidor devolveu (RN-080). */
  get hojeDoEspaco(): string {
    return this.formatarDataDoServidor(this.saldos?.hoje);
  }

  /** O previsto é ancorado no realizado de hoje (RN-011); a dica evita ler a data como âncora. */
  get previstoAncoradoEmHoje(): boolean {
    return !!this.saldos && this.saldos.data !== this.saldos.hoje;
  }

  get incluiArquivadas(): boolean {
    return this.formSaldos.controls.incluirArquivadas.value;
  }

  get notaTotais(): string {
    return this.incluiArquivadas
      ? "Os totais vêm do servidor e incluem as contas arquivadas porque você as incluiu."
      : "Os totais vêm do servidor e somam as contas incluídas no saldo. Contas arquivadas ficam fora por padrão.";
  }

  /** Aplica a data digitada; vazio/parcial não chama a API e usa o caminho "Hoje" (D167). */
  consultarSaldos(): void {
    if (this.saldosCarregando) return;
    const data = this.formSaldos.controls.data.value;
    this.erroSaldosCampo = null;

    if (data === null || !dataApiValida(data)) {
      this.formSaldos.controls.data.markAsTouched();
      // O próprio campo já mostra "Data inválida." no blur; não duplica a mensagem.
      if (!this.campoDataSaldo?.mensagemErro) {
        this.erroSaldosCampo = "Informe a data de referência ou use Hoje.";
      }
      this.campoDataSaldo?.focar();
      return;
    }

    this.carregarSaldos(data, true);
  }

  /** Consulta de novo **sem** `data`: o servidor decide o "hoje" do fuso do espaço (RN-080). */
  verHoje(): void {
    if (this.saldosCarregando) return;
    this.erroSaldosCampo = null;
    this.carregarSaldos(null, true);
  }

  /** "Tentar novamente" do card: repete a data pedida (ou hoje, se nunca houve consulta). */
  recarregarSaldos(): void {
    if (this.saldosCarregando) return;
    this.carregarSaldos(this.dataSolicitada);
  }

  carregar(preservarErro = false): void {
    const geracao = ++this.geracaoCarga;
    this.carregando = true;
    this.erroDeCarga = false;
    if (!preservarErro) this.erro = null;
    this.contasService.listar(true).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (contas) => {
        if (geracao !== this.geracaoCarga) return;
        this.contas = contas;
        this.carregando = false;
      },
      error: (erro: HttpErrorResponse) => {
        if (geracao !== this.geracaoCarga) return;
        this.carregando = false;
        this.erroDeCarga = true;
        // A recarga que segue um 409/404 não pode sobrescrever a mensagem da escrita que a motivou (D42).
        if (!preservarErro || this.erro === null) this.erro = traduzirErroApi(erro).mensagem;
      },
    });

    // Escritas na conta (criar/editar/arquivar/excluir) mudam os saldos: relê com a última data pedida (D171).
    this.carregarSaldos(this.dataSolicitada);
  }

  /**
   * `GET /api/financas/saldos` com a data pedida e o `incluirArquivadas` do filtro.
   *
   * A data pedida é guardada antes do request: o retry e as recargas em segundo plano repetem o que foi pedido, não
   * a última resposta. Assim um "Ver saldo" em voo não é substituído por uma consulta de data antiga.
   *
   * `atualizarCampo` só é verdadeiro nas consultas explícitas (primeira carga, "Ver saldo" e "Hoje"): recargas em
   * segundo plano não sobrescrevem a digitação em andamento. A primeira resposta também não apaga o que o usuário
   * digitou enquanto ela estava em voo. A resposta é a única fonte dos valores (D168).
   */
  private carregarSaldos(data: string | null, atualizarCampo = false): void {
    const geracao = ++this.geracaoSaldos;
    this.dataSolicitada = data;
    this.saldosCarregando = true;
    this.erroSaldos = null;
    this.erroSaldosCampo = null;

    this.saldosService
      .consultar(data, this.formSaldos.controls.incluirArquivadas.value)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (saldos) => {
          if (geracao !== this.geracaoSaldos) return;
          // Resposta fora do contrato (§8.1) não vira valor na tela: cai no erro genérico com retry (A4).
          if (!respostaDeSaldosValida(saldos)) {
            this.saldosCarregando = false;
            this.saldos = null;
            this.mapaSaldos = new Map();
            this.erroSaldos = "A resposta do servidor veio em um formato inesperado.";
            return;
          }
          this.saldos = saldos;
          this.dataAplicada = saldos.data;
          this.dataSolicitada = saldos.data;
          this.mapaSaldos = new Map(saldos.contas.map((conta) => [conta.contaId, conta]));
          this.saldosCarregando = false;

          if (this.primeiraCargaSaldos) {
            this.primeiraCargaSaldos = false;
            // Só preenche o campo vazio: digitação feita enquanto a primeira carga corria é preservada (D174).
            if (this.formSaldos.controls.data.pristine) atualizarCampo = true;
          }
          // O campo recebe a data efetiva do servidor (no primeiro load, o `hoje` do fuso do espaço).
          if (atualizarCampo) this.formSaldos.controls.data.setValue(saldos.data);
        },
        error: (erro: HttpErrorResponse) => {
          if (geracao !== this.geracaoSaldos) return;
          this.saldosCarregando = false;
          // Não deixa número antigo sob um filtro novo: o card mostra o erro e a lista de contas continua.
          this.saldos = null;
          this.mapaSaldos = new Map();
          const problema = traduzirErroApi(erro);
          this.erroSaldos = problema.mensagem;
          this.erroSaldosCampo = problema.campos["data"] ?? null;
        },
      });
  }

  private formatarDataDoServidor(data: string | null | undefined): string {
    if (!data) return "—";
    return formatarDataApi(data) ?? data;
  }

  salvar(): void {
    if (this.acoesBloqueadas) return;

    const dados = this.dadosDoFormulario();
    if (!dados) return;

    this.salvando = true;
    this.erro = null;
    this.feedback = null;
    this.errosServidor = {};

    const edicao = this.contaEditando;
    if (edicao) {
      this.contasService.atualizar(edicao.id, { ...dados, versao: edicao.versao }).pipe(
        takeUntilDestroyed(this.destroyRef),
      ).subscribe({
        next: () => this.concluirSalvamento("Conta atualizada."),
        error: (erro: HttpErrorResponse) => this.tratarErroDeEscrita(erro, true),
      });
      return;
    }

    const chave = this.chaveDoEnvio(dados);
    this.contasService.criar(dados, chave).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => this.concluirSalvamento("Conta criada."),
      error: (erro: HttpErrorResponse) => this.tratarErroDeEscrita(erro, false),
    });
  }

  editar(conta: ContaFinanceira): void {
    if (this.acoesBloqueadas || conta.arquivada) return;

    this.contaEditando = conta;
    this.confirmandoExclusao = null;
    this.erro = null;
    this.feedback = null;
    this.errosServidor = {};
    this.form.reset({
      nome: conta.nome,
      tipo: conta.tipo,
      saldoInicialCentavos: Math.abs(conta.saldoInicialCentavos),
      saldoNegativo: conta.saldoInicialCentavos < 0,
      dataSaldoInicial: conta.dataSaldoInicial,
      usarCor: conta.cor !== null,
      cor: conta.cor ?? COR_PADRAO,
      icone: conta.icone ?? "",
    });
  }

  cancelarEdicao(): void {
    this.contaEditando = null;
    this.erro = null;
    this.feedback = null;
    this.errosServidor = {};
    this.resetarFormulario();
  }

  arquivar(conta: ContaFinanceira): void {
    this.executarAcao(conta, "Conta arquivada.", (id) => this.contasService.arquivar(id));
  }

  desarquivar(conta: ContaFinanceira): void {
    this.executarAcao(conta, "Conta desarquivada.", (id) => this.contasService.desarquivar(id));
  }

  pedirExclusao(conta: ContaFinanceira): void {
    if (this.acoesBloqueadas) return;
    this.focoPendenteNaConfirmacao = true;
    this.confirmandoExclusao = conta.id;
  }

  cancelarExclusao(): void {
    const contaId = this.confirmandoExclusao;
    this.confirmandoExclusao = null;
    // O "Confirmar"/"Cancelar" sai do DOM ao cancelar; o setter do `ViewChildren` devolve o foco ao "Excluir".
    if (contaId !== null) this.focoPendenteNoExcluir = contaId;
  }

  excluir(conta: ContaFinanceira): void {
    this.executarAcao(conta, "Conta excluída.", (id) => this.contasService.excluir(id), true);
  }

  private executarAcao(
    conta: ContaFinanceira,
    mensagem: string,
    acao: (id: number) => Observable<unknown>,
    focarLista = false,
  ): void {
    if (this.acoesBloqueadas) return;

    this.ocupado = true;
    this.erro = null;
    this.feedback = null;
    this.errosServidor = {};
    acao(conta.id).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => {
        this.ocupado = false;
        this.confirmandoExclusao = null;
        this.removerEdicaoSeFor(conta.id);
        this.feedback = mensagem;
        // A linha excluída (e o botão focado) saiu do DOM: o foco vai para o título da lista (WCAG 2.4.3).
        if (focarLista) this.tituloLista?.nativeElement.focus();
        this.carregar();
      },
      error: (erro: HttpErrorResponse) => this.tratarErroDeAcao(erro, conta.id),
    });
  }

  private concluirSalvamento(mensagem: string): void {
    this.salvando = false;
    this.chavePendente = null;
    this.contaEditando = null;
    this.resetarFormulario();
    this.feedback = mensagem;
    this.carregar();
  }

  private tratarErroDeEscrita(erro: HttpErrorResponse, ehEdicao: boolean): void {
    this.salvando = false;
    this.erro = null;
    this.errosServidor = {};

    // 401: a sessão já caiu; não deixa dado financeiro digitado nem a chave presa em memória, mesmo que o
    // interceptor ainda não tenha navegado para o login (defesa em profundidade, W4).
    if (erro.status === 401) {
      this.contaEditando = null;
      this.chavePendente = null;
      this.resetarFormulario();
    }

    // Versão vencida, conta arquivada ou excluída em outra sessão: a edição não continua com estado velho (D32).
    // Na CRIAÇÃO (POST) o formulário é preservado: um 409/404 ali pode ser a flag desligada e o usuário não perde
    // o preenchimento; a chave pendente continua valendo para a retentativa (D38).
    if (ehEdicao && (erro.status === 409 || erro.status === 404)) {
      this.contaEditando = null;
      this.resetarFormulario();
      this.carregar(true);
    }

    // A mensagem da escrita é gravada depois do reset/recarga: `resetarFormulario` emite `valueChanges` (que limpa
    // `erro`) e a recarga preserva esta mensagem em vez de sobrescrevê-la com um erro de carga (D42).
    const problema = traduzirErroApi(erro);
    this.erro = problema.mensagem;
    this.errosServidor = problema.campos;
  }

  private tratarErroDeAcao(erro: HttpErrorResponse, contaId: number): void {
    this.ocupado = false;
    const eraExclusao = this.confirmandoExclusao === contaId;
    this.confirmandoExclusao = null;
    // A confirmação fechou e o botão focado saiu do DOM; o "Excluir" da conta recebe o foco de volta quando voltar.
    if (eraExclusao) this.focoPendenteNoExcluir = contaId;

    if (erro.status === 409 || erro.status === 404) {
      this.removerEdicaoSeFor(contaId);
      this.carregar(true);
    }

    this.erro = traduzirErroApi(erro).mensagem;
  }

  /** Sai da edição quando a conta mexida é a mesma que está no formulário (arquivada/excluída em outra sessão). */
  private removerEdicaoSeFor(contaId: number): void {
    if (this.contaEditando?.id !== contaId) return;
    this.contaEditando = null;
    this.resetarFormulario();
  }

  private dadosDoFormulario(): ContaFinanceiraCriacao | null {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      this.focarPrimeiroInvalido();
      this.erro = "Confira os campos destacados.";
      return null;
    }

    const valores = this.form.getRawValue();
    const magnitude = valores.saldoInicialCentavos;
    const data = valores.dataSaldoInicial;
    if (magnitude === null || !Number.isSafeInteger(magnitude) || !data || !dataApiValida(data)) {
      this.form.markAllAsTouched();
      this.focarPrimeiroInvalido();
      this.erro = "Confira os campos destacados.";
      return null;
    }

    // O campo de valor da F0-T08 coleta a magnitude; o sinal é um controle explícito da tela (D31).
    const saldo = valores.saldoNegativo && magnitude > 0 ? -magnitude : magnitude;

    return {
      nome: valores.nome.trim(),
      tipo: valores.tipo,
      saldoInicialCentavos: saldo,
      dataSaldoInicial: data,
      cor: valores.usarCor ? valores.cor : null,
      icone: valores.icone ? valores.icone : null,
    };
  }

  private chaveDoEnvio(dados: ContaFinanceiraCriacao): string {
    const impressao = JSON.stringify(dados);
    if (!this.chavePendente || this.chavePendente.impressao !== impressao) {
      this.chavePendente = { chave: chaveIdempotencia(), impressao };
    }
    return this.chavePendente.chave;
  }

  /** Foco no primeiro campo com erro, na ordem visual relevante: nome → saldo → data (D38). */
  private focarPrimeiroInvalido(): void {
    const controles = this.form.controls;
    if (controles.nome.invalid) {
      this.campoNome?.nativeElement.focus();
    } else if (controles.saldoInicialCentavos.invalid) {
      this.campoDinheiro?.focar();
    } else if (controles.dataSaldoInicial.invalid) {
      this.campoDataFormulario?.focar();
    }
  }

  private resetarFormulario(): void {
    this.form.reset({
      nome: "",
      tipo: "CORRENTE",
      saldoInicialCentavos: null,
      saldoNegativo: false,
      dataSaldoInicial: dataHojeApi(),
      usarCor: true,
      cor: COR_PADRAO,
      icone: "",
    });
  }

  private erroDoServidor(campo: string): string | null {
    return Object.prototype.hasOwnProperty.call(this.errosServidor, campo) ? this.errosServidor[campo] : null;
  }
}
