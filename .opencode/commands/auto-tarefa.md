---
description: "Modo autônomo: executa uma sub-tarefa inteira — spec, plano, código, testes, revisão, wrap-up e commit local. Uso: /auto-tarefa F0-T03-api"
agent: autonomo
---

Sub-tarefa: **$ARGUMENTS** (tarefa = ID sem o sufixo; fase = prefixo `F<n>`).

Branch atual:
!`git branch --show-current`

Siga a seção **"Modo autônomo"** do `AGENTS.md`. Não pergunte nada a ninguém. Etapas:

0. A branch precisa ser `feature/$ARGUMENTS` (modo script) ou `fase/<fase>` (modo Desktop). Se não for, grave o bloqueio e pare.
   No modo Desktop, pule a etapa 5 (o orquestrador revisa) e não grave `.auto/pr.md`.
1. **Spec.** Se `docs/specs/<tarefa>-*.md` não existir ou não estiver "Aprovada", escreva-a seguindo
   `.opencode/commands/spec.md`, mas responda você mesmo às perguntas pelo critério do `AGENTS.md`, registrando cada
   decisão em `docs/auto/DECISOES-<fase>.md`. Marque o status como "Aprovada (modo autônomo, <data>)".
2. **Plano.** Siga os passos 2 a 4 de `.opencode/commands/feature.md`. Grave o plano em `.auto/plano.md`.
   Não espere aprovação: em tarefa de risco, as salvaguardas do modo autônomo substituem a aprovação.
3. **Implementação.** Passos 5 a 8 de `feature.md`, um passo por vez, com os testes da camada após cada passo.
4. **Testes.** Amplie os testes conforme `.opencode/commands/testar.md` (você mesmo escreve; não chame o testador).
   Cálculo financeiro exige teste baseado em propriedades.
5. **Revisão.** Chame o subagente `reviewer`. Se a tarefa for de risco, chame também o `security-auditor`.
   Corrija todo achado bloqueante ou alto e chame de novo (no máximo 2 rodadas). Grave o veredito final em `.auto/revisao.md`.
6. **Gate.** `bash scripts/verify-premium.sh` (e `--postgres` se mexeu em `backend/` ou `database/`). Até 3 rodadas de correção.
7. **Wrap-up.** Passos 2 a 4 de `.opencode/commands/wrap-up.md`: Definition of Done com evidência, roadmap, spec,
   `docs/PROGRESS.md` e docs.
8. **Commit.** Confira `git status` (nada de `.env` ou segredos) e faça commits locais em Conventional Commits pt-BR,
   com `Refs <tarefa>` no corpo. **Não faça push.**
9. Grave `.auto/pr.md` (modelo `.github/pull_request_template.md`, com plano resumido, decisões tomadas, saída
   resumida do gate e veredito dos revisores) e `.auto/resultado.json`:
   `{"status":"concluida","subtarefa":"$ARGUMENTS","titulo":"feat(financas): ...","risco":true}`
   (`titulo` = título do commit principal, sem `Refs`).

**Bloqueio:** em qualquer critério de escalonamento do `AGENTS.md`, pare, não faça commit e grave
`.auto/resultado.json` = `{"status":"bloqueio","subtarefa":"$ARGUMENTS","motivo":"...","o_que_falta":"...","opcoes":["..."]}`.
