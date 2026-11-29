package br.com.organizaai.backend;

import br.com.organizaai.testes.FinancasTesteController;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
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

/** F0-T03 — contrato de {@code GET /api/modulos} e das rotas financeiras com a flag ligada. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:modulos_flag_ligada;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=true"
})
@ActiveProfiles("local")
@Import(FinancasTesteController.class)
class ModulosComFlagLigadaTests {

    @Value("${local.server.port}")
    int port;

    final HttpClient client = HttpClient.newHttpClient();
    final JsonMapper json = JsonMapper.builder().build();

    record Resultado(int status, JsonNode body, HttpResponse<String> response) {
        String header(String nome) {
            return response.headers().firstValue(nome).orElse(null);
        }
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
            : HttpRequest.BodyPublishers.ofString(body instanceof String texto ? texto
                : json.writeValueAsString(body));
        var response = client.send(builder.method(method, publisher).build(),
            HttpResponse.BodyHandlers.ofString());
        return new Resultado(response.statusCode(),
            response.body() == null || response.body().isBlank() ? null : json.readTree(response.body()),
            response);
    }

    Conta conta() throws Exception {
        String email = UUID.randomUUID() + "@demo.invalid";
        var criada = call("POST", "/usuarios",
            Map.of("nome", "DEMO Flag Ligada", "email", email, "senha", "Senha-atual-2026"), null);
        assertEquals(200, criada.status, "cadastro público");
        var login = call("POST", "/usuarios/login",
            Map.of("email", email, "senha", "Senha-atual-2026"), null);
        assertEquals(200, login.status, "login público");
        return new Conta(login.body.get("id").asLong(), login.body.get("token").asString());
    }

    @Test
    @DisplayName("RF-01/RF-02/CA2 — com a flag ligada, GET /api/modulos anuncia financas=true")
    void contratoComFlagLigada() throws Exception {
        var conta = conta();
        var resultado = call("GET", "/modulos", null, conta.token);

        assertEquals(200, resultado.status);
        assertNotNull(resultado.body);
        assertTrue(resultado.body.size() >= 2, "contrato aditivo");
        assertTrue(resultado.body.get("tarefas").asBoolean());
        assertTrue(resultado.body.get("financas").asBoolean());
    }

    @Test
    @DisplayName("RF-04/CA5 — com a flag ligada, a rota financeira chega ao controller")
    void rotaFinanceiraLiberadaComFlagLigada() throws Exception {
        var conta = conta();
        var resultado = call("GET", "/financas/teste", null, conta.token);

        assertEquals(200, resultado.status);
        assertNotNull(resultado.body);
        assertTrue(resultado.body.get("ok").asBoolean());

        var raiz = call("GET", "/financas", null, conta.token);
        assertEquals(200, raiz.status);
        assertTrue(raiz.body.get("ok").asBoolean());
    }
}
