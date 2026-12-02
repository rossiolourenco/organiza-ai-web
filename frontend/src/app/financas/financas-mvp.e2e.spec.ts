import { provideHttpClient } from "@angular/common/http";
import { HttpTestingController, provideHttpClientTesting } from "@angular/common/http/testing";
import { Component } from "@angular/core";
import { TestBed } from "@angular/core/testing";
import { Router, provideRouter } from "@angular/router";
import { RouterTestingHarness } from "@angular/router/testing";
import { of } from "rxjs";

import { API_BASE } from "../services/api.config";
import { ModulosService } from "../services/modulos.service";
import { dataHojeApi } from "./dominio/data";
import { financasGuard } from "./financas.guard";
import { FINANCAS_ROUTES } from "./financas.routes";
import { CategoriaFinanceira } from "./models/categoria-financeira";
import { ConsultaLancamentosResponse } from "./models/consulta-lancamentos";
import { ContaFinanceira } from "./models/conta-financeira";
import { LancamentoFinanceiro } from "./models/lancamento-financeiro";
import { ResumoFinanceiro } from "./models/resumo-financeiro";
import { SaldosDoEspaco } from "./models/saldo-financeiro";
import { CategoriasFinanceirasComponent } from "./pages/categorias/categorias.component";
import { ContasComponent } from "./pages/contas/contas.component";
import { LancamentosFinanceirosComponent } from "./pages/lancamentos/lancamentos.component";
import { ResumoFinanceiroComponent } from "./pages/resumo/resumo.component";

/**
 * E2E de tela do MVP de Finanças no web (F1-T10-web).
 *
 * Sem dependência nova: usa as **rotas lazy reais** (`FINANCAS_ROUTES` + `financasGuard`), os **componentes reais** e
 * `HttpTestingController` para provar o contrato HTTP de cada passo. O navegador de verdade é coberto pelo roteiro
 * manual `docs/financas/E2E-WEB.md` (renderização, foco visível, leitor de tela, 401 real com o interceptor).
 *
 * O teste percorre o fluxo da spec F1-T10 na ordem do usuário — navegação, contas, categorias, lançamentos,
 * transferência, ajuste, consulta, lote, histórico, saldos, resumo e arquivamento/exclusão — conferindo estados de
 * carga/vazio/erro, teclado (`Alt+N`, `Escape`, foco), `?novo=1`, W4 e a flag desligada. Nenhum valor financeiro é
 * recalculado pela tela: as asserções usam exatamente os números devolvidos pelos stubs.
 */

@Component({
  standalone: true,
  template: '<p class="home-stub">Início</p>',
})
class HomeStubComponent {}

function rotas() {
  return [
    { path: "home", component: HomeStubComponent },
    {
      path: "financas",
      canActivate: [financasGuard],
      loadChildren: () => Promise.resolve(FINANCAS_ROUTES),
    },
  ];
}

const API_CONTAS = `${API_BASE}/financas/contas`;
const API_CATEGORIAS = `${API_BASE}/financas/categorias`;
const API_LANCAMENTOS = `${API_BASE}/financas/lancamentos`;
const API_SALDOS = `${API_BASE}/financas/saldos`;
const API_RESUMO = `${API_BASE}/financas/resumo`;

/**
 * Formato aceito do `Idempotency-Key`: o UUID canônico (`8-4-4-4-12`) ou, explicitamente, o fallback de 32 hex de
 * `chaveIdempotencia` quando o ambiente não tem `crypto.randomUUID` (D37). Ancorado para não aceitar qualquer
 * sequência de hex/hífen de 32–36 caracteres.
 */
const UUID_CANONICO = "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}";
const HEX_32 = "[0-9a-f]{32}";
const CABECALHO_UUID = new RegExp(`^(?:${UUID_CANONICO}|${HEX_32})$`, "i");

const CONTA_CORRENTE: ContaFinanceira = {
  id: 1,
  nome: "Corrente",
  tipo: "CORRENTE",
  saldoInicialCentavos: 100000,
  dataSaldoInicial: "2026-11-01",
  moeda: "BRL",
  cor: "#2F6FED",
  icone: null,
  arquivada: false,
  arquivadoEm: null,
  versao: 0,
  criadoEm: "2026-11-01T12:00:00Z",
  atualizadoEm: "2026-11-01T12:00:00Z",
};

const CONTA_POUPANCA: ContaFinanceira = {
  ...CONTA_CORRENTE,
  id: 2,
  nome: "Poupança",
  tipo: "POUPANCA",
  saldoInicialCentavos: 0,
};

const CONTA_CARTAO_ARQUIVADA: ContaFinanceira = {
  ...CONTA_CORRENTE,
  id: 3,
  nome: "Cartão",
  tipo: "OUTRA",
  saldoInicialCentavos: 5000,
  arquivada: true,
  arquivadoEm: "2026-11-25T12:00:00Z",
  versao: 1,
};

const CATEGORIA_MERCADO: CategoriaFinanceira = {
  id: 9,
  nome: "Mercado",
  natureza: "DESPESA",
  categoriaPaiId: null,
  cor: "#AABBCC",
  icone: null,
  arquivada: false,
  arquivadoEm: null,
  versao: 0,
  criadoEm: "2026-11-01T12:00:00Z",
  atualizadoEm: "2026-11-01T12:00:00Z",
};

const CATEGORIA_ALUGUEL: CategoriaFinanceira = {
  ...CATEGORIA_MERCADO,
  id: 8,
  nome: "Aluguel",
};

const CATEGORIA_SALARIO: CategoriaFinanceira = {
  ...CATEGORIA_MERCADO,
  id: 30,
  nome: "Salário",
  natureza: "RECEITA",
};

function lancamentoDe(alteracoes: Partial<LancamentoFinanceiro>): LancamentoFinanceiro {
  return {
    id: 10,
    tipo: "DESPESA",
    descricao: "Lançamento",
    valorCentavos: 1000,
    moeda: "BRL",
    data: "2026-11-10",
    pagoEm: null,
    contaId: 1,
    categoriaId: 9,
    grupoTransferenciaId: null,
    direcaoTransferencia: null,
    direcaoAjuste: null,
    observacao: null,
    versao: 0,
    criadoEm: "2026-11-10T12:00:00Z",
    atualizadoEm: "2026-11-10T12:00:00Z",
    ...alteracoes,
  };
}

const SALARIO = lancamentoDe({
  id: 10,
  tipo: "RECEITA",
  descricao: "Salário",
  valorCentavos: 300000,
  data: "2026-11-05",
  pagoEm: "2026-11-05",
  categoriaId: 30,
});

const MERCADO = lancamentoDe({
  id: 11,
  descricao: "Mercado",
  valorCentavos: 45000,
  data: "2026-11-10",
  pagoEm: "2026-11-10",
});

const ALUGUEL = lancamentoDe({
  id: 12,
  descricao: "Aluguel",
  valorCentavos: 120000,
  data: "2026-11-30",
  categoriaId: 8,
});

const TRANSFERENCIA_SAIDA = lancamentoDe({
  id: 13,
  tipo: "TRANSFERENCIA",
  descricao: "Para a poupança",
  valorCentavos: 50000,
  data: "2026-11-20",
  pagoEm: "2026-11-20",
  categoriaId: null,
  grupoTransferenciaId: "g-1",
  direcaoTransferencia: "SAIDA",
});

const TRANSFERENCIA_ENTRADA = lancamentoDe({
  ...TRANSFERENCIA_SAIDA,
  id: 14,
  contaId: 2,
  direcaoTransferencia: "ENTRADA",
});

const AJUSTE = lancamentoDe({
  id: 15,
  tipo: "AJUSTE",
  descricao: "Conciliação",
  valorCentavos: 2500,
  data: "2026-11-21",
  pagoEm: "2026-11-21",
  categoriaId: null,
  direcaoAjuste: "POSITIVO",
});

const CONSULTA_MVP: ConsultaLancamentosResponse = {
  itens: [ALUGUEL, AJUSTE, TRANSFERENCIA_ENTRADA, TRANSFERENCIA_SAIDA, MERCADO, SALARIO],
  proximoCursor: null,
  temMais: false,
};

const RESUMO_MVP: ResumoFinanceiro = {
  hoje: "2026-11-29",
  mesInicio: "2026-11-01",
  mesFim: "2026-11-30",
  moeda: "BRL",
  saldoTotalCentavos: 396000,
  saldoArquivadasCentavos: 1500,
  saldoPrevistoFimMesCentavos: 231000,
  receitasMesCentavos: 300000,
  despesasMesCentavos: 176500,
  resultadoMesCentavos: 123500,
  despesasPorCategoria: [
    { categoriaId: 7, nome: "Moradia", cor: "#112233", centavos: 128000 },
    { categoriaId: 9, nome: "Alimentação", cor: null, centavos: 45000 },
    { categoriaId: 11, nome: "Saúde", cor: null, centavos: 3500 },
  ],
  proximasContas: [
    {
      id: 91,
      tipo: "DESPESA",
      descricao: "Aluguel",
      valorCentavos: 120000,
      moeda: "BRL",
      data: "2026-11-30",
      contaId: 1,
      contaNome: "Corrente",
      categoriaId: 8,
      categoriaNome: "Aluguel",
    },
    {
      id: 92,
      tipo: "RECEITA",
      descricao: "Freela",
      valorCentavos: 20000,
      moeda: "BRL",
      data: "2026-12-05",
      contaId: 1,
      contaNome: "Corrente",
      categoriaId: 30,
      categoriaNome: "Salário",
    },
  ],
};

function saldosDe(
  contas: SaldosDoEspaco["contas"],
  totalRealizadoCentavos: number,
  totalPrevistoCentavos: number,
): SaldosDoEspaco {
  return {
    hoje: "2026-11-29",
    data: "2026-11-29",
    moeda: "BRL",
    contas,
    totalRealizadoCentavos,
    totalPrevistoCentavos,
  };
}

const SALDO_CORRENTE = {
  contaId: 1,
  nome: "Corrente",
  tipo: "CORRENTE" as const,
  moeda: "BRL",
  arquivada: false,
  saldoInicialCentavos: 100000,
  dataSaldoInicial: "2026-11-01",
  saldoRealizadoCentavos: 394500,
  saldoPrevistoCentavos: 229500,
};

const SALDO_CARTAO = {
  contaId: 3,
  nome: "Cartão",
  tipo: "OUTRA" as const,
  moeda: "BRL",
  arquivada: true,
  saldoInicialCentavos: 5000,
  dataSaldoInicial: "2026-11-01",
  saldoRealizadoCentavos: 1500,
  saldoPrevistoCentavos: 1500,
};

describe("E2E de tela do MVP de Finanças (F1-T10-web)", () => {
  let http!: HttpTestingController;
  let harness!: RouterTestingHarness;

  async function preparar(habilitado = true): Promise<void> {
    TestBed.configureTestingModule({
      providers: [
        provideRouter(rotas()),
        provideHttpClient(),
        provideHttpClientTesting(),
        {
          provide: ModulosService,
          useValue: { carregar: () => of({ tarefas: true, financas: habilitado }) },
        },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    localStorage.setItem(
      "usuario",
      JSON.stringify({ id: 7, nome: "Ana", email: "ana@demo.invalid", papel: "USER" }),
    );
    harness = await RouterTestingHarness.create();
  }

  afterEach(() => {
    http?.verify();
    localStorage.removeItem("usuario");
  });

  function elemento(): HTMLElement {
    return harness.fixture.nativeElement as HTMLElement;
  }

  function texto(): string {
    return elemento().textContent ?? "";
  }

  function detectar(): void {
    harness.detectChanges();
  }

  function botao(rotulo: string): HTMLButtonElement {
    const encontrado = Array.from(elemento().querySelectorAll<HTMLButtonElement>("button")).find(
      (item) => (item.textContent ?? "").trim() === rotulo,
    );
    if (!encontrado) throw new Error(`Botão "${rotulo}" não encontrado.`);
    return encontrado;
  }

  function clicar(rotulo: string): void {
    botao(rotulo).click();
    detectar();
  }

  function linkDaNav(rotulo: string): HTMLAnchorElement {
    const encontrado = Array.from(
      elemento().querySelectorAll<HTMLAnchorElement>('nav[aria-label="Telas de Finanças"] a'),
    ).find((item) => (item.textContent ?? "").trim() === rotulo);
    if (!encontrado) throw new Error(`Link de nav "${rotulo}" não encontrado.`);
    return encontrado;
  }

  async function clicarNaNav(rotulo: string): Promise<void> {
    linkDaNav(rotulo).click();
    await harness.fixture.whenStable();
    detectar();
  }

  function responderContas(contas: ContaFinanceira[], incluirArquivadas = true): void {
    const requisicao = http.expectOne(
      (req) =>
        req.method === "GET" &&
        req.url === API_CONTAS &&
        req.params.get("incluirArquivadas") === String(incluirArquivadas),
    );
    requisicao.flush(contas);
  }

  function responderSaldos(saldos: SaldosDoEspaco, incluirArquivadas = false): void {
    const requisicao = http.expectOne(
      (req) =>
        req.method === "GET" &&
        req.url === API_SALDOS &&
        req.params.get("incluirArquivadas") === String(incluirArquivadas),
    );
    requisicao.flush(saldos);
  }

  function responderCategorias(categorias: CategoriaFinanceira[]): void {
    const requisicao = http.expectOne(
      (req) =>
        req.method === "GET" &&
        req.url === API_CATEGORIAS &&
        req.params.get("incluirArquivadas") === "true",
    );
    requisicao.flush(categorias);
  }

  function responderConsulta(pagina: ConsultaLancamentosResponse = CONSULTA_MVP): void {
    const requisicao = http.expectOne(
      (req) => req.method === "GET" && req.url === `${API_LANCAMENTOS}/consulta`,
    );
    requisicao.flush(pagina);
  }

  /** Responde os três GETs do `forkJoin` da tela de lançamentos e atualiza a view. */
  function carregarLancamentos(
    pagina: ConsultaLancamentosResponse = CONSULTA_MVP,
    contas: ContaFinanceira[] = [CONTA_CORRENTE, CONTA_POUPANCA],
    categorias: CategoriaFinanceira[] = [CATEGORIA_MERCADO, CATEGORIA_ALUGUEL, CATEGORIA_SALARIO],
  ): void {
    responderConsulta(pagina);
    responderContas(contas);
    responderCategorias(categorias);
    detectar();
  }

  it("abre /financas em contas e percorre as quatro telas com carga, erro/retry e vazio", async () => {
    await preparar();
    const contas = await harness.navigateByUrl("/financas", ContasComponent);

    expect(contas).toBeInstanceOf(ContasComponent);
    expect(TestBed.inject(Router).url).toBe("/financas/contas");
    expect(texto()).toContain("Carregando contas…");
    expect(texto()).toContain("Carregando saldos…");

    // Erro de carga da lista: mensagem com retry; os saldos continuam na própria leitura.
    http
      .expectOne((req) => req.method === "GET" && req.url === API_CONTAS && req.params.get("incluirArquivadas") === "true")
      .flush({ message: "Falha interna" }, { status: 500, statusText: "Server Error" });
    responderSaldos(saldosDe([], 0, 0));
    detectar();
    expect(texto()).toContain("Não foi possível carregar as contas.");
    expect(texto()).toContain("Tentar novamente");

    clicar("Tentar novamente");
    responderContas([]);
    responderSaldos(saldosDe([], 0, 0));
    detectar();
    expect(texto()).toContain("Nenhuma conta ainda");
    expect(texto()).toContain("Nenhuma conta para exibir saldo.");
    expect(texto()).toContain("0 ativas · 0 arquivadas");

    // Menu do módulo: Resumo primeiro (D257) e Contas ativa (aria-current).
    const links = Array.from(
      elemento().querySelectorAll<HTMLAnchorElement>('nav[aria-label="Telas de Finanças"] a'),
    ).map((link) => (link.textContent ?? "").trim());
    expect(links).toEqual(["Resumo", "Contas", "Lançamentos", "Categorias"]);
    expect(linkDaNav("Contas").getAttribute("aria-current")).toBe("page");

    await clicarNaNav("Categorias");
    expect(TestBed.inject(Router).url).toBe("/financas/categorias");
    expect(texto()).toContain("Carregando categorias…");
    responderCategorias([]);
    detectar();
    expect(texto()).toContain("Nenhuma categoria ainda");

    await clicarNaNav("Lançamentos");
    expect(TestBed.inject(Router).url).toBe("/financas/lancamentos");
    carregarLancamentos({ itens: [], proximoCursor: null, temMais: false }, [], []);
    expect(texto()).toContain("Nenhum lançamento ainda");
    expect(texto()).toContain("0 lançamentos carregados · 0 pagos · 0 pendentes");

    await clicarNaNav("Resumo");
    expect(TestBed.inject(Router).url).toBe("/financas/resumo");
    expect(texto()).toContain("Buscando seus números no servidor…");
    http
      .expectOne((req) => req.method === "GET" && req.url === API_RESUMO)
      .flush({
        ...RESUMO_MVP,
        saldoTotalCentavos: 0,
        saldoArquivadasCentavos: 0,
        saldoPrevistoFimMesCentavos: 0,
        receitasMesCentavos: 0,
        despesasMesCentavos: 0,
        resultadoMesCentavos: 0,
        despesasPorCategoria: [],
        proximasContas: [],
      });
    detectar();
    expect(texto()).toContain("R$ 0,00");
    expect(texto()).toContain("Nenhuma despesa registrada no mês.");
    expect(texto()).toContain("Nenhuma conta pendente a partir de hoje.");
    expect(linkDaNav("Resumo").getAttribute("aria-current")).toBe("page");
  });

  it("protege /financas com a flag desligada e volta para /home sem revelar o módulo", async () => {
    await preparar(false);

    await harness.navigateByUrl("/financas");

    expect(TestBed.inject(Router).url).toBe("/home");
    expect(texto()).toContain("Início");
    expect(texto()).not.toContain("Finanças");
  });

  it("cria, arquiva e exclui conta pela tela, com Idempotency-Key e foco na confirmação", async () => {
    // O spy entra antes do `RouterTestingHarness` e da navegação: a carga inicial também tem de provar que não grava
    // nada em storage (W4). A escrita do `usuario` de teste no `preparar()` é o seed da sessão e sai da contagem.
    const gravar = spyOn(Storage.prototype, "setItem").and.callThrough();
    await preparar();
    gravar.calls.reset();
    const contas = await harness.navigateByUrl("/financas/contas", ContasComponent);
    responderContas([]);
    responderSaldos(saldosDe([], 0, 0));
    detectar();

    contas.form.patchValue({
      nome: "Corrente",
      tipo: "CORRENTE",
      saldoInicialCentavos: 100000,
      dataSaldoInicial: "2026-11-01",
      usarCor: true,
      cor: "#2F6FED",
    });
    detectar();
    clicar("Criar conta");

    const criacao = http.expectOne((req) => req.method === "POST" && req.url === API_CONTAS);
    expect(criacao.request.body).toEqual({
      nome: "Corrente",
      tipo: "CORRENTE",
      saldoInicialCentavos: 100000,
      dataSaldoInicial: "2026-11-01",
      cor: "#2F6FED",
      icone: null,
    });
    expect(criacao.request.headers.get("Idempotency-Key")).toMatch(CABECALHO_UUID);
    criacao.flush(CONTA_CORRENTE);

    // A criação recarrega lista e saldos (o servidor é a fonte do valor).
    responderContas([CONTA_CORRENTE]);
    responderSaldos(saldosDe([SALDO_CORRENTE], 394500, 229500));
    detectar();
    expect(texto()).toContain("Conta criada.");
    expect(texto()).toContain("Corrente");
    expect(texto()).toContain("R$ 3.945,00");
    expect(texto()).toContain("1 ativa · 0 arquivadas");

    clicar("Arquivar");
    const arquivamento = http.expectOne(
      (req) => req.method === "POST" && req.url === `${API_CONTAS}/1/arquivar`,
    );
    arquivamento.flush({ ...CONTA_CORRENTE, arquivada: true, versao: 1, arquivadoEm: "2026-11-29T12:00:00Z" });
    responderContas([{ ...CONTA_CORRENTE, arquivada: true, versao: 1, arquivadoEm: "2026-11-29T12:00:00Z" }]);
    responderSaldos(saldosDe([], 0, 0));
    detectar();
    expect(texto()).toContain("Conta arquivada.");
    const arquivadas = elemento().querySelector('ul[aria-label="Contas arquivadas"]');
    expect(arquivadas?.textContent).toContain("Corrente");
    expect(arquivadas?.textContent).toContain("Arquivada");

    // A exclusão pede confirmação e leva o foco ao "Confirmar" (WCAG 2.4.3).
    const excluir = arquivadas?.querySelector<HTMLButtonElement>('button[id="conta-excluir-1"]');
    expect(excluir).not.toBeNull();
    excluir?.click();
    detectar();
    const confirmar = botao("Confirmar");
    expect(document.activeElement).toBe(confirmar);

    confirmar.click();
    detectar();
    const exclusao = http.expectOne((req) => req.method === "DELETE" && req.url === `${API_CONTAS}/1`);
    exclusao.flush(null, { status: 204, statusText: "No Content" });
    responderContas([]);
    responderSaldos(saldosDe([], 0, 0));
    detectar();

    expect(texto()).toContain("Conta excluída.");
    expect(texto()).toContain("Nenhuma conta ainda");
    expect(document.activeElement).toBe(elemento().querySelector("#titulo-lista-contas"));
    expect(gravar).not.toHaveBeenCalled();
  });

  it("cria categoria, lista lançamentos e abre o histórico com Escape devolvendo o foco (RF-033/WCAG)", async () => {
    await preparar();
    const categorias = await harness.navigateByUrl("/financas/categorias", CategoriasFinanceirasComponent);
    responderCategorias([]);
    detectar();

    categorias.form.patchValue({ nome: "Mercado", natureza: "DESPESA", categoriaPaiId: null });
    detectar();
    clicar("Criar categoria");

    const criacao = http.expectOne((req) => req.method === "POST" && req.url === API_CATEGORIAS);
    expect(criacao.request.body).toEqual({
      nome: "Mercado",
      natureza: "DESPESA",
      categoriaPaiId: null,
      cor: "#2F6FED",
      icone: null,
    });
    expect(criacao.request.headers.get("Idempotency-Key")).toMatch(CABECALHO_UUID);
    criacao.flush(CATEGORIA_MERCADO);
    responderCategorias([CATEGORIA_MERCADO]);
    detectar();
    expect(texto()).toContain("Categoria criada.");
    expect(texto()).toContain("Mercado");
    expect(texto()).toContain("1 ativa · 0 arquivadas");

    await harness.navigateByUrl("/financas/lancamentos", LancamentosFinanceirosComponent);
    carregarLancamentos();

    // Transferência consolidada em uma linha, ajuste com sinal e despesa/receita com o sinal do tipo.
    expect(texto()).toContain("5 lançamentos carregados · 4 pagos · 1 pendente");
    expect(texto()).toContain("Salário");
    expect(texto()).toContain("+ R$ 3.000,00");
    expect(texto()).toContain("Mercado");
    expect(texto()).toContain("- R$ 450,00");
    expect(texto()).toContain("Aluguel");
    expect(texto()).toContain("Para a poupança");
    // "Corrente"/"Poupança" também aparecem nos `<option>` dos filtros: a prova da consolidação é o par origem → destino
    // **dentro da única linha da transferência**, com valor neutro (sem `+`/`-`).
    const linhaTransferencia = elemento().querySelector<HTMLLIElement>("li.lancamento-item.transferencia");
    expect(linhaTransferencia).not.toBeNull();
    const textoDaTransferencia = (linhaTransferencia?.textContent ?? "").replace(/\s+/g, " ");
    expect(textoDaTransferencia).toContain("Corrente → Poupança");
    expect(textoDaTransferencia).toContain("R$ 500,00");
    expect(textoDaTransferencia).not.toContain("+ R$ 500,00");
    expect(textoDaTransferencia).not.toContain("- R$ 500,00");
    expect(elemento().querySelectorAll("li.lancamento-item.transferencia").length).toBe(1);
    expect(texto()).toContain("Ajuste de entrada");
    expect(texto()).toContain("+ R$ 25,00");

    const abrirHistorico = elemento().querySelector<HTMLButtonElement>(
      'button[aria-label="Ver histórico de lançamento Mercado"]',
    );
    expect(abrirHistorico).not.toBeNull();
    abrirHistorico?.click();
    detectar();

    const historico = http.expectOne(
      (req) => req.method === "GET" && req.url === `${API_LANCAMENTOS}/11/historico`,
    );
    expect(historico.request.params.get("limite")).toBe("50");
    historico.flush({
      itens: [
        {
          id: 1,
          ocorridoEm: "2026-11-10T12:30:00Z",
          autorUsuarioId: 7,
          operacao: "ALTERAR",
          antes: { valorCentavos: 40000, descricao: "Mercado", contaId: 1, categoriaId: 9 },
          depois: { valorCentavos: 45000, descricao: "Mercado", contaId: 1, categoriaId: 9 },
        },
      ],
      proximoCursor: null,
      temMais: false,
    });
    detectar();

    const dialogo = elemento().querySelector('[role="dialog"]');
    expect(dialogo).not.toBeNull();
    expect(dialogo?.textContent).toContain("Alterado");
    expect(dialogo?.textContent).toContain("Você");
    expect(dialogo?.textContent).toContain("R$ 400,00");
    expect(dialogo?.textContent).toContain("R$ 450,00");
    expect(document.activeElement).toBe(elemento().querySelector("#titulo-historico"));

    (document.activeElement as HTMLElement).dispatchEvent(
      new KeyboardEvent("keydown", { key: "Escape", bubbles: true }),
    );
    detectar();

    expect(elemento().querySelector('[role="dialog"]')).toBeNull();
    expect(document.activeElement).toBe(abrirHistorico);
  });

  it("cria transferência e ajuste pelo formulário com Idempotency-Key e vê as linhas na lista", async () => {
    await preparar();
    const lancamentos = await harness.navigateByUrl("/financas/lancamentos", LancamentosFinanceirosComponent);
    carregarLancamentos({ itens: [], proximoCursor: null, temMais: false });

    // Transferência: um par de pernas, sem categoria e com as duas contas.
    lancamentos.form.controls.tipo.setValue("TRANSFERENCIA");
    lancamentos.form.patchValue({
      descricao: "Para a poupança",
      valorCentavos: 50000,
      data: "2026-11-20",
      contaId: 1,
      contaDestinoId: 2,
    });
    detectar();
    clicar("Transferir");

    const transferencia = http.expectOne(
      (req) => req.method === "POST" && req.url === `${API_BASE}/financas/transferencias`,
    );
    expect(transferencia.request.body).toEqual({
      contaOrigemId: 1,
      contaDestinoId: 2,
      valorCentavos: 50000,
      data: "2026-11-20",
      pagoEm: null,
      descricao: "Para a poupança",
    });
    expect(transferencia.request.headers.get("Idempotency-Key")).toMatch(CABECALHO_UUID);
    transferencia.flush({
      grupoId: "g-2",
      contaOrigemId: 1,
      contaDestinoId: 2,
      valorCentavos: 50000,
      moeda: "BRL",
      data: "2026-11-20",
      pagoEm: null,
      descricao: "Para a poupança",
      versao: 0,
    });
    // O par volta **pendente** (`pagoEm: null`) para provar o badge dentro da linha: o "Pendente" do `<option>` do
    // filtro de situação não é evidência do badge.
    carregarLancamentos({
      itens: [
        { ...TRANSFERENCIA_SAIDA, pagoEm: null },
        { ...TRANSFERENCIA_ENTRADA, pagoEm: null },
      ],
      proximoCursor: null,
      temMais: false,
    });
    expect(texto()).toContain("Transferência criada.");
    const linhaCriada = elemento().querySelector<HTMLLIElement>("li.lancamento-item.transferencia");
    expect(linhaCriada).not.toBeNull();
    const textoDaLinhaCriada = (linhaCriada?.textContent ?? "").replace(/\s+/g, " ");
    expect(textoDaLinhaCriada).toContain("Para a poupança");
    expect(textoDaLinhaCriada).toContain("Corrente → Poupança");
    expect(textoDaLinhaCriada).toContain("R$ 500,00");
    expect(textoDaLinhaCriada).toContain("Pendente");

    // Ajuste: direção própria, sem categoria, rota `/ajustes`.
    lancamentos.form.controls.tipo.setValue("AJUSTE");
    lancamentos.form.patchValue({
      direcaoAjuste: "POSITIVO",
      descricao: "Conciliação",
      valorCentavos: 2500,
      data: "2026-11-21",
      contaId: 1,
    });
    detectar();
    clicar("Adicionar ajuste");

    const ajuste = http.expectOne((req) => req.method === "POST" && req.url === `${API_BASE}/financas/ajustes`);
    expect(ajuste.request.body).toEqual({
      direcao: "POSITIVO",
      descricao: "Conciliação",
      valorCentavos: 2500,
      data: "2026-11-21",
      pagoEm: null,
      contaId: 1,
      observacao: null,
    });
    expect(ajuste.request.headers.get("Idempotency-Key")).toMatch(CABECALHO_UUID);
    ajuste.flush(AJUSTE);
    carregarLancamentos({ itens: [AJUSTE], proximoCursor: null, temMais: false });
    expect(texto()).toContain("Ajuste criado.");
    expect(texto()).toContain("Ajuste de entrada");
    expect(texto()).toContain("+ R$ 25,00");
    expect(texto()).toContain("Sem categoria");
  });

  it("prepara o lançamento rápido com Alt+N, salva e aplica ?novo=1 só com o valor 1 (F1-T09/F1-T10)", async () => {
    await preparar();
    const lancamentos = await harness.navigateByUrl("/financas/lancamentos", LancamentosFinanceirosComponent);
    carregarLancamentos();

    const atalho = new KeyboardEvent("keydown", {
      key: "n",
      code: "KeyN",
      altKey: true,
      bubbles: true,
      cancelable: true,
    });
    document.dispatchEvent(atalho);
    detectar();

    expect(atalho.defaultPrevented).toBeTrue();
    expect(lancamentos.entradaRapida).toBeTrue();
    expect(lancamentos.form.controls.tipo.value).toBe("DESPESA");
    expect(lancamentos.form.controls.data.value).toBe(dataHojeApi());
    expect(lancamentos.form.controls.pago.value).toBeFalse();
    expect(document.activeElement).toBe(elemento().querySelector("#lancamento-descricao"));
    expect(
      Array.from(elemento().querySelectorAll<HTMLOptionElement>("#lancamento-tipo option")).map((opcao) =>
        (opcao.textContent ?? "").trim(),
      ),
    ).toEqual(["Despesa", "Receita"]);

    lancamentos.form.patchValue({
      descricao: "Café",
      valorCentavos: 1500,
      data: "2026-11-29",
      contaId: 1,
      categoriaId: 9,
    });
    detectar();
    clicar("Adicionar lançamento");

    const criacao = http.expectOne((req) => req.method === "POST" && req.url === API_LANCAMENTOS);
    expect(criacao.request.body).toEqual({
      tipo: "DESPESA",
      descricao: "Café",
      valorCentavos: 1500,
      data: "2026-11-29",
      pagoEm: null,
      contaId: 1,
      categoriaId: 9,
      observacao: null,
    });
    expect(criacao.request.headers.get("Idempotency-Key")).toMatch(CABECALHO_UUID);
    criacao.flush(lancamentoDe({ id: 16, descricao: "Café", valorCentavos: 1500, data: "2026-11-29" }));
    carregarLancamentos();
    expect(texto()).toContain("Lançamento criado.");
    expect(lancamentos.entradaRapida).toBeFalse();

    // `?novo=1` prepara o rápido e sai da URL canônica (sem `novo`). Só no `ngOnInit`: navegar entre query
    // params da mesma rota reusa o componente, então o teste sai e volta ao módulo (D269).
    await harness.navigateByUrl("/home", HomeStubComponent);
    const comNovo = await harness.navigateByUrl(
      "/financas/lancamentos?novo=1",
      LancamentosFinanceirosComponent,
    );
    await harness.fixture.whenStable();
    carregarLancamentos();
    expect(comNovo.entradaRapida).toBeTrue();
    expect(TestBed.inject(Router).url).toBe("/financas/lancamentos");
    expect(document.activeElement).toBe(elemento().querySelector("#lancamento-descricao"));

    // Qualquer outro valor (ou ausência) não prepara nada.
    await harness.navigateByUrl("/home", HomeStubComponent);
    const semNovo = await harness.navigateByUrl(
      "/financas/lancamentos?novo=0",
      LancamentosFinanceirosComponent,
    );
    await harness.fixture.whenStable();
    carregarLancamentos();
    expect(TestBed.inject(Router).url).toBe("/financas/lancamentos");
    expect(semNovo.entradaRapida).toBeFalse();
    expect(document.activeElement).not.toBe(elemento().querySelector("#lancamento-descricao"));
  });

  it("aplica o lote atômico pela seleção e, no 401, limpa a tela sem gravar em storage (W4)", async () => {
    // Spy instalado antes do `RouterTestingHarness`/navegação: a carga inicial e o lote também não podem gravar (W4).
    const gravar = spyOn(Storage.prototype, "setItem").and.callThrough();
    await preparar();
    gravar.calls.reset();
    const lancamentos = await harness.navigateByUrl("/financas/lancamentos", LancamentosFinanceirosComponent);
    carregarLancamentos({ itens: [MERCADO, ALUGUEL], proximoCursor: null, temMais: false });

    const caixas = Array.from(
      elemento().querySelectorAll<HTMLInputElement>('input[aria-label^="Selecionar lançamento"]'),
    );
    expect(caixas.length).toBe(2);
    caixas[0]?.click();
    caixas[1]?.click();
    detectar();
    expect(texto()).toContain("2 selecionado(s)");

    lancamentos.loteForm.controls.pagoEm.setValue("2026-11-30");
    detectar();
    clicar("Marcar pago");

    const lote = http.expectOne((req) => req.method === "POST" && req.url === `${API_LANCAMENTOS}/acoes-em-lote`);
    expect(lote.request.body).toEqual({
      acao: "MARCAR_PAGO",
      pagoEm: "2026-11-30",
      itens: [
        { id: 11, versao: 0 },
        { id: 12, versao: 0 },
      ],
    });
    expect(lote.request.headers.has("Idempotency-Key")).toBeFalse();
    lote.flush({ afetados: 2 });
    carregarLancamentos({
      itens: [
        { ...MERCADO, pagoEm: "2026-11-30", versao: 1 },
        { ...ALUGUEL, pagoEm: "2026-11-30", versao: 1 },
      ],
      proximoCursor: null,
      temMais: false,
    });
    expect(texto()).toContain("2 lançamentos marcados como pagos.");
    expect(lancamentos.selecionados.size).toBe(0);

    // 401 em uma leitura: o forkJoin falha e a tela descarta lista, filtros, seleção e memória do rápido (W4).
    clicar("Atualizar");
    responderContas([CONTA_CORRENTE, CONTA_POUPANCA]);
    responderCategorias([CATEGORIA_MERCADO, CATEGORIA_ALUGUEL, CATEGORIA_SALARIO]);
    http
      .expectOne((req) => req.method === "GET" && req.url === `${API_LANCAMENTOS}/consulta`)
      .flush({ code: "NAO_AUTENTICADO", message: "Sessão expirada." }, { status: 401, statusText: "Unauthorized" });
    detectar();

    expect(lancamentos.lancamentos.length).toBe(0);
    expect(lancamentos.contas.length).toBe(0);
    expect(lancamentos.categorias.length).toBe(0);
    expect(lancamentos.selecionados.size).toBe(0);
    expect(lancamentos.filtros).toEqual({
      de: null,
      ate: null,
      contaId: null,
      categoriaId: null,
      status: null,
      tipo: null,
      texto: null,
    });
    expect(texto()).toContain("Sua sessão expirou. Entre novamente para continuar.");
    expect(texto()).not.toContain("Mercado");
    expect(gravar).not.toHaveBeenCalled();
  });

  it("mostra saldos e resumo exatamente como o servidor devolveu e navega com os filtros do mês", async () => {
    // Spy antes do harness/navegação: nenhuma tela de saldos/resumo pode gravar em storage (W4).
    const gravar = spyOn(Storage.prototype, "setItem").and.callThrough();
    await preparar();
    gravar.calls.reset();
    const contas = await harness.navigateByUrl("/financas/contas", ContasComponent);
    responderContas([CONTA_CORRENTE, CONTA_CARTAO_ARQUIVADA]);
    responderSaldos(saldosDe([SALDO_CORRENTE], 394500, 229500));
    detectar();

    expect(texto()).toContain("Corrente");
    expect(texto()).toContain("Cartão");
    expect(texto()).toContain("R$ 3.945,00");
    expect(texto()).toContain("R$ 2.295,00");
    // A tela não soma os blocos: 394500 + 1500 = 396000 não aparece no total padrão (só com arquivadas).
    expect(texto()).not.toContain("R$ 3.960,00");

    const incluirArquivadas = elemento().querySelector<HTMLInputElement>(
      'form.saldo-filtros input[type="checkbox"]',
    );
    expect(incluirArquivadas).not.toBeNull();
    incluirArquivadas?.click();
    detectar();
    responderSaldos(saldosDe([SALDO_CORRENTE, SALDO_CARTAO], 396000, 231000), true);
    detectar();

    expect(contas.incluiArquivadas).toBeTrue();
    expect(texto()).toContain("R$ 3.960,00");
    expect(texto()).toContain("R$ 2.310,00");
    expect(elemento().querySelector('ul[aria-label="Contas arquivadas"]')?.textContent).toContain("R$ 15,00");

    const resumo = await harness.navigateByUrl("/financas/resumo", ResumoFinanceiroComponent);
    http.expectOne((req) => req.method === "GET" && req.url === API_RESUMO).flush(RESUMO_MVP);
    detectar();

    expect(resumo.resumo).not.toBeNull();
    expect(texto()).toContain("Hoje é 29/11/2026");
    expect(texto()).toContain("R$ 3.960,00");
    expect(texto()).toContain("R$ 15,00");
    expect(texto()).toContain("R$ 2.310,00");
    expect(texto()).toContain("R$ 3.000,00");
    expect(texto()).toContain("R$ 1.765,00");
    expect(texto()).toContain("R$ 1.235,00");
    expect(texto()).toContain("Moradia");
    expect(texto()).toContain("Alimentação");
    expect(texto()).toContain("Saúde");
    expect(texto()).toContain("Aluguel");
    expect(texto()).toContain("Freela");

    const categorias = Array.from(elemento().querySelectorAll(".categoria-item .categoria-nome")).map(
      (item) => (item.textContent ?? "").trim(),
    );
    expect(categorias).toEqual(["Moradia", "Alimentação", "Saúde"]);

    const verMes = Array.from(elemento().querySelectorAll<HTMLAnchorElement>("a")).find(
      (item) => (item.textContent ?? "").trim() === "Ver lançamentos do mês",
    );
    expect(verMes?.getAttribute("href")).toContain(
      "/financas/lancamentos?de=2026-11-01&ate=2026-11-30",
    );

    verMes?.click();
    await harness.fixture.whenStable();
    detectar();

    expect(TestBed.inject(Router).url).toBe("/financas/lancamentos?de=2026-11-01&ate=2026-11-30");
    const consulta = http.expectOne((req) => req.method === "GET" && req.url === `${API_LANCAMENTOS}/consulta`);
    expect(consulta.request.params.get("de")).toBe("2026-11-01");
    expect(consulta.request.params.get("ate")).toBe("2026-11-30");
    expect(consulta.request.params.has("texto")).toBeFalse();
    consulta.flush({ itens: [], proximoCursor: null, temMais: false });
    responderContas([CONTA_CORRENTE, CONTA_POUPANCA]);
    responderCategorias([CATEGORIA_MERCADO, CATEGORIA_ALUGUEL, CATEGORIA_SALARIO]);
    detectar();

    expect(texto()).toContain("Filtros ativos");
    expect(texto()).toContain("Nenhum lançamento encontrado com os filtros.");
    expect(TestBed.inject(Router).url).not.toContain("novo");
    expect(gravar).not.toHaveBeenCalled();
  });
});
