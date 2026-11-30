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
 * F1-T04/R7 — com a flag desligada, transferências respondem o mesmo 404 de rota inexistente (CA-flag/ADR-0011).
 *
 * <p>O guard cobre os handlers mapeados; o {@code ModuloFinancasErrosResolver} cobre método/mídia não suportados.
 * Nenhum caminho pode criar espaço nem revelar a rota; sem token continua 401.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:transferencias_flag_desligada;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=false"
})
@ActiveProfiles("local")
class TransferenciasFlagDesligadaTests {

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
            Map.of("nome", "DEMO Flag Transferências", "email", email, "senha", "Senha-atual-2026"), null).status);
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
    @DisplayName("CA-flag — POST/PUT/DELETE e método errado respondem 404 e não criam espaço")
    void rotasDeTransferenciasBloqueadas() throws Exception {
        Conta conta = conta();
        String corpo = json.writeValueAsString(Map.of(
            "contaOrigemId", 1, "contaDestinoId", 2, "valorCentavos", 1,
            "data", "2026-12-05", "descricao", "Bloqueada"));
        String edicao = json.writeValueAsString(Map.of(
            "contaOrigemId", 1, "contaDestinoId", 2, "valorCentavos", 1,
            "data", "2026-12-05", "descricao", "Bloqueada", "versao", 0));

        assertNaoEncontrado(chamar("POST", "/financas/transferencias", corpo, "application/json", conta.token,
            UUID.randomUUID().toString()), "/api/financas/transferencias", "POST");
        assertNaoEncontrado(chamar("PUT", "/financas/transferencias/7b0d1e2a-4c3f-4a55-9b7e-2f8c1d0a6e44",
            edicao, "application/json", conta.token, null),
            "/api/financas/transferencias/7b0d1e2a-4c3f-4a55-9b7e-2f8c1d0a6e44", "PUT");
        assertNaoEncontrado(call("DELETE", "/financas/transferencias/7b0d1e2a-4c3f-4a55-9b7e-2f8c1d0a6e44",
            null, conta.token), "/api/financas/transferencias/7b0d1e2a-4c3f-4a55-9b7e-2f8c1d0a6e44", "DELETE");
        assertNaoEncontrado(call("PATCH", "/financas/transferencias", Map.of(), conta.token),
            "/api/financas/transferencias", "405");

        assertEquals(0, jdbc.queryForObject(
            "select count(*) from espacos where dono_usuario_id = ?", Integer.class, conta.id),
            "o guard roda antes do controller e não cria espaço");
        assertEquals(0, jdbc.queryForObject("select count(*) from lancamentos", Integer.class));
    }

    @Test
    @DisplayName("RC-06 — autenticação antes do guard: sem token é 401 mesmo com a flag desligada")
    void semTokenContinua401() throws Exception {
        var resultado = call("POST", "/financas/transferencias", Map.of(
            "contaOrigemId", 1, "contaDestinoId", 2, "valorCentavos", 1,
            "data", "2026-12-05", "descricao", "Sem token"), null);
        assertEquals(401, resultado.status);
        assertEquals("NAO_AUTENTICADO", resultado.body.get("code").asString());
    }
}
