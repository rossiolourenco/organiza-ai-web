import { HttpErrorResponse } from "@angular/common/http";
import { ComponentFixture, TestBed } from "@angular/core/testing";
import { provideRouter } from "@angular/router";
import { Subject, of, throwError } from "rxjs";

import { dataHojeApi } from "../../dominio/data";
import { ContaFinanceira } from "../../models/conta-financeira";
import { ContaFinanceiraService } from "../../services/conta-financeira.service";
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

  async function montar(contas: ContaFinanceira[] = [contaCorrente, contaArquivada]): Promise<void> {
    listar = jasmine.createSpy("listar").and.returnValue(of(contas));
    criar = jasmine.createSpy("criar").and.returnValue(of(contaCorrente));
    atualizar = jasmine.createSpy("atualizar").and.returnValue(of(contaCorrente));
    arquivar = jasmine.createSpy("arquivar").and.returnValue(of(contaArquivada));
    desarquivar = jasmine.createSpy("desarquivar").and.returnValue(of(contaCorrente));
    excluir = jasmine.createSpy("excluir").and.returnValue(of(undefined));

    await TestBed.configureTestingModule({
      imports: [ContasComponent],
      providers: [
        provideRouter([]),
        {
          provide: ContaFinanceiraService,
          useValue: { listar, criar, atualizar, arquivar, desarquivar, excluir },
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

  function entradaData(): HTMLInputElement {
    return elemento().querySelector("app-campo-data input") as HTMLInputElement;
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

    const botaoEnvio = elemento().querySelector('form button[type="submit"]') as HTMLButtonElement;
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
    expect((elemento().querySelector('form button[type="submit"]') as HTMLButtonElement).disabled).toBeTrue();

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
    expect((elemento().querySelector('form button[type="submit"]') as HTMLButtonElement).disabled).toBeTrue();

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
    expect((elemento().querySelector('form button[type="submit"]') as HTMLButtonElement).disabled).toBeFalse();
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
