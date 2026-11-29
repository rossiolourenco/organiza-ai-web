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
import java.util.Optional;

/**
 * Autentica o Bearer token e coloca o usuário autenticado na requisição (RBAC do núcleo).
 *
 * <p>A ordem é explícita ({@code LOWEST_PRECEDENCE - 1000}) porque o limite de corpo do módulo Finanças
 * ({@code LimiteCorpoFinancasFiltro}, {@code LOWEST_PRECEDENCE - 100}) precisa rodar <b>depois</b> desta
 * autenticação: sem sessão a resposta continua 401 antes de ler qualquer byte do corpo, e a cota só é consumida
 * com identidade. CORS e métricas rodam antes (ordens {@code HIGHEST_PRECEDENCE}/{@code HIGHEST_PRECEDENCE + 10}).</p>
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE - 1000)
public class AutorizacaoFilter extends OncePerRequestFilter {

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

        String informado = request.getParameter("usuarioId");
        if (informado != null && !informado.equals(usuario.getId().toString())) {
            erro(request, response, 403, "SEM_PERMISSAO", "Acesso negado", "Acesso não permitido.");
            return;
        }

        if (path.startsWith("/api/admin/") && (usuario.getPapel() == null || !usuario.getPapel().administrador())) {
            erro(request, response, 403, "SEM_PERMISSAO", "Acesso negado",
                "Acesso administrativo não permitido.");
            return;
        }

        request.setAttribute("usuarioAutenticado", usuario.getId());
        request.setAttribute("papelAutenticado", usuario.getPapel());
        request.setAttribute("emailAutenticado", usuario.getEmail());
        chain.doFilter(request, response);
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
