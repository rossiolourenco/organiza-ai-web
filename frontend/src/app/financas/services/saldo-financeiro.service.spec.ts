import { provideHttpClient } from "@angular/common/http";
import { HttpTestingController, provideHttpClientTesting } from "@angular/common/http/testing";
import { TestBed } from "@angular/core/testing";

import { API_BASE } from "../../services/api.config";
import { SaldosDoEspaco } from "../models/saldo-financeiro";
import { SaldoFinanceiroService } from "./saldo-financeiro.service";

describe("SaldoFinanceiroService", () => {
  let service: SaldoFinanceiroService;
  let http: HttpTestingController;
  const url = `${API_BASE}/financas/saldos`;

  const saldos: SaldosDoEspaco = {
    hoje: "2026-11-29",
    data: "2026-11-29",
    moeda: "BRL",
    contas: [
      {
        contaId: 42,
        nome: "Conta corrente",
        tipo: "CORRENTE",
        moeda: "BRL",
        arquivada: false,
        saldoInicialCentavos: 100000,
        dataSaldoInicial: "2026-01-01",
        saldoRealizadoCentavos: 124900,
        saldoPrevistoCentavos: 104900,
      },
    ],
    totalRealizadoCentavos: 124900,
    totalPrevistoCentavos: 104900,
  };

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    service = TestBed.inject(SaldoFinanceiroService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
  });

  it("consulta sem data (hoje do servidor) e sem arquivadas por padrão (RN-080/RN-015)", () => {
    service.consultar().subscribe((resposta) => expect(resposta).toEqual(saldos));

    const requisicao = http.expectOne((item) => item.url === url);
    expect(requisicao.request.method).toBe("GET");
    expect(requisicao.request.params.get("data")).toBeNull();
    expect(requisicao.request.params.get("incluirArquivadas")).toBe("false");
    expect(requisicao.request.headers.has("Idempotency-Key")).toBeFalse();
    requisicao.flush(saldos);
  });

  it("envia a data escolhida e incluirArquivadas=true quando pedido (RF-012.1/RN-015)", () => {
    service.consultar("2026-12-31", true).subscribe((resposta) => expect(resposta).toEqual(saldos));

    const requisicao = http.expectOne((item) => item.url === url);
    expect(requisicao.request.method).toBe("GET");
    expect(requisicao.request.params.get("data")).toBe("2026-12-31");
    expect(requisicao.request.params.get("incluirArquivadas")).toBe("true");
    requisicao.flush(saldos);
  });

  it("omite data vazia para o servidor decidir o hoje do fuso do espaço (RN-080)", () => {
    service.consultar("", false).subscribe();

    const requisicao = http.expectOne((item) => item.url === url);
    expect(requisicao.request.params.has("data")).toBeFalse();
    requisicao.flush(saldos);
  });
});
