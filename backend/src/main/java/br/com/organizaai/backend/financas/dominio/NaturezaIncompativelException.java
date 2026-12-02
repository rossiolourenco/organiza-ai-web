package br.com.organizaai.backend.financas.dominio;

import java.util.List;

/**
 * A natureza não é compatível com o tipo/estrutura (F1-T02/F1-T03, RN-071).
 *
 * <p>Na categoria, a filha precisa ter a mesma natureza da raiz e a natureza não muda depois da criação (campo
 * {@code natureza}). No lançamento, uma despesa só aceita categoria de despesa e uma receita só de receita
 * (campo {@code categoriaId}) — o construtor com campo mantém o {@code errors[]} apontando para o formulário.</p>
 */
public class NaturezaIncompativelException extends ErroDominio {

    public NaturezaIncompativelException(String mensagem) {
        this("natureza", mensagem);
    }

    public NaturezaIncompativelException(String campo, String mensagem) {
        super("NATUREZA_INCOMPATIVEL", 422, "Natureza incompatível", mensagem,
            List.of(new ErroCampo(campo, mensagem)));
    }
}
