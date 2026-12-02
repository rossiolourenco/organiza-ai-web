package br.com.organizaai.backend;

import br.com.organizaai.backend.financas.config.VerificacaoUsuarioRls;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T07 — guarda estática da {@code V013__financas_ajustes.sql}, sem Docker.
 *
 * <p>O ajuste de saldo nasce como uma evolução aditiva de {@code lancamentos} (V011/V012): uma coluna nula, o
 * CHECK do tipo ampliado e as constraints que tornam a linha válida (direção + conta, sem categoria). A guarda
 * impede regressão silenciosa de DDL, de DDL destrutivo e de cobertura (initdb/runbook/deploy). O comportamento
 * real é provado no PostgreSQL pelo {@code PostgresIntegrationTests}.</p>
 */
class AjustesSaldoBaseTests {

    private static final Path V013 = Path.of("..", "database", "migrations", "V013__financas_ajustes.sql");
    private static final Path POSTGRES = Path.of("src", "test", "java", "br", "com", "organizaai", "backend",
        "PostgresIntegrationTests.java");
    private static final Path README = Path.of("..", "database", "migrations", "README.md");
    private static final Path DEPLOY = Path.of("..", "docs", "DEPLOY-VM-POSTGRESQL.md");

    static String ler(Path arquivo) throws IOException {
        assertTrue(Files.isRegularFile(arquivo), "arquivo ausente: " + arquivo.toAbsolutePath());
        return Files.readString(arquivo, StandardCharsets.UTF_8);
    }

    static String sql() throws IOException {
        return CategoriasBaseTests.semComentarios(ler(V013))
            .replaceAll("\\s+", " ")
            .toUpperCase(Locale.ROOT);
    }

    @Test
    @DisplayName("RC-01/RC-02 — a V013 acrescenta a coluna, amplia o tipo e cria as constraints do ajuste")
    void colunasCheckEConstraintsDoAjuste() throws IOException {
        String ddl = sql();

        assertTrue(ddl.contains("ALTER TABLE LANCAMENTOS ADD COLUMN IF NOT EXISTS DIRECAO_AJUSTE VARCHAR(8)"),
            "direcao_ajuste VARCHAR(8)");
        assertTrue(ddl.contains("DROP CONSTRAINT IF EXISTS CK_LANCAMENTOS_TIPO"), "CHECK do tipo é substituído");
        assertTrue(ddl.contains("ADD CONSTRAINT CK_LANCAMENTOS_TIPO CHECK (TIPO IN ('RECEITA', 'DESPESA',"
            + " 'TRANSFERENCIA', 'AJUSTE'))"), "o domínio do tipo inclui AJUSTE");
        assertTrue(ddl.contains("CK_LANCAMENTOS_AJUSTE_OBRIGATORIA"));
        assertTrue(ddl.contains("TIPO <> 'AJUSTE'"));
        assertTrue(ddl.contains("DIRECAO_AJUSTE IS NOT NULL"));
        assertTrue(ddl.contains("CONTA_ID IS NOT NULL"));
        assertTrue(ddl.contains("CATEGORIA_ID IS NULL"), "ajuste não tem categoria (RF-014.2)");
        assertTrue(ddl.contains("CK_LANCAMENTOS_AJUSTE_EXCLUSIVA"));
        assertTrue(ddl.contains("DIRECAO_AJUSTE IS NULL OR TIPO = 'AJUSTE'"),
            "fora do ajuste a direção é nula");
        assertTrue(ddl.contains("CK_LANCAMENTOS_DIRECAO_AJUSTE"));
        assertTrue(ddl.contains("DIRECAO_AJUSTE IN ('POSITIVO', 'NEGATIVO')"));
        assertTrue(ddl.contains("SELECT 1 FROM PG_CONSTRAINT"),
            "as constraints são guardadas por nome/tabela em pg_constraint (idempotentes)");
        assertTrue(ddl.split("PG_CONSTRAINT", -1).length - 1 >= 3,
            "as três constraints do ajuste são idempotentes por nome/tabela");
    }

    @Test
    @DisplayName("RF-02/ADR-0006 — a V013 não cria tabela/política nem concede privilégio: RLS e GRANT herdados")
    void semTabelaPoliticaOuGrantNovo() throws IOException {
        String ddl = sql();

        assertFalse(ddl.contains("CREATE TABLE"), "só evolui lancamentos");
        assertFalse(ddl.contains("CREATE POLICY"),
            "as quatro políticas da V011 filtram a linha inteira por app.espaco_id");
        assertFalse(ddl.contains("ENABLE ROW LEVEL SECURITY"));
        assertFalse(ddl.contains("FORCE ROW LEVEL SECURITY"));
        assertFalse(ddl.contains("GRANT "), "o GRANT de tabela da V011 cobre a coluna nova");
        assertFalse(ddl.contains("BYPASSRLS"));
        assertFalse(ddl.contains("CREATE ROLE"));
        assertFalse(ddl.contains("CREATE INDEX"), "sem índice novo: o agrupamento por direção não muda o plano");
        assertEquals(7, VerificacaoUsuarioRls.TABELAS_FINANCEIRAS.size(),
            "nenhuma tabela financeira nova: a lista de startup não muda");
        assertEquals(List.of("espacos", "espaco_membros", "auditoria_financeira", "chaves_idempotencia",
            "contas_financeiras", "categorias_financeiras", "lancamentos"),
            VerificacaoUsuarioRls.TABELAS_FINANCEIRAS);
    }

    @Test
    @DisplayName("CA-limite/RC-02 — a V013 não é destrutiva: só o CHECK do tipo é recriado, sem perda de dado")
    void semDdlDestrutivo() throws IOException {
        String ddl = sql();

        assertTrue(ddl.contains("DROP CONSTRAINT IF EXISTS CK_LANCAMENTOS_TIPO"),
            "único DROP permitido: recriar o CHECK do tipo");
        assertFalse(ddl.contains("DROP TABLE"));
        assertFalse(ddl.contains("DROP COLUMN"));
        assertFalse(ddl.contains("DROP INDEX"));
        assertFalse(ddl.contains("ALTER COLUMN"));
        assertFalse(ddl.contains("TRUNCATE"));
        assertFalse(ddl.contains("DELETE FROM"));
        assertFalse(ddl.contains("UPDATE LANCAMENTOS"));
        assertFalse(ddl.contains("ALTER TABLE ESPACOS"));
        assertFalse(ddl.contains("ALTER TABLE ESPACO_MEMBROS"));
    }

    @Test
    @DisplayName("RF-15/CA14 — V013 no initdb depois da V012 e antes dos privilégios, no runbook e no deploy")
    void cobertaPelaVerificacaoEDeploy() throws IOException {
        String initdb = ler(POSTGRES);
        int v012 = initdb.indexOf("migrations/V012__financas_transferencias.sql");
        int v013 = initdb.indexOf("migrations/V013__financas_ajustes.sql");
        int privilegios = initdb.indexOf("14-privilegios.sql");
        assertTrue(v012 >= 0, "o initdb aplica a V012");
        assertTrue(v013 > v012, "a V013 vem depois da V012 (a tabela precisa existir)");
        assertTrue(privilegios > v013, "os privilégios do role vêm depois de todas as migrations financeiras");
        assertTrue(initdb.contains("13-v013.sql"), "o initdb monta a V013 como 13-v013.sql");

        assertTrue(ler(README).contains("V013__financas_ajustes.sql"),
            "o runbook de migrations cita a V013");

        String deploy = ler(DEPLOY);
        int inicio31 = deploy.indexOf("### 3.1 Ordem obrigatória");
        int fim31 = deploy.indexOf("Reversão:", inicio31);
        assertTrue(inicio31 >= 0 && fim31 > inicio31, "a §3.1 da janela de deploy existe");
        String janela = deploy.substring(inicio31, fim31);
        int passo3 = janela.indexOf("3. Aplicar");
        int passo4 = janela.indexOf("4. Publicar o backend 4.0");
        assertTrue(passo3 >= 0 && passo4 > passo3, "os passos 3 e 4 da janela existem");

        String bloco3 = janela.substring(passo3, passo4);
        int ordemV012 = bloco3.indexOf("V012");
        int ordemV013 = bloco3.indexOf("V013");
        int ordemJar = bloco3.indexOf("jar 4.0");
        assertTrue(ordemV012 >= 0, "o passo 3 cita a V012");
        assertTrue(ordemV013 > ordemV012, "a V013 vem depois da V012 no passo 3");
        assertTrue(ordemJar > ordemV013, "a V012 e a V013 são aplicadas antes do jar 4.0");
        assertTrue(janela.substring(passo4).contains("V013"), "o passo 4 lista a V013");
    }
}
