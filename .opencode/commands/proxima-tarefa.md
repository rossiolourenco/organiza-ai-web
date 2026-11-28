---
description: Indica a próxima (sub)tarefa do roadmap 4.0 e o próximo comando
agent: plan
---

Leia `docs/PROGRESS.md` deste repositório e `docs/financas/ROADMAP-4.0.md`.

1. Se o PROGRESS indicar tarefa em andamento ou próximo passo, ela tem prioridade.
2. Senão, ache a primeira tarefa ⬜ cujas dependências estão ✅ e que tem trabalho **neste repositório** (colunas API ou Web). Lembre a ordem: `-api` antes de `-web` e `-mobile`.
3. Verifique a spec em `docs/specs/<ID>-*.md` e o status dela.
4. Responda: tarefa e sub-tarefa recomendadas e por quê; sem spec → `/spec <ID>`; spec aprovada → `git switch -c feature/<ID>-<parte>` e `/feature <ID>-<parte>`.

Contexto do git:
!`git status --short && git log --oneline -5`
