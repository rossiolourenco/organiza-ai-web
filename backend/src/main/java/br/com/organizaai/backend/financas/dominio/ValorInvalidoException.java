package br.com.organizaai.backend.financas.dominio;

import java.util.List;

/**
 * Valor monetário ou parâmetro de cálculo fora do domínio (negativo onde a regra não permite, quantidade
 * inválida, pesos de rateio inválidos). Erro de entrada: 400.
 */
public class ValorInvalidoException extends ErroDominio {

    public ValorInvalidoException(String mensagem) {
        super("VALOR_INVALIDO", 400, "Valor inválido", mensagem, List.of());
    }
}
