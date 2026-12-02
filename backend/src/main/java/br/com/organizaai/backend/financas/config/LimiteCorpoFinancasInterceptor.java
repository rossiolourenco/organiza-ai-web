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
 * Limite de corpo declarado das requisições de {@code /api/financas/**} (F1-T03, R6/D1).
 *
 * <p>Um JSON de lançamento normal tem poucos KB; 64 KB é folgado para descrição (200) e observação (2000). O
 * limite vale para o corpo <b>declarado</b> ({@code Content-Length}); corpo sem tamanho declarado
 * ({@code Transfer-Encoding: chunked}) é limitado de verdade pelo {@link LimiteCorpoFinancasFiltro}, que drena no
 * máximo 64 KB + 1 e responde o mesmo 413. Roda depois do guard da flag (módulo desligado continua 404) e
 * <b>depois do rate limit</b>: um 413 consume uma escrita da cota, então um cliente não pode floodar o servidor
 * com corpos gigantes sem limite algum (o contador é o mesmo das demais escritas).</p>
 */
@Component
public class LimiteCorpoFinancasInterceptor implements HandlerInterceptor {

    /** 64 KB em bytes; o corpo declarado acima disso é recusado antes do controller. */
    static final int LIMITE_BYTES = 64 * 1024;

    /** Código do Problem Details do 413 (compartilhado com o filtro de chunked). */
    static final String CODIGO = "CORPO_MUITO_GRANDE";

    private static final String TITULO = "Corpo muito grande";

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
        responder413(request, response);
        return false;
    }

    /** Escreve o 413 canônico do módulo (mesmo corpo no limite declarado e no chunked). */
    void responder413(HttpServletRequest request, HttpServletResponse response) throws IOException {
        response.setStatus(413);
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        ProblemDetail problema = ProblemasApi.criar(413, CODIGO, TITULO, MENSAGEM, request.getRequestURI());
        response.getOutputStream().write(json.writeValueAsBytes(problema));
    }

    /**
     * Escreve o 429 canônico do módulo (compartilhado com o filtro de chunked, que também consome a cota).
     *
     * <p>Quando a cota já está esgotada, o corpo grande não pode virar 413 "de graça": a resposta é a mesma do
     * rate limit ({@code MUITAS_REQUISICOES} + {@code Retry-After}), provando que o caminho sem
     * {@code Content-Length} passa pela mesma decisão das demais escritas.</p>
     */
    void responder429(HttpServletRequest request, HttpServletResponse response,
                      LimiteEscritasFinancas.Decisao decisao) throws IOException {
        response.setHeader("Retry-After", Long.toString(decisao.retryAfterSegundos()));
        response.setStatus(429);
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        ProblemDetail problema = ProblemasApi.criar(429, "MUITAS_REQUISICOES", "Muitas requisições",
            "Muitas requisições. Aguarde e tente novamente.", request.getRequestURI());
        response.getOutputStream().write(json.writeValueAsBytes(problema));
    }
}
