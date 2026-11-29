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

    static String ler(Path arquivo) throws IOException {
        assertTrue(Files.isRegularFile(arquivo), "arquivo ausente: " + arquivo.toAbsolutePath());
        return Files.readString(arquivo, StandardCharsets.UTF_8);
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
    @DisplayName("A1 — o runbook documenta usuário restrito, validação e a janela de deploy")
    void runbookDocumentaUsuarioRestrito() throws IOException {
        String guia = ler(DEPLOY);

        assertTrue(guia.contains("organiza_ai_app"), "role da aplicação");
        assertTrue(guia.contains("rolbypassrls"), "validação de BYPASSRLS por pg_roles");
        assertTrue(guia.contains("relforcerowsecurity"), "validação de FORCE por pg_class");
        assertTrue(guia.contains("app.rls.exigir-usuario-restrito"),
            "a verificação de startup precisa estar documentada");
        assertTrue(guia.contains("pg_dump") || guia.contains("backup"),
            "o efeito da RLS no backup precisa aparecer na janela de deploy");
    }

    @Test
    @DisplayName("Backup — o dump não usa o usuário da aplicação (FORCE filtraria/mataria o backup)")
    void backupNaoUsaUsuarioDaAplicacao() throws IOException {
        String backup = ler(BACKUP);

        assertTrue(backup.contains("BYPASSRLS") || backup.contains("runuser -u postgres")
                || backup.contains("sudo -u postgres"),
            "o dump precisa de role de backup com BYPASSRLS ou do superusuário postgres");
        assertFalse(backup.contains("DB_USER=$(grep '^DB_USERNAME='"),
            "o dump não pode usar o DB_USERNAME da aplicação");
    }
}
