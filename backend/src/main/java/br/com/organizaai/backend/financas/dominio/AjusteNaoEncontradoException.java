package br.com.organizaai.backend.financas.dominio;

import java.util.List;

/**
 * Ajuste de saldo inexistente no espaço do usuário (F1-T07, RF-014).
 *
 * <p>404 com o mesmo código/mensagem para "não existe" e "existe em outro espaço": a resposta não permite
 * enumerar ajustes de terceiros (mesma indistinguibilidade do lançamento/transferência).</p>
 */
public class AjusteNaoEncontradoException extends ErroDominio {

    public AjusteNaoEncontradoException() {
        super("NAO_ENCONTRADO", 404, "Não encontrado", "Ajuste não encontrado.", List.of());
    }
}
