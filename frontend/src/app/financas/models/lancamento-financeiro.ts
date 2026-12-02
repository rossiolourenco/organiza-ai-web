import { DirecaoAjuste } from "./ajuste-saldo";
import { DirecaoTransferencia } from "./transferencia";

/**
 * Lançamentos financeiros no cliente (F1-T03; pernas de transferência na F1-T04; ajuste na F1-T07).
 *
 * Tipos espelham o contrato de `GET/POST/PUT /api/financas/lancamentos` (spec §8.2). Dinheiro sempre em centavos +
 * moeda (ADR-0003), data de negócio em `AAAA-MM-DD` (sem fuso) e `versao` para o controle otimista (RN-103).
 * `pagoEm` nulo é **pendente**; preenchido é a data efetiva do pagamento (D75). O valor é sempre positivo: o sinal
 * vem do `tipo` (RN-012) — no ajuste, da `direcaoAjuste` — e o cliente só o usa para exibição; nenhum saldo é
 * calculado aqui (F1-T05).
 *
 * A lista mistura receitas/despesas, as **duas pernas** de cada transferência (`TRANSFERENCIA`) e os ajustes
 * (`AJUSTE`, F1-T07). As pernas trazem `grupoTransferenciaId`/`direcaoTransferencia` (aditivo da F1-T04, D124) e o
 * ajuste traz `direcaoAjuste` (aditivo da F1-T07, D218) — os demais tipos os têm nulos. Transferência e ajuste não
 * têm categoria.
 */

/** Tipos aceitos na criação/edição de um lançamento simples (`TipoLancamento`, CHECK na V011). */
export type TipoLancamento = "RECEITA" | "DESPESA";

/** Tipos que podem vir na resposta: lançamentos simples, perna de transferência e ajuste de saldo. */
export type TipoLancamentoFinanceiro = TipoLancamento | "TRANSFERENCIA" | "AJUSTE";

/** Ordem de exibição no formulário: despesa primeiro (uso mais frequente no dia a dia). */
export const TIPOS_LANCAMENTO: readonly TipoLancamento[] = ["DESPESA", "RECEITA"];

/** Opções do formulário de criação: os dois tipos simples, o modo transferência e o ajuste (F1-T04/F1-T07). */
export const TIPOS_LANCAMENTO_FINANCEIRO: readonly TipoLancamentoFinanceiro[] = [
  ...TIPOS_LANCAMENTO,
  "TRANSFERENCIA",
  "AJUSTE",
];

/** Resposta da API: a entidade nunca é exposta diretamente (DTO na borda). */
export interface LancamentoFinanceiro {
  id: number;
  tipo: TipoLancamentoFinanceiro;
  descricao: string;
  valorCentavos: number;
  moeda: string;
  data: string;
  pagoEm: string | null;
  contaId: number;
  categoriaId: number | null;
  grupoTransferenciaId: string | null;
  direcaoTransferencia: DirecaoTransferencia | null;
  /** Direção do ajuste (F1-T07); nula para receita/despesa/transferência. */
  direcaoAjuste: DirecaoAjuste | null;
  observacao: string | null;
  versao: number;
  criadoEm: string;
  atualizadoEm: string;
}

/**
 * Corpo do `POST /api/financas/lancamentos`.
 *
 * Leva só os campos do contrato: `moeda` fica de fora (ausente = moeda da conta, D76) e o status é representado
 * por `pagoEm` (nulo = pendente), não por um booleano `pago` (D75).
 */
export interface LancamentoFinanceiroCriacao {
  tipo: TipoLancamento;
  descricao: string;
  valorCentavos: number;
  data: string;
  pagoEm: string | null;
  contaId: number;
  categoriaId: number;
  observacao: string | null;
}

/** Corpo do `PUT /api/financas/lancamentos/{id}`: substituição completa + a versão lida pelo cliente (RN-103). */
export interface LancamentoFinanceiroAtualizacao extends LancamentoFinanceiroCriacao {
  versao: number;
}
