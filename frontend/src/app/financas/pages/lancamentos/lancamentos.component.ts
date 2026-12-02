import { HttpErrorResponse } from "@angular/common/http";
import {
  Component,
  DestroyRef,
  ElementRef,
  HostListener,
  OnDestroy,
  OnInit,
  QueryList,
  ViewChild,
  ViewChildren,
  inject,
} from "@angular/core";
import { takeUntilDestroyed } from "@angular/core/rxjs-interop";
import {
  AbstractControl,
  FormControl,
  FormGroup,
  ReactiveFormsModule,
  ValidationErrors,
  Validators,
} from "@angular/forms";
import { ActivatedRoute, Router, RouterLink } from "@angular/router";
import { Observable, forkJoin } from "rxjs";

import { CampoDataComponent } from "../../components/campo-data/campo-data.component";
import { CampoDinheiroComponent } from "../../components/campo-dinheiro/campo-dinheiro.component";
import { FinancasNavComponent } from "../../components/financas-nav/financas-nav.component";
import { dataApiValida, dataHojeApi, formatarDataApi, formatarDataHoraApi } from "../../dominio/data";
import { formatarCentavos, normalizarMoeda } from "../../dominio/dinheiro";
import {
  MAX_TEXTO_BUSCA,
  chaveDaUrl,
  filtrosAtivos,
  filtrosDoFormulario,
  filtrosParaFormulario,
  filtrosParaUrl,
  lerFiltrosDaUrl,
  urlForaDaCanonica,
} from "../../dominio/filtros-lancamentos";
import { CampoHistorico, camposDoEvento, rotuloOperacao } from "../../dominio/historico-lancamento";
import { chaveIdempotencia } from "../../dominio/idempotencia";
import { traduzirErroApi } from "../../dominio/problema-api";
import {
  LinhaLancamento,
  TransferenciaConsolidada,
  agruparLancamentos,
} from "../../dominio/transferencias";
import { CategoriaFinanceira } from "../../models/categoria-financeira";
import {
  AjusteSaldoAtualizacao,
  AjusteSaldoCriacao,
  DIRECOES_AJUSTE,
  DirecaoAjuste,
} from "../../models/ajuste-saldo";
import {
  AcaoLoteLancamento,
  AcaoLoteLancamentoRequest,
  EventoHistoricoLancamento,
  FILTROS_VAZIOS,
  FiltrosLancamentos,
  StatusLancamento,
} from "../../models/consulta-lancamentos";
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
import { SessionService } from "../../../services/session.service";
import { AjusteSaldoService } from "../../services/ajuste-saldo.service";
import { CategoriaFinanceiraService } from "../../services/categoria-financeira.service";
import { ContaFinanceiraService } from "../../services/conta-financeira.service";
import {
  LIMITE_CONSULTA_LANCAMENTOS,
  LancamentoFinanceiroService,
} from "../../services/lancamento-financeiro.service";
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

/** Defesa em profundidade da direção do ajuste (RN-012); o servidor continua a autoridade. */
function direcaoAjusteValida(controle: AbstractControl): ValidationErrors | null {
  return controle.value === "POSITIVO" || controle.value === "NEGATIVO" ? null : { direcaoAjuste: true };
}

/**
 * Lançamento que pode entrar nas ações em lote: só os simples (receita/despesa). Transferência é uma unidade em
 * par e ajuste tem rota própria, então os dois ficam fora (D235/D136).
 */
function podeEntrarNoLote(lancamento: LancamentoFinanceiro): boolean {
  return lancamento.tipo !== "TRANSFERENCIA" && lancamento.tipo !== "AJUSTE";
}

interface FormularioLancamento {
  tipo: FormControl<TipoLancamentoFinanceiro>;
  direcaoAjuste: FormControl<DirecaoAjuste>;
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

/** Formulário da barra de filtros (o texto fica em memória; os demais podem ir para a URL). */
interface FormularioFiltros {
  de: FormControl<string | null>;
  ate: FormControl<string | null>;
  contaId: FormControl<number | null>;
  categoriaId: FormControl<number | null>;
  status: FormControl<StatusLancamento | null>;
  tipo: FormControl<TipoLancamentoFinanceiro | null>;
  texto: FormControl<string>;
}

/** Campos da barra de lote que dependem da ação escolhida. */
interface FormularioLote {
  pagoEm: FormControl<string | null>;
  categoriaId: FormControl<number | null>;
}

/**
 * Lançamentos financeiros no web (`/financas/lancamentos`, F1-T03-web; transferências na F1-T04-web; consulta,
 * lote e histórico na F1-T06-web; ajuste de saldo na F1-T07-web; lançamento rápido na F1-T09-web).
 *
 * A lista usa `GET /lancamentos/consulta` (cursor keyset, filtros e limite), com "carregar mais" sem perder o
 * que já foi lido. Filtros estruturados ficam na URL (o texto de busca fica só em memória); a seleção múltipla
 * aplica as ações em lote da RF-033 somente a lançamentos simples — transferência é uma unidade de duas pernas e
 * é editada/excluída em par, e o ajuste tem rota própria (`/ajustes/{id}`), fora do lote. O histórico lê a trilha
 * sem IP/UA (RN-112). O formulário de criação/edição mantém o contrato da F1-T03/F1-T04/F1-T07: `Idempotency-Key`
 * por envio (RN-100), `versao` no `PUT` (RN-103) e `pagoEm` como status (nulo = pendente). O espaço vem da sessão
 * no servidor — nenhum id de espaço/usuário é enviado. Dinheiro é inteiro de centavos + moeda: a tela só coleta e
 * formata; o sinal vem do tipo (RN-012) — no ajuste, da direção — e nenhum saldo/total é calculado aqui (F1-T05).
 * O lançamento rápido (F1-T09) reusa este formulário: o botão "Lançamento rápido", `Alt+N` e `?novo=1` preparam
 * despesa, data de hoje e a conta/categoria lembradas em memória, com foco na descrição; o rápido só oferece
 * receita/despesa e a memória nunca vai ao storage (W4).
 */
@Component({
  selector: "app-lancamentos-financeiros",
  standalone: true,
  imports: [ReactiveFormsModule, CampoDinheiroComponent, CampoDataComponent, FinancasNavComponent, RouterLink],
  templateUrl: "./lancamentos.component.html",
  styleUrl: "./lancamentos.component.css",
})
export class LancamentosFinanceirosComponent implements OnInit, OnDestroy {
  readonly rotulosTipo: Record<TipoLancamentoFinanceiro, string> = {
    DESPESA: "Despesa",
    RECEITA: "Receita",
    TRANSFERENCIA: "Transferência",
    AJUSTE: "Ajuste de saldo",
  };

  /** Opções de direção do ajuste, na ordem da tela. */
  readonly direcoesAjuste = DIRECOES_AJUSTE;

  lancamentos: LancamentoFinanceiro[] = [];
  contas: ContaFinanceira[] = [];
  categorias: CategoriaFinanceira[] = [];
  carregando = true;
  carregandoMais = false;
  salvando = false;
  ocupado = false;
  erro: string | null = null;
  erroDeCarga = false;
  erroCarregarMais: string | null = null;
  feedback: string | null = null;
  errosServidor: Record<string, string> = {};
  errosLote: Record<string, string> = {};
  errosFiltros: Record<string, string> = {};
  lancamentoEditando: LancamentoFinanceiro | null = null;
  transferenciaEditando: TransferenciaConsolidada | null = null;
  confirmandoExclusao: number | null = null;
  confirmandoExclusaoTransferencia: string | null = null;

  /**
   * O formulário está preparado pelo lançamento rápido (F1-T09): a dica fica visível e o seletor de tipo oferece
   * só receita/despesa até "Usar formulário completo", um salvamento ou um reset.
   */
  entradaRapida = false;

  /** Filtros aplicados (podem diferir do formulário enquanto o usuário digita). */
  filtros: FiltrosLancamentos = FILTROS_VAZIOS;
  /** Cursor da próxima página; `null` quando não há mais (ou antes da primeira carga). */
  proximoCursor: string | null = null;
  /** A API calcula por `limite + 1`; a tela nunca inventa um total. */
  temMais = false;

  /** Seleção por id, limitada aos lançamentos simples carregados; limpa em qualquer recarga. */
  selecionados = new Set<number>();
  confirmandoExclusaoLote = false;

  /** Diálogo de histórico da perna/lançamento escolhido. */
  historicoAberto = false;
  historicoLancamento: LancamentoFinanceiro | null = null;
  historicoItens: EventoHistoricoLancamento[] = [];
  historicoCursor: string | null = null;
  historicoTemMais = false;
  historicoCarregando = false;
  historicoCarregandoMais = false;
  historicoErro: string | null = null;
  historicoErroCarregarMais: string | null = null;

  /** Autor atual para exibir "Você" no histórico (o id é o único dado de sessão lido). */
  readonly usuarioId: number | null;

  @ViewChild("campoTipo") private campoTipo?: ElementRef<HTMLSelectElement>;
  @ViewChild("campoDirecao") private campoDirecao?: ElementRef<HTMLSelectElement>;
  /**
   * Setter para o foco do lançamento rápido (F1-T09): o link `?novo=1` pode preparar o formulário antes de a view
   * existir; o foco fica pendente e é aplicado quando o campo entra no DOM.
   */
  @ViewChild("campoDescricao")
  private set campoDescricaoRef(ref: ElementRef<HTMLInputElement> | undefined) {
    this.campoDescricao = ref;
    if (!ref || !this.focoPendenteNaDescricao) return;
    this.focoPendenteNaDescricao = false;
    ref.nativeElement.focus();
  }

  private campoDescricao?: ElementRef<HTMLInputElement>;
  private focoPendenteNaDescricao = false;
  @ViewChild(CampoDinheiroComponent) private campoDinheiro?: CampoDinheiroComponent;
  @ViewChild("campoData") private campoData?: CampoDataComponent;
  @ViewChild("campoPagoEm") private campoPagoEm?: CampoDataComponent;
  @ViewChild("campoConta") private campoConta?: ElementRef<HTMLSelectElement>;
  @ViewChild("campoContaDestino") private campoContaDestino?: ElementRef<HTMLSelectElement>;
  @ViewChild("campoCategoria") private campoCategoria?: ElementRef<HTMLSelectElement>;
  @ViewChild("campoObservacao") private campoObservacao?: ElementRef<HTMLTextAreaElement>;
  @ViewChild("tituloFormulario") private tituloFormulario?: ElementRef<HTMLElement>;
  @ViewChild("tituloLista") private tituloLista?: ElementRef<HTMLElement>;

  @ViewChild("filtroDe") private filtroDe?: CampoDataComponent;
  @ViewChild("filtroAte") private filtroAte?: CampoDataComponent;
  @ViewChild("filtroTexto") private filtroTexto?: ElementRef<HTMLInputElement>;
  @ViewChild("lotePagoEm") private lotePagoEm?: CampoDataComponent;
  @ViewChild("loteCategoria") private loteCategoria?: ElementRef<HTMLSelectElement>;
  @ViewChild("dialogoHistorico") private dialogoHistorico?: ElementRef<HTMLElement>;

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

  /** Foco no "Confirmar" da exclusão em lote quando ele entra no DOM (WCAG 2.4.3). */
  @ViewChild("confirmarExclusaoLote")
  private set confirmarExclusaoLote(ref: ElementRef<HTMLButtonElement> | undefined) {
    if (!ref || !this.focoPendenteNaConfirmacaoLote) return;
    this.focoPendenteNaConfirmacaoLote = false;
    ref.nativeElement.focus();
  }

  /** Devolve o foco ao botão "Excluir selecionados" quando a confirmação do lote é cancelada/recusada. */
  @ViewChild("excluirLote")
  private set botaoExcluirLote(ref: ElementRef<HTMLButtonElement> | undefined) {
    if (!ref || !this.focoPendenteNoExcluirLote) return;
    this.focoPendenteNoExcluirLote = false;
    ref.nativeElement.focus();
  }

  /** Foco no título do diálogo de histórico quando ele entra no DOM. */
  @ViewChild("tituloHistorico")
  private set tituloHistorico(ref: ElementRef<HTMLElement> | undefined) {
    this.tituloHistoricoAtual = ref?.nativeElement ?? null;
    if (!ref || !this.focoPendenteNoHistorico) return;
    this.focoPendenteNoHistorico = false;
    ref.nativeElement.focus();
  }

  /** Título focável do diálogo (fora da lista de tabuláveis): o trap o trata como "antes do primeiro". */
  private tituloHistoricoAtual: HTMLElement | null = null;

  readonly form = new FormGroup<FormularioLancamento>({
    tipo: new FormControl<TipoLancamentoFinanceiro>("DESPESA", {
      nonNullable: true,
      validators: [Validators.required],
    }),
    direcaoAjuste: new FormControl<DirecaoAjuste>("POSITIVO", {
      nonNullable: true,
      validators: [direcaoAjusteValida],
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

  /** Barra de filtros; `de`/`ate` validam o calendário e o par é conferido no `aplicarFiltros`. */
  readonly filtrosForm = new FormGroup<FormularioFiltros>({
    de: new FormControl<string | null>(null, { validators: [dataCalendario] }),
    ate: new FormControl<string | null>(null, { validators: [dataCalendario] }),
    contaId: new FormControl<number | null>(null),
    categoriaId: new FormControl<number | null>(null),
    status: new FormControl<StatusLancamento | null>(null),
    tipo: new FormControl<TipoLancamentoFinanceiro | null>(null),
    texto: new FormControl("", { nonNullable: true, validators: [Validators.maxLength(MAX_TEXTO_BUSCA)] }),
  });

  /** Campos da ação em lote que dependem da ação escolhida. */
  readonly loteForm = new FormGroup<FormularioLote>({
    pagoEm: new FormControl<string | null>(dataHojeApi(), { validators: [dataCalendario] }),
    categoriaId: new FormControl<number | null>(null),
  });

  /** Chave pendente do envio: reusa em retentativa do mesmo payload e renova quando os dados mudam (D29/D111). */
  private chavePendente: { chave: string; impressao: string } | null = null;

  /** Última conta usada numa criação simples bem-sucedida (memória da tela; nunca storage — W4). */
  private ultimaContaId: number | null = null;

  /** Última categoria por natureza usada numa criação simples bem-sucedida (memória da tela — W4). */
  private readonly ultimasCategorias: Partial<Record<"RECEITA" | "DESPESA", number>> = {};

  /** O link `?novo=1` prepara o rápido depois da primeira carga, quando as listas de conta/categoria existem. */
  private preparoRapidoPendente = false;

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

  /** Descarta resposta do histórico de uma perna quando outra perna foi escolhida ou o diálogo fechou. */
  private geracaoHistorico = 0;

  /** Última URL de filtros aplicada pela própria tela (evita recarregar duas vezes no eco do Router). */
  private urlAtual = "";

  /** Botão que abriu o histórico, para devolver o foco ao fechar o diálogo. */
  private historicoGatilho: HTMLElement | null = null;

  private focoPendenteNaConfirmacaoLote = false;
  private focoPendenteNoExcluirLote = false;
  private focoPendenteNoHistorico = false;

  private readonly destroyRef = inject(DestroyRef);

  /** Listener do atalho `Alt+N` (registrado/removido no ciclo de vida; o histórico usa `@HostListener`). */
  private readonly aoTeclarRapido = (evento: KeyboardEvent): void => this.aoTeclarAtalhoRapido(evento);

  constructor(
    private lancamentoService: LancamentoFinanceiroService,
    private transferenciaService: TransferenciaService,
    private ajusteService: AjusteSaldoService,
    private contaService: ContaFinanceiraService,
    private categoriaService: CategoriaFinanceiraService,
    private route: ActivatedRoute,
    private router: Router,
    session: SessionService,
  ) {
    this.usuarioId = session.usuario()?.id ?? null;

    // Erro do servidor/exibição some assim que o usuário mexe no formulário.
    this.form.valueChanges.pipe(takeUntilDestroyed()).subscribe(() => {
      this.errosServidor = {};
      this.erro = null;
    });

    // Erro do filtro some quando o usuário corrige a barra; o `erro` do lote continua visível até a próxima ação.
    this.filtrosForm.valueChanges.pipe(takeUntilDestroyed()).subscribe(() => {
      this.errosFiltros = {};
    });

    // Erro de campo do lote some quando a data/categoria escolhida muda.
    this.loteForm.valueChanges.pipe(takeUntilDestroyed()).subscribe(() => {
      this.errosLote = {};
    });

    // A categoria pertence a uma natureza e a transferência não tem categoria: trocar o tipo ajusta validadores e
    // limpa a seleção que deixou de ser compatível (RN-071/D133). No rápido, o campo que ficou vazio recebe a
    // categoria lembrada daquela natureza — é o Carlos da RF-090.5 (receita depois da despesa).
    this.form.controls.tipo.valueChanges.pipe(takeUntilDestroyed()).subscribe((tipo) => {
      this.aplicarTipo(tipo);
      this.aplicarCategoriaDoTipo(tipo);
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
    this.atualizarEstadoCategoriaLote();
  }

  ngOnInit(): void {
    document.addEventListener("keydown", this.aoTeclarRapido);
    const parametrosIniciais = this.route.snapshot.queryParamMap;
    const iniciais = lerFiltrosDaUrl(parametrosIniciais);
    this.filtros = iniciais;
    this.aplicarFiltrosAoFormulario(iniciais);
    this.urlAtual = chaveDaUrl(iniciais);

    // Lançamento rápido por link (F1-T09): lê antes da canonicalização, que remove `novo` da URL sem criar
    // entrada no histórico e sem deixar um parâmetro de UI no link (o pronto é aplicado depois da primeira carga).
    this.preparoRapidoPendente = parametrosIniciais.get("novo") === "1";

    // Uma URL com valor inválido/desconhecido ou com `texto` é normalizada uma única vez na abertura (sem criar
    // entrada no histórico), para o link não reter busca nem um recorte que a tela descartou (D196/W4).
    if (urlForaDaCanonica(parametrosIniciais, iniciais)) {
      void this.router.navigate([], {
        relativeTo: this.route,
        queryParams: filtrosParaUrl(iniciais),
        replaceUrl: true,
      });
    }

    // Voltar/avançar do navegador: a URL é a fonte dos filtros estruturados. O eco da própria navegação é
    // ignorado pela chave (o texto, que não vive na URL, continua na memória — D196).
    this.route.queryParamMap.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((params) => {
      const daUrl = lerFiltrosDaUrl(params);
      const chave = chaveDaUrl(daUrl);
      if (chave === this.urlAtual) return;
      this.urlAtual = chave;
      this.filtros = { ...daUrl, texto: this.filtros.texto };
      this.errosFiltros = {};
      this.aplicarFiltrosAoFormulario(this.filtros);
      this.carregar();
    });

    this.carregar();
  }

  ngOnDestroy(): void {
    document.removeEventListener("keydown", this.aoTeclarRapido);
  }

  /** Linhas da lista: transferências consolidadas em uma linha e lançamentos simples um por linha (RF-03). */
  get linhas(): LinhaLancamento[] {
    return agruparLancamentos(this.lancamentos);
  }

  /** Tipos oferecidos: a transferência/o ajuste em edição é a única opção; lançamento comum não muda de recurso. */
  get tiposDisponiveis(): readonly TipoLancamentoFinanceiro[] {
    if (this.transferenciaEditando) return ["TRANSFERENCIA"];
    if (this.lancamentoEditando) {
      return this.lancamentoEditando.tipo === "AJUSTE" ? ["AJUSTE"] : TIPOS_LANCAMENTO;
    }
    // O rápido (F1-T09) cria só receita/despesa; transferência/ajuste ficam no formulário completo (D265).
    if (this.entradaRapida) return TIPOS_LANCAMENTO;
    return TIPOS_LANCAMENTO_FINANCEIRO;
  }

  /** O formulário está no modo transferência (F1-T04). */
  get ehTransferencia(): boolean {
    return this.form.controls.tipo.value === "TRANSFERENCIA";
  }

  /** O formulário está no modo ajuste de saldo (F1-T07). */
  get ehAjuste(): boolean {
    return this.form.controls.tipo.value === "AJUSTE";
  }

  /**
   * Resumo do que está carregado (a API não devolve total) na ordem do servidor; transferência conta como uma
   * linha (D134). Com `temMais`, o texto deixa claro que há mais páginas — nunca sugere um total que não foi lido.
   */
  get resumoLancamentos(): string {
    const linhas = this.linhas;
    const total = linhas.length;
    const pagos = linhas.filter((linha) => this.estaPago(linha)).length;
    const pendentes = total - pagos;
    const rotuloTotal = total === 1 ? "lançamento carregado" : "lançamentos carregados";
    return `${total} ${rotuloTotal} · ${pagos} ${pagos === 1 ? "pago" : "pagos"} · ${pendentes} ${
      pendentes === 1 ? "pendente" : "pendentes"
    }`;
  }

  /** `true` quando a barra tem filtros aplicados (inclusive o texto em memória). */
  get temFiltrosAtivos(): boolean {
    return filtrosAtivos(this.filtros);
  }

  /** Erro do par de datas: o campo `ate` explica e o envio é bloqueado antes da API. */
  get periodoInvalido(): boolean {
    const de = this.filtrosForm.controls.de.value;
    const ate = this.filtrosForm.controls.ate.value;
    return de !== null && ate !== null && dataApiValida(de) && dataApiValida(ate) && de > ate;
  }

  get erroFiltroDe(): string | null {
    const servidor = this.erroDoFiltro("de");
    if (servidor) return servidor;
    const controle = this.filtrosForm.controls.de;
    if (!controle.touched || !controle.invalid) return null;
    return "Data inválida.";
  }

  get erroFiltroAte(): string | null {
    const servidor = this.erroDoFiltro("ate");
    if (servidor) return servidor;
    if (this.periodoInvalido) return "A data final deve ser igual ou posterior à inicial.";
    const controle = this.filtrosForm.controls.ate;
    if (!controle.touched || !controle.invalid) return null;
    return "Data inválida.";
  }

  get erroFiltroTexto(): string | null {
    const servidor = this.erroDoFiltro("texto");
    if (servidor) return servidor;
    const controle = this.filtrosForm.controls.texto;
    return controle.touched && controle.hasError("maxlength")
      ? `A busca deve ter até ${MAX_TEXTO_BUSCA} caracteres.`
      : null;
  }

  get filtroDeInvalido(): boolean {
    const controle = this.filtrosForm.controls.de;
    return (controle.invalid && controle.touched) || !!this.erroDoFiltro("de");
  }

  get filtroAteInvalido(): boolean {
    const controle = this.filtrosForm.controls.ate;
    return (controle.invalid && controle.touched) || this.periodoInvalido || !!this.erroDoFiltro("ate");
  }

  get filtroTextoInvalido(): boolean {
    const controle = this.filtrosForm.controls.texto;
    return (controle.invalid && controle.touched) || !!this.erroDoFiltro("texto");
  }

  /** Lançamentos simples carregados que podem entrar no lote (transferência e ajuste têm rota própria). */
  get lancamentosSelecionaveis(): LancamentoFinanceiro[] {
    return this.lancamentos.filter(podeEntrarNoLote);
  }

  get quantidadeSelecionada(): number {
    return this.selecionados.size;
  }

  get todosSelecionados(): boolean {
    const elegiveis = this.lancamentosSelecionaveis;
    return elegiveis.length > 0 && elegiveis.every((lancamento) => this.selecionados.has(lancamento.id));
  }

  get selecaoParcial(): boolean {
    return this.quantidadeSelecionada > 0 && !this.todosSelecionados;
  }

  /** Teto do contrato: uma ação em lote aceita 1..100 itens. */
  get limiteSelecaoAtingido(): boolean {
    return this.quantidadeSelecionada >= 100;
  }

  /** Naturezas presentes na seleção; a mudança de categoria exige uma só (RF-09/RN-071). */
  get naturezasSelecionadas(): readonly ("RECEITA" | "DESPESA")[] {
    const naturezas = new Set<"RECEITA" | "DESPESA">();
    for (const lancamento of this.lancamentos) {
      if (this.selecionados.has(lancamento.id) && (lancamento.tipo === "RECEITA" || lancamento.tipo === "DESPESA")) {
        naturezas.add(lancamento.tipo);
      }
    }
    return Array.from(naturezas);
  }

  get podeMudarCategoriaEmLote(): boolean {
    return this.quantidadeSelecionada > 0 && this.naturezasSelecionadas.length === 1;
  }

  /** Categorias ativas da natureza da seleção (o servidor ainda valida a de cada lançamento). */
  get categoriasParaLote(): CategoriaFinanceira[] {
    const naturezas = this.naturezasSelecionadas;
    if (naturezas.length !== 1) return [];
    return this.categorias.filter((categoria) => !categoria.arquivada && categoria.natureza === naturezas[0]);
  }

  get erroPagoEmLote(): string | null {
    const servidor = this.errosLote["pagoEm"];
    if (servidor) return servidor;
    const controle = this.loteForm.controls.pagoEm;
    if (!controle.touched || !controle.invalid) return null;
    return "Data do pagamento inválida.";
  }

  get pagoEmLoteInvalida(): boolean {
    const controle = this.loteForm.controls.pagoEm;
    return (controle.invalid && controle.touched) || !!this.errosLote["pagoEm"];
  }

  get erroCategoriaLote(): string | null {
    return this.errosLote["categoriaId"] ?? null;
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
   * (RF-09/RN-070/RN-071). Raízes e filhas são aceitas; a pai só aparece como caminho no rótulo. A transferência e o
   * ajuste não têm categoria (RN-022/RF-014.2), então a lista fica vazia nesses modos.
   */
  get categoriasDisponiveis(): CategoriaFinanceira[] {
    if (this.ehTransferencia || this.ehAjuste) return [];
    const tipo = this.form.controls.tipo.value;
    const atual = this.lancamentoEditando?.categoriaId ?? null;
    return this.categorias.filter(
      (categoria) => categoria.natureza === tipo && (!categoria.arquivada || categoria.id === atual),
    );
  }

  /** Rótulo da direção do ajuste na tela e no histórico (RF-014.1). */
  rotuloDaDirecaoAjuste(direcao: DirecaoAjuste | null): string {
    return direcao === "NEGATIVO" ? "Saída" : "Entrada";
  }

  /** Rótulo da opção no select de direção (entrada soma, saída subtrai). */
  rotuloDaOpcaoDirecao(direcao: DirecaoAjuste): string {
    return direcao === "NEGATIVO" ? "Saída (subtrai do saldo)" : "Entrada (soma ao saldo)";
  }

  /** Prévia do valor: assinada pelo tipo (ou pela direção do ajuste); neutra na transferência. */
  get valorPreview(): string | null {
    const valor = this.form.controls.valorCentavos.value;
    if (valor === null || !Number.isSafeInteger(valor) || valor <= 0) return null;
    try {
      const formatado = formatarCentavos(valor, this.moeda);
      if (this.ehTransferencia) return formatado;
      const positivo = this.ehAjuste
        ? this.form.controls.direcaoAjuste.value === "POSITIVO"
        : this.form.controls.tipo.value === "RECEITA";
      return `${positivo ? "+" : "-"} ${formatado}`;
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
   * Aviso de RN-014: lançamento/ajuste anterior à `dataSaldoInicial` da conta é aceito e não entra no saldo (F1-T05).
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
    const registro = this.ehAjuste ? "O ajuste" : "O lançamento";
    return `Esta data é anterior ao saldo inicial da conta (${formatada}). ${registro} é aceito, mas não entra no saldo.`;
  }

  get erroTipo(): string | null {
    return this.erroDoServidor("tipo");
  }

  get erroDirecao(): string | null {
    const servidor = this.erroDoServidor("direcao");
    if (servidor) return servidor;

    const controle = this.form.controls.direcaoAjuste;
    if (!controle.touched || !controle.invalid) return null;
    return "Escolha a direção do ajuste (entrada ou saída).";
  }

  get direcaoInvalida(): boolean {
    const controle = this.form.controls.direcaoAjuste;
    return (controle.invalid && controle.touched) || !!this.erroDoServidor("direcao");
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
    if (controle.hasError("required")) {
      return this.ehAjuste ? "Informe a data do ajuste." : "Informe a data do lançamento.";
    }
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
    if (this.ehTransferencia || this.ehAjuste) return null;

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

  /** Valor com o sinal de exibição do tipo/direção; a transferência e o ajuste sem direção são neutros. */
  formatarValor(lancamento: LancamentoFinanceiro): string {
    try {
      const formatado = formatarCentavos(lancamento.valorCentavos, lancamento.moeda);
      if (lancamento.tipo === "TRANSFERENCIA") return formatado;
      if (lancamento.tipo === "AJUSTE") {
        if (lancamento.direcaoAjuste === null) return formatado;
        return `${lancamento.direcaoAjuste === "NEGATIVO" ? "-" : "+"} ${formatado}`;
      }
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
    if (lancamento.tipo === "AJUSTE") return "Sem categoria";
    const categoria = this.categoriaDoLancamento(lancamento);
    return categoria ? this.caminhoDaCategoria(categoria) : "—";
  }

  /** Rótulo do tipo na lista; no ajuste, a direção é parte do nome (entrada/saída) ou fica neutro se nula. */
  rotuloDoLancamento(lancamento: LancamentoFinanceiro): string {
    if (lancamento.tipo !== "AJUSTE") return this.rotuloDoTipo(lancamento.tipo);
    if (lancamento.direcaoAjuste === null) return "Ajuste de saldo";
    return `Ajuste de ${lancamento.direcaoAjuste === "NEGATIVO" ? "saída" : "entrada"}`;
  }

  /** Nome genérico do registro nos nomes acessíveis ("ajuste" ou "lançamento"). */
  nomeDoRegistro(lancamento: LancamentoFinanceiro): string {
    return lancamento.tipo === "AJUSTE" ? "ajuste" : "lançamento";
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

  /**
   * Histórico da linha consolidada exige `grupoId` e ao menos uma perna carregada. A perna sem grupo não tem como
   * escolher a trilha e o botão fica desabilitado (antes era um botão vivo que não fazia nada).
   */
  podeVerHistoricoDaTransferencia(transferencia: TransferenciaConsolidada): boolean {
    return (
      transferencia.grupoId !== null &&
      this.lancamentos.some((lancamento) => lancamento.grupoTransferenciaId === transferencia.grupoId)
    );
  }

  /** Nome acessível do "Histórico" da transferência, inclusive quando indisponível (WCAG 2.5.3/4.1.2). */
  rotuloHistoricoDaTransferencia(transferencia: TransferenciaConsolidada): string {
    if (!this.podeVerHistoricoDaTransferencia(transferencia)) {
      return "Histórico indisponível: transferência sem grupo";
    }
    return `Ver histórico da transferência ${this.rotuloDaTransferencia(transferencia)}`;
  }

  // ------------------------------------------------------------------ filtros

  /** Aplica a barra de filtros, atualiza a URL (sem o texto) e recarrega a primeira página. */
  aplicarFiltros(): void {
    if (this.acoesBloqueadas) return;

    this.filtrosForm.markAllAsTouched();
    if (this.filtrosForm.invalid || this.periodoInvalido) {
      this.erro = "Confira os filtros destacados.";
      this.focarPrimeiroFiltroInvalido();
      return;
    }

    const filtros = filtrosDoFormulario(this.filtrosForm.getRawValue());
    this.erro = null;
    this.feedback = null;
    this.errosFiltros = {};
    this.selecionados.clear();
    this.confirmandoExclusaoLote = false;
    this.filtros = filtros;

    const chave = chaveDaUrl(filtros);
    if (chave !== this.urlAtual) {
      this.urlAtual = chave;
      void this.router.navigate([], {
        relativeTo: this.route,
        queryParams: filtrosParaUrl(filtros),
      });
    }
    this.carregar();
  }

  /** Limpa a barra, a URL e volta à primeira página sem filtros. */
  limparFiltros(): void {
    if (this.acoesBloqueadas) return;

    this.filtros = FILTROS_VAZIOS;
    this.aplicarFiltrosAoFormulario(FILTROS_VAZIOS);
    this.erro = null;
    this.feedback = null;
    this.errosFiltros = {};
    this.selecionados.clear();
    this.confirmandoExclusaoLote = false;

    const chave = chaveDaUrl(FILTROS_VAZIOS);
    if (chave !== this.urlAtual) {
      this.urlAtual = chave;
      void this.router.navigate([], { relativeTo: this.route, queryParams: {} });
    }
    this.carregar();
  }

  private aplicarFiltrosAoFormulario(filtros: FiltrosLancamentos): void {
    this.filtrosForm.reset(filtrosParaFormulario(filtros), { emitEvent: false });
  }

  private focarPrimeiroFiltroInvalido(): void {
    if (this.filtrosForm.controls.de.invalid) {
      this.filtroDe?.focar();
      return;
    }
    if (this.filtrosForm.controls.ate.invalid || this.periodoInvalido) {
      this.filtroAte?.focar();
      return;
    }
    if (this.filtrosForm.controls.texto.invalid) {
      this.filtroTexto?.nativeElement.focus();
    }
  }

  // ------------------------------------------------------------------ lançamento rápido (F1-T09)

  /**
   * `true` quando o rápido pode agir: sem operação em voo/recarga, sem edição, sem **rascunho** de transferência ou
   * ajuste no formulário e sem o diálogo de histórico aberto. É a mesma condição do atalho e do botão da tela.
   */
  get lancamentoRapidoDisponivel(): boolean {
    return (
      !this.acoesBloqueadas &&
      !this.lancamentoEditando &&
      !this.transferenciaEditando &&
      !this.ehTransferencia &&
      !this.ehAjuste &&
      !this.historicoAberto
    );
  }

  /**
   * Prepara o formulário para o lançamento rápido: despesa, data de hoje, pendente, conta/categoria lembradas em
   * memória e foco na descrição. Reusa o formulário/validação/idempotência da tela; não cria recurso nem contrato.
   *
   * Não age durante uma edição, com um rascunho de transferência/ajuste no formulário (para não descartar o que está
   * sendo preenchido), com operação em voo ou com o diálogo de histórico aberto.
   *
   * @returns `true` quando o rápido foi preparado; o atalho só consome o evento (`preventDefault`) nesse caso.
   */
  iniciarLancamentoRapido(): boolean {
    if (!this.lancamentoRapidoDisponivel) return false;
    this.aplicarLancamentoRapido();
    return true;
  }

  /** Sai do rápido sem perder o que foi digitado: devolve o seletor completo (transferência/ajuste). */
  sairDoLancamentoRapido(): void {
    this.entradaRapida = false;
    // A saída explícita cancela um `?novo=1` que ainda não foi aplicado (ex.: 1ª carga falhou): a próxima recarga
    // não deve reabrir o rápido por cima da escolha da pessoa (D269).
    this.preparoRapidoPendente = false;
    this.campoTipo?.nativeElement.focus();
  }

  /**
   * `Alt+N` (tecla física N) prepara o rápido. Ignora modificadores extras, campos editáveis (para não capturar
   * `Option+N`/a digitação) e eventos já tratados; o evento só é consumido quando o rápido realmente age, para não
   * bloquear o atalho do navegador/leitor de tela em edição, com rascunho de transferência/ajuste ou em operação.
   */
  aoTeclarAtalhoRapido(evento: KeyboardEvent): void {
    if (evento.defaultPrevented || evento.repeat) return;
    if (!evento.altKey || evento.ctrlKey || evento.metaKey || evento.shiftKey) return;
    if (evento.code !== "KeyN") return;
    const alvo = evento.target;
    if (
      alvo instanceof HTMLElement &&
      (alvo.isContentEditable || alvo.tagName === "INPUT" || alvo.tagName === "TEXTAREA" || alvo.tagName === "SELECT")
    ) {
      return;
    }
    if (!this.iniciarLancamentoRapido()) return;
    evento.preventDefault();
  }

  private aplicarLancamentoRapido(): void {
    const contaId = this.contaPadraoLancamentoRapido();
    const categoriaId = this.categoriaPadraoLancamentoRapido("DESPESA");

    this.form.controls.tipo.enable({ emitEvent: false });
    this.form.reset(
      {
        tipo: "DESPESA",
        direcaoAjuste: "POSITIVO",
        descricao: "",
        valorCentavos: null,
        data: dataHojeApi(),
        pago: false,
        pagoEm: null,
        contaId,
        contaDestinoId: null,
        categoriaId,
        observacao: "",
      },
      { emitEvent: false },
    );
    this.aplicarTipo("DESPESA");
    this.aplicarStatusPago(false);
    this.erro = null;
    this.errosServidor = {};
    this.feedback = null;
    this.entradaRapida = true;
    this.focarDescricaoRapida();
  }

  /**
   * Aplica o `?novo=1` pendente uma única vez, depois da primeira carga (com as listas de conta/categoria). Se a
   * carga falhou/atrasou e a pessoa começou a preencher o formulário, o preparo é **descartado sem resetar nada**
   * (nem roubar o foco): o `?novo=1` não apaga rascunho, como o atalho na edição (RF-090.1/D269).
   */
  private aplicarPreparoRapidoPendente(): void {
    if (!this.preparoRapidoPendente) return;
    this.preparoRapidoPendente = false;
    if (this.form.dirty || this.lancamentoEditando || this.transferenciaEditando) return;
    this.aplicarLancamentoRapido();
  }

  private focarDescricaoRapida(): void {
    if (this.campoDescricao) {
      this.campoDescricao.nativeElement.focus();
      return;
    }
    this.focoPendenteNaDescricao = true;
  }

  /** Conta padrão do rápido: a última ativa usada ou, sem memória, a única conta ativa; senão, vazia. */
  private contaPadraoLancamentoRapido(): number | null {
    const ativas = this.contasAtivas;
    if (this.ultimaContaId !== null && ativas.some((conta) => conta.id === this.ultimaContaId)) {
      return this.ultimaContaId;
    }
    return ativas.length === 1 ? ativas[0].id : null;
  }

  /** Categoria padrão: a última da mesma natureza, se ainda ativa e compatível (RN-070/RN-071); senão, vazia. */
  private categoriaPadraoLancamentoRapido(tipo: "RECEITA" | "DESPESA"): number | null {
    const id = this.ultimasCategorias[tipo];
    if (id === undefined) return null;
    const categoria = this.categorias.find((item) => item.id === id);
    return categoria && !categoria.arquivada && categoria.natureza === tipo ? id : null;
  }

  /** Lembra conta/categoria da última criação simples bem-sucedida (só memória do componente — W4). */
  private lembrarUsoRapido(dados: LancamentoFinanceiroCriacao): void {
    this.ultimaContaId = dados.contaId;
    this.ultimasCategorias[dados.tipo] = dados.categoriaId;
  }

  /** Limpa a memória do rápido no 401 (W4): nenhuma referência financeira sobrevive à sessão. */
  private esquecerMemoriaRapida(): void {
    this.ultimaContaId = null;
    delete this.ultimasCategorias.RECEITA;
    delete this.ultimasCategorias.DESPESA;
  }

  // ------------------------------------------------------------------ seleção e lote

  estaSelecionado(lancamento: LancamentoFinanceiro): boolean {
    return this.selecionados.has(lancamento.id);
  }

  /** Transferência (unidade em par) e ajuste (rota própria) não entram no lote; o teto de 100 bloqueia novas. */
  selecaoDesabilitada(lancamento: LancamentoFinanceiro): boolean {
    return (
      this.acoesBloqueadas ||
      !podeEntrarNoLote(lancamento) ||
      (this.limiteSelecaoAtingido && !this.selecionados.has(lancamento.id))
    );
  }

  alternarSelecao(lancamento: LancamentoFinanceiro): void {
    if (this.selecaoDesabilitada(lancamento)) return;
    if (this.selecionados.has(lancamento.id)) {
      this.selecionados.delete(lancamento.id);
    } else {
      this.selecionados.add(lancamento.id);
    }
    this.atualizarEstadoCategoriaLote();
  }

  /** Seleciona no máximo 100 lançamentos simples e avisa quando a página tem mais do que o teto. */
  alternarTodos(evento: Event): void {
    if (this.acoesBloqueadas) return;
    const marcar = (evento.target as HTMLInputElement).checked;
    if (!marcar) {
      this.selecionados.clear();
      this.atualizarEstadoCategoriaLote();
      return;
    }

    for (const lancamento of this.lancamentosSelecionaveis) {
      if (this.selecionados.size >= 100) break;
      this.selecionados.add(lancamento.id);
    }
    this.atualizarEstadoCategoriaLote();
    if (this.lancamentosSelecionaveis.length > 100) {
      this.erro = "Você pode selecionar até 100 lançamentos por ação em lote.";
    }
  }

  limparSelecao(): void {
    this.selecionados.clear();
    this.confirmandoExclusaoLote = false;
    this.atualizarEstadoCategoriaLote();
  }

  /**
   * A mudança de categoria só é oferecida para uma natureza; com naturezas mistas (ou nenhuma seleção) o controle
   * fica desabilitado e sem valor. Feito no `FormControl` — o atributo `disabled` do template brigaria com o
   * `formControlName` (Angular reativa o controle).
   */
  private atualizarEstadoCategoriaLote(): void {
    const controle = this.loteForm.controls.categoriaId;
    if (this.podeMudarCategoriaEmLote) {
      controle.enable({ emitEvent: false });
      return;
    }
    if (controle.enabled) {
      controle.setValue(null, { emitEvent: false });
      controle.disable({ emitEvent: false });
    }
  }

  itensSelecionados(): { id: number; versao: number }[] {
    return this.lancamentos
      .filter((lancamento) => podeEntrarNoLote(lancamento) && this.selecionados.has(lancamento.id))
      .map((lancamento) => ({ id: lancamento.id, versao: lancamento.versao }));
  }

  marcarPagoEmLote(): void {
    if (this.acoesBloqueadas || this.quantidadeSelecionada === 0) return;

    const pagoEm = this.loteForm.controls.pagoEm.value;
    this.loteForm.controls.pagoEm.markAsTouched();
    if (pagoEm === null || !dataApiValida(pagoEm)) {
      this.erro = "Informe uma data de pagamento válida.";
      this.lotePagoEm?.focar();
      return;
    }

    this.executarLote(
      { acao: "MARCAR_PAGO", pagoEm, itens: this.itensSelecionados() },
      (afetados) =>
        `${afetados} ${afetados === 1 ? "lançamento marcado como pago" : "lançamentos marcados como pagos"}.`,
    );
  }

  marcarPendenteEmLote(): void {
    if (this.acoesBloqueadas || this.quantidadeSelecionada === 0) return;
    this.executarLote(
      { acao: "MARCAR_PENDENTE", itens: this.itensSelecionados() },
      (afetados) =>
        `${afetados} ${afetados === 1 ? "lançamento marcado como pendente" : "lançamentos marcados como pendentes"}.`,
    );
  }

  mudarCategoriaEmLote(): void {
    if (this.acoesBloqueadas || this.quantidadeSelecionada === 0) return;
    if (!this.podeMudarCategoriaEmLote) {
      this.erro = "Selecione lançamentos de uma única natureza para mudar a categoria.";
      return;
    }

    const categoriaId = this.loteForm.controls.categoriaId.value;
    this.loteForm.controls.categoriaId.markAsTouched();
    if (categoriaId === null) {
      this.errosLote = { categoriaId: "Escolha a categoria." };
      this.loteCategoria?.nativeElement.focus();
      return;
    }

    this.executarLote(
      { acao: "MUDAR_CATEGORIA", categoriaId, itens: this.itensSelecionados() },
      (afetados) =>
        `${afetados} ${afetados === 1 ? "lançamento teve a categoria alterada" : "lançamentos tiveram a categoria alterada"}.`,
    );
  }

  pedirExclusaoLote(): void {
    if (this.acoesBloqueadas || this.quantidadeSelecionada === 0) return;
    this.focoPendenteNaConfirmacaoLote = true;
    this.confirmandoExclusaoLote = true;
  }

  cancelarExclusaoLote(): void {
    this.confirmandoExclusaoLote = false;
    this.focoPendenteNoExcluirLote = true;
  }

  excluirEmLote(): void {
    if (this.acoesBloqueadas || !this.confirmandoExclusaoLote || this.quantidadeSelecionada === 0) return;
    this.executarLote({ acao: "EXCLUIR", itens: this.itensSelecionados() }, (afetados) =>
      afetados === 1 ? "Lançamento excluído." : `${afetados} lançamentos excluídos.`,
    );
  }

  /**
   * Executa a ação atômica e recarrega a primeira página: a resposta só traz `afetados`, e a versão de cada item
   * muda (D189). Em 409/404 a seleção é descartada e a lista recarregada; em 429 a seleção é mantida para a
   * retentativa.
   */
  private executarLote(dados: AcaoLoteLancamentoRequest, mensagem: (afetados: number) => string): void {
    if (dados.itens.length === 0 || dados.itens.length > 100) return;

    this.ocupado = true;
    this.erro = null;
    this.feedback = null;
    this.errosLote = {};
    this.errosServidor = {};

    this.lancamentoService
      .acoesEmLote(dados)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (resposta) => {
          this.ocupado = false;
          this.selecionados.clear();
          this.confirmandoExclusaoLote = false;
          this.errosLote = {};
          this.feedback = mensagem(resposta.afetados);
          this.tituloLista?.nativeElement.focus();
          this.carregar();
        },
        error: (erro: HttpErrorResponse) => this.tratarErroDoLote(erro),
      });
  }

  private tratarErroDoLote(erro: HttpErrorResponse): void {
    if (erro.status === 401) {
      this.tratarNaoAutenticado(erro);
      return;
    }
    this.ocupado = false;
    this.confirmandoExclusaoLote = false;
    this.focoPendenteNaConfirmacaoLote = false;

    const problema = traduzirErroApi(erro);
    this.erro = this.mensagemComRetry(erro, problema.mensagem);

    if (erro.status === 409 || erro.status === 404) {
      this.selecionados.clear();
      // `carregar` zera `errosLote` no início; o mapa do erro é gravado **depois** da recarga para o campo
      // `errors[categoriaId]` continuar disponível na decisão de foco e no componente (D200).
      this.carregar(true);
    }
    this.errosLote = problema.campos;

    if (this.erroDoLote("categoriaId")) {
      this.loteCategoria?.nativeElement.focus();
      return;
    }
    if (this.erroDoLote("pagoEm")) {
      this.lotePagoEm?.focar();
      return;
    }
    this.focarAvisoDeErro();
  }

  /**
   * 429 do módulo traz `Retry-After` exposto no CORS; mostrar os segundos ajuda a retentativa. O header vem do
   * servidor, mas é entrada externa: só um número finito entre 0 e 3600 é exibido (A4).
   */
  private mensagemComRetry(erro: HttpErrorResponse, mensagem: string): string {
    if (erro.status !== 429) return mensagem;
    const bruto = erro.headers?.get("Retry-After");
    if (!bruto) return mensagem;
    const segundos = Number(bruto);
    if (!Number.isFinite(segundos)) return mensagem;
    const limitado = Math.min(3600, Math.max(0, Math.trunc(segundos)));
    return `${mensagem} Aguarde ${limitado} segundo(s).`;
  }

  // ------------------------------------------------------------------ histórico

  /** Pernas disponíveis no diálogo (transferência tem uma trilha por perna; a tela abre a de saída). */
  get pernasDoHistorico(): LancamentoFinanceiro[] {
    const atual = this.historicoLancamento;
    if (!atual) return [];
    if (atual.tipo !== "TRANSFERENCIA" || atual.grupoTransferenciaId === null) return [atual];
    const pernas = this.lancamentos.filter(
      (lancamento) => lancamento.grupoTransferenciaId === atual.grupoTransferenciaId,
    );
    return pernas.length > 0 ? pernas : [atual];
  }

  abrirHistorico(lancamento: LancamentoFinanceiro, evento?: Event): void {
    if (this.acoesBloqueadas && !this.historicoAberto) return;
    this.historicoGatilho =
      evento?.currentTarget instanceof HTMLElement
        ? evento.currentTarget
        : document.activeElement instanceof HTMLElement
          ? document.activeElement
          : null;
    this.historicoAberto = true;
    this.historicoLancamento = lancamento;
    this.focoPendenteNoHistorico = true;
    this.carregarHistorico(null);
  }

  /** Na linha consolidada, abre a perna de saída (ou a primeira disponível) e permite trocar no diálogo. */
  abrirHistoricoDaTransferencia(transferencia: TransferenciaConsolidada, evento?: Event): void {
    if (transferencia.grupoId === null) return;
    const pernas = this.lancamentos.filter(
      (lancamento) => lancamento.grupoTransferenciaId === transferencia.grupoId,
    );
    const perna = pernas.find((item) => item.direcaoTransferencia === "SAIDA") ?? pernas[0];
    if (!perna) return;
    this.abrirHistorico(perna, evento);
  }

  selecionarPernaHistorico(id: number): void {
    const perna = this.pernasDoHistorico.find((item) => item.id === id);
    if (!perna || perna.id === this.historicoLancamento?.id) return;
    this.historicoLancamento = perna;
    this.carregarHistorico(null);
  }

  trocarPernaHistorico(evento: Event): void {
    const id = Number((evento.target as HTMLSelectElement).value);
    if (Number.isSafeInteger(id)) this.selecionarPernaHistorico(id);
  }

  carregarHistorico(cursor: string | null): void {
    const lancamento = this.historicoLancamento;
    if (!lancamento) return;

    const geracao = ++this.geracaoHistorico;
    if (cursor === null) {
      this.historicoItens = [];
      this.historicoCursor = null;
      this.historicoTemMais = false;
      this.historicoCarregando = true;
      this.historicoErro = null;
    } else {
      this.historicoCarregandoMais = true;
      this.historicoErroCarregarMais = null;
    }

    this.lancamentoService
      .historico(lancamento.id, undefined, cursor)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (pagina) => {
          if (geracao !== this.geracaoHistorico) return;
          this.historicoCarregando = false;
          this.historicoCarregandoMais = false;
          this.historicoItens =
            cursor === null ? pagina.itens : this.mesclarEventos(this.historicoItens, pagina.itens);
          this.historicoCursor = pagina.proximoCursor;
          this.historicoTemMais = pagina.temMais;
        },
        error: (erro: HttpErrorResponse) => {
          if (geracao !== this.geracaoHistorico) return;
          if (erro.status === 401) {
            this.tratarNaoAutenticado(erro);
            return;
          }
          this.historicoCarregando = false;
          this.historicoCarregandoMais = false;
          const mensagem = traduzirErroApi(erro).mensagem;
          if (cursor === null) {
            this.historicoErro = mensagem;
          } else {
            this.historicoErroCarregarMais = mensagem;
          }
        },
      });
  }

  carregarMaisHistorico(): void {
    if (this.historicoCarregando || this.historicoCarregandoMais || !this.historicoTemMais) return;
    if (this.historicoCursor === null) return;
    this.carregarHistorico(this.historicoCursor);
  }

  fecharHistorico(): void {
    ++this.geracaoHistorico;
    this.historicoAberto = false;
    this.historicoLancamento = null;
    this.historicoItens = [];
    this.historicoCursor = null;
    this.historicoTemMais = false;
    this.historicoCarregando = false;
    this.historicoCarregandoMais = false;
    this.historicoErro = null;
    this.historicoErroCarregarMais = null;

    const gatilho = this.historicoGatilho;
    this.historicoGatilho = null;
    if (gatilho && gatilho.isConnected) {
      gatilho.focus();
    } else {
      this.tituloLista?.nativeElement.focus();
    }
  }

  /**
   * Queda para `Tab` quando o foco está fora do diálogo (ex.: `body` depois de uma remoção): o evento não passa pela
   * `<section>`, então o trap também escuta no documento.
   */
  @HostListener("document:keydown", ["$event"])
  aoTeclarForaDoHistorico(evento: KeyboardEvent): void {
    if (!this.historicoAberto) return;
    const dialogo = this.dialogoHistorico?.nativeElement;
    if (dialogo?.contains(document.activeElement)) return;
    this.aoTeclarHistorico(evento);
  }

  /**
   * `Escape` fecha e `Tab` circula dentro do diálogo (o foco não escapa para a tela de trás). O título focável
   * (`tabindex="-1"`) e o foco fora do diálogo contam como "antes do primeiro": `Shift+Tab` vai ao último e `Tab` ao
   * primeiro (D201/WCAG 2.4.3).
   */
  aoTeclarHistorico(evento: KeyboardEvent): void {
    if (!this.historicoAberto) return;
    if (evento.key === "Escape") {
      evento.preventDefault();
      this.fecharHistorico();
      return;
    }
    if (evento.key !== "Tab") return;

    const dialogo = this.dialogoHistorico?.nativeElement;
    if (!dialogo) return;
    const focaveis = Array.from(
      dialogo.querySelectorAll<HTMLElement>(
        'button:not([disabled]), [href], input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])',
      ),
    );
    if (focaveis.length === 0) return;

    const primeiro = focaveis[0];
    const ultimo = focaveis[focaveis.length - 1];
    const ativo = document.activeElement;
    const antesDoPrimeiro = !dialogo.contains(ativo) || ativo === this.tituloHistoricoAtual;
    if (evento.shiftKey && (antesDoPrimeiro || ativo === primeiro)) {
      evento.preventDefault();
      ultimo.focus();
    } else if (!evento.shiftKey && (antesDoPrimeiro || ativo === ultimo)) {
      evento.preventDefault();
      primeiro.focus();
    }
  }

  rotuloDaOperacao(operacao: string): string {
    return rotuloOperacao(operacao);
  }

  camposDoHistorico(evento: EventoHistoricoLancamento): CampoHistorico[] {
    return camposDoEvento(evento);
  }

  formatarOcorridoEm(evento: EventoHistoricoLancamento): string {
    return formatarDataHoraApi(evento.ocorridoEm) ?? evento.ocorridoEm;
  }

  rotuloDoAutor(evento: EventoHistoricoLancamento): string {
    if (evento.autorUsuarioId === null) return "Autor não disponível";
    if (this.usuarioId !== null && evento.autorUsuarioId === this.usuarioId) return "Você";
    return `Usuário #${evento.autorUsuarioId}`;
  }

  /** Moeda usada para formatar o valor do snapshot (a mais próxima do evento). */
  moedaDoEvento(evento: EventoHistoricoLancamento): string {
    const moeda = evento.antes?.["moeda"] ?? evento.depois?.["moeda"] ?? this.historicoLancamento?.moeda;
    if (typeof moeda !== "string") return "BRL";
    const normalizada = moeda.trim().toUpperCase();
    return /^[A-Z]{3}$/.test(normalizada) ? normalizada : "BRL";
  }

  /** Formata um valor cru do snapshot; campos desconhecidos viram texto e nenhum HTML é interpretado. */
  formatarValorHistorico(campo: string, valor: unknown, moeda: string): string {
    if (valor === null || valor === undefined || valor === "") return "—";

    switch (campo) {
      case "valorCentavos": {
        const centavos = typeof valor === "number" ? valor : Number(valor);
        if (!Number.isSafeInteger(centavos)) return String(valor);
        try {
          return formatarCentavos(centavos, moeda);
        } catch {
          return "—";
        }
      }
      case "data":
      case "pagoEm":
        return typeof valor === "string" ? formatarDataApi(valor) ?? valor : String(valor);
      case "contaId": {
        const id = typeof valor === "number" ? valor : Number(valor);
        const conta = this.contas.find((item) => item.id === id);
        return conta?.nome ?? `Conta #${String(valor)}`;
      }
      case "categoriaId": {
        const id = typeof valor === "number" ? valor : Number(valor);
        const categoria = this.categorias.find((item) => item.id === id);
        return categoria ? this.caminhoDaCategoria(categoria) : `Categoria #${String(valor)}`;
      }
      case "tipo":
        return this.rotuloDoTipo(String(valor));
      case "direcaoAjuste":
        return this.rotuloDaDirecaoAjuste(valor === "NEGATIVO" ? "NEGATIVO" : "POSITIVO");
      case "moeda":
        return String(valor);
      default:
        return String(valor);
    }
  }

  rotuloDaPerna(lancamento: LancamentoFinanceiro): string {
    const direcao = lancamento.direcaoTransferencia === "SAIDA" ? "Saída" : "Entrada";
    const conta = this.contas.find((item) => item.id === lancamento.contaId)?.nome ?? `Conta #${lancamento.contaId}`;
    return `${direcao} · ${conta}`;
  }

  private mesclarEventos(
    atuais: readonly EventoHistoricoLancamento[],
    novos: readonly EventoHistoricoLancamento[],
  ): EventoHistoricoLancamento[] {
    const vistos = new Set(atuais.map((evento) => evento.id));
    return [...atuais, ...novos.filter((evento) => !vistos.has(evento.id))];
  }

  // ------------------------------------------------------------------ carga

  carregar(preservarErro = false, descartarFiltroMorto = true): void {
    const geracao = ++this.geracaoCarga;
    this.carregando = true;
    this.carregandoMais = false;
    this.erroDeCarga = false;
    this.erroCarregarMais = null;
    this.proximoCursor = null;
    this.temMais = false;
    this.selecionados.clear();
    this.confirmandoExclusaoLote = false;
    this.errosLote = {};
    this.atualizarEstadoCategoriaLote();
    if (!preservarErro) {
      this.erro = null;
      this.errosFiltros = {};
    }

    forkJoin({
      consulta: this.lancamentoService.consultar(this.filtros, LIMITE_CONSULTA_LANCAMENTOS),
      contas: this.contaService.listar(true),
      categorias: this.categoriaService.listar(true),
    })
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: ({ consulta, contas, categorias }) => {
          if (geracao !== this.geracaoCarga) return;
          this.lancamentos = consulta.itens;
          this.proximoCursor = consulta.proximoCursor;
          this.temMais = consulta.temMais;
          this.contas = contas;
          this.categorias = categorias;
          this.carregando = false;
          this.aplicarFocoDoSalvamento();
          this.aplicarPreparoRapidoPendente();
        },
        error: (erro: HttpErrorResponse) => {
          if (geracao !== this.geracaoCarga) return;
          if (erro.status === 401) {
            this.tratarNaoAutenticado(erro);
            return;
          }
          this.carregando = false;
          // Link com conta/categoria que não existe mais: descarta o recorte, recarrega uma vez e avisa (CA4).
          if (descartarFiltroMorto && this.descartarFiltroMorto(erro)) return;
          this.erroDeCarga = true;
          this.errosFiltros = traduzirErroApi(erro).campos;
          // A recarga que segue um 409/404 não pode sobrescrever a mensagem da escrita que a motivou (D42).
          if (!preservarErro || this.erro === null) this.erro = traduzirErroApi(erro).mensagem;
          // Formulário e título continuam montados mesmo sem listas novas: o foco pendente do salvamento não
          // fica no `body` (WCAG 2.4.3).
          this.aplicarFocoDoSalvamento();
        },
      });
  }

  /**
   * 404 da consulta com `contaId`/`categoriaId` vindos do link: o recorte aponta para registro excluído (ou de outro
   * espaço), então descarta os dois, atualiza a URL com `replaceUrl` e recarrega **uma vez** com aviso (D176/web).
   *
   * A recarga passa `descartarFiltroMorto=false`: um segundo 404 é erro real e não vira laço.
   */
  private descartarFiltroMorto(erro: HttpErrorResponse): boolean {
    if (erro.status !== 404) return false;
    const conta = this.filtros.contaId !== null;
    const categoria = this.filtros.categoriaId !== null;
    if (!conta && !categoria) return false;

    const recorte = conta && categoria ? "conta e categoria" : conta ? "conta" : "categoria";
    const plural = conta && categoria ? "Os filtros" : "O filtro";
    const verbo = conta && categoria ? "não existem mais e foram descartados" : "não existe mais e foi descartado";
    this.filtros = { ...this.filtros, contaId: null, categoriaId: null };
    this.aplicarFiltrosAoFormulario(this.filtros);
    this.errosFiltros = {};
    this.urlAtual = chaveDaUrl(this.filtros);
    void this.router.navigate([], {
      relativeTo: this.route,
      queryParams: filtrosParaUrl(this.filtros),
      replaceUrl: true,
    });
    const aviso = `${plural} de ${recorte} do link ${verbo}. A lista foi recarregada sem esse recorte.`;
    // Uma escrita que motivou a recarga mantém a mensagem dela; o aviso do link é acrescentado (D42).
    this.erro = this.erro ? `${this.erro} ${aviso}` : aviso;
    this.carregar(true, false);
    return true;
  }

  /**
   * 401 em qualquer leitura: a sessão já caiu. A tela descarta lista/filtros/seleção/histórico e fecha o diálogo,
   * como as escritas fazem (W4); o `authInterceptor` continua responsável por limpar a sessão e navegar.
   */
  private tratarNaoAutenticado(erro: HttpErrorResponse): void {
    ++this.geracaoCarga;
    ++this.geracaoHistorico;
    this.lancamentos = [];
    this.contas = [];
    this.categorias = [];
    this.selecionados.clear();
    this.confirmandoExclusao = null;
    this.confirmandoExclusaoTransferencia = null;
    this.confirmandoExclusaoLote = false;
    this.errosLote = {};
    this.focoPendenteNaConfirmacao = false;
    this.focoPendenteNoExcluir = null;
    this.focoPendenteNaConfirmacaoTransferencia = false;
    this.focoPendenteNoExcluirTransferencia = null;
    this.focoPendenteNaConfirmacaoLote = false;
    this.focoPendenteNoExcluirLote = false;
    this.focoPendenteNoFormulario = false;
    this.focoPendenteNoAviso = false;
    this.lancamentoEditando = null;
    this.transferenciaEditando = null;
    this.chavePendente = null;
    this.entradaRapida = false;
    this.preparoRapidoPendente = false;
    this.focoPendenteNaDescricao = false;
    this.esquecerMemoriaRapida();
    this.resetarFormulario();

    this.historicoAberto = false;
    this.historicoLancamento = null;
    this.historicoItens = [];
    this.historicoCursor = null;
    this.historicoTemMais = false;
    this.historicoCarregando = false;
    this.historicoCarregandoMais = false;
    this.historicoErro = null;
    this.historicoErroCarregarMais = null;
    this.historicoGatilho = null;
    this.focoPendenteNoHistorico = false;

    this.carregando = false;
    this.carregandoMais = false;
    this.salvando = false;
    this.ocupado = false;
    this.erroDeCarga = false;
    this.erroCarregarMais = null;

    // A busca (texto em memória) e os filtros estruturados também saem: nada de recorte/descrição na tela depois do
    // 401 (W4). A URL e a navegação para o login continuam com o `authInterceptor`/guard.
    this.filtros = FILTROS_VAZIOS;
    this.aplicarFiltrosAoFormulario(FILTROS_VAZIOS);
    this.errosFiltros = {};
    this.urlAtual = chaveDaUrl(FILTROS_VAZIOS);

    this.erro = traduzirErroApi(erro).mensagem;
  }

  /** Carrega a próxima página com o cursor e anexa sem repetir ids (keyset pode repetir após edição concorrente). */
  carregarMais(): void {
    if (this.carregando || this.carregandoMais || !this.temMais || this.proximoCursor === null) return;

    const geracao = this.geracaoCarga;
    const cursor = this.proximoCursor;
    this.carregandoMais = true;
    this.erroCarregarMais = null;

    this.lancamentoService
      .consultar(this.filtros, LIMITE_CONSULTA_LANCAMENTOS, cursor)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (pagina) => {
          if (geracao !== this.geracaoCarga) return;
          this.carregandoMais = false;
          this.lancamentos = this.mesclarPaginas(this.lancamentos, pagina.itens);
          this.proximoCursor = pagina.proximoCursor;
          this.temMais = pagina.temMais;
        },
        error: (erro: HttpErrorResponse) => {
          if (geracao !== this.geracaoCarga) return;
          if (erro.status === 401) {
            this.tratarNaoAutenticado(erro);
            return;
          }
          this.carregandoMais = false;
          this.erroCarregarMais = traduzirErroApi(erro).mensagem;
        },
      });
  }

  private mesclarPaginas(
    atuais: readonly LancamentoFinanceiro[],
    novos: readonly LancamentoFinanceiro[],
  ): LancamentoFinanceiro[] {
    const vistos = new Set(atuais.map((lancamento) => lancamento.id));
    return [...atuais, ...novos.filter((lancamento) => !vistos.has(lancamento.id))];
  }

  salvar(): void {
    if (this.acoesBloqueadas) return;
    if (this.transferenciaEditando) {
      this.salvarEdicaoTransferencia();
      return;
    }
    if (this.lancamentoEditando?.tipo === "AJUSTE") {
      this.salvarEdicaoAjuste();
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
    if (this.ehAjuste) {
      this.salvarCriacaoAjuste();
      return;
    }
    this.salvarCriacao();
  }

  editar(lancamento: LancamentoFinanceiro): void {
    if (this.acoesBloqueadas || lancamento.tipo === "TRANSFERENCIA") return;

    this.transferenciaEditando = null;
    this.lancamentoEditando = lancamento;
    this.entradaRapida = false;
    this.confirmandoExclusao = null;
    this.confirmandoExclusaoTransferencia = null;
    this.erro = null;
    this.feedback = null;
    this.errosServidor = {};
    this.form.controls.tipo.enable({ emitEvent: false });
    this.form.reset({
      tipo: lancamento.tipo,
      direcaoAjuste: lancamento.direcaoAjuste ?? "POSITIVO",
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
    // O ajuste mantém o recurso: só a rota própria o edita e o tipo não vira receita/despesa (D233).
    if (lancamento.tipo === "AJUSTE") this.form.controls.tipo.disable({ emitEvent: false });
  }

  /** Edita a transferência como unidade: origem/destino/valor/data/`pagoEm`/descrição e o tipo travado (D136). */
  editarTransferencia(transferencia: TransferenciaConsolidada): void {
    if (this.acoesBloqueadas || !this.podeEditarTransferencia(transferencia)) return;
    if (transferencia.contaOrigemId === null || transferencia.contaDestinoId === null) return;

    this.lancamentoEditando = null;
    this.transferenciaEditando = transferencia;
    this.entradaRapida = false;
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
    if (lancamento.tipo === "AJUSTE") {
      this.executarAcao(lancamento, "Ajuste excluído.", (id) => this.ajusteService.excluir(id), true);
      return;
    }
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
        next: () => {
          this.lembrarUsoRapido(dados);
          this.concluirSalvamento("Lançamento criado.");
        },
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

  private salvarCriacaoAjuste(): void {
    const dados = this.dadosDoAjuste();
    if (!dados) return;

    this.salvando = true;
    this.erro = null;
    this.feedback = null;
    this.errosServidor = {};

    const chave = this.chaveDoEnvio(dados);
    this.ajusteService
      .criar(dados, chave)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => this.concluirSalvamento("Ajuste criado."),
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

  private salvarEdicaoAjuste(): void {
    const ajuste = this.lancamentoEditando;
    const dados = this.dadosDaAtualizacaoAjuste();
    if (!ajuste || !dados) return;

    this.salvando = true;
    this.erro = null;
    this.feedback = null;
    this.errosServidor = {};

    this.ajusteService
      .atualizar(ajuste.id, dados)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => this.concluirSalvamento("Ajuste atualizado."),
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
    // Um `?novo=1` que não chegou a ser aplicado (carga falhou e a pessoa digitou) não volta por cima da recarga que
    // segue o salvamento (D269).
    this.preparoRapidoPendente = false;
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
      this.esquecerMemoriaRapida();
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
    if (erro.status === 401) {
      this.tratarNaoAutenticado(erro);
      return;
    }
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
    if (erro.status === 401) {
      this.tratarNaoAutenticado(erro);
      return;
    }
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
    if (valores.tipo !== "RECEITA" && valores.tipo !== "DESPESA") return null;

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

  /**
   * Corpo do ajuste: direção, valor, data, `pagoEm`, conta, descrição e observação. Sem categoria (RF-014.2), sem
   * `moeda` (vem da conta) e sem ids de espaço/usuário. A magnitude é positiva; o sinal vem da direção.
   */
  private dadosDoAjuste(): AjusteSaldoCriacao | null {
    if (!this.validarFormulario()) return null;

    const valores = this.form.getRawValue();
    const valor = valores.valorCentavos;
    if (valor === null || !Number.isSafeInteger(valor) || valor <= 0 || valor > TETO_CENTAVOS) {
      this.invalidar("Confira os campos destacados.");
      return null;
    }
    if (valores.contaId === null) {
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
      direcao: valores.direcaoAjuste,
      descricao: valores.descricao.trim(),
      valorCentavos: valor,
      data: valores.data,
      pagoEm,
      contaId: valores.contaId,
      observacao: valores.observacao.trim() ? valores.observacao.trim() : null,
    };
  }

  private dadosDaAtualizacaoAjuste(): AjusteSaldoAtualizacao | null {
    const ajuste = this.lancamentoEditando;
    if (!ajuste) return null;

    const dados = this.dadosDoAjuste();
    if (!dados) return null;
    return { ...dados, versao: ajuste.versao };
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
   * Foco no primeiro campo com erro, na ordem da tela: tipo → direção do ajuste → descrição → valor → data →
   * pagamento → conta → destino → categoria → observação. Considera os campos válidos localmente mas marcados pelo
   * servidor (`errors[]`), que é o caso dos 422 da transferência/do ajuste (CA-web-9/D139).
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
    if (this.ehAjuste && (controles.direcaoAjuste.invalid || marcado("direcao"))) {
      this.campoDirecao?.nativeElement.focus();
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
    if (!this.ehTransferencia && !this.ehAjuste && (controles.categoriaId.invalid || marcado("categoriaId"))) {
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
    this.focarAvisoDeErro();
  }

  /** Foca o aviso de erro; se ele ainda não existe, o setter do `ViewChild` aplica o foco quando entra no DOM. */
  private focarAvisoDeErro(): void {
    if (this.avisoErro) {
      this.avisoErro.nativeElement.focus();
      return;
    }
    this.focoPendenteNoAviso = true;
  }

  private resetarFormulario(): void {
    this.entradaRapida = false;
    this.form.controls.tipo.enable({ emitEvent: false });
    this.form.reset({
      tipo: "DESPESA",
      direcaoAjuste: "POSITIVO",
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
   * Ajusta os validadores ao tipo escolhido: a transferência não tem categoria e exige a conta de destino,
   * diferente da origem (RN-022/D133); o ajuste não tem categoria nem destino (RF-014.2/D133); despesa/receita
   * seguem exigindo categoria.
   */
  private aplicarTipo(tipo: TipoLancamentoFinanceiro): void {
    const categoria = this.form.controls.categoriaId;
    const destino = this.form.controls.contaDestinoId;

    if (tipo === "TRANSFERENCIA") {
      categoria.clearValidators();
      categoria.setValue(null, { emitEvent: false });
      destino.setValidators([Validators.required, (controle: AbstractControl) => this.validarDestino(controle)]);
      destino.setValue(this.transferenciaEditando ? destino.value : null, { emitEvent: false });
    } else if (tipo === "AJUSTE") {
      categoria.clearValidators();
      categoria.setValue(null, { emitEvent: false });
      destino.clearValidators();
      destino.setValue(null, { emitEvent: false });
    } else {
      categoria.setValidators([Validators.required]);
      destino.clearValidators();
      destino.setValue(null, { emitEvent: false });
    }

    categoria.updateValueAndValidity({ emitEvent: false });
    destino.updateValueAndValidity({ emitEvent: false });
  }

  /**
   * Mantém a categoria coerente com o tipo (RN-070/RN-071): a de outra natureza — ou qualquer uma na transferência/
   * ajuste — é limpa. No rápido, o campo vazio então recebe a categoria lembrada daquela natureza (RF-090.5); o
   * formulário completo continua sem reaplicar padrão (a memória é do rápido — D264/D269).
   */
  private aplicarCategoriaDoTipo(tipo: TipoLancamentoFinanceiro): void {
    const categoria = this.form.controls.categoriaId;
    const atual = categoria.value;
    if (atual !== null) {
      const escolhida = this.categorias.find((item) => item.id === atual);
      if (tipo !== "TRANSFERENCIA" && escolhida && escolhida.natureza === tipo) return;
      categoria.setValue(null, { emitEvent: false });
    }
    if (!this.entradaRapida || this.lancamentoEditando || this.transferenciaEditando) return;
    if (tipo !== "RECEITA" && tipo !== "DESPESA") return;
    const padrao = this.categoriaPadraoLancamentoRapido(tipo);
    if (padrao !== null) categoria.setValue(padrao, { emitEvent: false });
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

  private erroDoLote(campo: string): string | null {
    return Object.prototype.hasOwnProperty.call(this.errosLote, campo) ? this.errosLote[campo] : null;
  }

  private erroDoFiltro(campo: string): string | null {
    return Object.prototype.hasOwnProperty.call(this.errosFiltros, campo) ? this.errosFiltros[campo] : null;
  }
}
