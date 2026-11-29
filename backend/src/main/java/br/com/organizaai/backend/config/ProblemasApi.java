package br.com.organizaai.backend.config;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.net.URI;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Ponto único de construção dos erros da API no formato Problem Details (RFC 9457, ADR-0007).
 * Mantém {@code message} igual a {@code detail} para os clientes atuais (web e app 3.3.1).
 */
public final class ProblemasApi {

    public static final String BASE_TYPE = "https://organizaai.evox.net.br/erros/";

    private static final Map<Integer, String> CODIGOS = Map.ofEntries(
        Map.entry(400, "REQUISICAO_INVALIDA"),
        Map.entry(401, "NAO_AUTENTICADO"),
        Map.entry(403, "SEM_PERMISSAO"),
        Map.entry(404, "NAO_ENCONTRADO"),
        Map.entry(405, "METODO_NAO_PERMITIDO"),
        Map.entry(409, "CONFLITO"),
        Map.entry(415, "MIDIA_NAO_SUPORTADA"),
        Map.entry(422, "REGRA_DE_NEGOCIO"),
        Map.entry(429, "MUITAS_TENTATIVAS")
    );

    private static final Map<String, String> TITULOS = Map.ofEntries(
        Map.entry("DADOS_INVALIDOS", "Dados inválidos"),
        Map.entry("REQUISICAO_INVALIDA", "Requisição inválida"),
        Map.entry("NAO_AUTENTICADO", "Não autenticado"),
        Map.entry("CREDENCIAIS_INVALIDAS", "Credenciais inválidas"),
        Map.entry("SEM_PERMISSAO", "Acesso negado"),
        Map.entry("CONTA_INDISPONIVEL", "Conta indisponível"),
        Map.entry("NAO_ENCONTRADO", "Não encontrado"),
        Map.entry("METODO_NAO_PERMITIDO", "Método não permitido"),
        Map.entry("CONFLITO", "Conflito"),
        Map.entry("MIDIA_NAO_SUPORTADA", "Mídia não suportada"),
        Map.entry("REGRA_DE_NEGOCIO", "Regra de negócio"),
        Map.entry("MUITAS_TENTATIVAS", "Muitas tentativas"),
        Map.entry("ERRO_INTERNO", "Erro interno"),
        Map.entry("ERRO_HTTP", "Erro")
    );

    private ProblemasApi() {
    }

    public record CampoErro(String campo, String mensagem) {
    }

    public static ProblemDetail criar(int status, String codigo, String mensagem) {
        return criar(status, codigo, null, mensagem);
    }

    public static ProblemDetail criar(int status, String codigo, String titulo, String mensagem) {
        return criar(status, codigo, titulo, mensagem, instanceAtual());
    }

    public static ProblemDetail criar(int status, String codigo, String titulo, String mensagem, String instance) {
        ProblemDetail problema = ProblemDetail.forStatus(status);
        problema.setType(URI.create(BASE_TYPE + slug(codigo)));
        problema.setTitle(titulo == null || titulo.isBlank() ? titulo(codigo, status) : titulo);
        problema.setDetail(mensagem);
        if (instance != null && !instance.isBlank()) {
            problema.setInstance(URI.create(instance));
        }
        problema.setProperty("message", mensagem);
        problema.setProperty("code", codigo);
        return problema;
    }

    public static void adicionarCampos(ProblemDetail problema, List<CampoErro> campos) {
        if (campos == null || campos.isEmpty()) {
            return;
        }
        List<CampoErro> ordenados = new ArrayList<>(campos);
        ordenados.sort(Comparator.comparing(CampoErro::campo).thenComparing(CampoErro::mensagem));
        problema.setProperty("errors", List.copyOf(ordenados));
    }

    public static void adicionarCorrelacao(ProblemDetail problema, String correlacao) {
        if (correlacao != null && !correlacao.isBlank()) {
            problema.setProperty("correlationId", correlacao);
        }
    }

    public static ResponseEntity<ProblemDetail> resposta(ProblemDetail problema) {
        return resposta(problema, null);
    }

    public static ResponseEntity<ProblemDetail> resposta(ProblemDetail problema, HttpHeaders headers) {
        var construtor = ResponseEntity.status(problema.getStatus())
            .contentType(MediaType.APPLICATION_PROBLEM_JSON);
        if (headers != null) {
            construtor.headers(headers);
        }
        return construtor.body(problema);
    }

    public static String codigoPadrao(int status) {
        if (status >= 500) {
            return "ERRO_INTERNO";
        }
        return CODIGOS.getOrDefault(status, "ERRO_HTTP");
    }

    public static String titulo(String codigo, int status) {
        String titulo = TITULOS.get(codigo);
        return titulo == null ? TITULOS.getOrDefault(codigoPadrao(status), "Erro") : titulo;
    }

    public static String instanceAtual() {
        HttpServletRequest request = request();
        return request == null ? null : request.getRequestURI();
    }

    private static String slug(String codigo) {
        return codigo.toLowerCase(Locale.ROOT).replace('_', '-');
    }

    private static HttpServletRequest request() {
        var attributes = RequestContextHolder.getRequestAttributes();
        return attributes instanceof ServletRequestAttributes servlet ? servlet.getRequest() : null;
    }
}
