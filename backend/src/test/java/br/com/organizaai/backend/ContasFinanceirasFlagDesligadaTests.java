package br.com.organizaai.backend;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T01/R7 — com a flag desligada, contas e o 405/415 do guard respondem o mesmo 404 de rota inexistente
 * (RF-12, CA8, RC-07).
 *
 * <p>O guard cobre os handlers mapeados; o {@code ModuloFinancasErrosResolver} cobre o que o
 * {@code RequestMappingHandlerMapping} decide antes do handler (método/mídia). Nenhum dos dois pode devolver
 * {@code Allow}/{@code Accept} nem criar espaço/conta.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:contas_flag_desligada;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=false"
})
@ActiveProfiles("local")
class ContasFinanceirasFlagDesligadaTests {

    @Value("${local.server.port}")
    int port;

    final HttpClient client = HttpClient.newHttpClient();
    final JsonMapper json = JsonMapper.builder().build();

    @Autowired
    JdbcTemplate jdbc;

    record Resultado(int status, JsonNode body, HttpResponse<String> response) {
    }

    record Conta(long id, String token) {
    }

    Resultado chamar(String method, String path, String corpo, String tipoConteudo, String token, String chave)
        throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api" + path))
            .header("Content-Type", tipoConteudo);
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        if (chave != null) {
            builder.header("Idempotency-Key", chave);
        }
        var publisher = corpo == null ? HttpRequest.BodyPublishers.noBody()
            : HttpRequest.BodyPublishers.ofString(corpo);
        var response = client.send(builder.method(method, publisher).build(),
            HttpResponse.BodyHandlers.ofString());
        return new Resultado(response.statusCode(),
            response.body() == null || response.body().isBlank() ? null : json.readTree(response.body()),
            response);
    }

    Resultado call(String method, String path, Object body, String token) throws Exception {
        return chamar(method, path, body == null ? null : json.writeValueAsString(body),
            "application/json", token, null);
    }

    Conta conta() throws Exception {
        String email = UUID.randomUUID() + "@demo.invalid";
        assertEquals(200, call("POST", "/usuarios",
            Map.of("nome", "DEMO Flag", "email", email, "senha", "Senha-atual-2026"), null).status);
        var login = call("POST", "/usuarios/login",
            Map.of("email", email, "senha", "Senha-atual-2026"), null);
        assertEquals(200, login.status);
        return new Conta(login.body.get("id").asLong(), login.body.get("token").asString());
    }

    void assertNaoEncontrado(Resultado resultado, String instancia, String contexto) {
        assertEquals(404, resultado.status, contexto);
        assertEquals("NAO_ENCONTRADO", resultado.body.get("code").asString(), contexto);
        assertEquals("Recurso não encontrado.", resultado.body.get("message").asString(), contexto);
        assertEquals(instancia, resultado.body.get("instance").asString(), contexto);
        assertTrue(resultado.response.headers().firstValue("Content-Type").orElse("")
            .startsWith("application/problem+json"), contexto + ": Content-Type do 404");
        assertTrue(resultado.response.headers().firstValue("Allow").isEmpty(),
            contexto + ": 404 não pode revelar Allow");
        assertTrue(resultado.response.headers().firstValue("Accept").isEmpty(),
            contexto + ": 404 não pode revelar Accept");
    }

    @Test
    @DisplayName("CA8/CA-flag — GET/POST/PUT/DELETE e arquivamento respondem 404 e não criam espaço/conta")
    void rotasDeContasBloqueadas() throws Exception {
        Conta conta = conta();
        String corpo = json.writeValueAsString(Map.of(
            "nome", "Conta bloqueada", "tipo", "CORRENTE", "saldoInicialCentavos", 1,
            "dataSaldoInicial", "2026-11-01"));

        assertNaoEncontrado(call("GET", "/financas/contas", null, conta.token), "/api/financas/contas", "GET");
        assertNaoEncontrado(chamar("POST", "/financas/contas", corpo, "application/json", conta.token,
            UUID.randomUUID().toString()), "/api/financas/contas", "POST");
        assertNaoEncontrado(call("PUT", "/financas/contas/1", Map.of(
            "nome", "x", "tipo", "CORRENTE", "saldoInicialCentavos", 1,
            "dataSaldoInicial", "2026-11-01", "versao", 0), conta.token), "/api/financas/contas/1", "PUT");
        assertNaoEncontrado(call("DELETE", "/financas/contas/1", null, conta.token),
            "/api/financas/contas/1", "DELETE");
        assertNaoEncontrado(call("POST", "/financas/contas/1/arquivar", null, conta.token),
            "/api/financas/contas/1/arquivar", "arquivar");
        assertNaoEncontrado(call("POST", "/financas/contas/1/desarquivar", null, conta.token),
            "/api/financas/contas/1/desarquivar", "desarquivar");

        assertEquals(0, jdbc.queryForObject(
            "select count(*) from espacos where dono_usuario_id = ?", Integer.class, conta.id),
            "o guard roda antes do controller e não cria espaço");
        assertEquals(0, jdbc.queryForObject("select count(*) from contas_financeiras", Integer.class));
    }

    @Test
    @DisplayName("R7 — método não suportado não vaza (404); mídia não JSON é 415 uniforme antes do guard")
    void metodoEMidiaNaoVazamORecurso() throws Exception {
        Conta conta = conta();
        // Rota só GET: POST seria 405 do RequestMappingHandlerMapping (antes do interceptor).
        var metodo = call("POST", "/financas/espaco", Map.of("nome", "x"), conta.token);
        // Mídia errada: 415 da allowlist do AutorizacaoFilter (antes do interceptor e do guard).
        var midia = chamar("POST", "/financas/contas", "{}", "text/plain", conta.token,
            UUID.randomUUID().toString());

        assertNaoEncontrado(metodo, "/api/financas/espaco", "405 com a flag desligada");
        assertEquals(415, midia.status, "mídia não JSON é 415 uniforme antes do guard");
        assertEquals("MIDIA_NAO_SUPORTADA", midia.body.get("code").asString());
        assertEquals("/api/financas/contas", midia.body.get("instance").asString());
        assertNull(midia.body.get("allow"), "nenhum campo de método no corpo do 415");
        assertTrue(midia.body.has("detail"), "Problem Details mantém detail");
    }

    @Test
    @DisplayName("RC-06 — autenticação antes do guard: sem token é 401 mesmo com a flag desligada")
    void semTokenContinua401() throws Exception {
        var resultado = call("GET", "/financas/contas", null, null);

        assertEquals(401, resultado.status);
        assertEquals("NAO_AUTENTICADO", resultado.body.get("code").asString());
    }
}
