package br.com.organizaai.backend.financas.dominio;

import java.util.List;

/**
 * Categoria financeira (ou categoria pai) inexistente no espaço do usuário (F1-T02).
 *
 * <p>404 com o mesmo código/mensagem para "não existe" e "existe em outro espaço": a resposta não permite
 * enumerar categorias de terceiros (RF-04, RC-02).</p>
 */
public class CategoriaNaoEncontradaException extends ErroDominio {

    public CategoriaNaoEncontradaException() {
        super("NAO_ENCONTRADO", 404, "Não encontrado", "Categoria não encontrada.", List.of());
    }
}
