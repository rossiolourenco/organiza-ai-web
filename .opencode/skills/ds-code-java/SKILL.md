---
name: ds-code-java
description: "Use ao escrever ou revisar código Java/Spring Boot."
---

# Código Java / Spring

Antes de continuar, leia por completo (caminhos a partir da raiz do projeto):

1. `dev-standards/01-code-standards/general-principles.md`
2. `dev-standards/01-code-standards/java-spring.md`

Decisões específicas do projeto em `STACK.md`, `AGENTS.md` e `docs/adr/` têm prioridade sobre esses arquivos.

## Regras que não podem ser esquecidas

- Injeção por construtor; DTO separado de @Entity.
- @Transactional no serviço com escopo mínimo.
- Erros via @ControllerAdvice em ProblemDetail (RFC 9457).

## Ao terminar

Rode o gate de verificação de `dev-standards/AI-GUIDELINES.md` (seção 3) e mostre a saída real.
