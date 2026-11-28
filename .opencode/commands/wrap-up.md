---
description: "Encerra a sessão ou a sub-tarefa: gate, Definition of Done, roadmap e docs/PROGRESS.md. Uso: /wrap-up [ID-parte]"
agent: build
---

Encerre a sessão. Sub-tarefa (opcional): $ARGUMENTS

1. Rode o gate (`bash scripts/verify-premium.sh` (ou o modo da camada: `--backend`, `--frontend`, `--postgres`)) e mostre o resultado real.
2. Se houver sub-tarefa, percorra `docs/financas/DEFINITION-OF-DONE.md` com evidência. Tudo técnico ✅ → marque a parte como concluída no `docs/financas/ROADMAP-4.0.md` (a tarefa fica ✅ quando todas as partes estiverem prontas) e atualize o status da spec. Algo ❌ → liste o que falta.
3. Atualize `docs/PROGRESS.md`: estado, o que foi feito, decisões (link para ADR/spec), pendências, riscos, próximo passo concreto.
4. Atualize `STACK.md`, `AGENTS.md` ou docs se algo mudou; se houve migration nova, documente-a em `database/migrations/README.md`.
5. Liste arquivos não commitados, sugira commits (`feat(financas): ...` + `Refs <ID>`) e o texto do PR seguindo `.github/pull_request_template.md`. Sem commit nem push.
