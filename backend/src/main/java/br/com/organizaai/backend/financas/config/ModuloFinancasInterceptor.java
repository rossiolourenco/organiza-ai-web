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
 * Bloqueia {@code /api/financas/**} com a flag desligada (ADR-0002, RNF-15).
 *
 * <p>Roda como {@link HandlerInterceptor}, depois do {@code AutorizacaoFilter}: sem sessão a resposta
 * continua 401 e, com sessão, o módulo desligado responde o mesmo 404 de rota inexistente — não
 * revela que o módulo existe (RC-05/RC-06).</p>
 */
@Component
public class ModuloFinancasInterceptor implements HandlerInterceptor {

    private final FeatureFlagFinancas flag;
    private final JsonMapper json;

    public ModuloFinancasInterceptor(FeatureFlagFinancas flag, JsonMapper json) {
        this.flag = flag;
        this.json = json;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
        throws IOException {
        if (flag.habilitado()) {
            return true;
        }
        ProblemDetail problema = ProblemasApi.criar(404, "NAO_ENCONTRADO", null,
            "Recurso não encontrado.", request.getRequestURI());
        response.setStatus(404);
        // Sem setCharacterEncoding/getWriter: o Content-Type tem de sair idêntico ao 404 de rota
        // inexistente do ErrosApi (application/problem+json, sem charset). Jackson devolve UTF-8.
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getOutputStream().write(json.writeValueAsBytes(problema));
        return false;
    }
}
