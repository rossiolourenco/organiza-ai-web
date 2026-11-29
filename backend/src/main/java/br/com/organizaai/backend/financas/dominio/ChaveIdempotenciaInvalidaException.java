package br.com.organizaai.backend.financas.dominio;

import java.util.List;

/**
 * {@code Idempotency-Key} ausente, vazio ou fora do formato (RN-100). Erro de entrada: 400.
 */
public class ChaveIdempotenciaInvalidaException extends ErroDominio {

    public ChaveIdempotenciaInvalidaException(String mensagem) {
        super("CHAVE_IDEMPOTENCIA_INVALIDA", 400, "Chave de idempotência inválida", mensagem, List.of());
    }
}
