package br.com.organizaai.backend.config;

import br.com.organizaai.backend.model.Usuario;
import br.com.organizaai.backend.repository.UsuarioRepository;
import br.com.organizaai.backend.service.SessaoService;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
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
 * <p><b>Escritas com corpo só aceitam {@code application/json} (415):</b> depois da autenticação/autorização e
 * antes do controller, {@code POST}/{@code PUT}/{@code PATCH}/{@code DELETE} sob {@code /api/**} que declaram corpo
 * ({@code Content-Length > 0} ou {@code Transfer-Encoding}) precisam de {@code Content-Type: application/json}
 * (base antes do {@code ;}, sem diferenciar caixa). Qualquer outra mídia — {@code application/x-www-form-urlencoded},
 * {@code multipart/form-data}, {@code text/plain}, cabeçalho ausente ou malformado — recebe {@code 415} Problem
 * Details sem ler o corpo. Sem essa regra, form/multipart virariam parâmetro de {@code @RequestParam}: o filtro só
 * vê a query string e um usuário autenticado poderia enviar {@code usuarioId} de outra conta no corpo (IDOR em
 * rotas legadas como {@code POST /api/tarefas/{id}/restaurar}). A decisão é uma allowlist de propósito: listar
 * tipos proibidos deixaria escapar um valor malformado como {@code application/x-www-form-urlencoded;=x}, que o
 * Tomcat normaliza e parseia mas {@code MediaType.parseMediaType} rejeita. JSON (inclusive {@code charset} e
 * {@code chunked}) e escritas sem corpo seguem normais; a importação multipart da F3-T04 precisará de carve-out
 * explícito (rota com {@code consumes} próprio e sem {@code @RequestParam} de usuário).</p>
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE - 1000)
public class AutorizacaoFilter extends OncePerRequestFilter {

    /** Métodos que mudam estado; só eles podem carregar {@code usuarioId} em formulário. */
    private static final Set<String> ESCRITAS = Set.of("POST", "PUT", "PATCH", "DELETE");

    /** Mensagem única do 415 de mídia (mesmo texto do handler MVC, a API só aceita JSON). */
    static final String MENSAGEM_MIDIA = "Envie o conteúdo como application/json.";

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
        if (!path.startsWith("/api/") || request.getMethod().equals("OPTIONS")) {
            chain.doFilter(request, response);
            return;
        }
        if (publico) {
            // Cadastro/login também são JSON: a allowlist vale antes do controller, sem exigir autenticação.
            if (recusarMidia(request, response)) {
                return;
            }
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

        // Depois da autenticação/autorização (401/403 continuam primeiro) e antes do controller: escrita com corpo
        // que não seja JSON é recusada pelo cabeçalho, sem ler o corpo. Isso fecha o IDOR de `@RequestParam
        // usuarioId` no corpo (o filtro só vê a query string) e não deixa o container parsear form/multipart.
        if (recusarMidia(request, response)) {
            return;
        }

        request.setAttribute("usuarioAutenticado", usuario.getId());
        request.setAttribute("papelAutenticado", usuario.getPapel());
        request.setAttribute("emailAutenticado", usuario.getEmail());
        chain.doFilter(request, response);
    }

    /**
     * {@code true} quando a requisição é uma escrita com corpo cuja mídia não é JSON.
     *
     * <p>A decisão usa só o método e os cabeçalhos {@code Content-Length}/{@code Transfer-Encoding}/
     * {@code Content-Type} — nunca lê o corpo. A base do {@code Content-Type} é o texto antes do primeiro
     * {@code ;}, com {@code trim} e minúsculas; <b>não</b> se usa {@code MediaType.parseMediaType}, porque um valor
     * malformado como {@code application/x-www-form-urlencoded;=x} lança exceção e escaparia da regra, enquanto o
     * Tomcat o normaliza e parseia o corpo.</p>
     */
    static boolean midiaDeEscritaNaoSuportada(String metodo, String contentLength,
                                              String transferEncoding, String tipoConteudo) {
        return escritaComCorpo(metodo, contentLength, transferEncoding) && !midiaJson(tipoConteudo);
    }

    /**
     * {@code true} quando o método muda estado e a requisição declara corpo.
     *
     * <p>Corpo declarado = {@code Content-Length > 0} ou {@code Transfer-Encoding} presente. Escritas sem corpo
     * (a maioria dos {@code DELETE}) continuam permitidas. Um {@code Content-Length} ilegível conta como corpo
     * (fail closed): a exigência de JSON é inofensiva e o container decide o 400.</p>
     */
    static boolean escritaComCorpo(String metodo, String contentLength, String transferEncoding) {
        if (metodo == null || !ESCRITAS.contains(metodo.toUpperCase(Locale.ROOT))) {
            return false;
        }
        if (transferEncoding != null && !transferEncoding.isBlank()) {
            return true;
        }
        if (contentLength == null || contentLength.isBlank()) {
            return false;
        }
        try {
            return Long.parseLong(contentLength.trim()) > 0;
        } catch (NumberFormatException ilegivel) {
            return true;
        }
    }

    /** Comparação da base do {@code Content-Type} com {@code application/json}, sem diferenciar caixa. */
    static boolean midiaJson(String tipoConteudo) {
        if (tipoConteudo == null) {
            return false;
        }
        int separador = tipoConteudo.indexOf(';');
        String base = (separador < 0 ? tipoConteudo : tipoConteudo.substring(0, separador))
            .trim().toLowerCase(Locale.ROOT);
        return MediaType.APPLICATION_JSON_VALUE.equals(base);
    }

    /** Responde o 415 da allowlist (sem ler o corpo); {@code Accept} mantém o contrato do handler MVC. */
    private boolean recusarMidia(HttpServletRequest request, HttpServletResponse response) throws IOException {
        if (!midiaDeEscritaNaoSuportada(request.getMethod(), request.getHeader("Content-Length"),
            request.getHeader("Transfer-Encoding"), request.getContentType())) {
            return false;
        }
        response.setHeader("Accept", MediaType.APPLICATION_JSON_VALUE);
        erro(request, response, 415, "MIDIA_NAO_SUPORTADA", "Mídia não suportada", MENSAGEM_MIDIA);
        return true;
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
