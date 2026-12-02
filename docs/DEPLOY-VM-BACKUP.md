# Deploy VM — Backup

> **Decisão do dono (DD-10, 2026-12-02):** backup **criptografado com `age`** e **cópia externa diária para o
> Backblaze B2 (API S3)** antes de ligar a flag de Finanças. A **chave privada do `age` fica só com o dono, fora da
> VM**; a retenção local de **14 dias** é mantida; o release exige **teste de restauração do arquivo baixado**.
> Artefatos versionados em `docs/deploy/backup/`; esta página é o guia de instalação, operação e restauração.

## 1. Estratégia

- `pg_dump` custom format (`-Fc`), diário às 02:30 (America/Sao_Paulo).
- Integridade com `pg_restore -l` e smoke test do conteúdo (tabela `espacos` **e** tabelas financeiras).
- O dump é **cifrado com `age` para a chave pública do dono antes de sair da VM**; o `.dump` em claro é apagado
  logo depois da cifra. O que fica no disco (e no B2) é só `organiza_ai-*.dump.age` — a exceção é a **falha de
  cifra**, que mantém só o dump daquela execução (§9).
- Cópia externa: `rclone copyto` para o bucket **privado** do Backblaze B2 pela **API S3**, com verificação de
  tamanho do objeto remoto depois do envio.
- Retenção **local** de 14 dias (`*.dump.age` e `*.dump` remanescente de falha/legado). A retenção **remota** é uma
  regra de ciclo de vida do bucket (recomendado 30 dias) — **o script não apaga nada no B2**.
- Diretório `/var/backups/organiza-ai` com permissão `0700`, arquivos `0600` root.
- Log em `/var/log/organiza-ai/backup.log`, sem senha, token ou dado financeiro.
- Timer systemd persistente (executa após boot se perder a janela).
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

## 2. Pré-requisitos: chaves, bucket e pacotes

### 2.1 Chave do `age` (gerada **fora da VM**)

```bash
# Na máquina do dono (nunca na VM):
age-keygen -o organiza-ai-age.key          # guarde a privada no gerenciador de senhas + cópia offline
age-keygen -y organiza-ai-age.key > age-recipient.txt   # só a pública vai para a VM
```

- Copie **somente** `age-recipient.txt` (uma linha `age1...`) para `/etc/organiza-ai/age-recipient.txt` na VM.
- A chave privada (`AGE-SECRET-KEY-…`) **nunca** entra na VM, no repositório ou no log. O script recusa rodar se
  encontrar chave privada no arquivo de destinatários.
- **Perder a chave privada = backups irrecuperáveis.** Guarde-a em dois lugares seguros, fora da VM.
- Quem comprometer a VM leva a application key do B2 e os arquivos cifrados, mas **não** consegue decifrá-los sem a
  chave privada.

### 2.2 Backblaze B2 (API S3)

1. Criar um **bucket privado** (ex.: `organiza-ai-backup`) e uma **application key** restrita a esse bucket, com
   leitura/escrita. Guarde o `applicationKeyId` e a `applicationKey` só no `/etc/organiza-ai/rclone.conf` (`0600`).
2. Configurar a **regra de ciclo de vida** do bucket (recomendado: esconder após **30 dias** e excluir versões
   ocultas após 1 dia). Sem isso, o bucket cresce sem limite; o script não apaga objetos remotos.
3. `rclone.conf` (`/etc/organiza-ai/rclone.conf`, `0600 root:root`) usando a API S3:

```ini
[b2]
type = s3
provider = Backblaze
access_key_id = <applicationKeyId>
secret_access_key = <applicationKey>
endpoint = s3.<regiao>.backblazeb2.com
region = <regiao>
```

### 2.3 Pacotes e diretórios

```bash
apt-get install -y age rclone postgresql-client util-linux
# Diretórios do backup e dos segredos: root, 0700.
install -d -m 0700 -o root -g root /etc/organiza-ai /var/backups/organiza-ai
# /var/log/organiza-ai é do BACKEND (organiza:organiza, 0750 — DEPLOY-VM-INSTALLATION.md §4).
# NÃO mude o dono desse diretório: o serviço grava backend.log ali como `organiza`.
[ -d /var/log/organiza-ai ] || install -d -m 0750 -o organiza -g organiza /var/log/organiza-ai
```

## 3. Instalação dos artefatos

Os arquivos estão em `docs/deploy/backup/` ([README](deploy/backup/README.md)). No host, como root:

```bash
install -m 0750 -o root -g root organiza-backup.sh /usr/local/bin/organiza-backup.sh
install -m 0644 -o root -g root organiza-ai-backup.service /etc/systemd/system/
install -m 0644 -o root -g root organiza-ai-backup.timer /etc/systemd/system/
install -m 0600 -o root -g root backup-env.example /etc/organiza-ai/backup.env    # preencha a senha
install -m 0600 -o root -g root rclone.conf.example /etc/organiza-ai/rclone.conf # preencha a application key
install -m 0644 -o root -g root age-recipient.txt /etc/organiza-ai/age-recipient.txt
```

> **Não copie a chave privada (`AGE-SECRET-KEY-…`) para a VM** — ela fica só com o dono (§2.1). O
> `/etc/organiza-ai/backup.env` contém `BACKUP_DB_USER`, `BACKUP_DB_PASSWORD` e `BACKUP_B2_REMOTE`
> (`b2:bucket/prefixo`). Como o arquivo é lido pelo shell, **aspas simples** em senhas com espaço, `$`, `#` ou `!`
> (ex.: `BACKUP_DB_PASSWORD='...'`) evitam que o valor seja interpretado.

Antes de habilitar o timer, rode o pré-voo (não gera dump):

```bash
/usr/local/bin/organiza-backup.sh --verificar
systemctl daemon-reload
systemctl enable --now organiza-ai-backup.timer
systemctl start organiza-ai-backup.service       # primeiro backup real
systemctl list-timers organiza-ai-backup.timer
```

> **Schema:** o script exige o schema 4.0 (`contas_financeiras`/`lancamentos`, V009/V011). Para o backup
> **pré-janela** de um banco 3.3.1, use o `pg_dump -Fc` manual com a role `organiza_ai_backup` (procedimento
> anterior) ou instale este script **depois** das migrations; em 3.3.1 ele falha o smoke financeiro de propósito.
> `--verificar` prova dependências, permissões, a chave pública e a **listagem** do B2 — não prova escrita no bucket.

## 4. Script

Fonte versionada: [`docs/deploy/backup/organiza-backup.sh`](deploy/backup/organiza-backup.sh). Ele **falha
fechado** (`set -euo pipefail`, `umask 077`) e usa `flock` (uma execução por vez). Etapas e códigos de saída:

| Código | Etapa | Efeito em falha |
|---|---|---|
| 0 | ok, ou `IGNORADO` por execução concorrente | — |
| 1 | ambiente/configuração (arquivos, `0600`, chave pública única, dependências, listagem do B2 no `--verificar`) | nada é gerado |
| 2 | `pg_dump -Fc --no-password` | dump parcial é removido; o dump anterior continua no diretório |
| 3 | integridade (`pg_restore -l` + `espacos`, `contas_financeiras` e `lancamentos`) ou cifra | se a **cifra** falhar, o dump em claro **desta execução** é mantido (0600), os anteriores são removidos e a poda de 14 dias roda no início do próximo run |
| 4 | envio ao B2 ou conferência do tamanho remoto | o `.age` local é mantido; o próximo run tenta de novo (nome novo por timestamp) |

Ordem exata: **poda local de 14 dias** → dump → verificação (três tabelas) → **cifra** → confere o cabeçalho
`age-encryption.org/v1` → **apaga o dump em claro** → envia **somente o `.age`** → confere o tamanho remoto → loga
`OK <arquivo.age> bytes=<n> destino=<remote>`.

## 5. Unidades systemd

- `organiza-ai-backup.service` (`Type=oneshot`, root, `UMask=0077`, `Nice=10`, `ProtectSystem=strict`,
  `ReadWritePaths=/var/backups/organiza-ai /var/log/organiza-ai`, `NoNewPrivileges=yes`, `PrivateTmp=yes`).
- `organiza-ai-backup.timer` (`OnCalendar=*-*-* 02:30:00 America/Sao_Paulo`, `Persistent=true`,
  `RandomizedDelaySec=300`, `Unit=organiza-ai-backup.service`).

```bash
systemctl enable --now organiza-ai-backup.timer
systemctl start organiza-ai-backup.service
systemctl list-timers organiza-ai-backup.timer
```

> Sob `ProtectSystem=strict` os caminhos fora de `ReadWritePaths` são somente leitura; por isso o lock fica em
> `/var/backups/organiza-ai/.backup.lock` (e não em `/run`). O serviço exporta `TZ=America/Sao_Paulo`, o mesmo fuso
> do `OnCalendar`: `date -Is` no log não depende do fuso da VM e coincide com o agendamento. `/var/log/organiza-ai`
> precisa existir antes de habilitar a unit (é criado do jeito do backend, `organiza:organiza 0750`).

## 6. Retenção e ciclo de vida

- **Local:** no **início de cada execução** o script remove `organiza_ai-*.dump.age` e `organiza_ai-*.dump` com mais
  de 14 dias (`BACKUP_RETENCAO_DIAS`, padrão 14). Em falha persistente de cifra, só o dump em claro **mais recente**
  é mantido; os anteriores são removidos na mesma execução (não nasce um claro por dia). **Atenção:** um dump manual
  que use o mesmo padrão `organiza_ai-*.dump` também entra na poda — use outro nome para dumps manuais.
- **Remoto:** regra de ciclo de vida do bucket B2 (recomendado 30 dias), configurada pelo dono no painel/API. O
  script **não** executa `rclone delete`/`purge`.
- Poda manual, se necessária (sempre primeiro com `--dry-run`):

```bash
rclone --config /etc/organiza-ai/rclone.conf lsf b2:organiza-ai-backup/organiza-ai
rclone --config /etc/organiza-ai/rclone.conf delete b2:organiza-ai-backup/organiza-ai \
  --min-age 30d --include 'organiza_ai-*.dump.age' --dry-run
```

## 7. Teste de restauração do arquivo baixado (obrigatório antes do flag)

Feito **com o arquivo baixado do B2**, não com o dump local, e com a chave privada **na máquina do dono**. Registre
data, arquivo, saída dos comandos e o resultado no `CHECKLIST-RELEASE-4.0.md` §2.1. Repita após qualquer mudança
no script/banco e, no mínimo, a cada trimestre.

```bash
# 1) Na máquina do dono: liste e baixe o objeto mais recente do B2 (bucket privado).
rclone --config ~/.config/rclone/rclone.conf lsf b2:organiza-ai-backup/organiza-ai
# O destino do copyto é o NOME do arquivo (um diretório como destino falha).
rclone --config ~/.config/rclone/rclone.conf copyto \
  b2:organiza-ai-backup/organiza-ai/organiza_ai-AAAAmmdd-HHMMSS.dump.age \
  ./organiza_ai-AAAAmmdd-HHMMSS.dump.age

# 2) Decifre com a chave privada (a que nunca está na VM).
age --decrypt --identity organiza-ai-age.key \
  -o organiza_ai-teste.dump organiza_ai-AAAAmmdd-HHMMSS.dump.age

# 3) Restaure em banco isolado (na VM ou em outro host PostgreSQL 17).
#    --no-owner --no-acl: o dump traz donos/GRANTs para roles que podem não existir fora da VM;
#    o teste isolado prova estrutura, dados e RLS. Os GRANTs ficam para a restauração real (§8).
runuser -u postgres -- createdb -O organiza_ai organiza_ai_restore_test
PGPASSWORD=<segredo> pg_restore -h 127.0.0.1 -U organiza_ai -d organiza_ai_restore_test \
  --no-owner --no-acl organiza_ai-teste.dump

# 4) Confira estrutura, RLS e conteúdo (contagens do seu ambiente).
runuser -u postgres -- psql -d organiza_ai_restore_test -c '\dt'
runuser -u postgres -- psql -d organiza_ai_restore_test -c "SELECT count(*) FROM lancamentos;"
runuser -u postgres -- psql -d organiza_ai_restore_test -c "SELECT relname, relrowsecurity, relforcerowsecurity FROM pg_class WHERE relname IN ('contas_financeiras','lancamentos','auditoria_financeira');"

# 5) Limpe: remova o banco de teste e o dump em claro (contém todos os espaços e PII).
runuser -u postgres -- dropdb organiza_ai_restore_test
rm -f organiza_ai-teste.dump
```

Critério de aprovação: o `pg_restore` termina sem erro, as tabelas (incluindo as financeiras) voltam, a RLS está
presente e as contagens conferem com uma referência conhecida. Se falhar, **não ligue a flag** e trate como
incidente do backup.

## 8. Restauração real (procedimento)

1. Colocar o backend em manutenção (`systemctl stop organiza-ai-backend`).
2. Fazer backup do estado atual antes de sobrescrever (com o script, se possível).
3. Baixar o `.age` desejado e decifrar **na máquina do dono**; copiar o dump em claro para a VM só durante a janela
   e apagá-lo ao final (o arquivo contém todos os espaços e a trilha).
4. Criar banco novo ou limpar o existente com autorização.
5. `pg_restore` do dump escolhido.
6. Ajustar ownership para `organiza_ai`.
7. Subir backend e validar login/admin **com o usuário restrito** (`DB_USERNAME=organiza_ai_app`); depois aplicar a
   `V007__financas_rls.sql` se o banco restaurado for anterior a ela (ordem em `DEPLOY-VM-POSTGRESQL.md` §3.1).
8. Se falhar, restaurar o backup anterior.

> O dump **não** inclui roles nem `GRANT`s: recrie `organiza_ai`, `organiza_ai_app` e `organiza_ai_backup` e
> repita os `GRANT`s de `DEPLOY-VM-POSTGRESQL.md` §2.1 antes de subir a API. As políticas de RLS são objetos do
> banco e voltam no dump.

## 9. Monitoramento e falhas

- `systemctl --failed`, `journalctl -u organiza-ai-backup.service` e `tail -n 20 /var/log/organiza-ai/backup.log`.
- O log registra `INICIO`, `OK ... destino=...` e `ERRO [código] ...` (sem senha/PII). **Um dia sem `OK` é falha**
  do backup: verifique o timer, o espaço em disco, o PostgreSQL e as credenciais do B2.
- Falha de **envio** não perde o backup: o `.age` fica local por 14 dias; rode de novo depois de corrigir.
- Falha de **cifra** mantém o dump em claro **desta execução** (0600) e remove os claros anteriores; a poda de 14
  dias roda no início de cada execução, então o claro remanescente não se acumula. Corrija a chave/`age` e rode de
  novo; se não agir, o próximo run mantém apenas o novo claro.
- Sinais `SIGTERM`/`SIGINT` removem dump/lista parciais; depois de uma cifra válida o `.age` é preservado.
- Não há alerta externo nesta entrega (sem serviço novo). O `systemctl --failed`/log é o sinal; monitoramento
  ativo é decisão de operação.

## 10. Limitações e riscos

- Backup e banco na mesma VM; a cópia no B2 é o que sobrevive à perda do servidor. Perder a chave privada perde
  **todos** os backups (por desenho).
- O dump contém dados de todos os espaços e a trilha (PII); o acesso ao bucket e à chave privada é restrito ao dono.
- O script não testa a decifra (não tem a chave privada): a prova real é o §7, com o arquivo baixado.
- A retenção remota depende da regra de ciclo de vida do bucket; sem ela, o custo cresce e o dado fica retido além
  do necessário (LGPD).
- O teste de restauração não substitui um ensaio de disaster recovery completo.
- Risco **R3** do threat model: a criptografia em repouso está implementada no repositório; o risco só fecha com a
  instalação e o teste de restauração no ambiente (dono).

## 11. Evidência e histórico

- **2026-11-18 (antes da DD-10):** dois dumps em claro, restaurados em banco isolado (14 tabelas, 1 SUPER_ADMIN,
  política presente). Exemplo:

```text
2026-11-18T21:11:49-03:00 OK /var/backups/organiza-ai/organiza_ai-20261118-211149.dump 41497 bytes
```

- **F1-T14 (2026-12-02):** script, unidades, exemplos e este guia versionados; a guarda estática
  `BackupCriptografadoTests` roda no gate e reprova se a cifra deixar de vir antes do envio, se o dump em claro do
  caminho feliz sobreviver ou for enviado, se uma chave privada aparecer nos artefatos ou se o procedimento do §7
  sumir. **A execução real (instalar, `--verificar`, backup, baixar e restaurar) e a evidência do §7 são do dono.**
- **Correções da rodada 1 (2026-12-02):** o runbook não troca mais o dono de `/var/log/organiza-ai` (é
  `organiza:organiza`; o backend perderia o log); o smoke cobre `espacos`, `contas_financeiras` e `lancamentos`; a
  poda roda no início e em falha de cifra só o claro mais recente fica; o download do §7 usa o nome do arquivo; a
  restauração isolada usa `--no-owner --no-acl`; e a unit fixa `TZ=America/Sao_Paulo`. Evidência: `--backend` com
  **573 H2** (566 + 7) e gate full verde (D351–D357).

## 12. Referências

- `docs/financas/DECISOES-DONO.md` — DD-10.
- `docs/deploy/backup/` — script, unidades e exemplos.
- `docs/DEPLOY-VM-POSTGRESQL.md` §2–3.1 e §8 (roles, ordem das migrations e restauração).
- `docs/financas/THREAT-MODEL.md` — R3/R15, T8, I8, E8 e §6.
- `docs/financas/CHECKLIST-RELEASE-4.0.md` §2.1/§5.5 (janela e riscos).
