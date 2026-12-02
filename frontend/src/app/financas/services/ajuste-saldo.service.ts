import { HttpClient } from "@angular/common/http";
import { Injectable } from "@angular/core";
import { Observable } from "rxjs";

import { API_BASE } from "../../services/api.config";
import { AjusteSaldoAtualizacao, AjusteSaldoCriacao } from "../models/ajuste-saldo";
import { LancamentoFinanceiro } from "../models/lancamento-financeiro";

/**
 * Cliente do ajuste de saldo (`/api/financas/ajustes`, F1-T07).
 *
 * O ajuste é um lançamento `AJUSTE` e responde no mesmo `LancamentoFinanceiroResponse` da lista (com
 * `direcaoAjuste`). A criação é idempotente (`Idempotency-Key`, RN-100); a edição/exclusão usam a rota própria,
 * porque `/lancamentos/{id}` recusa ajuste com 422 `AJUSTE_EM_ROTA_PROPRIA` (D221). O Bearer vem do
 * `authInterceptor` e o espaço é da sessão no servidor — nenhum valor é calculado aqui.
 */
@Injectable({ providedIn: "root" })
export class AjusteSaldoService {
  private readonly apiUrl = `${API_BASE}/financas/ajustes`;

  constructor(private http: HttpClient) {}

  /** `POST` com a chave de idempotência do envio; a API responde 201 + `Location` + o ajuste criado (RF-014). */
  criar(dados: AjusteSaldoCriacao, idempotencyKey: string): Observable<LancamentoFinanceiro> {
    return this.http.post<LancamentoFinanceiro>(this.apiUrl, dados, {
      headers: { "Idempotency-Key": idempotencyKey },
    });
  }

  /** `PUT /{id}` — substituição completa; `versao` vencida responde 409 `CONFLITO_CONCORRENCIA` (RN-103). */
  atualizar(id: number, dados: AjusteSaldoAtualizacao): Observable<LancamentoFinanceiro> {
    return this.http.put<LancamentoFinanceiro>(`${this.apiUrl}/${id}`, dados);
  }

  /** `DELETE /{id}` — 204; inexistente/outro espaço responde 404 e edição concorrente, 409 (RF-014.3). */
  excluir(id: number): Observable<void> {
    return this.http.delete<void>(`${this.apiUrl}/${id}`);
  }
}
