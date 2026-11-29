package br.com.organizaai.backend.financas.dominio;

import java.util.List;

/**
 * A natureza não é compatível com a estrutura da categoria (F1-T02, RN-071).
 *
 * <p>Filha precisa ter a mesma natureza da raiz e a natureza não muda depois da criação: 422 com o campo
 * {@code natureza} para o formulário.</p>
 */
public class NaturezaIncompativelException extends ErroDominio {

    public NaturezaIncompativelException(String mensagem) {
        super("NATUREZA_INCOMPATIVEL", 422, "Natureza incompatível", mensagem,
            List.of(new ErroCampo("natureza", mensagem)));
    }
}
