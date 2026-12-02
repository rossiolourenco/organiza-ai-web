# Deploy VM — Backup

> **Decisão do dono (DD-10, 2026-12-02):** backup **criptografado com `age`** e **cópia externa diária para o
> Backblaze B2 (API S3)** antes de ligar a flag de Finanças. A **chave privada do `age` fica só com o dono, fora da
> VM**; a retenção local de **14 dias** é mantida; o release exige **teste de restauração do arquivo baixado**.
> Artefatos versionados em `docs/deploy/backup/`; esta página é o guia de instalação, operação e restauração.

## 1. Estratégia

- `pg_dump` custom format (`-Fc`), diário às 02:30 (America/Sao_Paulo).
- Integridade com `pg_restore -l` e smoke test do conteúdo (`espacos`, `contas_financeiras` e `lancamentos`).
- O dump é **cifrado com `age` para a chave pública do dono antes de sair da VM**; o `.dump` em claro é apagado
  logo depois da cifra. O que fica no disco (e no B2) é só `organiza_ai-*.dump.age` — a exceção é a **falha de
  cifra**, que mantém só o dump daquela execução (§9). O `.age` ganha um **SHA-256** local (`*.sha256`, `0600`): o
  dono guarda o hash **fora da VM**, em canal separado, porque o `age` não autentica o remetente (§7).
- Cópia externa: `rclone copyto` de **um arquivo** para o bucket **privado** do Backblaze B2 pela **API S3**; o
  script **nunca** usa `copy`/`sync` de diretório e **nunca** apaga/sobrescreve no B2.
- **Imutabilidade (condição de release):** o bucket precisa de **Versioning + Object Lock** com retenção compatível
  com o lifecycle, e a application key da VM **não pode ter `deleteFiles`** (só listar/escrever; `readFiles` apenas
  se o HEAD de conferência exigir). Sem isso, uma credencial comprometida apagaria/substituiria a cópia.
- Retenção **local** de 14 dias (`*.dump.age`, `*.dump.age.sha256` e `*.dump` remanescente de falha/legado). A
  retenção **remota** é uma regra de ciclo de vida do bucket (recomendado 30 dias), compatível com a retenção do
  Object Lock — **o script não apaga nada no B2**.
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

- Copie **somente** `age-recipient.txt` (uma linha `age1...`) para `/etc/organiza-ai/age-recipient.txt` na VM,
  como `root:root` e sem escrita de grupo/outro (`0644` no máximo). O script confere dono/permissão e registra um
  **fingerprint público** (SHA-256 curto) no log.
- A chave privada (`AGE-SECRET-KEY-…`) **nunca** entra na VM, no repositório ou no log. O script recusa
  `AGE_SECRET_KEY`/`AGE_IDENTITY`/`SOPS_AGE_KEY_FILE` no ambiente e arquivos óbvios (`/etc/organiza-ai/*.key`,
  `~/.age/*`); **a checagem é local** — não prova que a chave não está em outro caminho da VM, então a custódia é
  operacional.
- Guarde a privada em um contêiner com **passphrase** (gerenciador de senhas) **e** uma cópia offline; o arquivo cru
  do `age-keygen` não tem passphrase por padrão. Exemplo opcional: `age -p -o organiza-ai-age.key.age
  organiza-ai-age.key` e apague o arquivo cru.
- **Perder a chave privada = backups irrecuperáveis.** Guarde-a em dois lugares seguros, fora da VM. O repositório
  ignora `*.age.key`, `age-recipient.txt`, `backup.env` e `rclone.conf`.
- Quem comprometer a VM leva a application key do B2 e os arquivos cifrados, mas **não** consegue decifrá-los sem a
  chave privada; o **hash SHA-256 guardado fora da VM** é a âncora de integridade/autenticidade (§7).

### 2.2 Backblaze B2 (API S3)

1. Criar um **bucket privado** (ex.: `organiza-ai-backup`) e uma **application key** restrita a esse bucket com
   **`listFiles`/`writeFiles` e SEM `deleteFiles`** (inclua `readFiles` apenas se o HEAD de conferência exigir; nunca
   use a master key). Guarde `applicationKeyId`/`applicationKey` só no `/etc/organiza-ai/rclone.conf` (`0600`).
2. **Versioning + Object Lock (condição de release):** criar/ajustar o bucket com versionamento e Object Lock, com
   retenção **compatível com o lifecycle** (recomendado 30 dias). Sem imutabilidade, uma credencial comprometida
   apaga ou substitui a cópia; o `age` não autentica o remetente.
3. Configurar a **regra de ciclo de vida** do bucket (recomendado: esconder após **30 dias** e excluir versões
   ocultas após 1 dia), **sem encurtar** a retenção do Object Lock. O script não apaga objetos remotos.
4. A região do bucket é uma **transferência internacional** do dump (LGPD): registre a região e o operador no
   `docs/financas/SEGURANCA-LGPD.md`.
5. `rclone.conf` (`/etc/organiza-ai/rclone.conf`, `0600 root:root`) usando a API S3:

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
> `/etc/organiza-ai/backup.env` contém `BACKUP_DB_USER`, `BACKUP_DB_PASSWORD`, `BACKUP_B2_REMOTE` e, opcionalmente,
> `BACKUP_DIR`/`BACKUP_LOG`/`BACKUP_RETENCAO_DIAS`/`BACKUP_DB_HOST`. **Precedência:** o arquivo vence o ambiente do
> processo; o ambiente vence os padrões. Como o arquivo é lido pelo shell, **aspas simples** em senhas com espaço,
> `$`, `#` ou `!` (ex.: `BACKUP_DB_PASSWORD='...'`) evitam que o valor seja interpretado. O host do banco fora de
> loopback exige `PGSSLMODE=verify-full` (o script recusa sem isso).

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
> `--verificar` prova dependências, permissões, a chave pública (com o **fingerprint** no log) e a **listagem** do
> B2 — não prova escrita no bucket. Depois do primeiro backup, copie o `organiza_ai-*.dump.age.sha256` (ou o
> `sha256=` do log) para **fora da VM**, em canal separado; sem esse hash não há como provar a integridade do
> arquivo baixado (§7).

## 4. Script

Fonte versionada: [`docs/deploy/backup/organiza-backup.sh`](deploy/backup/organiza-backup.sh). Ele **falha
fechado** (`set -euo pipefail`, `umask 077`) e usa `flock` (uma execução por vez). Etapas e códigos de saída:

| Código | Etapa | Efeito em falha |
|---|---|---|
| 0 | ok, ou `IGNORADO` por execução concorrente | — |
| 1 | ambiente/configuração (arquivos, `0600`, chave pública única, dependências, listagem do B2 no `--verificar`) | nada é gerado |
| 2 | `pg_dump -Fc --no-password` | dump parcial é removido; o dump anterior continua no diretório |
| 3 | integridade (`pg_restore -l` + `espacos`, `contas_financeiras` e `lancamentos`), cifra ou hash | se a **cifra** falhar, o dump em claro **desta execução** é mantido (0600), os anteriores são removidos e a poda de 14 dias roda no início do próximo run |
| 4 | envio ao B2 ou conferência do tamanho remoto | o `.age`/`.sha256` local é mantido; o próximo run tenta de novo (nome novo por timestamp) |

Ordem exata: **poda local de 14 dias** → dump → verificação (três tabelas) → **cifra** → confere o cabeçalho
`age-encryption.org/v1` → **SHA-256 do `.age`** (grava `*.sha256` 0600 e loga) → **apaga o dump em claro**
(`shred -u` quando disponível, best-effort) → envia **somente o `.age`** por `copyto` de um arquivo → confere o
tamanho remoto → loga `OK <arquivo.age> bytes=<n> sha256=<hash> destino=<remote>`.

O script também: carrega o `backup.env` **antes** de calcular `DIR`/`LOG`/retenção (o arquivo pode configurá-los);
não usa `set -a` (só o `PGPASSWORD` é exportado, e a senha é removida do ambiente em seguida); recusa
`AGE_SECRET_KEY`/`AGE_IDENTITY`/`SOPS_AGE_KEY_FILE` e arquivos de identidade óbvios; exige o destinatário
`root:root` sem escrita de grupo/outro; exige o banco em loopback ou `PGSSLMODE=verify-full`; e **nunca** executa
`rclone copy`/`sync` do diretório (só `copyto` de um arquivo).

## 5. Unidades systemd

- `organiza-ai-backup.service` (`Type=oneshot`, root, `UMask=0077`, `Nice=10`, `ProtectSystem=strict`,
  `ReadWritePaths=/var/backups/organiza-ai /var/log/organiza-ai`, `NoNewPrivileges=yes`, `PrivateTmp=yes`,
  `CapabilityBoundingSet=` vazio, `PrivateDevices=yes`, `ProtectProc=invisible`, `ProcSubset=pid`,
  `RestrictAddressFamilies=AF_INET AF_INET6 AF_UNIX`, `SystemCallFilter=@system-service`, `RestrictNamespaces=yes`,
  `LimitCORE=0`, `TZ=America/Sao_Paulo`).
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

- **Local:** no **início de cada execução** o script remove `organiza_ai-*.dump.age`, `organiza_ai-*.dump.age.sha256`
  e `organiza_ai-*.dump` com mais de 14 dias (`BACKUP_RETENCAO_DIAS`, padrão 14), com `-maxdepth 1 -xdev`. Em falha
  persistente de cifra, só o dump em claro **mais recente** é mantido; os anteriores são removidos na mesma execução
  (não nasce um claro por dia). **Atenção:** um dump manual que use o mesmo padrão `organiza_ai-*.dump` também entra
  na poda — use outro nome para dumps manuais.
- **Remoto:** regra de ciclo de vida do bucket B2 (recomendado 30 dias), configurada pelo dono no painel/API,
  **compatível com a retenção do Object Lock** (não encurte a imutabilidade). O script **não** executa `rclone
  delete`/`purge`; a application key da VM não tem `deleteFiles`. A poda manual abaixo exige uma credencial
  diferente (com `deleteFiles`) e nunca deve ser automatizada no host.
- **Versões:** com **Versioning + Object Lock** ligados, uma substituição/acesso indevido não apaga a versão
  anterior; a versão retida é a cópia de recuperação.
- Poda manual, se necessária (sempre primeiro com `--dry-run`, com uma credencial que tenha `deleteFiles`):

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
# 1) Na máquina do dono: liste e baixe o .age E o .sha256 do mesmo backup (bucket privado).
rclone --config ~/.config/rclone/rclone.conf lsf b2:organiza-ai-backup/organiza-ai
# O destino do copyto é o NOME do arquivo (um diretório como destino falha).
rclone --config ~/.config/rclone/rclone.conf copyto \
  b2:organiza-ai-backup/organiza-ai/organiza_ai-AAAAmmdd-HHMMSS.dump.age \
  ./organiza_ai-AAAAmmdd-HHMMSS.dump.age
rclone --config ~/.config/rclone/rclone.conf copyto \
  b2:organiza-ai-backup/organiza-ai/organiza_ai-AAAAmmdd-HHMMSS.dump.age.sha256 \
  ./organiza_ai-AAAAmmdd-HHMMSS.dump.age.sha256

# 2) Confira o hash ANTES de decifrar. O valor tem de ser idêntico ao hash guardado FORA da VM
#    (canal separado): se o .age e o .sha256 forem trocados juntos no B2, só a cópia off-VM detecta.
cat organiza_ai-AAAAmmdd-HHMMSS.dump.age.sha256
sha256sum -c organiza_ai-AAAAmmdd-HHMMSS.dump.age.sha256

# 3) Decifre com a chave privada (a que nunca está na VM).
age --decrypt --identity organiza-ai-age.key \
  -o organiza_ai-teste.dump organiza_ai-AAAAmmdd-HHMMSS.dump.age

# 4) Restaure em banco isolado (na VM ou em outro host PostgreSQL 17).
#    --no-owner --no-acl: o dump traz donos/GRANTs para roles que podem não existir fora da VM;
#    o teste isolado prova estrutura, dados e RLS. Os GRANTs ficam para a restauração real (§8).
runuser -u postgres -- createdb -O organiza_ai organiza_ai_restore_test
PGPASSWORD=<segredo> pg_restore -h 127.0.0.1 -U organiza_ai -d organiza_ai_restore_test \
  --no-owner --no-acl organiza_ai-teste.dump

# 5) Confira estrutura, RLS, trigger da auditoria e conteúdo (contagens do seu ambiente).
runuser -u postgres -- psql -d organiza_ai_restore_test -c '\dt'
runuser -u postgres -- psql -d organiza_ai_restore_test -c "SELECT count(*) FROM lancamentos;"
runuser -u postgres -- psql -d organiza_ai_restore_test -c "SELECT relname, relrowsecurity, relforcerowsecurity FROM pg_class WHERE relname IN ('contas_financeiras','lancamentos','auditoria_financeira');"
runuser -u postgres -- psql -d organiza_ai_restore_test -c "SELECT tgname FROM pg_trigger WHERE tgname = 'trg_auditoria_financeira_somente_pii';"

# 6) Ensaie a limpeza de sessão que a restauração real faz (ninguém continua logado com o estado antigo).
runuser -u postgres -- psql -d organiza_ai_restore_test -c 'DELETE FROM sessoes;'
runuser -u postgres -- psql -d organiza_ai_restore_test -c 'DELETE FROM tentativas_login;'

# 7) Limpe: banco de teste, dump em claro (contém todos os espaços e PII) e o .age baixado.
runuser -u postgres -- dropdb organiza_ai_restore_test
shred -u organiza_ai-teste.dump 2>/dev/null || rm -f organiza_ai-teste.dump
rm -f organiza_ai-AAAAmmdd-HHMMSS.dump.age organiza_ai-AAAAmmdd-HHMMSS.dump.age.sha256
```

Critério de aprovação: o `pg_restore` termina sem erro, o `sha256sum -c` confere com o hash off-VM, as tabelas
(incluindo as financeiras) voltam, a RLS e o trigger `trg_auditoria_financeira_somente_pii` estão presentes e as
contagens conferem com uma referência conhecida. Se falhar, **não ligue a flag** e trate como incidente do backup.

## 8. Restauração real (procedimento)

1. Colocar o backend em manutenção (`systemctl stop organiza-ai-backend`).
2. Fazer backup do estado atual antes de sobrescrever (com o script, se possível).
3. Baixar o `.age` **e** o `.sha256`; comparar com o hash guardado **fora da VM**, rodar `sha256sum -c` e só então
   decifrar **na máquina do dono**. Copiar o dump em claro para a VM só durante a janela e apagá-lo ao final
   (`shred -u` quando disponível; o arquivo contém todos os espaços e a trilha).
4. Criar banco novo ou limpar o existente com autorização.
5. `pg_restore` do dump escolhido.
6. Ajustar ownership para `organiza_ai`.
7. **Forçar re-login:** `DELETE FROM sessoes;` e `DELETE FROM tentativas_login;` (sessões e bloqueios antigos não
   podem voltar com o backup). Se o backup for anterior a uma troca de senha/segredo, **rotacione** as senhas
   administrativas e os segredos (role de backup, application key do B2 e, se aplicável, a chave do `age`) antes de
   subir a API.
8. Aplicar as migrations que faltarem **na ordem do `DEPLOY-VM-POSTGRESQL.md` §3.1** (V006 → V008 → … → V013 →
   V007 por último), **não só a V007**; conferir o trigger `trg_auditoria_financeira_somente_pii` e as políticas de
   RLS/`FORCE` das tabelas financeiras.
9. Recriar as roles `organiza_ai`, `organiza_ai_app` e `organiza_ai_backup` e repetir os `GRANT`s da §2.1 do
   `DEPLOY-VM-POSTGRESQL.md`; conferir que a aplicação continua sem `BYPASSRLS` e que a trilha segue append-only
   (`has_table_privilege('organiza_ai_app','auditoria_financeira','UPDATE')` falso; `UPDATE` por coluna só em
   `ip`/`user_agent`).
10. Subir backend e validar login/admin **com o usuário restrito** (`DB_USERNAME=organiza_ai_app`).
11. Se falhar, restaurar o backup anterior.

> O dump **não** inclui roles nem `GRANT`s: recrie-as e repita os `GRANT`s de `DEPLOY-VM-POSTGRESQL.md` §2.1 antes
> de subir a API. As políticas de RLS e o trigger da trilha são objetos do banco e voltam no dump; um dump anterior à
> V008 precisa das migrations seguintes na ordem do §3.1 para o trigger/`GRANT`s existirem.

## 9. Monitoramento e falhas

- `systemctl --failed`, `journalctl -u organiza-ai-backup.service` e `tail -n 20 /var/log/organiza-ai/backup.log`.
- O log registra `INICIO` (com o `fingerprint` do destinatário), `OK ... sha256=... destino=...` e
  `ERRO [código] ...` (sem senha/PII). **Um dia sem `OK` é falha** do backup: verifique o timer, o espaço em disco,
  o PostgreSQL e as credenciais do B2.
- Guarde o `sha256` do `.age` **fora da VM** (log/`.sha256` → gerenciador de senhas ou nota offline) em canal
  separado; é o que prova a integridade do arquivo baixado e detecta substituição do par `.age`/`.sha256` no B2.
- Falha de **envio** não perde o backup: o `.age`/`.sha256` fica local por 14 dias; rode de novo depois de corrigir.
- Falha de **cifra** mantém o dump em claro **desta execução** (0600) e remove os claros anteriores; a poda de 14
  dias roda no início de cada execução, então o claro remanescente não se acumula. Corrija a chave/`age` e rode de
  novo; se não agir, o próximo run mantém apenas o novo claro. O `shred -u` do claro é **best-effort** (em FS
  copy-on-write/journaling pode não sobrescrever todos os blocos).
- Sinais `SIGTERM`/`SIGINT` removem dump/lista/hash parciais; depois de uma cifra válida o `.age` é preservado.
- Se o B2 tiver **Versioning + Object Lock**, uma versão substituída/apagada continua recuperável; sem isso, a
  cópia depende só da application key sem `deleteFiles` (§2.2).
- Não há alerta externo nesta entrega (sem serviço novo). O `systemctl --failed`/log é o sinal; monitoramento
  ativo é decisão de operação.

## 10. Limitações e riscos

- Backup e banco na mesma VM; a cópia no B2 é o que sobrevive à perda do servidor. Perder a chave privada perde
  **todos** os backups (por desenho).
- O dump contém dados de todos os espaços e a trilha (PII); o backblaze B2 é **operador** (recebe o dump completo,
  cifrado), a região é **transferência internacional** e a retenção é **14 dias local e até 30 remotos conforme o
  lifecycle configurado** (regra do bucket a configurar pelo dono). A exclusão de conta
  **não apaga imediatamente** as cópias; restaurar uma cópia pode ressuscitar dados e exigir reconciliação. Base
  legal/RIPD são pendência do dono (`docs/financas/SEGURANCA-LGPD.md`).
- O `age` **não autentica o remetente**: quem tiver a chave pública pode cifrar qualquer conteúdo. O SHA-256
  guardado fora da VM, comparado antes de decifrar, é a âncora de integridade/autenticidade; o `sha256sum -c` sozinho
  não detecta um par `.age`/`.sha256` trocado no B2.
- O script não testa a decifra (não tem a chave privada): a prova real é o §7, com o arquivo baixado.
- A retenção remota depende da regra de ciclo de vida do bucket; sem ela, o custo cresce e o dado fica retido além
  do necessário (LGPD). O lifecycle precisa ser compatível com o Object Lock.
- O teste de restauração não substitui um ensaio de disaster recovery completo.
- Risco **R3** do threat model: a criptografia em repouso está implementada no repositório; o risco só fecha com a
  instalação e o teste de restauração no ambiente (dono). O **T8** fica parcialmente mitigado até a application key
  sem `deleteFiles` + Versioning/Object Lock + hash off-VM serem aplicados e testados.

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
- **Correções da rodada 2 (segurança, 2026-12-02):** SHA-256 do `.age` (`.sha256` 0600 + log, hash guardado fora
  da VM), application key sem `deleteFiles`, **Versioning + Object Lock** como condição de release, script só com
  `copyto` de um arquivo, LGPD do B2 (operador/transferência internacional/retenção/exclusão), limpeza de
  `sessoes`/`tentativas_login` e rotação de senhas na restauração, conferência do trigger/`GRANT`s da auditoria,
  recusa de `AGE_SECRET_KEY`/`AGE_IDENTITY` e fingerprint, hardening da unit (`CapabilityBoundingSet=`,
  `PrivateDevices`, `ProtectProc`, `ProcSubset`, `RestrictAddressFamilies`, `SystemCallFilter`, `LimitCORE`,
  `RestrictNamespaces`), `shred`, `-maxdepth 1 -xdev`, precedência do `backup.env` e `BACKUP_DB_HOST` em loopback.
  Decisões D358–D365.

## 12. Referências

- `docs/financas/DECISOES-DONO.md` — DD-10.
- `docs/deploy/backup/` — script, unidades e exemplos.
- `docs/DEPLOY-VM-POSTGRESQL.md` §2–3.1 e §8 (roles, ordem das migrations e restauração).
- `docs/financas/THREAT-MODEL.md` — R3/R15, T8, I8, E8 e §6.
- `docs/financas/SEGURANCA-LGPD.md` — B2 como operador, transferência internacional, retenção e exclusão nos backups.
- `docs/financas/CHECKLIST-RELEASE-4.0.md` §2.1/§5.5 (janela, riscos e condição de imutabilidade).
