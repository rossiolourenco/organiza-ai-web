package br.com.organizaai.backend;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Homologação do backend contra PostgreSQL real (mesma major 17 usada em produção), incluindo o isolamento por
 * Row-Level Security herdado de {@link PostgresRlsIsolationTests}.
 *
 * <p>O container é inicializado com `database/schema.sql`, as migrations V002–V013 (no initdb, de `02-v002.sql`
 * a `13-v013.sql`) e o script de papéis de teste (para as V007–V011, que têm `GRANT`, concederem os privilégios
 * ao usuário da aplicação; a V012 e a V013 não criam tabela nem concedem privilégio), exatamente como o runbook
 * de produção. O
 * Hibernate sobe com `ddl-auto=validate`, portanto qualquer divergência entre entidade e schema real quebra o
 * teste. H2 continua sendo usado nos testes rápidos; este teste é a validação de paridade exigida para o
 * release.</p>
 *
 * <p>A conexão do Spring é o superusuário do container (a RLS não filtra), então os fluxos de API seguem
 * exercitados; o isolamento de verdade é provado pelos testes herdados, que conectam como `organiza_ai_app`.</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("postgres-it")
@Testcontainers(disabledWithoutDocker = true)
class PostgresIntegrationTests extends PostgresRlsIsolationTests {

    /** Instante fixo da suíte: 09:00 de 29/11/2026 em São Paulo, independente da data da máquina (RN-080). */
    private static final String HOJE_FIXO = "2026-11-29T12:00:00Z";

    private static final Path DATABASE = scriptDir();

    /**
     * Relógio do teste PG (fluxo/saldos do contexto principal). A aplicação secundária do E2E sob RLS (F1-T10) usa
     * datas em 2020 e uma pendência em 2999: os valores de saldo/resumo ficam independentes da data da máquina e não
     * precisam de outro bean de relógio (mesmo padrão da aplicação secundária da F0-T06).
     */
    @TestConfiguration(proxyBeanMethods = false)
    static class RelogioDeTeste {

        @Bean
        @Primary
        RelogioAjustavel relogioDeSaldos() {
            return new RelogioAjustavel(Instant.parse(HOJE_FIXO), ZoneOffset.UTC);
        }
    }

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
        DockerImageName.parse("postgres:17.7-alpine"))
        .withDatabaseName("organizaai")
        .withUsername("organizaai")
        .withPassword("organizaai")
        // A ordem dos nomes define a ordem de execução no initdb: papéis antes das migrations.
        .withCopyFileToContainer(papeis(), "/docker-entrypoint-initdb.d/00-papeis.sql")
        .withCopyFileToContainer(script("schema.sql"), "/docker-entrypoint-initdb.d/01-schema.sql")
        .withCopyFileToContainer(script("migrations/V002__mobile_produtividade.sql"),
            "/docker-entrypoint-initdb.d/02-v002.sql")
        .withCopyFileToContainer(script("migrations/V003__premium_produtividade.sql"),
            "/docker-entrypoint-initdb.d/03-v003.sql")
        .withCopyFileToContainer(script("migrations/V004__admin_rbac_seguranca_firewall.sql"),
            "/docker-entrypoint-initdb.d/04-v004.sql")
        .withCopyFileToContainer(script("migrations/V005__planejamento_foco.sql"),
            "/docker-entrypoint-initdb.d/05-v005.sql")
        .withCopyFileToContainer(script("migrations/V006__financas_base.sql"),
            "/docker-entrypoint-initdb.d/06-v006.sql")
        .withCopyFileToContainer(script("migrations/V007__financas_rls.sql"),
            "/docker-entrypoint-initdb.d/07-v007.sql")
        .withCopyFileToContainer(script("migrations/V008__financas_idempotencia_auditoria.sql"),
            "/docker-entrypoint-initdb.d/08-v008.sql")
        .withCopyFileToContainer(script("migrations/V009__financas_contas.sql"),
            "/docker-entrypoint-initdb.d/09-v009.sql")
        .withCopyFileToContainer(script("migrations/V010__financas_categorias.sql"),
            "/docker-entrypoint-initdb.d/10-v010.sql")
        .withCopyFileToContainer(script("migrations/V011__financas_lancamentos.sql"),
            "/docker-entrypoint-initdb.d/11-v011.sql")
        .withCopyFileToContainer(script("migrations/V012__financas_transferencias.sql"),
            "/docker-entrypoint-initdb.d/12-v012.sql")
        .withCopyFileToContainer(script("migrations/V013__financas_ajustes.sql"),
            "/docker-entrypoint-initdb.d/13-v013.sql")
        // Privilégios do usuário da aplicação (espelha o runbook §2.1); depois das migrations.
        .withCopyFileToContainer(privilegios(), "/docker-entrypoint-initdb.d/14-privilegios.sql");

    @Value("${local.server.port}")
    int port;

    @Override
    String urlJdbc() {
        return POSTGRES.getJdbcUrl();
    }

    final HttpClient client = HttpClient.newHttpClient();
    final JsonMapper json = JsonMapper.builder().build();

    @org.springframework.beans.factory.annotation.Autowired
    JdbcTemplate jdbc;

    @org.springframework.beans.factory.annotation.Autowired
    br.com.organizaai.backend.financas.service.EspacoPessoalService espacoPessoal;

    record Resultado(int status, JsonNode body, HttpResponse<String> response) {
        boolean temCampo(String campo) {
            return body != null && body.has(campo);
        }
    }

    record Conta(long id, String email, String token) {}

    Resultado call(String method, String path, Object body, String token) throws Exception {
        return callEm(port, method, path, body, token);
    }

    /** POST autenticado com `Idempotency-Key`, necessário nas criações financeiras. */
    Resultado criarComChave(String path, Object body, String token, String chave) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api" + path))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer " + token)
            .header("Idempotency-Key", chave)
            .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build();
        var response = client.send(request, HttpResponse.BodyHandlers.ofString());
        return new Resultado(response.statusCode(),
            response.body() == null || response.body().isBlank() ? null : json.readTree(response.body()),
            response);
    }

    /** Mensagem da causa mais profunda, para provar qual constraint o PostgreSQL violou. */
    static String causaProfunda(Throwable falha) {
        Throwable causa = falha;
        while (causa.getCause() != null && causa.getCause() != causa) {
            causa = causa.getCause();
        }
        return causa.getMessage() == null ? "" : causa.getMessage();
    }

    /** Item de {@code contas[]} da resposta de saldos pelo id da conta. */
    static JsonNode contaSaldo(JsonNode corpo, long contaId) {
        for (JsonNode conta : corpo.get("contas")) {
            if (conta.get("contaId").asLong() == contaId) {
                return conta;
            }
        }
        throw new AssertionError("conta " + contaId + " ausente da resposta de saldos: " + corpo);
    }

    /** SQLState da causa mais profunda (ex.: {@code 42501} negado, {@code 23503} FK). */
    static String codigoSql(Throwable falha) {
        for (Throwable causa = falha; causa != null; causa = causa.getCause()) {
            if (causa instanceof java.sql.SQLException sql && sql.getSQLState() != null) {
                return sql.getSQLState();
            }
        }
        return "";
    }

    /** Mesma chamada HTTP, contra uma porta explícita (aplicação secundária do teste de RLS). */
    Resultado callEm(int porta, String method, String path, Object body, String token) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + porta + "/api" + path))
            .header("Content-Type", "application/json");
        if (token != null) builder.header("Authorization", "Bearer " + token);
        var response = client.send(builder.method(method, body == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build(),
            HttpResponse.BodyHandlers.ofString());
        return new Resultado(response.statusCode(),
            response.body() == null || response.body().isBlank() ? null : json.readTree(response.body()),
            response);
    }

    Conta conta(String senha) throws Exception {
        String email = UUID.randomUUID() + "@postgres.invalid";
        var criada = call("POST", "/usuarios",
            Map.of("nome", "DEMO PostgreSQL", "email", email, "senha", senha), null);
        assertEquals(200, criada.status, "cadastro deve funcionar no PostgreSQL real");
        var login = call("POST", "/usuarios/login", Map.of("email", email, "senha", senha), null);
        assertEquals(200, login.status);
        return new Conta(login.body.get("id").asLong(), email, login.body.get("token").asString());
    }

    @Test
    void cadastroLoginPerfilETrocaDeSenhaNoPostgreSQL() throws Exception {
        String email = UUID.randomUUID() + "@postgres.invalid";
        var criada = call("POST", "/usuarios",
            Map.of("nome", "DEMO PostgreSQL", "email", email, "senha", "Senha-real-2026"), null);
        assertEquals(200, criada.status);
        // DTO na borda: nada de hash nem metadados internos de segurança.
        assertFalse(criada.temCampo("senha"), "cadastro não pode devolver hash de senha");
        assertFalse(criada.temCampo("bloqueadoAte"), "cadastro não pode expor bloqueio");
        assertFalse(criada.temCampo("motivoBloqueio"), "cadastro não pode expor motivo de bloqueio");
        assertFalse(criada.temCampo("ultimoLoginEm"), "cadastro não pode expor último login");
        assertEquals("USER", criada.body.get("papel").asString());

        assertEquals(401, call("GET", "/usuarios", null, null).status, "listagem exige sessão");

        var login = call("POST", "/usuarios/login", Map.of("email", email, "senha", "Senha-real-2026"), null);
        assertEquals(200, login.status);
        String token = login.body.get("token").asString();

        var listagem = call("GET", "/usuarios", null, token);
        assertEquals(200, listagem.status);
        assertEquals(1, listagem.body.size(), "só o próprio usuário é listado");
        assertFalse(listagem.temCampo("senha"));
        assertEquals(email, listagem.body.get(0).get("email").asString());

        var perfil = call("GET", "/usuarios/perfil", null, token);
        assertEquals(200, perfil.status);
        assertFalse(perfil.temCampo("senha"));

        var atualizado = call("PUT", "/usuarios/perfil", Map.of("nome", "Nome PostgreSQL"), token);
        assertEquals(200, atualizado.status);
        assertEquals("Nome PostgreSQL", atualizado.body.get("nome").asString());

        assertEquals(204, call("PUT", "/usuarios/senha",
            Map.of("senhaAtual", "Senha-real-2026", "novaSenha", "Outra-senha-2026"), token).status);
        assertEquals(401, call("GET", "/usuarios/perfil", null, token).status,
            "troca de senha revoga todas as sessões");
        assertEquals(401, call("POST", "/usuarios/login",
            Map.of("email", email, "senha", "Senha-real-2026"), null).status);
        assertEquals(200, call("POST", "/usuarios/login",
            Map.of("email", email, "senha", "Outra-senha-2026"), null).status);
    }

    @Test
    void tarefasCategoriasEIsolamentoEntreUsuarios() throws Exception {
        var a = conta("Senha-teste-2026");
        var b = conta("Senha-teste-2026");

        assertEquals(401, call("GET", "/tarefas?usuarioId=" + a.id, null, null).status);
        assertEquals(403, call("GET", "/tarefas?usuarioId=" + a.id, null, b.token).status,
            "não é permitido consultar dados de outro usuário");
        assertEquals(403, call("GET", "/categorias?usuarioId=" + a.id, null, b.token).status);

        var categoria = call("POST", "/categorias?usuarioId=" + a.id,
            Map.of("nome", "Trabalho", "cor", "#4F46E5"), a.token);
        assertEquals(200, categoria.status);
        long categoriaId = categoria.body.get("id").asLong();

        var invalida = call("POST", "/tarefas?usuarioId=" + a.id,
            Map.of("titulo", "Inválida", "prioridade", "URGENTE", "status", "PENDENTE"), a.token);
        assertEquals(400, invalida.status, "prioridade fora do domínio deve falhar");

        var tarefa = call("POST", "/tarefas?usuarioId=" + a.id,
            Map.of("titulo", "Entregar RC", "descricao", "Validar PostgreSQL",
                "prioridade", "ALTA", "status", "PENDENTE",
                "categoria", Map.of("id", categoriaId)), a.token);
        assertEquals(200, tarefa.status);
        long tarefaId = tarefa.body.get("id").asLong();

        assertEquals(200, call("GET", "/tarefas?usuarioId=" + a.id, null, a.token).status);
        assertEquals(1, call("GET", "/tarefas?usuarioId=" + a.id, null, a.token).body.size());
        assertEquals("ALTA",
            call("GET", "/tarefas/prioridade/ALTA?usuarioId=" + a.id, null, a.token).body.get(0)
                .get("prioridade").asString());

        // Outro usuário não acessa nem apaga recurso alheio.
        assertEquals(404, call("GET", "/tarefas/" + tarefaId + "?usuarioId=" + b.id, null, b.token).status);
        assertEquals(404, call("DELETE", "/tarefas/" + tarefaId + "?usuarioId=" + b.id, null, b.token).status);

        assertEquals(200, call("PATCH", "/tarefas/" + tarefaId + "/concluir?usuarioId=" + a.id,
            null, a.token).status);
        assertEquals(204, call("DELETE", "/tarefas/" + tarefaId + "?usuarioId=" + a.id, null, a.token).status);
        assertEquals(1, call("GET", "/tarefas/lixeira?usuarioId=" + a.id, null, a.token).body.size());
        assertEquals(0, call("GET", "/tarefas?usuarioId=" + a.id, null, a.token).body.size());
        assertEquals(200, call("POST", "/tarefas/" + tarefaId + "/restaurar?usuarioId=" + a.id,
            null, a.token).status);
        assertEquals(1, call("GET", "/tarefas?usuarioId=" + a.id, null, a.token).body.size());
        assertEquals(204, call("DELETE", "/tarefas/" + tarefaId + "?usuarioId=" + a.id, null, a.token).status);
        assertEquals(204, call("DELETE", "/tarefas/" + tarefaId + "/definitivo?usuarioId=" + a.id,
            null, a.token).status);
        assertEquals(0, call("GET", "/tarefas/lixeira?usuarioId=" + a.id, null, a.token).body.size());
    }

    @Test
    void cabeccosDeSegurancaEAcessoAdministrativo() throws Exception {
        var usuario = conta("Senha-teste-2026");

        var perfil = call("GET", "/usuarios/perfil", null, usuario.token);
        assertEquals("nosniff", perfil.response.headers().firstValue("X-Content-Type-Options").orElse(null));
        assertEquals("DENY", perfil.response.headers().firstValue("X-Frame-Options").orElse(null));
        assertEquals("no-store", perfil.response.headers().firstValue("Cache-Control").orElse(null));
        assertTrue(perfil.response.headers().firstValue("Content-Security-Policy").isPresent());

        assertEquals(401, call("GET", "/admin/usuarios", null, null).status);
        assertEquals(403, call("GET", "/admin/usuarios", null, usuario.token).status,
            "USER não acessa console administrativo");
    }

    @Test
    void migrationsSaoReproduziveisEIntegridadeReferencialNoPostgreSQL() {
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM politicas_seguranca WHERE id = 1",
            Integer.class), "V004 deve criar a política singleton");
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM firewall_estado WHERE id = 1",
            Integer.class), "V004 deve criar o estado de firewall singleton");

        for (String tabela : List.of("usuarios", "categorias", "tarefas", "sessoes", "tarefa_conclusoes",
            "habitos", "habito_registros", "tentativas_login", "auditoria_admin", "firewall_regras",
            "firewall_historico", "firewall_snapshots", "firewall_estado", "politicas_seguranca",
            "planejamentos", "sessoes_foco", "espacos", "espaco_membros",
            "auditoria_financeira", "chaves_idempotencia", "contas_financeiras", "categorias_financeiras",
            "lancamentos")) {
            assertEquals(1, jdbc.queryForObject(
                "SELECT count(*) FROM information_schema.tables WHERE table_schema = 'public' AND table_name = ?",
                Integer.class, tabela), "tabela ausente após migrations: " + tabela);
        }
        // V008: as colunas JSON da trilha e da resposta idempotente são JSONB no PostgreSQL.
        for (String[] coluna : new String[][] {
            {"auditoria_financeira", "antes"}, {"auditoria_financeira", "depois"},
            {"chaves_idempotencia", "resposta"}}) {
            assertEquals("jsonb", jdbc.queryForObject(
                "SELECT data_type FROM information_schema.columns WHERE table_schema = 'public' "
                    + "AND table_name = ? AND column_name = ?", String.class, coluna[0], coluna[1]),
                coluna[0] + "." + coluna[1] + " deve ser JSONB");
        }

        String email = UUID.randomUUID() + "@postgres.invalid";
        jdbc.update("INSERT INTO usuarios(nome,email,senha) VALUES (?,?,?)", "DEMO FK", email, "hash");
        Long usuarioId = jdbc.queryForObject("SELECT id FROM usuarios WHERE email = ?", Long.class, email);
        jdbc.update("INSERT INTO categorias(nome,usuario_id) VALUES ('FK',?)", usuarioId);
        Long categoriaId = jdbc.queryForObject("SELECT id FROM categorias WHERE usuario_id = ?",
            Long.class, usuarioId);
        jdbc.update("INSERT INTO tarefas(titulo,prioridade,usuario_id,categoria_id) VALUES ('FK','MEDIA',?,?)",
            usuarioId, categoriaId);
        jdbc.update("INSERT INTO habitos(nome,usuario_id,frequencia,meta_semanal) VALUES ('FK',?,'DIARIA',7)",
            usuarioId);

        // ON DELETE SET NULL preserva a tarefa ao remover a categoria.
        jdbc.update("DELETE FROM categorias WHERE id = ?", categoriaId);
        assertEquals(1, jdbc.queryForObject(
            "SELECT count(*) FROM tarefas WHERE usuario_id = ? AND categoria_id IS NULL",
            Integer.class, usuarioId));

        // ON DELETE CASCADE remove tarefas e hábitos quando o usuário é removido.
        jdbc.update("DELETE FROM usuarios WHERE id = ?", usuarioId);
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM tarefas WHERE usuario_id = ?",
            Integer.class, usuarioId));
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM habitos WHERE usuario_id = ?",
            Integer.class, usuarioId));
    }

    @Test
    void planejamentoEFocoPersistemEntreRequisicoes() throws Exception {
        var a = conta("Senha-teste-2026");

        var tarefa = call("POST", "/tarefas?usuarioId=" + a.id,
            Map.of("titulo", "Foco persistente", "prioridade", "MEDIA", "status", "PENDENTE",
                "dataPrazo", "2026-11-21"), a.token);
        long tarefaId = tarefa.body.get("id").asLong();

        // Planejamento: criar e reler.
        var salvar = call("PUT", "/produtividade/planejamento", Map.of(
            "data", "2026-11-20",
            "itens", List.of(Map.of("tarefaId", tarefaId, "ordem", 0, "minutosEstimados", 30)),
            "versao", 0), a.token);
        assertEquals(200, salvar.status);
        assertEquals(1L, salvar.body.get("versao").asLong());

        var ler = call("GET", "/produtividade/planejamento?data=2026-11-20", null, a.token);
        assertEquals(200, ler.status);
        assertEquals(1, ler.body.get("itens").size());
        assertEquals(tarefaId, ler.body.get("itens").get(0).get("tarefaId").asLong());

        // Controle otimista: versão antiga gera 409.
        var conflito = call("PUT", "/produtividade/planejamento", Map.of(
            "data", "2026-11-20",
            "itens", List.of(Map.of("tarefaId", tarefaId, "ordem", 0, "minutosEstimados", 45)),
            "versao", 0), a.token);
        assertEquals(409, conflito.status);

        // Atualização com a versão correta.
        var atualizar = call("PUT", "/produtividade/planejamento", Map.of(
            "data", "2026-11-20",
            "itens", List.of(Map.of("tarefaId", tarefaId, "ordem", 0, "minutosEstimados", 45)),
            "versao", 1), a.token);
        assertEquals(200, atualizar.status);
        assertEquals(2L, atualizar.body.get("versao").asLong());

        // Foco: registrar e resumir.
        var sessao = call("POST", "/produtividade/foco",
            Map.of("minutos", 25, "tarefaId", tarefaId, "data", "2026-11-20"), a.token);
        assertEquals(200, sessao.status);
        assertEquals(25, sessao.body.get("minutos").asInt());

        var listaFoco = call("GET", "/produtividade/foco?data=2026-11-20", null, a.token);
        assertEquals(200, listaFoco.status);
        assertEquals(1, listaFoco.body.size());

        var resumo = call("GET", "/produtividade/foco/resumo?inicio=2026-11-16&fim=2026-11-22", null, a.token);
        assertEquals(200, resumo.status);
        assertEquals(25, resumo.body.get("minutos").asInt());
        assertEquals(1, resumo.body.get("sessoes").asInt());

        // Isolamento: outro usuário não vê o plano nem o foco do primeiro.
        var b = conta("Senha-teste-2026");
        var planoB = call("GET", "/produtividade/planejamento?data=2026-11-20", null, b.token);
        assertEquals(200, planoB.status);
        assertEquals(0, planoB.body.get("itens").size());
        var focoB = call("GET", "/produtividade/foco?data=2026-11-20", null, b.token);
        assertEquals(0, focoB.body.size());

        // IDOR: registrar foco apontando tarefa de outro usuário deve falhar.
        var idor = call("POST", "/produtividade/foco",
            Map.of("minutos", 25, "tarefaId", tarefaId, "data", "2026-11-20"), b.token);
        assertEquals(400, idor.status);
    }

    @Test
    void contasFinanceirasPersistemComLocationReplayECascadeNoPostgreSQL() throws Exception {
        var a = conta("Senha-teste-2026");
        String chave = UUID.randomUUID().toString();
        String corpo = json.writeValueAsString(Map.of(
            "nome", "Conta corrente",
            "tipo", "CORRENTE",
            "saldoInicialCentavos", 123456,
            "dataSaldoInicial", "2026-11-01"));

        var criada = client.send(HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/api/financas/contas"))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer " + a.token)
            .header("Idempotency-Key", chave)
            .POST(HttpRequest.BodyPublishers.ofString(corpo)).build(),
            HttpResponse.BodyHandlers.ofString());
        assertEquals(201, criada.statusCode());
        var corpoCriado = json.readTree(criada.body());
        long contaId = corpoCriado.get("id").asLong();
        long espacoId = jdbc.queryForObject("select id from espacos where dono_usuario_id = ?",
            Long.class, a.id);
        assertEquals("BRL", corpoCriado.get("moeda").asString());
        assertEquals("/api/financas/contas/" + contaId,
            criada.headers().firstValue("Location").orElse(""), "Location da criação");

        // Replay da mesma chave: mesmo id e mesmo Location, sem segunda linha.
        var replayReal = client.send(HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/api/financas/contas"))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer " + a.token)
            .header("Idempotency-Key", chave)
            .POST(HttpRequest.BodyPublishers.ofString(corpo)).build(),
            HttpResponse.BodyHandlers.ofString());
        assertEquals(201, replayReal.statusCode());
        assertEquals(contaId, json.readTree(replayReal.body()).get("id").asLong());
        assertEquals("/api/financas/contas/" + contaId,
            replayReal.headers().firstValue("Location").orElse(""));
        assertEquals(1, jdbc.queryForObject(
            "select count(*) from contas_financeiras where espaco_id = ?", Integer.class, espacoId));

        // Controle otimista: a versão lida é exigida; versão antiga é 409.
        var atualizada = call("PUT", "/financas/contas/" + contaId, Map.of(
            "nome", "Conta corrente principal", "tipo", "CORRENTE",
            "saldoInicialCentavos", 200000, "dataSaldoInicial", "2026-11-01",
            "icone", "bank", "versao", 0), a.token);
        assertEquals(200, atualizada.status);
        assertEquals(1, atualizada.body.get("versao").asInt());
        var conflito = call("PUT", "/financas/contas/" + contaId, Map.of(
            "nome", "Versão velha", "tipo", "CORRENTE",
            "saldoInicialCentavos", 1, "dataSaldoInicial", "2026-11-01", "versao", 0), a.token);
        assertEquals(409, conflito.status);

        // Arquivar some da lista padrão e volta com incluirArquivadas=true.
        assertEquals(200, call("POST", "/financas/contas/" + contaId + "/arquivar", null, a.token).status);
        assertEquals(0, call("GET", "/financas/contas", null, a.token).body.size());
        assertEquals(1, call("GET", "/financas/contas?incluirArquivadas=true", null, a.token).body.size());

        // A exclusão de conta remove conta financeira e trilha em cascata.
        assertEquals(204, call("DELETE", "/usuarios/conta",
            Map.of("senha", "Senha-teste-2026"), a.token).status);
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from contas_financeiras where espaco_id = ?", Integer.class, espacoId),
            "FK ON DELETE CASCADE da V009 remove a conta financeira");
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from auditoria_financeira where espaco_id = ?", Integer.class, espacoId),
            "a trilha do espaço sai junto (ON DELETE CASCADE)");
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from categorias_financeiras where espaco_id = ?", Integer.class, espacoId),
            "o conjunto padrão de categorias sai junto do espaço");
    }

    @Test
    void categoriasFinanceirasPersistemComIndicesEDefaultNoPostgreSQL() throws Exception {
        var a = conta("Senha-teste-2026");
        assertEquals(200, call("GET", "/financas/espaco", null, a.token).status);
        long espacoId = jdbc.queryForObject("select id from espacos where dono_usuario_id = ?",
            Long.class, a.id);
        assertEquals((int) br.com.organizaai.backend.financas.service.CategoriasPadrao.total(),
            jdbc.queryForObject("select count(*) from categorias_financeiras where espaco_id = ?",
                Integer.class, espacoId), "RF-021: conjunto padrão criado com o espaço");

        String chave = UUID.randomUUID().toString();
        String corpo = json.writeValueAsString(Map.of(
            "nome", "Categoria PostgreSQL",
            "natureza", "DESPESA",
            "cor", "#123456",
            "icone", "tag"));
        var criada = client.send(HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/api/financas/categorias"))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer " + a.token)
            .header("Idempotency-Key", chave)
            .POST(HttpRequest.BodyPublishers.ofString(corpo)).build(),
            HttpResponse.BodyHandlers.ofString());
        assertEquals(201, criada.statusCode());
        long categoriaId = json.readTree(criada.body()).get("id").asLong();
        assertEquals("/api/financas/categorias/" + categoriaId,
            criada.headers().firstValue("Location").orElse(""), "Location da criação");

        var replayReal = client.send(HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/api/financas/categorias"))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer " + a.token)
            .header("Idempotency-Key", chave)
            .POST(HttpRequest.BodyPublishers.ofString(corpo)).build(),
            HttpResponse.BodyHandlers.ofString());
        assertEquals(201, replayReal.statusCode());
        assertEquals(categoriaId, json.readTree(replayReal.body()).get("id").asLong());
        assertEquals(1, jdbc.queryForObject(
            "select count(*) from categorias_financeiras where espaco_id = ? and nome = ?",
            Integer.class, espacoId, "Categoria PostgreSQL"));

        // O índice parcial da V010 recusa uma raiz duplicada mesmo por SQL direto (o pré-check do serviço não
        // participa deste caminho).
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () -> jdbc.update(
            "insert into categorias_financeiras(espaco_id, nome, natureza) values (?, ?, 'DESPESA')",
            espacoId, "Categoria PostgreSQL"));

        // A FK composta (espaco_id, categoria_pai_id) recusa um pai de outro espaço: a FK simples sozinha
        // aceitaria o id e deixaria a categoria órfã do próprio espaço (a RLS não participa deste INSERT).
        var outro = conta("Senha-teste-2026");
        assertEquals(200, call("GET", "/financas/espaco", null, outro.token).status);
        long espacoOutro = jdbc.queryForObject("select id from espacos where dono_usuario_id = ?",
            Long.class, outro.id);
        long raizDoOutro = jdbc.queryForObject(
            "select id from categorias_financeiras where espaco_id = ? and categoria_pai_id is null"
                + " order by id limit 1", Long.class, espacoOutro);
        var paiDeOutroEspaco = assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
            () -> jdbc.update("insert into categorias_financeiras(espaco_id, categoria_pai_id, nome, natureza)"
                + " values (?, ?, 'Filha alheia', 'DESPESA')", espacoId, raizDoOutro));
        assertTrue(causaProfunda(paiDeOutroEspaco).contains("fk_categorias_financeiras_pai_espaco_fkey"),
            causaProfunda(paiDeOutroEspaco));

        // O CHECK da V010 recusa a categoria como pai de si mesma.
        long idExplicito = 987_654_321L;
        var autoReferencia = assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
            () -> jdbc.update("insert into categorias_financeiras(id, espaco_id, categoria_pai_id, nome,"
                    + " natureza) values (?, ?, ?, 'Auto pai', 'DESPESA')",
                idExplicito, espacoId, idExplicito));
        assertTrue(causaProfunda(autoReferencia).contains("ck_categorias_financeiras_pai_proprio"),
            causaProfunda(autoReferencia));

        // Filha, duplicidade e controle otimista no PostgreSQL real.
        var filha = call("POST", "/financas/categorias", Map.of(
            "nome", "Filha PostgreSQL", "natureza", "DESPESA", "categoriaPaiId", categoriaId), a.token);
        // A rota de criação exige Idempotency-Key: sem ela o retorno é 400 (o helper call não envia a chave).
        assertEquals(400, filha.status);
        assertEquals("CHAVE_IDEMPOTENCIA_INVALIDA", filha.body.get("code").asString());

        var filhaComChave = client.send(HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/api/financas/categorias"))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer " + a.token)
            .header("Idempotency-Key", UUID.randomUUID().toString())
            .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(Map.of(
                "nome", "Filha PostgreSQL", "natureza", "DESPESA", "categoriaPaiId", categoriaId))))
            .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(201, filhaComChave.statusCode());
        long filhaId = json.readTree(filhaComChave.body()).get("id").asLong();

        var atualizada = call("PUT", "/financas/categorias/" + categoriaId, Map.of(
            "nome", "Categoria PostgreSQL editada", "versao", 0), a.token);
        assertEquals(200, atualizada.status);
        assertEquals(1, atualizada.body.get("versao").asInt());
        var conflito = call("PUT", "/financas/categorias/" + categoriaId, Map.of(
            "nome", "Versão velha", "versao", 0), a.token);
        assertEquals(409, conflito.status);

        // Arquiva a filha, depois a raiz; a lista padrão esconde as duas, com incluirArquivadas=true aparecem.
        assertEquals(200, call("POST", "/financas/categorias/" + filhaId + "/arquivar", null, a.token).status);
        assertEquals(200, call("POST", "/financas/categorias/" + categoriaId + "/arquivar", null, a.token).status);
        var listaPadrao = call("GET", "/financas/categorias", null, a.token);
        assertTrue(listaPadrao.body.findValues("id").stream()
            .noneMatch(id -> id.asLong() == categoriaId), "arquivada não aparece na lista padrão");
        var comArquivadas = call("GET", "/financas/categorias?incluirArquivadas=true", null, a.token);
        assertTrue(comArquivadas.body.findValues("id").stream()
            .anyMatch(id -> id.asLong() == categoriaId));

        // Exclusão: filha antes da raiz; a exclusão de conta remove as restantes sem violar a FK RESTRICT.
        assertEquals(204, call("DELETE", "/financas/categorias/" + filhaId, null, a.token).status);
        assertEquals(204, call("DELETE", "/financas/categorias/" + categoriaId, null, a.token).status);
        assertEquals(204, call("DELETE", "/usuarios/conta",
            Map.of("senha", "Senha-teste-2026"), a.token).status);
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from categorias_financeiras where espaco_id = ?", Integer.class, espacoId),
            "a exclusão de conta remove o conjunto padrão e as categorias do espaço");
    }

    @Test
    @DisplayName("F1-T03 — lançamentos persistem, preservam histórico e a FK composta impede conta/categoria de outro espaço")
    void lancamentosFinanceirosPersistemComAuditoriaECascadeNoPostgreSQL() throws Exception {
        var a = conta("Senha-teste-2026");
        assertEquals(200, call("GET", "/financas/espaco", null, a.token).status);
        long espacoA = jdbc.queryForObject("select id from espacos where dono_usuario_id = ?",
            Long.class, a.id);
        var contaCriada = criarComChave("/financas/contas", Map.of(
            "nome", "Conta dos lançamentos", "tipo", "CORRENTE", "saldoInicialCentavos", 0,
            "dataSaldoInicial", "2026-01-01"), a.token, UUID.randomUUID().toString());
        assertEquals(201, contaCriada.status, contaCriada.body == null ? "" : contaCriada.body.toString());
        long contaA = contaCriada.body.get("id").asLong();
        // Categoria própria, sem filhas: o conjunto padrão tem raízes com subcategorias e o 409 de exclusão
        // devolveria CATEGORIA_COM_SUBCATEGORIAS (RC-05 da F1-T02), que não é o cenário desta prova
        // (RC-07 da F1-T03).
        var categoriaCriada = criarComChave("/financas/categorias", Map.of(
            "nome", "Categoria dos lançamentos", "natureza", "DESPESA"), a.token,
            UUID.randomUUID().toString());
        assertEquals(201, categoriaCriada.status,
            categoriaCriada.body == null ? "" : categoriaCriada.body.toString());
        long categoriaA = categoriaCriada.body.get("id").asLong();

        String chave = UUID.randomUUID().toString();
        Map<String, Object> corpo = Map.of(
            "tipo", "DESPESA", "descricao", "Almoço PG", "valorCentavos", 4290,
            "data", "2026-11-29", "pagoEm", "2026-11-29", "contaId", contaA,
            "categoriaId", categoriaA, "observacao", "PostgreSQL");
        var criado = criarComChave("/financas/lancamentos", corpo, a.token, chave);
        assertEquals(201, criado.status, criado.body == null ? "" : criado.body.toString());
        long lancamentoId = criado.body.get("id").asLong();
        assertEquals("BRL", criado.body.get("moeda").asString());
        assertEquals("/api/financas/lancamentos/" + lancamentoId,
            criado.response.headers().firstValue("Location").orElse(""), "Location da criação");

        var replay = criarComChave("/financas/lancamentos", corpo, a.token, chave);
        assertEquals(201, replay.status);
        assertEquals(lancamentoId, replay.body.get("id").asLong());
        assertEquals(1, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ?", Integer.class, espacoA));

        var atualizado = call("PUT", "/financas/lancamentos/" + lancamentoId, Map.of(
            "tipo", "DESPESA", "descricao", "Almoço PG editado", "valorCentavos", 5990,
            "data", "2026-11-29", "contaId", contaA, "categoriaId", categoriaA, "versao", 0), a.token);
        assertEquals(200, atualizado.status);
        assertEquals(1, atualizado.body.get("versao").asInt());
        var conflito = call("PUT", "/financas/lancamentos/" + lancamentoId, Map.of(
            "tipo", "DESPESA", "descricao", "Versão velha", "valorCentavos", 1,
            "data", "2026-11-29", "contaId", contaA, "categoriaId", categoriaA, "versao", 0), a.token);
        assertEquals(409, conflito.status);
        assertEquals(1, jdbc.queryForObject(
            "select count(*) from auditoria_financeira where espaco_id = ?"
                + " and entidade = 'LANCAMENTO_FINANCEIRO' and operacao = 'CRIAR'", Integer.class, espacoA));

        var contaBloqueada = call("DELETE", "/financas/contas/" + contaA, null, a.token);
        assertEquals(409, contaBloqueada.status);
        assertEquals("CONTA_COM_LANCAMENTOS", contaBloqueada.body.get("code").asString());
        var categoriaBloqueada = call("DELETE", "/financas/categorias/" + categoriaA, null, a.token);
        assertEquals(409, categoriaBloqueada.status);
        assertEquals("CATEGORIA_COM_LANCAMENTOS", categoriaBloqueada.body.get("code").asString());

        // A raiz padrão com filhas continua provando a RC-05 (409 CATEGORIA_COM_SUBCATEGORIAS, da F1-T02) e o
        // RESTRICT da FK autorreferente da V010 no banco: o DELETE direto também é recusado, sem cascata silenciosa.
        long raizComFilhas = jdbc.queryForObject(
            "select c.id from categorias_financeiras c where c.espaco_id = ? and c.natureza = 'DESPESA'"
                + " and c.categoria_pai_id is null and exists (select 1 from categorias_financeiras f"
                + " where f.categoria_pai_id = c.id) order by c.id limit 1", Long.class, espacoA);
        var categoriaComFilhas = call("DELETE", "/financas/categorias/" + raizComFilhas, null, a.token);
        assertEquals(409, categoriaComFilhas.status);
        assertEquals("CATEGORIA_COM_SUBCATEGORIAS", categoriaComFilhas.body.get("code").asString());
        var restricaoDaRaiz = assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
            () -> jdbc.update("delete from categorias_financeiras where id = ?", raizComFilhas));
        assertTrue(causaProfunda(restricaoDaRaiz).contains("fk_categorias_financeiras_pai"),
            causaProfunda(restricaoDaRaiz));

        // A FK composta recusa conta/categoria de outro espaço mesmo por SQL direto (a RLS não participa do INSERT).
        var b = conta("Senha-teste-2026");
        assertEquals(200, call("GET", "/financas/espaco", null, b.token).status);
        long espacoB = jdbc.queryForObject("select id from espacos where dono_usuario_id = ?",
            Long.class, b.id);
        long contaB;
        long categoriaB;
        try (java.sql.Connection admin = java.sql.DriverManager.getConnection(
                urlJdbc(), USUARIO_ADMIN, SENHA_ADMIN)) {
            contaB = inserirConta(admin, espacoB, "Conta B");
            categoriaB = inserirCategoria(admin, espacoB, null, "Categoria B", "DESPESA");
        }
        var contaDeOutroEspaco = assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
            () -> jdbc.update("insert into lancamentos(espaco_id, tipo, descricao, valor_centavos, moeda, data,"
                    + " conta_id, categoria_id) values (?, 'DESPESA', 'Alheio', 1000, 'BRL',"
                    + " DATE '2026-11-29', ?, ?)", espacoA, contaB, categoriaA));
        assertTrue(causaProfunda(contaDeOutroEspaco).contains("fk_lancamentos_conta_espaco_fkey"),
            causaProfunda(contaDeOutroEspaco));
        var categoriaDeOutroEspaco = assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
            () -> jdbc.update("insert into lancamentos(espaco_id, tipo, descricao, valor_centavos, moeda, data,"
                    + " conta_id, categoria_id) values (?, 'DESPESA', 'Alheio', 1000, 'BRL',"
                    + " DATE '2026-11-29', ?, ?)", espacoA, contaA, categoriaB));
        assertTrue(causaProfunda(categoriaDeOutroEspaco).contains("fk_lancamentos_categoria_espaco_fkey"),
            causaProfunda(categoriaDeOutroEspaco));

        assertEquals(204, call("DELETE", "/usuarios/conta",
            Map.of("senha", "Senha-teste-2026"), a.token).status);
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ?", Integer.class, espacoA),
            "a exclusão de conta remove os lançamentos antes do espaço");
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from auditoria_financeira where espaco_id = ?", Integer.class, espacoA));
    }

    @Test
    @DisplayName("F1-T04 — transferências: 201, replay, edição/exclusão em par, constraints e isolamento no PostgreSQL")
    void transferenciasPersistemComParIdempotenciaEIsolamentoNoPostgreSQL() throws Exception {
        var a = conta("Senha-teste-2026");
        assertEquals(200, call("GET", "/financas/espaco", null, a.token).status);
        long espacoA = jdbc.queryForObject("select id from espacos where dono_usuario_id = ?",
            Long.class, a.id);
        var contaOrigem = criarComChave("/financas/contas", Map.of(
            "nome", "Corrente PG", "tipo", "CORRENTE", "saldoInicialCentavos", 100000,
            "dataSaldoInicial", "2026-01-01"), a.token, UUID.randomUUID().toString());
        var contaDestino = criarComChave("/financas/contas", Map.of(
            "nome", "Poupança PG", "tipo", "POUPANCA", "saldoInicialCentavos", 0,
            "dataSaldoInicial", "2026-01-01"), a.token, UUID.randomUUID().toString());
        assertEquals(201, contaOrigem.status);
        assertEquals(201, contaDestino.status);
        long origem = contaOrigem.body.get("id").asLong();
        long destino = contaDestino.body.get("id").asLong();
        Map<String, Object> corpo = Map.of(
            "contaOrigemId", origem, "contaDestinoId", destino, "valorCentavos", 50000,
            "data", "2026-12-05", "pagoEm", "2026-12-05", "descricao", "Transferência PG");
        String chave = UUID.randomUUID().toString();

        var criada = criarComChave("/financas/transferencias", corpo, a.token, chave);
        assertEquals(201, criada.status, criada.body == null ? "" : criada.body.toString());
        String grupo = criada.body.get("grupoId").asString();
        assertEquals(50000, criada.body.get("valorCentavos").asLong());
        assertEquals("BRL", criada.body.get("moeda").asString());
        assertEquals(0, criada.body.get("versao").asInt());
        assertEquals(2, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ? and grupo_transferencia_id = ?"
                + " and tipo = 'TRANSFERENCIA' and categoria_id is null",
            Integer.class, espacoA, UUID.fromString(grupo)), "duas pernas TRANSFERENCIA sem categoria");
        assertEquals(0, jdbc.queryForObject(
            "select sum(case when direcao_transferencia = 'ENTRADA' then valor_centavos"
                + " else -valor_centavos end) from lancamentos where espaco_id = ? and grupo_transferencia_id = ?",
            Long.class, espacoA, UUID.fromString(grupo)), "soma assinada zero (RN-020/RN-012)");

        var replay = criarComChave("/financas/transferencias", corpo, a.token, chave);
        assertEquals(201, replay.status);
        assertEquals(grupo, replay.body.get("grupoId").asString());
        assertEquals(2, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ? and grupo_transferencia_id = ?",
            Integer.class, espacoA, UUID.fromString(grupo)), "o replay não duplica as pernas");
        assertEquals(2, jdbc.queryForObject(
            "select count(*) from auditoria_financeira where espaco_id = ?"
                + " and entidade = 'LANCAMENTO_FINANCEIRO' and operacao = 'CRIAR'",
            Integer.class, espacoA), "uma linha de trilha por perna");

        var atualizada = call("PUT", "/financas/transferencias/" + grupo, Map.of(
            "contaOrigemId", origem, "contaDestinoId", destino, "valorCentavos", 30000,
            "data", "2026-12-05", "pagoEm", "2026-12-05", "descricao", "Transferência PG ajustada",
            "versao", 0), a.token);
        assertEquals(200, atualizada.status, atualizada.body == null ? "" : atualizada.body.toString());
        assertEquals(1, atualizada.body.get("versao").asInt());
        assertEquals(2, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ? and grupo_transferencia_id = ?"
                + " and valor_centavos = 30000 and versao = 1", Integer.class, espacoA, UUID.fromString(grupo)),
            "as duas pernas foram atualizadas com a mesma versão");
        assertEquals(2, jdbc.queryForObject(
            "select count(*) from auditoria_financeira where espaco_id = ?"
                + " and entidade = 'LANCAMENTO_FINANCEIRO' and operacao = 'ALTERAR'",
            Integer.class, espacoA), "uma linha de trilha ALTERAR por perna");
        var conflito = call("PUT", "/financas/transferencias/" + grupo, Map.of(
            "contaOrigemId", origem, "contaDestinoId", destino, "valorCentavos", 1,
            "data", "2026-12-05", "descricao", "Versão velha", "versao", 0), a.token);
        assertEquals(409, conflito.status);
        assertEquals("CONFLITO_CONCORRENCIA", conflito.body.get("code").asString());

        var exclusao = call("DELETE", "/financas/transferencias/" + grupo, null, a.token);
        assertEquals(204, exclusao.status);
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ? and grupo_transferencia_id = ?",
            Integer.class, espacoA, UUID.fromString(grupo)), "a exclusão remove as duas pernas");
        assertEquals(2, jdbc.queryForObject(
            "select count(*) from auditoria_financeira where espaco_id = ?"
                + " and entidade = 'LANCAMENTO_FINANCEIRO' and operacao = 'EXCLUIR'",
            Integer.class, espacoA), "uma linha de trilha EXCLUIR por perna");
        assertEquals(404, call("DELETE", "/financas/transferencias/" + grupo, null, a.token).status);

        // Novo par para o isolamento com B e as constraints.
        var outra = criarComChave("/financas/transferencias", corpo, a.token, UUID.randomUUID().toString());
        assertEquals(201, outra.status);
        String grupoOutro = outra.body.get("grupoId").asString();
        var b = conta("Senha-teste-2026");
        assertEquals(200, call("GET", "/financas/espaco", null, b.token).status);
        long espacoB = jdbc.queryForObject("select id from espacos where dono_usuario_id = ?",
            Long.class, b.id);
        var putAlheio = call("PUT", "/financas/transferencias/" + grupoOutro, Map.of(
            "contaOrigemId", origem, "contaDestinoId", destino, "valorCentavos", 1,
            "data", "2026-12-05", "descricao", "Alheio", "versao", 0), b.token);
        assertEquals(404, putAlheio.status);
        assertEquals("NAO_ENCONTRADO", putAlheio.body.get("code").asString());
        assertEquals(404, call("DELETE", "/financas/transferencias/" + grupoOutro, null, b.token).status);
        assertEquals(0, call("GET", "/financas/lancamentos", null, b.token).body.size(),
            "B não vê o par de A");

        // A FK composta recusa perna apontando para conta de outro espaço, mesmo por SQL direto.
        long contaB;
        try (java.sql.Connection admin = java.sql.DriverManager.getConnection(
                urlJdbc(), USUARIO_ADMIN, SENHA_ADMIN)) {
            contaB = inserirConta(admin, espacoB, "Conta B");
        }
        var contaAlheia = assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
            () -> jdbc.update("insert into lancamentos(espaco_id, tipo, descricao, valor_centavos, moeda, data,"
                    + " conta_id, grupo_transferencia_id, direcao_transferencia) values (?, 'TRANSFERENCIA',"
                    + " 'Alheia', 100, 'BRL', DATE '2026-11-29', ?, ?, 'SAIDA')",
                espacoA, contaB, UUID.randomUUID()));
        assertTrue(causaProfunda(contaAlheia).contains("fk_lancamentos_conta_espaco_fkey"),
            causaProfunda(contaAlheia));

        // As constraints da V012 recusam perna sem grupo, direção inválida e tipo mascarado.
        var semGrupo = assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
            () -> jdbc.update("insert into lancamentos(espaco_id, tipo, descricao, valor_centavos, moeda, data,"
                + " conta_id) values (?, 'TRANSFERENCIA', 'Sem grupo', 100, 'BRL', DATE '2026-11-29', ?)",
                espacoA, origem));
        assertTrue(causaProfunda(semGrupo).contains("ck_lancamentos_transferencia_obrigatoria"),
            causaProfunda(semGrupo));
        var direcaoInvalida = assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
            () -> jdbc.update("insert into lancamentos(espaco_id, tipo, descricao, valor_centavos, moeda, data,"
                    + " conta_id, grupo_transferencia_id, direcao_transferencia) values (?, 'TRANSFERENCIA',"
                    + " 'Lateral', 100, 'BRL', DATE '2026-11-29', ?, ?, 'LATERAL')",
                espacoA, origem, UUID.randomUUID()));
        assertTrue(causaProfunda(direcaoInvalida).contains("ck_lancamentos_direcao_transferencia"),
            causaProfunda(direcaoInvalida));
        long categoriaA = jdbc.queryForObject(
            "select id from categorias_financeiras where espaco_id = ? and natureza = 'DESPESA'"
                + " and categoria_pai_id is null order by id limit 1", Long.class, espacoA);
        var despesaComGrupo = assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
            () -> jdbc.update("insert into lancamentos(espaco_id, tipo, descricao, valor_centavos, moeda, data,"
                    + " conta_id, categoria_id, grupo_transferencia_id, direcao_transferencia) values (?,"
                    + " 'DESPESA', 'Mascarada', 100, 'BRL', DATE '2026-11-29', ?, ?, ?, 'SAIDA')",
                espacoA, origem, categoriaA, UUID.randomUUID()));
        assertTrue(causaProfunda(despesaComGrupo).contains("ck_lancamentos_transferencia_exclusiva"),
            causaProfunda(despesaComGrupo));

        assertEquals(204, call("DELETE", "/usuarios/conta",
            Map.of("senha", "Senha-teste-2026"), a.token).status);
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ?", Integer.class, espacoA),
            "a exclusão de conta remove as pernas de transferência junto do espaço");
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from auditoria_financeira where espaco_id = ?", Integer.class, espacoA));
    }

    @Test
    @DisplayName("F1-T07 — ajustes: 201, replay, edição/exclusão, constraints e isolamento no PostgreSQL")
    void ajustesPersistemComDirecaoIdempotenciaEIsolamentoNoPostgreSQL() throws Exception {
        var a = conta("Senha-teste-2026");
        assertEquals(200, call("GET", "/financas/espaco", null, a.token).status);
        long espacoA = jdbc.queryForObject("select id from espacos where dono_usuario_id = ?",
            Long.class, a.id);
        var contaCriada = criarComChave("/financas/contas", Map.of(
            "nome", "Corrente do ajuste", "tipo", "CORRENTE", "saldoInicialCentavos", 100000,
            "dataSaldoInicial", "2026-01-01"), a.token, UUID.randomUUID().toString());
        assertEquals(201, contaCriada.status, contaCriada.body == null ? "" : contaCriada.body.toString());
        long contaA = contaCriada.body.get("id").asLong();

        Map<String, Object> corpo = Map.of(
            "direcao", "POSITIVO", "descricao", "Ajuste PG", "valorCentavos", 5000,
            "data", "2026-12-05", "pagoEm", "2026-12-05", "contaId", contaA);
        String chave = UUID.randomUUID().toString();

        var criado = criarComChave("/financas/ajustes", corpo, a.token, chave);
        assertEquals(201, criado.status, criado.body == null ? "" : criado.body.toString());
        long ajusteId = criado.body.get("id").asLong();
        assertEquals("AJUSTE", criado.body.get("tipo").asString());
        assertEquals("POSITIVO", criado.body.get("direcaoAjuste").asString());
        assertEquals("/api/financas/ajustes/" + ajusteId,
            criado.response.headers().firstValue("Location").orElse(""), "Location da criação");
        assertEquals(1, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ? and tipo = 'AJUSTE'"
                + " and direcao_ajuste = 'POSITIVO' and categoria_id is null",
            Integer.class, espacoA), "um ajuste POSITIVO sem categoria");

        var replay = criarComChave("/financas/ajustes", corpo, a.token, chave);
        assertEquals(201, replay.status);
        assertEquals(ajusteId, replay.body.get("id").asLong());
        assertEquals(1, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ?", Integer.class, espacoA));

        // O PUT é substituição completa: sem `pagoEm` o ajuste voltaria a pendente (RF-014/RC-06 da F1-T03) e não
        // reduziria o realizado. O cenário quer o ajuste NEGATIVO pago, então a data de pagamento precisa ir no corpo.
        var atualizado = call("PUT", "/financas/ajustes/" + ajusteId, Map.of(
            "direcao", "NEGATIVO", "descricao", "Ajuste PG editado", "valorCentavos", 2000,
            "data", "2026-12-05", "pagoEm", "2026-12-05", "contaId", contaA, "versao", 0), a.token);
        assertEquals(200, atualizado.status, atualizado.body == null ? "" : atualizado.body.toString());
        assertEquals("NEGATIVO", atualizado.body.get("direcaoAjuste").asString());
        assertEquals(1, atualizado.body.get("versao").asInt());
        var conflito = call("PUT", "/financas/ajustes/" + ajusteId, Map.of(
            "direcao", "NEGATIVO", "descricao", "Versão velha", "valorCentavos", 1,
            "data", "2026-12-05", "contaId", contaA, "versao", 0), a.token);
        assertEquals(409, conflito.status);

        var saldo = call("GET", "/financas/saldos?data=2026-12-31", null, a.token);
        assertEquals(200, saldo.status);
        assertEquals(100000 - 2000, saldo.body.get("totalRealizadoCentavos").asLong(),
            "o ajuste NEGATIVO pago reduz o saldo no PostgreSQL");

        var exclusao = call("DELETE", "/financas/ajustes/" + ajusteId, null, a.token);
        assertEquals(204, exclusao.status);
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ? and tipo = 'AJUSTE'",
            Integer.class, espacoA), "a exclusão remove o ajuste");
        assertEquals(404, call("DELETE", "/financas/ajustes/" + ajusteId, null, a.token).status);

        // Novo ajuste para o isolamento com B e as constraints da V013.
        var outro = criarComChave("/financas/ajustes", corpo, a.token, UUID.randomUUID().toString());
        assertEquals(201, outro.status);
        long ajusteOutro = outro.body.get("id").asLong();
        var b = conta("Senha-teste-2026");
        assertEquals(200, call("GET", "/financas/espaco", null, b.token).status);
        assertEquals(404, call("PUT", "/financas/ajustes/" + ajusteOutro, Map.of(
            "direcao", "POSITIVO", "descricao", "Alheio", "valorCentavos", 1,
            "data", "2026-12-05", "contaId", contaA, "versao", 0), b.token).status);
        assertEquals(404, call("DELETE", "/financas/ajustes/" + ajusteOutro, null, b.token).status);
        assertEquals(0, call("GET", "/financas/lancamentos", null, b.token).body.size(),
            "B não vê o ajuste de A");

        // A chave de idempotência é única por espaço (RN-100): B com a mesma chave K de A não recebe o id/resposta
        // de A — nem o replay do ajuste alheio.
        long espacoB = jdbc.queryForObject("select id from espacos where dono_usuario_id = ?",
            Long.class, b.id);
        var contaB = criarComChave("/financas/contas", Map.of(
            "nome", "Conta do ajuste B", "tipo", "CORRENTE", "saldoInicialCentavos", 0,
            "dataSaldoInicial", "2026-01-01"), b.token, UUID.randomUUID().toString());
        assertEquals(201, contaB.status, contaB.body == null ? "" : contaB.body.toString());
        long contaBId = contaB.body.get("id").asLong();
        // Mesma chave + corpo de A (conta de A): B não vê a conta, então 404 — nunca o id de A.
        var alheioComChave = criarComChave("/financas/ajustes", corpo, b.token, chave);
        assertEquals(404, alheioComChave.status);
        assertEquals("NAO_ENCONTRADO", alheioComChave.body.get("code").asString());
        // Mesma chave + corpo próprio de B: B cria o próprio ajuste (201, id próprio), sem replay do ajuste de A.
        var deB = criarComChave("/financas/ajustes", Map.of(
            "direcao", "POSITIVO", "descricao", "Ajuste de B", "valorCentavos", 5000,
            "data", "2026-12-05", "pagoEm", "2026-12-05", "contaId", contaBId), b.token, chave);
        assertEquals(201, deB.status, deB.body == null ? "" : deB.body.toString());
        assertNotEquals(ajusteOutro, deB.body.get("id").asLong(), "B nunca recebe o id do ajuste de A");
        assertEquals(1, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ? and tipo = 'AJUSTE'", Integer.class, espacoB));

        // As constraints da V013: sem direção, com categoria, direção inválida e direção em despesa.
        var semDirecao = assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
            () -> jdbc.update("insert into lancamentos(espaco_id, tipo, descricao, valor_centavos, moeda, data,"
                    + " conta_id) values (?, 'AJUSTE', 'Sem direção', 100, 'BRL', DATE '2026-11-29', ?)",
                espacoA, contaA));
        assertTrue(causaProfunda(semDirecao).contains("ck_lancamentos_ajuste_obrigatoria"),
            causaProfunda(semDirecao));
        long categoriaA = jdbc.queryForObject(
            "select id from categorias_financeiras where espaco_id = ? and natureza = 'DESPESA'"
                + " and categoria_pai_id is null order by id limit 1", Long.class, espacoA);
        var comCategoria = assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
            () -> jdbc.update("insert into lancamentos(espaco_id, tipo, descricao, valor_centavos, moeda, data,"
                    + " conta_id, categoria_id, direcao_ajuste) values (?, 'AJUSTE', 'Com categoria', 100,"
                    + " 'BRL', DATE '2026-11-29', ?, ?, 'POSITIVO')", espacoA, contaA, categoriaA));
        assertTrue(causaProfunda(comCategoria).contains("ck_lancamentos_ajuste_obrigatoria"),
            causaProfunda(comCategoria));
        var direcaoInvalida = assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
            () -> jdbc.update("insert into lancamentos(espaco_id, tipo, descricao, valor_centavos, moeda, data,"
                    + " conta_id, direcao_ajuste) values (?, 'AJUSTE', 'Lateral', 100, 'BRL',"
                    + " DATE '2026-11-29', ?, 'LATERAL')", espacoA, contaA));
        assertTrue(causaProfunda(direcaoInvalida).contains("ck_lancamentos_direcao_ajuste"),
            causaProfunda(direcaoInvalida));
        var despesaComDirecao = assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
            () -> jdbc.update("insert into lancamentos(espaco_id, tipo, descricao, valor_centavos, moeda, data,"
                    + " conta_id, categoria_id, direcao_ajuste) values (?, 'DESPESA', 'Mascarada', 100, 'BRL',"
                    + " DATE '2026-11-29', ?, ?, 'POSITIVO')", espacoA, contaA, categoriaA));
        assertTrue(causaProfunda(despesaComDirecao).contains("ck_lancamentos_ajuste_exclusiva"),
            causaProfunda(despesaComDirecao));

        assertEquals(204, call("DELETE", "/usuarios/conta",
            Map.of("senha", "Senha-teste-2026"), a.token).status);
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ?", Integer.class, espacoA),
            "a exclusão de conta remove o ajuste junto do espaço");
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from auditoria_financeira where espaco_id = ?", Integer.class, espacoA));
    }

    @Test
    @DisplayName("F1-T05 — saldos no PostgreSQL: pagos/pendentes, transferência, âncora e isolamento por espaço")
    void saldosRealizadoEPrevistoNoPostgreSQL() throws Exception {
        var a = conta("Senha-teste-2026");
        assertEquals(200, call("GET", "/financas/espaco", null, a.token).status);
        long espacoA = jdbc.queryForObject("select id from espacos where dono_usuario_id = ?",
            Long.class, a.id);

        var corrente = criarComChave("/financas/contas", Map.of(
            "nome", "Corrente saldo PG", "tipo", "CORRENTE", "saldoInicialCentavos", 100000,
            "dataSaldoInicial", "2026-01-01"), a.token, UUID.randomUUID().toString());
        var poupanca = criarComChave("/financas/contas", Map.of(
            "nome", "Poupanca saldo PG", "tipo", "POUPANCA", "saldoInicialCentavos", 0,
            "dataSaldoInicial", "2026-01-01"), a.token, UUID.randomUUID().toString());
        assertEquals(201, corrente.status, corrente.body == null ? "" : corrente.body.toString());
        assertEquals(201, poupanca.status, poupanca.body == null ? "" : poupanca.body.toString());
        long contaCorrente = corrente.body.get("id").asLong();
        long contaPoupanca = poupanca.body.get("id").asLong();
        long despesa = jdbc.queryForObject(
            "select id from categorias_financeiras where espaco_id = ? and natureza = 'DESPESA'"
                + " and categoria_pai_id is null order by id limit 1", Long.class, espacoA);
        long receita = jdbc.queryForObject(
            "select id from categorias_financeiras where espaco_id = ? and natureza = 'RECEITA'"
                + " and categoria_pai_id is null order by id limit 1", Long.class, espacoA);

        assertEquals(201, criarComChave("/financas/lancamentos", Map.of(
            "tipo", "RECEITA", "descricao", "Entrada PG", "valorCentavos", 30000,
            "data", "2026-02-01", "pagoEm", "2026-02-01", "contaId", contaCorrente,
            "categoriaId", receita), a.token, UUID.randomUUID().toString()).status);
        assertEquals(201, criarComChave("/financas/lancamentos", Map.of(
            "tipo", "DESPESA", "descricao", "Pendente PG", "valorCentavos", 2000,
            "data", "2026-12-20", "contaId", contaCorrente, "categoriaId", despesa),
            a.token, UUID.randomUUID().toString()).status);
        // Antes da data do saldo inicial: ignorado por RN-014, inclusive a soma no PostgreSQL.
        assertEquals(201, criarComChave("/financas/lancamentos", Map.of(
            "tipo", "DESPESA", "descricao", "Antes da ancora PG", "valorCentavos", 9999,
            "data", "2025-12-31", "pagoEm", "2025-12-31", "contaId", contaCorrente,
            "categoriaId", despesa), a.token, UUID.randomUUID().toString()).status);
        var transferencia = criarComChave("/financas/transferencias", Map.of(
            "contaOrigemId", contaCorrente, "contaDestinoId", contaPoupanca, "valorCentavos", 50000,
            "data", "2026-03-01", "pagoEm", "2026-03-01", "descricao", "Transferencia saldo PG"),
            a.token, UUID.randomUUID().toString());
        assertEquals(201, transferencia.status, transferencia.body == null ? "" : transferencia.body.toString());

        var saldos = call("GET", "/financas/saldos?data=2026-12-31", null, a.token);
        assertEquals(200, saldos.status, saldos.body == null ? "" : saldos.body.toString());
        assertEquals("BRL", saldos.body.get("moeda").asString());
        assertEquals("2026-12-31", saldos.body.get("data").asString());
        assertEquals("2026-11-29", saldos.body.get("hoje").asString(),
            "o relógio do teste é fixo: o hoje não depende da data da máquina");
        assertEquals(2, saldos.body.get("contas").size());

        JsonNode saldoCorrente = contaSaldo(saldos.body, contaCorrente);
        assertEquals(80000, saldoCorrente.get("saldoRealizadoCentavos").asLong(),
            "100000 + 30000 - 50000: entrada paga e perna SAIDA da transferência; a de 2025 fica fora da âncora");
        assertEquals(78000, saldoCorrente.get("saldoPrevistoCentavos").asLong(),
            "realizado de hoje (80000) - despesa pendente de 20/12 (2000)");
        JsonNode saldoPoupanca = contaSaldo(saldos.body, contaPoupanca);
        assertEquals(50000, saldoPoupanca.get("saldoRealizadoCentavos").asLong());
        assertEquals(50000, saldoPoupanca.get("saldoPrevistoCentavos").asLong());
        assertEquals(130000, saldos.body.get("totalRealizadoCentavos").asLong());
        assertEquals(128000, saldos.body.get("totalPrevistoCentavos").asLong());

        // B não vê nem soma o saldo de A (filtro por espaço no repositório; a RLS é provada na classe herdada).
        var b = conta("Senha-teste-2026");
        assertEquals(200, call("GET", "/financas/espaco", null, b.token).status);
        var saldosB = call("GET", "/financas/saldos", null, b.token);
        assertEquals(200, saldosB.status);
        assertEquals(0, saldosB.body.get("contas").size());
        assertEquals(0, saldosB.body.get("totalRealizadoCentavos").asLong());
        assertEquals(0, saldosB.body.get("totalPrevistoCentavos").asLong());

        assertEquals(204, call("DELETE", "/usuarios/conta",
            Map.of("senha", "Senha-teste-2026"), a.token).status);
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ?", Integer.class, espacoA),
            "a exclusão de conta remove os lançamentos que alimentavam o saldo");
    }

    @Test
    @DisplayName("F1-T08 — resumo no PostgreSQL: fluxos, categoria raiz, próximas contas e isolamento")
    void resumoFinanceiroNoPostgreSQL() throws Exception {
        var a = conta("Senha-teste-2026");
        assertEquals(200, call("GET", "/financas/espaco", null, a.token).status);
        long espacoA = jdbc.queryForObject("select id from espacos where dono_usuario_id = ?",
            Long.class, a.id);

        var corrente = criarComChave("/financas/contas", Map.of(
            "nome", "Corrente resumo PG", "tipo", "CORRENTE", "saldoInicialCentavos", 100000,
            "dataSaldoInicial", "2026-01-01"), a.token, UUID.randomUUID().toString());
        var antiga = criarComChave("/financas/contas", Map.of(
            "nome", "Antiga resumo PG", "tipo", "CORRENTE", "saldoInicialCentavos", 0,
            "dataSaldoInicial", "2026-01-01"), a.token, UUID.randomUUID().toString());
        assertEquals(201, corrente.status, corrente.body == null ? "" : corrente.body.toString());
        assertEquals(201, antiga.status, antiga.body == null ? "" : antiga.body.toString());
        long contaCorrente = corrente.body.get("id").asLong();
        long contaAntiga = antiga.body.get("id").asLong();

        long despesa = jdbc.queryForObject(
            "select id from categorias_financeiras where espaco_id = ? and natureza = 'DESPESA'"
                + " and categoria_pai_id is null order by id limit 1", Long.class, espacoA);
        long receita = jdbc.queryForObject(
            "select id from categorias_financeiras where espaco_id = ? and natureza = 'RECEITA'"
                + " and categoria_pai_id is null order by id limit 1", Long.class, espacoA);
        var filha = criarComChave("/financas/categorias", Map.of(
            "nome", "Filha resumo PG", "natureza", "DESPESA", "categoriaPaiId", despesa,
            "cor", "#123456"), a.token, UUID.randomUUID().toString());
        assertEquals(201, filha.status, filha.body == null ? "" : filha.body.toString());
        long filhaId = filha.body.get("id").asLong();

        assertEquals(201, criarComChave("/financas/lancamentos", Map.of(
            "tipo", "RECEITA", "descricao", "Receita resumo PG", "valorCentavos", 30000,
            "data", "2026-11-05", "pagoEm", "2026-11-05", "contaId", contaCorrente,
            "categoriaId", receita), a.token, UUID.randomUUID().toString()).status);
        assertEquals(201, criarComChave("/financas/lancamentos", Map.of(
            "tipo", "DESPESA", "descricao", "Despesa paga resumo PG", "valorCentavos", 1000,
            "data", "2026-11-20", "pagoEm", "2026-11-20", "contaId", contaCorrente,
            "categoriaId", despesa), a.token, UUID.randomUUID().toString()).status);
        assertEquals(201, criarComChave("/financas/lancamentos", Map.of(
            "tipo", "DESPESA", "descricao", "Despesa pendente resumo PG", "valorCentavos", 5000,
            "data", "2026-11-30", "contaId", contaCorrente, "categoriaId", despesa),
            a.token, UUID.randomUUID().toString()).status);
        assertEquals(201, criarComChave("/financas/lancamentos", Map.of(
            "tipo", "DESPESA", "descricao", "Despesa filha resumo PG", "valorCentavos", 3000,
            "data", "2026-11-10", "contaId", contaCorrente, "categoriaId", filhaId),
            a.token, UUID.randomUUID().toString()).status);
        assertEquals(201, criarComChave("/financas/lancamentos", Map.of(
            "tipo", "RECEITA", "descricao", "Receita curta resumo PG", "valorCentavos", 1000,
            "data", "2026-11-30", "contaId", contaCorrente, "categoriaId", receita),
            a.token, UUID.randomUUID().toString()).status);
        assertEquals(201, criarComChave("/financas/lancamentos", Map.of(
            "tipo", "DESPESA", "descricao", "Despesa de dezembro resumo PG", "valorCentavos", 2000,
            "data", "2026-12-05", "contaId", contaCorrente, "categoriaId", despesa),
            a.token, UUID.randomUUID().toString()).status);
        assertEquals(201, criarComChave("/financas/lancamentos", Map.of(
            "tipo", "RECEITA", "descricao", "Receita antiga resumo PG", "valorCentavos", 500,
            "data", "2026-11-15", "pagoEm", "2026-11-15", "contaId", contaAntiga,
            "categoriaId", receita), a.token, UUID.randomUUID().toString()).status);
        assertEquals(200, call("POST", "/financas/contas/" + contaAntiga + "/arquivar", null, a.token).status);

        var resumo = call("GET", "/financas/resumo", null, a.token);
        assertEquals(200, resumo.status, resumo.body == null ? "" : resumo.body.toString());
        assertEquals("2026-11-29", resumo.body.get("hoje").asString());
        assertEquals("2026-11-01", resumo.body.get("mesInicio").asString());
        assertEquals("2026-11-30", resumo.body.get("mesFim").asString());
        assertEquals("BRL", resumo.body.get("moeda").asString());
        assertEquals(129000, resumo.body.get("saldoTotalCentavos").asLong(),
            "100000 + 30000 - 1000; a arquivada fica fora");
        assertEquals(500, resumo.body.get("saldoArquivadasCentavos").asLong());
        assertEquals(122000, resumo.body.get("saldoPrevistoFimMesCentavos").asLong(),
            "129000 - 5000 - 3000 (pendentes até 30/11) + 1000 (receita pendente)");
        // Aritmética do fixture (competência de novembro, pagas + pendentes, sem transferência):
        // receitas = 30000 (05/11 paga) + 1000 (30/11 pendente) + 500 (15/11 paga na conta arquivada) =
        // 31500; despesas = 1000 (20/11 paga) + 5000 (30/11 pendente) + 3000 (10/11 na filha) = 9000;
        // resultado = 31500 - 9000 = 22500.
        assertEquals(31500, resumo.body.get("receitasMesCentavos").asLong());
        assertEquals(9000, resumo.body.get("despesasMesCentavos").asLong());
        assertEquals(22500, resumo.body.get("resultadoMesCentavos").asLong());

        JsonNode categorias = resumo.body.get("despesasPorCategoria");
        assertEquals(1, categorias.size(), "a filha soma na raiz e só a raiz aparece");
        assertEquals(despesa, categorias.get(0).get("categoriaId").asLong());
        assertEquals(9000, categorias.get(0).get("centavos").asLong());

        JsonNode proximas = resumo.body.get("proximasContas");
        assertEquals(3, proximas.size());
        assertEquals("2026-11-30", proximas.get(0).get("data").asString());
        assertEquals("DESPESA", proximas.get(0).get("tipo").asString());
        assertEquals(5000, proximas.get(0).get("valorCentavos").asLong());
        assertEquals("2026-11-30", proximas.get(1).get("data").asString());
        assertEquals("RECEITA", proximas.get(1).get("tipo").asString());
        assertEquals("2026-12-05", proximas.get(2).get("data").asString());
        assertEquals("DESPESA", proximas.get(2).get("tipo").asString());

        var b = conta("Senha-teste-2026");
        assertEquals(200, call("GET", "/financas/espaco", null, b.token).status);
        var resumoB = call("GET", "/financas/resumo", null, b.token);
        assertEquals(200, resumoB.status);
        assertEquals(0, resumoB.body.get("saldoTotalCentavos").asLong());
        assertEquals(0, resumoB.body.get("despesasMesCentavos").asLong());
        assertEquals(0, resumoB.body.get("despesasPorCategoria").size());
        assertEquals(0, resumoB.body.get("proximasContas").size());
    }

    @Test
    @DisplayName("D53/CA5 — duas criações concorrentes da mesma raiz no PostgreSQL: uma 201, a outra 409")
    void duasCriacoesConcorrentesDeRaizIgualNoPostgreSQL() throws Exception {
        var a = conta("Senha-teste-2026");
        assertEquals(200, call("GET", "/financas/espaco", null, a.token).status);
        long espacoId = jdbc.queryForObject("select id from espacos where dono_usuario_id = ?",
            Long.class, a.id);
        Map<String, Object> corpo = Map.of("nome", "Raiz concorrente PG", "natureza", "DESPESA");

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch inicio = new CountDownLatch(1);
        try {
            List<Future<Resultado>> futuros = new ArrayList<>();
            for (int pedido = 0; pedido < 2; pedido++) {
                futuros.add(executor.submit(() -> {
                    inicio.await(5, TimeUnit.SECONDS);
                    return criarComChave("/financas/categorias", corpo, a.token,
                        UUID.randomUUID().toString());
                }));
            }
            inicio.countDown();
            List<Resultado> resultados = new ArrayList<>();
            for (Future<Resultado> futuro : futuros) {
                resultados.add(futuro.get(30, TimeUnit.SECONDS));
            }
            List<Integer> status = new ArrayList<>();
            resultados.forEach(resultado -> status.add(resultado.status));
            Collections.sort(status);
            assertEquals(List.of(201, 409), status, "uma criação vence e a outra conflita");
            assertTrue(resultados.stream().anyMatch(resultado -> resultado.status == 409
                    && "CATEGORIA_DUPLICADA".equals(resultado.body.get("code").asString())),
                "código do conflito");
            assertEquals(1, jdbc.queryForObject(
                "select count(*) from categorias_financeiras where espaco_id = ? and nome = ?",
                Integer.class, espacoId, "Raiz concorrente PG"),
                "o índice parcial garante uma única raiz no PostgreSQL");
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void exclusaoDeContaRemoveDadosEmCascata() throws Exception {
        var a = conta("Senha-teste-2026");
        var categoria = call("POST", "/categorias?usuarioId=" + a.id,
            Map.of("nome", "Cascata", "cor", "#4F46E5"), a.token);
        long categoriaId = categoria.body.get("id").asLong();
        var tarefa = call("POST", "/tarefas?usuarioId=" + a.id,
            Map.of("titulo", "Cascata", "prioridade", "MEDIA", "status", "PENDENTE",
                "categoria", Map.of("id", categoriaId)), a.token);
        long tarefaId = tarefa.body.get("id").asLong();
        assertEquals(200, call("POST", "/habitos?usuarioId=" + a.id,
            Map.of("nome", "Cascata", "frequencia", "DIARIA", "metaSemanal", 7), a.token).status);
        assertEquals(200, call("PUT", "/produtividade/planejamento", Map.of(
            "data", "2026-11-20",
            "itens", List.of(Map.of("tarefaId", tarefaId, "ordem", 0, "minutosEstimados", 30)),
            "versao", 0), a.token).status);
        assertEquals(200, call("POST", "/produtividade/foco",
            Map.of("minutos", 25, "tarefaId", tarefaId, "data", "2026-11-20"), a.token).status);

        assertEquals(204, call("DELETE", "/usuarios/conta",
            Map.of("senha", "Senha-teste-2026"), a.token).status);

        assertEquals(0, jdbc.queryForObject(
            "select count(*) from usuarios where id = ?", Integer.class, a.id));
        for (String tabela : List.of("tarefas", "categorias", "habitos", "planejamentos",
            "sessoes_foco", "sessoes")) {
            assertEquals(0, jdbc.queryForObject(
                "select count(*) from " + tabela + " where usuario_id = ?", Integer.class, a.id),
                "dados remanescentes em " + tabela);
        }
    }

    @Test
    void espacoPessoalNasceIdempotenteComAsConstraintsDaV006() throws Exception {
        var a = conta("Senha-teste-2026");
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from espacos where dono_usuario_id = ?", Integer.class, a.id));

        var primeiro = espacoPessoal.garantirPessoal(a.id);
        var segundo = espacoPessoal.garantirPessoal(a.id);

        assertEquals(primeiro.getId(), segundo.getId(), "criação idempotente no PostgreSQL real");
        assertEquals(1, jdbc.queryForObject(
            "select count(*) from espacos where dono_usuario_id = ?", Integer.class, a.id));
        assertEquals(1, jdbc.queryForObject(
            "select count(*) from espaco_membros where espaco_id = ? and usuario_id = ?",
            Integer.class, primeiro.getId(), a.id));
        assertEquals("DONO", jdbc.queryForObject(
            "select papel from espaco_membros where espaco_id = ? and usuario_id = ?",
            String.class, primeiro.getId(), a.id));
        assertEquals("BRL", jdbc.queryForObject(
            "select moeda_padrao from espacos where id = ?", String.class, primeiro.getId()).trim());
        assertEquals(1, jdbc.queryForObject(
            "select dia_inicio_mes from espacos where id = ?", Integer.class, primeiro.getId()));

        // uk_espacos_dono_usuario: um segundo espaço do mesmo dono é recusado pelo banco.
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () -> jdbc.update(
            "insert into espacos(nome,dono_usuario_id) values ('Duplicado', ?)", a.id));
        // CHECK de papel do MODELO-DE-DADOS.
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () -> jdbc.update(
            "insert into espaco_membros(espaco_id,usuario_id,papel) values (?,?,'ADMIN')",
            primeiro.getId(), a.id));

        // A FK autorreferente das categorias é RESTRICT: a limpeza manual remove filhas e raízes antes do
        // espaço (o fluxo de exclusão de conta faz isso em ExclusaoContaFinancas).
        jdbc.update("delete from categorias_financeiras where espaco_id = ? and categoria_pai_id is not null",
            primeiro.getId());
        jdbc.update("delete from categorias_financeiras where espaco_id = ?", primeiro.getId());
        // ON DELETE CASCADE: apagar o espaço remove os vínculos.
        jdbc.update("delete from espacos where id = ?", primeiro.getId());
        assertEquals(0, jdbc.queryForObject("select count(*) from espaco_membros where espaco_id = ?",
            Integer.class, primeiro.getId()));
    }

    @Test
    void exclusaoDeContaRemoveEspacoPessoalNoPostgreSQL() throws Exception {
        var a = conta("Senha-teste-2026");
        long espacoId = espacoPessoal.garantirPessoal(a.id).getId();

        assertEquals(204, call("DELETE", "/usuarios/conta",
            Map.of("senha", "Senha-teste-2026"), a.token).status);

        assertEquals(0, jdbc.queryForObject("select count(*) from espacos where id = ?",
            Integer.class, espacoId), "espaço pessoal removido com os dados financeiros");
        assertEquals(0, jdbc.queryForObject("select count(*) from espaco_membros where usuario_id = ?",
            Integer.class, a.id), "vínculos removidos");
        assertEquals(0, jdbc.queryForObject("select count(*) from usuarios where id = ?",
            Integer.class, a.id));
    }

    @Test
    void exclusaoDeContaPreservaEspacoComOutroDonoNoPostgreSQL() throws Exception {
        var titular = conta("Senha-teste-2026");
        var outroDono = conta("Senha-teste-2026");
        long espacoId = espacoPessoal.garantirPessoal(titular.id).getId();
        jdbc.update("insert into espaco_membros(espaco_id, usuario_id, papel, criado_em) values (?,?,?, now())",
            espacoId, outroDono.id, "DONO");

        assertEquals(204, call("DELETE", "/usuarios/conta",
            Map.of("senha", "Senha-teste-2026"), titular.token).status);

        assertEquals(1, jdbc.queryForObject("select count(*) from espacos where id = ?",
            Integer.class, espacoId), "espaço de outro dono não pode ser apagado");
        assertEquals(outroDono.id, jdbc.queryForObject(
            "select dono_usuario_id from espacos where id = ?", Long.class, espacoId));
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from espaco_membros where usuario_id = ?", Integer.class, titular.id));
    }

    @Test
    @DisplayName("A1/LGPD — excluir a conta anula a autoria mas preserva trilha e lançamento no espaço transferido")
    void exclusaoDeContaPreservaTrilhaEAutoriaNoEspacoTransferido() throws Exception {
        var titular = conta("Senha-teste-2026");
        var outroDono = conta("Senha-teste-2026");
        var terceiro = conta("Senha-teste-2026");
        long espacoTitular = call("GET", "/financas/espaco", null, titular.token).body.get("id").asLong();
        long espacoTerceiro = call("GET", "/financas/espaco", null, terceiro.token).body.get("id").asLong();
        // Espaço compartilhado (F4): outro DONO sobrevive à saída do titular e a trilha fica no espaço.
        jdbc.update("insert into espaco_membros(espaco_id, usuario_id, papel, criado_em) values (?,?,?, now())",
            espacoTitular, outroDono.id, "DONO");

        var contaCriada = criarComChave("/financas/contas", Map.of(
            "nome", "Conta A1", "tipo", "CORRENTE", "saldoInicialCentavos", 0,
            "dataSaldoInicial", "2026-01-01"), titular.token, UUID.randomUUID().toString());
        assertEquals(201, contaCriada.status, contaCriada.body == null ? "" : contaCriada.body.toString());
        long contaId = contaCriada.body.get("id").asLong();
        long categoriaId = jdbc.queryForObject(
            "select id from categorias_financeiras where espaco_id = ? and natureza = 'DESPESA'"
                + " and categoria_pai_id is null order by id limit 1", Long.class, espacoTitular);
        var criado = criarComChave("/financas/lancamentos", Map.of(
            "tipo", "DESPESA", "descricao", "Almoço A1", "valorCentavos", 4290,
            "data", "2026-11-29", "pagoEm", "2026-11-29", "contaId", contaId,
            "categoriaId", categoriaId, "observacao", "Preservar"), titular.token,
            UUID.randomUUID().toString());
        assertEquals(201, criado.status, criado.body == null ? "" : criado.body.toString());
        long lancamentoId = criado.body.get("id").asLong();

        String conteudoAntes = jdbc.queryForObject(
            "select coalesce(antes::text, '') || '||' || coalesce(depois::text, '') || '||' || entidade"
                + " || '||' || operacao || '||' || entidade_id || '||' || espaco_id from auditoria_financeira"
                + " where espaco_id = ? and entidade_id = ? and operacao = 'CRIAR'",
            String.class, espacoTitular, lancamentoId);
        assertEquals(titular.id, jdbc.queryForObject(
            "select ator_usuario_id from auditoria_financeira where espaco_id = ? and entidade_id = ?"
                + " and operacao = 'CRIAR'", Long.class, espacoTitular, lancamentoId));

        assertEquals(204, call("DELETE", "/usuarios/conta",
            Map.of("senha", "Senha-teste-2026"), titular.token).status);

        // O espaço e o lançamento sobrevivem, com a autoria técnica anulada pela FK (ON DELETE SET NULL).
        assertEquals(1, jdbc.queryForObject("select count(*) from espacos where id = ?",
            Integer.class, espacoTitular), "espaço com outro DONO não é apagado");
        assertEquals(outroDono.id, jdbc.queryForObject(
            "select dono_usuario_id from espacos where id = ?", Long.class, espacoTitular));
        assertEquals("Almoço A1", jdbc.queryForObject(
            "select descricao from lancamentos where id = ?", String.class, lancamentoId));
        assertEquals(espacoTitular, jdbc.queryForObject(
            "select espaco_id from lancamentos where id = ?", Long.class, lancamentoId));
        assertNull(jdbc.queryForObject("select criado_por from lancamentos where id = ?",
            Long.class, lancamentoId), "criado_por anulado na exclusão de conta");
        assertNull(jdbc.queryForObject("select atualizado_por from lancamentos where id = ?",
            Long.class, lancamentoId), "atualizado_por anulado na exclusão de conta");

        // A trilha é preservada (o trigger aceita o ator indo a NULL) e o conteúdo não muda.
        assertEquals(1, jdbc.queryForObject(
            "select count(*) from auditoria_financeira where espaco_id = ? and entidade_id = ?",
            Integer.class, espacoTitular, lancamentoId));
        assertNull(jdbc.queryForObject(
            "select ator_usuario_id from auditoria_financeira where espaco_id = ? and entidade_id = ?"
                + " and operacao = 'CRIAR'", Long.class, espacoTitular, lancamentoId),
            "ator_usuario_id anulado, sem perder a linha de trilha");
        assertEquals(conteudoAntes, jdbc.queryForObject(
            "select coalesce(antes::text, '') || '||' || coalesce(depois::text, '') || '||' || entidade"
                + " || '||' || operacao || '||' || entidade_id || '||' || espaco_id from auditoria_financeira"
                + " where espaco_id = ? and entidade_id = ? and operacao = 'CRIAR'",
            String.class, espacoTitular, lancamentoId), "conteúdo da trilha intacto");

        // Nada vazou para o espaço do terceiro.
        assertEquals(0, jdbc.queryForObject("select count(*) from lancamentos where espaco_id = ?",
            Integer.class, espacoTerceiro));
        assertEquals(0, jdbc.queryForObject("select count(*) from auditoria_financeira where espaco_id = ?",
            Integer.class, espacoTerceiro));
    }

    @Test
    @DisplayName("F1-T06 — consulta filtrada, histórico sem PII e ação em lote no PostgreSQL real")
    void consultaFiltradaHistoricoELoteNoPostgreSQL() throws Exception {
        var a = conta("Senha-teste-2026");
        assertEquals(200, call("GET", "/financas/espaco", null, a.token).status);
        long espacoA = jdbc.queryForObject("select id from espacos where dono_usuario_id = ?",
            Long.class, a.id);

        var contaResp = criarComChave("/financas/contas", Map.of(
            "nome", "Conta F1T06 PG", "tipo", "CORRENTE", "saldoInicialCentavos", 0,
            "dataSaldoInicial", "2026-01-01"), a.token, UUID.randomUUID().toString());
        assertEquals(201, contaResp.status, contaResp.body == null ? "" : contaResp.body.toString());
        long contaId = contaResp.body.get("id").asLong();
        var raiz = criarComChave("/financas/categorias", Map.of(
            "nome", "Alimentação F1T06 PG", "natureza", "DESPESA"), a.token,
            UUID.randomUUID().toString());
        assertEquals(201, raiz.status, raiz.body == null ? "" : raiz.body.toString());
        long raizId = raiz.body.get("id").asLong();
        var filha = criarComChave("/financas/categorias", Map.of(
            "nome", "Restaurante F1T06 PG", "natureza", "DESPESA", "categoriaPaiId", raizId), a.token,
            UUID.randomUUID().toString());
        assertEquals(201, filha.status, filha.body == null ? "" : filha.body.toString());
        long filhaId = filha.body.get("id").asLong();
        var receita = criarComChave("/financas/categorias", Map.of(
            "nome", "Salário F1T06 PG", "natureza", "RECEITA"), a.token, UUID.randomUUID().toString());
        assertEquals(201, receita.status, receita.body == null ? "" : receita.body.toString());
        long receitaId = receita.body.get("id").asLong();

        var almoco = criarComChave("/financas/lancamentos", Map.of(
            "tipo", "DESPESA", "descricao", "Almoço F1T06", "valorCentavos", 4290,
            "data", "2026-11-01", "pagoEm", "2026-11-01", "contaId", contaId,
            "categoriaId", raizId, "observacao", "Restaurante"), a.token, UUID.randomUUID().toString());
        var jantar = criarComChave("/financas/lancamentos", Map.of(
            "tipo", "DESPESA", "descricao", "Jantar F1T06", "valorCentavos", 5990,
            "data", "2026-11-02", "contaId", contaId, "categoriaId", filhaId,
            "observacao", "Pizza"), a.token, UUID.randomUUID().toString());
        var salario = criarComChave("/financas/lancamentos", Map.of(
            "tipo", "RECEITA", "descricao", "Pagamento F1T06", "valorCentavos", 500000,
            "data", "2026-11-03", "contaId", contaId, "categoriaId", receitaId), a.token,
            UUID.randomUUID().toString());
        assertEquals(201, almoco.status, almoco.body == null ? "" : almoco.body.toString());
        assertEquals(201, jantar.status, jantar.body == null ? "" : jantar.body.toString());
        assertEquals(201, salario.status, salario.body == null ? "" : salario.body.toString());
        long almocoId = almoco.body.get("id").asLong();
        long jantarId = jantar.body.get("id").asLong();
        long salarioId = salario.body.get("id").asLong();

        // Paginação keyset no PostgreSQL.
        var primeira = call("GET", "/financas/lancamentos/consulta?limite=2", null, a.token);
        assertEquals(200, primeira.status, primeira.body == null ? "" : primeira.body.toString());
        assertEquals(2, primeira.body.get("itens").size());
        assertTrue(primeira.body.get("temMais").asBoolean());
        String cursor = primeira.body.get("proximoCursor").asString();
        assertEquals(salarioId, primeira.body.get("itens").get(0).get("id").asLong());
        assertEquals(jantarId, primeira.body.get("itens").get(1).get("id").asLong());
        var segunda = call("GET", "/financas/lancamentos/consulta?limite=2&cursor=" + cursor, null, a.token);
        assertEquals(200, segunda.status);
        assertEquals(1, segunda.body.get("itens").size());
        assertEquals(almocoId, segunda.body.get("itens").get(0).get("id").asLong());
        assertEquals(false, segunda.body.get("temMais").asBoolean());

        // Filtros: raiz inclui filha, texto na descrição/observação e status.
        var porRaiz = call("GET", "/financas/lancamentos/consulta?categoriaId=" + raizId, null, a.token);
        assertEquals(2, porRaiz.body.get("itens").size());
        var porTexto = call("GET", "/financas/lancamentos/consulta?texto=almo", null, a.token);
        assertEquals(almocoId, porTexto.body.get("itens").get(0).get("id").asLong());
        var pendentes = call("GET", "/financas/lancamentos/consulta?status=PENDENTE", null, a.token);
        assertEquals(2, pendentes.body.get("itens").size());

        // Histórico: a edição grava ALTERAR; a leitura não devolve IP/UA e não grava trilha.
        var edicao = call("PUT", "/financas/lancamentos/" + almocoId, Map.of(
            "tipo", "DESPESA", "descricao", "Almoço F1T06 editado", "valorCentavos", 5990,
            "data", "2026-11-01", "pagoEm", "2026-11-01", "contaId", contaId,
            "categoriaId", raizId, "observacao", "Restaurante", "versao", 0), a.token);
        assertEquals(200, edicao.status, edicao.body == null ? "" : edicao.body.toString());
        int trilhaAntes = jdbc.queryForObject(
            "select count(*) from auditoria_financeira where espaco_id = ?", Integer.class, espacoA);
        var historico = call("GET", "/financas/lancamentos/" + almocoId + "/historico?limite=2",
            null, a.token);
        assertEquals(200, historico.status, historico.body == null ? "" : historico.body.toString());
        assertEquals(2, historico.body.get("itens").size());
        var alterar = historico.body.get("itens").get(0);
        assertEquals("ALTERAR", alterar.get("operacao").asString());
        assertEquals("Almoço F1T06", alterar.get("antes").get("descricao").asString());
        assertEquals("Almoço F1T06 editado", alterar.get("depois").get("descricao").asString());
        assertEquals(a.id, alterar.get("autorUsuarioId").asLong());
        Instant.parse(alterar.get("ocorridoEm").asString());
        assertFalse(alterar.has("ip"), "IP nunca é exposto");
        assertFalse(alterar.has("userAgent"), "user-agent nunca é exposto");
        assertEquals("CRIAR", historico.body.get("itens").get(1).get("operacao").asString());
        assertEquals(trilhaAntes, jdbc.queryForObject(
            "select count(*) from auditoria_financeira where espaco_id = ?", Integer.class, espacoA),
            "a leitura do histórico não grava trilha");

        // Ação em lote no PostgreSQL: duas pernas recebem pago_em e versão na mesma transação.
        var lote = call("POST", "/financas/lancamentos/acoes-em-lote", Map.of(
            "acao", "MARCAR_PAGO", "pagoEm", "2026-11-30",
            "itens", List.of(Map.of("id", jantarId, "versao", 0),
                Map.of("id", salarioId, "versao", 0))), a.token);
        assertEquals(200, lote.status, lote.body == null ? "" : lote.body.toString());
        assertEquals(2, lote.body.get("afetados").asInt());
        assertEquals(2, jdbc.queryForObject("select count(*) from lancamentos where espaco_id = ?"
            + " and id in (?, ?) and pago_em = DATE '2026-11-30' and versao = 1", Integer.class, espacoA,
            jantarId, salarioId));
        assertEquals(2, jdbc.queryForObject("select count(*) from auditoria_financeira where espaco_id = ?"
            + " and entidade = 'LANCAMENTO_FINANCEIRO' and operacao = 'ALTERAR' and entidade_id in (?, ?)",
            Integer.class, espacoA, jantarId, salarioId));

        // B não vê A e o lote não toca em lançamento de outro espaço.
        var b = conta("Senha-teste-2026");
        assertEquals(200, call("GET", "/financas/espaco", null, b.token).status);
        long espacoB = jdbc.queryForObject("select id from espacos where dono_usuario_id = ?",
            Long.class, b.id);
        var contaB = criarComChave("/financas/contas", Map.of(
            "nome", "Conta B F1T06", "tipo", "CORRENTE", "saldoInicialCentavos", 0,
            "dataSaldoInicial", "2026-01-01"), b.token, UUID.randomUUID().toString());
        assertEquals(201, contaB.status, contaB.body == null ? "" : contaB.body.toString());
        long contaBId = contaB.body.get("id").asLong();
        long categoriaB = jdbc.queryForObject("select id from categorias_financeiras where espaco_id = ?"
            + " and natureza = 'DESPESA' and categoria_pai_id is null order by id limit 1",
            Long.class, espacoB);
        var lancamentoB = criarComChave("/financas/lancamentos", Map.of(
            "tipo", "DESPESA", "descricao", "Lançamento B F1T06", "valorCentavos", 1000,
            "data", "2026-11-01", "contaId", contaBId, "categoriaId", categoriaB), b.token,
            UUID.randomUUID().toString());
        assertEquals(201, lancamentoB.status);
        long bId = lancamentoB.body.get("id").asLong();
        var consultaB = call("GET", "/financas/lancamentos/consulta", null, b.token);
        assertEquals(1, consultaB.body.get("itens").size(), "B vê só o próprio lançamento");
        assertEquals(bId, consultaB.body.get("itens").get(0).get("id").asLong());
        var loteAlheio = call("POST", "/financas/lancamentos/acoes-em-lote", Map.of(
            "acao", "MARCAR_PAGO", "pagoEm", "2026-11-30",
            "itens", List.of(Map.of("id", bId, "versao", 0))), a.token);
        assertEquals(404, loteAlheio.status);
        assertNull(jdbc.queryForObject("select pago_em from lancamentos where id = ?", java.time.LocalDate.class,
            bId), "o lançamento de B não foi pago pelo lote de A");
    }

    @Test
    void errosDeAutenticacaoPermissaoERotaSaoProblemDetailsNoPostgreSQL() throws Exception {
        var a = conta("Senha-teste-2026");
        var b = conta("Senha-teste-2026");

        var semToken = call("GET", "/tarefas", null, null);
        assertEquals(401, semToken.status);
        String contentType = semToken.response.headers().firstValue("Content-Type").orElse("");
        assertTrue(contentType.startsWith("application/problem+json"), contentType);
        assertEquals("NAO_AUTENTICADO", semToken.body.get("code").asString());
        assertEquals("Sessão expirada. Entre novamente.", semToken.body.get("message").asString());
        assertEquals("/api/tarefas", semToken.body.get("instance").asString());

        var outroUsuario = call("GET", "/tarefas?usuarioId=" + a.id, null, b.token);
        assertEquals(403, outroUsuario.status);
        assertEquals("SEM_PERMISSAO", outroUsuario.body.get("code").asString());
        assertEquals("Acesso não permitido.", outroUsuario.body.get("message").asString());
        assertEquals("/api/tarefas", outroUsuario.body.get("instance").asString());

        var naoExiste = call("GET", "/nao-existe", null, a.token);
        assertEquals(404, naoExiste.status);
        assertEquals("NAO_ENCONTRADO", naoExiste.body.get("code").asString());
        assertEquals("Recurso não encontrado.", naoExiste.body.get("message").asString());
        assertEquals("/api/nao-existe", naoExiste.body.get("instance").asString());
    }

    @Test
    void errosDeValidacaoLoginConflitoEMidiaSaoProblemDetailsNoPostgreSQL() throws Exception {
        var a = conta("Senha-teste-2026");

        var perfil = call("PUT", "/usuarios/perfil", Map.of("nome", ""), a.token);
        assertEquals(400, perfil.status);
        assertTrue(perfil.response.headers().firstValue("Content-Type").orElse("")
            .startsWith("application/problem+json"));
        assertEquals("DADOS_INVALIDOS", perfil.body.get("code").asString());
        assertEquals("Dados inválidos", perfil.body.get("title").asString());
        assertEquals("Confira os campos informados.", perfil.body.get("message").asString());
        assertEquals("Confira os campos informados.", perfil.body.get("detail").asString());
        assertEquals("https://organizaai.evox.net.br/erros/dados-invalidos",
            perfil.body.get("type").asString());
        assertEquals("/api/usuarios/perfil", perfil.body.get("instance").asString());
        assertEquals(2, perfil.body.get("errors").size());
        assertEquals("nome", perfil.body.get("errors").get(0).get("campo").asString());

        var senhaErrada = call("POST", "/usuarios/login",
            Map.of("email", a.email, "senha", "errada"), null);
        assertEquals(401, senhaErrada.status);
        assertEquals("CREDENCIAIS_INVALIDAS", senhaErrada.body.get("code").asString());
        assertEquals("E-mail ou senha incorretos.", senhaErrada.body.get("message").asString());

        var metodo = call("DELETE", "/usuarios/perfil", null, a.token);
        assertEquals(405, metodo.status);
        assertEquals("METODO_NAO_PERMITIDO", metodo.body.get("code").asString());
        assertEquals("Método não permitido para esta rota.", metodo.body.get("message").asString());

        var midia = callComMidia("POST", "/tarefas?usuarioId=" + a.id, "texto", "text/plain", a.token);
        assertEquals(415, midia.status);
        assertEquals("MIDIA_NAO_SUPORTADA", midia.body.get("code").asString());
        assertEquals("Envie o conteúdo como application/json.", midia.body.get("message").asString());

        var duplicado = call("POST", "/usuarios",
            Map.of("nome", "DEMO Duplicado", "email", a.email, "senha", "Senha-teste-2026"), null);
        assertEquals(409, duplicado.status, "e-mail duplicado deve virar 409, não 500");
        assertEquals("CONFLITO", duplicado.body.get("code").asString());
        assertEquals("Registro duplicado ou associação inválida.",
            duplicado.body.get("message").asString());
        assertFalse(duplicado.body.toString().contains("usuarios_email_key"),
            "nome de constraint não pode vazar");
    }

    @Test
    @DisplayName("A1 — a aplicação conectada como organiza_ai_app executa o fluxo financeiro com RLS")
    void aplicacaoConectadaComoUsuarioRestritoExecutaFluxoFinanceiro() throws Exception {
        SpringApplicationBuilder construtor = new SpringApplicationBuilder(OrganizaAiBackendApplication.class)
            .profiles("postgres-it")
            .web(WebApplicationType.SERVLET);
        try (ConfigurableApplicationContext app = construtor.run(
                "--server.port=0",
                "--spring.main.banner-mode=off",
                "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                "--spring.datasource.username=" + USUARIO_APP,
                "--spring.datasource.password=" + SENHA_APP,
                "--spring.datasource.hikari.maximum-pool-size=4",
                "--spring.jpa.hibernate.ddl-auto=validate",
                "--spring.jpa.show-sql=false",
                "--app.modulos.financas.habilitado=true",
                "--app.rls.exigir-usuario-restrito=true")) {

            int portaApp = ((WebServerApplicationContext) app).getWebServer().getPort();
            JdbcTemplate jdbcApp = app.getBean(JdbcTemplate.class);
            assertEquals(USUARIO_APP, jdbcApp.queryForObject("select current_user", String.class),
                "a aplicação precisa conectar com o usuário restrito (a verificação de startup passou)");

            String email = UUID.randomUUID() + "@rls-app.invalid";
            assertEquals(200, callEm(portaApp, "POST", "/usuarios",
                Map.of("nome", "DEMO RLS App", "email", email, "senha", "Senha-rls-2026"), null).status,
                "cadastro com o usuário restrito");
            var login = callEm(portaApp, "POST", "/usuarios/login",
                Map.of("email", email, "senha", "Senha-rls-2026"), null);
            assertEquals(200, login.status);
            String token = login.body.get("token").asString();

            var espaco = callEm(portaApp, "GET", "/financas/espaco", null, token);
            assertEquals(200, espaco.status, "GET /api/financas/espaco com RLS e usuário restrito");
            long espacoId = espaco.body.get("id").asLong();
            long usuarioA = login.body.get("id").asLong();

            // Expurgo de PII (DD-03/ADR-0012) com o role restrito: a política de RLS + o grant de coluna são a
            // autoridade. O teste exercita o caminho público do job (`expurgar(corte)`); `expurgarEspaco` e
            // `espacosDoUsuario` são package-private e só existem dentro do TransactionTemplate (ADR-0012 §6).
            java.time.OffsetDateTime agora = java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC);
            java.time.OffsetDateTime corte = agora.minusMonths(7);
            java.time.OffsetDateTime antiga = corte.minusDays(1);
            long usuarioB;
            long espacoB;
            long antigaA;
            long antigaB;
            long recenteA;
            long recenteB;
            try (java.sql.Connection admin = java.sql.DriverManager.getConnection(
                    urlJdbc(), USUARIO_ADMIN, SENHA_ADMIN)) {
                usuarioB = usuario(admin, "rls-expurgo");
                espacoB = inserirEspaco(admin, "Espaço do expurgo", usuarioB);
                antigaA = inserirTrilha(admin, espacoId, usuarioA, antiga, "203.0.113.201", "Agente antigo A");
                antigaB = inserirTrilha(admin, espacoB, usuarioB, antiga, "203.0.113.202", "Agente antigo B");
                recenteA = inserirTrilha(admin, espacoId, usuarioA, agora.minusDays(1),
                    "203.0.113.203", "Agente recente A");
                recenteB = inserirTrilha(admin, espacoB, usuarioB, agora.minusDays(1),
                    "203.0.113.204", "Agente recente B");
            }

            br.com.organizaai.backend.financas.service.ExpurgoPiiAuditoriaService expurgo =
                app.getBean(br.com.organizaai.backend.financas.service.ExpurgoPiiAuditoriaService.class);
            assertTrue(expurgo.expurgar(corte) >= 2,
                "o job percorre os espaços e anonimiza a PII antiga dos dois");
            assertNull(jdbc.queryForObject("select ip from auditoria_financeira where id = ?",
                String.class, antigaA), "a linha antiga do espaço A foi anonimizada");
            assertNull(jdbc.queryForObject("select ip from auditoria_financeira where id = ?",
                String.class, antigaB), "a linha antiga do espaço B também (cada espaço no próprio contexto)");
            assertEquals("203.0.113.203", jdbc.queryForObject(
                "select ip from auditoria_financeira where id = ?", String.class, recenteA),
                "a linha recente de A mantém a PII");
            assertEquals("203.0.113.204", jdbc.queryForObject(
                "select ip from auditoria_financeira where id = ?", String.class, recenteB),
                "a linha recente de B mantém a PII");
            assertEquals("LANCAMENTO_FINANCEIRO", jdbc.queryForObject(
                "select entidade from auditoria_financeira where id = ?", String.class, antigaA),
                "o conteúdo da trilha não muda");
            assertEquals(0, expurgo.expurgar(corte), "a segunda execução é idempotente");

            // Um espaço com falha não derruba o run: o TransactionTemplate desfaz só a transação daquele espaço e
            // a contagem soma os concluídos. O wrapper falha apenas no UPDATE do espaço B.
            long novaAntigaA;
            long novaAntigaB;
            try (java.sql.Connection admin = java.sql.DriverManager.getConnection(
                    urlJdbc(), USUARIO_ADMIN, SENHA_ADMIN)) {
                novaAntigaA = inserirTrilha(admin, espacoId, usuarioA, antiga, "203.0.113.205", "Falha A");
                novaAntigaB = inserirTrilha(admin, espacoB, usuarioB, antiga, "203.0.113.206", "Falha B");
            }
            javax.sql.DataSource fonteApp = app.getBean(javax.sql.DataSource.class);
            JdbcTemplate jdbcComFalha = new JdbcTemplate(fonteApp) {
                @Override
                public int update(String sql, Object... argumentos) {
                    if (sql.contains("update auditoria_financeira") && argumentos.length > 0
                        && ((Number) argumentos[0]).longValue() == espacoB) {
                        throw new IllegalStateException("falha simulada no espaço do expurgo");
                    }
                    return super.update(sql, argumentos);
                }
            };
            var expurgoComFalha = new br.com.organizaai.backend.financas.service.ExpurgoPiiAuditoriaService(
                jdbcComFalha,
                app.getBean(br.com.organizaai.backend.financas.config.ContextoEspacoRls.class),
                app.getBean(org.springframework.transaction.PlatformTransactionManager.class));
            assertEquals(1, expurgoComFalha.expurgar(corte),
                "só o espaço que concluiu entra na contagem; o B falhou e foi desfeito");
            assertNull(jdbc.queryForObject("select ip from auditoria_financeira where id = ?",
                String.class, novaAntigaA), "o espaço sem falha foi anonimizado");
            assertEquals("203.0.113.206", jdbc.queryForObject(
                "select ip from auditoria_financeira where id = ?", String.class, novaAntigaB),
                "o espaço com falha não foi tocado (transação desfeita) e o run continuou");

            // O role restrito continua sem UPDATE de tabela: outra coluna da trilha é 42501.
            var negado = org.junit.jupiter.api.Assertions.assertThrows(
                org.springframework.dao.DataAccessException.class,
                () -> jdbcApp.update("update auditoria_financeira set entidade = 'OUTRA' where id = ?",
                    antigaA));
            assertEquals("42501", codigoSql(negado), "UPDATE de outra coluna é negado pelo privilégio/RLS");
            assertEquals("203.0.113.203", jdbc.queryForObject(
                "select ip from auditoria_financeira where id = ?", String.class, recenteA),
                "a tentativa negada não alterou nada");

            assertEquals(204, callEm(portaApp, "DELETE", "/usuarios/conta",
                Map.of("senha", "Senha-rls-2026"), token).status,
                "exclusão de conta com RLS e usuário restrito");

            assertEquals(0, jdbc.queryForObject("select count(*) from espacos where id = ?",
                Integer.class, espacoId), "espaço removido na exclusão de conta");
        }
    }

    @Test
    @DisplayName("F1-T10 — E2E/isolamento do MVP sob RLS com a aplicação conectada como organiza_ai_app")
    void fluxoE2EIsolamentoSobRlsNoPostgreSQL() throws Exception {
        SpringApplicationBuilder construtor = new SpringApplicationBuilder(OrganizaAiBackendApplication.class)
            .profiles("postgres-it")
            .web(WebApplicationType.SERVLET);
        try (ConfigurableApplicationContext app = construtor.run(
                "--server.port=0",
                "--spring.main.banner-mode=off",
                "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                "--spring.datasource.username=" + USUARIO_APP,
                "--spring.datasource.password=" + SENHA_APP,
                "--spring.datasource.hikari.maximum-pool-size=4",
                "--spring.jpa.hibernate.ddl-auto=validate",
                "--spring.jpa.show-sql=false",
                "--app.modulos.financas.habilitado=true",
                "--app.rls.exigir-usuario-restrito=true")) {
            int porta = ((WebServerApplicationContext) app).getWebServer().getPort();
            assertEquals(USUARIO_APP,
                app.getBean(JdbcTemplate.class).queryForObject("select current_user", String.class),
                "o E2E precisa rodar com o role restrito (RLS FORCE)");

            // ---------------------------------------------------------------- usuários e espaços
            String emailA = UUID.randomUUID() + "@postgres.invalid";
            assertEquals(200, callEm(porta, "POST", "/usuarios",
                Map.of("nome", "DEMO E2E RLS", "email", emailA, "senha", "Senha-e2e-2026"), null).status);
            var loginA = callEm(porta, "POST", "/usuarios/login",
                Map.of("email", emailA, "senha", "Senha-e2e-2026"), null);
            assertEquals(200, loginA.status);
            long usuarioA = loginA.body.get("id").asLong();
            String tokenA = loginA.body.get("token").asString();

            String emailB = UUID.randomUUID() + "@postgres.invalid";
            assertEquals(200, callEm(porta, "POST", "/usuarios",
                Map.of("nome", "DEMO E2E RLS B", "email", emailB, "senha", "Senha-e2e-2026"), null).status);
            var loginB = callEm(porta, "POST", "/usuarios/login",
                Map.of("email", emailB, "senha", "Senha-e2e-2026"), null);
            assertEquals(200, loginB.status);
            long usuarioB = loginB.body.get("id").asLong();
            String tokenB = loginB.body.get("token").asString();

            var espacoA = callEm(porta, "GET", "/financas/espaco", null, tokenA);
            assertEquals(200, espacoA.status, "bootstrap do espaço com o role restrito");
            long espacoIdA = espacoA.body.get("id").asLong();
            var espacoB = callEm(porta, "GET", "/financas/espaco", null, tokenB);
            assertEquals(200, espacoB.status);
            long espacoIdB = espacoB.body.get("id").asLong();
            assertNotEquals(espacoIdA, espacoIdB);

            var categoriasA = callEm(porta, "GET", "/financas/categorias", null, tokenA);
            assertEquals(36, categoriasA.body.size(), "conjunto padrão criado no primeiro acesso");
            long receitaA = categoriaRaiz(categoriasA.body, "Salário", "RECEITA");
            long despesaA = categoriaRaiz(categoriasA.body, "Moradia", "DESPESA");

            // ---------------------------------------------------------------- fluxo E2E de A
            // RN-014: as datas do fluxo são de 2020; a âncora do saldo inicial precisa ser anterior a elas,
            // senão nenhum lançamento entra no saldo e o teste contradiz a própria regra de negócio.
            var correnteA = criarComChaveEm(porta, "/financas/contas", Map.of(
                "nome", "Corrente E2E RLS", "tipo", "CORRENTE", "saldoInicialCentavos", 100000,
                "dataSaldoInicial", "2020-01-01"), tokenA, UUID.randomUUID().toString());
            var poupancaA = criarComChaveEm(porta, "/financas/contas", Map.of(
                "nome", "Poupanca E2E RLS", "tipo", "POUPANCA", "saldoInicialCentavos", 0,
                "dataSaldoInicial", "2020-01-01"), tokenA, UUID.randomUUID().toString());
            assertEquals(201, correnteA.status, String.valueOf(correnteA.body));
            assertEquals(201, poupancaA.status, String.valueOf(poupancaA.body));
            long contaCorrenteA = correnteA.body.get("id").asLong();
            long contaPoupancaA = poupancaA.body.get("id").asLong();

            var receitaLancada = criarComChaveEm(porta, "/financas/lancamentos", Map.of(
                "tipo", "RECEITA", "descricao", "Entrada E2E RLS", "valorCentavos", 30000,
                "data", "2020-01-05", "pagoEm", "2020-01-05", "contaId", contaCorrenteA,
                "categoriaId", receitaA), tokenA, UUID.randomUUID().toString());
            assertEquals(201, receitaLancada.status, String.valueOf(receitaLancada.body));
            long lancamentoA = receitaLancada.body.get("id").asLong();
            assertEquals(201, criarComChaveEm(porta, "/financas/lancamentos", Map.of(
                "tipo", "DESPESA", "descricao", "Pendente E2E RLS", "valorCentavos", 2000,
                "data", "2999-12-31", "contaId", contaCorrenteA, "categoriaId", despesaA), tokenA,
                UUID.randomUUID().toString()).status);
            var transferenciaA = criarComChaveEm(porta, "/financas/transferencias", Map.of(
                "contaOrigemId", contaCorrenteA, "contaDestinoId", contaPoupancaA, "valorCentavos", 50000,
                "data", "2020-01-10", "pagoEm", "2020-01-10", "descricao", "Reserva E2E RLS"),
                tokenA, UUID.randomUUID().toString());
            assertEquals(201, transferenciaA.status, String.valueOf(transferenciaA.body));
            String grupoA = transferenciaA.body.get("grupoId").asString();
            var ajusteA = criarComChaveEm(porta, "/financas/ajustes", Map.of(
                "direcao", "POSITIVO", "valorCentavos", 500, "data", "2020-01-20",
                "pagoEm", "2020-01-20", "contaId", contaCorrenteA, "descricao", "Ajuste E2E RLS"),
                tokenA, UUID.randomUUID().toString());
            assertEquals(201, ajusteA.status, String.valueOf(ajusteA.body));
            long lancamentoAjusteA = ajusteA.body.get("id").asLong();

            var saldosA = callEm(porta, "GET", "/financas/saldos?data=2999-12-31", null, tokenA);
            assertEquals(200, saldosA.status, String.valueOf(saldosA.body));
            assertEquals(130500, saldosA.body.get("totalRealizadoCentavos").asLong(),
                "100000 + 30000 - 50000 + 500 na corrente + 50000 na poupança");
            assertEquals(128500, saldosA.body.get("totalPrevistoCentavos").asLong(),
                "realizado - 2000 pendente de 2999 (entra no previsto da data)");
            assertEquals(80500, contaSaldo(saldosA.body, contaCorrenteA)
                .get("saldoRealizadoCentavos").asLong());
            assertEquals(78500, contaSaldo(saldosA.body, contaCorrenteA)
                .get("saldoPrevistoCentavos").asLong());

            var resumoA = callEm(porta, "GET", "/financas/resumo", null, tokenA);
            assertEquals(200, resumoA.status, String.valueOf(resumoA.body));
            assertEquals(130500, resumoA.body.get("saldoTotalCentavos").asLong(),
                "datas de 2020: o realizado de hoje é o mesmo em qualquer data da máquina");
            assertEquals(130500, resumoA.body.get("saldoPrevistoFimMesCentavos").asLong(),
                "o pendente de 2999 fica fora do previsto do fim de qualquer mês corrente");
            assertEquals(0, resumoA.body.get("saldoArquivadasCentavos").asLong());
            assertEquals(1, resumoA.body.get("proximasContas").size());
            assertEquals(2000, resumoA.body.get("proximasContas").get(0).get("valorCentavos").asLong());

            // ---------------------------------------------------------------- B com dados próprios
            var contaB = criarComChaveEm(porta, "/financas/contas", Map.of(
                "nome", "Corrente E2E RLS B", "tipo", "CORRENTE", "saldoInicialCentavos", 500,
                "dataSaldoInicial", "2020-01-01"), tokenB, UUID.randomUUID().toString());
            assertEquals(201, contaB.status, String.valueOf(contaB.body));
            long contaIdB = contaB.body.get("id").asLong();
            var categoriasB = callEm(porta, "GET", "/financas/categorias", null, tokenB);
            long despesaB = categoriaRaiz(categoriasB.body, "Moradia", "DESPESA");
            assertEquals(201, criarComChaveEm(porta, "/financas/lancamentos", Map.of(
                "tipo", "DESPESA", "descricao", "Despesa E2E RLS B", "valorCentavos", 300,
                "data", "2020-01-05", "pagoEm", "2020-01-05", "contaId", contaIdB,
                "categoriaId", despesaB), tokenB, UUID.randomUUID().toString()).status);

            var saldosB = callEm(porta, "GET", "/financas/saldos", null, tokenB);
            assertEquals(200, saldosB.status);
            assertEquals(1, saldosB.body.get("contas").size(), "B não vê as contas de A");
            assertEquals(200, saldosB.body.get("totalRealizadoCentavos").asLong());
            var resumoB = callEm(porta, "GET", "/financas/resumo", null, tokenB);
            assertEquals(200, resumoB.status);
            assertEquals(200, resumoB.body.get("saldoTotalCentavos").asLong());
            assertEquals(0, resumoB.body.get("proximasContas").size());

            // ---------------------------------------------------------------- isolamento por HTTP
            // O 404 de B sobre recurso de A precisa ser idêntico ao de id inexistente (status, code e message).
            mesmo404("GET conta", callEm(porta, "GET", "/financas/contas/" + contaCorrenteA, null, tokenB),
                callEm(porta, "GET", "/financas/contas/999999", null, tokenB));
            mesmo404("DELETE conta",
                callEm(porta, "DELETE", "/financas/contas/" + contaCorrenteA, null, tokenB),
                callEm(porta, "DELETE", "/financas/contas/999999", null, tokenB));
            mesmo404("GET lançamento",
                callEm(porta, "GET", "/financas/lancamentos/" + lancamentoA, null, tokenB),
                callEm(porta, "GET", "/financas/lancamentos/999999", null, tokenB));
            mesmo404("GET histórico",
                callEm(porta, "GET", "/financas/lancamentos/" + lancamentoA + "/historico", null, tokenB),
                callEm(porta, "GET", "/financas/lancamentos/999999/historico", null, tokenB));
            mesmo404("DELETE lançamento",
                callEm(porta, "DELETE", "/financas/lancamentos/" + lancamentoA, null, tokenB),
                callEm(porta, "DELETE", "/financas/lancamentos/999999", null, tokenB));
            mesmo404("DELETE transferência",
                callEm(porta, "DELETE", "/financas/transferencias/" + grupoA, null, tokenB),
                callEm(porta, "DELETE", "/financas/transferencias/" + UUID.randomUUID(), null, tokenB));
            mesmo404("DELETE ajuste",
                callEm(porta, "DELETE", "/financas/ajustes/" + lancamentoAjusteA, null, tokenB),
                callEm(porta, "DELETE", "/financas/ajustes/999999", null, tokenB));
            mesmo404("consulta ?contaId= de A",
                callEm(porta, "GET", "/financas/lancamentos/consulta?contaId=" + contaCorrenteA, null,
                    tokenB),
                callEm(porta, "GET", "/financas/lancamentos/consulta?contaId=999999", null, tokenB));

            // ---------------------------------------------------------------- RLS com o role restrito
            long espacoBancoA = jdbc.queryForObject("select id from espacos where dono_usuario_id = ?",
                Long.class, usuarioA);
            long espacoBancoB = jdbc.queryForObject("select id from espacos where dono_usuario_id = ?",
                Long.class, usuarioB);
            assertEquals(espacoIdA, espacoBancoA);
            assertEquals(espacoIdB, espacoBancoB);

            emTransacao(conexao -> {
                definir(conexao, "app.usuario_id", usuarioA);
                definir(conexao, "app.espaco_id", espacoBancoA);
                assertEquals(2, numero(conexao, "select count(*) from contas_financeiras"),
                    "A lê as próprias duas contas");
                assertEquals(5, numero(conexao, "select count(*) from lancamentos"),
                    "receita + despesa + 2 pernas + ajuste");
                assertEquals(0, numero(conexao,
                    "select count(*) from contas_financeiras where espaco_id = " + espacoBancoB),
                    "conta de B não é visível, mesmo com o id explícito");
                assertEquals(0, executar(conexao,
                    "update lancamentos set descricao = 'Invasão RLS' where espaco_id = " + espacoBancoB),
                    "nenhuma linha de B é alterada no contexto de A");
            });
            emTransacao(conexao -> {
                definir(conexao, "app.usuario_id", usuarioB);
                definir(conexao, "app.espaco_id", espacoBancoB);
                assertEquals(1, numero(conexao, "select count(*) from contas_financeiras"));
                assertEquals(1, numero(conexao, "select count(*) from lancamentos"));
                assertEquals(0, numero(conexao,
                    "select count(*) from lancamentos where id = " + lancamentoA),
                    "lançamento de A não é visível para B");
                assertEquals(0, numero(conexao,
                    "select count(*) from lancamentos where conta_id = " + contaCorrenteA),
                    "a soma/filtro por conta de A não enxerga linha alguma no contexto de B");
                assertEquals(0, executar(conexao,
                    "update lancamentos set descricao = 'Invasão RLS' where id = " + lancamentoA),
                    "UPDATE por id de A afeta 0 linhas no contexto de B (FORCE + política)");
            });
            assertEquals("Entrada E2E RLS", jdbc.queryForObject(
                "select descricao from lancamentos where id = ?", String.class, lancamentoA),
                "o dado de A continua intacto depois das tentativas de B");
            assertEquals(usuarioA, jdbc.queryForObject(
                "select criado_por from lancamentos where id = ?", Long.class, lancamentoA),
                "a autoria técnica amarrada ao usuário do contexto (A4)");
            assertEquals(5, jdbc.queryForObject(
                "select count(*) from lancamentos where espaco_id = ? and criado_por = ?",
                Integer.class, espacoBancoA, usuarioA),
                "as cinco linhas de A (receita, despesa, 2 pernas e ajuste) foram criadas por A");
        }
    }

    @Test
    @DisplayName("F1-T12 — carga por SQL entra sob RLS, recusa a segunda execução e a limpeza remove só o marcador")
    void cargaDeLancamentosPorSqlSobRlsNoPostgreSQL() throws Exception {
        var a = conta("Senha-teste-2026");
        assertEquals(200, call("GET", "/financas/espaco", null, a.token).status);
        long espacoA = jdbc.queryForObject("select id from espacos where dono_usuario_id = ?",
            Long.class, a.id);

        // Dado real do espaço: a limpeza da carga não pode tocar nele.
        var contaReal = criarComChave("/financas/contas", Map.of(
            "nome", "Conta real F1T12", "tipo", "CORRENTE", "saldoInicialCentavos", 0,
            "dataSaldoInicial", "2026-01-01"), a.token, UUID.randomUUID().toString());
        assertEquals(201, contaReal.status, String.valueOf(contaReal.body));
        long contaRealId = contaReal.body.get("id").asLong();
        long categoriaReal = jdbc.queryForObject(
            "select id from categorias_financeiras where espaco_id = ? and natureza = 'DESPESA'"
                + " and categoria_pai_id is null order by id limit 1", Long.class, espacoA);
        assertEquals(201, criarComChave("/financas/lancamentos", Map.of(
            "tipo", "DESPESA", "descricao", "Lançamento real F1T12", "valorCentavos", 1234,
            "data", "2026-11-01", "pagoEm", "2026-11-01", "contaId", contaRealId,
            "categoriaId", categoriaReal), a.token, UUID.randomUUID().toString()).status);

        // Guarda de ambiente (S1): sem `carga.ambiente = 'ENSAIO'` a carga falha fechada e não cria nada.
        var semAmbiente = assertThrows(java.sql.SQLException.class, () -> executarCargaSemAmbiente(
            "carga-financas.sql", Map.of("espaco_id", Long.toString(espacoA),
                "usuario_id", Long.toString(a.id), "quantidade", "10")));
        assertTrue(mensagemDoErro(semAmbiente).contains("Ambiente nao autorizado"), mensagemDoErro(semAmbiente));
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ? and starts_with(descricao, 'CARGA4.0 ')",
            Integer.class, espacoA), "sem ambiente a carga não cria linha");
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from contas_financeiras where espaco_id = ? and nome = 'CARGA4.0 Conta'",
            Integer.class, espacoA), "sem ambiente a carga não cria a conta");

        // Semeia com o mesmo arquivo e os mesmos parâmetros do comando documentado para o ensaio.
        executarCarga("carga-financas.sql", Map.of(
            "espaco_id", Long.toString(espacoA), "usuario_id", Long.toString(a.id),
            "quantidade", "10000"));

        assertEquals(10000, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ? and starts_with(descricao, 'CARGA4.0 ')",
            Integer.class, espacoA), "a carga precisa entrar inteira (10 mil, DD-06)");
        assertEquals(1, jdbc.queryForObject(
            "select count(*) from contas_financeiras where espaco_id = ? and nome = 'CARGA4.0 Conta'",
            Integer.class, espacoA));
        assertEquals(6, jdbc.queryForObject(
            "select count(*) from categorias_financeiras where espaco_id = ? and starts_with(nome, 'CARGA4.0')",
            Integer.class, espacoA));
        assertEquals(2000, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ? and starts_with(descricao, 'CARGA4.0 ')"
                + " and pago_em is null", Integer.class, espacoA), "20% pendentes");
        assertEquals(2000, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ? and starts_with(descricao, 'CARGA4.0 ')"
                + " and tipo = 'RECEITA'", Integer.class, espacoA), "20% receitas");
        assertEquals(8000, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ? and starts_with(descricao, 'CARGA4.0 ')"
                + " and tipo = 'DESPESA'", Integer.class, espacoA), "80% despesas");
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ? and starts_with(descricao, 'CARGA4.0 ')"
                + " and (conta_id is null or categoria_id is null or valor_centavos <= 0)",
            Integer.class, espacoA), "conta/categoria obrigatórias e valor positivo (RN-001)");
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from lancamentos l join categorias_financeiras c"
                + " on c.espaco_id = l.espaco_id and c.id = l.categoria_id"
                + " where l.espaco_id = ? and starts_with(l.descricao, 'CARGA4.0 ')"
                + " and c.natureza <> case when l.tipo = 'RECEITA' then 'RECEITA' else 'DESPESA' end",
            Integer.class, espacoA), "natureza da categoria compatível com o tipo (RN-071)");
        assertEquals("BRL", jdbc.queryForObject(
            "select distinct moeda from lancamentos where espaco_id = ? and starts_with(descricao, 'CARGA4.0 ')",
            String.class, espacoA), "moeda do espaço (RN-005)");
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ? and starts_with(descricao, 'CARGA4.0 ')"
                + " and (criado_por is not null or atualizado_por is not null)", Integer.class, espacoA),
            "a carga não inventa autoria técnica");
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from auditoria_financeira a where a.espaco_id = ?"
                + " and a.entidade = 'LANCAMENTO_FINANCEIRO' and a.entidade_id in"
                + " (select l.id from lancamentos l where l.espaco_id = ? and starts_with(l.descricao, 'CARGA4.0 '))",
            Integer.class, espacoA, espacoA), "carga por SQL não grava trilha (a trilha é do serviço)");

        // RLS fail closed: sem `set_config` na transação, o INSERT direto como organiza_ai_app é recusado (42501).
        var semContexto = assertThrows(java.sql.SQLException.class, () -> {
            try (java.sql.Connection conexao = java.sql.DriverManager.getConnection(
                    urlJdbc(), USUARIO_APP, SENHA_APP);
                 java.sql.Statement comando = conexao.createStatement()) {
                comando.executeUpdate("insert into lancamentos(espaco_id, tipo, descricao, valor_centavos,"
                    + " moeda, data, conta_id, categoria_id) values (" + espacoA + ", 'DESPESA',"
                    + " 'Sem contexto', 100, 'BRL', DATE '2026-01-01', " + contaRealId + ", "
                    + categoriaReal + ")");
            }
        });
        assertEquals("42501", codigoSql(semContexto), mensagemDoErro(semContexto));
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ? and descricao = 'Sem contexto'",
            Integer.class, espacoA), "a linha recusada não pode existir");

        long contaCarga = jdbc.queryForObject(
            "select id from contas_financeiras where espaco_id = ? and nome = 'CARGA4.0 Conta'",
            Long.class, espacoA);

        // As rotas principais consomem a carga com os valores das regras (RN-010/011/014/060).
        var consulta = call("GET", "/financas/lancamentos/consulta?texto=CARGA4.0&limite=50", null, a.token);
        assertEquals(200, consulta.status, String.valueOf(consulta.body));
        assertEquals(50, consulta.body.get("itens").size());
        assertTrue(consulta.body.get("temMais").asBoolean());
        for (JsonNode item : consulta.body.get("itens")) {
            assertTrue(item.get("descricao").asString().startsWith("CARGA4.0 #"),
                "a busca só pode devolver a carga: " + item.get("descricao").asString());
        }

        var saldosSemData = call("GET", "/financas/saldos", null, a.token);
        assertEquals(200, saldosSemData.status, String.valueOf(saldosSemData.body));
        String hoje = saldosSemData.body.get("hoje").asString();
        var saldos = call("GET", "/financas/saldos?data=" + hoje, null, a.token);
        assertEquals(200, saldos.status, String.valueOf(saldos.body));
        java.sql.Date dia = java.sql.Date.valueOf(hoje);
        long realizado = jdbc.queryForObject(
            "select coalesce(sum(case when tipo = 'RECEITA' then valor_centavos else -valor_centavos end), 0)"
                + " from lancamentos where espaco_id = ? and conta_id = ? and pago_em is not null"
                + " and pago_em >= DATE '2000-01-01' and pago_em <= ? and data >= DATE '2000-01-01'",
            Long.class, espacoA, contaCarga, dia);
        long pendentes = jdbc.queryForObject(
            "select coalesce(sum(case when tipo = 'RECEITA' then valor_centavos else -valor_centavos end), 0)"
                + " from lancamentos where espaco_id = ? and conta_id = ? and pago_em is null"
                + " and data >= DATE '2000-01-01' and data <= ?",
            Long.class, espacoA, contaCarga, dia);
        JsonNode linha = contaSaldo(saldos.body, contaCarga);
        assertEquals(realizado, linha.get("saldoRealizadoCentavos").asLong(),
            "realizado da carga (RN-010/RN-014)");
        assertEquals(realizado + pendentes, linha.get("saldoPrevistoCentavos").asLong(),
            "previsto ancorado no realizado de hoje (RN-011)");

        var resumo = call("GET", "/financas/resumo", null, a.token);
        assertEquals(200, resumo.status, String.valueOf(resumo.body));
        long somaDasRaizes = 0;
        for (JsonNode categoria : resumo.body.get("despesasPorCategoria")) {
            somaDasRaizes += categoria.get("centavos").asLong();
        }
        assertFalse(resumo.body.get("despesasPorCategoria").isEmpty(),
            "a carga precisa alimentar o agrupamento do resumo");
        assertEquals(resumo.body.get("despesasMesCentavos").asLong(), somaDasRaizes,
            "RN-060: a soma das raízes é igual às despesas do mês");

        // Segunda execução: recusa sem gravar (a carga é um dado de volume controlado, não uma semente idempotente).
        var repetida = assertThrows(java.sql.SQLException.class, () -> executarCarga("carga-financas.sql",
            Map.of("espaco_id", Long.toString(espacoA), "usuario_id", Long.toString(a.id),
                "quantidade", "10")));
        assertTrue(mensagemDoErro(repetida).contains("Ja existe carga"), mensagemDoErro(repetida));
        assertEquals(10000, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ? and starts_with(descricao, 'CARGA4.0 ')",
            Integer.class, espacoA), "a tentativa recusada não gravou nada");

        // Dono errado: falha fechado antes de qualquer INSERT, com as 10.000 linhas ainda presentes.
        var b = conta("Senha-teste-2026");
        assertEquals(200, call("GET", "/financas/espaco", null, b.token).status);
        long espacoB = jdbc.queryForObject("select id from espacos where dono_usuario_id = ?",
            Long.class, b.id);
        var donoErrado = assertThrows(java.sql.SQLException.class, () -> executarCarga("carga-financas.sql",
            Map.of("espaco_id", Long.toString(espacoA), "usuario_id", Long.toString(b.id),
                "quantidade", "10")));
        assertTrue(mensagemDoErro(donoErrado).contains("nao pertencente"), mensagemDoErro(donoErrado));
        assertEquals(10000, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ? and starts_with(descricao, 'CARGA4.0 ')",
            Integer.class, espacoA), "nada foi gravado nem removido com o dono errado");

        // Espaço de outro dono com o mesmo marcador: a limpeza de A não pode tocar nele.
        try (java.sql.Connection admin = java.sql.DriverManager.getConnection(
                urlJdbc(), USUARIO_ADMIN, SENHA_ADMIN)) {
            long contaB = inserirConta(admin, espacoB, "Conta B F1T12");
            long categoriaB = inserirCategoria(admin, espacoB, null, "Categoria B F1T12", "DESPESA");
            inserirLancamento(admin, espacoB, contaB, categoriaB, "CARGA4.0 #alheio");
        }

        // Guarda de ambiente na limpeza (S1): sem a variável nada é removido.
        var limpezaSemAmbiente = assertThrows(java.sql.SQLException.class, () -> executarCargaSemAmbiente(
            "carga-financas-limpar.sql", Map.of("espaco_id", Long.toString(espacoA),
                "usuario_id", Long.toString(a.id))));
        assertTrue(mensagemDoErro(limpezaSemAmbiente).contains("Ambiente nao autorizado"),
            mensagemDoErro(limpezaSemAmbiente));
        assertEquals(10000, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ? and starts_with(descricao, 'CARGA4.0 ')",
            Integer.class, espacoA), "sem ambiente a limpeza não remove nada");

        // Limpeza: só o marcador do espaço em contexto; o lançamento real e o de B ficam.
        executarCarga("carga-financas-limpar.sql", Map.of(
            "espaco_id", Long.toString(espacoA), "usuario_id", Long.toString(a.id)));
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ? and starts_with(descricao, 'CARGA4.0 ')",
            Integer.class, espacoA));
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from contas_financeiras where espaco_id = ? and nome = 'CARGA4.0 Conta'",
            Integer.class, espacoA), "a conta da carga sai depois dos lançamentos");
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from categorias_financeiras where espaco_id = ? and starts_with(nome, 'CARGA4.0')",
            Integer.class, espacoA), "as categorias da carga saem depois dos lançamentos");
        assertEquals(1, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ? and descricao = 'Lançamento real F1T12'",
            Integer.class, espacoA), "o lançamento real do espaço não é tocado");
        assertEquals(1, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ? and descricao = 'CARGA4.0 #alheio'",
            Integer.class, espacoB), "a carga de outro espaço não é removida");

        // S10: raiz `CARGA4.0` com filha não é apagada (a FK do pai é RESTRICT e abortaria a limpeza inteira).
        executarCarga("carga-financas.sql", Map.of(
            "espaco_id", Long.toString(espacoA), "usuario_id", Long.toString(a.id),
            "quantidade", "10"));
        long raizMoradia = jdbc.queryForObject(
            "select id from categorias_financeiras where espaco_id = ? and categoria_pai_id is null"
                + " and nome = 'CARGA4.0 Moradia'", Long.class, espacoA);
        long filhaMoradia;
        try (java.sql.Connection admin = java.sql.DriverManager.getConnection(
                urlJdbc(), USUARIO_ADMIN, SENHA_ADMIN)) {
            filhaMoradia = inserirCategoria(admin, espacoA, raizMoradia, "Filha S10", "DESPESA");
        }
        executarCarga("carga-financas-limpar.sql", Map.of(
            "espaco_id", Long.toString(espacoA), "usuario_id", Long.toString(a.id)));
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ? and starts_with(descricao, 'CARGA4.0 ')",
            Integer.class, espacoA), "a carga pequena sai inteira");
        assertEquals(1, jdbc.queryForObject(
            "select count(*) from categorias_financeiras where espaco_id = ? and starts_with(nome, 'CARGA4.0')",
            Integer.class, espacoA), "a raiz com filha permanece");
        assertEquals(1, jdbc.queryForObject(
            "select count(*) from categorias_financeiras where espaco_id = ? and nome = 'Filha S10'",
            Integer.class, espacoA), "a filha permanece");
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from categorias_financeiras where espaco_id = ? and starts_with(nome, 'CARGA4.0')"
                + " and nome <> 'CARGA4.0 Moradia'", Integer.class, espacoA),
            "as outras raízes da carga foram removidas");
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from contas_financeiras where espaco_id = ? and nome = 'CARGA4.0 Conta'",
            Integer.class, espacoA), "a conta da carga sai mesmo com a raiz remanescente");
        jdbc.update("delete from categorias_financeiras where id = ?", filhaMoradia);
        jdbc.update("delete from categorias_financeiras where id = ?", raizMoradia);
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from categorias_financeiras where espaco_id = ? and starts_with(nome, 'CARGA4.0')",
            Integer.class, espacoA), "o cenário S10 foi limpo manualmente");

        // Segunda limpeza: idempotente e sem tocar em nada.
        executarCarga("carga-financas-limpar.sql", Map.of(
            "espaco_id", Long.toString(espacoA), "usuario_id", Long.toString(a.id)));
        assertEquals(1, jdbc.queryForObject(
            "select count(*) from lancamentos where espaco_id = ?", Integer.class, espacoA));
    }

    /**
     * Executa um script de `scripts/` como o comando documentado para o ensaio (`psql -c "SET carga.ambiente =
     * 'ENSAIO'" -v ... -f`). O único recurso do psql usado nos arquivos é `:'parametro'`, substituído aqui pelo
     * literal; o teste guarda que os arquivos são SQL puro (sem meta-comando) e que os parâmetros só têm dígitos.
     */
    void executarCarga(String arquivo, Map<String, String> parametros) throws Exception {
        executarCargaEm(arquivo, parametros, true);
    }

    /** Sem a guarda de ambiente (`S1`): prova que o script falha fechado antes de escrever/remover. */
    void executarCargaSemAmbiente(String arquivo, Map<String, String> parametros) throws Exception {
        executarCargaEm(arquivo, parametros, false);
    }

    private void executarCargaEm(String arquivo, Map<String, String> parametros, boolean definirAmbiente)
        throws Exception {
        String sql = textoDoScript(arquivo);
        for (Map.Entry<String, String> parametro : parametros.entrySet()) {
            String valor = parametro.getValue();
            assertTrue(valor.matches("[0-9]{1,19}"), "parâmetro de carga inválido: " + valor);
            sql = sql.replace(":'" + parametro.getKey() + "'", "'" + valor + "'");
        }
        for (String linhaDoArquivo : sql.lines().toList()) {
            assertFalse(linhaDoArquivo.startsWith("\\"),
                "script de carga não pode ter meta-comando psql: " + linhaDoArquivo);
        }
        // Comentários podem citar o recurso do psql; a checagem vale para o SQL executável.
        String sqlExecutavel = sql.lines()
            .filter(linha -> !linha.trim().startsWith("--"))
            .reduce("", (texto, linha) -> texto + linha + "\n");
        assertFalse(sqlExecutavel.contains(":'"), "parâmetro psql não substituído em " + arquivo);
        // O arquivo tem várias instruções (BEGIN/SET/DO/INSERT/SELECT/COMMIT): o protocolo simples do PostgreSQL
        // aceita a string inteira, como o psql faz. A conexão é só deste helper.
        String url = urlJdbc() + (urlJdbc().contains("?") ? "&" : "?") + "preferQueryMode=simple";
        try (java.sql.Connection conexao = java.sql.DriverManager.getConnection(
                url, USUARIO_APP, SENHA_APP);
             java.sql.Statement comando = conexao.createStatement()) {
            conexao.setAutoCommit(true);
            if (definirAmbiente) {
                comando.execute("SET carga.ambiente = 'ENSAIO'");
            }
            comando.execute(sql);
        }
    }

    /** Conteúdo de `scripts/<arquivo>` a partir de `backend/` (Maven) ou da raiz do repositório. */
    static String textoDoScript(String arquivo) throws Exception {
        for (Path base : List.of(Path.of("..", "scripts"), Path.of("scripts"))) {
            Path caminho = base.resolve(arquivo);
            if (Files.isRegularFile(caminho)) {
                return Files.readString(caminho);
            }
        }
        throw new IllegalStateException("script ausente: scripts/" + arquivo);
    }

    /** Mensagens da cadeia de causas (o driver embrulha o erro do servidor). */
    static String mensagemDoErro(Throwable falha) {
        StringBuilder mensagens = new StringBuilder();
        for (Throwable causa = falha; causa != null && causa != causa.getCause(); causa = causa.getCause()) {
            if (causa.getMessage() != null) {
                mensagens.append(causa.getMessage()).append(" | ");
            }
        }
        return mensagens.toString();
    }

    /** 404 de recurso de outro espaço idêntico ao de id inexistente, na porta da aplicação secundária. */
    static void mesmo404(String contexto, Resultado alheio, Resultado inexistente) {
        assertEquals(404, alheio.status, contexto + ": " + alheio.body);
        assertEquals(404, inexistente.status, contexto + " (referência): " + inexistente.body);
        assertEquals("NAO_ENCONTRADO", alheio.body.get("code").asString(), contexto);
        assertEquals(inexistente.body.get("code").asString(), alheio.body.get("code").asString(), contexto);
        assertEquals(inexistente.body.get("message").asString(), alheio.body.get("message").asString(),
            contexto + " — o 404 não pode revelar que o recurso existe em outro espaço");
        assertFalse(alheio.body.toString().contains("Corrente E2E RLS"), contexto);
        assertFalse(alheio.body.toString().contains("Entrada E2E RLS"), contexto);
        assertFalse(alheio.body.toString().contains("Reserva E2E RLS"), contexto);
        assertFalse(alheio.body.toString().contains("Ajuste E2E RLS"), contexto);
    }

    /** Criação financeira na porta explícita (aplicação secundária) com o `Idempotency-Key` obrigatório. */
    Resultado criarComChaveEm(int porta, String path, Object body, String token, String chave)
        throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + porta + "/api" + path))
            .header("Content-Type", "application/json")
            .header("Authorization", "Bearer " + token)
            .header("Idempotency-Key", chave)
            .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body))).build();
        var response = client.send(request, HttpResponse.BodyHandlers.ofString());
        return new Resultado(response.statusCode(),
            response.body() == null || response.body().isBlank() ? null : json.readTree(response.body()),
            response);
    }

    /** Raiz padrão pelo nome e natureza na lista de categorias (ex.: Salário/RECEITA, Moradia/DESPESA). */
    static long categoriaRaiz(JsonNode lista, String nome, String natureza) {
        for (JsonNode categoria : lista) {
            JsonNode pai = categoria.get("categoriaPaiId");
            if (nome.equals(categoria.get("nome").asString())
                && natureza.equals(categoria.get("natureza").asString())
                && (pai == null || pai.isNull())) {
                return categoria.get("id").asLong();
            }
        }
        throw new AssertionError("categoria raiz '" + nome + "/" + natureza + "' ausente: " + lista);
    }

    Resultado callComMidia(String method, String path, String corpo, String contentType, String token)
        throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api" + path))
            .header("Content-Type", contentType);
        if (token != null) builder.header("Authorization", "Bearer " + token);
        var response = client.send(builder.method(method, HttpRequest.BodyPublishers.ofString(corpo)).build(),
            HttpResponse.BodyHandlers.ofString());
        return new Resultado(response.statusCode(),
            response.body() == null || response.body().isBlank() ? null : json.readTree(response.body()),
            response);
    }

    private static MountableFile script(String relative) {
        return MountableFile.forHostPath(DATABASE.resolve(relative).toAbsolutePath());
    }

    /** Script de papéis de teste (cria `organiza_ai_app` antes da V007). Só existe no container do teste. */
    private static MountableFile papeis() {
        return recurso("00-papeis-teste.sql");
    }

    /** Privilégios do usuário da aplicação nas tabelas de Tarefas/conta/Admin (espelha o runbook). */
    private static MountableFile privilegios() {
        return recurso("08-privilegios-teste.sql");
    }

    private static MountableFile recurso(String nome) {
        Path relativo = Path.of("src", "test", "resources", "rls", nome);
        if (Files.isRegularFile(relativo)) {
            return MountableFile.forHostPath(relativo.toAbsolutePath());
        }
        return MountableFile.forHostPath(Path.of("backend").resolve(relativo).toAbsolutePath());
    }

    /** Resolve ../database tanto rodando de `backend/` quanto da raiz do repositório. */
    private static Path scriptDir() {
        Path backendLocal = Path.of("..", "database").normalize();
        if (Files.isDirectory(backendLocal)) return backendLocal;
        Path rootLocal = Path.of("database");
        if (Files.isDirectory(rootLocal)) return rootLocal;
        throw new IllegalStateException("diretório database/ não encontrado a partir de " +
            Path.of("").toAbsolutePath());
    }
}
