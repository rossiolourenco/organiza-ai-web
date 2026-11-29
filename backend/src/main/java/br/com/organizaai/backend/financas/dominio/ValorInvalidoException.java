package br.com.organizaai.backend.financas.dominio;

import java.util.List;

/**
 * Valor monetário ou parâmetro de cálculo fora do domínio (negativo onde a regra não permite, quantidade
 * inválida, pesos de rateio inválidos). Erro de entrada: 400.
 *
 * <p>A variante com {@link ErroCampo} permite que a defesa em profundidade do serviço publique o mesmo
 * {@code errors[]} da validação de borda (ADR-0007), sem o handler precisar conhecer o campo.</p>
 */
public class ValorInvalidoException extends ErroDominio {

    public ValorInvalidoException(String mensagem) {
        this(mensagem, List.of());
    }

    public ValorInvalidoException(String mensagem, List<ErroCampo> campos) {
        super("VALOR_INVALIDO", 400, "Valor inválido", mensagem, campos);
    }
}
