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
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T06 — consulta paginada/filtrada, histórico e teto da lista legada por HTTP no H2 (RF-032/RF-033,
 * RN-070/RN-103/RN-112, DD-02).
 *
 * <p>A tabela {@code lancamentos} é criada pelo Hibernate e a trilha/chaves vêm do espelho H2 da V008
 * ({@code @Sql}); a RLS e as FKs reais são provadas no {@code PostgresIntegrationTests}. Aqui: cursor sem
 * repetição, filtros combinados (inclusive raiz → filhas e busca), validação por campo, histórico sem IP/UA,
 * isolamento por espaço e o teto de 1.000 da rota legada com volume de 1.001.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:lancamentos_consulta_api;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=true"
})
@ActiveProfiles("local")
@Sql(scripts = "/financas/v008-h2.sql")
class LancamentosConsultaApiTests {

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
            Map.of("nome", "DEMO Consulta", "email", email, "senha", "Senha-atual-2026"), null).status);
        var login = call("POST", "/usuarios/login",
            Map.of("email", email, "senha", "Senha-atual-2026"), null);
        assertEquals(200, login.status);
        return new Conta(login.body.get("id").asLong(), login.body.get("token").asString());
    }

    long criarConta(Conta conta, String nome) throws Exception {
        var resposta = call("POST", "/financas/contas", Map.of(
            "nome", nome, "tipo", "CORRENTE", "saldoInicialCentavos", 0,
            "dataSaldoInicial", "2026-01-01"), conta.token, UUID.randomUUID().toString());
        assertEquals(201, resposta.status, String.valueOf(resposta.body));
        return resposta.body.get("id").asLong();
    }

    long criarCategoria(Conta conta, String nome, String natureza, Long paiId) throws Exception {
        Map<String, Object> dados = new HashMap<>();
        dados.put("nome", nome);
        dados.put("natureza", natureza);
        if (paiId != null) {
            dados.put("categoriaPaiId", paiId);
        }
        var resposta = call("POST", "/financas/categorias", dados, conta.token, UUID.randomUUID().toString());
        assertEquals(201, resposta.status, String.valueOf(resposta.body));
        return resposta.body.get("id").asLong();
    }

    Resultado criarLancamento(Conta conta, long contaId, long categoriaId, String tipo, String descricao,
                              long valor, String data, String pagoEm, String observacao) throws Exception {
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
        if (observacao != null) {
            dados.put("observacao", observacao);
        }
        return call("POST", "/financas/lancamentos", dados, conta.token, UUID.randomUUID().toString());
    }

    long criarLancamentoOk(Conta conta, long contaId, long categoriaId, String tipo, String descricao,
                           long valor, String data, String pagoEm, String observacao) throws Exception {
        var resposta = criarLancamento(conta, contaId, categoriaId, tipo, descricao, valor, data, pagoEm,
            observacao);
        assertEquals(201, resposta.status, String.valueOf(resposta.body));
        return resposta.body.get("id").asLong();
    }

    Resultado consultar(Conta conta, String query) throws Exception {
        return call("GET", "/financas/lancamentos/consulta" + (query == null ? "" : "?" + query), null,
            conta.token);
    }

    Resultado historico(Conta conta, long id, String query) throws Exception {
        return call("GET", "/financas/lancamentos/" + id + "/historico"
            + (query == null ? "" : "?" + query), null, conta.token);
    }

    long espacoDe(long usuarioId) {
        return jdbc.queryForObject("select id from espacos where dono_usuario_id = ?", Long.class, usuarioId);
    }

    int lancamentosNoEspaco(long espacoId) {
        return jdbc.queryForObject("select count(*) from lancamentos where espaco_id = ?",
            Integer.class, espacoId);
    }

    int trilha(long espacoId) {
        return jdbc.queryForObject("select count(*) from auditoria_financeira where espaco_id = ?",
            Integer.class, espacoId);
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

    static List<Long> ids(JsonNode consulta) {
        List<Long> ids = new ArrayList<>();
        for (JsonNode item : consulta.get("itens")) {
            ids.add(item.get("id").asLong());
        }
        return ids;
    }

    @Test
    @DisplayName("RF-032/CA1 — paginação por cursor: limite, temMais, próxima página e nenhuma repetição")
    void consultaPaginaPorCursorSemRepetir() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta, "Conta consulta");
        long categoria = criarCategoria(conta, "Categoria consulta", "DESPESA", null);
        List<Long> criados = new ArrayList<>();
        for (int dia = 1; dia <= 5; dia++) {
            criados.add(criarLancamentoOk(conta, contaId, categoria, "DESPESA", "Lançamento " + dia, 1000 + dia,
                "2026-11-" + String.format("%02d", dia), "2026-11-" + String.format("%02d", dia), null));
        }

        var primeira = consultar(conta, "limite=2");
        assertEquals(200, primeira.status, String.valueOf(primeira.body));
        assertEquals(2, primeira.body.get("itens").size());
        assertTrue(primeira.body.get("temMais").asBoolean());
        String cursor = primeira.body.get("proximoCursor").asString();
        assertNotNull(cursor);
        assertEquals(criados.get(4), primeira.body.get("itens").get(0).get("id").asLong(),
            "data desc: 05 primeiro");
        assertEquals(criados.get(3), primeira.body.get("itens").get(1).get("id").asLong());
        assertEquals("BRL", primeira.body.get("itens").get(0).get("moeda").asString());
        assertEquals(1005, primeira.body.get("itens").get(0).get("valorCentavos").asLong());
        assertEquals(0, primeira.body.get("itens").get(0).get("versao").asInt());
        assertFalse(primeira.body.get("itens").get(0).has("espacoId"), "o espaço não é exposto");

        var segunda = consultar(conta, "limite=2&cursor=" + cursor);
        assertEquals(200, segunda.status, String.valueOf(segunda.body));
        assertEquals(2, segunda.body.get("itens").size());
        assertTrue(segunda.body.get("temMais").asBoolean());
        assertEquals(criados.get(2), segunda.body.get("itens").get(0).get("id").asLong());
        assertEquals(criados.get(1), segunda.body.get("itens").get(1).get("id").asLong());

        var terceira = consultar(conta, "limite=2&cursor=" + segunda.body.get("proximoCursor").asString());
        assertEquals(200, terceira.status, String.valueOf(terceira.body));
        assertEquals(1, terceira.body.get("itens").size());
        assertFalse(terceira.body.get("temMais").asBoolean());
        assertTrue(terceira.body.get("proximoCursor") == null
            || terceira.body.get("proximoCursor").isNull());

        Set<Long> todos = new HashSet<>();
        for (var pagina : List.of(primeira, segunda, terceira)) {
            for (Long id : ids(pagina.body)) {
                assertTrue(todos.add(id), "id repetido entre páginas: " + id);
            }
        }
        assertEquals(5, todos.size());
        assertEquals(5, lancamentosNoEspaco(espacoDe(conta.id)));
    }

    @Test
    @DisplayName("RF-032/CA1 — última página exatamente cheia: linhas == limite e temMais=false")
    void ultimaPaginaExatamenteCheia() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta, "Conta página cheia");
        long categoria = criarCategoria(conta, "Categoria página cheia", "DESPESA", null);
        for (int dia = 1; dia <= 4; dia++) {
            criarLancamentoOk(conta, contaId, categoria, "DESPESA", "Cheia " + dia, 1000 + dia,
                "2026-11-" + String.format("%02d", dia), null, null);
        }

        var primeira = consultar(conta, "limite=2");
        assertEquals(200, primeira.status, String.valueOf(primeira.body));
        assertEquals(2, primeira.body.get("itens").size());
        assertTrue(primeira.body.get("temMais").asBoolean());

        var segunda = consultar(conta, "limite=2&cursor=" + primeira.body.get("proximoCursor").asString());
        assertEquals(200, segunda.status, String.valueOf(segunda.body));
        assertEquals(2, segunda.body.get("itens").size(), "a última página veio cheia");
        assertFalse(segunda.body.get("temMais").asBoolean(), "linhas == limite e não há mais uma");
        assertTrue(segunda.body.get("proximoCursor") == null
            || segunda.body.get("proximoCursor").isNull());
    }

    @Test
    @DisplayName("RF-032/CA2 — filtros combinados: período, conta, categoria (raiz inclui filha), status, tipo e texto")
    void filtrosCombinados() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta, "Conta filtros");
        long alimentacao = criarCategoria(conta, "Alimentação T06", "DESPESA", null);
        long restaurante = criarCategoria(conta, "Restaurante T06", "DESPESA", alimentacao);
        long mercado = criarCategoria(conta, "Mercado T06", "DESPESA", null);
        long salario = criarCategoria(conta, "Salário T06", "RECEITA", null);

        long almoco = criarLancamentoOk(conta, contaId, alimentacao, "DESPESA", "Almoço", 4290,
            "2026-11-01", "2026-11-01", "Restaurante");
        long jantar = criarLancamentoOk(conta, contaId, restaurante, "DESPESA", "Jantar", 5990,
            "2026-11-02", null, "Pizza");
        long compra = criarLancamentoOk(conta, contaId, mercado, "DESPESA", "Compra", 15990,
            "2026-11-03", "2026-11-03", "Semana");
        long receita = criarLancamentoOk(conta, contaId, salario, "RECEITA", "Pagamento", 500000,
            "2026-11-04", null, null);
        long cemPorCento = criarLancamentoOk(conta, contaId, mercado, "DESPESA", "100% pago", 100,
            "2026-11-05", "2026-11-05", null);

        assertEquals(List.of(jantar, almoco), idsOrdenados(consultar(conta,
            "categoriaId=" + alimentacao).body), "raiz inclui a filha");
        assertEquals(List.of(jantar), idsOrdenados(consultar(conta,
            "categoriaId=" + restaurante).body), "filha é exata");
        assertEquals(5, consultar(conta, "contaId=" + contaId).body.get("itens").size());
        assertEquals(List.of(receita, jantar), idsOrdenados(consultar(conta,
            "status=PENDENTE").body));
        assertEquals(List.of(cemPorCento, compra, almoco), idsOrdenados(consultar(conta,
            "status=PAGO").body));
        assertEquals(List.of(receita), idsOrdenados(consultar(conta, "tipo=RECEITA").body));
        assertEquals(0, consultar(conta, "tipo=TRANSFERENCIA").body.get("itens").size());
        assertEquals(List.of(compra, jantar), idsOrdenados(consultar(conta,
            "de=2026-11-02&ate=2026-11-03").body));
        assertEquals(List.of(almoco), idsOrdenados(consultar(conta, "texto=almo").body));
        assertEquals(List.of(jantar), idsOrdenados(consultar(conta, "texto=JANTAR").body));
        assertEquals(0, consultar(conta, "texto=almoco").body.get("itens").size(),
            "sem fold de acento: almoco não acha Almoço");
        assertEquals(List.of(jantar), idsOrdenados(consultar(conta, "texto=pizza").body),
            "busca na observação");
        assertEquals(List.of(cemPorCento), idsOrdenados(consultar(conta, "texto=%25").body),
            "% é literal");
        assertEquals(0, consultar(conta, "texto=_").body.get("itens").size(), "_ é literal");
        assertEquals(List.of(almoco), idsOrdenados(consultar(conta,
            "de=2026-11-01&ate=2026-11-01&status=PAGO&texto=almo").body), "filtros combinados");

        Conta outra = conta();
        long contaOutra = criarConta(outra, "Conta alheia");
        long categoriaOutra = criarCategoria(outra, "Categoria alheia", "DESPESA", null);
        var alheia = consultar(conta, "contaId=" + contaOutra);
        assertEquals(404, alheia.status);
        assertEquals("NAO_ENCONTRADO", alheia.body.get("code").asString());
        var categoriaAlheia = consultar(conta, "categoriaId=" + categoriaOutra);
        assertEquals(404, categoriaAlheia.status);
        assertEquals(0, consultar(outra, "limite=100").body.get("itens").size(),
            "B não vê lançamentos de A");
    }

    static List<Long> idsOrdenados(JsonNode consulta) {
        return ids(consulta);
    }

    @Test
    @DisplayName("RF-032/CA3 — filtros inválidos: 400 VALOR_INVALIDO com o campo, sem gravar")
    void filtrosInvalidos() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta, "Conta inválida");
        long categoria = criarCategoria(conta, "Categoria inválida", "DESPESA", null);
        criarLancamentoOk(conta, contaId, categoria, "DESPESA", "Válido", 100, "2026-11-29", null, null);
        long espaco = espacoDe(conta.id);
        int antes = lancamentosNoEspaco(espaco);

        assertEquals("de", campoInvalido(consultar(conta, "de=2026-13-01")));
        assertEquals("de", campoInvalido(consultar(conta, "de=+999999999-12-31")));
        assertEquals("ate", campoInvalido(consultar(conta, "de=2026-11-02&ate=2026-11-01")));
        assertEquals("contaId", campoInvalido(consultar(conta, "contaId=0")));
        assertEquals("contaId", campoInvalido(consultar(conta, "contaId=abc")));
        assertEquals("categoriaId", campoInvalido(consultar(conta, "categoriaId=-1")));
        assertEquals("status", campoInvalido(consultar(conta, "status=QUITADO")));
        assertEquals("tipo", campoInvalido(consultar(conta, "tipo=PAGAMENTO_FATURA")));
        assertEquals("limite", campoInvalido(consultar(conta, "limite=0")));
        assertEquals("limite", campoInvalido(consultar(conta, "limite=101")));
        assertEquals("limite", campoInvalido(consultar(conta, "limite=abc")));
        assertEquals("cursor", campoInvalido(consultar(conta, "cursor=abc")));
        assertEquals("texto", campoInvalido(consultar(conta, "texto=" + "x".repeat(101))));

        assertEquals(200, consultar(conta, "de=&ate=&limite=&texto=").status, "vazio = sem filtro");
        assertEquals(antes, lancamentosNoEspaco(espaco), "consulta inválida não grava");
    }

    static String campoInvalido(Resultado resultado) {
        assertEquals(400, resultado.status, String.valueOf(resultado.body));
        assertEquals("VALOR_INVALIDO", resultado.body.get("code").asString());
        JsonNode erros = resultado.body.get("errors");
        assertNotNull(erros, String.valueOf(resultado.body));
        assertTrue(erros.isArray() && !erros.isEmpty(), String.valueOf(resultado.body));
        return erros.get(0).get("campo").asString();
    }

    @Test
    @DisplayName("RF-033/RN-112/CA5 — histórico com antes/depois, autor e cursor; sem IP/UA/espacoId")
    void historicoDoLancamento() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta, "Conta histórico");
        long categoria = criarCategoria(conta, "Categoria histórico", "DESPESA", null);
        long id = criarLancamentoOk(conta, contaId, categoria, "DESPESA", "Almoço", 4290,
            "2026-11-29", "2026-11-29", "Restaurante");
        long espaco = espacoDe(conta.id);
        int trilhaAntes = trilha(espaco);

        var atualizacao = call("PUT", "/financas/lancamentos/" + id, Map.of(
            "tipo", "DESPESA", "descricao", "Almoço de equipe", "valorCentavos", 5990,
            "data", "2026-11-29", "pagoEm", "2026-11-29", "contaId", contaId, "categoriaId", categoria,
            "observacao", "Restaurante", "versao", 0), conta.token);
        assertEquals(200, atualizacao.status, String.valueOf(atualizacao.body));

        var primeira = historico(conta, id, "limite=1");
        assertEquals(200, primeira.status, String.valueOf(primeira.body));
        assertEquals(1, primeira.body.get("itens").size());
        assertTrue(primeira.body.get("temMais").asBoolean());
        JsonNode alterar = primeira.body.get("itens").get(0);
        assertEquals("ALTERAR", alterar.get("operacao").asString());
        assertEquals("Almoço", alterar.get("antes").get("descricao").asString());
        assertEquals("Almoço de equipe", alterar.get("depois").get("descricao").asString());
        assertEquals(conta.id, alterar.get("autorUsuarioId").asLong());
        assertFalse(alterar.get("ocorridoEm").asString().isBlank());
        Instant.parse(alterar.get("ocorridoEm").asString());
        assertFalse(alterar.has("ip"), "IP nunca é exposto");
        assertFalse(alterar.has("userAgent"), "user-agent nunca é exposto");
        assertFalse(alterar.has("espacoId"), "espaço nunca é exposto");

        var segunda = historico(conta, id, "limite=1&cursor=" + primeira.body.get("proximoCursor").asString());
        assertEquals(200, segunda.status, String.valueOf(segunda.body));
        assertEquals(1, segunda.body.get("itens").size());
        assertFalse(segunda.body.get("temMais").asBoolean());
        JsonNode criar = segunda.body.get("itens").get(0);
        assertEquals("CRIAR", criar.get("operacao").asString());
        assertTrue(criar.get("antes") == null || criar.get("antes").isNull());
        assertEquals("Almoço", criar.get("depois").get("descricao").asString());
        assertTrue(segunda.body.get("proximoCursor") == null
            || segunda.body.get("proximoCursor").isNull());

        assertEquals(trilhaAntes + 1, trilha(espaco), "a leitura do histórico não grava trilha");
        assertEquals(404, historico(conta, 999999, null).status);
        assertEquals("limite", campoInvalido(historico(conta, id, "limite=0")));
        assertEquals("limite", campoInvalido(historico(conta, id, "limite=101")));
        assertEquals("cursor", campoInvalido(historico(conta, id, "cursor=abc")));
        assertEquals("limite", campoInvalido(historico(conta, 999999, "limite=0")),
            "entrada inválida é 400 antes do 404");
        assertEquals("cursor", campoInvalido(historico(conta, 999999, "cursor=abc")),
            "entrada inválida é 400 antes do 404");

        Conta outra = conta();
        assertEquals(404, historico(outra, id, null).status, "histórico de outro espaço é 404");
    }

    @Test
    @DisplayName("D94/CA9 — volume: 1.001 linhas, legado 422 CONSULTA_MUITO_AMPLA e consulta em 11 páginas")
    void volumeDaLista() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta, "Conta volume");
        long categoria = criarCategoria(conta, "Categoria volume", "DESPESA", null);
        long espaco = espacoDe(conta.id);
        OffsetDateTime agora = OffsetDateTime.now(ZoneOffset.UTC);
        List<Object[]> linhas = new ArrayList<>();
        for (int i = 0; i < 1001; i++) {
            linhas.add(new Object[] {espaco, "Volume " + i, LocalDate.of(2026, 11, 30), contaId, categoria,
                conta.id, conta.id, agora, agora});
        }
        jdbc.batchUpdate("""
            insert into lancamentos
                (espaco_id, tipo, descricao, valor_centavos, moeda, data, conta_id, categoria_id,
                 criado_por, atualizado_por, criado_em, atualizado_em, versao)
            values (?, 'DESPESA', ?, 100, 'BRL', ?, ?, ?, ?, ?, ?, ?, 0)
            """, linhas);
        assertEquals(1001, lancamentosNoEspaco(espaco));

        var legado = call("GET", "/financas/lancamentos", null, conta.token);
        assertEquals(422, legado.status, String.valueOf(legado.body));
        assertEquals("CONSULTA_MUITO_AMPLA", legado.body.get("code").asString());
        assertTrue(legado.body.get("message").asString().contains("/consulta"));

        Set<Long> vistos = new HashSet<>();
        String cursor = null;
        for (int pagina = 0; pagina < 11; pagina++) {
            String query = "limite=100" + (cursor == null ? "" : "&cursor=" + cursor);
            var resposta = consultar(conta, query);
            assertEquals(200, resposta.status, String.valueOf(resposta.body));
            for (Long id : ids(resposta.body)) {
                assertTrue(vistos.add(id), "id repetido na página " + (pagina + 1) + ": " + id);
            }
            var temMais = resposta.body.get("temMais").asBoolean();
            assertEquals(pagina < 10, temMais, "temMais na página " + (pagina + 1));
            if (!temMais) {
                assertTrue(resposta.body.get("proximoCursor") == null
                    || resposta.body.get("proximoCursor").isNull());
                break;
            }
            cursor = resposta.body.get("proximoCursor").asString();
        }
        assertEquals(1001, vistos.size(), "todas as linhas percorridas uma única vez");

        Long primeiroId = jdbc.queryForObject(
            "select min(id) from lancamentos where espaco_id = ?", Long.class, espaco);
        jdbc.update("delete from lancamentos where id = ?", primeiroId);
        var legadoAbaixoDoTeto = call("GET", "/financas/lancamentos?limite=1&status=PENDENTE", null,
            conta.token);
        assertEquals(200, legadoAbaixoDoTeto.status, "até 1.000 a rota antiga continua array");
        assertEquals(1000, legadoAbaixoDoTeto.body.size(), "filtros da rota nova são ignorados na legada");
        assertEquals("true", legadoAbaixoDoTeto.response.headers().firstValue("Deprecation").orElse(""),
            "a rota legada anuncia a depreciação");
    }

    @Test
    @DisplayName("RF-032/CA12 — consulta não expõe espaço e não altera lançamentos/trilha")
    void consultaNaoAlteraNada() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta, "Conta leitura");
        long categoria = criarCategoria(conta, "Categoria leitura", "DESPESA", null);
        criarLancamentoOk(conta, contaId, categoria, "DESPESA", "Leitura", 100, "2026-11-29", null, null);
        long espaco = espacoDe(conta.id);
        int trilhaAntes = trilha(espaco);
        var versaoAntes = jdbc.queryForObject("select versao from lancamentos where espaco_id = ?",
            Integer.class, espaco);

        var resposta = consultar(conta, "limite=50");
        assertEquals(200, resposta.status);
        assertEquals(trilhaAntes, trilha(espaco));
        assertEquals(versaoAntes, jdbc.queryForObject("select versao from lancamentos where espaco_id = ?",
            Integer.class, espaco));
        assertFalse(resposta.body.toString().contains("espacoId"), "a resposta não expõe o espaço");
    }
}
