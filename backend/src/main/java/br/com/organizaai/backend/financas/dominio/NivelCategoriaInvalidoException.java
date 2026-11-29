package br.com.organizaai.backend.financas.dominio;

import java.util.List;

/**
 * A hierarquia passaria de dois níveis (F1-T02, RN-070).
 *
 * <p>Só uma raiz pode ser categoria pai; uma filha não pode ter filhas. 422 com o campo
 * {@code categoriaPaiId}.</p>
 */
public class NivelCategoriaInvalidoException extends ErroDominio {

    public NivelCategoriaInvalidoException() {
        super("NIVEL_CATEGORIA_INVALIDO", 422, "Nível de categoria inválido",
            "A categoria pai precisa ser uma categoria principal; o limite é de dois níveis.",
            List.of(new ErroCampo("categoriaPaiId",
                "A categoria pai precisa ser uma categoria principal.")));
    }
}
