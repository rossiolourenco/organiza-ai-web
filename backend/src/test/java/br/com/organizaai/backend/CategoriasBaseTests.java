package br.com.organizaai.backend;

import br.com.organizaai.backend.financas.config.VerificacaoUsuarioRls;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T02 — guarda estática da {@code V010__financas_categorias.sql}, sem Docker.
 *
 * <p>A segunda tabela de negócio nasce com as garantias que não podem regredir em silêncio: colunas do modelo,
 * CHECK de natureza, FKs (espaço em cascata, pai RESTRICT, composta espaço/pai e CHECK de auto-referência),
 * índices únicos (inclusive o parcial das raízes e o destino da FK composta), índice de apoio da FK
 * autorreferente, RLS {@code ENABLE}/{@code FORCE}, políticas por {@code app.espaco_id}, privilégios mínimos,
 * nada destrutivo e presença na lista única de startup, no initdb do {@code PostgresIntegrationTests} e no
 * runbook. O comportamento em PostgreSQL é provado no gate {@code --postgres}; aqui ficam as guardas do gate
 * rápido.</p>
 */
class CategoriasBaseTests {

    private static final Path V010 = Path.of("..", "database", "migrations", "V010__financas_categorias.sql");
    private static final Path POSTGRES = Path.of("src", "test", "java", "br", "com", "organizaai", "backend",
        "PostgresIntegrationTests.java");
    private static final Path EXCLUSAO = Path.of("src", "main", "java", "br", "com", "organizaai", "backend",
        "financas", "service", "ExclusaoContaFinancas.java");
    private static final Path README = Path.of("..", "database", "migrations", "README.md");

    private static final Pattern TABELA = Pattern.compile(
        "CREATE\\s+TABLE\\s+(?:IF\\s+NOT\\s+EXISTS\\s+)?([a-zA-Z_][a-zA-Z0-9_]*)\\s*\\((.*?)\\)\\s*;",
        Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private static final Pattern POLITICA = Pattern.compile(
        "CREATE\\s+POLICY\\s+([a-zA-Z_][a-zA-Z0-9_]*)\\s+ON\\s+categorias_financeiras",
        Pattern.CASE_INSENSITIVE);

    static String ler(Path arquivo) throws IOException {
        assertTrue(Files.isRegularFile(arquivo), "arquivo ausente: " + arquivo.toAbsolutePath());
        return Files.readString(arquivo, StandardCharsets.UTF_8);
    }

    static String sql() throws IOException {
        return semComentarios(ler(V010))
            .replaceAll("\\s+", " ")
            .toUpperCase(Locale.ROOT);
    }

    /** Remove comentários de linha: um comentário não pode satisfazer uma asserção sobre o DDL. */
    static String semComentarios(String ddl) {
        return ddl.replaceAll("(?m)--.*$", " ");
    }

    @Test
    @DisplayName("RC-01 — a V010 cria uma tabela com as colunas do MODELO-DE-DADOS e os índices únicos")
    void tabelaEColunas() throws IOException {
        String ddl = sql();
        Matcher tabela = TABELA.matcher(ddl);
        assertTrue(tabela.find(), "CREATE TABLE ausente na V010");
        assertEquals("CATEGORIAS_FINANCEIRAS", tabela.group(1).toUpperCase(Locale.ROOT));
        assertFalse(tabela.find(), "a V010 cria exatamente uma tabela");

        for (String coluna : new String[] {"ID BIGSERIAL PRIMARY KEY", "ESPACO_ID BIGINT NOT NULL",
            "CATEGORIA_PAI_ID BIGINT", "NOME VARCHAR(60) NOT NULL", "NATUREZA VARCHAR(10) NOT NULL",
            "COR VARCHAR(7)", "ICONE VARCHAR(40)", "ARQUIVADO_EM TIMESTAMP WITH TIME ZONE",
            "CRIADO_EM TIMESTAMP WITH TIME ZONE NOT NULL", "ATUALIZADO_EM TIMESTAMP WITH TIME ZONE NOT NULL",
            "VERSAO INTEGER NOT NULL DEFAULT 0"}) {
            assertTrue(ddl.contains(coluna), "categorias_financeiras: falta " + coluna);
        }
        assertTrue(ddl.contains("CHECK (NATUREZA IN ('RECEITA', 'DESPESA'))"), "CHECK da natureza");
        assertTrue(ddl.contains("CONSTRAINT FK_CATEGORIAS_FINANCEIRAS_ESPACO_FKEY FOREIGN KEY (ESPACO_ID)"
                + " REFERENCES ESPACOS(ID) ON DELETE CASCADE"),
            "a categoria sai com o espaço na exclusão de conta");
        assertTrue(ddl.contains("CONSTRAINT FK_CATEGORIAS_FINANCEIRAS_PAI_FKEY FOREIGN KEY (CATEGORIA_PAI_ID)"
                + " REFERENCES CATEGORIAS_FINANCEIRAS(ID) ON DELETE RESTRICT"),
            "FK simples é defesa em profundidade redundante à composta, mantida pelo nome explícito do erro");
        assertTrue(ddl.contains("CONSTRAINT FK_CATEGORIAS_FINANCEIRAS_PAI_ESPACO_FKEY FOREIGN KEY (ESPACO_ID,"
                + " CATEGORIA_PAI_ID) REFERENCES CATEGORIAS_FINANCEIRAS(ESPACO_ID, ID) ON DELETE RESTRICT"),
            "a FK composta recusa pai de outro espaço (a FK simples sozinha não cobriria)");
        assertTrue(ddl.contains("CONSTRAINT UK_CATEGORIAS_FINANCEIRAS_ESPACO_ID UNIQUE (ESPACO_ID, ID)"),
            "destino da FK composta (espaco_id, id)");
        assertTrue(ddl.contains("CONSTRAINT CK_CATEGORIAS_FINANCEIRAS_PAI_PROPRIO CHECK (CATEGORIA_PAI_ID IS NULL"
                + " OR CATEGORIA_PAI_ID <> ID)"), "a categoria não é pai de si mesma");
        assertTrue(ddl.contains("IDX_CATEGORIAS_FINANCEIRAS_ESPACO ON CATEGORIAS_FINANCEIRAS"
                + "(ESPACO_ID, NATUREZA, CATEGORIA_PAI_ID, NOME)"), "índice começa por espaco_id");
        assertTrue(ddl.contains("IDX_CATEGORIAS_FINANCEIRAS_PAI ON CATEGORIAS_FINANCEIRAS"
                + "(CATEGORIA_PAI_ID)"), "índice de apoio da FK autorreferente (só o id do pai)");
        assertTrue(ddl.contains("UK_CATEGORIAS_FINANCEIRAS_NOME ON CATEGORIAS_FINANCEIRAS"
                + "(ESPACO_ID, CATEGORIA_PAI_ID, NOME, NATUREZA)"), "unicidade de filha");
        assertTrue(ddl.contains("UK_CATEGORIAS_FINANCEIRAS_RAIZ ON CATEGORIAS_FINANCEIRAS"
                + "(ESPACO_ID, NOME, NATUREZA) WHERE CATEGORIA_PAI_ID IS NULL"),
            "índice parcial cobre as raízes (NULL é distinto em índice único comum)");
    }

    @Test
    @DisplayName("RF-02/ADR-0006 — RLS ENABLE/FORCE e quatro políticas filtradas por app.espaco_id")
    void rlsComPoliticasPorEspaco() throws IOException {
        String ddl = sql();

        assertTrue(ddl.contains("ALTER TABLE CATEGORIAS_FINANCEIRAS ENABLE ROW LEVEL SECURITY"));
        assertTrue(ddl.contains("ALTER TABLE CATEGORIAS_FINANCEIRAS FORCE ROW LEVEL SECURITY"),
            "FORCE alcança o dono da tabela");
        assertEquals(4, ocorrencias(ddl, "CREATE POLICY"), "SELECT/INSERT/UPDATE/DELETE");
        assertEquals(4, ocorrencias(ddl, "DROP POLICY IF EXISTS"), "recriação idempotente");

        Map<String, String> politicas = politicas(ddl);
        for (String nome : new String[] {"CATEGORIAS_FINANCEIRAS_LEITURA",
            "CATEGORIAS_FINANCEIRAS_INSERCAO", "CATEGORIAS_FINANCEIRAS_ALTERACAO",
            "CATEGORIAS_FINANCEIRAS_EXCLUSAO"}) {
            assertTrue(politicas.containsKey(nome), "falta a política " + nome);
        }
        String variavel = "ESPACO_ID = NULLIF(CURRENT_SETTING('APP.ESPACO_ID', TRUE), '')::BIGINT";
        for (Map.Entry<String, String> politica : politicas.entrySet()) {
            assertTrue(politica.getValue().contains(variavel),
                "a política " + politica.getKey() + " precisa filtrar por app.espaco_id");
        }
        assertTrue(politicas.get("CATEGORIAS_FINANCEIRAS_INSERCAO").contains("WITH CHECK"));
        assertTrue(politicas.get("CATEGORIAS_FINANCEIRAS_ALTERACAO").contains("WITH CHECK"));
    }

    @Test
    @DisplayName("RF-02 — privilégios mínimos e nenhum DDL destrutivo")
    void privilegiosMinimosENadaDestrutivo() throws IOException {
        String ddl = sql();

        assertTrue(ddl.contains(
            "GRANT SELECT, INSERT, UPDATE, DELETE ON CATEGORIAS_FINANCEIRAS TO ORGANIZA_AI_APP"));
        assertTrue(ddl.contains("REVOKE TRUNCATE ON CATEGORIAS_FINANCEIRAS FROM ORGANIZA_AI_APP"),
            "TRUNCATE não passa pela RLS");
        assertTrue(ddl.contains(
            "GRANT USAGE, SELECT ON SEQUENCE CATEGORIAS_FINANCEIRAS_ID_SEQ TO ORGANIZA_AI_APP"));
        assertTrue(ddl.contains("GRANT SELECT ON CATEGORIAS_FINANCEIRAS TO ORGANIZA_AI_BACKUP"));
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
    @DisplayName("RF-14/CA12 — tabela nova na startup, no initdb do PostgreSQL, no runbook e na exclusão de conta")
    void tabelaCobertaPelaVerificacaoEDeploy() throws IOException {
        assertTrue(VerificacaoUsuarioRls.TABELAS_FINANCEIRAS.contains("categorias_financeiras"),
            "a verificação de startup precisa cobrir a tabela nova");

        String initdb = ler(POSTGRES);
        assertTrue(initdb.contains("migrations/V010__financas_categorias.sql"),
            "o initdb do PostgresIntegrationTests precisa aplicar a V010");
        assertTrue(initdb.contains("11-privilegios.sql"),
            "os privilégios do role têm de rodar depois da V010");

        String readme = ler(README);
        assertTrue(readme.contains("V010__financas_categorias.sql"), "o runbook de migrations cita a V010?");

        String exclusao = ler(EXCLUSAO);
        assertTrue(exclusao.contains("removerTodasDoEspaco"),
            "a exclusão de conta precisa remover as categorias (filhas antes das raízes)");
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
