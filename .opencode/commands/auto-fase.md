---
description: "Modo autônomo no Desktop: executa todas as partes -api/-web de uma fase, uma por subagente, com commit local em fase/<F>. Uso: /auto-fase F0"
agent: autonomo
---

Fase: **$ARGUMENTS**. Você é o **orquestrador**. Siga a seção "Modo autônomo" do `AGENTS.md`. Não pergunte nada a
ninguém; o dono só volta no fim da fase. Trabalhe até acabar as partes deste repositório ou até um bloqueio.

Estado do git:
!`git branch --show-current && git status --short`

## 0. Preparar
- Se houver mudança não commitada, pare com bloqueio ("mudanças não commitadas antes de começar").
- Se a branch for `main`, rode `git switch fase/$ARGUMENTS` (ou `git switch -c fase/$ARGUMENTS` se não existir).
  Qualquer outra branch que não seja `fase/$ARGUMENTS` → bloqueio.
- Leia `docs/PROGRESS.md`, `docs/financas/ROADMAP-4.0.md` e `docs/auto/DECISOES-$ARGUMENTS.md` (se existir).

## 1. Repetir para cada parte
1. **Escolher** a próxima parte deste repositório (`-api` ou `-web`) como em `.opencode/commands/auto-proxima.md`
   (ordem do roadmap; `-api` antes de `-web`; dependências concluídas). Partes `-mobile` são feitas depois, na sessão
   do app: ignore-as aqui, a não ser que uma parte web dependa delas (aí, bloqueio).
   Classifique o risco pelo `AGENTS.md`.
2. **Executar**: chame o subagente `executor` com a mensagem
   `Execute a sub-tarefa <ID>-<parte> da fase $ARGUMENTS (risco: sim/não), seguindo .opencode/commands/auto-tarefa.md no modo Desktop.`
   Ele trabalha com contexto limpo, faz commit local e devolve um resumo + `.auto/resultado.json`.
3. **Conferir** (você, não o executor):
   - `.auto/resultado.json` com `"status":"concluida"`; se `"bloqueio"`, vá para a seção 3;
   - `git status --short` vazio e commit novo no `git log`;
   - `git show --stat HEAD` sem `AGENTS.md`, `opencode.json*`, `.opencode/`, `.github/`, `dev-standards/`, scripts de gate ou `.env`.
4. **Revisar**: chame o subagente `reviewer` sobre o último commit (`git diff HEAD~<n>..HEAD`, onde n = commits da parte).
   Se a parte for de risco, chame também o `security-auditor`. Achado bloqueante/alto → chame o `executor` de novo
   com a lista de correções (no máximo 2 rodadas); persistiu → bloqueio.
5. **Gate** final da parte: `bash scripts/verify-premium.sh` (e `--postgres` se tocou `backend/` ou `database/`).
   Vermelho → `executor` corrige (até 3 rodadas); persistiu → bloqueio.
6. Registre uma linha em `docs/auto/LOG-$ARGUMENTS.md` (parte, risco, commits, gate, veredito dos revisores) e faça
   commit `docs(auto): registra <ID>-<parte>`. Siga para a próxima parte.

## 2. Fim das partes deste repositório
Escreva `.auto/resumo-fase.md` como em `.opencode/commands/auto-fechar-fase.md`. Responda ao dono, em pt-BR e curto:
- partes concluídas e commits;
- decisões tomadas sem ele (de `DECISOES-$ARGUMENTS.md`);
- **próximo passo:** abrir o projeto `organiza-ai` no Desktop e rodar `/auto-fase $ARGUMENTS` (se houver partes `-mobile`);
  senão, os comandos de push e PR da seção "Fechar a fase" de `docs/financas/AUTOMACAO.md`.

## 3. Bloqueio
Pare na hora. Não faça commit parcial. Escreva `.auto/bloqueio.md` (parte, motivo, o que falta, opções) e responda ao
dono com isso e com como retomar (`/auto-fase $ARGUMENTS` de novo, depois de decidir).
