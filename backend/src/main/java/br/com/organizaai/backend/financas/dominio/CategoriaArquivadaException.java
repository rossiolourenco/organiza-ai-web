package br.com.organizaai.backend.financas.dominio;

import java.util.List;

/**
 * A categoria está arquivada e a operação exige uma ativa (F1-T02).
 *
 * <p>Usada na edição ({@code PUT}) de uma categoria arquivada, ao criar/desarquivar filha sob raiz arquivada
 * (RC-05). 409 sem revelar detalhe interno; arquivar/desarquivar continuam idempotentes.</p>
 */
public class CategoriaArquivadaException extends ErroDominio {

    private static final String MENSAGEM_PADRAO =
        "Categoria arquivada. Desarquive-a para editar.";

    public CategoriaArquivadaException() {
        this(MENSAGEM_PADRAO);
    }

    public CategoriaArquivadaException(String mensagem) {
        super("CATEGORIA_ARQUIVADA", 409, "Categoria arquivada", mensagem, List.of());
    }
}
