---
name: ds-testing
description: "Use ao escrever, alterar ou revisar testes, ou ao definir estratégia de testes e cobertura."
---

# Testes

Antes de continuar, leia por completo (caminhos a partir da raiz do projeto):

1. `dev-standards/06-testing/testing-strategy.md`

Decisões específicas do projeto em `STACK.md`, `AGENTS.md` e `docs/adr/` têm prioridade sobre esses arquivos.

## Regras que não podem ser esquecidas

- Nunca alterar/apagar testes existentes para passar; nunca skip/only esquecidos.
- Bugfix com teste que falha antes da correção.
- Cálculos financeiros com testes baseados em propriedades.

## Ao terminar

Rode o gate de verificação de `dev-standards/AI-GUIDELINES.md` (seção 3) e mostre a saída real.
