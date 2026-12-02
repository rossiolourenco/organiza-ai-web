package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.model.DirecaoAjuste;
import br.com.organizaai.backend.financas.model.DirecaoTransferencia;
import br.com.organizaai.backend.financas.model.TipoLancamento;

/**
 * Sinal de cada lançamento no saldo da conta (RN-012, F1-T05; ajuste na F1-T07).
 *
 * <p>Entradas somam ({@code +1}): receita, transferência {@code ENTRADA} e ajuste {@code POSITIVO}. Saídas
 * subtraem ({@code -1}): despesa, transferência {@code SAIDA} e ajuste {@code NEGATIVO}. O valor no banco é sempre
 * positivo (ADR-0003); o sinal vem daqui e nunca de um valor negativo gravado.</p>
 *
 * <p><b>Fail closed:</b> combinação incoerente — tipo nulo, transferência sem direção (ou ajuste com direção de
 * transferência), ajuste sem direção, ou receita/despesa com direção — é estado impossível pelos CHECKs da
 * V011/V012/V013 e vira {@link IllegalStateException} (500 genérico), nunca um saldo silenciosamente errado. Os
 * tipos futuros (pagamento de fatura F2-T03, cartão F2) entram no {@code switch} com a tarefa dona: compra no
 * cartão <b>não</b> altera saldo de conta (RN-013).</p>
 */
final class SinalLancamento {

    private SinalLancamento() {
    }

    /**
     * @return {@code +1} para entrada, {@code -1} para saída
     * @throws IllegalStateException tipo nulo ou combinação tipo × direção incoerente
     */
    static long sinal(TipoLancamento tipo, DirecaoTransferencia direcaoTransferencia,
                      DirecaoAjuste direcaoAjuste) {
        if (tipo == null) {
            throw new IllegalStateException("Lançamento sem tipo não entra no saldo.");
        }
        return switch (tipo) {
            case RECEITA -> semDirecao(tipo, direcaoTransferencia, direcaoAjuste, 1L);
            case DESPESA -> semDirecao(tipo, direcaoTransferencia, direcaoAjuste, -1L);
            case TRANSFERENCIA -> {
                if (direcaoTransferencia == null) {
                    throw new IllegalStateException("Perna de transferência sem direção não entra no saldo.");
                }
                if (direcaoAjuste != null) {
                    throw new IllegalStateException("Transferência não tem direção de ajuste.");
                }
                yield direcaoTransferencia == DirecaoTransferencia.ENTRADA ? 1L : -1L;
            }
            case AJUSTE -> {
                if (direcaoAjuste == null) {
                    throw new IllegalStateException("Ajuste de saldo sem direção não entra no saldo.");
                }
                if (direcaoTransferencia != null) {
                    throw new IllegalStateException("Ajuste de saldo não tem direção de transferência.");
                }
                yield direcaoAjuste == DirecaoAjuste.POSITIVO ? 1L : -1L;
            }
        };
    }

    private static long semDirecao(TipoLancamento tipo, DirecaoTransferencia direcaoTransferencia,
                                   DirecaoAjuste direcaoAjuste, long sinal) {
        if (direcaoTransferencia != null || direcaoAjuste != null) {
            throw new IllegalStateException(
                "Lançamento do tipo " + tipo + " não tem direção de transferência nem de ajuste.");
        }
        return sinal;
    }
}
