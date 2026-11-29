package br.com.organizaai.backend.financas.dominio;

import java.util.List;

/**
 * Divisão por zero em um cálculo monetário (quantidade de parcelas, divisor). Erro de entrada: 400.
 */
public class DivisaoPorZeroException extends ErroDominio {

    public DivisaoPorZeroException(String mensagem) {
        super("DIVISAO_POR_ZERO", 400, "Divisão por zero", mensagem, List.of());
    }
}
