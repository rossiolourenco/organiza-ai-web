package br.com.organizaai.backend.config;

import br.com.organizaai.backend.model.Usuario;
import br.com.organizaai.backend.repository.UsuarioRepository;
import br.com.organizaai.backend.service.SessaoService;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UrlPathHelper;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Autentica o Bearer token e coloca o usuário autenticado na requisição (RBAC do núcleo).
 *
 * <p>A ordem é explícita ({@code LOWEST_PRECEDENCE - 1000}) porque o limite de corpo do módulo Finanças
 * ({@code LimiteCorpoFinancasFiltro}, {@code LOWEST_PRECEDENCE - 100}) precisa rodar <b>depois</b> desta
 * autenticação: sem sessão a resposta continua 401 antes de ler qualquer byte do corpo, e a cota só é consumida
 * com identidade. CORS e métricas rodam antes (ordens {@code HIGHEST_PRECEDENCE}/{@code HIGHEST_PRECEDENCE + 10}).</p>
 *
 * <p><b>Corpo:</b> este filtro nunca usa {@code getParameter}. O {@code FormContentFilter} do Spring está
 * desligado ({@code spring.mvc.formcontent.filter.enabled=false}) e o parâmetro legado {@code usuarioId} é lido
 * só da query string por {@link #usuarioIdDaQuery(String)} — um PUT/PATCH de formulário sem token não drena o
 * corpo antes do 401 (DoS pré-autenticação).</p>
 *
 * <p><b>Escritas de formulário são recusadas (415):</b> depois da autenticação/autorização e antes do controller,
 * {@code POST}/{@code PUT}/{@code PATCH}/{@code DELETE} com {@code application/x-www-form-urlencoded} recebem
 * {@code 415} Problem Details sem ler o corpo. Sem essa regra, um corpo de formulário viraria parâmetro de
 * {@code @RequestParam}: o filtro só vê a query string e um usuário autenticado poderia enviar
 * {@code usuarioId} de outra conta no corpo (IDOR em rotas legadas como
 * {@code POST /api/tarefas/{id}/restaurar}). A API usa JSON; {@code multipart} e leituras seguem normais.</p>
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE - 1000)
public class AutorizacaoFilter extends OncePerRequestFilter {

    /** Métodos que mudam estado; só eles podem carregar {@code usuarioId} em formulário. */
    private static final Set<String> ESCRITAS = Set.of("POST", "PUT", "PATCH", "DELETE");

    /** Mensagem única do 415 de formulário (a API não usa {@code form-urlencoded}). */
    static final String MENSAGEM_FORMULARIO = "A API usa application/json.";

    /**
     * Normaliza o path como o Spring MVC (decodifica %-encoding e remove {@code ;matrix}).
     * A decisão de autorização não pode usar o {@code getRequestURI()} bruto: o roteamento
     * do MVC usa o path decodificado, e a divergência permitia bypass (bypass corrigido em 2026-11-28).
     */
    private static final UrlPathHelper CAMINHO = new UrlPathHelper();

    private final SessaoService sessoes;
    private final UsuarioRepository usuarios;
    private final JsonMapper json;

    public AutorizacaoFilter(SessaoService sessoes, UsuarioRepository usuarios, JsonMapper json) {
        this.sessoes = sessoes;
        this.usuarios = usuarios;
        this.json = json;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        proteger(response);
        String bruto = request.getRequestURI();
        String path;
        try {
            path = CAMINHO.getPathWithinApplication(request);
        } catch (IllegalArgumentException e) {
            erro(request, response, 400, "REQUISICAO_INVALIDA", "Requisição inválida",
                "Requisição inválida.");
            return;
        }
        if ((bruto.startsWith("/api/") || path.startsWith("/api/")) && caminhoSuspeito(bruto)) {
            erro(request, response, 400, "REQUISICAO_INVALIDA", "Requisição inválida",
                "Requisição inválida.");
            return;
        }
        boolean publico = request.getMethod().equals("POST")
            && (path.equals("/api/usuarios") || path.equals("/api/usuarios/login"));
        if (!path.startsWith("/api/") || publico || request.getMethod().equals("OPTIONS")) {
            chain.doFilter(request, response);
            return;
        }

        String header = request.getHeader("Authorization");
        String token = header != null && header.startsWith("Bearer ") ? header.substring(7) : null;
        Optional<Long> usuarioId = sessoes.autenticar(token);
        if (usuarioId.isEmpty()) {
            erro(request, response, 401, "NAO_AUTENTICADO", "Não autenticado",
                "Sessão expirada. Entre novamente.");
            return;
        }

        Optional<Usuario> encontrado = usuarios.findById(usuarioId.get());
        if (encontrado.isEmpty() || encontrado.get().getStatus()
            != br.com.organizaai.backend.model.StatusConta.ATIVO) {
            erro(request, response, 403, "CONTA_INDISPONIVEL", "Conta indisponível",
                "Conta indisponível. Procure um administrador.");
            return;
        }
        Usuario usuario = encontrado.get();

        String informado = usuarioIdDaQuery(request.getQueryString());
        if (informado != null && !informado.equals(usuario.getId().toString())) {
            erro(request, response, 403, "SEM_PERMISSAO", "Acesso negado", "Acesso não permitido.");
            return;
        }

        if (path.startsWith("/api/admin/") && (usuario.getPapel() == null || !usuario.getPapel().administrador())) {
            erro(request, response, 403, "SEM_PERMISSAO", "Acesso negado",
                "Acesso administrativo não permitido.");
            return;
        }

        // Depois da autenticação/autorização (401/403 continuam primeiro) e antes do controller: formulário em
        // escrita é recusado pelo cabeçalho, sem ler o corpo. Isso fecha o IDOR de `@RequestParam usuarioId` no
        // corpo (o filtro só vê a query string) e não deixa o container parsear o formulário.
        if (escritaComFormulario(request.getMethod(), request.getContentType())) {
            erro(request, response, 415, "MIDIA_NAO_SUPORTADA", "Mídia não suportada", MENSAGEM_FORMULARIO);
            return;
        }

        request.setAttribute("usuarioAutenticado", usuario.getId());
        request.setAttribute("papelAutenticado", usuario.getPapel());
        request.setAttribute("emailAutenticado", usuario.getEmail());
        chain.doFilter(request, response);
    }

    /**
     * {@code true} quando a requisição é uma escrita com corpo de formulário.
     *
     * <p>A decisão usa só o método e o cabeçalho {@code Content-Type} — nunca lê o corpo. O tipo é comparado sem
     * os parâmetros ({@code charset}) e sem diferenciar caixa; um {@code Content-Type} inválido não é tratado aqui
     * (o MVC responde o 415 normal).</p>
     */
    static boolean escritaComFormulario(String metodo, String tipoConteudo) {
        if (metodo == null || tipoConteudo == null || tipoConteudo.isBlank()
            || !ESCRITAS.contains(metodo.toUpperCase(Locale.ROOT))) {
            return false;
        }
        try {
            return MediaType.APPLICATION_FORM_URLENCODED
                .isCompatibleWith(MediaType.parseMediaType(tipoConteudo));
        } catch (InvalidMediaTypeException invalido) {
            return false;
        }
    }

    /**
     * Lê o primeiro {@code usuarioId} da query string sem usar {@code getParameter}.
     *
     * <p>{@code getParameter} (e o {@code FormContentFilter} que o alimenta em PUT/PATCH) pode disparar a leitura
     * e a cópia do corpo {@code application/x-www-form-urlencoded} — antes da autenticação (401) e do limite de
     * 64 KB (413), o que seria um DoS pré-autenticação. A API não usa formulários; o parâmetro legado de
     * compatibilidade continua sendo honrado somente na query string. A decodificação é a mesma do container
     * ({@code %XX} e {@code +} como espaço) e, como {@code getParameter}, vale a primeira ocorrência. Falha de
     * decodificação devolve o texto bruto (não casa com o id e resulta em 403, fail closed).
     */
    static String usuarioIdDaQuery(String query) {
        if (query == null || query.isEmpty()) {
            return null;
        }
        for (String parte : query.split("&", -1)) {
            int igual = parte.indexOf('=');
            String nome = igual < 0 ? parte : parte.substring(0, igual);
            if (!"usuarioId".equals(decodificar(nome))) {
                continue;
            }
            return decodificar(igual < 0 ? "" : parte.substring(igual + 1));
        }
        return null;
    }

    private static String decodificar(String texto) {
        try {
            return URLDecoder.decode(texto, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException falha) {
            return texto;
        }
    }

    /** Falha fechada para paths que o MVC normalizaria de forma diferente do filtro. */
    private static boolean caminhoSuspeito(String path) {
        return path.indexOf('%') >= 0
            || path.indexOf(';') >= 0
            || path.indexOf('\\') >= 0
            || path.contains("//")
            || path.contains("/./")
            || path.contains("/../")
            || path.endsWith("/.")
            || path.endsWith("/..");
    }

    private void proteger(HttpServletResponse response) {
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setHeader("X-Frame-Options", "DENY");
        response.setHeader("Referrer-Policy", "no-referrer");
        response.setHeader("Permissions-Policy", "camera=(), microphone=(), geolocation=()");
        // A API só devolve JSON; negar qualquer carregamento reduz superfície de XSS.
        response.setHeader("Content-Security-Policy", "default-src 'none'; frame-ancestors 'none'");
        response.setHeader("Cache-Control", "no-store");
    }

    private void erro(HttpServletRequest request, HttpServletResponse response, int status,
                      String codigo, String titulo, String mensagem) throws IOException {
        ProblemDetail problema = ProblemasApi.criar(status, codigo, titulo, mensagem,
            request.getRequestURI());
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write(json.writeValueAsString(problema));
    }
}
