package br.com.organizaai.backend.financas.config;

import br.com.organizaai.backend.config.ProblemasApi;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;

/**
 * Limite de corpo das requisições de {@code /api/financas/**} (F1-T03, R6/D1).
 *
 * <p>Um JSON de lançamento normal tem poucos KB; 64 KB é folgado para descrição (200) e observação (2000). O
 * limite vale para o corpo <b>declarado</b> ({@code Content-Length}); um cliente que use
 * {@code Transfer-Encoding: chunked} fica limitado pelas constraints do parser (tamanho de string/número) e
 * pelos tamanhos de campo — residual baixo registrado no threat model. Roda depois do guard da flag (módulo
 * desligado continua 404) e antes do rate limit (um 413 não consome cota), como o rate limit, é um
 * {@code HandlerInterceptor} do módulo e não altera nenhuma rota existente.</p>
 */
@Component
public class LimiteCorpoFinancasInterceptor implements HandlerInterceptor {

    /** 64 KB em bytes; o corpo declarado acima disso é recusado antes do controller/rate limit. */
    static final int LIMITE_BYTES = 64 * 1024;

    private static final String MENSAGEM =
        "O corpo da requisição excede o limite de " + (LIMITE_BYTES / 1024) + " KB.";

    private final JsonMapper json;

    public LimiteCorpoFinancasInterceptor(JsonMapper json) {
        this.json = json;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
        throws IOException {
        if (request.getContentLengthLong() <= LIMITE_BYTES) {
            return true;
        }
        response.setStatus(413);
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        ProblemDetail problema = ProblemasApi.criar(413, "CORPO_MUITO_GRANDE", "Corpo muito grande",
            MENSAGEM, request.getRequestURI());
        response.getOutputStream().write(json.writeValueAsBytes(problema));
        return false;
    }
}
