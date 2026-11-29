package br.com.organizaai.backend;

import br.com.organizaai.backend.financas.config.VerificacaoUsuarioRls;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F0-T07 — guarda estática da {@code V008__financas_idempotencia_auditoria.sql} e paridade com o espelho H2.
 *
 * <p>A V008 é só PostgreSQL ({@code JSONB}, RLS e {@code GRANT} de role não existem no H2), então o
 * comportamento é provado no CI/Testcontainers. Aqui ficam as garantias que não podem regredir em silêncio:
 * append-only por privilégio (sem UPDATE/DELETE/TRUNCATE em {@code auditoria_financeira}), RLS com {@code FORCE}
 * por {@code app.espaco_id}, chave única por espaço, índices começando por {@code espaco_id} e nada destrutivo.
 * O mesmo teste confere que a tabela espelho dos testes rápidos continua com as mesmas colunas da migration.</p>
 */
class IdempotenciaBaseTests {

    private static final Path V008 =
        Path.of("..", "database", "migrations", "V008__financas_idempotencia_auditoria.sql");
    private static final Path ESPELHO_H2 =
        Path.of("src", "test", "resources", "financas", "v008-h2.sql");
    private static final Set<String> PALAVRAS_ESTRUTURAIS =
        Set.of("constraint", "primary", "foreign", "unique", "check");

    static String ler(Path arquivo) throws IOException {
        assertTrue(Files.isRegularFile(arquivo), "arquivo ausente: " + arquivo.toAbsolutePath());
        return Files.readString(arquivo, StandardCharsets.UTF_8);
    }

    /** SQL sem comentários de linha, com espaços normalizados e em maiúsculas. */
    static String sql() throws IOException {
        return ler(V008)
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

    static int ocorrencias(String texto, String trecho) {
        int total = 0;
        for (int posicao = texto.indexOf(trecho); posicao >= 0; posicao = texto.indexOf(trecho, posicao + 1)) {
            total++;
        }
        return total;
    }

    /** Colunas de cada `CREATE TABLE IF NOT EXISTS` (ordem preservada), para comparar migration e espelho. */
    static Map<String, List<String>> colunas(Path arquivo) throws IOException {
        String texto = ler(arquivo)
            .replaceAll("(?m)--.*$", " ")
            .toLowerCase(Locale.ROOT);
        Map<String, List<String>> tabelas = new HashMap<>();
        int posicao = 0;
        while ((posicao = texto.indexOf("create table if not exists ", posicao)) >= 0) {
            int inicioNome = posicao + "create table if not exists ".length();
            int fimNome = texto.indexOf('(', inicioNome);
            String tabela = texto.substring(inicioNome, fimNome).trim();
            int fimCorpo = texto.indexOf("\n);", fimNome);
            assertTrue(fimCorpo > 0, "CREATE TABLE sem fechamento: " + tabela);
            String corpo = texto.substring(fimNome, fimCorpo);
            Matcher coluna = Pattern.compile("(?m)^\\s+([a-z_]{2,})\\s+").matcher(corpo);
            List<String> nomes = new ArrayList<>();
            while (coluna.find()) {
                String nome = coluna.group(1);
                if (!PALAVRAS_ESTRUTURAIS.contains(nome)) {
                    nomes.add(nome);
                }
            }
            tabelas.put(tabela, nomes);
            posicao = fimCorpo;
        }
        return tabelas;
    }

    @Test
    @DisplayName("RF-03 — duas tabelas aditivas com as colunas do MODELO-DE-DADOS")
    void tabelasEColunas() throws IOException {
        String ddl = sql();

        assertEquals(2, ocorrencias(ddl, "CREATE TABLE IF NOT EXISTS"), "V008 cria duas tabelas");
        assertTrue(ddl.contains("CREATE TABLE IF NOT EXISTS AUDITORIA_FINANCEIRA"));
        assertTrue(ddl.contains("CREATE TABLE IF NOT EXISTS CHAVES_IDEMPOTENCIA"));

        for (String coluna : new String[] {"ID BIGSERIAL PRIMARY KEY", "ESPACO_ID BIGINT NOT NULL",
            "ATOR_USUARIO_ID BIGINT", "OCORRIDO_EM TIMESTAMP WITH TIME ZONE",
            "IP VARCHAR(45)", "USER_AGENT VARCHAR(255)", "ENTIDADE VARCHAR(30) NOT NULL",
            "ENTIDADE_ID BIGINT NOT NULL", "OPERACAO VARCHAR(10) NOT NULL", "ANTES JSONB", "DEPOIS JSONB"}) {
            assertTrue(ddl.contains(coluna), "auditoria_financeira: falta " + coluna);
        }
        assertTrue(ddl.contains("OPERACAO IN ('CRIAR', 'ALTERAR', 'EXCLUIR', 'ESTORNAR')"),
            "CHECK da operação da trilha");

        assertTrue(ddl.contains("CHAVE VARCHAR(80) NOT NULL"));
        assertTrue(ddl.contains("HASH_REQUISICAO CHAR(64) NOT NULL"));
        assertTrue(ddl.contains("RESPOSTA JSONB NOT NULL"),
            "a linha nasce com a resposta: a invariante é do schema, não só do serviço");
        assertTrue(ddl.contains("CRIADO_EM TIMESTAMP WITH TIME ZONE"));
        assertTrue(ddl.contains("PRIMARY KEY (ESPACO_ID, CHAVE)"), "chave única por espaço (RN-100)");

        assertEquals(2, ocorrencias(ddl, "REFERENCES ESPACOS(ID) ON DELETE CASCADE"),
            "as duas tabelas são do espaço e saem em cascata na exclusão de conta");
        assertTrue(ddl.contains("REFERENCES USUARIOS(ID) ON DELETE SET NULL"),
            "ator fora de um espaço compartilhado não pode perder a trilha");
    }

    @Test
    @DisplayName("RF-03 — índices começam por espaco_id (toda consulta é do espaço em contexto)")
    void indicesPorEspaco() throws IOException {
        String ddl = sql();

        assertTrue(ddl.contains("IDX_AUDITORIA_FINANCEIRA_ESPACO_DATA ON AUDITORIA_FINANCEIRA(ESPACO_ID, OCORRIDO_EM DESC)"));
        assertTrue(ddl.contains("IDX_AUDITORIA_FINANCEIRA_ENTIDADE ON AUDITORIA_FINANCEIRA(ESPACO_ID, ENTIDADE, ENTIDADE_ID)"));
        assertTrue(ddl.contains("IDX_CHAVES_IDEMPOTENCIA_CRIADO_EM ON CHAVES_IDEMPOTENCIA(ESPACO_ID, CRIADO_EM)"),
            "expurgo das chaves é por espaço e idade");
    }

    @Test
    @DisplayName("RF-04 — ENABLE/FORCE RLS nas duas tabelas e políticas idempotentes por app.espaco_id")
    void rlsPorEspaco() throws IOException {
        String ddl = sql();

        assertEquals(2, ocorrencias(ddl, "ENABLE ROW LEVEL SECURITY"));
        assertEquals(2, ocorrencias(ddl, "FORCE ROW LEVEL SECURITY"));
        assertTrue(ddl.contains("ALTER TABLE AUDITORIA_FINANCEIRA FORCE ROW LEVEL SECURITY"));
        assertTrue(ddl.contains("ALTER TABLE CHAVES_IDEMPOTENCIA FORCE ROW LEVEL SECURITY"));

        assertEquals(5, ocorrencias(ddl, "CREATE POLICY"), "2 na trilha + 3 nas chaves");
        assertEquals(5, ocorrencias(ddl, "DROP POLICY IF EXISTS"), "recriação idempotente");

        Map<String, String> politicas = politicas(ddl);
        for (String nome : new String[] {"AUDITORIA_FINANCEIRA_LEITURA", "AUDITORIA_FINANCEIRA_INSERCAO",
            "CHAVES_IDEMPOTENCIA_LEITURA", "CHAVES_IDEMPOTENCIA_INSERCAO", "CHAVES_IDEMPOTENCIA_EXCLUSAO"}) {
            assertTrue(politicas.containsKey(nome), "falta a política " + nome);
        }

        String variavel = "ESPACO_ID = NULLIF(CURRENT_SETTING('APP.ESPACO_ID', TRUE), '')::BIGINT";
        for (Map.Entry<String, String> politica : politicas.entrySet()) {
            assertTrue(politica.getValue().contains(variavel),
                "a política " + politica.getKey() + " precisa filtrar por app.espaco_id");
        }

        String insercaoTrilha = politicas.get("AUDITORIA_FINANCEIRA_INSERCAO");
        assertTrue(insercaoTrilha.contains("WITH CHECK"),
            "a inserção da trilha precisa de WITH CHECK");
        assertTrue(insercaoTrilha.contains(
                "ATOR_USUARIO_ID = NULLIF(CURRENT_SETTING('APP.USUARIO_ID', TRUE), '')::BIGINT"),
            "a trilha exige o próprio usuário como ator (sem linha anônima)");
        assertFalse(insercaoTrilha.contains("ATOR_USUARIO_ID IS NULL"),
            "ator nulo é de job da Fase 2, que terá política própria");
        assertFalse(politicas.containsKey("AUDITORIA_FINANCEIRA_ALTERACAO"),
            "append-only: sem política de UPDATE");
        assertFalse(politicas.containsKey("AUDITORIA_FINANCEIRA_EXCLUSAO"),
            "append-only: sem política de DELETE");
    }

    @Test
    @DisplayName("RF-05/ADR-0008 — trilha append-only por privilégio: sem UPDATE/DELETE/TRUNCATE e com backup")
    void privilegiosAppendOnly() throws IOException {
        String ddl = sql();

        assertTrue(ddl.contains("GRANT SELECT, INSERT ON AUDITORIA_FINANCEIRA TO ORGANIZA_AI_APP"));
        assertTrue(ddl.contains("REVOKE UPDATE, DELETE, TRUNCATE ON AUDITORIA_FINANCEIRA FROM ORGANIZA_AI_APP"),
            "TRUNCATE não passa pela RLS: precisa ser revogado");
        assertTrue(ddl.contains("GRANT SELECT, INSERT, DELETE ON CHAVES_IDEMPOTENCIA TO ORGANIZA_AI_APP"),
            "chaves têm DELETE para o expurgo de 24 h e não precisam de UPDATE");
        assertTrue(ddl.contains("REVOKE TRUNCATE ON CHAVES_IDEMPOTENCIA FROM ORGANIZA_AI_APP"),
            "TRUNCATE não passa pela RLS: precisa ser revogado nas duas tabelas");
        assertTrue(ddl.contains("GRANT USAGE, SELECT ON SEQUENCE AUDITORIA_FINANCEIRA_ID_SEQ TO ORGANIZA_AI_APP"));
        assertTrue(ddl.contains("GRANT SELECT ON AUDITORIA_FINANCEIRA, CHAVES_IDEMPOTENCIA TO ORGANIZA_AI_BACKUP"),
            "backup lê as tabelas novas (role dedicada, se existir)");
        assertTrue(ddl.contains("IF EXISTS (SELECT 1 FROM PG_ROLES WHERE ROLNAME = 'ORGANIZA_AI_APP')"),
            "os GRANTs só rodam quando o role existe (DBA cria no runbook)");
        assertFalse(ddl.contains("UPDATE ON CHAVES_IDEMPOTENCIA"), "nenhum UPDATE nas chaves");
        assertFalse(ddl.contains("GRANT ALL"), "nada de GRANT ALL");
        assertFalse(ddl.contains("BYPASSRLS"), "a migration não concede bypass de RLS");
        assertFalse(ddl.contains("SUPERUSER"));
        assertFalse(ddl.contains("CREATE ROLE"));
        assertFalse(ddl.contains("ALTER ROLE"));
    }

    @Test
    @DisplayName("RF-01 — migration aditiva: nenhum DROP/ALTER destrutivo")
    void migrationAditiva() throws IOException {
        String ddl = sql();

        assertFalse(ddl.contains("DROP TABLE"), "migration aditiva");
        assertFalse(ddl.contains("DROP COLUMN"));
        assertFalse(ddl.contains("ALTER COLUMN"));
        assertFalse(ddl.contains("TRUNCATE TABLE"), "nada de TRUNCATE executado pela migration");
        assertFalse(ddl.contains("ALTER TABLE ESPACOS"), "não toca nas tabelas da F0-T05/F0-T06");
        assertFalse(ddl.contains("ALTER TABLE ESPACO_MEMBROS"));
    }

    @Test
    @DisplayName("RF-12 — a verificação de startup cobre todas as tabelas financeiras (lista única)")
    void verificacaoStartupCobreTodasAsTabelas() {
        assertEquals(7, VerificacaoUsuarioRls.TABELAS_FINANCEIRAS.size());
        for (String tabela : new String[] {"espacos", "espaco_membros", "auditoria_financeira",
            "chaves_idempotencia", "contas_financeiras", "categorias_financeiras", "lancamentos"}) {
            assertTrue(VerificacaoUsuarioRls.TABELAS_FINANCEIRAS.contains(tabela),
                "verificação de startup não cobre " + tabela);
        }
    }

    @Test
    @DisplayName("RF-03 — o espelho H2 tem exatamente as mesmas colunas da V008 (sem divergir em silêncio)")
    void espelhoH2AcompanhaAMigration() throws IOException {
        Map<String, List<String>> postgres = colunas(V008);
        Map<String, List<String>> h2 = colunas(ESPELHO_H2);

        assertEquals(postgres.keySet(), h2.keySet(), "as duas definições precisam ter as mesmas tabelas");
        for (String tabela : postgres.keySet()) {
            assertEquals(postgres.get(tabela), h2.get(tabela),
                "colunas divergentes em " + tabela + " (V008 × espelho H2)");
        }
        assertTrue(ler(ESPELHO_H2).contains("resposta VARCHAR NOT NULL"),
            "o H2 não tem JSONB e CAST para JSON trata o texto como string: o espelho usa texto, NOT NULL como a V008");
    }
}
