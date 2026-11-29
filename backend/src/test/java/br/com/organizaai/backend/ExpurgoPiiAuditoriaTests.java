package br.com.organizaai.backend;

import br.com.organizaai.backend.financas.service.EspacoPessoalService;
import br.com.organizaai.backend.financas.service.ExpurgoPiiAuditoriaService;
import br.com.organizaai.backend.model.Usuario;
import br.com.organizaai.backend.repository.UsuarioRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * F1-T03/DD-03/ADR-0012 — expurgo de IP/UA da trilha após 6 meses, sem alterar o resto do registro.
 *
 * <p>Prova o comportamento do serviço no H2 (o H2 não tem RLS/GRANT): linha com 7 meses tem as duas colunas de
 * PII anuladas, linha recente e linha recente de outro espaço permanecem, o conteúdo (`entidade`, `antes`,
 * `depois`) não muda e a segunda execução é no-op. A política de RLS/GRANT de coluna que impede alterar outra
 * coisa ou linha recente é provada no {@code PostgresIntegrationTests}.</p>
 */
@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:expurgo_pii;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
    "spring.jpa.show-sql=false",
    "app.modulos.financas.habilitado=false"
})
@ActiveProfiles("local")
@Sql(scripts = "/financas/v008-h2.sql")
class ExpurgoPiiAuditoriaTests {

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    UsuarioRepository usuarios;

    @Autowired
    EspacoPessoalService espacos;

    @Autowired
    ExpurgoPiiAuditoriaService expurgo;

    long usuario(String nome) {
        Usuario usuario = new Usuario();
        usuario.setNome(nome);
        usuario.setEmail(UUID.randomUUID() + "@pii.invalid");
        usuario.setSenha("hash-de-teste");
        return usuarios.save(usuario).getId();
    }

    void auditar(long espacoId, long usuarioId, OffsetDateTime ocorridoEm, String ip, String userAgent) {
        jdbc.update("""
            insert into auditoria_financeira
                (espaco_id, ator_usuario_id, ocorrido_em, ip, user_agent, entidade, entidade_id, operacao,
                 antes, depois)
            values (?, ?, ?, ?, ?, 'LANCAMENTO_FINANCEIRO', 1, 'CRIAR', ?, ?)
            """, espacoId, usuarioId, ocorridoEm, ip, userAgent, "{\"descricao\":\"antiga\"}",
            "{\"descricao\":\"depois\"}");
    }

    @Test
    @DisplayName("DD-03/CA13 — anonimiza só IP/UA com mais de 6 meses, preserva o conteúdo e é idempotente")
    void expurgaSomentePiiAntiga() {
        long usuarioA = usuario("PII A");
        long usuarioB = usuario("PII B");
        long espacoA = espacos.garantirPessoal(usuarioA).getId();
        long espacoB = espacos.garantirPessoal(usuarioB).getId();
        OffsetDateTime agora = OffsetDateTime.now(ZoneOffset.UTC);
        OffsetDateTime antiga = agora.minusMonths(7);
        OffsetDateTime recente = agora.minusDays(1);

        auditar(espacoA, usuarioA, antiga, "203.0.113.10", "Agente antigo A");
        auditar(espacoB, usuarioB, antiga, "203.0.113.20", "Agente antigo B");
        auditar(espacoA, usuarioA, recente, "203.0.113.30", "Agente recente A");
        auditar(espacoB, usuarioB, recente, "203.0.113.40", "Agente recente B");
        assertEquals(4, jdbc.queryForObject("select count(*) from auditoria_financeira", Integer.class));

        int anonimizadas = expurgo.expurgar();

        assertEquals(2, anonimizadas, "as duas linhas antigas (de espaços diferentes) são anonimizadas");
        assertEquals(4, jdbc.queryForObject("select count(*) from auditoria_financeira", Integer.class),
            "o expurgo não apaga linha da trilha");
        assertEquals(2, jdbc.queryForObject(
            "select count(*) from auditoria_financeira where ip is null and user_agent is null",
            Integer.class));
        assertEquals(2, jdbc.queryForObject(
            "select count(*) from auditoria_financeira where ip is not null and user_agent is not null",
            Integer.class), "linha recente mantém a PII");
        assertNull(jdbc.queryForObject(
            "select ip from auditoria_financeira where ocorrido_em < ? and espaco_id = ?",
            String.class, agora.minusMonths(6), espacoA));
        assertEquals("Agente recente A", jdbc.queryForObject(
            "select user_agent from auditoria_financeira where espaco_id = ? and ocorrido_em > ?",
            String.class, espacoA, agora.minusMonths(6)));
        assertEquals("LANCAMENTO_FINANCEIRO", jdbc.queryForObject(
            "select entidade from auditoria_financeira where ocorrido_em < ? and espaco_id = ?",
            String.class, agora.minusMonths(6), espacoA), "o conteúdo da trilha não muda");
        assertEquals("{\"descricao\":\"antiga\"}", jdbc.queryForObject(
            "select antes from auditoria_financeira where ocorrido_em < ? and espaco_id = ?",
            String.class, agora.minusMonths(6), espacoA));
        assertEquals(0, expurgo.expurgar(), "a segunda execução não encontra PII antiga");
    }

    @Test
    @DisplayName("DD-03/ADR-0012 — corte futuro é recusado e nada é anonimizado")
    void corteFuturoEhRecusado() {
        long usuarioA = usuario("PII Corte");
        long espacoA = espacos.garantirPessoal(usuarioA).getId();
        OffsetDateTime agora = OffsetDateTime.now(ZoneOffset.UTC);
        auditar(espacoA, usuarioA, agora.minusMonths(7), "203.0.113.50", "Agente do corte");

        assertThrows(IllegalArgumentException.class, () -> expurgo.expurgar(agora));
        assertThrows(IllegalArgumentException.class,
            () -> expurgo.expurgar(agora.minusMonths(6).plusDays(1)));
        // `expurgarEspaco` é package-private (a fronteira é o TransactionTemplate): o corte inválido é provado
        // no caminho público e a validação interna dele fica em ExpurgoPiiAuditoriaServiceTests.
        assertThrows(IllegalArgumentException.class,
            () -> expurgo.expurgar(agora.plusYears(1)));

        assertEquals(1, jdbc.queryForObject(
            "select count(*) from auditoria_financeira where espaco_id = ? and ip is not null",
            Integer.class, espacoA), "corte inválido não antecipa a anonimização");
        assertEquals(1, expurgo.expurgar(agora.minusMonths(6).minusDays(1)),
            "o corte válido (mais de 6 meses) anonimiza a linha antiga");
    }
}
