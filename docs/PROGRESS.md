# Progresso — Organiza Aí Web/Admin/API

_Última atualização: 2026-11-28_

> Modelo: `dev-standards/00-bootstrap/progress-template.md`. Lido no início de toda sessão e atualizado no fim
> (`/wrap-up`). Backlog: `docs/financas/ROADMAP-4.0.md`.

## Estado atual
- Fase/marco: Fase 0 do módulo Finanças; versão 3.3.1-rc.2 (publicação pendente na branch `release/3.3.1`).
  Sem código financeiro de negócio ainda; a F0-T02 entrega só a fundação de erros (`ErroDominio`/Problem Details).
- Funcionando: módulo Tarefas completo e Admin 1.0.
- Concluído: **F0-T01** — dev-standards **v2.0.0 como submódulo** nos dois repositórios (web/API no PR #15,
  mobile no PR #10 do `organiza-ai`), com `opencode.jsonc`, skills `ds-*`/`organiza-*`, agentes, comandos,
  gate e CI ajustados (ADR-0010); CI verde nos dois PRs.
- Concluída em 2026-11-28: **F0-T02** (API) — Problem Details em toda a API, `ErroDominio` no módulo,
  filtro/login/404 de recurso, BUG-01, ressalvas da revisão e hotfix de segurança do `AutorizacaoFilter`;
  gates `--backend` (98 testes H2) e `--postgres` (8 via Colima) verdes.

## Em andamento
- Publicação do **3.3.1 com o hotfix de segurança** (única pendência de entrega da F0-T02) e CA-compat manual.
  Sem commit/push.

## Próximas tarefas
1. Aplicar o **hotfix de segurança no 3.3.1 antes da publicação** (só a checagem de path, mantendo o formato
   antigo `{"message"}`; não cherry-pick cego do arquivo com Problem Details) e publicar o 3.3.1.
2. F0-T03 — feature flag `app.modulos.financas.habilitado` + `GET /api/modulos` + teste de arquitetura.
3. Deploy da API com Problem Details após o 3.3.1 publicado (o deploy é seu; o CI do PR cobre o resto).

## Decisões recentes
| Data | Decisão | Registro |
|---|---|---|
| 2026-11-24 | Finanças na stack existente, monólito modular, lançamento 4.0 com feature flag | ADR-0002 (web) |
| 2026-11-24 | Nomes em português | ADR-0004 (web) |
| 2026-11-24 | Espaço financeiro (`espaco_id`) | ADR-0005 (web) |
| 2026-11-24 | Isolamento código + RLS | ADR-0006 (web) |
| 2026-11-24 | Problem Details compatível em toda a API | ADR-0007 (web) |
| 2026-11-24 | dev-standards v2.0.0 como submódulo | ADR-0010 (web), ADR-0002 (mobile) |
| 2026-11-24 | Seletor de módulo Tarefas \| Finanças | ADR-0011 (web), ADR-0003 (mobile) |
| 2026-11-28 | Gate exige o submódulo `dev-standards` na tag registrada no `STACK.md`; CI usa `submodules: recursive`, `fetch-depth: 0` e `DEV_STANDARDS_TOKEN` | ADR-0010 |
| 2026-11-28 | F0-T02: `code` genérico por status nos erros legados; `message` atual mantido; Problem Details em toda a API, inclusive filtro, login e 404/405/415 | ADR-0007 |
| 2026-11-28 | F0-T02: testes de contrato só no backend; `-web`/`-mobile` não se aplicam; `ErroDominio` em `financas.dominio` + handler em `financas/config` | ADR-0007, ADR-0002 |
| 2026-11-28 | F0-T02 aprovada: handlers explícitos no `ErrosApi` (404/405/415/validação), sem `spring.mvc.problemdetails.enabled`; `X-Correlation-Id` só UUID válido | ADR-0007 |
| 2026-11-28 | F0-T02-api: testes de integração HTTP (sem MockMvc), handler de `HandlerMethodValidationException` e teste de contrato no PostgreSQL | ADR-0007 |
| 2026-11-28 | F0-T02-api `/testar`: 94 H2 + 8 PostgreSQL verdes; RISCO-01 corrigido (`codigo` UPPER_SNAKE); BUG-01 resolvido | ADR-0007 |
| 2026-11-28 | Revisão F0-T02: aprovada com ressalvas; 5xx de `ErroDominio` fail closed, CORS com `X-Correlation-Id`, headers `Allow`/`Accept`, `ErroDominio`/`ErroCampo` com `IllegalStateException` | ADR-0007 |
| 2026-11-28 | Auditoria de segurança: bypass confirmado e corrigido no `AutorizacaoFilter` (`UrlPathHelper` + fail closed); 98 H2 + 8 Postgres; RLS owner (F0-T06), enumeração/lockout/cadastro (F0-T09), logs/XFF/entidades/localStorage registrados | F0-T09 |
| 2026-11-28 | Hotfix de segurança no 3.3.1 antes da publicação: só a checagem de path no filtro antigo, mantendo `{"message"}`; não cherry-pick cego do arquivo com Problem Details | F0-T02 |
| 2026-11-28 | BUG-01: 404 de recurso de Tarefas/Categorias/Hábitos convertido para `RecursoNaoEncontradoException` (mensagem "Registro não encontrado. Atualize a lista.") | ADR-0007 |
| 2026-11-28 | **F0-T02 concluída:** Problem Details, `ErroDominio`, BUG-01, revisão e hotfix de segurança; 98 H2 + 8 PostgreSQL verdes; deploy após o 3.3.1 | ADR-0007, spec F0-T02 |
| 2026-11-28 | 3.3.1 sai da `release/3.3.1`; a main segue para a 4.0 e o deploy da API com Problem Details só acontece depois do 3.3.1 | ROADMAP-4.0 |
| 2026-11-20 | Edição de lançamentos com auditoria; `HALF_UP`; sobra na 1ª parcela; RN-030 próxima fatura | ADR-0008, ADR-0009 (web) |

## Pendências e riscos conhecidos
- Checkstyle/Spotless no backend e lint/Prettier no frontend continuam pendentes (dívida P2); tarefa própria
  antes da Fase 1, a criar no roadmap.
- Usuário do PostgreSQL de produção sem privilégio de dono/sem BYPASSRLS antes de ligar Finanças (ADR-0006).
- Política de privacidade e termos precisam mencionar dados financeiros antes do 4.0.
- ID do modelo DeepSeek no `opencode.jsonc`.
- Publicação do 3.3.1 ainda pendente (sai da `release/3.3.1`; não bloqueia a main, mas bloqueia o primeiro
  deploy da 4.0).
- Deploy da API com Problem Details (F0-T02) só depois do 3.3.1 publicado.
- **Hotfix de segurança no 3.3.1 antes da publicação:** aplicar só a checagem de path no `AutorizacaoFilter`
  antigo (formato `{"message"}`) + os testes de regressão; não fazer cherry-pick cego do arquivo com Problem Details.
- **Alto (latente):** RLS inócuo se a aplicação for owner das tabelas; `FORCE RLS`/role de migração antes da V006 (F0-T06).
- **Médios pré-existentes:** enumeração no login, lockout remoto, cadastro sem rate limit/oráculo de e-mail; threat model F0-T09.
- **Baixos:** IAE refletida, 500 loga stack trace, `X-Forwarded-For` forjável, 401/403 sem auditoria, entidades com `Usuario`, token em `localStorage`; registrar no F0-T09/F0-T04.
- F0-T02: validar o CA-compat no navegador/app (login + Tarefas); o dono confirma no `/wrap-up`.

## Notas para a próxima sessão
- Ciclo: `/proxima-tarefa` → `/spec` (no web) → `/feature <ID>-<parte>` → `/testar` → `/review` → `/wrap-up`. Ordem das partes: API → Web → Mobile.
- F0-T01 encerrada: web/API no PR #15 e mobile no PR #10 (`organiza-ai`), ambos com CI verde em 2026-11-28.
- Auditoria de segurança (2026-11-28): bypass do `AutorizacaoFilter` **confirmado** (`/ap%69/tarefas` e
  `/api;x/tarefas` retornavam 200 sem token) e corrigido com `UrlPathHelper` + fail closed; 4 testes de
  regressão verdes. Os demais achados são pré-existentes/futuros (F0-T09/F0-T06).
- F0-T02 concluída (spec `Concluída`, CAs técnicos marcados). Próximo: aplicar o hotfix no 3.3.1 antes da
  publicação; depois F0-T03. Sem commit/push nesta etapa.
- F0-T02: 98 testes H2 + 8 PostgreSQL verdes; `--postgres` via Colima
  (`DOCKER_HOST=unix://$HOME/.colima/default/docker.sock`, `TESTCONTAINERS_RYUK_DISABLED=true`).
- Hotfix isolado: `config/AutorizacaoFilter.java` + `AutorizacaoFilterSegurancaTests.java`; no 3.3.1 aplicar
  só a checagem de path (formato antigo `{"message"}`), não o arquivo inteiro com Problem Details.
- Revisão aprovada com ressalvas; correções aplicadas: 5xx de `ErroDominio` fail closed, CORS com `X-Correlation-Id`, headers `Allow`/`Accept`, `ErroDominio`/`ErroCampo` com `IllegalStateException`.
- RISCO-01 e BUG-01 resolvidos.
- F0-T01 fechada na main (`5c0a6c0`); gate `--backend` verde em 2026-11-28.
- Nunca editar dentro de `dev-standards/`; a tag fica registrada só no `STACK.md` (o gate lê de lá).
