import { HttpClient, HttpParams } from "@angular/common/http";
import { Injectable } from "@angular/core";
import { Observable } from "rxjs";

import { API_BASE } from "../../services/api.config";
import {
  AcaoLoteLancamentoRequest,
  AcaoLoteLancamentoResponse,
  ConsultaLancamentosResponse,
  FiltrosLancamentos,
  HistoricoLancamentoResponse,
} from "../models/consulta-lancamentos";
import {
  LancamentoFinanceiro,
  LancamentoFinanceiroAtualizacao,
  LancamentoFinanceiroCriacao,
} from "../models/lancamento-financeiro";

/** Tamanho da página da consulta (contrato: padrão 50, teto 100). */
export const LIMITE_CONSULTA_LANCAMENTOS = 50;

/** Tamanho da página do histórico (o mesmo contrato 50/100 da consulta). */
export const LIMITE_HISTORICO_LANCAMENTOS = 50;

/**
 * Cliente dos lançamentos financeiros (`/api/financas/lancamentos`, F1-T03/T06).
 *
 * O Bearer é anexado pelo `authInterceptor`; o espaço/dono nunca vai no request (vem da sessão no servidor). O
 * `Idempotency-Key` é obrigatório na criação (RN-100) e o `PUT` carrega a `versao` lida (RN-103). A lista usa a
 * consulta paginada (`/consulta`, cursor opaco); a rota legada em array não é usada pela tela. O histórico lê a
 * trilha sem IP/UA e o lote é atômico, com `{id, versao}` por item e sem `Idempotency-Key` (a versão é a
 * barreira). Nenhum valor é calculado ou convertido aqui: só transporte tipado do contrato da spec §8.
 */
@Injectable({ providedIn: "root" })
export class LancamentoFinanceiroService {
  private readonly apiUrl = `${API_BASE}/financas/lancamentos`;

  constructor(private http: HttpClient) {}

  /**
   * `GET /api/financas/lancamentos/consulta` — página do espaço, em `data desc`/`id desc` (RF-032).
   *
   * O `cursor` é opaco e deve ser o `proximoCursor` da página anterior, com os mesmos filtros. O texto já vai
   * normalizado pelo domínio; a API valida de novo.
   */
  consultar(
    filtros: FiltrosLancamentos,
    limite: number = LIMITE_CONSULTA_LANCAMENTOS,
    cursor: string | null = null,
  ): Observable<ConsultaLancamentosResponse> {
    let params = new HttpParams().set("limite", String(limite));
    if (filtros.de !== null) params = params.set("de", filtros.de);
    if (filtros.ate !== null) params = params.set("ate", filtros.ate);
    if (filtros.contaId !== null) params = params.set("contaId", String(filtros.contaId));
    if (filtros.categoriaId !== null) params = params.set("categoriaId", String(filtros.categoriaId));
    if (filtros.status !== null) params = params.set("status", filtros.status);
    if (filtros.tipo !== null) params = params.set("tipo", filtros.tipo);
    if (filtros.texto !== null) params = params.set("texto", filtros.texto);
    if (cursor !== null) params = params.set("cursor", cursor);

    return this.http.get<ConsultaLancamentosResponse>(`${this.apiUrl}/consulta`, { params });
  }

  /** `GET /{id}/historico` — trilha em `id desc`, com cursor e sem IP/UA (RF-033/RN-112). */
  historico(
    id: number,
    limite: number = LIMITE_HISTORICO_LANCAMENTOS,
    cursor: string | null = null,
  ): Observable<HistoricoLancamentoResponse> {
    let params = new HttpParams().set("limite", String(limite));
    if (cursor !== null) params = params.set("cursor", cursor);

    return this.http.get<HistoricoLancamentoResponse>(`${this.apiUrl}/${id}/historico`, { params });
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

  /** `POST /acoes-em-lote` — atômico; a resposta é `{afetados}` e o cliente recarrega a consulta (RF-033). */
  acoesEmLote(dados: AcaoLoteLancamentoRequest): Observable<AcaoLoteLancamentoResponse> {
    return this.http.post<AcaoLoteLancamentoResponse>(`${this.apiUrl}/acoes-em-lote`, dados);
  }
}
