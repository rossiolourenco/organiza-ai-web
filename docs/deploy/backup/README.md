# Backup da VM — artefatos versionados (F1-T14, DD-10)

> Fonte da verdade deste backup: `docs/DEPLOY-VM-BACKUP.md` (guia completo, custódia da chave, restauração,
> retenção e evidências). Estes arquivos são **copiados para o host pelo dono**; o agente não instala, não acessa
> a VM e não cria conta/bucket no Backblaze.

## Arquivos

| Arquivo | Vai para | Permissão |
|---|---|---|
| `organiza-backup.sh` | `/usr/local/bin/organiza-backup.sh` | `0750 root:root` |
| `organiza-ai-backup.service` | `/etc/systemd/system/organiza-ai-backup.service` | `0644 root:root` |
| `organiza-ai-backup.timer` | `/etc/systemd/system/organiza-ai-backup.timer` | `0644 root:root` |
| `backup-env.example` | `/etc/organiza-ai/backup.env` (com a senha real) | `0600 root:root` |
| `rclone.conf.example` | `/etc/organiza-ai/rclone.conf` (com a application key real) | `0600 root:root` |

Os dois exemplos têm **marcadores** (`<...>`); nenhum segredo real entra no repositório. A chave **pública** do
`age` (`age1...`) fica em `/etc/organiza-ai/age-recipient.txt`, `root:root` e sem escrita de grupo/outro; a
**privada** fica só com o dono, fora da VM (com passphrase/cópia offline). O `.gitignore` ignora `*.age.key`,
`age-recipient.txt`, `backup.env` e `rclone.conf`.

## Instalação (no host, como root)

```bash
install -m 0750 -o root -g root organiza-backup.sh /usr/local/bin/organiza-backup.sh
install -m 0644 -o root -g root organiza-ai-backup.service /etc/systemd/system/
install -m 0644 -o root -g root organiza-ai-backup.timer /etc/systemd/system/

install -d -m 0700 -o root -g root /etc/organiza-ai /var/backups/organiza-ai
# /var/log/organiza-ai é do backend (organiza:organiza, 0750): não mude o dono.
[ -d /var/log/organiza-ai ] || install -d -m 0750 -o organiza -g organiza /var/log/organiza-ai
install -m 0600 -o root -g root backup-env.example /etc/organiza-ai/backup.env   # preencha a senha
install -m 0600 -o root -g root rclone.conf.example /etc/organiza-ai/rclone.conf # preencha a application key

# chave pública do age (gerada na máquina do dono; ver §2 do guia)
install -m 0644 -o root -g root age-recipient.txt /etc/organiza-ai/age-recipient.txt

systemctl daemon-reload
systemctl enable --now organiza-ai-backup.timer
/usr/local/bin/organiza-backup.sh --verificar
```

`--verificar` confere dependências (`pg_dump`, `pg_restore`, `age`, `rclone`, `flock`, `sha256sum`), permissões
`0600` dos segredos, dono/permissão do destinatário, exatamente uma chave pública `age1...` (e nenhuma chave
privada no ambiente/caminhos óbvios), o `fingerprint` público no log e a **listagem** do B2 — não prova permissão de
escrita no bucket e **não gera nem envia dump**. O host do banco fora de loopback exige `PGSSLMODE=verify-full`.
O `backup.env` vence o ambiente do processo; o ambiente vence os padrões. O primeiro backup real pode ser disparado
com `systemctl start organiza-ai-backup.service`; a evidência deve constar em `/var/log/organiza-ai/backup.log` e
`systemctl list-timers organiza-ai-backup.timer`.

## Regras que não podem regredir

- O dump é **cifrado com `age` antes de qualquer envio**; só o `.age` vai ao B2 (por `copyto` de um arquivo) e o
  `.dump` em claro é apagado logo depois da cifra (`BackupCriptografadoTests`, rodando no gate). O `.age` ganha um
  **SHA-256** (`*.sha256` 0600 + log); o dono guarda o hash **fora da VM**, em canal separado, e confere com
  `sha256sum -c` antes de decifrar.
- A senha da role de backup e a application key do B2 ficam `0600 root` e nunca aparecem em log/`echo`.
- **Imutabilidade (condição de release):** a application key da VM é **sem `deleteFiles`** (só listar/escrever) e o
  bucket tem **Versioning + Object Lock** com retenção compatível com o lifecycle. O script **nunca** apaga/sobrescreve
  no B2 (`rclone delete`/`purge` não existem nele).
- Retenção **local** de 14 dias, aplicada no início de cada execução; a retenção remota é do bucket (lifecycle,
  recomendado 30 dias) — o script **não** apaga objetos no B2. Um dump manual com nome `organiza_ai-*.dump` também
  entra na poda; use outro nome. Em falha de cifra, só o claro mais recente é mantido.
- O script exige o schema 4.0 (`contas_financeiras`/`lancamentos`); em banco 3.3.1, use o `pg_dump` manual para o
  backup pré-janela.
- A restauração de teste é feita com o **arquivo baixado** e a chave privada na máquina do dono (§7 do guia), com
  `sha256sum -c`, `pg_restore --no-owner --no-acl` e limpeza de `sessoes`/`tentativas_login`; os `GRANT`s são
  recriados só na restauração real (§8) e o trigger da auditoria é conferido.
- **LGPD:** o Backblaze B2 é **operador** (recebe o dump completo, cifrado), a região é **transferência
  internacional**, a retenção é 14/30 dias e a exclusão de conta **não apaga imediatamente** as cópias (restaurar pode
  ressuscitar dados e exige reconciliação); base legal/RIPD são pendência do dono (`docs/financas/SEGURANCA-LGPD.md`).
