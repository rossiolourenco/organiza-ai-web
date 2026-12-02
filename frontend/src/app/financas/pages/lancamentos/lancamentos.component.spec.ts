import { HttpErrorResponse, HttpHeaders } from "@angular/common/http";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { ActivatedRoute, convertToParamMap, provideRouter, Router } from "@angular/router";
import { BehaviorSubject, Subject, of, throwError } from "rxjs";

import { dataHojeApi } from "../../dominio/data";
import { TransferenciaConsolidada } from "../../dominio/transferencias";
import { AjusteSaldoCriacao, DirecaoAjuste } from "../../models/ajuste-saldo";
import { CategoriaFinanceira } from "../../models/categoria-financeira";
import {
  ConsultaLancamentosResponse,
  EventoHistoricoLancamento,
  FiltrosLancamentos,
  FILTROS_VAZIOS,
  HistoricoLancamentoResponse,
} from "../../models/consulta-lancamentos";
import { ContaFinanceira } from "../../models/conta-financeira";
import { LancamentoFinanceiro } from "../../models/lancamento-financeiro";
import { Transferencia } from "../../models/transferencia";
import { CategoriaFinanceiraService } from "../../services/categoria-financeira.service";
import { ContaFinanceiraService } from "../../services/conta-financeira.service";
import { LancamentoFinanceiroService } from "../../services/lancamento-financeiro.service";
import { SessionService } from "../../../services/session.service";
import { AjusteSaldoService } from "../../services/ajuste-saldo.service";
import { TransferenciaService } from "../../services/transferencia.service";
import { LancamentosFinanceirosComponent } from "./lancamentos.component";

const contaCorrente: ContaFinanceira = {
  id: 12,
  nome: "Conta corrente",
  tipo: "CORRENTE",
  saldoInicialCentavos: 100000,
  dataSaldoInicial: "2026-11-01",
  moeda: "BRL",
  cor: "#2F6FED",
  icone: "bank",
  arquivada: false,
  arquivadoEm: null,
  versao: 0,
  criadoEm: "2026-11-01T12:00:00Z",
  atualizadoEm: "2026-11-01T12:00:00Z",
};

const contaArquivada: ContaFinanceira = {
  ...contaCorrente,
  id: 13,
  nome: "Poupança antiga",
  tipo: "POUPANCA",
  saldoInicialCentavos: 0,
  dataSaldoInicial: "2025-01-10",
  cor: null,
  icone: null,
  arquivada: true,
  arquivadoEm: "2026-01-10T10:00:00Z",
  versao: 1,
};

const contaArquivadaNaoUsada: ContaFinanceira = {
  ...contaArquivada,
  id: 14,
  nome: "Conta fechada",
};

const categoriaDespesa: CategoriaFinanceira = {
  id: 34,
  nome: "Alimentação",
  natureza: "DESPESA",
  categoriaPaiId: null,
  cor: null,
  icone: "utensils",
  arquivada: false,
  arquivadoEm: null,
  versao: 0,
  criadoEm: "2026-11-01T12:00:00Z",
  atualizadoEm: "2026-11-01T12:00:00Z",
};

const categoriaDespesaFilha: CategoriaFinanceira = {
  ...categoriaDespesa,
  id: 35,
  nome: "Mercado",
  categoriaPaiId: 34,
};

const categoriaReceita: CategoriaFinanceira = {
  ...categoriaDespesa,
  id: 36,
  nome: "Salário",
  natureza: "RECEITA",
  icone: "briefcase",
};

const categoriaReceitaArquivada: CategoriaFinanceira = {
  ...categoriaReceita,
  id: 37,
  nome: "Bônus antigo",
  arquivada: true,
  arquivadoEm: "2026-02-01T10:00:00Z",
  versao: 1,
};

const categoriaReceitaArquivadaNaoUsada: CategoriaFinanceira = {
  ...categoriaReceitaArquivada,
  id: 38,
  nome: "Bônus velho",
};

const almoco: LancamentoFinanceiro = {
  id: 71,
  tipo: "DESPESA",
  descricao: "Almoço",
  valorCentavos: 4290,
  moeda: "BRL",
  data: "2026-11-29",
  pagoEm: "2026-11-29",
  contaId: 12,
  categoriaId: 34,
  grupoTransferenciaId: null,
  direcaoTransferencia: null,
  direcaoAjuste: null,
  observacao: "Restaurante",
  versao: 0,
  criadoEm: "2026-11-29T15:04:05Z",
  atualizadoEm: "2026-11-29T15:04:05Z",
};

const salario: LancamentoFinanceiro = {
  id: 70,
  tipo: "RECEITA",
  descricao: "Salário",
  valorCentavos: 500000,
  moeda: "BRL",
  data: "2026-11-05",
  pagoEm: null,
  contaId: 12,
  categoriaId: 36,
  grupoTransferenciaId: null,
  direcaoTransferencia: null,
  direcaoAjuste: null,
  observacao: null,
  versao: 2,
  criadoEm: "2026-11-05T09:00:00Z",
  atualizadoEm: "2026-11-06T09:00:00Z",
};

const lancamentoAntigo: LancamentoFinanceiro = {
  id: 69,
  tipo: "RECEITA",
  descricao: "Bônus antigo",
  valorCentavos: 25000,
  moeda: "BRL",
  data: "2026-10-01",
  pagoEm: null,
  contaId: 13,
  categoriaId: 37,
  grupoTransferenciaId: null,
  direcaoTransferencia: null,
  direcaoAjuste: null,
  observacao: null,
  versao: 1,
  criadoEm: "2026-10-01T10:00:00Z",
  atualizadoEm: "2026-10-01T10:00:00Z",
};

const contaPoupanca: ContaFinanceira = {
  ...contaCorrente,
  id: 15,
  nome: "Poupança",
  tipo: "POUPANCA",
  saldoInicialCentavos: 0,
  dataSaldoInicial: "2026-01-01",
  versao: 2,
};

const contaDolar: ContaFinanceira = {
  ...contaCorrente,
  id: 16,
  nome: "Conta dólar",
  moeda: "USD",
};

const grupoTransferencia = "7b0d1e2a-4c3f-4a55-9b7e-2f8c1d0a6e44";
const outroGrupoTransferencia = "9c1e2f3a-5d4b-4b66-8c8f-3a9d2e1b7f55";

const pernaSaida: LancamentoFinanceiro = {
  id: 90,
  tipo: "TRANSFERENCIA",
  descricao: "Para a poupança",
  valorCentavos: 50000,
  moeda: "BRL",
  data: "2026-11-20",
  pagoEm: "2026-11-20",
  contaId: 12,
  categoriaId: null,
  grupoTransferenciaId: grupoTransferencia,
  direcaoTransferencia: "SAIDA",
  direcaoAjuste: null,
  observacao: null,
  versao: 3,
  criadoEm: "2026-11-20T10:00:00Z",
  atualizadoEm: "2026-11-20T10:00:00Z",
};

const pernaEntrada: LancamentoFinanceiro = {
  ...pernaSaida,
  id: 91,
  contaId: 15,
  direcaoTransferencia: "ENTRADA",
};

const transferenciaApi: Transferencia = {
  grupoId: grupoTransferencia,
  contaOrigemId: 12,
  contaDestinoId: 15,
  valorCentavos: 50000,
  moeda: "BRL",
  data: "2026-11-20",
  pagoEm: "2026-11-20",
  descricao: "Para a poupança",
  versao: 3,
};

const ajustePositivo: LancamentoFinanceiro = {
  id: 95,
  tipo: "AJUSTE",
  direcaoAjuste: "POSITIVO",
  descricao: "Correção do saldo inicial",
  valorCentavos: 5000,
  moeda: "BRL",
  data: "2026-11-30",
  pagoEm: "2026-11-30",
  contaId: 12,
  categoriaId: null,
  grupoTransferenciaId: null,
  direcaoTransferencia: null,
  observacao: null,
  versao: 1,
  criadoEm: "2026-11-30T10:00:00Z",
  atualizadoEm: "2026-11-30T10:00:00Z",
};

const ajusteNegativoPendente: LancamentoFinanceiro = {
  ...ajustePositivo,
  id: 96,
  direcaoAjuste: "NEGATIVO",
  descricao: "Saque esquecido",
  valorCentavos: 1250,
  data: "2026-11-28",
  pagoEm: null,
};

/** Estado impossível pelo CHECK (V013), mas tratado de forma neutra se chegar na resposta (fail closed na exibição). */
const ajusteSemDirecao: LancamentoFinanceiro = {
  ...ajustePositivo,
  id: 97,
  direcaoAjuste: null,
  descricao: "Ajuste sem direção",
  valorCentavos: 1250,
};

const eventoAlteracao: EventoHistoricoLancamento = {
  id: 902,
  ocorridoEm: "2026-11-30T12:00:00Z",
  autorUsuarioId: 7,
  operacao: "ALTERAR",
  antes: {
    descricao: "Almoço",
    valorCentavos: 4290,
    moeda: "BRL",
    data: "2026-11-29",
    pagoEm: null,
    contaId: 12,
    categoriaId: 34,
    observacao: "Restaurante",
  },
  depois: {
    descricao: "Almoço de equipe",
    valorCentavos: 5990,
    moeda: "BRL",
    data: "2026-11-29",
    pagoEm: null,
    contaId: 12,
    categoriaId: 34,
    observacao: "Restaurante",
  },
};

function pagina(
  itens: LancamentoFinanceiro[],
  proximoCursor: string | null = null,
  temMais = false,
): ConsultaLancamentosResponse {
  return { itens, proximoCursor, temMais };
}

function paginaHistorico(
  itens: EventoHistoricoLancamento[],
  proximoCursor: string | null = null,
  temMais = false,
): HistoricoLancamentoResponse {
  return { itens, proximoCursor, temMais };
}

/** `ActivatedRoute` falso para provar leitura da URL e voltar/avançar do navegador sem Router real. */
function rotaFalsa(iniciais: Record<string, string> = {}) {
  const params = new BehaviorSubject(convertToParamMap(iniciais));
  return {
    snapshot: { queryParamMap: convertToParamMap(iniciais) },
    queryParamMap: params.asObservable(),
    emitir: (novos: Record<string, string>) => params.next(convertToParamMap(novos)),
  };
}

function problema(status: number, corpo: Record<string, unknown> = {}): HttpErrorResponse {
  return new HttpErrorResponse({ status, error: corpo, statusText: String(status) });
}

/** Valores parciais do formulário tipado do componente (usado para dirigir a tela sem o DOM). */
interface ValoresFormulario {
  tipo?: "RECEITA" | "DESPESA" | "TRANSFERENCIA" | "AJUSTE";
  direcaoAjuste?: "POSITIVO" | "NEGATIVO";
  descricao?: string;
  valorCentavos?: number | null;
  data?: string | null;
  pago?: boolean;
  pagoEm?: string | null;
  contaId?: number | null;
  contaDestinoId?: number | null;
  categoriaId?: number | null;
  observacao?: string;
}

interface DadosDaTela {
  lancamentos?: LancamentoFinanceiro[];
  contas?: ContaFinanceira[];
  categorias?: CategoriaFinanceira[];
}

describe("LancamentosFinanceirosComponent", () => {
  let fixture: ComponentFixture<LancamentosFinanceirosComponent>;
  let componente: LancamentosFinanceirosComponent;
  let consultar: jasmine.Spy;
  let listarContas: jasmine.Spy;
  let listarCategorias: jasmine.Spy;
  let historico: jasmine.Spy;
  let acoesEmLote: jasmine.Spy;
  let criar: jasmine.Spy;
  let atualizar: jasmine.Spy;
  let excluir: jasmine.Spy;
  let criarTransferencia: jasmine.Spy;
  let atualizarTransferencia: jasmine.Spy;
  let excluirTransferencia: jasmine.Spy;
  let criarAjuste: jasmine.Spy;
  let atualizarAjuste: jasmine.Spy;
  let excluirAjuste: jasmine.Spy;
  let rota: ReturnType<typeof rotaFalsa>;

  async function montar(
    dados: DadosDaTela = {},
    falharCarga = false,
    paramsUrl: Record<string, string> = {},
    antesDeCriar?: (router: Router) => void,
  ): Promise<void> {
    const lancamentos = dados.lancamentos ?? [almoco, salario];
    const contas = dados.contas ?? [contaCorrente, contaArquivada, contaArquivadaNaoUsada];
    const categorias =
      dados.categorias ??
      [categoriaDespesa, categoriaDespesaFilha, categoriaReceita, categoriaReceitaArquivada, categoriaReceitaArquivadaNaoUsada];

    const falha = problema(500);
    consultar = jasmine
      .createSpy("consultar")
      .and.returnValue(falharCarga ? throwError(() => falha) : of(pagina(lancamentos)));
    listarContas = jasmine.createSpy("listarContas").and.returnValue(falharCarga ? throwError(() => falha) : of(contas));
    listarCategorias = jasmine
      .createSpy("listarCategorias")
      .and.returnValue(falharCarga ? throwError(() => falha) : of(categorias));
    historico = jasmine.createSpy("historico").and.returnValue(of(paginaHistorico([])));
    acoesEmLote = jasmine
      .createSpy("acoesEmLote")
      .and.callFake((corpo: { itens: unknown[] }) => of({ afetados: corpo.itens.length }));
    criar = jasmine.createSpy("criar").and.returnValue(of(almoco));
    atualizar = jasmine.createSpy("atualizar").and.returnValue(of(almoco));
    excluir = jasmine.createSpy("excluir").and.returnValue(of(undefined));
    criarTransferencia = jasmine.createSpy("criarTransferencia").and.returnValue(of(transferenciaApi));
    atualizarTransferencia = jasmine.createSpy("atualizarTransferencia").and.returnValue(of(transferenciaApi));
    excluirTransferencia = jasmine.createSpy("excluirTransferencia").and.returnValue(of(undefined));
    criarAjuste = jasmine.createSpy("criarAjuste").and.returnValue(of(ajustePositivo));
    atualizarAjuste = jasmine.createSpy("atualizarAjuste").and.returnValue(of(ajustePositivo));
    excluirAjuste = jasmine.createSpy("excluirAjuste").and.returnValue(of(undefined));
    rota = rotaFalsa(paramsUrl);

    await TestBed.configureTestingModule({
      imports: [LancamentosFinanceirosComponent],
      providers: [
        provideRouter([]),
        { provide: ActivatedRoute, useValue: rota },
        { provide: SessionService, useValue: { usuario: () => ({ id: 7 }) } },
        {
          provide: LancamentoFinanceiroService,
          useValue: { consultar, historico, acoesEmLote, criar, atualizar, excluir },
        },
        { provide: TransferenciaService, useValue: { criar: criarTransferencia, atualizar: atualizarTransferencia, excluir: excluirTransferencia } },
        { provide: AjusteSaldoService, useValue: { criar: criarAjuste, atualizar: atualizarAjuste, excluir: excluirAjuste } },
        { provide: ContaFinanceiraService, useValue: { listar: listarContas } },
        { provide: CategoriaFinanceiraService, useValue: { listar: listarCategorias } },
      ],
    }).compileComponents();

    antesDeCriar?.(TestBed.inject(Router));
    fixture = TestBed.createComponent(LancamentosFinanceirosComponent);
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

  function botoesDaLista(): HTMLButtonElement[] {
    const lista = elemento().querySelector('ul[aria-label="Lançamentos"]');
    return Array.from(lista?.querySelectorAll("button") ?? []);
  }

  function botao(rotulo: string): HTMLButtonElement {
    const encontrado = botoesDaLista().find((item) => (item.textContent ?? "").trim() === rotulo);
    if (!encontrado) throw new Error(`Botão "${rotulo}" não encontrado na lista.`);
    return encontrado;
  }

  function clicar(rotulo: string): void {
    botao(rotulo).click();
    fixture.detectChanges();
  }

  function enviar(): void {
    (elemento().querySelector("form.form-grid") as HTMLFormElement).dispatchEvent(new Event("submit"));
    fixture.detectChanges();
  }

  function preencher(valores: ValoresFormulario): void {
    componente.form.patchValue(valores);
    fixture.detectChanges();
  }

  function preencherFiltros(valores: {
    de?: string | null;
    ate?: string | null;
    contaId?: number | null;
    categoriaId?: number | null;
    status?: "PAGO" | "PENDENTE" | null;
    tipo?: "RECEITA" | "DESPESA" | "TRANSFERENCIA" | "AJUSTE" | null;
    texto?: string;
  }): void {
    componente.filtrosForm.patchValue(valores);
    fixture.detectChanges();
  }

  function aplicarFiltros(): void {
    componente.aplicarFiltros();
    fixture.detectChanges();
  }

  function caixaSelecao(descricao: string): HTMLInputElement {
    const caixa = elemento().querySelector(`input[aria-label="Selecionar lançamento ${descricao}"]`);
    if (!caixa) throw new Error(`Checkbox de "${descricao}" não encontrado.`);
    return caixa as HTMLInputElement;
  }

  function botaoLote(rotulo: string): HTMLButtonElement {
    const lote = elemento().querySelector('section[aria-label="Ações em lote"]');
    const encontrado = Array.from(lote?.querySelectorAll("button") ?? []).find(
      (item) => (item.textContent ?? "").trim() === rotulo,
    );
    if (!encontrado) throw new Error(`Botão de lote "${rotulo}" não encontrado.`);
    return encontrado as HTMLButtonElement;
  }

  function clicarLote(rotulo: string): void {
    botaoLote(rotulo).click();
    fixture.detectChanges();
  }

  function entradaDinheiro(): HTMLInputElement {
    return elemento().querySelector("app-campo-dinheiro input") as HTMLInputElement;
  }

  function botaoAtualizar(): HTMLButtonElement {
    const encontrado = Array.from(elemento().querySelectorAll(".page-actions button")).find(
      (item) => (item.textContent ?? "").trim() === "Atualizar",
    );
    if (!encontrado) throw new Error("Botão Atualizar não encontrado.");
    return encontrado as HTMLButtonElement;
  }

  function preencherLancamentoNovo(): void {
    preencher({
      tipo: "DESPESA",
      descricao: "Almoço",
      valorCentavos: 4290,
      data: "2026-11-15",
      pago: false,
      contaId: 12,
      categoriaId: 34,
      observacao: "Restaurante",
    });
  }

  function preencherTransferenciaNova(): void {
    preencher({
      tipo: "TRANSFERENCIA",
      descricao: "Para a poupança",
      valorCentavos: 50000,
      data: "2026-11-20",
      pago: true,
      pagoEm: "2026-11-20",
      contaId: 12,
      contaDestinoId: 15,
    });
  }

  function preencherAjusteNovo(
    direcao: "POSITIVO" | "NEGATIVO" = "POSITIVO",
    extra: Partial<ValoresFormulario> = {},
  ): void {
    preencher({
      tipo: "AJUSTE",
      direcaoAjuste: direcao,
      descricao: "Correção do saldo inicial",
      valorCentavos: 5000,
      data: "2026-11-30",
      pago: true,
      pagoEm: "2026-11-30",
      contaId: 12,
      categoriaId: null,
      observacao: "",
      ...extra,
    });
  }

  /** A transferência consolidada exibida na lista (falha se não houver). */
  function transferenciaExibida(): TransferenciaConsolidada {
    const linha = componente.linhas.find((item) => item.tipo === "TRANSFERENCIA");
    if (!linha || linha.tipo !== "TRANSFERENCIA") throw new Error("Transferência não encontrada na lista.");
    return linha.transferencia;
  }

  function opcoes(seletor: string): string[] {
    return Array.from(elemento().querySelectorAll(`${seletor} option`) as NodeListOf<HTMLOptionElement>).map(
      (opcao) => opcao.textContent?.trim() ?? "",
    );
  }

  it("lista os lançamentos na ordem do servidor com valor assinado, data, conta, categoria e status (RF-03/RN-012)", async () => {
    await montar();

    expect(consultar).toHaveBeenCalledTimes(1);
    expect(listarContas).toHaveBeenCalledOnceWith(true);
    expect(listarCategorias).toHaveBeenCalledOnceWith(true);
    expect(texto()).toContain("Almoço");
    expect(texto()).toContain("Salário");
    expect(texto()).toContain("- R$ 42,90");
    expect(texto()).toContain("+ R$ 5.000,00");
    expect(texto()).toContain("29/11/2026");
    expect(texto()).toContain("05/11/2026");
    expect(texto()).toContain("Conta corrente");
    expect(texto()).toContain("Alimentação");
    expect(texto()).toContain("Salário");
    expect(texto()).toContain("Pago em 29/11/2026");
    expect(texto()).toContain("Pendente");
    expect(texto()).toContain("2 lançamentos carregados · 1 pago · 1 pendente");
    expect(texto().indexOf("Almoço")).toBeLessThan(texto().indexOf("Salário", texto().indexOf("Almoço")));
  });

  it("mostra o vazio quando o espaço não tem lançamentos", async () => {
    await montar({ lancamentos: [] });

    expect(texto()).toContain("Nenhum lançamento ainda");
    expect(texto()).toContain("0 lançamentos carregados · 0 pagos · 0 pendentes");
  });

  it("orienta a criar/desarquivar conta e categoria quando não há opções ativas", async () => {
    await montar({ contas: [], categorias: [] });

    expect(texto()).toContain("Nenhuma conta ativa.");
    expect(texto()).toContain("Nenhuma categoria de despesa ativa.");
    expect(elemento().querySelector('a[href="/financas/contas"]')).not.toBeNull();
    expect(elemento().querySelector('a[href="/financas/categorias"]')).not.toBeNull();
  });

  it("desliga o autofill do formulário e da descrição para reduzir retenção no dispositivo (A4)", async () => {
    await montar();

    const formulario = elemento().querySelector("form.form-grid") as HTMLFormElement;
    const descricao = elemento().querySelector("#lancamento-descricao") as HTMLInputElement;
    expect(formulario.getAttribute("autocomplete")).toBe("off");
    expect(descricao.getAttribute("autocomplete")).toBe("off");
  });

  it("usa a moeda do próprio lançamento na exibição, sem converter (RN-005)", async () => {
    await montar({ lancamentos: [{ ...almoco, moeda: "USD", valorCentavos: 100 }] });

    expect(texto()).toContain("- US$ 1,00");
    expect(texto()).not.toContain("R$ 1,00");
  });

  it("mostra valor no teto e centavos ímpares sem truncar (CA-limite/RN-001)", async () => {
    await montar({
      lancamentos: [
        { ...almoco, id: 80, descricao: "Teto", valorCentavos: 10_000_000_000_000 },
        { ...salario, id: 81, descricao: "Centavo", valorCentavos: 1 },
      ],
    });

    expect(texto()).toContain("- R$ 100.000.000.000,00");
    expect(texto()).toContain("+ R$ 0,01");
  });

  it("mostra o caminho da categoria e sinaliza conta/categoria arquivadas usadas no histórico (RF-09)", async () => {
    await montar({ lancamentos: [lancamentoAntigo, { ...almoco, categoriaId: 35 }] });

    expect(texto()).toContain("Alimentação › Mercado");
    expect(texto()).toContain("Conta arquivada");
    expect(texto()).toContain("Categoria arquivada");
    expect(texto()).toContain("Poupança antiga");
    expect(texto()).toContain("Bônus antigo");
  });

  it("mostra erro de carga e recarrega as três listas ao tentar novamente", async () => {
    await montar();
    const falha = problema(500);
    consultar.and.returnValue(throwError(() => falha));
    listarContas.and.returnValue(throwError(() => falha));
    listarCategorias.and.returnValue(throwError(() => falha));

    componente.carregar();
    fixture.detectChanges();

    expect(texto()).toContain("Não foi possível carregar os lançamentos.");
    expect(texto()).toContain("Não foi possível concluir a ação");

    consultar.and.returnValue(of(pagina([])));
    listarContas.and.returnValue(of([contaCorrente]));
    listarCategorias.and.returnValue(of([categoriaDespesa]));
    const tentar = Array.from(elemento().querySelectorAll("button")).find(
      (item) => (item.textContent ?? "").trim() === "Tentar novamente",
    ) as HTMLButtonElement;
    tentar.click();
    fixture.detectChanges();

    expect(texto()).toContain("Nenhum lançamento ainda");
    expect(consultar).toHaveBeenCalledTimes(3);
    expect(listarContas).toHaveBeenCalledTimes(3);
    expect(listarCategorias).toHaveBeenCalledTimes(3);
  });

  it("não mostra os avisos de conta/categoria quando a primeira carga falha", async () => {
    await montar({}, true);

    expect(texto()).toContain("Não foi possível carregar os lançamentos.");
    expect(texto()).not.toContain("Nenhuma conta ativa.");
    expect(texto()).not.toContain("Nenhuma categoria de despesa ativa.");
  });

  it("cria o lançamento com o contrato da API e recarrega a lista (RF-04, CA1)", async () => {
    await montar();
    preencherLancamentoNovo();

    expect(componente.valorPreview).toBe("- R$ 42,90");
    enviar();

    expect(criar).toHaveBeenCalledTimes(1);
    const [dados, chave] = criar.calls.mostRecent().args;
    expect(dados).toEqual({
      tipo: "DESPESA",
      descricao: "Almoço",
      valorCentavos: 4290,
      data: "2026-11-15",
      pagoEm: null,
      contaId: 12,
      categoriaId: 34,
      observacao: "Restaurante",
    });
    expect(dados.moeda).toBeUndefined();
    expect(dados.pago).toBeUndefined();
    expect(dados.espacoId).toBeUndefined();
    expect(typeof chave).toBe("string");
    expect((chave as string).length).toBeGreaterThanOrEqual(16);
    expect(texto()).toContain("Lançamento criado.");
    expect(componente.form.controls.descricao.value).toBe("");
    expect(componente.form.controls.valorCentavos.value).toBeNull();
    expect(componente.form.controls.data.value).toBe(dataHojeApi());
    expect(componente.form.controls.tipo.value).toBe("DESPESA");
    expect(componente.form.controls.pago.value).toBeFalse();
    expect(componente.form.controls.pagoEm.value).toBeNull();
    expect(componente.form.controls.contaId.value).toBeNull();
    expect(componente.form.controls.categoriaId.value).toBeNull();
    expect(consultar).toHaveBeenCalledTimes(2);
    expect(listarContas).toHaveBeenCalledTimes(2);
    expect(listarCategorias).toHaveBeenCalledTimes(2);
  });

  it("devolve o foco ao título do formulário após salvar mesmo com a recarga assíncrona (WCAG 2.4.3)", async () => {
    await montar();
    const lancamentos = new Subject<ConsultaLancamentosResponse>();
    const contas = new Subject<ContaFinanceira[]>();
    const categorias = new Subject<CategoriaFinanceira[]>();
    consultar.and.returnValue(lancamentos.asObservable());
    listarContas.and.returnValue(contas.asObservable());
    listarCategorias.and.returnValue(categorias.asObservable());
    preencherLancamentoNovo();

    enviar();

    // A recarga ainda está em voo: os títulos continuam montados, então o foco não cai no `body`.
    expect(componente.carregando).toBeTrue();
    expect(elemento().querySelector("#titulo-form-lancamento")).not.toBeNull();

    lancamentos.next(pagina([almoco]));
    lancamentos.complete();
    contas.next([contaCorrente]);
    contas.complete();
    categorias.next([categoriaDespesa]);
    categorias.complete();
    fixture.detectChanges();
    await fixture.whenStable();

    expect(componente.carregando).toBeFalse();
    expect(document.activeElement).toBe(elemento().querySelector("#titulo-form-lancamento") as HTMLElement);
    expect(texto()).toContain("Novo lançamento");
  });

  it("devolve o foco ao título do formulário quando a recarga pós-salvamento falha (WCAG 2.4.3)", async () => {
    await montar();
    const lancamentos = new Subject<ConsultaLancamentosResponse>();
    const contas = new Subject<ContaFinanceira[]>();
    const categorias = new Subject<CategoriaFinanceira[]>();
    consultar.and.returnValue(lancamentos.asObservable());
    listarContas.and.returnValue(contas.asObservable());
    listarCategorias.and.returnValue(categorias.asObservable());
    preencherLancamentoNovo();
    enviar();

    const falha = problema(500);
    lancamentos.error(falha);
    contas.error(falha);
    categorias.error(falha);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(componente.erroDeCarga).toBeTrue();
    expect(document.activeElement).toBe(elemento().querySelector("#titulo-form-lancamento") as HTMLElement);
  });

  it("marca pago preenchendo a data do pagamento e envia pagoEm nulo quando pendente (D75/D109)", async () => {
    await montar();
    preencherLancamentoNovo();

    preencher({ data: "2026-11-10" });
    preencher({ pago: true });
    expect(componente.form.controls.pagoEm.value).toBe("2026-11-10");
    expect(texto()).toContain("Data do pagamento");

    preencher({ pagoEm: "2026-11-12" });
    enviar();
    expect(criar.calls.mostRecent().args[0].pagoEm).toBe("2026-11-12");

    preencherLancamentoNovo();
    preencher({ pago: false });
    enviar();
    expect(criar.calls.mostRecent().args[0].pagoEm).toBeNull();
  });

  it("exige data válida quando o lançamento está pago", async () => {
    await montar();
    preencherLancamentoNovo();
    preencher({ pago: true });
    preencher({ pagoEm: null });

    enviar();

    expect(criar).not.toHaveBeenCalled();
    expect(texto()).toContain("Informe a data do pagamento.");
  });

  it("reusa a Idempotency-Key na retentativa e renova após sucesso ou payload alterado (RN-100, D111)", async () => {
    await montar();
    preencherLancamentoNovo();
    criar.and.returnValue(throwError(() => problema(500)));

    enviar();
    enviar();

    expect(criar.calls.count()).toBe(2);
    const primeira = criar.calls.argsFor(0)[1] as string;
    expect(criar.calls.argsFor(1)[1]).toBe(primeira);
    expect(texto()).toContain("Não foi possível concluir a ação");

    preencher({ descricao: "Almoço alterado" });
    enviar();

    expect(criar.calls.count()).toBe(3);
    const alterada = criar.calls.argsFor(2)[1] as string;
    expect(alterada).not.toBe(primeira);

    criar.and.returnValue(of(almoco));
    enviar();

    expect(criar.calls.count()).toBe(4);
    expect(criar.calls.argsFor(3)[1]).toBe(alterada);

    // Sucesso limpa o formulário e descarta a chave: o mesmo payload, enviado de novo, é uma nova criação.
    preencherLancamentoNovo();
    enviar();

    expect(criar.calls.count()).toBe(5);
    expect(criar.calls.argsFor(4)[1]).not.toBe(alterada);
  });

  it("bloqueia o envio duplicado e as ações enquanto a criação está em andamento", async () => {
    await montar();
    const resposta = new Subject<LancamentoFinanceiro>();
    criar.and.returnValue(resposta.asObservable());
    preencherLancamentoNovo();

    enviar();
    enviar();

    const botaoEnvio = elemento().querySelector('form button[type="submit"]') as HTMLButtonElement;
    expect(componente.salvando).toBeTrue();
    expect(botaoEnvio.disabled).toBeTrue();
    expect(botao("Editar").disabled).toBeTrue();
    expect(botao("Excluir").disabled).toBeTrue();
    expect(botaoAtualizar().disabled).toBeTrue();
    expect(criar).toHaveBeenCalledTimes(1);

    resposta.next(almoco);
    resposta.complete();
    fixture.detectChanges();

    expect(componente.salvando).toBeFalse();
  });

  it("edita com a versão lida no servidor (RF-05, RN-103)", async () => {
    await montar();
    clicar("Editar");

    expect(componente.form.controls.tipo.value).toBe("DESPESA");
    expect(componente.form.controls.descricao.value).toBe("Almoço");
    expect(componente.form.controls.valorCentavos.value).toBe(4290);
    expect(componente.form.controls.data.value).toBe("2026-11-29");
    expect(componente.form.controls.pago.value).toBeTrue();
    expect(componente.form.controls.pagoEm.value).toBe("2026-11-29");
    expect(componente.form.controls.contaId.value).toBe(12);
    expect(componente.form.controls.categoriaId.value).toBe(34);
    expect(componente.form.controls.observacao.value).toBe("Restaurante");
    expect(texto()).toContain("Editar lançamento");

    preencher({ descricao: "Almoço de equipe", valorCentavos: 5990 });
    enviar();

    expect(atualizar).toHaveBeenCalledTimes(1);
    const [id, dados] = atualizar.calls.mostRecent().args;
    expect(id).toBe(71);
    expect(dados).toEqual({
      tipo: "DESPESA",
      descricao: "Almoço de equipe",
      valorCentavos: 5990,
      data: "2026-11-29",
      pagoEm: "2026-11-29",
      contaId: 12,
      categoriaId: 34,
      observacao: "Restaurante",
      versao: 0,
    });
    expect(dados.moeda).toBeUndefined();
    expect(texto()).toContain("Lançamento atualizado.");
    expect(texto()).toContain("Novo lançamento");
    expect(consultar).toHaveBeenCalledTimes(2);
  });

  it("ao editar um lançamento pendente, desliga a data do pagamento e mantém o estado do anterior (D109)", async () => {
    await montar();

    clicar("Editar");
    expect(componente.form.controls.pago.value).toBeTrue();
    componente.cancelarEdicao();
    fixture.detectChanges();

    // O segundo item (Salário) é pendente: o reset não herda a data do pagamento da edição anterior.
    const editarSalario = botoesDaLista().filter((item) => (item.textContent ?? "").trim() === "Editar")[1];
    editarSalario.click();
    fixture.detectChanges();

    expect(componente.lancamentoEditando?.id).toBe(70);
    expect(componente.form.controls.pago.value).toBeFalse();
    expect(componente.form.controls.pagoEm.value).toBeNull();
    expect(elemento().querySelector("#lancamento-pago-em")).toBeNull();
  });

  it("mantém conta/categoria arquivadas já usadas na edição e não as oferece para um novo (RF-09)", async () => {
    await montar({ lancamentos: [lancamentoAntigo] });

    expect(componente.contaArquivada(lancamentoAntigo)).toBeTrue();
    expect(componente.categoriaArquivada(lancamentoAntigo)).toBeTrue();

    // No formulário novo, nenhuma arquivada é oferecida (nem a usada no histórico nem as demais).
    expect(componente.contasDisponiveis.map((conta) => conta.id)).toEqual([12]);
    expect(componente.categoriasDisponiveis.map((categoria) => categoria.id)).toEqual([34, 35]);

    clicar("Editar");
    expect(componente.form.controls.contaId.value).toBe(13);
    expect(componente.form.controls.categoriaId.value).toBe(37);
    const opcoes = Array.from(elemento().querySelectorAll("#lancamento-conta option")) as HTMLOptionElement[];
    expect(opcoes.map((opcao) => opcao.textContent?.trim())).toContain("Poupança antiga (arquivada)");
    expect(opcoes.map((opcao) => opcao.textContent?.trim())).not.toContain("Conta fechada (arquivada)");
    const opcoesCategoria = Array.from(
      elemento().querySelectorAll("#lancamento-categoria option"),
    ) as HTMLOptionElement[];
    expect(opcoesCategoria.map((opcao) => opcao.textContent?.trim())).toContain("Bônus antigo (arquivada)");
    expect(opcoesCategoria.map((opcao) => opcao.textContent?.trim())).not.toContain("Bônus velho (arquivada)");

    // Manter a conta/categoria arquivadas já usadas continua permitido (o servidor aceita o histórico editável).
    preencher({ descricao: "Bônus antigo ajustado" });
    enviar();
    expect(atualizar.calls.mostRecent().args[1]).toEqual(
      jasmine.objectContaining({ contaId: 13, categoriaId: 37, versao: 1 }),
    );
  });

  it("não mostra o aviso de conta quando a arquivada já usada é a única selecionável (D110)", async () => {
    await montar({ lancamentos: [lancamentoAntigo], contas: [contaArquivada] });

    // Formulário novo: nenhuma conta ativa para oferecer.
    expect(componente.contasDisponiveis).toEqual([]);
    expect(texto()).toContain("Nenhuma conta ativa.");

    clicar("Editar");

    const opcoes = Array.from(elemento().querySelectorAll("#lancamento-conta option")) as HTMLOptionElement[];
    expect(opcoes.map((opcao) => opcao.textContent?.trim())).toContain("Poupança antiga (arquivada)");
    expect(componente.contasDisponiveis.map((conta) => conta.id)).toEqual([13]);
    expect(texto()).not.toContain("Nenhuma conta ativa.");
  });

  it("filtra categorias pela natureza do tipo e limpa a seleção incompatível (RN-070/RN-071)", async () => {
    await montar();
    preencher({ tipo: "DESPESA", categoriaId: 34 });

    expect(componente.categoriasDisponiveis.map((categoria) => categoria.id)).toEqual([34, 35]);
    preencher({ tipo: "RECEITA" });

    expect(componente.categoriasDisponiveis.map((categoria) => categoria.id)).toEqual([36]);
    expect(componente.form.controls.categoriaId.value).toBeNull();
    expect(texto()).not.toContain("Nenhuma categoria de receita ativa.");
  });

  it("avisa quando não há categoria ativa para o tipo escolhido, ignorando arquivadas (RN-070/RN-071)", async () => {
    await montar({ categorias: [categoriaDespesa, categoriaDespesaFilha, categoriaReceitaArquivada] });

    // Despesa tem categoria ativa (a arquivada de receita não conta para o tipo atual).
    expect(texto()).not.toContain("Nenhuma categoria de despesa ativa.");

    preencher({ tipo: "RECEITA" });

    expect(componente.categoriasDisponiveis).toEqual([]);
    expect(texto()).toContain("Nenhuma categoria de receita ativa.");
    expect(elemento().querySelector('a[href="/financas/categorias"]')).not.toBeNull();
  });

  it("avisa quando a data é anterior ao saldo inicial da conta, sem bloquear (RN-014)", async () => {
    await montar();
    preencherLancamentoNovo();
    preencher({ data: "2026-10-31" });

    expect(componente.avisoSaldoInicial).toContain("01/11/2026");
    expect(texto()).toContain("anterior ao saldo inicial da conta");
    enviar();
    expect(criar).toHaveBeenCalledTimes(1);

    preencherLancamentoNovo();
    preencher({ data: "2026-11-01" });
    expect(componente.avisoSaldoInicial).toBeNull();
  });

  it("não envia formulário inválido e foca o primeiro campo na ordem descrição → valor → conta → categoria (D38)", async () => {
    await montar();

    enviar();
    expect(criar).not.toHaveBeenCalled();
    expect(texto()).toContain("Confira os campos destacados.");
    expect(texto()).toContain("Informe a descrição.");
    expect(texto()).toContain("Informe o valor.");
    expect(texto()).toContain("Escolha a conta.");
    expect(texto()).toContain("Escolha a categoria.");
    expect(document.activeElement).toBe(elemento().querySelector("#lancamento-descricao") as HTMLInputElement);

    preencher({ descricao: "Almoço" });
    enviar();
    expect(document.activeElement).toBe(entradaDinheiro());

    preencher({ valorCentavos: 1000 });
    enviar();
    expect(document.activeElement).toBe(elemento().querySelector("#lancamento-conta") as HTMLSelectElement);

    preencher({ contaId: 12 });
    enviar();
    expect(document.activeElement).toBe(elemento().querySelector("#lancamento-categoria") as HTMLSelectElement);

    expect(criar).not.toHaveBeenCalled();
  });

  it("valida centavos positivos, teto, descrição e observação como a borda (RC-05/CA-limite)", async () => {
    await montar();
    preencherLancamentoNovo();

    preencher({ valorCentavos: 0 });
    enviar();
    expect(criar).not.toHaveBeenCalled();
    expect(texto()).toContain("O valor deve ser maior que zero.");

    preencher({ valorCentavos: 10_000_000_000_001 });
    enviar();
    expect(criar).not.toHaveBeenCalled();
    expect(texto()).toContain("no máximo R$ 100.000.000.000,00");

    preencher({ valorCentavos: 4290, descricao: "<b>Almoço</b>" });
    enviar();
    expect(criar).not.toHaveBeenCalled();
    expect(texto()).toContain("Use ao menos uma letra ou número");

    preencher({ descricao: "Almoço", observacao: "Nota\u0000invisível" });
    enviar();
    expect(criar).not.toHaveBeenCalled();
    expect(texto()).toContain("A observação não pode conter caracteres de controle");

    preencher({ observacao: "Nota válida", valorCentavos: 10_000_000_000_000 });
    enviar();
    expect(criar).toHaveBeenCalledTimes(1);
    expect(criar.calls.mostRecent().args[0].valorCentavos).toBe(10_000_000_000_000);
  });

  it("orienta a não incluir dados sensíveis na observação", async () => {
    await montar();
    const dica = elemento().querySelector("#dica-lancamento-observacao");
    expect(dica?.textContent).toContain("Não inclua dados sensíveis");
    const observacao = elemento().querySelector("#lancamento-observacao") as HTMLTextAreaElement;
    expect(observacao.getAttribute("aria-describedby")).toBe("dica-lancamento-observacao");
  });

  it("mostra os erros de campo do Problem Details no formulário (ADR-0007)", async () => {
    await montar();
    preencherLancamentoNovo();
    preencher({ pago: true });
    criar.and.returnValue(
      throwError(() =>
        problema(400, {
          code: "DADOS_INVALIDOS",
          message: "Confira os dados informados e tente novamente.",
          errors: [
            { campo: "descricao", mensagem: "Descrição obrigatória." },
            { campo: "valorCentavos", mensagem: "Valor inválido." },
            { campo: "data", mensagem: "Data inválida no servidor." },
            { campo: "pagoEm", mensagem: "Data de pagamento inválida." },
            { campo: "contaId", mensagem: "Conta não encontrada." },
            { campo: "categoriaId", mensagem: "Categoria não encontrada." },
            { campo: "observacao", mensagem: "Observação inválida." },
          ],
        }),
      ),
    );

    enviar();

    expect(texto()).toContain("Descrição obrigatória.");
    expect(texto()).toContain("Valor inválido.");
    expect(texto()).toContain("Data inválida no servidor.");
    expect(texto()).toContain("Data de pagamento inválida.");
    expect(texto()).toContain("Conta não encontrada.");
    expect(texto()).toContain("Categoria não encontrada.");
    expect(texto()).toContain("Observação inválida.");
    const descricao = elemento().querySelector("#lancamento-descricao") as HTMLInputElement;
    expect(descricao.getAttribute("aria-invalid")).toBe("true");
    expect(descricao.getAttribute("aria-describedby")).toBe("erro-lancamento-descricao");
    expect(componente.form.controls.descricao.valid).toBeTrue();
  });

  it("em conflito de versão mostra a mensagem do servidor, sai da edição e recarrega (RN-103, D113)", async () => {
    await montar();
    clicar("Editar");
    atualizar.and.returnValue(
      throwError(() =>
        problema(409, {
          code: "CONFLITO_CONCORRENCIA",
          message: "O lançamento foi alterado por outra sessão. Recarregue e tente novamente.",
        }),
      ),
    );

    enviar();

    expect(texto()).toContain("O lançamento foi alterado por outra sessão. Recarregue e tente novamente.");
    expect(componente.lancamentoEditando).toBeNull();
    expect(componente.form.controls.descricao.value).toBe("");
    expect(texto()).toContain("Novo lançamento");
    expect(consultar).toHaveBeenCalledTimes(2);
  });

  it("sai da edição e recarrega quando o lançamento não existe mais (404)", async () => {
    await montar();
    clicar("Editar");
    atualizar.and.returnValue(
      throwError(() => problema(404, { code: "NAO_ENCONTRADO", message: "Lançamento não encontrado." })),
    );

    enviar();

    expect(texto()).toContain("Lançamento não encontrado.");
    expect(componente.lancamentoEditando).toBeNull();
    expect(componente.form.controls.descricao.value).toBe("");
    expect(consultar).toHaveBeenCalledTimes(2);
  });

  for (const status of [404, 409] as const) {
    it(`preserva o formulário e a chave no POST quando a criação falha com ${status} (D113)`, async () => {
      await montar();
      preencherLancamentoNovo();
      criar.and.returnValue(
        throwError(() =>
          problema(status, {
            code: status === 404 ? "NAO_ENCONTRADO" : "CATEGORIA_ARQUIVADA",
            message: "Falha da criação.",
          }),
        ),
      );

      enviar();

      expect(texto()).toContain("Falha da criação.");
      expect(componente.form.controls.descricao.value).toBe("Almoço");
      expect(componente.form.controls.valorCentavos.value).toBe(4290);
      expect(componente.form.controls.contaId.value).toBe(12);
      expect(componente.lancamentoEditando).toBeNull();
      expect(consultar).toHaveBeenCalledTimes(1);

      criar.and.returnValue(of(almoco));
      enviar();
      expect(criar.calls.count()).toBe(2);
      expect(criar.calls.argsFor(1)[1]).toBe(criar.calls.argsFor(0)[1]);
    });
  }

  it("mostra a natureza incompatível por campo e os textos seguros de 413/429 (422/413/429)", async () => {
    await montar();
    preencherLancamentoNovo();
    criar.and.returnValue(
      throwError(() =>
        problema(422, {
          code: "NATUREZA_INCOMPATIVEL",
          message: "A categoria precisa ser da mesma natureza do lançamento.",
          errors: [{ campo: "categoriaId", mensagem: "Categoria de despesa esperada." }],
        }),
      ),
    );

    enviar();
    expect(texto()).toContain("Categoria de despesa esperada.");

    criar.and.returnValue(
      throwError(() =>
        problema(413, {
          code: "CORPO_MUITO_GRANDE",
          message: "O corpo da requisição excede o limite de 64 KB.",
        }),
      ),
    );
    enviar();
    expect(texto()).toContain("O corpo da requisição excede o limite de 64 KB.");

    criar.and.returnValue(
      throwError(() => problema(429, { code: "MUITAS_REQUISICOES", message: "Muitas requisições." })),
    );
    enviar();
    expect(texto()).toContain("Muitas requisições.");
  });

  it("exclui somente depois da confirmação, com foco no Confirmar e no título após excluir (RF-06/D38)", async () => {
    await montar();

    clicar("Excluir");
    expect(excluir).not.toHaveBeenCalled();
    expect(botao("Confirmar").getAttribute("aria-label")).toBe("Confirmar exclusão de Almoço");
    expect(document.activeElement).toBe(botao("Confirmar"));

    clicar("Cancelar");
    expect(excluir).not.toHaveBeenCalled();
    const excluirDeVolta = botao("Excluir");
    expect(excluirDeVolta.id).toBe("lancamento-excluir-71");
    expect(document.activeElement).toBe(excluirDeVolta);

    clicar("Excluir");
    clicar("Confirmar");

    expect(excluir).toHaveBeenCalledOnceWith(71);
    expect(texto()).toContain("Lançamento excluído.");
    expect(document.activeElement).toBe(elemento().querySelector("#titulo-lista-lancamentos") as HTMLElement);
    expect(consultar).toHaveBeenCalledTimes(2);
  });

  it("mantém o foco no título da lista após excluir mesmo com a recarga assíncrona (WCAG 2.4.3)", async () => {
    await montar();
    clicar("Excluir");
    const lancamentos = new Subject<ConsultaLancamentosResponse>();
    const contas = new Subject<ContaFinanceira[]>();
    const categorias = new Subject<CategoriaFinanceira[]>();
    consultar.and.returnValue(lancamentos.asObservable());
    listarContas.and.returnValue(contas.asObservable());
    listarCategorias.and.returnValue(categorias.asObservable());

    clicar("Confirmar");

    // A linha e o botão focado saíram do DOM, mas o título da lista continua montado durante a recarga.
    expect(componente.ocupado).toBeFalse();
    expect(componente.carregando).toBeTrue();
    expect(elemento().querySelector("#titulo-lista-lancamentos")).not.toBeNull();
    expect(document.activeElement).toBe(elemento().querySelector("#titulo-lista-lancamentos") as HTMLElement);

    lancamentos.next(pagina([]));
    lancamentos.complete();
    contas.next([contaCorrente]);
    contas.complete();
    categorias.next([categoriaDespesa]);
    categorias.complete();
    fixture.detectChanges();
    await fixture.whenStable();

    expect(componente.carregando).toBeFalse();
    expect(document.activeElement).toBe(elemento().querySelector("#titulo-lista-lancamentos") as HTMLElement);
    expect(texto()).toContain("Lançamento excluído.");
  });

  it("cancela a confirmação com Escape e devolve o foco ao Excluir (rodada de revisão)", async () => {
    await montar();
    clicar("Excluir");

    botao("Confirmar").dispatchEvent(new KeyboardEvent("keydown", { key: "Escape" }));
    fixture.detectChanges();

    expect(componente.confirmandoExclusao).toBeNull();
    expect(document.activeElement).toBe(botao("Excluir"));
  });

  it("em 409 ao excluir mostra a mensagem, fecha a confirmação e recarrega", async () => {
    await montar();
    excluir.and.returnValue(
      throwError(() =>
        problema(409, {
          code: "CONFLITO_CONCORRENCIA",
          message: "O lançamento foi alterado por outra sessão. Recarregue e tente novamente.",
        }),
      ),
    );

    clicar("Excluir");
    clicar("Confirmar");

    expect(texto()).toContain("O lançamento foi alterado por outra sessão. Recarregue e tente novamente.");
    expect(componente.confirmandoExclusao).toBeNull();
    expect(componente.ocupado).toBeFalse();
    expect(document.activeElement).toBe(elemento().querySelector("#titulo-lista-lancamentos") as HTMLElement);
    expect(consultar).toHaveBeenCalledTimes(2);
  });

  it("desabilita editar, excluir, atualizar e envio enquanto uma ação está em voo (D38)", async () => {
    await montar();
    const resposta = new Subject<void>();
    excluir.and.returnValue(resposta.asObservable());

    clicar("Excluir");
    clicar("Confirmar");

    expect(componente.bloqueado).toBeTrue();
    expect(botao("Editar").disabled).toBeTrue();
    expect(botao("Excluir").disabled).toBeTrue();
    expect(botaoAtualizar().disabled).toBeTrue();
    expect((elemento().querySelector('form button[type="submit"]') as HTMLButtonElement).disabled).toBeTrue();

    resposta.next();
    resposta.complete();
    fixture.detectChanges();

    expect(componente.bloqueado).toBeFalse();
    expect(botao("Editar").disabled).toBeFalse();
  });

  it("em 401 na leitura limpa listas/seleção, fecha o histórico e não mantém dado na tela (W4/A3)", async () => {
    await montar();
    caixaSelecao("Almoço").click();
    componente.abrirHistorico(almoco);
    fixture.detectChanges();
    expect(componente.historicoAberto).toBeTrue();

    consultar.and.returnValue(throwError(() => problema(401, { code: "NAO_AUTENTICADO" })));
    componente.carregar();
    fixture.detectChanges();

    expect(texto()).toContain("Sua sessão expirou. Entre novamente para continuar.");
    expect(componente.lancamentos).toEqual([]);
    expect(componente.contas).toEqual([]);
    expect(componente.categorias).toEqual([]);
    expect(componente.quantidadeSelecionada).toBe(0);
    expect(componente.historicoAberto).toBeFalse();
    expect(componente.historicoLancamento).toBeNull();
    expect(componente.historicoItens).toEqual([]);
    expect(elemento().querySelector('[role="dialog"]')).toBeNull();
  });

  it("limpa o formulário e a chave pendente no 401, sem depender do interceptor (W4)", async () => {
    await montar();
    preencherLancamentoNovo();
    criar.and.returnValue(throwError(() => problema(401, { code: "NAO_AUTENTICADO" })));

    enviar();

    expect(texto()).toContain("Sua sessão expirou. Entre novamente para continuar.");
    expect(componente.form.controls.descricao.value).toBe("");
    expect(componente.form.controls.valorCentavos.value).toBeNull();
    expect(componente.form.controls.data.value).toBe(dataHojeApi());
    expect(componente.lancamentoEditando).toBeNull();

    const primeira = criar.calls.argsFor(0)[1] as string;
    criar.and.returnValue(of(almoco));
    preencherLancamentoNovo();
    enviar();

    // A chave foi descartada no 401: o mesmo payload, reenviado depois, usa uma chave nova.
    expect(criar.calls.count()).toBe(2);
    expect(criar.calls.argsFor(1)[1]).not.toBe(primeira);
  });

  it("bloqueia as ações e o envio enquanto as listas recarregam, evitando editar com versão velha (D42)", async () => {
    await montar();
    const lancamentos = new Subject<ConsultaLancamentosResponse>();
    const contas = new Subject<ContaFinanceira[]>();
    const categorias = new Subject<CategoriaFinanceira[]>();
    consultar.and.returnValue(lancamentos.asObservable());
    listarContas.and.returnValue(contas.asObservable());
    listarCategorias.and.returnValue(categorias.asObservable());

    componente.carregar();
    fixture.detectChanges();

    expect(componente.carregando).toBeTrue();
    expect(componente.acoesBloqueadas).toBeTrue();

    componente.editar(almoco);
    expect(componente.lancamentoEditando).toBeNull();

    preencherLancamentoNovo();
    componente.salvar();
    expect(criar).not.toHaveBeenCalled();

    lancamentos.next(pagina([almoco]));
    lancamentos.complete();
    contas.next([contaCorrente]);
    contas.complete();
    categorias.next([categoriaDespesa]);
    categorias.complete();
    fixture.detectChanges();

    expect(componente.carregando).toBeFalse();
    expect(componente.acoesBloqueadas).toBeFalse();
    expect((elemento().querySelector('form button[type="submit"]') as HTMLButtonElement).disabled).toBeFalse();
    componente.editar(almoco);
    expect(componente.lancamentoEditando?.id).toBe(71);
  });

  it("mantém a mensagem do 409 quando a recarga seguinte falha (D42)", async () => {
    await montar();
    clicar("Editar");
    atualizar.and.returnValue(
      throwError(() =>
        problema(409, {
          code: "CONFLITO_CONCORRENCIA",
          message: "O lançamento foi alterado por outra sessão. Recarregue e tente novamente.",
        }),
      ),
    );
    const lancamentos = new Subject<ConsultaLancamentosResponse>();
    const contas = new Subject<ContaFinanceira[]>();
    const categorias = new Subject<CategoriaFinanceira[]>();
    consultar.and.returnValue(lancamentos.asObservable());
    listarContas.and.returnValue(contas.asObservable());
    listarCategorias.and.returnValue(categorias.asObservable());

    enviar();

    expect(texto()).toContain("O lançamento foi alterado por outra sessão. Recarregue e tente novamente.");
    expect(componente.carregando).toBeTrue();

    const falha = problema(500);
    lancamentos.error(falha);
    contas.error(falha);
    categorias.error(falha);
    fixture.detectChanges();

    expect(texto()).toContain("O lançamento foi alterado por outra sessão. Recarregue e tente novamente.");
    expect(texto()).toContain("Não foi possível carregar os lançamentos.");
    expect(componente.erroDeCarga).toBeTrue();
    expect(componente.carregando).toBeFalse();
  });

  it("não grava valor financeiro em localStorage/sessionStorage na carga, criação e exclusão confirmada (W4)", async () => {
    const gravar = spyOn(Storage.prototype, "setItem").and.callThrough();
    localStorage.clear();
    sessionStorage.clear();
    await montar();
    preencherLancamentoNovo();

    enviar();
    clicar("Excluir");
    clicar("Confirmar");

    expect(excluir).toHaveBeenCalledOnceWith(71);
    expect(texto()).toContain("Lançamento excluído.");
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
    preencherLancamentoNovo();
    criar.and.returnValue(throwError(() => problema(401, { code: "NAO_AUTENTICADO" })));

    enviar();

    expect(texto()).toContain("Sua sessão expirou. Entre novamente para continuar.");
    expect(componente.form.controls.descricao.value).toBe("");
    expect(gravar).not.toHaveBeenCalled();
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);

    fixture.destroy();

    expect(gravar).not.toHaveBeenCalled();
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);
  });

  describe("transferências (F1-T04-web)", () => {
    it("exibe as duas pernas como uma linha neutra, na ordem do servidor (RF-03/D134)", async () => {
      await montar({ lancamentos: [almoco, pernaEntrada, pernaSaida], contas: [contaCorrente, contaPoupanca] });

      expect(componente.linhas.length).toBe(2);
      expect(texto()).toContain("Para a poupança");
      expect(texto().indexOf("Para a poupança")).toBeGreaterThan(texto().indexOf("Almoço"));
      expect(texto()).toContain("Conta corrente → Poupança");
      expect(texto()).toContain("R$ 500,00");
      expect(texto()).not.toContain("- R$ 500,00");
      expect(texto()).toContain("Transferência");
      expect(texto()).toContain("2 lançamentos carregados · 2 pagos · 0 pendentes");
      expect(elemento().querySelectorAll(".lancamento-item.transferencia").length).toBe(1);
    });

    it("identifica editar/excluir pela descrição, contas e data — duas transferências iguais não têm o mesmo nome (WCAG 2.5.3)", async () => {
      const primeira = { ...pernaSaida, descricao: "Transferência" };
      const segundaSaida = {
        ...pernaSaida,
        id: 92,
        grupoTransferenciaId: outroGrupoTransferencia,
        descricao: "Transferência",
        contaId: 16,
        valorCentavos: 1000,
        data: "2026-11-21",
      };
      const segundaEntrada = {
        ...pernaEntrada,
        id: 93,
        grupoTransferenciaId: outroGrupoTransferencia,
        descricao: "Transferência",
        contaId: 15,
        valorCentavos: 1000,
        data: "2026-11-21",
      };

      await montar({
        lancamentos: [primeira, pernaEntrada, segundaSaida, segundaEntrada],
        contas: [contaCorrente, contaPoupanca, contaDolar],
      });

      const rotulos = Array.from(
        elemento().querySelectorAll(".lancamento-item.transferencia button"),
      ).map((item) => item.getAttribute("aria-label"));
      expect(rotulos).toContain("Editar transferência Transferência (Conta corrente → Poupança, 20/11/2026)");
      expect(rotulos).toContain("Excluir transferência Transferência (Conta dólar → Poupança, 21/11/2026)");
      expect(new Set(rotulos).size).toBe(rotulos.length);
    });

    it("marca o par incompleto e bloqueia editar/excluir, sem sumir com a perna (D134)", async () => {
      await montar({ lancamentos: [pernaSaida], contas: [contaCorrente, contaPoupanca] });

      expect(componente.linhas.length).toBe(1);
      expect(transferenciaExibida().estado).toBe("parcial");
      expect(componente.podeEditarTransferencia(transferenciaExibida())).toBeFalse();
      expect(texto()).toContain("Incompleta");
      expect(texto()).toContain("Par incompleto");
      expect(botao("Editar").disabled).toBeTrue();
      expect(botao("Excluir").disabled).toBeTrue();
    });

    it("marca o par divergente, orienta recarregar e bloqueia editar/excluir (D134/D142)", async () => {
      await montar({
        lancamentos: [pernaSaida, { ...pernaEntrada, versao: pernaSaida.versao + 1 }],
        contas: [contaCorrente, contaPoupanca],
      });

      expect(transferenciaExibida().estado).toBe("divergente");
      expect(componente.podeEditarTransferencia(transferenciaExibida())).toBeFalse();
      expect(texto()).toContain("Versões divergentes");
      expect(texto()).toContain("recarregue a lista");
      expect(botao("Editar").disabled).toBeTrue();
      expect(botao("Excluir").disabled).toBeTrue();
    });

    it("cria a transferência com o contrato, sem moeda/observação e com Idempotency-Key (RF-01/RN-100)", async () => {
      await montar({ lancamentos: [], contas: [contaCorrente, contaPoupanca] });
      preencherTransferenciaNova();

      expect(componente.valorPreview).toBe("R$ 500,00");
      enviar();

      expect(criarTransferencia).toHaveBeenCalledTimes(1);
      expect(criar).not.toHaveBeenCalled();
      const [dados, chave] = criarTransferencia.calls.mostRecent().args;
      expect(dados).toEqual({
        contaOrigemId: 12,
        contaDestinoId: 15,
        valorCentavos: 50000,
        data: "2026-11-20",
        pagoEm: "2026-11-20",
        descricao: "Para a poupança",
      });
      expect(dados.moeda).toBeUndefined();
      expect(dados.observacao).toBeUndefined();
      expect(dados.categoriaId).toBeUndefined();
      expect(dados.espacoId).toBeUndefined();
      expect(dados.versao).toBeUndefined();
      expect(typeof chave).toBe("string");
      expect((chave as string).length).toBeGreaterThanOrEqual(16);
      expect(texto()).toContain("Transferência criada.");
      expect(componente.form.controls.tipo.value).toBe("DESPESA");
      expect(componente.form.controls.contaDestinoId.value).toBeNull();
      expect(consultar).toHaveBeenCalledTimes(2);
    });

    it("reusa a chave na retentativa e renova após sucesso ou payload alterado na transferência (D135)", async () => {
      await montar({ lancamentos: [], contas: [contaCorrente, contaPoupanca] });
      preencherTransferenciaNova();
      criarTransferencia.and.returnValue(throwError(() => problema(500)));

      enviar();
      enviar();

      expect(criarTransferencia.calls.count()).toBe(2);
      const primeira = criarTransferencia.calls.argsFor(0)[1] as string;
      expect(criarTransferencia.calls.argsFor(1)[1]).toBe(primeira);

      preencher({ valorCentavos: 30000 });
      enviar();
      const alterada = criarTransferencia.calls.argsFor(2)[1] as string;
      expect(alterada).not.toBe(primeira);

      criarTransferencia.and.returnValue(of(transferenciaApi));
      enviar();
      expect(criarTransferencia.calls.argsFor(3)[1]).toBe(alterada);

      preencherTransferenciaNova();
      enviar();
      expect(criarTransferencia.calls.count()).toBe(5);
      expect(criarTransferencia.calls.argsFor(4)[1]).not.toBe(alterada);
    });

    it("edita a transferência pela unidade com a versão das duas pernas (RF-02/RN-103)", async () => {
      await montar({ lancamentos: [pernaEntrada, pernaSaida], contas: [contaCorrente, contaPoupanca] });
      clicar("Editar");

      expect(componente.transferenciaEditando?.grupoId).toBe(grupoTransferencia);
      expect(componente.form.controls.tipo.value).toBe("TRANSFERENCIA");
      expect(componente.form.controls.tipo.disabled).toBeTrue();
      expect(componente.form.controls.contaId.value).toBe(12);
      expect(componente.form.controls.contaDestinoId.value).toBe(15);
      expect(componente.form.controls.valorCentavos.value).toBe(50000);
      expect(componente.form.controls.categoriaId.value).toBeNull();
      expect(componente.form.controls.pago.value).toBeTrue();
      expect(texto()).toContain("Editar transferência");
      expect(elemento().querySelector("#lancamento-categoria")).toBeNull();

      preencher({ valorCentavos: 30000, descricao: "Para a poupança nova" });
      enviar();

      expect(atualizarTransferencia).toHaveBeenCalledTimes(1);
      expect(atualizar).not.toHaveBeenCalled();
      const [grupoId, dados] = atualizarTransferencia.calls.mostRecent().args;
      expect(grupoId).toBe(grupoTransferencia);
      expect(dados).toEqual({
        contaOrigemId: 12,
        contaDestinoId: 15,
        valorCentavos: 30000,
        data: "2026-11-20",
        pagoEm: "2026-11-20",
        descricao: "Para a poupança nova",
        versao: 3,
      });
      expect(texto()).toContain("Transferência atualizada.");
      expect(texto()).toContain("Novo lançamento");
      expect(consultar).toHaveBeenCalledTimes(2);
    });

    it("em 409 na edição da transferência mostra a mensagem, sai da edição e recarrega (D136)", async () => {
      await montar({ lancamentos: [pernaEntrada, pernaSaida], contas: [contaCorrente, contaPoupanca] });
      clicar("Editar");
      atualizarTransferencia.and.returnValue(
        throwError(() =>
          problema(409, {
            code: "CONFLITO_CONCORRENCIA",
            message: "A transferência foi alterada por outra sessão. Recarregue e tente novamente.",
          }),
        ),
      );

      enviar();

      expect(texto()).toContain("A transferência foi alterada por outra sessão. Recarregue e tente novamente.");
      expect(componente.transferenciaEditando).toBeNull();
      expect(componente.form.controls.contaDestinoId.value).toBeNull();
      expect(texto()).toContain("Novo lançamento");
      expect(consultar).toHaveBeenCalledTimes(2);
    });

    it("exclui a transferência em unidade, com confirmação, foco e recarga (RF-02/D139)", async () => {
      await montar({ lancamentos: [pernaEntrada, pernaSaida], contas: [contaCorrente, contaPoupanca] });

      clicar("Excluir");
      expect(excluirTransferencia).not.toHaveBeenCalled();
      expect(document.activeElement).toBe(botao("Confirmar"));

      clicar("Cancelar");
      expect(excluirTransferencia).not.toHaveBeenCalled();
      const excluirDeVolta = botao("Excluir");
      expect(excluirDeVolta.id).toBe(`transferencia-excluir-${grupoTransferencia}`);
      expect(document.activeElement).toBe(excluirDeVolta);

      clicar("Excluir");
      clicar("Confirmar");

      expect(excluirTransferencia).toHaveBeenCalledOnceWith(grupoTransferencia);
      expect(texto()).toContain("Transferência excluída.");
      expect(document.activeElement).toBe(elemento().querySelector("#titulo-lista-lancamentos") as HTMLElement);
      expect(consultar).toHaveBeenCalledTimes(2);
    });

    it("em 404 ao excluir a transferência mostra a mensagem e recarrega (D136)", async () => {
      await montar({ lancamentos: [pernaEntrada, pernaSaida], contas: [contaCorrente, contaPoupanca] });
      excluirTransferencia.and.returnValue(
        throwError(() => problema(404, { code: "NAO_ENCONTRADO", message: "Transferência não encontrada." })),
      );

      clicar("Excluir");
      clicar("Confirmar");

      expect(texto()).toContain("Transferência não encontrada.");
      expect(componente.confirmandoExclusaoTransferencia).toBeNull();
      expect(componente.ocupado).toBeFalse();
      expect(document.activeElement).toBe(elemento().querySelector("#titulo-lista-lancamentos") as HTMLElement);
      expect(consultar).toHaveBeenCalledTimes(2);
    });

    it("em 409 ao excluir a transferência mostra a mensagem, fecha a confirmação e recarrega (D136)", async () => {
      await montar({ lancamentos: [pernaEntrada, pernaSaida], contas: [contaCorrente, contaPoupanca] });
      excluirTransferencia.and.returnValue(
        throwError(() =>
          problema(409, {
            code: "CONFLITO_CONCORRENCIA",
            message: "A transferência foi alterada por outra sessão. Recarregue e tente novamente.",
          }),
        ),
      );

      clicar("Excluir");
      clicar("Confirmar");

      expect(texto()).toContain("A transferência foi alterada por outra sessão. Recarregue e tente novamente.");
      expect(componente.confirmandoExclusaoTransferencia).toBeNull();
      expect(componente.ocupado).toBeFalse();
      expect(document.activeElement).toBe(elemento().querySelector("#titulo-lista-lancamentos") as HTMLElement);
      expect(consultar).toHaveBeenCalledTimes(2);
    });

    it("mostra o 422 MOEDAS_DIFERENTES no contaDestinoId e foca o select (RN-005)", async () => {
      await montar({ lancamentos: [], contas: [contaCorrente, contaPoupanca] });
      preencherTransferenciaNova();
      criarTransferencia.and.returnValue(
        throwError(() =>
          problema(422, {
            code: "MOEDAS_DIFERENTES",
            message: "As contas da transferência precisam usar a mesma moeda.",
            errors: [{ campo: "contaDestinoId", mensagem: "Escolha uma conta com a mesma moeda da origem." }],
          }),
        ),
      );

      enviar();

      expect(texto()).toContain("Escolha uma conta com a mesma moeda da origem.");
      expect(componente.erroContaDestino).toBe("Escolha uma conta com a mesma moeda da origem.");
      const destino = elemento().querySelector("#lancamento-conta-destino") as HTMLSelectElement;
      expect(destino.getAttribute("aria-invalid")).toBe("true");
      expect(document.activeElement).toBe(destino);
      expect(componente.form.controls.contaDestinoId.value).toBe(15);
    });

    it("recusa origem igual ao destino sem chamar a API e foca a conta de destino (RN-022)", async () => {
      await montar({ lancamentos: [], contas: [contaCorrente, contaPoupanca] });
      preencherTransferenciaNova();
      preencher({ contaDestinoId: 12 });

      enviar();

      expect(criarTransferencia).not.toHaveBeenCalled();
      expect(texto()).toContain("Confira os campos destacados.");
      expect(texto()).toContain("Escolha contas diferentes.");
      const destino = elemento().querySelector("#lancamento-conta-destino") as HTMLSelectElement;
      expect(destino.getAttribute("aria-invalid")).toBe("true");
      expect(document.activeElement).toBe(destino);
    });

    it("mostra o erro de campo do Problem Details no contaDestinoId (422 TRANSFERENCIA_MESMA_CONTA)", async () => {
      await montar({ lancamentos: [], contas: [contaCorrente, contaPoupanca] });
      preencherTransferenciaNova();
      criarTransferencia.and.returnValue(
        throwError(() =>
          problema(422, {
            code: "TRANSFERENCIA_MESMA_CONTA",
            message: "Escolha contas diferentes para a transferência.",
            errors: [{ campo: "contaDestinoId", mensagem: "Escolha contas diferentes no servidor." }],
          }),
        ),
      );

      enviar();

      expect(texto()).toContain("Escolha contas diferentes no servidor.");
      expect(componente.contaDestinoInvalida).toBeTrue();
      expect(componente.form.controls.contaDestinoId.value).toBe(15);
      expect(componente.form.controls.descricao.value).toBe("Para a poupança");
      const destino = elemento().querySelector("#lancamento-conta-destino") as HTMLSelectElement;
      expect(destino.getAttribute("aria-invalid")).toBe("true");
      expect(document.activeElement).toBe(destino);
    });

    it("foca a conta de origem quando o 422 do servidor marca o contaOrigemId (CA-web-9)", async () => {
      await montar({ lancamentos: [], contas: [contaCorrente, contaPoupanca] });
      preencherTransferenciaNova();
      criarTransferencia.and.returnValue(
        throwError(() =>
          problema(422, {
            code: "CONTA_ARQUIVADA",
            message: "A conta de origem não está disponível.",
            errors: [{ campo: "contaOrigemId", mensagem: "Escolha outra conta de origem." }],
          }),
        ),
      );

      enviar();

      expect(texto()).toContain("Escolha outra conta de origem.");
      expect(componente.erroConta).toBe("Escolha outra conta de origem.");
      const origem = elemento().querySelector("#lancamento-conta") as HTMLSelectElement;
      expect(origem.getAttribute("aria-invalid")).toBe("true");
      expect(document.activeElement).toBe(origem);
    });

    it("sem campo reconhecido, foca o aviso de erro para o leitor de tela (CA-web-9)", async () => {
      await montar({ lancamentos: [], contas: [contaCorrente, contaPoupanca] });
      preencherTransferenciaNova();
      criarTransferencia.and.returnValue(throwError(() => problema(500)));

      enviar();
      fixture.detectChanges();

      const aviso = elemento().querySelector(".flash.danger") as HTMLElement;
      expect(aviso.getAttribute("role")).toBe("alert");
      expect(aviso.getAttribute("tabindex")).toBe("-1");
      expect(document.activeElement).toBe(aviso);
    });

    it("oferece só contas ativas para uma nova e mantém as arquivadas já usadas na edição (D137)", async () => {
      const pernaDestinoArquivada = { ...pernaEntrada, contaId: 13 };
      await montar({
        lancamentos: [pernaSaida, pernaDestinoArquivada],
        contas: [contaCorrente, contaArquivada, contaArquivadaNaoUsada],
      });

      expect(componente.contasDisponiveis.map((conta) => conta.id)).toEqual([12]);
      expect(opcoes("#lancamento-conta")).not.toContain("Poupança antiga (arquivada)");

      clicar("Editar");
      expect(componente.contasDisponiveis.map((conta) => conta.id)).toEqual([12, 13]);
      expect(opcoes("#lancamento-conta")).toContain("Conta corrente");
      expect(opcoes("#lancamento-conta-destino")).toContain("Poupança antiga (arquivada)");
      expect(opcoes("#lancamento-conta-destino")).not.toContain("Conta fechada (arquivada)");
    });

    it("não oferece a conta de origem como destino e avisa quando as moedas diferem (RN-005/RN-022)", async () => {
      await montar({ lancamentos: [], contas: [contaCorrente, contaDolar] });
      preencherTransferenciaNova();
      preencher({ contaDestinoId: 15 });
      expect(componente.contasDestinoDisponiveis.map((conta) => conta.id)).toEqual([16]);

      preencher({ contaDestinoId: 16 });
      expect(componente.avisoMoedasDiferentes).toContain("moedas diferentes");
      expect(texto()).toContain("As contas escolhidas usam moedas diferentes");

      enviar();
      expect(criarTransferencia).toHaveBeenCalledTimes(1);
    });

    it("no 401 limpa a transferência e a chave pendente (W4)", async () => {
      await montar({ lancamentos: [], contas: [contaCorrente, contaPoupanca] });
      preencherTransferenciaNova();
      criarTransferencia.and.returnValue(throwError(() => problema(401, { code: "NAO_AUTENTICADO" })));

      enviar();

      expect(texto()).toContain("Sua sessão expirou. Entre novamente para continuar.");
      expect(componente.form.controls.descricao.value).toBe("");
      expect(componente.form.controls.contaDestinoId.value).toBeNull();
      expect(componente.transferenciaEditando).toBeNull();

      const primeira = criarTransferencia.calls.argsFor(0)[1] as string;
      criarTransferencia.and.returnValue(of(transferenciaApi));
      preencherTransferenciaNova();
      enviar();
      expect(criarTransferencia.calls.argsFor(1)[1]).not.toBe(primeira);
    });

    it("não oferece transferência ao editar um lançamento e trava o tipo na edição da transferência (D136)", async () => {
      await montar({ lancamentos: [almoco, pernaEntrada, pernaSaida], contas: [contaCorrente, contaPoupanca] });

      componente.editar(almoco);
      fixture.detectChanges();
      expect(componente.tiposDisponiveis).toEqual(["DESPESA", "RECEITA"]);
      expect(opcoes("#lancamento-tipo")).not.toContain("Transferência");

      // A rota individual de lançamento recusa perna de transferência (422): a tela nunca oferece essa edição.
      componente.editar(pernaSaida);
      expect(componente.lancamentoEditando?.id).toBe(almoco.id);

      componente.cancelarEdicao();
      componente.editarTransferencia(transferenciaExibida());
      fixture.detectChanges();
      expect(componente.form.controls.tipo.disabled).toBeTrue();
      expect(opcoes("#lancamento-tipo")).toEqual(["Transferência"]);
    });

    it("não grava valor de transferência em localStorage/sessionStorage (W4)", async () => {
      const gravar = spyOn(Storage.prototype, "setItem").and.callThrough();
      localStorage.clear();
      sessionStorage.clear();
      await montar({ lancamentos: [pernaEntrada, pernaSaida], contas: [contaCorrente, contaPoupanca] });
      preencherTransferenciaNova();

      enviar();
      clicar("Excluir");
      clicar("Confirmar");

      expect(criarTransferencia).toHaveBeenCalledTimes(1);
      expect(excluirTransferencia).toHaveBeenCalledOnceWith(grupoTransferencia);
      expect(gravar).not.toHaveBeenCalled();
      expect(localStorage.length).toBe(0);
      expect(sessionStorage.length).toBe(0);
    });
  });

  describe("consulta, filtros e carregar mais (F1-T06-web)", () => {
    it("lê os filtros estruturados da URL e ignora o texto — a URL não carrega busca (D196/W4)", async () => {
      await montar({}, false, {
        de: "2026-11-01",
        ate: "2026-11-30",
        contaId: "12",
        categoriaId: "34",
        status: "PENDENTE",
        tipo: "DESPESA",
        texto: "mercado",
      });

      const filtros = consultar.calls.first().args[0] as FiltrosLancamentos;
      expect(filtros).toEqual({
        de: "2026-11-01",
        ate: "2026-11-30",
        contaId: 12,
        categoriaId: 34,
        status: "PENDENTE",
        tipo: "DESPESA",
        texto: null,
      });
      expect(componente.filtrosForm.controls.de.value).toBe("2026-11-01");
      expect(componente.filtrosForm.controls.texto.value).toBe("");
    });

    it("acompanha o voltar/avançar do navegador sem recarregar no eco da própria URL (D196)", async () => {
      await montar();

      rota.emitir({ status: "PENDENTE" });
      fixture.detectChanges();
      expect((consultar.calls.mostRecent().args[0] as FiltrosLancamentos).status).toBe("PENDENTE");
      expect(componente.filtrosForm.controls.status.value).toBe("PENDENTE");
      expect(consultar.calls.count()).toBe(2);

      rota.emitir({ status: "PENDENTE" });
      fixture.detectChanges();
      expect(consultar.calls.count()).toBe(2);
    });

    it("preserva o texto em memória quando o voltar/avançar aplica a URL (D196)", async () => {
      await montar();

      preencherFiltros({ texto: "  Mercado  " });
      aplicarFiltros();
      expect((consultar.calls.mostRecent().args[0] as FiltrosLancamentos).texto).toBe("Mercado");

      rota.emitir({ status: "PENDENTE" });
      fixture.detectChanges();

      expect((consultar.calls.mostRecent().args[0] as FiltrosLancamentos).texto).toBe("Mercado");
      expect(componente.filtrosForm.controls.texto.value).toBe("Mercado");
      expect(componente.filtrosForm.controls.status.value).toBe("PENDENTE");
    });

    it("canonicaliza uma vez na abertura a URL inválida e não guarda o texto de busca (D196/W4)", async () => {
      let navegar: jasmine.Spy | undefined;
      await montar({}, false, { contaId: "0", status: "X", texto: "mercado" }, (router) => {
        navegar = spyOn(router, "navigate").and.resolveTo(true);
      });

      expect(navegar).toHaveBeenCalledTimes(1);
      const opcoes = navegar?.calls.mostRecent().args[1] as {
        queryParams: Record<string, string>;
        replaceUrl: boolean;
      };
      expect(opcoes.queryParams).toEqual({});
      expect(opcoes.replaceUrl).toBeTrue();
      expect(consultar.calls.first().args[0]).toEqual(FILTROS_VAZIOS);
      expect(componente.filtrosForm.controls.texto.value).toBe("");
    });

    it("não navega na abertura quando a URL já é canônica", async () => {
      let navegar: jasmine.Spy | undefined;
      await montar({}, false, { status: "PENDENTE", contaId: "12" }, (router) => {
        navegar = spyOn(router, "navigate").and.resolveTo(true);
      });

      expect(navegar).not.toHaveBeenCalled();
      expect((consultar.calls.first().args[0] as FiltrosLancamentos).status).toBe("PENDENTE");
    });

    it("descarta conta/categoria inexistente do link, recarrega uma vez e avisa o recorte (CA4)", async () => {
      await montar();
      const router = TestBed.inject(Router);
      const navegar = spyOn(router, "navigate").and.resolveTo(true);
      consultar.and.returnValues(
        throwError(() => problema(404, { code: "NAO_ENCONTRADO", message: "Conta não encontrada." })),
        of(pagina([almoco])),
      );

      rota.emitir({ contaId: "99", categoriaId: "98", status: "PAGO" });
      fixture.detectChanges();

      expect(consultar.calls.count()).toBe(3);
      const recarga = consultar.calls.mostRecent().args[0] as FiltrosLancamentos;
      expect(recarga.contaId).toBeNull();
      expect(recarga.categoriaId).toBeNull();
      expect(recarga.status).toBe("PAGO");
      expect(componente.filtrosForm.controls.contaId.value).toBeNull();
      expect(componente.filtrosForm.controls.categoriaId.value).toBeNull();
      expect(texto()).toContain("conta e categoria");
      expect(texto()).toContain("descartados");
      expect(componente.erroDeCarga).toBeFalse();
      expect(navegar).toHaveBeenCalledWith(
        [],
        jasmine.objectContaining({
          queryParams: { status: "PAGO" },
          replaceUrl: true,
        }),
      );
    });

    it("aplica os filtros, atualiza a URL sem o texto e recarrega a primeira página (RF-032/D176)", async () => {
      await montar();
      const router = TestBed.inject(Router);
      const navigate = spyOn(router, "navigate").and.resolveTo(true);

      preencherFiltros({
        de: "2026-11-01",
        ate: "2026-11-30",
        contaId: 12,
        categoriaId: 34,
        status: "PENDENTE",
        tipo: "DESPESA",
        texto: "  Almoço  ",
      });
      aplicarFiltros();

      expect(navigate).toHaveBeenCalledTimes(1);
      const opcoes = navigate.calls.mostRecent().args[1] as {
        queryParams: Record<string, string>;
        relativeTo: unknown;
      };
      expect(opcoes.queryParams).toEqual({
        de: "2026-11-01",
        ate: "2026-11-30",
        contaId: "12",
        categoriaId: "34",
        status: "PENDENTE",
        tipo: "DESPESA",
      });
      expect(opcoes.relativeTo).toBe(rota);

      const filtros = consultar.calls.mostRecent().args[0] as FiltrosLancamentos;
      expect(filtros.texto).toBe("Almoço");
      expect(consultar.calls.mostRecent().args[1]).toBe(50);
      expect(consultar.calls.count()).toBe(2);
    });

    it("não consulta com período invertido e foca a data final (RF-011/CA3)", async () => {
      await montar();
      const antes = consultar.calls.count();

      preencherFiltros({ de: "2026-12-01", ate: "2026-11-01" });
      aplicarFiltros();

      expect(consultar.calls.count()).toBe(antes);
      expect(texto()).toContain("A data final deve ser igual ou posterior à inicial.");
      expect(document.activeElement).toBe(elemento().querySelector("#filtro-ate") as HTMLInputElement);
    });

    it("carrega mais com o cursor, anexa sem repetir ids e encerra a paginação (RF-03/CA1)", async () => {
      await montar({ lancamentos: [almoco] });
      consultar.and.returnValue(of(pagina([almoco, salario], "cursor-1", true)));
      componente.carregar();
      fixture.detectChanges();

      expect(texto()).toContain("Carregar mais");
      expect(consultar.calls.mostRecent().args[2]).toBeUndefined();

      consultar.and.returnValue(of(pagina([almoco, lancamentoAntigo], null, false)));
      const botaoMais = Array.from(elemento().querySelectorAll("button")).find(
        (item) => (item.textContent ?? "").trim() === "Carregar mais",
      ) as HTMLButtonElement;
      botaoMais.click();
      fixture.detectChanges();

      expect(consultar.calls.mostRecent().args[2]).toBe("cursor-1");
      expect(componente.lancamentos.map((lancamento) => lancamento.id)).toEqual([almoco.id, salario.id, lancamentoAntigo.id]);
      expect(texto()).not.toContain("Carregar mais");
    });

    it("mostra o vazio de filtro e limpa a barra e a URL ao limpar (RF-032)", async () => {
      await montar({ lancamentos: [] });
      const router = TestBed.inject(Router);
      const navigate = spyOn(router, "navigate").and.resolveTo(true);

      preencherFiltros({ status: "PAGO" });
      aplicarFiltros();
      expect(texto()).toContain("Nenhum lançamento encontrado com os filtros.");

      componente.limparFiltros();
      fixture.detectChanges();

      expect(componente.filtros).toEqual(FILTROS_VAZIOS);
      expect(navigate).toHaveBeenCalledWith([], jasmine.objectContaining({ queryParams: {} }));
      expect(texto()).toContain("Nenhum lançamento ainda.");
    });

    it("seleciona só lançamentos simples: a transferência é uma unidade em par (RF-033/D185)", async () => {
      await montar({ lancamentos: [almoco, salario, pernaSaida], contas: [contaCorrente, contaPoupanca] });

      caixaSelecao("Almoço").click();
      fixture.detectChanges();
      expect(componente.quantidadeSelecionada).toBe(1);
      expect(elemento().querySelector('input[aria-label*="Para a poupança"]')).toBeNull();

      const todos = elemento().querySelector(".selecionar-todos input") as HTMLInputElement;
      todos.click();
      fixture.detectChanges();

      expect(componente.quantidadeSelecionada).toBe(2);
      expect(componente.itensSelecionados()).toEqual([
        { id: almoco.id, versao: almoco.versao },
        { id: salario.id, versao: salario.versao },
      ]);
    });

    it("limita a seleção a 100 itens, o teto do contrato (RF-07)", async () => {
      const muitos = Array.from({ length: 101 }, (_, indice) => ({
        ...almoco,
        id: 1000 + indice,
        descricao: `Lançamento ${indice}`,
        data: "2026-11-01",
      }));
      await montar({ lancamentos: muitos });

      const todos = elemento().querySelector(".selecionar-todos input") as HTMLInputElement;
      todos.click();
      fixture.detectChanges();

      expect(componente.quantidadeSelecionada).toBe(100);
      expect(texto()).toContain("Limite de 100 lançamentos por ação em lote.");
    });
  });

  describe("ações em lote (F1-T06-web)", () => {
    it("marca pago com a versão de cada item, recarrega e limpa a seleção (RF-07/RN-103/CA6)", async () => {
      await montar();
      (elemento().querySelector(".selecionar-todos input") as HTMLInputElement).click();
      fixture.detectChanges();
      componente.loteForm.controls.pagoEm.setValue("2026-11-30");

      clicarLote("Marcar pago");

      expect(acoesEmLote).toHaveBeenCalledOnceWith({
        acao: "MARCAR_PAGO",
        pagoEm: "2026-11-30",
        itens: [
          { id: almoco.id, versao: almoco.versao },
          { id: salario.id, versao: salario.versao },
        ],
      });
      expect(texto()).toContain("2 lançamentos marcados como pagos.");
      expect(componente.quantidadeSelecionada).toBe(0);
      expect(consultar).toHaveBeenCalledTimes(2);
    });

    it("bloqueia mudar categoria com naturezas mistas e oferece só a categoria da natureza única (RF-09/RN-071)", async () => {
      await montar();
      (elemento().querySelector(".selecionar-todos input") as HTMLInputElement).click();
      fixture.detectChanges();

      expect(componente.podeMudarCategoriaEmLote).toBeFalse();
      expect((elemento().querySelector("#lote-categoria") as HTMLSelectElement).disabled).toBeTrue();
      expect(texto()).toContain("mesma natureza");

      caixaSelecao("Salário").click();
      fixture.detectChanges();

      expect(componente.podeMudarCategoriaEmLote).toBeTrue();
      const opcoes = Array.from(
        elemento().querySelectorAll("#lote-categoria option") as NodeListOf<HTMLOptionElement>,
      ).map((opcao) => opcao.textContent?.trim());
      expect(opcoes).toContain("Alimentação");
      expect(opcoes).not.toContain("Salário");
    });

    it("mostra o 422 de natureza no campo categoria e mantém a seleção (RF-09/CA7)", async () => {
      await montar();
      caixaSelecao("Almoço").click();
      fixture.detectChanges();
      componente.loteForm.controls.categoriaId.setValue(34);
      acoesEmLote.and.returnValue(
        throwError(() =>
          problema(422, {
            code: "NATUREZA_INCOMPATIVEL",
            message: "Natureza incompatível.",
            errors: [{ campo: "categoriaId", mensagem: "A categoria não aceita este tipo." }],
          }),
        ),
      );

      clicarLote("Mudar categoria");

      expect(texto()).toContain("A categoria não aceita este tipo.");
      expect(componente.quantidadeSelecionada).toBe(1);
      expect(document.activeElement).toBe(elemento().querySelector("#lote-categoria") as HTMLSelectElement);
      expect(consultar).toHaveBeenCalledTimes(1);
    });

    it("em 409 limpa a seleção e recarrega; em 429 preserva para retentar (RF-08/RF-14)", async () => {
      await montar();
      caixaSelecao("Almoço").click();
      fixture.detectChanges();
      acoesEmLote.and.returnValue(
        throwError(() => problema(409, { code: "CONFLITO_CONCORRENCIA", message: "O lançamento foi alterado." })),
      );

      clicarLote("Marcar pendente");
      expect(componente.quantidadeSelecionada).toBe(0);
      expect(consultar).toHaveBeenCalledTimes(2);
      expect(texto()).toContain("O lançamento foi alterado.");

      caixaSelecao("Almoço").click();
      fixture.detectChanges();
      acoesEmLote.and.returnValue(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 429,
              headers: new HttpHeaders({ "Retry-After": "30" }),
              error: { code: "MUITAS_REQUISICOES" },
            }),
        ),
      );

      clicarLote("Marcar pendente");
      expect(componente.quantidadeSelecionada).toBe(1);
      expect(texto()).toContain("Aguarde 30 segundo(s).");
      expect(consultar).toHaveBeenCalledTimes(2);
    });

    it("preserva o errors[categoriaId] de um 409 do lote mesmo com a recarga que limpa erros (D200)", async () => {
      await montar();
      caixaSelecao("Almoço").click();
      fixture.detectChanges();
      componente.loteForm.controls.categoriaId.setValue(34);
      acoesEmLote.and.returnValue(
        throwError(() =>
          problema(409, {
            code: "CATEGORIA_ARQUIVADA",
            message: "A categoria está arquivada.",
            errors: [{ campo: "categoriaId", mensagem: "Escolha uma categoria ativa." }],
          }),
        ),
      );

      clicarLote("Mudar categoria");

      expect(componente.quantidadeSelecionada).toBe(0);
      expect(consultar).toHaveBeenCalledTimes(2);
      expect(componente.errosLote["categoriaId"]).toBe("Escolha uma categoria ativa.");
      expect(texto()).toContain("A categoria está arquivada.");
    });

    it("limita o Retry-After entre 0 e 3600 segundos e ignora valor não numérico (A4)", async () => {
      await montar();
      caixaSelecao("Almoço").click();
      fixture.detectChanges();

      const responder = (retryAfter: string): void => {
        acoesEmLote.and.returnValue(
          throwError(
            () =>
              new HttpErrorResponse({
                status: 429,
                headers: new HttpHeaders({ "Retry-After": retryAfter }),
                error: { code: "MUITAS_REQUISICOES" },
              }),
          ),
        );
        clicarLote("Marcar pendente");
      };

      responder("999999");
      expect(texto()).toContain("Aguarde 3600 segundo(s).");

      responder("-5");
      expect(texto()).toContain("Aguarde 0 segundo(s).");

      responder("12.9");
      expect(texto()).toContain("Aguarde 12 segundo(s).");

      responder("abc");
      expect(texto()).toContain("Muitas tentativas.");
      expect(texto()).not.toContain("segundo(s).");
    });

    it("exclui em lote só depois da confirmação, com foco no Confirmar e recarga (RF-07/CA8)", async () => {
      await montar();
      caixaSelecao("Almoço").click();
      fixture.detectChanges();

      clicarLote("Excluir selecionados");
      expect(componente.confirmandoExclusaoLote).toBeTrue();
      const confirmar = botaoLote("Confirmar exclusão");
      expect(document.activeElement).toBe(confirmar);

      clicarLote("Confirmar exclusão");

      expect(acoesEmLote).toHaveBeenCalledOnceWith({
        acao: "EXCLUIR",
        itens: [{ id: almoco.id, versao: almoco.versao }],
      });
      expect(texto()).toContain("Lançamento excluído.");
      expect(componente.quantidadeSelecionada).toBe(0);
      expect(document.activeElement).toBe(elemento().querySelector("#titulo-lista-lancamentos") as HTMLElement);
    });
  });

  describe("histórico de alterações (F1-T06-web)", () => {
    it("abre o histórico, mostra antes/depois e não expõe IP/UA da trilha (RF-05/RN-112)", async () => {
      await montar({ lancamentos: [almoco] });
      historico.and.returnValue(
        of(
          paginaHistorico(
            [
              {
                ...eventoAlteracao,
                antes: { ...eventoAlteracao.antes, ip: "198.51.100.7", userAgent: "agente" },
                depois: { ...eventoAlteracao.depois, ip: "198.51.100.7", userAgent: "agente" },
              },
            ],
            "901",
            true,
          ),
        ),
      );

      const abrir = elemento().querySelector('button[aria-label="Ver histórico de lançamento Almoço"]') as HTMLButtonElement;
      abrir.focus();
      abrir.click();
      fixture.detectChanges();

      expect(historico).toHaveBeenCalledWith(almoco.id, undefined, null);
      expect(texto()).toContain("Alterado");
      expect(texto()).toContain("Almoço de equipe");
      expect(texto()).toContain("R$ 59,90");
      expect(texto()).toContain("Você");
      expect(texto()).not.toContain("198.51.100.7");
      expect(texto()).not.toContain("agente");
      expect(document.activeElement).toBe(elemento().querySelector("#titulo-historico") as HTMLElement);

      historico.and.returnValue(
        of(
          paginaHistorico(
            [
              {
                ...eventoAlteracao,
                id: 901,
                operacao: "CRIAR",
                antes: null,
                depois: { ...eventoAlteracao.depois },
              },
            ],
            null,
            false,
          ),
        ),
      );
      const mais = Array.from(elemento().querySelectorAll("button")).find(
        (item) => (item.textContent ?? "").trim() === "Carregar mais eventos",
      ) as HTMLButtonElement;
      mais.click();
      fixture.detectChanges();

      expect(historico.calls.mostRecent().args).toEqual([almoco.id, undefined, "901"]);
      expect(texto()).toContain("Criado");

      const dialogo = elemento().querySelector('[role="dialog"]') as HTMLElement;
      dialogo.dispatchEvent(new KeyboardEvent("keydown", { key: "Escape", bubbles: true }));
      fixture.detectChanges();

      expect(componente.historicoAberto).toBeFalse();
      expect(document.activeElement).toBe(abrir);
    });

    it("trata o título e o foco externo como antes do primeiro no trap de Tab (D201/WCAG 2.4.3)", async () => {
      await montar({ lancamentos: [almoco] });
      historico.and.returnValue(of(paginaHistorico([eventoAlteracao], "901", true)));

      componente.abrirHistorico(almoco);
      fixture.detectChanges();

      const titulo = elemento().querySelector("#titulo-historico") as HTMLElement;
      expect(document.activeElement).toBe(titulo);

      titulo.dispatchEvent(new KeyboardEvent("keydown", { key: "Tab", shiftKey: true, bubbles: true }));
      fixture.detectChanges();

      const botoes = Array.from(
        (elemento().querySelector('[role="dialog"]') as HTMLElement).querySelectorAll("button"),
      );
      const primeiro = botoes.find((botao) => (botao.textContent ?? "").trim() === "Fechar") as HTMLButtonElement;
      const ultimo = botoes.find(
        (botao) => (botao.textContent ?? "").trim() === "Carregar mais eventos",
      ) as HTMLButtonElement;
      expect(ultimo).not.toBeUndefined();
      expect(document.activeElement).toBe(ultimo);

      ultimo.dispatchEvent(new KeyboardEvent("keydown", { key: "Tab", bubbles: true }));
      fixture.detectChanges();
      expect(document.activeElement).toBe(primeiro);
    });

    it("em 401 ao carregar o histórico fecha o diálogo e descarta os dados (W4/A3)", async () => {
      await montar();
      historico.and.returnValue(throwError(() => problema(401, { code: "NAO_AUTENTICADO" })));

      componente.abrirHistorico(almoco);
      fixture.detectChanges();

      expect(texto()).toContain("Sua sessão expirou. Entre novamente para continuar.");
      expect(componente.historicoAberto).toBeFalse();
      expect(componente.historicoLancamento).toBeNull();
      expect(componente.historicoItens).toEqual([]);
      expect(componente.lancamentos).toEqual([]);
      expect(componente.contas).toEqual([]);
      expect(componente.categorias).toEqual([]);
    });

    it("desabilita o histórico de transferência sem grupo e ajusta o nome acessível (D198)", async () => {
      const pernaSemGrupo = { ...pernaSaida, id: 95, grupoTransferenciaId: null };
      await montar({ lancamentos: [pernaSemGrupo], contas: [contaCorrente] });

      const linha = elemento().querySelector(".lancamento-item.transferencia") as HTMLElement;
      const botoes = Array.from(linha.querySelectorAll("button"));
      const abrir = botoes.find((botao) => (botao.textContent ?? "").trim() === "Histórico") as HTMLButtonElement;

      expect(abrir.disabled).toBeTrue();
      expect(abrir.getAttribute("aria-label")).toBe("Histórico indisponível: transferência sem grupo");
      abrir.click();
      fixture.detectChanges();

      expect(historico).not.toHaveBeenCalled();
      expect(componente.historicoAberto).toBeFalse();
    });

    it("abre o histórico da transferência pela perna de saída e permite trocar de perna (F1-T04)", async () => {
      await montar({ lancamentos: [pernaSaida, pernaEntrada], contas: [contaCorrente, contaPoupanca] });
      historico.and.returnValue(of(paginaHistorico([])));

      componente.abrirHistoricoDaTransferencia(transferenciaExibida());
      fixture.detectChanges();

      expect(componente.historicoLancamento?.id).toBe(pernaSaida.id);
      expect(componente.pernasDoHistorico.map((perna) => perna.id)).toEqual([pernaSaida.id, pernaEntrada.id]);

      const seletor = elemento().querySelector("#historico-perna") as HTMLSelectElement;
      expect(seletor).not.toBeNull();
      seletor.value = String(pernaEntrada.id);
      seletor.dispatchEvent(new Event("change"));
      fixture.detectChanges();

      expect(componente.historicoLancamento?.id).toBe(pernaEntrada.id);
      expect(historico).toHaveBeenCalledWith(pernaEntrada.id, undefined, null);
    });
  });

  describe("ajustes de saldo (F1-T07-web)", () => {
    it("exibe o ajuste com o sinal da direção, sem categoria e fora da seleção do lote (D235/D237)", async () => {
      await montar({
        lancamentos: [almoco, ajustePositivo, ajusteNegativoPendente],
        contas: [contaCorrente],
      });

      expect(texto()).toContain("Correção do saldo inicial");
      expect(texto()).toContain("Ajuste de entrada");
      expect(texto()).toContain("+ R$ 50,00");
      expect(texto()).toContain("Saque esquecido");
      expect(texto()).toContain("Ajuste de saída");
      expect(texto()).toContain("- R$ 12,50");
      expect(texto()).toContain("Sem categoria");
      expect(texto()).toContain("Pendente");
      expect(texto()).toContain("3 lançamentos carregados");

      // O ajuste não tem checkbox e nunca entra no lote: só o lançamento simples é selecionável.
      expect(
        elemento().querySelector('input[aria-label="Selecionar lançamento Correção do saldo inicial"]'),
      ).toBeNull();
      expect(componente.lancamentosSelecionaveis.map((lancamento) => lancamento.id)).toEqual([71]);
      expect(elemento().querySelectorAll(".lancamento-item.ajuste").length).toBe(2);
    });

    it("cria o ajuste com direção, contrato e Idempotency-Key, sem categoria nem moeda (RF-014/D233)", async () => {
      await montar();
      preencherAjusteNovo("POSITIVO");

      expect(componente.tiposDisponiveis).toContain("AJUSTE");
      expect(componente.ehAjuste).toBeTrue();
      expect(componente.valorPreview).toBe("+ R$ 50,00");
      expect(elemento().querySelector("#lancamento-categoria")).toBeNull();
      expect(elemento().querySelector("#lancamento-direcao")).not.toBeNull();
      expect(texto()).toContain("Novo ajuste");

      enviar();

      expect(criar).not.toHaveBeenCalled();
      expect(criarAjuste).toHaveBeenCalledTimes(1);
      const [dados, chave] = criarAjuste.calls.mostRecent().args as [AjusteSaldoCriacao, string];
      expect(dados).toEqual({
        direcao: "POSITIVO",
        descricao: "Correção do saldo inicial",
        valorCentavos: 5000,
        data: "2026-11-30",
        pagoEm: "2026-11-30",
        contaId: 12,
        observacao: null,
      });
      expect((dados as unknown as Record<string, unknown>)["moeda"]).toBeUndefined();
      expect((dados as unknown as Record<string, unknown>)["categoriaId"]).toBeUndefined();
      expect((dados as unknown as Record<string, unknown>)["espacoId"]).toBeUndefined();
      expect(typeof chave).toBe("string");
      expect((chave as string).length).toBeGreaterThanOrEqual(16);
      expect(texto()).toContain("Ajuste criado.");
      expect(componente.form.controls.tipo.value).toBe("DESPESA");
      expect(componente.form.controls.direcaoAjuste.value).toBe("POSITIVO");
      expect(consultar).toHaveBeenCalledTimes(2);
    });

    it("cria o ajuste negativo como pendente quando não foi pago (RN-010/RN-014)", async () => {
      await montar();
      preencherAjusteNovo("NEGATIVO", { pago: false, pagoEm: null });

      expect(componente.valorPreview).toBe("- R$ 50,00");
      enviar();

      const [dados] = criarAjuste.calls.mostRecent().args as [AjusteSaldoCriacao, string];
      expect(dados.direcao).toBe("NEGATIVO");
      expect(dados.pagoEm).toBeNull();
    });

    it("reusa a Idempotency-Key na retentativa do ajuste e renova após o sucesso (RN-100)", async () => {
      await montar();
      preencherAjusteNovo();
      criarAjuste.and.returnValue(throwError(() => problema(500)));

      enviar();
      enviar();

      expect(criarAjuste.calls.count()).toBe(2);
      const primeira = criarAjuste.calls.argsFor(0)[1] as string;
      expect(criarAjuste.calls.argsFor(1)[1]).toBe(primeira);

      criarAjuste.and.returnValue(of(ajustePositivo));
      enviar();
      preencherAjusteNovo();
      enviar();

      expect(criarAjuste.calls.count()).toBe(4);
      expect(criarAjuste.calls.argsFor(3)[1]).not.toBe(primeira);
    });

    it("edita o ajuste pela rota própria, com a versão lida e o tipo travado (D236/RN-103)", async () => {
      await montar({ lancamentos: [ajustePositivo], contas: [contaCorrente] });

      clicar("Editar");

      expect(componente.form.controls.tipo.value).toBe("AJUSTE");
      expect(componente.form.controls.tipo.disabled).toBeTrue();
      expect(componente.tiposDisponiveis).toEqual(["AJUSTE"]);
      expect(componente.form.controls.direcaoAjuste.value).toBe("POSITIVO");
      expect(componente.form.controls.categoriaId.value).toBeNull();
      expect(texto()).toContain("Editar ajuste");

      preencher({ direcaoAjuste: "NEGATIVO", descricao: "Saque esquecido" });
      enviar();

      expect(atualizar).not.toHaveBeenCalled();
      expect(atualizarAjuste).toHaveBeenCalledTimes(1);
      const [id, dados] = atualizarAjuste.calls.mostRecent().args as [
        number,
        AjusteSaldoCriacao & { versao: number },
      ];
      expect(id).toBe(95);
      expect(dados).toEqual({
        direcao: "NEGATIVO",
        descricao: "Saque esquecido",
        valorCentavos: 5000,
        data: "2026-11-30",
        pagoEm: "2026-11-30",
        contaId: 12,
        observacao: null,
        versao: 1,
      });
      expect((dados as unknown as Record<string, unknown>)["moeda"]).toBeUndefined();
      expect(texto()).toContain("Ajuste atualizado.");
      expect(texto()).toContain("Novo lançamento");
      expect(consultar).toHaveBeenCalledTimes(2);
    });

    it("em 409 na edição do ajuste sai da edição e recarrega preservando a mensagem (RN-103/D113)", async () => {
      await montar({ lancamentos: [ajustePositivo], contas: [contaCorrente] });
      atualizarAjuste.and.returnValue(
        throwError(() =>
          problema(409, {
            code: "CONFLITO_CONCORRENCIA",
            message: "O ajuste foi alterado por outra sessão. Recarregue e tente novamente.",
          }),
        ),
      );

      clicar("Editar");
      preencher({ descricao: "Saque esquecido" });
      enviar();

      expect(componente.lancamentoEditando).toBeNull();
      expect(texto()).toContain("O ajuste foi alterado por outra sessão. Recarregue e tente novamente.");
      expect(consultar).toHaveBeenCalledTimes(2);
    });

    it("exclui o ajuste pela rota própria, com confirmação e foco no título (D236)", async () => {
      await montar({ lancamentos: [ajustePositivo], contas: [contaCorrente] });

      clicar("Excluir");
      expect(excluirAjuste).not.toHaveBeenCalled();
      expect(botao("Confirmar").getAttribute("aria-label")).toBe(
        "Confirmar exclusão de ajuste Correção do saldo inicial",
      );

      clicar("Confirmar");

      expect(excluirAjuste).toHaveBeenCalledOnceWith(95);
      expect(excluir).not.toHaveBeenCalled();
      expect(texto()).toContain("Ajuste excluído.");
      expect(document.activeElement).toBe(elemento().querySelector("#titulo-lista-lancamentos") as HTMLElement);
      expect(consultar).toHaveBeenCalledTimes(2);
    });

    it("mantém o ajuste fora de 'Selecionar todos' e das ações em lote (D235)", async () => {
      await montar({ lancamentos: [almoco, ajustePositivo] });

      componente.alternarTodos({ target: { checked: true } } as unknown as Event);
      fixture.detectChanges();

      expect(Array.from(componente.selecionados)).toEqual([almoco.id]);
      expect(componente.itensSelecionados()).toEqual([{ id: almoco.id, versao: almoco.versao }]);
    });

    it("filtra pelo tipo AJUSTE e mantém o recorte na URL (D237)", async () => {
      await montar();
      const router = TestBed.inject(Router);
      const navegar = spyOn(router, "navigate").and.resolveTo(true);

      preencherFiltros({ tipo: "AJUSTE" });
      aplicarFiltros();

      expect((consultar.calls.mostRecent().args[0] as FiltrosLancamentos).tipo).toBe("AJUSTE");
      expect(navegar).toHaveBeenCalledWith(
        [],
        jasmine.objectContaining({ queryParams: { tipo: "AJUSTE" } }),
      );
    });

    it("mostra o 400 da direção no select e foca o campo (ADR-0007)", async () => {
      await montar();
      criarAjuste.and.returnValue(
        throwError(() =>
          problema(400, {
            code: "DADOS_INVALIDOS",
            message: "Dados inválidos.",
            errors: [{ campo: "direcao", mensagem: "Direção inválida. Use POSITIVO ou NEGATIVO." }],
          }),
        ),
      );
      preencherAjusteNovo();

      enviar();

      expect(texto()).toContain("Direção inválida. Use POSITIVO ou NEGATIVO.");
      expect(componente.direcaoInvalida).toBeTrue();
      expect(document.activeElement).toBe(elemento().querySelector("#lancamento-direcao") as HTMLElement);
    });

    it("valida a direção localmente, usa a dica como descrição e prioriza o erro (RN-012)", async () => {
      await montar();
      preencherAjusteNovo();

      expect(opcoes("#lancamento-direcao")).toEqual(["Entrada (soma ao saldo)", "Saída (subtrai do saldo)"]);
      const seletor = elemento().querySelector("#lancamento-direcao") as HTMLSelectElement;
      expect(seletor.getAttribute("aria-describedby")).toBe("dica-lancamento-direcao");
      expect(elemento().querySelector("#dica-lancamento-direcao")?.textContent).toContain(
        "A magnitude é sempre positiva",
      );

      componente.form.controls.direcaoAjuste.setValue(null as unknown as DirecaoAjuste);
      componente.form.controls.direcaoAjuste.markAsTouched();
      fixture.detectChanges();

      expect(texto()).toContain("Escolha a direção do ajuste (entrada ou saída).");
      expect(componente.direcaoInvalida).toBeTrue();
      expect(seletor.getAttribute("aria-describedby")).toBe("erro-lancamento-direcao");
      expect(elemento().querySelector("#erro-lancamento-direcao")).not.toBeNull();

      enviar();
      expect(criarAjuste).not.toHaveBeenCalled();
      expect(document.activeElement).toBe(seletor);
    });

    it("trata direção nula como neutra e distingue o histórico de ajuste e lançamento (D237)", async () => {
      const lancamentoComMesmaDescricao: LancamentoFinanceiro = {
        ...almoco,
        id: 98,
        descricao: ajusteSemDirecao.descricao,
      };
      await montar({
        lancamentos: [lancamentoComMesmaDescricao, ajusteSemDirecao],
        contas: [contaCorrente],
      });

      expect(componente.rotuloDoLancamento(ajusteSemDirecao)).toBe("Ajuste de saldo");
      expect(componente.formatarValor(ajusteSemDirecao)).toBe("R$ 12,50");
      expect(texto()).not.toContain("Ajuste de entrada");
      expect(texto()).not.toContain("Ajuste de saída");

      const linhaAjuste = elemento().querySelector(".lancamento-item.ajuste") as HTMLElement;
      const badge = linhaAjuste.querySelector(".badge") as HTMLElement;
      const valor = linhaAjuste.querySelector(".lancamento-valor") as HTMLElement;
      expect(badge.textContent).toContain("Ajuste de saldo");
      expect(badge.classList.contains("success")).toBeFalse();
      expect(badge.classList.contains("danger")).toBeFalse();
      expect(valor.textContent).toContain("R$ 12,50");
      expect(valor.classList.contains("receita")).toBeFalse();
      expect(valor.classList.contains("despesa")).toBeFalse();

      expect(
        elemento().querySelector('button[aria-label="Ver histórico de ajuste Ajuste sem direção"]'),
      ).not.toBeNull();
      expect(
        elemento().querySelector('button[aria-label="Ver histórico de lançamento Ajuste sem direção"]'),
      ).not.toBeNull();
    });

    it("usa 'data do ajuste' na mensagem de data obrigatória no modo ajuste (D237)", async () => {
      await montar();
      preencherAjusteNovo();
      componente.form.controls.pago.setValue(false);
      componente.form.controls.data.setValue(null);
      componente.form.controls.data.markAsTouched();
      fixture.detectChanges();

      expect(componente.erroData).toBe("Informe a data do ajuste.");
      expect(texto()).toContain("Informe a data do ajuste.");
    });

    it("em 401 na exclusão do ajuste limpa listas, formulário, chave, seleção e busca (W4)", async () => {
      await montar({ lancamentos: [ajustePositivo, almoco], contas: [contaCorrente] });
      caixaSelecao("Almoço").click();
      preencherFiltros({ tipo: "AJUSTE", texto: "saldo" });
      componente.filtros = { ...FILTROS_VAZIOS, tipo: "AJUSTE", texto: "saldo" };

      preencherAjusteNovo();
      criarAjuste.and.returnValue(throwError(() => problema(500)));
      enviar();
      const chaveAntes = criarAjuste.calls.mostRecent().args[1] as string;

      excluirAjuste.and.returnValue(throwError(() => problema(401, { code: "NAO_AUTENTICADO" })));
      clicar("Excluir");
      clicar("Confirmar");

      expect(texto()).toContain("Sua sessão expirou. Entre novamente para continuar.");
      expect(componente.lancamentos).toEqual([]);
      expect(componente.contas).toEqual([]);
      expect(componente.categorias).toEqual([]);
      expect(componente.quantidadeSelecionada).toBe(0);
      expect(componente.lancamentoEditando).toBeNull();
      expect(componente.form.controls.descricao.value).toBe("");
      expect(componente.form.controls.valorCentavos.value).toBeNull();
      expect(componente.form.controls.contaId.value).toBeNull();
      expect(componente.filtros).toEqual(FILTROS_VAZIOS);
      expect(componente.filtrosForm.controls.texto.value).toBe("");
      expect(componente.filtrosForm.controls.tipo.value).toBeNull();
      expect(componente.ocupado).toBeFalse();
      expect(componente.salvando).toBeFalse();

      // A chave pendente foi descartada: o mesmo payload depois do 401 usa uma chave nova (RN-100/W4).
      criarAjuste.and.returnValue(of(ajustePositivo));
      preencherAjusteNovo();
      enviar();
      expect(criarAjuste.calls.mostRecent().args[1]).not.toBe(chaveAntes);
    });

    it("não grava o valor do ajuste em localStorage/sessionStorage (W4)", async () => {
      const gravar = spyOn(Storage.prototype, "setItem").and.callThrough();
      localStorage.clear();
      sessionStorage.clear();
      await montar();
      preencherAjusteNovo();

      enviar();

      expect(criarAjuste).toHaveBeenCalledTimes(1);
      expect(gravar).not.toHaveBeenCalled();
      expect(localStorage.length).toBe(0);
      expect(sessionStorage.length).toBe(0);
    });
  });

  describe("lançamento rápido (F1-T09-web)", () => {
    /** Dispara `Alt+N` no alvo (documento ou campo), atualiza a view e devolve o evento (para `defaultPrevented`). */
    function atalhoRapido(alvo: EventTarget = document, extras: KeyboardEventInit = {}): KeyboardEvent {
      const evento = new KeyboardEvent("keydown", {
        key: "n",
        code: "KeyN",
        altKey: true,
        bubbles: true,
        cancelable: true,
        ...extras,
      });
      alvo.dispatchEvent(evento);
      fixture.detectChanges();
      return evento;
    }

    function botaoRapido(): HTMLButtonElement {
      const encontrado = Array.from(elemento().querySelectorAll(".page-actions button")).find(
        (item) => (item.textContent ?? "").trim() === "Lançamento rápido",
      );
      if (!encontrado) throw new Error("Botão 'Lançamento rápido' não encontrado.");
      return encontrado as HTMLButtonElement;
    }

    function botaoUsarFormularioCompleto(): HTMLButtonElement {
      const encontrado = Array.from(elemento().querySelectorAll("button")).find(
        (item) => (item.textContent ?? "").trim() === "Usar formulário completo",
      );
      if (!encontrado) throw new Error("Botão 'Usar formulário completo' não encontrado.");
      return encontrado as HTMLButtonElement;
    }

    it("abre o rápido pelo link ?novo=1 com defaults, foco e URL canonicalizada (RF-090.2/CA-web-2)", async () => {
      let navegar: jasmine.Spy | undefined;
      await montar({ contas: [contaCorrente], categorias: [categoriaDespesa] }, false, { novo: "1" }, (router) => {
        navegar = spyOn(router, "navigate").and.resolveTo(true);
      });

      expect(componente.entradaRapida).toBeTrue();
      expect(componente.form.controls.tipo.value).toBe("DESPESA");
      expect(componente.form.controls.data.value).toBe(dataHojeApi());
      expect(componente.form.controls.pago.value).toBeFalse();
      expect(componente.form.controls.pagoEm.value).toBeNull();
      // Sem memória ainda: a única conta ativa vira o padrão e a categoria fica para escolher.
      expect(componente.form.controls.contaId.value).toBe(12);
      expect(componente.form.controls.categoriaId.value).toBeNull();
      expect(texto()).toContain("Lançamento rápido");
      expect(document.activeElement).toBe(elemento().querySelector("#lancamento-descricao") as HTMLInputElement);
      expect(navegar).toHaveBeenCalledTimes(1);
      const opcoes = navegar?.calls.mostRecent().args[1] as {
        queryParams: Record<string, string>;
        replaceUrl: boolean;
      };
      expect(opcoes.queryParams).toEqual({});
      expect(opcoes.replaceUrl).toBeTrue();
      expect(criar).not.toHaveBeenCalled();
    });

    it("não ativa o rápido com novo diferente de 1 (CA-web-2)", async () => {
      await montar({ contas: [contaCorrente], categorias: [categoriaDespesa] }, false, { novo: "0" });

      expect(componente.entradaRapida).toBeFalse();
      expect(componente.form.controls.contaId.value).toBeNull();
      expect(texto()).not.toContain("Lançamento rápido:");
    });

    it("não aplica o ?novo=1 por cima do que a pessoa digitou quando a carga falha e é retentada (security B2)", async () => {
      await montar({ contas: [contaCorrente], categorias: [categoriaDespesa] }, true, { novo: "1" });
      expect(componente.erroDeCarga).toBeTrue();
      expect(componente.entradaRapida).toBeFalse();

      // A lista não voltou, o formulário continua montado e a pessoa começa a preencher.
      const descricao = elemento().querySelector("#lancamento-descricao") as HTMLInputElement;
      descricao.value = "Café";
      descricao.dispatchEvent(new Event("input"));
      fixture.detectChanges();
      expect(componente.form.controls.descricao.value).toBe("Café");

      listarContas.and.returnValue(of([contaCorrente]));
      listarCategorias.and.returnValue(of([categoriaDespesa]));
      consultar.and.returnValue(of(pagina([almoco])));
      componente.carregar();
      fixture.detectChanges();

      // O preparo é descartado sem resetar o rascunho e sem roubar o foco.
      expect(componente.form.controls.descricao.value).toBe("Café");
      expect(componente.form.controls.contaId.value).toBeNull();
      expect(componente.entradaRapida).toBeFalse();
      expect(texto()).not.toContain("Lançamento rápido:");
      expect(document.activeElement).not.toBe(descricao);
    });

    it("preserva o rascunho de transferência/ajuste e só consome o atalho quando prepara o rápido (RF-090.1/D269)", async () => {
      await montar({ contas: [contaCorrente, contaPoupanca], categorias: [categoriaDespesa] });
      preencherTransferenciaNova();

      const eventoTransferencia = atalhoRapido();
      expect(eventoTransferencia.defaultPrevented).toBeFalse();
      expect(componente.entradaRapida).toBeFalse();
      expect(componente.form.controls.tipo.value).toBe("TRANSFERENCIA");
      expect(componente.form.controls.descricao.value).toBe("Para a poupança");
      expect(componente.form.controls.valorCentavos.value).toBe(50000);
      expect(componente.form.controls.contaId.value).toBe(12);
      expect(componente.form.controls.contaDestinoId.value).toBe(15);
      expect(componente.lancamentoRapidoDisponivel).toBeFalse();

      preencherAjusteNovo();
      const eventoAjuste = atalhoRapido();
      expect(eventoAjuste.defaultPrevented).toBeFalse();
      expect(componente.entradaRapida).toBeFalse();
      expect(componente.form.controls.tipo.value).toBe("AJUSTE");
      expect(componente.form.controls.descricao.value).toBe("Correção do saldo inicial");
      expect(componente.form.controls.valorCentavos.value).toBe(5000);

      // O botão da tela é o mesmo caminho: recusa sem tocar no rascunho.
      expect(componente.iniciarLancamentoRapido()).toBeFalse();
      expect(componente.form.controls.tipo.value).toBe("AJUSTE");
    });

    it("oferece o botão 'Lançamento rápido' na tela, desabilitado em edição e em rascunho completo (reviewer #3)", async () => {
      await montar({ contas: [contaCorrente], categorias: [categoriaDespesa] });
      expect(botaoRapido().disabled).toBeFalse();

      botaoRapido().click();
      fixture.detectChanges();

      expect(componente.entradaRapida).toBeTrue();
      expect(document.activeElement).toBe(elemento().querySelector("#lancamento-descricao") as HTMLInputElement);

      componente.sairDoLancamentoRapido();
      componente.editar(almoco);
      fixture.detectChanges();
      expect(botaoRapido().disabled).toBeTrue();
      expect(componente.lancamentoEditando?.id).toBe(71);

      componente.cancelarEdicao();
      preencherTransferenciaNova();
      expect(botaoRapido().disabled).toBeTrue();
      expect(componente.form.controls.descricao.value).toBe("Para a poupança");
    });

    it("prepara o rápido pelo atalho Alt+N com defaults, foco e dica, sem enviar nada (RF-090.1/3/6)", async () => {
      await montar({ contas: [contaCorrente, contaPoupanca], categorias: [categoriaDespesa] });
      // Rascunho de criação simples: o rápido o substitui como um "novo" (o de transferência/ajuste é preservado —
      // teste próprio em RF-090.1/D269).
      preencher({ tipo: "DESPESA", descricao: "Rascunho", valorCentavos: 1000, contaId: 12, categoriaId: 34 });

      const evento = atalhoRapido();

      expect(evento.defaultPrevented).toBeTrue();
      expect(componente.entradaRapida).toBeTrue();
      expect(componente.form.controls.tipo.value).toBe("DESPESA");
      expect(componente.form.controls.descricao.value).toBe("");
      expect(componente.form.controls.valorCentavos.value).toBeNull();
      expect(componente.form.controls.data.value).toBe(dataHojeApi());
      expect(componente.form.controls.pago.value).toBeFalse();
      expect(componente.form.controls.pagoEm.value).toBeNull();
      // Duas contas ativas e nenhuma memória: o padrão não escolhe uma conta no escuro.
      expect(componente.form.controls.contaId.value).toBeNull();
      expect(componente.form.controls.categoriaId.value).toBeNull();
      expect(document.activeElement).toBe(elemento().querySelector("#lancamento-descricao") as HTMLInputElement);
      expect(texto()).toContain("Lançamento rápido");
      expect(criar).not.toHaveBeenCalled();
    });

    it("ignora o atalho em campo editável, com modificador, durante edição e com o histórico aberto (RF-090.1/CA-web-4)", async () => {
      await montar();
      const descricao = elemento().querySelector("#lancamento-descricao") as HTMLInputElement;
      preencher({ descricao: "Rascunho", valorCentavos: 1000, contaId: 12, categoriaId: 34 });
      descricao.focus();

      atalhoRapido(descricao);
      expect(componente.entradaRapida).toBeFalse();
      expect(componente.form.controls.descricao.value).toBe("Rascunho");

      atalhoRapido(document, { ctrlKey: true });
      expect(componente.entradaRapida).toBeFalse();
      expect(componente.form.controls.descricao.value).toBe("Rascunho");

      // Nenhum outro modificador, repique ou evento já tratado prepara o rápido nem consome o evento.
      for (const extras of [{ metaKey: true }, { shiftKey: true }, { repeat: true }]) {
        const evento = atalhoRapido(document, extras);
        expect(evento.defaultPrevented).toBeFalse();
        expect(componente.entradaRapida).toBeFalse();
        expect(componente.form.controls.descricao.value).toBe("Rascunho");
      }
      const jaTratado = new KeyboardEvent("keydown", { code: "KeyN", altKey: true, cancelable: true });
      jaTratado.preventDefault();
      componente.aoTeclarAtalhoRapido(jaTratado);
      fixture.detectChanges();
      expect(componente.entradaRapida).toBeFalse();

      // Alvos editáveis que não são `input`: select, textarea e contenteditable também preservam a digitação.
      const seletor = elemento().querySelector("#lancamento-tipo") as HTMLSelectElement;
      const observacao = elemento().querySelector("#lancamento-observacao") as HTMLTextAreaElement;
      const editavel = document.createElement("div");
      editavel.contentEditable = "true";
      elemento().appendChild(editavel);
      for (const alvo of [seletor, observacao, editavel]) {
        const evento = atalhoRapido(alvo);
        expect(evento.defaultPrevented).toBeFalse();
        expect(componente.entradaRapida).toBeFalse();
      }
      editavel.remove();

      componente.editar(almoco);
      fixture.detectChanges();
      atalhoRapido();
      expect(componente.entradaRapida).toBeFalse();
      expect(componente.lancamentoEditando?.id).toBe(71);
      expect(componente.form.controls.descricao.value).toBe("Almoço");

      componente.cancelarEdicao();
      fixture.detectChanges();
      componente.abrirHistorico(almoco);
      fixture.detectChanges();
      atalhoRapido();
      expect(componente.entradaRapida).toBeFalse();
      expect(componente.historicoAberto).toBeTrue();
    });

    it("lembra conta/categoria da última criação simples e descarta padrão arquivado (RF-090.4/5/CA-web-3)", async () => {
      await montar({ contas: [contaCorrente, contaPoupanca], categorias: [categoriaDespesa, categoriaReceita] });
      preencher({
        tipo: "DESPESA",
        descricao: "Mercado",
        valorCentavos: 1000,
        data: "2026-11-30",
        contaId: 15,
        categoriaId: 34,
      });
      enviar();
      expect(criar).toHaveBeenCalledTimes(1);

      atalhoRapido();
      expect(componente.form.controls.contaId.value).toBe(15);
      expect(componente.form.controls.categoriaId.value).toBe(34);

      // A conta e a categoria lembradas foram arquivadas: o rápido não as reusa.
      listarContas.and.returnValue(of([{ ...contaCorrente, arquivada: true }, { ...contaPoupanca, arquivada: true }]));
      listarCategorias.and.returnValue(of([{ ...categoriaDespesa, arquivada: true }]));
      componente.carregar();
      fixture.detectChanges();
      atalhoRapido();

      expect(componente.form.controls.contaId.value).toBeNull();
      expect(componente.form.controls.categoriaId.value).toBeNull();
    });

    it("troca para Receita e volta para Despesa reaplicando a categoria lembrada de cada natureza (RF-090.5)", async () => {
      await montar({ contas: [contaCorrente], categorias: [categoriaDespesa, categoriaReceita] });

      // Semeia as duas memórias: uma criação de despesa e uma de receita.
      preencher({ tipo: "DESPESA", descricao: "Mercado", valorCentavos: 1000, contaId: 12, categoriaId: 34 });
      enviar();
      preencher({ tipo: "RECEITA", descricao: "Salário", valorCentavos: 500000, contaId: 12, categoriaId: 36 });
      enviar();
      expect(criar).toHaveBeenCalledTimes(2);
      criar.calls.reset();

      atalhoRapido();
      expect(componente.form.controls.tipo.value).toBe("DESPESA");
      expect(componente.form.controls.categoriaId.value).toBe(34);

      const seletor = elemento().querySelector("#lancamento-tipo") as HTMLSelectElement;
      seletor.value = "RECEITA";
      seletor.dispatchEvent(new Event("change"));
      fixture.detectChanges();

      // A categoria de despesa era incompatível e foi limpa; a de receita lembrada assume o campo vazio.
      expect(componente.form.controls.tipo.value).toBe("RECEITA");
      expect(componente.form.controls.categoriaId.value).toBe(36);
      expect(componente.categoriasDisponiveis.map((categoria) => categoria.id)).toEqual([36]);

      seletor.value = "DESPESA";
      seletor.dispatchEvent(new Event("change"));
      fixture.detectChanges();

      expect(componente.form.controls.categoriaId.value).toBe(34);
      expect(criar).not.toHaveBeenCalled();
    });

    it("não aplica a categoria lembrada de outra natureza (RF-090.4/5)", async () => {
      await montar({ contas: [contaCorrente], categorias: [categoriaDespesa] });
      preencher({ descricao: "Mercado", valorCentavos: 1000, contaId: 12, categoriaId: 34 });
      enviar();
      expect(criar).toHaveBeenCalledTimes(1);

      // A categoria 34 continua existindo, mas agora é de receita: o padrão de despesa não vale mais.
      listarCategorias.and.returnValue(of([{ ...categoriaDespesa, natureza: "RECEITA" }]));
      componente.carregar();
      fixture.detectChanges();

      atalhoRapido();
      expect(componente.form.controls.tipo.value).toBe("DESPESA");
      expect(componente.form.controls.categoriaId.value).toBeNull();
    });

    it("restringe o rápido a receita/despesa e devolve o formulário completo sem perder o digitado (RF-090.7/CA-web-6)", async () => {
      await montar();
      atalhoRapido();

      const seletor = elemento().querySelector("#lancamento-tipo") as HTMLSelectElement;
      expect(componente.tiposDisponiveis).toEqual(["DESPESA", "RECEITA"]);
      expect(Array.from(seletor.options).map((opcao) => opcao.textContent?.trim())).toEqual(["Despesa", "Receita"]);

      preencher({ descricao: "Rascunho" });
      botaoUsarFormularioCompleto().click();
      fixture.detectChanges();

      expect(componente.entradaRapida).toBeFalse();
      expect(componente.tiposDisponiveis.length).toBe(4);
      expect(componente.form.controls.descricao.value).toBe("Rascunho");
      expect(document.activeElement).toBe(elemento().querySelector("#lancamento-tipo") as HTMLSelectElement);
      expect(Array.from(seletor.options).map((opcao) => opcao.textContent?.trim())).toContain("Transferência");
    });

    it("valida e foca descrição → valor no rápido e salva com os padrões ao enviar (RF-090.6/CA-web-5)", async () => {
      await montar({ contas: [contaCorrente], categorias: [categoriaDespesa] });

      // Semeia a memória da tela (a categoria passa a ser padrão do próximo rápido).
      preencher({ descricao: "Semente", valorCentavos: 100, contaId: 12, categoriaId: 34 });
      enviar();
      expect(criar).toHaveBeenCalledTimes(1);
      criar.calls.reset();

      atalhoRapido();
      expect(componente.form.controls.categoriaId.value).toBe(34);

      enviar();
      expect(criar).not.toHaveBeenCalled();
      expect(document.activeElement).toBe(elemento().querySelector("#lancamento-descricao") as HTMLInputElement);
      expect(texto()).toContain("Informe a descrição.");

      preencher({ descricao: "Café" });
      enviar();
      expect(criar).not.toHaveBeenCalled();
      expect(document.activeElement).toBe(entradaDinheiro());

      preencher({ valorCentavos: 350 });
      enviar();
      expect(criar).toHaveBeenCalledTimes(1);
      expect(criar.calls.mostRecent().args[0]).toEqual(
        jasmine.objectContaining({
          tipo: "DESPESA",
          descricao: "Café",
          valorCentavos: 350,
          data: dataHojeApi(),
          pagoEm: null,
          contaId: 12,
          categoriaId: 34,
          observacao: null,
        }),
      );
      expect(texto()).toContain("Lançamento criado.");
    });

    it("reusa a Idempotency-Key na retentativa do rápido e renova quando o payload muda (RN-100/CA-web-7)", async () => {
      await montar({ contas: [contaCorrente], categorias: [categoriaDespesa] });
      atalhoRapido();
      componente.form.controls.categoriaId.setValue(34);
      preencher({ descricao: "Café", valorCentavos: 350 });

      criar.and.returnValue(throwError(() => problema(500)));
      enviar();
      const primeira = criar.calls.mostRecent().args[1] as string;
      enviar();
      expect(criar.calls.mostRecent().args[1]).toBe(primeira);

      preencher({ valorCentavos: 400 });
      enviar();
      const dados = criar.calls.mostRecent().args[0] as Record<string, unknown>;
      expect(criar.calls.mostRecent().args[1]).not.toBe(primeira);
      expect(dados["moeda"]).toBeUndefined();
      expect(dados["versao"]).toBeUndefined();
    });

    it("mantém a Idempotency-Key no 5xx e gera outra depois do 401 no rápido (RN-100/W4)", async () => {
      await montar({ contas: [contaCorrente], categorias: [categoriaDespesa] });
      atalhoRapido();
      componente.form.controls.categoriaId.setValue(34);
      preencher({ descricao: "Café", valorCentavos: 350 });

      criar.and.returnValue(throwError(() => problema(500)));
      enviar();
      const chaveDaTentativa = criar.calls.mostRecent().args[1] as string;
      enviar();
      expect(criar.calls.mostRecent().args[1]).toBe(chaveDaTentativa);

      criar.and.returnValue(throwError(() => problema(401, { code: "NAO_AUTENTICADO" })));
      enviar();
      expect(componente.form.controls.descricao.value).toBe("");
      expect(componente.form.controls.contaId.value).toBeNull();

      // A sessão caiu: a próxima digitação envia com uma chave nova, nunca com a da tentativa anterior.
      preencher({ descricao: "Café", valorCentavos: 350, contaId: 12, categoriaId: 34 });
      criar.and.returnValue(of(almoco));
      enviar();
      expect(criar).toHaveBeenCalledTimes(4);
      expect(criar.calls.mostRecent().args[1]).not.toBe(chaveDaTentativa);
    });

    it("em 401 no rápido limpa formulário, chave, memória e não grava nada no storage (W4/CA-web-8)", async () => {
      const gravar = spyOn(Storage.prototype, "setItem").and.callThrough();
      localStorage.clear();
      sessionStorage.clear();
      await montar({ contas: [contaCorrente, contaPoupanca], categorias: [categoriaDespesa] });

      // Semente: conta 15/categoria 34 entram na memória da tela.
      preencher({ descricao: "Semente", valorCentavos: 100, contaId: 15, categoriaId: 34 });
      enviar();
      expect(criar).toHaveBeenCalledTimes(1);

      atalhoRapido();
      expect(componente.form.controls.contaId.value).toBe(15);
      expect(componente.form.controls.categoriaId.value).toBe(34);
      preencher({ descricao: "Café", valorCentavos: 350 });
      criar.and.returnValue(throwError(() => problema(401, { code: "NAO_AUTENTICADO" })));
      enviar();

      expect(texto()).toContain("Sua sessão expirou. Entre novamente para continuar.");
      expect(componente.form.controls.descricao.value).toBe("");
      expect(componente.form.controls.contaId.value).toBeNull();
      expect(componente.form.controls.categoriaId.value).toBeNull();
      expect(componente.entradaRapida).toBeFalse();
      expect(gravar).not.toHaveBeenCalled();
      expect(localStorage.length).toBe(0);
      expect(sessionStorage.length).toBe(0);

      // A memória foi limpa: o próximo rápido não reusa a conta/categoria da sessão anterior.
      criar.and.returnValue(of(almoco));
      atalhoRapido();
      expect(componente.form.controls.contaId.value).toBeNull();
      expect(componente.form.controls.categoriaId.value).toBeNull();
    });

    it("depois de salvar no rápido, volta ao formulário completo com reset e foco no título (sem regressão)", async () => {
      await montar({ contas: [contaCorrente], categorias: [categoriaDespesa] });
      atalhoRapido();
      componente.form.controls.categoriaId.setValue(34);
      preencher({ descricao: "Café", valorCentavos: 350 });
      enviar();

      expect(texto()).toContain("Lançamento criado.");
      expect(componente.entradaRapida).toBeFalse();
      expect(componente.tiposDisponiveis.length).toBe(4);
      expect(componente.form.controls.descricao.value).toBe("");
      expect(componente.form.controls.contaId.value).toBeNull();
      expect(componente.form.controls.categoriaId.value).toBeNull();
      expect(document.activeElement).toBe(elemento().querySelector("#titulo-form-lancamento") as HTMLElement);
    });
  });
});
