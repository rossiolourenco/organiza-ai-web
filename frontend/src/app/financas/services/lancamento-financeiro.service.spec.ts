import { provideHttpClient } from "@angular/common/http";
import { HttpTestingController, provideHttpClientTesting } from "@angular/common/http/testing";
import { TestBed } from "@angular/core/testing";

import { API_BASE } from "../../services/api.config";
import { FILTROS_VAZIOS } from "../models/consulta-lancamentos";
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
    direcaoAjuste: null,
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

  it("consulta a primeira página com os filtros, limite e sem parâmetro de espaço/usuário (RF-032, CA-isolamento)", () => {
    service
      .consultar(
        {
          de: "2026-11-01",
          ate: "2026-11-30",
          contaId: 12,
          categoriaId: 34,
          status: "PENDENTE",
          tipo: "DESPESA",
          texto: "mercado",
        },
        100,
      )
      .subscribe((pagina) => expect(pagina.itens).toEqual([lancamento]));

    const requisicao = http.expectOne((pedido) => pedido.url === `${url}/consulta`);

    expect(requisicao.request.method).toBe("GET");
    expect(requisicao.request.params.get("limite")).toBe("100");
    expect(requisicao.request.params.get("de")).toBe("2026-11-01");
    expect(requisicao.request.params.get("ate")).toBe("2026-11-30");
    expect(requisicao.request.params.get("contaId")).toBe("12");
    expect(requisicao.request.params.get("categoriaId")).toBe("34");
    expect(requisicao.request.params.get("status")).toBe("PENDENTE");
    expect(requisicao.request.params.get("tipo")).toBe("DESPESA");
    expect(requisicao.request.params.get("texto")).toBe("mercado");
    expect(requisicao.request.params.has("cursor")).toBeFalse();
    expect(requisicao.request.params.has("espacoId")).toBeFalse();
    requisicao.flush({ itens: [lancamento], proximoCursor: null, temMais: false });
  });

  it("envia o cursor opaco como veio e não manda filtros vazios (RF-03/D193)", () => {
    service.consultar(FILTROS_VAZIOS, 50, "MjAyNi0xMS0yOTo3MQ").subscribe();

    const requisicao = http.expectOne((pedido) => pedido.url === `${url}/consulta`);
    expect(requisicao.request.params.get("limite")).toBe("50");
    expect(requisicao.request.params.get("cursor")).toBe("MjAyNi0xMS0yOTo3MQ");
    expect(requisicao.request.params.keys().sort()).toEqual(["cursor", "limite"]);
    requisicao.flush({ itens: [], proximoCursor: null, temMais: false });
  });

  it("lê o histórico por id com limite/cursor e sem IP/UA no contrato (RF-05/RN-112)", () => {
    service.historico(71, 20, "901").subscribe();

    const requisicao = http.expectOne((pedido) => pedido.url === `${url}/71/historico`);
    expect(requisicao.request.method).toBe("GET");
    expect(requisicao.request.params.get("limite")).toBe("20");
    expect(requisicao.request.params.get("cursor")).toBe("901");
    requisicao.flush({ itens: [], proximoCursor: null, temMais: false });
  });

  it("executa a ação em lote sem Idempotency-Key, com a versão de cada item (RF-07/RN-103/D189)", () => {
    const corpo = {
      acao: "MARCAR_PAGO" as const,
      pagoEm: "2026-11-30",
      itens: [
        { id: 71, versao: 0 },
        { id: 72, versao: 3 },
      ],
    };

    service.acoesEmLote(corpo).subscribe((resposta) => expect(resposta.afetados).toBe(2));

    const requisicao = http.expectOne(`${url}/acoes-em-lote`);
    expect(requisicao.request.method).toBe("POST");
    expect(requisicao.request.body).toEqual(corpo);
    expect(requisicao.request.headers.has("Idempotency-Key")).toBeFalse();
    expect(requisicao.request.detectContentTypeHeader()).toBe("application/json");
    requisicao.flush({ afetados: 2 });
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
