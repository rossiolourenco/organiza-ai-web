package br.com.organizaai.backend;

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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * F1-T10 — teste ponta a ponta do MVP por HTTP real no H2 (RF-100.1..100.3; RNF-06/RNF-08, ADR-0003/0005/0006).
 *
 * <p>Percorre o fluxo inteiro de uma conta: bootstrap do espaço e das 36 categorias padrão, contas com
 * {@code Idempotency-Key} (replay e 422) e {@code versao} (200/409), receita/despesa paga e pendente,
 * transferência, ajuste, consulta filtrada/paginada, ação em lote, histórico, saldos, resumo, arquivamento e
 * exclusões (409 de registro em uso e 204 dos removíveis). Os valores são <b>exatos</b> em cada ponto; o
 * "hoje" é fixo no relógio da suíte (RN-080). A RLS real e o isolamento com o role restrito ficam no
 * {@code PostgresIntegrationTests}; o isolamento por código está em {@code FinanceiroIsolamentoApiTests}.</p>
 *
 * <p>A tabela {@code lancamentos}/demais tabelas de negócio são criadas pelo Hibernate no perfil local; a trilha
 * e as chaves vêm do espelho H2 da V008 ({@code @Sql}).</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:financas_e2e_api;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=true"
})
@ActiveProfiles("local")
@Sql(scripts = "/financas/v008-h2.sql")
class FinanceiroE2EApiTests {

    /** Instante fixo da suíte: 09:00 de 29/11/2026 em São Paulo, independente da data da máquina (RN-080). */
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
        RelogioAjustavel relogioDeE2E() {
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
            Map.of("nome", "DEMO E2E", "email", email, "senha", "Senha-atual-2026"), null).status);
        var login = call("POST", "/usuarios/login",
            Map.of("email", email, "senha", "Senha-atual-2026"), null);
        // Só o status na mensagem: o corpo do login carrega o token e não pode ir para o relatório de falha.
        assertEquals(200, login.status);
        return new Conta(login.body.get("id").asLong(), login.body.get("token").asString());
    }

    Resultado criarConta(Conta dono, String nome, long saldoInicial, String chave) throws Exception {
        return call("POST", "/financas/contas", Map.of(
            "nome", nome, "tipo", "CORRENTE", "saldoInicialCentavos", saldoInicial,
            "dataSaldoInicial", "2026-01-01"), dono.token, chave);
    }

    long criarContaOk(Conta dono, String nome, long saldoInicial) throws Exception {
        var resposta = criarConta(dono, nome, saldoInicial, UUID.randomUUID().toString());
        assertEquals(201, resposta.status, String.valueOf(resposta.body));
        return resposta.body.get("id").asLong();
    }

    long criarCategoria(Conta dono, String nome, String natureza, Long pai) throws Exception {
        Map<String, Object> dados = new HashMap<>();
        dados.put("nome", nome);
        dados.put("natureza", natureza);
        if (pai != null) {
            dados.put("categoriaPaiId", pai);
        }
        var resposta = call("POST", "/financas/categorias", dados, dono.token, UUID.randomUUID().toString());
        assertEquals(201, resposta.status, String.valueOf(resposta.body));
        return resposta.body.get("id").asLong();
    }

    static long categoria(JsonNode lista, String nome, Long paiId) {
        for (JsonNode categoria : lista) {
            if (!nome.equals(categoria.get("nome").asString())) {
                continue;
            }
            JsonNode pai = categoria.get("categoriaPaiId");
            boolean raiz = pai == null || pai.isNull();
            if (paiId == null ? raiz : !raiz && pai.asLong() == paiId) {
                return categoria.get("id").asLong();
            }
        }
        return fail("categoria '" + nome + "' (pai " + paiId + ") ausente: " + lista);
    }

    Resultado lancamento(Conta dono, String tipo, String descricao, long valor, String data, String pagoEm,
                         long contaId, long categoriaId, String chave) throws Exception {
        Map<String, Object> dados = new HashMap<>();
        dados.put("tipo", tipo);
        dados.put("descricao", descricao);
        dados.put("valorCentavos", valor);
        dados.put("data", data);
        if (pagoEm != null) {
            dados.put("pagoEm", pagoEm);
        }
        dados.put("contaId", contaId);
        dados.put("categoriaId", categoriaId);
        return call("POST", "/financas/lancamentos", dados, dono.token, chave);
    }

    long lancar(Conta dono, String tipo, String descricao, long valor, String data, String pagoEm,
                long contaId, long categoriaId) throws Exception {
        var resposta = lancamento(dono, tipo, descricao, valor, data, pagoEm, contaId, categoriaId,
            UUID.randomUUID().toString());
        assertEquals(201, resposta.status, String.valueOf(resposta.body));
        return resposta.body.get("id").asLong();
    }

    Resultado transferir(Conta dono, long origem, long destino, long valor, String data, String pagoEm,
                         String descricao, String chave) throws Exception {
        Map<String, Object> dados = new HashMap<>();
        dados.put("contaOrigemId", origem);
        dados.put("contaDestinoId", destino);
        dados.put("valorCentavos", valor);
        dados.put("data", data);
        if (pagoEm != null) {
            dados.put("pagoEm", pagoEm);
        }
        dados.put("descricao", descricao);
        return call("POST", "/financas/transferencias", dados, dono.token, chave);
    }

    Resultado ajustar(Conta dono, String direcao, long valor, String data, String pagoEm, long contaId,
                      String descricao) throws Exception {
        Map<String, Object> dados = new HashMap<>();
        dados.put("direcao", direcao);
        dados.put("valorCentavos", valor);
        dados.put("data", data);
        if (pagoEm != null) {
            dados.put("pagoEm", pagoEm);
        }
        dados.put("contaId", contaId);
        dados.put("descricao", descricao);
        return call("POST", "/financas/ajustes", dados, dono.token, UUID.randomUUID().toString());
    }

    Resultado lote(Conta dono, String acao, String pagoEm, List<Map<String, Object>> itens) throws Exception {
        Map<String, Object> dados = new HashMap<>();
        dados.put("acao", acao);
        if (pagoEm != null) {
            dados.put("pagoEm", pagoEm);
        }
        dados.put("itens", itens);
        return call("POST", "/financas/lancamentos/acoes-em-lote", dados, dono.token);
    }

    static Map<String, Object> item(long id, int versao) {
        return Map.of("id", id, "versao", versao);
    }

    static JsonNode contaSaldo(JsonNode corpo, long contaId) {
        for (JsonNode conta : corpo.get("contas")) {
            if (conta.get("contaId").asLong() == contaId) {
                return conta;
            }
        }
        return fail("conta " + contaId + " ausente de /saldos: " + corpo);
    }

    static JsonNode raizDoResumo(JsonNode corpo, String nome) {
        for (JsonNode categoria : corpo.get("despesasPorCategoria")) {
            if (nome.equals(categoria.get("nome").asString())) {
                return categoria;
            }
        }
        return fail("categoria raiz '" + nome + "' ausente do resumo: " + corpo);
    }

    static List<Long> ids(JsonNode consulta) {
        List<Long> ids = new ArrayList<>();
        for (JsonNode item : consulta.get("itens")) {
            ids.add(item.get("id").asLong());
        }
        return ids;
    }

    static boolean pendente(JsonNode lancamento) {
        JsonNode pagoEm = lancamento.get("pagoEm");
        return pagoEm == null || pagoEm.isNull();
    }

    static String location(Resultado resposta) {
        return resposta.response.headers().firstValue("Location").orElse("");
    }

    long espacoDe(long usuarioId) {
        return jdbc.queryForObject("select id from espacos where dono_usuario_id = ?", Long.class, usuarioId);
    }

    int trilha(long espacoId) {
        return jdbc.queryForObject("select count(*) from auditoria_financeira where espaco_id = ?",
            Integer.class, espacoId);
    }

    int trilhaDe(long espacoId, long entidadeId, String operacao) {
        return jdbc.queryForObject("select count(*) from auditoria_financeira where espaco_id = ?"
                + " and entidade = 'LANCAMENTO_FINANCEIRO' and entidade_id = ? and operacao = ?",
            Integer.class, espacoId, entidadeId, operacao);
    }

    @Test
    @DisplayName("F1-T10/CA1..CA5 — MVP ponta a ponta com valores exatos, idempotência, versão, lote, histórico, saldos e resumo")
    void fluxoPontaAPontaDoMvp() throws Exception {
        // ---------------------------------------------------------------- espaço e categorias padrão
        Conta dono = conta();

        var espaco = call("GET", "/financas/espaco", null, dono.token);
        assertEquals(200, espaco.status, String.valueOf(espaco.body));
        assertEquals("Espaço pessoal", espaco.body.get("nome").asString());
        assertEquals("BRL", espaco.body.get("moedaPadrao").asString());
        assertEquals("America/Sao_Paulo", espaco.body.get("fuso").asString());
        assertEquals(1, espaco.body.get("diaInicioMes").asInt());
        long espacoId = espaco.body.get("id").asLong();
        assertEquals(espacoId, espacoDe(dono.id));

        var categorias = call("GET", "/financas/categorias", null, dono.token);
        assertEquals(200, categorias.status, String.valueOf(categorias.body));
        assertEquals(36, categorias.body.size(), "conjunto padrão da F1-T02 (RF-021)");
        int despesas = 0;
        int receitas = 0;
        for (JsonNode categoria : categorias.body) {
            if ("DESPESA".equals(categoria.get("natureza").asString())) {
                despesas++;
            } else if ("RECEITA".equals(categoria.get("natureza").asString())) {
                receitas++;
            }
        }
        assertEquals(30, despesas, "30 linhas de despesa no catálogo padrão");
        assertEquals(6, receitas, "6 linhas de receita no catálogo padrão");
        long moradia = categoria(categorias.body, "Moradia", null);
        long aluguel = categoria(categorias.body, "Aluguel", moradia);
        long energia = categoria(categorias.body, "Energia", moradia);
        long alimentacao = categoria(categorias.body, "Alimentação", null);
        long mercado = categoria(categorias.body, "Mercado", alimentacao);
        long saude = categoria(categorias.body, "Saúde", null);
        long farmacia = categoria(categorias.body, "Farmácia", saude);
        long salario = categoria(categorias.body, "Salário", null);
        long freelance = categoria(categorias.body, "Freelance", null);

        // ---------------------------------------------------------------- contas: idempotência e versão
        String chaveCorrente = UUID.randomUUID().toString();
        var corrente = criarConta(dono, "Corrente", 100000, chaveCorrente);
        assertEquals(201, corrente.status, String.valueOf(corrente.body));
        long contaCorrente = corrente.body.get("id").asLong();
        assertEquals(0, corrente.body.get("versao").asInt());
        assertEquals("/api/financas/contas/" + contaCorrente, location(corrente));

        var replayCorrente = criarConta(dono, "Corrente", 100000, chaveCorrente);
        assertEquals(201, replayCorrente.status, String.valueOf(replayCorrente.body));
        assertEquals(contaCorrente, replayCorrente.body.get("id").asLong(),
            "RN-100: o replay devolve a mesma conta, sem criar outra");
        assertEquals(location(corrente), location(replayCorrente), "o replay devolve o mesmo Location");
        assertEquals(1, jdbc.queryForObject(
            "select count(*) from contas_financeiras where espaco_id = ? and nome = 'Corrente'",
            Integer.class, espacoId), "a chave impediu a conta duplicada");

        var divergente = criarConta(dono, "Corrente divergente", 1, chaveCorrente);
        assertEquals(422, divergente.status, String.valueOf(divergente.body));
        assertEquals("CHAVE_IDEMPOTENCIA_REUTILIZADA", divergente.body.get("code").asString(),
            "RN-101: a mesma chave com outro corpo não é replay");

        long contaPoupanca = criarContaOk(dono, "Poupanca", 0);
        long contaCartao = criarContaOk(dono, "Cartao", 5000);

        var edicao = call("PUT", "/financas/contas/" + contaCorrente, Map.of(
            "nome", "Corrente principal", "tipo", "CORRENTE", "saldoInicialCentavos", 100000,
            "dataSaldoInicial", "2026-01-01", "versao", 0), dono.token);
        assertEquals(200, edicao.status, String.valueOf(edicao.body));
        assertEquals(1, edicao.body.get("versao").asInt());
        var versaoVencida = call("PUT", "/financas/contas/" + contaCorrente, Map.of(
            "nome", "Sobrescrita indevida", "tipo", "CORRENTE", "saldoInicialCentavos", 1,
            "dataSaldoInicial", "2026-01-01", "versao", 0), dono.token);
        assertEquals(409, versaoVencida.status, String.valueOf(versaoVencida.body));
        assertEquals("CONFLITO_CONCORRENCIA", versaoVencida.body.get("code").asString());
        assertEquals("Corrente principal", jdbc.queryForObject(
            "select nome from contas_financeiras where id = ?", String.class, contaCorrente),
            "a versão vencida não alterou a conta");

        // ---------------------------------------------------------------- lançamentos: pago e pendente
        String chaveReceita = UUID.randomUUID().toString();
        var receita = lancamento(dono, "RECEITA", "Salário de novembro", 300000, "2026-11-05",
            "2026-11-05", contaCorrente, salario, chaveReceita);
        assertEquals(201, receita.status, String.valueOf(receita.body));
        long lancamentoReceita = receita.body.get("id").asLong();
        assertEquals(300000, receita.body.get("valorCentavos").asLong());
        assertEquals("BRL", receita.body.get("moeda").asString());
        assertEquals("2026-11-05", receita.body.get("pagoEm").asString());
        assertEquals("/api/financas/lancamentos/" + lancamentoReceita, location(receita));

        var replayReceita = lancamento(dono, "RECEITA", "Salário de novembro", 300000, "2026-11-05",
            "2026-11-05", contaCorrente, salario, chaveReceita);
        assertEquals(201, replayReceita.status, String.valueOf(replayReceita.body));
        assertEquals(lancamentoReceita, replayReceita.body.get("id").asLong(),
            "RN-100: replay do lançamento devolve o mesmo id");
        assertEquals(location(receita), location(replayReceita));

        long lancamentoMercado = lancar(dono, "DESPESA", "Mercado do mês", 45000, "2026-11-10",
            "2026-11-10", contaCorrente, mercado);
        long lancamentoAluguel = lancar(dono, "DESPESA", "Aluguel de novembro", 120000, "2026-11-30",
            null, contaCorrente, aluguel);
        long lancamentoFarmacia = lancar(dono, "DESPESA", "Farmácia", 3500, "2026-11-15",
            "2026-11-15", contaCartao, farmacia);
        long lancamentoEnergia = lancar(dono, "DESPESA", "Energia", 8000, "2026-11-28",
            null, contaCorrente, energia);
        long lancamentoFreela = lancar(dono, "RECEITA", "Freela de dezembro", 20000, "2026-12-05",
            null, contaCorrente, freelance);

        var aluguelPendente = call("GET", "/financas/lancamentos/" + lancamentoAluguel, null, dono.token);
        assertEquals(200, aluguelPendente.status);
        assertTrue(pendente(aluguelPendente.body), "pagoEm nulo = pendente");
        assertEquals(0, aluguelPendente.body.get("versao").asInt());

        // ---------------------------------------------------------------- transferência e ajuste
        var transferencia = transferir(dono, contaCorrente, contaPoupanca, 50000, "2026-11-20",
            "2026-11-20", "Reserva do mês", UUID.randomUUID().toString());
        assertEquals(201, transferencia.status, String.valueOf(transferencia.body));
        String grupo = transferencia.body.get("grupoId").asString();
        assertNotNull(grupo);
        assertEquals(contaCorrente, transferencia.body.get("contaOrigemId").asLong());
        assertEquals(contaPoupanca, transferencia.body.get("contaDestinoId").asLong());
        assertEquals(50000, transferencia.body.get("valorCentavos").asLong());
        assertEquals(0, transferencia.body.get("versao").asInt());
        assertEquals(2, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ? and grupo_transferencia_id = ?",
            Integer.class, espacoId, java.util.UUID.fromString(grupo)),
            "RN-021: o par SAIDA/ENTRADA está na mesma transação");

        var ajuste = ajustar(dono, "POSITIVO", 2500, "2026-11-21", "2026-11-21", contaCorrente,
            "Ajuste de conciliação");
        assertEquals(201, ajuste.status, String.valueOf(ajuste.body));
        long lancamentoAjuste = ajuste.body.get("id").asLong();
        assertEquals("AJUSTE", ajuste.body.get("tipo").asString());
        assertEquals("POSITIVO", ajuste.body.get("direcaoAjuste").asString());
        assertTrue(ajuste.body.get("categoriaId") == null || ajuste.body.get("categoriaId").isNull(),
            "RFC-014.2: ajuste não tem categoria");
        assertEquals("/api/financas/ajustes/" + lancamentoAjuste, location(ajuste));

        // ---------------------------------------------------------------- consulta, filtros e cursor
        var legado = call("GET", "/financas/lancamentos", null, dono.token);
        assertEquals(200, legado.status);
        assertEquals(9, legado.body.size(), "6 lançamentos + 2 pernas + 1 ajuste");
        assertEquals("true", legado.response.headers().firstValue("Deprecation").orElse(""),
            "a rota legada continua com o aviso para o app até a F1-T10");

        var despesasNovembro = call("GET",
            "/financas/lancamentos/consulta?de=2026-11-01&ate=2026-11-30&tipo=DESPESA", null, dono.token);
        assertEquals(200, despesasNovembro.status, String.valueOf(despesasNovembro.body));
        assertEquals(List.of(lancamentoAluguel, lancamentoEnergia, lancamentoFarmacia, lancamentoMercado),
            ids(despesasNovembro.body), "data desc, id desc");

        var porRaiz = call("GET", "/financas/lancamentos/consulta?categoriaId=" + moradia, null, dono.token);
        assertEquals(List.of(lancamentoAluguel, lancamentoEnergia), ids(porRaiz.body),
            "RN-070: filtrar pela raiz inclui as filhas Aluguel/Energia");

        var pendentes = call("GET", "/financas/lancamentos/consulta?status=PENDENTE", null, dono.token);
        assertEquals(List.of(lancamentoFreela, lancamentoAluguel, lancamentoEnergia), ids(pendentes.body),
            "o lote ainda não rodou: freela (05/12), aluguel (30/11) e energia (28/11)");

        var busca = call("GET", "/financas/lancamentos/consulta?texto=aluguel", null, dono.token);
        assertEquals(List.of(lancamentoAluguel), ids(busca.body), "busca sem diferenciar maiúsculas");

        var primeiraPagina = call("GET", "/financas/lancamentos/consulta?tipo=DESPESA&limite=2", null,
            dono.token);
        assertEquals(2, primeiraPagina.body.get("itens").size());
        assertTrue(primeiraPagina.body.get("temMais").asBoolean());
        String cursor = primeiraPagina.body.get("proximoCursor").asString();
        assertNotNull(cursor);
        var segundaPagina = call("GET", "/financas/lancamentos/consulta?tipo=DESPESA&limite=2&cursor="
            + cursor, null, dono.token);
        assertEquals(List.of(lancamentoFarmacia, lancamentoMercado), ids(segundaPagina.body));
        assertFalse(segundaPagina.body.get("temMais").asBoolean());

        // ---------------------------------------------------------------- ação em lote
        var marcarPago = lote(dono, "MARCAR_PAGO", "2026-11-28", List.of(item(lancamentoEnergia, 0)));
        assertEquals(200, marcarPago.status, String.valueOf(marcarPago.body));
        assertEquals(1, marcarPago.body.get("afetados").asInt());
        var energiaPaga = call("GET", "/financas/lancamentos/" + lancamentoEnergia, null, dono.token);
        assertEquals("2026-11-28", energiaPaga.body.get("pagoEm").asString());
        assertEquals(1, energiaPaga.body.get("versao").asInt(), "a versão avança com a edição em lote");

        var marcarPendente = lote(dono, "MARCAR_PENDENTE", null, List.of(item(lancamentoMercado, 0)));
        assertEquals(200, marcarPendente.status, String.valueOf(marcarPendente.body));
        assertEquals(1, marcarPendente.body.get("afetados").asInt());
        var mercadoPendente = call("GET", "/financas/lancamentos/" + lancamentoMercado, null, dono.token);
        assertTrue(pendente(mercadoPendente.body), "MARCAR_PENDENTE volta o lançamento para pendente");

        var loteVencido = lote(dono, "MARCAR_PENDENTE", null, List.of(item(lancamentoMercado, 0)));
        assertEquals(409, loteVencido.status, String.valueOf(loteVencido.body));
        assertEquals("CONFLITO_CONCORRENCIA", loteVencido.body.get("code").asString(),
            "RN-103: a versão vencida recusa o lote inteiro");

        // ---------------------------------------------------------------- histórico (trilha sem PII)
        int trilhaAntesDaLeitura = trilha(espacoId);
        var historicoEnergia = call("GET",
            "/financas/lancamentos/" + lancamentoEnergia + "/historico?limite=1", null, dono.token);
        assertEquals(200, historicoEnergia.status, String.valueOf(historicoEnergia.body));
        assertEquals(1, historicoEnergia.body.get("itens").size());
        assertTrue(historicoEnergia.body.get("temMais").asBoolean());
        JsonNode alteracao = historicoEnergia.body.get("itens").get(0);
        assertEquals("ALTERAR", alteracao.get("operacao").asString());
        assertTrue(alteracao.get("antes").get("pagoEm").isNull());
        assertEquals("2026-11-28", alteracao.get("depois").get("pagoEm").asString());
        assertEquals(dono.id, alteracao.get("autorUsuarioId").asLong());
        assertFalse(alteracao.has("ip"), "o histórico não expõe IP (W13)");
        assertFalse(alteracao.has("userAgent"), "o histórico não expõe user-agent (W13)");
        assertFalse(alteracao.has("espacoId"), "o histórico não expõe o espaço");

        var segundaPaginaHistorico = call("GET", "/financas/lancamentos/" + lancamentoEnergia
            + "/historico?limite=1&cursor=" + historicoEnergia.body.get("proximoCursor").asString(),
            null, dono.token);
        JsonNode criacao = segundaPaginaHistorico.body.get("itens").get(0);
        assertEquals("CRIAR", criacao.get("operacao").asString());
        assertTrue(criacao.get("antes") == null || criacao.get("antes").isNull());
        assertTrue(criacao.get("depois").get("pagoEm").isNull());
        assertFalse(segundaPaginaHistorico.body.get("temMais").asBoolean());
        assertEquals(trilhaAntesDaLeitura, trilha(espacoId), "ler o histórico não grava trilha");

        // ---------------------------------------------------------------- saldos (data 30/11)
        var saldos = call("GET", "/financas/saldos?data=2026-11-30", null, dono.token);
        assertEquals(200, saldos.status, String.valueOf(saldos.body));
        assertEquals("2026-11-29", saldos.body.get("hoje").asString());
        assertEquals("2026-11-30", saldos.body.get("data").asString());
        assertEquals("BRL", saldos.body.get("moeda").asString());
        assertEquals(3, saldos.body.get("contas").size());
        assertEquals(344500, contaSaldo(saldos.body, contaCorrente).get("saldoRealizadoCentavos").asLong(),
            "100000 + 300000 - 8000 - 50000 + 2500; mercado/aluguel pendentes ficam fora do realizado");
        assertEquals(179500, contaSaldo(saldos.body, contaCorrente).get("saldoPrevistoCentavos").asLong(),
            "realizado de hoje - mercado (45000) - aluguel (120000)");
        assertEquals(50000, contaSaldo(saldos.body, contaPoupanca).get("saldoRealizadoCentavos").asLong(),
            "a perna ENTRADA da transferência soma na poupança");
        assertEquals(50000, contaSaldo(saldos.body, contaPoupanca).get("saldoPrevistoCentavos").asLong());
        assertEquals(1500, contaSaldo(saldos.body, contaCartao).get("saldoRealizadoCentavos").asLong(),
            "5000 de saldo inicial - 3500 da farmácia");
        assertEquals(396000, saldos.body.get("totalRealizadoCentavos").asLong());
        assertEquals(231000, saldos.body.get("totalPrevistoCentavos").asLong());

        var saldoHoje = call("GET", "/financas/saldos", null, dono.token);
        assertEquals("2026-11-29", saldoHoje.body.get("data").asString(),
            "sem data, o servidor usa o hoje do fuso do espaço (RN-080)");

        // ---------------------------------------------------------------- resumo do dashboard
        var resumo = call("GET", "/financas/resumo", null, dono.token);
        assertEquals(200, resumo.status, String.valueOf(resumo.body));
        assertEquals("2026-11-29", resumo.body.get("hoje").asString());
        assertEquals("2026-11-01", resumo.body.get("mesInicio").asString());
        assertEquals("2026-11-30", resumo.body.get("mesFim").asString());
        assertEquals(396000, resumo.body.get("saldoTotalCentavos").asLong(),
            "realizado de hoje das três ativas");
        assertEquals(0, resumo.body.get("saldoArquivadasCentavos").asLong());
        assertEquals(231000, resumo.body.get("saldoPrevistoFimMesCentavos").asLong());
        assertEquals(300000, resumo.body.get("receitasMesCentavos").asLong(),
            "só o salário é de novembro; o freela de 05/12 fica fora");
        assertEquals(176500, resumo.body.get("despesasMesCentavos").asLong(),
            "45000 + 120000 + 3500 + 8000, pagas e pendentes, inclusive a do cartão");
        assertEquals(123500, resumo.body.get("resultadoMesCentavos").asLong());
        assertEquals(3, resumo.body.get("despesasPorCategoria").size());
        assertEquals(moradia, resumo.body.get("despesasPorCategoria").get(0).get("categoriaId").asLong(),
            "ordem por valor desc: Moradia (120000 + 8000)");
        assertEquals("Moradia", raizDoResumo(resumo.body, "Moradia").get("nome").asString());
        assertEquals(128000, raizDoResumo(resumo.body, "Moradia").get("centavos").asLong(),
            "RN-060: a raiz soma as filhas Aluguel e Energia");
        assertEquals(45000, raizDoResumo(resumo.body, "Alimentação").get("centavos").asLong());
        assertEquals(3500, raizDoResumo(resumo.body, "Saúde").get("centavos").asLong());
        assertEquals(176500, resumo.body.get("despesasPorCategoria").get(0).get("centavos").asLong()
            + resumo.body.get("despesasPorCategoria").get(1).get("centavos").asLong()
            + resumo.body.get("despesasPorCategoria").get(2).get("centavos").asLong(),
            "a soma das raízes é o despesasMes");
        JsonNode proximas = resumo.body.get("proximasContas");
        assertEquals(2, proximas.size());
        assertEquals("2026-11-30", proximas.get(0).get("data").asString());
        assertEquals("DESPESA", proximas.get(0).get("tipo").asString());
        assertEquals(120000, proximas.get(0).get("valorCentavos").asLong());
        assertEquals("2026-12-05", proximas.get(1).get("data").asString());
        assertEquals("RECEITA", proximas.get(1).get("tipo").asString());
        assertEquals(20000, proximas.get(1).get("valorCentavos").asLong());

        // ---------------------------------------------------------------- arquivamento da conta
        var arquivarCartao = call("POST", "/financas/contas/" + contaCartao + "/arquivar", null, dono.token);
        assertEquals(200, arquivarCartao.status, String.valueOf(arquivarCartao.body));
        assertTrue(arquivarCartao.body.get("arquivada").asBoolean());
        assertEquals(2, call("GET", "/financas/contas", null, dono.token).body.size(),
            "RN-015: a arquivada some da lista padrão");
        assertEquals(3, call("GET", "/financas/contas?incluirArquivadas=true", null, dono.token)
            .body.size());

        var saldosAtivas = call("GET", "/financas/saldos?data=2026-11-30", null, dono.token);
        assertEquals(2, saldosAtivas.body.get("contas").size());
        assertEquals(394500, saldosAtivas.body.get("totalRealizadoCentavos").asLong(),
            "396000 - 1500 do cartão arquivado");
        assertEquals(229500, saldosAtivas.body.get("totalPrevistoCentavos").asLong(),
            "previsto de 30/11 sem o cartão: 179500 da corrente + 50000 da poupança");
        var saldosComArquivadas = call("GET", "/financas/saldos?data=2026-11-30&incluirArquivadas=true",
            null, dono.token);
        assertEquals(3, saldosComArquivadas.body.get("contas").size());
        assertEquals(396000, saldosComArquivadas.body.get("totalRealizadoCentavos").asLong());
        assertEquals(231000, saldosComArquivadas.body.get("totalPrevistoCentavos").asLong());

        var resumoComArquivada = call("GET", "/financas/resumo", null, dono.token);
        assertEquals(394500, resumoComArquivada.body.get("saldoTotalCentavos").asLong(),
            "D243/RN-015: só as ativas no total");
        assertEquals(1500, resumoComArquivada.body.get("saldoArquivadasCentavos").asLong(),
            "a arquivada aparece no bloco separado");
        assertEquals(229500, resumoComArquivada.body.get("saldoPrevistoFimMesCentavos").asLong(),
            "o previsto também é só das ativas");
        assertEquals(176500, resumoComArquivada.body.get("despesasMesCentavos").asLong(),
            "a despesa do cartão continua no fluxo do mês (competência)");
        assertEquals(2, resumoComArquivada.body.get("proximasContas").size());

        // ---------------------------------------------------------------- arquivar/desarquivar categoria
        long categoriaDescartavel = criarCategoria(dono, "Descartável E2E", "DESPESA", null);
        var arquivarCategoria = call("POST", "/financas/categorias/" + categoriaDescartavel + "/arquivar",
            null, dono.token);
        assertEquals(200, arquivarCategoria.status, String.valueOf(arquivarCategoria.body));
        assertTrue(arquivarCategoria.body.get("arquivada").asBoolean());
        assertFalse(listaDeCategorias(dono).contains("Descartável E2E"),
            "categoria arquivada sai da lista padrão");
        assertTrue(call("GET", "/financas/categorias?incluirArquivadas=true", null, dono.token).body
            .toString().contains("Descartável E2E"));
        var desarquivarCategoria = call("POST", "/financas/categorias/" + categoriaDescartavel
            + "/desarquivar", null, dono.token);
        assertEquals(200, desarquivarCategoria.status);
        assertFalse(desarquivarCategoria.body.get("arquivada").asBoolean());

        // ---------------------------------------------------------------- exclusões: 409 e 204
        var contaEmUso = call("DELETE", "/financas/contas/" + contaCartao, null, dono.token);
        assertEquals(409, contaEmUso.status, String.valueOf(contaEmUso.body));
        assertEquals("CONTA_COM_LANCAMENTOS", contaEmUso.body.get("code").asString());
        assertEquals(1, jdbc.queryForObject(
            "select count(*) from contas_financeiras where id = ?", Integer.class, contaCartao),
            "a conta com lançamentos não é apagada (RC-07)");

        var categoriaEmUso = call("DELETE", "/financas/categorias/" + mercado, null, dono.token);
        assertEquals(409, categoriaEmUso.status, String.valueOf(categoriaEmUso.body));
        assertEquals("CATEGORIA_COM_LANCAMENTOS", categoriaEmUso.body.get("code").asString());

        var raizComFilhas = call("DELETE", "/financas/categorias/" + moradia, null, dono.token);
        assertEquals(409, raizComFilhas.status, String.valueOf(raizComFilhas.body));
        assertEquals("CATEGORIA_COM_SUBCATEGORIAS", raizComFilhas.body.get("code").asString(),
            "RC-05: nenhuma exclusão em cascata silenciosa");

        assertEquals(204, call("DELETE", "/financas/lancamentos/" + lancamentoFreela, null, dono.token)
            .status);
        assertEquals(404, call("GET", "/financas/lancamentos/" + lancamentoFreela, null, dono.token).status);

        long pernaSaida = jdbc.queryForObject("select id from lancamentos where espaco_id = ?"
            + " and grupo_transferencia_id = ? and direcao_transferencia = 'SAIDA'", Long.class, espacoId,
            java.util.UUID.fromString(grupo));
        long pernaEntrada = jdbc.queryForObject("select id from lancamentos where espaco_id = ?"
            + " and grupo_transferencia_id = ? and direcao_transferencia = 'ENTRADA'", Long.class, espacoId,
            java.util.UUID.fromString(grupo));
        assertEquals(204, call("DELETE", "/financas/transferencias/" + grupo, null, dono.token).status);
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ? and grupo_transferencia_id = ?",
            Integer.class, espacoId, java.util.UUID.fromString(grupo)),
            "RN-021: excluir o grupo remove as duas pernas");

        assertEquals(204, call("DELETE", "/financas/ajustes/" + lancamentoAjuste, null, dono.token)
            .status, "o ajuste é excluído pela rota própria (RF-014)");
        assertEquals(404, call("GET", "/financas/lancamentos/" + lancamentoAjuste, null, dono.token)
            .status);

        assertEquals(204, call("DELETE", "/financas/categorias/" + categoriaDescartavel, null, dono.token)
            .status, "categoria vazia e desarquivada pode ser excluída");
        long contaTemporaria = criarContaOk(dono, "Temporária E2E", 0);
        assertEquals(204, call("DELETE", "/financas/contas/" + contaTemporaria, null, dono.token).status);

        // ---------------------------------------------------------------- efeito final dos saldos
        var saldosFinais = call("GET", "/financas/saldos?data=2026-11-30&incluirArquivadas=true", null,
            dono.token);
        assertEquals(392000, contaSaldo(saldosFinais.body, contaCorrente)
            .get("saldoRealizadoCentavos").asLong(),
            "344500 + 50000 (transferência excluída) - 2500 (ajuste excluído)");
        assertEquals(227000, contaSaldo(saldosFinais.body, contaCorrente)
            .get("saldoPrevistoCentavos").asLong(), "realizado - mercado (45000) - aluguel (120000)");
        assertEquals(0, contaSaldo(saldosFinais.body, contaPoupanca).get("saldoRealizadoCentavos").asLong());
        assertEquals(1500, contaSaldo(saldosFinais.body, contaCartao).get("saldoRealizadoCentavos").asLong());

        var resumoFinal = call("GET", "/financas/resumo", null, dono.token);
        assertEquals(392000, resumoFinal.body.get("saldoTotalCentavos").asLong());
        assertEquals(1500, resumoFinal.body.get("saldoArquivadasCentavos").asLong());
        assertEquals(227000, resumoFinal.body.get("saldoPrevistoFimMesCentavos").asLong());
        assertEquals(300000, resumoFinal.body.get("receitasMesCentavos").asLong());
        assertEquals(176500, resumoFinal.body.get("despesasMesCentavos").asLong());
        assertEquals(1, resumoFinal.body.get("proximasContas").size(), "só o aluguel de 30/11 restou");
        assertEquals("Aluguel de novembro",
            resumoFinal.body.get("proximasContas").get(0).get("descricao").asString());

        // ---------------------------------------------------------------- centavos ímpares
        // Um valor sem centavos redondos (123457) atravessa criação, leitura, saldos e resumo sem arredondar;
        // o registro é removido no fim do bloco para não alterar os números finais já conferidos.
        long lancamentoImpar = lancar(dono, "DESPESA", "Café e pão", 123457, "2026-11-29", "2026-11-29",
            contaCorrente, mercado);
        var buscadoImpar = call("GET", "/financas/lancamentos/" + lancamentoImpar, null, dono.token);
        assertEquals(200, buscadoImpar.status, String.valueOf(buscadoImpar.body));
        assertEquals(123457, buscadoImpar.body.get("valorCentavos").asLong(),
            "centavos ímpares são gravados e devolvidos sem arredondamento");
        assertEquals("BRL", buscadoImpar.body.get("moeda").asString());
        var saldosImpares = call("GET", "/financas/saldos?data=2026-11-30&incluirArquivadas=true", null,
            dono.token);
        assertEquals(268543, contaSaldo(saldosImpares.body, contaCorrente)
            .get("saldoRealizadoCentavos").asLong(), "392000 - 123457");
        assertEquals(103543, contaSaldo(saldosImpares.body, contaCorrente)
            .get("saldoPrevistoCentavos").asLong(), "227000 - 123457 (o valor é pago, entra nos dois)");
        assertEquals(270043, saldosImpares.body.get("totalRealizadoCentavos").asLong(),
            "268543 da corrente + 1500 do cartão arquivado");
        assertEquals(105043, saldosImpares.body.get("totalPrevistoCentavos").asLong());
        var resumoImpares = call("GET", "/financas/resumo", null, dono.token);
        assertEquals(268543, resumoImpares.body.get("saldoTotalCentavos").asLong());
        assertEquals(1500, resumoImpares.body.get("saldoArquivadasCentavos").asLong());
        assertEquals(103543, resumoImpares.body.get("saldoPrevistoFimMesCentavos").asLong());
        assertEquals(299957, resumoImpares.body.get("despesasMesCentavos").asLong(),
            "176500 + 123457");
        assertEquals(43, resumoImpares.body.get("resultadoMesCentavos").asLong(), "300000 - 299957");
        assertEquals(168457, raizDoResumo(resumoImpares.body, "Alimentação").get("centavos").asLong(),
            "45000 + 123457 na raiz Alimentação");
        assertEquals(299957, resumoImpares.body.get("despesasPorCategoria").get(0).get("centavos").asLong()
            + resumoImpares.body.get("despesasPorCategoria").get(1).get("centavos").asLong()
            + resumoImpares.body.get("despesasPorCategoria").get(2).get("centavos").asLong(),
            "a soma das raízes continua igual ao despesasMes com o valor ímpar");
        assertEquals(204, call("DELETE", "/financas/lancamentos/" + lancamentoImpar, null, dono.token)
            .status);
        var saldosSemImpar = call("GET", "/financas/saldos?data=2026-11-30&incluirArquivadas=true", null,
            dono.token);
        assertEquals(392000, contaSaldo(saldosSemImpar.body, contaCorrente)
            .get("saldoRealizadoCentavos").asLong(), "a exclusão do ímpar devolve o número exato");
        assertEquals(176500, call("GET", "/financas/resumo", null, dono.token)
            .body.get("despesasMesCentavos").asLong());

        // ---------------------------------------------------------------- autenticação e trilha
        assertEquals(401, call("GET", "/financas/resumo", null, null).status);
        assertEquals(401, call("GET", "/financas/lancamentos/" + lancamentoReceita, null, null).status);
        assertEquals(1, trilhaDe(espacoId, lancamentoReceita, "CRIAR"),
            "a criação do salário está na trilha (ADR-0008)");
        assertEquals(1, trilhaDe(espacoId, lancamentoEnergia, "ALTERAR"),
            "o MARCAR_PAGO da energia deixou um ALTERAR");
        assertEquals(1, trilhaDe(espacoId, lancamentoMercado, "ALTERAR"),
            "o MARCAR_PENDENTE do mercado deixou um ALTERAR");
        assertEquals(1, trilhaDe(espacoId, lancamentoFreela, "EXCLUIR"), "a exclusão do freela está na trilha");
        assertEquals(1, trilhaDe(espacoId, lancamentoAjuste, "CRIAR"), "a criação do ajuste está na trilha");
        assertEquals(1, trilhaDe(espacoId, lancamentoAjuste, "EXCLUIR"), "a exclusão do ajuste também");
        assertEquals(2, jdbc.queryForObject("select count(*) from auditoria_financeira where espaco_id = ?"
                + " and entidade = 'LANCAMENTO_FINANCEIRO' and operacao = 'CRIAR' and entidade_id in (?, ?)",
            Integer.class, espacoId, pernaSaida, pernaEntrada),
            "a transferência grava CRIAR nas duas pernas");
        assertEquals(2, jdbc.queryForObject("select count(*) from auditoria_financeira where espaco_id = ?"
                + " and entidade = 'LANCAMENTO_FINANCEIRO' and operacao = 'EXCLUIR' and entidade_id in (?, ?)",
            Integer.class, espacoId, pernaSaida, pernaEntrada),
            "excluir o grupo grava EXCLUIR nas duas pernas");
    }

    private String listaDeCategorias(Conta dono) throws Exception {
        var resposta = call("GET", "/financas/categorias", null, dono.token);
        assertEquals(200, resposta.status);
        return resposta.body.toString();
    }
}
