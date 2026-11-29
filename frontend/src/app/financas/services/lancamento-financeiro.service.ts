import { HttpClient } from "@angular/common/http";
import { Injectable } from "@angular/core";
import { Observable } from "rxjs";

import { API_BASE } from "../../services/api.config";
import {
  LancamentoFinanceiro,
  LancamentoFinanceiroAtualizacao,
  LancamentoFinanceiroCriacao,
} from "../models/lancamento-financeiro";

/**
 * Cliente dos lançamentos financeiros (`/api/financas/lancamentos`, F1-T03).
 *
 * O Bearer é anexado pelo `authInterceptor`; o espaço/dono nunca vai no request (vem da sessão no servidor). O
 * `Idempotency-Key` é obrigatório na criação (RN-100) e o `PUT` carrega a `versao` lida (RN-103). Nenhum valor é
 * calculado ou convertido aqui: só transporte tipado do contrato da spec §8.
 */
@Injectable({ providedIn: "root" })
export class LancamentoFinanceiroService {
  private readonly apiUrl = `${API_BASE}/financas/lancamentos`;

  constructor(private http: HttpClient) {}

  /** `GET /api/financas/lancamentos` — do espaço da sessão, em `data desc`/`id desc` (RF-03). */
  listar(): Observable<LancamentoFinanceiro[]> {
    return this.http.get<LancamentoFinanceiro[]>(this.apiUrl);
  }

  /** `POST` com a chave de idempotência do envio; a API responde 201 + `Location` + o lançamento criado (RF-04). */
  criar(dados: LancamentoFinanceiroCriacao, idempotencyKey: string): Observable<LancamentoFinanceiro> {
    return this.http.post<LancamentoFinanceiro>(this.apiUrl, dados, {
      headers: { "Idempotency-Key": idempotencyKey },
    });
  }

  /** `PUT /{id}` — substituição completa; `versao` vencida responde 409 `CONFLITO_CONCORRENCIA` (RF-05). */
  atualizar(id: number, dados: LancamentoFinanceiroAtualizacao): Observable<LancamentoFinanceiro> {
    return this.http.put<LancamentoFinanceiro>(`${this.apiUrl}/${id}`, dados);
  }

  /** `DELETE /{id}` — 204; inexistente/outro espaço responde 404 e edição concorrente, 409 (RF-06). */
  excluir(id: number): Observable<void> {
    return this.http.delete<void>(`${this.apiUrl}/${id}`);
  }
}
