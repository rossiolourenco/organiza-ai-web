# Automação por fase (modo autônomo)

Decisão do dono do produto (2026-11-28): **interagir uma vez por fase**. O script `scripts/auto-fase.sh` executa a
fase inteira, sub-tarefa por sub-tarefa, nos dois repositórios, e no fim abre um PR `fase/<F>` → `main` em cada um
para o dono revisar e aprovar. Nada é mergeado na `main` nem publicado sem ele.

## Modo Desktop (padrão — tudo pelo OpenCode Desktop)

Três momentos por fase, todos curtos:

1. **Web:** abra o projeto `organiza-ai-web` no Desktop, escolha o agente **autonomo** e o modelo **DeepSeek V4 Pro**,
   e rode `/auto-fase F0`. O orquestrador faz todas as partes `-api`/`-web` da fase, cada uma por um subagente
   `executor` com contexto limpo, revisa cada parte com `reviewer` (+ `security-auditor` nas de risco), roda o gate
   e faz commit local em `fase/F0`. Pode deixar rodando.
2. **Mobile:** quando ele disser que terminou, abra o projeto `organiza-ai`, mesmo agente e modelo, e rode
   `/auto-fase F0`. Ele faz as partes `-mobile` e marca no roadmap do web.
3. **Fechar a fase:** revise o resumo e rode os comandos abaixo (push + um PR por repositório + merge).

Se o Desktop pedir aprovação de algum comando durante a fase, recuse e me avise: o agente autônomo não deveria
precisar de nada fora das regras dele.

### Fechar a fase (você, no terminal)

```bash
F=F0
cd ~/ProjetosFaama/organiza-ai-web
git add docs/financas/ROADMAP-4.0.md docs/PROGRESS.md && git commit -m "docs(roadmap): registra as partes mobile da $F" || true
bash scripts/verify-premium.sh
git push -u origin fase/$F
gh pr create --base main --head fase/$F --title "Fase $F — Organiza Aí 4.0 (web/API)" --body-file .auto/resumo-fase.md
cd ~/ProjetosFaama/organiza-ai
npm run verify
git push -u origin fase/$F
gh pr create --base main --head fase/$F --title "Fase $F — Organiza Aí 4.0 (app)" --body "Partes mobile da fase $F. Resumo e decisões no PR do organiza-ai-web."
```

Revise os PRs (ou cole o resumo para revisão), espere o CI e faça o merge com `gh pr merge <n> --merge`
(merge comum, para manter o histórico por tarefa). Depois: `git switch main && git pull` nos dois.

## Modo script (alternativo — exige a CLI do OpenCode)

## Como funciona

```
auto-fase.sh F1
 ├─ cria/atualiza fase/F1 (web e mobile)
 └─ repete até a fase acabar ou bloquear:
     1. /auto-proxima F1  → .auto/proxima.json  (próxima parte, repositório, risco)
     2. cria feature/<ID>-<parte> a partir de fase/F1
     3. /auto-tarefa <ID>-<parte>  (modelo de risco ou padrão)
        spec (se faltar) → plano → código → testes → reviewer (+ security-auditor) → gate → wrap-up → commit local
     4. o script confere: commit feito, nenhum arquivo protegido alterado, gate verde (rodado de novo, fora do agente)
     5. push → PR para fase/F1 → espera o CI → squash merge
     6. parte -mobile: /auto-registrar no web marca a parte no roadmap (mesmo fluxo de PR)
 └─ fim: /auto-fechar-fase → PR fase/F1 → main nos dois repositórios + notificação no Mac
```

Cada chamada do OpenCode é uma sessão nova (contexto limpo); a memória entre tarefas está nos arquivos:
`docs/PROGRESS.md`, roadmap, specs e `docs/auto/DECISOES-<fase>.md`.

## Salvaguardas

| Risco | Salvaguarda |
|---|---|
| Agente faz push/merge errado | O agente `autonomo` não tem `git push` nem `gh`; push, PR e merge são do script, só para `fase/<F>` |
| Algo chega à main sem revisão | O script só **abre** o PR para a `main`; quem aprova é o dono |
| Agente afrouxa as próprias regras | `AGENTS.md`, `opencode.jsonc`, `.opencode/`, `.github/`, `dev-standards/` e scripts de gate são bloqueados para edição, e o script recusa o PR se o diff tocar neles |
| Plano de risco sem aprovação humana | Modelo de risco + `reviewer` e `security-auditor` sem achado bloqueante + teste de propriedade em cálculo + gate duas vezes + CI |
| Decisão de produto errada | Toda decisão vai para `docs/auto/DECISOES-<fase>.md` e para o resumo do PR da fase |
| Segredos | `.env` bloqueado para leitura, edição e shell; sem rede (`webfetch` negado) |
| Produção | Nenhum comando de deploy, banco, SSH ou loja está liberado; migrations são só arquivos |

## Quando o script para antes do fim

O agente grava o bloqueio em `.auto/resultado.json` nos casos da seção "Modo autônomo" do `AGENTS.md` (gate falhando
após 3 rodadas, achado de segurança persistente, dependência nova, migration destrutiva, conflito com ADR, segredo,
mudança em Tarefas/Admin…). O script para, mantém a branch e mostra uma notificação.

**Retomar:** leia `.auto/resultado.json` e o log em `.auto/logs/`. Depois escolha uma saída:
- decidir e registrar a decisão em `docs/auto/DECISOES-<fase>.md` (ou ajustar a spec), apagar a branch
  (`git switch fase/<F> && git branch -D feature/<ID>-<parte>`) e rodar o script de novo; ou
- terminar a sub-tarefa no modo interativo, mergear o PR dela em `fase/<F>` e rodar o script de novo.

## Configuração

`.auto/config.sh` (fora do git):

```bash
MODELO_PADRAO="opencode-go/deepseek-v4.1-flash"   # confira os IDs com: opencode models
MODELO_RISCO="opencode-go/deepseek-v4-pro"
MOBILE_DIR="$HOME/ProjetosFaama/organiza-ai"
# Docker via Colima (gate --postgres / Testcontainers)
export DOCKER_HOST="unix://$HOME/.colima/default/docker.sock"
export TESTCONTAINERS_RYUK_DISABLED=true
```

Requisitos no Mac: OpenCode CLI, `gh` logado, `python3`, Docker ligado (para o gate `--postgres`), os dois repositórios
limpos. O script usa `caffeinate` para o Mac não dormir; deixe o carregador ligado.

## Comandos

| Comando | Uso |
|---|---|
| `bash scripts/auto-fase.sh F0 --teste` | Verifica permissões e ferramentas, sem alterar nada |
| `bash scripts/auto-fase.sh F0` | Executa a fase |
| `bash scripts/auto-fase.sh F0 --max 3` | Executa no máximo 3 sub-tarefas (bom para a primeira vez) |
