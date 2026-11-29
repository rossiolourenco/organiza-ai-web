/**
 * Lançamentos financeiros no cliente (F1-T03).
 *
 * Tipos espelham o contrato de `GET/POST/PUT /api/financas/lancamentos` (spec §8.2). Dinheiro sempre em centavos +
 * moeda (ADR-0003), data de negócio em `AAAA-MM-DD` (sem fuso) e `versao` para o controle otimista (RN-103).
 * `pagoEm` nulo é **pendente**; preenchido é a data efetiva do pagamento (D75). O valor é sempre positivo: o sinal
 * vem do `tipo` (RN-012) e o cliente só o usa para exibição — nenhum saldo é calculado aqui (F1-T05).
 */

/** Tipos aceitos pela API nesta tarefa (`TipoLancamento`, CHECK na V011). */
export type TipoLancamento = "RECEITA" | "DESPESA";

/** Ordem de exibição no formulário: despesa primeiro (uso mais frequente no dia a dia). */
export const TIPOS_LANCAMENTO: readonly TipoLancamento[] = ["DESPESA", "RECEITA"];

/** Resposta da API: a entidade nunca é exposta diretamente (DTO na borda). */
export interface LancamentoFinanceiro {
  id: number;
  tipo: TipoLancamento;
  descricao: string;
  valorCentavos: number;
  moeda: string;
  data: string;
  pagoEm: string | null;
  contaId: number;
  categoriaId: number;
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
