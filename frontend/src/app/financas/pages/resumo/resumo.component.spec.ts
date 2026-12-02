import { HttpErrorResponse } from "@angular/common/http";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { provideRouter } from "@angular/router";
import { Observable, Subject, of, throwError } from "rxjs";

import { DespesaPorCategoria, ProximaConta, ResumoFinanceiro } from "../../models/resumo-financeiro";
import { ResumoFinanceiroService } from "../../services/resumo-financeiro.service";
import { ResumoFinanceiroComponent } from "./resumo.component";

function problema(status: number, corpo: Record<string, unknown> = {}): HttpErrorResponse {
  return new HttpErrorResponse({ status, error: corpo, statusText: String(status) });
}

const categoriaMoradia: DespesaPorCategoria = {
  categoriaId: 7,
  nome: "Moradia",
  cor: "#AABBCC",
  centavos: 10000,
};

const categoriaAlimentacao: DespesaPorCategoria = {
  categoriaId: 9,
  nome: "Alimentação",
  cor: null,
  centavos: 5000,
};

const proximaDespesa: ProximaConta = {
  id: 91,
  tipo: "DESPESA",
  descricao: "Aluguel",
  valorCentavos: 5000,
  moeda: "BRL",
  data: "2026-11-30",
  contaId: 12,
  contaNome: "Corrente",
  categoriaId: 8,
  categoriaNome: "Aluguel",
};

const proximaReceita: ProximaConta = {
  id: 92,
  tipo: "RECEITA",
  descricao: "Freela",
  valorCentavos: 250000,
  moeda: "BRL",
  data: "2026-12-05",
  contaId: 13,
  contaNome: "Poupança",
  categoriaId: 20,
  categoriaNome: "Salário",
};

/** Fixture do contrato da §8; os números podem ser incoerentes de propósito para provar que nada é somado. */
function resumoDe(alteracoes: Partial<ResumoFinanceiro> = {}): ResumoFinanceiro {
  return {
    hoje: "2026-11-29",
    mesInicio: "2026-11-01",
    mesFim: "2026-11-30",
    moeda: "BRL",
    saldoTotalCentavos: 123456,
    saldoArquivadasCentavos: 21000,
    saldoPrevistoFimMesCentavos: 115000,
    receitasMesCentavos: 30000,
    despesasMesCentavos: 15000,
    resultadoMesCentavos: 15000,
    despesasPorCategoria: [categoriaMoradia, categoriaAlimentacao],
    proximasContas: [proximaDespesa],
    ...alteracoes,
  };
}

/** Lista de próximas contas com `quantidade` itens distintos, para provar o teto do contrato (10). */
function proximasDe(quantidade: number): ProximaConta[] {
  return Array.from({ length: quantidade }, (_, indice) => ({ ...proximaDespesa, id: indice + 1 }));
}

/** Lista de categorias com `quantidade` itens distintos, para provar o teto defensivo (1.000). */
function categoriasDe(quantidade: number): DespesaPorCategoria[] {
  return Array.from({ length: quantidade }, (_, indice) => ({
    categoriaId: indice + 1,
    nome: `Categoria ${indice + 1}`,
    cor: null,
    centavos: 1,
  }));
}

/** Tabela de respostas fora do contrato da §8: cada caso precisa cair no erro com retry, sem quebrar. */
const casosDeShapeInvalido: Array<{ descricao: string; resposta: unknown }> = [
  { descricao: "despesasPorCategoria nula", resposta: { ...resumoDe(), despesasPorCategoria: null } },
  { descricao: "próxima conta vazia", resposta: resumoDe({ proximasContas: [{} as ProximaConta] }) },
  {
    descricao: "tipo de transferência",
    resposta: resumoDe({
      proximasContas: [{ ...proximaDespesa, tipo: "TRANSFERENCIA" as ProximaConta["tipo"] }],
    }),
  },
  {
    descricao: "valor em texto",
    resposta: resumoDe({
      proximasContas: [{ ...proximaDespesa, valorCentavos: "5000" as unknown as number }],
    }),
  },
  {
    descricao: "categoria sem centavos",
    resposta: resumoDe({
      despesasPorCategoria: [
        { categoriaId: 7, nome: "Moradia", cor: null } as unknown as DespesaPorCategoria,
      ],
    }),
  },
  {
    descricao: "item nulo na lista",
    resposta: resumoDe({ despesasPorCategoria: [null as unknown as DespesaPorCategoria] }),
  },
  { descricao: "hoje com caractere bidi", resposta: resumoDe({ hoje: "2026-11-29\u202e" }) },
  {
    descricao: "data da próxima com caractere de controle",
    resposta: resumoDe({
      proximasContas: [{ ...proximaDespesa, data: "2026-11-30\u0007" }],
    }),
  },
  { descricao: "mês final impossível", resposta: resumoDe({ mesFim: "2026-11-31" }) },
  { descricao: "mais de 10 próximas contas", resposta: resumoDe({ proximasContas: proximasDe(11) }) },
  { descricao: "mais de 1.000 categorias", resposta: resumoDe({ despesasPorCategoria: categoriasDe(1001) }) },
];

describe("ResumoFinanceiroComponent", () => {
  let fixture: ComponentFixture<ResumoFinanceiroComponent>;
  let componente: ResumoFinanceiroComponent;
  let consultar: jasmine.Spy;

  async function montar(resposta: Observable<ResumoFinanceiro> = of(resumoDe())): Promise<void> {
    consultar = jasmine.createSpy("consultar").and.returnValue(resposta);

    await TestBed.configureTestingModule({
      imports: [ResumoFinanceiroComponent],
      providers: [provideRouter([]), { provide: ResumoFinanceiroService, useValue: { consultar } }],
    }).compileComponents();

    fixture = TestBed.createComponent(ResumoFinanceiroComponent);
    componente = fixture.componentInstance;
    fixture.detectChanges();
    fixture.detectChanges();
  }

  function elemento(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function texto(): string {
    return elemento().textContent ?? "";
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
    fixture.detectChanges();
  }

  function linkComTexto(rotulo: string): HTMLAnchorElement {
    const encontrado = Array.from(elemento().querySelectorAll<HTMLAnchorElement>("a")).find(
      (item) => (item.textContent ?? "").trim() === rotulo,
    );
    if (!encontrado) throw new Error(`Link "${rotulo}" não encontrado.`);
    return encontrado;
  }

  function parametrosDoLink(link: HTMLAnchorElement): URLSearchParams {
    return new URL(link.getAttribute("href") ?? "", "http://localhost").searchParams;
  }

  it("carrega ao abrir e mostra os valores e as datas do servidor formatados (RF-060/RN-011/RN-080)", async () => {
    await montar();

    expect(consultar).toHaveBeenCalledTimes(1);
    expect(texto()).toContain("Hoje é 29/11/2026");
    expect(texto()).toContain("Mês de 01/11/2026 a 30/11/2026");
    expect(texto()).toContain("Previsto no fim do mês (30/11/2026), só contas ativas");
    expect(texto()).toContain("O realizado e o previsto acima consideram só as contas ativas");
    expect(texto()).toContain("R$ 1.234,56");
    expect(texto()).toContain("R$ 210,00");
    expect(texto()).toContain("R$ 1.150,00");
    expect(texto()).toContain("R$ 300,00");
    expect(texto()).toContain("R$ 150,00");
    expect(texto()).toContain("R$ 100,00");
    expect(texto()).toContain("R$ 50,00");
    expect(texto()).toContain("Moradia");
    expect(texto()).toContain("Alimentação");
    expect(texto()).toContain("Aluguel");
    expect(texto()).toContain("Corrente");
    expect(texto()).toContain("novembro de 2026");
  });

  it("não soma os blocos de saldo, as categorias nem recalcula o resultado no cliente (ADR-0003/RN-001/RN-015/D243)", async () => {
    await montar(
      of(
        resumoDe({
          saldoTotalCentavos: 123456,
          saldoArquivadasCentavos: 654321,
          saldoPrevistoFimMesCentavos: 500000,
          receitasMesCentavos: 100000,
          despesasMesCentavos: 250000,
          // O servidor manda -987,65; receitas − despesas daria -1.500,00 e a tela não pode recalcular.
          resultadoMesCentavos: -98765,
          despesasPorCategoria: [
            { categoriaId: 7, nome: "Moradia", cor: null, centavos: 11111 },
            { categoriaId: 9, nome: "Alimentação", cor: null, centavos: 22222 },
          ],
          proximasContas: [],
        }),
      ),
    );

    expect(texto()).toContain("R$ 1.234,56");
    expect(texto()).toContain("R$ 6.543,21");
    expect(texto()).toContain("-R$ 987,65");
    expect(texto()).toContain("R$ 111,11");
    expect(texto()).toContain("R$ 222,22");
    // 1.234,56 + 6.543,21 = 7.777,77 (não); 111,11 + 222,22 = 333,33 (não); receitas − despesas = -1.500,00 (não).
    expect(texto()).not.toContain("R$ 7.777,77");
    expect(texto()).not.toContain("R$ 333,33");
    expect(texto()).not.toContain("-R$ 1.500,00");
    expect(componente.resultadoNegativo).toBeTrue();
  });

  it("mostra zero e os estados vazios sem inventar total (CA1)", async () => {
    await montar(
      of(
        resumoDe({
          saldoTotalCentavos: 0,
          saldoArquivadasCentavos: 0,
          saldoPrevistoFimMesCentavos: 0,
          receitasMesCentavos: 0,
          despesasMesCentavos: 0,
          resultadoMesCentavos: 0,
          despesasPorCategoria: [],
          proximasContas: [],
        }),
      ),
    );

    expect(texto()).toContain("R$ 0,00");
    expect(texto()).toContain("Nenhuma despesa registrada no mês.");
    expect(texto()).toContain("Nenhuma conta pendente a partir de hoje.");
    expect(componente.resultadoNegativo).toBeFalse();
  });

  it("formata centavos ímpares (R$ 0,01) e o resultado negativo com o sinal do servidor (RN-001)", async () => {
    await montar(
      of(
        resumoDe({
          saldoTotalCentavos: 1,
          saldoArquivadasCentavos: 0,
          saldoPrevistoFimMesCentavos: 0,
          receitasMesCentavos: 0,
          despesasMesCentavos: 0,
          resultadoMesCentavos: -1,
          despesasPorCategoria: [],
          proximasContas: [],
        }),
      ),
    );

    expect(componente.saldoTotal).toBe("R$ 0,01");
    expect(componente.resultadoDoMes).toBe("-R$ 0,01");
    expect(texto()).toContain("-R$ 0,01");
    expect(texto()).toContain("R$ 0,01");
  });

  it("lista as despesas por categoria na ordem do servidor com cor validada e link para a lista (RF-060.7/F1-T06)", async () => {
    await montar();

    const itens = Array.from(elemento().querySelectorAll(".categoria-item")) as HTMLElement[];
    expect(itens.length).toBe(2);
    expect((itens[0]?.textContent ?? "").trim()).toContain("Moradia");
    expect((itens[1]?.textContent ?? "").trim()).toContain("Alimentação");

    const moradia = itens[0]?.querySelector<HTMLAnchorElement>("a.categoria-nome");
    expect(moradia?.textContent?.trim()).toBe("Moradia");
    expect(moradia?.getAttribute("aria-label")).toBe("Ver lançamentos de Moradia em novembro de 2026");
    const parametros = parametrosDoLink(moradia as HTMLAnchorElement);
    expect(parametros.get("de")).toBe("2026-11-01");
    expect(parametros.get("ate")).toBe("2026-11-30");
    expect(parametros.get("tipo")).toBe("DESPESA");
    expect(parametros.get("categoriaId")).toBe("7");
    expect(parametros.has("texto")).toBeFalse();

    // Cor `#RRGGBB` vira estilo; valor fora do formato cai no neutro e nunca vira CSS arbitrário.
    const marcador = itens[0]?.querySelector<HTMLElement>(".swatch");
    expect(marcador?.style.backgroundColor).toBe("rgb(170, 187, 204)");
    expect(componente.corDaCategoria({ ...categoriaMoradia, cor: "red; background:url(x)" })).toBe(
      "var(--surface-2)",
    );
  });

  it("lista as próximas contas com tipo, data, conta, categoria, sinal e link filtrado (RF-060.8/F1-T06)", async () => {
    await montar(of(resumoDe({ proximasContas: [proximaDespesa, proximaReceita] })));

    const itens = Array.from(elemento().querySelectorAll(".proxima-item")) as HTMLElement[];
    expect(itens.length).toBe(2);

    const despesa = itens[0] as HTMLElement;
    expect(despesa.textContent).toContain("Despesa");
    expect(despesa.textContent).toContain("30/11/2026");
    expect(despesa.textContent).toContain("Aluguel");
    expect(despesa.textContent).toContain("Corrente");
    expect(despesa.textContent).toContain("- R$ 50,00");
    const linkDespesa = despesa.querySelector<HTMLAnchorElement>("a.proxima-link") as HTMLAnchorElement;
    // WCAG 2.5.3: o texto visível ("Ver na lista") abre o nome acessível e continua sendo substring dele.
    expect((linkDespesa.textContent ?? "").trim()).toBe("Ver na lista");
    expect(linkDespesa.getAttribute("aria-label")).toBe("Ver na lista: Aluguel");
    expect(linkDespesa.getAttribute("aria-label")).toContain((linkDespesa.textContent ?? "").trim());
    const filtrosDespesa = parametrosDoLink(linkDespesa);
    expect(filtrosDespesa.get("de")).toBe("2026-11-30");
    expect(filtrosDespesa.get("ate")).toBe("2026-11-30");
    expect(filtrosDespesa.get("tipo")).toBe("DESPESA");
    expect(filtrosDespesa.get("contaId")).toBe("12");
    expect(filtrosDespesa.get("categoriaId")).toBe("8");
    expect(filtrosDespesa.has("status")).toBeFalse();

    const receita = itens[1] as HTMLElement;
    expect(receita.textContent).toContain("Receita");
    expect(receita.textContent).toContain("05/12/2026");
    expect(receita.textContent).toContain("+ R$ 2.500,00");
    expect(receita.querySelector(".badge")?.classList.contains("success")).toBeTrue();
    expect(despesa.querySelector(".badge")?.classList.contains("warning")).toBeTrue();
  });

  it("trata próxima conta com conta/categoria nulas e não envia filtros vazios (RF-060.8)", async () => {
    await montar(
      of(
        resumoDe({
          proximasContas: [
            {
              ...proximaDespesa,
              contaId: null,
              contaNome: null,
              categoriaId: null,
              categoriaNome: null,
            },
          ],
        }),
      ),
    );

    expect(texto()).toContain("Conta não informada");
    expect(texto()).toContain("Sem categoria");

    const parametros = parametrosDoLink(elemento().querySelector("a.proxima-link") as HTMLAnchorElement);
    expect(parametros.has("contaId")).toBeFalse();
    expect(parametros.has("categoriaId")).toBeFalse();
    expect(parametros.get("de")).toBe("2026-11-30");
  });

  it("trata próxima conta com conta/categoria omitidas (campo opcional ausente) e usa os fallbacks (RF-060.8)", async () => {
    const semVinculos = {
      id: 91,
      tipo: "DESPESA",
      descricao: "Aluguel",
      valorCentavos: 5000,
      moeda: "BRL",
      data: "2026-11-30",
    } as unknown as ProximaConta;
    await montar(of(resumoDe({ proximasContas: [semVinculos] })));

    expect(texto()).toContain("Aluguel");
    expect(texto()).toContain("Conta não informada");
    expect(texto()).toContain("Sem categoria");

    const parametros = parametrosDoLink(elemento().querySelector("a.proxima-link") as HTMLAnchorElement);
    expect(parametros.has("contaId")).toBeFalse();
    expect(parametros.has("categoriaId")).toBeFalse();
    expect(parametros.get("de")).toBe("2026-11-30");
  });

  it("aceita categoria com a cor omitida (campo opcional ausente) e usa o marcador neutro", async () => {
    const semCor = { categoriaId: 7, nome: "Moradia", centavos: 1000 } as unknown as DespesaPorCategoria;
    await montar(of(resumoDe({ despesasPorCategoria: [semCor] })));

    expect(texto()).toContain("Moradia");
    expect(componente.corDaCategoria(semCor)).toBe("var(--surface-2)");
    const marcador = elemento().querySelector<HTMLElement>(".swatch");
    expect(marcador?.getAttribute("style")).toContain("var(--surface-2)");
  });

  it("mostra carregando antes da resposta e desabilita o Atualizar", async () => {
    const resposta = new Subject<ResumoFinanceiro>();
    await montar(resposta.asObservable());

    expect(texto()).toContain("Buscando seus números no servidor");
    expect(elemento().querySelector('[role="status"]')?.textContent).toContain("Buscando seus números");
    expect(botao("Atualizar").disabled).toBeTrue();
    expect(texto()).not.toContain("R$ 1.234,56");

    resposta.next(resumoDe());
    resposta.complete();
    fixture.detectChanges();

    expect(texto()).toContain("R$ 1.234,56");
    expect(botao("Atualizar").disabled).toBeFalse();
  });

  it("Atualizar reconsulta e descarta a resposta de uma carga antiga", async () => {
    const primeira = new Subject<ResumoFinanceiro>();
    const segunda = new Subject<ResumoFinanceiro>();
    consultar = jasmine.createSpy("consultar").and.returnValue(primeira.asObservable());

    await TestBed.configureTestingModule({
      imports: [ResumoFinanceiroComponent],
      providers: [provideRouter([]), { provide: ResumoFinanceiroService, useValue: { consultar } }],
    }).compileComponents();
    fixture = TestBed.createComponent(ResumoFinanceiroComponent);
    componente = fixture.componentInstance;
    fixture.detectChanges();

    consultar.and.returnValue(segunda.asObservable());
    componente.carregar();

    primeira.next(resumoDe({ saldoTotalCentavos: 111111 }));
    primeira.complete();
    fixture.detectChanges();
    expect(texto()).not.toContain("R$ 1.111,11");

    segunda.next(resumoDe({ saldoTotalCentavos: 222222 }));
    segunda.complete();
    fixture.detectChanges();
    expect(texto()).toContain("R$ 2.222,22");
    expect(texto()).not.toContain("R$ 1.111,11");
  });

  it("mostra o erro 5xx genérico e recarrega pelo Tentar novamente", async () => {
    await montar(throwError(() => problema(500)));

    expect(texto()).toContain("Não foi possível carregar o resumo");
    expect(texto()).toContain("Não foi possível concluir a ação agora. Tente novamente em alguns instantes.");
    expect(elemento().querySelector('[role="alert"]')?.textContent).toContain("Não foi possível concluir");
    expect(texto()).not.toContain("R$ 1.234,56");

    consultar.and.returnValue(of(resumoDe()));
    clicar("Tentar novamente");

    expect(consultar).toHaveBeenCalledTimes(2);
    expect(texto()).toContain("R$ 1.234,56");
  });

  it("usa a message do Problem Details em 4xx e oferece retry", async () => {
    await montar(throwError(() => problema(404, { code: "NAO_ENCONTRADO", message: "Resumo não disponível." })));

    expect(texto()).toContain("Resumo não disponível.");
    expect(texto()).toContain("Tentar novamente");
  });

  it("foca o erro no DOM e devolve o foco ao carregando e ao título no retry, sem parar no body (WCAG 2.4.3)", async () => {
    await montar(throwError(() => problema(500)));

    const tituloErro = elemento().querySelector<HTMLElement>("#titulo-erro-resumo");
    expect(tituloErro?.getAttribute("tabindex")).toBe("-1");
    expect(document.activeElement).toBe(tituloErro);

    const segunda = new Subject<ResumoFinanceiro>();
    consultar.and.returnValue(segunda.asObservable());
    clicar("Tentar novamente");

    const tituloCarregando = elemento().querySelector<HTMLElement>("#titulo-carregando");
    expect(document.activeElement).toBe(tituloCarregando);

    segunda.next(resumoDe());
    segunda.complete();
    fixture.detectChanges();

    expect(document.activeElement).toBe(elemento().querySelector("h1"));
    expect(texto()).toContain("R$ 1.234,56");
  });

  it("foca o título no sucesso de uma atualização com conteúdo (WCAG 2.4.3)", async () => {
    await montar();

    expect(document.activeElement).not.toBe(elemento().querySelector("h1"));
    clicar("Atualizar");

    expect(document.activeElement).toBe(elemento().querySelector("h1"));
  });

  it("materializa os filtros dos links na resposta e devolve sempre o mesmo objeto (dívida F1-T08)", async () => {
    await montar();

    const categoria = resumoDe().despesasPorCategoria[0];
    const proxima = resumoDe().proximasContas[0];
    const doMes = componente.filtrosDoMes;
    const daCategoria = componente.filtrosDaCategoria(categoria);
    const daProxima = componente.filtrosDaProxima(proxima);

    expect(daCategoria).toEqual({
      de: "2026-11-01",
      ate: "2026-11-30",
      tipo: "DESPESA",
      categoriaId: "7",
    });
    expect(daProxima).toEqual({
      de: "2026-11-30",
      ate: "2026-11-30",
      tipo: "DESPESA",
      contaId: "12",
      categoriaId: "8",
    });
    expect(doMes).toEqual({ de: "2026-11-01", ate: "2026-11-30" });

    // Duas detecções de mudanças não recriam os objetos (o `[queryParams]` não reprocessa a URL a cada CD).
    fixture.detectChanges();
    fixture.detectChanges();
    expect(componente.filtrosDoMes).toBe(doMes);
    expect(componente.filtrosDaCategoria(categoria)).toBe(daCategoria);
    expect(componente.filtrosDaProxima(proxima)).toBe(daProxima);

    // Sem resumo (401), o objeto vazio congelado também é estável.
    consultar.and.returnValue(throwError(() => problema(401, { code: "NAO_AUTENTICADO" })));
    clicar("Atualizar");
    expect(componente.filtrosDaCategoria(categoria)).toEqual({});
    expect(componente.filtrosDaCategoria(categoria)).toBe(componente.filtrosDaCategoria(categoria));
  });

  it("no 401 descarta o resumo da memória e não deixa valor financeiro na tela (W4)", async () => {
    const gravar = spyOn(Storage.prototype, "setItem").and.callThrough();
    localStorage.clear();
    sessionStorage.clear();
    await montar();

    expect(texto()).toContain("R$ 1.234,56");

    consultar.and.returnValue(throwError(() => problema(401, { code: "NAO_AUTENTICADO" })));
    clicar("Atualizar");

    expect(componente.resumo).toBeNull();
    expect(texto()).toContain("Sua sessão expirou. Entre novamente para continuar.");
    expect(texto()).not.toContain("R$ 1.234,56");
    expect(texto()).not.toContain("Moradia");
    expect(texto()).not.toContain("Aluguel");
    expect(gravar).not.toHaveBeenCalled();
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);

    fixture.destroy();
    expect(gravar).not.toHaveBeenCalled();
  });

  for (const caso of casosDeShapeInvalido) {
    it(`resposta fora do contrato (${caso.descricao}) vira erro com retry em vez de quebrar a tela`, async () => {
      await montar(of(caso.resposta as ResumoFinanceiro));

      expect(texto()).toContain("A resposta do servidor veio em um formato inesperado.");
      expect(texto()).toContain("Tentar novamente");
      expect(texto()).not.toContain("R$ 1.234,56");
    });
  }

  it("recarrega pelo Tentar novamente depois de uma resposta fora do contrato", async () => {
    await montar(of({ ...resumoDe(), despesasPorCategoria: null } as unknown as ResumoFinanceiro));
    expect(texto()).toContain("A resposta do servidor veio em um formato inesperado.");

    consultar.and.returnValue(of(resumoDe()));
    clicar("Tentar novamente");

    expect(consultar).toHaveBeenCalledTimes(2);
    expect(texto()).toContain("R$ 1.234,56");
    expect(texto()).not.toContain("formato inesperado");
  });

  it("aceita o teto do contrato de 10 próximas contas (RF-060.8)", async () => {
    await montar(of(resumoDe({ proximasContas: proximasDe(10) })));

    expect(elemento().querySelectorAll(".proxima-item").length).toBe(10);
    expect(texto()).not.toContain("formato inesperado");
  });

  it("exibe — para data inválida em vez da string crua, sem usar Date (RN-080)", async () => {
    await montar();

    expect(componente.formatarData("2026-11-29")).toBe("29/11/2026");
    expect(componente.formatarData("2026-11-31")).toBe("—");
    expect(componente.formatarData("2026-11-29\u202e")).toBe("—");
    expect(componente.formatarData(null)).toBe("—");
  });

  it("moeda fora da escala e valor fora do intervalo seguro são exibidos como —, sem quebrar (F4-T03)", async () => {
    await montar(
      of(
        resumoDe({
          moeda: "JPY",
          saldoTotalCentavos: Number.MAX_SAFE_INTEGER + 2,
          proximasContas: [{ ...proximaDespesa, moeda: "JPY" }],
        }),
      ),
    );

    expect(componente.saldoTotal).toBe("—");
    expect(componente.receitasDoMes).toBe("—");
    expect(texto()).toContain("29/11/2026");
    expect(texto()).toContain("—");
  });

  it("não interpreta HTML vindo do servidor (sem innerHTML)", async () => {
    await montar(
      of(
        resumoDe({
          despesasPorCategoria: [
            { categoriaId: 7, nome: "<b>Moradia</b>", cor: null, centavos: 1000 },
          ],
          proximasContas: [{ ...proximaDespesa, descricao: "<img src=x onerror=alert(1)>Aluguel" }],
        }),
      ),
    );

    expect(elemento().querySelector("img")).toBeNull();
    expect(elemento().querySelector(".categoria-item b")).toBeNull();
    expect(texto()).toContain("<b>Moradia</b>");
    expect(texto()).toContain("<img src=x onerror=alert(1)>Aluguel");
  });

  it("mantém a estrutura acessível: h1, títulos de card, listas rotuladas e nav do módulo", async () => {
    await montar();

    expect(elemento().querySelector("h1")?.textContent?.trim()).toBe("Resumo");
    const titulos = Array.from(elemento().querySelectorAll("h2")).map((item) => (item.textContent ?? "").trim());
    expect(titulos).toContain("Quanto você tem");
    expect(titulos).toContain("Receitas e despesas de novembro de 2026");
    expect(titulos).toContain("Onde você gastou");
    expect(titulos).toContain("O que vence a partir de hoje");
    expect(elemento().querySelector('ul[aria-label="Despesas por categoria no mês"]')).not.toBeNull();
    expect(elemento().querySelector('ul[aria-label="Próximas contas pendentes"]')).not.toBeNull();
    expect(elemento().querySelector("dl.saldo-totais")?.getAttribute("aria-live")).toBe("polite");
    expect(elemento().querySelector("dl.fluxos-totais")?.getAttribute("aria-live")).toBe("polite");

    const nav = elemento().querySelector('nav[aria-label="Telas de Finanças"]');
    expect(nav).not.toBeNull();
    expect(nav?.querySelectorAll("a").length).toBe(4);
    expect(linkComTexto("Ver lançamentos do mês").getAttribute("href")).toContain("/financas/lancamentos");
  });

  it("não grava nada no storage ao carregar nem ao destruir (W4)", async () => {
    const gravar = spyOn(Storage.prototype, "setItem").and.callThrough();
    localStorage.clear();
    sessionStorage.clear();

    await montar();
    expect(gravar).not.toHaveBeenCalled();
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);

    fixture.destroy();
    expect(gravar).not.toHaveBeenCalled();
  });
});
