package br.com.organizaai.backend;

import br.com.organizaai.backend.financas.service.CategoriasPadrao;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T02 — CRUD de categorias financeiras por HTTP no H2 (RF-020..022, RN-070/071/100/101/103, ADR-0008).
 *
 * <p>A tabela `categorias_financeiras` é criada pelo Hibernate (`ddl-auto=create` do perfil local) com os mesmos
 * tipos da V010, conferidos por {@code CategoriasFinanceirasMapeamentoTests}; a trilha/chaves vêm do espelho H2
 * da V008 (`@Sql`). A RLS, o índice parcial e o cascade da exclusão de conta no PostgreSQL são provados no
 * {@code PostgresIntegrationTests}. O conjunto padrão (36 categorias, sem trilha) é criado junto do espaço em
 * cada primeiro acesso — por isso as contagens são sempre por espaço, nunca globais.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:categorias_api;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=true"
})
@ActiveProfiles("local")
@Sql(scripts = "/financas/v008-h2.sql")
class CategoriasFinanceirasApiTests {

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

    /** Conta sem o primeiro acesso a Finanças: o espaço (e as 36 categorias) ainda não existe. */
    Conta contaSemEspaco() throws Exception {
        String email = UUID.randomUUID() + "@demo.invalid";
        assertEquals(200, call("POST", "/usuarios",
            Map.of("nome", "DEMO Categorias", "email", email, "senha", "Senha-atual-2026"), null).status);
        var login = call("POST", "/usuarios/login",
            Map.of("email", email, "senha", "Senha-atual-2026"), null);
        assertEquals(200, login.status);
        return new Conta(login.body.get("id").asLong(), login.body.get("token").asString());
    }

    Conta conta() throws Exception {
        Conta conta = contaSemEspaco();
        // Primeiro acesso ao módulo: cria o espaço e semeia o conjunto padrão (RF-021).
        assertEquals(200, call("GET", "/financas/espaco", null, conta.token).status);
        return conta;
    }

    Map<String, Object> dadosCategoria(String nome, String natureza) {
        Map<String, Object> dados = new HashMap<>();
        dados.put("nome", nome);
        dados.put("natureza", natureza);
        return dados;
    }

    Resultado criar(Conta conta, String nome, String natureza) throws Exception {
        return call("POST", "/financas/categorias", dadosCategoria(nome, natureza), conta.token,
            UUID.randomUUID().toString());
    }

    Resultado criarFilha(Conta conta, String nome, String natureza, long paiId) throws Exception {
        Map<String, Object> dados = dadosCategoria(nome, natureza);
        dados.put("categoriaPaiId", paiId);
        return call("POST", "/financas/categorias", dados, conta.token, UUID.randomUUID().toString());
    }

    long espacoDe(long usuarioId) {
        return jdbc.queryForObject("select id from espacos where dono_usuario_id = ?", Long.class, usuarioId);
    }

    int categoriasNoEspaco(long espacoId) {
        return jdbc.queryForObject("select count(*) from categorias_financeiras where espaco_id = ?",
            Integer.class, espacoId);
    }

    int categoriasComNome(long espacoId, String nome) {
        return jdbc.queryForObject("select count(*) from categorias_financeiras where espaco_id = ? and nome = ?",
            Integer.class, espacoId, nome);
    }

    int trilha(long espacoId, String operacao) {
        return jdbc.queryForObject(
            "select count(*) from auditoria_financeira where espaco_id = ? and entidade = 'CATEGORIA_FINANCEIRA'"
                + " and operacao = ?", Integer.class, espacoId, operacao);
    }

    /** Categoria padrão do espaço pelo nome e natureza (as duas "Outros" são desempatadas pela natureza). */
    JsonNode padrao(Conta conta, String nome, String natureza) throws Exception {
        var lista = call("GET", "/financas/categorias?incluirArquivadas=true", null, conta.token);
        assertEquals(200, lista.status);
        for (JsonNode categoria : lista.body) {
            if (nome.equals(categoria.get("nome").asString())
                && natureza.equals(categoria.get("natureza").asString())) {
                return categoria;
            }
        }
        throw new AssertionError("categoria padrão ausente: " + nome + "/" + natureza);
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

    static int indice(List<JsonNode> lista, long id) {
        for (int i = 0; i < lista.size(); i++) {
            if (lista.get(i).get("id").asLong() == id) {
                return i;
            }
        }
        return -1;
    }

    static List<JsonNode> itens(JsonNode lista) {
        List<JsonNode> itens = new java.util.ArrayList<>();
        lista.forEach(itens::add);
        return itens;
    }

    @Test
    @DisplayName("RF-05/RF-09 — criar categoria: 201, Location, campos e trilha CRIAR")
    void criacaoDevolve201LocationETrilha() throws Exception {
        Conta conta = conta();
        Map<String, Object> dados = dadosCategoria("Categoria nova", "DESPESA");
        dados.put("cor", "#123456");
        dados.put("icone", "tag");

        var criada = call("POST", "/financas/categorias", dados, conta.token, UUID.randomUUID().toString());

        assertEquals(201, criada.status, criada.body == null ? "" : criada.body.toString());
        assertTrue(criada.response.headers().firstValue("Content-Type").orElse("")
            .startsWith("application/json"));
        long id = criada.body.get("id").asLong();
        assertTrue(id > 0);
        assertEquals("/api/financas/categorias/" + id,
            criada.response.headers().firstValue("Location").orElse(""), "Location da criação");
        assertEquals("Categoria nova", criada.body.get("nome").asString());
        assertEquals("DESPESA", criada.body.get("natureza").asString());
        assertTrue(criada.body.get("categoriaPaiId").isNull(), "criação sem pai é raiz");
        assertEquals("#123456", criada.body.get("cor").asString());
        assertEquals("tag", criada.body.get("icone").asString());
        assertFalse(criada.body.get("arquivada").asBoolean());
        assertTrue(criada.body.get("arquivadoEm").isNull());
        assertEquals(0, criada.body.get("versao").asInt());
        assertFalse(criada.body.has("espacoId"), "o espaço não é exposto");

        long espacoId = espacoDe(conta.id);
        assertEquals(1, categoriasComNome(espacoId, "Categoria nova"));
        assertEquals(1, trilha(espacoId, "CRIAR"));
        String depois = jdbc.queryForObject(
            "select depois from auditoria_financeira where espaco_id = ? and operacao = 'CRIAR'",
            String.class, espacoId);
        assertTrue(depois.contains("\"nome\":\"Categoria nova\""), depois);
        assertTrue(depois.contains("\"natureza\":\"DESPESA\""), depois);
        assertNull(jdbc.queryForObject(
            "select antes from auditoria_financeira where espaco_id = ? and operacao = 'CRIAR'",
            String.class, espacoId), "criação não tem 'antes'");
        assertEquals(conta.id, jdbc.queryForObject(
            "select ator_usuario_id from auditoria_financeira where espaco_id = ? and operacao = 'CRIAR'",
            Long.class, espacoId));
    }

    @Test
    @DisplayName("RN-100/RN-101 — replay da mesma chave devolve o mesmo 201/Location; conteúdo diferente é 422")
    void replayDaMesmaChaveNaoDuplica() throws Exception {
        Conta conta = conta();
        String chave = UUID.randomUUID().toString();
        Map<String, Object> dados = dadosCategoria("Categoria idempotente", "RECEITA");

        var primeira = call("POST", "/financas/categorias", dados, conta.token, chave);
        var segunda = call("POST", "/financas/categorias", dados, conta.token, chave);
        var divergente = call("POST", "/financas/categorias",
            dadosCategoria("Outra categoria", "RECEITA"), conta.token, chave);

        assertEquals(201, primeira.status, primeira.body == null ? "" : primeira.body.toString());
        assertEquals(201, segunda.status);
        assertEquals(primeira.body.get("id").asLong(), segunda.body.get("id").asLong());
        assertEquals(primeira.response.headers().firstValue("Location"),
            segunda.response.headers().firstValue("Location"), "o replay devolve o mesmo Location");
        assertEquals(422, divergente.status);
        assertEquals("CHAVE_IDEMPOTENCIA_REUTILIZADA", divergente.body.get("code").asString());
        long espacoId = espacoDe(conta.id);
        assertEquals(1, categoriasComNome(espacoId, "Categoria idempotente"), "roda uma única vez");
        assertEquals(0, categoriasComNome(espacoId, "Outra categoria"));
        assertEquals(1, trilha(espacoId, "CRIAR"));
    }

    @Test
    @DisplayName("RN-100 — sem Idempotency-Key a criação é 400 antes de criar espaço/categorias")
    void semChaveDeIdempotenciaFalha() throws Exception {
        Conta conta = contaSemEspaco();

        var semChave = call("POST", "/financas/categorias",
            dadosCategoria("Sem chave", "DESPESA"), conta.token, null);
        var chaveCurta = call("POST", "/financas/categorias",
            dadosCategoria("Chave curta", "DESPESA"), conta.token, "curta");

        assertEquals(400, semChave.status);
        assertEquals("CHAVE_IDEMPOTENCIA_INVALIDA", semChave.body.get("code").asString());
        assertEquals(400, chaveCurta.status);
        assertEquals("CHAVE_IDEMPOTENCIA_INVALIDA", chaveCurta.body.get("code").asString());
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from espacos where dono_usuario_id = ?", Integer.class, conta.id),
            "a chave é validada antes de resolver o espaço: o 400 não pode criar espaço");
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from categorias_financeiras c join espacos e on e.id = c.espaco_id"
                + " where e.dono_usuario_id = ?", Integer.class, conta.id),
            "nem as 36 categorias padrão podem ser semeadas por uma requisição inválida");

        // O primeiro acesso válido continua criando o espaço e o conjunto padrão.
        assertEquals(200, call("GET", "/financas/espaco", null, conta.token).status);
        assertEquals(CategoriasPadrao.total(), categoriasNoEspaco(espacoDe(conta.id)));
    }

    @Test
    @DisplayName("RF-10/RN-070/RN-071 — filha de raiz da mesma natureza; terceiro nível é 422")
    void filhaRespeitaNaturezaEDoisNiveis() throws Exception {
        Conta a = conta();
        Conta b = conta();
        var raiz = criar(a, "Raiz teste", "DESPESA");
        assertEquals(201, raiz.status, raiz.body == null ? "" : raiz.body.toString());
        long raizId = raiz.body.get("id").asLong();

        var filha = criarFilha(a, "Filha teste", "DESPESA", raizId);
        assertEquals(201, filha.status, filha.body == null ? "" : filha.body.toString());
        assertEquals(raizId, filha.body.get("categoriaPaiId").asLong());
        assertEquals("DESPESA", filha.body.get("natureza").asString());

        var terceiroNivel = criarFilha(a, "Neta teste", "DESPESA", filha.body.get("id").asLong());
        assertEquals(422, terceiroNivel.status);
        assertEquals("NIVEL_CATEGORIA_INVALIDO", terceiroNivel.body.get("code").asString());
        assertTrue(temErro(terceiroNivel.body, "categoriaPaiId"), terceiroNivel.body.toString());

        var naturezaDivergente = criarFilha(a, "Filha receita", "RECEITA", raizId);
        assertEquals(422, naturezaDivergente.status);
        assertEquals("NATUREZA_INCOMPATIVEL", naturezaDivergente.body.get("code").asString());
        assertEquals(0, categoriasComNome(espacoDe(a.id), "Filha receita"));

        var paiInexistente = criarFilha(a, "Filha órfã", "DESPESA", 999999);
        assertEquals(404, paiInexistente.status);
        assertEquals("NAO_ENCONTRADO", paiInexistente.body.get("code").asString());

        // A raiz de A não é visível nem utilizável como pai por B (404 igual a inexistente).
        var paiAlheio = criarFilha(b, "Filha de B", "DESPESA", raizId);
        assertEquals(404, paiAlheio.status);
        assertEquals("NAO_ENCONTRADO", paiAlheio.body.get("code").asString());

        // Pai no limite do long não quebra a consulta: 404, nunca 500.
        var paiMaximo = criarFilha(a, "Filha long", "DESPESA", Long.MAX_VALUE);
        assertEquals(404, paiMaximo.status, paiMaximo.body == null ? "" : paiMaximo.body.toString());

        // Natureza do pai padrão (Salário é RECEITA): filha despesa é 422.
        var salario = padrao(a, "Salário", "RECEITA");
        var filhaDeReceita = criarFilha(a, "Filha despesa", "DESPESA", salario.get("id").asLong());
        assertEquals(422, filhaDeReceita.status);
        assertEquals("NATUREZA_INCOMPATIVEL", filhaDeReceita.body.get("code").asString());
    }

    @Test
    @DisplayName("RF-12/RF-021 — o espaço nasce com as 36 categorias padrão, uma única vez")
    void conjuntoPadraoNasceComOEspaco() throws Exception {
        Conta conta = conta();

        assertEquals(200, call("GET", "/financas/espaco", null, conta.token).status);
        var lista = call("GET", "/financas/categorias?incluirArquivadas=true", null, conta.token);

        assertEquals(200, lista.status);
        assertEquals(CategoriasPadrao.total(), lista.body.size(), "catálogo completo no primeiro acesso");
        long espacoId = espacoDe(conta.id);
        assertEquals(CategoriasPadrao.total(), categoriasNoEspaco(espacoId));
        assertEquals(13, jdbc.queryForObject(
            "select count(*) from categorias_financeiras where espaco_id = ? and categoria_pai_id is null",
            Integer.class, espacoId), "8 raízes de despesa + 5 de receita");
        assertEquals(23, jdbc.queryForObject(
            "select count(*) from categorias_financeiras where espaco_id = ? and categoria_pai_id is not null",
            Integer.class, espacoId), "22 filhas de despesa + 1 de receita");
        assertEquals(0, trilha(espacoId, "CRIAR"), "semeadura não é edição do usuário");

        // Segunda chamada não duplica nem reescreve.
        assertEquals(200, call("GET", "/financas/espaco", null, conta.token).status);
        assertEquals(CategoriasPadrao.total(), categoriasNoEspaco(espacoId));

        // Excluir uma padrão é permitido e não a recria no próximo acesso.
        var salario = padrao(conta, "Salário", "RECEITA");
        assertEquals(204, call("DELETE", "/financas/categorias/" + salario.get("id").asLong(), null,
            conta.token).status);
        assertEquals(200, call("GET", "/financas/espaco", null, conta.token).status);
        var depois = call("GET", "/financas/categorias?incluirArquivadas=true", null, conta.token);
        assertEquals(CategoriasPadrao.total() - 1, depois.body.size());
        assertEquals(0, categoriasComNome(espacoId, "Salário"));

        // As padrão são editáveis como qualquer outra.
        var mercado = padrao(conta, "Mercado", "DESPESA");
        assertEquals("Alimentação", jdbc.queryForObject(
            "select pai.nome from categorias_financeiras c join categorias_financeiras pai"
                + " on pai.id = c.categoria_pai_id where c.id = ?", String.class,
            mercado.get("id").asLong()), "Mercado é filha de Alimentação");
        long mercadoId = mercado.get("id").asLong();
        var editada = call("PUT", "/financas/categorias/" + mercadoId, Map.of(
            "nome", "Supermercado teste", "versao", 0), conta.token);
        assertEquals(200, editada.status, editada.body == null ? "" : editada.body.toString());
        assertEquals("Supermercado teste", editada.body.get("nome").asString());
        assertEquals(1, editada.body.get("versao").asInt());
    }

    @Test
    @DisplayName("RF-04 — GET /categorias/{id} devolve a categoria e 404 para id inexistente")
    void buscaPorIdDevolve200() throws Exception {
        Conta conta = conta();
        long id = criar(conta, "Categoria da busca", "DESPESA").body.get("id").asLong();

        var encontrada = call("GET", "/financas/categorias/" + id, null, conta.token);
        var inexistente = call("GET", "/financas/categorias/999999", null, conta.token);

        assertEquals(200, encontrada.status);
        assertEquals(id, encontrada.body.get("id").asLong());
        assertEquals("Categoria da busca", encontrada.body.get("nome").asString());
        assertEquals("DESPESA", encontrada.body.get("natureza").asString());
        assertEquals(0, encontrada.body.get("versao").asInt());
        assertEquals(404, inexistente.status);
        assertEquals("NAO_ENCONTRADO", inexistente.body.get("code").asString());
    }

    @Test
    @DisplayName("RN-103/RC-04 — PUT com versão atual grava e incrementa; versão vencida é 409")
    void atualizacaoComControleOtimista() throws Exception {
        Conta conta = conta();
        long id = criar(conta, "Categoria editável", "DESPESA").body.get("id").asLong();
        Map<String, Object> atualizacao = new HashMap<>();
        atualizacao.put("nome", "Categoria editada");
        atualizacao.put("natureza", "DESPESA");
        atualizacao.put("categoriaPaiId", null);
        atualizacao.put("cor", "#2F6FED");
        atualizacao.put("icone", "tag");
        atualizacao.put("versao", 0);

        var atualizada = call("PUT", "/financas/categorias/" + id, atualizacao, conta.token);
        var vencida = call("PUT", "/financas/categorias/" + id, atualizacao, conta.token);

        assertEquals(200, atualizada.status, atualizada.body == null ? "" : atualizada.body.toString());
        assertEquals(1, atualizada.body.get("versao").asInt());
        assertEquals("Categoria editada", atualizada.body.get("nome").asString());
        assertEquals("#2F6FED", atualizada.body.get("cor").asString());
        assertEquals(409, vencida.status);
        assertEquals("CONFLITO_CONCORRENCIA", vencida.body.get("code").asString());
        long espacoId = espacoDe(conta.id);
        assertEquals("Categoria editada", jdbc.queryForObject(
            "select nome from categorias_financeiras where id = ?", String.class, id),
            "a gravação vencida não sobrescreveu");
        assertEquals(1, trilha(espacoId, "CRIAR"));
        assertEquals(1, trilha(espacoId, "ALTERAR"));
        String antes = jdbc.queryForObject(
            "select antes from auditoria_financeira where espaco_id = ? and operacao = 'ALTERAR'",
            String.class, espacoId);
        String depois = jdbc.queryForObject(
            "select depois from auditoria_financeira where espaco_id = ? and operacao = 'ALTERAR'",
            String.class, espacoId);
        assertTrue(antes.contains("\"nome\":\"Categoria editável\""), antes);
        assertTrue(depois.contains("\"nome\":\"Categoria editada\""), depois);
    }

    @Test
    @DisplayName("RC-04 — natureza e categoriaPaiId não mudam no PUT; versao ausente é 400")
    void camposImutaveisNoPut() throws Exception {
        Conta conta = conta();
        var raiz = criar(conta, "Raiz imutável", "DESPESA");
        long raizId = raiz.body.get("id").asLong();
        long filhaId = criarFilha(conta, "Filha imutável", "DESPESA", raizId).body.get("id").asLong();

        var natureza = call("PUT", "/financas/categorias/" + filhaId, Map.of(
            "nome", "Filha imutável", "natureza", "RECEITA", "versao", 0), conta.token);
        assertEquals(422, natureza.status);
        assertEquals("NATUREZA_INCOMPATIVEL", natureza.body.get("code").asString());
        assertTrue(temErro(natureza.body, "natureza"), natureza.body.toString());

        var pai = call("PUT", "/financas/categorias/" + filhaId, Map.of(
            "nome", "Filha imutável", "categoriaPaiId", 999999, "versao", 0), conta.token);
        assertEquals(400, pai.status);
        assertEquals("VALOR_INVALIDO", pai.body.get("code").asString());
        assertTrue(temErro(pai.body, "categoriaPaiId"), pai.body.toString());

        // `null` explícito numa filha é divergência (tornaria a filha raiz): 400 e nada muda.
        Map<String, Object> paiNulo = new HashMap<>();
        paiNulo.put("nome", "Filha imutável");
        paiNulo.put("categoriaPaiId", null);
        paiNulo.put("versao", 0);
        var nullNaFilha = call("PUT", "/financas/categorias/" + filhaId, paiNulo, conta.token);
        assertEquals(400, nullNaFilha.status);
        assertEquals("VALOR_INVALIDO", nullNaFilha.body.get("code").asString());
        assertTrue(temErro(nullNaFilha.body, "categoriaPaiId"), nullNaFilha.body.toString());
        assertEquals(raizId, jdbc.queryForObject(
            "select categoria_pai_id from categorias_financeiras where id = ?", Long.class, filhaId),
            "a filha não pode virar raiz");

        // Enviar o mesmo pai continua aceito (cliente que reenvia o formulário inteiro não quebra).
        var mesmoPai = call("PUT", "/financas/categorias/" + filhaId, Map.of(
            "nome", "Filha imutável", "categoriaPaiId", raizId, "versao", 0), conta.token);
        assertEquals(200, mesmoPai.status, mesmoPai.body == null ? "" : mesmoPai.body.toString());
        assertEquals(raizId, mesmoPai.body.get("categoriaPaiId").asLong());

        var semVersao = call("PUT", "/financas/categorias/" + filhaId, Map.of(
            "nome", "Sem versão"), conta.token);
        assertEquals(400, semVersao.status);
        assertEquals("DADOS_INVALIDOS", semVersao.body.get("code").asString());
        assertTrue(temErro(semVersao.body, "versao"), semVersao.body.toString());
        assertEquals("Filha imutável", jdbc.queryForObject(
            "select nome from categorias_financeiras where id = ?", String.class, filhaId));
    }

    @Test
    @DisplayName("RF-08/CA6 — arquivar raiz com filha ativa é 409; arquivadas somem e não são editáveis")
    void arquivamentoRespeitaSubcategorias() throws Exception {
        Conta conta = conta();
        long raizId = criar(conta, "Raiz arquivável", "DESPESA").body.get("id").asLong();
        long filhaId = criarFilha(conta, "Filha arquivável", "DESPESA", raizId).body.get("id").asLong();

        var raizComFilhaAtiva = call("POST", "/financas/categorias/" + raizId + "/arquivar", null, conta.token);
        assertEquals(409, raizComFilhaAtiva.status);
        assertEquals("CATEGORIA_COM_SUBCATEGORIAS", raizComFilhaAtiva.body.get("code").asString());

        assertEquals(200, call("POST", "/financas/categorias/" + filhaId + "/arquivar", null, conta.token).status);
        assertEquals(200, call("POST", "/financas/categorias/" + raizId + "/arquivar", null, conta.token).status);

        var listaPadrao = call("GET", "/financas/categorias", null, conta.token);
        assertEquals(-1, indice(itens(listaPadrao.body), raizId), "arquivada some da lista padrão");
        assertEquals(-1, indice(itens(listaPadrao.body), filhaId));
        var comArquivadas = call("GET", "/financas/categorias?incluirArquivadas=true", null, conta.token);
        assertTrue(indice(itens(comArquivadas.body), raizId) >= 0);
        assertTrue(indice(itens(comArquivadas.body), filhaId) >= 0);

        var edicaoBloqueada = call("PUT", "/financas/categorias/" + filhaId, Map.of(
            "nome", "Tentativa", "versao", 1), conta.token);
        assertEquals(409, edicaoBloqueada.status);
        assertEquals("CATEGORIA_ARQUIVADA", edicaoBloqueada.body.get("code").asString());

        long espacoId = espacoDe(conta.id);
        int alteracoesAntes = trilha(espacoId, "ALTERAR");
        assertEquals(200, call("POST", "/financas/categorias/" + raizId + "/arquivar", null, conta.token).status);
        assertEquals(alteracoesAntes, trilha(espacoId, "ALTERAR"), "arquivar de novo é idempotente");

        var filhaComPaiArquivado = call("POST", "/financas/categorias/" + filhaId + "/desarquivar", null,
            conta.token);
        assertEquals(409, filhaComPaiArquivado.status);
        assertEquals("CATEGORIA_ARQUIVADA", filhaComPaiArquivado.body.get("code").asString());

        assertEquals(200, call("POST", "/financas/categorias/" + raizId + "/desarquivar", null, conta.token).status);
        assertEquals(200, call("POST", "/financas/categorias/" + filhaId + "/desarquivar", null, conta.token).status);
        var edicaoLiberada = call("PUT", "/financas/categorias/" + filhaId, Map.of(
            "nome", "Filha renomeada", "versao", 2), conta.token);
        assertEquals(200, edicaoLiberada.status, edicaoLiberada.body == null ? "" : edicaoLiberada.body.toString());
        var listaFinal = call("GET", "/financas/categorias?incluirArquivadas=true", null, conta.token);
        assertTrue(indice(itens(listaFinal.body), filhaId) >= 0);
        assertEquals("Filha renomeada", jdbc.queryForObject(
            "select nome from categorias_financeiras where id = ?", String.class, filhaId));

        // Nova filha sob raiz arquivada é 409 (não cria categoria órfã). Para arquivar a raiz, a filha (que
        // ficou com versao 3 após o PUT) precisa sair antes.
        assertEquals(200, call("POST", "/financas/categorias/" + filhaId + "/arquivar", null, conta.token).status);
        assertEquals(200, call("POST", "/financas/categorias/" + raizId + "/arquivar", null, conta.token).status);
        var novaFilha = criarFilha(conta, "Filha sob arquivada", "DESPESA", raizId);
        assertEquals(409, novaFilha.status);
        assertEquals("CATEGORIA_ARQUIVADA", novaFilha.body.get("code").asString());
    }

    @Test
    @DisplayName("RF-07/CA7 — excluir é 204 com trilha; raiz com filha (ativa ou arquivada) é 409")
    void exclusaoRespeitaSubcategorias() throws Exception {
        Conta conta = conta();
        long raizId = criar(conta, "Raiz excluível", "DESPESA").body.get("id").asLong();
        long filhaId = criarFilha(conta, "Filha excluível", "DESPESA", raizId).body.get("id").asLong();
        long espacoId = espacoDe(conta.id);

        var raizComFilha = call("DELETE", "/financas/categorias/" + raizId, null, conta.token);
        assertEquals(409, raizComFilha.status);
        assertEquals("CATEGORIA_COM_SUBCATEGORIAS", raizComFilha.body.get("code").asString());

        assertEquals(200, call("POST", "/financas/categorias/" + filhaId + "/arquivar", null, conta.token).status);
        var raizComFilhaArquivada = call("DELETE", "/financas/categorias/" + raizId, null, conta.token);
        assertEquals(409, raizComFilhaArquivada.status, "filha arquivada continua sendo histórico");

        var exclusaoFilha = call("DELETE", "/financas/categorias/" + filhaId, null, conta.token);
        var exclusaoRaiz = call("DELETE", "/financas/categorias/" + raizId, null, conta.token);
        var segunda = call("DELETE", "/financas/categorias/" + raizId, null, conta.token);

        assertEquals(204, exclusaoFilha.status);
        assertNull(exclusaoFilha.body);
        assertEquals(204, exclusaoRaiz.status);
        assertEquals(404, segunda.status);
        assertEquals("NAO_ENCONTRADO", segunda.body.get("code").asString());
        assertEquals(0, categoriasComNome(espacoId, "Raiz excluível"));
        assertEquals(0, categoriasComNome(espacoId, "Filha excluível"));
        assertEquals(2, trilha(espacoId, "EXCLUIR"));
        String antes = jdbc.queryForObject(
            "select antes from auditoria_financeira where espaco_id = ? and entidade = 'CATEGORIA_FINANCEIRA'"
                + " and operacao = 'EXCLUIR' and entidade_id = ?", String.class, espacoId, raizId);
        assertTrue(antes.contains("\"nome\":\"Raiz excluível\""), antes);
    }

    @Test
    @DisplayName("CA8/CA-isolamento — categoria de outro usuário é 404 em todas as rotas e não muda nada")
    void isolamentoEntreUsuarios() throws Exception {
        Conta a = conta();
        Conta b = conta();
        long id = criar(a, "Categoria de A", "DESPESA").body.get("id").asLong();
        long espacoA = espacoDe(a.id);
        long espacoB = espacoDe(b.id);

        assertEquals(404, call("GET", "/financas/categorias/" + id, null, b.token).status);
        assertEquals(404, call("PUT", "/financas/categorias/" + id, Map.of(
            "nome", "Invasão", "versao", 0), b.token).status);
        assertEquals(404, call("POST", "/financas/categorias/" + id + "/arquivar", null, b.token).status);
        assertEquals(404, call("POST", "/financas/categorias/" + id + "/desarquivar", null, b.token).status);
        assertEquals(404, call("DELETE", "/financas/categorias/" + id, null, b.token).status);
        assertEquals(0, categoriasComNome(espacoB, "Categoria de A"));
        var listaB = call("GET", "/financas/categorias?incluirArquivadas=true", null, b.token);
        assertEquals(CategoriasPadrao.total(), listaB.body.size(), "B só vê as próprias padrão");
        assertEquals("Categoria de A", jdbc.queryForObject(
            "select nome from categorias_financeiras where id = ?", String.class, id));
        assertEquals(1, trilha(espacoA, "CRIAR"), "nenhuma tentativa de B gerou efeito no espaço de A");
        assertEquals(0, trilha(espacoA, "ALTERAR"));
        assertEquals(0, trilha(espacoA, "EXCLUIR"));
    }

    @Test
    @DisplayName("RC-03/CA9 — validações de entrada são 400 DADOS_INVALIDOS e não gravam")
    void validacoesDeEntrada() throws Exception {
        Conta conta = conta();
        long espacoId = espacoDe(conta.id);

        for (Map<String, Object> invalido : List.of(
            dadosCategoria("", "DESPESA"),
            dadosCategoria("x".repeat(61), "DESPESA"),
            dadosCategoria("Categoria <x>", "DESPESA"),
            dadosCategoria("Categoria\tx", "DESPESA"),
            dadosCategoria("Categoria\u202Ex", "DESPESA"),
            dadosCategoria("\u00A0\u00A0", "DESPESA"),
            dadosCategoria("Categoria válida", "OUTRA"),
            comCor("Categoria com cor", "azul"),
            comIcone("Categoria com ícone", "Bank"),
            comPai("Categoria com pai zero", 0L),
            comPai("Categoria com pai negativo", -1L))) {
            var resultado = call("POST", "/financas/categorias", invalido, conta.token,
                UUID.randomUUID().toString());
            assertEquals(400, resultado.status, "payload inválido: " + invalido);
            assertEquals("DADOS_INVALIDOS", resultado.body.get("code").asString(), "payload: " + invalido);
        }
        assertEquals(CategoriasPadrao.total(), categoriasNoEspaco(espacoId), "nenhuma inválida foi gravada");

        var primeira = criar(conta, "Categoria duplicada", "DESPESA");
        assertEquals(201, primeira.status);
        var repetida = criar(conta, "Categoria duplicada", "DESPESA");
        assertEquals(409, repetida.status);
        assertEquals("CATEGORIA_DUPLICADA", repetida.body.get("code").asString());
        assertTrue(temErro(repetida.body, "nome"), repetida.body.toString());
        assertEquals(1, categoriasComNome(espacoId, "Categoria duplicada"));

        // Mesmo nome em natureza diferente é permitido; a unicidade é por natureza.
        assertEquals(201, criar(conta, "Categoria duplicada", "RECEITA").status);

        // Filha duplicada no mesmo pai é 409.
        long raizId = criar(conta, "Raiz única", "DESPESA").body.get("id").asLong();
        assertEquals(201, criarFilha(conta, "Filha única", "DESPESA", raizId).status);
        var filhaRepetida = criarFilha(conta, "Filha única", "DESPESA", raizId);
        assertEquals(409, filhaRepetida.status);
        assertEquals("CATEGORIA_DUPLICADA", filhaRepetida.body.get("code").asString());
    }

    @Test
    @DisplayName("D24 — nome em NFD é normalizado em NFC e o duplicado em NFC é 409")
    void nomeNormalizadoEmNfc() throws Exception {
        Conta conta = conta();
        var decomposto = criar(conta, "Categoria poupanc\u0327a", "DESPESA");

        assertEquals(201, decomposto.status, decomposto.body == null ? "" : decomposto.body.toString());
        assertEquals("Categoria poupança", decomposto.body.get("nome").asString());
        assertEquals("Categoria poupança", jdbc.queryForObject(
            "select nome from categorias_financeiras where id = ?", String.class,
            decomposto.body.get("id").asLong()));

        var mesmaEmNfc = criar(conta, "Categoria poupança", "DESPESA");
        assertEquals(409, mesmaEmNfc.status);
        assertEquals("CATEGORIA_DUPLICADA", mesmaEmNfc.body.get("code").asString());

        var acentuada = criar(conta, "  Categoria çã  ", "DESPESA");
        assertEquals(201, acentuada.status);
        assertEquals("Categoria çã", acentuada.body.get("nome").asString(), "trim e acentos preservados");
    }

    @Test
    @DisplayName("RC-02 — lista agrupa raiz e filhas por natureza/nome e coloca receitas depois de despesas")
    void listaOrdenadaPorNaturezaRaizENome() throws Exception {
        Conta conta = conta();
        long raizZ = criar(conta, "Zzz raiz", "DESPESA").body.get("id").asLong();
        long filhaA = criarFilha(conta, "Aaa filha", "DESPESA", raizZ).body.get("id").asLong();
        long agua = criar(conta, "Água teste", "DESPESA").body.get("id").asLong();
        long receita = criar(conta, "Receita zzz", "RECEITA").body.get("id").asLong();

        var lista = call("GET", "/financas/categorias", null, conta.token);
        List<JsonNode> itens = itens(lista.body);
        int raizZIndice = indice(itens, raizZ);
        int filhaAIndice = indice(itens, filhaA);
        int aguaIndice = indice(itens, agua);
        int receitaIndice = indice(itens, receita);

        assertTrue(aguaIndice >= 0 && aguaIndice < raizZIndice, "collator pt-BR coloca Água antes de Zzz");
        assertEquals(raizZIndice + 1, filhaAIndice, "a filha vem logo depois da raiz, por nome");
        for (int i = 0; i < itens.size(); i++) {
            if ("RECEITA".equals(itens.get(i).get("natureza").asString())) {
                assertTrue(i > raizZIndice, "receitas vêm depois das despesas");
                break;
            }
        }
        assertTrue(receitaIndice > raizZIndice);
    }

    @Test
    @DisplayName("RF-15/CA11 — exclusão de conta remove as categorias do espaço (H2, sem depender da FK)")
    void exclusaoDeContaRemoveCategorias() throws Exception {
        Conta conta = conta();
        assertEquals(200, call("GET", "/financas/espaco", null, conta.token).status);
        long espacoId = espacoDe(conta.id);
        assertTrue(categoriasNoEspaco(espacoId) >= CategoriasPadrao.total());

        var exclusao = call("DELETE", "/usuarios/conta", Map.of("senha", "Senha-atual-2026"), conta.token);

        assertEquals(204, exclusao.status);
        assertEquals(0, categoriasNoEspaco(espacoId), "categorias saem junto do espaço (LGPD)");
        assertEquals(0, jdbc.queryForObject("select count(*) from espacos where id = ?", Integer.class,
            espacoId));
    }

    @Test
    @DisplayName("RF-12 — com a flag ligada, método e mídia errados continuam 405/415 normais")
    void flagLigadaMantemContratoDeMetodoEMidia() throws Exception {
        Conta conta = conta();

        var metodo = call("POST", "/financas/espaco", Map.of(), conta.token);
        var midia = chamar("POST", "/financas/categorias", "{}", "text/plain", conta.token,
            UUID.randomUUID().toString());

        assertEquals(405, metodo.status);
        assertEquals("METODO_NAO_PERMITIDO", metodo.body.get("code").asString());
        assertEquals("GET", metodo.response.headers().firstValue("Allow").orElse(""), "Allow preservado");
        assertEquals(415, midia.status);
        assertEquals("MIDIA_NAO_SUPORTADA", midia.body.get("code").asString());
        assertEquals("application/json", midia.response.headers().firstValue("Accept").orElse("").trim(),
            "Accept preservado");
    }

    @Test
    @DisplayName("ADR-0008/H2 — o snapshot da trilha é JSON válido e parseável pelo JsonFinanceiro")
    void snapshotDaTrilhaEhJsonValido() throws Exception {
        Conta conta = conta();
        long id = criar(conta, "Categoria com trilha", "RECEITA").body.get("id").asLong();
        long espacoId = espacoDe(conta.id);

        String depoisCriar = jdbc.queryForObject(
            "select depois from auditoria_financeira where espaco_id = ? and operacao = 'CRIAR'",
            String.class, espacoId);
        JsonNode criado = JsonFinanceiro.ler(depoisCriar);
        assertEquals("Categoria com trilha", criado.get("nome").asString());
        assertEquals("RECEITA", criado.get("natureza").asString());
        assertTrue(criado.get("categoriaPaiId").isNull());
        assertTrue(criado.get("arquivada").isBoolean());

        assertEquals(200, call("PUT", "/financas/categorias/" + id, Map.of(
            "nome", "Categoria alterada", "versao", 0), conta.token).status);
        JsonNode antesAlterar = JsonFinanceiro.ler(jdbc.queryForObject(
            "select antes from auditoria_financeira where espaco_id = ? and operacao = 'ALTERAR'",
            String.class, espacoId));
        JsonNode depoisAlterar = JsonFinanceiro.ler(jdbc.queryForObject(
            "select depois from auditoria_financeira where espaco_id = ? and operacao = 'ALTERAR'",
            String.class, espacoId));
        assertEquals("Categoria com trilha", antesAlterar.get("nome").asString());
        assertEquals("Categoria alterada", depoisAlterar.get("nome").asString());
        assertEquals(1, depoisAlterar.get("versao").asInt());
    }

    private static Map<String, Object> comCor(String nome, String cor) {
        Map<String, Object> dados = new HashMap<>();
        dados.put("nome", nome);
        dados.put("natureza", "DESPESA");
        dados.put("cor", cor);
        return dados;
    }

    private static Map<String, Object> comIcone(String nome, String icone) {
        Map<String, Object> dados = new HashMap<>();
        dados.put("nome", nome);
        dados.put("natureza", "DESPESA");
        dados.put("icone", icone);
        return dados;
    }

    private static Map<String, Object> comPai(String nome, Long paiId) {
        Map<String, Object> dados = new HashMap<>();
        dados.put("nome", nome);
        dados.put("natureza", "DESPESA");
        dados.put("categoriaPaiId", paiId);
        return dados;
    }
}
