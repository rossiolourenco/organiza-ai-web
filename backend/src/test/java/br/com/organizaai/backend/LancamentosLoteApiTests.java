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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T06 — ações em lote por HTTP no H2 (RF-033, RN-103/RN-112).
 *
 * <p>Prova o caminho feliz (marcar pago/pendente, mudar categoria e excluir), a atomicidade (um item vencido/
 * inexistente/transferência desfaz tudo, sem trilha parcial), a validação por campo, o isolamento por espaço e a
 * trilha por item. A cota por item é provada em {@code LancamentosLoteCotaApiTests}.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:lancamentos_lote_api;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=true"
})
@ActiveProfiles("local")
@Sql(scripts = "/financas/v008-h2.sql")
class LancamentosLoteApiTests {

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
            Map.of("nome", "DEMO Lote", "email", email, "senha", "Senha-atual-2026"), null).status);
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

    long criarCategoria(Conta conta, String nome, String natureza) throws Exception {
        var resposta = call("POST", "/financas/categorias", Map.of(
            "nome", nome, "natureza", natureza), conta.token, UUID.randomUUID().toString());
        assertEquals(201, resposta.status, String.valueOf(resposta.body));
        return resposta.body.get("id").asLong();
    }

    long criarLancamento(Conta conta, long contaId, long categoriaId, String tipo, long valor,
                         String pagoEm) throws Exception {
        Map<String, Object> dados = new HashMap<>();
        dados.put("tipo", tipo);
        dados.put("descricao", "Lançamento de lote");
        dados.put("valorCentavos", valor);
        dados.put("data", "2026-11-29");
        if (pagoEm != null) {
            dados.put("pagoEm", pagoEm);
        }
        dados.put("contaId", contaId);
        dados.put("categoriaId", categoriaId);
        var resposta = call("POST", "/financas/lancamentos", dados, conta.token,
            UUID.randomUUID().toString());
        assertEquals(201, resposta.status, String.valueOf(resposta.body));
        return resposta.body.get("id").asLong();
    }

    Resultado lote(Conta conta, String acao, String pagoEm, Long categoriaId,
                   List<Map<String, Object>> itens) throws Exception {
        Map<String, Object> dados = new HashMap<>();
        dados.put("acao", acao);
        if (pagoEm != null) {
            dados.put("pagoEm", pagoEm);
        }
        if (categoriaId != null) {
            dados.put("categoriaId", categoriaId);
        }
        dados.put("itens", itens);
        return call("POST", "/financas/lancamentos/acoes-em-lote", dados, conta.token);
    }

    static Map<String, Object> item(long id, int versao) {
        return Map.of("id", id, "versao", versao);
    }

    JsonNode lancamento(Conta conta, long id) throws Exception {
        var resposta = call("GET", "/financas/lancamentos/" + id, null, conta.token);
        assertEquals(200, resposta.status, String.valueOf(resposta.body));
        return resposta.body;
    }

    long espacoDe(long usuarioId) {
        return jdbc.queryForObject("select id from espacos where dono_usuario_id = ?", Long.class, usuarioId);
    }

    int trilha(long espacoId, String operacao) {
        return jdbc.queryForObject("select count(*) from auditoria_financeira where espaco_id = ?"
            + " and entidade = 'LANCAMENTO_FINANCEIRO' and operacao = ?", Integer.class, espacoId, operacao);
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
    @DisplayName("RF-033/RN-112/CA6 — marcar pago e pendente em lote: versões, trilha e estado na consulta")
    void marcarPagoEPendenteEmLote() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta, "Conta lote pago");
        long categoria = criarCategoria(conta, "Categoria lote pago", "DESPESA");
        long primeiro = criarLancamento(conta, contaId, categoria, "DESPESA", 1000, null);
        long segundo = criarLancamento(conta, contaId, categoria, "DESPESA", 2000, null);
        long espaco = espacoDe(conta.id);
        int alterarAntes = trilha(espaco, "ALTERAR");

        var pago = lote(conta, "MARCAR_PAGO", "2026-11-30", null,
            List.of(item(primeiro, 0), item(segundo, 0)));
        assertEquals(200, pago.status, String.valueOf(pago.body));
        assertEquals(2, pago.body.get("afetados").asInt());
        JsonNode primeiroPago = lancamento(conta, primeiro);
        assertEquals("2026-11-30", primeiroPago.get("pagoEm").asString());
        assertEquals(1, primeiroPago.get("versao").asInt());
        assertEquals(1, lancamento(conta, segundo).get("versao").asInt());
        assertEquals(alterarAntes + 2, trilha(espaco, "ALTERAR"), "uma linha de trilha por item");
        String antes = jdbc.queryForObject("select antes from auditoria_financeira where espaco_id = ?"
            + " and entidade = 'LANCAMENTO_FINANCEIRO' and entidade_id = ? and operacao = 'ALTERAR'"
            + " order by id desc limit 1", String.class, espaco, primeiro);
        assertTrue(antes != null && antes.contains("pagoEm"), "snapshot anterior do lote: " + antes);

        var pendente = lote(conta, "MARCAR_PENDENTE", null, null,
            List.of(item(primeiro, 1), item(segundo, 1)));
        assertEquals(200, pendente.status, String.valueOf(pendente.body));
        JsonNode primeiroPendente = lancamento(conta, primeiro);
        assertTrue(primeiroPendente.get("pagoEm") == null || primeiroPendente.get("pagoEm").isNull());
        assertEquals(2, primeiroPendente.get("versao").asInt());

        var semData = lote(conta, "MARCAR_PAGO", null, null, List.of(item(primeiro, 2)));
        assertEquals("pagoEm", campoInvalido(semData, "VALOR_INVALIDO"));
        assertEquals(2, lancamento(conta, primeiro).get("versao").asInt(), "nada foi alterado");
    }

    @Test
    @DisplayName("RF-033/RN-071/CA6 — mudar categoria em lote, natureza divergente e categoria arquivada")
    void mudarCategoriaEmLote() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta, "Conta lote categoria");
        long despesaA = criarCategoria(conta, "Despesa A", "DESPESA");
        long despesaB = criarCategoria(conta, "Despesa B", "DESPESA");
        long receita = criarCategoria(conta, "Receita lote", "RECEITA");
        long primeiro = criarLancamento(conta, contaId, despesaA, "DESPESA", 1000, null);
        long segundo = criarLancamento(conta, contaId, despesaA, "DESPESA", 2000, null);

        var mudou = lote(conta, "MUDAR_CATEGORIA", null, despesaB,
            List.of(item(primeiro, 0), item(segundo, 0)));
        assertEquals(200, mudou.status, String.valueOf(mudou.body));
        assertEquals(despesaB, lancamento(conta, primeiro).get("categoriaId").asLong());
        assertEquals(despesaB, lancamento(conta, segundo).get("categoriaId").asLong());

        var natureza = lote(conta, "MUDAR_CATEGORIA", null, receita,
            List.of(item(primeiro, 1), item(segundo, 1)));
        assertEquals(422, natureza.status, String.valueOf(natureza.body));
        assertEquals("NATUREZA_INCOMPATIVEL", natureza.body.get("code").asString());
        assertTrue(temErro(natureza.body, "categoriaId"), String.valueOf(natureza.body));
        assertEquals(despesaB, lancamento(conta, primeiro).get("categoriaId").asLong(),
            "a categoria não mudou");

        assertEquals(200, call("POST", "/financas/categorias/" + despesaB + "/arquivar", null,
            conta.token).status);
        var arquivada = lote(conta, "MUDAR_CATEGORIA", null, despesaB,
            List.of(item(primeiro, 1)));
        assertEquals(409, arquivada.status, String.valueOf(arquivada.body));
        assertEquals("CATEGORIA_ARQUIVADA", arquivada.body.get("code").asString());
        assertEquals(despesaB, lancamento(conta, primeiro).get("categoriaId").asLong());
    }

    @Test
    @DisplayName("RF-033/RN-103/CA7 — lote atômico: versão vencida, id alheio e item repetido não aplicam nada")
    void loteAtomicoEVersao() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta, "Conta lote atômico");
        long categoria = criarCategoria(conta, "Categoria lote atômico", "DESPESA");
        long primeiro = criarLancamento(conta, contaId, categoria, "DESPESA", 1000, null);
        long segundo = criarLancamento(conta, contaId, categoria, "DESPESA", 2000, null);
        long espaco = espacoDe(conta.id);
        int alterarAntes = trilha(espaco, "ALTERAR");

        var vencida = lote(conta, "MARCAR_PAGO", "2026-11-30", null,
            List.of(item(primeiro, 0), item(segundo, 99)));
        assertEquals(409, vencida.status, String.valueOf(vencida.body));
        assertEquals("CONFLITO_CONCORRENCIA", vencida.body.get("code").asString());
        assertEquals(0, lancamento(conta, primeiro).get("versao").asInt(), "o primeiro não mudou");
        assertEquals(0, lancamento(conta, segundo).get("versao").asInt(), "o segundo não mudou");
        assertEquals(alterarAntes, trilha(espaco, "ALTERAR"), "sem trilha na perdedora");

        Conta outra = conta();
        long contaOutra = criarConta(outra, "Conta alheia lote");
        long categoriaOutra = criarCategoria(outra, "Categoria alheia lote", "DESPESA");
        long alheio = criarLancamento(outra, contaOutra, categoriaOutra, "DESPESA", 3000, null);
        var inexistente = lote(conta, "MARCAR_PAGO", "2026-11-30", null,
            List.of(item(primeiro, 0), item(alheio, 0)));
        assertEquals(404, inexistente.status, String.valueOf(inexistente.body));
        assertEquals(0, lancamento(conta, primeiro).get("versao").asInt());
        assertEquals(0, lancamento(outra, alheio).get("versao").asInt(), "o lançamento de B não mudou");

        var repetido = lote(conta, "MARCAR_PAGO", "2026-11-30", null,
            List.of(item(primeiro, 0), item(primeiro, 0)));
        assertEquals("itens", campoInvalido(repetido, "VALOR_INVALIDO"));
        assertEquals(0, lancamento(conta, primeiro).get("versao").asInt());
    }

    @Test
    @DisplayName("RF-033/CA8 — excluir em lote: some da consulta, trilha EXCLUIR e repetição 404")
    void excluirEmLote() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta, "Conta lote exclusão");
        long categoria = criarCategoria(conta, "Categoria lote exclusão", "DESPESA");
        long primeiro = criarLancamento(conta, contaId, categoria, "DESPESA", 1000, null);
        long segundo = criarLancamento(conta, contaId, categoria, "DESPESA", 2000, null);
        long espaco = espacoDe(conta.id);

        var excluiu = lote(conta, "EXCLUIR", null, null,
            List.of(item(primeiro, 0), item(segundo, 0)));
        assertEquals(200, excluiu.status, String.valueOf(excluiu.body));
        assertEquals(2, excluiu.body.get("afetados").asInt());
        assertEquals(404, call("GET", "/financas/lancamentos/" + primeiro, null, conta.token).status);
        assertEquals(0, jdbc.queryForObject("select count(*) from lancamentos where espaco_id = ?",
            Integer.class, espaco), "as duas linhas saíram");
        assertEquals(2, trilha(espaco, "EXCLUIR"));
        String depois = jdbc.queryForObject("select depois from auditoria_financeira where espaco_id = ?"
            + " and entidade = 'LANCAMENTO_FINANCEIRO' and operacao = 'EXCLUIR' order by id desc limit 1",
            String.class, espaco);
        assertNull(depois, "exclusão não tem 'depois'");

        var repetida = lote(conta, "EXCLUIR", null, null, List.of(item(primeiro, 0)));
        assertEquals(404, repetida.status, String.valueOf(repetida.body));
    }

    @Test
    @DisplayName("RF-033/RN-021/CA7 — perna de transferência recusa o lote inteiro (422 TRANSFERENCIA_EM_PAR)")
    void loteRecusaTransferencia() throws Exception {
        Conta conta = conta();
        long origem = criarConta(conta, "Conta origem lote");
        long destino = criarConta(conta, "Conta destino lote");
        long categoria = criarCategoria(conta, "Categoria lote transferência", "DESPESA");
        long lancamento = criarLancamento(conta, origem, categoria, "DESPESA", 500, null);
        var transferencia = call("POST", "/financas/transferencias", Map.of(
            "contaOrigemId", origem, "contaDestinoId", destino, "valorCentavos", 1000,
            "data", "2026-11-29", "pagoEm", "2026-11-29", "descricao", "Transferência lote"),
            conta.token, UUID.randomUUID().toString());
        assertEquals(201, transferencia.status, String.valueOf(transferencia.body));
        String grupo = transferencia.body.get("grupoId").asString();
        long perna = jdbc.queryForObject("select min(id) from lancamentos where espaco_id = ?"
            + " and grupo_transferencia_id = ?", Long.class, espacoDe(conta.id), UUID.fromString(grupo));

        for (String acao : List.of("MARCAR_PAGO", "MUDAR_CATEGORIA", "EXCLUIR")) {
            var resposta = lote(conta, acao, "2026-11-30", categoria,
                List.of(item(lancamento, 0), item(perna, 0)));
            assertEquals(422, resposta.status, acao + ": " + resposta.body);
            assertEquals("TRANSFERENCIA_EM_PAR", resposta.body.get("code").asString(), acao);
            assertEquals(0, lancamento(conta, lancamento).get("versao").asInt(), acao);
        }
        assertEquals(2, jdbc.queryForObject("select count(*) from lancamentos where espaco_id = ?"
            + " and grupo_transferencia_id = ?", Integer.class, espacoDe(conta.id),
            UUID.fromString(grupo)), "o par continua vivo");
    }

    @Test
    @DisplayName("RF-033/CA3 — validações do lote: ação, lista vazia/maior, item sem id/versão e categoria ausente")
    void validacoesDoLote() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta, "Conta lote validação");
        long categoria = criarCategoria(conta, "Categoria lote validação", "DESPESA");
        long lancamento = criarLancamento(conta, contaId, categoria, "DESPESA", 1000, null);

        assertEquals("acao", campoInvalido(lote(conta, "APAGAR", null, null,
            List.of(item(lancamento, 0))), "DADOS_INVALIDOS"));
        assertEquals("itens", campoInvalido(lote(conta, "MARCAR_PAGO", "2026-11-30", null, List.of()),
            "DADOS_INVALIDOS"));
        List<Map<String, Object>> cem = new ArrayList<>();
        for (int i = 0; i < 101; i++) {
            cem.add(item(lancamento, 0));
        }
        assertEquals("itens", campoInvalido(lote(conta, "MARCAR_PAGO", "2026-11-30", null, cem),
            "DADOS_INVALIDOS"));
        assertEquals("categoriaId", campoInvalido(lote(conta, "MUDAR_CATEGORIA", null, null,
            List.of(item(lancamento, 0))), "VALOR_INVALIDO"));
        assertEquals("itens[0].id", campoInvalido(lote(conta, "MARCAR_PAGO", "2026-11-30", null,
            List.of(Map.of("id", 0, "versao", 0))), "DADOS_INVALIDOS"));
        assertEquals("itens[0].versao", campoInvalido(lote(conta, "MARCAR_PAGO", "2026-11-30", null,
            List.of(Map.of("id", lancamento))), "DADOS_INVALIDOS"));
        assertEquals("itens[0]", campoInvalido(lote(conta, "MARCAR_PAGO", "2026-11-30", null,
            java.util.Collections.singletonList(null)), "DADOS_INVALIDOS"));
        assertEquals("itens[1]", campoInvalido(lote(conta, "MARCAR_PAGO", "2026-11-30", null,
            java.util.Arrays.asList(item(lancamento, 0), null, item(lancamento, 0))),
            "DADOS_INVALIDOS"));
        assertEquals(0, lancamento(conta, lancamento).get("versao").asInt(), "nada foi aplicado");
    }

    static String campoInvalido(Resultado resultado, String codigoEsperado) {
        assertEquals(400, resultado.status, String.valueOf(resultado.body));
        assertEquals(codigoEsperado, resultado.body.get("code").asString(), String.valueOf(resultado.body));
        return resultado.body.get("errors").get(0).get("campo").asString();
    }

    @Test
    @DisplayName("RF-033/CA3 — método errado no caminho literal do lote é 405, não 400 do /{id}")
    void metodoErradoNoCaminhoDoLoteEh405() throws Exception {
        Conta conta = conta();
        for (String metodo : List.of("GET", "PUT", "DELETE")) {
            var resposta = call(metodo, "/financas/lancamentos/acoes-em-lote", null, conta.token);
            assertEquals(405, resposta.status, metodo + ": " + resposta.body);
            assertEquals("METODO_NAO_PERMITIDO", resposta.body.get("code").asString(), metodo);
            assertTrue(resposta.response.headers().firstValue("Allow").orElse("").contains("POST"),
                metodo + " deve anunciar POST: " + resposta.response.headers().map());
        }
    }

    @Test
    @DisplayName("RF-033/CA11 — sem token o lote é 401 e não altera nada")
    void semTokenEh401() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta, "Conta lote sem token");
        long categoria = criarCategoria(conta, "Categoria lote sem token", "DESPESA");
        long lancamento = criarLancamento(conta, contaId, categoria, "DESPESA", 1000, null);

        var resultado = call("POST", "/financas/lancamentos/acoes-em-lote", Map.of(
            "acao", "MARCAR_PAGO", "pagoEm", "2026-11-30",
            "itens", List.of(item(lancamento, 0))), null);

        assertEquals(401, resultado.status);
        assertEquals("NAO_AUTENTICADO", resultado.body.get("code").asString());
        assertEquals(0, lancamento(conta, lancamento).get("versao").asInt());
        assertFalse(resultado.response.headers().firstValue("Authorization").isPresent(),
            "a resposta de erro não devolve credencial");
    }
}
