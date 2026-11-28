---
description: "Escreve a spec de uma tarefa (API, Web e Mobile) antes de qualquer código. Uso: /spec F1-T04"
agent: arquiteto
---

Especificar a tarefa: $ARGUMENTS

1. Carregue `ds-bootstrap`. Leia `docs/PROGRESS.md`, `STACK.md`, a linha da tarefa em `docs/financas/ROADMAP-4.0.md`, as RF de `docs/financas/PRD.md`, as RN de `docs/financas/REGRAS-DE-NEGOCIO.md`, `docs/financas/MODELO-DE-DADOS.md` e as specs existentes.
2. Faça no máximo 5 perguntas objetivas (regras, permissões, bordas, dados pessoais). Espere as respostas.
3. Escreva `docs/specs/<ID>-<nome>.md` seguindo `docs/specs/_TEMPLATE.md`, no nível do exemplo `docs/specs/F1-T04-transferencias.md`: regras com exemplos em reais, critérios Dado/Quando/Então (incluindo isolamento, feature flag e não regressão de Tarefas), rascunho do contrato da API (seção 8) e impacto por camada (API, Web, Mobile).
4. Tarefa grande demais → proponha divisão no roadmap.
5. Não escreva código. Peça aprovação e registre "spec em revisão" no `docs/PROGRESS.md`.
