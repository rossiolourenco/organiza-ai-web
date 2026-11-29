---
description: "Modo autônomo: escreve o resumo da fase para o PR fase/<F> → main. Uso: /auto-fechar-fase F0"
agent: autonomo
---

Fase: **$ARGUMENTS**. Não edite nenhum arquivo além de `.auto/resumo-fase.md`.

Leia `docs/financas/ROADMAP-4.0.md`, `docs/PROGRESS.md`, `docs/auto/DECISOES-$ARGUMENTS.md` e as specs da fase.
Escreva `.auto/resumo-fase.md` para o dono do produto revisar em poucos minutos:

1. **O que foi entregue**: uma linha por tarefa, com as partes (api/web/mobile).
2. **Decisões tomadas sem você**: cada decisão de `DECISOES-$ARGUMENTS.md`, em uma linha, com o link. Destaque as que mudam comportamento visível ou dinheiro.
3. **Onde olhar com atenção**: migrations, cálculos financeiros, segurança/isolamento e mudanças em Tarefas/Admin, com arquivos.
4. **Testes e gate**: o que cobre a fase; o que só foi verificado no CI.
5. **Pendências e riscos** antes do deploy (ex.: aplicar migrations, usuário de banco sem BYPASSRLS, política de privacidade, publicar o 3.3.1 antes do primeiro deploy da 4.0).
6. **Como testar manualmente** em 5 a 10 passos (web e app).
