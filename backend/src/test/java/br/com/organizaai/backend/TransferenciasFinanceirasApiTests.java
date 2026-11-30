package br.com.organizaai.backend;

import br.com.organizaai.backend.financas.dominio.LimiteValorLancamento;
import br.com.organizaai.backend.financas.service.JsonFinanceiro;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T04 — transferências entre contas por HTTP no H2 (RF-030, RN-020..022/100/103/110/112, ADR-0003/0007/0008).
 *
 * <p>A tabela {@code lancamentos} é criada pelo Hibernate com os CHECKs espelhados da V011/V012 (conferidos por
 * {@code TransferenciasMapeamentoTests}); a trilha/chaves vêm do espelho H2 da V008 ({@code @Sql}). A RLS, as FKs
 * compostas e a unicidade parcial de verdade são provadas no {@code PostgresIntegrationTests}/
 * {@code PostgresRlsIsolationTests}; as guardas estáticas da V012 em {@code TransferenciasBaseTests}.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:transferencias_api;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=true"
})
@ActiveProfiles("local")
@Sql(scripts = "/financas/v008-h2.sql")
class TransferenciasFinanceirasApiTests {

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

    Resultado call(String method, String path, Object body, String token) throws Exception {
        return call(method, path, body, token, null);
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
            Map.of("nome", "DEMO Transferências", "email", email, "senha", "Senha-atual-2026"), null).status);
        var login = call("POST", "/usuarios/login",
            Map.of("email", email, "senha", "Senha-atual-2026"), null);
        assertEquals(200, login.status);
        return new Conta(login.body.get("id").asLong(), login.body.get("token").asString());
    }

    long criarConta(Conta conta, String nome, long saldoInicialCentavos) throws Exception {
        var criada = call("POST", "/financas/contas", Map.of(
            "nome", nome, "tipo", "CORRENTE", "saldoInicialCentavos", saldoInicialCentavos,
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
        dados.put("descricao", "Transferência");
        return dados;
    }

    Resultado criarTransferencia(Conta conta, long origem, long destino, long valor) throws Exception {
        return call("POST", "/financas/transferencias", dados(origem, destino, valor), conta.token,
            UUID.randomUUID().toString());
    }

    long espacoDe(long usuarioId) {
        return jdbc.queryForObject("select id from espacos where dono_usuario_id = ?", Long.class, usuarioId);
    }

    int espacosDoUsuario(long usuarioId) {
        return jdbc.queryForObject("select count(*) from espacos where dono_usuario_id = ?",
            Integer.class, usuarioId);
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

    /** {@code errors[]} do Problem Details contém o campo? */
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
    @DisplayName("RN-020/022/112 — criar: 201, duas pernas com o mesmo grupo/direção oposta, sem categoria e trilha")
    void criacaoCriaAsDuasPernasComTrilha() throws Exception {
        Conta conta = conta();
        long corrente = criarConta(conta, "Corrente", 100000);
        long poupanca = criarConta(conta, "Poupança", 0);

        var criada = criarTransferencia(conta, corrente, poupanca, 50000);

        assertEquals(201, criada.status, String.valueOf(criada.body));
        UUID grupo = UUID.fromString(criada.body.get("grupoId").asString());
        assertNotNull(grupo);
        assertEquals(corrente, criada.body.get("contaOrigemId").asLong());
        assertEquals(poupanca, criada.body.get("contaDestinoId").asLong());
        assertEquals(50000, criada.body.get("valorCentavos").asLong());
        assertEquals("BRL", criada.body.get("moeda").asString());
        assertEquals("2026-12-05", criada.body.get("data").asString());
        assertEquals("2026-12-05", criada.body.get("pagoEm").asString());
        assertEquals("Transferência", criada.body.get("descricao").asString());
        assertEquals(0, criada.body.get("versao").asInt());
        assertFalse(criada.body.has("espacoId"), "o espaço não é exposto");
        assertTrue(criada.response.headers().firstValue("Location").isEmpty(),
            "transferência não tem Location: a leitura canônica é a lista");

        long espacoId = espacoDe(conta.id);
        assertEquals(2, lancamentosNoEspaco(espacoId));
        List<Map<String, Object>> pernas = jdbc.queryForList(
            "select id, tipo, direcao_transferencia, conta_id, categoria_id, valor_centavos, moeda, data,"
                + " pago_em, descricao, grupo_transferencia_id from lancamentos where espaco_id = ?"
                + " order by direcao_transferencia", espacoId);
        assertEquals(2, pernas.size());
        assertEquals("TRANSFERENCIA", pernas.get(0).get("tipo"));
        assertEquals("ENTRADA", pernas.get(0).get("direcao_transferencia"));
        assertEquals(poupanca, ((Number) pernas.get(0).get("conta_id")).longValue());
        assertEquals("TRANSFERENCIA", pernas.get(1).get("tipo"));
        assertEquals("SAIDA", pernas.get(1).get("direcao_transferencia"));
        assertEquals(corrente, ((Number) pernas.get(1).get("conta_id")).longValue());
        for (Map<String, Object> perna : pernas) {
            assertNull(perna.get("categoria_id"), "transferência não tem categoria (RN-022)");
            assertEquals(grupo.toString(), perna.get("grupo_transferencia_id").toString(),
                "mesmo grupo nas duas pernas (RN-020)");
            assertEquals(50000L, ((Number) perna.get("valor_centavos")).longValue());
            assertEquals("BRL", perna.get("moeda").toString().trim());
            assertEquals("2026-12-05", perna.get("data").toString());
            assertEquals("2026-12-05", perna.get("pago_em").toString());
            assertEquals("Transferência", perna.get("descricao"));
        }
        assertEquals(0, jdbc.queryForObject(
            "select sum(case when direcao_transferencia = 'ENTRADA' then valor_centavos"
                + " else -valor_centavos end) from lancamentos where espaco_id = ?",
            Long.class, espacoId), "a soma assinada da transferência é zero (RN-012/RN-020)");
        assertEquals(2, trilha(espacoId, "CRIAR"));
        List<String> depois = jdbc.queryForList(
            "select depois from auditoria_financeira where espaco_id = ?"
                + " and entidade = 'LANCAMENTO_FINANCEIRO' and operacao = 'CRIAR'",
            String.class, espacoId);
        for (String retrato : depois) {
            JsonNode no = JsonFinanceiro.ler(retrato);
            assertEquals(grupo.toString(), no.get("grupoTransferenciaId").asString());
            assertTrue(List.of("SAIDA", "ENTRADA").contains(no.get("direcaoTransferencia").asString()));
            assertTrue(no.get("categoriaId").isNull());
        }
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from auditoria_financeira where espaco_id = ?"
                + " and entidade = 'LANCAMENTO_FINANCEIRO' and operacao = 'CRIAR' and antes is not null",
            Integer.class, espacoId), "criação não tem 'antes'");

        var lista = call("GET", "/financas/lancamentos", null, conta.token);
        assertEquals(200, lista.status);
        assertEquals(2, lista.body.size());
        assertFalse(lista.body.get(0).has("espacoId"));
        assertEquals("TRANSFERENCIA", lista.body.get(0).get("tipo").asString());
        assertEquals(grupo.toString(), lista.body.get(0).get("grupoTransferenciaId").asString());
        assertTrue(List.of("SAIDA", "ENTRADA").contains(lista.body.get(0).get("direcaoTransferencia").asString()));
        assertTrue(lista.body.get(0).get("categoriaId").isNull());
    }

    @Test
    @DisplayName("RN-100/101 — replay da mesma chave devolve o mesmo grupo; conteúdo diferente é 422; sem chave 400")
    void idempotenciaDaCriacao() throws Exception {
        Conta conta = conta();
        long origem = criarConta(conta, "Origem", 0);
        long destino = criarConta(conta, "Destino", 0);
        String chave = UUID.randomUUID().toString();
        Map<String, Object> dados = dados(origem, destino, 700);
        Map<String, Object> divergente = dados(origem, destino, 701);

        var primeira = call("POST", "/financas/transferencias", dados, conta.token, chave);
        var segunda = call("POST", "/financas/transferencias", dados, conta.token, chave);
        var outra = call("POST", "/financas/transferencias", divergente, conta.token, chave);

        assertEquals(201, primeira.status, String.valueOf(primeira.body));
        assertEquals(201, segunda.status);
        assertEquals(primeira.body.get("grupoId").asString(), segunda.body.get("grupoId").asString(),
            "o replay devolve a mesma transferência");
        assertTrue(segunda.response.headers().firstValue("Location").isEmpty(),
            "o replay também não devolve Location (D118)");
        assertEquals(422, outra.status);
        assertEquals("CHAVE_IDEMPOTENCIA_REUTILIZADA", outra.body.get("code").asString());
        long espacoId = espacoDe(conta.id);
        assertEquals(2, lancamentosNoEspaco(espacoId), "a criação roda uma única vez (duas pernas)");
        assertEquals(2, trilha(espacoId, "CRIAR"));

        var semChave = call("POST", "/financas/transferencias", dados(origem, destino, 700), conta.token, null);
        assertEquals(400, semChave.status);
        assertEquals("CHAVE_IDEMPOTENCIA_INVALIDA", semChave.body.get("code").asString());
        assertEquals(2, lancamentosNoEspaco(espacoId));
    }

    @Test
    @DisplayName("RN-100 — sem chave em conta nova não cria espaço")
    void semChaveNaoCriaEspaco() throws Exception {
        Conta conta = conta();
        var resultado = call("POST", "/financas/transferencias",
            dados(1, 2, 100), conta.token, null);
        assertEquals(400, resultado.status);
        assertEquals("CHAVE_IDEMPOTENCIA_INVALIDA", resultado.body.get("code").asString());
        assertEquals(0, espacosDoUsuario(conta.id), "a chave é validada antes de resolver o espaço");
    }

    @Test
    @DisplayName("RN-022/CA3 — mesma conta é 422 TRANSFERENCIA_MESMA_CONTA no contaDestinoId, sem gravar")
    void mesmaContaEh422() throws Exception {
        Conta conta = conta();
        long origem = criarConta(conta, "Conta única", 0);

        var resultado = criarTransferencia(conta, origem, origem, 100);

        assertEquals(422, resultado.status, String.valueOf(resultado.body));
        assertEquals("TRANSFERENCIA_MESMA_CONTA", resultado.body.get("code").asString());
        assertTrue(temErro(resultado.body, "contaDestinoId"), String.valueOf(resultado.body));
        assertEquals(0, lancamentosNoEspaco(espacoDe(conta.id)));
        assertEquals(0, trilha(espacoDe(conta.id), "CRIAR"));
    }

    @Test
    @DisplayName("RN-005 — moedas diferentes entre contas e moeda do request divergente são 422")
    void moedasDiferentesEMoedaIncompativel() throws Exception {
        Conta conta = conta();
        long origem = criarConta(conta, "Origem", 0);
        long destino = criarConta(conta, "Destino", 0);
        long espacoId = espacoDe(conta.id);
        jdbc.update("update contas_financeiras set moeda = 'USD' where id = ? and espaco_id = ?", destino, espacoId);
        var diferentes = criarTransferencia(conta, origem, destino, 100);

        jdbc.update("update contas_financeiras set moeda = 'BRL' where id = ? and espaco_id = ?", destino, espacoId);
        Map<String, Object> usd = dados(origem, destino, 100);
        usd.put("moeda", "USD");
        var incompativel = call("POST", "/financas/transferencias", usd, conta.token,
            UUID.randomUUID().toString());

        assertEquals(422, diferentes.status, String.valueOf(diferentes.body));
        assertEquals("MOEDAS_DIFERENTES", diferentes.body.get("code").asString());
        assertTrue(temErro(diferentes.body, "contaDestinoId"), String.valueOf(diferentes.body));
        assertEquals(422, incompativel.status);
        assertEquals("MOEDA_INCOMPATIVEL", incompativel.body.get("code").asString());
        assertEquals(0, lancamentosNoEspaco(espacoDe(conta.id)));
    }

    @Test
    @DisplayName("RN-021/RN-103/CA4 — PUT pelo grupo atualiza as duas pernas e a versão; versão vencida é 409")
    void edicaoEmParComControleOtimista() throws Exception {
        Conta conta = conta();
        long origem = criarConta(conta, "Origem", 0);
        long destino = criarConta(conta, "Destino", 0);
        var criada = criarTransferencia(conta, origem, destino, 50000);
        String grupo = criada.body.get("grupoId").asString();
        long espacoId = espacoDe(conta.id);

        Map<String, Object> atualizacao = dados(origem, destino, 30000);
        atualizacao.put("descricao", "Transferência ajustada");
        atualizacao.put("versao", 0);
        var atualizada = call("PUT", "/financas/transferencias/" + grupo, atualizacao, conta.token);
        var vencida = call("PUT", "/financas/transferencias/" + grupo, atualizacao, conta.token);

        assertEquals(200, atualizada.status, String.valueOf(atualizada.body));
        assertEquals(1, atualizada.body.get("versao").asInt());
        assertEquals(30000, atualizada.body.get("valorCentavos").asLong());
        assertEquals("Transferência ajustada", atualizada.body.get("descricao").asString());
        assertEquals(2, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ? and grupo_transferencia_id = ?"
                + " and valor_centavos = 30000", Integer.class, espacoId, UUID.fromString(grupo)),
            "as duas pernas foram atualizadas");
        assertEquals(1, jdbc.queryForObject(
            "select count(distinct versao) from lancamentos where espaco_id = ? and grupo_transferencia_id = ?",
            Integer.class, espacoId, UUID.fromString(grupo)), "as duas pernas têm a mesma versão");
        assertEquals(409, vencida.status);
        assertEquals("CONFLITO_CONCORRENCIA", vencida.body.get("code").asString());

        // A versão vencida é conferida logo depois de carregar o par: mesma conta (seria 422) e conta inexistente
        // (seria 404) respondem 409, para a sessão velha recarregar em vez de perseguir um erro enganoso.
        Map<String, Object> vencidaMesmaConta = dados(origem, origem, 100);
        vencidaMesmaConta.put("versao", 0);
        var mesmaContaVencida = call("PUT", "/financas/transferencias/" + grupo, vencidaMesmaConta, conta.token);
        Map<String, Object> vencidaContaInexistente = dados(origem, 999999, 100);
        vencidaContaInexistente.put("versao", 0);
        var contaInexistenteVencida = call("PUT", "/financas/transferencias/" + grupo, vencidaContaInexistente,
            conta.token);

        for (var stale : List.of(mesmaContaVencida, contaInexistenteVencida)) {
            assertEquals(409, stale.status, String.valueOf(stale.body));
            assertEquals("CONFLITO_CONCORRENCIA", stale.body.get("code").asString());
        }
        assertEquals(2, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ? and grupo_transferencia_id = ?"
                + " and valor_centavos = 30000", Integer.class, espacoId, UUID.fromString(grupo)),
            "as tentativas vencidas não mudaram o par");

        assertEquals(2, trilha(espacoId, "ALTERAR"));
        List<Map<String, Object>> trilhaAlterar = jdbc.queryForList(
            "select a.entidade_id, l.direcao_transferencia, a.antes, a.depois"
                + " from auditoria_financeira a join lancamentos l on l.id = a.entidade_id"
                + " where a.espaco_id = ? and a.entidade = 'LANCAMENTO_FINANCEIRO' and a.operacao = 'ALTERAR'"
                + " order by a.entidade_id", espacoId);
        assertEquals(2, trilhaAlterar.size());
        Map<String, Map<String, Object>> porDirecao = new HashMap<>();
        for (Map<String, Object> linha : trilhaAlterar) {
            porDirecao.put((String) linha.get("direcao_transferencia"), linha);
        }
        assertEquals(2, porDirecao.size(), "uma linha de trilha por perna/direção");
        for (String direcao : List.of("SAIDA", "ENTRADA")) {
            Map<String, Object> linha = porDirecao.get(direcao);
            assertNotNull(linha, "trilha da perna " + direcao);
            JsonNode antesPerna = JsonFinanceiro.ler(linha.get("antes").toString());
            JsonNode depoisPerna = JsonFinanceiro.ler(linha.get("depois").toString());
            assertEquals(direcao, antesPerna.get("direcaoTransferencia").asString(),
                "antes da perna " + direcao);
            assertEquals(direcao, depoisPerna.get("direcaoTransferencia").asString(),
                "depois da perna " + direcao);
            assertEquals(50000, antesPerna.get("valorCentavos").asLong(), "antes da perna " + direcao);
            assertEquals(30000, depoisPerna.get("valorCentavos").asLong(), "depois da perna " + direcao);
        }

        Map<String, Object> semVersao = dados(origem, destino, 100);
        var invalida = call("PUT", "/financas/transferencias/" + grupo, semVersao, conta.token);
        assertEquals(400, invalida.status);
        assertEquals("DADOS_INVALIDOS", invalida.body.get("code").asString());
        assertTrue(temErro(invalida.body, "versao"), String.valueOf(invalida.body));
    }

    @Test
    @DisplayName("RN-021/CA5 — DELETE pelo grupo remove as duas pernas com trilha; repetir é 404")
    void exclusaoEmPar() throws Exception {
        Conta conta = conta();
        long origem = criarConta(conta, "Origem", 0);
        long destino = criarConta(conta, "Destino", 0);
        var criada = criarTransferencia(conta, origem, destino, 900);
        String grupo = criada.body.get("grupoId").asString();
        long espacoId = espacoDe(conta.id);

        var exclusao = call("DELETE", "/financas/transferencias/" + grupo, null, conta.token);
        var segunda = call("DELETE", "/financas/transferencias/" + grupo, null, conta.token);

        assertEquals(204, exclusao.status);
        assertNull(exclusao.body);
        assertEquals(404, segunda.status);
        assertEquals("NAO_ENCONTRADO", segunda.body.get("code").asString());
        assertEquals(0, lancamentosNoEspaco(espacoId));
        assertEquals(2, trilha(espacoId, "EXCLUIR"));
        List<String> antes = jdbc.queryForList(
            "select antes from auditoria_financeira where espaco_id = ?"
                + " and entidade = 'LANCAMENTO_FINANCEIRO' and operacao = 'EXCLUIR'",
            String.class, espacoId);
        for (String retrato : antes) {
            assertEquals(900, JsonFinanceiro.ler(retrato).get("valorCentavos").asLong());
        }
        assertNull(jdbc.queryForObject(
            "select depois from auditoria_financeira where espaco_id = ?"
                + " and entidade = 'LANCAMENTO_FINANCEIRO' and operacao = 'EXCLUIR' limit 1",
            String.class, espacoId), "exclusão não tem 'depois'");
    }

    @Test
    @DisplayName("D123 — a rota individual de lançamento não edita nem exclui perna de transferência (422)")
    void rotaDeLancamentoRecusaPernaDeTransferencia() throws Exception {
        Conta conta = conta();
        long origem = criarConta(conta, "Origem", 0);
        long destino = criarConta(conta, "Destino", 0);
        var criada = criarTransferencia(conta, origem, destino, 900);
        String grupo = criada.body.get("grupoId").asString();
        long espacoId = espacoDe(conta.id);
        Long idSaida = jdbc.queryForObject(
            "select id from lancamentos where espaco_id = ? and grupo_transferencia_id = ?"
                + " and direcao_transferencia = 'SAIDA'", Long.class, espacoId, UUID.fromString(grupo));

        Map<String, Object> edicao = new HashMap<>();
        edicao.put("tipo", "DESPESA");
        edicao.put("descricao", "Edição indevida");
        edicao.put("valorCentavos", 1);
        edicao.put("data", "2026-12-05");
        edicao.put("contaId", origem);
        edicao.put("categoriaId", 1);
        edicao.put("versao", 0);
        var put = call("PUT", "/financas/lancamentos/" + idSaida, edicao, conta.token);
        var delete = call("DELETE", "/financas/lancamentos/" + idSaida, null, conta.token);
        var get = call("GET", "/financas/lancamentos/" + idSaida, null, conta.token);

        assertEquals(422, put.status);
        assertEquals("TRANSFERENCIA_EM_PAR", put.body.get("code").asString());
        assertEquals(422, delete.status);
        assertEquals("TRANSFERENCIA_EM_PAR", delete.body.get("code").asString());
        assertEquals(200, get.status, "a leitura da perna continua permitida");
        assertEquals("TRANSFERENCIA", get.body.get("tipo").asString());
        assertEquals(2, lancamentosNoEspaco(espacoId), "nenhuma perna foi alterada/excluída");
        assertEquals(2, trilha(espacoId, "CRIAR"));
        assertEquals(0, trilha(espacoId, "ALTERAR"));
        assertEquals(0, trilha(espacoId, "EXCLUIR"));
    }

    @Test
    @DisplayName("CA-isolamento — conta/grupo de outro espaço é 404 em todas as rotas e nada muda")
    void isolamentoEntreEspacos() throws Exception {
        Conta a = conta();
        Conta b = conta();
        long origemA = criarConta(a, "Origem A", 0);
        long destinoA = criarConta(a, "Destino A", 0);
        var criada = criarTransferencia(a, origemA, destinoA, 500);
        String grupoA = criada.body.get("grupoId").asString();
        Map<String, Object> edicao = dados(origemA, destinoA, 1);
        edicao.put("versao", 0);

        var put = call("PUT", "/financas/transferencias/" + grupoA, edicao, b.token);
        var delete = call("DELETE", "/financas/transferencias/" + grupoA, null, b.token);
        var contaAlheia = criarTransferencia(b, origemA, destinoA, 100);
        var listaB = call("GET", "/financas/lancamentos", null, b.token);

        assertEquals(404, put.status);
        assertEquals("NAO_ENCONTRADO", put.body.get("code").asString());
        assertEquals(404, delete.status);
        assertEquals(404, contaAlheia.status, "conta de outro espaço é indistinguível de inexistente");
        assertEquals(0, listaB.body.size(), "cada um só vê o próprio");
        assertEquals(2, call("GET", "/financas/lancamentos", null, a.token).body.size());
        assertEquals(500, jdbc.queryForObject(
            "select valor_centavos from lancamentos where espaco_id = ? and conta_id = ?",
            Long.class, espacoDe(a.id), origemA), "a tentativa de B não mudou o espaço de A");
        assertEquals(0, lancamentosNoEspaco(espacoDe(b.id)));
    }

    @Test
    @DisplayName("D77 — conta arquivada: criação 409; manter a conta histórica na edição é 200; trocar é 409")
    void contaArquivada() throws Exception {
        Conta conta = conta();
        long origem = criarConta(conta, "Origem", 0);
        long destino = criarConta(conta, "Destino", 0);
        long terceira = criarConta(conta, "Terceira", 0);
        var criada = criarTransferencia(conta, origem, destino, 500);
        String grupo = criada.body.get("grupoId").asString();
        assertEquals(200, call("POST", "/financas/contas/" + destino + "/arquivar", null, conta.token).status);
        assertEquals(200, call("POST", "/financas/contas/" + terceira + "/arquivar", null, conta.token).status);

        Map<String, Object> mantendo = dados(origem, destino, 700);
        mantendo.put("versao", 0);
        var permitida = call("PUT", "/financas/transferencias/" + grupo, mantendo, conta.token);
        Map<String, Object> trocando = dados(origem, terceira, 700);
        trocando.put("versao", 1);
        var bloqueada = call("PUT", "/financas/transferencias/" + grupo, trocando, conta.token);
        assertEquals(200, call("POST", "/financas/contas/" + origem + "/arquivar", null, conta.token).status);
        var nova = criarTransferencia(conta, origem, destino, 100);

        assertEquals(200, permitida.status, String.valueOf(permitida.body));
        assertEquals(700, permitida.body.get("valorCentavos").asLong());
        assertEquals(409, bloqueada.status);
        assertEquals("CONTA_ARQUIVADA", bloqueada.body.get("code").asString());
        assertEquals(409, nova.status);
        assertEquals("CONTA_ARQUIVADA", nova.body.get("code").asString());
        assertEquals(destino, jdbc.queryForObject(
            "select conta_id from lancamentos where espaco_id = ? and direcao_transferencia = 'ENTRADA'",
            Long.class, espacoDe(conta.id)), "a troca bloqueada não gravou");
    }

    @Test
    @DisplayName("CA-limite/RN-001 — R$ 0,01 e o teto aceitos; 0/decimal/string/acima do teto são 400; datas e texto")
    void limitesDaTransferencia() throws Exception {
        Conta conta = conta();
        long origem = criarConta(conta, "Origem", 0);
        long destino = criarConta(conta, "Destino", 0);

        var centavo = criarTransferencia(conta, origem, destino, 1);
        var teto = criarTransferencia(conta, origem, destino, LimiteValorLancamento.TETO_CENTAVOS);
        var zero = criarTransferencia(conta, origem, destino, 0);
        var negativo = criarTransferencia(conta, origem, destino, -1);
        var negativoTeto = criarTransferencia(conta, origem, destino, -LimiteValorLancamento.TETO_CENTAVOS);
        Map<String, Object> decimal = dados(origem, destino, 1);
        decimal.put("valorCentavos", 1234.56);
        var decimalResultado = call("POST", "/financas/transferencias", decimal, conta.token,
            UUID.randomUUID().toString());
        Map<String, Object> string = dados(origem, destino, 1);
        string.put("valorCentavos", "1234");
        var stringResultado = call("POST", "/financas/transferencias", string, conta.token,
            UUID.randomUUID().toString());
        Map<String, Object> acima = dados(origem, destino, 1);
        acima.put("valorCentavos", LimiteValorLancamento.TETO_CENTAVOS + 1);
        var acimaResultado = call("POST", "/financas/transferencias", acima, conta.token,
            UUID.randomUUID().toString());

        assertEquals(201, centavo.status, String.valueOf(centavo.body));
        assertEquals(1, centavo.body.get("valorCentavos").asLong());
        assertEquals(201, teto.status, String.valueOf(teto.body));
        assertEquals(LimiteValorLancamento.TETO_CENTAVOS, teto.body.get("valorCentavos").asLong());
        for (var invalido : List.of(zero, negativo, negativoTeto, decimalResultado, stringResultado,
            acimaResultado)) {
            assertEquals(400, invalido.status, String.valueOf(invalido.body));
            assertEquals("DADOS_INVALIDOS", invalido.body.get("code").asString());
            assertTrue(temErro(invalido.body, "valorCentavos") || temErro(invalido.body, "valor"),
                String.valueOf(invalido.body));
        }

        Map<String, Object> descricao200 = dados(origem, destino, 1);
        descricao200.put("descricao", "D" + "x".repeat(199));
        Map<String, Object> descricao201 = dados(origem, destino, 1);
        descricao201.put("descricao", "D" + "x".repeat(200));
        Map<String, Object> descricaoHtml = dados(origem, destino, 1);
        descricaoHtml.put("descricao", "Transferência <script>");
        Map<String, Object> descricaoBidi = dados(origem, destino, 1);
        descricaoBidi.put("descricao", "Transferência\u202E");
        Map<String, Object> dataMinima = dados(origem, destino, 1);
        dataMinima.put("data", "0001-01-01");
        dataMinima.put("pagoEm", null);
        Map<String, Object> dataMaxima = dados(origem, destino, 1);
        dataMaxima.put("data", "9999-12-31");
        dataMaxima.put("pagoEm", "9999-12-31");
        Map<String, Object> dataFora = dados(origem, destino, 1);
        dataFora.put("data", "+999999999-12-31");

        assertEquals(201, call("POST", "/financas/transferencias", descricao200, conta.token,
            UUID.randomUUID().toString()).status);
        assertEquals(400, call("POST", "/financas/transferencias", descricao201, conta.token,
            UUID.randomUUID().toString()).status);
        assertEquals(400, call("POST", "/financas/transferencias", descricaoHtml, conta.token,
            UUID.randomUUID().toString()).status);
        assertEquals(400, call("POST", "/financas/transferencias", descricaoBidi, conta.token,
            UUID.randomUUID().toString()).status);
        var minima = call("POST", "/financas/transferencias", dataMinima, conta.token,
            UUID.randomUUID().toString());
        assertEquals(201, minima.status, String.valueOf(minima.body));
        assertEquals("0001-01-01", minima.body.get("data").asString());
        assertTrue(minima.body.get("pagoEm").isNull(), "pagoEm nulo = pendente");
        var maxima = call("POST", "/financas/transferencias", dataMaxima, conta.token,
            UUID.randomUUID().toString());
        assertEquals(201, maxima.status, String.valueOf(maxima.body));
        assertEquals("9999-12-31", maxima.body.get("pagoEm").asString());
        var fora = call("POST", "/financas/transferencias", dataFora, conta.token,
            UUID.randomUUID().toString());
        assertEquals(400, fora.status);
        assertTrue(temErro(fora.body, "data"), String.valueOf(fora.body));
    }

    @Test
    @DisplayName("RN-022 — categoria, origem e destino ausentes/ inválidos são 400 e nada grava")
    void validacoesDeCamposObrigatorios() throws Exception {
        Conta conta = conta();
        long origem = criarConta(conta, "Origem", 0);
        long destino = criarConta(conta, "Destino", 0);

        Map<String, Object> semOrigem = dados(origem, destino, 1);
        semOrigem.remove("contaOrigemId");
        Map<String, Object> semDestino = dados(origem, destino, 1);
        semDestino.remove("contaDestinoId");
        Map<String, Object> origemZero = dados(origem, destino, 1);
        origemZero.put("contaOrigemId", 0);
        Map<String, Object> semValor = dados(origem, destino, 1);
        semValor.remove("valorCentavos");
        Map<String, Object> semData = dados(origem, destino, 1);
        semData.remove("data");
        Map<String, Object> semDescricao = dados(origem, destino, 1);
        semDescricao.remove("descricao");
        Map<String, Object> descricaoVazia = dados(origem, destino, 1);
        descricaoVazia.put("descricao", "   ");
        Map<String, Object> moedaFormato = dados(origem, destino, 1);
        moedaFormato.put("moeda", "brl");

        for (Map<String, Object> invalido : List.of(semOrigem, semDestino, origemZero, semValor, semData,
            semDescricao, descricaoVazia, moedaFormato)) {
            var resultado = call("POST", "/financas/transferencias", invalido, conta.token,
                UUID.randomUUID().toString());
            assertEquals(400, resultado.status, "payload: " + invalido + " -> " + resultado.body);
            assertEquals("DADOS_INVALIDOS", resultado.body.get("code").asString(),
                "payload: " + invalido + " -> " + resultado.body);
        }
        assertEquals(0, lancamentosNoEspaco(espacoDe(conta.id)));

        var tipoTransferencia = call("POST", "/financas/lancamentos", Map.of(
            "tipo", "TRANSFERENCIA", "descricao", "Direto", "valorCentavos", 1,
            "data", "2026-12-05", "contaId", origem, "categoriaId", 1), conta.token,
            UUID.randomUUID().toString());
        assertEquals(400, tipoTransferencia.status, "a rota de lançamento só cria RECEITA/DESPESA");
        assertEquals("DADOS_INVALIDOS", tipoTransferencia.body.get("code").asString());
    }

    @Test
    @DisplayName("CA-isolamento — UUID malformado em PUT/DELETE é 404, como inexistente")
    void grupoMalformadoEh404() throws Exception {
        Conta conta = conta();
        long origem = criarConta(conta, "Origem", 0);
        long destino = criarConta(conta, "Destino", 0);
        Map<String, Object> edicao = dados(origem, destino, 1);
        edicao.put("versao", 0);

        var put = call("PUT", "/financas/transferencias/nao-e-uuid", edicao, conta.token);
        var delete = call("DELETE", "/financas/transferencias/nao-e-uuid", null, conta.token);

        assertEquals(404, put.status);
        assertEquals("NAO_ENCONTRADO", put.body.get("code").asString());
        assertEquals(404, delete.status);
        assertEquals("NAO_ENCONTRADO", delete.body.get("code").asString());
    }

    @Test
    @DisplayName("RN-020 — lista não mistura contas: cada perna tem o contaId da sua ponta")
    void pernasApontamParaAsPontas() throws Exception {
        Conta conta = conta();
        long origem = criarConta(conta, "Origem", 0);
        long destino = criarConta(conta, "Destino", 0);
        criarTransferencia(conta, origem, destino, 1234);

        var lista = call("GET", "/financas/lancamentos", null, conta.token);
        Long contaDaSaida = null;
        Long contaDaEntrada = null;
        for (JsonNode perna : lista.body) {
            assertEquals("TRANSFERENCIA", perna.get("tipo").asString());
            if ("SAIDA".equals(perna.get("direcaoTransferencia").asString())) {
                contaDaSaida = perna.get("contaId").asLong();
            } else {
                contaDaEntrada = perna.get("contaId").asLong();
            }
        }
        assertEquals(origem, contaDaSaida);
        assertEquals(destino, contaDaEntrada);
        assertNotEquals(contaDaSaida, contaDaEntrada);
    }
}
