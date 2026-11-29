package br.com.organizaai.backend;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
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
 * Regressão do bypass de path no {@code AutorizacaoFilter} (hotfix de segurança 3.3.1).
 *
 * <p>O filtro precisa enxergar o mesmo path que o Spring MVC. Paths com %-encoding,
 * {@code ;matrix}, {@code //}, {@code /./} ou {@code /../} devem falhar fechado
 * (400/401) antes de qualquer controller; as rotas públicas normais continuam funcionando.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:filtro_seguranca;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false"
})
@ActiveProfiles("local")
class AutorizacaoFilterSegurancaTests {

    @Value("${local.server.port}")
    int port;

    final HttpClient client = HttpClient.newHttpClient();
    final JsonMapper json = JsonMapper.builder().build();

    record Conta(long id, String token) {
    }

    record Resultado(int status, JsonNode body, String corpo) {
    }

    private Resultado call(String method, String path, Object body, String token) throws Exception {
        return raw(method, "/api" + path, body, token);
    }

    private Resultado raw(String method, String path, Object body, String token) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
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
            response.body());
    }

    private Conta conta() throws Exception {
        String email = UUID.randomUUID() + "@demo.invalid";
        var criada = call("POST", "/usuarios",
            Map.of("nome", "DEMO Segurança", "email", email, "senha", "Senha-atual-2026"), null);
        assertEquals(200, criada.status, "cadastro público deve continuar funcionando");
        var login = call("POST", "/usuarios/login",
            Map.of("email", email, "senha", "Senha-atual-2026"), null);
        assertEquals(200, login.status, "login público deve continuar funcionando");
        return new Conta(login.body.get("id").asLong(), login.body.get("token").asString());
    }

    private void assertBloqueado(Resultado resultado, String contexto) {
        assertTrue(resultado.status == 400 || resultado.status == 401,
            contexto + " deveria falhar fechado (400/401), veio " + resultado.status);
    }

    @Test
    @DisplayName("Segurança — %-encoding no path não burla o filtro")
    void percentEncodingNaoBurla() throws Exception {
        var conta = conta();
        assertBloqueado(raw("GET", "/ap%69/tarefas?usuarioId=" + conta.id, null, null),
            "/ap%69/tarefas sem token");
    }

    @Test
    @DisplayName("Segurança — ;matrix no path não burla o filtro")
    void matrixNaoBurla() throws Exception {
        var conta = conta();
        assertBloqueado(raw("GET", "/api;x/tarefas?usuarioId=" + conta.id, null, null),
            "/api;x/tarefas sem token");
    }

    @Test
    @DisplayName("Segurança — // e segmentos . não burlam o filtro")
    void barrasEPontosNaoBurlam() throws Exception {
        var conta = conta();
        assertBloqueado(raw("GET", "//api/tarefas?usuarioId=" + conta.id, null, null),
            "//api/tarefas");
        assertBloqueado(raw("GET", "/api/./tarefas?usuarioId=" + conta.id, null, null),
            "/api/./tarefas");
        assertBloqueado(raw("GET", "/api/../api/tarefas?usuarioId=" + conta.id, null, null),
            "/api/../api/tarefas");
    }

    @Test
    @DisplayName("Segurança — admin codificado e admin normal com USER → 400/403")
    void adminNaoEscala() throws Exception {
        var conta = conta();
        var codificado = raw("GET", "/api/%61dmin/usuarios", null, conta.token);
        assertTrue(codificado.status == 400 || codificado.status == 403,
            "admin com %-encoding veio " + codificado.status);
        var normal = raw("GET", "/api/admin/usuarios", null, conta.token);
        assertEquals(403, normal.status, "USER não pode acessar o admin");
    }
}
