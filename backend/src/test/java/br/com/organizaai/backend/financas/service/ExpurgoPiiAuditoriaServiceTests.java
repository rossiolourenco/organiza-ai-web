package br.com.organizaai.backend.financas.service;

import br.com.organizaai.backend.financas.config.ContextoEspacoRls;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T03/DD-03/ADR-0012 — unidade do expurgo de PII: um espaço por transação, falha isolada por espaço e corte
 * nunca futuro. O comportamento real de banco/política está em {@code ExpurgoPiiAuditoriaTests} (H2) e
 * {@code PostgresIntegrationTests} (PostgreSQL, role restrita).
 */
class ExpurgoPiiAuditoriaServiceTests {

    /** Espaço 10 do usuário 1 e espaços 20/30 do usuário 2; o espaço 30 falha no UPDATE. */
    private static final Map<Long, List<Long>> ESPACOS = Map.of(1L, List.of(10L), 2L, List.of(20L, 30L));

    private final List<String> chamadas = new ArrayList<>();

    /** JdbcTemplate sem banco: lista usuários/espaços e simula o UPDATE de cada espaço. */
    private final JdbcTemplate jdbc = new JdbcTemplate() {
        @Override
        @SuppressWarnings("unchecked")
        public <T> List<T> queryForList(String sql, Class<T> tipo) {
            chamadas.add("usuarios");
            return (List<T>) List.of(1L, 2L);
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> List<T> queryForList(String sql, Class<T> tipo, Object... argumentos) {
            long usuarioId = (Long) argumentos[0];
            chamadas.add("espacos:" + usuarioId);
            return (List<T>) ESPACOS.get(usuarioId);
        }

        @Override
        public int update(String sql, Object... argumentos) {
            long espacoId = (Long) argumentos[0];
            chamadas.add("expurgo:" + espacoId);
            if (espacoId == 30L) {
                throw new IllegalStateException("falha simulada em um espaço");
            }
            return espacoId == 10L ? 2 : 1;
        }
    };

    /** Contexto de RLS sem banco: o teste unitário não valida transação/associação (isso é do H2/PG). */
    private final ContextoEspacoRls contexto = new ContextoEspacoRls(null) {
        @Override
        public void definirUsuario(Long usuarioId) {
            chamadas.add("usuario:" + usuarioId);
        }

        @Override
        public void definirEspaco(Long espacoId) {
            chamadas.add("espaco:" + espacoId);
        }
    };

    private final ExpurgoPiiAuditoriaService expurgo =
        new ExpurgoPiiAuditoriaService(jdbc, contexto, new TransacaoFalsa());

    @Test
    @DisplayName("DD-03 — um espaço com problema não aborta o run; a contagem soma os espaços concluídos")
    void falhaEmUmEspacoNaoAbortaORun() {
        int anonimizadas = expurgo.expurgar(OffsetDateTime.now(ZoneOffset.UTC).minusMonths(7));

        assertEquals(3, anonimizadas, "espaço 10 (2 linhas) + espaço 20 (1 linha); o 30 falhou");
        assertEquals(List.of("usuarios", "usuario:1", "espacos:1", "usuario:1", "espaco:10", "expurgo:10",
            "usuario:2", "espacos:2", "usuario:2", "espaco:20", "expurgo:20",
            "usuario:2", "espaco:30", "expurgo:30"),
            chamadas, "cada espaço tem a própria transação e o contexto é reaplicado");
    }

    @Test
    @DisplayName("DD-03 — corte nulo ou posterior a agora - 6 meses é recusado antes de qualquer UPDATE")
    void corteFuturoEhRecusado() {
        assertThrows(IllegalArgumentException.class, () -> expurgo.expurgar(null));
        assertThrows(IllegalArgumentException.class,
            () -> expurgo.expurgar(OffsetDateTime.now(ZoneOffset.UTC)));
        assertThrows(IllegalArgumentException.class,
            () -> expurgo.expurgar(OffsetDateTime.now(ZoneOffset.UTC).minusMonths(6).plusDays(1)));
        assertThrows(IllegalArgumentException.class,
            () -> expurgo.expurgarEspaco(1L, 10L, OffsetDateTime.now(ZoneOffset.UTC).plusYears(1)));
        assertTrue(chamadas.isEmpty(), "nenhuma leitura/escrita acontece com corte inválido");
    }

    @Test
    @DisplayName("DD-03 — um espaço sem PII antiga não quebra a contagem")
    void nenhumaLinhaEncontradaEhZero() {
        JdbcTemplate semLinhas = new JdbcTemplate() {
            @Override
            @SuppressWarnings("unchecked")
            public <T> List<T> queryForList(String sql, Class<T> tipo) {
                return (List<T>) List.of(9L);
            }

            @Override
            @SuppressWarnings("unchecked")
            public <T> List<T> queryForList(String sql, Class<T> tipo, Object... argumentos) {
                return (List<T>) List.of(99L);
            }

            @Override
            public int update(String sql, Object... argumentos) {
                return 0;
            }
        };
        ExpurgoPiiAuditoriaService semPii = new ExpurgoPiiAuditoriaService(semLinhas, contexto, new TransacaoFalsa());

        assertEquals(0, semPii.expurgar(OffsetDateTime.now(ZoneOffset.UTC).minusMonths(7)));
    }

    @Test
    @DisplayName("DD-03 — o expurgo de um espaço valida o corte e usa o contexto do dono")
    void expurgarEspacoUsaOContexto() {
        chamadas.clear();

        assertEquals(2, expurgo.expurgarEspaco(1L, 10L, OffsetDateTime.now(ZoneOffset.UTC).minusMonths(7)));

        assertEquals(List.of("usuario:1", "espaco:10", "expurgo:10"), chamadas);
    }
}
