package br.com.organizaai.backend.financas.dominio;

import java.util.List;

/**
 * Tentativa de editar uma conta arquivada (F1-T01, RF-013).
 *
 * <p>Conta arquivada mantém o histórico e não deve mudar por engano; desarquivar é um passo explícito
 * (D7). A leitura, o desarquivamento e a exclusão continuam permitidos.</p>
 */
public class ContaArquivadaException extends ErroDominio {

    public ContaArquivadaException() {
        super("CONTA_ARQUIVADA", 409, "Conta arquivada",
            "Desarquive a conta antes de editá-la.", List.of());
    }
}
