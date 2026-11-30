package br.com.organizaai.backend.financas.dominio;

import java.util.List;

/**
 * As contas da transferência usam moedas diferentes (RN-005, F1-T04).
 *
 * <p>Erro de negócio (422 `MOEDAS_DIFERENTES`) com o campo {@code contaDestinoId}: a moeda da conta de origem é a
 * referência e a de destino é a que diverge. Nunca há conversão nem soma entre moedas (ADR-0003); transferência
 * entre moedas é F4-T03.</p>
 */
public class MoedasDiferentesException extends ErroDominio {

    public MoedasDiferentesException(String mensagem) {
        super("MOEDAS_DIFERENTES", 422, "Moedas diferentes", mensagem,
            List.of(new ErroCampo("contaDestinoId",
                "As contas precisam usar a mesma moeda.")));
    }
}
