package br.com.organizaai.backend.financas.dominio;

import java.util.List;

/**
 * A conta de origem e a de destino da transferência são a mesma (RN-022, CA3 da F1-T04).
 *
 * <p>Erro de negócio (422) com o campo {@code contaDestinoId} no {@code errors[]} do Problem Details: é o campo que
 * o formulário precisa marcar (o de origem já está correto). Nada é gravado.</p>
 */
public class TransferenciaMesmaContaException extends ErroDominio {

    public TransferenciaMesmaContaException() {
        super("TRANSFERENCIA_MESMA_CONTA", 422, "Contas iguais",
            "Escolha contas diferentes para a transferência.",
            List.of(new ErroCampo("contaDestinoId", "Escolha contas diferentes.")));
    }
}
