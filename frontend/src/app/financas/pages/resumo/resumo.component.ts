import { HttpErrorResponse } from "@angular/common/http";
import { Component, DestroyRef, ElementRef, OnInit, ViewChild, inject } from "@angular/core";
import { takeUntilDestroyed } from "@angular/core/rxjs-interop";
import { RouterLink } from "@angular/router";

import { FinancasNavComponent } from "../../components/financas-nav/financas-nav.component";
import { dataApiValida, formatarDataApi } from "../../dominio/data";
import { formatarCentavos, moedaValida } from "../../dominio/dinheiro";
import { traduzirErroApi } from "../../dominio/problema-api";
import {
  DespesaPorCategoria,
  ProximaConta,
  ResumoFinanceiro,
} from "../../models/resumo-financeiro";
import { ResumoFinanceiroService } from "../../services/resumo-financeiro.service";

/** Cor aceita na exibição: só `#RRGGBB` (o mesmo contrato da API); qualquer outro valor cai no neutro. */
const COR_VALIDA = /^#[0-9A-Fa-f]{6}$/;

/** Teto do contrato para `proximasContas` (RF-060.8): a lista nunca passa de 10 itens. */
const MAXIMO_PROXIMAS_CONTAS = 10;

/** Teto defensivo de `despesasPorCategoria`; acima disso a resposta não é do contrato da §8. */
const MAXIMO_DESPESAS_POR_CATEGORIA = 1000;

/** Nomes dos meses para o rótulo do período, derivados da string `AAAA-MM` (sem `Date`/fuso). */
const MESES = [
  "janeiro",
  "fevereiro",
  "março",
  "abril",
  "maio",
  "junho",
  "julho",
  "agosto",
  "setembro",
  "outubro",
  "novembro",
  "dezembro",
] as const;

/**
 * Objeto único devolvido quando ainda não há filtros materializados.
 *
 * Congelado e reaproveitado para o `[queryParams]` dos links ser estável entre detecções de mudanças, mesmo antes da
 * primeira resposta (dívida da F1-T08, fechada aqui).
 */
const FILTROS_SEM_VALOR: Record<string, string> = Object.freeze({});

function numeroInteiro(valor: unknown): valor is number {
  return typeof valor === "number" && Number.isInteger(valor);
}

/**
 * Confere o shape do contrato da §8 antes de a resposta virar valores na tela.
 *
 * O TypeScript não protege em runtime: uma resposta truncada (`despesasPorCategoria` nulo, centavos
 * como texto, data com caractere de controle) faria o template lançar dentro do `next` e deixaria a
 * tela sem saída. As datas são validadas por `dataApiValida` (calendário real, sem `Date`) e as listas
 * respeitam o teto do contrato (10 próximas) ou um teto defensivo (1.000 categorias). Os campos
 * opcionais usam `== null` para aceitar tanto `null` explícito quanto a chave omitida; a formatação
 * continua tratando intervalo seguro/moeda inválida com `—` (mesmo padrão de Contas).
 */
function respostaDeResumoValida(resposta: unknown): resposta is ResumoFinanceiro {
  if (typeof resposta !== "object" || resposta === null) return false;
  const resumo = resposta as ResumoFinanceiro;

  if (
    !dataApiValida(resumo.hoje) ||
    !dataApiValida(resumo.mesInicio) ||
    !dataApiValida(resumo.mesFim) ||
    typeof resumo.moeda !== "string"
  ) {
    return false;
  }
  if (
    !numeroInteiro(resumo.saldoTotalCentavos) ||
    !numeroInteiro(resumo.saldoArquivadasCentavos) ||
    !numeroInteiro(resumo.saldoPrevistoFimMesCentavos) ||
    !numeroInteiro(resumo.receitasMesCentavos) ||
    !numeroInteiro(resumo.despesasMesCentavos) ||
    !numeroInteiro(resumo.resultadoMesCentavos)
  ) {
    return false;
  }
  if (
    !Array.isArray(resumo.despesasPorCategoria) ||
    resumo.despesasPorCategoria.length > MAXIMO_DESPESAS_POR_CATEGORIA ||
    !Array.isArray(resumo.proximasContas) ||
    resumo.proximasContas.length > MAXIMO_PROXIMAS_CONTAS
  ) {
    return false;
  }

  return (
    resumo.despesasPorCategoria.every(
      (item) =>
        typeof item === "object" &&
        item !== null &&
        numeroInteiro(item.categoriaId) &&
        typeof item.nome === "string" &&
        (item.cor == null || typeof item.cor === "string") &&
        numeroInteiro(item.centavos),
    ) &&
    resumo.proximasContas.every(
      (item) =>
        typeof item === "object" &&
        item !== null &&
        numeroInteiro(item.id) &&
        (item.tipo === "RECEITA" || item.tipo === "DESPESA") &&
        typeof item.descricao === "string" &&
        numeroInteiro(item.valorCentavos) &&
        typeof item.moeda === "string" &&
        dataApiValida(item.data) &&
        (item.contaId == null || numeroInteiro(item.contaId)) &&
        (item.contaNome == null || typeof item.contaNome === "string") &&
        (item.categoriaId == null || numeroInteiro(item.categoriaId)) &&
        (item.categoriaNome == null || typeof item.categoriaNome === "string"),
    )
  );
}

/**
 * Resumo financeiro do dashboard no web (`/financas/resumo`, F1-T08-web).
 *
 * Consome `GET /api/financas/resumo` numa única leitura e apresenta os números **exatamente como o
 * servidor devolveu** (ADR-0003): saldo realizado das contas ativas e das arquivadas em blocos
 * separados (RN-015/D243), previsto do fim do mês (RN-011), receitas/despesas/resultado do mês
 * (RN-001/RN-022), despesas por categoria raiz (RN-060/RN-070) e as próximas contas pendentes
 * (limite 10). A tela só formata centavos (`R$ 1.234,56`) e datas (`dd/mm/aaaa`); **nunca soma,
 * subtrai, divide ou arredonda** — inclusive não soma os blocos de ativas/arquivadas nem recalcula o
 * resultado. O `hoje`/mês vêm do fuso do espaço (RN-080), nunca do relógio do navegador. Sem escrita,
 * sem storage e sem `Idempotency-Key`; o 401 descarta o resumo em memória (W4).
 */
@Component({
  selector: "app-financas-resumo",
  standalone: true,
  imports: [RouterLink, FinancasNavComponent],
  templateUrl: "./resumo.component.html",
  styleUrl: "./resumo.component.css",
})
export class ResumoFinanceiroComponent implements OnInit {
  /** Último resumo do servidor; `null` enquanto não há resposta válida (ou depois de um erro/401). */
  resumo: ResumoFinanceiro | null = null;
  carregando = true;
  /** Erro de carga que oferece "Tentar novamente"; o 401 usa a mensagem de sessão sem retry. */
  erroDeCarga = false;
  erro: string | null = null;

  /** Descarta resposta de uma carga antiga quando outra já foi disparada (Atualizar/retry). */
  private geracaoCarga = 0;

  /** Título da tela: recebe o foco quando uma atualização/retry termina com sucesso (WCAG 2.4.3). */
  @ViewChild("tituloResumo") private tituloResumo?: ElementRef<HTMLElement>;

  /**
   * Título do card de erro focável (`tabindex="-1"`): entra no DOM no lugar do "carregando"/do conteúdo e recebe o
   * foco quando a falha aparece, para o leitor de tela anunciar a mensagem em vez de o foco cair no `body`.
   */
  @ViewChild("tituloErro")
  private set tituloErro(ref: ElementRef<HTMLElement> | undefined) {
    if (!ref || !this.focoPendenteNoErro) return;
    this.focoPendenteNoErro = false;
    ref.nativeElement.focus();
  }

  /**
   * Título do card de "carregando" focável: recebe o foco quando o retry começa, porque o card de erro (e o botão
   * "Tentar novamente" focado) sai do DOM nesse momento. O sucesso seguinte leva o foco ao título da tela.
   */
  @ViewChild("tituloCarregando")
  private set tituloCarregando(ref: ElementRef<HTMLElement> | undefined) {
    if (!ref || !this.focoPendenteNoCarregando) return;
    this.focoPendenteNoCarregando = false;
    ref.nativeElement.focus();
  }

  /** Pedido de foco pendente no erro, consumido pelo setter do `ViewChild`. */
  private focoPendenteNoErro = false;

  /** Pedido de foco pendente no "carregando" do retry, consumido pelo setter do `ViewChild`. */
  private focoPendenteNoCarregando = false;

  /** Foco no título quando a carga termina; aplicado direto no `next` porque o `h1` está sempre montado. */
  private focoPendenteNoTitulo = false;

  /** Filtros do mês materializados na resposta; objeto estável para o `[queryParams]` não recriar a URL a cada CD. */
  private filtrosDoMesAtual: Record<string, string> = FILTROS_SEM_VALOR;

  /** Filtros por categoria raiz, materializados na resposta (chave: `categoriaId`). */
  private filtrosPorCategoria = new Map<number, Record<string, string>>();

  /** Filtros por próxima conta, materializados na resposta (chave: `id`). */
  private filtrosPorProxima = new Map<number, Record<string, string>>();

  private readonly destroyRef = inject(DestroyRef);

  constructor(private resumoService: ResumoFinanceiroService) {}

  ngOnInit(): void {
    this.carregar();
  }

  /** Rótulo do período do mês civil devolvido pelo servidor (`novembro de 2026`), sem `Date`. */
  get mesDoResumo(): string {
    const data = this.resumo?.mesInicio;
    if (typeof data !== "string") return "";
    const encontrado = /^(\d{4})-(\d{2})-\d{2}$/.exec(data);
    if (!encontrado) return "";
    const mes = Number(encontrado[2]);
    const nome = MESES[mes - 1];
    return nome ? `${nome} de ${encontrado[1]}` : "";
  }

  /** "01/11/2026 a 30/11/2026": as datas vêm do servidor, nunca de uma conta do cliente. */
  get periodoDoMes(): string {
    if (!this.resumo) return "";
    return `${this.formatarData(this.resumo.mesInicio)} a ${this.formatarData(this.resumo.mesFim)}`;
  }

  get hojeFormatado(): string {
    return this.formatarData(this.resumo?.hoje);
  }

  get fimDoMesFormatado(): string {
    return this.formatarData(this.resumo?.mesFim);
  }

  get moeda(): string {
    return this.resumo?.moeda ?? "BRL";
  }

  get saldoTotal(): string | null {
    if (!this.resumo) return null;
    return this.formatarValor(this.resumo.saldoTotalCentavos, this.resumo.moeda);
  }

  get saldoArquivadas(): string | null {
    if (!this.resumo) return null;
    return this.formatarValor(this.resumo.saldoArquivadasCentavos, this.resumo.moeda);
  }

  get saldoPrevisto(): string | null {
    if (!this.resumo) return null;
    return this.formatarValor(this.resumo.saldoPrevistoFimMesCentavos, this.resumo.moeda);
  }

  get receitasDoMes(): string | null {
    if (!this.resumo) return null;
    return this.formatarValor(this.resumo.receitasMesCentavos, this.resumo.moeda);
  }

  get despesasDoMes(): string | null {
    if (!this.resumo) return null;
    return this.formatarValor(this.resumo.despesasMesCentavos, this.resumo.moeda);
  }

  /**
   * Resultado literal do servidor (`receitas − despesas` já calculado); pode ser negativo.
   *
   * O sinal vem do valor formatado — a tela não subtrai nada (RN-001/ADR-0003).
   */
  get resultadoDoMes(): string | null {
    if (!this.resumo) return null;
    return this.formatarValor(this.resumo.resultadoMesCentavos, this.resumo.moeda);
  }

  get resultadoNegativo(): boolean {
    return (this.resumo?.resultadoMesCentavos ?? 0) < 0;
  }

  /**
   * Formata centavos + moeda do servidor; valor não seguro (só por API) ou moeda inválida vira `—`.
   *
   * Não troca a moeda por BRL: uma moeda fora da escala de 2 casas não é formatada como reais (F4-T03).
   */
  formatarValor(centavos: number, moeda: string): string {
    const codigo = typeof moeda === "string" ? moeda.trim().toUpperCase() : "";
    if (!moedaValida(codigo)) return "—";
    try {
      return formatarCentavos(centavos, codigo);
    } catch {
      return "—";
    }
  }

  /** Data civil `AAAA-MM-DD` → `dd/mm/aaaa`; valor inválido vira `—` (sem `Date` e sem string crua). */
  formatarData(data: string | null | undefined): string {
    return formatarDataApi(data) ?? "—";
  }

  /** Cor do marcador: só `#RRGGBB` vira estilo; o resto (inclusive ausente) usa o neutro (nada de CSS arbitrário). */
  corDaCategoria(item: DespesaPorCategoria): string {
    return item.cor != null && COR_VALIDA.test(item.cor) ? item.cor : "var(--surface-2)";
  }

  rotuloDoTipo(tipo: ProximaConta["tipo"]): string {
    return tipo === "RECEITA" ? "Receita" : "Despesa";
  }

  /** Valor da próxima conta com o sinal de exibição do tipo (receita soma, despesa subtrai — RN-012). */
  formatarValorDaProxima(item: ProximaConta): string {
    const formatado = this.formatarValor(item.valorCentavos, item.moeda);
    if (formatado === "—") return formatado;
    return `${item.tipo === "RECEITA" ? "+" : "-"} ${formatado}`;
  }

  nomeDaConta(item: ProximaConta): string {
    return item.contaNome ?? "Conta não informada";
  }

  nomeDaCategoria(item: ProximaConta): string {
    return item.categoriaNome ?? "Sem categoria";
  }

  /** Nome acessível do link da categoria: distingue as linhas no leitor de tela (WCAG 2.4.4). */
  rotuloDoLinkDaCategoria(item: DespesaPorCategoria): string {
    const mes = this.mesDoResumo;
    return `Ver lançamentos de ${item.nome}${mes ? ` em ${mes}` : ""}`;
  }

  /**
   * Nome acessível do link da próxima conta: começa pelo texto visível "Ver na lista" (WCAG 2.5.3/
   * label in name) e acrescenta a descrição para distinguir as linhas no leitor de tela.
   */
  rotuloDoLinkDaProxima(item: ProximaConta): string {
    return `Ver na lista: ${item.descricao}`;
  }

  /**
   * Filtros da lista de lançamentos (F1-T06) para a despesa de uma categoria raiz no mês.
   *
   * O filtro de `categoriaId` de raiz já inclui as filhas (RF-02), então o número do resumo bate com a
   * lista. Só filtros estruturados vão para a URL; nenhum texto de busca (W4/D196). O objeto é o materializado
   * na resposta (não é recriado a cada detecção de mudanças), então o `RouterLink` não reprocessa a URL atoa.
   */
  filtrosDaCategoria(item: DespesaPorCategoria): Record<string, string> {
    return this.filtrosPorCategoria.get(item.categoriaId) ?? FILTROS_SEM_VALOR;
  }

  /**
   * Filtros da lista para uma próxima conta: o dia, o tipo e a conta/categoria quando o contrato as
   * trouxer. Sem `status`, para o lançamento continuar visível depois de pago. Materializados na resposta.
   */
  filtrosDaProxima(item: ProximaConta): Record<string, string> {
    return this.filtrosPorProxima.get(item.id) ?? FILTROS_SEM_VALOR;
  }

  /** Filtros do mês para o link "Ver lançamentos do mês" (competência do resumo), materializados na resposta. */
  get filtrosDoMes(): Record<string, string> {
    return this.filtrosDoMesAtual;
  }

  /** Reconsulta o resumo; a resposta de uma carga antiga é descartada pela geração. */
  carregar(): void {
    const geracao = ++this.geracaoCarga;
    const recuperando = this.erroDeCarga || this.erro !== null;
    const atualizando = this.resumo !== null;
    this.carregando = true;
    this.erro = null;
    this.erroDeCarga = false;
    // O card de erro (e o "Tentar novamente" focado) sai do DOM no retry: o "carregando" recebe o foco e o título
    // recebe no sucesso. Numa atualização com conteúdo, o botão "Atualizar" fica desabilitado e perde o foco; o
    // título anuncia o resultado. A primeira carga não rouba o foco de ninguém (WCAG 2.4.3).
    if (recuperando) this.focoPendenteNoCarregando = true;
    if (recuperando || atualizando) this.focoPendenteNoTitulo = true;

    this.resumoService
      .consultar()
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (resposta) => {
          if (geracao !== this.geracaoCarga) return;
          // Resposta fora do contrato (§8) não vira valor na tela: cai no erro com retry.
          if (!respostaDeResumoValida(resposta)) {
            this.resumo = null;
            this.limparFiltros();
            this.carregando = false;
            this.erroDeCarga = true;
            this.erro = "A resposta do servidor veio em um formato inesperado.";
            this.prepararFocoNoErro();
            return;
          }
          this.focoPendenteNoCarregando = false;
          this.focoPendenteNoErro = false;
          this.resumo = resposta;
          this.gravarFiltros(resposta);
          this.carregando = false;
          if (this.focoPendenteNoTitulo) {
            this.focoPendenteNoTitulo = false;
            this.tituloResumo?.nativeElement.focus();
          }
        },
        error: (erro: HttpErrorResponse) => {
          if (geracao !== this.geracaoCarga) return;
          if (erro.status === 401) {
            this.tratarNaoAutenticado(erro);
            return;
          }
          // Não deixa número antigo sob um erro novo: o card mostra a falha e oferece retry.
          this.resumo = null;
          this.limparFiltros();
          this.carregando = false;
          this.erroDeCarga = true;
          this.erro = traduzirErroApi(erro).mensagem;
          this.prepararFocoNoErro();
        },
      });
  }

  /** Materializa uma vez os filtros dos links; os getters devolvem estes objetos até a próxima resposta. */
  private gravarFiltros(resumo: ResumoFinanceiro): void {
    this.filtrosDoMesAtual = { de: resumo.mesInicio, ate: resumo.mesFim };
    this.filtrosPorCategoria = new Map(
      resumo.despesasPorCategoria.map((item) => [
        item.categoriaId,
        {
          de: resumo.mesInicio,
          ate: resumo.mesFim,
          tipo: "DESPESA",
          categoriaId: String(item.categoriaId),
        },
      ]),
    );
    this.filtrosPorProxima = new Map(
      resumo.proximasContas.map((item) => {
        const filtros: Record<string, string> = { de: item.data, ate: item.data, tipo: item.tipo };
        // `!= null` cobre `null` explícito e a chave omitida (o DTO pode não enviar o campo).
        if (item.contaId != null) filtros["contaId"] = String(item.contaId);
        if (item.categoriaId != null) filtros["categoriaId"] = String(item.categoriaId);
        return [item.id, filtros];
      }),
    );
  }

  /** Descarta os filtros materializados junto com o resumo (erro/401/resposta fora do contrato). */
  private limparFiltros(): void {
    this.filtrosDoMesAtual = FILTROS_SEM_VALOR;
    this.filtrosPorCategoria = new Map();
    this.filtrosPorProxima = new Map();
  }

  /** Cancela um foco pendente de sucesso/carregando e pede o foco no card de erro quando ele entrar no DOM. */
  private prepararFocoNoErro(): void {
    this.focoPendenteNoCarregando = false;
    this.focoPendenteNoTitulo = false;
    this.focoPendenteNoErro = true;
  }

  /**
   * 401 em qualquer leitura: a sessão já caiu. O resumo sai da memória e nenhum valor/dado financeiro
   * fica na tela (W4); o `authInterceptor` continua responsável por limpar a sessão e navegar.
   */
  private tratarNaoAutenticado(erro: HttpErrorResponse): void {
    ++this.geracaoCarga;
    this.resumo = null;
    this.limparFiltros();
    this.focoPendenteNoErro = false;
    this.focoPendenteNoCarregando = false;
    this.focoPendenteNoTitulo = false;
    this.carregando = false;
    this.erroDeCarga = false;
    this.erro = traduzirErroApi(erro).mensagem;
  }
}
