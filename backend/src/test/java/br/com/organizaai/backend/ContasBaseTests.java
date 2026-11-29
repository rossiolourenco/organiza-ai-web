package br.com.organizaai.backend;

import br.com.organizaai.backend.financas.config.VerificacaoUsuarioRls;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T01 — guarda estática da {@code V009__financas_contas.sql}, sem Docker.
 *
 * <p>A primeira tabela de negócio do módulo nasce com as garantias que não podem regredir em silêncio: colunas do
 * modelo, CHECK do tipo, RLS {@code ENABLE}/{@code FORCE}, políticas por {@code app.espaco_id}, privilégios
 * mínimos, índice começando por {@code espaco_id}, nada destrutivo e presença na lista única da verificação de
 * startup e no initdb do {@code PostgresIntegrationTests}. O comportamento em PostgreSQL é provado no gate
 * {@code --postgres}; aqui ficam as guardas que rodam no gate rápido.</p>
 */
class ContasBaseTests {

    private static final Path V009 = Path.of("..", "database", "migrations", "V009__financas_contas.sql");
    private static final Path POSTGRES = Path.of("src", "test", "java", "br", "com", "organizaai", "backend",
        "PostgresIntegrationTests.java");
    private static final Path README = Path.of("..", "database", "migrations", "README.md");

    private static final Pattern TABELA = Pattern.compile(
        "CREATE\\s+TABLE\\s+(?:IF\\s+NOT\\s+EXISTS\\s+)?([a-zA-Z_][a-zA-Z0-9_]*)\\s*\\((.*?)\\)\\s*;",
        Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private static final Pattern POLITICA = Pattern.compile(
        "CREATE\\s+POLICY\\s+([a-zA-Z_][a-zA-Z0-9_]*)\\s+ON\\s+contas_financeiras",
        Pattern.CASE_INSENSITIVE);

    static String ler(Path arquivo) throws IOException {
        assertTrue(Files.isRegularFile(arquivo), "arquivo ausente: " + arquivo.toAbsolutePath());
        return Files.readString(arquivo, StandardCharsets.UTF_8);
    }

    static String sql() throws IOException {
        return ler(V009)
            .replaceAll("(?m)--.*$", " ")
            .replaceAll("\\s+", " ")
            .toUpperCase(Locale.ROOT);
    }

    @Test
    @DisplayName("RC-01 — a V009 cria uma tabela com as colunas do MODELO-DE-DADOS")
    void tabelaEColunas() throws IOException {
        String ddl = sql();
        Matcher tabela = TABELA.matcher(ddl);
        assertTrue(tabela.find(), "CREATE TABLE ausente na V009");
        assertEquals("CONTAS_FINANCEIRAS", tabela.group(1).toUpperCase(Locale.ROOT));
        assertFalse(tabela.find(), "a V009 cria exatamente uma tabela");

        for (String coluna : new String[] {"ID BIGSERIAL PRIMARY KEY", "ESPACO_ID BIGINT NOT NULL",
            "NOME VARCHAR(80) NOT NULL", "TIPO VARCHAR(20) NOT NULL",
            "SALDO_INICIAL_CENTAVOS BIGINT NOT NULL", "DATA_SALDO_INICIAL DATE NOT NULL",
            "MOEDA CHAR(3) NOT NULL DEFAULT 'BRL'", "COR VARCHAR(7)", "ICONE VARCHAR(40)",
            "ARQUIVADO_EM TIMESTAMP WITH TIME ZONE", "CRIADO_EM TIMESTAMP WITH TIME ZONE NOT NULL",
            "ATUALIZADO_EM TIMESTAMP WITH TIME ZONE NOT NULL", "VERSAO INTEGER NOT NULL DEFAULT 0"}) {
            assertTrue(ddl.contains(coluna), "contas_financeiras: falta " + coluna);
        }
        assertTrue(ddl.contains("CHECK (TIPO IN ('CORRENTE', 'POUPANCA', 'CARTEIRA', 'INVESTIMENTO', 'OUTRA'))"),
            "CHECK do tipo da conta");
        assertTrue(ddl.contains("REFERENCES ESPACOS(ID) ON DELETE CASCADE"),
            "a conta sai com o espaço na exclusão de conta");
        assertTrue(ddl.contains("IDX_CONTAS_FINANCEIRAS_ESPACO ON CONTAS_FINANCEIRAS(ESPACO_ID, ARQUIVADO_EM, NOME)"),
            "índice começa por espaco_id");
    }

    @Test
    @DisplayName("RF-02/ADR-0006 — RLS ENABLE/FORCE e quatro políticas filtradas por app.espaco_id")
    void rlsComPoliticasPorEspaco() throws IOException {
        String ddl = sql();

        assertTrue(ddl.contains("ALTER TABLE CONTAS_FINANCEIRAS ENABLE ROW LEVEL SECURITY"));
        assertTrue(ddl.contains("ALTER TABLE CONTAS_FINANCEIRAS FORCE ROW LEVEL SECURITY"),
            "FORCE alcança o dono da tabela");
        assertEquals(4, ocorrencias(ddl, "CREATE POLICY"), "SELECT/INSERT/UPDATE/DELETE");
        assertEquals(4, ocorrencias(ddl, "DROP POLICY IF EXISTS"), "recriação idempotente");

        Map<String, String> politicas = politicas(ddl);
        for (String nome : new String[] {"CONTAS_FINANCEIRAS_LEITURA", "CONTAS_FINANCEIRAS_INSERCAO",
            "CONTAS_FINANCEIRAS_ALTERACAO", "CONTAS_FINANCEIRAS_EXCLUSAO"}) {
            assertTrue(politicas.containsKey(nome), "falta a política " + nome);
        }
        String variavel = "ESPACO_ID = NULLIF(CURRENT_SETTING('APP.ESPACO_ID', TRUE), '')::BIGINT";
        for (Map.Entry<String, String> politica : politicas.entrySet()) {
            assertTrue(politica.getValue().contains(variavel),
                "a política " + politica.getKey() + " precisa filtrar por app.espaco_id");
        }
        assertTrue(politicas.get("CONTAS_FINANCEIRAS_INSERCAO").contains("WITH CHECK"));
        assertTrue(politicas.get("CONTAS_FINANCEIRAS_ALTERACAO").contains("WITH CHECK"));
    }

    @Test
    @DisplayName("RF-02 — privilégios mínimos e nenhum DDL destrutivo")
    void privilegiosMinimosENadaDestrutivo() throws IOException {
        String ddl = sql();

        assertTrue(ddl.contains(
            "GRANT SELECT, INSERT, UPDATE, DELETE ON CONTAS_FINANCEIRAS TO ORGANIZA_AI_APP"));
        assertTrue(ddl.contains("REVOKE TRUNCATE ON CONTAS_FINANCEIRAS FROM ORGANIZA_AI_APP"),
            "TRUNCATE não passa pela RLS");
        assertTrue(ddl.contains(
            "GRANT USAGE, SELECT ON SEQUENCE CONTAS_FINANCEIRAS_ID_SEQ TO ORGANIZA_AI_APP"));
        assertTrue(ddl.contains("GRANT SELECT ON CONTAS_FINANCEIRAS TO ORGANIZA_AI_BACKUP"));
        assertTrue(ddl.contains("IF EXISTS (SELECT 1 FROM PG_ROLES WHERE ROLNAME = 'ORGANIZA_AI_APP')"),
            "os GRANTs só rodam quando o role existe");
        assertFalse(ddl.contains("GRANT ALL"));
        assertFalse(ddl.contains("BYPASSRLS"));
        assertFalse(ddl.contains("CREATE ROLE"));
        assertFalse(ddl.contains("DROP TABLE"));
        assertFalse(ddl.contains("DROP COLUMN"));
        assertFalse(ddl.contains("ALTER COLUMN"));
        assertFalse(ddl.contains("ALTER TABLE ESPACOS"), "não altera as tabelas das F0-T05/F0-T06");
        assertFalse(ddl.contains("ALTER TABLE ESPACO_MEMBROS"));
        assertFalse(ddl.contains("TRUNCATE TABLE"));
    }

    @Test
    @DisplayName("RF-14 — tabela nova na lista de startup, no initdb do PostgreSQL e no runbook")
    void tabelaCobertaPelaVerificacaoEDeploy() throws IOException {
        assertTrue(VerificacaoUsuarioRls.TABELAS_FINANCEIRAS.contains("contas_financeiras"),
            "a verificação de startup precisa cobrir a tabela nova");

        String initdb = ler(POSTGRES);
        assertTrue(initdb.contains("migrations/V009__financas_contas.sql"),
            "o initdb do PostgresIntegrationTests precisa aplicar a V009");
        assertTrue(initdb.contains("11-privilegios.sql"),
            "os privilégios do role têm de rodar depois da V009");

        String readme = ler(README);
        assertTrue(readme.contains("V009__financas_contas.sql"), "o runbook de migrations cita a V009?");
    }

    // ---------------------------------------------------------------- apoio

    static int ocorrencias(String texto, String trecho) {
        int total = 0;
        for (int posicao = texto.indexOf(trecho); posicao >= 0; posicao = texto.indexOf(trecho, posicao + 1)) {
            total++;
        }
        return total;
    }

    /** Trecho de cada {@code CREATE POLICY}, sem os comandos seguintes. */
    static Map<String, String> politicas(String ddl) {
        Map<String, String> politicas = new HashMap<>();
        String[] partes = ddl.split("CREATE POLICY ");
        for (int i = 1; i < partes.length; i++) {
            String parte = partes[i];
            String nome = parte.substring(0, parte.indexOf(" ON ")).trim();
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
}
