import { HttpClient } from "@angular/common/http";
import { Injectable } from "@angular/core";
import { Observable } from "rxjs";

import { API_BASE } from "../../services/api.config";
import {
  CategoriaFinanceira,
  CategoriaFinanceiraAtualizacao,
  CategoriaFinanceiraCriacao,
} from "../models/categoria-financeira";

/**
 * Cliente das categorias financeiras (`/api/financas/categorias`, F1-T02).
 *
 * O Bearer é anexado pelo `authInterceptor`; o espaço/dono nunca vai no request (vem da sessão no servidor). O
 * `Idempotency-Key` é obrigatório na criação (RN-100) e o `PUT` carrega a `versao` lida (RN-103). Nenhuma regra de
 * hierarquia/unicidade é reimplementada aqui: a autoridade é o servidor, e este serviço só transporta o contrato
 * da spec §8.
 */
@Injectable({ providedIn: "root" })
export class CategoriaFinanceiraService {
  private readonly apiUrl = `${API_BASE}/financas/categorias`;

  constructor(private http: HttpClient) {}

  /**
   * `GET /api/financas/categorias` — ativas por padrão; `incluirArquivadas` inclui as arquivadas (RF-03/RF-08).
   *
   * A resposta é plana e ordenada (natureza → raiz → nome); o agrupamento em dois níveis é feito na tela.
   */
  listar(incluirArquivadas = false): Observable<CategoriaFinanceira[]> {
    return this.http.get<CategoriaFinanceira[]>(this.apiUrl, {
      params: { incluirArquivadas: incluirArquivadas ? "true" : "false" },
    });
  }

  /** `POST` com a chave de idempotência do envio; a API responde 201 + `Location` + a categoria criada (RF-05). */
  criar(dados: CategoriaFinanceiraCriacao, idempotencyKey: string): Observable<CategoriaFinanceira> {
    return this.http.post<CategoriaFinanceira>(this.apiUrl, dados, {
      headers: { "Idempotency-Key": idempotencyKey },
    });
  }

  /** `PUT /{id}` — nome/cor/ícone + `versao`; versão vencida responde 409 `CONFLITO_CONCORRENCIA` (RF-06). */
  atualizar(id: number, dados: CategoriaFinanceiraAtualizacao): Observable<CategoriaFinanceira> {
    return this.http.put<CategoriaFinanceira>(`${this.apiUrl}/${id}`, dados);
  }

  /** `POST /{id}/arquivar` — some da lista padrão, não pode ser editada e não aceita filha ativa (RF-08, RC-05). */
  arquivar(id: number): Observable<CategoriaFinanceira> {
    return this.http.post<CategoriaFinanceira>(`${this.apiUrl}/${id}/arquivar`, null);
  }

  /** `POST /{id}/desarquivar` — com a raiz arquivada a API responde 409 `CATEGORIA_ARQUIVADA` (RC-05). */
  desarquivar(id: number): Observable<CategoriaFinanceira> {
    return this.http.post<CategoriaFinanceira>(`${this.apiUrl}/${id}/desarquivar`, null);
  }

  /** `DELETE /{id}` — 204; com subcategoria (ativa ou arquivada) responde 409 `CATEGORIA_COM_SUBCATEGORIAS`. */
  excluir(id: number): Observable<void> {
    return this.http.delete<void>(`${this.apiUrl}/${id}`);
  }
}
