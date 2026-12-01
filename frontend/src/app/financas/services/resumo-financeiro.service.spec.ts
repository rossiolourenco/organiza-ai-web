import { provideHttpClient } from "@angular/common/http";
import { HttpTestingController, provideHttpClientTesting } from "@angular/common/http/testing";
import { TestBed } from "@angular/core/testing";

import { API_BASE } from "../../services/api.config";
import { ResumoFinanceiro } from "../models/resumo-financeiro";
import { ResumoFinanceiroService } from "./resumo-financeiro.service";

describe("ResumoFinanceiroService", () => {
  let service: ResumoFinanceiroService;
  let http: HttpTestingController;
  const url = `${API_BASE}/financas/resumo`;

  const resumo: ResumoFinanceiro = {
    hoje: "2026-11-29",
    mesInicio: "2026-11-01",
    mesFim: "2026-11-30",
    moeda: "BRL",
    saldoTotalCentavos: 120000,
    saldoArquivadasCentavos: 21000,
    saldoPrevistoFimMesCentavos: 115000,
    receitasMesCentavos: 30000,
    despesasMesCentavos: 15000,
    resultadoMesCentavos: 15000,
    despesasPorCategoria: [
      { categoriaId: 7, nome: "Moradia", cor: "#AABBCC", centavos: 10000 },
      { categoriaId: 9, nome: "Alimentação", cor: null, centavos: 5000 },
    ],
    proximasContas: [
      {
        id: 91,
        tipo: "DESPESA",
        descricao: "Aluguel",
        valorCentavos: 5000,
        moeda: "BRL",
        data: "2026-11-30",
        contaId: 12,
        contaNome: "Corrente",
        categoriaId: 8,
        categoriaNome: "Aluguel",
      },
    ],
  };

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    service = TestBed.inject(ResumoFinanceiroService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
  });

  it("consulta o resumo com GET, sem parâmetros e sem Idempotency-Key (F1-T08 §8)", () => {
    let recebido: ResumoFinanceiro | undefined;
    service.consultar().subscribe((resposta) => (recebido = resposta));

    const requisicao = http.expectOne((item) => item.url === url);
    expect(requisicao.request.method).toBe("GET");
    expect(requisicao.request.params.keys().length).toBe(0);
    expect(requisicao.request.headers.has("Idempotency-Key")).toBeFalse();
    expect(requisicao.request.body).toBeNull();
    requisicao.flush(resumo);

    expect(recebido).toEqual(resumo);
  });

  it("propaga o erro do servidor sem transformar o status (4xx/5xx)", () => {
    let status = 0;
    service.consultar().subscribe({ error: (erro) => (status = erro.status) });

    http
      .expectOne((item) => item.url === url)
      .flush({ code: "NAO_ENCONTRADO", message: "Recurso não encontrado." }, { status: 404, statusText: "Not Found" });

    expect(status).toBe(404);
  });
});
