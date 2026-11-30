import { HttpErrorResponse } from "@angular/common/http";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { provideRouter } from "@angular/router";
import { Subject, of, throwError } from "rxjs";

import { dataHojeApi } from "../../dominio/data";
import { CategoriaFinanceira } from "../../models/categoria-financeira";
import { ContaFinanceira } from "../../models/conta-financeira";
import { LancamentoFinanceiro } from "../../models/lancamento-financeiro";
import { CategoriaFinanceiraService } from "../../services/categoria-financeira.service";
import { ContaFinanceiraService } from "../../services/conta-financeira.service";
import { LancamentoFinanceiroService } from "../../services/lancamento-financeiro.service";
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
  observacao: null,
  versao: 1,
  criadoEm: "2026-10-01T10:00:00Z",
  atualizadoEm: "2026-10-01T10:00:00Z",
};

function problema(status: number, corpo: Record<string, unknown> = {}): HttpErrorResponse {
  return new HttpErrorResponse({ status, error: corpo, statusText: String(status) });
}

/** Valores parciais do formulário tipado do componente (usado para dirigir a tela sem o DOM). */
interface ValoresFormulario {
  tipo?: "RECEITA" | "DESPESA";
  descricao?: string;
  valorCentavos?: number | null;
  data?: string | null;
  pago?: boolean;
  pagoEm?: string | null;
  contaId?: number | null;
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
  let listar: jasmine.Spy;
  let listarContas: jasmine.Spy;
  let listarCategorias: jasmine.Spy;
  let criar: jasmine.Spy;
  let atualizar: jasmine.Spy;
  let excluir: jasmine.Spy;

  async function montar(dados: DadosDaTela = {}, falharCarga = false): Promise<void> {
    const lancamentos = dados.lancamentos ?? [almoco, salario];
    const contas = dados.contas ?? [contaCorrente, contaArquivada, contaArquivadaNaoUsada];
    const categorias =
      dados.categorias ??
      [categoriaDespesa, categoriaDespesaFilha, categoriaReceita, categoriaReceitaArquivada, categoriaReceitaArquivadaNaoUsada];

    const falha = problema(500);
    listar = jasmine.createSpy("listar").and.returnValue(falharCarga ? throwError(() => falha) : of(lancamentos));
    listarContas = jasmine.createSpy("listarContas").and.returnValue(falharCarga ? throwError(() => falha) : of(contas));
    listarCategorias = jasmine
      .createSpy("listarCategorias")
      .and.returnValue(falharCarga ? throwError(() => falha) : of(categorias));
    criar = jasmine.createSpy("criar").and.returnValue(of(almoco));
    atualizar = jasmine.createSpy("atualizar").and.returnValue(of(almoco));
    excluir = jasmine.createSpy("excluir").and.returnValue(of(undefined));

    await TestBed.configureTestingModule({
      imports: [LancamentosFinanceirosComponent],
      providers: [
        provideRouter([]),
        {
          provide: LancamentoFinanceiroService,
          useValue: { listar, criar, atualizar, excluir },
        },
        { provide: ContaFinanceiraService, useValue: { listar: listarContas } },
        { provide: CategoriaFinanceiraService, useValue: { listar: listarCategorias } },
      ],
    }).compileComponents();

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
    (elemento().querySelector("form") as HTMLFormElement).dispatchEvent(new Event("submit"));
    fixture.detectChanges();
  }

  function preencher(valores: ValoresFormulario): void {
    componente.form.patchValue(valores);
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

  it("lista os lançamentos na ordem do servidor com valor assinado, data, conta, categoria e status (RF-03/RN-012)", async () => {
    await montar();

    expect(listar).toHaveBeenCalledTimes(1);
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
    expect(texto()).toContain("2 lançamentos · 1 pago · 1 pendente");
    expect(texto().indexOf("Almoço")).toBeLessThan(texto().indexOf("Salário", texto().indexOf("Almoço")));
  });

  it("mostra o vazio quando o espaço não tem lançamentos", async () => {
    await montar({ lancamentos: [] });

    expect(texto()).toContain("Nenhum lançamento ainda");
    expect(texto()).toContain("0 lançamentos · 0 pagos · 0 pendentes");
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

    const formulario = elemento().querySelector("form") as HTMLFormElement;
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
    listar.and.returnValue(throwError(() => falha));
    listarContas.and.returnValue(throwError(() => falha));
    listarCategorias.and.returnValue(throwError(() => falha));

    componente.carregar();
    fixture.detectChanges();

    expect(texto()).toContain("Não foi possível carregar os lançamentos.");
    expect(texto()).toContain("Não foi possível concluir a ação");

    listar.and.returnValue(of([]));
    listarContas.and.returnValue(of([contaCorrente]));
    listarCategorias.and.returnValue(of([categoriaDespesa]));
    const tentar = Array.from(elemento().querySelectorAll("button")).find(
      (item) => (item.textContent ?? "").trim() === "Tentar novamente",
    ) as HTMLButtonElement;
    tentar.click();
    fixture.detectChanges();

    expect(texto()).toContain("Nenhum lançamento ainda");
    expect(listar).toHaveBeenCalledTimes(3);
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
    expect(listar).toHaveBeenCalledTimes(2);
    expect(listarContas).toHaveBeenCalledTimes(2);
    expect(listarCategorias).toHaveBeenCalledTimes(2);
  });

  it("devolve o foco ao título do formulário após salvar mesmo com a recarga assíncrona (WCAG 2.4.3)", async () => {
    await montar();
    const lancamentos = new Subject<LancamentoFinanceiro[]>();
    const contas = new Subject<ContaFinanceira[]>();
    const categorias = new Subject<CategoriaFinanceira[]>();
    listar.and.returnValue(lancamentos.asObservable());
    listarContas.and.returnValue(contas.asObservable());
    listarCategorias.and.returnValue(categorias.asObservable());
    preencherLancamentoNovo();

    enviar();

    // A recarga ainda está em voo: os títulos continuam montados, então o foco não cai no `body`.
    expect(componente.carregando).toBeTrue();
    expect(elemento().querySelector("#titulo-form-lancamento")).not.toBeNull();

    lancamentos.next([almoco]);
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
    const lancamentos = new Subject<LancamentoFinanceiro[]>();
    const contas = new Subject<ContaFinanceira[]>();
    const categorias = new Subject<CategoriaFinanceira[]>();
    listar.and.returnValue(lancamentos.asObservable());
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
    expect(listar).toHaveBeenCalledTimes(2);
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
    expect(listar).toHaveBeenCalledTimes(2);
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
    expect(listar).toHaveBeenCalledTimes(2);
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
      expect(listar).toHaveBeenCalledTimes(1);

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
    expect(listar).toHaveBeenCalledTimes(2);
  });

  it("mantém o foco no título da lista após excluir mesmo com a recarga assíncrona (WCAG 2.4.3)", async () => {
    await montar();
    clicar("Excluir");
    const lancamentos = new Subject<LancamentoFinanceiro[]>();
    const contas = new Subject<ContaFinanceira[]>();
    const categorias = new Subject<CategoriaFinanceira[]>();
    listar.and.returnValue(lancamentos.asObservable());
    listarContas.and.returnValue(contas.asObservable());
    listarCategorias.and.returnValue(categorias.asObservable());

    clicar("Confirmar");

    // A linha e o botão focado saíram do DOM, mas o título da lista continua montado durante a recarga.
    expect(componente.ocupado).toBeFalse();
    expect(componente.carregando).toBeTrue();
    expect(elemento().querySelector("#titulo-lista-lancamentos")).not.toBeNull();
    expect(document.activeElement).toBe(elemento().querySelector("#titulo-lista-lancamentos") as HTMLElement);

    lancamentos.next([]);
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
    expect(listar).toHaveBeenCalledTimes(2);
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
    const lancamentos = new Subject<LancamentoFinanceiro[]>();
    const contas = new Subject<ContaFinanceira[]>();
    const categorias = new Subject<CategoriaFinanceira[]>();
    listar.and.returnValue(lancamentos.asObservable());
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

    lancamentos.next([almoco]);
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
    const lancamentos = new Subject<LancamentoFinanceiro[]>();
    const contas = new Subject<ContaFinanceira[]>();
    const categorias = new Subject<CategoriaFinanceira[]>();
    listar.and.returnValue(lancamentos.asObservable());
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
});
