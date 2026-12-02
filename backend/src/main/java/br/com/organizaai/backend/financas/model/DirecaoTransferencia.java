package br.com.organizaai.backend.financas.model;

/**
 * Direção da perna de uma transferência entre contas (RN-012/RN-020, F1-T04).
 *
 * <p>A perna {@code SAIDA} pertence à conta de origem (reduz o saldo) e a {@code ENTRADA} à conta de destino
 * (aumenta), com o mesmo valor positivo em centavos — o sinal vem da direção, nunca de valor negativo
 * (ADR-0003). Só existe em lançamentos do tipo {@link TipoLancamento#TRANSFERENCIA}; os demais tipos têm a coluna
 * nula ({@code V012}).</p>
 */
public enum DirecaoTransferencia {

    SAIDA,
    ENTRADA
}
