package br.com.organizaai.backend;

import br.com.organizaai.backend.financas.config.ContextoEspacoRls;
import br.com.organizaai.backend.financas.model.Espaco;
import br.com.organizaai.backend.financas.model.PapelEspaco;
import br.com.organizaai.backend.financas.repository.EspacoRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.jdbc.Sql;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;

/**
 * F0-T05 — exclusão de conta em espaço compartilhado (RC-06, CA9): o titular sai, a posse passa para o outro
 * {@code DONO} e os demais vínculos permanecem. Hoje não há API de compartilhamento; o cenário da Fase 4 é
 * montado direto no banco para provar a regra escrita no ADR-0005.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
    "spring.datasource.url=jdbc:h2:mem:espaco_exclusao;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=true"
})
@ActiveProfiles("local")
@Sql(scripts = "/financas/v008-h2.sql")
class ExclusaoContaEspacoTests {

    @Value("${local.server.port}")
    int port;

    final HttpClient client = HttpClient.newHttpClient();
    final JsonMapper json = JsonMapper.builder().build();

    @Autowired
    JdbcTemplate jdbc;

    @MockitoSpyBean
    ContextoEspacoRls contextoRls;

    @MockitoSpyBean
    EspacoRepository espacos;

    record Resultado(int status, JsonNode body) {
    }

    record Conta(long id, String token) {
    }

    Resultado call(String method, String path, Object body, String token) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api" + path))
            .header("Content-Type", "application/json");
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        var publisher = body == null ? HttpRequest.BodyPublishers.noBody()
            : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body));
        var response = client.send(builder.method(method, publisher).build(),
            HttpResponse.BodyHandlers.ofString());
        return new Resultado(response.statusCode(),
            response.body() == null || response.body().isBlank() ? null : json.readTree(response.body()));
    }

    Conta conta() throws Exception {
        String email = UUID.randomUUID() + "@demo.invalid";
        assertEquals(200, call("POST", "/usuarios",
            Map.of("nome", "DEMO Espaço", "email", email, "senha", "Senha-atual-2026"), null).status);
        var login = call("POST", "/usuarios/login",
            Map.of("email", email, "senha", "Senha-atual-2026"), null);
        assertEquals(200, login.status);
        return new Conta(login.body.get("id").asLong(), login.body.get("token").asString());
    }

    void membro(long espacoId, long usuarioId, PapelEspaco papel, OffsetDateTime criadoEm) {
        jdbc.update("insert into espaco_membros(espaco_id, usuario_id, papel, criado_em) values (?,?,?,?)",
            espacoId, usuarioId, papel.name(), criadoEm);
    }

    @Test
    @DisplayName("RF-07/CA9 — espaço com dois DONO fica com o mais antigo e o titular sai; LEITOR permanece")
    void espacoCompartilhadoTransferePosse() throws Exception {
        var titular = conta();
        var outroDono = conta();
        var leitor = conta();
        long espacoId = call("GET", "/financas/espaco", null, titular.token).body.get("id").asLong();

        // Fase 4: outro DONO mais recente e um LEITOR no mesmo espaço.
        membro(espacoId, leitor.id, PapelEspaco.LEITOR, OffsetDateTime.now());
        membro(espacoId, outroDono.id, PapelEspaco.DONO, OffsetDateTime.now().plusSeconds(1));

        var exclusao = call("DELETE", "/usuarios/conta", Map.of("senha", "Senha-atual-2026"), titular.token);

        assertEquals(204, exclusao.status);
        assertEquals(1, jdbc.queryForObject("select count(*) from espacos where id = ?",
            Integer.class, espacoId), "o espaço do outro dono não pode ser apagado");
        assertEquals(outroDono.id, jdbc.queryForObject(
            "select dono_usuario_id from espacos where id = ?", Long.class, espacoId),
            "posse transferida para o DONO mais antigo");
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from espaco_membros where espaco_id = ? and usuario_id = ?",
            Integer.class, espacoId, titular.id), "vínculo do titular removido");
        assertEquals("DONO", jdbc.queryForObject(
            "select papel from espaco_membros where espaco_id = ? and usuario_id = ?",
            String.class, espacoId, outroDono.id));
        assertEquals("LEITOR", jdbc.queryForObject(
            "select papel from espaco_membros where espaco_id = ? and usuario_id = ?",
            String.class, espacoId, leitor.id), "os demais membros continuam");
        assertEquals(0, jdbc.queryForObject("select count(*) from usuarios where id = ?",
            Integer.class, titular.id));

        // RLS (F0-T06): o fluxo define o usuário e o espaço antes de ler/transferir/apagar, e a transferência
        // de posse usa a marca do próprio espaço (B3).
        verify(contextoRls, atLeastOnce()).definirUsuario(titular.id);
        verify(contextoRls, atLeastOnce()).definirEspaco(espacoId);
        verify(contextoRls, atLeastOnce()).definirTransferenciaDePosse(espacoId);

        // O espaço transferido continua acessível para o novo dono.
        assertEquals(200, call("GET", "/financas/espaco", null, outroDono.token).status);
    }

    @Test
    @DisplayName("A1/LGPD — trilha do espaço transferido sobrevive com ator nulo (FK ON DELETE SET NULL)")
    void trilhaDoEspacoTransferidoSobreviveComAtorNulo() throws Exception {
        var titular = conta();
        var outroDono = conta();
        long espacoId = call("GET", "/financas/espaco", null, titular.token).body.get("id").asLong();
        membro(espacoId, outroDono.id, PapelEspaco.DONO, OffsetDateTime.now().plusSeconds(1));
        jdbc.update("insert into auditoria_financeira(espaco_id, ator_usuario_id, entidade, entidade_id,"
                + " operacao, antes, depois) values (?,?,?,?,?,?,?)",
            espacoId, titular.id, "LANCAMENTO_FINANCEIRO", 42L, "CRIAR", null,
            "{\"descricao\":\"Almoço preservado\"}");

        assertEquals(204, call("DELETE", "/usuarios/conta",
            Map.of("senha", "Senha-atual-2026"), titular.token).status);

        assertEquals(1, jdbc.queryForObject("select count(*) from auditoria_financeira where espaco_id = ?",
            Integer.class, espacoId), "a trilha do espaço que sobrevive não é apagada");
        assertNull(jdbc.queryForObject("select ator_usuario_id from auditoria_financeira where espaco_id = ?",
            Long.class, espacoId), "a FK anula o ator em vez de abortar a exclusão da conta");
        assertEquals("{\"descricao\":\"Almoço preservado\"}", jdbc.queryForObject(
            "select depois from auditoria_financeira where espaco_id = ?", String.class, espacoId),
            "o conteúdo da trilha fica intacto");
    }

    @Test
    @DisplayName("M1/RC-06 — a transferência de posse é gravada imediatamente, com a marca do próprio espaço")
    void transferenciaDePosseGravaImediatamente() throws Exception {
        var titular = conta();
        var outroDono = conta();
        long espacoId = call("GET", "/financas/espaco", null, titular.token).body.get("id").asLong();
        membro(espacoId, outroDono.id, PapelEspaco.DONO, OffsetDateTime.now().plusSeconds(1));

        assertEquals(204, call("DELETE", "/usuarios/conta",
            Map.of("senha", "Senha-atual-2026"), titular.token).status);

        // Limite do H2: não há RLS e `uk_espacos_dono_usuario` impede dois espaços do mesmo titular hoje, então o
        // cenário "dois espaços no laço" (um transferido, outro apagado) só existe na Fase 4 — esse cenário e o
        // efeito da política (marca certa/errada) estão em PostgresRlsIsolationTests. Aqui fica a correção do M1:
        // a transferência é flushada logo depois de definir a marca do próprio espaço (saveAndFlush), e não no
        // flush final do método — que faria o WITH CHECK falhar quando houver mais de um espaço.
        InOrder ordem = inOrder(contextoRls, espacos);
        ordem.verify(contextoRls).definirEspaco(espacoId);
        ordem.verify(contextoRls).definirTransferenciaDePosse(espacoId);
        ordem.verify(espacos).saveAndFlush(any(Espaco.class));
    }

    @Test
    @DisplayName("RC-06 — espaço próprio apagado, espaço alheio preservado no mesmo fluxo")
    void exclusaoCombinaEspacoProprioEEspacoAlheio() throws Exception {
        var titular = conta();
        var outroDono = conta();
        var leitor = conta();
        long espacoDoTitular = call("GET", "/financas/espaco", null, titular.token).body.get("id").asLong();
        long espacoDoOutro = call("GET", "/financas/espaco", null, outroDono.token).body.get("id").asLong();
        // O titular também é LEITOR no espaço do outro dono.
        membro(espacoDoOutro, titular.id, PapelEspaco.LEITOR, OffsetDateTime.now());
        membro(espacoDoOutro, leitor.id, PapelEspaco.LEITOR, OffsetDateTime.now().plusSeconds(1));

        assertEquals(204, call("DELETE", "/usuarios/conta",
            Map.of("senha", "Senha-atual-2026"), titular.token).status);

        assertEquals(0, jdbc.queryForObject("select count(*) from espacos where id = ?",
            Integer.class, espacoDoTitular), "espaço próprio removido");
        assertEquals(1, jdbc.queryForObject("select count(*) from espacos where id = ?",
            Integer.class, espacoDoOutro), "espaço alheio preservado");
        assertEquals(0, jdbc.queryForObject(
            "select count(*) from espaco_membros where usuario_id = ?", Integer.class, titular.id),
            "titular fora de todos os espaços");
        assertEquals("LEITOR", jdbc.queryForObject(
            "select papel from espaco_membros where espaco_id = ? and usuario_id = ?",
            String.class, espacoDoOutro, leitor.id));
    }
}
