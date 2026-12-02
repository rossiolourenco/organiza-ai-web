package br.com.organizaai.backend;

import br.com.organizaai.backend.financas.config.VerificacaoUsuarioRls;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F0-T09 (M5) — guarda estática de cobertura de RLS nas migrations, sem Docker.
 *
 * <p>Regra: toda tabela financeira precisa de `espaco_id` (exceto `espacos`, raiz do isolamento), `ENABLE` e
 * `FORCE ROW LEVEL SECURITY`, ao menos uma `CREATE POLICY` em alguma migration e presença em
 * {@link VerificacaoUsuarioRls#TABELAS_FINANCEIRAS} (a lista que a verificação de startup usa para recusar
 * aplicação dona/BYPASSRLS). Hoje cobre `espacos`/`espaco_membros` (V006 + V007),
 * `auditoria_financeira`/`chaves_idempotencia` (V008), `contas_financeiras` (V009) e `categorias_financeiras`
 * (V010).</p>
 *
 * <p>É a rede de segurança da Fase 1: uma tabela nova com `espaco_id` que esqueça política, `FORCE` ou a lista
 * de startup reprova a suíte nomeando a tabela. O teste roda no gate `--backend` (sem PostgreSQL), como as
 * guardas estáticas de `RlsMigrationTests` e `IdempotenciaBaseTests`.</p>
 */
class RlsCoberturaMigracoesTests {

    private static final Path MIGRACOES = Path.of("..", "database", "migrations");

    private static final Pattern TABELA = Pattern.compile(
        "CREATE\\s+TABLE\\s+(?:IF\\s+NOT\\s+EXISTS\\s+)?([a-zA-Z_][a-zA-Z0-9_]*)\\s*\\((.*?)\\)\\s*;",
        Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    private static final Pattern ESPACO_ID = Pattern.compile("\\bespaco_id\\b", Pattern.CASE_INSENSITIVE);

    private static final Pattern POLITICA = Pattern.compile(
        "CREATE\\s+POLICY\\s+[a-zA-Z_][a-zA-Z0-9_]*\\s+ON\\s+([a-zA-Z_][a-zA-Z0-9_]*)",
        Pattern.CASE_INSENSITIVE);

    @Test
    @DisplayName("M5 — as migrations atuais cobrem RLS, FORCE e política para toda tabela financeira")
    void migracoesAtuaisCobremTodaTabelaFinanceira() throws IOException {
        String ddl = migracoes();

        validar(ddl, VerificacaoUsuarioRls.TABELAS_FINANCEIRAS);

        Map<String, String> tabelas = tabelas(ddl);
        assertTrue(tabelas.keySet().containsAll(VerificacaoUsuarioRls.TABELAS_FINANCEIRAS),
            "toda tabela da lista de startup precisa nascer em uma migration: " + tabelas.keySet());
        assertFalse(ESPACO_ID.matcher(tabelas.get("espacos")).find(),
            "espacos é a raiz do isolamento e não tem espaco_id; a cobertura dele é pela lista de startup/política");
    }

    @Test
    @DisplayName("M5/F1-T02 — a FK do pai de categoria é composta com espaco_id (pai não cruza espaço)")
    void categoriaTemFkCompostaPorEspaco() throws IOException {
        String ddl = CategoriasBaseTests.semComentarios(migracoes())
            .replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);

        assertTrue(ddl.contains("UNIQUE (ESPACO_ID, ID)"),
            "a FK composta precisa do único (espaco_id, id) como destino");
        assertTrue(ddl.contains("FOREIGN KEY (ESPACO_ID, CATEGORIA_PAI_ID)"
                + " REFERENCES CATEGORIAS_FINANCEIRAS(ESPACO_ID, ID)"),
            "a FK composta é a camada de banco que impede pai de outro espaço");
    }

    @Test
    @DisplayName("M5/F1-T03 — as FKs de lançamento para conta/categoria são compostas com espaco_id")
    void lancamentoTemFkCompostaPorEspaco() throws IOException {
        String ddl = CategoriasBaseTests.semComentarios(migracoes())
            .replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);

        assertTrue(ddl.contains("UNIQUE (ESPACO_ID, ID)"),
            "a FK composta da conta precisa do único (espaco_id, id) como destino");
        assertTrue(ddl.contains("FOREIGN KEY (ESPACO_ID, CONTA_ID)"
                + " REFERENCES CONTAS_FINANCEIRAS(ESPACO_ID, ID)"),
            "a FK composta é a camada de banco que impede conta de outro espaço");
        assertTrue(ddl.contains("FOREIGN KEY (ESPACO_ID, CATEGORIA_ID)"
                + " REFERENCES CATEGORIAS_FINANCEIRAS(ESPACO_ID, ID)"),
            "a FK composta é a camada de banco que impede categoria de outro espaço");
    }

    @Test
    @DisplayName("M5/F1-T03 — a exceção de PII da trilha é por coluna e limitada por idade")
    void excecaoDePiiPorColunaEIdade() throws IOException {
        String ddl = CategoriasBaseTests.semComentarios(migracoes())
            .replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);

        assertTrue(ddl.contains("GRANT UPDATE (IP, USER_AGENT) ON AUDITORIA_FINANCEIRA TO ORGANIZA_AI_APP"));
        assertFalse(ddl.contains("GRANT UPDATE ON AUDITORIA_FINANCEIRA"),
            "a trilha não recebe UPDATE de tabela");
        assertTrue(ddl.contains("ESPACO_ID = NULLIF(CURRENT_SETTING(''APP.ESPACO_ID'', TRUE), '''')::BIGINT"));
        assertTrue(ddl.contains("OCORRIDO_EM < NOW() - INTERVAL ''6 MONTHS''"));
    }

    @Test
    @DisplayName("A1/A6 — o trigger da trilha compara as colunas de forma genérica (não uma lista fixa)")
    void triggerDaTrilhaCobreQualquerColuna() throws IOException {
        String ddl = CategoriasBaseTests.semComentarios(migracoes())
            .replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);

        assertTrue(ddl.contains("TO_JSONB(NEW) - 'IP' - 'USER_AGENT' - 'ATOR_USUARIO_ID'"),
            "a comparação genérica cobre uma coluna nova sem editar o trigger");
        assertTrue(ddl.contains("IS DISTINCT FROM (TO_JSONB(OLD) - 'IP' - 'USER_AGENT' - 'ATOR_USUARIO_ID')"),
            "o lado OLD usa a mesma comparação");
        assertFalse(ddl.contains("OR NEW.ENTIDADE IS DISTINCT FROM OLD.ENTIDADE"),
            "o trigger não pode voltar à lista fixa de colunas");
        assertTrue(ddl.contains("NEW.ATOR_USUARIO_ID IS NOT NULL"),
            "o ator só pode ser anulado (FK da exclusão de conta), nunca trocado");
    }

    @Test
    @DisplayName("A4 — INSERT e UPDATE de lançamento exigem as DUAS colunas de autoria")
    void autoriaExigidaNasDuasOperacoes() throws IOException {
        String ddl = CategoriasBaseTests.semComentarios(migracoes())
            .replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
        String insercao = trecho(ddl, "CREATE POLICY LANCAMENTOS_INSERCAO",
            "CREATE POLICY LANCAMENTOS_ALTERACAO");
        String alteracao = trecho(ddl, "CREATE POLICY LANCAMENTOS_ALTERACAO",
            "CREATE POLICY LANCAMENTOS_EXCLUSAO");

        for (String politica : List.of(insercao, alteracao)) {
            assertTrue(politica.contains("CRIADO_POR IS NULL"),
                "criado_por precisa ser validado: " + politica);
            assertTrue(politica.contains("ATUALIZADO_POR IS NULL"),
                "atualizado_por precisa ser validado: " + politica);
            assertTrue(politica.contains("APP.USUARIO_ID"),
                "a autoria é comparada com o usuário do contexto: " + politica);
        }
    }

    /** Recorte de um trecho entre dois marcadores (falha alto se os marcadores sumirem). */
    private static String trecho(String texto, String inicio, String fim) {
        int de = texto.indexOf(inicio);
        int ate = texto.indexOf(fim);
        assertTrue(de >= 0, "marcador inicial ausente: " + inicio);
        assertTrue(ate > de, "marcador final ausente/depois do inicial: " + fim);
        return texto.substring(de, ate);
    }

    @Test
    @DisplayName("M5 — tabela com espaco_id fora da lista de startup falha nomeando a tabela")
    void tabelaComEspacoIdForaDaListaFalha() {
        String ddl = "CREATE TABLE IF NOT EXISTS contas_financeiras ("
            + "id BIGSERIAL PRIMARY KEY, espaco_id BIGINT NOT NULL, nome VARCHAR(80));";

        IllegalStateException falha = assertThrows(IllegalStateException.class,
            () -> validar(ddl, List.of("espacos")));

        assertTrue(falha.getMessage().contains("contas_financeiras"), falha.getMessage());
        assertTrue(falha.getMessage().contains("TABELAS_FINANCEIRAS"), falha.getMessage());
    }

    @Test
    @DisplayName("M5 — tabela da lista sem FORCE ROW LEVEL SECURITY falha nomeando a tabela")
    void tabelaSemForceFalha() {
        String ddl = "CREATE TABLE IF NOT EXISTS contas_financeiras ("
            + "id BIGSERIAL PRIMARY KEY, espaco_id BIGINT NOT NULL);"
            + " ALTER TABLE contas_financeiras ENABLE ROW LEVEL SECURITY;";

        IllegalStateException falha = assertThrows(IllegalStateException.class,
            () -> validar(ddl, List.of("contas_financeiras")));

        assertTrue(falha.getMessage().contains("contas_financeiras"), falha.getMessage());
        assertTrue(falha.getMessage().contains("FORCE"), falha.getMessage());
    }

    @Test
    @DisplayName("M5 — tabela com RLS/FORCE mas sem CREATE POLICY falha (a política vazia é inócua)")
    void tabelaSemPoliticaFalha() {
        String ddl = "CREATE TABLE IF NOT EXISTS contas_financeiras ("
            + "id BIGSERIAL PRIMARY KEY, espaco_id BIGINT NOT NULL);"
            + " ALTER TABLE contas_financeiras ENABLE ROW LEVEL SECURITY;"
            + " ALTER TABLE contas_financeiras FORCE ROW LEVEL SECURITY;";

        IllegalStateException falha = assertThrows(IllegalStateException.class,
            () -> validar(ddl, List.of("contas_financeiras")));

        assertTrue(falha.getMessage().contains("contas_financeiras"), falha.getMessage());
        assertTrue(falha.getMessage().contains("CREATE POLICY"), falha.getMessage());
    }

    // ---------------------------------------------------------------- apoio

    /**
     * Valida o DDL inteiro contra a lista de tabelas financeiras da verificação de startup.
     *
     * @throws IllegalStateException na primeira tabela que viole a regra (mensagem cita a tabela)
     */
    static void validar(String ddl, List<String> tabelasFinanceiras) {
        Map<String, String> tabelas = tabelas(ddl);
        if (tabelas.isEmpty()) {
            throw new IllegalStateException(
                "Nenhum CREATE TABLE encontrado em database/migrations; a guarda de RLS não pode passar vazia.");
        }

        Set<String> esperadas = tabelasFinanceiras.stream()
            .map(nome -> nome.toLowerCase(Locale.ROOT))
            .collect(Collectors.toCollection(HashSet::new));

        for (Map.Entry<String, String> tabela : tabelas.entrySet()) {
            if (ESPACO_ID.matcher(tabela.getValue()).find() && !esperadas.contains(tabela.getKey())) {
                throw new IllegalStateException("A tabela '" + tabela.getKey()
                    + "' declara espaco_id mas não está em VerificacaoUsuarioRls.TABELAS_FINANCEIRAS; "
                    + "a RLS e a verificação de startup não a cobrem.");
            }
        }

        Set<String> comPolitica = new HashSet<>();
        Matcher politica = POLITICA.matcher(ddl);
        while (politica.find()) {
            comPolitica.add(politica.group(1).toLowerCase(Locale.ROOT));
        }

        String maiusculo = ddl.toUpperCase(Locale.ROOT);
        for (String tabela : esperadas) {
            if (!tabelas.containsKey(tabela)) {
                throw new IllegalStateException("A tabela financeira '" + tabela
                    + "' da lista de startup não nasce em nenhuma migration de database/migrations.");
            }
            String nome = tabela.toUpperCase(Locale.ROOT);
            if (!maiusculo.contains("ALTER TABLE " + nome + " ENABLE ROW LEVEL SECURITY")) {
                throw new IllegalStateException("A tabela financeira '" + tabela
                    + "' não tem ENABLE ROW LEVEL SECURITY em nenhuma migration.");
            }
            if (!maiusculo.contains("ALTER TABLE " + nome + " FORCE ROW LEVEL SECURITY")) {
                throw new IllegalStateException("A tabela financeira '" + tabela
                    + "' não tem FORCE ROW LEVEL SECURITY em nenhuma migration.");
            }
            if (!comPolitica.contains(tabela)) {
                throw new IllegalStateException("A tabela financeira '" + tabela
                    + "' não tem CREATE POLICY em nenhuma migration.");
            }
        }
    }

    /** Tabelas criadas nas migrations, com o corpo da definição (sem comentários de linha). */
    static Map<String, String> tabelas(String ddl) {
        String semComentarios = CategoriasBaseTests.semComentarios(ddl);
        Map<String, String> tabelas = new LinkedHashMap<>();
        Matcher tabela = TABELA.matcher(semComentarios);
        while (tabela.find()) {
            tabelas.put(tabela.group(1).toLowerCase(Locale.ROOT), tabela.group(2));
        }
        return tabelas;
    }

    /** Concatena as migrations versionadas em ordem. */
    static String migracoes() throws IOException {
        assertTrue(Files.isDirectory(MIGRACOES), "pasta de migrations ausente: " + MIGRACOES.toAbsolutePath());
        try (Stream<Path> arquivos = Files.list(MIGRACOES)) {
            return arquivos
                .filter(arquivo -> arquivo.getFileName().toString().matches("V\\d+__.*\\.sql"))
                .sorted()
                .map(RlsCoberturaMigracoesTests::ler)
                .collect(Collectors.joining("\n"));
        }
    }

    private static String ler(Path arquivo) {
        try {
            return Files.readString(arquivo, StandardCharsets.UTF_8);
        } catch (IOException falha) {
            throw new UncheckedIOException("Falha ao ler a migration " + arquivo, falha);
        }
    }
}
