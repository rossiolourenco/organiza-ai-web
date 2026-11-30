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
 * F1-T03 — guarda estática da {@code V011__financas_lancamentos.sql}, sem Docker.
 *
 * <p>A terceira tabela de negócio nasce com as garantias que não podem regredir em silêncio: colunas/CHECKs do
 * modelo, FKs compostas por espaço {@code RESTRICT}, o {@code UNIQUE (espaco_id, id)} em
 * {@code contas_financeiras}, índices, RLS {@code ENABLE}/{@code FORCE}, 4 políticas por {@code app.espaco_id},
 * privilégios mínimos, a exceção estreita de PII na trilha (grant de coluna + política de 6 meses) e nenhum DDL
 * destrutivo. Também confere a ordem da exclusão de conta (lançamentos antes de categorias/contas), a lista de
 * startup, o initdb do {@code PostgresIntegrationTests} e o runbook.</p>
 */
class LancamentosBaseTests {

    private static final Path V011 = Path.of("..", "database", "migrations", "V011__financas_lancamentos.sql");
    private static final Path POSTGRES = Path.of("src", "test", "java", "br", "com", "organizaai", "backend",
        "PostgresIntegrationTests.java");
    private static final Path EXCLUSAO = Path.of("src", "main", "java", "br", "com", "organizaai", "backend",
        "financas", "service", "ExclusaoContaFinancas.java");
    private static final Path README = Path.of("..", "database", "migrations", "README.md");

    private static final Pattern TABELA = Pattern.compile(
        "CREATE\\s+TABLE\\s+(?:IF\\s+NOT\\s+EXISTS\\s+)?([a-zA-Z_][a-zA-Z0-9_]*)\\s*\\((.*?)\\)\\s*;",
        Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    static String ler(Path arquivo) throws IOException {
        assertTrue(Files.isRegularFile(arquivo), "arquivo ausente: " + arquivo.toAbsolutePath());
        return Files.readString(arquivo, StandardCharsets.UTF_8);
    }

    static String sql() throws IOException {
        return CategoriasBaseTests.semComentarios(ler(V011))
            .replaceAll("\\s+", " ")
            .toUpperCase(Locale.ROOT);
    }

    @Test
    @DisplayName("RC-01/RC-02 — a V011 cria uma tabela com as colunas, CHECKs e FKs compostas do modelo")
    void tabelaEColunas() throws IOException {
        String ddl = sql();
        Matcher tabela = TABELA.matcher(ddl);
        assertTrue(tabela.find(), "CREATE TABLE ausente na V011");
        assertEquals("LANCAMENTOS", tabela.group(1).toUpperCase(Locale.ROOT));
        assertFalse(tabela.find(), "a V011 cria exatamente uma tabela");

        for (String coluna : new String[] {"ID BIGSERIAL PRIMARY KEY", "ESPACO_ID BIGINT NOT NULL",
            "TIPO VARCHAR(20) NOT NULL", "DESCRICAO VARCHAR(200) NOT NULL",
            "VALOR_CENTAVOS BIGINT NOT NULL", "MOEDA CHAR(3) NOT NULL", "DATA DATE NOT NULL",
            "PAGO_EM DATE", "CONTA_ID BIGINT", "CATEGORIA_ID BIGINT", "OBSERVACAO TEXT",
            "CRIADO_POR BIGINT", "ATUALIZADO_POR BIGINT", "CRIADO_EM TIMESTAMP WITH TIME ZONE NOT NULL",
            "ATUALIZADO_EM TIMESTAMP WITH TIME ZONE NOT NULL", "VERSAO INTEGER NOT NULL DEFAULT 0"}) {
            assertTrue(ddl.contains(coluna), "lancamentos: falta " + coluna);
        }
        assertTrue(ddl.contains("CHECK (TIPO IN ('RECEITA', 'DESPESA'))"), "CHECK do tipo");
        assertTrue(ddl.contains("CHECK (VALOR_CENTAVOS > 0)"), "valor positivo (RN-012)");
        assertTrue(ddl.contains("CK_LANCAMENTOS_CONTA_OBRIGATORIA CHECK (TIPO NOT IN ('RECEITA', 'DESPESA')"
            + " OR CONTA_ID IS NOT NULL)"), "conta obrigatória para receita/despesa");
        assertTrue(ddl.contains("CK_LANCAMENTOS_CATEGORIA_OBRIGATORIA CHECK (TIPO NOT IN ('RECEITA',"
            + " 'DESPESA') OR CATEGORIA_ID IS NOT NULL)"), "categoria obrigatória para receita/despesa");
        assertTrue(ddl.contains("FK_LANCAMENTOS_ESPACO_FKEY FOREIGN KEY (ESPACO_ID)"
            + " REFERENCES ESPACOS(ID) ON DELETE CASCADE"), "o lançamento sai com o espaço");
        assertTrue(ddl.contains("FK_LANCAMENTOS_CONTA_ESPACO_FKEY FOREIGN KEY (ESPACO_ID, CONTA_ID)"
            + " REFERENCES CONTAS_FINANCEIRAS(ESPACO_ID, ID) ON DELETE RESTRICT"),
            "FK composta exige conta do mesmo espaço e preserva histórico");
        assertTrue(ddl.contains("FK_LANCAMENTOS_CATEGORIA_ESPACO_FKEY FOREIGN KEY (ESPACO_ID, CATEGORIA_ID)"
            + " REFERENCES CATEGORIAS_FINANCEIRAS(ESPACO_ID, ID) ON DELETE RESTRICT"),
            "FK composta exige categoria do mesmo espaço e preserva histórico");
        assertTrue(ddl.contains("UK_CONTAS_FINANCEIRAS_ESPACO_ID UNIQUE (ESPACO_ID, ID)"),
            "destino da FK composta de conta");
        assertTrue(ddl.contains("IDX_LANCAMENTOS_ESPACO_DATA ON LANCAMENTOS(ESPACO_ID, DATA DESC, ID DESC)"),
            "índice da lista começa por espaco_id");
        assertTrue(ddl.contains("IDX_LANCAMENTOS_CONTA_DATA ON LANCAMENTOS(ESPACO_ID, CONTA_ID, DATA)"));
        assertTrue(ddl.contains("IDX_LANCAMENTOS_CATEGORIA_DATA ON LANCAMENTOS(ESPACO_ID, CATEGORIA_ID, DATA)"));
        assertFalse(ddl.contains("IDX_AUDITORIA_FINANCEIRA_OCORRIDO"),
            "o job filtra espaco_id + ocorrido_em e usa o índice da V008; índice global seria redundante");
    }

    @Test
    @DisplayName("F1-T03/A4 — a autoria técnica do lançamento não pode contradizer o usuário em nenhuma coluna")
    void autoriaTecnicaAmarradaAoUsuarioDoContexto() throws IOException {
        Map<String, String> politicas = politicas(sql());
        String usuario = "NULLIF(CURRENT_SETTING('APP.USUARIO_ID', TRUE), '')::BIGINT";

        for (String nome : new String[] {"LANCAMENTOS_INSERCAO", "LANCAMENTOS_ALTERACAO"}) {
            String politica = politicas.get(nome);
            assertTrue(politica.contains("CRIADO_POR IS NULL OR CRIADO_POR = " + usuario),
                nome + ": criado_por de outro usuário é recusado");
            assertTrue(politica.contains("ATUALIZADO_POR IS NULL OR ATUALIZADO_POR = " + usuario),
                nome + ": atualizado_por de outro usuário é recusado");
        }
    }

    @Test
    @DisplayName("ADR-0008/0012/A1 — trigger recusa conteúdo fora de ip/user_agent e só anula o ator")
    void triggerDaTrilhaSomentePii() throws IOException {
        String ddl = sql();

        assertTrue(ddl.contains("CREATE OR REPLACE FUNCTION AUDITORIA_FINANCEIRA_SOMENTE_PII()"),
            "função do trigger da trilha");
        assertTrue(ddl.contains("BEFORE UPDATE ON AUDITORIA_FINANCEIRA"), "trigger BEFORE UPDATE");
        assertTrue(ddl.contains("FOR EACH ROW"), "trigger por linha");
        assertTrue(ddl.contains("EXECUTE FUNCTION AUDITORIA_FINANCEIRA_SOMENTE_PII()"));
        assertTrue(ddl.contains("TO_JSONB(NEW) - 'IP' - 'USER_AGENT' - 'ATOR_USUARIO_ID'"),
            "a comparação genérica cobre qualquer coluna (inclusive uma nova) sem lista fixa");
        assertTrue(ddl.contains("IS DISTINCT FROM (TO_JSONB(OLD) - 'IP' - 'USER_AGENT' - 'ATOR_USUARIO_ID')"),
            "o lado OLD usa a mesma comparação");
        assertTrue(ddl.contains("NEW.ATOR_USUARIO_ID IS DISTINCT FROM OLD.ATOR_USUARIO_ID"
            + " AND NEW.ATOR_USUARIO_ID IS NOT NULL"), "o ator pode ser anulado (FK), nunca trocado");
        assertTrue(ddl.contains("NEW.IP IS DISTINCT FROM OLD.IP AND NEW.IP IS NOT NULL"),
            "ip só pode ser anulado, nunca reescrito");
        assertTrue(ddl.contains("NEW.USER_AGENT IS DISTINCT FROM OLD.USER_AGENT AND NEW.USER_AGENT IS NOT NULL"),
            "user_agent só pode ser anulado, nunca reescrito");
    }

    @Test
    @DisplayName("RF-02/ADR-0006 — RLS ENABLE/FORCE e quatro políticas de lancamentos por app.espaco_id")
    void rlsComPoliticasPorEspaco() throws IOException {
        String ddl = sql();

        assertTrue(ddl.contains("ALTER TABLE LANCAMENTOS ENABLE ROW LEVEL SECURITY"));
        assertTrue(ddl.contains("ALTER TABLE LANCAMENTOS FORCE ROW LEVEL SECURITY"),
            "FORCE alcança o dono da tabela");

        Map<String, String> politicas = politicas(ddl);
        for (String nome : new String[] {"LANCAMENTOS_LEITURA", "LANCAMENTOS_INSERCAO",
            "LANCAMENTOS_ALTERACAO", "LANCAMENTOS_EXCLUSAO"}) {
            assertTrue(politicas.containsKey(nome), "falta a política " + nome);
        }
        String variavel = "ESPACO_ID = NULLIF(CURRENT_SETTING('APP.ESPACO_ID', TRUE), '')::BIGINT";
        for (String nome : new String[] {"LANCAMENTOS_LEITURA", "LANCAMENTOS_INSERCAO",
            "LANCAMENTOS_ALTERACAO", "LANCAMENTOS_EXCLUSAO"}) {
            assertTrue(politicas.get(nome).contains(variavel),
                "a política " + nome + " precisa filtrar por app.espaco_id");
        }
        assertTrue(politicas.get("LANCAMENTOS_INSERCAO").contains("WITH CHECK"));
        assertTrue(politicas.get("LANCAMENTOS_ALTERACAO").contains("WITH CHECK"));
    }

    @Test
    @DisplayName("RF-02 — privilégios mínimos e nenhum DDL destrutivo; UNIQUE em contas é a única alteração")
    void privilegiosMinimosENadaDestrutivo() throws IOException {
        String ddl = sql();

        assertTrue(ddl.contains("GRANT SELECT, INSERT, UPDATE, DELETE ON LANCAMENTOS TO ORGANIZA_AI_APP"));
        assertTrue(ddl.contains("REVOKE TRUNCATE ON LANCAMENTOS FROM ORGANIZA_AI_APP"),
            "TRUNCATE não passa pela RLS");
        assertTrue(ddl.contains("GRANT USAGE, SELECT ON SEQUENCE LANCAMENTOS_ID_SEQ TO ORGANIZA_AI_APP"));
        assertTrue(ddl.contains("GRANT SELECT ON LANCAMENTOS TO ORGANIZA_AI_BACKUP"));
        assertTrue(ddl.contains("IF EXISTS (SELECT 1 FROM PG_ROLES WHERE ROLNAME = 'ORGANIZA_AI_APP')"),
            "os GRANTs só rodam quando o role existe");
        assertTrue(ddl.contains("ALTER TABLE CONTAS_FINANCEIRAS ADD CONSTRAINT"
                + " UK_CONTAS_FINANCEIRAS_ESPACO_ID UNIQUE (ESPACO_ID, ID)"),
            "única alteração em tabela existente: destino da FK composta");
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
    @DisplayName("RF-12/DD-03/ADR-0012 — exceção de PII restrita a colunas antigas da trilha, sem UPDATE de tabela")
    void excecaoDePiiEstreita() throws IOException {
        String ddl = sql();

        assertTrue(ddl.contains("GRANT UPDATE (IP, USER_AGENT) ON AUDITORIA_FINANCEIRA TO ORGANIZA_AI_APP"),
            "a aplicação recebe UPDATE só das duas colunas de PII");
        assertFalse(ddl.contains("GRANT UPDATE ON AUDITORIA_FINANCEIRA"),
            "nunca UPDATE de tabela na trilha");
        assertTrue(ddl.contains("DROP POLICY IF EXISTS AUDITORIA_FINANCEIRA_EXPURGO_PII ON AUDITORIA_FINANCEIRA"),
            "política de expurgo idempotente");
        assertTrue(ddl.contains("CREATE POLICY AUDITORIA_FINANCEIRA_EXPURGO_PII ON AUDITORIA_FINANCEIRA"));
        assertTrue(ddl.contains("FOR UPDATE TO ORGANIZA_AI_APP"), "política restrita ao role da aplicação");
        assertTrue(ddl.contains("ESPACO_ID = NULLIF(CURRENT_SETTING(''APP.ESPACO_ID'', TRUE), '''')::BIGINT"),
            "política escopada ao espaço em contexto");
        assertTrue(ddl.contains("OCORRIDO_EM < NOW() - INTERVAL ''6 MONTHS''"),
            "só linhas com mais de 6 meses");
        assertTrue(ddl.contains("AND (IP IS NOT NULL OR USER_AGENT IS NOT NULL)"),
            "não reescreve linha já anonimizada");
        assertTrue(ddl.contains("WITH CHECK (IP IS NULL AND USER_AGENT IS NULL)"),
            "o novo valor só pode ser nulo");
        assertFalse(ddl.contains("UPDATE AUDITORIA_FINANCEIRA SET IP = NULL, USER_AGENT = NULL, "),
            "nenhuma outra coluna é atualizada pela migration");
    }

    @Test
    @DisplayName("RF-15/CA14 — tabela na startup, no initdb do PostgreSQL, no runbook e na ordem da exclusão de conta")
    void tabelaCobertaPelaVerificacaoEDeploy() throws IOException {
        assertTrue(VerificacaoUsuarioRls.TABELAS_FINANCEIRAS.contains("lancamentos"),
            "a verificação de startup precisa cobrir a tabela nova");

        String initdb = ler(POSTGRES);
        assertTrue(initdb.contains("migrations/V011__financas_lancamentos.sql"),
            "o initdb do PostgresIntegrationTests precisa aplicar a V011");
        assertTrue(initdb.contains("13-privilegios.sql"),
            "os privilégios do role têm de rodar depois das migrations financeiras");

        String readme = ler(README);
        assertTrue(readme.contains("V011__financas_lancamentos.sql"), "o runbook de migrations cita a V011?");

        String exclusao = ler(EXCLUSAO);
        int lancamentos = exclusao.indexOf("lancamentos.removerDoEspaco");
        int categorias = exclusao.indexOf("categorias.removerTodasDoEspaco");
        assertTrue(lancamentos >= 0, "a exclusão de conta precisa remover os lançamentos");
        assertTrue(categorias >= 0, "a exclusão de conta precisa remover as categorias");
        assertTrue(lancamentos < categorias,
            "os lançamentos precisam sair antes das categorias (FK composta ON DELETE RESTRICT)");
    }

    // ---------------------------------------------------------------- apoio

    /** Trecho de cada {@code CREATE POLICY}, sem os comandos seguintes. */
    static Map<String, String> politicas(String ddl) {
        Map<String, String> politicas = new HashMap<>();
        String[] partes = ddl.split("CREATE POLICY ");
        for (int i = 1; i < partes.length; i++) {
            String parte = partes[i];
            int fimNome = parte.indexOf(" ON ");
            if (fimNome < 0) {
                continue;
            }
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
}
