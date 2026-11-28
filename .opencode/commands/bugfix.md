---
description: "Corrige um bug pela causa raiz, com teste de regressão"
agent: build
---

Bug: $ARGUMENTS

Siga `dev-standards/09-prompts/bugfix.md`:
1. Encontre a causa raiz (e a RN envolvida, se for Finanças); explique antes de corrigir.
2. Escreva um teste que reproduz o bug e falha antes da correção (mostre a falha).
3. Corrija com a menor mudança possível, no padrão do projeto (carregue a skill da camada).
4. Rode o gate: `bash scripts/verify-premium.sh` (ou o modo da camada: `--backend`, `--frontend`, `--postgres`).
5. Liste lugares com o mesmo padrão de bug, sem corrigir sem aprovação.
6. Atualize `docs/PROGRESS.md` e as notas de release; sugira branch `fix/<nome>` e commit `fix(<escopo>): corrige ...`. Sem push.
