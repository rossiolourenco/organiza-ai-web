package br.com.organizaai.backend.financas.dominio;

import java.util.List;

/**
 * Moeda ausente ou fora da lista suportada (ISO 4217). Erro de entrada: 400.
 */
public class MoedaInvalidaException extends ErroDominio {

    public MoedaInvalidaException(String mensagem) {
        super("MOEDA_INVALIDA", 400, "Moeda inválida", mensagem, List.of());
    }
}
