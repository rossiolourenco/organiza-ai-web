package br.com.organizaai.backend.financas.dominio;

import java.util.List;

/**
 * Perda de atualização evitada pelo controle otimista (RN-103, F1-T01).
 *
 * <p>O cliente enviou uma {@code versao} que já não é a atual (outra sessão gravou primeiro) ou perdeu a corrida
 * de duas transações no {@code @Version}. A resposta é 409 e o cliente deve recarregar o registro antes de tentar
 * de novo — nunca sobrescrever em silêncio. O construtor sem mensagem mantém o texto das contas/categorias; o
 * construtor com mensagem permite o texto do recurso (lançamento).</p>
 */
public class ConflitoConcorrenciaException extends ErroDominio {

    public ConflitoConcorrenciaException() {
        this("A conta foi alterada por outra sessão. Recarregue e tente novamente.");
    }

    public ConflitoConcorrenciaException(String mensagem) {
        super("CONFLITO_CONCORRENCIA", 409, "Conflito de concorrência", mensagem, List.of());
    }
}
