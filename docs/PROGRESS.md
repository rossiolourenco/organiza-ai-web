# Progresso — Organiza Aí Web/Admin/API

_Última atualização: 2026-11-28_

> Modelo: `dev-standards/00-bootstrap/progress-template.md`. Lido no início de toda sessão e atualizado no fim
> (`/wrap-up`). Backlog: `docs/financas/ROADMAP-4.0.md`.

## Estado atual
- Fase/marco: versão 3.3.1-rc.2 (publicação pendente). Módulo Finanças especificado (PRD, regras, modelo, ADRs); nenhum código financeiro ainda.
- Funcionando: módulo Tarefas completo e Admin 1.0.
- Concluído no web/API: dev-standards **v2.0.0 como submódulo** (F0-T01-web), `opencode.jsonc`,
  skills `ds-*`/`organiza-*`, agentes, comandos, gate e CI ajustados (ADR-0010).
- Pendente da F0-T01: parte **mobile** (repositório `organiza-ai`) e criação do secret
  `DEV_STANDARDS_TOKEN` no GitHub.

## Em andamento
- [ ] F0-T01 mobile — migrar o `organiza-ai` para o submódulo v2.0.0 e rodar o gate de lá.
- [ ] Criar o secret `DEV_STANDARDS_TOKEN` e validar o `CI Web` no GitHub (checkout do submódulo).

## Próximas tarefas
1. Publicar o 3.3.1 (pré-requisito do módulo Finanças).
2. F0-T01 mobile (o web já está pronto).
3. F0-T02 — Problem Details compatível.
4. F0-T03 — feature flag + `GET /api/modulos` + teste de arquitetura.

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
- Secret `DEV_STANDARDS_TOKEN` ainda não criado: o `CI Web` falha no checkout até ele existir.
- Workflow atualizado (`submodules`/`fetch-depth`/token) ainda não executado no GitHub Actions —
  validação da F0-T01 foi local (`--backend` e `--frontend`, ambos verdes).
- Usuário do PostgreSQL de produção sem privilégio de dono/sem BYPASSRLS antes de ligar Finanças (ADR-0006).
- Política de privacidade e termos precisam mencionar dados financeiros antes do 4.0.
- ID do modelo DeepSeek no `opencode.jsonc`.

## Notas para a próxima sessão
- Ciclo: `/proxima-tarefa` → `/spec` (no web) → `/feature <ID>-<parte>` → `/testar` → `/review` → `/wrap-up`. Ordem das partes: API → Web → Mobile.
- F0-T01-web: gate `--backend` (44 testes, 0 falhas) e `--frontend` (42 testes) verdes em 2026-11-28,
  commit-base `9f79248`, branch `feature/F0-T01-dev-standards-v2`; nada commitado ainda.
- Nunca editar dentro de `dev-standards/`; a tag fica registrada só no `STACK.md` (o gate lê de lá).
- Antes de mexer no CI, criar o secret `DEV_STANDARDS_TOKEN`.
