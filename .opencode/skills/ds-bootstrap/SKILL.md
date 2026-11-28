---
name: ds-bootstrap
description: "Use no início de um projeto ou feature nova: discovery checklist, decisão de stack (STACK.md), PRD/spec e docs/PROGRESS.md."
---

# Descoberta, stack e especificação

Antes de continuar, leia por completo (caminhos a partir da raiz do projeto):

1. `dev-standards/00-bootstrap/discovery-checklist.md`
2. `dev-standards/00-bootstrap/stack-decision-record.md`
3. `dev-standards/00-bootstrap/prd-template.md`
4. `dev-standards/00-bootstrap/progress-template.md`

Decisões específicas do projeto em `STACK.md`, `AGENTS.md` e `docs/adr/` têm prioridade sobre esses arquivos.

## Regras que não podem ser esquecidas

- Nunca presumir a stack: detectar (projeto existente) ou recomendar e pedir confirmação explícita (projeto novo).
- Feature nova começa por spec aprovada pelo usuário, com regras de negócio e critérios de aceite.
- Registrar decisões em STACK.md e ADRs; registrar estado em docs/PROGRESS.md.

## Ao terminar

Rode o gate de verificação de `dev-standards/AI-GUIDELINES.md` (seção 3) e mostre a saída real.
