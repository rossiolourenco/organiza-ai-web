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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T05/F1-T08 CA-flag — com a flag desligada, {@code /api/financas/saldos} e
 * {@code /api/financas/resumo} respondem o mesmo 404 de rota inexistente, inclusive no método errado, e não
 * criam espaço (ADR-0011, R7).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:saldos_flag_desligada;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=false"
})
@ActiveProfiles("local")
class SaldosFinanceirosFlagDesligadaTests {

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

    Resultado call(String method, String path, Object body, String token) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api" + path))
            .header("Content-Type", "application/json");
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        var publisher = body == null ? HttpRequest.BodyPublishers.noBody()
            : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body));
        var response = client.send(builder.method(method, publisher).build(),
            HttpResponse.BodyHandlers.ofString());
        return new Resultado(response.statusCode(),
            response.body() == null || response.body().isBlank() ? null : json.readTree(response.body()),
            response);
    }

    Conta conta() throws Exception {
        String email = UUID.randomUUID() + "@demo.invalid";
        assertEquals(200, call("POST", "/usuarios",
            Map.of("nome", "DEMO Flag Saldos", "email", email, "senha", "Senha-atual-2026"), null).status);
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
    @DisplayName("CA-flag — GET e método errado em /saldos respondem 404 e não criam espaço")
    void rotasDeSaldosBloqueadas() throws Exception {
        Conta conta = conta();

        assertNaoEncontrado(call("GET", "/financas/saldos", null, conta.token),
            "/api/financas/saldos", "GET");
        assertNaoEncontrado(call("GET", "/financas/saldos?data=2026-12-31&incluirArquivadas=true", null,
            conta.token), "/api/financas/saldos", "GET com query");
        // Rota só GET: POST seria 405 do RequestMappingHandlerMapping (antes do interceptor).
        assertNaoEncontrado(call("POST", "/financas/saldos", Map.of("data", "2026-12-31"), conta.token),
            "/api/financas/saldos", "POST");

        assertEquals(0, jdbc.queryForObject(
            "select count(*) from espacos where dono_usuario_id = ?", Integer.class, conta.id),
            "o guard roda antes do controller e não cria espaço");
    }

    @Test
    @DisplayName("F1-T08/CA-flag — /resumo responde o mesmo 404 e não cria espaço")
    void rotaDeResumoBloqueada() throws Exception {
        Conta conta = conta();

        assertNaoEncontrado(call("GET", "/financas/resumo", null, conta.token),
            "/api/financas/resumo", "GET");
        assertNaoEncontrado(call("POST", "/financas/resumo", Map.of(), conta.token),
            "/api/financas/resumo", "POST");

        assertEquals(0, jdbc.queryForObject(
            "select count(*) from espacos where dono_usuario_id = ?", Integer.class, conta.id),
            "o guard roda antes do controller e não cria espaço");
    }

    @Test
    @DisplayName("RC-06 — autenticação antes do guard: sem token é 401 mesmo com a flag desligada")
    void semTokenContinua401() throws Exception {
        var resultado = call("GET", "/financas/saldos", null, null);

        assertEquals(401, resultado.status);
        assertEquals("NAO_AUTENTICADO", resultado.body.get("code").asString());
    }
}
