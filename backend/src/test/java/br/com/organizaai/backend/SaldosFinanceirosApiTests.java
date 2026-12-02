package br.com.organizaai.backend;

import br.com.organizaai.backend.financas.dominio.CalculadoraSaldo;
import br.com.organizaai.backend.financas.dominio.Dinheiro;
import br.com.organizaai.backend.financas.dominio.Moeda;
import br.com.organizaai.backend.financas.dominio.MovimentoSaldo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * F1-T05 — saldos realizado/previsto por HTTP no H2 (RF-012, RN-001/005/010/011/012/014/015/080, ADR-0003/0005).
 *
 * <p>A tabela {@code lancamentos} é criada pelo Hibernate ({@code ddl-auto=create} do perfil local) com os mesmos
 * tipos da V011; a trilha/chaves vêm do espelho H2 da V008 ({@code @Sql}). A RLS de verdade e o isolamento por
 * espaço no banco real são provados no {@code PostgresIntegrationTests}; aqui o isolamento por código e todas as
 * bordas da regra. A comparação da consulta agregada com a função pura do domínio está em
 * {@code consultaAgregadaIgualAFuncaoPura} (skill {@code organiza-financas-dominio}).</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:saldos_api;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=true"
})
@ActiveProfiles("local")
@Sql(scripts = "/financas/v008-h2.sql")
class SaldosFinanceirosApiTests {

    /** Instante fixo da suíte: 09:00 de 29/11/2026 em São Paulo, independente da data da máquina (RN-080). */
    private static final String HOJE_FIXO = "2026-11-29T12:00:00Z";
    private static final ZoneId FUSO_PADRAO = ZoneId.of("America/Sao_Paulo");

    @Value("${local.server.port}")
    int port;

    final HttpClient client = HttpClient.newHttpClient();
    final JsonMapper json = JsonMapper.builder().build();

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    RelogioAjustavel relogio;

    @BeforeEach
    void fixarRelogio() {
        relogio.ajustar(HOJE_FIXO);
    }

    /**
     * Substitui o relógio de produção por um controlado: os valores de `previsto` embutem `realizado(hoje)` e não
     * podem depender da data em que a suíte roda (F1-T05, correção da revisão).
     */
    @TestConfiguration(proxyBeanMethods = false)
    static class RelogioDeTeste {

        @Bean
        @Primary
        RelogioAjustavel relogioDeSaldos() {
            return new RelogioAjustavel(Instant.parse(HOJE_FIXO), ZoneOffset.UTC);
        }
    }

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
        var publisher = body == null ? HttpRequest.BodyPublishers.noBody()
            : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body));
        var response = client.send(builder.method(method, publisher).build(),
            HttpResponse.BodyHandlers.ofString());
        return new Resultado(response.statusCode(),
            response.body() == null || response.body().isBlank() ? null : json.readTree(response.body()),
            response);
    }

    Resultado call(String method, String path, Object body, String token) throws Exception {
        return call(method, path, body, token, null);
    }

    Conta conta() throws Exception {
        String email = UUID.randomUUID() + "@demo.invalid";
        assertEquals(200, call("POST", "/usuarios",
            Map.of("nome", "DEMO Saldos", "email", email, "senha", "Senha-atual-2026"), null).status);
        var login = call("POST", "/usuarios/login",
            Map.of("email", email, "senha", "Senha-atual-2026"), null);
        assertEquals(200, login.status);
        return new Conta(login.body.get("id").asLong(), login.body.get("token").asString());
    }

    long criarConta(Conta dono, String nome, long saldoInicial, String dataSaldoInicial) throws Exception {
        var resposta = call("POST", "/financas/contas", Map.of(
            "nome", nome, "tipo", "CORRENTE", "saldoInicialCentavos", saldoInicial,
            "dataSaldoInicial", dataSaldoInicial), dono.token, UUID.randomUUID().toString());
        assertEquals(201, resposta.status, String.valueOf(resposta.body));
        return resposta.body.get("id").asLong();
    }

    Resultado lancamento(Conta dono, String tipo, long valorCentavos, String data, String pagoEm,
                         long contaId) throws Exception {
        long categoria = categoria(dono, "RECEITA".equals(tipo) ? "RECEITA" : "DESPESA");
        Map<String, Object> dados = new HashMap<>();
        dados.put("tipo", tipo);
        dados.put("descricao", "Movimento " + tipo + " " + valorCentavos + " " + data);
        dados.put("valorCentavos", valorCentavos);
        dados.put("data", data);
        if (pagoEm != null) {
            dados.put("pagoEm", pagoEm);
        }
        dados.put("contaId", contaId);
        dados.put("categoriaId", categoria);
        return call("POST", "/financas/lancamentos", dados, dono.token, UUID.randomUUID().toString());
    }

    void lancar(Conta dono, String tipo, long valorCentavos, String data, String pagoEm, long contaId)
        throws Exception {
        var resposta = lancamento(dono, tipo, valorCentavos, data, pagoEm, contaId);
        assertEquals(201, resposta.status, String.valueOf(resposta.body));
    }

    long categoria(Conta dono, String natureza) {
        return jdbc.queryForObject("select id from categorias_financeiras"
            + " where espaco_id = ? and natureza = ? and categoria_pai_id is null order by id limit 1",
            Long.class, espacoDe(dono.id), natureza);
    }

    Resultado saldos(Conta dono, String query) throws Exception {
        return call("GET", "/financas/saldos" + (query == null ? "" : "?" + query), null, dono.token);
    }

    long espacoDe(long usuarioId) {
        return jdbc.queryForObject("select id from espacos where dono_usuario_id = ?", Long.class, usuarioId);
    }

    static JsonNode contaNoResultado(JsonNode corpo, long contaId) {
        for (JsonNode conta : corpo.get("contas")) {
            if (conta.get("contaId").asLong() == contaId) {
                return conta;
            }
        }
        return fail("conta " + contaId + " ausente da resposta: " + corpo);
    }

    static boolean temErro(JsonNode corpo, String campo) {
        JsonNode erros = corpo == null ? null : corpo.get("errors");
        if (erros == null || !erros.isArray()) {
            return false;
        }
        for (JsonNode erro : erros) {
            if (campo.equals(erro.get("campo").asString())) {
                return true;
            }
        }
        return false;
    }

    @Test
    @DisplayName("CA1/CA2/CA4 — realizado na data e previsto ancorado no realizado de hoje (pago, pendente e âncora)")
    void realizadoEPrevistoNaData() throws Exception {
        Conta dono = conta();
        long contaId = criarConta(dono, "Corrente", 100000, "2026-01-01");
        // Antes da data inicial: ignorado (RN-014), mesmo pago.
        lancar(dono, "RECEITA", 25000, "2025-12-20", "2025-12-20", contaId);
        // Movimentos da conta.
        lancar(dono, "RECEITA", 30000, "2026-01-05", "2026-01-10", contaId);
        lancar(dono, "RECEITA", 100, "2026-01-01", "2026-01-01", contaId);
        lancar(dono, "DESPESA", 10000, "2026-02-01", "2026-02-01", contaId);
        lancar(dono, "DESPESA", 2000, "2026-06-01", "2026-06-15", contaId);
        // Pendentes: uma vencida até março, uma até dezembro, uma fora de qualquer data pedida.
        lancar(dono, "RECEITA", 5000, "2026-03-01", null, contaId);
        lancar(dono, "RECEITA", 4000, "2026-05-01", null, contaId);
        lancar(dono, "DESPESA", 7000, "2099-12-20", null, contaId);

        var emMarco = saldos(dono, "data=2026-03-31");
        assertEquals(200, emMarco.status, String.valueOf(emMarco.body));
        JsonNode contaMarco = contaNoResultado(emMarco.body, contaId);
        assertEquals(120100, contaMarco.get("saldoRealizadoCentavos").asLong(),
            "100000 + 30000 + 100 - 10000: o pago em 15/06 ainda não conta e o de 2025 fica fora da âncora");
        assertEquals(123100, contaMarco.get("saldoPrevistoCentavos").asLong(),
            "realizado de hoje (118100) + pendente de 01/03 (5000); as de 01/05 e 20/12/2099 ficam fora");
        assertEquals(100000, contaMarco.get("saldoInicialCentavos").asLong());
        assertEquals("2026-01-01", contaMarco.get("dataSaldoInicial").asString());
        assertEquals("BRL", contaMarco.get("moeda").asString());
        assertEquals("Corrente", contaMarco.get("nome").asString());
        assertEquals("CORRENTE", contaMarco.get("tipo").asString());
        assertFalse(contaMarco.get("arquivada").asBoolean());
        assertEquals("2026-03-31", emMarco.body.get("data").asString());
        assertEquals("BRL", emMarco.body.get("moeda").asString());
        assertNotNull(emMarco.body.get("hoje"));
        assertEquals("2026-11-29", emMarco.body.get("hoje").asString(),
            "o relógio do teste é fixo: o hoje não depende da data da máquina");
        assertEquals(120100, emMarco.body.get("totalRealizadoCentavos").asLong());
        assertEquals(123100, emMarco.body.get("totalPrevistoCentavos").asLong());

        var emDezembro = saldos(dono, "data=2026-12-31");
        assertEquals(200, emDezembro.status);
        JsonNode contaDezembro = contaNoResultado(emDezembro.body, contaId);
        assertEquals(118100, contaDezembro.get("saldoRealizadoCentavos").asLong(),
            "em 31/12 o pago em 15/06 já conta; as pendentes não");
        assertEquals(127100, contaDezembro.get("saldoPrevistoCentavos").asLong(),
            "118100 + 5000 + 4000; a pendente de 2099 fica fora");

        var padrao = saldos(dono, null);
        assertEquals(200, padrao.status);
        assertEquals(padrao.body.get("hoje").asString(), padrao.body.get("data").asString(),
            "sem data, a referência é o hoje do espaço");
        JsonNode contaHoje = contaNoResultado(padrao.body, contaId);
        assertEquals(118100, contaHoje.get("saldoRealizadoCentavos").asLong());
        assertEquals(127100, contaHoje.get("saldoPrevistoCentavos").asLong());
    }

    @Test
    @DisplayName("RN-011/RN-080 — previsto ancorado no hoje do relógio: passa com Clock fixo no passado e no futuro")
    void previstoIndependenteDoRelogioDaMaquina() throws Exception {
        Conta dono = conta();
        long contaId = criarConta(dono, "Corrente", 100000, "2026-01-01");
        lancar(dono, "RECEITA", 30000, "2026-01-05", "2026-01-10", contaId);
        lancar(dono, "DESPESA", 2000, "2026-06-01", "2026-06-15", contaId);
        lancar(dono, "RECEITA", 5000, "2026-03-01", null, contaId);
        List<MovimentoSaldo> movimentos = List.of(
            new MovimentoSaldo(30000, LocalDate.of(2026, 1, 5), LocalDate.of(2026, 1, 10)),
            new MovimentoSaldo(-2000, LocalDate.of(2026, 6, 1), LocalDate.of(2026, 6, 15)),
            new MovimentoSaldo(5000, LocalDate.of(2026, 3, 1), null));
        LocalDate referencia = LocalDate.of(2026, 12, 31);

        try {
            for (String instante : List.of("2025-06-01T12:00:00Z", "2027-06-01T12:00:00Z")) {
                relogio.ajustar(instante);
                var resposta = saldos(dono, "data=" + referencia);
                assertEquals(200, resposta.status, String.valueOf(resposta.body));
                LocalDate hoje = LocalDate.parse(resposta.body.get("hoje").asString());
                assertEquals(Instant.parse(instante).atZone(FUSO_PADRAO).toLocalDate(), hoje,
                    "o hoje vem do Clock fixo, não da data da máquina");

                CalculadoraSaldo.Saldo esperado = CalculadoraSaldo.calcular(
                    Dinheiro.de(100000, Moeda.BRL), LocalDate.of(2026, 1, 1), movimentos, hoje, referencia);
                JsonNode conta = contaNoResultado(resposta.body, contaId);
                assertEquals(esperado.realizado().centavos(), conta.get("saldoRealizadoCentavos").asLong(),
                    "realizado em " + referencia + " com hoje=" + hoje);
                assertEquals(esperado.previsto().centavos(), conta.get("saldoPrevistoCentavos").asLong(),
                    "previsto ancora no realizado de hoje=" + hoje);
                assertEquals(esperado.realizado().centavos(),
                    resposta.body.get("totalRealizadoCentavos").asLong());
                assertEquals(esperado.previsto().centavos(),
                    resposta.body.get("totalPrevistoCentavos").asLong());
            }
        } finally {
            relogio.ajustar(HOJE_FIXO);
        }
    }

    @Test
    @DisplayName("CA3/RN-012 — transferência muda as duas contas e não muda o total do espaço")
    void transferenciaMudaAsContasENaoOTotal() throws Exception {
        Conta dono = conta();
        long corrente = criarConta(dono, "Corrente", 100000, "2026-01-01");
        long poupanca = criarConta(dono, "Poupanca", 0, "2026-01-01");

        var transferencia = call("POST", "/financas/transferencias", Map.of(
            "contaOrigemId", corrente, "contaDestinoId", poupanca, "valorCentavos", 50000,
            "data", "2026-02-10", "pagoEm", "2026-02-10", "descricao", "Guardar dinheiro"),
            dono.token, UUID.randomUUID().toString());
        assertEquals(201, transferencia.status, String.valueOf(transferencia.body));

        var resposta = saldos(dono, "data=2026-12-31");
        assertEquals(200, resposta.status);
        assertEquals(2, resposta.body.get("contas").size());
        assertEquals(50000, contaNoResultado(resposta.body, corrente).get("saldoRealizadoCentavos").asLong(),
            "perna SAIDA reduz a origem");
        assertEquals(50000, contaNoResultado(resposta.body, poupanca).get("saldoRealizadoCentavos").asLong(),
            "perna ENTRADA aumenta o destino");
        assertEquals(100000, resposta.body.get("totalRealizadoCentavos").asLong(),
            "a transferência não cria nem destrói dinheiro no espaço");
        assertEquals(100000, resposta.body.get("totalPrevistoCentavos").asLong());
        assertEquals("Corrente", resposta.body.get("contas").get(0).get("nome").asString(),
            "ordem por nome, como a lista de contas");
    }

    @Test
    @DisplayName("CA5/RN-015 — arquivada fora da lista e do total por padrão; incluirArquivadas a devolve")
    void arquivadaForaDoTotalPorPadrao() throws Exception {
        Conta dono = conta();
        long ativa = criarConta(dono, "Ativa", 10000, "2026-01-01");
        long arquivada = criarConta(dono, "Antiga", 20000, "2026-01-01");
        lancar(dono, "RECEITA", 500, "2026-02-01", "2026-02-01", arquivada);
        assertEquals(200, call("POST", "/financas/contas/" + arquivada + "/arquivar", null, dono.token).status);

        var padrao = saldos(dono, "data=2026-12-31");
        assertEquals(200, padrao.status);
        assertEquals(1, padrao.body.get("contas").size(), "a arquivada some da lista (RF-013/RN-015)");
        assertEquals(ativa, padrao.body.get("contas").get(0).get("contaId").asLong());
        assertEquals(10000, padrao.body.get("totalRealizadoCentavos").asLong());
        assertEquals(10000, padrao.body.get("totalPrevistoCentavos").asLong());

        var comArquivadas = saldos(dono, "data=2026-12-31&incluirArquivadas=true");
        assertEquals(200, comArquivadas.status);
        assertEquals(2, comArquivadas.body.get("contas").size());
        JsonNode contaAntiga = contaNoResultado(comArquivadas.body, arquivada);
        assertTrue(contaAntiga.get("arquivada").asBoolean());
        assertEquals(20500, contaAntiga.get("saldoRealizadoCentavos").asLong(),
            "arquivada continua com saldo calculável");
        assertEquals(30500, comArquivadas.body.get("totalRealizadoCentavos").asLong(),
            "pedida explicitamente, entra no total");
        assertEquals(30500, comArquivadas.body.get("totalPrevistoCentavos").asLong());
    }

    @Test
    @DisplayName("CA-isolamento/ADR-0005 — o saldo de um espaço não vê nem soma conta/lançamento de outro")
    void isolamentoEntreEspacos() throws Exception {
        Conta a = conta();
        long contaA = criarConta(a, "Corrente A", 100000, "2026-01-01");
        lancar(a, "RECEITA", 70000, "2026-02-01", "2026-02-01", contaA);

        Conta b = conta();
        long contaB = criarConta(b, "Corrente B", 300, "2026-01-01");

        var respostaA = saldos(a, "data=2026-12-31");
        var respostaB = saldos(b, "data=2026-12-31");

        assertEquals(1, respostaA.body.get("contas").size());
        assertEquals(contaA, respostaA.body.get("contas").get(0).get("contaId").asLong());
        assertEquals(170000, respostaA.body.get("totalRealizadoCentavos").asLong());
        assertEquals(1, respostaB.body.get("contas").size());
        assertEquals(contaB, respostaB.body.get("contas").get(0).get("contaId").asLong());
        assertEquals(300, respostaB.body.get("totalRealizadoCentavos").asLong(),
            "o lançamento do espaço A não entra no saldo de B");
    }

    @Test
    @DisplayName("CA-limite — espaço vazio, saldo inicial negativo, centavos ímpares e pendente de 1 centavo")
    void limitesDeDinheiroEEspacoVazio() throws Exception {
        Conta vazio = conta();
        var semConta = saldos(vazio, null);
        assertEquals(200, semConta.status);
        assertEquals(0, semConta.body.get("contas").size());
        assertEquals(0, semConta.body.get("totalRealizadoCentavos").asLong());
        assertEquals(0, semConta.body.get("totalPrevistoCentavos").asLong());
        assertEquals("BRL", semConta.body.get("moeda").asString());

        Conta dono = conta();
        long contaId = criarConta(dono, "Cheque especial", -5000, "2026-01-01");
        lancar(dono, "RECEITA", 12345, "2026-01-02", "2026-01-02", contaId);
        lancar(dono, "DESPESA", 6789, "2026-01-03", "2026-01-03", contaId);
        lancar(dono, "DESPESA", 1, "2026-01-04", null, contaId);

        var resposta = saldos(dono, "data=2026-12-31");
        JsonNode conta = contaNoResultado(resposta.body, contaId);

        assertEquals(-5000 + 12345 - 6789, conta.get("saldoRealizadoCentavos").asLong(),
            "saldo inicial negativo e centavos ímpares somados exatamente");
        assertEquals(-5000 + 12345 - 6789 - 1, conta.get("saldoPrevistoCentavos").asLong(),
            "pendente de 1 centavo entra inteira");
    }

    @Test
    @DisplayName("D160/D161 — moeda da conta divergente no banco vira 500 genérico (dado corrompido), nunca 422")
    void moedaDaContaDivergenteNoBancoFalhaCom500Generico() throws Exception {
        Conta dono = conta();
        long contaId = criarConta(dono, "Corrente", 100000, "2026-01-01");
        assertEquals(1, jdbc.update("update contas_financeiras set moeda = 'USD' where id = ?", contaId),
            "a divergência é um dado corrompido no banco, não uma entrada do cliente");

        var resposta = saldos(dono, "data=2026-12-31");

        assertEquals(500, resposta.status, String.valueOf(resposta.body));
        assertEquals("ERRO_INTERNO", resposta.body.get("code").asString());
        assertEquals("Erro interno. Tente novamente mais tarde.", resposta.body.get("message").asString());
        assertFalse(resposta.body.toString().contains("USD"), "o detalhe interno não vaza para o cliente");
        assertTrue(resposta.response.headers().firstValue("Content-Type").orElse("")
            .startsWith("application/problem+json"));
    }

    @Test
    @DisplayName("D160 — código de moeda corrompido no banco vira 500 genérico, nunca 400 de entrada")
    void moedaComCodigoInvalidoNoBancoFalhaCom500Generico() throws Exception {
        Conta dono = conta();
        long contaId = criarConta(dono, "Corrente", 100000, "2026-01-01");
        assertEquals(1, jdbc.update("update contas_financeiras set moeda = 'XYZ' where id = ?", contaId));

        var resposta = saldos(dono, "data=2026-12-31");

        assertEquals(500, resposta.status, String.valueOf(resposta.body));
        assertEquals("ERRO_INTERNO", resposta.body.get("code").asString());
        assertEquals("Erro interno. Tente novamente mais tarde.", resposta.body.get("message").asString());
        assertFalse(resposta.body.toString().contains("XYZ"), "o detalhe interno não vaza para o cliente");
    }

    @Test
    @DisplayName("D161/D165/DD-05 — dado legado acima do teto seguro (gravado por SQL) vira 500 genérico, nunca 422")
    void estouroNaLeituraVira500Generico() throws Exception {
        Conta dono = conta();
        long contaId = criarConta(dono, "No limite", 0, "2026-01-01");
        // A API recusa saldo inicial acima de 2^53-1 (DD-05): o cenário é o de uma conta gravada antes da regra.
        assertEquals(1, jdbc.update(
            "update contas_financeiras set saldo_inicial_centavos = ? where id = ?", Long.MAX_VALUE, contaId));
        lancar(dono, "RECEITA", 1, "2026-02-01", "2026-02-01", contaId);

        String correlacao = UUID.randomUUID().toString();
        var response = client.send(HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/api/financas/saldos?data=2026-12-31"))
            .header("Authorization", "Bearer " + dono.token)
            .header("X-Correlation-Id", correlacao)
            .GET().build(), HttpResponse.BodyHandlers.ofString());
        JsonNode body = json.readTree(response.body());

        assertEquals(500, response.statusCode(), String.valueOf(body));
        assertEquals("ERRO_INTERNO", body.get("code").asString());
        assertEquals("Erro interno. Tente novamente mais tarde.", body.get("message").asString());
        assertEquals(correlacao, body.get("correlationId").asString(),
            "o suporte acha o log pela correlação da requisição");
        assertFalse(body.toString().contains("9223372036854775807"), "o saldo inicial gravado não é ecoado");
        assertFalse(body.toString().contains("9223372036854775808"), "o resultado estourado não é ecoado");
        assertFalse(body.toString().contains("ESTOURO_ARITMETICO"), "a leitura não devolve o código de domínio 422");
        assertFalse(body.has("errors"), "500 não tem errors[]: não há campo de entrada a corrigir");
        assertTrue(response.headers().firstValue("Content-Type").orElse("")
            .startsWith("application/problem+json"));
    }

    @Test
    @DisplayName("Contrato §8 — data inválida ou fora de 0001–9999 é 400 com errors[data]; vazio usa o padrão")
    void dataInvalida() throws Exception {
        Conta dono = conta();
        criarConta(dono, "Corrente", 0, "2026-01-01");

        for (String invalida : List.of("abc", "2026-02-30", "2026-13-01", "2026-1-1",
            "31/12/2026", "10000-01-01", "0000-01-01")) {
            var resposta = saldos(dono, "data=" + invalida);
            assertEquals(400, resposta.status, "data: " + invalida);
            assertEquals("VALOR_INVALIDO", resposta.body.get("code").asString(), "data: " + invalida);
            assertEquals("/api/financas/saldos", resposta.body.get("instance").asString());
            assertTrue(temErro(resposta.body, "data"), "errors[data] em " + invalida);
            assertTrue(resposta.response.headers().firstValue("Content-Type").orElse("")
                .startsWith("application/problem+json"));
        }

        var vazio = saldos(dono, "data=");
        assertEquals(200, vazio.status);
        assertEquals(vazio.body.get("hoje").asString(), vazio.body.get("data").asString());
    }

    @Test
    @DisplayName("RN-010/RN-011 — a consulta agregada do repositório é igual à função pura do domínio")
    void consultaAgregadaIgualAFuncaoPura() throws Exception {
        Conta dono = conta();
        long contaId = criarConta(dono, "Comparação", 0, "2026-01-01");
        long destino = criarConta(dono, "Destino da comparação", 0, "2026-01-01");
        Random sorteio = new Random(20261129L);
        for (int i = 0; i < 15; i++) {
            boolean entrada = sorteio.nextBoolean();
            LocalDate competencia = LocalDate.of(2026, 1, 1).plusDays(sorteio.nextInt(0, 330));
            LocalDate pagoEm = sorteio.nextBoolean()
                ? competencia.minusDays(sorteio.nextInt(0, 30)) : null;
            lancar(dono, entrada ? "RECEITA" : "DESPESA", sorteio.nextLong(1, 500_000),
                competencia.toString(), pagoEm == null ? null : pagoEm.toString(), contaId);
        }
        // Uma perna por conta no fixture: o sinal de TRANSFERENCIA (RN-012) também entra na comparação.
        var transferencia = call("POST", "/financas/transferencias", Map.of(
            "contaOrigemId", contaId, "contaDestinoId", destino, "valorCentavos", 12345,
            "data", "2026-07-01", "pagoEm", "2026-07-01", "descricao", "Transferencia da comparacao"),
            dono.token, UUID.randomUUID().toString());
        assertEquals(201, transferencia.status, String.valueOf(transferencia.body));

        LocalDate referencia = LocalDate.of(2026, 12, 31);
        var resposta = saldos(dono, "data=" + referencia);
        assertEquals(200, resposta.status, String.valueOf(resposta.body));
        LocalDate hoje = LocalDate.parse(resposta.body.get("hoje").asString());

        long totalRealizado = 0;
        long totalPrevisto = 0;
        for (long id : List.of(contaId, destino)) {
            JsonNode conta = contaNoResultado(resposta.body, id);
            List<MovimentoSaldo> movimentos = movimentos(dono, id);
            assertEquals(id == contaId ? 16 : 1, movimentos.size(),
                "conta " + id + ": 15 movimentos aleatórios + a perna da transferência (ou só a perna)");

            CalculadoraSaldo.Saldo esperado = CalculadoraSaldo.calcular(
                Dinheiro.de(0, Moeda.BRL), LocalDate.of(2026, 1, 1), movimentos, hoje, referencia);

            assertEquals(esperado.realizado().centavos(), conta.get("saldoRealizadoCentavos").asLong(),
                "conta " + id + ": a consulta agregada precisa concordar com a função pura (RN-010)");
            assertEquals(esperado.previsto().centavos(), conta.get("saldoPrevistoCentavos").asLong(),
                "conta " + id + ": a consulta agregada precisa concordar com a função pura (RN-011)");
            totalRealizado += esperado.realizado().centavos();
            totalPrevisto += esperado.previsto().centavos();
        }
        assertEquals(totalRealizado, resposta.body.get("totalRealizadoCentavos").asLong());
        assertEquals(totalPrevisto, resposta.body.get("totalPrevistoCentavos").asLong());
    }

    /** Movimentos assinados da conta (RN-012) para a função pura; lê o banco direto, sem o serviço. */
    List<MovimentoSaldo> movimentos(Conta dono, long contaId) {
        return jdbc.query(
            "select tipo, direcao_transferencia, valor_centavos, data, pago_em from lancamentos"
                + " where espaco_id = ? and conta_id = ? order by id",
            (linhas, numero) -> new MovimentoSaldo(
                valorAssinado(linhas.getString("tipo"), linhas.getString("direcao_transferencia"),
                    linhas.getLong("valor_centavos")),
                linhas.getObject("data", LocalDate.class),
                linhas.getObject("pago_em", LocalDate.class)),
            espacoDe(dono.id), contaId);
    }

    /** Sinal de RN-012 calculado de forma independente no teste (não usa {@code SinalLancamento}). */
    private static long valorAssinado(String tipo, String direcao, long valorCentavos) {
        return switch (tipo) {
            case "RECEITA" -> valorCentavos;
            case "DESPESA" -> -valorCentavos;
            case "TRANSFERENCIA" -> "ENTRADA".equals(direcao) ? valorCentavos : -valorCentavos;
            default -> throw new IllegalStateException("Tipo sem sinal na comparação: " + tipo);
        };
    }
}
