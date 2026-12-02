package br.com.organizaai.backend;

import br.com.organizaai.backend.financas.dominio.LimiteValorLancamento;
import br.com.organizaai.backend.financas.dominio.ValorInvalidoException;
import br.com.organizaai.backend.financas.dto.LancamentoFinanceiroCriacaoRequest;
import br.com.organizaai.backend.financas.service.JsonFinanceiro;
import br.com.organizaai.backend.financas.service.LancamentoFinanceiroService;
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

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T03 — CRUD de lançamentos de receita/despesa por HTTP no H2 (RF-030/031/033, RN-001/005/012/071/100/101/103/
 * 110/112, ADR-0003/0008).
 *
 * <p>A tabela {@code lancamentos} é criada pelo Hibernate ({@code ddl-auto=create} do perfil local) com os mesmos
 * tipos da V011, conferidos por {@code LancamentosFinanceirosMapeamentoTests}; a trilha/chaves vêm do espelho H2
 * da V008 ({@code @Sql}). A RLS, as FKs compostas por espaço e o expurgo de PII de verdade são provados no
 * {@code PostgresIntegrationTests}; as guardas estáticas da V011 em {@code LancamentosBaseTests}.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:lancamentos_api;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=true"
})
@ActiveProfiles("local")
@Sql(scripts = "/financas/v008-h2.sql")
class LancamentosFinanceirosApiTests {

    @Value("${local.server.port}")
    int port;

    final HttpClient client = HttpClient.newHttpClient();
    final JsonMapper json = JsonMapper.builder().build();

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    LancamentoFinanceiroService lancamentos;

    record Resultado(int status, JsonNode body, HttpResponse<String> response) {
    }

    record Conta(long id, String token) {
    }

    Resultado call(String method, String path, Object body, String token, String chave) throws Exception {
        return chamar(method, path, body == null ? null : json.writeValueAsString(body),
            "application/json", token, chave);
    }

    Resultado call(String method, String path, Object body, String token) throws Exception {
        return call(method, path, body, token, null);
    }

    Resultado chamar(String method, String path, String corpo, String tipoConteudo, String token, String chave)
        throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api" + path))
            .header("Content-Type", tipoConteudo);
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        if (chave != null) {
            builder.header("Idempotency-Key", chave);
        }
        var publisher = corpo == null ? HttpRequest.BodyPublishers.noBody()
            : HttpRequest.BodyPublishers.ofString(corpo);
        var response = client.send(builder.method(method, publisher).build(),
            HttpResponse.BodyHandlers.ofString());
        return new Resultado(response.statusCode(),
            response.body() == null || response.body().isBlank() ? null : json.readTree(response.body()),
            response);
    }

    Conta conta() throws Exception {
        String email = UUID.randomUUID() + "@demo.invalid";
        assertEquals(200, call("POST", "/usuarios",
            Map.of("nome", "DEMO Lançamentos", "email", email, "senha", "Senha-atual-2026"), null).status);
        var login = call("POST", "/usuarios/login",
            Map.of("email", email, "senha", "Senha-atual-2026"), null);
        assertEquals(200, login.status);
        return new Conta(login.body.get("id").asLong(), login.body.get("token").asString());
    }

    Resultado criarConta(Conta conta) throws Exception {
        return criarConta(conta, "Conta F1T03");
    }

    Resultado criarConta(Conta conta, String nome) throws Exception {
        return call("POST", "/financas/contas", Map.of(
            "nome", nome, "tipo", "CORRENTE", "saldoInicialCentavos", 0,
            "dataSaldoInicial", "2026-01-01"), conta.token, UUID.randomUUID().toString());
    }

    Resultado criarCategoria(Conta conta, String nome, String natureza) throws Exception {
        return call("POST", "/financas/categorias", Map.of(
            "nome", nome, "natureza", natureza), conta.token, UUID.randomUUID().toString());
    }

    Map<String, Object> dadosLancamento(long contaId, long categoriaId) {
        Map<String, Object> dados = new HashMap<>();
        dados.put("tipo", "DESPESA");
        dados.put("descricao", "Almoço");
        dados.put("valorCentavos", 4290);
        dados.put("data", "2026-11-29");
        dados.put("pagoEm", "2026-11-29");
        dados.put("contaId", contaId);
        dados.put("categoriaId", categoriaId);
        dados.put("observacao", "Restaurante");
        return dados;
    }

    Resultado criarLancamento(Conta conta, Map<String, Object> dados) throws Exception {
        return call("POST", "/financas/lancamentos", dados, conta.token, UUID.randomUUID().toString());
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
    @DisplayName("RF-04/RN-112 — criar lançamento: 201, Location, moeda da conta e trilha CRIAR")
    void criacaoDevolve201LocationETrilha() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta).body.get("id").asLong();
        long categoriaId = criarCategoria(conta, "Categoria F1T03", "DESPESA").body.get("id").asLong();

        var criado = criarLancamento(conta, dadosLancamento(contaId, categoriaId));

        assertEquals(201, criado.status, criado.body == null ? "" : criado.body.toString());
        long id = criado.body.get("id").asLong();
        assertTrue(id > 0);
        assertEquals("/api/financas/lancamentos/" + id,
            criado.response.headers().firstValue("Location").orElse(""), "Location da criação");
        assertEquals("DESPESA", criado.body.get("tipo").asString());
        assertEquals("Almoço", criado.body.get("descricao").asString());
        assertEquals(4290, criado.body.get("valorCentavos").asLong());
        assertEquals("BRL", criado.body.get("moeda").asString(), "moeda da conta");
        assertEquals("2026-11-29", criado.body.get("data").asString());
        assertEquals("2026-11-29", criado.body.get("pagoEm").asString());
        assertEquals(contaId, criado.body.get("contaId").asLong());
        assertEquals(categoriaId, criado.body.get("categoriaId").asLong());
        assertEquals("Restaurante", criado.body.get("observacao").asString());
        assertEquals(0, criado.body.get("versao").asInt());
        assertFalse(criado.body.has("espacoId"), "o espaço não é exposto");

        long espacoId = espacoDe(conta.id);
        assertEquals(1, lancamentosNoEspaco(espacoId));
        assertEquals(1, trilha(espacoId, "CRIAR"));
        String depois = jdbc.queryForObject(
            "select depois from auditoria_financeira where espaco_id = ? and entidade = 'LANCAMENTO_FINANCEIRO'"
                + " and operacao = 'CRIAR'", String.class, espacoId);
        JsonNode retrato = JsonFinanceiro.ler(depois);
        assertEquals("Almoço", retrato.get("descricao").asString());
        assertEquals(4290, retrato.get("valorCentavos").asLong());
        assertEquals("2026-11-29", retrato.get("pagoEm").asString());
        assertNull(jdbc.queryForObject(
            "select antes from auditoria_financeira where espaco_id = ?"
                + " and entidade = 'LANCAMENTO_FINANCEIRO' and operacao = 'CRIAR'",
            String.class, espacoId), "criação não tem 'antes'");
        assertEquals(conta.id, jdbc.queryForObject(
            "select ator_usuario_id from auditoria_financeira where espaco_id = ?"
                + " and entidade = 'LANCAMENTO_FINANCEIRO' and operacao = 'CRIAR'",
            Long.class, espacoId));
    }

    @Test
    @DisplayName("RN-100/RN-101 — replay da mesma chave devolve o mesmo 201/Location; conteúdo diferente é 422")
    void replayDaMesmaChaveNaoDuplica() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta).body.get("id").asLong();
        long categoriaId = criarCategoria(conta, "Categoria F1T03", "DESPESA").body.get("id").asLong();
        String chave = UUID.randomUUID().toString();
        Map<String, Object> dados = dadosLancamento(contaId, categoriaId);

        var primeira = call("POST", "/financas/lancamentos", dados, conta.token, chave);
        var segunda = call("POST", "/financas/lancamentos", dados, conta.token, chave);
        Map<String, Object> divergente = dadosLancamento(contaId, categoriaId);
        divergente.put("valorCentavos", 1);
        var outra = call("POST", "/financas/lancamentos", divergente, conta.token, chave);

        assertEquals(201, primeira.status);
        assertEquals(201, segunda.status);
        assertEquals(primeira.body.get("id").asLong(), segunda.body.get("id").asLong());
        assertEquals(primeira.response.headers().firstValue("Location"),
            segunda.response.headers().firstValue("Location"), "o replay devolve o mesmo Location");
        assertEquals(422, outra.status);
        assertEquals("CHAVE_IDEMPOTENCIA_REUTILIZADA", outra.body.get("code").asString());
        long espacoId = espacoDe(conta.id);
        assertEquals(1, lancamentosNoEspaco(espacoId), "a criação roda uma única vez");
        assertEquals(1, trilha(espacoId, "CRIAR"));
    }

    @Test
    @DisplayName("RN-100 — sem Idempotency-Key a criação é 400 e não cria espaço nem categorias")
    void semChaveDeIdempotenciaFalha() throws Exception {
        Conta conta = conta();

        var resultado = call("POST", "/financas/lancamentos", Map.of(
            "tipo", "DESPESA", "descricao", "Sem chave", "valorCentavos", 1,
            "data", "2026-11-29", "contaId", 1, "categoriaId", 1), conta.token, null);

        assertEquals(400, resultado.status);
        assertEquals("CHAVE_IDEMPOTENCIA_INVALIDA", resultado.body.get("code").asString());
        assertEquals(0, espacosDoUsuario(conta.id), "chave inválida não cria espaço/categorias padrão");
    }

    @Test
    @DisplayName("RF-03 — GET /{id} devolve o lançamento e 404 para id inexistente")
    void buscaPorIdDevolve200() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta).body.get("id").asLong();
        long categoriaId = criarCategoria(conta, "Categoria F1T03", "DESPESA").body.get("id").asLong();
        long id = criarLancamento(conta, dadosLancamento(contaId, categoriaId)).body.get("id").asLong();

        var encontrado = call("GET", "/financas/lancamentos/" + id, null, conta.token);
        var inexistente = call("GET", "/financas/lancamentos/999999", null, conta.token);

        assertEquals(200, encontrado.status);
        assertEquals(id, encontrado.body.get("id").asLong());
        assertEquals("Almoço", encontrado.body.get("descricao").asString());
        assertEquals(404, inexistente.status);
        assertEquals("NAO_ENCONTRADO", inexistente.body.get("code").asString());
    }

    @Test
    @DisplayName("RN-103 — PUT com a versão atual grava e incrementa; versão vencida é 409 sem gravar")
    void atualizacaoComControleOtimista() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta).body.get("id").asLong();
        long categoriaId = criarCategoria(conta, "Categoria F1T03", "DESPESA").body.get("id").asLong();
        long id = criarLancamento(conta, dadosLancamento(contaId, categoriaId)).body.get("id").asLong();
        Map<String, Object> atualizacao = dadosLancamento(contaId, categoriaId);
        atualizacao.put("descricao", "Almoço de equipe");
        atualizacao.put("valorCentavos", 5990);
        atualizacao.put("pagoEm", null);
        atualizacao.put("observacao", null);
        atualizacao.put("versao", 0);

        var atualizado = call("PUT", "/financas/lancamentos/" + id, atualizacao, conta.token);
        var vencida = call("PUT", "/financas/lancamentos/" + id, atualizacao, conta.token);

        assertEquals(200, atualizado.status, atualizado.body == null ? "" : atualizado.body.toString());
        assertEquals(1, atualizado.body.get("versao").asInt());
        assertEquals("Almoço de equipe", atualizado.body.get("descricao").asString());
        assertEquals(5990, atualizado.body.get("valorCentavos").asLong());
        assertTrue(atualizado.body.get("pagoEm").isNull(), "pagoEm nulo volta para pendente");
        assertTrue(atualizado.body.get("observacao").isNull());
        assertEquals(409, vencida.status);
        assertEquals("CONFLITO_CONCORRENCIA", vencida.body.get("code").asString());
        long espacoId = espacoDe(conta.id);
        assertEquals("Almoço de equipe", jdbc.queryForObject(
            "select descricao from lancamentos where id = ?", String.class, id), "a gravação vencida não sobrescreveu");
        assertEquals(1, trilha(espacoId, "CRIAR"));
        assertEquals(1, trilha(espacoId, "ALTERAR"));
        String antes = jdbc.queryForObject(
            "select antes from auditoria_financeira where espaco_id = ?"
                + " and entidade = 'LANCAMENTO_FINANCEIRO' and operacao = 'ALTERAR'", String.class, espacoId);
        String depois = jdbc.queryForObject(
            "select depois from auditoria_financeira where espaco_id = ?"
                + " and entidade = 'LANCAMENTO_FINANCEIRO' and operacao = 'ALTERAR'", String.class, espacoId);
        assertEquals("Almoço", JsonFinanceiro.ler(antes).get("descricao").asString());
        assertEquals("Almoço de equipe", JsonFinanceiro.ler(depois).get("descricao").asString());
    }

    @Test
    @DisplayName("RN-103/RC-06 — PUT sem versao é 400 DADOS_INVALIDOS (não atualiza)")
    void versaoAusenteEh400() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta).body.get("id").asLong();
        long categoriaId = criarCategoria(conta, "Categoria F1T03", "DESPESA").body.get("id").asLong();
        long id = criarLancamento(conta, dadosLancamento(contaId, categoriaId)).body.get("id").asLong();
        Map<String, Object> semVersao = dadosLancamento(contaId, categoriaId);
        semVersao.put("descricao", "Tentativa");

        var resultado = call("PUT", "/financas/lancamentos/" + id, semVersao, conta.token);

        assertEquals(400, resultado.status);
        assertEquals("DADOS_INVALIDOS", resultado.body.get("code").asString());
        assertTrue(temErro(resultado.body, "versao"), resultado.body.toString());
        assertEquals("Almoço", jdbc.queryForObject(
            "select descricao from lancamentos where id = ?", String.class, id));
    }

    @Test
    @DisplayName("RF-06/RN-110 — excluir é 204 com trilha EXCLUIR; a segunda exclusão é 404")
    void exclusaoRemoveERegistraTrilha() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta).body.get("id").asLong();
        long categoriaId = criarCategoria(conta, "Categoria F1T03", "DESPESA").body.get("id").asLong();
        long id = criarLancamento(conta, dadosLancamento(contaId, categoriaId)).body.get("id").asLong();
        long espacoId = espacoDe(conta.id);

        var exclusao = call("DELETE", "/financas/lancamentos/" + id, null, conta.token);
        var segunda = call("DELETE", "/financas/lancamentos/" + id, null, conta.token);

        assertEquals(204, exclusao.status);
        assertNull(exclusao.body);
        assertEquals(404, segunda.status);
        assertEquals("NAO_ENCONTRADO", segunda.body.get("code").asString());
        assertEquals(0, lancamentosNoEspaco(espacoId));
        assertEquals(1, trilha(espacoId, "EXCLUIR"));
        String antes = jdbc.queryForObject(
            "select antes from auditoria_financeira where espaco_id = ?"
                + " and entidade = 'LANCAMENTO_FINANCEIRO' and operacao = 'EXCLUIR'", String.class, espacoId);
        assertEquals("Almoço", JsonFinanceiro.ler(antes).get("descricao").asString());
    }

    @Test
    @DisplayName("CA5/CA-isolamento — lançamento de outro usuário é 404 em todas as rotas e não muda nada")
    void isolamentoEntreUsuarios() throws Exception {
        Conta a = conta();
        Conta b = conta();
        long contaA = criarConta(a).body.get("id").asLong();
        long categoriaA = criarCategoria(a, "Categoria F1T03", "DESPESA").body.get("id").asLong();
        long id = criarLancamento(a, dadosLancamento(contaA, categoriaA)).body.get("id").asLong();
        Map<String, Object> edicao = dadosLancamento(contaA, categoriaA);
        edicao.put("versao", 0);

        assertEquals(404, call("GET", "/financas/lancamentos/" + id, null, b.token).status);
        assertEquals(404, call("PUT", "/financas/lancamentos/" + id, edicao, b.token).status);
        assertEquals(404, call("DELETE", "/financas/lancamentos/" + id, null, b.token).status);
        assertEquals(0, call("GET", "/financas/lancamentos", null, b.token).body.size(),
            "cada um só vê o próprio");
        assertEquals(1, call("GET", "/financas/lancamentos", null, a.token).body.size());
        assertEquals("Almoço", jdbc.queryForObject(
            "select descricao from lancamentos where id = ?", String.class, id));
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from auditoria_financeira where espaco_id = ?"
                + " and entidade = 'LANCAMENTO_FINANCEIRO' and operacao <> 'CRIAR'",
            Integer.class, espacoDe(a.id)), "nenhuma tentativa de B gerou efeito no espaço de A");
    }

    @Test
    @DisplayName("CA6 — conta/categoria de outro espaço ou inexistente é 404, sem gravar")
    void contaECategoriaDeOutroEspacoSao404() throws Exception {
        Conta a = conta();
        Conta b = conta();
        long contaA = criarConta(a).body.get("id").asLong();
        long categoriaA = criarCategoria(a, "Categoria F1T03", "DESPESA").body.get("id").asLong();

        var contaAlheia = criarLancamento(b, dadosLancamento(contaA, categoriaA));
        assertEquals(404, contaAlheia.status, contaAlheia.body == null ? "" : contaAlheia.body.toString());
        assertEquals("NAO_ENCONTRADO", contaAlheia.body.get("code").asString());
        assertTrue(contaAlheia.body.get("message").asString().contains("Conta"),
            "mensagem de conta não encontrada");

        long contaB = criarConta(b).body.get("id").asLong();
        var categoriaAlheia = criarLancamento(b, dadosLancamento(contaB, categoriaA));
        assertEquals(404, categoriaAlheia.status);
        assertEquals("NAO_ENCONTRADO", categoriaAlheia.body.get("code").asString());
        assertTrue(categoriaAlheia.body.get("message").asString().contains("Categoria"),
            "mensagem de categoria não encontrada");
        assertEquals(0, lancamentosNoEspaco(espacoDe(b.id)));
    }

    @Test
    @DisplayName("RN-071 — categoria de natureza diferente do tipo é 422 NATUREZA_INCOMPATIVEL no categoriaId")
    void naturezaDivergenteEh422() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta).body.get("id").asLong();
        long categoriaDespesa = criarCategoria(conta, "Despesa F1T03", "DESPESA").body.get("id").asLong();
        Map<String, Object> receita = dadosLancamento(contaId, categoriaDespesa);
        receita.put("tipo", "RECEITA");

        var resultado = criarLancamento(conta, receita);

        assertEquals(422, resultado.status);
        assertEquals("NATUREZA_INCOMPATIVEL", resultado.body.get("code").asString());
        assertTrue(temErro(resultado.body, "categoriaId"), resultado.body.toString());
        assertEquals(0, lancamentosNoEspaco(espacoDe(conta.id)));
    }

    @Test
    @DisplayName("RN-005/RC-05 — moeda igual é aceita; divergente é 422; fora do formato é 400")
    void moedaDoLancamento() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta).body.get("id").asLong();
        long categoriaId = criarCategoria(conta, "Categoria F1T03", "DESPESA").body.get("id").asLong();
        Map<String, Object> igual = dadosLancamento(contaId, categoriaId);
        igual.put("moeda", "BRL");
        Map<String, Object> divergente = dadosLancamento(contaId, categoriaId);
        divergente.put("moeda", "USD");
        Map<String, Object> formato = dadosLancamento(contaId, categoriaId);
        formato.put("moeda", "brl");

        var aceita = criarLancamento(conta, igual);
        var recusada = criarLancamento(conta, divergente);
        var invalida = criarLancamento(conta, formato);

        assertEquals(201, aceita.status, aceita.body == null ? "" : aceita.body.toString());
        assertEquals("BRL", aceita.body.get("moeda").asString());
        assertEquals(422, recusada.status);
        assertEquals("MOEDA_INCOMPATIVEL", recusada.body.get("code").asString());
        assertEquals(400, invalida.status);
        assertEquals("DADOS_INVALIDOS", invalida.body.get("code").asString());
        assertTrue(temErro(invalida.body, "moeda"), invalida.body.toString());
    }

    @Test
    @DisplayName("CA7/RC-06 — conta arquivada: novo lançamento 409; editar o existente é permitido; trocar para ela, não")
    void contaArquivadaBloqueiaNovoETroca() throws Exception {
        Conta conta = conta();
        long contaA = criarConta(conta, "Conta A").body.get("id").asLong();
        long contaB = criarConta(conta, "Conta B").body.get("id").asLong();
        long categoriaId = criarCategoria(conta, "Categoria F1T03", "DESPESA").body.get("id").asLong();
        long id = criarLancamento(conta, dadosLancamento(contaA, categoriaId)).body.get("id").asLong();
        assertEquals(200, call("POST", "/financas/contas/" + contaA + "/arquivar", null, conta.token).status);
        assertEquals(200, call("POST", "/financas/contas/" + contaB + "/arquivar", null, conta.token).status);

        Map<String, Object> mesmaConta = dadosLancamento(contaA, categoriaId);
        mesmaConta.put("descricao", "Almoço pago");
        mesmaConta.put("versao", 0);
        Map<String, Object> outraConta = dadosLancamento(contaB, categoriaId);
        outraConta.put("versao", 1);

        var novo = criarLancamento(conta, dadosLancamento(contaA, categoriaId));
        var edicaoPermitida = call("PUT", "/financas/lancamentos/" + id, mesmaConta, conta.token);
        var trocaBloqueada = call("PUT", "/financas/lancamentos/" + id, outraConta, conta.token);

        assertEquals(409, novo.status);
        assertEquals("CONTA_ARQUIVADA", novo.body.get("code").asString());
        assertEquals(200, edicaoPermitida.status, edicaoPermitida.body == null ? "" : edicaoPermitida.body.toString());
        assertEquals("Almoço pago", edicaoPermitida.body.get("descricao").asString());
        assertEquals(409, trocaBloqueada.status);
        assertEquals("CONTA_ARQUIVADA", trocaBloqueada.body.get("code").asString());
        assertEquals(contaA, jdbc.queryForObject(
            "select conta_id from lancamentos where id = ?", Long.class, id), "a troca bloqueada não gravou");
    }

    @Test
    @DisplayName("CA7/RC-06 — categoria arquivada: novo 409; editar o existente é permitido; desarquivar volta a permitir")
    void categoriaArquivadaBloqueiaNovoETroca() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta).body.get("id").asLong();
        long categoria = criarCategoria(conta, "Categoria F1T03", "DESPESA").body.get("id").asLong();
        long id = criarLancamento(conta, dadosLancamento(contaId, categoria)).body.get("id").asLong();
        assertEquals(200, call("POST", "/financas/categorias/" + categoria + "/arquivar", null,
            conta.token).status);

        Map<String, Object> mesmaCategoria = dadosLancamento(contaId, categoria);
        mesmaCategoria.put("descricao", "Almoço pago");
        mesmaCategoria.put("versao", 0);

        var novo = criarLancamento(conta, dadosLancamento(contaId, categoria));
        var edicaoPermitida = call("PUT", "/financas/lancamentos/" + id, mesmaCategoria, conta.token);
        assertEquals(200, call("POST", "/financas/categorias/" + categoria + "/desarquivar", null,
            conta.token).status);
        var depois = criarLancamento(conta, dadosLancamento(contaId, categoria));

        assertEquals(409, novo.status);
        assertEquals("CATEGORIA_ARQUIVADA", novo.body.get("code").asString());
        assertEquals(200, edicaoPermitida.status, edicaoPermitida.body == null ? "" : edicaoPermitida.body.toString());
        assertEquals(201, depois.status, depois.body == null ? "" : depois.body.toString());
    }

    @Test
    @DisplayName("RF-10/RC-07 — excluir conta/categoria com lançamento é 409; arquivar e excluir o lançamento libera")
    void exclusaoDeContaECategoriaComLancamentoEh409() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta).body.get("id").asLong();
        long categoriaId = criarCategoria(conta, "Categoria F1T03", "DESPESA").body.get("id").asLong();
        long lancamentoId = criarLancamento(conta, dadosLancamento(contaId, categoriaId))
            .body.get("id").asLong();

        var contaBloqueada = call("DELETE", "/financas/contas/" + contaId, null, conta.token);
        var categoriaBloqueada = call("DELETE", "/financas/categorias/" + categoriaId, null, conta.token);
        assertEquals(409, contaBloqueada.status);
        assertEquals("CONTA_COM_LANCAMENTOS", contaBloqueada.body.get("code").asString());
        assertEquals(409, categoriaBloqueada.status);
        assertEquals("CATEGORIA_COM_LANCAMENTOS", categoriaBloqueada.body.get("code").asString());

        assertEquals(200, call("POST", "/financas/contas/" + contaId + "/arquivar", null, conta.token).status);
        assertEquals(200, call("POST", "/financas/categorias/" + categoriaId + "/arquivar", null,
            conta.token).status);
        assertEquals(204, call("DELETE", "/financas/lancamentos/" + lancamentoId, null, conta.token).status);
        assertEquals(204, call("DELETE", "/financas/categorias/" + categoriaId, null, conta.token).status);
        assertEquals(204, call("DELETE", "/financas/contas/" + contaId, null, conta.token).status);
    }

    @Test
    @DisplayName("RF-10/CA8 — excluir a conta do usuário remove os lançamentos junto do espaço")
    void exclusaoDeContaDoUsuarioRemovelancamentos() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta).body.get("id").asLong();
        long categoriaId = criarCategoria(conta, "Categoria F1T03", "DESPESA").body.get("id").asLong();
        criarLancamento(conta, dadosLancamento(contaId, categoriaId));
        long espacoId = espacoDe(conta.id);
        assertEquals(1, lancamentosNoEspaco(espacoId));

        var exclusao = call("DELETE", "/usuarios/conta", Map.of("senha", "Senha-atual-2026"), conta.token);

        assertEquals(204, exclusao.status);
        assertEquals(0, lancamentosNoEspaco(espacoId), "a exclusão de conta remove os lançamentos");
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from auditoria_financeira where espaco_id = ?", Integer.class, espacoId),
            "a trilha do espaço sai em cascata");
    }

    @Test
    @DisplayName("CA9/RC-05 — validações de tipo/texto/valor/ids são 400 DADOS_INVALIDOS e não gravam")
    void validacoesDeEntrada() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta).body.get("id").asLong();
        long categoriaId = criarCategoria(conta, "Categoria F1T03", "DESPESA").body.get("id").asLong();

        Map<String, Object> semTipo = dadosLancamento(contaId, categoriaId);
        semTipo.remove("tipo");
        Map<String, Object> tipoInvalido = dadosLancamento(contaId, categoriaId);
        tipoInvalido.put("tipo", "CRIPTO");
        Map<String, Object> semDescricao = dadosLancamento(contaId, categoriaId);
        semDescricao.remove("descricao");
        Map<String, Object> descricaoLonga = dadosLancamento(contaId, categoriaId);
        descricaoLonga.put("descricao", "x".repeat(201));
        Map<String, Object> descricaoHtml = dadosLancamento(contaId, categoriaId);
        descricaoHtml.put("descricao", "Almoço <script>");
        Map<String, Object> descricaoBidi = dadosLancamento(contaId, categoriaId);
        descricaoBidi.put("descricao", "Almoço\u202E");
        Map<String, Object> semValor = dadosLancamento(contaId, categoriaId);
        semValor.remove("valorCentavos");
        Map<String, Object> valorZero = dadosLancamento(contaId, categoriaId);
        valorZero.put("valorCentavos", 0);
        Map<String, Object> valorNegativo = dadosLancamento(contaId, categoriaId);
        valorNegativo.put("valorCentavos", -1);
        Map<String, Object> valorDecimal = dadosLancamento(contaId, categoriaId);
        valorDecimal.put("valorCentavos", 1234.56);
        Map<String, Object> valorString = dadosLancamento(contaId, categoriaId);
        valorString.put("valorCentavos", "1234");
        Map<String, Object> semData = dadosLancamento(contaId, categoriaId);
        semData.remove("data");
        Map<String, Object> semConta = dadosLancamento(contaId, categoriaId);
        semConta.remove("contaId");
        Map<String, Object> semCategoria = dadosLancamento(contaId, categoriaId);
        semCategoria.remove("categoriaId");
        Map<String, Object> observacaoLonga = dadosLancamento(contaId, categoriaId);
        observacaoLonga.put("observacao", "x".repeat(2001));
        Map<String, Object> observacaoControle = dadosLancamento(contaId, categoriaId);
        observacaoControle.put("observacao", "Obs\u0000");
        Map<String, Object> observacaoHtml = dadosLancamento(contaId, categoriaId);
        observacaoHtml.put("observacao", "Almoço <b>especial</b>");
        Map<String, Object> contaZero = dadosLancamento(contaId, categoriaId);
        contaZero.put("contaId", 0);

        for (Map<String, Object> invalido : List.of(semTipo, tipoInvalido, semDescricao, descricaoLonga,
            descricaoHtml, descricaoBidi, semValor, valorZero, valorNegativo, valorDecimal, valorString,
            semData, semConta, semCategoria, observacaoLonga, observacaoControle, observacaoHtml, contaZero)) {
            var resultado = criarLancamento(conta, invalido);
            assertEquals(400, resultado.status, "payload inválido: " + invalido + " -> " + resultado.body);
            assertEquals("DADOS_INVALIDOS", resultado.body.get("code").asString(),
                "payload: " + invalido + " -> " + resultado.body);
        }
        assertEquals(0, lancamentosNoEspaco(espacoDe(conta.id)), "nenhum lançamento inválido foi gravado");
    }

    @Test
    @DisplayName("CA-limite — descrição 200/201, observação 2000/2001 e datas nos limites")
    void limitesDeTextoEDatas() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta).body.get("id").asLong();
        long categoriaId = criarCategoria(conta, "Categoria F1T03", "DESPESA").body.get("id").asLong();

        Map<String, Object> descricao200 = dadosLancamento(contaId, categoriaId);
        descricao200.put("descricao", "D" + "x".repeat(199));
        Map<String, Object> descricao201 = dadosLancamento(contaId, categoriaId);
        descricao201.put("descricao", "D" + "x".repeat(200));
        Map<String, Object> observacao2000 = dadosLancamento(contaId, categoriaId);
        observacao2000.put("observacao", "O" + "y".repeat(1999));
        Map<String, Object> observacao2001 = dadosLancamento(contaId, categoriaId);
        observacao2001.put("observacao", "O" + "y".repeat(2000));
        Map<String, Object> dataMinima = dadosLancamento(contaId, categoriaId);
        dataMinima.put("data", "0001-01-01");
        Map<String, Object> dataMaxima = dadosLancamento(contaId, categoriaId);
        dataMaxima.put("data", "9999-12-31");
        dataMaxima.put("pagoEm", "9999-12-31");
        Map<String, Object> dataFora = dadosLancamento(contaId, categoriaId);
        dataFora.put("data", "+999999999-12-31");

        assertEquals(201, criarLancamento(conta, descricao200).status);
        assertEquals(400, criarLancamento(conta, descricao201).status);
        assertEquals(201, criarLancamento(conta, observacao2000).status);
        assertEquals(400, criarLancamento(conta, observacao2001).status);
        var minima = criarLancamento(conta, dataMinima);
        var maxima = criarLancamento(conta, dataMaxima);
        assertEquals(201, minima.status);
        assertEquals("0001-01-01", minima.body.get("data").asString());
        assertEquals(201, maxima.status);
        assertEquals("9999-12-31", maxima.body.get("data").asString());
        assertEquals("9999-12-31", maxima.body.get("pagoEm").asString());
        var fora = criarLancamento(conta, dataFora);
        assertEquals(400, fora.status);
        assertTrue(temErro(fora.body, "data"), fora.body.toString());
    }

    @Test
    @DisplayName("CA-limite/RN-001 — o teto de R$ 100 bi em centavos é aceito; acima dele e fora do long são 400")
    void valorCentavosNosLimites() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta).body.get("id").asLong();
        long categoriaId = criarCategoria(conta, "Categoria F1T03", "DESPESA").body.get("id").asLong();
        Map<String, Object> maximo = dadosLancamento(contaId, categoriaId);
        maximo.put("valorCentavos", LimiteValorLancamento.TETO_CENTAVOS);
        Map<String, Object> acimaDoTeto = dadosLancamento(contaId, categoriaId);
        acimaDoTeto.put("valorCentavos", LimiteValorLancamento.TETO_CENTAVOS + 1);
        Map<String, Object> longMaximo = dadosLancamento(contaId, categoriaId);
        longMaximo.put("valorCentavos", Long.MAX_VALUE);

        var criado = criarLancamento(conta, maximo);
        var recusado = criarLancamento(conta, acimaDoTeto);
        var recusadoLong = criarLancamento(conta, longMaximo);

        assertEquals(201, criado.status, criado.body == null ? "" : criado.body.toString());
        assertEquals(LimiteValorLancamento.TETO_CENTAVOS, criado.body.get("valorCentavos").asLong());
        assertEquals(LimiteValorLancamento.TETO_CENTAVOS, jdbc.queryForObject(
            "select valor_centavos from lancamentos where id = ?", Long.class,
            criado.body.get("id").asLong()));
        assertEquals(400, recusado.status, recusado.body == null ? "" : recusado.body.toString());
        assertEquals("DADOS_INVALIDOS", recusado.body.get("code").asString());
        assertTrue(temErro(recusado.body, "valorCentavos"), recusado.body.toString());
        assertEquals(400, recusadoLong.status, "acima do teto não pode estourar somas futuras");
        assertTrue(temErro(recusadoLong.body, "valorCentavos"), recusadoLong.body.toString());
        assertEquals(1, lancamentosNoEspaco(espacoDe(conta.id)), "só o valor no teto foi gravado");
    }

    @Test
    @DisplayName("RC-05 — defesa em profundidade do serviço: observação com '<'/'>' é VALOR_INVALIDO")
    void servicoRecusaObservacaoComHtml() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta).body.get("id").asLong();
        long categoriaId = criarCategoria(conta, "Categoria F1T03", "DESPESA").body.get("id").asLong();
        long espacoId = espacoDe(conta.id);
        LancamentoFinanceiroCriacaoRequest request = new LancamentoFinanceiroCriacaoRequest(
            "DESPESA", "Direto no serviço", json.valueToTree(4290),
            LocalDate.parse("2026-11-29"), LocalDate.parse("2026-11-29"), contaId, categoriaId,
            "a < b > c", null);

        ValorInvalidoException falha = assertThrows(ValorInvalidoException.class,
            () -> lancamentos.criar(conta.id, espacoId, request));

        assertEquals("VALOR_INVALIDO", falha.codigo());
        assertEquals(400, falha.status());
        assertEquals("observacao", falha.campos().get(0).campo());
        assertEquals(0, lancamentosNoEspaco(espacoId), "nada é gravado antes de recusar a observação");
    }

    @Test
    @DisplayName("RF-031/RC-05 — pago/pendente ida e volta; descrição em NFD é normalizada em NFC")
    void pagoPendenteENfc() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta).body.get("id").asLong();
        long categoriaId = criarCategoria(conta, "Categoria F1T03", "DESPESA").body.get("id").asLong();
        Map<String, Object> pendente = dadosLancamento(contaId, categoriaId);
        pendente.remove("pagoEm");
        pendente.put("descricao", "Almoc\u0327o");

        var criado = criarLancamento(conta, pendente);
        assertEquals(201, criado.status);
        assertTrue(criado.body.get("pagoEm").isNull(), "sem pagoEm é pendente");
        assertEquals("Almoço", criado.body.get("descricao").asString(), "NFC aplicado no serviço");
        long id = criado.body.get("id").asLong();

        Map<String, Object> pago = dadosLancamento(contaId, categoriaId);
        pago.put("versao", 0);
        var pagoEm = call("PUT", "/financas/lancamentos/" + id, pago, conta.token);
        assertEquals(200, pagoEm.status);
        assertEquals("2026-11-29", pagoEm.body.get("pagoEm").asString());

        Map<String, Object> desfazer = dadosLancamento(contaId, categoriaId);
        desfazer.put("pagoEm", null);
        desfazer.put("versao", 1);
        var voltou = call("PUT", "/financas/lancamentos/" + id, desfazer, conta.token);
        assertEquals(200, voltou.status);
        assertTrue(voltou.body.get("pagoEm").isNull());
        assertEquals("Almoço", jdbc.queryForObject(
            "select descricao from lancamentos where id = ?", String.class, id));
    }

    @Test
    @DisplayName("RF-03 — lista ordenada por data desc e id desc, sem expor espaço")
    void listaOrdenada() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta).body.get("id").asLong();
        long categoriaId = criarCategoria(conta, "Categoria F1T03", "DESPESA").body.get("id").asLong();
        long primeiro = criarLancamento(conta, comData(contaId, categoriaId, "2026-11-01")).body.get("id").asLong();
        long terceiro = criarLancamento(conta, comData(contaId, categoriaId, "2026-11-03")).body.get("id").asLong();
        long segundo = criarLancamento(conta, comData(contaId, categoriaId, "2026-11-02")).body.get("id").asLong();
        long mesmoDia = criarLancamento(conta, comData(contaId, categoriaId, "2026-11-03")).body.get("id").asLong();

        var lista = call("GET", "/financas/lancamentos", null, conta.token);

        assertEquals(200, lista.status);
        assertEquals(4, lista.body.size());
        assertEquals(mesmoDia, lista.body.get(0).get("id").asLong(), "empate por id desc");
        assertEquals(terceiro, lista.body.get(1).get("id").asLong());
        assertEquals(segundo, lista.body.get(2).get("id").asLong());
        assertEquals(primeiro, lista.body.get(3).get("id").asLong());
        assertFalse(lista.body.get(0).has("espacoId"));
    }

    Map<String, Object> comData(long contaId, long categoriaId, String data) {
        Map<String, Object> dados = dadosLancamento(contaId, categoriaId);
        dados.put("data", data);
        return dados;
    }

    @Test
    @DisplayName("RC-08 — corpo declarado acima de 64 KB é 413 CORPO_MUITO_GRANDE e não cria espaço/lançamento")
    void corpoAcimaDoLimiteEh413() throws Exception {
        Conta conta = conta();
        String corpo = json.writeValueAsString(Map.of(
            "tipo", "DESPESA", "descricao", "Corpo grande", "valorCentavos", 1,
            "data", "2026-11-29", "contaId", 1, "categoriaId", 1,
            "observacao", "x".repeat(70 * 1024)));

        var resultado = chamar("POST", "/financas/lancamentos", corpo, "application/json", conta.token,
            UUID.randomUUID().toString());

        assertEquals(413, resultado.status, resultado.body == null ? "" : resultado.body.toString());
        assertEquals("CORPO_MUITO_GRANDE", resultado.body.get("code").asString());
        assertEquals("Corpo muito grande", resultado.body.get("title").asString());
        assertTrue(resultado.response.headers().firstValue("Content-Type").orElse("")
            .startsWith("application/problem+json"));
        assertEquals("/api/financas/lancamentos", resultado.body.get("instance").asString());
        assertEquals(0, espacosDoUsuario(conta.id), "o 413 é decidido antes do controller/space");
        assertEquals(200, call("GET", "/financas/lancamentos", null, conta.token).status,
            "leitura normal não é afetada");
    }

    @Test
    @DisplayName("RC-08/R6 — corpo em chunked (sem Content-Length) também respeita o limite de 64 KB")
    void corpoChunkedAcimaDoLimiteEh413() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta).body.get("id").asLong();
        long categoriaId = criarCategoria(conta, "Categoria F1T03", "DESPESA").body.get("id").asLong();

        // Requisição normal em chunked: o wrapper entrega o mesmo JSON e a criação funciona.
        byte[] pequeno = json.writeValueAsBytes(dadosLancamento(contaId, categoriaId));
        var normal = chunked("/financas/lancamentos", pequeno, conta.token);
        assertEquals(201, normal.status, normal.body == null ? "" : normal.body.toString());
        assertEquals("Almoço", normal.body.get("descricao").asString());
        assertEquals("Restaurante", normal.body.get("observacao").asString());

        // Corpo grande sem Content-Length: o filtro drena até 64 KB + 1 e responde o mesmo 413.
        byte[] gigante = json.writeValueAsBytes(Map.of(
            "tipo", "DESPESA", "descricao", "Chunked grande", "valorCentavos", 1,
            "data", "2026-11-29", "contaId", contaId, "categoriaId", categoriaId,
            "observacao", "x".repeat(70 * 1024)));
        var recusado = chunked("/financas/lancamentos", gigante, conta.token);

        assertEquals(413, recusado.status, recusado.body == null ? "" : recusado.body.toString());
        assertEquals("CORPO_MUITO_GRANDE", recusado.body.get("code").asString());
        assertEquals("Corpo muito grande", recusado.body.get("title").asString());
        assertEquals("O corpo da requisição excede o limite de 64 KB.", recusado.body.get("message").asString());
        assertEquals("/api/financas/lancamentos", recusado.body.get("instance").asString());
        assertEquals(1, lancamentosNoEspaco(espacoDe(conta.id)), "o corpo recusado não chega ao controller");
    }

    /** POST em {@code Transfer-Encoding: chunked}: o publisher de InputStream não declara Content-Length. */
    Resultado chunked(String path, byte[] corpo, String token) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api" + path))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer " + token)
            .header("Idempotency-Key", UUID.randomUUID().toString());
        var request = builder.POST(HttpRequest.BodyPublishers.ofInputStream(
            () -> new ByteArrayInputStream(corpo))).build();
        var response = client.send(request, HttpResponse.BodyHandlers.ofString());
        return new Resultado(response.statusCode(),
            response.body() == null || response.body().isBlank() ? null : json.readTree(response.body()),
            response);
    }

    @Test
    @DisplayName("RF-12/RC-05 — datas inválidas são 400 (parse ou faixa), nunca 500")
    void datasInvalidasSao400() throws Exception {
        Conta conta = conta();
        long contaId = criarConta(conta).body.get("id").asLong();
        long categoriaId = criarCategoria(conta, "Categoria F1T03", "DESPESA").body.get("id").asLong();
        for (String data : List.of("2026-02-30", "31/12/2026", "")) {
            Map<String, Object> dados = dadosLancamento(contaId, categoriaId);
            dados.put("data", data);
            var resultado = criarLancamento(conta, dados);
            assertEquals(400, resultado.status, "data inválida: " + data);
            assertTrue(List.of("DADOS_INVALIDOS", "REQUISICAO_INVALIDA")
                .contains(resultado.body.get("code").asString()), data + " -> " + resultado.body);
        }
        Map<String, Object> pagoFora = dadosLancamento(contaId, categoriaId);
        pagoFora.put("pagoEm", "+999999999-12-31");
        var resultado = criarLancamento(conta, pagoFora);
        assertEquals(400, resultado.status);
        assertTrue(temErro(resultado.body, "pagoEm"), resultado.body.toString());
    }

    @Test
    @DisplayName("RF-14 — com a flag ligada, método e mídia errados continuam 405/415 normais")
    void flagLigadaMantemContratoDeMetodoEMidia() throws Exception {
        Conta conta = conta();

        var metodo = call("PUT", "/financas/lancamentos", Map.of(), conta.token);
        var midia = chamar("POST", "/financas/lancamentos", "{}", "text/plain", conta.token,
            UUID.randomUUID().toString());

        assertEquals(405, metodo.status);
        assertEquals("METODO_NAO_PERMITIDO", metodo.body.get("code").asString());
        assertEquals(415, midia.status);
        assertEquals("MIDIA_NAO_SUPORTADA", midia.body.get("code").asString());
        assertEquals(0, espacosDoUsuario(conta.id), "415/405 não criam espaço");
    }
}
