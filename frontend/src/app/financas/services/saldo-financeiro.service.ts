import { HttpClient, HttpParams } from "@angular/common/http";
import { Injectable } from "@angular/core";
import { Observable } from "rxjs";

import { API_BASE } from "../../services/api.config";
import { SaldosDoEspaco } from "../models/saldo-financeiro";

/**
 * Cliente da leitura de saldos (`GET /api/financas/saldos`, F1-T05).
 *
 * Somente leitura: não há `Idempotency-Key`, corpo ou `Location` (RN-100..103 não se aplicam). O Bearer é anexado
 * pelo `authInterceptor` e o espaço vem da sessão no servidor. Nenhum valor é calculado aqui — o backend é a
 * autoridade (ADR-0003) e o cliente só transporta o contrato da spec §8.
 */
@Injectable({ providedIn: "root" })
export class SaldoFinanceiroService {
  private readonly apiUrl = `${API_BASE}/financas/saldos`;

  constructor(private http: HttpClient) {}

  /**
   * `GET /api/financas/saldos` com `data` opcional (`AAAA-MM-DD`) e `incluirArquivadas`.
   *
   * Sem `data` (ou vazio), o servidor usa o "hoje" do fuso do espaço (RN-080); o parâmetro é omitido para o
   * servidor decidir, nunca preenchido com a data do navegador. `incluirArquivadas` vai explícito (padrão `false`).
   */
  consultar(data: string | null = null, incluirArquivadas = false): Observable<SaldosDoEspaco> {
    let params = new HttpParams().set("incluirArquivadas", incluirArquivadas ? "true" : "false");
    if (data) params = params.set("data", data);
    return this.http.get<SaldosDoEspaco>(this.apiUrl, { params });
  }
}
