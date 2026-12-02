package br.com.organizaai.backend.financas.dominio;

import java.util.List;

/**
 * Já existe categoria com o mesmo nome no mesmo nível e natureza (F1-T02, RC-03).
 *
 * <p>A unicidade é por espaço, categoria pai e natureza (raiz: por espaço e natureza). 409 sem ecoar o nome na
 * mensagem, com o campo para o formulário do cliente.</p>
 */
public class CategoriaDuplicadaException extends ErroDominio {

    public CategoriaDuplicadaException() {
        super("CATEGORIA_DUPLICADA", 409, "Categoria duplicada",
            "Já existe uma categoria com esse nome neste nível.",
            List.of(new ErroCampo("nome", "Já existe uma categoria com esse nome neste nível.")));
    }
}
