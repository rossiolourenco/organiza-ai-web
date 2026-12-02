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
`age` (`age1...`) fica em `/etc/organiza-ai/age-recipient.txt`; a **privada** fica só com o dono, fora da VM.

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

`--verificar` confere dependências (`pg_dump`, `pg_restore`, `age`, `rclone`, `flock`), permissões `0600` dos
segredos, exatamente uma chave pública `age1...` (e nenhuma chave privada) e a **listagem** do B2 — não prova
permissão de escrita no bucket e **não gera nem envia dump**. O primeiro backup real pode ser disparado com
`systemctl start organiza-ai-backup.service`; a evidência deve constar em `/var/log/organiza-ai/backup.log` e
`systemctl list-timers organiza-ai-backup.timer`.

## Regras que não podem regredir

- O dump é **cifrado com `age` antes de qualquer envio**; só o `.age` vai ao B2 e o `.dump` em claro é apagado
  logo depois da cifra (`BackupCriptografadoTests`, rodando no gate).
- A senha da role de backup e a application key do B2 ficam `0600 root` e nunca aparecem em log/`echo`.
- Retenção **local** de 14 dias, aplicada no início de cada execução; a retenção remota é do bucket (lifecycle,
  recomendado 30 dias) — o script **não** apaga objetos no B2. Um dump manual com nome `organiza_ai-*.dump` também
  entra na poda; use outro nome. Em falha de cifra, só o claro mais recente é mantido.
- O script exige o schema 4.0 (`contas_financeiras`/`lancamentos`); em banco 3.3.1, use o `pg_dump` manual para o
  backup pré-janela.
- A restauração de teste é feita com o **arquivo baixado** e a chave privada na máquina do dono (§7 do guia), com
  `pg_restore --no-owner --no-acl`; os `GRANT`s são recriados só na restauração real (§8).
