package br.com.organizaai.backend.financas.dominio;

import java.util.List;

/**
 * Lançamento inexistente no espaço do usuário (F1-T03).
 *
 * <p>404 com o mesmo código/mensagem para "não existe" e "existe em outro espaço": a resposta não permite
 * enumerar lançamentos de terceiros (RC-04).</p>
 */
public class LancamentoNaoEncontradoException extends ErroDominio {

    public LancamentoNaoEncontradoException() {
        super("NAO_ENCONTRADO", 404, "Não encontrado", "Lançamento não encontrado.", List.of());
    }
}
