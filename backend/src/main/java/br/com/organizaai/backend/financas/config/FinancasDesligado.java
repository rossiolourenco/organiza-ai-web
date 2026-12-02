package br.com.organizaai.backend.financas.config;

import br.com.organizaai.backend.config.ProblemasApi;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;

/**
 * Resposta do módulo desligado: o mesmo 404 de rota inexistente, em Problem Details (F0-T03, R7).
 *
 * <p>Ponto único usado pelo guard de handlers ({@link ModuloFinancasInterceptor}) e pelo resolver de 405/415
 * ({@link ModuloFinancasErrosResolver}) — corpo e {@code Content-Type} têm de ser idênticos aos do
 * {@code ErrosApi}, e duplicar a montagem era a forma mais fácil de divergirem. Não revela que o módulo existe:
 * sem {@code Allow}/{@code Accept}, sem detalhe interno (RC-05/RC-06 do threat model).</p>
 */
@Component
public class FinancasDesligado {

    static final String PREFIXO = "/api/financas";

    private final FeatureFlagFinancas flag;
    private final JsonMapper json;

    public FinancasDesligado(FeatureFlagFinancas flag, JsonMapper json) {
        this.flag = flag;
        this.json = json;
    }

    /** {@code true} quando o módulo está desligado (o guard tem de bloquear). */
    public boolean bloqueado() {
        return !flag.habilitado();
    }

    /** {@code true} para {@code /api/financas} e qualquer subcaminho (a raiz também é do módulo). */
    public boolean ehRotaFinanceira(HttpServletRequest request) {
        String uri = request == null ? null : request.getRequestURI();
        return uri != null && (uri.equals(PREFIXO) || uri.startsWith(PREFIXO + "/"));
    }

    /**
     * Escreve o 404 idêntico ao de rota inexistente.
     *
     * <p>Sem {@code setCharacterEncoding}/{@code getWriter}: o {@code Content-Type} tem de sair como
     * {@code application/problem+json} sem charset, igual ao do {@code ErrosApi}. O Jackson devolve UTF-8.</p>
     */
    public void escrever404(HttpServletRequest request, HttpServletResponse response) throws IOException {
        ProblemDetail problema = ProblemasApi.criar(404, "NAO_ENCONTRADO", null,
            "Recurso não encontrado.", request.getRequestURI());
        response.setStatus(404);
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getOutputStream().write(json.writeValueAsBytes(problema));
    }
}
