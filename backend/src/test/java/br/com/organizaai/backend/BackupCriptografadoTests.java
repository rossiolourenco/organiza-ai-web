package br.com.organizaai.backend;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * F1-T14 (DD-10) — guarda estática do backup criptografado (age + Backblaze B2), sem Docker e sem a VM.
 *
 * <p>O que não pode regredir em silêncio: o dump ser cifrado <b>antes</b> de sair da VM (e o arquivo em claro ser
 * apagado), o SHA-256 do <code>.age</code> gravar ao lado e no log, o script não aceitar a chave privada do age na
 * VM nem usar a senha da aplicação, os segredos ficarem {@code 0600} com exemplos sem valor real, o serviço
 * endurecido (valor efetivo) e o timer diário persistente. A execução real (instalar, rodar o backup, baixar e
 * restaurar) é do dono e não é provada aqui.</p>
 */
class BackupCriptografadoTests {

    private static final Path DIR = Path.of("..", "docs", "deploy", "backup");
    private static final Path SCRIPT = DIR.resolve("organiza-backup.sh");
    private static final Path SERVICO = DIR.resolve("organiza-ai-backup.service");
    private static final Path TIMER = DIR.resolve("organiza-ai-backup.timer");
    private static final Path ENV_EXEMPLO = DIR.resolve("backup-env.example");
    private static final Path RCLONE_EXEMPLO = DIR.resolve("rclone.conf.example");
    private static final Path README = DIR.resolve("README.md");
    private static final Path GUIA = Path.of("..", "docs", "DEPLOY-VM-BACKUP.md");
    private static final Path GITIGNORE = Path.of("..", ".gitignore");

    private static String ler(Path arquivo) throws IOException {
        assertTrue(Files.isRegularFile(arquivo), "arquivo ausente: " + arquivo.toAbsolutePath());
        return Files.readString(arquivo, StandardCharsets.UTF_8);
    }

    private static int posicao(String texto, String trecho) {
        int indice = texto.indexOf(trecho);
        assertTrue(indice >= 0, "trecho ausente: " + trecho);
        return indice;
    }

    /** Útil para detectar valores duplicados: no systemd, a última diretiva efetiva vence. */
    private static String valorEfetivo(String conteudo, String chave) {
        String prefixo = chave + "=";
        String valor = null;
        for (String linha : conteudo.lines().toList()) {
            String limpa = linha.strip();
            if (limpa.startsWith("#") || !limpa.startsWith(prefixo)) {
                continue;
            }
            valor = limpa.substring(prefixo.length());
        }
        assertTrue(valor != null, "diretiva ausente: " + chave);
        return valor;
    }

    private static void semChavePrivada(String conteudo, Path arquivo) {
        assertFalse(conteudo.contains("AGE-SECRET-KEY-1"),
            arquivo.getFileName() + " não pode conter chave privada age (vai para a VM?)");
    }

    @Test
    @DisplayName("A1 — o dump é cifrado, tem SHA-256 ao lado e o arquivo em claro é apagado antes do envio")
    void scriptCifraAntesDeEnviar() throws IOException {
        String script = ler(SCRIPT);

        assertTrue(script.startsWith("#!/usr/bin/env bash"), "shebang do script");
        assertTrue(script.contains("set -euo pipefail"), "falha fechado com variável não definida");
        assertTrue(script.contains("umask 077"), "arquivos e log nascem 0600");
        assertTrue(script.contains("age --encrypt --recipients-file"), "age com a chave pública do dono");
        assertFalse(script.contains("--passphrase"), "não usa senha compartilhada (a chave é do dono)");
        assertTrue(script.contains("apagar_claro \"$ARQUIVO\""), "o dump em claro é apagado");
        assertTrue(script.contains("shred -u"), "tenta sobrescrever o claro quando o shred existe");
        assertTrue(script.contains("sha256sum \"$CRIPTOGRAFADO\""), "calcula o SHA-256 do .age");
        assertTrue(script.contains("ARQUIVO_HASH=\"$CRIPTOGRAFADO.sha256\""), "hash ao lado do .age");
        assertTrue(script.contains("chmod 600 \"$ARQUIVO_HASH\""), "hash local 0600");
        assertTrue(script.contains("sha256=$HASH"), "hash no log/OK");

        int cifra = posicao(script, "age --encrypt");
        int remocao = posicao(script, "apagar_claro \"$ARQUIVO\"");
        int envio = posicao(script, "copyto \"$CRIPTOGRAFADO\"");
        assertTrue(cifra < remocao, "cifra antes de apagar o dump em claro");
        assertTrue(remocao < envio, "o dump em claro não pode esperar o envio para ser apagado");
        assertFalse(script.contains("copyto \"$ARQUIVO\""), "o dump em claro nunca é enviado");
        assertTrue(script.contains("Hash local: $ARQUIVO_HASH"), "instrução de guardar o hash fora da VM");
    }

    @Test
    @DisplayName("A2 — integridade, poda cedo, trava, loopback e só copyto de um arquivo")
    void scriptVerificaERetem() throws IOException {
        String script = ler(SCRIPT);

        assertTrue(script.contains("pg_dump -h \"$DB_HOST\" -U \"$BACKUP_DB_USER\""),
            "dump com a role de backup (nunca o usuário da aplicação)");
        assertTrue(script.contains("--no-password"),
            "sem senha no terminal: a PGPASSWORD vem do ambiente ou o dump falha");
        assertTrue(script.contains("pg_restore -l"), "o dump é legível pelo pg_restore");
        assertTrue(script.contains("TABLE public espacos"), "smoke do conteúdo sob RLS");
        assertTrue(script.contains("TABLE public contas_financeiras"), "smoke das tabelas financeiras");
        assertTrue(script.contains("TABLE public lancamentos"), "smoke dos lançamentos");
        assertTrue(script.contains("RETENCAO_DIAS:-14"), "retenção local padrão de 14 dias");
        assertTrue(script.contains("-mtime +\"$RETENCAO_DIAS\""), "a poda usa a retenção configurada");
        assertTrue(script.contains("-maxdepth 1 -xdev"), "poda não desce nem cruza filesystem");
        assertTrue(script.contains("organiza_ai-*.dump.age.sha256"), "poda cobre o .sha256");
        assertTrue(script.contains("limpar_claros_antigos \"$ARQUIVO\""),
            "falha de cifra remove os claros anteriores");
        assertTrue(script.contains("flock -n 9"), "uma execução por vez");
        assertTrue(script.contains("--verificar"), "pré-voo executável pelo dono");
        assertFalse(script.contains("rclone delete") || script.contains("rclone purge"),
            "o script não apaga objetos no B2 (retenção remota é do bucket)");
        assertTrue(script.contains("PGSSLMODE") && script.contains("verify-full"),
            "host fora de loopback exige TLS verificado");

        for (String linha : script.lines().toList()) {
            if (linha.contains("rclone") && !linha.contains("copyto")) {
                assertFalse(linha.contains(" copy ") || linha.contains(" sync "),
                    "rclone só pode enviar UM arquivo por copyto: " + linha.strip());
            }
        }
        int env = posicao(script, ". \"$ENV_FILE\"");
        int dir = posicao(script, "DIR=${BACKUP_DIR");
        assertTrue(env < dir, "backup.env é carregado antes de DIR/LOG/retenção (o arquivo pode configurá-los)");
        assertFalse(script.contains("set -a"), "não exporta a senha da role para todos os filhos");

        int poda = posicao(script, "\npodar_local\n");
        int cifra = posicao(script, "age --encrypt");
        assertTrue(poda < cifra, "a poda roda antes de gerar/cifrar o dump novo");
        assertTrue(script.contains("trap '"), "limpa arquivos parciais em SIGTERM/SIGINT");
        assertTrue(script.contains("TERM INT"), "trap nos dois sinais");
    }

    @Test
    @DisplayName("A3 — chave privada e senhas: só a pública na VM, fingerprint e nada de segredo no log")
    void scriptNaoVazaSegredo() throws IOException {
        String script = ler(SCRIPT);

        semChavePrivada(script, SCRIPT);
        assertTrue(script.contains("AGE-SECRET-KEY"), "o script recusa a chave privada no destinatário");
        assertFalse(script.contains("age-keygen"), "a chave privada não é gerada na VM");
        assertFalse(script.contains("age --decrypt") || script.contains("age -d"),
            "a VM não decifra backup (a chave privada é do dono)");
        for (String variavel : new String[] {"AGE_SECRET_KEY", "AGE_IDENTITY", "SOPS_AGE_KEY_FILE"}) {
            assertTrue(script.contains(variavel), "recusa " + variavel + " no ambiente");
        }
        assertTrue(script.contains("/etc/organiza-ai/*.key"), "recusa identidade óbvia em /etc");
        assertTrue(script.contains("FINGERPRINT_AGE"), "registra o fingerprint público do destinatário");
        assertTrue(script.contains("DONO_AGE") && script.contains("PERM_AGE"),
            "confere dono/permissão do arquivo de destinatários");
        assertTrue(script.contains("stat -c '%a'"), "confere a permissão dos segredos");
        assertTrue(script.contains("= \"600\""), "exige 0600 para backup.env e rclone.conf");
        assertTrue(script.contains("BACKUP_DB_USER"), "role de backup dedicada");
        assertTrue(script.contains("unset BACKUP_DB_PASSWORD"),
            "a senha não é exportada para age/rclone");
        assertFalse(script.contains("DB_USERNAME=") || script.contains("DB_PASSWORD="),
            "nunca usa o usuário/senha da aplicação");

        for (String linha : script.lines().toList()) {
            semSegredoNaMensagem(linha);
        }
    }

    /** A mensagem de log/echo/falhar não pode interpolar a senha (o nome da variável em texto é aceitável). */
    private static void semSegredoNaMensagem(String linha) {
        for (String chave : new String[] {"log \"", "echo \"", "falhar "}) {
            int inicio = linha.indexOf(chave);
            if (inicio < 0) {
                continue;
            }
            String resto = linha.substring(inicio + chave.length());
            String mensagem;
            if ("falhar ".equals(chave)) {
                resto = resto.replaceFirst("^\\d+\\s*", "");
                int abre = resto.indexOf('"');
                int fecha = abre >= 0 ? resto.indexOf('"', abre + 1) : -1;
                mensagem = abre >= 0 && fecha > abre ? resto.substring(abre + 1, fecha) : resto;
            } else {
                int fecha = resto.indexOf('"');
                mensagem = fecha >= 0 ? resto.substring(0, fecha) : resto;
            }
            assertFalse(mensagem.contains("$BACKUP_DB_PASSWORD") || mensagem.contains("${BACKUP_DB_PASSWORD")
                    || mensagem.contains("$PGPASSWORD") || mensagem.contains("${PGPASSWORD")
                    || mensagem.contains("$SECRET"),
                "log/echo/falhar não pode interpolar segredo: " + linha.strip());
        }
    }

    @Test
    @DisplayName("A4 — serviço endurecido pelo valor efetivo e timer diário persistente")
    void unidadesSystemd() throws IOException {
        String servico = ler(SERVICO);

        assertEquals("oneshot", valorEfetivo(servico, "Type"));
        assertEquals("root", valorEfetivo(servico, "User"));
        assertEquals("0077", valorEfetivo(servico, "UMask"));
        assertEquals("/usr/local/bin/organiza-backup.sh", valorEfetivo(servico, "ExecStart"));
        assertEquals("file:/opt/organiza-ai/current/docs/DEPLOY-VM-BACKUP.md",
            valorEfetivo(servico, "Documentation"));
        assertEquals("TZ=America/Sao_Paulo", valorEfetivo(servico, "Environment"));
        assertEquals("", valorEfetivo(servico, "CapabilityBoundingSet"), "sem capabilities");
        assertEquals("yes", valorEfetivo(servico, "PrivateDevices"));
        assertEquals("yes", valorEfetivo(servico, "PrivateTmp"));
        assertEquals("yes", valorEfetivo(servico, "ProtectHome"));
        assertEquals("strict", valorEfetivo(servico, "ProtectSystem"));
        assertEquals("invisible", valorEfetivo(servico, "ProtectProc"));
        assertEquals("pid", valorEfetivo(servico, "ProcSubset"));
        assertEquals("yes", valorEfetivo(servico, "NoNewPrivileges"));
        assertEquals("yes", valorEfetivo(servico, "RestrictNamespaces"));
        assertEquals("AF_INET AF_INET6 AF_UNIX", valorEfetivo(servico, "RestrictAddressFamilies"));
        assertEquals("@system-service", valorEfetivo(servico, "SystemCallFilter"));
        assertEquals("0", valorEfetivo(servico, "LimitCORE"));
        assertEquals("/var/backups/organiza-ai /var/log/organiza-ai",
            valorEfetivo(servico, "ReadWritePaths"));
        assertTrue(valorEfetivo(servico, "TimeoutStartSec").matches("\\d+"));

        String timer = ler(TIMER);
        assertEquals("*-*-* 02:30:00 America/Sao_Paulo", valorEfetivo(timer, "OnCalendar"));
        assertEquals("true", valorEfetivo(timer, "Persistent"));
        assertEquals("300", valorEfetivo(timer, "RandomizedDelaySec"));
        assertEquals("organiza-ai-backup.service", valorEfetivo(timer, "Unit"));
    }

    @Test
    @DisplayName("A5 — exemplos sem segredo, .gitignore cobre chaves/config e nenhum artefato tem chave privada")
    void exemplosSemSegredo() throws IOException {
        String env = ler(ENV_EXEMPLO);
        assertTrue(env.contains("BACKUP_DB_USER=organiza_ai_backup"), "role de backup no exemplo");
        assertTrue(env.contains("BACKUP_DB_PASSWORD=<"), "senha como marcador");
        assertTrue(env.contains("BACKUP_B2_REMOTE="), "destino do B2 no exemplo");

        String rclone = ler(RCLONE_EXEMPLO);
        assertTrue(rclone.contains("type = s3"), "API S3 (DD-10)");
        assertTrue(rclone.contains("provider = Backblaze"), "Backblaze B2");
        assertTrue(rclone.contains("access_key_id = <"), "application key como marcador");
        assertTrue(rclone.contains("secret_access_key = <"), "segredo como marcador");
        assertTrue(rclone.contains("deleteFiles"), "exemplo lembra que a key não pode apagar");

        String gitignore = ler(GITIGNORE);
        for (String padrao : new String[] {"*.age.key", "age-recipient.txt", "backup.env", "rclone.conf"}) {
            assertTrue(gitignore.lines().map(String::strip).anyMatch(padrao::equals),
                ".gitignore precisa ignorar " + padrao);
        }

        for (Path arquivo : new Path[] {SCRIPT, SERVICO, TIMER, ENV_EXEMPLO, RCLONE_EXEMPLO, README, GUIA, GITIGNORE}) {
            semChavePrivada(ler(arquivo), arquivo);
        }
    }

    @Test
    @DisplayName("A6 — o README instala com dono/permissão, hash off-VM e imutabilidade")
    void readmeInstala() throws IOException {
        String readme = ler(README);

        assertTrue(readme.contains("organiza-backup.sh"), "script");
        assertTrue(readme.contains("organiza-ai-backup.service"), "serviço");
        assertTrue(readme.contains("organiza-ai-backup.timer"), "timer");
        assertTrue(readme.contains("backup-env.example") && readme.contains("rclone.conf.example"),
            "exemplos de configuração");
        assertTrue(readme.contains("install -m 0750"), "instala o script como 0750");
        assertTrue(readme.contains("0600"), "segredos 0600");
        assertTrue(readme.contains(
            "[ -d /var/log/organiza-ai ] || install -d -m 0750 -o organiza -g organiza /var/log/organiza-ai"),
            "cria o log com o dono do backend se faltar");
        assertFalse(readme.contains("-o root -g root /var/log/organiza-ai"),
            "não pode trocar o dono de /var/log/organiza-ai (backend perde o log)");
        assertTrue(readme.contains("--verificar"), "pré-voo documentado");
        assertTrue(readme.contains("sha256") && readme.contains("fora da VM"),
            "hash guardado fora da VM");
        assertTrue(readme.contains("deleteFiles"), "application key sem deleteFiles");
        assertTrue(readme.contains("Object Lock") || readme.contains("Object Lock".toLowerCase()),
            "Object Lock exigido");
        assertTrue(readme.toLowerCase().contains("versioning"), "versioning exigido");
    }

    @Test
    @DisplayName("CA-dono — o guia ensina chave fora da VM e a restauração do arquivo baixado")
    void guiaDeRestauracao() throws IOException {
        String guia = ler(GUIA);

        assertTrue(guia.contains("DD-10"), "decisão do dono citada");
        assertTrue(guia.contains("age"), "criptografia");
        assertTrue(guia.contains("age --decrypt"), "procedimento de decifra");
        assertTrue(guia.contains("fora da VM"), "custódia da chave privada");
        assertTrue(guia.contains("B2") || guia.contains("Backblaze"), "cópia externa");
        assertTrue(guia.contains("rclone"), "cliente do B2");
        assertTrue(guia.contains("baixado") || guia.contains("baixada"), "teste com o arquivo do B2");
        assertTrue(guia.contains("pg_restore"), "restauração");
        assertTrue(guia.contains("--no-owner --no-acl"),
            "teste isolado restaura sem donos/ACLs de roles que podem não existir");
        assertTrue(guia.contains("./organiza_ai-AAAAmmdd-HHMMSS.dump.age"),
            "download com o nome do arquivo como destino");
        assertTrue(guia.contains("sha256sum -c"), "hash conferido antes de decifrar");
        assertTrue(guia.contains("organiza_ai_restore_test"), "banco isolado");
        assertTrue(guia.contains("DELETE FROM sessoes"), "sessões restauradas são apagadas");
        assertTrue(guia.contains("DELETE FROM tentativas_login"), "tentativas antigas são limpas");
        assertTrue(guia.contains("rotacion"), "senhas/segredos rotacionados quando o backup é antigo");
        assertTrue(guia.contains("trg_auditoria_financeira_somente_pii"), "trigger da auditoria conferido");
        assertTrue(guia.contains("14"), "retenção local");
        assertTrue(guia.contains("0600") && guia.contains("0700"), "permissões");
        assertTrue(guia.contains("docs/deploy/backup/"), "aponta os artefatos versionados");
        assertTrue(guia.contains("install -d -m 0700 -o root -g root /etc/organiza-ai /var/backups/organiza-ai"),
            "segredos/backup em root 0700");
        assertTrue(guia.contains(
            "[ -d /var/log/organiza-ai ] || install -d -m 0750 -o organiza -g organiza /var/log/organiza-ai"),
            "log criado com o dono do backend");
        assertFalse(guia.contains("-o root -g root /var/log/organiza-ai"),
            "não pode trocar o dono de /var/log/organiza-ai (backend perde o log)");
        assertTrue(guia.contains("contas_financeiras") && guia.contains("lancamentos"),
            "smoke e restauração cobrem as tabelas financeiras");
        assertTrue(guia.contains("America/Sao_Paulo"), "fuso do timer/log registrado");
        assertTrue(guia.contains("systemctl"), "operação das unidades");
        assertTrue(guia.contains("BYPASSRLS"), "mantém a role dedicada de backup");
        assertTrue(guia.contains("deleteFiles"), "application key sem deleteFiles");
        assertTrue(guia.contains("Object Lock"), "Object Lock exigido");
        assertTrue(guia.toLowerCase().contains("versioning"), "Versioning exigido");
        assertTrue(guia.contains("fingerprint"), "fingerprint público registrado");
        assertTrue(guia.contains("shred"), "limitação do shred documentada");
        assertTrue(guia.contains("backup.env"), "precedência do backup.env documentada");
        assertTrue(guia.contains("SEGURANCA-LGPD"), "LGPD do backup referenciada");
    }
}
