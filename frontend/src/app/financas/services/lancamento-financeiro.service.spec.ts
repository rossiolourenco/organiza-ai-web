import { provideHttpClient } from "@angular/common/http";
import { HttpTestingController, provideHttpClientTesting } from "@angular/common/http/testing";
import { TestBed } from "@angular/core/testing";

import { API_BASE } from "../../services/api.config";
import {
  LancamentoFinanceiro,
  LancamentoFinanceiroAtualizacao,
  LancamentoFinanceiroCriacao,
} from "../models/lancamento-financeiro";
import { LancamentoFinanceiroService } from "./lancamento-financeiro.service";

describe("LancamentoFinanceiroService", () => {
  let service: LancamentoFinanceiroService;
  let http: HttpTestingController;
  const url = `${API_BASE}/financas/lancamentos`;

  const lancamento: LancamentoFinanceiro = {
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
    observacao: "Restaurante",
    versao: 0,
    criadoEm: "2026-11-29T15:04:05Z",
    atualizadoEm: "2026-11-29T15:04:05Z",
  };

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    service = TestBed.inject(LancamentoFinanceiroService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
  });

  it("lista os lançamentos do espaço sem parâmetro de espaço/usuário (RF-03, CA-isolamento)", () => {
    service.listar().subscribe((lancamentos) => expect(lancamentos).toEqual([lancamento]));
    const requisicao = http.expectOne((pedido) => pedido.url === url);

    expect(requisicao.request.method).toBe("GET");
    expect(requisicao.request.params.keys()).toEqual([]);
    requisicao.flush([lancamento]);
  });

  it("cria com o corpo do contrato e o Idempotency-Key do envio (RF-04, RN-100)", () => {
    const dados: LancamentoFinanceiroCriacao = {
      tipo: "DESPESA",
      descricao: "Almoço",
      valorCentavos: 4290,
      data: "2026-11-29",
      pagoEm: null,
      contaId: 12,
      categoriaId: 34,
      observacao: null,
    };

    service.criar(dados, "chave-1").subscribe((criado) => expect(criado).toEqual(lancamento));
    const requisicao = http.expectOne(url);

    expect(requisicao.request.method).toBe("POST");
    expect(requisicao.request.body).toEqual(dados);
    expect(requisicao.request.headers.get("Idempotency-Key")).toBe("chave-1");
    // `detectContentTypeHeader` é o que o backend escolhe para o header enviado: corpo objeto → JSON (evita 415).
    expect(requisicao.request.detectContentTypeHeader()).toBe("application/json");
    expect(requisicao.request.body.moeda).toBeUndefined();
    requisicao.flush(lancamento);
  });

  it("atualiza por id com a versão lida e sem moeda (RF-05, RN-103)", () => {
    const dados: LancamentoFinanceiroAtualizacao = {
      tipo: "DESPESA",
      descricao: "Almoço de equipe",
      valorCentavos: 5990,
      data: "2026-11-29",
      pagoEm: null,
      contaId: 12,
      categoriaId: 34,
      observacao: null,
      versao: 3,
    };

    service.atualizar(71, dados).subscribe((atualizado) => expect(atualizado).toEqual(lancamento));
    const requisicao = http.expectOne(`${url}/71`);

    expect(requisicao.request.method).toBe("PUT");
    expect(requisicao.request.body).toEqual(dados);
    expect(requisicao.request.detectContentTypeHeader()).toBe("application/json");
    expect(requisicao.request.body.versao).toBe(3);
    expect(requisicao.request.body.moeda).toBeUndefined();
    requisicao.flush(lancamento);
  });

  it("exclui por id com DELETE (RF-06)", () => {
    service.excluir(71).subscribe();
    const requisicao = http.expectOne(`${url}/71`);

    expect(requisicao.request.method).toBe("DELETE");
    requisicao.flush(null, { status: 204, statusText: "No Content" });
  });
});
