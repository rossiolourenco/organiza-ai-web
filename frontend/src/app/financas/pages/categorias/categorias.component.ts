import { HttpErrorResponse } from "@angular/common/http";
import { Component, DestroyRef, ElementRef, OnInit, QueryList, ViewChild, ViewChildren, inject } from "@angular/core";
import { takeUntilDestroyed } from "@angular/core/rxjs-interop";
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from "@angular/forms";
import { Observable } from "rxjs";

import { FinancasNavComponent } from "../../components/financas-nav/financas-nav.component";
import { chaveIdempotencia } from "../../dominio/idempotencia";
import { ProblemaApi, traduzirErroApi } from "../../dominio/problema-api";
import {
  CategoriaFinanceira,
  CategoriaFinanceiraAtualizacao,
  CategoriaFinanceiraCriacao,
  NATUREZAS_CATEGORIA,
  NaturezaCategoria,
} from "../../models/categoria-financeira";
import { CategoriaFinanceiraService } from "../../services/categoria-financeira.service";

/** Cor sugerida para uma categoria nova; o campo nativo de cor sempre devolve `#rrggbb`. */
const COR_PADRAO = "#2F6FED";

/** Cor aceita na exibição: só `#RRGGBB` (o mesmo contrato da API); qualquer outro valor cai no neutro. */
const COR_VALIDA = /^#[0-9A-Fa-f]{6}$/;

/**
 * Mesma regra da borda (RC-03 da F1-T02): ao menos uma letra/número e nenhum controle/invisível/`<`/`>`.
 *
 * A autoridade é o servidor; aqui é UX para o usuário não perder a viagem. Acentos e espaços continuam válidos.
 */
const NOME_VALIDO = /^(?=.*[\p{L}\p{N}])[^\p{Cc}\p{Cf}\p{Cs}\p{Co}<>]*$/u;

/** Limite de nome da API (`VARCHAR(60)`); o mesmo vale para os nomes padrão. */
const MAX_NOME = 60;

/**
 * Ícones oferecidos pela tela; a API aceita qualquer slug e o valor atual de uma categoria é preservado (D34).
 *
 * Os slugs seguem o catálogo do conjunto padrão (`CategoriasPadrao` no backend), para a tela não inventar
 * vocabulário diferente do que já está gravado nas 36 categorias iniciais.
 */
const ICONES = [
  { valor: "", rotulo: "Sem ícone" },
  { valor: "home", rotulo: "Moradia" },
  { valor: "utensils", rotulo: "Alimentação" },
  { valor: "car", rotulo: "Transporte" },
  { valor: "heart-pulse", rotulo: "Saúde" },
  { valor: "book-open", rotulo: "Educação" },
  { valor: "gamepad-2", rotulo: "Lazer" },
  { valor: "shopping-bag", rotulo: "Compras" },
  { valor: "briefcase", rotulo: "Trabalho" },
  { valor: "trending-up", rotulo: "Investimentos" },
  { valor: "tags", rotulo: "Outros" },
] as const;

interface FormularioCategoria {
  nome: FormControl<string>;
  natureza: FormControl<NaturezaCategoria>;
  categoriaPaiId: FormControl<number | null>;
  usarCor: FormControl<boolean>;
  cor: FormControl<string>;
  icone: FormControl<string>;
}

/** Raiz com as filhas na ordem do servidor (nome) e a contagem real por estado (o filtro só esconde, não apaga). */
interface RamoNaLista {
  raiz: CategoriaFinanceira;
  filhas: CategoriaFinanceira[];
  filhasAtivas: number;
  filhasArquivadas: number;
}

/** Seção por natureza; a ordem é sempre despesa → receita (`NATUREZAS_CATEGORIA`). */
interface SecaoNaLista {
  natureza: NaturezaCategoria;
  rotulo: string;
  ramos: RamoNaLista[];
}

/** Nível de uma categoria: natureza + pai (nulo = raiz). Usado no aviso de nome reservado (D64). */
interface NivelDaCategoria {
  natureza: NaturezaCategoria;
  categoriaPaiId: number | null;
}

/** Código estável do Problem Details; lido só para escolher o texto, nunca exibido. */
function codigoDoProblema(erro: HttpErrorResponse): string {
  const corpo: unknown = erro?.error;
  if (typeof corpo !== "object" || corpo === null) return "";
  const codigo = (corpo as ProblemaApi).code;
  return typeof codigo === "string" ? codigo : "";
}

/**
 * O servidor mandou uma `message` textual no Problem Details?
 *
 * O complemento do 409 de duplicidade só faz sentido em cima da mensagem de duplicidade do servidor; sem ela o
 * tradutor cai no texto genérico de 409 e duas frases se contradiriam.
 */
function temMensagemDoServidor(erro: HttpErrorResponse): boolean {
  const corpo: unknown = erro?.error;
  if (typeof corpo !== "object" || corpo === null) return false;
  const message = (corpo as ProblemaApi).message;
  return typeof message === "string" && /[\p{L}\p{N}]/u.test(message);
}

/**
 * Mesma comparação de nome que a API usa na unicidade: NFC + `strip`, **sensível a caixa**.
 *
 * Usada apenas para o aviso de "nome reservado por categoria arquivada" — nunca para decidir criação/edição,
 * que continuam tendo o servidor como autoridade.
 */
function nomeComparavel(nome: string): string {
  return nome.normalize("NFC").trim();
}

/**
 * Categorias financeiras no web (`/financas/categorias`, F1-T02-web).
 *
 * Lista as categorias do espaço em dois níveis (RN-070) agrupadas por natureza, cria raiz ou subcategoria com
 * `Idempotency-Key` por envio (RN-100), edita nome/cor/ícone com a `versao` lida (RN-103) e arquiva/desarquiva/
 * exclui pelo contrato da API. O espaço vem da sessão no servidor — nenhum id de espaço/usuário é enviado.
 *
 * Hierarquia, unicidade e natureza são decididas **no servidor**; a tela espelha as mesmas regras só para não
 * gastar uma viagem em erro previsível e para explicar o 409 `CATEGORIA_DUPLICADA` quando o nome está reservado
 * por uma categoria arquivada (D64).
 */
@Component({
  selector: "app-categorias-financeiras",
  standalone: true,
  imports: [ReactiveFormsModule, FinancasNavComponent],
  templateUrl: "./categorias.component.html",
  styleUrl: "./categorias.component.css",
})
export class CategoriasFinanceirasComponent implements OnInit {
  readonly naturezas = NATUREZAS_CATEGORIA;
  readonly rotulosNatureza: Record<NaturezaCategoria, string> = {
    DESPESA: "Despesa",
    RECEITA: "Receita",
  };

  categorias: CategoriaFinanceira[] = [];
  secoes: SecaoNaLista[] = [];
  /** Mostra as arquivadas por padrão: o nome continua reservado e precisa estar visível (D60/D64). */
  mostrarArquivadas = true;
  carregando = true;
  salvando = false;
  ocupado = false;
  erro: string | null = null;
  erroDeCarga = false;
  feedback: string | null = null;
  errosServidor: Record<string, string> = {};
  categoriaEditando: CategoriaFinanceira | null = null;
  confirmandoExclusao: number | null = null;

  @ViewChild("campoNome") private campoNome?: ElementRef<HTMLInputElement>;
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
   * Devolve o foco ao "Excluir" da mesma categoria quando a confirmação é cancelada (o botão focado é destruído).
   * Assim como o foco no "Confirmar", roda no setter da query, depois de o novo botão entrar no DOM.
   */
  @ViewChildren("excluirCategoria")
  private set botoesExcluir(refs: QueryList<ElementRef<HTMLButtonElement>>) {
    const categoriaId = this.focoPendenteNoExcluir;
    if (categoriaId === null) return;
    const alvo = refs.find((ref) => ref.nativeElement.id === `categoria-excluir-${categoriaId}`);
    if (!alvo) return;
    this.focoPendenteNoExcluir = null;
    alvo.nativeElement.focus();
  }

  readonly form = new FormGroup<FormularioCategoria>({
    nome: new FormControl("", {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(MAX_NOME), Validators.pattern(NOME_VALIDO)],
    }),
    natureza: new FormControl<NaturezaCategoria>("DESPESA", { nonNullable: true, validators: [Validators.required] }),
    categoriaPaiId: new FormControl<number | null>(null),
    usarCor: new FormControl(true, { nonNullable: true }),
    cor: new FormControl(COR_PADRAO, { nonNullable: true }),
    icone: new FormControl("", { nonNullable: true }),
  });

  /** Chave pendente do envio: reusa em retentativa do mesmo payload e renova quando os dados mudam (D29). */
  private chavePendente: { chave: string; impressao: string } | null = null;

  /** Pedido de foco pendente no "Confirmar" da exclusão, consumido pelo setter do `ViewChild`. */
  private focoPendenteNaConfirmacao = false;

  /** Categoria cujo "Excluir" deve receber o foco ao sair da confirmação, consumido pelo setter do `ViewChildren`. */
  private focoPendenteNoExcluir: number | null = null;

  /**
   * Foco no título do formulário depois da recarga que segue um salvamento: o botão de envio fica desabilitado
   * durante a operação e o foco cairia no `body` (WCAG 2.4.3). Só é aplicado quando a lista volta a carregar.
   */
  private focoPendenteNoFormulario = false;

  /** Descarta resposta de uma carga antiga quando outra já foi disparada (ex.: salvar e clicar em Atualizar). */
  private geracaoCarga = 0;

  private readonly destroyRef = inject(DestroyRef);

  constructor(private categoriaService: CategoriaFinanceiraService) {
    // Erro do servidor/exibição some assim que o usuário mexe no formulário.
    this.form.valueChanges.pipe(takeUntilDestroyed()).subscribe(() => {
      this.errosServidor = {};
      this.erro = null;
    });

    // O pai pertence a uma natureza: trocar a natureza limpa um pai que deixou de ser compatível.
    this.form.controls.natureza.valueChanges.pipe(takeUntilDestroyed()).subscribe((natureza) => {
      const paiId = this.form.controls.categoriaPaiId.value;
      if (paiId === null) return;
      const pai = this.categorias.find((categoria) => categoria.id === paiId);
      if (!pai || pai.natureza !== natureza) {
        this.form.controls.categoriaPaiId.setValue(null, { emitEvent: false });
      }
    });
  }

  ngOnInit(): void {
    this.carregar();
  }

  /** Categorias não arquivadas (raízes e filhas). */
  get ativas(): CategoriaFinanceira[] {
    return this.categorias.filter((categoria) => !categoria.arquivada);
  }

  /** Categorias arquivadas: mantêm o histórico, não são editáveis e podem ser desarquivadas/excluídas (RF-08). */
  get arquivadas(): CategoriaFinanceira[] {
    return this.categorias.filter((categoria) => categoria.arquivada);
  }

  /** Resumo do card da lista com plural correto em pt-BR. */
  get resumoCategorias(): string {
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

  /** Raiz da categoria em edição (nulo quando é raiz ou quando não há edição). */
  get paiDaEdicao(): CategoriaFinanceira | null {
    const edicao = this.categoriaEditando;
    if (!edicao || edicao.categoriaPaiId === null) return null;
    return this.categorias.find((categoria) => categoria.id === edicao.categoriaPaiId) ?? null;
  }

  /**
   * Raízes ativas da natureza escolhida que podem receber uma subcategoria (RF-10/RN-070).
   *
   * A pela metade do formulário é sempre uma raiz: a API recusa filha de filha (422 `NIVEL_CATEGORIA_INVALIDO`),
   * então a tela nunca oferece uma filha como pai.
   */
  get paisDisponiveis(): CategoriaFinanceira[] {
    const natureza = this.form.controls.natureza.value;
    return this.categorias.filter(
      (categoria) => categoria.categoriaPaiId === null && !categoria.arquivada && categoria.natureza === natureza,
    );
  }

  get iconesDisponiveis(): { valor: string; rotulo: string }[] {
    const atual = this.form.controls.icone.value;
    if (!atual || ICONES.some((icone) => icone.valor === atual)) return [...ICONES];
    return [...ICONES, { valor: atual, rotulo: `Ícone atual (${atual})` }];
  }

  get erroNome(): string | null {
    const servidor = this.erroDoServidor("nome");
    if (servidor) return servidor;

    const controle = this.form.controls.nome;
    if (!controle.touched) return null;
    if (controle.hasError("required")) return "Informe o nome da categoria.";
    if (controle.hasError("maxlength")) return `O nome deve ter até ${MAX_NOME} caracteres.`;
    if (controle.hasError("pattern")) {
      return "Use ao menos uma letra ou número e não use caracteres invisíveis, de controle, '<' ou '>'.";
    }
    return null;
  }

  get erroNatureza(): string | null {
    return this.erroDoServidor("natureza");
  }

  get erroPai(): string | null {
    return this.erroDoServidor("categoriaPaiId");
  }

  get erroCor(): string | null {
    return this.erroDoServidor("cor");
  }

  get erroIcone(): string | null {
    return this.erroDoServidor("icone");
  }

  rotuloDaNatureza(natureza: NaturezaCategoria | string): string {
    return this.rotulosNatureza[natureza as NaturezaCategoria] ?? natureza;
  }

  /** Rótulo acessível da lista de cada natureza (o mesmo texto aparece no título visível). */
  rotuloDaLista(natureza: NaturezaCategoria): string {
    return `Categorias de ${this.rotuloDaNatureza(natureza).toLowerCase()}`;
  }

  /**
   * Resumo das subcategorias da raiz, contando **todas** (ativas e arquivadas) — a API recusa excluir/arquivar uma
   * raiz com filha arquivada (RC-05), então a contagem não pode depender do filtro "Mostrar arquivadas".
   */
  resumoDeSubcategorias(ramo: RamoNaLista): string {
    if (ramo.filhasArquivadas === 0) {
      return `${ramo.filhasAtivas} ${ramo.filhasAtivas === 1 ? "subcategoria" : "subcategorias"}`;
    }
    return `${ramo.filhasAtivas} ${ramo.filhasAtivas === 1 ? "ativa" : "ativas"} · ${ramo.filhasArquivadas} ${
      ramo.filhasArquivadas === 1 ? "arquivada" : "arquivadas"
    }`;
  }

  /** Cor do marcador: só `#RRGGBB` vira estilo; o resto usa o neutro (nada de `url()`/CSS arbitrário). */
  corDaCategoria(categoria: CategoriaFinanceira): string {
    return categoria.cor !== null && COR_VALIDA.test(categoria.cor) ? categoria.cor : "var(--surface-2)";
  }

  /** Filtro "Mostrar arquivadas": a lista é remontada sem chamar a API (o filtro é só de exibição, D28/D64). */
  alternarArquivadas(evento: Event): void {
    const alvo = evento.target as HTMLInputElement | null;
    this.mostrarArquivadas = alvo?.checked ?? true;
    this.montarSecoes();
  }

  carregar(preservarErro = false): void {
    const geracao = ++this.geracaoCarga;
    this.carregando = true;
    this.erroDeCarga = false;
    if (!preservarErro) this.erro = null;
    this.categoriaService.listar(true).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: (categorias) => {
        if (geracao !== this.geracaoCarga) return;
        this.categorias = categorias;
        this.carregando = false;
        this.montarSecoes();
        this.aplicarFocoDoSalvamento();
      },
      error: (erro: HttpErrorResponse) => {
        if (geracao !== this.geracaoCarga) return;
        this.carregando = false;
        this.erroDeCarga = true;
        // A recarga que segue um 409/404 não pode sobrescrever a mensagem da escrita que a motivou (D42).
        if (!preservarErro || this.erro === null) this.erro = traduzirErroApi(erro).mensagem;
        // Sem lista nova não há para onde devolver o foco do salvamento; o aviso de erro recebe o próximo Tab.
        this.focoPendenteNoFormulario = false;
      },
    });
  }

  salvar(): void {
    if (this.acoesBloqueadas) return;
    if (this.categoriaEditando) {
      this.salvarEdicao();
      return;
    }
    this.salvarCriacao();
  }

  /** Atalho "Adicionar subcategoria": já escolhe a raiz e a natureza dela e leva o foco ao nome. */
  criarSubcategoria(raiz: CategoriaFinanceira): void {
    if (this.acoesBloqueadas || raiz.arquivada) return;

    this.categoriaEditando = null;
    this.confirmandoExclusao = null;
    this.erro = null;
    this.feedback = null;
    this.errosServidor = {};
    this.form.reset({
      nome: "",
      natureza: raiz.natureza,
      categoriaPaiId: raiz.id,
      usarCor: true,
      cor: COR_PADRAO,
      icone: raiz.icone ?? "",
    });
    this.campoNome?.nativeElement.focus();
  }

  editar(categoria: CategoriaFinanceira): void {
    if (this.acoesBloqueadas || categoria.arquivada) return;

    this.categoriaEditando = categoria;
    this.confirmandoExclusao = null;
    this.erro = null;
    this.feedback = null;
    this.errosServidor = {};
    this.form.reset({
      nome: categoria.nome,
      natureza: categoria.natureza,
      categoriaPaiId: categoria.categoriaPaiId,
      usarCor: categoria.cor !== null,
      cor: categoria.cor ?? COR_PADRAO,
      icone: categoria.icone ?? "",
    });
  }

  cancelarEdicao(): void {
    this.categoriaEditando = null;
    this.erro = null;
    this.feedback = null;
    this.errosServidor = {};
    this.resetarFormulario();
  }

  arquivar(categoria: CategoriaFinanceira): void {
    this.executarAcao(categoria, "Categoria arquivada.", (id) => this.categoriaService.arquivar(id));
  }

  desarquivar(categoria: CategoriaFinanceira): void {
    this.executarAcao(categoria, "Categoria desarquivada.", (id) => this.categoriaService.desarquivar(id));
  }

  pedirExclusao(categoria: CategoriaFinanceira): void {
    if (this.acoesBloqueadas) return;
    this.focoPendenteNaConfirmacao = true;
    this.confirmandoExclusao = categoria.id;
  }

  cancelarExclusao(): void {
    const categoriaId = this.confirmandoExclusao;
    this.confirmandoExclusao = null;
    // O "Confirmar"/"Cancelar" sai do DOM ao cancelar; o setter do `ViewChildren` devolve o foco ao "Excluir".
    if (categoriaId !== null) this.focoPendenteNoExcluir = categoriaId;
  }

  excluir(categoria: CategoriaFinanceira): void {
    this.executarAcao(categoria, "Categoria excluída.", (id) => this.categoriaService.excluir(id), true);
  }

  private salvarCriacao(): void {
    const dados = this.dadosDaCriacao();
    if (!dados) return;

    this.salvando = true;
    this.erro = null;
    this.feedback = null;
    this.errosServidor = {};

    const chave = this.chaveDoEnvio(dados);
    this.categoriaService.criar(dados, chave).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => this.concluirSalvamento("Categoria criada."),
      error: (erro: HttpErrorResponse) => this.tratarErroDeEscrita(erro, false),
    });
  }

  private salvarEdicao(): void {
    const categoria = this.categoriaEditando;
    const dados = this.dadosDaAtualizacao();
    if (!categoria || !dados) return;

    this.salvando = true;
    this.erro = null;
    this.feedback = null;
    this.errosServidor = {};

    this.categoriaService.atualizar(categoria.id, dados).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => this.concluirSalvamento("Categoria atualizada."),
      error: (erro: HttpErrorResponse) => this.tratarErroDeEscrita(erro, true),
    });
  }

  private executarAcao(
    categoria: CategoriaFinanceira,
    mensagem: string,
    acao: (id: number) => Observable<unknown>,
    focarLista = false,
  ): void {
    if (this.acoesBloqueadas) return;

    this.ocupado = true;
    this.erro = null;
    this.feedback = null;
    this.errosServidor = {};
    acao(categoria.id).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => {
        this.ocupado = false;
        this.confirmandoExclusao = null;
        this.removerEdicaoSeFor(categoria.id);
        this.feedback = mensagem;
        // A linha excluída (e o botão focado) saiu do DOM: o foco vai para o título da lista (WCAG 2.4.3).
        if (focarLista) this.tituloLista?.nativeElement.focus();
        this.carregar();
      },
      error: (erro: HttpErrorResponse) => this.tratarErroDeAcao(erro, categoria),
    });
  }

  private concluirSalvamento(mensagem: string): void {
    this.salvando = false;
    this.chavePendente = null;
    this.categoriaEditando = null;
    this.resetarFormulario();
    this.feedback = mensagem;
    // O botão de envio saiu do jogo enquanto `salvando`/`carregando`: o foco volta ao título do formulário quando
    // a lista recarregar, anunciando "Criar categoria"/"Editar categoria" antes do próximo Tab (WCAG 2.4.3).
    this.focoPendenteNoFormulario = true;
    this.carregar();
  }

  /** Consome o foco pedido pelo salvamento; roda no `next` da carga, com o formulário já de volta ao estado inicial. */
  private aplicarFocoDoSalvamento(): void {
    if (!this.focoPendenteNoFormulario) return;
    this.focoPendenteNoFormulario = false;
    this.tituloFormulario?.nativeElement.focus();
  }

  private tratarErroDeEscrita(erro: HttpErrorResponse, ehEdicao: boolean): void {
    // O nível e o nome enviados são lidos antes de qualquer reset: o aviso de nome reservado depende deles (D64).
    const nivel = this.nivelDoEnvio();
    const nomeEnviado = this.form.controls.nome.value;

    this.salvando = false;
    this.erro = null;
    this.errosServidor = {};

    const mensagem = this.mensagemDoErro(erro, nivel, nomeEnviado);

    // 401: a sessão já caiu; não deixa dado digitado nem a chave presa em memória, mesmo que o interceptor ainda
    // não tenha navegado para o login (defesa em profundidade, W4).
    if (erro.status === 401) {
      this.categoriaEditando = null;
      this.chavePendente = null;
      this.resetarFormulario();
    }

    // Versão vencida, categoria arquivada ou excluída em outra sessão: a edição não continua com estado velho
    // (D32). Na CRIAÇÃO (POST) o formulário é preservado: um 409/404 ali pode ser a flag desligada e o usuário não
    // perde o preenchimento; a chave pendente continua valendo para a retentativa (D38).
    if (ehEdicao && (erro.status === 409 || erro.status === 404)) {
      this.categoriaEditando = null;
      this.resetarFormulario();
      this.carregar(true);
    }

    // A mensagem é gravada depois do reset/recarga: `resetarFormulario` emite `valueChanges` (que limpa `erro`) e a
    // recarga preserva esta mensagem em vez de sobrescrevê-la com um erro de carga (D42).
    this.erro = mensagem;
    this.errosServidor = traduzirErroApi(erro).campos;
  }

  private tratarErroDeAcao(erro: HttpErrorResponse, categoria: CategoriaFinanceira): void {
    this.ocupado = false;
    const eraExclusao = this.confirmandoExclusao === categoria.id;
    this.confirmandoExclusao = null;
    // A confirmação fechou e o botão focado saiu do DOM: o foco vai para o título da lista, como no sucesso. A
    // categoria pode ter sido excluída em outra sessão e o "Excluir" não voltar — nada fica pendente para depois.
    this.focoPendenteNoExcluir = null;
    if (eraExclusao) this.tituloLista?.nativeElement.focus();

    const mensagem = this.mensagemDoErro(
      erro,
      { natureza: categoria.natureza, categoriaPaiId: categoria.categoriaPaiId },
      categoria.nome,
    );

    if (erro.status === 409 || erro.status === 404) {
      this.removerEdicaoSeFor(categoria.id);
      this.carregar(true);
    }

    this.erro = mensagem;
  }

  /**
   * Texto exibido para uma falha de escrita.
   *
   * O servidor já manda mensagem pt-BR (ADR-0007); a tela só acrescenta contexto onde a mensagem sozinha não
   * explica o que fazer — o caso do nome que continua reservado por uma categoria **arquivada** (D60/D64).
   */
  private mensagemDoErro(erro: HttpErrorResponse, nivel: NivelDaCategoria, nome: string): string {
    const base = traduzirErroApi(erro).mensagem;
    if (codigoDoProblema(erro) !== "CATEGORIA_DUPLICADA") return base;
    // Só complementa a mensagem de duplicidade do próprio servidor: no fallback genérico de 409 as duas frases
    // falariam de coisas diferentes (concorrência × nome reservado).
    if (!temMensagemDoServidor(erro)) return base;
    if (!this.citaArquivadaComMesmoNome(nivel, nome)) return base;
    return `${base} O nome está reservado por uma categoria arquivada neste nível: desarquive-a ou use outro nome.`;
  }

  /** Existe categoria arquivada com o mesmo nome no mesmo nível (mesma comparação da unicidade da API). */
  private citaArquivadaComMesmoNome(nivel: NivelDaCategoria, nome: string): boolean {
    const alvo = nomeComparavel(nome);
    if (!alvo) return false;
    return this.categorias.some(
      (categoria) =>
        categoria.arquivada &&
        categoria.categoriaPaiId === nivel.categoriaPaiId &&
        categoria.natureza === nivel.natureza &&
        nomeComparavel(categoria.nome) === alvo,
    );
  }

  /** Nível do que está sendo enviado: a categoria em edição ou o formulário atual. */
  private nivelDoEnvio(): NivelDaCategoria {
    const edicao = this.categoriaEditando;
    if (edicao) return { natureza: edicao.natureza, categoriaPaiId: edicao.categoriaPaiId };
    const valores = this.form.getRawValue();
    return { natureza: valores.natureza, categoriaPaiId: valores.categoriaPaiId };
  }

  /** Sai da edição quando a categoria mexida é a mesma que está no formulário (arquivada/excluída em outra sessão). */
  private removerEdicaoSeFor(categoriaId: number): void {
    if (this.categoriaEditando?.id !== categoriaId) return;
    this.categoriaEditando = null;
    this.resetarFormulario();
  }

  private dadosDaCriacao(): CategoriaFinanceiraCriacao | null {
    if (!this.validarFormulario()) return null;

    const valores = this.form.getRawValue();
    return {
      nome: valores.nome.trim(),
      natureza: valores.natureza,
      categoriaPaiId: valores.categoriaPaiId,
      cor: valores.usarCor ? valores.cor : null,
      icone: valores.icone ? valores.icone : null,
    };
  }

  private dadosDaAtualizacao(): CategoriaFinanceiraAtualizacao | null {
    if (!this.validarFormulario()) return null;

    const categoria = this.categoriaEditando;
    if (!categoria) return null;

    const valores = this.form.getRawValue();
    // `natureza` e `categoriaPaiId` são imutáveis e ficam de fora do corpo (o RC-04 os aceita opcionais; omitir
    // evita o 400 de `null` explícito numa filha e não altera nada — D63).
    return {
      nome: valores.nome.trim(),
      cor: valores.usarCor ? valores.cor : null,
      icone: valores.icone ? valores.icone : null,
      versao: categoria.versao,
    };
  }

  /** Bloqueia o envio de um formulário inválido, marcando tudo e levando o foco ao primeiro campo com erro (D38). */
  private validarFormulario(): boolean {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      this.focarPrimeiroInvalido();
      this.erro = "Confira os campos destacados.";
      return false;
    }
    return true;
  }

  private chaveDoEnvio(dados: CategoriaFinanceiraCriacao): string {
    const impressao = JSON.stringify(dados);
    if (!this.chavePendente || this.chavePendente.impressao !== impressao) {
      this.chavePendente = { chave: chaveIdempotencia(), impressao };
    }
    return this.chavePendente.chave;
  }

  /** O único campo com validação local é o nome; o resto vem de `select`s com valores do contrato. */
  private focarPrimeiroInvalido(): void {
    if (this.form.controls.nome.invalid) this.campoNome?.nativeElement.focus();
  }

  private resetarFormulario(): void {
    this.form.reset({
      nome: "",
      natureza: "DESPESA",
      categoriaPaiId: null,
      usarCor: true,
      cor: COR_PADRAO,
      icone: "",
    });
  }

  /** Monta a árvore que a tela desenha: seções por natureza, raízes e filhas na ordem do servidor. */
  private montarSecoes(): void {
    // As filhas são indexadas pela lista completa: a contagem de uma raiz inclui as arquivadas mesmo quando o filtro
    // as esconde (RC-05), e o recorte do filtro fica só na árvore exibida.
    const filhasPorPai = new Map<number, CategoriaFinanceira[]>();
    for (const categoria of this.categorias) {
      const paiId = categoria.categoriaPaiId;
      if (paiId === null) continue;
      const filhas = filhasPorPai.get(paiId) ?? [];
      filhas.push(categoria);
      filhasPorPai.set(paiId, filhas);
    }

    const visiveis = this.categorias.filter((categoria) => this.mostrarArquivadas || !categoria.arquivada);

    const secoes: SecaoNaLista[] = [];
    for (const natureza of NATUREZAS_CATEGORIA) {
      const raizes = visiveis.filter(
        (categoria) => categoria.categoriaPaiId === null && categoria.natureza === natureza,
      );
      if (raizes.length === 0) continue;
      secoes.push({
        natureza,
        rotulo: this.rotuloDaNatureza(natureza),
        ramos: raizes.map((raiz) => {
          const filhas = filhasPorPai.get(raiz.id) ?? [];
          return {
            raiz,
            filhas: filhas.filter((filha) => this.mostrarArquivadas || !filha.arquivada),
            filhasAtivas: filhas.filter((filha) => !filha.arquivada).length,
            filhasArquivadas: filhas.filter((filha) => filha.arquivada).length,
          };
        }),
      });
    }
    this.secoes = secoes;
  }

  private erroDoServidor(campo: string): string | null {
    return Object.prototype.hasOwnProperty.call(this.errosServidor, campo) ? this.errosServidor[campo] : null;
  }
}
