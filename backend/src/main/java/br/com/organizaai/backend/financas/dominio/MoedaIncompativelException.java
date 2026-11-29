package br.com.organizaai.backend.financas.dominio;

import java.util.List;

/**
 * Operação entre valores de moedas diferentes. Nunca somar, subtrair, comparar ou arredondar misturando moedas
 * (ADR-0003: valor sempre acompanhado da moeda). Erro de negócio: 422.
 */
public class MoedaIncompativelException extends ErroDominio {

    public MoedaIncompativelException(String mensagem) {
        super("MOEDA_INCOMPATIVEL", 422, "Moedas incompatíveis", mensagem, List.of());
    }
}
