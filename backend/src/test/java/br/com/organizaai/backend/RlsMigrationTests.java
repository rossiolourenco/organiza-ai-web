package br.com.organizaai.backend;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F0-T06 — guarda estática da V007 (RF-01..RF-05, CA9), sem Docker.
 *
 * <p>A migration de RLS é só PostgreSQL: o H2 não a aplica (não implementa RLS/GRANT de role) e sem Docker não
 * há como executá-la na suíte rápida. Este teste lê o arquivo e reprova se alguém remover `ENABLE`/`FORCE`, uma
 * política, o `WITH CHECK`, a variável de sessão, o `GRANT` mínimo ou introduzir DDL destrutivo. É o mesmo
 * padrão do {@code EspacoMapeamentoTests} para o DDL da V006 e cobre as correções de RBAC dentro do tenant
 * (dono-only na exclusão, marca de transferência de posse, `usuario_id` no INSERT de vínculo).</p>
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

    /** Trecho de cada `CREATE POLICY`, sem os comandos seguintes. */
    static Map<String, String> politicas(String ddl) {
        Map<String, String> politicas = new HashMap<>();
        String[] partes = ddl.split("CREATE POLICY ");
        for (int i = 1; i < partes.length; i++) {
            String parte = partes[i];
            int fimNome = parte.indexOf(" ON ");
            String nome = parte.substring(0, fimNome).trim();
            int fim = menor(parte.indexOf("DROP POLICY"), parte.indexOf("DO $$"));
            politicas.put(nome, fim < 0 ? parte : parte.substring(0, fim));
        }
        return politicas;
    }

    static int menor(int a, int b) {
        if (a < 0) return b;
        if (b < 0) return a;
        return Math.min(a, b);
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
        Map<String, String> politicas = politicas(ddl);
        for (String tabela : new String[] {"ESPACOS", "ESPACO_MEMBROS"}) {
            for (String operacao : new String[] {"LEITURA", "INSERCAO", "ALTERACAO", "EXCLUSAO"}) {
                String nome = tabela + "_" + operacao;
                assertTrue(politicas.containsKey(nome), "falta a política " + nome);
                assertTrue(ddl.contains("DROP POLICY IF EXISTS " + nome + " ON " + tabela),
                    "falta recriar " + nome);
            }
        }
    }

    @Test
    @DisplayName("RF-03/CA5 — espacos por dono (sem espaco_membros, sem recursão) e transferência marcada")
    void politicasDeEspacos() throws IOException {
        Map<String, String> politicas = politicas(sql());

        String leitura = politicas.get("ESPACOS_LEITURA");
        assertTrue(leitura.contains("DONO_USUARIO_ID = NULLIF(CURRENT_SETTING('APP.USUARIO_ID', TRUE), '')::BIGINT"),
            "leitura do próprio espaço pelo usuário do contexto");
        assertFalse(leitura.contains("ESPACO_MEMBROS"),
            "espacos não pode consultar espaco_membros: a política de espaco_membros consulta espacos");
        assertFalse(leitura.contains("APP.ESPACO_ID"),
            "espacos não pode ser lido só pelo app.espaco_id: contexto alheio revelaria outra pessoa");

        assertTrue(politicas.get("ESPACOS_INSERCAO")
            .contains("FOR INSERT WITH CHECK ( DONO_USUARIO_ID = NULLIF(CURRENT_SETTING('APP.USUARIO_ID', TRUE), '')::BIGINT )"));

        String alteracao = politicas.get("ESPACOS_ALTERACAO");
        assertTrue(alteracao.contains("FOR UPDATE USING ( DONO_USUARIO_ID"),
            "só o dono atual pode atualizar (USING dono)");
        assertTrue(alteracao.contains("WITH CHECK"),
            "a troca de dono precisa do WITH CHECK");
        assertTrue(alteracao.contains("ID = NULLIF(CURRENT_SETTING('APP.TRANSFERENCIA_POSSE', TRUE), '')::BIGINT"),
            "a troca de dono só é aceita com a marca app.transferencia_posse");

        String exclusao = politicas.get("ESPACOS_EXCLUSAO");
        assertTrue(exclusao.contains("FOR DELETE USING ( DONO_USUARIO_ID"),
            "somente o dono apaga o espaço");
        assertFalse(exclusao.contains("EXISTS") || exclusao.contains("ESPACO_MEMBROS"),
            "membro não pode apagar o espaço de outra pessoa");
    }

    @Test
    @DisplayName("RF-04/CA6 — vínculo só no próprio usuário, espaço em contexto e espaço do dono")
    void politicasDeMembros() throws IOException {
        Map<String, String> politicas = politicas(sql());

        String insercao = politicas.get("ESPACO_MEMBROS_INSERCAO");
        assertTrue(insercao.contains("ESPACO_ID = NULLIF(CURRENT_SETTING('APP.ESPACO_ID', TRUE), '')::BIGINT"),
            "escrita só no espaço em contexto");
        assertTrue(insercao.contains("AND USUARIO_ID = NULLIF(CURRENT_SETTING('APP.USUARIO_ID', TRUE), '')::BIGINT"),
            "vínculo só para o próprio usuário (sem auto-vínculo em nome de outro)");
        assertTrue(insercao.contains("SELECT 1 FROM ESPACOS E"),
            "vínculo só em espaço do qual o usuário é dono");

        String leitura = politicas.get("ESPACO_MEMBROS_LEITURA");
        assertTrue(leitura.contains("USUARIO_ID = NULLIF(CURRENT_SETTING('APP.USUARIO_ID', TRUE), '')::BIGINT"),
            "'meus espaços' é resolvido pelo usuario_id do contexto");
        assertTrue(leitura.contains("SELECT 1 FROM ESPACOS E"),
            "ler membros de um espaço exige ser o dono dele");

        String exclusao = politicas.get("ESPACO_MEMBROS_EXCLUSAO");
        assertTrue(exclusao.contains("USUARIO_ID = NULLIF(CURRENT_SETTING('APP.USUARIO_ID', TRUE), '')::BIGINT"),
            "o titular remove os próprios vínculos na exclusão de conta");
        assertTrue(exclusao.contains("SELECT 1 FROM ESPACOS E"));
    }

    @Test
    @DisplayName("RF-05/CA9 — GRANT mínimo ao usuário da aplicação e nada de DDL/destrutivo")
    void privilegiosMinimosSemDestrutivo() throws IOException {
        String ddl = sql();

        assertTrue(ddl.contains("GRANT SELECT, INSERT, UPDATE, DELETE ON ESPACOS TO ORGANIZA_AI_APP"),
            "espacos precisa de UPDATE para a transferência de posse da exclusão de conta");
        assertTrue(ddl.contains("GRANT SELECT, INSERT, DELETE ON ESPACO_MEMBROS TO ORGANIZA_AI_APP"),
            "espaco_membros sem UPDATE: troca de papel na Fase 4 terá mecanismo próprio");
        assertFalse(ddl.contains("UPDATE ON ESPACO_MEMBROS"), "nenhum UPDATE em espaco_membros");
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
