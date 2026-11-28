# Progresso — Organiza Aí Web/Admin/API

_Última atualização: 2026-11-24_

> Modelo: `dev-standards/00-bootstrap/progress-template.md`. Lido no início de toda sessão e atualizado no fim
> (`/wrap-up`). Backlog: `docs/financas/ROADMAP-4.0.md`.

## Estado atual
- Fase/marco: versão 3.3.1-rc.2 (publicação pendente). Módulo Finanças especificado (PRD, regras, modelo, ADRs); nenhum código financeiro ainda.
- Funcionando: módulo Tarefas completo e Admin 1.0.
- Incompleto: dev-standards ainda na v1 (cópia com fingerprint) — F0-T01 pendente.

## Em andamento
- [ ] Nenhuma — próximo passo concreto: publicar o 3.3.1 e iniciar a F0-T01.

## Próximas tarefas
1. Publicar o 3.3.1 (pré-requisito).
2. F0-T01 — migrar o dev-standards para v2.0.0 (submódulo) e instalar estes arquivos.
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
| 2026-11-20 | Edição de lançamentos com auditoria; `HALF_UP`; sobra na 1ª parcela; RN-030 próxima fatura | ADR-0008, ADR-0009 (web) |

## Pendências e riscos conhecidos
- Usuário do PostgreSQL de produção sem privilégio de dono/sem BYPASSRLS antes de ligar Finanças (ADR-0006).
- Política de privacidade e termos precisam mencionar dados financeiros antes do 4.0.
- ID do modelo DeepSeek no `opencode.jsonc`.

## Notas para a próxima sessão
- Ciclo: `/proxima-tarefa` → `/spec` (no web) → `/feature <ID>-<parte>` → `/testar` → `/review` → `/wrap-up`. Ordem das partes: API → Web → Mobile.
