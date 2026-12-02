#!/usr/bin/env bash
# Organiza Aí — backup diário do PostgreSQL: dump verificado, cifrado com age e enviado ao Backblaze B2 (API S3).
# Fonte versionada: docs/deploy/backup/organiza-backup.sh · instalado em /usr/local/bin/organiza-backup.sh (0750).
# Guia: docs/DEPLOY-VM-BACKUP.md · decisão do dono: DD-10 (docs/financas/DECISOES-DONO.md).
#
# Uso:
#   organiza-backup.sh              dump + cifra + envio ao B2 + retenção local
#   organiza-backup.sh --verificar  confere dependências, permissões, chave pública e a listagem do B2;
#                                   não gera, não envia e não prova permissão de escrita no bucket
#
# Códigos de saída: 0 ok/ignorado (outra execução em andamento), 1 ambiente/configuração, 2 dump, 3 cifra, 4 envio.
set -euo pipefail
umask 077

ENV_FILE=${BACKUP_ENV_FILE:-/etc/organiza-ai/backup.env}

log() { echo "$(date -Is) $*" >>"$LOG"; }
falhar() { local codigo=$1; shift; log "ERRO [$codigo] $*"; echo "ERRO: $*" >&2; exit "$codigo"; }

MODO=backup
if [ $# -gt 0 ]; then
  if [ $# -eq 1 ] && [ "$1" = "--verificar" ]; then
    MODO=verificar
  else
    echo "uso: $0 [--verificar]" >&2
    exit 1
  fi
fi

# backup.env primeiro (precedência: arquivo > ambiente > padrão). Sem exportar todas as variáveis: só o PGPASSWORD
# é exportado, e a senha é removida do ambiente logo depois.
[ -r "$ENV_FILE" ] || { echo "ERRO: arquivo de ambiente ausente ou ilegivel: $ENV_FILE" >&2; exit 1; }
PERM_ENV=$(stat -c '%a' "$ENV_FILE")
[ "$PERM_ENV" = "600" ] || { echo "ERRO: $ENV_FILE com permissao $PERM_ENV (exigido 600)" >&2; exit 1; }
# shellcheck disable=SC1090
. "$ENV_FILE"

DIR=${BACKUP_DIR:-/var/backups/organiza-ai}
LOG=${BACKUP_LOG:-/var/log/organiza-ai/backup.log}
RETENCAO_DIAS=${BACKUP_RETENCAO_DIAS:-14}
DB_HOST=${BACKUP_DB_HOST:-127.0.0.1}
DB_NAME=${BACKUP_DB_NAME:-organiza_ai}
AGE_DESTINATARIO=${BACKUP_AGE_RECIPIENT:-/etc/organiza-ai/age-recipient.txt}
RCLONE_CONFIG=${BACKUP_RCLONE_CONFIG:-/etc/organiza-ai/rclone.conf}

mkdir -p "$DIR" "$(dirname "$LOG")"

# ---------- Configuração ----------
[ -n "${BACKUP_DB_USER:-}" ] || falhar 1 "BACKUP_DB_USER ausente em $ENV_FILE"
[ -n "${BACKUP_DB_PASSWORD:-}" ] || falhar 1 "BACKUP_DB_PASSWORD ausente em $ENV_FILE"
[ -n "${BACKUP_B2_REMOTE:-}" ] || falhar 1 "BACKUP_B2_REMOTE ausente em $ENV_FILE (ex.: b2:bucket/prefixo)"
case "$BACKUP_B2_REMOTE" in
  *:*) ;;
  *) falhar 1 "BACKUP_B2_REMOTE sem remote rclone: $BACKUP_B2_REMOTE (ex.: b2:bucket/prefixo)" ;;
esac

# O banco é local; fora de loopback exige TLS verificado (o dump tem todos os espaços).
case "$DB_HOST" in
  127.0.0.1|::1|localhost) ;;
  *) [ "${PGSSLMODE:-}" = "verify-full" ] || falhar 1 "BACKUP_DB_HOST=$DB_HOST fora de loopback exige PGSSLMODE=verify-full" ;;
esac

# A chave privada do age não pode estar no ambiente nem em caminhos óbvios da VM (checagem local).
[ -z "${AGE_SECRET_KEY:-}" ] || falhar 1 "AGE_SECRET_KEY definida no ambiente: a chave privada age fica fora da VM"
[ -z "${AGE_IDENTITY:-}" ] || falhar 1 "AGE_IDENTITY definida no ambiente: a chave privada age fica fora da VM"
[ -z "${SOPS_AGE_KEY_FILE:-}" ] || falhar 1 "SOPS_AGE_KEY_FILE definida no ambiente: a chave privada age fica fora da VM"
for identidade in /etc/organiza-ai/*.key "${HOME:-/root}"/.age/*; do
  if [ -e "$identidade" ]; then
    falhar 1 "arquivo de identidade age na VM: $identidade (a chave privada fica fora da VM)"
  fi
done

[ -r "$RCLONE_CONFIG" ] || falhar 1 "configuracao do rclone ausente: $RCLONE_CONFIG"
PERM_RCLONE=$(stat -c '%a' "$RCLONE_CONFIG")
[ "$PERM_RCLONE" = "600" ] || falhar 1 "$RCLONE_CONFIG com permissao $PERM_RCLONE (exigido 600)"

# Só a chave PÚBLICA do age fica na VM (DD-10), root:root e sem escrita de grupo/outro.
[ -r "$AGE_DESTINATARIO" ] || falhar 1 "destinatario age ausente: $AGE_DESTINATARIO"
if grep -q 'AGE-SECRET-KEY-' "$AGE_DESTINATARIO"; then
  falhar 1 "chave privada age em $AGE_DESTINATARIO: mantenha-a fora da VM"
fi
DESTINATARIOS=$(grep -cE '^age1[0-9a-z]+$' "$AGE_DESTINATARIO" || true)
[ "$DESTINATARIOS" = "1" ] || falhar 1 "$AGE_DESTINATARIO precisa ter exatamente uma chave publica age1..."
PERM_AGE=$(stat -c '%a' "$AGE_DESTINATARIO")
DONO_AGE=$(stat -c '%U' "$AGE_DESTINATARIO")
GRUPO_AGE=$(stat -c '%G' "$AGE_DESTINATARIO")
[ "$DONO_AGE" = "root" ] && [ "$GRUPO_AGE" = "root" ] \
  || falhar 1 "$AGE_DESTINATARIO precisa ser root:root (esta $DONO_AGE:$GRUPO_AGE)"
case "$PERM_AGE" in
  600|640|644|400|440|444) ;;
  *) falhar 1 "$AGE_DESTINATARIO com modo $PERM_AGE: sem escrita de grupo/outro" ;;
esac

case "$RETENCAO_DIAS" in
  ''|*[!0-9]*) falhar 1 "BACKUP_RETENCAO_DIAS invalido: $RETENCAO_DIAS" ;;
esac
[ "$RETENCAO_DIAS" -ge 1 ] || falhar 1 "BACKUP_RETENCAO_DIAS precisa ser >= 1 (padrao 14)"

for bin in pg_dump pg_restore age rclone flock sha256sum; do
  command -v "$bin" >/dev/null 2>&1 || falhar 1 "comando ausente: $bin (ver docs/DEPLOY-VM-BACKUP.md §2)"
done

# Fingerprint público do destinatário (o segredo é a chave privada, que não está aqui).
FINGERPRINT_AGE=$(sha256sum "$AGE_DESTINATARIO" | cut -d' ' -f1 | cut -c1-16)

verificar_remoto() {
  log "VERIFICANDO listagem do B2: $BACKUP_B2_REMOTE (destinatario-age fingerprint=$FINGERPRINT_AGE)"
  rclone --config "$RCLONE_CONFIG" lsf "$BACKUP_B2_REMOTE" --max-depth 1 \
    --contimeout 10s --timeout 30s >/dev/null 2>>"$LOG" \
    || falhar 1 "B2 inacessivel/credencial invalida no remote $BACKUP_B2_REMOTE"
}

if [ "$MODO" = "verificar" ]; then
  verificar_remoto
  log "OK verificacao de configuracao (nenhum dump gerado)"
  echo "OK: dependencias, permissoes, chave (fingerprint $FINGERPRINT_AGE) e listagem do B2 validas (nenhum dump gerado)"
  exit 0
fi

# ---------- Backup ----------
exec 9>"$DIR/.backup.lock"
flock -n 9 || { log "IGNORADO outra execucao em andamento"; exit 0; }

podar_local() {
  find "$DIR" -maxdepth 1 -xdev -type f \
    \( -name 'organiza_ai-*.dump.age' -o -name 'organiza_ai-*.dump.age.sha256' -o -name 'organiza_ai-*.dump' \) \
    -mtime +"$RETENCAO_DIAS" -delete
}

# Em falha de cifra, mantém só o dump em claro desta execução (o anterior já não serve para nada).
limpar_claros_antigos() {
  local atual=$1
  find "$DIR" -maxdepth 1 -xdev -type f -name 'organiza_ai-*.dump' ! -path "$atual" -delete
}

# `shred` é best-effort: em FS copy-on-write/journaling pode não sobrescrever todos os blocos.
apagar_claro() {
  local arquivo=$1
  if command -v shred >/dev/null 2>&1; then
    shred -u "$arquivo" 2>/dev/null || rm -f "$arquivo"
  else
    rm -f "$arquivo"
  fi
}

# Poda cedo: uma falha persistente de cifra não pode deixar um dump em claro novo por dia sem retenção.
podar_local

STAMP=$(date +%Y%m%d-%H%M%S)
ARQUIVO="$DIR/organiza_ai-$STAMP.dump"
CRIPTOGRAFADO="$ARQUIVO.age"
ARQUIVO_HASH="$CRIPTOGRAFADO.sha256"
LISTA="$DIR/.lista-$STAMP.txt"
CRIPTOGRAFADO_OK=0

# SIGTERM/SIGINT não deixam dump/lista/hash parciais; depois da cifra válida o .age é preservado.
trap 'rm -f "${LISTA:-}"; if [ "${CRIPTOGRAFADO_OK:-0}" != "1" ]; then rm -f "${ARQUIVO:-}" "${CRIPTOGRAFADO:-}" "${ARQUIVO_HASH:-}"; fi; exit 143' TERM INT

log "INICIO backup $STAMP destinatario-age fingerprint=$FINGERPRINT_AGE"
export PGPASSWORD="$BACKUP_DB_PASSWORD"
unset BACKUP_DB_PASSWORD
if ! pg_dump -h "$DB_HOST" -U "$BACKUP_DB_USER" -d "$DB_NAME" -Fc --no-password -f "$ARQUIVO"; then
  unset PGPASSWORD
  rm -f "$ARQUIVO"
  falhar 2 "pg_dump falhou (role $BACKUP_DB_USER, banco $DB_NAME)"
fi
unset PGPASSWORD
chmod 600 "$ARQUIVO"

# Integridade: o dump precisa ser legível e trazer as tabelas financeiras (a role de backup tem BYPASSRLS).
pg_restore -l "$ARQUIVO" >"$LISTA" || { rm -f "$LISTA" "$ARQUIVO"; falhar 3 "dump ilegivel pelo pg_restore"; }
grep -q 'TABLE public espacos' "$LISTA" \
  || { rm -f "$LISTA" "$ARQUIVO"; falhar 3 "dump sem a tabela espacos (role de backup com BYPASSRLS?)"; }
grep -q 'TABLE public contas_financeiras' "$LISTA" \
  || { rm -f "$LISTA" "$ARQUIVO"; falhar 3 "dump sem contas_financeiras (schema 4.0? role sem SELECT?)"; }
grep -q 'TABLE public lancamentos' "$LISTA" \
  || { rm -f "$LISTA" "$ARQUIVO"; falhar 3 "dump sem lancamentos (schema 4.0? role sem SELECT?)"; }
rm -f "$LISTA"

# Cifra ANTES de qualquer cópia e apaga o dump em claro: o local guardado são só os .age.
age --encrypt --recipients-file "$AGE_DESTINATARIO" --output "$CRIPTOGRAFADO" "$ARQUIVO" \
  || { rm -f "$CRIPTOGRAFADO"; limpar_claros_antigos "$ARQUIVO"; falhar 3 "age falhou ao cifrar (dump em claro mantido em $ARQUIVO)"; }
chmod 600 "$CRIPTOGRAFADO"
head -n 1 "$CRIPTOGRAFADO" | grep -qx 'age-encryption.org/v1' \
  || { rm -f "$CRIPTOGRAFADO"; limpar_claros_antigos "$ARQUIVO"; falhar 3 "arquivo cifrado sem o cabecalho age (dump em claro mantido em $ARQUIVO)"; }
CRIPTOGRAFADO_OK=1

# SHA-256 do .age: gravado ao lado (0600) e no log. O dono guarda uma cópia FORA da VM (canal separado),
# porque o age não autentica o remetente: o hash off-VM é a âncora de integridade na restauração.
HASH=$(sha256sum "$CRIPTOGRAFADO" | cut -d' ' -f1) \
  || { rm -f "$CRIPTOGRAFADO"; falhar 3 "sha256sum falhou no arquivo cifrado"; }
printf '%s  %s\n' "$HASH" "$(basename "$CRIPTOGRAFADO")" >"$ARQUIVO_HASH"
chmod 600 "$ARQUIVO_HASH"
apagar_claro "$ARQUIVO"

TAMANHO_LOCAL=$(stat -c '%s' "$CRIPTOGRAFADO")
[ "$TAMANHO_LOCAL" -gt 0 ] || falhar 3 "arquivo cifrado vazio: $CRIPTOGRAFADO"

DESTINO="$BACKUP_B2_REMOTE/$(basename "$CRIPTOGRAFADO")"
# Somente o .age vai ao B2, sempre por copyto de UM arquivo (nunca `copy`/`sync` do diretório).
rclone --config "$RCLONE_CONFIG" copyto "$CRIPTOGRAFADO" "$DESTINO" \
  --contimeout 10s --timeout 300s 2>>"$LOG" \
  || falhar 4 "envio ao B2 falhou (arquivo local mantido: $CRIPTOGRAFADO)"

if ! TAMANHO_REMOTO=$(rclone --config "$RCLONE_CONFIG" lsjson --stat "$DESTINO" \
  --contimeout 10s --timeout 60s 2>>"$LOG" \
  | sed -n 's/.*"Size"[[:space:]]*:[[:space:]]*\([0-9][0-9]*\).*/\1/p'); then
  falhar 4 "nao foi possivel conferir o objeto remoto: $DESTINO"
fi
[ -n "$TAMANHO_REMOTO" ] && [ "$TAMANHO_REMOTO" = "$TAMANHO_LOCAL" ] \
  || falhar 4 "tamanho remoto ($TAMANHO_REMOTO) diferente do local ($TAMANHO_LOCAL) em $DESTINO"

log "OK $CRIPTOGRAFADO bytes=$TAMANHO_LOCAL sha256=$HASH destino=$DESTINO"
echo "OK: backup $CRIPTOGRAFADO ($TAMANHO_LOCAL bytes, sha256=$HASH) enviado para $DESTINO"
echo "Hash local: $ARQUIVO_HASH — copie o hash para fora da VM (canal separado) para a restauração."
