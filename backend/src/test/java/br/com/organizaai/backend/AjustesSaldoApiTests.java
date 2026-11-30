package br.com.organizaai.backend;

import br.com.organizaai.backend.financas.dominio.LimiteValorLancamento;
import br.com.organizaai.backend.financas.service.JsonFinanceiro;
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
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T07 — CRUD de ajuste de saldo por HTTP no H2 (RF-014, RN-001/005/012/100/101/103/110/112, ADR-0003/0008).
 *
 * <p>A tabela {@code lancamentos} é criada pelo Hibernate ({@code ddl-auto=create} do perfil local) com os mesmos
 * CHECKs da V011/V012/V013 (espelhados em {@code @Check}); a trilha/chaves vêm do espelho H2 da V008 ({@code @Sql}).
 * A RLS de verdade e o isolamento por espaço no banco real são provados no {@code PostgresIntegrationTests}; aqui o
 * isolamento por código, as bordas de entrada e o reflexo no saldo.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:ajustes_api;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=true"
})
@ActiveProfiles("local")
@Sql(scripts = "/financas/v008-h2.sql")
class AjustesSaldoApiTests {

    /** Instante fixo da suíte: 09:00 de 29/11/2026 em São Paulo (RN-080), para o "hoje" do previsto ser determinístico. */
    private static final String HOJE_FIXO = "2026-11-29T12:00:00Z";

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
            Map.of("nome", "DEMO Ajustes", "email", email, "senha", "Senha-atual-2026"), null).status);
        var login = call("POST", "/usuarios/login",
            Map.of("email", email, "senha", "Senha-atual-2026"), null);
        assertEquals(200, login.status);
        return new Conta(login.body.get("id").asLong(), login.body.get("token").asString());
    }

    long criarConta(Conta dono, String nome, long saldoInicial) throws Exception {
        var resposta = call("POST", "/financas/contas", Map.of(
            "nome", nome, "tipo", "CORRENTE", "saldoInicialCentavos", saldoInicial,
            "dataSaldoInicial", "2026-01-01"), dono.token, UUID.randomUUID().toString());
        assertEquals(201, resposta.status, String.valueOf(resposta.body));
        return resposta.body.get("id").asLong();
    }

    Map<String, Object> dadosAjuste(String direcao, long valorCentavos, String data, String pagoEm, long contaId) {
        Map<String, Object> dados = new HashMap<>();
        dados.put("direcao", direcao);
        dados.put("descricao", "Ajuste de saldo");
        dados.put("valorCentavos", valorCentavos);
        dados.put("data", data);
        if (pagoEm != null) {
            dados.put("pagoEm", pagoEm);
        }
        dados.put("contaId", contaId);
        dados.put("observacao", "Correção");
        return dados;
    }

    Resultado criarAjuste(Conta dono, Map<String, Object> dados) throws Exception {
        return call("POST", "/financas/ajustes", dados, dono.token, UUID.randomUUID().toString());
    }

    Resultado saldos(Conta dono, String query) throws Exception {
        return call("GET", "/financas/saldos" + (query == null ? "" : "?" + query), null, dono.token);
    }

    long espacoDe(long usuarioId) {
        return jdbc.queryForObject("select id from espacos where dono_usuario_id = ?", Long.class, usuarioId);
    }

    int lancamentosNoEspaco(long espacoId) {
        return jdbc.queryForObject("select count(*) from lancamentos where espaco_id = ?",
            Integer.class, espacoId);
    }

    int trilha(long espacoId, String operacao) {
        return jdbc.queryForObject(
            "select count(*) from auditoria_financeira where espaco_id = ?"
                + " and entidade = 'LANCAMENTO_FINANCEIRO' and operacao = ?",
            Integer.class, espacoId, operacao);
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

    static JsonNode contaNoResultado(JsonNode corpo, long contaId) {
        for (JsonNode conta : corpo.get("contas")) {
            if (conta.get("contaId").asLong() == contaId) {
                return conta;
            }
        }
        throw new AssertionError("conta " + contaId + " ausente da resposta: " + corpo);
    }

    @Test
    @DisplayName("RF-014/RN-112 — ajuste POSITIVO: 201, Location, tipo AJUSTE, sem categoria e trilha CRIAR")
    void criacaoPositivaDevolve201LocationETrilha() throws Exception {
        Conta dono = conta();
        long contaId = criarConta(dono, "Corrente", 100000);

        var criado = criarAjuste(dono, dadosAjuste("POSITIVO", 5000, "2026-12-05", "2026-12-05", contaId));

        assertEquals(201, criado.status, criado.body == null ? "" : criado.body.toString());
        long id = criado.body.get("id").asLong();
        assertEquals("/api/financas/ajustes/" + id,
            criado.response.headers().firstValue("Location").orElse(""), "Location da criação");
        assertEquals("AJUSTE", criado.body.get("tipo").asString());
        assertEquals("POSITIVO", criado.body.get("direcaoAjuste").asString());
        assertEquals(5000, criado.body.get("valorCentavos").asLong());
        assertEquals("BRL", criado.body.get("moeda").asString());
        assertEquals("2026-12-05", criado.body.get("data").asString());
        assertEquals("2026-12-05", criado.body.get("pagoEm").asString());
        assertEquals(contaId, criado.body.get("contaId").asLong());
        assertTrue(criado.body.get("categoriaId").isNull(), "ajuste não tem categoria (RF-014.2)");
        assertTrue(criado.body.get("grupoTransferenciaId").isNull());
        assertTrue(criado.body.get("direcaoTransferencia").isNull());
        assertEquals(0, criado.body.get("versao").asInt());
        assertFalse(criado.body.has("espacoId"), "o espaço não é exposto");

        long espacoId = espacoDe(dono.id);
        assertEquals(1, lancamentosNoEspaco(espacoId));
        assertEquals(1, trilha(espacoId, "CRIAR"));
        String depois = jdbc.queryForObject(
            "select depois from auditoria_financeira where espaco_id = ? and entidade = 'LANCAMENTO_FINANCEIRO'"
                + " and operacao = 'CRIAR'", String.class, espacoId);
        JsonNode retrato = JsonFinanceiro.ler(depois);
        assertEquals("AJUSTE", retrato.get("tipo").asString());
        assertEquals("POSITIVO", retrato.get("direcaoAjuste").asString());
        assertTrue(retrato.get("categoriaId").isNull(), "o retrato da trilha tem categoriaId nulo");
        assertNull(jdbc.queryForObject(
            "select antes from auditoria_financeira where espaco_id = ?"
                + " and entidade = 'LANCAMENTO_FINANCEIRO' and operacao = 'CRIAR'",
            String.class, espacoId), "criação não tem 'antes'");
    }

    @Test
    @DisplayName("CA2/RN-012 — ajuste positivo soma e negativo subtrai no saldo realizado; pendente entra no previsto")
    void ajusteRefleteNoSaldo() throws Exception {
        Conta dono = conta();
        long contaId = criarConta(dono, "Corrente", 100000);

        assertEquals(201, criarAjuste(dono,
            dadosAjuste("POSITIVO", 5000, "2026-02-01", "2026-02-01", contaId)).status);
        assertEquals(201, criarAjuste(dono,
            dadosAjuste("NEGATIVO", 2000, "2026-02-02", "2026-02-02", contaId)).status);
        assertEquals(201, criarAjuste(dono,
            dadosAjuste("NEGATIVO", 7000, "2026-03-01", null, contaId)).status);

        var resposta = saldos(dono, "data=2026-12-31");
        assertEquals(200, resposta.status, String.valueOf(resposta.body));
        JsonNode conta = contaNoResultado(resposta.body, contaId);
        assertEquals(100000 + 5000 - 2000, conta.get("saldoRealizadoCentavos").asLong(),
            "ajustes pagos: positivo soma, negativo subtrai (RN-012)");
        assertEquals(100000 + 5000 - 2000 - 7000, conta.get("saldoPrevistoCentavos").asLong(),
            "o ajuste pendente (pagoEm nulo) entra no previsto");
    }

    @Test
    @DisplayName("RN-100/RN-101 — replay da mesma chave devolve o mesmo 201/Location; conteúdo diferente é 422")
    void replayDaMesmaChaveNaoDuplica() throws Exception {
        Conta dono = conta();
        long contaId = criarConta(dono, "Corrente", 100000);
        String chave = UUID.randomUUID().toString();
        Map<String, Object> dados = dadosAjuste("POSITIVO", 5000, "2026-12-05", "2026-12-05", contaId);

        var primeira = call("POST", "/financas/ajustes", dados, dono.token, chave);
        var segunda = call("POST", "/financas/ajustes", dados, dono.token, chave);
        Map<String, Object> divergente = dadosAjuste("POSITIVO", 5000, "2026-12-05", "2026-12-05", contaId);
        divergente.put("valorCentavos", 1);
        var outra = call("POST", "/financas/ajustes", divergente, dono.token, chave);

        assertEquals(201, primeira.status);
        assertEquals(201, segunda.status);
        assertEquals(primeira.body.get("id").asLong(), segunda.body.get("id").asLong());
        assertEquals(primeira.response.headers().firstValue("Location"),
            segunda.response.headers().firstValue("Location"), "o replay devolve o mesmo Location");
        assertEquals(422, outra.status);
        assertEquals("CHAVE_IDEMPOTENCIA_REUTILIZADA", outra.body.get("code").asString());
        assertEquals(1, lancamentosNoEspaco(espacoDe(dono.id)), "a criação roda uma única vez");
        assertEquals(1, trilha(espacoDe(dono.id), "CRIAR"));
    }

    @Test
    @DisplayName("RN-100 — sem Idempotency-Key a criação é 400 e não cria espaço")
    void semChaveDeIdempotenciaFalha() throws Exception {
        Conta dono = conta();
        var resultado = call("POST", "/financas/ajustes", Map.of(
            "direcao", "POSITIVO", "descricao", "Sem chave", "valorCentavos", 1,
            "data", "2026-11-29", "contaId", 1), dono.token, null);

        assertEquals(400, resultado.status);
        assertEquals("CHAVE_IDEMPOTENCIA_INVALIDA", resultado.body.get("code").asString());
        assertEquals(0, jdbc.queryForObject("select count(*) from espacos where dono_usuario_id = ?",
            Integer.class, dono.id), "chave inválida não cria espaço");
    }

    @Test
    @DisplayName("RN-103 — PUT com a versão atual grava e incrementa; versão vencida é 409; sem versão é 400")
    void atualizacaoComControleOtimista() throws Exception {
        Conta dono = conta();
        long contaId = criarConta(dono, "Corrente", 100000);
        long id = criarAjuste(dono, dadosAjuste("POSITIVO", 5000, "2026-12-05", "2026-12-05", contaId))
            .body.get("id").asLong();
        Map<String, Object> atualizacao = dadosAjuste("NEGATIVO", 9900, "2026-12-06", null, contaId);
        atualizacao.put("versao", 0);

        var atualizado = call("PUT", "/financas/ajustes/" + id, atualizacao, dono.token);
        var vencida = call("PUT", "/financas/ajustes/" + id, atualizacao, dono.token);

        assertEquals(200, atualizado.status, atualizado.body == null ? "" : atualizado.body.toString());
        assertEquals(1, atualizado.body.get("versao").asInt());
        assertEquals("NEGATIVO", atualizado.body.get("direcaoAjuste").asString());
        assertEquals(9900, atualizado.body.get("valorCentavos").asLong());
        assertTrue(atualizado.body.get("pagoEm").isNull(), "pagoEm nulo volta para pendente");
        assertEquals(409, vencida.status);
        assertEquals("CONFLITO_CONCORRENCIA", vencida.body.get("code").asString());

        Map<String, Object> semVersao = dadosAjuste("NEGATIVO", 9900, "2026-12-06", null, contaId);
        var semVersaoResultado = call("PUT", "/financas/ajustes/" + id, semVersao, dono.token);
        assertEquals(400, semVersaoResultado.status);
        assertEquals("DADOS_INVALIDOS", semVersaoResultado.body.get("code").asString());
        assertTrue(temErro(semVersaoResultado.body, "versao"), String.valueOf(semVersaoResultado.body));

        long espacoId = espacoDe(dono.id);
        assertEquals("Ajuste de saldo", jdbc.queryForObject(
            "select descricao from lancamentos where id = ?", String.class, id));
        assertEquals(1, trilha(espacoId, "CRIAR"));
        assertEquals(1, trilha(espacoId, "ALTERAR"), "a gravação vencida/sem versão não gera trilha extra");
    }

    @Test
    @DisplayName("RN-110/112 — DELETE exclui (204) e repetir é 404; trilha EXCLUIR")
    void exclusaoDevolve204() throws Exception {
        Conta dono = conta();
        long contaId = criarConta(dono, "Corrente", 100000);
        long id = criarAjuste(dono, dadosAjuste("POSITIVO", 5000, "2026-12-05", "2026-12-05", contaId))
            .body.get("id").asLong();

        var excluido = call("DELETE", "/financas/ajustes/" + id, null, dono.token);
        var repetido = call("DELETE", "/financas/ajustes/" + id, null, dono.token);

        assertEquals(204, excluido.status);
        assertEquals(404, repetido.status);
        assertEquals("NAO_ENCONTRADO", repetido.body.get("code").asString());
        assertEquals(0, lancamentosNoEspaco(espacoDe(dono.id)));
        assertEquals(1, trilha(espacoDe(dono.id), "CRIAR"));
        assertEquals(1, trilha(espacoDe(dono.id), "EXCLUIR"));
        assertNull(jdbc.queryForObject(
            "select depois from auditoria_financeira where espaco_id = ? and operacao = 'EXCLUIR'",
            String.class, espacoDe(dono.id)), "exclusão não tem 'depois'");
    }

    @Test
    @DisplayName("F1-T07 — a rota individual de lançamento recusa o ajuste (422 AJUSTE_EM_ROTA_PROPRIA)")
    void rotaIndividualDeLancamentoRecusaAjuste() throws Exception {
        Conta dono = conta();
        long contaId = criarConta(dono, "Corrente", 100000);
        long id = criarAjuste(dono, dadosAjuste("POSITIVO", 5000, "2026-12-05", "2026-12-05", contaId))
            .body.get("id").asLong();

        Map<String, Object> corpoLancamento = new HashMap<>();
        corpoLancamento.put("tipo", "DESPESA");
        corpoLancamento.put("descricao", "Tentativa");
        corpoLancamento.put("valorCentavos", 1);
        corpoLancamento.put("data", "2026-12-05");
        corpoLancamento.put("contaId", contaId);
        corpoLancamento.put("categoriaId", 1);
        corpoLancamento.put("versao", 0);

        var put = call("PUT", "/financas/lancamentos/" + id, corpoLancamento, dono.token);
        var delete = call("DELETE", "/financas/lancamentos/" + id, null, dono.token);

        assertEquals(422, put.status);
        assertEquals("AJUSTE_EM_ROTA_PROPRIA", put.body.get("code").asString());
        assertEquals(422, delete.status);
        assertEquals("AJUSTE_EM_ROTA_PROPRIA", delete.body.get("code").asString());
        assertEquals(1, lancamentosNoEspaco(espacoDe(dono.id)), "o ajuste permanece intacto");
    }

    @Test
    @DisplayName("Contrato §8 — bordas de entrada: direção/valor/data/moeda/conta inexistente/conta arquivada")
    void bordasDeEntrada() throws Exception {
        Conta dono = conta();
        long contaId = criarConta(dono, "Corrente", 100000);
        String token = dono.token;

        // direção inválida
        var direcao = call("POST", "/financas/ajustes",
            dadosAjuste("LATERAL", 100, "2026-12-05", "2026-12-05", contaId), token, UUID.randomUUID().toString());
        assertEquals(400, direcao.status);
        assertEquals("DADOS_INVALIDOS", direcao.body.get("code").asString());
        assertTrue(temErro(direcao.body, "direcao"), String.valueOf(direcao.body));

        // valor: decimal, zero, negativo e string → 400
        for (Object invalido : new Object[] {1234.56, 0, -1, "50"}) {
            Map<String, Object> dados = dadosAjuste("POSITIVO", 100, "2026-12-05", "2026-12-05", contaId);
            dados.put("valorCentavos", invalido);
            var resposta = call("POST", "/financas/ajustes", dados, token, UUID.randomUUID().toString());
            assertEquals(400, resposta.status, "valor: " + invalido);
            assertTrue(temErro(resposta.body, "valorCentavos"), "valor: " + invalido + " → " + resposta.body);
        }

        // data fora do calendário de negócio (parseável pelo LocalDate, mas ano > 9999)
        Map<String, Object> dataRuim = dadosAjuste("POSITIVO", 100, "+999999999-12-31", "2026-12-05", contaId);
        var dataInvalida = call("POST", "/financas/ajustes", dataRuim, token, UUID.randomUUID().toString());
        assertEquals(400, dataInvalida.status);
        assertTrue(temErro(dataInvalida.body, "data"), String.valueOf(dataInvalida.body));

        // conta inexistente/de outro espaço → 404
        var contaInexistente = call("POST", "/financas/ajustes",
            dadosAjuste("POSITIVO", 100, "2026-12-05", "2026-12-05", 999999), token,
            UUID.randomUUID().toString());
        assertEquals(404, contaInexistente.status);
        assertEquals("NAO_ENCONTRADO", contaInexistente.body.get("code").asString());

        // moeda divergente → 422
        Map<String, Object> moeda = dadosAjuste("POSITIVO", 100, "2026-12-05", "2026-12-05", contaId);
        moeda.put("moeda", "USD");
        var moedaDivergente = call("POST", "/financas/ajustes", moeda, token, UUID.randomUUID().toString());
        assertEquals(422, moedaDivergente.status);
        assertEquals("MOEDA_INCOMPATIVEL", moedaDivergente.body.get("code").asString());

        assertEquals(0, lancamentosNoEspaco(espacoDe(dono.id)), "nenhuma entrada inválida gravou");
    }

    @Test
    @DisplayName("RF-014/RN-014 — ajuste em conta arquivada é 409 e ajuste anterior à data inicial não muda o saldo")
    void contaArquivadaEAncora() throws Exception {
        Conta dono = conta();
        long contaId = criarConta(dono, "Corrente", 100000);
        long arquivada = criarConta(dono, "Antiga", 0);

        // Ajuste anterior à data do saldo inicial (2026-01-01): não entra no saldo (RN-014).
        assertEquals(201, criarAjuste(dono,
            dadosAjuste("POSITIVO", 5000, "2025-12-20", "2025-12-20", contaId)).status);
        var saldo = saldos(dono, "data=2026-12-31");
        assertEquals(100000, contaNoResultado(saldo.body, contaId).get("saldoRealizadoCentavos").asLong(),
            "ajuste anterior à data inicial é ignorado (RN-014)");

        // Conta arquivada não aceita ajuste novo (409 CONTA_ARQUIVADA).
        assertEquals(200, call("POST", "/financas/contas/" + arquivada + "/arquivar", null, dono.token).status);
        var recusado = criarAjuste(dono, dadosAjuste("POSITIVO", 100, "2026-12-05", "2026-12-05", arquivada));
        assertEquals(409, recusado.status);
        assertEquals("CONTA_ARQUIVADA", recusado.body.get("code").asString());
    }

    @Test
    @DisplayName("CA-isolamento/ADR-0005 — o ajuste de um espaço não aparece na lista de outro")
    void isolamentoEntreEspacos() throws Exception {
        Conta a = conta();
        long contaA = criarConta(a, "Corrente A", 0);
        criarAjuste(a, dadosAjuste("POSITIVO", 5000, "2026-02-01", "2026-02-01", contaA));

        Conta b = conta();
        criarConta(b, "Corrente B", 0);

        var listaB = call("GET", "/financas/lancamentos", null, b.token);
        assertEquals(200, listaB.status);
        assertEquals(0, listaB.body.size(), "a lista de B não vê o ajuste de A");

        var ajusteDeA = call("GET", "/financas/lancamentos/" + jdbc.queryForObject(
            "select id from lancamentos where espaco_id = ?", Long.class, espacoDe(a.id)), null, b.token);
        assertEquals(404, ajusteDeA.status, "ajuste de outro espaço é indistinguível de inexistente");
    }

    @Test
    @DisplayName("Contrato §8 — a lista legada, a consulta por tipo e o GET individual devolvem o ajuste")
    void leituraDevolveAjuste() throws Exception {
        Conta dono = conta();
        long contaId = criarConta(dono, "Corrente", 0);
        long id = criarAjuste(dono, dadosAjuste("POSITIVO", 5000, "2026-12-05", "2026-12-05", contaId))
            .body.get("id").asLong();

        var lista = call("GET", "/financas/lancamentos", null, dono.token);
        assertEquals(200, lista.status);
        assertEquals(1, lista.body.size());
        JsonNode linha = lista.body.get(0);
        assertEquals("AJUSTE", linha.get("tipo").asString());
        assertEquals("POSITIVO", linha.get("direcaoAjuste").asString());
        assertEquals(5000, linha.get("valorCentavos").asLong());
        assertEquals("BRL", linha.get("moeda").asString());

        var consulta = call("GET", "/financas/lancamentos/consulta?tipo=AJUSTE", null, dono.token);
        assertEquals(200, consulta.status, String.valueOf(consulta.body));
        assertEquals(1, consulta.body.get("itens").size(), "o filtro tipo=AJUSTE é aceito");
        assertEquals(id, consulta.body.get("itens").get(0).get("id").asLong());
        assertEquals("AJUSTE", consulta.body.get("itens").get(0).get("tipo").asString());
        assertEquals("POSITIVO", consulta.body.get("itens").get(0).get("direcaoAjuste").asString());

        var individual = call("GET", "/financas/lancamentos/" + id, null, dono.token);
        assertEquals(200, individual.status);
        assertEquals("AJUSTE", individual.body.get("tipo").asString());
        assertEquals("POSITIVO", individual.body.get("direcaoAjuste").asString());
        assertEquals(5000, individual.body.get("valorCentavos").asLong());
        assertEquals("BRL", individual.body.get("moeda").asString());
    }

    @Test
    @DisplayName("F1-T07 — o lote recusa o ajuste (422 AJUSTE_EM_ROTA_PROPRIA) sem efeito nem trilha parcial")
    void loteRecusaAjuste() throws Exception {
        Conta dono = conta();
        long contaId = criarConta(dono, "Corrente", 0);
        long id = criarAjuste(dono, dadosAjuste("POSITIVO", 5000, "2026-12-05", "2026-12-05", contaId))
            .body.get("id").asLong();
        long espacoId = espacoDe(dono.id);
        int trilhaAntes = trilha(espacoId, "ALTERAR") + trilha(espacoId, "EXCLUIR");

        for (String acao : List.of("MARCAR_PAGO", "EXCLUIR", "MUDAR_CATEGORIA")) {
            Map<String, Object> corpo = new HashMap<>();
            corpo.put("acao", acao);
            if ("MARCAR_PAGO".equals(acao)) {
                corpo.put("pagoEm", "2026-12-06");
            }
            if ("MUDAR_CATEGORIA".equals(acao)) {
                corpo.put("categoriaId", jdbc.queryForObject(
                    "select id from categorias_financeiras where espaco_id = ? and natureza = 'DESPESA'"
                        + " and categoria_pai_id is null order by id limit 1", Long.class, espacoId));
            }
            corpo.put("itens", List.of(Map.of("id", id, "versao", 0)));
            var resposta = call("POST", "/financas/lancamentos/acoes-em-lote", corpo, dono.token);
            assertEquals(422, resposta.status, acao + " → " + resposta.body);
            assertEquals("AJUSTE_EM_ROTA_PROPRIA", resposta.body.get("code").asString(), acao);
        }

        // O ajuste permanece intacto (tipo, direção e valor) e sem trilha ALTERAR/EXCLUIR.
        assertEquals("AJUSTE", jdbc.queryForObject("select tipo from lancamentos where id = ?", String.class, id));
        assertEquals("POSITIVO", jdbc.queryForObject(
            "select direcao_ajuste from lancamentos where id = ?", String.class, id));
        assertEquals(5000, jdbc.queryForObject("select valor_centavos from lancamentos where id = ?", Long.class, id));
        assertEquals(trilhaAntes, trilha(espacoId, "ALTERAR") + trilha(espacoId, "EXCLUIR"),
            "nenhuma trilha parcial é gravada");
    }

    @Test
    @DisplayName("CA-limite — valor 1, ímpar e teto são aceitos; teto+1 e Long.MAX_VALUE são 400; conta de outro espaço 404")
    void bordasDeValorEContaDeOutroEspaco() throws Exception {
        Conta dono = conta();
        long contaId = criarConta(dono, "Corrente", 0);
        Conta outro = conta();
        criarConta(outro, "Do outro", 0);
        long contaAlheia = jdbc.queryForObject("select id from contas_financeiras where espaco_id = ?",
            Long.class, espacoDe(outro.id));

        var alheia = criarAjuste(dono, dadosAjuste("POSITIVO", 100, "2026-12-05", "2026-12-05", contaAlheia));
        assertEquals(404, alheia.status);
        assertEquals("NAO_ENCONTRADO", alheia.body.get("code").asString());

        assertEquals(201, criarAjuste(dono, dadosAjuste("POSITIVO", 1, "2026-12-05", "2026-12-05", contaId)).status);
        assertEquals(201, criarAjuste(dono, dadosAjuste("NEGATIVO", 12345, "2026-12-05", "2026-12-05", contaId)).status);
        assertEquals(201, criarAjuste(dono, dadosAjuste("POSITIVO", LimiteValorLancamento.TETO_CENTAVOS,
            "2026-12-05", "2026-12-05", contaId)).status);

        for (long invalido : new long[] {LimiteValorLancamento.TETO_CENTAVOS + 1, Long.MAX_VALUE}) {
            Map<String, Object> dados = dadosAjuste("POSITIVO", 100, "2026-12-05", "2026-12-05", contaId);
            dados.put("valorCentavos", invalido);
            var resposta = call("POST", "/financas/ajustes", dados, dono.token, UUID.randomUUID().toString());
            assertEquals(400, resposta.status, "valor " + invalido);
            assertEquals("DADOS_INVALIDOS", resposta.body.get("code").asString(), "valor " + invalido);
            assertTrue(temErro(resposta.body, "valorCentavos"), "valor " + invalido + " → " + resposta.body);
        }
    }

    @Test
    @DisplayName("D77 — editar mantendo a conta arquivada é permitido; trocar para outra arquivada é 409")
    void edicaoEmContaArquivada() throws Exception {
        Conta dono = conta();
        long contaId = criarConta(dono, "Corrente", 0);
        long outra = criarConta(dono, "Outra", 0);
        long id = criarAjuste(dono, dadosAjuste("POSITIVO", 5000, "2026-12-05", "2026-12-05", contaId))
            .body.get("id").asLong();

        assertEquals(200, call("POST", "/financas/contas/" + contaId + "/arquivar", null, dono.token).status);
        assertEquals(200, call("POST", "/financas/contas/" + outra + "/arquivar", null, dono.token).status);

        Map<String, Object> mantendo = dadosAjuste("POSITIVO", 6000, "2026-12-05", "2026-12-05", contaId);
        mantendo.put("versao", 0);
        var mantida = call("PUT", "/financas/ajustes/" + id, mantendo, dono.token);
        assertEquals(200, mantida.status, String.valueOf(mantida.body));
        assertEquals(6000, mantida.body.get("valorCentavos").asLong());

        Map<String, Object> trocando = dadosAjuste("POSITIVO", 7000, "2026-12-05", "2026-12-05", outra);
        trocando.put("versao", 1);
        var trocada = call("PUT", "/financas/ajustes/" + id, trocando, dono.token);
        assertEquals(409, trocada.status);
        assertEquals("CONTA_ARQUIVADA", trocada.body.get("code").asString());
    }

    @Test
    @DisplayName("D225 — versão vencida no PUT responde 409 antes de conta arquivada/moeda divergente")
    void versaoVencidaVenceOutrosErros() throws Exception {
        Conta dono = conta();
        long contaId = criarConta(dono, "Corrente", 0);
        long arquivada = criarConta(dono, "Arquivada", 0);
        long id = criarAjuste(dono, dadosAjuste("POSITIVO", 5000, "2026-12-05", "2026-12-05", contaId))
            .body.get("id").asLong();
        assertEquals(200, call("POST", "/financas/contas/" + arquivada + "/arquivar", null, dono.token).status);

        Map<String, Object> vencidaArquivada = dadosAjuste("POSITIVO", 6000, "2026-12-05", "2026-12-05", arquivada);
        vencidaArquivada.put("versao", 99);
        var r1 = call("PUT", "/financas/ajustes/" + id, vencidaArquivada, dono.token);
        assertEquals(409, r1.status);
        assertEquals("CONFLITO_CONCORRENCIA", r1.body.get("code").asString(),
            "a versão vencida vence o 409 CONTA_ARQUIVADA");

        Map<String, Object> vencidaMoeda = dadosAjuste("POSITIVO", 6000, "2026-12-05", "2026-12-05", contaId);
        vencidaMoeda.put("moeda", "USD");
        vencidaMoeda.put("versao", 99);
        var r2 = call("PUT", "/financas/ajustes/" + id, vencidaMoeda, dono.token);
        assertEquals(409, r2.status);
        assertEquals("CONFLITO_CONCORRENCIA", r2.body.get("code").asString(),
            "a versão vencida vence o 422 MOEDA_INCOMPATIVEL");
    }
}
