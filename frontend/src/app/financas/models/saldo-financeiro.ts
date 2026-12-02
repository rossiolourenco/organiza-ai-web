/**
 * Saldos do espaço no cliente (F1-T05).
 *
 * Espelha `GET /api/financas/saldos` (spec §8.1): o backend é a única fonte do cálculo (ADR-0003). O cliente recebe
 * `hoje` e `data` já resolvidos no fuso do espaço (RN-080) e apenas formata; nada é somado, subtraído ou arredondado
 * aqui. Dinheiro sempre em centavos + moeda (RN-001/RN-005) e datas de negócio em `AAAA-MM-DD`.
 */

import { TipoConta } from "./conta-financeira";

/** Saldo de uma conta devolvido pela API (`ContaSaldoResponse`). */
export interface ContaSaldo {
  contaId: number;
  nome: string;
  tipo: TipoConta;
  moeda: string;
  arquivada: boolean;
  saldoInicialCentavos: number;
  dataSaldoInicial: string;
  saldoRealizadoCentavos: number;
  saldoPrevistoCentavos: number;
}

/**
 * Resposta de `GET /api/financas/saldos`.
 *
 * `hoje` é o dia no fuso do espaço e `data` a referência efetivamente usada (pedida ou o próprio hoje). Os totais
 * somam exatamente as contas devolvidas: por padrão as arquivadas ficam fora (RN-015) e, com
 * `incluirArquivadas=true`, entram na lista e no total.
 */
export interface SaldosDoEspaco {
  hoje: string;
  data: string;
  moeda: string;
  contas: ContaSaldo[];
  totalRealizadoCentavos: number;
  totalPrevistoCentavos: number;
}
