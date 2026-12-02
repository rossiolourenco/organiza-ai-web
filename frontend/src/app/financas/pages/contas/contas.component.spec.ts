import { HttpErrorResponse } from "@angular/common/http";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { provideRouter } from "@angular/router";
import { Observable, Subject, of, throwError } from "rxjs";

import { dataHojeApi } from "../../dominio/data";
import { ContaFinanceira } from "../../models/conta-financeira";
import { SaldosDoEspaco } from "../../models/saldo-financeiro";
import { ContaFinanceiraService } from "../../services/conta-financeira.service";
import { SaldoFinanceiroService } from "../../services/saldo-financeiro.service";
import { ContasComponent } from "./contas.component";

const contaCorrente: ContaFinanceira = {
  id: 42,
  nome: "Conta corrente",
  tipo: "CORRENTE",
  saldoInicialCentavos: 123456,
  dataSaldoInicial: "2026-11-01",
  moeda: "BRL",
  cor: "#2F6FED",
  icone: "bank",
  arquivada: false,
  arquivadoEm: null,
  versao: 0,
  criadoEm: "2026-11-29T15:04:05Z",
  atualizadoEm: "2026-11-29T15:04:05Z",
};

const contaNegativa: ContaFinanceira = {
  ...contaCorrente,
  id: 44,
  nome: "Cheque especial",
  saldoInicialCentavos: -5000,
  versao: 2,
};

const contaArquivada: ContaFinanceira = {
  id: 43,
  nome: "Poupança antiga",
  tipo: "POUPANCA",
  saldoInicialCentavos: 0,
  dataSaldoInicial: "2025-01-10",
  moeda: "BRL",
  cor: null,
  icone: null,
  arquivada: true,
  arquivadoEm: "2026-11-02T10:00:00Z",
  versao: 1,
  criadoEm: "2025-01-10T12:00:00Z",
  atualizadoEm: "2026-11-02T10:00:00Z",
};

function problema(status: number, corpo: Record<string, unknown> = {}): HttpErrorResponse {
  return new HttpErrorResponse({ status, error: corpo, statusText: String(status) });
}

interface OpcoesSaldos {
  hoje?: string;
  data?: string;
  incluirArquivadas?: boolean;
  realizado?: Record<number, number>;
  previsto?: Record<number, number>;
  totalRealizadoCentavos?: number;
  totalPrevistoCentavos?: number;
}

/**
 * Fixture da resposta de `GET /api/financas/saldos`: por padrão as arquivadas ficam fora (RN-015) e realizado/
 * previsto valem o saldo inicial. Os totais podem ser forçados para provar que a tela **não** soma no cliente.
 */
function saldosDe(contas: ContaFinanceira[], opcoes: OpcoesSaldos = {}): SaldosDoEspaco {
  const visiveis = opcoes.incluirArquivadas ? contas : contas.filter((conta) => !conta.arquivada);
  const linhas = visiveis.map((conta) => ({
    contaId: conta.id,
    nome: conta.nome,
    tipo: conta.tipo,
    moeda: conta.moeda,
    arquivada: conta.arquivada,
    saldoInicialCentavos: conta.saldoInicialCentavos,
    dataSaldoInicial: conta.dataSaldoInicial,
    saldoRealizadoCentavos: opcoes.realizado?.[conta.id] ?? conta.saldoInicialCentavos,
    saldoPrevistoCentavos: opcoes.previsto?.[conta.id] ?? conta.saldoInicialCentavos,
  }));

  return {
    hoje: opcoes.hoje ?? "2026-11-29",
    data: opcoes.data ?? opcoes.hoje ?? "2026-11-29",
    moeda: linhas[0]?.moeda ?? "BRL",
    contas: linhas,
    totalRealizadoCentavos:
      opcoes.totalRealizadoCentavos ?? linhas.reduce((soma, linha) => soma + linha.saldoRealizadoCentavos, 0),
    totalPrevistoCentavos:
      opcoes.totalPrevistoCentavos ?? linhas.reduce((soma, linha) => soma + linha.saldoPrevistoCentavos, 0),
  };
}

/** Valores parciais do formulário tipado do componente (usado para dirigir a tela sem o DOM). */
interface ValoresFormulario {
  nome?: string;
  tipo?: "CORRENTE" | "POUPANCA" | "CARTEIRA" | "INVESTIMENTO" | "OUTRA";
  saldoInicialCentavos?: number | null;
  saldoNegativo?: boolean;
  dataSaldoInicial?: string | null;
  usarCor?: boolean;
  cor?: string;
  icone?: string;
}

describe("ContasComponent", () => {
  let fixture: ComponentFixture<ContasComponent>;
  let componente: ContasComponent;
  let listar: jasmine.Spy;
  let criar: jasmine.Spy;
  let atualizar: jasmine.Spy;
  let arquivar: jasmine.Spy;
  let desarquivar: jasmine.Spy;
  let excluir: jasmine.Spy;
  let consultarSaldos: jasmine.Spy;

  async function montar(
    contas: ContaFinanceira[] = [contaCorrente, contaArquivada],
    respostaSaldos?: SaldosDoEspaco,
    primeiraConsulta?: Observable<SaldosDoEspaco>,
  ): Promise<void> {
    listar = jasmine.createSpy("listar").and.returnValue(of(contas));
    criar = jasmine.createSpy("criar").and.returnValue(of(contaCorrente));
    atualizar = jasmine.createSpy("atualizar").and.returnValue(of(contaCorrente));
    arquivar = jasmine.createSpy("arquivar").and.returnValue(of(contaArquivada));
    desarquivar = jasmine.createSpy("desarquivar").and.returnValue(of(contaCorrente));
    excluir = jasmine.createSpy("excluir").and.returnValue(of(undefined));
    consultarSaldos = jasmine
      .createSpy("consultar")
      .and.callFake((data: string | null, incluirArquivadas: boolean) =>
        primeiraConsulta ?? of(respostaSaldos ?? saldosDe(contas, { data: data ?? undefined, incluirArquivadas })),
      );

    await TestBed.configureTestingModule({
      imports: [ContasComponent],
      providers: [
        provideRouter([]),
        {
          provide: ContaFinanceiraService,
          useValue: { listar, criar, atualizar, arquivar, desarquivar, excluir },
        },
        {
          provide: SaldoFinanceiroService,
          useValue: { consultar: consultarSaldos },
        },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(ContasComponent);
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

  function botoesDaLista(rotuloDaLista: string): HTMLButtonElement[] {
    const lista = elemento().querySelector(`ul[aria-label="${rotuloDaLista}"]`);
    return Array.from(lista?.querySelectorAll("button") ?? []);
  }

  function botao(rotulo: string, lista = "Contas ativas"): HTMLButtonElement {
    const encontrado = botoesDaLista(lista).find((item) => (item.textContent ?? "").trim() === rotulo);
    if (!encontrado) throw new Error(`Botão "${rotulo}" não encontrado em ${lista}.`);
    return encontrado;
  }

  function clicar(rotulo: string, lista = "Contas ativas"): void {
    botao(rotulo, lista).click();
    fixture.detectChanges();
  }

  function enviar(): void {
    (elemento().querySelector(".grid form") as HTMLFormElement).dispatchEvent(new Event("submit"));
    fixture.detectChanges();
  }

  function preencher(valores: ValoresFormulario): void {
    componente.form.patchValue(valores);
    fixture.detectChanges();
  }

  function entradaDinheiro(): HTMLInputElement {
    return elemento().querySelector("app-campo-dinheiro input") as HTMLInputElement;
  }

  function entradaData(): HTMLInputElement {
    return elemento().querySelector("#conta-data-saldo") as HTMLInputElement;
  }

  function entradaSaldo(): HTMLInputElement {
    return elemento().querySelector("#saldo-data") as HTMLInputElement;
  }

  function botaoSaldos(rotulo: string): HTMLButtonElement {
    const card = elemento().querySelector(".saldos");
    const encontrado = Array.from(card?.querySelectorAll("button") ?? []).find(
      (item) => (item.textContent ?? "").trim() === rotulo,
    );
    if (!encontrado) throw new Error(`Botão "${rotulo}" não encontrado no card de saldos.`);
    return encontrado as HTMLButtonElement;
  }

  function enviarSaldos(): void {
    const form = elemento().querySelector(".saldos form") as HTMLFormElement | null;
    if (!form) throw new Error("Formulário de saldos não encontrado.");
    form.dispatchEvent(new Event("submit"));
    fixture.detectChanges();
  }

  function botaoAtualizar(): HTMLButtonElement {
    const encontrado = Array.from(elemento().querySelectorAll(".page-actions button")).find(
      (item) => (item.textContent ?? "").trim() === "Atualizar",
    );
    if (!encontrado) throw new Error("Botão Atualizar não encontrado.");
    return encontrado as HTMLButtonElement;
  }

  function preencherContaNova(): void {
    preencher({
      nome: "Carteira",
      tipo: "CARTEIRA",
      saldoInicialCentavos: 98765,
      dataSaldoInicial: "2026-11-15",
      usarCor: false,
      icone: "wallet",
    });
  }

  it("lista as contas do espaço com valores e datas em pt-BR (RF-03)", async () => {
    await montar();

    expect(listar).toHaveBeenCalledOnceWith(true);
    expect(texto()).toContain("Conta corrente");
    expect(texto()).toContain("Poupança antiga");
    expect(texto()).toContain("R$ 1.234,56");
    expect(texto()).toContain("R$ 0,00");
    expect(texto()).toContain("01/11/2026");
    expect(texto()).toContain("10/01/2025");
    expect(texto()).toContain("Arquivada");
    expect(texto()).toContain("1 ativa · 1 arquivada");
  });

  it("mostra o vazio quando o espaço não tem contas", async () => {
    await montar([]);

    expect(texto()).toContain("Nenhuma conta ainda");
    expect(texto()).toContain("0 ativas · 0 arquivadas");
  });

  it("separa ativas de arquivadas mesmo quando só existem arquivadas", async () => {
    await montar([contaArquivada]);

    expect(texto()).toContain("Nenhuma conta ativa.");
    expect(texto()).toContain("Poupança antiga");
    expect(botoesDaLista("Contas arquivadas").map((item) => (item.textContent ?? "").trim())).toContain(
      "Desarquivar",
    );
  });

  it("usa a moeda da própria conta na exibição, sem converter (RN-005)", async () => {
    await montar([{ ...contaCorrente, moeda: "USD", saldoInicialCentavos: 100 }]);

    expect(texto()).toContain("US$ 1,00");
    expect(texto()).not.toContain("R$ 1,00");
  });

  it("mostra realizado, previsto e totais do servidor com o hoje devolvido (RN-010/RN-011/RN-080)", async () => {
    await montar();

    expect(consultarSaldos).toHaveBeenCalledWith(null, false);
    expect(componente.formSaldos.controls.data.value).toBe("2026-11-29");
    expect(entradaSaldo().value).toBe("29/11/2026");
    expect(texto()).toContain("Realizado em 29/11/2026");
    expect(texto()).toContain("Previsto em 29/11/2026");
    expect(componente.totalRealizado).toBe("R$ 1.234,56");
    expect(componente.totalPrevisto).toBe("R$ 1.234,56");
    expect(texto()).toContain(
      "Os totais vêm do servidor e somam as contas incluídas no saldo. Contas arquivadas ficam fora por padrão.",
    );
  });

  it("aplica a data escolhida e mostra o previsto do servidor, ancorado no hoje (RF-012.1/RN-011)", async () => {
    await montar();
    consultarSaldos.and.returnValue(
      of(
        saldosDe([contaCorrente], {
          hoje: "2026-11-29",
          data: "2026-12-31",
          realizado: { 42: 124900 },
          previsto: { 42: 104900 },
        }),
      ),
    );

    componente.formSaldos.controls.data.setValue("2026-12-31");
    consultarSaldos.calls.reset();
    enviarSaldos();

    expect(consultarSaldos).toHaveBeenCalledWith("2026-12-31", false);
    expect(texto()).toContain("Realizado em 31/12/2026");
    expect(texto()).toContain("Previsto em 31/12/2026");
    expect(componente.totalRealizado).toBe("R$ 1.249,00");
    expect(componente.totalPrevisto).toBe("R$ 1.049,00");
    expect(texto()).toContain("O previsto parte do realizado de hoje (29/11/2026)");
  });

  it("não consulta data vazia e o botão Hoje usa o hoje do servidor (D167)", async () => {
    await montar();
    consultarSaldos.calls.reset();

    componente.formSaldos.controls.data.setValue(null);
    enviarSaldos();

    expect(consultarSaldos).not.toHaveBeenCalled();
    expect(texto()).toContain("Informe a data de referência ou use Hoje.");
    expect(document.activeElement).toBe(entradaSaldo());

    botaoSaldos("Hoje").click();
    fixture.detectChanges();

    expect(consultarSaldos).toHaveBeenCalledWith(null, false);
    expect(componente.formSaldos.controls.data.value).toBe("2026-11-29");
    expect(texto()).not.toContain("Informe a data de referência ou use Hoje.");
  });

  it("não consulta data parcial e mantém o campo em foco (D167)", async () => {
    await montar();
    consultarSaldos.calls.reset();

    const entrada = entradaSaldo();
    entrada.value = "31/12";
    entrada.dispatchEvent(new Event("input"));
    fixture.detectChanges();
    enviarSaldos();

    expect(consultarSaldos).not.toHaveBeenCalled();
    expect(document.activeElement).toBe(entrada);
    expect(texto()).toContain("Informe a data de referência ou use Hoje.");
  });

  it("usa o hoje e a data devolvidos pelo servidor, nunca a data do navegador (RN-080)", async () => {
    await montar([contaCorrente], saldosDe([contaCorrente], { hoje: "2001-02-03" }));

    expect(componente.formSaldos.controls.data.value).toBe("2001-02-03");
    expect(entradaSaldo().value).toBe("03/02/2001");
    expect(texto()).toContain("Realizado em 03/02/2001");
  });

  it("inclui contas arquivadas só quando marcado e exibe os totais do servidor sem somar (RN-015/D168)", async () => {
    await montar();
    consultarSaldos.and.returnValue(
      of(
        saldosDe([contaCorrente, contaArquivada], {
          incluirArquivadas: true,
          realizado: { 42: 100, 43: 777 },
          previsto: { 42: 100, 43: 888 },
          totalRealizadoCentavos: 999999,
          totalPrevistoCentavos: 888888,
        }),
      ),
    );

    componente.formSaldos.controls.incluirArquivadas.setValue(true);
    fixture.detectChanges();

    expect(consultarSaldos).toHaveBeenCalledWith("2026-11-29", true);
    expect(texto()).toContain("R$ 7,77");
    expect(texto()).toContain("R$ 8,88");
    // Totais do servidor (R$ 9.999,99/R$ 8.888,88), não a soma das linhas (R$ 8,77/R$ 9,88): nada é somado aqui.
    expect(componente.totalRealizado).toBe("R$ 9.999,99");
    expect(componente.totalPrevisto).toBe("R$ 8.888,88");
    expect(texto()).toContain("incluem as contas arquivadas porque você as incluiu.");
  });

  it("mostra erro dos saldos sem esconder a lista e tenta novamente (D170)", async () => {
    await montar();
    consultarSaldos.and.returnValue(throwError(() => problema(500)));
    consultarSaldos.calls.reset();

    componente.recarregarSaldos();
    fixture.detectChanges();

    expect(consultarSaldos).toHaveBeenCalledOnceWith("2026-11-29", false);
    expect(texto()).toContain("Não foi possível carregar os saldos.");
    expect(texto()).toContain("Conta corrente");
    expect(elemento().querySelector("ul[aria-label='Contas ativas']")).not.toBeNull();
    expect(componente.saldos).toBeNull();

    consultarSaldos.and.returnValue(of(saldosDe([contaCorrente, contaArquivada])));
    botaoSaldos("Tentar novamente os saldos").click();
    fixture.detectChanges();

    expect(consultarSaldos.calls.mostRecent().args).toEqual(["2026-11-29", false]);
    expect(texto()).not.toContain("Não foi possível carregar os saldos.");
    expect(componente.saldos?.contas.length).toBe(1);
  });

  it("marca o campo de data quando o servidor devolve errors[data] (ADR-0007)", async () => {
    await montar();
    consultarSaldos.and.returnValue(
      throwError(() =>
        problema(400, {
          code: "VALOR_INVALIDO",
          message: "Data inválida. Use AAAA-MM-DD.",
          errors: [{ campo: "data", mensagem: "Data inválida. Use AAAA-MM-DD." }],
        }),
      ),
    );

    componente.formSaldos.controls.data.setValue("2026-12-31");
    enviarSaldos();

    expect(componente.erroSaldosCampo).toBe("Data inválida. Use AAAA-MM-DD.");
    expect(entradaSaldo().getAttribute("aria-invalid")).toBe("true");
    expect(texto()).toContain("Data inválida. Use AAAA-MM-DD.");
  });

  it("não apaga a data digitada quando a primeira carga de saldos resolve depois (D174)", async () => {
    const primeira = new Subject<SaldosDoEspaco>();
    await montar([contaCorrente], undefined, primeira.asObservable());

    const entrada = entradaSaldo();
    entrada.value = "31/12/2026";
    entrada.dispatchEvent(new Event("input"));
    fixture.detectChanges();

    expect(componente.formSaldos.controls.data.value).toBe("2026-12-31");
    expect(componente.formSaldos.controls.data.dirty).toBeTrue();

    primeira.next(saldosDe([contaCorrente], { hoje: "2026-11-29" }));
    primeira.complete();
    fixture.detectChanges();

    // A resposta preenche os totais, mas não sobrescreve a digitação em andamento.
    expect(componente.saldos?.data).toBe("2026-11-29");
    expect(componente.formSaldos.controls.data.value).toBe("2026-12-31");
    expect(entradaSaldo().value).toBe("31/12/2026");
  });

  it("retry de 'Ver saldo' repete a data pedida mesmo depois de a consulta falhar (D171/D174)", async () => {
    await montar();
    componente.formSaldos.controls.data.setValue("2026-12-31");
    consultarSaldos.calls.reset();
    consultarSaldos.and.returnValue(throwError(() => problema(500)));

    enviarSaldos();

    expect(consultarSaldos).toHaveBeenCalledOnceWith("2026-12-31", false);
    expect(texto()).toContain("Não foi possível carregar os saldos.");
    expect(componente.saldos).toBeNull();

    consultarSaldos.calls.reset();
    consultarSaldos.and.returnValue(of(saldosDe([contaCorrente], { data: "2026-12-31" })));
    botaoSaldos("Tentar novamente os saldos").click();
    fixture.detectChanges();

    // O retry usa a data pedida, não a última data que chegou a ser aplicada (2026-11-29).
    expect(consultarSaldos).toHaveBeenCalledOnceWith("2026-12-31", false);
    expect(componente.saldos?.data).toBe("2026-12-31");
    expect(texto()).toContain("Realizado em 31/12/2026");
  });

  it("recarga de fundo durante 'Ver saldo' usa a data pedida e descarta a resposta antiga (D171/D174)", async () => {
    await montar();
    const emVoo = new Subject<SaldosDoEspaco>();
    const recarga = new Subject<SaldosDoEspaco>();
    consultarSaldos.calls.reset();
    consultarSaldos.and.returnValues(emVoo.asObservable(), recarga.asObservable());

    componente.formSaldos.controls.data.setValue("2026-12-31");
    enviarSaldos();

    expect(consultarSaldos).toHaveBeenCalledOnceWith("2026-12-31", false);
    expect(componente.saldosCarregando).toBeTrue();

    componente.formSaldos.controls.incluirArquivadas.setValue(true);
    fixture.detectChanges();

    expect(consultarSaldos).toHaveBeenCalledTimes(2);
    expect(consultarSaldos.calls.mostRecent().args).toEqual(["2026-12-31", true]);

    // A resposta da consulta substituída (geração anterior) não pode vencer a recarga disparada depois.
    emVoo.next(saldosDe([contaCorrente], { data: "2026-12-31", totalRealizadoCentavos: 111 }));
    emVoo.complete();
    fixture.detectChanges();

    expect(componente.saldosCarregando).toBeTrue();
    expect(componente.totalRealizado).not.toBe("R$ 1,11");

    recarga.next(saldosDe([contaCorrente], { data: "2026-12-31", incluirArquivadas: true }));
    recarga.complete();
    fixture.detectChanges();

    expect(componente.saldosCarregando).toBeFalse();
    expect(componente.saldos?.data).toBe("2026-12-31");
    expect(texto()).toContain("Realizado em 31/12/2026");
  });

  it("mantém a região viva dos totais no DOM e marca a seção ocupada durante a consulta (WCAG 4.1.3)", async () => {
    const pendente = new Subject<SaldosDoEspaco>();
    await montar([contaCorrente], undefined, pendente.asObservable());

    const secao = elemento().querySelector(".saldos") as HTMLElement;
    const regiao = secao.querySelector(".saldo-totais") as HTMLElement;
    expect(secao.getAttribute("aria-busy")).toBe("true");
    expect(regiao).not.toBeNull();
    expect(regiao.getAttribute("aria-live")).toBe("polite");
    expect(regiao.getAttribute("aria-atomic")).toBe("true");

    pendente.next(saldosDe([contaCorrente]));
    pendente.complete();
    fixture.detectChanges();

    expect(secao.getAttribute("aria-busy")).toBe("false");
    // A mesma região (não recriada junto do conteúdo) continua no DOM e passa a ter os totais.
    expect(secao.querySelector(".saldo-totais")).toBe(regiao);
    expect(regiao.textContent).toContain("R$ 1.234,56");
  });

  it("a recarga pós-escrita usa a última data aplicada, não a digitada (D171/CA-web-7)", async () => {
    await montar();
    componente.formSaldos.controls.data.setValue("2026-12-31");
    consultarSaldos.calls.reset();

    preencherContaNova();
    enviar();

    expect(criar).toHaveBeenCalledTimes(1);
    expect(consultarSaldos).toHaveBeenCalledOnceWith("2026-11-29", false);
  });

  it("mostra — para moeda válida sem escala 2 em vez de trocar por BRL (F4-T03)", async () => {
    await montar([contaCorrente]);

    expect(componente.formatarValor(1000, "JPY")).toBe("—");
    expect(componente.formatarValor(1000, "brl")).toBe("R$ 10,00");
  });

  const respostasForaDoContrato: { rotulo: string; resposta: () => SaldosDoEspaco }[] = [
    {
      rotulo: "contas sem ser lista",
      resposta: () => ({ ...saldosDe([contaCorrente]), contas: "x" }) as unknown as SaldosDoEspaco,
    },
    {
      rotulo: "centavos de conta como texto",
      resposta: () => {
        const base = saldosDe([contaCorrente]);
        return {
          ...base,
          contas: [{ ...base.contas[0], saldoRealizadoCentavos: "10" }],
        } as unknown as SaldosDoEspaco;
      },
    },
    {
      rotulo: "total como texto",
      resposta: () => ({ ...saldosDe([contaCorrente]), totalPrevistoCentavos: "10" }) as unknown as SaldosDoEspaco,
    },
  ];

  for (const caso of respostasForaDoContrato) {
    it(`cai no erro genérico com retry quando a resposta foge do contrato (${caso.rotulo}, A4)`, async () => {
      await montar();
      consultarSaldos.and.returnValue(of(caso.resposta()));

      componente.recarregarSaldos();
      fixture.detectChanges();

      expect(componente.saldosCarregando).toBeFalse();
      expect(componente.saldos).toBeNull();
      expect(texto()).toContain("Não foi possível carregar os saldos.");
      expect(texto()).toContain("A resposta do servidor veio em um formato inesperado.");
      expect(botaoSaldos("Tentar novamente os saldos").disabled).toBeFalse();

      consultarSaldos.and.returnValue(of(saldosDe([contaCorrente])));
      botaoSaldos("Tentar novamente os saldos").click();
      fixture.detectChanges();

      expect(texto()).not.toContain("Não foi possível carregar os saldos.");
      expect(componente.totalRealizado).toBe("R$ 1.234,56");
    });
  }

  it("mostra — para valor fora do intervalo seguro em vez de exibir impreciso (RN-001)", async () => {
    await montar(
      [contaCorrente],
      saldosDe([contaCorrente], {
        realizado: { 42: Number.MAX_SAFE_INTEGER + 2 },
        totalRealizadoCentavos: Number.MAX_SAFE_INTEGER + 2,
      }),
    );

    expect(componente.formatarValor(Number.MAX_SAFE_INTEGER + 2, "BRL")).toBe("—");
    expect(componente.totalRealizado).toBe("—");
    expect(componente.totalPrevisto).toBe("R$ 1.234,56");
  });

  it("só aplica cor #RRGGBB no marcador, descartando CSS arbitrário", async () => {
    await montar([contaCorrente]);

    expect(componente.corDaConta(contaCorrente)).toBe("#2F6FED");
    expect(
      componente.corDaConta({ ...contaCorrente, cor: "url(https://exemplo.test/rastreio.png)" }),
    ).toBe("var(--surface-2)");
  });

  it("mostra erro de carga e recarrega ao tentar de novo", async () => {
    await montar();
    listar.and.returnValue(throwError(() => problema(500)));

    componente.carregar();
    fixture.detectChanges();

    expect(texto()).toContain("Não foi possível carregar as contas.");
    expect(texto()).toContain("Não foi possível concluir a ação");

    listar.and.returnValue(of([]));
    const tentar = Array.from(elemento().querySelectorAll("button")).find(
      (item) => (item.textContent ?? "").trim() === "Tentar novamente",
    ) as HTMLButtonElement;
    tentar.click();
    fixture.detectChanges();

    expect(texto()).toContain("Nenhuma conta ainda");
    expect(listar).toHaveBeenCalledTimes(3);
  });

  it("cria a conta com o contrato da API e recarrega a lista (RF-05, CA1)", async () => {
    await montar();
    preencherContaNova();

    enviar();

    expect(criar).toHaveBeenCalledTimes(1);
    const [dados, chave] = criar.calls.mostRecent().args;
    expect(dados).toEqual({
      nome: "Carteira",
      tipo: "CARTEIRA",
      saldoInicialCentavos: 98765,
      dataSaldoInicial: "2026-11-15",
      cor: null,
      icone: "wallet",
    });
    expect(typeof chave).toBe("string");
    expect((chave as string).length).toBeGreaterThanOrEqual(16);
    expect(texto()).toContain("Conta criada.");
    expect(componente.form.controls.nome.value).toBe("");
    expect(componente.form.controls.saldoInicialCentavos.value).toBeNull();
    expect(componente.form.controls.dataSaldoInicial.value).toBe(dataHojeApi());
    expect(listar).toHaveBeenCalledTimes(2);
    // O saldo da conta nova depende do inicial: a recarga da lista também relê os saldos (D171).
    expect(consultarSaldos).toHaveBeenCalledTimes(2);
    // A recarga reusa a data aplicada da primeira resposta, não uma digitação pendente (D171).
    expect(consultarSaldos.calls.argsFor(1)).toEqual(["2026-11-29", false]);
  });

  it("envia saldo negativo quando o controle de sinal está marcado (RN-010, D31)", async () => {
    await montar();
    preencherContaNova();
    preencher({ saldoInicialCentavos: 5000, saldoNegativo: true });

    expect(componente.saldoPreview).toBe("-R$ 50,00");

    enviar();

    expect(criar.calls.mostRecent().args[0].saldoInicialCentavos).toBe(-5000);
  });

  it("reusa a Idempotency-Key na retentativa e renova após sucesso ou payload alterado (RN-100)", async () => {
    await montar();
    preencherContaNova();
    criar.and.returnValue(throwError(() => problema(500)));

    enviar();
    enviar();

    expect(criar.calls.count()).toBe(2);
    const primeira = criar.calls.argsFor(0)[1] as string;
    expect(criar.calls.argsFor(1)[1]).toBe(primeira);
    expect(texto()).toContain("Não foi possível concluir a ação");

    preencher({ nome: "Carteira alterada" });
    enviar();

    expect(criar.calls.count()).toBe(3);
    const alterada = criar.calls.argsFor(2)[1] as string;
    expect(alterada).not.toBe(primeira);

    criar.and.returnValue(of(contaCorrente));
    enviar();

    expect(criar.calls.count()).toBe(4);
    expect(criar.calls.argsFor(3)[1]).toBe(alterada);

    // Sucesso limpa o formulário e descarta a chave: o mesmo payload, enviado de novo, é uma nova criação.
    preencherContaNova();
    preencher({ nome: "Carteira alterada" });
    enviar();

    expect(criar.calls.count()).toBe(5);
    const depoisDoSucesso = criar.calls.argsFor(4)[1] as string;
    expect(depoisDoSucesso).not.toBe(alterada);
  });

  it("bloqueia o envio duplicado enquanto a criação está em andamento", async () => {
    await montar();
    const resposta = new Subject<ContaFinanceira>();
    criar.and.returnValue(resposta.asObservable());
    preencherContaNova();

    enviar();
    enviar();

    const botaoEnvio = elemento().querySelector('.grid form button[type="submit"]') as HTMLButtonElement;
    expect(componente.salvando).toBeTrue();
    expect(botaoEnvio.disabled).toBeTrue();
    expect(botao("Editar").disabled).toBeTrue();
    expect(botao("Excluir").disabled).toBeTrue();
    expect(botaoAtualizar().disabled).toBeTrue();
    expect(criar).toHaveBeenCalledTimes(1);

    resposta.next(contaCorrente);
    resposta.complete();
    fixture.detectChanges();

    expect(componente.salvando).toBeFalse();
  });

  it("edita com a versão lida no servidor (RF-06, RN-103)", async () => {
    await montar();
    clicar("Editar");

    expect(componente.form.controls.nome.value).toBe("Conta corrente");
    expect(componente.form.controls.saldoInicialCentavos.value).toBe(123456);
    expect(componente.form.controls.saldoNegativo.value).toBeFalse();
    expect(texto()).toContain("Editar conta");

    preencher({ nome: "Conta corrente principal", saldoInicialCentavos: 200000 });
    enviar();

    expect(atualizar).toHaveBeenCalledTimes(1);
    const [id, dados] = atualizar.calls.mostRecent().args;
    expect(id).toBe(42);
    expect(dados).toEqual({
      nome: "Conta corrente principal",
      tipo: "CORRENTE",
      saldoInicialCentavos: 200000,
      dataSaldoInicial: "2026-11-01",
      cor: "#2F6FED",
      icone: "bank",
      versao: 0,
    });
    expect(texto()).toContain("Conta atualizada.");
    expect(texto()).toContain("Criar conta");
    expect(listar).toHaveBeenCalledTimes(2);
  });

  it("edita conta com saldo negativo preservando o sinal e a versão", async () => {
    await montar([contaNegativa, contaArquivada]);
    clicar("Editar");

    expect(componente.form.controls.saldoInicialCentavos.value).toBe(5000);
    expect(componente.form.controls.saldoNegativo.value).toBeTrue();
    expect(componente.saldoPreview).toBe("-R$ 50,00");

    enviar();

    expect(atualizar.calls.mostRecent().args[1]).toEqual(
      jasmine.objectContaining({ saldoInicialCentavos: -5000, versao: 2 }),
    );
  });

  it("preserva cor e ícone atuais na substituição completa do PUT (D34)", async () => {
    await montar([{ ...contaCorrente, cor: null, icone: "tesouro" }]);
    clicar("Editar");

    expect(componente.form.controls.usarCor.value).toBeFalse();
    expect(componente.iconesDisponiveis.map((item) => item.valor)).toContain("tesouro");

    enviar();

    expect(atualizar.calls.mostRecent().args[1]).toEqual(
      jasmine.objectContaining({ cor: null, icone: "tesouro" }),
    );
  });

  it("não permite editar conta arquivada, mas desarquiva e volta a editar (RF-08, CA4)", async () => {
    await montar([contaArquivada]);

    expect(botoesDaLista("Contas arquivadas").map((item) => (item.textContent ?? "").trim())).not.toContain(
      "Editar",
    );

    clicar("Desarquivar", "Contas arquivadas");

    expect(desarquivar).toHaveBeenCalledOnceWith(43);
    expect(texto()).toContain("Conta desarquivada.");
    expect(listar).toHaveBeenCalledTimes(2);
  });

  it("arquiva a conta ativa e recarrega a lista (RF-08)", async () => {
    await montar();

    clicar("Arquivar");

    expect(arquivar).toHaveBeenCalledOnceWith(42);
    expect(texto()).toContain("Conta arquivada.");
    expect(listar).toHaveBeenCalledTimes(2);
  });

  it("exclui somente depois da confirmação (RF-07, CA5)", async () => {
    await montar();

    clicar("Excluir");
    expect(excluir).not.toHaveBeenCalled();
    expect(texto()).toContain("Confirmar");

    clicar("Cancelar");
    expect(excluir).not.toHaveBeenCalled();
    expect(texto()).not.toContain("Confirmar");

    clicar("Excluir");
    clicar("Confirmar");

    expect(excluir).toHaveBeenCalledOnceWith(42);
    expect(texto()).toContain("Conta excluída.");
    expect(listar).toHaveBeenCalledTimes(2);
  });

  it("em conflito de versão mostra a mensagem do servidor, sai da edição e recarrega (RN-103, D32)", async () => {
    await montar();
    clicar("Editar");
    atualizar.and.returnValue(
      throwError(() =>
        problema(409, {
          code: "CONFLITO_CONCORRENCIA",
          message: "A conta foi alterada por outra sessão. Recarregue e tente novamente.",
        }),
      ),
    );

    enviar();

    expect(texto()).toContain("A conta foi alterada por outra sessão. Recarregue e tente novamente.");
    expect(componente.contaEditando).toBeNull();
    expect(componente.form.controls.nome.value).toBe("");
    expect(texto()).toContain("Criar conta");
    expect(listar).toHaveBeenCalledTimes(2);
  });

  it("sai da edição e recarrega quando a conta não existe mais (404)", async () => {
    await montar();
    clicar("Editar");
    atualizar.and.returnValue(
      throwError(() => problema(404, { code: "NAO_ENCONTRADO", message: "Conta não encontrada." })),
    );

    enviar();

    expect(texto()).toContain("Conta não encontrada.");
    expect(componente.contaEditando).toBeNull();
    expect(componente.form.controls.nome.value).toBe("");
    expect(listar).toHaveBeenCalledTimes(2);
  });

  it("mostra os erros de campo do Problem Details no formulário (ADR-0007, CA7)", async () => {
    await montar();
    preencherContaNova();
    criar.and.returnValue(
      throwError(() =>
        problema(400, {
          code: "DADOS_INVALIDOS",
          message: "Confira os dados informados e tente novamente.",
          errors: [
            { campo: "nome", mensagem: "Nome obrigatório." },
            { campo: "saldoInicialCentavos", mensagem: "Informe o valor em centavos inteiros." },
          ],
        }),
      ),
    );

    enviar();

    expect(texto()).toContain("Nome obrigatório.");
    expect(texto()).toContain("Informe o valor em centavos inteiros.");
    expect(componente.form.controls.nome.valid).toBeTrue();
  });

  it("não envia formulário inválido e explica o que falta (validação de UX, D33)", async () => {
    await montar();
    preencher({ nome: "", saldoInicialCentavos: null, dataSaldoInicial: null });

    enviar();

    expect(criar).not.toHaveBeenCalled();
    expect(texto()).toContain("Confira os campos destacados.");
    expect(texto()).toContain("Informe o nome da conta.");
    expect(texto()).toContain("Informe o saldo inicial.");
    expect(texto()).toContain("Informe a data do saldo inicial.");
  });

  it("recusa nome sem conteúdo real ou com marcação (mesma regra da borda)", async () => {
    await montar();
    preencherContaNova();

    preencher({ nome: "   " });
    enviar();
    preencher({ nome: "<b>Conta</b>" });
    enviar();

    expect(criar).not.toHaveBeenCalled();
    expect(texto()).toContain("Use ao menos uma letra ou número");
  });

  it("mostra 429 com texto seguro e mantém a lista (DD-02)", async () => {
    await montar();
    excluir.and.returnValue(
      throwError(() => problema(429, { code: "MUITAS_REQUISICOES", message: "Muitas requisições." })),
    );

    clicar("Excluir");
    clicar("Confirmar");

    expect(texto()).toContain("Muitas requisições.");
    expect(texto()).not.toContain("Confirmar");
    expect(listar).toHaveBeenCalledTimes(1);
  });

  it("foca o primeiro campo inválido ao enviar, na ordem nome → saldo → data (D38)", async () => {
    await montar();
    preencher({ nome: "", saldoInicialCentavos: null, dataSaldoInicial: null });

    enviar();
    expect(document.activeElement).toBe(elemento().querySelector("#conta-nome") as HTMLInputElement);

    preencher({ nome: "Carteira" });
    enviar();
    expect(document.activeElement).toBe(entradaDinheiro());

    preencher({ saldoInicialCentavos: 1000 });
    enviar();
    expect(document.activeElement).toBe(entradaData());

    expect(criar).not.toHaveBeenCalled();
  });

  it("associa os rótulos dos campos customizados aos inputs internos (D38)", async () => {
    await montar();

    expect(elemento().querySelector('label[for="conta-saldo-inicial"]')).not.toBeNull();
    expect(entradaDinheiro().id).toBe("conta-saldo-inicial");
    expect(elemento().querySelector('label[for="conta-data-saldo"]')).not.toBeNull();
    expect(entradaData().id).toBe("conta-data-saldo");
  });

  it("foca o Confirmar e identifica a conta no aria-label ao pedir exclusão (WCAG 2.4.3, D38)", async () => {
    await montar();

    clicar("Excluir");

    const confirmar = botao("Confirmar");
    expect(document.activeElement).toBe(confirmar);
    expect(confirmar.getAttribute("aria-label")).toBe("Confirmar exclusão de Conta corrente");
  });

  it("devolve o foco ao Excluir da conta ao cancelar a confirmação (WCAG 2.4.3, rodada 2)", async () => {
    await montar();

    clicar("Excluir");
    expect(document.activeElement).toBe(botao("Confirmar"));

    clicar("Cancelar");

    expect(texto()).not.toContain("Confirmar");
    const excluir = botao("Excluir");
    expect(excluir.id).toBe("conta-excluir-42");
    expect(document.activeElement).toBe(excluir);
  });

  it("cancela a confirmação com Escape e devolve o foco ao Excluir (rodada 2)", async () => {
    await montar();
    clicar("Excluir");

    botao("Confirmar").dispatchEvent(new KeyboardEvent("keydown", { key: "Escape" }));
    fixture.detectChanges();

    expect(texto()).not.toContain("Confirmar");
    expect(document.activeElement).toBe(botao("Excluir"));
  });

  it("leva o foco ao título da lista depois de excluir a conta (WCAG 2.4.3, rodada 2)", async () => {
    await montar();

    clicar("Excluir");
    clicar("Confirmar");

    const titulo = elemento().querySelector("#titulo-lista-contas") as HTMLElement;
    expect(excluir).toHaveBeenCalledOnceWith(42);
    expect(titulo.getAttribute("tabindex")).toBe("-1");
    expect(document.activeElement).toBe(titulo);
  });

  it("liga os erros de cor e ícone do servidor aos controles (aria-describedby, D38)", async () => {
    await montar();
    preencherContaNova();
    criar.and.returnValue(
      throwError(() =>
        problema(400, {
          code: "DADOS_INVALIDOS",
          message: "Confira os dados informados e tente novamente.",
          errors: [
            { campo: "cor", mensagem: "Cor inválida." },
            { campo: "icone", mensagem: "Ícone inválido." },
          ],
        }),
      ),
    );

    enviar();

    const cor = elemento().querySelector("#conta-cor") as HTMLInputElement;
    const icone = elemento().querySelector("#conta-icone") as HTMLSelectElement;
    expect((elemento().querySelector("#erro-conta-cor") as HTMLElement).textContent).toContain("Cor inválida.");
    expect((elemento().querySelector("#erro-conta-icone") as HTMLElement).textContent).toContain("Ícone inválido.");
    expect(cor.getAttribute("aria-invalid")).toBe("true");
    expect(cor.getAttribute("aria-describedby")).toBe("erro-conta-cor");
    expect(icone.getAttribute("aria-invalid")).toBe("true");
    expect(icone.getAttribute("aria-describedby")).toBe("erro-conta-icone");
  });

  it("envia icone null quando a opção 'Sem ícone' está selecionada (CA-web-9)", async () => {
    await montar();
    preencherContaNova();
    preencher({ icone: "" });

    enviar();

    expect(criar.calls.mostRecent().args[0].icone).toBeNull();
  });

  for (const status of [404, 409] as const) {
    it(`preserva o formulário quando a criação falha com ${status} (só a edição reseta, D38)`, async () => {
      await montar();
      preencherContaNova();
      criar.and.returnValue(
        throwError(() =>
          problema(status, {
            code: status === 404 ? "NAO_ENCONTRADO" : "CONFLITO_CONCORRENCIA",
            message: "Falha da criação.",
          }),
        ),
      );

      enviar();

      expect(texto()).toContain("Falha da criação.");
      expect(componente.form.controls.nome.value).toBe("Carteira");
      expect(componente.form.controls.saldoInicialCentavos.value).toBe(98765);
      expect(componente.form.controls.dataSaldoInicial.value).toBe("2026-11-15");
      expect(componente.contaEditando).toBeNull();
      expect(listar).toHaveBeenCalledTimes(1);

      // A chave pendente continua valendo: a retentativa do mesmo payload reusa a chave.
      criar.and.returnValue(of(contaCorrente));
      enviar();
      expect(criar.calls.count()).toBe(2);
      expect(criar.calls.argsFor(1)[1]).toBe(criar.calls.argsFor(0)[1]);
    });
  }

  it("em 409 ao arquivar mostra a mensagem, encerra a edição da conta e recarrega (tratarErroDeAcao)", async () => {
    await montar();
    clicar("Editar");
    arquivar.and.returnValue(
      throwError(() =>
        problema(409, {
          code: "CONFLITO_CONCORRENCIA",
          message: "A conta foi alterada por outra sessão. Recarregue e tente novamente.",
        }),
      ),
    );

    clicar("Arquivar");

    expect(texto()).toContain("A conta foi alterada por outra sessão. Recarregue e tente novamente.");
    expect(componente.contaEditando).toBeNull();
    expect(componente.form.controls.nome.value).toBe("");
    expect(componente.ocupado).toBeFalse();
    expect(listar).toHaveBeenCalledTimes(2);
  });

  it("em 404 ao desarquivar mostra a mensagem e recarrega (tratarErroDeAcao)", async () => {
    await montar([contaArquivada]);
    desarquivar.and.returnValue(
      throwError(() => problema(404, { code: "NAO_ENCONTRADO", message: "Conta não encontrada." })),
    );

    clicar("Desarquivar", "Contas arquivadas");

    expect(texto()).toContain("Conta não encontrada.");
    expect(componente.ocupado).toBeFalse();
    expect(listar).toHaveBeenCalledTimes(2);
  });

  it("em 404 ao excluir mostra a mensagem, fecha a confirmação e recarrega (tratarErroDeAcao)", async () => {
    await montar();
    excluir.and.returnValue(
      throwError(() => problema(404, { code: "NAO_ENCONTRADO", message: "Conta não encontrada." })),
    );

    clicar("Excluir");
    clicar("Confirmar");

    expect(texto()).toContain("Conta não encontrada.");
    expect(componente.confirmandoExclusao).toBeNull();
    expect(componente.ocupado).toBeFalse();
    expect(listar).toHaveBeenCalledTimes(2);
  });

  it("explica o 409 de conta com lançamentos do servidor e recarrega (F1-T03, RF-10)", async () => {
    await montar();
    excluir.and.returnValue(
      throwError(() =>
        problema(409, {
          code: "CONTA_COM_LANCAMENTOS",
          message: "Esta conta tem lançamentos. Arquive-a para manter o histórico.",
        }),
      ),
    );

    clicar("Excluir");
    clicar("Confirmar");

    expect(texto()).toContain("Esta conta tem lançamentos. Arquive-a para manter o histórico.");
    expect(componente.confirmandoExclusao).toBeNull();
    expect(componente.ocupado).toBeFalse();
    expect(listar).toHaveBeenCalledTimes(2);
  });

  it("desabilita editar, excluir, atualizar e envio enquanto uma ação está em voo (D38)", async () => {
    await montar();
    const resposta = new Subject<ContaFinanceira>();
    arquivar.and.returnValue(resposta.asObservable());

    clicar("Arquivar");

    expect(componente.bloqueado).toBeTrue();
    expect(botao("Editar").disabled).toBeTrue();
    expect(botao("Excluir").disabled).toBeTrue();
    expect(botaoAtualizar().disabled).toBeTrue();
    expect((elemento().querySelector('.grid form button[type="submit"]') as HTMLButtonElement).disabled).toBeTrue();

    resposta.next(contaCorrente);
    resposta.complete();
    fixture.detectChanges();

    expect(componente.bloqueado).toBeFalse();
    expect(botao("Editar").disabled).toBeFalse();
  });

  it("limpa o formulário e a chave pendente no 401, sem depender do interceptor (rodada 2)", async () => {
    await montar();
    preencherContaNova();
    criar.and.returnValue(throwError(() => problema(401, { code: "NAO_AUTENTICADO" })));

    enviar();

    expect(texto()).toContain("Sua sessão expirou. Entre novamente para continuar.");
    expect(componente.form.controls.nome.value).toBe("");
    expect(componente.form.controls.saldoInicialCentavos.value).toBeNull();
    expect(componente.form.controls.dataSaldoInicial.value).toBe(dataHojeApi());
    expect(componente.contaEditando).toBeNull();

    const primeira = criar.calls.argsFor(0)[1] as string;
    criar.and.returnValue(of(contaCorrente));
    preencherContaNova();
    enviar();

    // A chave foi descartada no 401: o mesmo payload, reenviado depois, usa uma chave nova.
    expect(criar.calls.count()).toBe(2);
    expect(criar.calls.argsFor(1)[1]).not.toBe(primeira);
  });

  it("bloqueia as ações e o envio enquanto a lista recarrega, evitando editar com versão velha (rodada 2)", async () => {
    await montar();
    const recarga = new Subject<ContaFinanceira[]>();
    listar.and.returnValue(recarga.asObservable());

    componente.carregar();
    fixture.detectChanges();

    expect(componente.carregando).toBeTrue();
    expect(componente.acoesBloqueadas).toBeTrue();
    expect((elemento().querySelector('.grid form button[type="submit"]') as HTMLButtonElement).disabled).toBeTrue();

    componente.editar(contaCorrente);
    expect(componente.contaEditando).toBeNull();

    preencherContaNova();
    componente.salvar();
    expect(criar).not.toHaveBeenCalled();

    recarga.next([contaCorrente]);
    recarga.complete();
    fixture.detectChanges();

    expect(componente.carregando).toBeFalse();
    expect(componente.acoesBloqueadas).toBeFalse();
    expect((elemento().querySelector('.grid form button[type="submit"]') as HTMLButtonElement).disabled).toBeFalse();
    componente.editar(contaCorrente);
    expect(componente.contaEditando?.id).toBe(42);
  });

  it("mantém a mensagem do 409 quando a recarga seguinte falha (rodada 2)", async () => {
    await montar();
    clicar("Editar");
    atualizar.and.returnValue(
      throwError(() =>
        problema(409, {
          code: "CONFLITO_CONCORRENCIA",
          message: "A conta foi alterada por outra sessão. Recarregue e tente novamente.",
        }),
      ),
    );
    const recarga = new Subject<ContaFinanceira[]>();
    listar.and.returnValue(recarga.asObservable());

    enviar();

    expect(texto()).toContain("A conta foi alterada por outra sessão. Recarregue e tente novamente.");
    expect(componente.carregando).toBeTrue();

    recarga.error(problema(500));
    fixture.detectChanges();

    // O erro da recarga aparece na lista, mas não apaga a mensagem do conflito que a motivou.
    expect(texto()).toContain("A conta foi alterada por outra sessão. Recarregue e tente novamente.");
    expect(texto()).toContain("Não foi possível carregar as contas.");
    expect(componente.erroDeCarga).toBeTrue();
    expect(componente.carregando).toBeFalse();
  });

  it("não grava valor financeiro em localStorage/sessionStorage na carga, criação e exclusão confirmada (W4)", async () => {
    const gravar = spyOn(Storage.prototype, "setItem").and.callThrough();
    localStorage.clear();
    sessionStorage.clear();
    await montar();
    preencherContaNova();

    enviar();
    clicar("Excluir");
    clicar("Confirmar");

    expect(excluir).toHaveBeenCalledOnceWith(42);
    expect(texto()).toContain("Conta excluída.");
    expect(gravar).not.toHaveBeenCalled();
    // Pega escrita por propriedade (`localStorage.x = ...`), não só por `setItem`.
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);
  });

  it("não persiste o formulário no 401 e nada vai ao storage ao destruir (W4)", async () => {
    const gravar = spyOn(Storage.prototype, "setItem").and.callThrough();
    localStorage.clear();
    sessionStorage.clear();
    await montar();
    preencherContaNova();
    criar.and.returnValue(throwError(() => problema(401, { code: "NAO_AUTENTICADO" })));

    enviar();

    expect(texto()).toContain("Sua sessão expirou. Entre novamente para continuar.");
    expect(componente.form.controls.nome.value).toBe("");
    expect(gravar).not.toHaveBeenCalled();
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);

    fixture.destroy();

    expect(gravar).not.toHaveBeenCalled();
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);
  });
});
