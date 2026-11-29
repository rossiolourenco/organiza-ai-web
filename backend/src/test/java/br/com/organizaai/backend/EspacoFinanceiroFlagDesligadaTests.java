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

import static org.junit.jupiter.api.Assertions.*;

/**
 * F0-T05 — {@code GET /api/financas/espaco} com a flag desligada: o guard da F0-T03 responde 404 e nenhum
 * espaço é criado (RF-06, CA5, CA-flag).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:espaco_api_flag_desligada;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=false"
})
@ActiveProfiles("local")
class EspacoFinanceiroFlagDesligadaTests {

    @Value("${local.server.port}")
    int port;

    final HttpClient client = HttpClient.newHttpClient();
    final JsonMapper json = JsonMapper.builder().build();

    @Autowired
    JdbcTemplate jdbc;

    record Resultado(int status, JsonNode body, HttpResponse<String> response) {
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

    String token() throws Exception {
        String email = UUID.randomUUID() + "@demo.invalid";
        assertEquals(200, call("POST", "/usuarios",
            Map.of("nome", "DEMO Flag Desligada", "email", email, "senha", "Senha-atual-2026"), null).status);
        var login = call("POST", "/usuarios/login",
            Map.of("email", email, "senha", "Senha-atual-2026"), null);
        assertEquals(200, login.status);
        return login.body.get("token").asString();
    }

    @Test
    @DisplayName("RF-06/CA5 — flag desligada responde 404 NAO_ENCONTRADO e não cria espaço")
    void rotaBloqueadaComFlagDesligada() throws Exception {
        String token = token();

        var resultado = call("GET", "/financas/espaco", null, token);

        assertEquals(404, resultado.status, "módulo desligado é indistinguível de rota inexistente");
        assertEquals("NAO_ENCONTRADO", resultado.body.get("code").asString());
        assertEquals("Recurso não encontrado.", resultado.body.get("message").asString());
        assertEquals("/api/financas/espaco", resultado.body.get("instance").asString());
        assertTrue(resultado.response.headers().firstValue("Content-Type").orElse("")
            .startsWith("application/problem+json"));
        assertEquals(0, jdbc.queryForObject("select count(*) from espacos", Integer.class),
            "o guard roda antes do controller e não cria espaço");
    }

    @Test
    @DisplayName("RC-06 — a autenticação vem antes do guard: sem token a resposta é 401")
    void semTokenResponde401MesmoComFlagDesligada() throws Exception {
        var resultado = call("GET", "/financas/espaco", null, null);

        assertEquals(401, resultado.status);
        assertEquals("NAO_AUTENTICADO", resultado.body.get("code").asString());
    }
}
