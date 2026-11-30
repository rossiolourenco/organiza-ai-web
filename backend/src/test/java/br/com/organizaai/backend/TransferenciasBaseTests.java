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
 * F1-T04 — guarda estática da {@code V012__financas_transferencias.sql}, sem Docker.
 *
 * <p>A transferência nasce como uma evolução aditiva de {@code lancamentos} (V011): duas colunas nulas, o CHECK do
 * tipo ampliado, as constraints que tornam a perna válida (grupo/direção/conta, sem categoria) e a unicidade
 * parcial de uma perna por direção. A guarda impede regressão silenciosa de DDL, de DDL destrutivo e de cobertura
 * (initdb/runbook/deploy/lista de tabelas da RLS). O comportamento real é provado no PostgreSQL pelo
 * {@code PostgresIntegrationTests}.</p>
 */
class TransferenciasBaseTests {

    private static final Path V012 = Path.of("..", "database", "migrations",
        "V012__financas_transferencias.sql");
    private static final Path POSTGRES = Path.of("src", "test", "java", "br", "com", "organizaai", "backend",
        "PostgresIntegrationTests.java");
    private static final Path README = Path.of("..", "database", "migrations", "README.md");
    private static final Path DEPLOY = Path.of("..", "docs", "DEPLOY-VM-POSTGRESQL.md");

    static String ler(Path arquivo) throws IOException {
        assertTrue(Files.isRegularFile(arquivo), "arquivo ausente: " + arquivo.toAbsolutePath());
        return Files.readString(arquivo, StandardCharsets.UTF_8);
    }

    /** SQL da V012 sem comentários de linha, com espaços normalizados e em maiúsculas (para asserções). */
    static String sql() throws IOException {
        return CategoriasBaseTests.semComentarios(ler(V012))
            .replaceAll("\\s+", " ")
            .toUpperCase(Locale.ROOT);
    }

    @Test
    @DisplayName("RC-01/RC-02 — a V012 acrescenta as colunas, amplia o tipo e cria as constraints/índice do par")
    void colunasCheckEIndicesDoPar() throws IOException {
        String ddl = sql();

        assertTrue(ddl.contains("ALTER TABLE LANCAMENTOS ADD COLUMN IF NOT EXISTS GRUPO_TRANSFERENCIA_ID UUID"),
            "grupo_transferencia_id UUID");
        assertTrue(ddl.contains("ALTER TABLE LANCAMENTOS ADD COLUMN IF NOT EXISTS DIRECAO_TRANSFERENCIA"
            + " VARCHAR(7)"), "direcao_transferencia VARCHAR(7)");
        assertTrue(ddl.contains("DROP CONSTRAINT IF EXISTS CK_LANCAMENTOS_TIPO"), "CHECK do tipo é substituído");
        assertTrue(ddl.contains("ADD CONSTRAINT CK_LANCAMENTOS_TIPO CHECK (TIPO IN ('RECEITA', 'DESPESA',"
            + " 'TRANSFERENCIA'))"), "o domínio do tipo inclui TRANSFERENCIA");
        assertTrue(ddl.contains("CK_LANCAMENTOS_TRANSFERENCIA_OBRIGATORIA"));
        assertTrue(ddl.contains("TIPO <> 'TRANSFERENCIA'"));
        assertTrue(ddl.contains("GRUPO_TRANSFERENCIA_ID IS NOT NULL"));
        assertTrue(ddl.contains("DIRECAO_TRANSFERENCIA IS NOT NULL"));
        assertTrue(ddl.contains("CONTA_ID IS NOT NULL"));
        assertTrue(ddl.contains("CATEGORIA_ID IS NULL"), "transferência não tem categoria (RN-022)");
        assertTrue(ddl.contains("CK_LANCAMENTOS_TRANSFERENCIA_EXCLUSIVA"));
        assertTrue(ddl.contains("(GRUPO_TRANSFERENCIA_ID IS NULL AND DIRECAO_TRANSFERENCIA IS NULL)"),
            "fora de transferência o grupo/direção são nulos");
        assertTrue(ddl.contains("CK_LANCAMENTOS_DIRECAO_TRANSFERENCIA"));
        assertTrue(ddl.contains("DIRECAO_TRANSFERENCIA IN ('SAIDA', 'ENTRADA')"));
        assertTrue(ddl.contains("CREATE UNIQUE INDEX IF NOT EXISTS UK_LANCAMENTOS_TRANSFERENCIA_PERNA"));
        assertTrue(ddl.contains("ON LANCAMENTOS(ESPACO_ID, GRUPO_TRANSFERENCIA_ID, DIRECAO_TRANSFERENCIA)"),
            "uma perna por direção em cada grupo/espaço");
        assertTrue(ddl.contains("WHERE GRUPO_TRANSFERENCIA_ID IS NOT NULL"));
        assertTrue(ddl.contains("SELECT 1 FROM PG_CONSTRAINT"),
            "as constraints são guardadas por nome/tabela em pg_constraint (idempotentes)");
        assertTrue(ddl.split("PG_CONSTRAINT", -1).length - 1 >= 3,
            "as três constraints da transferência são idempotentes por nome/tabela");
    }

    @Test
    @DisplayName("RF-02/ADR-0006 — a V012 não cria tabela/política nem concede privilégio: RLS e GRANT herdados")
    void semTabelaPoliticaOuGrantNovo() throws IOException {
        String ddl = sql();

        assertFalse(ddl.contains("CREATE TABLE"), "só evolui lancamentos");
        assertFalse(ddl.contains("CREATE POLICY"),
            "as quatro políticas da V011 filtram a linha inteira por app.espaco_id");
        assertFalse(ddl.contains("ALTER TABLE LANCAMENTOS ENABLE ROW LEVEL SECURITY"));
        assertFalse(ddl.contains("ALTER TABLE LANCAMENTOS FORCE ROW LEVEL SECURITY"));
        assertFalse(ddl.contains("GRANT "), "o GRANT de tabela da V011 cobre as colunas novas");
        assertFalse(ddl.contains("BYPASSRLS"));
        assertFalse(ddl.contains("CREATE ROLE"));
        assertEquals(7, VerificacaoUsuarioRls.TABELAS_FINANCEIRAS.size(),
            "nenhuma tabela financeira nova: a lista de startup não muda");
        assertEquals(List.of("espacos", "espaco_membros", "auditoria_financeira", "chaves_idempotencia",
            "contas_financeiras", "categorias_financeiras", "lancamentos"),
            VerificacaoUsuarioRls.TABELAS_FINANCEIRAS);
    }

    @Test
    @DisplayName("CA-limite/RC-02 — a V012 não é destrutiva: só o CHECK do tipo é recriado, sem perda de dado")
    void semDdlDestrutivo() throws IOException {
        String ddl = sql();

        assertTrue(ddl.contains("DROP CONSTRAINT IF EXISTS CK_LANCAMENTOS_TIPO"),
            "único DROP permitido: recriar o CHECK do tipo");
        assertTrue(ddl.contains("ADD CONSTRAINT CK_LANCAMENTOS_TIPO"));
        assertFalse(ddl.contains("DROP TABLE"));
        assertFalse(ddl.contains("DROP COLUMN"));
        assertFalse(ddl.contains("DROP INDEX"));
        assertFalse(ddl.contains("ALTER COLUMN"));
        assertFalse(ddl.contains("TRUNCATE"));
        assertFalse(ddl.contains("DELETE FROM"));
        assertFalse(ddl.contains("UPDATE LANCAMENTOS"));
        assertFalse(ddl.contains("ALTER TABLE ESPACOS"), "não toca nas tabelas das F0-T05/F0-T06");
        assertFalse(ddl.contains("ALTER TABLE ESPACO_MEMBROS"));
    }

    @Test
    @DisplayName("RF-15/CA14 — V012 no initdb depois da V011 e antes dos privilégios, no runbook e no deploy")
    void cobertaPelaVerificacaoEDeploy() throws IOException {
        String initdb = ler(POSTGRES);
        int v011 = initdb.indexOf("migrations/V011__financas_lancamentos.sql");
        int v012 = initdb.indexOf("migrations/V012__financas_transferencias.sql");
        int privilegios = initdb.indexOf("13-privilegios.sql");
        assertTrue(v011 >= 0, "o initdb aplica a V011");
        assertTrue(v012 > v011, "a V012 vem depois da V011 (a tabela precisa existir)");
        assertTrue(privilegios > v012, "os privilégios do role vêm depois de todas as migrations financeiras");
        assertTrue(initdb.contains("12-v012.sql"), "o initdb monta a V012 como 12-v012.sql");

        assertTrue(ler(README).contains("V012__financas_transferencias.sql"),
            "o runbook de migrations cita a V012");

        String deploy = ler(DEPLOY);
        int inicio31 = deploy.indexOf("### 3.1 Ordem obrigatória");
        int fim31 = deploy.indexOf("Reversão:", inicio31);
        assertTrue(inicio31 >= 0 && fim31 > inicio31, "a §3.1 da janela de deploy existe");
        String janela = deploy.substring(inicio31, fim31);
        int passo3 = janela.indexOf("3. Aplicar");
        int passo4 = janela.indexOf("4. Publicar o backend 4.0");
        assertTrue(passo3 >= 0 && passo4 > passo3, "os passos 3 e 4 da janela existem");

        // O bloco do passo 3 precisa listar a V011 antes da V012 e as duas antes do jar 4.0 (ordem do servidor).
        String bloco3 = janela.substring(passo3, passo4);
        int ordemV011 = bloco3.indexOf("V011");
        int ordemV012 = bloco3.indexOf("V012");
        int ordemJar = bloco3.indexOf("jar 4.0");
        assertTrue(ordemV011 >= 0, "o passo 3 cita a V011");
        assertTrue(ordemV012 > ordemV011, "a V012 vem depois da V011 no passo 3");
        assertTrue(ordemJar > ordemV012, "a V011 e a V012 são aplicadas antes do jar 4.0");
        assertTrue(janela.substring(passo4).contains("V012"), "o passo 4 lista a V012");
        assertTrue(janela.contains("POST /api/financas/transferencias"),
            "o smoke test da janela cobre a transferência");
        assertTrue(janela.contains("replay"), "o smoke test confere o replay da transferência");
        assertTrue(deploy.contains("21 tabelas"),
            "a V012 não cria tabela: o total do deploy continua 21");
    }
}
