# Spec F1-T14: backup criptografado (`age`) com cópia externa diária para Backblaze B2 (DD-10)

> Modelo `docs/specs/_TEMPLATE.md`, no nível das specs da F1. Decisão do dono: **DD-10** em
> `docs/financas/DECISOES-DONO.md` — `age` + **Backblaze B2 (API S3)**, chave privada **só com o dono, fora da VM**,
> retenção local de **14 dias** mantida e **teste de restauração do arquivo baixado**. Dívidas do
> `docs/financas/CHECKLIST-RELEASE-4.0.md` §2.1/§5.5 (R3/R15). Decisões do executor: D341–D350 em
> `docs/auto/DECISOES-F1.md`.

- **Status:** Aprovada (modo autônomo, 2026-12-02) · parte `-api` entregue (§12)
- **Data:** 2026-12-02 · **Responsável:** dono do produto (aprovada pelo executor no modo autônomo)
- **Tarefa:** F1-T14 · **Fase:** 1 · **Prioridade:** P0 de release (antes de ligar a flag em produção) ·
  **Release:** 4.0.0
- **Requisitos:** RNF-07 (RPO ≤ 24 h, RTO ≤ 4 h) · **Decisões do dono:** DD-10 · **Regras:** nenhuma RN de negócio ·
  **ADRs:** nenhuma nova (operação/script; ADR-só se virar serviço ou mudar schema)
- **Sub-tarefas:** `F1-T14-api` (organiza-ai-web). **Web e Mobile não se aplicam** — não há tela nem contrato de API.
- **Depende de:** F1-T10 (checklist), F1-T13 (janela de deploy) e da conta/bucket do B2 criados pelo dono.

## 1. Problema e objetivo

O backup atual é um `pg_dump -Fc` **em claro** em `/var/backups/organiza-ai`, na **mesma VM** do banco, sem
criptografia em repouso e sem cópia externa (`DEPLOY-VM-BACKUP.md` §1/§10; `DEPLOY-VM-ARCHITECTURE.md` §7;
`DEPLOY-VM-SECURITY.md` §8). O threat model registra o risco **R3** (dump com `BYPASSRLS` sem criptografia/retenção
definida) e a **R15** (PostgreSQL sem TLS em loopback). A DD-10 decidiu: **TLS app↔banco não é necessário** (loopback
na mesma máquina) e **o backup passa a ser cifrado com `age` e copiado diariamente para o Backblaze B2 pela API S3
antes de ligar a flag**, com a chave privada **só com o dono, fora da VM**, retenção local de 14 dias e **teste de
restauração do arquivo baixado**.

Sem esta tarefa o release não tem como cumprir o §2.1 (backup completo antes da janela) nem fechar o R3: não existe
script versionado com cifra, destino externo, retenção e procedimento de restauração verificável. O agente **não**
instala na VM, não cria conta/bucket e não acessa produção — entrega script, unidades, exemplos e guia.

**Sucesso:** o dono copia os artefatos para o host, preenche as credenciais, roda `organiza-backup.sh --verificar`
e o timer diário gera `organiza_ai-*.dump.age` local e no bucket; um arquivo **baixado do B2** é decifrado com a
chave privada na máquina do dono e restaurado num banco isolado, com estrutura, RLS e contagens conferidas.

## 2. Usuários e cenários

- **Dono/infraestrutura:** gera o par de chaves do `age` fora da VM, cria o bucket privado e a application key do B2,
  instala os artefatos, roda o pré-voo, acompanha o log e executa o teste de restauração (§7 do guia).
- **Desenvolvedor/revisor:** audita o script e as unidades versionadas sem acesso à VM; a guarda estática
  `BackupCriptografadoTests` roda no gate e reprova regressão de cifra/segredo/retenção.
- **Operação em incidente:** baixa o `.age`, decifra na máquina do dono, restaura no banco de manutenção e apaga o
  dump em claro ao final.
- **Usuário final:** nenhum contato — não há tela nem API.

## 3. Requisitos funcionais

| ID | Requisito | Prioridade |
|---|---|---|
| RF-T14.1 | O script versionado faz `pg_dump -Fc --no-password` com a role dedicada `organiza_ai_backup` (`BYPASSRLS`, só leitura), valida o dump com `pg_restore -l` e um smoke de `espacos`, `contas_financeiras` **e** `lancamentos`, **cifra com `age` para a chave pública do dono**, apaga o dump em claro, envia **somente o `.age`** ao B2 e confere o tamanho do objeto remoto | Must |
| RF-T14.2 | A **chave privada do `age` não fica na VM**: o arquivo de destinatários tem exatamente uma chave pública `age1...`; o script **recusa** chave privada (`AGE-SECRET-KEY-…`), `--passphrase`, `age-keygen` e decifra na VM | Must |
| RF-T14.3 | Segredos separados e `0600 root`: `/etc/organiza-ai/backup.env` (role/senha + destino) e `/etc/organiza-ai/rclone.conf` (**application key** do B2 pela **API S3**); exemplos versionados só com marcadores; nada de senha/token no log ou no `echo` | Must |
| RF-T14.4 | A cópia externa usa **Backblaze B2 pela API S3** (`rclone`, `type = s3`, `provider = Backblaze`), com bucket privado e application key restrita ao bucket; a configuração e a regra de ciclo de vida são do dono | Must |
| RF-T14.5 | Unidades systemd versionadas: serviço `oneshot` root com `UMask=0077`, `ProtectSystem=strict`, `ReadWritePaths` só de backup/log, `NoNewPrivileges`, `PrivateTmp`, `ProtectHome`, `TZ=America/Sao_Paulo`; timer diário `02:30 America/Sao_Paulo`, `Persistent=true`, atraso aleatório de 300 s | Must |
| RF-T14.6 | Retenção **local** de 14 dias (`organiza_ai-*.dump.age` e `*.dump` legado/falha) aplicada **no início de cada execução**; falha de cifra mantém só o claro mais recente. A retenção **remota** é regra de ciclo de vida do bucket (recomendado 30 dias) ou poda manual com `--dry-run` — o script **não** apaga objetos no B2 | Must |
| RF-T14.7 | O guia `docs/DEPLOY-VM-BACKUP.md` cobre instalação, geração/custódia da chave, bucket/app key, `--verificar`, falhas/códigos de saída, monitoramento, retenção, **teste de restauração do arquivo baixado** (download com nome do arquivo, decifra na máquina do dono e `pg_restore --no-owner --no-acl` em banco isolado), restauração real e limitações | Must |
| RF-T14.8 | Modo `--verificar` confere dependências, permissões, chave pública e a **listagem** do B2 (não prova escrita) **sem gerar nem enviar dump**; execução concorrente é ignorada (`flock`); toda falha de etapa retorna código próprio e registra `ERRO [código]` | Must |
| RF-T14.9 | A guarda estática `BackupCriptografadoTests` roda no gate (H2) e reprova se a cifra deixar de vir antes do envio, se o dump em claro for enviado/ficar, se uma chave privada aparecer nos artefatos ou se o procedimento de restauração/segredo sumir | Must |

## 4. Regras e restrições

- **DD-10 (literal):** backup **criptografado com `age`** e **cópia externa diária para o Backblaze B2 (API S3)**
  antes de ligar a flag; **chave privada só com o dono, fora da VM**; **retenção local de 14 dias mantida**; **teste
  de restauração do arquivo baixado**. **TLS app↔banco não é necessário** (PostgreSQL só em loopback).
- **Ordem obrigatória:** **poda local (14 dias)** → dump → verificação (três tabelas) → **cifra** → cabeçalho `age`
  → **apaga o dump em claro** → envio do `.age` → conferência do tamanho remoto. Nada em claro sai da VM; o local
  guardado são só `.age`.
- **Falha fechado:** `set -euo pipefail`, `umask 077`, `flock`, `--no-password`; código 1 ambiente/configuração,
  2 dump, 3 integridade/cifra, 4 envio. Falha de cifra mantém o dump em claro **desta execução** (0600), remove os
  claros anteriores e a poda roda no início de cada run; falha de envio mantém o `.age` local. `SIGTERM`/`SIGINT`
  limpam dump/lista parciais (o `.age` válido é preservado).
- **Retenção:** local 14 dias (parâmetro, mínimo 1), aplicada no **início** de cada execução; remota por lifecycle do
  bucket (recomendado 30 dias). Um dump manual com nome `organiza_ai-*.dump` também entra na poda. O script não
  executa `rclone delete`/`purge` — destruir objeto remoto é decisão explícita do operador.
- **Pré-4.0:** o script exige o schema 4.0 (`contas_financeiras`/`lancamentos`). O backup **pré-janela** de um banco
  3.3.1 usa o `pg_dump` manual com a role de backup; a unidade cifrada entra **depois** das migrations.
- **Diretórios:** `/etc/organiza-ai` e `/var/backups/organiza-ai` são root `0700`; `/var/log/organiza-ai` é do
  backend (`organiza:organiza`, `0750`) e **não** tem o dono alterado pelo runbook.
- **Restauração de teste:** com o **arquivo baixado**, `pg_restore --no-owner --no-acl` em banco isolado; os
  `GRANT`s são recriados apenas na restauração real.
- **Custódia da chave:** gerada com `age-keygen` **na máquina do dono**; a pública vai para
  `/etc/organiza-ai/age-recipient.txt`; a privada nunca entra na VM/repo/log. **Perder a privada = backups
  irrecuperáveis** (por desenho); guardar em gerenciador de senhas + cópia offline.
- **Segredos:** `backup.env` e `rclone.conf` `0600 root:root` (verificados por `stat`); exemplos com `<...>`;
  nenhuma senha/token em log, `echo`, mensagem de erro, repositório ou bundle; a senha é removida do ambiente depois
  de montar o `PGPASSWORD`.
- **Role de backup:** `organiza_ai_backup` com `BYPASSRLS`, só leitura, fora da aplicação; nunca `DB_USERNAME`/
  `DB_PASSWORD` da API. `ALTER DEFAULT PRIVILEGES` mantém tabelas/sequences futuras legíveis.
- **Infraestrutura:** pacotes `age`, `rclone`, `postgresql-client` e `util-linux` são instalados **pelo dono** na
  VM; não são dependências da aplicação. O agente não instala, não acessa a VM, não cria conta/bucket/chave.
- **Gate intacto:** nenhuma mudança em `verify-premium.sh`/CI. O teste novo é H2 e roda no gate normal; não há
  cenário PG novo (sem SQL/migration).
- **Sem API/cliente:** nenhuma rota, DTO, tela ou app; Tarefas/Admin intocados.

## 5. Fora de escopo

- Instalar na VM, rodar o backup, criar conta/bucket/application key no B2, configurar lifecycle ou aplicar no host
  (dono).
- Rotação automática de chave do `age` ou da application key do B2; cofre/HSM.
- Monitoramento ativo/alerta externo (sem serviço novo); o sinal é `systemctl --failed`/log.
- Poda automática no B2 e automação do teste de restauração.
- TLS entre API e PostgreSQL (DD-10: dispensado) e qualquer mudança em migration, schema, API ou clientes.
- Backup do app mobile, do Nginx ou de arquivos de release.

## 6. Critérios de aceite

- [x] **CA1** — o script existe, cifra com `age` **antes** do envio, apaga o dump em claro, envia **só** o `.age` e
  confere `espacos`, `contas_financeiras` e `lancamentos` (verificado; provado por mutação).
- [x] **CA2** — a chave privada não está em nenhum artefato; o script recusa chave privada no destinatário, não usa
  `--passphrase`/`age-keygen`/decifra; exemplos sem segredo; log sem senha (verificado).
- [x] **CA3** — serviço `oneshot` endurecido, `TZ=America/Sao_Paulo` e timer diário persistente com os parâmetros da
  RF-T14.5 (verificado).
- [x] **CA4** — retenção local de 14 dias **no início da execução**, um único claro em falha de cifra, ausência de
  `rclone delete`/`purge` e aviso de que `organiza_ai-*.dump` manual entra na poda (verificado).
- [x] **CA5** — o guia documenta a chave fora da VM e o **teste de restauração do arquivo baixado**: download com o
  nome do arquivo, `age --decrypt`, `pg_restore --no-owner --no-acl`, banco isolado e limpeza (verificado).
- [x] **CA6** — o README instala com dono/permissão, cria `/var/log/organiza-ai` só se faltar (`organiza:organiza`)
  e **não** troca o dono; `--verificar`; nenhum arquivo de produção/API/Tarefas/Admin tocado; `--backend` verde com
  **573 H2** (566 + 7) e gate full verde (§12).
- [x] **CA-A1** — o guia separa `/etc/organiza-ai`/`/var/backups/organiza-ai` (root `0700`) de
  `/var/log/organiza-ai` (backend `organiza:organiza 0750`, dono intocado) (verificado).
- [x] **CA-limite** — mutação: envio do dump em claro, `--passphrase` e chave privada no README → **3 falhas**
  distintas na guarda estática, revertidas e verdes (D349/§10).
- [x] **CA-tarefas** — nenhum arquivo de Tarefas/Admin, API ou migration alterado; frontend inalterado.
- **CA-dono** (não concluído por desenho) — instalar os artefatos, rodar `--verificar` e o primeiro backup, conferir
  o objeto no bucket, **baixar um `.age` e restaurar** num banco isolado com RLS/contagens, registrar a evidência no
  checklist §2.1/§5.5 e só então ligar a flag. **Dono: infraestrutura/produto.**

## 7. Requisitos não-funcionais

- **RPO ≤ 24 h:** timer diário 02:30 (America/Sao_Paulo), `Persistent=true` recupera a janela perdida.
- **RTO ≤ 4 h:** guia de restauração com comandos, banco isolado e limpeza; a chave privada está com o dono (passo
  humano inevitável).
- **Segurança:** criptografia autenticada do `age` (X25519+ChaCha20-Poly1305); bucket privado; chave privada fora da
  VM; segredos 0600; princípio da menor exposição no serviço systemd.
- **LGPD:** o dump contém dados de todos os espaços e a trilha (IP/UA) — acesso restrito ao dono, retenção remota
  limitada por lifecycle, dump em claro apagado após a cifra e no fim da restauração.
- **Operação:** código de saída/log claros; sem alerta externo nesta entrega.

## 8. Contrato operacional (não há API)

| Artefato | Instalado em | Permissão | Função |
|---|---|---|---|
| `docs/deploy/backup/organiza-backup.sh` | `/usr/local/bin/organiza-backup.sh` | `0750 root:root` (fonte `100755`) | dump + verificação + cifra + envio + retenção |
| `docs/deploy/backup/organiza-ai-backup.service` | `/etc/systemd/system/` | `0644` | oneshot root endurecido |
| `docs/deploy/backup/organiza-ai-backup.timer` | `/etc/systemd/system/` | `0644` | diário 02:30 persistente |
| `docs/deploy/backup/backup-env.example` | `/etc/organiza-ai/backup.env` | `0600` | `BACKUP_DB_USER`, `BACKUP_DB_PASSWORD`, `BACKUP_B2_REMOTE` |
| `docs/deploy/backup/rclone.conf.example` | `/etc/organiza-ai/rclone.conf` | `0600` | application key B2 (S3) |

CLI: `organiza-backup.sh` (backup) e `organiza-backup.sh --verificar` (pré-voo, sem dump). Saída de log:
`INICIO backup <stamp>`, `OK <arquivo.age> bytes=<n> destino=<remote>`, `ERRO [<código>] <motivo>` — sem segredo/PII.

Exemplo de evidência esperada (formato, não executado nesta sessão):

```text
2026-12-02T02:30:07-03:00 INICIO backup 20261202-023007
2026-12-02T02:30:31-03:00 OK /var/backups/organiza-ai/organiza_ai-20261202-023007.dump.age bytes=1234567 destino=b2:organiza-ai-backup/organiza-ai/organiza_ai-20261202-023007.dump.age
```

## 9. Impacto por camada

- **API (este repositório):** nenhum código de produção, rota, DTO, migration ou schema. Entram os artefatos
  operacionais em `docs/deploy/backup/`, o guia e a guarda estática em `backend/src/test` (H2).
- **Banco:** nenhuma migration; a role `organiza_ai_backup` já é provisionada pelo runbook.
- **Web/Mobile:** nada.
- **Skills:** `ds-devops` + `ds-security` + `ds-privacy` + `organiza-financas-dominio` (PII no dump).
- **Threat model:** sim — R3 (criptografia em repouso), R15 (TLS dispensado pela DD-10), T8/I8/E8 e §9.1.

## 10. Testes esperados

| Cenário | Camada | Tipo | Regra |
|---|---|---|---|
| Ordem poda → cifra → apaga claro → envia `.age`; nunca `copyto "$ARQUIVO"` | backend/H2 | estático | RF-T14.1, CA1 |
| `pg_restore -l` + smoke `espacos`/`contas_financeiras`/`lancamentos`, poda cedo, um claro em falha, `flock`, sem `rclone delete` | backend/H2 | estático | RF-T14.1/6/8, CA4 |
| `--no-password`, `trap` SIGTERM/SIGINT e `unset BACKUP_DB_PASSWORD` | backend/H2 | estático | RF-T14.8/3, CA2 |
| Recusa de chave privada/`--passphrase`/`age-keygen`/decifra; `0600`; sem `DB_USERNAME=`/`DB_PASSWORD=`; log sem interpolar segredo (inclusive fora do começo da linha) | backend/H2 | estático | RF-T14.2/3, CA2 |
| Serviço endurecido (`ProtectSystem=strict`, `ReadWritePaths`, `NoNewPrivileges`, `UMask=0077`, `TZ`), `Documentation` em `current/` e timer 02:30 persistente | backend/H2 | estático | RF-T14.5, CA3 |
| Exemplos só com marcadores; nenhum artefato contém `AGE-SECRET-KEY-1` | backend/H2 | estático | RF-T14.2/3, CA2 |
| README instala `0750`/`0600` e cria `/var/log/organiza-ai` com `organiza:organiza` sem trocar o dono | backend/H2 | estático | RF-T14.8, CA6/CA-A1 |
| Guia com chave fora da VM, download para o nome do arquivo, `--no-owner --no-acl`, `organiza_ai_restore_test`, `BYPASSRLS` | backend/H2 | estático | RF-T14.7, CA5 |
| Mutação: envio em claro / `--passphrase` / chave privada no README | backend | mutação | CA-limite (3 falhas) |
| Gate `--backend` (573 H2) e full do orquestrador | repo | gate | CA6 |

## 11. Questões em aberto

Nenhuma pendente de decisão: as escolhas de implementação estão registradas em D341–D350 e as correções da revisão
em D351–D357 (diretório de log do backend, smoke das três tabelas, poda cedo/um claro, download com nome,
`--no-owner --no-acl`, evidência do gate e baixos). Riscos residuais operacionais: custódia da chave privada (perda
= irrecuperável), dependência da regra de lifecycle do bucket para a retenção remota e ausência de alerta externo —
todos com dono no checklist (§2.1/§5.5).

## 12. Entrega (parte `-api`, 2026-12-02)

- `docs/deploy/backup/`: `organiza-backup.sh` (`100755`), `organiza-ai-backup.service`, `organiza-ai-backup.timer`,
  `backup-env.example`, `rclone.conf.example` e `README.md`.
- `docs/DEPLOY-VM-BACKUP.md` reescrito (estratégia, chaves, instalação, script/códigos, systemd, retenção,
  restauração do arquivo baixado, restauração real, monitoramento, limitações, evidência).
- `BackupCriptografadoTests` (**7 testes**) verde; mutação com **3 falhas** distintas, revertida e verde de novo.
  **Evidência do gate:** `cd backend && ./mvnw -q -Dtest=BackupCriptografadoTests test` verde; gate `--backend` com
  **573 H2** (566 + 7); gate full do orquestrador verde na árvore final. Correções da rodada 1 em D351–D357.
- **Pendências do dono:** instalar, `--verificar`, primeiro backup, conferir o objeto no B2, **baixar e restaurar**
  (§7 do guia) e registrar no checklist; a flag só liga depois. Nenhum arquivo de Tarefas/Admin/API/migration e
  nenhuma dependência da aplicação.
