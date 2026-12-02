package br.com.organizaai.backend.financas.dominio;

import java.util.List;

/**
 * A raiz ainda tem subcategorias (F1-T02, RC-05). 409: excluir exige remover as filhas; arquivar exige que
 * nenhuma filha esteja ativa. Evita filha órfã na lista e apagamento em cascata sem escolha do usuário.
 */
public class CategoriaComSubcategoriasException extends ErroDominio {

    private static final String MENSAGEM_EXCLUSAO = "Exclua ou arquive as subcategorias antes.";

    public CategoriaComSubcategoriasException() {
        this(MENSAGEM_EXCLUSAO);
    }

    public CategoriaComSubcategoriasException(String mensagem) {
        super("CATEGORIA_COM_SUBCATEGORIAS", 409, "Categoria com subcategorias", mensagem, List.of());
    }
}
