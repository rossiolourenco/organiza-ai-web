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
 * F1-T14 (DD-10) — guarda estática do backup criptografado (age + Backblaze B2), sem Docker e sem a VM.
 *
 * <p>O que não pode regredir em silêncio: o dump ser cifrado <b>antes</b> de sair da VM (e o arquivo em claro ser
 * apagado), o script não aceitar a chave privada do age na VM nem usar a senha da aplicação, os segredos ficarem
 * {@code 0600} com exemplos sem valor real, o serviço endurecido e o timer diário persistente. A execução real
 * (instalar, rodar o backup, baixar e restaurar) é do dono e não é provada aqui.</p>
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

    private static String ler(Path arquivo) throws IOException {
        assertTrue(Files.isRegularFile(arquivo), "arquivo ausente: " + arquivo.toAbsolutePath());
        return Files.readString(arquivo, StandardCharsets.UTF_8);
    }

    private static int posicao(String texto, String trecho) {
        int indice = texto.indexOf(trecho);
        assertTrue(indice >= 0, "trecho ausente: " + trecho);
        return indice;
    }

    /** A última ocorrência importa: o dump em claro é removido também no caminho de falha do `pg_dump`. */
    private static int ultimaPosicao(String texto, String trecho) {
        int indice = texto.lastIndexOf(trecho);
        assertTrue(indice >= 0, "trecho ausente: " + trecho);
        return indice;
    }

    private static void semChavePrivada(String conteudo, Path arquivo) {
        assertFalse(conteudo.contains("AGE-SECRET-KEY-1"),
            arquivo.getFileName() + " não pode conter chave privada age (vai para a VM?)");
    }

    @Test
    @DisplayName("A1 — o dump é cifrado com age antes de qualquer envio e o arquivo em claro é apagado")
    void scriptCifraAntesDeEnviar() throws IOException {
        String script = ler(SCRIPT);

        assertTrue(script.startsWith("#!/usr/bin/env bash"), "shebang do script");
        assertTrue(script.contains("set -euo pipefail"), "falha fechado com variável não definida");
        assertTrue(script.contains("umask 077"), "arquivos e log nascem 0600");
        assertTrue(script.contains("age --encrypt --recipients-file"), "age com a chave pública do dono");
        assertFalse(script.contains("--passphrase"), "não usa senha compartilhada (a chave é do dono)");
        assertTrue(script.contains("rm -f \"$ARQUIVO\""), "o dump em claro é removido");

        int cifra = posicao(script, "age --encrypt");
        int remocao = ultimaPosicao(script, "rm -f \"$ARQUIVO\"");
        int envio = posicao(script, "copyto \"$CRIPTOGRAFADO\"");
        assertTrue(cifra < remocao, "cifra antes de apagar o dump em claro");
        assertTrue(remocao < envio, "o dump em claro não pode esperar o envio para ser apagado");
        assertFalse(script.contains("copyto \"$ARQUIVO\""), "o dump em claro nunca é enviado");
    }

    @Test
    @DisplayName("A2 — integridade das três tabelas, poda cedo, trava de execução e preparo do dump")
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
        assertTrue(script.contains("limpar_claros_antigos \"$ARQUIVO\""),
            "falha de cifra remove os claros anteriores");
        assertTrue(script.contains("flock -n 9"), "uma execução por vez");
        assertTrue(script.contains("--verificar"), "pré-voo executável pelo dono");
        assertFalse(script.contains("rclone delete") || script.contains("rclone purge"),
            "o script não apaga objetos no B2 (retenção remota é do bucket)");

        int poda = posicao(script, "\npodar_local\n");
        int cifra = posicao(script, "age --encrypt");
        assertTrue(poda < cifra, "a poda roda antes de gerar/cifrar o dump novo");
        assertTrue(script.contains("trap '"), "limpa arquivos parciais em SIGTERM/SIGINT");
        assertTrue(script.contains("TERM INT"), "trap nos dois sinais");
    }

    @Test
    @DisplayName("A3 — chave privada e senhas: só a pública na VM e nada de segredo no log")
    void scriptNaoVazaSegredo() throws IOException {
        String script = ler(SCRIPT);

        semChavePrivada(script, SCRIPT);
        assertTrue(script.contains("AGE-SECRET-KEY"), "o script recusa a chave privada no destinatário");
        assertFalse(script.contains("age-keygen"), "a chave privada não é gerada na VM");
        assertFalse(script.contains("age --decrypt") || script.contains("age -d"),
            "a VM não decifra backup (a chave privada é do dono)");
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
    @DisplayName("A4 — serviço oneshot endurecido e timer diário persistente")
    void unidadesSystemd() throws IOException {
        String servico = ler(SERVICO);

        assertTrue(servico.contains("Type=oneshot"), "backup não é daemon");
        assertTrue(servico.contains("User=root"), "precisa ler os segredos 0600 e rodar o pg_dump");
        assertTrue(servico.contains("ExecStart=/usr/local/bin/organiza-backup.sh"), "caminho instalado");
        assertTrue(servico.contains("Documentation=file:/opt/organiza-ai/current/docs/DEPLOY-VM-BACKUP.md"),
            "documentação no layout de release (/opt/organiza-ai/current)");
        assertTrue(servico.contains("Environment=TZ=America/Sao_Paulo"),
            "log e timer no mesmo fuso");
        assertTrue(servico.contains("UMask=0077"), "arquivos 0600");
        assertTrue(servico.contains("ProtectSystem=strict"), "raiz somente leitura");
        assertTrue(servico.contains("ReadWritePaths=/var/backups/organiza-ai /var/log/organiza-ai"),
            "só backup e log são graváveis");
        assertTrue(servico.contains("NoNewPrivileges=yes"), "sem escalada");
        assertTrue(servico.contains("PrivateTmp=yes"), "tmp isolado");
        assertTrue(servico.contains("ProtectHome=yes"), "home fora do serviço");
        assertTrue(servico.contains("TimeoutStartSec="), "prazo explícito");

        String timer = ler(TIMER);
        assertTrue(timer.contains("OnCalendar=*-*-* 02:30:00"), "janela diária");
        assertTrue(timer.contains("Persistent=true"), "recupera a janela perdida");
        assertTrue(timer.contains("RandomizedDelaySec="), "evita rajada no mesmo minuto");
        assertTrue(timer.contains("Unit=organiza-ai-backup.service"), "aponta o serviço");
    }

    @Test
    @DisplayName("A5 — exemplos versionados só com marcadores e nenhum artefato com chave privada")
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

        for (Path arquivo : new Path[] {SCRIPT, SERVICO, TIMER, ENV_EXEMPLO, RCLONE_EXEMPLO, README, GUIA}) {
            semChavePrivada(ler(arquivo), arquivo);
        }
    }

    @Test
    @DisplayName("A6 — o README instala com dono/permissão e o pré-voo não gera dump")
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
        assertTrue(guia.contains("organiza_ai_restore_test"), "banco isolado");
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
    }
}
