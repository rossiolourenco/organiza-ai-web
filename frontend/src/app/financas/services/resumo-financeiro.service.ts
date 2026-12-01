import { HttpClient } from "@angular/common/http";
import { Injectable } from "@angular/core";
import { Observable } from "rxjs";

import { API_BASE } from "../../services/api.config";
import { ResumoFinanceiro } from "../models/resumo-financeiro";

/**
 * Cliente do resumo financeiro do dashboard (`GET /api/financas/resumo`, F1-T08).
 *
 * Somente leitura: sem query, corpo, `Idempotency-Key` ou `Location` (RN-100..103 não se aplicam). O
 * Bearer é anexado pelo `authInterceptor` e o espaço vem da sessão no servidor — nenhum id de
 * espaço/usuário/data é enviado. Nenhum valor é calculado aqui: o backend é a autoridade (ADR-0003) e
 * o cliente só transporta o contrato da spec §8.
 */
@Injectable({ providedIn: "root" })
export class ResumoFinanceiroService {
  private readonly apiUrl = `${API_BASE}/financas/resumo`;

  constructor(private http: HttpClient) {}

  /** `GET /api/financas/resumo` no "hoje" do fuso do espaço (RN-080); a rota não aceita parâmetros. */
  consultar(): Observable<ResumoFinanceiro> {
    return this.http.get<ResumoFinanceiro>(this.apiUrl);
  }
}
