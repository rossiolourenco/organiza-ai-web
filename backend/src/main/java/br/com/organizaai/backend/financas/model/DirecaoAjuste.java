package br.com.organizaai.backend.financas.model;

/**
 * Direção de um ajuste de saldo (RF-014, RN-012; F1-T07).
 *
 * <p>O valor do ajuste é sempre positivo em centavos (ADR-0003); a direção define o sinal no saldo da conta:
 * {@link #POSITIVO} soma (entrada) e {@link #NEGATIVO} subtrai (saída) — o literal de RN-012 ("ajuste positivo" /
 * "ajuste negativo"). Nula fora do tipo {@link TipoLancamento#AJUSTE} (CHECK da V013).</p>
 */
public enum DirecaoAjuste {

    POSITIVO,

    NEGATIVO
}
