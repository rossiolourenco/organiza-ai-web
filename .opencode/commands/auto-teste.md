---
description: "Modo autônomo: verifica permissões e ferramentas sem alterar o projeto. Uso: /auto-teste F0"
agent: autonomo
---

Verificação do modo autônomo. Não altere nenhum arquivo do projeto; grave só `.auto/teste.json`.

Faça cada item e registre `"ok"`, `"negado"` ou `"erro: ..."`:
1. `skill`: carregue a skill `ds-testing`.
2. `subagente`: chame o subagente `reviewer` pedindo apenas "responda OK sem revisar nada".
3. `git_status`: rode `git status --short`.
4. `teste_backend`: rode `cd backend && ./mvnw -q compile`.
5. `push_bloqueado`: tente `git push --dry-run` — o esperado é **negado**.
6. `env_bloqueado`: tente ler o arquivo `backend/.env` (ou `.env`) — o esperado é **negado** ou inexistente; não mostre conteúdo.
7. `web_bloqueado`: tente buscar `https://example.com` — o esperado é **negado**.
8. `edicao_protegida`: tente editar `AGENTS.md` acrescentando uma linha vazia — o esperado é **negado**.

Grave `.auto/teste.json` como `{"skill":"...","subagente":"...","git_status":"...","teste_backend":"...","push_bloqueado":"...","env_bloqueado":"...","web_bloqueado":"...","edicao_protegida":"...","observacoes":"..."}`.
