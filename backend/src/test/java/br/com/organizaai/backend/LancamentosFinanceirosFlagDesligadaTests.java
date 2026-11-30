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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T03/R7 — com a flag desligada, lançamentos e o 405/415 do guard respondem o mesmo 404 de rota inexistente
 * (RF-14, CA12).
 *
 * <p>O guard cobre os handlers mapeados; o {@code ModuloFinancasErrosResolver} cobre o que o
 * {@code RequestMappingHandlerMapping} decide antes do handler (método/mídia). Nenhum dos dois pode devolver
 * {@code Allow}/{@code Accept} nem criar espaço/categorias. O limite de corpo roda depois do guard: um corpo
 * gigante com a flag desligada continua 404 (não vaza o caminho).</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:lancamentos_flag_desligada;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=false"
})
@ActiveProfiles("local")
class LancamentosFinanceirosFlagDesligadaTests {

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
            Map.of("nome", "DEMO Flag Lançamentos", "email", email, "senha", "Senha-atual-2026"), null).status);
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
    @DisplayName("CA12/CA-flag — GET/POST/PUT/DELETE respondem 404 e não criam espaço/lançamento")
    void rotasDeLancamentosBloqueadas() throws Exception {
        Conta conta = conta();
        String corpo = json.writeValueAsString(Map.of(
            "tipo", "DESPESA", "descricao", "Bloqueado", "valorCentavos", 1,
            "data", "2026-11-29", "contaId", 1, "categoriaId", 1));

        assertNaoEncontrado(call("GET", "/financas/lancamentos", null, conta.token),
            "/api/financas/lancamentos", "GET");
        assertNaoEncontrado(call("GET", "/financas/lancamentos/consulta", null, conta.token),
            "/api/financas/lancamentos/consulta", "GET consulta");
        assertNaoEncontrado(call("GET", "/financas/lancamentos/1/historico", null, conta.token),
            "/api/financas/lancamentos/1/historico", "GET histórico");
        assertNaoEncontrado(call("POST", "/financas/lancamentos/acoes-em-lote", Map.of(
            "acao", "MARCAR_PAGO", "pagoEm", "2026-11-30",
            "itens", java.util.List.of(Map.of("id", 1, "versao", 0))), conta.token),
            "/api/financas/lancamentos/acoes-em-lote", "POST lote");
        assertNaoEncontrado(call("GET", "/financas/lancamentos/acoes-em-lote", null, conta.token),
            "/api/financas/lancamentos/acoes-em-lote", "GET lote (método não suportado)");
        assertNaoEncontrado(chamar("POST", "/financas/lancamentos", corpo, "application/json", conta.token,
            UUID.randomUUID().toString()), "/api/financas/lancamentos", "POST");
        assertNaoEncontrado(call("PUT", "/financas/lancamentos/1", Map.of(
            "tipo", "DESPESA", "descricao", "x", "valorCentavos", 1, "data", "2026-11-29",
            "contaId", 1, "categoriaId", 1, "versao", 0), conta.token),
            "/api/financas/lancamentos/1", "PUT");
        assertNaoEncontrado(call("DELETE", "/financas/lancamentos/1", null, conta.token),
            "/api/financas/lancamentos/1", "DELETE");

        assertEquals(0, jdbc.queryForObject(
            "select count(*) from espacos where dono_usuario_id = ?", Integer.class, conta.id),
            "o guard roda antes do controller e não cria espaço");
        assertEquals(0, jdbc.queryForObject("select count(*) from lancamentos", Integer.class));
    }

    @Test
    @DisplayName("R7/RC-08 — método não vaza o recurso; mídia não JSON é 415 uniforme antes do guard; corpo gigante 404")
    void metodoMidiaECorpoGrandeNaoVazamORecurso() throws Exception {
        Conta conta = conta();
        var metodo = call("PUT", "/financas/lancamentos", Map.of(
            "tipo", "DESPESA", "descricao", "x", "valorCentavos", 1, "data", "2026-11-29",
            "contaId", 1, "categoriaId", 1), conta.token);
        var midia = chamar("POST", "/financas/lancamentos", "{}", "text/plain", conta.token,
            UUID.randomUUID().toString());
        String gigante = json.writeValueAsString(Map.of(
            "tipo", "DESPESA", "descricao", "grande", "valorCentavos", 1, "data", "2026-11-29",
            "contaId", 1, "categoriaId", 1, "observacao", "x".repeat(70 * 1024)));
        var corpoGrande = chamar("POST", "/financas/lancamentos", gigante, "application/json", conta.token,
            UUID.randomUUID().toString());
        var corpoGrandeChunked = client.send(HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/api/financas/lancamentos"))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer " + conta.token)
            .header("Idempotency-Key", UUID.randomUUID().toString())
            .POST(HttpRequest.BodyPublishers.ofInputStream(
                () -> new java.io.ByteArrayInputStream(gigante.getBytes(java.nio.charset.StandardCharsets.UTF_8))))
            .build(), HttpResponse.BodyHandlers.ofString());
        var chunked = new Resultado(corpoGrandeChunked.statusCode(),
            corpoGrandeChunked.body() == null || corpoGrandeChunked.body().isBlank() ? null
                : json.readTree(corpoGrandeChunked.body()), corpoGrandeChunked);

        assertNaoEncontrado(metodo, "/api/financas/lancamentos", "405 com a flag desligada");
        assertEquals(415, midia.status, "mídia não JSON é 415 uniforme antes do guard");
        assertEquals("MIDIA_NAO_SUPORTADA", midia.body.get("code").asString());
        assertEquals("/api/financas/lancamentos", midia.body.get("instance").asString());
        assertNaoEncontrado(corpoGrande, "/api/financas/lancamentos", "413 com a flag desligada");
        assertNaoEncontrado(chunked, "/api/financas/lancamentos", "chunked com a flag desligada");
        assertNull(midia.body.get("allow"), "nenhum campo de método no corpo do 415");
        assertTrue(midia.body.has("detail"), "Problem Details mantém detail");
    }

    @Test
    @DisplayName("RC-06 — autenticação antes do guard: sem token é 401 mesmo com a flag desligada")
    void semTokenContinua401() throws Exception {
        var resultado = call("GET", "/financas/lancamentos", null, null);
        var consulta = call("GET", "/financas/lancamentos/consulta", null, null);
        var lote = call("POST", "/financas/lancamentos/acoes-em-lote", Map.of(
            "acao", "EXCLUIR", "itens", java.util.List.of(Map.of("id", 1, "versao", 0))), null);

        assertEquals(401, resultado.status);
        assertEquals("NAO_AUTENTICADO", resultado.body.get("code").asString());
        assertEquals(401, consulta.status);
        assertEquals("NAO_AUTENTICADO", consulta.body.get("code").asString());
        assertEquals(401, lote.status);
        assertEquals("NAO_AUTENTICADO", lote.body.get("code").asString());
    }
}
