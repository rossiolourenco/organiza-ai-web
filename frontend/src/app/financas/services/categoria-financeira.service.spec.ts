import { provideHttpClient } from "@angular/common/http";
import { HttpTestingController, provideHttpClientTesting } from "@angular/common/http/testing";
import { TestBed } from "@angular/core/testing";

import { API_BASE } from "../../services/api.config";
import {
  CategoriaFinanceira,
  CategoriaFinanceiraAtualizacao,
  CategoriaFinanceiraCriacao,
} from "../models/categoria-financeira";
import { CategoriaFinanceiraService } from "./categoria-financeira.service";

describe("CategoriaFinanceiraService", () => {
  let service: CategoriaFinanceiraService;
  let http: HttpTestingController;
  const url = `${API_BASE}/financas/categorias`;

  const categoria: CategoriaFinanceira = {
    id: 34,
    nome: "Mercado",
    natureza: "DESPESA",
    categoriaPaiId: 12,
    cor: "#DC2626",
    icone: "utensils",
    arquivada: false,
    arquivadoEm: null,
    versao: 0,
    criadoEm: "2026-11-29T15:04:05Z",
    atualizadoEm: "2026-11-29T15:04:05Z",
  };

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    service = TestBed.inject(CategoriaFinanceiraService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
  });

  it("lista só as ativas por padrão e as arquivadas quando pedido (RF-03/RF-08)", () => {
    service.listar().subscribe((categorias) => expect(categorias).toEqual([categoria]));
    const padrao = http.expectOne((requisicao) => requisicao.url === url);
    expect(padrao.request.method).toBe("GET");
    expect(padrao.request.params.get("incluirArquivadas")).toBe("false");
    padrao.flush([categoria]);

    let todas: CategoriaFinanceira[] = [];
    service.listar(true).subscribe((categorias) => (todas = categorias));
    const comArquivadas = http.expectOne((requisicao) => requisicao.url === url);
    expect(comArquivadas.request.params.get("incluirArquivadas")).toBe("true");
    comArquivadas.flush([categoria]);

    expect(todas).toEqual([categoria]);
  });

  it("cria com o corpo do contrato e o Idempotency-Key do envio (RF-05, RN-100)", () => {
    const dados: CategoriaFinanceiraCriacao = {
      nome: "Mercado",
      natureza: "DESPESA",
      categoriaPaiId: 12,
      cor: "#DC2626",
      icone: "utensils",
    };

    service.criar(dados, "chave-1").subscribe((criada) => expect(criada).toEqual(categoria));
    const requisicao = http.expectOne(url);

    expect(requisicao.request.method).toBe("POST");
    expect(requisicao.request.body).toEqual(dados);
    expect(requisicao.request.headers.get("Idempotency-Key")).toBe("chave-1");
    expect(requisicao.request.body.espacoId).toBeUndefined();
    requisicao.flush(categoria);
  });

  it("atualiza por id com a versão lida, sem natureza nem categoriaPaiId (RN-103, D63)", () => {
    const dados: CategoriaFinanceiraAtualizacao = {
      nome: "Supermercado",
      cor: null,
      icone: "utensils",
      versao: 3,
    };

    service.atualizar(34, dados).subscribe((atualizada) => expect(atualizada).toEqual(categoria));
    const requisicao = http.expectOne(`${url}/34`);

    expect(requisicao.request.method).toBe("PUT");
    expect(requisicao.request.body).toEqual(dados);
    expect(requisicao.request.body.versao).toBe(3);
    expect(requisicao.request.body.natureza).toBeUndefined();
    expect(requisicao.request.body.categoriaPaiId).toBeUndefined();
    requisicao.flush(categoria);
  });

  it("arquiva e desarquiva pela ação explícita, sem corpo (RF-08)", () => {
    service.arquivar(34).subscribe();
    const arquivar = http.expectOne(`${url}/34/arquivar`);
    expect(arquivar.request.method).toBe("POST");
    expect(arquivar.request.body).toBeNull();
    arquivar.flush({ ...categoria, arquivada: true, arquivadoEm: "2026-11-29T16:00:00Z" });

    service.desarquivar(34).subscribe();
    const desarquivar = http.expectOne(`${url}/34/desarquivar`);
    expect(desarquivar.request.method).toBe("POST");
    desarquivar.flush(categoria);
  });

  it("exclui por id com DELETE (RF-07)", () => {
    service.excluir(34).subscribe();
    const requisicao = http.expectOne(`${url}/34`);

    expect(requisicao.request.method).toBe("DELETE");
    requisicao.flush(null, { status: 204, statusText: "No Content" });
  });
});
