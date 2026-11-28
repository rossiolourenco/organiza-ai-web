---
name: ds-frontend
description: "Use ao criar ou alterar telas, componentes, formulários, layout, estilos, acessibilidade ou performance de front-end."
---

# Front-end, UI e layout

Antes de continuar, leia por completo (caminhos a partir da raiz do projeto):

1. `dev-standards/01-code-standards/frontend.md`
2. `dev-standards/05-architecture/ui-design-system.md`

Decisões específicas do projeto em `STACK.md`, `AGENTS.md` e `docs/adr/` têm prioridade sobre esses arquivos.

## Regras que não podem ser esquecidas

- Usar tokens e componentes do design system; proibido cor ou tamanho solto. Consultar docs/ui/ antes de criar tela.
- Toda tela trata carregando, vazio, erro e sucesso; mobile-first.
- WCAG 2.2 AA: label em todo campo, foco visível, teclado, contraste.
- Moeda e datas com Intl (pt-BR); nunca parseFloat em valor monetário.

## Ao terminar

Rode o gate de verificação de `dev-standards/AI-GUIDELINES.md` (seção 3) e mostre a saída real.
