package br.com.organizaai.backend.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/** Extrai metadados de rede sem confiar em cabeçalhos arbitrários além do proxy local. */
@Component
public class RequisicaoInfo {

    /**
     * Tamanho máximo do IP gravado na trilha: `auditoria_financeira.ip` é `VARCHAR(45)` (maior IPv6 textual).
     * Cortar aqui evita erro de coluna na primeira escrita da trilha (o núcleo usa colunas de 64).
     */
    private static final int LIMITE_IP = 45;

    private static final String ATRIBUTO_CORRELACAO = "correlacao";
    private static final Pattern UUID_VALIDO = Pattern.compile(
        "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

    public String ip() {
        HttpServletRequest request = request();
        if (request == null) return null;
        String encaminhado = request.getHeader("X-Forwarded-For");
        if (encaminhado != null && !encaminhado.isBlank()) {
            return recortar(encaminhado.split(",")[0].trim(), LIMITE_IP);
        }
        return recortar(request.getRemoteAddr(), LIMITE_IP);
    }

    public String userAgent() {
        HttpServletRequest request = request();
        return request == null ? null : recortar(request.getHeader("User-Agent"), 255);
    }

    public String correlacao() {
        HttpServletRequest request = request();
        if (request == null) {
            return UUID.randomUUID().toString();
        }
        Object cache = request.getAttribute(ATRIBUTO_CORRELACAO);
        if (cache instanceof String valor) {
            return valor;
        }
        String header = request.getHeader("X-Correlation-Id");
        String id = header != null && UUID_VALIDO.matcher(header.trim()).matches()
            ? header.trim().toLowerCase(Locale.ROOT)
            : UUID.randomUUID().toString();
        request.setAttribute(ATRIBUTO_CORRELACAO, id);
        return id;
    }

    public String metodo() {
        HttpServletRequest request = request();
        return request == null ? null : request.getMethod();
    }

    private HttpServletRequest request() {
        var attributes = RequestContextHolder.getRequestAttributes();
        return attributes instanceof ServletRequestAttributes servlet ? servlet.getRequest() : null;
    }

    public static String recortar(String valor, int limite) {
        if (valor == null) return null;
        String limpo = valor.replaceAll("[\\r\\n\\t]", " ").trim();
        return limpo.length() <= limite ? limpo : limpo.substring(0, limite);
    }
}
