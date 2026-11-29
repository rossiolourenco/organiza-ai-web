---
description: "Modo autônomo: escolhe a próxima sub-tarefa da fase e grava .auto/proxima.json. Uso: /auto-proxima F0"
agent: autonomo
---

Fase: **$ARGUMENTS**. Não edite nenhum arquivo além de `.auto/proxima.json`.

1. Leia `docs/PROGRESS.md`, `docs/financas/ROADMAP-4.0.md` e `docs/auto/DECISOES-$ARGUMENTS.md` (se existir).
2. Monte a lista de partes da fase, na ordem do roadmap: cada tarefa tem uma parte por coluna marcada com ● —
   `-api` (coluna API), `-web` (coluna Web) e `-mobile` (coluna Mobile), sempre nessa ordem. Uma parte está concluída
   quando o roadmap ou o `docs/PROGRESS.md` a registra como concluída (inclusive as `-mobile`, registradas por `/auto-registrar`).
3. Escolha a primeira parte pendente cujas dependências estão concluídas (as tarefas anteriores de que ela depende
   e, na mesma tarefa, a `-api` antes de `-web`/`-mobile`).
4. Classifique o risco pela seção "Quando o plano precisa da sua aprovação" do `AGENTS.md` (para `-mobile`, use também
   os equivalentes do app: valores, sessão/SecureStore, contrato da API, navegação existente, Expo, EAS). Na dúvida, risco.
5. Grave `.auto/proxima.json` com exatamente um destes formatos (JSON válido, sem comentários):
   - `{"status":"tarefa","subtarefa":"F0-T03-api","repo":"web","risco":true,"motivo":"..."}` — `repo` é `web` para `-api`/`-web` e `mobile` para `-mobile`;
   - `{"status":"fase-concluida"}` — nenhuma parte pendente na fase;
   - `{"status":"bloqueio","motivo":"..."}` — a próxima parte depende de algo fora da fase ou de decisão humana.
