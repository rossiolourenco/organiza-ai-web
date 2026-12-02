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
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T03 — concorrência do {@code PUT} de lançamento: duas requisições com a mesma versão; o {@code @Version}
 * decide e a perdedora recebe 409 {@code CONFLITO_CONCORRENCIA} (RN-103, CA3), nunca 200 com perda silenciosa
 * nem 500.
 *
 * <p>Diferente do teste de contas (que usa um proxy para segurar as duas transações no carregamento), aqui a
 * pré-checagem explícita da {@code versao} também cobre a execução sequencial: qualquer intercalação termina em
 * 200/409. A corrida real do {@code @Version} é a mesma do repositório provada na F1-T01.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:lancamentos_concorrencia;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=true"
})
@ActiveProfiles("local")
@Sql(scripts = "/financas/v008-h2.sql")
class LancamentosFinanceirosConcorrenciaTests {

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
            Map.of("nome", "DEMO Concorrência Lançamentos", "email", email, "senha", "Senha-atual-2026"),
            null, null).status);
        var login = call("POST", "/usuarios/login",
            Map.of("email", email, "senha", "Senha-atual-2026"), null, null);
        assertEquals(200, login.status);
        return new Conta(login.body.get("id").asLong(), login.body.get("token").asString());
    }

    long criarConta(Conta conta) throws Exception {
        var criada = call("POST", "/financas/contas", Map.of(
            "nome", "Conta concorrente", "tipo", "CORRENTE", "saldoInicialCentavos", 0,
            "dataSaldoInicial", "2026-01-01"), conta.token, UUID.randomUUID().toString());
        assertEquals(201, criada.status, criada.body == null ? "" : criada.body.toString());
        return criada.body.get("id").asLong();
    }

    long criarCategoria(Conta conta) throws Exception {
        var criada = call("POST", "/financas/categorias", Map.of(
            "nome", "Categoria concorrente", "natureza", "DESPESA"), conta.token,
            UUID.randomUUID().toString());
        assertEquals(201, criada.status, criada.body == null ? "" : criada.body.toString());
        return criada.body.get("id").asLong();
    }

    long criarLancamento(Conta conta, long contaId, long categoriaId) throws Exception {
        Map<String, Object> dados = new HashMap<>();
        dados.put("tipo", "DESPESA");
        dados.put("descricao", "Concorrente");
        dados.put("valorCentavos", 1000);
        dados.put("data", "2026-11-29");
        dados.put("pagoEm", "2026-11-29");
        dados.put("contaId", contaId);
        dados.put("categoriaId", categoriaId);
        var criado = call("POST", "/financas/lancamentos", dados, conta.token,
            UUID.randomUUID().toString());
        assertEquals(201, criado.status, criado.body == null ? "" : criado.body.toString());
        return criado.body.get("id").asLong();
    }

    Map<String, Object> atualizacao(long contaId, long categoriaId, String descricao) {
        Map<String, Object> dados = new HashMap<>();
        dados.put("tipo", "DESPESA");
        dados.put("descricao", descricao);
        dados.put("valorCentavos", 2000);
        dados.put("data", "2026-11-29");
        dados.put("pagoEm", "2026-11-29");
        dados.put("contaId", contaId);
        dados.put("categoriaId", categoriaId);
        dados.put("versao", 0);
        return dados;
    }

    @Test
    @DisplayName("RN-103/CA3 — dois PUTs com a mesma versão: um grava, o outro recebe 409 (sem 500)")
    void putConcorrenteUmGravaEOutroRecebe409() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta);
        long categoriaId = criarCategoria(conta);
        long id = criarLancamento(conta, contaId, categoriaId);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch inicio = new CountDownLatch(1);
        try {
            List<Future<Resultado>> futuros = new ArrayList<>();
            for (String descricao : List.of("Edição A", "Edição B")) {
                futuros.add(executor.submit(() -> {
                    inicio.await(5, TimeUnit.SECONDS);
                    return call("PUT", "/financas/lancamentos/" + id,
                        atualizacao(contaId, categoriaId, descricao), conta.token, null);
                }));
            }
            inicio.countDown();
            List<Resultado> resultados = new ArrayList<>();
            for (Future<Resultado> futuro : futuros) {
                resultados.add(futuro.get(30, TimeUnit.SECONDS));
            }
            List<Integer> status = new ArrayList<>();
            resultados.forEach(resultado -> status.add(resultado.status));
            Collections.sort(status);

            assertEquals(List.of(200, 409), status, "um PUT vence, o outro conflita");
            assertTrue(resultados.stream().noneMatch(r -> r.status >= 500), "nenhum 500 na corrida");
            assertTrue(resultados.stream().anyMatch(r -> r.status == 409
                    && "CONFLITO_CONCORRENCIA".equals(r.body.get("code").asString())),
                "código do conflito");
            assertEquals(1, jdbc.queryForObject(
                "select count(*) from auditoria_financeira where entidade = 'LANCAMENTO_FINANCEIRO'"
                    + " and operacao = 'ALTERAR' and entidade_id = ?", Integer.class, id),
                "só a vencedora escreve a trilha");
            assertEquals(1, jdbc.queryForObject(
                "select versao from lancamentos where id = ?", Integer.class, id));
            assertTrue(List.of("Edição A", "Edição B").contains(jdbc.queryForObject(
                "select descricao from lancamentos where id = ?", String.class, id)),
                "a descrição final é de uma das edições");
        } finally {
            executor.shutdownNow();
        }
    }
}
