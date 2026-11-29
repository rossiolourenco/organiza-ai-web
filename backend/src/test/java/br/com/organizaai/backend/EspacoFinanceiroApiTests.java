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
 * F0-T05 — {@code GET /api/financas/espaco}: criação automática idempotente do espaço pessoal e cobertura
 * do espaço na exclusão de conta (ADR-0005).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:espaco_api;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=true"
})
@ActiveProfiles("local")
class EspacoFinanceiroApiTests {

    @Value("${local.server.port}")
    int port;

    final HttpClient client = HttpClient.newHttpClient();
    final JsonMapper json = JsonMapper.builder().build();

    @Autowired
    JdbcTemplate jdbc;

    record Resultado(int status, JsonNode body, HttpResponse<String> response) {
    }

    record Conta(long id, String email, String token) {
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
        var criada = call("POST", "/usuarios",
            Map.of("nome", "DEMO Espaço", "email", email, "senha", "Senha-atual-2026"), null);
        assertEquals(200, criada.status, "cadastro público");
        var login = call("POST", "/usuarios/login",
            Map.of("email", email, "senha", "Senha-atual-2026"), null);
        assertEquals(200, login.status, "login público");
        return new Conta(login.body.get("id").asLong(), email, login.body.get("token").asString());
    }

    int espacosDe(long usuarioId) {
        return jdbc.queryForObject("select count(*) from espacos where dono_usuario_id = ?",
            Integer.class, usuarioId);
    }

    int vinculosDe(long usuarioId) {
        return jdbc.queryForObject("select count(*) from espaco_membros where usuario_id = ?",
            Integer.class, usuarioId);
    }

    @Test
    @DisplayName("RF-03/RF-05/CA1 — primeiro acesso cria exatamente um espaço pessoal com vínculo DONO")
    void primeiroAcessoCriaEspacoPessoal() throws Exception {
        var conta = conta();

        var resultado = call("GET", "/financas/espaco", null, conta.token);

        assertEquals(200, resultado.status, "primeiro acesso ao módulo");
        assertEquals("application/json", resultado.response.headers().firstValue("Content-Type").orElse(""));
        assertTrue(resultado.body.get("id").asLong() > 0);
        assertEquals("Espaço pessoal", resultado.body.get("nome").asString());
        assertEquals("BRL", resultado.body.get("moedaPadrao").asString());
        assertEquals("America/Sao_Paulo", resultado.body.get("fuso").asString());
        assertEquals(1, resultado.body.get("diaInicioMes").asInt());
        assertFalse(resultado.body.has("donoUsuarioId"), "o dono é sempre o usuário autenticado");

        assertEquals(1, espacosDe(conta.id), "um único espaço");
        assertEquals(1, vinculosDe(conta.id), "um único vínculo");
        assertEquals("DONO", jdbc.queryForObject(
            "select papel from espaco_membros where usuario_id = ?", String.class, conta.id));
    }

    @Test
    @DisplayName("RF-04/CA2 — chamadas seguintes devolvem o mesmo espaço e não duplicam linhas")
    void segundaChamadaNaoDuplica() throws Exception {
        var conta = conta();
        long primeiro = call("GET", "/financas/espaco", null, conta.token).body.get("id").asLong();

        var segundo = call("GET", "/financas/espaco", null, conta.token);

        assertEquals(200, segundo.status);
        assertEquals(primeiro, segundo.body.get("id").asLong(), "mesmo espaço");
        assertEquals(1, espacosDe(conta.id));
        assertEquals(1, vinculosDe(conta.id));
    }

    @Test
    @DisplayName("RF-05/RF-08/CA4 — cada usuário recebe o próprio espaço; nenhum vê o do outro")
    void usuariosDiferentesRecebemEspacosDiferentes() throws Exception {
        var a = conta();
        var b = conta();

        long espacoA = call("GET", "/financas/espaco", null, a.token).body.get("id").asLong();
        long espacoB = call("GET", "/financas/espaco", null, b.token).body.get("id").asLong();

        assertNotEquals(espacoA, espacoB);
        assertEquals(1, espacosDe(a.id));
        assertEquals(1, espacosDe(b.id));
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from espaco_membros where espaco_id = ? and usuario_id = ?",
            Integer.class, espacoA, b.id), "o outro usuário não tem vínculo no espaço alheio");
    }

    @Test
    @DisplayName("CA6 — sem sessão a rota responde 401 e não cria espaço")
    void semSessaoNaoCriaEspaco() throws Exception {
        int antes = jdbc.queryForObject("select count(*) from espacos", Integer.class);

        var resultado = call("GET", "/financas/espaco", null, null);

        assertEquals(401, resultado.status);
        assertEquals("NAO_AUTENTICADO", resultado.body.get("code").asString());
        assertEquals(antes, jdbc.queryForObject("select count(*) from espacos", Integer.class),
            "nenhum espaço criado sem autenticação");
    }

    @Test
    @DisplayName("RF-07/CA7 — exclusão de conta remove o espaço pessoal e os vínculos, sem afetar outro usuário")
    void exclusaoDeContaRemoveEspacoPessoal() throws Exception {
        var a = conta();
        var b = conta();
        long espacoA = call("GET", "/financas/espaco", null, a.token).body.get("id").asLong();
        long espacoB = call("GET", "/financas/espaco", null, b.token).body.get("id").asLong();

        var exclusao = call("DELETE", "/usuarios/conta", Map.of("senha", "Senha-atual-2026"), a.token);

        assertEquals(204, exclusao.status);
        assertNull(exclusao.body, "contrato da exclusão de conta sem corpo (inalterado)");
        assertEquals(0, espacosDe(a.id), "espaço pessoal removido");
        assertEquals(0, vinculosDe(a.id), "vínculos removidos");
        assertEquals(0, jdbc.queryForObject("select count(*) from espacos where id = ?",
            Integer.class, espacoA));
        assertEquals(0, jdbc.queryForObject("select count(*) from usuarios where id = ?",
            Integer.class, a.id));

        assertEquals(1, espacosDe(b.id), "o espaço do outro usuário continua");
        assertEquals(1, jdbc.queryForObject("select count(*) from espacos where id = ?",
            Integer.class, espacoB));
        assertEquals(200, call("GET", "/financas/espaco", null, b.token).status);
    }

    @Test
    @DisplayName("RF-07/CA8 — exclusão de conta de quem nunca acessou Finanças continua 204 (regressão)")
    void exclusaoDeContaSemEspacoContinua204() throws Exception {
        var a = conta();

        var exclusao = call("DELETE", "/usuarios/conta", Map.of("senha", "Senha-atual-2026"), a.token);

        assertEquals(204, exclusao.status);
        assertEquals(0, espacosDe(a.id));
    }
}
