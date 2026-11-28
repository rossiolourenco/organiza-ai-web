---
name: ds-architecture
description: "Use ao decidir estrutura de pastas, camadas, módulos, padrões arquiteturais, monorepo ou arquitetura mobile."
---

# Arquitetura

Antes de continuar, leia por completo (caminhos a partir da raiz do projeto):

1. `dev-standards/05-architecture/architecture-guidelines.md`
2. `dev-standards/05-architecture/mobile-architecture.md` (se houver app mobile)

Decisões específicas do projeto em `STACK.md`, `AGENTS.md` e `docs/adr/` têm prioridade sobre esses arquivos.

## Regras que não podem ser esquecidas

- Monólito modular por padrão; organização por domínio.
- Domínio não depende de infraestrutura.
- Decisão relevante gera ADR.

## Ao terminar

Rode o gate de verificação de `dev-standards/AI-GUIDELINES.md` (seção 3) e mostre a saída real.
