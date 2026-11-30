package br.com.organizaai.backend.financas.dominio;

import java.util.List;

/**
 * Transferência inexistente no espaço do usuário (F1-T04).
 *
 * <p>404 com o mesmo código/mensagem para "não existe", "existe em outro espaço" e grupo malformado: a resposta não
 * permite enumerar transferências de terceiros (ADR-0005, RC-04). O código é o mesmo das contas/categorias/
 * lançamentos (D14/D118).</p>
 */
public class TransferenciaNaoEncontradaException extends ErroDominio {

    public TransferenciaNaoEncontradaException() {
        super("NAO_ENCONTRADO", 404, "Não encontrado", "Transferência não encontrada.", List.of());
    }
}
