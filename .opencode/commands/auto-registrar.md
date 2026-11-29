---
description: "Modo autônomo: registra no roadmap e no PROGRESS uma sub-tarefa -mobile já mergeada no app. Uso: /auto-registrar F0-T04-mobile"
agent: autonomo
---

Sub-tarefa mobile concluída no repositório `organiza-ai` e mergeada na branch da fase: **$ARGUMENTS**.

1. Marque a parte `-mobile` como concluída em `docs/financas/ROADMAP-4.0.md` (a tarefa fica ✅ quando todas as partes estiverem prontas) e atualize o status da spec, se for o caso.
2. Atualize `docs/PROGRESS.md` (estado e próximo passo).
3. Faça um commit local `docs(roadmap): registra $ARGUMENTS` com `Refs <tarefa>` no corpo. Não faça push.
4. Grave `.auto/pr.md` (uma linha explicando o registro) e `.auto/resultado.json` =
   `{"status":"concluida","subtarefa":"$ARGUMENTS","titulo":"docs(roadmap): registra $ARGUMENTS","risco":false}`.
