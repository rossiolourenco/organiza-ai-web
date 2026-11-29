package br.com.organizaai.backend.financas.dominio;

import java.util.List;

/**
 * Mesma {@code Idempotency-Key} enviada com conteúdo diferente (RN-101). O pedido novo não é executado: a
 * primeira resposta é a única válida para aquela chave. Erro de negócio: 422.
 */
public class ChaveIdempotenciaReutilizadaException extends ErroDominio {

    public ChaveIdempotenciaReutilizadaException(String mensagem) {
        super("CHAVE_IDEMPOTENCIA_REUTILIZADA", 422, "Chave de idempotência reutilizada", mensagem, List.of());
    }
}
