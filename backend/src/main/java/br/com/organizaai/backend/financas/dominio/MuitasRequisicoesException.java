package br.com.organizaai.backend.financas.dominio;

import java.util.List;

/**
 * A ação em lote excede a cota de escritas da conta (DD-02, F1-T06).
 *
 * <p>O interceptor já consumiu uma escrita pela requisição; o controller consome as demais ({@code n - 1}) antes
 * de tocar nos lançamentos. Quando qualquer crédito falta, a resposta é 429 com o mesmo corpo do rate limit e o
 * header {@code Retry-After}, que o {@code ErrosFinancasApi} reproduz a partir de {@link #retryAfterSegundos()}.
 * Nenhum item é alterado.</p>
 */
public class MuitasRequisicoesException extends ErroDominio {

    private final long retryAfterSegundos;

    public MuitasRequisicoesException(long retryAfterSegundos) {
        super("MUITAS_REQUISICOES", 429, "Muitas requisições",
            "Muitas requisições. Aguarde e tente novamente.", List.of());
        if (retryAfterSegundos < 1) {
            throw new IllegalStateException("Retry-After precisa ser positivo.");
        }
        this.retryAfterSegundos = retryAfterSegundos;
    }

    public long retryAfterSegundos() {
        return retryAfterSegundos;
    }
}
