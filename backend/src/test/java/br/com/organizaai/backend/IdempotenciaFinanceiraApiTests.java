package br.com.organizaai.backend;

import br.com.organizaai.testes.FinancasIdempotenciaTesteController;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F0-T07 — {@code Idempotency-Key} nas criações financeiras (RN-100/101), provado por HTTP na rota de teste.
 *
 * <p>Sem endpoint real ainda (F1-T01): a rota de teste executa o mesmo componente que os controllers futuros
 * usarão ({@code IdempotenciaFinanceira}) e grava uma linha em {@code auditoria_financeira} como efeito, para
 * contar quantas vezes a criação de fato aconteceu. O H2 não roda a V008 (JSONB/RLS); a tabela espelho é
 * aplicada por {@code @Sql} e conferida contra a migration em {@code IdempotenciaBaseTests}.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:idempotencia_api;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=true"
})
@ActiveProfiles("local")
@Import(FinancasIdempotenciaTesteController.class)
@Sql(scripts = "/financas/v008-h2.sql")
class IdempotenciaFinanceiraApiTests {

    private static final String ROTA = "/financas/teste-idempotencia";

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

    Resultado call(String path, String corpoJson, String token, String chave) throws Exception {
        return call(path, corpoJson, token, chave, null, null);
    }

    Resultado call(String path, String corpoJson, String token, String chave, String operacao, String falha)
        throws Exception {
        List<String> consulta = new ArrayList<>();
        if (operacao != null) {
            consulta.add("operacao=" + URLEncoder.encode(operacao, StandardCharsets.UTF_8));
        }
        if (falha != null) {
            consulta.add("falha=" + URLEncoder.encode(falha, StandardCharsets.UTF_8));
        }
        String url = "http://localhost:" + port + "/api" + path
            + (consulta.isEmpty() ? "" : "?" + String.join("&", consulta));
        var builder = HttpRequest.newBuilder(URI.create(url))
            .header("Content-Type", "application/json");
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        if (chave != null) {
            builder.header("Idempotency-Key", chave);
        }
        var response = client.send(
            builder.POST(HttpRequest.BodyPublishers.ofString(corpoJson)).build(),
            HttpResponse.BodyHandlers.ofString());
        return new Resultado(response.statusCode(),
            response.body() == null || response.body().isBlank() ? null : json.readTree(response.body()),
            response);
    }

    String corpo(Map<String, Object> valores) {
        return json.writeValueAsString(valores);
    }

    Conta conta() throws Exception {
        String email = UUID.randomUUID() + "@demo.invalid";
        var criada = client.send(HttpRequest.newBuilder(
                    URI.create("http://localhost:" + port + "/api/usuarios"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(
                    Map.of("nome", "DEMO Idempotência", "email", email, "senha", "Senha-atual-2026"))))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, criada.statusCode());
        var login = client.send(HttpRequest.newBuilder(
                    URI.create("http://localhost:" + port + "/api/usuarios/login"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(
                    Map.of("email", email, "senha", "Senha-atual-2026"))))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, login.statusCode());
        JsonNode corpo = json.readTree(login.body());
        return new Conta(corpo.get("id").asLong(), corpo.get("token").asString());
    }

    long espacoDe(long usuarioId) {
        return jdbc.queryForObject("select id from espacos where dono_usuario_id = ?", Long.class, usuarioId);
    }

    /** Cria o espaço pessoal pela rota real (sem efeito financeiro) e devolve o id. */
    long garantirEspaco(Conta conta) throws Exception {
        var response = client.send(HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/api/financas/espaco"))
            .header("Authorization", "Bearer " + conta.token)
            .GET().build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode());
        return json.readTree(response.body()).get("id").asLong();
    }

    int efeitosNoEspaco(long espacoId) {
        return jdbc.queryForObject("select count(*) from auditoria_financeira where espaco_id = ?",
            Integer.class, espacoId);
    }

    int chavesNoEspaco(long espacoId) {
        return jdbc.queryForObject("select count(*) from chaves_idempotencia where espaco_id = ?",
            Integer.class, espacoId);
    }

    @Test
    @DisplayName("RN-100 — repetir a mesma chave devolve a resposta original sem novo efeito")
    void replayDevolveARespostaOriginal() throws Exception {
        Conta conta = conta();
        String chave = UUID.randomUUID().toString();
        String corpo = corpo(Map.of("valorCentavos", 12_345, "descricao", "Mercado"));

        var primeira = call(ROTA, corpo, conta.token, chave);
        var segunda = call(ROTA, corpo, conta.token, chave);

        assertEquals(201, primeira.status);
        assertEquals(201, segunda.status);
        assertTrue(primeira.body.get("id").asLong() > 0);
        assertEquals(primeira.body.get("id").asLong(), segunda.body.get("id").asLong(),
            "o replay devolve o mesmo recurso criado");
        assertEquals(primeira.body.get("valorCentavos").asLong(),
            segunda.body.get("valorCentavos").asLong());

        long espacoId = espacoDe(conta.id);
        assertEquals(1, efeitosNoEspaco(espacoId), "a criação roda uma única vez");
        assertEquals(1, chavesNoEspaco(espacoId));
    }

    @Test
    @DisplayName("RN-101 — mesma chave com conteúdo diferente é 422 e não executa nada")
    void mesmaChaveComConteudoDiferenteFalha() throws Exception {
        Conta conta = conta();
        String chave = UUID.randomUUID().toString();

        assertEquals(201, call(ROTA, corpo(Map.of("valorCentavos", 100)), conta.token, chave).status);
        var divergente = call(ROTA, corpo(Map.of("valorCentavos", 200)), conta.token, chave);

        assertEquals(422, divergente.status);
        assertEquals("CHAVE_IDEMPOTENCIA_REUTILIZADA", divergente.body.get("code").asString());
        assertTrue(divergente.response.headers().firstValue("Content-Type").orElse("")
            .startsWith("application/problem+json"));
        assertEquals("/api" + ROTA, divergente.body.get("instance").asString());
        long espacoId = espacoDe(conta.id);
        assertEquals(1, efeitosNoEspaco(espacoId), "o pedido divergente não pode ter efeito");
        assertEquals(1, chavesNoEspaco(espacoId));
    }

    @Test
    @DisplayName("RN-101 — a ordem dos campos não conta como conteúdo diferente (hash canônico)")
    void ordemDosCamposNaoEhConteudoDiferente() throws Exception {
        Conta conta = conta();
        String chave = UUID.randomUUID().toString();

        var primeira = call(ROTA, "{\"valorCentavos\":12345,\"descricao\":\"Mercado\"}", conta.token, chave);
        var segunda = call(ROTA, "{\"descricao\":\"Mercado\",\"valorCentavos\":12345}", conta.token, chave);

        assertEquals(201, primeira.status);
        assertEquals(201, segunda.status, "mesmo conteúdo em outra ordem é replay, não 422");
        assertEquals(primeira.body.get("id").asLong(), segunda.body.get("id").asLong());
        assertEquals(1, efeitosNoEspaco(espacoDe(conta.id)));
    }

    @Test
    @DisplayName("RN-100 — header ausente, curto ou com caractere proibido é 400 e não grava nada")
    void chaveInvalidaFalha() throws Exception {
        Conta conta = conta();
        String corpo = corpo(Map.of("valorCentavos", 500));

        for (String invalida : new String[] {null, "curta", "chave com espaço", "x".repeat(81)}) {
            var resultado = call(ROTA, corpo, conta.token, invalida);
            assertEquals(400, resultado.status, "chave: " + invalida);
            assertEquals("CHAVE_IDEMPOTENCIA_INVALIDA", resultado.body.get("code").asString());
        }

        long espacoId = espacoDe(conta.id);
        assertEquals(0, efeitosNoEspaco(espacoId), "nenhum efeito sem chave válida");
        assertEquals(0, chavesNoEspaco(espacoId));
    }

    @Test
    @DisplayName("RN-100 — chaves diferentes executam criações diferentes")
    void chavesDiferentesExecutamDuasCriacoes() throws Exception {
        Conta conta = conta();
        String corpo = corpo(Map.of("valorCentavos", 900));

        var primeira = call(ROTA, corpo, conta.token, UUID.randomUUID().toString());
        var segunda = call(ROTA, corpo, conta.token, UUID.randomUUID().toString());

        assertEquals(201, primeira.status);
        assertEquals(201, segunda.status);
        assertNotEquals(primeira.body.get("id").asLong(), segunda.body.get("id").asLong());
        long espacoId = espacoDe(conta.id);
        assertEquals(2, efeitosNoEspaco(espacoId));
        assertEquals(2, chavesNoEspaco(espacoId));
    }

    @Test
    @DisplayName("RN-100 — a chave é única por espaço: a mesma string em outro espaço não colide")
    void chaveEUnicaPorEspaco() throws Exception {
        Conta a = conta();
        Conta b = conta();
        String chave = UUID.randomUUID().toString();
        String corpo = corpo(Map.of("valorCentavos", 700));

        var espacoA = call(ROTA, corpo, a.token, chave);
        var espacoB = call(ROTA, corpo, b.token, chave);

        assertEquals(201, espacoA.status);
        assertEquals(201, espacoB.status);
        assertNotEquals(espacoA.body.get("id").asLong(), espacoB.body.get("id").asLong());
        assertEquals(2, jdbc.queryForObject(
            "select count(*) from chaves_idempotencia where chave = ?", Integer.class, chave));
        assertEquals(1, efeitosNoEspaco(espacoDe(a.id)));
        assertEquals(1, efeitosNoEspaco(espacoDe(b.id)));
    }

    @Test
    @DisplayName("RN-101 — a mesma chave em outra operação não vira replay (422, nada executado)")
    void mesmaChaveEmOutraOperacaoFalha() throws Exception {
        Conta conta = conta();
        String chave = UUID.randomUUID().toString();
        String corpo = corpo(Map.of("valorCentavos", 321));

        var primeira = call(ROTA, corpo, conta.token, chave, "lancamentos.criar", null);
        var outraOperacao = call(ROTA, corpo, conta.token, chave, "transferencias.criar", null);

        assertEquals(201, primeira.status);
        assertEquals(422, outraOperacao.status);
        assertEquals("CHAVE_IDEMPOTENCIA_REUTILIZADA", outraOperacao.body.get("code").asString());
        assertEquals(1, efeitosNoEspaco(espacoDe(conta.id)),
            "a segunda operação não pode ter efeito nem reaproveitar a resposta da primeira");
        assertEquals(1, chavesNoEspaco(espacoDe(conta.id)));
    }

    @Test
    @DisplayName("RN-100/101 — mesma chave em operações diferentes exige chaves diferentes e executa as duas")
    void operacoesDiferentesComChavesDiferentesExecutamAsDuas() throws Exception {
        Conta conta = conta();
        String corpo = corpo(Map.of("valorCentavos", 654));

        var lancamento = call(ROTA, corpo, conta.token, UUID.randomUUID().toString(),
            "lancamentos.criar", null);
        var transferencia = call(ROTA, corpo, conta.token, UUID.randomUUID().toString(),
            "transferencias.criar", null);

        assertEquals(201, lancamento.status);
        assertEquals(201, transferencia.status);
        assertNotEquals(lancamento.body.get("id").asLong(), transferencia.body.get("id").asLong());
        assertEquals(2, efeitosNoEspaco(espacoDe(conta.id)));
        assertEquals(2, chavesNoEspaco(espacoDe(conta.id)));
    }

    @Test
    @DisplayName("RF-11 — unicidade de outra entidade dentro do efeito não vira replay da chave")
    void unicidadeDoEfeitoNaoViraReplay() throws Exception {
        Conta conta = conta();
        String chave = UUID.randomUUID().toString();
        String corpo = corpo(Map.of("valorCentavos", 987));

        var conflito = call(ROTA, corpo, conta.token, chave, null, "unique");

        assertEquals(409, conflito.status, "unicidade do efeito propaga como conflito, não como replay");
        assertEquals("CONFLITO", conflito.body.get("code").asString());
        long espacoId = espacoDe(conta.id);
        assertEquals(0, efeitosNoEspaco(espacoId), "o efeito foi desfeito pelo rollback");
        assertEquals(0, chavesNoEspaco(espacoId), "a chave não foi gravada");

        // Como a chave não existe, o mesmo envio (sem a falha) executa a criação normalmente.
        var retry = call(ROTA, corpo, conta.token, chave);
        assertEquals(201, retry.status);
        assertTrue(retry.body.get("id").asLong() > 0);
        assertEquals(1, efeitosNoEspaco(espacoId));
        assertEquals(1, chavesNoEspaco(espacoId));
    }

    @Test
    @DisplayName("RN-100 — requisições simultâneas com a mesma chave executam uma única vez")
    void corridaComMesmaChaveExecutaUmaVez() throws Exception {
        Conta conta = conta();
        long espacoId = garantirEspaco(conta);
        String chave = UUID.randomUUID().toString();
        String corpo = corpo(Map.of("valorCentavos", 4_200, "descricao", "Corrida"));

        int concurrentes = 6;
        ExecutorService executor = Executors.newFixedThreadPool(concurrentes);
        CountDownLatch inicio = new CountDownLatch(1);
        try {
            List<Future<Resultado>> futuros = new ArrayList<>();
            for (int pedido = 0; pedido < concurrentes; pedido++) {
                futuros.add(executor.submit(() -> {
                    inicio.await(5, TimeUnit.SECONDS);
                    return call(ROTA, corpo, conta.token, chave);
                }));
            }
            inicio.countDown();

            List<Resultado> resultados = new ArrayList<>();
            for (Future<Resultado> futuro : futuros) {
                resultados.add(futuro.get(20, TimeUnit.SECONDS));
            }

            long primeiroId = resultados.get(0).body.get("id").asLong();
            for (Resultado resultado : resultados) {
                assertEquals(201, resultado.status, "nenhuma requisição pode falhar na corrida");
                assertEquals(primeiroId, resultado.body.get("id").asLong(),
                    "todas devolvem o mesmo recurso");
            }
            assertEquals(1, efeitosNoEspaco(espacoId), "o efeito acontece uma única vez");
            assertEquals(1, chavesNoEspaco(espacoId));
        } finally {
            executor.shutdownNow();
        }
    }
}
