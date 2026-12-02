import { provideHttpClient } from "@angular/common/http";
import { HttpTestingController, provideHttpClientTesting } from "@angular/common/http/testing";
import { TestBed } from "@angular/core/testing";

import { API_BASE } from "../../services/api.config";
import { AjusteSaldoAtualizacao, AjusteSaldoCriacao } from "../models/ajuste-saldo";
import { LancamentoFinanceiro } from "../models/lancamento-financeiro";
import { AjusteSaldoService } from "./ajuste-saldo.service";

describe("AjusteSaldoService", () => {
  let service: AjusteSaldoService;
  let http: HttpTestingController;
  const url = `${API_BASE}/financas/ajustes`;

  const ajuste: LancamentoFinanceiro = {
    id: 43,
    tipo: "AJUSTE",
    direcaoAjuste: "POSITIVO",
    descricao: "Correção do saldo inicial",
    valorCentavos: 5000,
    moeda: "BRL",
    data: "2026-12-05",
    pagoEm: "2026-12-05",
    contaId: 12,
    categoriaId: null,
    grupoTransferenciaId: null,
    direcaoTransferencia: null,
    observacao: null,
    versao: 0,
    criadoEm: "2026-12-05T10:00:00Z",
    atualizadoEm: "2026-12-05T10:00:00Z",
  };

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    service = TestBed.inject(AjusteSaldoService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
  });

  it("cria o ajuste com a direção, o corpo do contrato e o Idempotency-Key do envio (RF-014/RN-100)", () => {
    const dados: AjusteSaldoCriacao = {
      direcao: "POSITIVO",
      descricao: "Correção do saldo inicial",
      valorCentavos: 5000,
      data: "2026-12-05",
      pagoEm: "2026-12-05",
      contaId: 12,
      observacao: null,
    };

    service.criar(dados, "chave-1").subscribe((criado) => expect(criado).toEqual(ajuste));
    const requisicao = http.expectOne(url);

    expect(requisicao.request.method).toBe("POST");
    expect(requisicao.request.body).toEqual(dados);
    expect(requisicao.request.headers.get("Idempotency-Key")).toBe("chave-1");
    expect(requisicao.request.detectContentTypeHeader()).toBe("application/json");
    // Sem moeda (vem da conta) e sem categoria (o ajuste não tem, RF-014.2); `direcao` é o campo do request.
    expect(requisicao.request.body.moeda).toBeUndefined();
    expect(requisicao.request.body.categoriaId).toBeUndefined();
    expect(requisicao.request.body.direcao).toBe("POSITIVO");
    requisicao.flush(ajuste, { status: 201, statusText: "Created" });
  });

  it("atualiza pela rota própria com a versão lida e sem moeda (RF-014.3/RN-103)", () => {
    const dados: AjusteSaldoAtualizacao = {
      direcao: "NEGATIVO",
      descricao: "Saque esquecido",
      valorCentavos: 5000,
      data: "2026-12-05",
      pagoEm: null,
      contaId: 12,
      observacao: "Correção",
      versao: 3,
    };

    service.atualizar(43, dados).subscribe((atualizado) => expect(atualizado).toEqual(ajuste));
    const requisicao = http.expectOne(`${url}/43`);

    expect(requisicao.request.method).toBe("PUT");
    expect(requisicao.request.body).toEqual(dados);
    expect(requisicao.request.detectContentTypeHeader()).toBe("application/json");
    expect(requisicao.request.body.versao).toBe(3);
    expect(requisicao.request.body.moeda).toBeUndefined();
    requisicao.flush(ajuste);
  });

  it("exclui o ajuste pela rota própria com DELETE e sem corpo (RF-014.3)", () => {
    service.excluir(43).subscribe();
    const requisicao = http.expectOne(`${url}/43`);

    expect(requisicao.request.method).toBe("DELETE");
    expect(requisicao.request.body).toBeNull();
    requisicao.flush(null, { status: 204, statusText: "No Content" });
  });
});
