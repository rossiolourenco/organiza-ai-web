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
 * F1-T04/RN-103 — concorrência do {@code PUT} de transferência: duas requisições com a mesma versão; o
 * {@code @Version} decide e a perdedora recebe 409 {@code CONFLITO_CONCORRENCIA}, nunca 200 com perna divergente
 * nem 500.
 *
 * <p>Como no teste de lançamentos, a pré-checagem explícita da {@code versao} das duas pernas cobre a execução
 * sequencial (200/409 em qualquer intercalação); a corrida real do {@code @Version} no flush é o mesmo mecanismo
 * provado na F1-T01. O que este teste acrescenta é a invariante do par: as duas pernas terminam com o mesmo valor
 * e a mesma versão, e só a vencedora escreve trilha.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:transferencias_concorrencia;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=true"
})
@ActiveProfiles("local")
@Sql(scripts = "/financas/v008-h2.sql")
class TransferenciasFinanceirasConcorrenciaTests {

    @Value("${local.server.port}")
    int port;

    final HttpClient client = HttpClient.newHttpClient();
    final JsonMapper json = JsonMapper.builder().build();

    @Autowired
    JdbcTemplate jdbc;

    record Resultado(int status, JsonNode body) {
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
            response.body() == null || response.body().isBlank() ? null : json.readTree(response.body()));
    }

    Conta conta() throws Exception {
        String email = UUID.randomUUID() + "@demo.invalid";
        assertEquals(200, call("POST", "/usuarios",
            Map.of("nome", "DEMO Concorrência Transferências", "email", email, "senha", "Senha-atual-2026"),
            null, null).status);
        var login = call("POST", "/usuarios/login",
            Map.of("email", email, "senha", "Senha-atual-2026"), null, null);
        assertEquals(200, login.status);
        return new Conta(login.body.get("id").asLong(), login.body.get("token").asString());
    }

    long criarConta(Conta conta, String nome) throws Exception {
        var criada = call("POST", "/financas/contas", Map.of(
            "nome", nome, "tipo", "CORRENTE", "saldoInicialCentavos", 0,
            "dataSaldoInicial", "2026-01-01"), conta.token, UUID.randomUUID().toString());
        assertEquals(201, criada.status, String.valueOf(criada.body));
        return criada.body.get("id").asLong();
    }

    Map<String, Object> dados(long origem, long destino, long valor) {
        Map<String, Object> dados = new HashMap<>();
        dados.put("contaOrigemId", origem);
        dados.put("contaDestinoId", destino);
        dados.put("valorCentavos", valor);
        dados.put("data", "2026-12-05");
        dados.put("pagoEm", "2026-12-05");
        dados.put("descricao", "Concorrente");
        return dados;
    }

    Map<String, Object> edicao(long origem, long destino, long valor) {
        Map<String, Object> dados = dados(origem, destino, valor);
        dados.put("versao", 0);
        return dados;
    }

    @Test
    @DisplayName("RN-103/CA4 — dois PUTs com a mesma versão: um grava (200), o outro recebe 409; o par fica coerente")
    void putConcorrenteUmGravaEOutroRecebe409() throws Exception {
        Conta conta = conta();
        long origem = criarConta(conta, "Origem");
        long destino = criarConta(conta, "Destino");
        var criada = call("POST", "/financas/transferencias", dados(origem, destino, 1000),
            conta.token, UUID.randomUUID().toString());
        assertEquals(201, criada.status, String.valueOf(criada.body));
        String grupo = criada.body.get("grupoId").asString();
        long espacoId = jdbc.queryForObject("select id from espacos where dono_usuario_id = ?",
            Long.class, conta.id);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch inicio = new CountDownLatch(1);
        try {
            List<Future<Resultado>> futuros = new ArrayList<>();
            for (long valor : List.of(2000L, 3000L)) {
                futuros.add(executor.submit(() -> {
                    inicio.await(5, TimeUnit.SECONDS);
                    return call("PUT", "/financas/transferencias/" + grupo, edicao(origem, destino, valor),
                        conta.token, null);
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
                "select count(distinct valor_centavos) from lancamentos where espaco_id = ?"
                    + " and grupo_transferencia_id = ?", Integer.class, espacoId, UUID.fromString(grupo)),
                "as duas pernas terminam com o mesmo valor");
            assertEquals(1, jdbc.queryForObject(
                "select count(distinct versao) from lancamentos where espaco_id = ?"
                    + " and grupo_transferencia_id = ?", Integer.class, espacoId, UUID.fromString(grupo)),
                "as duas pernas terminam com a mesma versão");
            assertEquals(2, jdbc.queryForObject(
                "select count(*) from auditoria_financeira where espaco_id = ?"
                    + " and entidade = 'LANCAMENTO_FINANCEIRO' and operacao = 'ALTERAR'",
                Integer.class, espacoId), "só a vencedora escreve a trilha (uma linha por perna)");
        } finally {
            executor.shutdownNow();
        }
    }
}
