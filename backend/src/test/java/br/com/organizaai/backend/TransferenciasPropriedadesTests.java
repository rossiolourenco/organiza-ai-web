package br.com.organizaai.backend;

import br.com.organizaai.backend.financas.dominio.LimiteValorLancamento;
import br.com.organizaai.backend.financas.dto.TransferenciaCriacaoRequest;
import br.com.organizaai.backend.financas.model.LancamentoFinanceiro;
import br.com.organizaai.backend.financas.service.TransferenciaService;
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
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * F1-T04/RN-020/RN-012 — propriedade da transferência: para valores aleatórios (incluindo R$ 0,01 e o teto), as
 * duas pernas nascem com o mesmo valor/moeda/data/descrição, direções opostas e contas próprias, e a soma
 * <b>assinada</b> do grupo é sempre zero — o efeito na conta de origem é {@code -valor} e na de destino
 * {@code +valor}. Assim o saldo total (que a F1-T05 vai calcular) não muda com a transferência.
 *
 * <p>O laço usa semente fixa (reprodutível), 200 casos com 8 valores de borda + 192 aleatórios até o teto de
 * R$ 100 bi, e confere no banco a invariante de cada grupo. É o teste de propriedades exigido em cálculo/dinheiro
 * no modo autônomo, aplicado à representação que a transferência produz (centavos inteiros, sem float).</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:transferencias_propriedades;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=true"
})
@ActiveProfiles("local")
@Sql(scripts = "/financas/v008-h2.sql")
class TransferenciasPropriedadesTests {

    private static final int CASOS = 200;

    @Value("${local.server.port}")
    int port;

    final HttpClient client = HttpClient.newHttpClient();
    final JsonMapper json = JsonMapper.builder().build();

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    TransferenciaService transferencias;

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
            Map.of("nome", "DEMO Propriedades", "email", email, "senha", "Senha-atual-2026"), null, null).status);
        var login = call("POST", "/usuarios/login",
            Map.of("email", email, "senha", "Senha-atual-2026"), null, null);
        assertEquals(200, login.status);
        return new Conta(login.body.get("id").asLong(), login.body.get("token").asString());
    }

    long criarConta(Conta conta, String nome, long saldo) throws Exception {
        var criada = call("POST", "/financas/contas", Map.of(
            "nome", nome, "tipo", "CORRENTE", "saldoInicialCentavos", saldo,
            "dataSaldoInicial", "2026-01-01"), conta.token, UUID.randomUUID().toString());
        assertEquals(201, criada.status, String.valueOf(criada.body));
        return criada.body.get("id").asLong();
    }

    @Test
    @DisplayName("RN-020/012 — 200 valores aleatórios preservam o par e a soma assinada zero")
    void valoresAleatoriosPreservamOParESomaZero() throws Exception {
        Conta conta = conta();
        long origem = criarConta(conta, "Corrente", 100000);
        long destino = criarConta(conta, "Poupança", 0);
        long espacoId = jdbc.queryForObject("select id from espacos where dono_usuario_id = ?",
            Long.class, conta.id);
        long teto = LimiteValorLancamento.TETO_CENTAVOS;
        long[] bordas = {1L, 2L, 99L, 100L, 101L, 12345L, teto - 1, teto};
        Random aleatorio = new Random(20261129L);

        for (int caso = 0; caso < CASOS; caso++) {
            long valor = caso < bordas.length ? bordas[caso]
                : 1 + aleatorio.nextLong(teto);
            boolean pago = caso % 2 == 0;
            LocalDate pagoEm = pago ? LocalDate.of(2026, 12, 6) : null;
            TransferenciaCriacaoRequest request = new TransferenciaCriacaoRequest(
                origem, destino, json.valueToTree(valor), null, LocalDate.of(2026, 12, 5), pagoEm,
                "Propriedade " + caso);

            List<LancamentoFinanceiro> pernas = transferencias.criar(conta.id, espacoId, request);

            assertEquals(2, pernas.size(), "caso " + caso);
            UUID grupo = pernas.getFirst().getGrupoTransferenciaId();
            assertEquals(grupo, pernas.getLast().getGrupoTransferenciaId());
            assertEquals(valor, pernas.getFirst().getValorCentavos(), "caso " + caso);
            assertEquals(valor, pernas.getLast().getValorCentavos(), "caso " + caso);

            Map<String, Object> agregado = jdbc.queryForMap(
                "select count(*) as n,"
                    + " sum(case when direcao_transferencia = 'ENTRADA' then valor_centavos"
                    + " else -valor_centavos end) as soma,"
                    + " min(valor_centavos) as minimo, max(valor_centavos) as maximo,"
                    + " min(moeda) as moeda_min, max(moeda) as moeda_max,"
                    + " min(descricao) as descricao_min, max(descricao) as descricao_max,"
                    + " sum(case when data = DATE '2026-12-05' then 1 else 0 end) as mesma_data,"
                    + " sum(case when pago_em = DATE '2026-12-06' then 1 else 0 end) as pagas"
                    + " from lancamentos where espaco_id = ? and grupo_transferencia_id = ?",
                espacoId, grupo);

            assertEquals(2, ((Number) agregado.get("n")).intValue(), "caso " + caso);
            assertEquals(0L, ((Number) agregado.get("soma")).longValue(),
                "a soma assinada da transferência é zero (caso " + caso + ")");
            assertEquals(valor, ((Number) agregado.get("minimo")).longValue(), "caso " + caso);
            assertEquals(valor, ((Number) agregado.get("maximo")).longValue(), "caso " + caso);
            assertEquals("BRL", agregado.get("moeda_min").toString().trim(), "caso " + caso);
            assertEquals("BRL", agregado.get("moeda_max").toString().trim(), "caso " + caso);
            assertEquals("Propriedade " + caso, agregado.get("descricao_min"), "caso " + caso);
            assertEquals("Propriedade " + caso, agregado.get("descricao_max"), "caso " + caso);
            assertEquals(2, ((Number) agregado.get("mesma_data")).intValue(), "caso " + caso);
            assertEquals(pago ? 2 : 0, ((Number) agregado.get("pagas")).intValue(),
                "pagoEm é o mesmo nas duas pernas (caso " + caso + ")");

            assertEquals(1, jdbc.queryForObject(
                "select count(*) from lancamentos where espaco_id = ? and grupo_transferencia_id = ?"
                    + " and tipo = 'TRANSFERENCIA' and categoria_id is null and conta_id = ?"
                    + " and direcao_transferencia = 'SAIDA'", Integer.class, espacoId, grupo, origem),
                "perna SAIDA na origem (caso " + caso + ")");
            assertEquals(1, jdbc.queryForObject(
                "select count(*) from lancamentos where espaco_id = ? and grupo_transferencia_id = ?"
                    + " and tipo = 'TRANSFERENCIA' and categoria_id is null and conta_id = ?"
                    + " and direcao_transferencia = 'ENTRADA'", Integer.class, espacoId, grupo, destino),
                "perna ENTRADA no destino (caso " + caso + ")");
        }

        assertEquals(CASOS * 2, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ?", Integer.class, espacoId),
            "todas as pernas foram gravadas");
        assertEquals(0L, jdbc.queryForObject(
            "select sum(case when direcao_transferencia = 'ENTRADA' then valor_centavos"
                + " else -valor_centavos end) from lancamentos where espaco_id = ?",
            Long.class, espacoId), "nenhuma transferência muda o saldo total do espaço");
        assertEquals(CASOS * 2, jdbc.queryForObject(
            "select count(*) from auditoria_financeira where espaco_id = ?"
                + " and entidade = 'LANCAMENTO_FINANCEIRO' and operacao = 'CRIAR'",
            Integer.class, espacoId), "uma linha de trilha por perna (RN-112)");
    }
}
