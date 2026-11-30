/**
 * Transferências entre contas no cliente (F1-T04).
 *
 * Tipos espelham o contrato de `POST/PUT/DELETE /api/financas/transferencias` (spec §8): a unidade pública é o
 * `grupoId`, o valor é inteiro de centavos + moeda (ADR-0003), a data é de negócio em `AAAA-MM-DD` (sem fuso) e
 * `pagoEm` nulo é **pendente** (D75). A perna `SAIDA` é a conta de origem e a `ENTRADA` a de destino (RN-020).
 */

/** Direção de uma perna de transferência (`direcao_transferencia` na V012). */
export type DirecaoTransferencia = "SAIDA" | "ENTRADA";

/** Resposta da API: a visão da unidade (as duas pernas), não de uma linha. */
export interface Transferencia {
  grupoId: string;
  contaOrigemId: number;
  contaDestinoId: number;
  valorCentavos: number;
  moeda: string;
  data: string;
  pagoEm: string | null;
  descricao: string;
  versao: number;
}

/**
 * Corpo do `POST /api/financas/transferencias`.
 *
 * Leva só os campos do contrato: `moeda` fica de fora (a API usa a da conta) e o status é `pagoEm` (nulo =
 * pendente), não um booleano. `versao` só existe no `PUT`; `observacao` não faz parte da transferência.
 */
export interface TransferenciaCriacao {
  contaOrigemId: number;
  contaDestinoId: number;
  valorCentavos: number;
  data: string;
  pagoEm: string | null;
  descricao: string;
}

/** Corpo do `PUT /api/financas/transferencias/{grupoId}`: o mesmo da criação + a versão das duas pernas (RN-103). */
export interface TransferenciaAtualizacao extends TransferenciaCriacao {
  versao: number;
}
