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

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T01/DD-02 — rate limit das escritas por HTTP (429 Problem Details + {@code Retry-After}, leituras fora do
 * limite, cota por conta).
 *
 * <p>Contexto com limite baixo (3/min) para não gerar 60 requisições: o valor padrão de produção (60) é do
 * {@code application.properties} e o algoritmo está em {@code LimiteEscritasFinancasTests}.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:limite_escritas_api;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=true",
    "app.financas.limite-escritas-por-minuto=3"
})
@ActiveProfiles("local")
@Sql(scripts = "/financas/v008-h2.sql")
class LimiteEscritasFinanceirasApiTests {

    @Value("${local.server.port}")
    int port;

    @Autowired
    JdbcTemplate jdbc;

    final HttpClient client = HttpClient.newHttpClient();
    final JsonMapper json = JsonMapper.builder().build();

    record Resultado(int status, JsonNode body, HttpResponse<String> response) {
    }

    record Conta(long id, String token) {
    }

    Resultado chamar(String method, String path, String corpo, String token, String chave) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api" + path))
            .header("Content-Type", "application/json");
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        if (chave != null) {
            builder.header("Idempotency-Key", chave);
        }
        var response = client.send(builder.method(method, corpo == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(corpo)).build(),
            HttpResponse.BodyHandlers.ofString());
        return new Resultado(response.statusCode(),
            response.body() == null || response.body().isBlank() ? null : json.readTree(response.body()),
            response);
    }

    Resultado call(String method, String path, Object body, String token, String chave) throws Exception {
        return chamar(method, path, body == null ? null : json.writeValueAsString(body), token, chave);
    }

    /** Requisição {@code application/x-www-form-urlencoded}; sem {@code Content-Length} quando pedido (chunked). */
    Resultado form(String method, String path, String corpo, String token, boolean comTamanho) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api" + path))
            .header("Content-Type", "application/x-www-form-urlencoded");
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        var publisher = comTamanho
            ? HttpRequest.BodyPublishers.ofString(corpo)
            : HttpRequest.BodyPublishers.ofInputStream(
                () -> new ByteArrayInputStream(corpo.getBytes(StandardCharsets.UTF_8)));
        var response = client.send(builder.method(method, publisher).build(),
            HttpResponse.BodyHandlers.ofString());
        return new Resultado(response.statusCode(),
            response.body() == null || response.body().isBlank() ? null : json.readTree(response.body()),
            response);
    }

    Conta conta() throws Exception {
        String email = UUID.randomUUID() + "@demo.invalid";
        assertEquals(200, call("POST", "/usuarios",
            Map.of("nome", "DEMO Limite", "email", email, "senha", "Senha-atual-2026"), null, null).status);
        var login = call("POST", "/usuarios/login",
            Map.of("email", email, "senha", "Senha-atual-2026"), null, null);
        assertEquals(200, login.status);
        return new Conta(login.body.get("id").asLong(), login.body.get("token").asString());
    }

    Resultado criar(Conta conta, String nome) throws Exception {
        return call("POST", "/financas/contas", Map.of(
            "nome", nome, "tipo", "CORRENTE", "saldoInicialCentavos", 1000,
            "dataSaldoInicial", "2026-11-01"), conta.token, UUID.randomUUID().toString());
    }

    Resultado criarCategoria(Conta conta, String nome) throws Exception {
        return call("POST", "/financas/categorias", Map.of(
            "nome", nome, "natureza", "DESPESA"), conta.token, UUID.randomUUID().toString());
    }

    @Test
    @DisplayName("DD-02 — 61ª escrita (aqui a 4ª) recebe 429 MUITAS_REQUISICOES com Retry-After; GET não consome")
    void escritaAcimaDoLimiteRecebe429() throws Exception {
        Conta conta = conta();
        var criada = criar(conta, "Conta do limite");
        long id = criada.body.get("id").asLong();

        assertEquals(201, criada.status);
        assertEquals(200, call("POST", "/financas/contas/" + id + "/arquivar", null, conta.token, null).status);
        assertEquals(200, call("POST", "/financas/contas/" + id + "/desarquivar", null, conta.token,
            null).status);

        var bloqueada = call("PUT", "/financas/contas/" + id, Map.of(
            "nome", "Quarta escrita", "tipo", "CORRENTE", "saldoInicialCentavos", 1,
            "dataSaldoInicial", "2026-11-01", "versao", 2), conta.token, null);

        assertEquals(429, bloqueada.status);
        assertEquals("MUITAS_REQUISICOES", bloqueada.body.get("code").asString());
        assertEquals("Muitas requisições", bloqueada.body.get("title").asString());
        assertTrue(bloqueada.response.headers().firstValue("Content-Type").orElse("")
            .startsWith("application/problem+json"));
        String retryAfter = bloqueada.response.headers().firstValue("Retry-After").orElse("");
        assertFalse(retryAfter.isBlank(), "Retry-After obrigatório no 429");
        long segundos = Long.parseLong(retryAfter);
        assertTrue(segundos >= 1 && segundos <= 60, "Retry-After dentro da janela: " + segundos);
        assertEquals("Conta do limite", jdbc.queryForObject(
            "select nome from contas_financeiras where id = ?", String.class, id),
            "a escrita bloqueada não alterou a conta");

        // Leituras não entram no limite: várias seguidas continuam 200.
        for (int leitura = 0; leitura < 5; leitura++) {
            assertEquals(200, call("GET", "/financas/contas", null, conta.token, null).status);
        }
    }

    @Test
    @DisplayName("DD-02/F1-T02 — escritas de categoria contam no mesmo limite; GET não consome")
    void escritasDeCategoriaContamNoLimite() throws Exception {
        Conta conta = conta();
        assertEquals(200, call("GET", "/financas/espaco", null, conta.token, null).status,
            "a criação do espaço (com o conjunto padrão) é leitura e não consome cota");

        assertEquals(201, criarCategoria(conta, "Categoria 1").status);
        assertEquals(201, criarCategoria(conta, "Categoria 2").status);
        assertEquals(201, criarCategoria(conta, "Categoria 3").status);
        var bloqueada = criarCategoria(conta, "Categoria 4");

        assertEquals(429, bloqueada.status);
        assertEquals("MUITAS_REQUISICOES", bloqueada.body.get("code").asString());
        assertFalse(bloqueada.response.headers().firstValue("Retry-After").orElse("").isBlank());
        assertEquals(200, call("GET", "/financas/categorias", null, conta.token, null).status,
            "leitura continua liberada");
    }

    @Test
    @DisplayName("DD-02 — a cota é por conta: outra conta escreve mesmo com a primeira bloqueada")
    void outraContaNaoEhAfetada() throws Exception {
        Conta bloqueada = conta();
        Conta livre = conta();
        criar(bloqueada, "1");
        criar(bloqueada, "2");
        criar(bloqueada, "3");
        assertEquals(429, criar(bloqueada, "4").status);

        var outra = criar(livre, "Conta livre");

        assertEquals(201, outra.status, "cota independente por conta");
    }

    @Test
    @DisplayName("DD-02/F1-T03 — escritas de lançamento contam no mesmo limite; a 4ª é 429")
    void escritasDeLancamentoContamNoLimite() throws Exception {
        Conta conta = conta();
        Map<String, Object> lancamento = Map.of(
            "tipo", "DESPESA", "descricao", "Limite", "valorCentavos", 1,
            "data", "2026-11-29", "contaId", 1, "categoriaId", 1);

        for (int escrita = 0; escrita < 3; escrita++) {
            var resultado = call("POST", "/financas/lancamentos", lancamento, conta.token,
                UUID.randomUUID().toString());
            assertFalse(resultado.status == 429, "as 3 primeiras escritas passam pelo limitador");
        }
        var bloqueada = call("POST", "/financas/lancamentos", lancamento, conta.token,
            UUID.randomUUID().toString());

        assertEquals(429, bloqueada.status);
        assertEquals("MUITAS_REQUISICOES", bloqueada.body.get("code").asString());
        assertFalse(bloqueada.response.headers().firstValue("Retry-After").orElse("").isBlank());
        assertEquals(200, call("GET", "/financas/lancamentos", null, conta.token, null).status,
            "leitura continua liberada");
    }

    @Test
    @DisplayName("A2/D1 — POST de formulário autenticado é 415 antes de ler o corpo (a API usa JSON)")
    void formDeclaradoAutenticadoEh415() throws Exception {
        Conta conta = conta();
        String corpo = "usuarioId=" + conta.id + "&observacao=" + "x".repeat(70 * 1024);

        var resultado = form("POST", "/financas/contas/1/arquivar", corpo, conta.token, true);

        assertEquals(415, resultado.status, resultado.body == null ? "" : resultado.body.toString());
        assertEquals("MIDIA_NAO_SUPORTADA", resultado.body.get("code").asString());
        assertEquals("Envie o conteúdo como application/json.", resultado.body.get("message").asString());
    }

    @Test
    @DisplayName("A2/D1 — formulário em chunked também é 415 pelo cabeçalho, sem drenar o corpo")
    void formChunkedAutenticadoEh415() throws Exception {
        Conta conta = conta();
        String corpo = "usuarioId=" + conta.id + "&observacao=" + "x".repeat(70 * 1024);

        var resultado = form("POST", "/financas/contas/1/arquivar", corpo, conta.token, false);

        assertEquals(415, resultado.status, resultado.body == null ? "" : resultado.body.toString());
        assertEquals("MIDIA_NAO_SUPORTADA", resultado.body.get("code").asString());
    }

    @Test
    @DisplayName("RC-08/F1-T03 — corpo acima de 64 KB é 413 e consome uma escrita (não é caminho livre)")
    void corpoGrandeConsomeCota() throws Exception {
        Conta conta = conta();
        String gigante = json.writeValueAsString(Map.of(
            "tipo", "DESPESA", "descricao", "Grande", "valorCentavos", 1,
            "data", "2026-11-29", "contaId", 1, "categoriaId", 1,
            "observacao", "x".repeat(70 * 1024)));

        var corpo = chamar("POST", "/financas/lancamentos", gigante, conta.token,
            UUID.randomUUID().toString());
        assertEquals(413, corpo.status);
        assertEquals("CORPO_MUITO_GRANDE", corpo.body.get("code").asString());

        // O limite é 3 e o 413 já gastou uma: a 2ª e a 3ª escritas passam, a 4ª é 429. Um corpo gigante não
        // pode ser floodado de graça — o rate limit roda antes do limite de corpo.
        assertEquals(201, criarCategoria(conta, "Categoria 1").status);
        assertEquals(201, criarCategoria(conta, "Categoria 2").status);
        var bloqueada = criarCategoria(conta, "Categoria 3");
        assertEquals(429, bloqueada.status);
        assertEquals("MUITAS_REQUISICOES", bloqueada.body.get("code").asString());
    }
}
