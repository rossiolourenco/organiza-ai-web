/**
 * Contas financeiras no cliente (F1-T01).
 *
 * Tipos espelham o contrato de `GET/POST/PUT /api/financas/contas` (spec §8.2): dinheiro sempre em centavos +
 * moeda (ADR-0003), data de negócio em `AAAA-MM-DD` (sem fuso) e `versao` para o controle otimista (RN-103).
 */

/** Tipos aceitos pela API (`TipoConta` no backend, CHECK na V009). */
export type TipoConta = "CORRENTE" | "POUPANCA" | "CARTEIRA" | "INVESTIMENTO" | "OUTRA";

export const TIPOS_CONTA: readonly TipoConta[] = [
  "CORRENTE",
  "POUPANCA",
  "CARTEIRA",
  "INVESTIMENTO",
  "OUTRA",
];

/** Resposta da API: a entidade nunca é exposta diretamente (DTO na borda). */
export interface ContaFinanceira {
  id: number;
  nome: string;
  tipo: TipoConta;
  saldoInicialCentavos: number;
  dataSaldoInicial: string;
  moeda: string;
  cor: string | null;
  icone: string | null;
  arquivada: boolean;
  arquivadoEm: string | null;
  versao: number;
  criadoEm: string;
  atualizadoEm: string;
}

/** Corpo do `POST /api/financas/contas`; `moeda` é omitida (o servidor usa a do espaço, RF-10). */
export interface ContaFinanceiraCriacao {
  nome: string;
  tipo: TipoConta;
  saldoInicialCentavos: number;
  dataSaldoInicial: string;
  cor: string | null;
  icone: string | null;
}

/** Corpo do `PUT /api/financas/contas/{id}`: substituição completa + a versão lida pelo cliente. */
export interface ContaFinanceiraAtualizacao extends ContaFinanceiraCriacao {
  versao: number;
}
