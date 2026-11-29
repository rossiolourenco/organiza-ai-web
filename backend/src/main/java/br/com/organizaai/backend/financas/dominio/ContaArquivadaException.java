package br.com.organizaai.backend.financas.dominio;

import java.util.List;

/**
 * Tentativa de editar uma conta arquivada (F1-T01, RF-013).
 *
 * <p>Conta arquivada mantém o histórico e não deve mudar por engano; desarquivar é um passo explícito
 * (D7). A leitura, o desarquivamento e a exclusão continuam permitidos. O construtor com mensagem permite o
 * texto adequado ao lançamento ("usar" em vez de "editar") sem mudar o contrato das contas.</p>
 */
public class ContaArquivadaException extends ErroDominio {

    private static final String MENSAGEM_PADRAO = "Desarquive a conta antes de editá-la.";

    public ContaArquivadaException() {
        this(MENSAGEM_PADRAO);
    }

    public ContaArquivadaException(String mensagem) {
        super("CONTA_ARQUIVADA", 409, "Conta arquivada", mensagem, List.of());
    }
}
