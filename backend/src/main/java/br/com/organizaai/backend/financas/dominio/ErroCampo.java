package br.com.organizaai.backend.financas.dominio;

/** Campo de um erro de domínio, serializado como {@code {"campo","mensagem"}} no Problem Details. */
public record ErroCampo(String campo, String mensagem) {

    public ErroCampo {
        if (campo == null || campo.isBlank()) {
            throw new IllegalStateException("campo obrigatório");
        }
        if (mensagem == null || mensagem.isBlank()) {
            throw new IllegalStateException("mensagem obrigatória");
        }
    }
}
