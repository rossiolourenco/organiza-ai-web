import { TestBed, fakeAsync, tick } from "@angular/core/testing";
import { provideHttpClient } from "@angular/common/http";
import { HttpTestingController, provideHttpClientTesting } from "@angular/common/http/testing";

import { API_BASE } from "./api.config";
import { Modulos, ModulosService, PREFERENCIA_MODULO_KEY } from "./modulos.service";

describe("ModulosService", () => {
  let service: ModulosService;
  let http: HttpTestingController;
  const url = `${API_BASE}/modulos`;

  beforeEach(() => {
    localStorage.removeItem(PREFERENCIA_MODULO_KEY);
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    service = TestBed.inject(ModulosService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
    localStorage.removeItem(PREFERENCIA_MODULO_KEY);
  });

  function ler(): Modulos[] {
    const valores: Modulos[] = [];
    service.carregar().subscribe((modulos) => valores.push(modulos));
    return valores;
  }

  it("lê GET /api/modulos e habilita Finanças quando o servidor anuncia true", () => {
    const valores = ler();
    const requisicao = http.expectOne(url);
    expect(requisicao.request.method).toBe("GET");

    requisicao.flush({ tarefas: true, financas: true });

    expect(valores).toEqual([{ tarefas: true, financas: true }]);
    expect(service.financasHabilitado()).toBeTrue();
    expect(service.carregado()).toBeTrue();
  });

  it("mantém Finanças desabilitado quando o servidor anuncia false", () => {
    const valores = ler();
    http.expectOne(url).flush({ tarefas: true, financas: false });

    expect(valores).toEqual([{ tarefas: true, financas: false }]);
    expect(service.financasHabilitado()).toBeFalse();
  });

  it("trata resposta sem booleano em financas como desabilitado (falha fechada)", () => {
    const valores = ler();
    http.expectOne(url).flush({ tarefas: true });

    expect(valores).toEqual([{ tarefas: true, financas: false }]);
    expect(service.financasHabilitado()).toBeFalse();
  });

  it("faz uma única chamada mesmo com seletor e guard pedindo o estado", () => {
    const primeira = ler();
    http.expectOne(url).flush({ tarefas: true, financas: true });

    const segunda = ler();
    http.expectNone(url);

    expect(segunda).toEqual(primeira);
    expect(segunda).toEqual([{ tarefas: true, financas: true }]);
  });

  it("assume Finanças desabilitado quando a chamada falha", () => {
    const valores = ler();
    http.expectOne(url).flush({}, { status: 500, statusText: "Erro interno" });

    expect(valores).toEqual([{ tarefas: true, financas: false }]);
    expect(service.financasHabilitado()).toBeFalse();
    expect(service.carregado()).toBeTrue();
  });

  it("falha fechada em 5 s quando o servidor não responde", fakeAsync(() => {
    const valores: Modulos[] = [];
    service.carregar().subscribe((modulos) => valores.push(modulos));

    http.expectOne(url); // fica pendente de propósito, sem flush
    expect(valores).toEqual([]);

    tick(5_000);

    expect(valores).toEqual([{ tarefas: true, financas: false }]);
    expect(service.financasHabilitado()).toBeFalse();
    expect(service.carregado()).toBeTrue();
  }));

  it("não deixa resposta em voo repovoar o estado depois de limpar()", fakeAsync(() => {
    service.carregar().subscribe();
    const emVoo = http.expectOne(url);

    service.limpar();
    expect(service.financasHabilitado()).toBeFalse();

    emVoo.flush({ tarefas: true, financas: true });

    expect(service.financasHabilitado()).toBeFalse();
    expect(service.carregado()).toBeFalse();

    const novaSessao = ler();
    http.expectOne(url).flush({ tarefas: true, financas: false });

    expect(novaSessao).toEqual([{ tarefas: true, financas: false }]);
    expect(service.carregado()).toBeTrue();
  }));

  it("relê GET /api/modulos depois de limpar o estado da sessão", () => {
    service.definirUltimoModulo("financas");
    const primeira = ler();
    http.expectOne(url).flush({ tarefas: true, financas: true });
    expect(service.financasHabilitado()).toBeTrue();
    expect(service.carregado()).toBeTrue();

    service.limpar();

    expect(service.financasHabilitado()).toBeFalse();
    expect(service.carregado()).toBeFalse();
    expect(service.ultimoModulo()).toBe("financas");

    const segunda = ler();
    http.expectOne(url).flush({ tarefas: true, financas: false });

    expect(segunda).toEqual([{ tarefas: true, financas: false }]);
    expect(segunda).not.toEqual(primeira);
    expect(service.financasHabilitado()).toBeFalse();
  });

  it("lembra o último módulo por aparelho com padrão Tarefas", () => {
    expect(service.ultimoModulo()).toBe("tarefas");

    service.definirUltimoModulo("financas");

    expect(localStorage.getItem(PREFERENCIA_MODULO_KEY)).toBe("financas");
    expect(service.ultimoModulo()).toBe("financas");

    service.definirUltimoModulo("tarefas");

    expect(service.ultimoModulo()).toBe("tarefas");
  });

  it("cai em Tarefas quando a preferência gravada é inválida", () => {
    localStorage.setItem(PREFERENCIA_MODULO_KEY, "investimentos");

    expect(service.ultimoModulo()).toBe("tarefas");
  });
});
