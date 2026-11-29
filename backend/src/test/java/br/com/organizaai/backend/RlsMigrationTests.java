package br.com.organizaai.backend;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F0-T06 — guarda estática da V007 (RF-01..RF-05, CA9), sem Docker.
 *
 * <p>A migration de RLS é só PostgreSQL: o H2 não a aplica (não implementa RLS/GRANT de role) e sem Docker não
 * há como executá-la na suíte rápida. Este teste lê o arquivo e reprova se alguém remover `ENABLE`/`FORCE`, uma
 * política, o `WITH CHECK`, a variável de sessão, o `GRANT` mínimo ou introduzir DDL destrutivo. É o mesmo
 * padrão do {@code EspacoMapeamentoTests} para o DDL da V006.</p>
 */
class RlsMigrationTests {

    private static final Path V007 = Path.of("..", "database", "migrations", "V007__financas_rls.sql");

    /** SQL sem comentários de linha, com espaços normalizados e em maiúsculas. */
    static String sql() throws IOException {
        assertTrue(Files.isRegularFile(V007), "migration ausente: " + V007.toAbsolutePath());
        return Files.readString(V007, StandardCharsets.UTF_8)
            .replaceAll("(?m)--.*$", " ")
            .replaceAll("\\s+", " ")
            .toUpperCase(Locale.ROOT);
    }

    static int ocorrencias(String texto, String trecho) {
        int total = 0;
        for (int posicao = texto.indexOf(trecho); posicao >= 0; posicao = texto.indexOf(trecho, posicao + 1)) {
            total++;
        }
        return total;
    }

    @Test
    @DisplayName("RF-02/CA1 — ENABLE e FORCE ROW LEVEL SECURITY nas duas tabelas")
    void habilitaEForcaRls() throws IOException {
        String ddl = sql();

        assertEquals(2, ocorrencias(ddl, "ENABLE ROW LEVEL SECURITY"), "ENABLE em espacos e espaco_membros");
        assertEquals(2, ocorrencias(ddl, "FORCE ROW LEVEL SECURITY"), "FORCE em espacos e espaco_membros");
        assertTrue(ddl.contains("ALTER TABLE ESPACOS ENABLE ROW LEVEL SECURITY"));
        assertTrue(ddl.contains("ALTER TABLE ESPACOS FORCE ROW LEVEL SECURITY"));
        assertTrue(ddl.contains("ALTER TABLE ESPACO_MEMBROS ENABLE ROW LEVEL SECURITY"));
        assertTrue(ddl.contains("ALTER TABLE ESPACO_MEMBROS FORCE ROW LEVEL SECURITY"));
    }

    @Test
    @DisplayName("RF-01/CA1 — quatro políticas por tabela, recriadas de forma idempotente")
    void politicasIdempotentes() throws IOException {
        String ddl = sql();

        assertEquals(8, ocorrencias(ddl, "CREATE POLICY"), "SELECT/INSERT/UPDATE/DELETE em duas tabelas");
        assertEquals(8, ocorrencias(ddl, "DROP POLICY IF EXISTS"),
            "cada CREATE POLICY precisa do DROP idempotente antes");
        for (String tabela : new String[] {"ESPACOS", "ESPACO_MEMBROS"}) {
            for (String operacao : new String[] {"LEITURA", "INSERCAO", "ALTERACAO", "EXCLUSAO"}) {
                assertTrue(ddl.contains("DROP POLICY IF EXISTS " + tabela + "_" + operacao + " ON " + tabela),
                    "falta recriar " + tabela + "_" + operacao);
                assertTrue(ddl.contains("CREATE POLICY " + tabela + "_" + operacao + " ON " + tabela),
                    "falta a política " + tabela + "_" + operacao);
            }
        }
    }

    @Test
    @DisplayName("RF-03/CA5 — bootstrap de espacos por app.usuario_id; o espaço alheio não é lido pelo contexto")
    void bootstrapDeEspacos() throws IOException {
        String ddl = sql();
        int inicioPoliticasDeMembros = ddl.indexOf("CREATE POLICY ESPACO_MEMBROS_LEITURA");
        assertTrue(inicioPoliticasDeMembros > 0, "políticas de espaco_membros ausentes");
        String politicasDeEspacos = ddl.substring(0, inicioPoliticasDeMembros);

        assertTrue(ddl.contains("DONO_USUARIO_ID = NULLIF(CURRENT_SETTING('APP.USUARIO_ID', TRUE), '')::BIGINT"),
            "leitura/inserção do próprio espaço pelo usuário do contexto");
        assertTrue(politicasDeEspacos.contains("SELECT 1 FROM ESPACO_MEMBROS M WHERE M.ESPACO_ID = ESPACOS.ID"),
            "leitura de espacos também por associação (espaço compartilhado da Fase 4)");
        assertTrue(politicasDeEspacos.contains("DONO_USUARIO_ID = NULLIF(CURRENT_SETTING('APP.USUARIO_ID', TRUE), '')::BIGINT"));
        assertFalse(politicasDeEspacos.contains("ID = NULLIF(CURRENT_SETTING('APP.ESPACO_ID', TRUE), '')::BIGINT"),
            "espacos não pode ser lido só pelo app.espaco_id: contexto alheio revelaria outra pessoa");
        assertTrue(ddl.contains("CREATE POLICY ESPACOS_INSERCAO ON ESPACOS FOR INSERT WITH CHECK"),
            "espacos_insercao com WITH CHECK");
    }

    @Test
    @DisplayName("RF-04/CA6 — espaco_membros lê por espaco e por usuário e escreve só no espaço em contexto")
    void membros() throws IOException {
        String ddl = sql();

        assertTrue(ddl.contains("ESPACO_ID = NULLIF(CURRENT_SETTING('APP.ESPACO_ID', TRUE), '')::BIGINT"));
        assertTrue(ddl.contains("USUARIO_ID = NULLIF(CURRENT_SETTING('APP.USUARIO_ID', TRUE), '')::BIGINT"),
            "'meus espaços' é resolvido pelo usuario_id do contexto");
        assertTrue(ddl.contains("CREATE POLICY ESPACO_MEMBROS_INSERCAO ON ESPACO_MEMBROS FOR INSERT WITH CHECK"),
            "escrita de vínculo só no espaço em contexto");
        assertTrue(ddl.contains("CREATE POLICY ESPACO_MEMBROS_ALTERACAO ON ESPACO_MEMBROS FOR UPDATE USING"));
    }

    @Test
    @DisplayName("RF-05/CA9 — GRANT mínimo ao usuário da aplicação e nada de DDL/destrutivo")
    void privilegiosMinimosSemDestrutivo() throws IOException {
        String ddl = sql();

        assertTrue(ddl.contains("GRANT SELECT, INSERT, UPDATE, DELETE ON ESPACOS, ESPACO_MEMBROS TO ORGANIZA_AI_APP"),
            "DML mínimo nas tabelas do espaço");
        assertTrue(ddl.contains("GRANT USAGE, SELECT ON SEQUENCE ESPACOS_ID_SEQ TO ORGANIZA_AI_APP"),
            "USAGE/SELECT na sequence de espacos (BIGSERIAL)");
        assertTrue(ddl.contains("IF EXISTS (SELECT 1 FROM PG_ROLES WHERE ROLNAME = 'ORGANIZA_AI_APP')"),
            "o GRANT só roda quando o role existe (DBA cria no runbook)");

        assertFalse(ddl.contains("GRANT ALL"), "nada de GRANT ALL");
        assertFalse(ddl.contains("TRUNCATE"), "nada de TRUNCATE");
        assertFalse(ddl.contains("DROP TABLE"), "migration aditiva: sem DROP TABLE");
        assertFalse(ddl.contains("DROP COLUMN"), "migration aditiva: sem DROP COLUMN");
        assertFalse(ddl.contains("ALTER COLUMN"), "migration aditiva: sem ALTER COLUMN");
        assertFalse(ddl.contains("BYPASSRLS"), "a migration não concede bypass de RLS");
        assertFalse(ddl.contains("SUPERUSER"), "a migration não cria/altera superusuário");
        assertFalse(ddl.contains("CREATE ROLE"), "role é criado pelo DBA, não pela migration");
        assertFalse(ddl.contains("ALTER ROLE"), "role é criado pelo DBA, não pela migration");
    }
}
