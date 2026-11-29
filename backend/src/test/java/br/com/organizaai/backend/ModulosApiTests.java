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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * F0-T03 — contrato de {@code GET /api/modulos} com a flag no padrão e bloqueio das rotas
 * financeiras com o módulo desligado.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:modulos_api;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=false"
})
@ActiveProfiles("local")
@Import(FinancasTesteController.class)
class ModulosApiTests {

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
            Map.of("nome", "DEMO Módulos", "email", email, "senha", "Senha-atual-2026"), null);
        assertEquals(200, criada.status, "cadastro público");
        var login = call("POST", "/usuarios/login",
            Map.of("email", email, "senha", "Senha-atual-2026"), null);
        assertEquals(200, login.status, "login público");
        return new Conta(login.body.get("id").asLong(), login.body.get("token").asString());
    }

    @Test
    @DisplayName("RF-02/CA1 — GET /api/modulos anuncia tarefas e financas com a flag no padrão")
    void contratoComFlagDesligada() throws Exception {
        var conta = conta();
        var resultado = call("GET", "/modulos", null, conta.token);

        assertEquals(200, resultado.status);
        String contentType = resultado.header("Content-Type");
        assertNotNull(contentType);
        assertTrue(contentType.startsWith("application/json"), contentType);

        JsonNode body = resultado.body;
        assertNotNull(body);
        assertTrue(body.size() >= 2, "contrato aditivo: tarefas, financas e futuros módulos");
        assertTrue(body.get("tarefas").asBoolean(), "Tarefas é o módulo do núcleo e está sempre habilitado");
        assertFalse(body.get("financas").asBoolean(), "flag padrão desligada");
        assertEquals("no-store", resultado.header("Cache-Control"), "RC-10: módulos não é cacheável");
    }

    @Test
    @DisplayName("CA3 — GET /api/modulos exige sessão válida (401 Problem Details)")
    void modulosExigeSessao() throws Exception {
        var semToken = call("GET", "/modulos", null, null);
        assertProblemDetails(semToken, "NAO_AUTENTICADO");
        assertEquals("Sessão expirada. Entre novamente.", semToken.body.get("message").asString());

        var tokenInvalido = call("GET", "/modulos", null, "token-invalido");
        assertProblemDetails(tokenInvalido, "NAO_AUTENTICADO");
    }

    @Test
    @DisplayName("RF-03/CA4 — rota financeira com a flag desligada responde o mesmo 404 de rota inexistente")
    void rotaFinanceiraBloqueadaComFlagDesligada() throws Exception {
        var conta = conta();
        var resultado = call("GET", "/financas/teste", null, conta.token);

        assertProblemDetails(resultado, "NAO_ENCONTRADO");
        assertEquals("Recurso não encontrado.", resultado.body.get("message").asString());
        assertEquals("/api/financas/teste", resultado.body.get("instance").asString());
        assertEquals("Não encontrado", resultado.body.get("title").asString());

        var raiz = call("GET", "/financas", null, conta.token);
        assertProblemDetails(raiz, "NAO_ENCONTRADO");
        assertEquals("/api/financas", raiz.body.get("instance").asString());
    }

    @Test
    @DisplayName("RC-05/CA4 — 404 da flag é idêntico ao de rota inexistente do ErrosApi, inclusive o Content-Type")
    void bloqueioIndistinguivelDeRotaInexistente() throws Exception {
        var conta = conta();
        var bloqueado = call("GET", "/financas/teste", null, conta.token);
        // Controle FORA de /api/financas: chega ao ErrosApi sem passar pelo FinancasWebConfig.
        var controle = call("GET", "/nao-existe", null, conta.token);

        assertEquals(404, bloqueado.status);
        assertEquals(controle.status, bloqueado.status);
        assertNotNull(controle.body, "corpo do 404 de controle");
        String contentType = bloqueado.header("Content-Type");
        assertEquals("application/problem+json", contentType,
            "404 bloqueado não pode ter charset nem outro media type");
        assertEquals(controle.header("Content-Type"), contentType,
            "Content-Type do bloqueio tem de ser idêntico ao 404 de rota inexistente do ErrosApi");
        for (String campo : List.of("code", "title", "type", "message", "detail")) {
            assertEquals(controle.body.get(campo), bloqueado.body.get(campo), campo);
        }
        assertEquals(404, bloqueado.body.get("status").asInt());
        assertEquals("/api/financas/teste", bloqueado.body.get("instance").asString());
        assertEquals("/api/nao-existe", controle.body.get("instance").asString());
    }

    @Test
    @DisplayName("RC-06 — sem sessão ou com token inválido, a rota financeira responde 401 antes da flag")
    void rotaFinanceiraSemSessaoResponde401() throws Exception {
        var semToken = call("GET", "/financas/teste", null, null);
        assertProblemDetails(semToken, "NAO_AUTENTICADO");

        var tokenInvalido = call("GET", "/financas/teste", null, "token-invalido");
        assertProblemDetails(tokenInvalido, "NAO_AUTENTICADO");
    }

    @Test
    @DisplayName("RF-07/CA-tarefas — GET /api/tarefas continua 200 com a flag desligada")
    void tarefasSemRegressao() throws Exception {
        var conta = conta();
        var resultado = call("GET", "/tarefas?usuarioId=" + conta.id, null, conta.token);
        assertEquals(200, resultado.status);
        assertTrue(resultado.body.isArray());
    }

    private void assertProblemDetails(Resultado resultado, String codeEsperado) {
        assertNotNull(resultado.body, "corpo do erro");
        int status = resultado.body.get("status").asInt();
        assertEquals(resultado.status, status);
        String contentType = resultado.header("Content-Type");
        assertNotNull(contentType, "Content-Type");
        assertTrue(contentType.startsWith("application/problem+json"), contentType);
        assertEquals(codeEsperado, resultado.body.get("code").asString());
        assertFalse(resultado.body.get("message").asString().isBlank());
    }
}
