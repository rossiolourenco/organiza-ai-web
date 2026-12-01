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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T10 — isolamento geral entre dois espaços por HTTP real no H2 (RF-100.4..100.6; RNF-06, ADR-0005/0006).
 *
 * <p>Dois espaços completos (contas, categorias, lançamentos, transferência e ajuste). O espaço B tenta, pelos
 * ids de A, todas as leituras e escritas financeiras: contas/categorias (GET, PUT, DELETE, arquivar e
 * desarquivar), lançamentos (GET/PUT/DELETE), histórico, lote (inclusive misto com um item próprio),
 * transferência (PUT/DELETE do grupo) e ajuste (PUT/DELETE), e ainda cria conta/categoria/lançamento/
 * transferência/ajuste com ids de A no corpo. O caminho do dono é exercitado com <b>200</b> antes de cada par de
 * 404 cujo sucesso não é coberto por outro teste, então o 404 não pode ser explicado por payload inválido
 * (o {@code PUT} da transferência usa as duas contas de B, que aceitariam o mesmo corpo). A resposta precisa ser
 * <b>404 idêntico ao de um id inexistente</b> na mesma rota (status, {@code code} e {@code message}), sem
 * nome/descrição/valor do outro espaço, e o estado e a trilha do dono não podem mudar. A mesma
 * {@code Idempotency-Key} usada por A e por B cria um registro em cada espaço. As listas, a consulta, os saldos e
 * o resumo de B só trazem os dados de B, com valores exatos.</p>
 *
 * <p>A RLS de verdade (o que impede a leitura mesmo com um bug de repositório) é provada no
 * {@code PostgresIntegrationTests} com o role restrito; aqui o foco é o caminho de código de ponta a ponta.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:financas_isolamento_api;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=true"
})
@ActiveProfiles("local")
@Sql(scripts = "/financas/v008-h2.sql")
class FinanceiroIsolamentoApiTests {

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
        RelogioAjustavel relogioDeIsolamento() {
            return new RelogioAjustavel(Instant.parse(HOJE_FIXO), ZoneOffset.UTC);
        }
    }

    record Resultado(int status, JsonNode body, HttpResponse<String> response) {
    }

    record Conta(long id, String token) {
    }

    /** Os dois espaços com um recurso de cada tipo em A e o mínimo em B (duas contas, uma categoria e um lançamento). */
    record Cenario(Conta a, long espacoA, long contaCorrenteA, long contaPoupancaA, long categoriaRaizA,
                   long categoriaFilhaA, long lancamentoA, String grupoTransferenciaA, long pernaSaidaA,
                   long ajusteA, Conta b, long espacoB, long contaB, long contaB2, long categoriaB,
                   long lancamentoB) {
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
            Map.of("nome", "DEMO Isolamento", "email", email, "senha", "Senha-atual-2026"), null).status);
        var login = call("POST", "/usuarios/login",
            Map.of("email", email, "senha", "Senha-atual-2026"), null);
        // Só o status na mensagem: o corpo do login carrega o token e não pode ir para o relatório de falha.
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

    long lancar(Conta dono, String tipo, String descricao, long valor, String data, String pagoEm,
                long contaId, long categoriaId) throws Exception {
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
        var resposta = call("POST", "/financas/lancamentos", dados, dono.token,
            UUID.randomUUID().toString());
        assertEquals(201, resposta.status, String.valueOf(resposta.body));
        return resposta.body.get("id").asLong();
    }

    Cenario cenario() throws Exception {
        Conta a = conta();
        long espacoA = espaco(a);
        long contaCorrenteA = criarConta(a, "Corrente A", 100000);
        long contaPoupancaA = criarConta(a, "Poupanca A", 0);
        long categoriaRaizA = criarCategoria(a, "Categoria A", "DESPESA", null);
        long categoriaFilhaA = criarCategoria(a, "Filha A", "DESPESA", categoriaRaizA);
        long lancamentoA = lancar(a, "DESPESA", "Despesa A", 7000, "2026-11-05", "2026-11-05",
            contaCorrenteA, categoriaFilhaA);
        var transferencia = call("POST", "/financas/transferencias", Map.of(
            "contaOrigemId", contaCorrenteA, "contaDestinoId", contaPoupancaA, "valorCentavos", 1000,
            "data", "2026-11-10", "pagoEm", "2026-11-10", "descricao", "Reserva A"), a.token,
            UUID.randomUUID().toString());
        assertEquals(201, transferencia.status, String.valueOf(transferencia.body));
        String grupo = transferencia.body.get("grupoId").asString();
        long pernaSaida = jdbc.queryForObject("select id from lancamentos where espaco_id = ?"
            + " and grupo_transferencia_id = ? and direcao_transferencia = 'SAIDA'", Long.class,
            espacoA, UUID.fromString(grupo));
        var ajuste = call("POST", "/financas/ajustes", Map.of(
            "direcao", "POSITIVO", "valorCentavos", 500, "data", "2026-11-12", "pagoEm", "2026-11-12",
            "contaId", contaCorrenteA, "descricao", "Ajuste A"), a.token, UUID.randomUUID().toString());
        assertEquals(201, ajuste.status, String.valueOf(ajuste.body));
        long ajusteA = ajuste.body.get("id").asLong();

        Conta b = conta();
        long espacoB = espaco(b);
        long contaB = criarConta(b, "Corrente B", 20000);
        long contaB2 = criarConta(b, "Poupanca B", 0);
        long categoriaB = criarCategoria(b, "Categoria B", "DESPESA", null);
        long lancamentoB = lancar(b, "DESPESA", "Despesa B", 500, "2026-11-30", null, contaB, categoriaB);
        return new Cenario(a, espacoA, contaCorrenteA, contaPoupancaA, categoriaRaizA, categoriaFilhaA,
            lancamentoA, grupo, pernaSaida, ajusteA, b, espacoB, contaB, contaB2, categoriaB, lancamentoB);
    }

    long espaco(Conta dono) throws Exception {
        var resposta = call("GET", "/financas/espaco", null, dono.token);
        assertEquals(200, resposta.status, String.valueOf(resposta.body));
        return resposta.body.get("id").asLong();
    }

    int trilha(long espacoId) {
        return jdbc.queryForObject("select count(*) from auditoria_financeira where espaco_id = ?",
            Integer.class, espacoId);
    }

    static Map<String, Object> item(long id, int versao) {
        return Map.of("id", id, "versao", versao);
    }

    static void mesmo404(String contexto, Resultado alheio, Resultado inexistente) {
        assertEquals(404, alheio.status, contexto + ": " + alheio.body);
        assertEquals(404, inexistente.status, contexto + " (referência): " + inexistente.body);
        assertEquals("NAO_ENCONTRADO", alheio.body.get("code").asString(),
            contexto + ": o 404 de recurso alheio usa o código de domínio, não um código próprio");
        assertEquals(inexistente.body.get("code").asString(), alheio.body.get("code").asString(), contexto);
        assertEquals(inexistente.body.get("message").asString(), alheio.body.get("message").asString(),
            contexto + " — o 404 não pode revelar que o recurso existe em outro espaço");
        String corpo = corpoDoErro(alheio.body);
        for (String nome : List.of("Corrente A", "Categoria A", "Filha A", "Despesa A", "Reserva A",
            "Ajuste A")) {
            assertFalse(corpo.contains(nome), contexto + ": nome de A no corpo");
        }
        // Valores de A (saldo inicial, despesa, transferência e ajuste): nenhum campo do erro os carrega.
        for (String valor : List.of("100000", "7000", "1000", "500")) {
            assertFalse(corpo.contains(valor), contexto + ": valor de A (" + valor + ") no corpo");
        }
        assertFalse(alheio.body.has("valorCentavos"), contexto);
        assertFalse(alheio.body.has("saldoInicialCentavos"), contexto);
    }

    /**
     * Campos do corpo de erro que podem carregar texto/valor — todos, menos {@code instance}/{@code type}, cujo path
     * pedido carrega o id de A e não é vazamento.
     */
    static String corpoDoErro(JsonNode body) {
        StringBuilder texto = new StringBuilder();
        for (String campo : List.of("code", "title", "message", "detail", "status", "errors")) {
            JsonNode valor = body.get(campo);
            if (valor != null) {
                texto.append(valor).append(' ');
            }
        }
        return texto.toString();
    }

    int contar(String tabela, long espacoId) {
        return jdbc.queryForObject("select count(*) from " + tabela + " where espaco_id = ?", Integer.class,
            espacoId);
    }

    int contarContasComNome(long espacoId, String nome) {
        return jdbc.queryForObject("select count(*) from contas_financeiras where espaco_id = ? and nome = ?",
            Integer.class, espacoId, nome);
    }

    static JsonNode contaSaldo(JsonNode corpo, long contaId) {
        for (JsonNode conta : corpo.get("contas")) {
            if (conta.get("contaId").asLong() == contaId) {
                return conta;
            }
        }
        throw new AssertionError("conta " + contaId + " ausente de /saldos: " + corpo);
    }

    @Test
    @DisplayName("RF-100.4/100.5 — B não lê/altera/exclui conta, categoria, lançamento, histórico, transferência, ajuste nem lote de A")
    void recursosDoOutroEspacoSao404EmTodasAsRotas() throws Exception {
        Cenario c = cenario();

        // ---- caminho do dono com 200 nas rotas cujo sucesso não é provado em outro teste: o 404 de B não pode
        //      ser explicado por payload inválido (e a edição do dono não muda nome/descrição/valor do recurso).
        var categoriaDono = call("PUT", "/financas/categorias/" + c.categoriaFilhaA(), Map.of(
            "nome", "Filha A", "cor", "#123456", "versao", 0), c.a().token());
        assertEquals(200, categoriaDono.status, String.valueOf(categoriaDono.body));
        var lancamentoDono = call("PUT", "/financas/lancamentos/" + c.lancamentoA(), Map.of(
            "tipo", "DESPESA", "descricao", "Despesa A", "valorCentavos", 7000, "data", "2026-11-05",
            "pagoEm", "2026-11-05", "contaId", c.contaCorrenteA(), "categoriaId", c.categoriaFilhaA(),
            "versao", 0), c.a().token());
        assertEquals(200, lancamentoDono.status, String.valueOf(lancamentoDono.body));
        var transferenciaDono = call("PUT", "/financas/transferencias/" + c.grupoTransferenciaA(), Map.of(
            "contaOrigemId", c.contaCorrenteA(), "contaDestinoId", c.contaPoupancaA(), "valorCentavos",
            1000, "data", "2026-11-10", "pagoEm", "2026-11-10", "descricao", "Reserva A", "versao", 0),
            c.a().token());
        assertEquals(200, transferenciaDono.status, String.valueOf(transferenciaDono.body));
        var ajusteDono = call("PUT", "/financas/ajustes/" + c.ajusteA(), Map.of(
            "direcao", "POSITIVO", "valorCentavos", 500, "data", "2026-11-12", "pagoEm", "2026-11-12",
            "contaId", c.contaCorrenteA(), "descricao", "Ajuste A", "versao", 0), c.a().token());
        assertEquals(200, ajusteDono.status, String.valueOf(ajusteDono.body));

        // ---- o mesmo corpo de transferência entre as duas contas de B é aceito no espaço de B
        var transferenciaValidaEmB = call("POST", "/financas/transferencias", Map.of(
            "contaOrigemId", c.contaB(), "contaDestinoId", c.contaB2(), "valorCentavos", 1000,
            "data", "2026-11-10", "pagoEm", "2026-11-10", "descricao", "Reserva B"), c.b().token(),
            UUID.randomUUID().toString());
        assertEquals(201, transferenciaValidaEmB.status, String.valueOf(transferenciaValidaEmB.body));

        // ---- a mesma Idempotency-Key em dois espaços: um 201 em cada, sem cruzar o espaço
        String chaveCompartilhada = UUID.randomUUID().toString();
        var contaIdemA = call("POST", "/financas/contas", Map.of("nome", "Conta idem A", "tipo", "CORRENTE",
            "saldoInicialCentavos", 0, "dataSaldoInicial", "2026-01-01"), c.a().token(), chaveCompartilhada);
        var contaIdemB = call("POST", "/financas/contas", Map.of("nome", "Conta idem B", "tipo", "CORRENTE",
            "saldoInicialCentavos", 0, "dataSaldoInicial", "2026-01-01"), c.b().token(), chaveCompartilhada);
        assertEquals(201, contaIdemA.status, String.valueOf(contaIdemA.body));
        assertEquals(201, contaIdemB.status, String.valueOf(contaIdemB.body));
        assertNotEquals(contaIdemA.body.get("id").asLong(), contaIdemB.body.get("id").asLong(),
            "RN-100/ADR-0006: a chave é única por (espaco_id, chave), não global");
        assertEquals(1, contarContasComNome(c.espacoA(), "Conta idem A"));
        assertEquals(1, contarContasComNome(c.espacoB(), "Conta idem B"));
        assertEquals(0, contarContasComNome(c.espacoA(), "Conta idem B"),
            "a criação de B não aparece no espaço de A");

        int trilhaAAntes = trilha(c.espacoA());
        int trilhaBAntes = trilha(c.espacoB());

        // ---- conta: GET/PUT/DELETE/arquivar/desarquivar
        var contaInexistente = call("GET", "/financas/contas/999999", null, c.b().token());
        mesmo404("GET conta", call("GET", "/financas/contas/" + c.contaCorrenteA(), null, c.b().token()),
            contaInexistente);
        var contaInvasaoCorpo = Map.of("nome", "Invasão", "tipo", "CORRENTE",
            "saldoInicialCentavos", 1, "dataSaldoInicial", "2026-01-01", "versao", 0);
        mesmo404("PUT conta", call("PUT", "/financas/contas/" + c.contaCorrenteA(), contaInvasaoCorpo,
            c.b().token()), call("PUT", "/financas/contas/999999", contaInvasaoCorpo, c.b().token()));
        mesmo404("POST arquivar conta",
            call("POST", "/financas/contas/" + c.contaCorrenteA() + "/arquivar", null, c.b().token()),
            call("POST", "/financas/contas/999999/arquivar", null, c.b().token()));
        mesmo404("POST desarquivar conta",
            call("POST", "/financas/contas/" + c.contaCorrenteA() + "/desarquivar", null, c.b().token()),
            call("POST", "/financas/contas/999999/desarquivar", null, c.b().token()));
        mesmo404("DELETE conta", call("DELETE", "/financas/contas/" + c.contaCorrenteA(), null, c.b().token()),
            call("DELETE", "/financas/contas/999999", null, c.b().token()));

        // ---- categoria: GET/PUT/DELETE/arquivar/desarquivar (raiz e filha)
        var categoriaInvasao = Map.of("nome", "Invasão", "cor", "#000000", "versao", 0);
        for (long categoria : List.of(c.categoriaRaizA(), c.categoriaFilhaA())) {
            mesmo404("GET categoria " + categoria,
                call("GET", "/financas/categorias/" + categoria, null, c.b().token()),
                call("GET", "/financas/categorias/999999", null, c.b().token()));
            mesmo404("PUT categoria " + categoria,
                call("PUT", "/financas/categorias/" + categoria, categoriaInvasao, c.b().token()),
                call("PUT", "/financas/categorias/999999", categoriaInvasao, c.b().token()));
            mesmo404("POST arquivar categoria " + categoria,
                call("POST", "/financas/categorias/" + categoria + "/arquivar", null, c.b().token()),
                call("POST", "/financas/categorias/999999/arquivar", null, c.b().token()));
            mesmo404("POST desarquivar categoria " + categoria,
                call("POST", "/financas/categorias/" + categoria + "/desarquivar", null, c.b().token()),
                call("POST", "/financas/categorias/999999/desarquivar", null, c.b().token()));
            mesmo404("DELETE categoria " + categoria,
                call("DELETE", "/financas/categorias/" + categoria, null, c.b().token()),
                call("DELETE", "/financas/categorias/999999", null, c.b().token()));
        }

        // ---- lançamento: GET/PUT/DELETE, histórico e a perna de transferência
        var lancamentoInvasao = Map.of("tipo", "DESPESA", "descricao", "Invasão", "valorCentavos", 1,
            "data", "2026-11-01", "contaId", c.contaB(), "categoriaId", c.categoriaB(), "versao", 0);
        for (long lancamento : List.of(c.lancamentoA(), c.pernaSaidaA(), c.ajusteA())) {
            mesmo404("GET lançamento " + lancamento,
                call("GET", "/financas/lancamentos/" + lancamento, null, c.b().token()),
                call("GET", "/financas/lancamentos/999999", null, c.b().token()));
        }
        mesmo404("PUT lançamento",
            call("PUT", "/financas/lancamentos/" + c.lancamentoA(), lancamentoInvasao, c.b().token()),
            call("PUT", "/financas/lancamentos/999999", lancamentoInvasao, c.b().token()));
        mesmo404("DELETE lançamento",
            call("DELETE", "/financas/lancamentos/" + c.lancamentoA(), null, c.b().token()),
            call("DELETE", "/financas/lancamentos/999999", null, c.b().token()));
        mesmo404("DELETE perna de transferência",
            call("DELETE", "/financas/lancamentos/" + c.pernaSaidaA(), null, c.b().token()),
            call("DELETE", "/financas/lancamentos/999999", null, c.b().token()));
        mesmo404("GET histórico",
            call("GET", "/financas/lancamentos/" + c.lancamentoA() + "/historico", null, c.b().token()),
            call("GET", "/financas/lancamentos/999999/historico", null, c.b().token()));

        // ---- lote: item isolado de A e item misto (o próprio + o de A) — atômico, 404 com o mesmo contrato
        var loteFantasma = call("POST", "/financas/lancamentos/acoes-em-lote",
            Map.of("acao", "MARCAR_PAGO", "pagoEm", "2026-11-29", "itens", List.of(item(999999, 0))),
            c.b().token());
        var loteSoAlheio = Map.of("acao", "MARCAR_PAGO", "pagoEm", "2026-11-29",
            "itens", List.of(item(c.lancamentoA(), 0)));
        mesmo404("lote só com item de A",
            call("POST", "/financas/lancamentos/acoes-em-lote", loteSoAlheio, c.b().token()), loteFantasma);
        var loteMisto = Map.of("acao", "MARCAR_PAGO", "pagoEm", "2026-11-29",
            "itens", List.of(item(c.lancamentoB(), 0), item(c.lancamentoA(), 0)));
        mesmo404("lote misto (item de B + item de A)",
            call("POST", "/financas/lancamentos/acoes-em-lote", loteMisto, c.b().token()), loteFantasma);

        // ---- transferência: PUT/DELETE do grupo, com corpo que seria aceito no próprio espaço de B
        var transferenciaInvasao = Map.of("contaOrigemId", c.contaB(), "contaDestinoId", c.contaB2(),
            "valorCentavos", 1000, "data", "2026-11-10", "pagoEm", "2026-11-10", "descricao", "Reserva B",
            "versao", 0);
        mesmo404("PUT transferência",
            call("PUT", "/financas/transferencias/" + c.grupoTransferenciaA(), transferenciaInvasao,
                c.b().token()),
            call("PUT", "/financas/transferencias/" + UUID.randomUUID(), transferenciaInvasao,
                c.b().token()));
        mesmo404("DELETE transferência",
            call("DELETE", "/financas/transferencias/" + c.grupoTransferenciaA(), null, c.b().token()),
            call("DELETE", "/financas/transferencias/" + UUID.randomUUID(), null, c.b().token()));

        // ---- ajuste: PUT/DELETE
        var ajusteInvasao = Map.of("direcao", "POSITIVO", "valorCentavos", 1, "data", "2026-11-01",
            "contaId", c.contaB(), "descricao", "Invasão", "versao", 0);
        mesmo404("PUT ajuste",
            call("PUT", "/financas/ajustes/" + c.ajusteA(), ajusteInvasao, c.b().token()),
            call("PUT", "/financas/ajustes/999999", ajusteInvasao, c.b().token()));
        mesmo404("DELETE ajuste",
            call("DELETE", "/financas/ajustes/" + c.ajusteA(), null, c.b().token()),
            call("DELETE", "/financas/ajustes/999999", null, c.b().token()));

        // ---- ids de A no corpo de uma criação: 404 igual ao de id inexistente e nada criado em B
        int contasB = contar("contas_financeiras", c.espacoB());
        int categoriasB = contar("categorias_financeiras", c.espacoB());
        int lancamentosB = contar("lancamentos", c.espacoB());
        // POST /financas/contas não recebe id de outro espaço (o espaço vem da sessão); a criação de B fica em B,
        // provada pela contagem e pela chave compartilhada acima.
        var categoriaComPaiDeA = Map.of("nome", "Filha invasora", "natureza", "DESPESA",
            "categoriaPaiId", c.categoriaRaizA());
        mesmo404("POST categoria com pai de A",
            call("POST", "/financas/categorias", categoriaComPaiDeA, c.b().token(),
                UUID.randomUUID().toString()),
            call("POST", "/financas/categorias", Map.of("nome", "Filha invasora", "natureza", "DESPESA",
                "categoriaPaiId", 999999), c.b().token(), UUID.randomUUID().toString()));
        var lancamentoComIdsDeA = Map.of("tipo", "DESPESA", "descricao", "Invasão", "valorCentavos", 1,
            "data", "2026-11-01", "contaId", c.contaCorrenteA(), "categoriaId", c.categoriaFilhaA());
        mesmo404("POST lançamento com conta/categoria de A",
            call("POST", "/financas/lancamentos", lancamentoComIdsDeA, c.b().token(),
                UUID.randomUUID().toString()),
            call("POST", "/financas/lancamentos", Map.of("tipo", "DESPESA", "descricao", "Invasão",
                "valorCentavos", 1, "data", "2026-11-01", "contaId", 999999, "categoriaId", 999999),
                c.b().token(), UUID.randomUUID().toString()));
        var transferenciaComContasDeA = Map.of("contaOrigemId", c.contaCorrenteA(),
            "contaDestinoId", c.contaPoupancaA(), "valorCentavos", 1000, "data", "2026-11-10",
            "pagoEm", "2026-11-10", "descricao", "Invasão");
        mesmo404("POST transferência com contas de A",
            call("POST", "/financas/transferencias", transferenciaComContasDeA, c.b().token(),
                UUID.randomUUID().toString()),
            call("POST", "/financas/transferencias", Map.of("contaOrigemId", 999999,
                "contaDestinoId", 999998, "valorCentavos", 1000, "data", "2026-11-10",
                "pagoEm", "2026-11-10", "descricao", "Invasão"), c.b().token(),
                UUID.randomUUID().toString()));
        var ajusteComContaDeA = Map.of("direcao", "POSITIVO", "valorCentavos", 500, "data",
            "2026-11-12", "pagoEm", "2026-11-12", "contaId", c.contaCorrenteA(), "descricao", "Invasão");
        mesmo404("POST ajuste com conta de A",
            call("POST", "/financas/ajustes", ajusteComContaDeA, c.b().token(), UUID.randomUUID().toString()),
            call("POST", "/financas/ajustes", Map.of("direcao", "POSITIVO", "valorCentavos", 500,
                "data", "2026-11-12", "pagoEm", "2026-11-12", "contaId", 999999, "descricao", "Invasão"),
                c.b().token(), UUID.randomUUID().toString()));
        assertEquals(contasB, contar("contas_financeiras", c.espacoB()), "nenhuma conta criada em B");
        assertEquals(categoriasB, contar("categorias_financeiras", c.espacoB()),
            "a categoria com pai de A não foi criada em B");
        assertEquals(lancamentosB, contar("lancamentos", c.espacoB()),
            "o lançamento/transferência/ajuste recusado não entrou em B");

        // ---- estado e trilha de A/B intactos
        assertEquals("Corrente A", jdbc.queryForObject(
            "select nome from contas_financeiras where id = ?", String.class, c.contaCorrenteA()));
        assertEquals(0, jdbc.queryForObject(
            "select versao from contas_financeiras where id = ?", Integer.class, c.contaCorrenteA()));
        assertTrue(jdbc.queryForObject(
            "select arquivado_em is null from contas_financeiras where id = ?", Boolean.class,
            c.contaCorrenteA()));
        assertEquals("Categoria A", jdbc.queryForObject(
            "select nome from categorias_financeiras where id = ?", String.class, c.categoriaRaizA()));
        assertEquals("Despesa A", jdbc.queryForObject(
            "select descricao from lancamentos where id = ?", String.class, c.lancamentoA()));
        assertEquals(1, jdbc.queryForObject(
            "select versao from lancamentos where id = ?", Integer.class, c.lancamentoA()),
            "a edição do próprio A avançou a versão; o 404 de B não avançou de novo");
        assertEquals(2, jdbc.queryForObject("select count(*) from lancamentos where espaco_id = ?"
            + " and grupo_transferencia_id = ?", Integer.class, c.espacoA(),
            UUID.fromString(c.grupoTransferenciaA())), "as duas pernas de A continuam no par");
        assertEquals("Ajuste A", jdbc.queryForObject(
            "select descricao from lancamentos where id = ?", String.class, c.ajusteA()));
        assertEquals(trilhaAAntes, trilha(c.espacoA()), "nenhuma tentativa de B gerou trilha em A");
        assertEquals(trilhaBAntes, trilha(c.espacoB()), "a tentativa recusada não grava trilha em B");
        assertTrue(jdbc.queryForObject("select pago_em is null from lancamentos where id = ?",
            Boolean.class, c.lancamentoB()), "o lote misto não aplicou o item do próprio B");
        assertEquals(3, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ?", Integer.class, c.espacoB()),
            "Despesa B + as duas pernas da reserva de B");
        assertEquals(3, jdbc.queryForObject(
            "select count(*) from contas_financeiras where espaco_id = ?", Integer.class, c.espacoB()),
            "Corrente B + Poupanca B + a Conta idem B (chave compartilhada)");
    }

    @Test
    @DisplayName("RF-100.6 — listas, consulta, saldos e resumo de B só com os dados de B, com valores exatos e sem vazar A")
    void listasSaldosResumoNaoVazamNadaDoOutroEspaco() throws Exception {
        Cenario c = cenario();

        var contasB = call("GET", "/financas/contas?incluirArquivadas=true", null, c.b().token());
        assertEquals(2, contasB.body.size(), "Corrente B + Poupanca B");
        assertTrue(contasB.body.toString().contains("Corrente B"));
        assertTrue(contasB.body.toString().contains("Poupanca B"));
        assertFalse(contasB.body.toString().contains("Corrente A"));

        var categoriasB = call("GET", "/financas/categorias?incluirArquivadas=true", null, c.b().token());
        assertEquals(37, categoriasB.body.size(), "36 padrão + Categoria B");
        assertTrue(categoriasB.body.toString().contains("Categoria B"));
        assertFalse(categoriasB.body.toString().contains("Categoria A"));
        assertFalse(categoriasB.body.toString().contains("Filha A"));

        var lancamentosB = call("GET", "/financas/lancamentos", null, c.b().token());
        assertEquals(1, lancamentosB.body.size(), "só a Despesa B");
        assertTrue(lancamentosB.body.toString().contains("Despesa B"));
        assertFalse(lancamentosB.body.toString().contains("Despesa A"));
        assertFalse(lancamentosB.body.toString().contains("Reserva A"));
        assertFalse(lancamentosB.body.toString().contains("Ajuste A"));

        var consultaB = call("GET", "/financas/lancamentos/consulta?texto=Despesa", null, c.b().token());
        assertEquals(1, consultaB.body.get("itens").size());
        assertEquals(c.lancamentoB(), consultaB.body.get("itens").get(0).get("id").asLong());
        var buscaAEmB = call("GET", "/financas/lancamentos/consulta?texto=Despesa%20A", null,
            c.b().token());
        assertEquals(0, buscaAEmB.body.get("itens").size(),
            "a busca de B não enxerga a descrição de A");
        var filtroContaAEmB = call("GET", "/financas/lancamentos/consulta?contaId=" + c.contaCorrenteA(),
            null, c.b().token());
        var filtroContaFantasmaEmB = call("GET", "/financas/lancamentos/consulta?contaId=999999", null,
            c.b().token());
        assertEquals(404, filtroContaAEmB.status,
            "conta de outro espaço no filtro é 404, igual a inexistente — não vira recorte vazio");
        assertEquals(filtroContaFantasmaEmB.body.get("code").asString(),
            filtroContaAEmB.body.get("code").asString());
        assertEquals(filtroContaFantasmaEmB.body.get("message").asString(),
            filtroContaAEmB.body.get("message").asString());
        var filtroCategoriaAEmB = call("GET", "/financas/lancamentos/consulta?categoriaId="
            + c.categoriaRaizA(), null, c.b().token());
        assertEquals(404, filtroCategoriaAEmB.status,
            "categoria de outro espaço no filtro também é 404");

        var saldosB = call("GET", "/financas/saldos", null, c.b().token());
        assertEquals(200, saldosB.status, String.valueOf(saldosB.body));
        assertEquals(2, saldosB.body.get("contas").size(), "Corrente B + Poupanca B");
        assertEquals(20000, contaSaldo(saldosB.body, c.contaB()).get("saldoRealizadoCentavos").asLong());
        assertEquals(0, contaSaldo(saldosB.body, c.contaB2()).get("saldoRealizadoCentavos").asLong());
        assertEquals(20000, saldosB.body.get("totalRealizadoCentavos").asLong());
        assertEquals(20000, saldosB.body.get("totalPrevistoCentavos").asLong(),
            "sem data, o previsto é do hoje: o pendente de 30/11 ainda não venceu");
        assertFalse(saldosB.body.toString().contains("Corrente A"));

        var saldosFimMesB = call("GET", "/financas/saldos?data=2026-11-30", null, c.b().token());
        assertEquals(19500, saldosFimMesB.body.get("totalPrevistoCentavos").asLong(),
            "20000 - 500 pendente de 30/11");

        var resumoB = call("GET", "/financas/resumo", null, c.b().token());
        assertEquals(200, resumoB.status, String.valueOf(resumoB.body));
        assertEquals(20000, resumoB.body.get("saldoTotalCentavos").asLong());
        assertEquals(19500, resumoB.body.get("saldoPrevistoFimMesCentavos").asLong());
        assertEquals(0, resumoB.body.get("receitasMesCentavos").asLong());
        assertEquals(500, resumoB.body.get("despesasMesCentavos").asLong());
        assertEquals(-500, resumoB.body.get("resultadoMesCentavos").asLong());
        assertEquals(1, resumoB.body.get("despesasPorCategoria").size());
        assertEquals(c.categoriaB(),
            resumoB.body.get("despesasPorCategoria").get(0).get("categoriaId").asLong());
        assertEquals(1, resumoB.body.get("proximasContas").size());
        assertEquals("Despesa B", resumoB.body.get("proximasContas").get(0).get("descricao").asString());
        assertFalse(resumoB.body.toString().contains("Despesa A"));

        // A continua com os próprios números, sem efeito das leituras de B.
        var saldosA = call("GET", "/financas/saldos", null, c.a().token());
        assertEquals(2, saldosA.body.get("contas").size());
        assertEquals(93500, saldosA.body.get("totalRealizadoCentavos").asLong(),
            "100000 - 7000 - 1000 + 500 na corrente e + 1000 na poupança");
        assertEquals(93500, saldosA.body.get("totalPrevistoCentavos").asLong(),
            "A não tem pendentes até hoje");
        var resumoA = call("GET", "/financas/resumo", null, c.a().token());
        assertEquals(93500, resumoA.body.get("saldoTotalCentavos").asLong());
        assertEquals(7000, resumoA.body.get("despesasMesCentavos").asLong());
        assertEquals(0, resumoA.body.get("proximasContas").size());

        // O espaço devolvido é o da sessão e nunca expõe o dono.
        var espacoB = call("GET", "/financas/espaco", null, c.b().token());
        assertEquals(c.espacoB(), espacoB.body.get("id").asLong());
        assertNotEquals(c.espacoA(), c.espacoB());
        assertFalse(espacoB.body.has("donoUsuarioId"), "o dono não é exposto");
    }
}
