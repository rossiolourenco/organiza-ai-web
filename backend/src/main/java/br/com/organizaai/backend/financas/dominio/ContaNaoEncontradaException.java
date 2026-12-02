package br.com.organizaai.backend.financas.dominio;

import java.util.List;

/**
 * Conta financeira inexistente no espaço do usuário (F1-T01).
 *
 * <p>404 com o mesmo código/mensagem para "não existe" e "existe em outro espaço": a resposta não permite
 * enumerar contas de terceiros (RF-04, RC-02).</p>
 */
public class ContaNaoEncontradaException extends ErroDominio {

    public ContaNaoEncontradaException() {
        super("NAO_ENCONTRADO", 404, "Não encontrado", "Conta não encontrada.", List.of());
    }
}
