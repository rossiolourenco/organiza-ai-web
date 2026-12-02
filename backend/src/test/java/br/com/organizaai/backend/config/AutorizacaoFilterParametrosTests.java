package br.com.organizaai.backend.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A2/RF-13 — leitura do parâmetro legado {@code usuarioId} sem {@code getParameter}.
 *
 * <p>O {@code AutorizacaoFilter} não pode tocar em {@code getParameter}: em PUT/PATCH de formulário o container
 * leria/copiaria o corpo antes do 401. A leitura manual da query string precisa continuar barrando a
 * impersonação, inclusive com %-encoding, {@code +} e parâmetros repetidos (o container devolve o primeiro).</p>
 *
 * <p>Depois do IDOR do corpo (F1-T03, verificação final), escritas com corpo só aceitam {@code application/json}:
 * form, multipart, {@code text/plain}, cabeçalho ausente e valor malformado são 415 — a decisão é só
 * método/cabeçalhos, sem ler o corpo. A allowlist evita o furo do {@code parseMediaType} em
 * {@code application/x-www-form-urlencoded;=x}.</p>
 */
class AutorizacaoFilterParametrosTests {

    @Test
    @DisplayName("A2 — lê o primeiro usuarioId da query string")
    void leOPrimeiroUsuarioId() {
        assertEquals("7", AutorizacaoFilter.usuarioIdDaQuery("usuarioId=7"));
        assertEquals("7", AutorizacaoFilter.usuarioIdDaQuery("a=1&usuarioId=7&b=2"));
        assertEquals("7", AutorizacaoFilter.usuarioIdDaQuery("usuarioId=7&usuarioId=8"),
            "getParameter também devolve a primeira ocorrência");
        assertEquals("", AutorizacaoFilter.usuarioIdDaQuery("usuarioId="));
        assertEquals("", AutorizacaoFilter.usuarioIdDaQuery("usuarioId"));
    }

    @Test
    @DisplayName("A2 — %-encoding e '+' são decodificados como no container (não burlam a comparação)")
    void decodificaComoOContainer() {
        assertEquals("7", AutorizacaoFilter.usuarioIdDaQuery("%75suarioId=%37"));
        assertEquals("1 2", AutorizacaoFilter.usuarioIdDaQuery("usuarioId=1+2"));
        assertEquals("1&x=2", AutorizacaoFilter.usuarioIdDaQuery("usuarioId=1%26x%3D2"));
    }

    @Test
    @DisplayName("A2 — ausência de usuarioId não é impersonação")
    void semUsuarioId() {
        assertNull(AutorizacaoFilter.usuarioIdDaQuery(null));
        assertNull(AutorizacaoFilter.usuarioIdDaQuery(""));
        assertNull(AutorizacaoFilter.usuarioIdDaQuery("outro=7"));
        assertNull(AutorizacaoFilter.usuarioIdDaQuery("usuarioIdOutro=7"));
        assertNull(AutorizacaoFilter.usuarioIdDaQuery("xusuarioId=7"));
    }

    @Test
    @DisplayName("A2 — %-encoding inválido devolve o texto bruto (fail closed: não casa com o id)")
    void encodingInvalidoFalhaFechado() {
        assertEquals("%zz", AutorizacaoFilter.usuarioIdDaQuery("usuarioId=%zz"));
    }

    @Test
    @DisplayName("A2/IDOR — escrita com corpo só aceita application/json (allowlist)")
    void escritaComCorpoSoAceitaJson() {
        // Form, multipart, texto, ausente e malformado: todos recusados sem parseMediaType.
        assertTrue(AutorizacaoFilter.midiaDeEscritaNaoSuportada(
            "POST", "1", null, "application/x-www-form-urlencoded"));
        assertTrue(AutorizacaoFilter.midiaDeEscritaNaoSuportada(
            "POST", "1", null, "multipart/form-data; boundary=x"),
            "multipart também popula @RequestParam quando o container parseia as partes");
        assertTrue(AutorizacaoFilter.midiaDeEscritaNaoSuportada(
            "POST", "1", null, "application/x-www-form-urlencoded;=x"),
            "valor malformado não pode escapar da regra (o Tomcat normaliza e parseia)");
        assertTrue(AutorizacaoFilter.midiaDeEscritaNaoSuportada("POST", "1", null, "text/plain"));
        assertTrue(AutorizacaoFilter.midiaDeEscritaNaoSuportada("POST", "1", null, null));
        assertTrue(AutorizacaoFilter.midiaDeEscritaNaoSuportada(
            "PUT", null, "chunked", "application/x-www-form-urlencoded"));
        assertTrue(AutorizacaoFilter.midiaDeEscritaNaoSuportada(
            "PATCH", "1", null, "Application/X-WWW-Form-Urlencoded; charset=UTF-8"));
        assertTrue(AutorizacaoFilter.midiaDeEscritaNaoSuportada(
            "DELETE", "1", null, "multipart/form-data; boundary=x"));

        // JSON continua idêntico, com charset, caixa e chunked.
        assertFalse(AutorizacaoFilter.midiaDeEscritaNaoSuportada("POST", "1", null, "application/json"));
        assertFalse(AutorizacaoFilter.midiaDeEscritaNaoSuportada(
            "POST", "1", null, "Application/JSON; charset=UTF-8"));
        assertFalse(AutorizacaoFilter.midiaDeEscritaNaoSuportada(
            "POST", null, "chunked", "application/json"));

        // Escritas sem corpo continuam permitidas (DELETE normal) e leituras não são afetadas.
        assertFalse(AutorizacaoFilter.midiaDeEscritaNaoSuportada(
            "DELETE", null, null, "application/x-www-form-urlencoded"));
        assertFalse(AutorizacaoFilter.midiaDeEscritaNaoSuportada(
            "DELETE", "0", null, "text/plain"));
        assertFalse(AutorizacaoFilter.midiaDeEscritaNaoSuportada(
            "GET", "1", null, "application/x-www-form-urlencoded"));
        assertFalse(AutorizacaoFilter.midiaDeEscritaNaoSuportada("HEAD", null, "chunked", "text/plain"));
    }

    @Test
    @DisplayName("A2 — corpo declarado: Content-Length/Transfer-Encoding decidem sem ler o corpo")
    void corpoDeclarado() {
        assertTrue(AutorizacaoFilter.escritaComCorpo("POST", "1", null));
        assertTrue(AutorizacaoFilter.escritaComCorpo("put", "0", "chunked"),
            "Transfer-Encoding presente vence Content-Length 0");
        assertTrue(AutorizacaoFilter.escritaComCorpo("PATCH", "abc", null),
            "Content-Length ilegível conta como corpo (fail closed)");
        assertFalse(AutorizacaoFilter.escritaComCorpo("POST", "0", null));
        assertFalse(AutorizacaoFilter.escritaComCorpo("DELETE", null, null));
        assertFalse(AutorizacaoFilter.escritaComCorpo("DELETE", " ", " "));
        assertFalse(AutorizacaoFilter.escritaComCorpo("GET", "10", null));
        assertFalse(AutorizacaoFilter.escritaComCorpo(null, "10", "chunked"));
    }

    @Test
    @DisplayName("A2 — base do Content-Type é comparada sem parâmetros e sem caixa")
    void baseDaMidia() {
        assertTrue(AutorizacaoFilter.midiaJson("application/json"));
        assertTrue(AutorizacaoFilter.midiaJson("APPLICATION/JSON"));
        assertTrue(AutorizacaoFilter.midiaJson(" application/json ; charset=UTF-8 "));
        assertFalse(AutorizacaoFilter.midiaJson("application/json-patch+json"));
        assertFalse(AutorizacaoFilter.midiaJson("application/x-www-form-urlencoded"));
        assertFalse(AutorizacaoFilter.midiaJson("multipart/form-data; boundary=x"));
        assertFalse(AutorizacaoFilter.midiaJson(null));
        assertFalse(AutorizacaoFilter.midiaJson(" "));
        assertFalse(AutorizacaoFilter.midiaJson("formulário inválido"));
    }
}
