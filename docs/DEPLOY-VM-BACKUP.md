# Deploy VM — Backup

## 1. Estratégia

- `pg_dump` custom format (`-Fc`), diário às 02:30 (America/Sao_Paulo).
- Retenção de 14 dias.
- Diretório `/var/backups/organiza-ai` com permissão `0700`, arquivos `0600` root.
- Log em `/var/log/organiza-ai/backup.log`.
- Verificação de integridade com `pg_restore -l` após cada dump.
- Timer systemd persistente (executa após boot se perder a janela).
- Sem cópia externa: **não há redundância offsite** nesta entrega.
- **RLS (F0-T06):** desde a `V007__financas_rls.sql` as tabelas financeiras têm `FORCE ROW LEVEL SECURITY`.
  O usuário da aplicação (`organiza_ai_app`, sem `BYPASSRLS`) **não serve para backup**: o `pg_dump` sairia
  filtrado (ou falharia com “query would be affected by row-level security policy”). O backup usa uma role
  **dedicada de backup**, com `BYPASSRLS` e sem acesso de escrita, ou o superusuário `postgres` via
  `runuser`/`sudo` (execução como root). Nunca use `DB_USERNAME`/`DB_PASSWORD` da aplicação.

```sql
-- Uma vez, como superusuário (a senha fica no /etc/organiza-ai/backup.env, 0600 root).
CREATE ROLE organiza_ai_backup LOGIN PASSWORD '<segredo-do-backup>'
    NOSUPERUSER BYPASSRLS NOCREATEDB NOCREATEROLE;
GRANT CONNECT ON DATABASE organiza_ai TO organiza_ai_backup;
GRANT USAGE ON SCHEMA public TO organiza_ai_backup;
GRANT SELECT ON ALL TABLES IN SCHEMA public TO organiza_ai_backup;
GRANT SELECT ON ALL SEQUENCES IN SCHEMA public TO organiza_ai_backup;

-- Tabelas e sequences que nascerem com o owner de migração (as financeiras da Fase 1, por exemplo) já
-- nascem legíveis pelo backup. Sem isto, uma tabela nova fica fora do `pg_dump` por falta de SELECT.
ALTER DEFAULT PRIVILEGES FOR ROLE organiza_ai IN SCHEMA public
    GRANT SELECT ON TABLES TO organiza_ai_backup;
ALTER DEFAULT PRIVILEGES FOR ROLE organiza_ai IN SCHEMA public
    GRANT SELECT ON SEQUENCES TO organiza_ai_backup;
-- `BYPASSRLS` só no backup: a aplicação continua com `organiza_ai_app`, sem o atributo.
```

## 2. Script

`/usr/local/bin/organiza-backup.sh`:

```bash
#!/usr/bin/env bash
set -euo pipefail
umask 077
ENV_FILE=/etc/organiza-ai/backup.env           # BACKUP_DB_USER/BACKUP_DB_PASSWORD (0600 root)
DIR=/var/backups/organiza-ai
LOG=/var/log/organiza-ai/backup.log
STAMP=$(date +%Y%m%d-%H%M%S)
FILE="$DIR/organiza_ai-$STAMP.dump"
DB_USER=$(grep '^BACKUP_DB_USER=' "$ENV_FILE" | cut -d= -f2-)
DB_PASS=$(grep '^BACKUP_DB_PASSWORD=' "$ENV_FILE" | cut -d= -f2-)
export PGPASSWORD="$DB_PASS"
mkdir -p "$DIR" "$(dirname "$LOG")"
exec 9>/run/organiza-ai-backup.lock
flock -n 9 || exit 0
# Role de backup com BYPASSRLS (ou `runuser -u postgres -- pg_dump ...`).
pg_dump -h 127.0.0.1 -U "$DB_USER" -d organiza_ai -Fc -f "$FILE"
pg_restore -l "$FILE" >/dev/null
# Smoke test do conteúdo: o dump precisa trazer as tabelas financeiras (RLS/FORCE não podem esvaziá-lo).
pg_restore -l "$FILE" | grep -q 'TABLE public espacos' \
  || { echo "$(date -Is) ERRO dump sem espacos" >>"$LOG"; exit 1; }
chmod 600 "$FILE"
find "$DIR" -type f -name 'organiza_ai-*.dump' -mtime +14 -delete
echo "$(date -Is) OK $FILE" >>"$LOG"
```

## 3. Unidades systemd

- `organiza-ai-backup.service` (`Type=oneshot`, root, `Nice=10`)
- `organiza-ai-backup.timer` (`OnCalendar=*-*-* 02:30:00`, `Persistent=true`, atraso aleatório 300s)

```bash
systemctl enable --now organiza-ai-backup.timer
systemctl start organiza-ai-backup.service
systemctl list-timers organiza-ai-backup.timer
```

## 4. Evidência de execução

```text
2026-11-18T21:11:49-03:00 OK /var/backups/organiza-ai/organiza_ai-20261118-211149.dump 41497 bytes
```

Dois dumps foram gerados durante a homologação.

## 5. Teste de restauração

Executado em banco isolado:

```bash
runuser -u postgres -- createdb -O organiza_ai organiza_ai_restore_test
PGPASSWORD=<segredo> pg_restore -h 127.0.0.1 -U organiza_ai \
  -d organiza_ai_restore_test --no-owner <dump>
```

Resultado:

- 14 tabelas restauradas;
- 1 SUPER_ADMIN;
- política de segurança presente;
- banco de teste removido em seguida.

## 6. Restauração real (procedimento)

1. Colocar o backend em manutenção (`systemctl stop organiza-ai-backend`).
2. Fazer backup do estado atual antes de sobrescrever.
3. Criar banco novo ou limpar o existente com autorização.
4. `pg_restore` do dump escolhido.
5. Ajustar ownership para `organiza_ai`.
6. Subir backend e validar login/admin **com o usuário restrito** (`DB_USERNAME=organiza_ai_app`); depois aplicar a
   `V007__financas_rls.sql` se o banco restaurado for anterior a ela (ordem em `DEPLOY-VM-POSTGRESQL.md` §3.1).
7. Se falhar, restaurar o backup anterior.

> O dump **não** inclui roles nem `GRANT`s: recrie `organiza_ai`, `organiza_ai_app` e `organiza_ai_backup` e
> repita os `GRANT`s de `DEPLOY-VM-POSTGRESQL.md` §2.1 antes de subir a API. As políticas de RLS são objetos do
> banco e voltam no dump.

## 7. Limitações

- Backup e banco na mesma VM; perda do servidor perde ambos.
- Recomenda-se replicar os dumps para armazenamento externo criptografado.
- O teste de restauração não substitui um ensaio de disaster recovery completo.
