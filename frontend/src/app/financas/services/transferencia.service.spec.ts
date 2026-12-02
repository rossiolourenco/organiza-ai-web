import { provideHttpClient } from "@angular/common/http";
import { HttpTestingController, provideHttpClientTesting } from "@angular/common/http/testing";
import { TestBed } from "@angular/core/testing";

import { API_BASE } from "../../services/api.config";
import { Transferencia, TransferenciaAtualizacao, TransferenciaCriacao } from "../models/transferencia";
import { TransferenciaService } from "./transferencia.service";

describe("TransferenciaService", () => {
  let service: TransferenciaService;
  let http: HttpTestingController;
  const url = `${API_BASE}/financas/transferencias`;
  const grupoId = "7b0d1e2a-4c3f-4a55-9b7e-2f8c1d0a6e44";

  const transferencia: Transferencia = {
    grupoId,
    contaOrigemId: 12,
    contaDestinoId: 15,
    valorCentavos: 50000,
    moeda: "BRL",
    data: "2026-12-05",
    pagoEm: "2026-12-05",
    descricao: "Transferência",
    versao: 0,
  };

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    service = TestBed.inject(TransferenciaService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
  });

  it("cria a transferência com o corpo do contrato e o Idempotency-Key do envio (RF-01/RN-100)", () => {
    const dados: TransferenciaCriacao = {
      contaOrigemId: 12,
      contaDestinoId: 15,
      valorCentavos: 50000,
      data: "2026-12-05",
      pagoEm: null,
      descricao: "Transferência",
    };

    service.criar(dados, "chave-1").subscribe((criada) => expect(criada).toEqual(transferencia));
    const requisicao = http.expectOne(url);

    expect(requisicao.request.method).toBe("POST");
    expect(requisicao.request.body).toEqual(dados);
    expect(requisicao.request.headers.get("Idempotency-Key")).toBe("chave-1");
    // `detectContentTypeHeader` é o que o backend escolhe para o header enviado: corpo objeto → JSON (evita 415).
    expect(requisicao.request.detectContentTypeHeader()).toBe("application/json");
    expect(requisicao.request.body.moeda).toBeUndefined();
    expect(requisicao.request.body.observacao).toBeUndefined();
    expect(requisicao.request.body.versao).toBeUndefined();
    requisicao.flush(transferencia, { status: 201, statusText: "Created" });
  });

  it("atualiza pela unidade (grupoId) com a versão das duas pernas e sem moeda (RF-02/RN-103)", () => {
    const dados: TransferenciaAtualizacao = {
      contaOrigemId: 12,
      contaDestinoId: 15,
      valorCentavos: 30000,
      data: "2026-12-05",
      pagoEm: null,
      descricao: "Transferência ajustada",
      versao: 3,
    };

    service.atualizar(grupoId, dados).subscribe((atualizada) => expect(atualizada).toEqual(transferencia));
    const requisicao = http.expectOne(`${url}/${grupoId}`);

    expect(requisicao.request.method).toBe("PUT");
    expect(requisicao.request.body).toEqual(dados);
    expect(requisicao.request.detectContentTypeHeader()).toBe("application/json");
    expect(requisicao.request.body.versao).toBe(3);
    expect(requisicao.request.body.moeda).toBeUndefined();
    requisicao.flush(transferencia);
  });

  it("exclui a unidade inteira pelo grupoId com DELETE (RF-02)", () => {
    service.excluir(grupoId).subscribe();
    const requisicao = http.expectOne(`${url}/${grupoId}`);

    expect(requisicao.request.method).toBe("DELETE");
    requisicao.flush(null, { status: 204, statusText: "No Content" });
  });
});
