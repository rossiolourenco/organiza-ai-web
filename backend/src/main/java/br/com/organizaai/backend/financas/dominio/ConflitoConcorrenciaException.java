package br.com.organizaai.backend.financas.dominio;

import java.util.List;

/**
 * Perda de atualização evitada pelo controle otimista (RN-103, F1-T01).
 *
 * <p>O cliente enviou uma {@code versao} que já não é a atual (outra sessão gravou primeiro) ou perdeu a corrida
 * de duas transações no {@code @Version}. A resposta é 409 e o cliente deve recarregar a conta antes de tentar
 * de novo — nunca sobrescrever em silêncio.</p>
 */
public class ConflitoConcorrenciaException extends ErroDominio {

    public ConflitoConcorrenciaException() {
        super("CONFLITO_CONCORRENCIA", 409, "Conflito de concorrência",
            "A conta foi alterada por outra sessão. Recarregue e tente novamente.", List.of());
    }
}
