# Progresso — Organiza Aí Web/Admin/API

_Última atualização: 2026-11-28_

> Modelo: `dev-standards/00-bootstrap/progress-template.md`. Lido no início de toda sessão e atualizado no fim
> (`/wrap-up`). Backlog: `docs/financas/ROADMAP-4.0.md`.

## Estado atual
- Fase/marco: Fase 0 do módulo Finanças iniciada; versão 3.3.1-rc.2 (publicação pendente). Nenhum código financeiro ainda.
- Funcionando: módulo Tarefas completo e Admin 1.0.
- Concluído: **F0-T01** — dev-standards **v2.0.0 como submódulo** nos dois repositórios (web/API no PR #15,
  mobile no PR #10 do `organiza-ai`), com `opencode.jsonc`, skills `ds-*`/`organiza-*`, agentes, comandos,
  gate e CI ajustados (ADR-0010); CI verde nos dois PRs.

## Em andamento
- Nenhuma tarefa em andamento. A branch `chore/F0-T01-fechamento` contém apenas o fechamento documental da F0-T01.

## Próximas tarefas
1. `/spec F0-T02` — `ErrosApi` em Problem Details compatível (`message` mantido) + testes de contrato (ADR-0007);
   implementação só depois, com `/feature F0-T02-api`.
2. F0-T03 — feature flag `app.modulos.financas.habilitado` + `GET /api/modulos` + teste de arquitetura.
3. Publicar o 3.3.1 (pré-requisito do módulo Finanças).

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
| 2026-11-20 | Edição de lançamentos com auditoria; `HALF_UP`; sobra na 1ª parcela; RN-030 próxima fatura | ADR-0008, ADR-0009 (web) |

## Pendências e riscos conhecidos
- Checkstyle/Spotless no backend e lint/Prettier no frontend continuam pendentes (dívida P2); tarefa própria
  antes da Fase 1, a criar no roadmap.
- Usuário do PostgreSQL de produção sem privilégio de dono/sem BYPASSRLS antes de ligar Finanças (ADR-0006).
- Política de privacidade e termos precisam mencionar dados financeiros antes do 4.0.
- ID do modelo DeepSeek no `opencode.jsonc`.
- Publicação do 3.3.1 ainda pendente (pré-requisito do módulo Finanças).

## Notas para a próxima sessão
- Ciclo: `/proxima-tarefa` → `/spec` (no web) → `/feature <ID>-<parte>` → `/testar` → `/review` → `/wrap-up`. Ordem das partes: API → Web → Mobile.
- F0-T01 encerrada: web/API no PR #15 e mobile no PR #10 (`organiza-ai`), ambos com CI verde em 2026-11-28.
- Próximo passo: `/spec F0-T02` (Problem Details compatível, ADR-0007); a implementação começa só depois,
  com `/feature F0-T02-api`.
- Fechamento documental feito na branch `chore/F0-T01-fechamento` (sem commit/push nesta sessão); gate
  `--backend` verde em 2026-11-28.
- Nunca editar dentro de `dev-standards/`; a tag fica registrada só no `STACK.md` (o gate lê de lá).
