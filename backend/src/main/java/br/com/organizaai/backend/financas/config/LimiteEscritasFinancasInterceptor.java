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
import java.util.Locale;
import java.util.Set;

/**
 * Rate limit das escritas de {@code /api/financas/**} (DD-02, R6).
 *
 * <p>Roda depois do {@code AutorizacaoFilter} e do guard da flag: sem sessão a resposta é 401 e com o módulo
 * desligado é 404, antes de qualquer contagem. Só métodos de escrita (POST/PUT/PATCH/DELETE) consomem cota;
 * GET/HEAD/OPTIONS passam direto. Ao exceder, responde 429 Problem Details {@code MUITAS_REQUISICOES} com
 * {@code Retry-After} em segundos — o mesmo corpo canônico do projeto (ADR-0007), sem detalhe interno.</p>
 */
@Component
public class LimiteEscritasFinancasInterceptor implements HandlerInterceptor {

    /** Métodos que não alteram estado e não entram no limite (DD-02: "leituras não entram"). */
    private static final Set<String> LEITURAS = Set.of("GET", "HEAD", "OPTIONS");

    private final LimiteEscritasFinancas limite;
    private final JsonMapper json;

    public LimiteEscritasFinancasInterceptor(LimiteEscritasFinancas limite, JsonMapper json) {
        this.limite = limite;
        this.json = json;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
        throws IOException {
        String metodo = request.getMethod() == null ? "" : request.getMethod().toUpperCase(Locale.ROOT);
        if (LEITURAS.contains(metodo)) {
            return true;
        }
        Object autenticado = request.getAttribute("usuarioAutenticado");
        if (!(autenticado instanceof Long usuarioId)) {
            // Sem identidade não há cota a consumir; o controller/filtro devolve 401.
            return true;
        }
        LimiteEscritasFinancas.Decisao decisao = limite.registrar(usuarioId);
        if (decisao.permitido()) {
            return true;
        }
        response.setHeader("Retry-After", Long.toString(decisao.retryAfterSegundos()));
        response.setStatus(429);
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        ProblemDetail problema = ProblemasApi.criar(429, "MUITAS_REQUISICOES", "Muitas requisições",
            "Muitas requisições. Aguarde e tente novamente.", request.getRequestURI());
        response.getOutputStream().write(json.writeValueAsBytes(problema));
        return false;
    }
}
