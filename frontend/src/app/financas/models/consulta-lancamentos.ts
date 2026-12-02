import { LancamentoFinanceiro, TipoLancamentoFinanceiro } from "./lancamento-financeiro";

/**
 * Contrato da consulta paginada, do histórico e das ações em lote de lançamentos (F1-T06, spec §8).
 *
 * A tela não calcula nem converte dinheiro: os tipos só espelham o JSON da API (`valorCentavos` + `moeda`).
 * O cursor é opaco e deve ser devolvido como veio; `temMais` vem da API (`limite + 1`), nunca de um `COUNT`.
 */

/** Filtro de status da consulta: pago (com `pagoEm`) ou pendente (sem `pagoEm`). */
export type StatusLancamento = "PAGO" | "PENDENTE";

/** Filtros combináveis da consulta (`de`/`ate` inclusivos; raiz de categoria inclui filhas no servidor). */
export interface FiltrosLancamentos {
  de: string | null;
  ate: string | null;
  contaId: number | null;
  categoriaId: number | null;
  status: StatusLancamento | null;
  tipo: TipoLancamentoFinanceiro | null;
  texto: string | null;
}

/** Consulta sem filtro: primeira página do espaço. */
export const FILTROS_VAZIOS: FiltrosLancamentos = Object.freeze({
  de: null,
  ate: null,
  contaId: null,
  categoriaId: null,
  status: null,
  tipo: null,
  texto: null,
});

/** Página da consulta (`GET /api/financas/lancamentos/consulta`). */
export interface ConsultaLancamentosResponse {
  itens: LancamentoFinanceiro[];
  proximoCursor: string | null;
  temMais: boolean;
}

/**
 * Snapshot de um lançamento na trilha (`antes`/`depois`).
 *
 * Os campos são `unknown` de propósito: o JSON da auditoria é histórico e pode evoluir; a tela só formata os
 * campos que conhece e ignora o resto. O índice permite ler um campo futuro sem `any`.
 */
export interface DadosLancamentoHistorico {
  id?: unknown;
  tipo?: unknown;
  descricao?: unknown;
  valorCentavos?: unknown;
  moeda?: unknown;
  data?: unknown;
  pagoEm?: unknown;
  contaId?: unknown;
  categoriaId?: unknown;
  direcaoAjuste?: unknown;
  observacao?: unknown;
  versao?: unknown;
  [campo: string]: unknown;
}

/** Evento de histórico (`GET /api/financas/lancamentos/{id}/historico`), sem IP/UA. */
export interface EventoHistoricoLancamento {
  id: number;
  ocorridoEm: string;
  autorUsuarioId: number | null;
  operacao: string;
  antes: DadosLancamentoHistorico | null;
  depois: DadosLancamentoHistorico | null;
}

/** Página do histórico, em `id desc`. */
export interface HistoricoLancamentoResponse {
  itens: EventoHistoricoLancamento[];
  proximoCursor: string | null;
  temMais: boolean;
}

/** Ações atômicas aceitas pela API (`POST /api/financas/lancamentos/acoes-em-lote`). */
export type AcaoLoteLancamento = "MARCAR_PAGO" | "MARCAR_PENDENTE" | "MUDAR_CATEGORIA" | "EXCLUIR";

/** Item do lote com a versão lida na consulta (RN-103). */
export interface ItemAcaoLoteLancamento {
  id: number;
  versao: number;
}

/** Corpo do lote; `pagoEm`/`categoriaId` só vão nas ações que os exigem. */
export interface AcaoLoteLancamentoRequest {
  acao: AcaoLoteLancamento;
  pagoEm?: string | null;
  categoriaId?: number | null;
  itens: ItemAcaoLoteLancamento[];
}

/** Resultado do lote; o cliente recarrega a consulta para ver as versões novas. */
export interface AcaoLoteLancamentoResponse {
  afetados: number;
}
