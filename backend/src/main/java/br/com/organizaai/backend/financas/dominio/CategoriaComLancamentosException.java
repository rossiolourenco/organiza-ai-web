package br.com.organizaai.backend.financas.dominio;

import java.util.List;

/**
 * A categoria ainda tem lançamentos e não pode ser excluída (F1-T03, RC-07/RF-022).
 *
 * <p>409: o usuário reclassifica ou exclui os lançamentos antes; arquivar a categoria mantém o histórico e some
 * das listas. A FK composta da V011 é {@code ON DELETE RESTRICT} — o banco recusa a exclusão mesmo por SQL
 * manual. A reatribuição automática é F1-T06; o 409 explica o caminho manual.</p>
 */
public class CategoriaComLancamentosException extends ErroDominio {

    public CategoriaComLancamentosException() {
        super("CATEGORIA_COM_LANCAMENTOS", 409, "Categoria com lançamentos",
            "Esta categoria tem lançamentos. Altere a categoria dos lançamentos ou arquive esta categoria.",
            List.of());
    }
}
