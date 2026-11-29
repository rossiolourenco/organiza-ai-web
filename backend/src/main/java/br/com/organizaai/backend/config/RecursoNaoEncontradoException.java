package br.com.organizaai.backend.config;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * 404 padrão dos recursos do núcleo (Tarefas, Categorias e Hábitos). O {@link ErrosApi}
 * converte em Problem Details com {@code code=NAO_ENCONTRADO}; a mensagem é a mesma que o
 * app já exibe no 404.
 */
public class RecursoNaoEncontradoException extends ResponseStatusException {

    public static final String MENSAGEM = "Registro não encontrado. Atualize a lista.";

    public RecursoNaoEncontradoException() {
        super(HttpStatus.NOT_FOUND, MENSAGEM);
    }
}
