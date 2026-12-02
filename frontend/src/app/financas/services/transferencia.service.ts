import { HttpClient } from "@angular/common/http";
import { Injectable } from "@angular/core";
import { Observable } from "rxjs";

import { API_BASE } from "../../services/api.config";
import { Transferencia, TransferenciaAtualizacao, TransferenciaCriacao } from "../models/transferencia";

/**
 * Cliente das transferências entre contas (`/api/financas/transferencias`, F1-T04).
 *
 * A unidade pública é o `grupoId`: criar envia o par de contas/valor/data/`pagoEm`/descrição + `Idempotency-Key`
 * (RN-100); editar e excluir operam as **duas pernas** de uma vez (RN-021). O Bearer é anexado pelo
 * `authInterceptor` e o espaço vem da sessão no servidor — nenhum id de espaço/usuário vai no request. Nenhum
 * valor é calculado aqui: só transporte tipado do contrato da spec §8.
 */
@Injectable({ providedIn: "root" })
export class TransferenciaService {
  private readonly apiUrl = `${API_BASE}/financas/transferencias`;

  constructor(private http: HttpClient) {}

  /** `POST` com a chave de idempotência do envio; a API responde 201 com o par criado (sem `Location`, D118). */
  criar(dados: TransferenciaCriacao, idempotencyKey: string): Observable<Transferencia> {
    return this.http.post<Transferencia>(this.apiUrl, dados, {
      headers: { "Idempotency-Key": idempotencyKey },
    });
  }

  /** `PUT /{grupoId}` — substituição completa do par; `versao` vencida responde 409 (RN-103). */
  atualizar(grupoId: string, dados: TransferenciaAtualizacao): Observable<Transferencia> {
    return this.http.put<Transferencia>(`${this.apiUrl}/${encodeURIComponent(grupoId)}`, dados);
  }

  /** `DELETE /{grupoId}` — 204; as duas pernas saem juntas e repetir responde 404. */
  excluir(grupoId: string): Observable<void> {
    return this.http.delete<void>(`${this.apiUrl}/${encodeURIComponent(grupoId)}`);
  }
}
