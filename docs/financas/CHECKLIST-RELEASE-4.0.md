# Checklist de release 4.0 — módulo Finanças

> **Dono do checklist:** dono do produto · **Execução:** operação + desenvolvimento · **Criado na F1-T10-api
> (2026-12-01, modo autônomo)**.
>
> Como usar: cada item é **verificável** (comando, consulta ou artefato citado) e só pode ser marcado `[x]` com a
> evidência ao lado. Item sem dono/data **bloqueia** o release; item classificado como **dívida aceita** não bloqueia,
> mas precisa de dono e gatilho. As decisões do dono em `docs/financas/DECISOES-DONO.md` (**DD-01..DD-11**) valem
> sempre e estão mapeadas no §7.1. Este documento **não** aplica migration, não faz deploy e não muda código: ele é o
> roteiro da janela.

## 1. Versão e janela

> **Decisões do dono:** **DD-01..DD-03** estão aplicadas no §5/§7; **DD-04..DD-11** estão mapeadas no §7.1 (cada
> linha P1–P16 diz o que já foi decidido e o que falta executar).

- [ ] **1.1** A **3.3.1 está publicada e em produção** antes do primeiro deploy da 4.0: branch `release/3.3.1`,
  `VERSION=3.3.1`, hotfix de segurança do `AutorizacaoFilter` aplicado (sem cherry-pick cego do arquivo com Problem
  Details). Evidência: `git tag`, notas de release e `GET /api/modulos` respondendo sem `financas`.
- [ ] **1.2** `VERSION=4.0.0` no release e consistente em `frontend/package.json` e `backend/pom.xml`
  (`bash scripts/verify-premium.sh --release` valida os três).
- [ ] **1.3** Notas de release dizem que **Finanças nasce atrás da flag** (`app.modulos.financas.habilitado=false`) e
  que Tarefas/Admin não mudam de contrato.
- [ ] **1.4** A ordem da janela é a de `docs/DEPLOY-VM-POSTGRESQL.md` §3.1: roles/`GRANT` → V006/V008/V009/V010/V011/
  V012/V013 → backend 4.0 com `DB_USERNAME=organiza_ai_app` → V007 → smoke test. Data/hora e responsáveis registrados.

## 2. Banco de dados (migrations, roles e `ddl-auto`)

- [ ] **2.1** Backup completo + ensaio em **cópia PostgreSQL 17** antes da janela (RNF-07: RPO ≤ 24 h, RTO ≤ 4 h).
  A role de backup `organiza_ai_backup` (`BYPASSRLS`, só leitura, fora da aplicação) e o smoke do dump com
  `espacos`, `contas_financeiras` e `lancamentos` estão validados (`V008`/`V009` concedem `SELECT` a ela quando
  existe). **DD-10 versionada na F1-T14:** `docs/deploy/backup/` cifra com `age`, envia só o `.age` ao B2 e mantém
  14 dias local (script exige schema 4.0; o backup pré-janela de 3.3.1 é `pg_dump` manual); falta o dono instalar
  (**sem trocar o dono de `/var/log/organiza-ai`**), rodar `--verificar`/o primeiro backup e **restaurar um arquivo
  baixado** (guia §7, `sha256sum -c` + `pg_restore --no-owner --no-acl`) com a evidência aqui.
  **Condição de release (imutabilidade/menor privilégio):** a application key da VM **sem `deleteFiles`**, bucket com
  **Versioning + Object Lock** e **lifecycle de 30 dias** (retenção compatível, incluindo versões ocultas) e hash
  SHA-256 do `.age` guardado **fora da VM** em canal separado. Sem os três, a cópia pode ser apagada/substituída e o
  release **não** liga a flag. O texto público diz "até 30 dias, conforme o ciclo de vida configurado" — a
  instalação/medição do lifecycle é do dono (guia §6).
- [ ] **2.2** Role **`organiza_ai_app`** criada/validada **antes** da V006/V008/V009/V010/V011: `NOSUPERUSER`,
  `NOBYPASSRLS`, não dona das tabelas; `GRANT` mínimo da §2.1 do runbook. Criar a role depois deixa as tabelas sem
  privilégio (`42501`) e induz a um `GRANT ALL` que reabre a trilha append-only.
- [ ] **2.3** Migrations aplicadas **uma vez, na ordem**: `V002`–`V005` (se ainda não aplicadas) → `V006` → `V008` →
  `V009` → `V010` → **`V011`** → `V012` → `V013` → backend novo → **`V007` só depois do backend**.
  `V011` depois da V009/V010 (FK composta `(espaco_id, conta_id/categoria_id)`); V012/V013 depois da V011
  (`lancamentos`); V007 é a única que fica para o fim. Evidência: `database/migrations/README.md` e o log da janela.
- [ ] **2.4** `spring.jpa.hibernate.ddl-auto=validate` em produção (nunca `update`/`create`); o backend 4.0 **não sobe**
  sem V006/V008/V009/V010/V011/V012/V013 (validação de schema).
- [ ] **2.5** `DB_USERNAME` sem default (faltar a variável falha a inicialização) e
  `app.rls.exigir-usuario-restrito=true` (nunca `false` em produção).
- [ ] **2.6** Smoke test do CRUD financeiro **antes da V007** (backend novo + V006/V008/V009–V013) e repetido
  **depois** da V007 (espaço, contas, categorias, lançamentos, transferência, ajuste e exclusão de conta), com a flag
  ligada no ensaio. **O `--postgres` do CI valida o estado final, não a janela:** o container aplica todas as
  migrations (V007 inclusive) antes de subir a aplicação, então a sequência "backend 4.0 → V007" desta janela só é
  exercitada aqui, com o registro dos dois smokes.
- [ ] **2.7** Reversão documentada: manter as estruturas aditivas e restaurar backend/clientes coordenados; não há
  script destrutivo. `NO FORCE`/`DISABLE ROW LEVEL SECURITY` só como último recurso, com registro e prazo.
- [ ] **2.8** Manutenção manual em tabela financeira é feita **fora do caminho da aplicação**, com backup da §2.1:
  como `organiza_ai_app`, `UPDATE`/`DELETE` sem `app.espaco_id`/`app.usuario_id` no contexto casam **0 linhas em
  silêncio** (o `FORCE` filtra as linhas, não levanta erro); **`TRUNCATE` não passa pela RLS** — por isso a V008 o
  revoga — e **`DROP` remove a tabela**. Assim, **`TRUNCATE` e `DROP` não são feitos na janela**; inspeção e remoção
  usam `organiza_ai_backup` (só leitura) ou `postgres` (dono) e a ordem lançamentos → filhas → raízes
  (`database/migrations/README.md`, nota da V010). Evidência: comando e saída registrados.

## 3. RLS, isolamento e roles

- [ ] **3.1** `ENABLE` + `FORCE ROW LEVEL SECURITY` em `espacos`, `espaco_membros`, `auditoria_financeira`,
  `chaves_idempotencia`, `contas_financeiras`, `categorias_financeiras` e `lancamentos`; políticas por
  `app.espaco_id`/`app.usuario_id` criadas (4 por tabela; 3 nas da trilha/chaves) — conferir com `pg_class`/
  `pg_policies` (consultas do runbook).
- [ ] **3.2** A aplicação conecta como `organiza_ai_app` (não dono, sem `BYPASSRLS`); `VerificacaoUsuarioRls` passa no
  startup; a trilha é append-only por privilégio (`REVOKE UPDATE/DELETE/TRUNCATE`, só `GRANT UPDATE (ip,user_agent)`).
- [ ] **3.3** `--postgres` verde no CI (ver §6): fluxo E2E/isolamento sob RLS, isolamento da F0-T06, cobertura de RLS
  nas migrations e paridade `ddl-auto=validate`. O job aplica **todas** as migrations na inicialização do container
  (V007 inclusive) e sobe a aplicação depois: ele prova o **estado final**, não a ordem da janela (§1.4/§2.3/§2.6).
- [ ] **3.4** Teste manual de isolamento com duas contas reais em ensaio (A não vê/altera nada de B; listas, saldos e
  resumo só com o próprio; 404 igual a inexistente).

## 4. Feature flag

- [ ] **4.1** `app.modulos.financas.habilitado=false` (env `MODULOS_FINANCAS_HABILITADO` ausente) em **todos** os
  perfis: `application.properties` e ambiente sem a variável.
- [ ] **4.2** Com a flag desligada: `/api/financas/**` responde **404 uniforme** (inclusive 405/415 sem `Allow`/
  `Accept`), `GET /api/modulos` devolve `{"tarefas":true,"financas":false}` e **nenhum** espaço/categoria é criado.
- [ ] **4.3** A flag **só é ligada em produção depois** de: `F1-T07-web` e `F1-T07-mobile` tratarem
  `AJUSTE`/`direcaoAjuste` (sinal, edição/exclusão por `/ajustes`, filtros e lote — **D231/D241**) e `F1-T09-mobile`
  (botão "+") + `F1-T10-mobile`/`F1-T10-web` concluídas e o app novo publicado. O app 3.3.1 com a flag ligada veria
  `tipo=AJUSTE` sem saber exibir/editar.
- [ ] **4.4** Ligar em ensaio com uma conta, rodar o roteiro da §2.6/§3.4, desligar e reconferir o 404; registrar
  horário e responsável. Ligar em produção é decisão do dono (item §6.7 do threat model).

## 5. Segurança, privacidade e LGPD

- [ ] **5.1** **Retenção/PII (DD-03):** o job de anonimização de IP/user-agent da `auditoria_financeira` roda com a
  flag ligada (1 h após o start e a cada 24 h), por espaço e com `GRANT UPDATE (ip,user_agent)` + política própria;
  evidência `ExpurgoPiiAuditoriaTests`/PG. A retenção **completa** da trilha e a cascata `espaco_id` (R2) ficam com
  **F3-T07/F4-T01**; a PII do núcleo (`sessoes`, `auditoria_admin`, `tentativas_login` — **R16**) também com **F3-T07**.
- [ ] **5.2a Política de privacidade e termos com dados financeiros (texto versionado e fiel ao código).** `/privacidade`
  descreve contas, categorias, lançamentos, transferências e ajustes, a **trilha** (campos antes/depois/autoria,
  inclusive a observação livre de até 2.000) e a PII (IP/UA da **trilha financeira** anonimizados em **6 meses**),
  finalidades, bases legais (execução de contrato/legítimo interesse), retenção, exclusão assistida, exportação
  (F3-T03; pedido pelo canal de contato até lá), o **Backblaze B2** como operador do dump cifrado **quando o backup
  externo estiver ativado** e a **transferência internacional**; `/termos` inclui Finanças, o escopo da 4.0
  (DD-11) e a minimização; `/excluir-conta` lista cada dado financeiro removido e a exclusão assistida. **Fidelidade
  corrigida na rodada 1 da auditoria (2026-12-02):** os 6 meses valem **só** para a PII da trilha financeira;
  tentativas de login são mantidas enquanto a conta existir (removidas por e-mail na exclusão), a auditoria
  administrativa mantém a autoria anonimizada e o IP/UA até a F3-T07 (**R16**), sessões valem até
  expirar/revogar; a retenção remota é "**até 30 dias, conforme o ciclo de vida configurado**"; o armazenamento
  local (token/perfil/preferências) e o risco de XSS estão declarados. Evidência:
  `frontend/src/app/pages/legal/legal.component.html` + `pages/excluir-conta/excluir-conta.component.html` +
  `pages/perfil/perfil.component.html` + `pages/financas/pages/lancamentos/lancamentos.component.html`; testes
  `legal.component.spec.ts`, `excluir-conta.component.spec.ts`, `perfil.component.spec.ts` e
  `lancamentos.component.spec.ts`; inventário `docs/privacy/data-inventory.md`. **Item mantido aberto:** o texto
  está versionado e verdadeiro hoje, mas não substitui a 5.2b (revisão jurídica/RIPD, DPA/região/art. 33, retenção
  do núcleo e instalação do backup). Dono: produto/jurídico.
- [ ] **5.2b Revisão jurídica, base legal/RIPD e assinatura da política/termos.** Itens explícitos antes de ligar a
  flag: (a) validar a base legal e o **RIPD**; (b) **DPA/cláusulas contratuais** do Backblaze B2, **região/país** e
  **mecanismo do art. 33 da LGPD** (transferência internacional), além da retenção 14 dias local/até 30 remotos
  (lifecycle) e da exclusão não imediata com reconciliação; (c) definir a **retenção/expurgo do núcleo** —
  **`tentativas_login`, `auditoria_admin` e `sessoes` (R16/F3-T07)** — e a retenção completa da trilha (F3-T07);
  (d) instalar o backup cifrado e restaurar o arquivo baixado (§2.1/F1-T14); (e) registrar no RIPD os gaps de
  **verificação de idade** e de **encarregado (DPO)**, sem inventar contato que não exista; (f) assinar o §11.
  Dono: produto/jurídico. **Gatilho:** antes de ligar a flag em produção; sem a assinatura, o item 5.2 continua
  bloqueador do release.
- [ ] **5.3** **Tokens/sessão:** Bearer opaco com hash SHA-256, HTTPS/HSTS, `Cache-Control: no-store`, expiração e
  logout; **R1** (token no `localStorage` do web) foi **decidida na DD-09**: mantido o Bearer em `localStorage` na
  4.0, mitigado pela CSP (DD-08), com a migração para cookie `HttpOnly` + CSRF em **tarefa própria do núcleo depois
  da 4.0**; a **CSP** está versionada e testada (F1-T13-web/P8) e **só conta como mitigação ativa depois de
  aplicada no Nginx** (dono, janela). W10 (logout em outra aba) é a **P15** do §7 (tarefa de sessão do núcleo).
- [ ] **5.4** **LGPD:** exclusão de conta testada (204 + espaço/trilha removidos); exportação é a **F3-T03** (com
  prefixo anti-fórmula, RNF-05); registro de acesso/leitura é a **F3-T07**. Nada de dado pessoal em log
  (`server.error.include-stacktrace=never`, guarda de log financeiro); a **PII da trilha financeira** (IP/UA) é a
  §5.1/DD-03 e o risco de **valor financeiro no `PSQLException` do log de um 500** (R17) é a decisão **P12** do §7.
  **R16:** `tentativas_login`, `auditoria_admin` e `sessoes` não têm expurgo por idade; a 5.2b registra a pendência
  do dono e o texto público foi ajustado ao comportamento real (nada de prometer 6 meses para o núcleo).
- [ ] **5.5** **R13** `app.rls.exigir-usuario-restrito=true`; **R5** `X-Forwarded-For`/`real_ip` no Nginx; **R15**
  PostgreSQL sem TLS em loopback — **dispensado pela DD-10** (reavaliar se o banco sair da mesma máquina); **R3**
  criptografia/retenção do dump de backup —
  **DD-10 implementada no repositório na F1-T14** (`age` + B2 + 14 dias local e remoto conforme o lifecycle
  configurado; condição de release: 30 dias; guia §7); falta instalar e
  testar a restauração; **T8** (integridade/disponibilidade da cópia remota) segue **parcialmente mitigado** até a
  application key **sem `deleteFiles`**, o bucket com **Versioning + Object Lock** e o hash SHA-256 guardado **fora
  da VM** serem aplicados e testados — **condição de release** (§2.1); **R17** stack trace de 500 não vai ao cliente;
  **R21** `?texto=` no `access.log` (mitigação: `log_format` sem query ou busca por POST); **R6** rate limit de 60
  escritas/min é por instância (trava distribuída antes de multi-instância).
- [ ] **5.6** CORS por allowlist (inclui `Idempotency-Key`), `X-Correlation-Id` só UUID válido, HSTS/`frame DENY` no
  Nginx e a API com `default-src 'none'`. Sem segredo no repositório/log/bundle.
- [ ] **5.7** Threat model revisado e assinado (API/Web em `docs/financas/THREAT-MODEL.md`; Mobile em
  `organiza-ai/docs/financas/THREAT-MODEL-MOBILE.md`), com R14 e os gaps mobile tratados no §10.
- [ ] **5.8 IA e Open Finance (DD-11).** Fora da 4.0: nenhuma integração bancária, nenhum dado de cartão ou
  credencial, nenhuma movimentação de dinheiro e nenhum fornecedor de IA nesta versão; fornecedor, base
  legal/consentimento, payload permitido e RIPD são decisão da Fase 4 (F4-T02/F4-T05). O texto público
  (`/privacidade`, `/termos`) declara esse escopo (F1-T15-web) — conferir antes de ligar a flag. Dono:
  produto/jurídico.

## 6. CI, gate e artefato

- [ ] **6.1** `bash scripts/verify-premium.sh --release` verde (VERSION × frontend/backend, submódulo `dev-standards`
  na tag do `STACK.md`, `tsc`, build Angular, Karma, Admin/RBAC, backend H2 e `package`).
- [ ] **6.2** **`--postgres` no CI** (job `web-postgres`), com Docker disponível e relatório
  `TEST-br.com.organizaai.backend.PostgresIntegrationTests.xml` com `skipped="0"`, `failures="0"` e `errors="0"`;
  o job é **obrigatório** (branch protection — anexar **print/link** da configuração do repositório mostrando
  `web-postgres` exigido no branch `main`) e inclui o cenário E2E/isolamento sob RLS da F1-T10.
- [ ] **6.3** Ambiente local com Ryuk/Colima que ignora o Testcontainers **não** conta como validação: registrar o
  motivo e rodar no CI/Docker. (`bash scripts/verify-premium.sh --postgres` localmente pode ficar ignorado.)
- [ ] **6.4** Artefato da release gerado a partir do commit validado (jar + web), com hash/registro; deploy da API
  **somente depois** da 3.3.1 publicada (§1.1).
- [ ] **6.5** Rollback ensaiado: subir o backend 3.3.1 (ou anterior) contra o banco 4.0 com estruturas aditivas e a
  flag desligada, confirmando Tarefas/Admin e o 404 de Finanças.
- [ ] **6.6** **Supply chain:** auditoria de dependências com **bloqueio para vulnerabilidade crítica/alta** no CI
  (Maven/OWASP ou equivalente e `npm audit --audit-level=high`), **SBOM** gerado e anexado ao artefato da release e
  atualização automatizada (Dependabot/Renovate); workflows com `permissions:` mínimo e actions fixadas por **SHA**
  (não por tag móvel). Dono: segurança/CI. **Gatilho:** antes do merge da fase — é mudança de CI, fora deste commit.

## 7. Dívidas registradas e decisões do dono (dono/gatilho)

> **Atualização de 2026-12-02 (F1-T15-web).** As decisões do dono **DD-04 a DD-11** foram tomadas e estão mapeadas
> no §7.1. As linhas P1–P16 registram a decisão e o que falta **executar** (quando há ação do dono); nenhuma reabre
> uma decisão já tomada. Atualizações anteriores: P2 decidida (DD-05) e implementada na `F1-T11-api`; P4 ganhou a
> ferramenta na `F1-T12-api` (medição no ensaio pendente — DD-06); P6/P8 versionadas na `F1-T13-web` (aplicação
> pendente); o backup da DD-10 foi versionado na `F1-T14-api` (instalação/restauração pendentes).

### 7.1 Decisões do dono aplicadas (DD-04 a DD-11)

| Decisão | Data | O que decide | Onde aparece neste checklist |
|---|---|---|---|
| DD-04 | 2026-12-02 | Aceita as recomendações do §7 para P1, P3, P5, P7 e P9–P15, sem trabalho novo na 4.0 | P1/P3/P5/P7/P9–P15 marcadas "Decidida (DD-04)" |
| DD-05 | 2026-12-02 | Teto `2^53-1` recusado na API com 400 por campo, JSON numérico mantido | P2; spec `F1-T11-teto-centavos.md` |
| DD-06 | 2026-12-02 | Medir p95 no ensaio antes do flag; otimizar só se passar de 300 ms | P4 (medição pendente do dono) |
| DD-07 | 2026-12-02 | Nginx grava só o caminho, sem query, em `/api/financas/` | P6; §5.5/R21; F1-T13-web |
| DD-08 | 2026-12-02 | CSP antes da flag: report-only no ensaio, bloqueio no deploy | P8; §5.3; F1-T13-web |
| DD-09 | 2026-12-02 | Mantém Bearer em `localStorage` na 4.0, mitigado pela CSP; cookie `HttpOnly` + CSRF depois | §5.3; P15; R1 do threat model |
| DD-10 | 2026-12-02 | Sem TLS app↔banco (loopback); backup `age` + B2 diário, chave fora da VM, 14 dias local (30 remoto a confirmar no lifecycle) | §2.1; §5.5 (R3/R15/T8); F1-T14-api |
| DD-11 | 2026-12-02 | IA e Open Finance fora da 4.0 (fornecedor/base legal/RIPD na F4) | §5.8; P16; `/privacidade` e `/termos` |

| # | Tema | Opções | Recomendação | Dono | Gatilho |
|---|---|---|---|---|---|
| P1 | Rota legada `GET /api/financas/lancamentos` (array, `Deprecation: true`, teto 1.000) | (a) manter só até o app migrar; (b) remover agora; (c) manter indefinidamente | **Decidida (DD-04):** (a) manter com `Deprecation`; remover quando `F1-T06-web` (já migrada) e `F1-T06-mobile` estiverem publicadas; nunca na mesma janela do flag | produto + mobile | última parte `-mobile` que consome a lista |
| P2 | Teto `2^53-1` em valores/saldo inicial (D165) | (a) aceitar (JS perde precisão acima de 2^53−1); (b) recusar na borda (validação aditiva, 400); (c) trocar `valorCentavos` por string no contrato | **Decidida (DD-05) e implementada na F1-T11-api (2026-12-02):** (b) na borda e no serviço, 400 por campo, JSON numérico mantido; (c) só em versão maior | produto/API | fechada — ver spec `docs/specs/F1-T11-teto-centavos.md` |
| P3 | Entrada do módulo `/financas` (D27: contas × resumo) | (a) manter contas; (b) abrir o resumo | **Decidida (DD-04):** (a) manter até medir uso; o resumo já é o primeiro item do nav (D257) | produto/UX | métrica de uso/4.1 |
| P4 | p95 < 300 ms com 10 mil lançamentos (RNF-02, R19/R22/D155/D248) | (a) medir e aceitar; (b) índice de busca/`pg_trgm`/`unaccent`; (c) consulta única/rever `REPEATABLE READ` | **Decidida (DD-06); ferramenta entregue na `F1-T12-api`** (2026-12-02): `scripts/carga-financas.sql` (10 mil por SQL, RLS), `scripts/carga-financas-limpar.sql` e `scripts/medir-p95-financas.mjs` (p50/p95/p99 das 6 rotas de leitura, `exit 1` acima de 300 ms), com runbook em `docs/financas/CARGA-E-P95.md`. **Falta o dono rodar no ensaio** e registrar o número; índice só se a medição passar de 300 ms. (b)/(c) continuam como opções **somente com medição** | API/perf (dono roda no ensaio) | antes do flag em produção — **medição pendente** |
| P5 | N+1 do lote (D249) | (a) manter (≤ 100 SELECTs); (b) consolidar `findByIdInAndEspacoId` | **Decidida (DD-04):** (a) manter; (b) só se a medição da P4 mostrar custo — hoje é aceitável no volume pessoal | API | medição da P4/lote grande |
| P6 | `?texto=` no `access.log` (R21/D204) | (a) `log_format` sem query; (b) busca por POST; (c) aceitar | **Decidida (DD-07) e versionada na `F1-T13-web`** (2026-12-02): `docs/deploy/nginx/financas-log-sem-query.conf` + `financas-location-sem-query.conf` (`location ^~`, verificados por `npm run build:verificar-csp`, 79 verificações); **falta o dono aplicar no Nginx**, validar com um termo sintético e **conferir também o `error.log`** (§5 do `CSP-E-NGINX.md`) — em 5xx/timeout/499 ele ainda registra a linha com a query; **residual aceito** (suprimir perderia o detalhe do erro de upstream). (b) só com mudança de contrato | infraestrutura | janela de deploy 4.0 — **aplicação pendente** |
| P7 | Rate limit por instância (R6/DD-02) | (a) manter 60/min por instância; (b) trava distribuída | **Decidida (DD-04):** (a) no 4.0 (uma instância); (b) antes de multi-instância | infra/API | F2-T05/multi-instância |
| P8 | CSP da SPA (R1/W1/W2) | (a) versionar `default-src`/`frame-ancestors` e testar; (b) manter só HSTS/frame DENY | **Decidida (DD-08) e entregue na `F1-T13-web`** (2026-12-02): política em `docs/deploy/nginx/csp-spa-{report-only,bloqueio}.conf` (12 diretivas exatas, sem extra/repetida, `unsafe-inline` só em `style-src`), build de produção aberto no Chrome sob a política (79 verificações, 0 falhas, com controle negativo e mutação); **falta o dono aplicar report-only no ensaio, validar o console, trocar para bloqueio no deploy e conferir os cinco headers** (CSP + HSTS + nosniff + Referrer-Policy + Permissions-Policy — a herança do `add_header` pode tê-los deslocado) | segurança | janela de deploy — **aplicação pendente** |
| P9 | Upgrade do Expo SDK (P0 do 3.4) e `normalizeServer` morto | (a) upgrade antes do 4.0; (b) 3.4/4.1 | **Decidida (DD-04):** (a) só se o build 4.0 do app depender; senão (b) com data | mobile | antes do build 4.0 do app |
| P10 | Rota individual de lançamento recusa ajuste/transferência (422) | (a) manter; (b) rota própria só para leitura | **Decidida (DD-04):** (a) manter; é o contrato aprovado | API/produto | se o app precisar de `GET` por id de transferência |
| P11 | Cursor/id do histórico forjável e ids globais (R20) | (a) aceitar até a F4 (sem vazamento); (b) escopar ids por espaço | **Decidida (DD-04):** (a) aceitar; revisar numeração/escopo na F4 | API/F4 | F4-T01 |
| P12 | **R17** — valor financeiro na mensagem do `PSQLException` do log de um 500 (stack trace no servidor) | (a) **aceite formal**: o log fica no servidor, `server.error.include-stacktrace=never` e nenhum detalhe vai ao cliente (Problem Details); (b) **sanitizar o stack trace global** do núcleo (logger/filtro que corta a mensagem do driver) | **Decidida (DD-04):** (a) aceite formal; (b) só se o log passar a ser compartilhado/retido fora da VM ou houver incidente com valor em log — mudança de diagnóstico do núcleo | segurança/produto | revisão do checklist 4.0 / primeiro incidente com log fora da VM |
| P13 | **R18** — `@RequestParam usuarioId` legado em Tarefas/Hábitos/Categorias (usuário ainda aceito do cliente) | (a) manter a borda (allowlist JSON + 403 na query divergente); (b) migrar controllers/serviços para o usuário da sessão | **Decidida (DD-04):** (b) em **tarefa própria de segurança do núcleo depois da 4.0**, coordenada com Web/Mobile (muda o contrato legado) | API/segurança | antes de um carve-out novo (ex.: importação multipart da F3-T04) |
| P14 | **R10** — `GET /api/modulos` revela a existência de Finanças a qualquer conta ativa | (a) aceitar (não é segredo e exige sessão); (b) omitir `financas` do corpo enquanto a flag estiver `false` | **Decidida (DD-04):** (a) aceitar; a rota já exige Bearer e conta ativa | produto/API | ligar a flag em produção |
| P15 | **W10** — logout/expiração em uma aba não encerra a sessão já carregada nas outras | (a) aceitar até a tarefa de sessão (a próxima requisição de outra aba já vai sem Bearer → 401); (b) listener de `storage`/`BroadcastChannel` que limpa o estado na hora | **Decidida (DD-04):** (b) na tarefa de sessão do núcleo depois da 4.0, junto do W12 | web/segurança | tarefa de sessão do núcleo / 4.1 |
| P16 | IA e Open Finance (§6.6 do `THREAT-MODEL.md`) | (a) fora da 4.0; (b) antecipar para a 4.0 | **Decidida (DD-11):** (a) fora da 4.0; fornecedor, base legal/consentimento, payload permitido e RIPD na Fase 4 (F4-T02/F4-T05); o texto público já declara o escopo (F1-T15-web) | produto/jurídico | ao iniciar a F4; conferir antes de ligar a flag |

## 8. Web (`F1-T10-web`)

> **Entrega da F1-T10-web (2026-12-01, modo autônomo).** O fluxo funcional é automatizado por
> `frontend/src/app/financas/financas-mvp.e2e.spec.ts` (Karma + `HttpTestingController`, 8 cenários) e pelas specs
> de componente; o que só o navegador prova está no roteiro `docs/financas/E2E-WEB.md` (W1–W22). Nenhuma decisão do
> dono (P1–P16) foi implementada nesta parte. Evidência da entrega e das correções da rodada 1: spec F1-T10 §13 (D285).

- [x] **8.1 E2E automatizado do MVP no gate.** `cd frontend && npm test -- --watch=false --browsers=ChromeHeadless`
  executa o `describe` "E2E de tela do MVP de Finanças" **8/8** (a suíte fechou em **462 Karma** na F1-T10 — 461 da
  entrega + 1 do wiring das rotas — e está em **473** após a F1-T15-web: 469 na entrega + 4 da rodada 1): navegação `/financas` → contas, contas (criar/arquivar/excluir),
  categorias (criar), lançamentos (lista com sinais, transferência consolidada e ajuste), transferência e ajuste
  **criados pelo formulário**, consulta, lote, histórico, saldos, resumo e arquivamento/exclusão, com os
  corpos/`Idempotency-Key` conferidos. Evidência: log do gate `bash scripts/verify-premium.sh` (full, 2026-12-01) e
  spec F1-T10 §13.
- [ ] **8.2 Roteiro manual executado no navegador.** `docs/financas/E2E-WEB.md` §3–§6 rodado no ensaio com a flag
  ligada (W1–W22), com o §7 preenchido (commit, navegador, leitor de tela, responsável, prints) e **uma** execução
  no build de produção da release **servido no ensaio** (mesma origem `/api` → backend de ensaio), **nunca** contra
  a API de produção; o W19 (flag desligada) é **inspeção de configuração/somente leitura** — a flag de produção não
  é ligada nem desligada por este roteiro. Sem isso, o item §8 não é assinado. Dono: QA/produto. **Gatilho:** janela
  de deploy 4.0.
- [x] **8.3 Carga, vazio, erro/retry e 401 automatizados.** Contas/rotas: carga e vazio no cenário 1, erro 500 com
  "Tentar novamente" recarregando a lista; categorias e lançamentos com estados vazios; resumo com carga/erro/retry e
  foco (`resumo.component.spec.ts`); lançamentos com 401 descartando lista/filtros/seleção (e a memória do rápido
  pelo mesmo handler, coberta nas specs da F1-T09) no cenário 7; nada é gravado em `localStorage`/`sessionStorage`
  (spy de `Storage.prototype.setItem` instalado **antes** do `RouterTestingHarness`/navegação em contas,
  lançamentos e saldos/resumo). Evidência: `financas-mvp.e2e.spec.ts` cenários 1, 3, 7 e 8;
  specs de contas/categorias/lançamentos/resumo.
- [ ] **8.4 401 real e storage no navegador.** W16/W17 do roteiro: `authInterceptor` limpando sessão e navegando
  para o login, nenhum valor/nome/saldo em `localStorage`/`sessionStorage` (só token/`usuario`/preferência de
  módulo). **PII:** `usuario` guarda **nome e e-mail** e o token fica em `localStorage` — isso é o estado da
  **decisão do dono DD-09** (Bearer no `localStorage` na 4.0, mitigado pela CSP/DD-08; cookie `HttpOnly` + CSRF
  depois) e da **P8** (CSP), no §7 deste checklist e nos itens 1 e 5 do §6 do `THREAT-MODEL.md`; o roteiro registra
  o estado com o aceite, não o trata como desenho definitivo. Evidência: print do DevTools → Application e da tela
  de sessão expirada. Dono: web/QA. **Gatilho:** 8.2.
- [x] **8.5 Rotas lazy/protegidas com a flag desligada.** `financas.routes.spec.ts` protege todos os links diretos
  (`/financas`, `/financas/contas`, `/financas/resumo`, `/financas/lancamentos`, `/financas/categorias`) → `/home` e
  a nova spec de wiring importa `app.routes.ts` para exigir `loadChildren` + `canActivate: [financasGuard]` na
  entrada real; `financas.guard.spec.ts` e `modulos.service.spec.ts` cobrem a guarda e a leitura de
  `GET /api/modulos`; o cenário 2 do E2E repete no fluxo integrado, com `financas:false` e nenhuma chamada
  financeira. A flag continua `false` por padrão (checklist §4). Evidência: gate (2026-12-01).
- [x] **8.6 `?novo=1` só com `novo=1`.** O cenário 6 do E2E prova que `?novo=1` prepara o rápido e a URL é
  canonicalizada sem `novo`, enquanto `?novo=0` **não** prepara; o parâmetro é lido só no `ngOnInit` (D269).
  Evidência: `financas-mvp.e2e.spec.ts` cenário 6 e `lancamentos.component.spec.ts`.
- [x] **8.7 Teclado, ARIA e foco automatizados.** `Alt+N` prepara o rápido com foco na descrição (cenário 6);
  `Escape` fecha o histórico e devolve o foco ao gatilho, com `role="dialog"` e título focável (cenário 4); o
  **trap de `Tab`** é provado por `lancamentos.component.spec.ts` ("trata o título e o foco externo como antes do
  primeiro no trap de Tab"), não pelo cenário 4; exclusão leva o foco ao "Confirmar" (cenário 3); títulos
  `tabindex="-1"` e foco no erro/retry/sucesso do resumo; `aria-live`/`role=status`/`role=alert`, listas rotuladas e
  *label in name* nas specs de componente. Evidência: cenários 3/4/6, `lancamentos.component.spec.ts` e
  `resumo.component.spec.ts`.
- [ ] **8.8 Leitor de tela, foco visível e responsivo.** W20–W22 do roteiro: navegação só por teclado com foco
  visível, anúncios de VoiceOver/NVDA, 360/768/1440 px e zoom 200%. Evidência: gravação do leitor de tela e prints.
  Dono: QA/acessibilidade. **Gatilho:** 8.2.
- [x] **8.9 Build de produção sem WARNING novo.** `npm run build` no gate full conclui com os assets
  (`main`/`styles`/`polyfills`) e o chunk lazy `financas-routes`; o único WARNING é o budget já conhecido
  (`initial 663.35 kB` excede `650.00 kB` em `13.35 kB`) e nenhuma dependência nova (`package.json` inalterado).
  Evidência: log do `bash scripts/verify-premium.sh` full e do `npm run build` (2026-12-01).
- [x] **8.10 Dívidas da F1-T08 fechadas.** Foco após erro/retry no resumo (`ViewChild` no título do erro/carregando,
  `tabindex="-1"`, foco no título no sucesso) e `[queryParams]` estável (filtros materializados na resposta, sem
  recriar objetos a cada detecção de mudanças), com testes de regressão; sem mudança de contrato/API. Evidência:
  `resumo.component.spec.ts`; spec F1-T10 §13.5; decisão D281.
- [x] **8.11 Dívidas web com dono/gatilho (sem implementar P1–P16).** Item de **registro**: não bloqueia o release
  por si, mas as dívidas abaixo continuam abertas com dono e gatilho (evidência: spec F1-T10 §13.6 e §7 deste
  checklist): **data do rápido no fuso do espaço** (hoje `dataHojeApi`; alinhar exige `Clock`/endpoint novo —
  dono API/produto, gatilho F4/primeira reclamação), **P3 entrada do módulo** (`/financas` em contas; o resumo já é
  o 1º item do nav — dono produto/UX, gatilho métrica de uso/4.1), **atalho global de Finanças** (hoje só na tela de
  lançamentos — dono produto/UX), **`financas-placeholder` sem rota** (arquivo morto da F0-T04 — remoção pelo dono no
  wrap-up da fase, não pelo agente), **foco após erro/retry em Contas/Categorias/Lançamentos** (hoje o foco pode
  cair no `body`; só o resumo devolve o foco — dono web/UX, gatilho 8.8/próxima passada de acessibilidade),
  **R21** (`?texto=` no `access.log`; `log_format` sem query — dono infraestrutura, janela 4.0/P6), **CSP e token
  no `localStorage`** (R1/W1/W2; P8/DD-08 e DD-09, com `usuario` guardando nome/e-mail — PII)
  e **`normalizeServer` no mobile** (dono `organiza-ai`, P9/§10). Nenhuma foi implementada aqui. **Atualização
  `F1-T13-web` (2026-12-02):** a CSP e o `log_format` sem query foram **versionados e testados**
  (`docs/deploy/nginx/`, `scripts/verificar-csp-financas.mjs`); aplicar no Nginx e validar no ensaio continua com o
  dono (P6/P8 e `docs/financas/CSP-E-NGINX.md` §4). **Atualização `F1-T15-web` (2026-12-02):** `/privacidade`,
  `/termos` e `/excluir-conta` passam a cobrir os dados financeiros e o backup externo (checklist 5.2a).
- [ ] **8.12 Assinatura da frente Web.** Nome/data no §11 depois de 8.2/8.4/8.8 e do roteiro manual; sem a
  assinatura, o §8 é bloqueador do release.

## 9. Mobile (`F1-T10-mobile`)

- [ ] **9.1** Fluxo do MVP no aparelho (contas, categorias, lançamentos, transferência, ajuste, consulta/lote,
  histórico, saldos, resumo), com `Idempotency-Key` por envio e sem saldo em `AsyncStorage`.
- [ ] **9.2** 401 em chamadas diretas, backup do token (iOS), caches locais de plano/foco após logout e a guarda de
  build da origem (M10) fechados ou com dívida aceita e dono.
- [ ] **9.3** ATS/HTTPS efetivos no build de produção; sem campo livre de servidor no build.
- [ ] **9.4** `npm run verify` full verde (typecheck, lint, Jest, export Web/iOS/Android).

## 10. R14 (pinning) e gaps do `THREAT-MODEL-MOBILE.md` — dono `organiza-ai`

> **Revisão da F1-T10-api (2026-12-01).** R14 foi **ratificado pelo dono em 2026-11-29** como aceito até o 4.0, com
> revisão obrigatória neste checklist. A revisão **não** encontrou justificativa para implementar pinning nesta
> janela: o app ainda não exibe dado financeiro real; HTTPS + trust store do SO é o padrão; pinning mal mantido
> derruba o app na renovação do Let's Encrypt (90 dias). A decisão continua do dono e a ação é **no repositório
> `organiza-ai`**, não aqui.

- [ ] **10.1 R14 — decisão registrada no `organiza-ai`**: manter **sem pinning** no 4.0 (aceito) **ou** implementar
  com *backup pin* + rotação documentada e teste de renovação. Dono: mobile/segurança. **Gatilho:** build 4.0 do app
  (junto do upgrade do Expo P0 3.4). Evidência no `docs/financas/THREAT-MODEL-MOBILE.md` (linkar no §8 do
  `THREAT-MODEL.md` deste repositório, item do dono na assinatura mobile).
- [ ] **10.2 ATS/HTTPS do app**: `NSAppTransportSecurity`/`network_security_config` restritivos no build de produção e
  `config.ts` sem servidor HTTP; guarda de build `!IS_PRODUCTION_API` (M10) provada por teste ou revisão.
- [ ] **10.3 Token no aparelho**: só `SecureStore` (Keychain/Keystore), nunca `AsyncStorage`/log/notificação; sem
  backup do token no iCloud/iTunes (M1/RA5); 401 nas chamadas diretas encerra a sessão (SM10/RA7).
- [ ] **10.4 Dado financeiro**: só em memória; nenhum valor/saldo em `AsyncStorage`/cache local (M2/RA6); caches de
  plano/foco limpos no logout/exclusão (SM12).
- [ ] **10.5 Escrita financeira**: online apenas, uma `Idempotency-Key` por envio reutilizada no retry, sem fila
  offline (M4); deep link nunca aceita `espacoId`/token (M3).
- [ ] **10.6 Tela sensível**: decisão de UX/plataforma sobre screenshot/app switcher (M5) e notificação sem
  valor/descrição (M7/F2-T09); registrar como aceito ou implementado.
- [ ] **10.7 Revisão humana do threat model mobile antes do 4.0** (item do dono na assinatura F0-T09-mobile) e
  SM1–SM14/RA1–RA7 com dono e data; nenhum `Mitigado` sem teste no app.
- [ ] **10.8 R14/R15/R16/R19/R21/R22 e os riscos aceitos do mobile** aparecem no §5 e no §7 com dono/gatilho; o
  threat model não pode ficar com risco “aberto no 4.0” sem esta linha. **R17/R18/R10/W10** também já têm linha no
  §7 (**P12–P15**).

## 11. Assinaturas

| Frente | Nome | Data | Observação |
|---|---|---|---|
| Produto | | | flag, P1–P16, privacidade/termos, RIPD/DPA/art. 33 |
| Segurança | | | R1/CSP/R14/R21 |
| Operação/banco | | | §1–§3 e backup |
| Mobile (`organiza-ai`) | | | §9–§10 |
| Web | | | §8 |

> Enquanto a linha de assinatura estiver vazia, o item correspondente é **bloqueador** do release.
