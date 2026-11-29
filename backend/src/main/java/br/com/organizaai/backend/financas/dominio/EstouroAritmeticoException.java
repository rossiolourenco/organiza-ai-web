package br.com.organizaai.backend.financas.dominio;

import java.util.List;

/**
 * Estouro da aritmética de {@code long} em centavos ({@code Math.addExact}/{@code subtractExact}/multiplicação
 * exata). O cálculo nunca "dá a volta" nem perde centavos em silêncio. Erro de negócio: 422.
 */
public class EstouroAritmeticoException extends ErroDominio {

    public EstouroAritmeticoException(String mensagem) {
        super("ESTOURO_ARITMETICO", 422, "Estouro aritmético", mensagem, List.of());
    }
}
