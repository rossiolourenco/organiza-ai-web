package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.model.DirecaoTransferencia;
import br.com.organizaai.backend.financas.model.TipoLancamento;

/**
 * Sinal de cada lançamento no saldo da conta (RN-012, F1-T05).
 *
 * <p>Entradas somam ({@code +1}): receita e transferência {@code ENTRADA}. Saídas subtraem ({@code -1}):
 * despesa e transferência {@code SAIDA}. O valor no banco é sempre positivo (ADR-0003); o sinal vem daqui e
 * nunca de um valor negativo gravado.</p>
 *
 * <p><b>Fail closed:</b> combinação incoerente — tipo nulo, transferência sem direção ou receita/despesa com
 * direção — é estado impossível pelos CHECKs da V011/V012 e vira {@link IllegalStateException} (500 genérico),
 * nunca um saldo silenciosamente errado. Os tipos futuros (ajuste F1-T07, pagamento de fatura F2-T03, cartão
 * F2) entram no {@code switch} com a tarefa dona: compra no cartão <b>não</b> altera saldo de conta (RN-013).</p>
 */
final class SinalLancamento {

    private SinalLancamento() {
    }

    /**
     * @return {@code +1} para entrada, {@code -1} para saída
     * @throws IllegalStateException tipo nulo ou combinação tipo × direção incoerente
     */
    static long sinal(TipoLancamento tipo, DirecaoTransferencia direcao) {
        if (tipo == null) {
            throw new IllegalStateException("Lançamento sem tipo não entra no saldo.");
        }
        return switch (tipo) {
            case RECEITA -> semDirecao(tipo, direcao, 1L);
            case DESPESA -> semDirecao(tipo, direcao, -1L);
            case TRANSFERENCIA -> {
                if (direcao == null) {
                    throw new IllegalStateException("Perna de transferência sem direção não entra no saldo.");
                }
                yield direcao == DirecaoTransferencia.ENTRADA ? 1L : -1L;
            }
        };
    }

    private static long semDirecao(TipoLancamento tipo, DirecaoTransferencia direcao, long sinal) {
        if (direcao != null) {
            throw new IllegalStateException(
                "Lançamento do tipo " + tipo + " não tem direção de transferência.");
        }
        return sinal;
    }
}
