import { HttpClient } from "@angular/common/http";
import { Injectable } from "@angular/core";
import { Observable } from "rxjs";

import { API_BASE } from "../../services/api.config";
import {
  ContaFinanceira,
  ContaFinanceiraAtualizacao,
  ContaFinanceiraCriacao,
} from "../models/conta-financeira";

/**
 * Cliente das contas financeiras (`/api/financas/contas`, F1-T01).
 *
 * O Bearer é anexado pelo `authInterceptor`; o espaço/dono nunca vai no request (vem da sessão no servidor). O
 * `Idempotency-Key` é obrigatório na criação (RN-100) e o `PUT` é substituição completa com a `versao` lida
 * (RN-103). Nenhum valor é calculado aqui: só transporte tipado do contrato da spec §8.
 */
@Injectable({ providedIn: "root" })
export class ContaFinanceiraService {
  private readonly apiUrl = `${API_BASE}/financas/contas`;

  constructor(private http: HttpClient) {}

  /** `GET /api/financas/contas` — ativas por padrão; `incluirArquivadas` inclui as arquivadas (RF-03). */
  listar(incluirArquivadas = false): Observable<ContaFinanceira[]> {
    return this.http.get<ContaFinanceira[]>(this.apiUrl, {
      params: { incluirArquivadas: incluirArquivadas ? "true" : "false" },
    });
  }

  /** `POST` com a chave de idempotência do envio; a API responde 201 + `Location` + a conta criada. */
  criar(dados: ContaFinanceiraCriacao, idempotencyKey: string): Observable<ContaFinanceira> {
    return this.http.post<ContaFinanceira>(this.apiUrl, dados, {
      headers: { "Idempotency-Key": idempotencyKey },
    });
  }

  /** `PUT /{id}` — substituição completa; `versao` vencida responde 409 `CONFLITO_CONCORRENCIA`. */
  atualizar(id: number, dados: ContaFinanceiraAtualizacao): Observable<ContaFinanceira> {
    return this.http.put<ContaFinanceira>(`${this.apiUrl}/${id}`, dados);
  }

  /** `POST /{id}/arquivar` — some da lista padrão e não pode ser editada até desarquivar (RF-08). */
  arquivar(id: number): Observable<ContaFinanceira> {
    return this.http.post<ContaFinanceira>(`${this.apiUrl}/${id}/arquivar`, null);
  }

  /** `POST /{id}/desarquivar` — conta arquivada volta a ser editável. */
  desarquivar(id: number): Observable<ContaFinanceira> {
    return this.http.post<ContaFinanceira>(`${this.apiUrl}/${id}/desarquivar`, null);
  }

  /** `DELETE /{id}` — 204; conta inexistente ou de outro espaço responde 404. */
  excluir(id: number): Observable<void> {
    return this.http.delete<void>(`${this.apiUrl}/${id}`);
  }
}
