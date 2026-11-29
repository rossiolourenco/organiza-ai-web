package br.com.organizaai.backend;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F0-T06 (A1) — guarda estática da configuração que mantém a RLS ligada, sem Docker.
 *
 * <p>Três coisas não podem regredir em silêncio: o usuário do banco sem default (`DB_USERNAME` obrigatório),
 * a verificação de startup ligada por padrão (e desligada só no perfil de teste PostgreSQL) e o runbook com
 * os passos de usuário restrito e backup. O comportamento em PostgreSQL é provado no CI; aqui garantimos que a
 * configuração/documentação não desapareça.</p>
 */
class ConfiguracaoRlsTests {

    private static final Path APPLICATION = Path.of("src", "main", "resources", "application.properties");
    private static final Path POSTGRES_IT =
        Path.of("src", "test", "resources", "application-postgres-it.properties");
    private static final Path DEPLOY = Path.of("..", "docs", "DEPLOY-VM-POSTGRESQL.md");
    private static final Path BACKUP = Path.of("..", "docs", "DEPLOY-VM-BACKUP.md");
    private static final Path INSTALL = Path.of("..", "docs", "DEPLOY-VM-INSTALLATION.md");
    private static final Path PRODUCTION = Path.of("..", "docs", "PRODUCTION-DEPLOYMENT.md");
    private static final Path ADMIN = Path.of("..", "docs", "ADMIN-DEPLOYMENT.md");

    static String ler(Path arquivo) throws IOException {
        assertTrue(Files.isRegularFile(arquivo), "arquivo ausente: " + arquivo.toAbsolutePath());
        return Files.readString(arquivo, StandardCharsets.UTF_8);
    }

    /** Linhas aparadas: comparação exata de `CHAVE=valor` (evita `organiza_ai` casar com `organiza_ai_app`). */
    static java.util.Set<String> linhas(String texto) {
        return texto.lines().map(String::strip).collect(java.util.stream.Collectors.toSet());
    }

    @Test
    @DisplayName("A1(a) — DB_USERNAME é obrigatório: sem default, o startup não cai em postgres")
    void usuarioDoBancoSemDefault() throws IOException {
        String propriedades = ler(APPLICATION);

        assertTrue(propriedades.contains("spring.datasource.username=${DB_USERNAME}"),
            "DB_USERNAME sem default");
        assertFalse(propriedades.contains("${DB_USERNAME:postgres}"),
            "não pode cair em postgres quando a variável falta");
        assertFalse(propriedades.contains("${DB_USERNAME:postgresql}"));
    }

    @Test
    @DisplayName("A1(b) — a verificação de usuário restrito existe, ligada por padrão")
    void verificacaoDeUsuarioRestritoLigada() throws IOException {
        String propriedades = ler(APPLICATION);
        assertTrue(propriedades.contains("app.rls.exigir-usuario-restrito=${RLS_EXIGIR_USUARIO_RESTRITO:true}"),
            "verificação de startup ligada por padrão, sobrescrevível por variável");

        String testePostgres = ler(POSTGRES_IT);
        assertTrue(testePostgres.contains("app.rls.exigir-usuario-restrito=false"),
            "o container de teste é superusuário de propósito: desligar só nesse perfil");
    }

    @Test
    @DisplayName("A1 — o runbook documenta usuário restrito, validação, backup e a janela de deploy")
    void runbookDocumentaUsuarioRestrito() throws IOException {
        String guia = ler(DEPLOY);

        assertTrue(guia.contains("organiza_ai_app"), "role da aplicação");
        assertTrue(guia.contains("rolbypassrls"), "validação de BYPASSRLS por pg_roles");
        assertTrue(guia.contains("relforcerowsecurity"), "validação de FORCE por pg_class");
        assertTrue(guia.contains("app.rls.exigir-usuario-restrito"),
            "a verificação de startup precisa estar documentada");
        assertTrue(guia.contains("organiza_ai_backup"), "role de backup documentada no guia");
    }

    @Test
    @DisplayName("A1/runbooks — todo runbook de deploy usa o usuário restrito, com remissão ao guia")
    void runbooksUsamUsuarioRestrito() throws IOException {
        for (Path runbook : new Path[] {INSTALL, PRODUCTION, ADMIN}) {
            String texto = ler(runbook);
            java.util.Set<String> linhas = linhas(texto);
            assertTrue(linhas.contains("DB_USERNAME=organiza_ai_app"),
                runbook.getFileName() + " deve usar DB_USERNAME=organiza_ai_app");
            for (String antigo : new String[] {"DB_USERNAME=organiza_ai", "DB_USERNAME=organiza"}) {
                assertFalse(linhas.contains(antigo),
                    runbook.getFileName() + " ainda manda " + antigo + " (a RLS seria ignorada)");
            }
            assertTrue(texto.contains("DEPLOY-VM-POSTGRESQL.md"),
                runbook.getFileName() + " precisa remeter a DEPLOY-VM-POSTGRESQL.md §2–3.1");
        }
    }

    @Test
    @DisplayName("Backup — o dump não usa o usuário da aplicação (FORCE filtraria/mataria o backup)")
    void backupNaoUsaUsuarioDaAplicacao() throws IOException {
        String backup = ler(BACKUP);

        assertTrue(backup.contains("BYPASSRLS") || backup.contains("runuser -u postgres")
                || backup.contains("sudo -u postgres"),
            "o dump precisa de role de backup com BYPASSRLS ou do superusuário postgres");
        assertTrue(backup.contains("ALTER DEFAULT PRIVILEGES FOR ROLE organiza_ai")
                && backup.contains("TO organiza_ai_backup"),
            "tabelas financeiras futuras precisam nascer legíveis pelo backup (SELECT default)");
        assertFalse(backup.contains("DB_USER=$(grep '^DB_USERNAME='"),
            "o dump não pode usar o DB_USERNAME da aplicação");
    }
}
