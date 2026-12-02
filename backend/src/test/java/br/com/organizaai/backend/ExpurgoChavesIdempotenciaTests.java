package br.com.organizaai.backend;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * F1-T01/R9 — expurgo de {@code chaves_idempotencia} com mais de 24 h no contexto do espaço (RN-100).
 *
 * <p>Roda junto da próxima criação do espaço (mesma transação): o espaço que continua escrevendo não acumula
 * resposta financeira antiga, e a chave de outro espaço não é tocada. O corte é de 24 h; uma chave recente
 * permanece (é o mínimo de retenção da RN-100).</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:expurgo_chaves;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=true"
})
@ActiveProfiles("local")
@Sql(scripts = "/financas/v008-h2.sql")
class ExpurgoChavesIdempotenciaTests {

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

    Resultado call(String method, String path, Object body, String token, String chave) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api" + path))
            .header("Content-Type", "application/json");
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        if (chave != null) {
            builder.header("Idempotency-Key", chave);
        }
        var response = client.send(builder.method(method, body == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(),
            HttpResponse.BodyHandlers.ofString());
        return new Resultado(response.statusCode(),
            response.body() == null || response.body().isBlank() ? null : json.readTree(response.body()),
            response);
    }

    Conta conta() throws Exception {
        String email = UUID.randomUUID() + "@demo.invalid";
        assertEquals(200, call("POST", "/usuarios",
            Map.of("nome", "DEMO Expurgo", "email", email, "senha", "Senha-atual-2026"), null, null).status);
        var login = call("POST", "/usuarios/login",
            Map.of("email", email, "senha", "Senha-atual-2026"), null, null);
        assertEquals(200, login.status);
        return new Conta(login.body.get("id").asLong(), login.body.get("token").asString());
    }

    long espaco(Conta conta) throws Exception {
        var resultado = call("GET", "/financas/espaco", null, conta.token, null);
        assertEquals(200, resultado.status);
        return resultado.body.get("id").asLong();
    }

    Resultado criar(Conta conta, String nome) throws Exception {
        return call("POST", "/financas/contas", Map.of(
            "nome", nome, "tipo", "CORRENTE", "saldoInicialCentavos", 1000,
            "dataSaldoInicial", "2026-11-01"), conta.token, UUID.randomUUID().toString());
    }

    void inserirChave(long espacoId, String chave, int horasAtras) {
        jdbc.update("insert into chaves_idempotencia (espaco_id, chave, hash_requisicao, resposta, criado_em)"
                + " values (?, ?, ?, ?, ?)",
            espacoId, chave, "a".repeat(64), "{\"status\":201,\"corpo\":null}",
            Timestamp.from(Instant.now().minus(horasAtras, ChronoUnit.HOURS)));
    }

    int chaves(long espacoId) {
        return jdbc.queryForObject("select count(*) from chaves_idempotencia where espaco_id = ?",
            Integer.class, espacoId);
    }

    int chave(long espacoId, String nome) {
        return jdbc.queryForObject(
            "select count(*) from chaves_idempotencia where espaco_id = ? and chave = ?",
            Integer.class, espacoId, nome);
    }

    @Test
    @DisplayName("R9/RN-100 — chave com 25 h sai na próxima criação do espaço; recente e de outro espaço ficam")
    void expurgaAntigasNoContextoDoEspaco() throws Exception {
        Conta a = conta();
        Conta b = conta();
        assertEquals(201, criar(a, "Primeira conta").status);
        long espacoA = espaco(a);
        long espacoB = espaco(b);
        assertEquals(1, chaves(espacoA));

        inserirChave(espacoA, "antiga-a", 25);
        inserirChave(espacoA, "recente-a", 2);
        inserirChave(espacoB, "antiga-b", 25);

        assertEquals(201, criar(a, "Segunda conta").status, "a nova chave dispara o expurgo do espaço");

        assertEquals(0, chave(espacoA, "antiga-a"), "chave de 25 h do próprio espaço removida");
        assertEquals(1, chave(espacoA, "recente-a"), "chave recente permanece (mínimo de 24 h da RN-100)");
        assertEquals(3, chaves(espacoA),
            "recente + as duas chaves das criações desta sessão permanecem");
        assertEquals(1, chave(espacoB, "antiga-b"), "o expurgo de A não toca no espaço de B");
    }
}
