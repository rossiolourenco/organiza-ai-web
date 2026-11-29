import { provideHttpClient } from "@angular/common/http";
import { HttpTestingController, provideHttpClientTesting } from "@angular/common/http/testing";
import { TestBed } from "@angular/core/testing";

import { API_BASE } from "../../services/api.config";
import { ContaFinanceira, ContaFinanceiraAtualizacao, ContaFinanceiraCriacao } from "../models/conta-financeira";
import { ContaFinanceiraService } from "./conta-financeira.service";

describe("ContaFinanceiraService", () => {
  let service: ContaFinanceiraService;
  let http: HttpTestingController;
  const url = `${API_BASE}/financas/contas`;

  const conta: ContaFinanceira = {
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

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    service = TestBed.inject(ContaFinanceiraService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
  });

  it("lista só as ativas por padrão e as arquivadas quando pedido (RF-03)", () => {
    service.listar().subscribe((contas) => expect(contas).toEqual([conta]));
    const padrao = http.expectOne((requisicao) => requisicao.url === url);
    expect(padrao.request.method).toBe("GET");
    expect(padrao.request.params.get("incluirArquivadas")).toBe("false");
    padrao.flush([conta]);

    let todas: ContaFinanceira[] = [];
    service.listar(true).subscribe((contas) => (todas = contas));
    const comArquivadas = http.expectOne((requisicao) => requisicao.url === url);
    expect(comArquivadas.request.params.get("incluirArquivadas")).toBe("true");
    comArquivadas.flush([conta]);

    expect(todas).toEqual([conta]);
  });

  it("cria com o corpo do contrato e o Idempotency-Key do envio (RF-05, RN-100)", () => {
    const dados: ContaFinanceiraCriacao = {
      nome: "Conta corrente",
      tipo: "CORRENTE",
      saldoInicialCentavos: 123456,
      dataSaldoInicial: "2026-11-01",
      cor: "#2F6FED",
      icone: "bank",
    };

    service.criar(dados, "chave-1").subscribe((criada) => expect(criada).toEqual(conta));
    const requisicao = http.expectOne(url);

    expect(requisicao.request.method).toBe("POST");
    expect(requisicao.request.body).toEqual(dados);
    expect(requisicao.request.headers.get("Idempotency-Key")).toBe("chave-1");
    expect(requisicao.request.body.moeda).toBeUndefined();
    requisicao.flush(conta);
  });

  it("atualiza por id com a versão lida (RN-103)", () => {
    const dados: ContaFinanceiraAtualizacao = {
      nome: "Conta corrente principal",
      tipo: "CORRENTE",
      saldoInicialCentavos: -5000,
      dataSaldoInicial: "2026-11-01",
      cor: null,
      icone: null,
      versao: 3,
    };

    service.atualizar(42, dados).subscribe((atualizada) => expect(atualizada).toEqual(conta));
    const requisicao = http.expectOne(`${url}/42`);

    expect(requisicao.request.method).toBe("PUT");
    expect(requisicao.request.body).toEqual(dados);
    expect(requisicao.request.body.versao).toBe(3);
    requisicao.flush(conta);
  });

  it("arquiva e desarquiva pela ação explícita, sem corpo (RF-08)", () => {
    service.arquivar(42).subscribe();
    const arquivar = http.expectOne(`${url}/42/arquivar`);
    expect(arquivar.request.method).toBe("POST");
    expect(arquivar.request.body).toBeNull();
    arquivar.flush(conta);

    service.desarquivar(42).subscribe();
    const desarquivar = http.expectOne(`${url}/42/desarquivar`);
    expect(desarquivar.request.method).toBe("POST");
    desarquivar.flush({ ...conta, arquivada: false });
  });

  it("exclui por id com DELETE (RF-07)", () => {
    service.excluir(42).subscribe();
    const requisicao = http.expectOne(`${url}/42`);

    expect(requisicao.request.method).toBe("DELETE");
    requisicao.flush(null, { status: 204, statusText: "No Content" });
  });
});
