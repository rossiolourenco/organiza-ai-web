package br.com.organizaai.backend;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * A3/R6 — o 413 de corpo {@code chunked} consulta a mesma cota das escritas.
 *
 * <p>Com o limite em 1: o primeiro corpo grande sem {@code Content-Length} consome a única escrita e recebe 413;
 * o segundo já chega com a cota esgotada e recebe 429 {@code MUITAS_REQUISICOES} + {@code Retry-After} (não um
 * 413 "de graça"); uma escrita pequena seguinte continua 429. Prova que o caminho do filtro não conta duas vezes
 * nem fura o rate limit.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:limite_chunked_cota;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=true",
    "app.financas.limite-escritas-por-minuto=1"
})
@ActiveProfiles("local")
@Sql(scripts = "/financas/v008-h2.sql")
class LimiteCorpoChunkedCotaTests {

    @Value("${local.server.port}")
    int port;

    final HttpClient client = HttpClient.newHttpClient();
    final JsonMapper json = JsonMapper.builder().build();

    record Resultado(int status, JsonNode body, HttpResponse<String> response) {
    }

    record Conta(long id, String token) {
    }

    Resultado chamar(String method, String path, String corpo, boolean declarado, String token,
                     String chave) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api" + path))
            .header("Content-Type", "application/json");
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        if (chave != null) {
            builder.header("Idempotency-Key", chave);
        }
        var publisher = corpo == null ? HttpRequest.BodyPublishers.noBody()
            : declarado ? HttpRequest.BodyPublishers.ofString(corpo)
            : HttpRequest.BodyPublishers.ofInputStream(
                () -> new ByteArrayInputStream(corpo.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        var response = client.send(builder.method(method, publisher).build(),
            HttpResponse.BodyHandlers.ofString());
        return new Resultado(response.statusCode(),
            response.body() == null || response.body().isBlank() ? null : json.readTree(response.body()),
            response);
    }

    Resultado chunked(String corpo, Conta conta) throws Exception {
        return chamar("POST", "/financas/lancamentos", corpo, false, conta.token, UUID.randomUUID().toString());
    }

    Conta conta() throws Exception {
        String email = UUID.randomUUID() + "@demo.invalid";
        assertEquals(200, chamar("POST", "/usuarios",
            json.writeValueAsString(Map.of("nome", "DEMO Chunked", "email", email,
                "senha", "Senha-atual-2026")), true, null, null).status);
        var login = chamar("POST", "/usuarios/login",
            json.writeValueAsString(Map.of("email", email, "senha", "Senha-atual-2026")), true, null, null);
        assertEquals(200, login.status);
        return new Conta(login.body.get("id").asLong(), login.body.get("token").asString());
    }

    @Test
    @DisplayName("A3/R6 — 1º chunked grande é 413, o 2º é 429 e a escrita pequena continua 429")
    void chunkedConsultaACota() throws Exception {
        Conta conta = conta();
        String gigante = "{\"tipo\":\"DESPESA\",\"descricao\":\"Chunked\",\"valorCentavos\":1,"
            + "\"data\":\"2026-11-29\",\"contaId\":1,\"categoriaId\":1,\"observacao\":\""
            + "x".repeat(70 * 1024) + "\"}";

        var primeiro = chunked(gigante, conta);
        assertEquals(413, primeiro.status, primeiro.body == null ? "" : primeiro.body.toString());
        assertEquals("CORPO_MUITO_GRANDE", primeiro.body.get("code").asString());

        var segundo = chunked(gigante, conta);
        assertEquals(429, segundo.status, segundo.body == null ? "" : segundo.body.toString());
        assertEquals("MUITAS_REQUISICOES", segundo.body.get("code").asString());
        assertFalse(segundo.response.headers().firstValue("Retry-After").orElse("").isBlank(),
            "429 do chunked com Retry-After");

        var pequena = chamar("POST", "/financas/contas", json.writeValueAsString(Map.of(
            "nome", "Escrita pequena", "tipo", "CORRENTE", "saldoInicialCentavos", 0,
            "dataSaldoInicial", "2026-11-01")), true, conta.token, UUID.randomUUID().toString());
        assertEquals(429, pequena.status, "a cota segue esgotada para qualquer escrita");
        assertEquals("MUITAS_REQUISICOES", pequena.body.get("code").asString());
    }
}
