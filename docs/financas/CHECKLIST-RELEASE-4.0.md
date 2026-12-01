# Checklist de release 4.0 — módulo Finanças

> **Dono do checklist:** dono do produto · **Execução:** operação + desenvolvimento · **Criado na F1-T10-api
> (2026-12-01, modo autônomo)**.
>
> Como usar: cada item é **verificável** (comando, consulta ou artefato citado) e só pode ser marcado `[x]` com a
> evidência ao lado. Item sem dono/data **bloqueia** o release; item classificado como **dívida aceita** não bloqueia,
> mas precisa de dono e gatilho. As decisões do dono em `docs/financas/DECISOES-DONO.md` (DD-01..DD-03) valem sempre.
> Este documento **não** aplica migration, não faz deploy e não muda código: ele é o roteiro da janela.

## 1. Versão e janela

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
  A role de backup `organiza_ai_backup` (`BYPASSRLS`, só leitura, fora da aplicação) e o smoke do dump com uma
  tabela financeira estão validados (`V008`/`V009` concedem `SELECT` a ela quando existe).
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
- [ ] **5.2** **Política de privacidade e termos mencionam dados financeiros**: quais dados (contas, lançamentos,
  valores, datas, categorias, trilha), finalidade, base legal, retenção (PII 6 meses; trilha até F3-T07), exclusão de
  conta (apaga espaço/trilha, DD-03), exportação (F3-T03) e compartilhamento (não há). Dono: produto/jurídico.
  **Gatilho:** antes de ligar a flag em produção.
- [ ] **5.3** **Tokens/sessão:** Bearer opaco com hash SHA-256, HTTPS/HSTS, `Cache-Control: no-store`, expiração e
  logout; **R1** (token no `localStorage` do web) continua decisão do dono (§6.1 do threat model) e a **CSP** (§6.5)
  só conta como mitigação quando estiver versionada e testada. W10 (logout em outra aba) é a **P15** do §7
  (tarefa de sessão do núcleo).
- [ ] **5.4** **LGPD:** exclusão de conta testada (204 + espaço/trilha removidos); exportação é a **F3-T03** (com
  prefixo anti-fórmula, RNF-05); registro de acesso/leitura é a **F3-T07**. Nada de dado pessoal em log
  (`server.error.include-stacktrace=never`, guarda de log financeiro); a **PII da trilha** (IP/UA) é a §5.1/DD-03 e o
  risco de **valor financeiro no `PSQLException` do log de um 500** (R17) é a decisão **P12** do §7.
- [ ] **5.5** **R13** `app.rls.exigir-usuario-restrito=true`; **R5** `X-Forwarded-For`/`real_ip` no Nginx; **R15**
  PostgreSQL sem TLS em loopback (aceito, revisão de infra); **R3** criptografia/retém do dump de backup; **R17**
  stack trace de 500 não vai ao cliente; **R21** `?texto=` no `access.log` (mitigação: `log_format` sem query ou
  busca por POST); **R6** rate limit de 60 escritas/min é por instância (trava distribuída antes de multi-instância).
- [ ] **5.6** CORS por allowlist (inclui `Idempotency-Key`), `X-Correlation-Id` só UUID válido, HSTS/`frame DENY` no
  Nginx e a API com `default-src 'none'`. Sem segredo no repositório/log/bundle.
- [ ] **5.7** Threat model revisado e assinado (API/Web em `docs/financas/THREAT-MODEL.md`; Mobile em
  `organiza-ai/docs/financas/THREAT-MODEL-MOBILE.md`), com R14 e os gaps mobile tratados no §10.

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

> Nenhuma destas decisões foi implementada na F1-T10-api: elas estão aqui para o dono decidir. A recomendação é do
> executor e não substitui a decisão.

| # | Tema | Opções | Recomendação | Dono | Gatilho |
|---|---|---|---|---|---|
| P1 | Rota legada `GET /api/financas/lancamentos` (array, `Deprecation: true`, teto 1.000) | (a) manter só até o app migrar; (b) remover agora; (c) manter indefinidamente | (a) manter com `Deprecation`; remover quando `F1-T06-web` (já migrada) e `F1-T06-mobile` estiverem publicadas; nunca na mesma janela do flag | produto + mobile | última parte `-mobile` que consome a lista |
| P2 | Teto `2^53-1` em valores/saldo inicial (D165) | (a) aceitar (JS perde precisão acima de 2^53−1); (b) recusar na borda (validação aditiva, 400); (c) trocar `valorCentavos` por string no contrato | (b) validar na borda em 4.0.x, mantendo o JSON numérico; (c) só em versão maior | produto/API | primeira conta/valor acima do teto ou antes da exportação (F3-T03) |
| P3 | Entrada do módulo `/financas` (D27: contas × resumo) | (a) manter contas; (b) abrir o resumo | (a) manter até medir uso; o resumo já é o primeiro item do nav (D257) | produto/UX | métrica de uso/F1-T10-web / 4.1 |
| P4 | p95 < 300 ms com 10 mil lançamentos (RNF-02, R19/R22/D155/D248) | (a) medir e aceitar; (b) índice de busca/`pg_trgm`/`unaccent`; (c) consulta única/rever `REPEATABLE READ` | medir em staging antes de ligar o flag; índice só com medição | API/perf | antes do flag em produção |
| P5 | N+1 do lote (D249) | (a) manter (≤ 100 SELECTs); (b) consolidar `findByIdInAndEspacoId` | (b) se a medição da P4 mostrar custo; hoje é aceitável no volume pessoal | API | medição da P4/lote grande |
| P6 | `?texto=` no `access.log` (R21/D204) | (a) `log_format` sem query; (b) busca por POST; (c) aceitar | (a) na janela do Nginx; (c) só com aceite formal | infraestrutura | janela de deploy 4.0 |
| P7 | Rate limit por instância (R6/DD-02) | (a) manter 60/min por instância; (b) trava distribuída | (a) no 4.0 (uma instância); (b) antes de multi-instância | infra/API | F2-T05/multi-instância |
| P8 | CSP da SPA (R1/W1/W2) | (a) versionar `default-src`/`frame-ancestors` e testar; (b) manter só HSTS/frame DENY | (a) antes de ligar o flag em produção | segurança | janela de deploy |
| P9 | Upgrade do Expo SDK (P0 do 3.4) e `normalizeServer` morto | (a) upgrade antes do 4.0; (b) 3.4/4.1 | (a) se o build 4.0 do app depender; senão (b) com data | mobile | antes do build 4.0 do app |
| P10 | Rota individual de lançamento recusa ajuste/transferência (422) | (a) manter; (b) rota própria só para leitura | (a) manter; é o contrato aprovado | API/produto | se o app precisar de `GET` por id de transferência |
| P11 | Cursor/id do histórico forjável e ids globais (R20) | (a) aceitar até a F4 (sem vazamento); (b) escopar ids por espaço | (a) aceitar; revisar numeração/escopo na F4 | API/F4 | F4-T01 |
| P12 | **R17** — valor financeiro na mensagem do `PSQLException` do log de um 500 (stack trace no servidor) | (a) **aceite formal**: o log fica no servidor, `server.error.include-stacktrace=never` e nenhum detalhe vai ao cliente (Problem Details); (b) **sanitizar o stack trace global** do núcleo (logger/filtro que corta a mensagem do driver) | (b) se log passar a ser compartilhado/retido fora da VM ou se houver incidente com valor em log; hoje (a) basta e (b) é mudança de diagnóstico do núcleo | segurança/produto | revisão do checklist 4.0 / primeiro incidente com log fora da VM |
| P13 | **R18** — `@RequestParam usuarioId` legado em Tarefas/Hábitos/Categorias (usuário ainda aceito do cliente) | (a) manter a borda (allowlist JSON + 403 na query divergente); (b) migrar controllers/serviços para o usuário da sessão | (b) em **tarefa própria de segurança**, coordenada com Web/Mobile (muda o contrato legado) | API/segurança | antes de um carve-out novo (ex.: importação multipart da F3-T04) |
| P14 | **R10** — `GET /api/modulos` revela a existência de Finanças a qualquer conta ativa | (a) aceitar (não é segredo e exige sessão); (b) omitir `financas` do corpo enquanto a flag estiver `false` | (a) aceitar; a rota já exige Bearer e conta ativa | produto/API | ligar a flag em produção |
| P15 | **W10** — logout/expiração em uma aba não encerra a sessão já carregada nas outras | (a) aceitar até a tarefa de sessão (a próxima requisição de outra aba já vai sem Bearer → 401); (b) listener de `storage`/`BroadcastChannel` que limpa o estado na hora | (b) na tarefa de sessão do núcleo, junto do W12 | web/segurança | tarefa de sessão do núcleo / 4.1 |

## 8. Web (`F1-T10-web`)

- [ ] **8.1** E2E de tela do MVP (contas → categorias → lançamentos → transferência → ajuste → consulta/lote →
  histórico → saldos → resumo → arquivar/excluir) no navegador, com estados de carga/vazio/erro e teclado.
- [ ] **8.2** Nenhum valor financeiro em `localStorage`/`sessionStorage`, 401 limpa o estado, `?novo=1` só com
  `novo`, foco/aria e W4 provados (specs existentes).
- [ ] **8.3** Build de produção sem WARNING novo (o de budget já conhecido) e rotas lazy/protegidas com a flag
  desligada.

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
| Produto | | | flag, P1–P3, privacidade/termos |
| Segurança | | | R1/CSP/R14/R21 |
| Operação/banco | | | §1–§3 e backup |
| Mobile (`organiza-ai`) | | | §9–§10 |
| Web | | | §8 |

> Enquanto a linha de assinatura estiver vazia, o item correspondente é **bloqueador** do release.
