package br.com.organizaai.backend.financas.dominio;

/**
 * Limites das leituras paginadas de lançamentos (F1-T06): consulta e histórico usam o mesmo padrão e teto.
 *
 * <p>O padrão é 50 e o teto é 100 por página; valores fora de 1..{@value #MAXIMO} são erro de entrada
 * ({@code VALOR_INVALIDO} no campo {@code limite}). O teto é de contrato/abuso, não de índice: a página é
 * calculada com {@code limite + 1} e nunca carrega o espaço inteiro.</p>
 */
public final class LimitesConsulta {

    /** Limite padrão de uma página quando o cliente não envia {@code limite}. */
    public static final int PADRAO = 50;

    /** Teto de uma página da consulta e do histórico. */
    public static final int MAXIMO = 100;

    private LimitesConsulta() {
    }
}
