/**
 * Ajuste de saldo no cliente (F1-T07, RF-014).
 *
 * O ajuste é um lançamento `AJUSTE` (sem categoria) que soma (`POSITIVO`) ou subtrai (`NEGATIVO`) do saldo da
 * conta (RN-012). A magnitude é sempre positiva em centavos inteiros e o sinal vem da direção (ADR-0003) — o
 * cliente só coleta e formata, nunca calcula saldo. `pagoEm` nulo é **pendente**; preenchido entra no realizado a
 * partir da data (RN-010/RN-011).
 */

/** Direção do ajuste: `POSITIVO` é entrada (soma), `NEGATIVO` é saída (subtrai) — RN-012. */
export type DirecaoAjuste = "POSITIVO" | "NEGATIVO";

/** Opções de direção na ordem da tela: entrada primeiro (correção mais comum). */
export const DIRECOES_AJUSTE: readonly DirecaoAjuste[] = ["POSITIVO", "NEGATIVO"];

/**
 * Corpo do `POST /api/financas/ajustes`.
 *
 * Usa `direcao` (o response devolve `direcaoAjuste`), sem `moeda` (ausente = moeda da conta, D76) e sem
 * categoria: o ajuste corrige o saldo e não entra nos relatórios por categoria (RF-014.2).
 */
export interface AjusteSaldoCriacao {
  direcao: DirecaoAjuste;
  descricao: string;
  valorCentavos: number;
  data: string;
  pagoEm: string | null;
  contaId: number;
  observacao: string | null;
}

/** Corpo do `PUT /api/financas/ajustes/{id}`: substituição completa + a versão lida pelo cliente (RN-103). */
export interface AjusteSaldoAtualizacao extends AjusteSaldoCriacao {
  versao: number;
}
