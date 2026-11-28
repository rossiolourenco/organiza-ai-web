---
name: ds-observability
description: "Use ao adicionar logs, métricas, tracing, error tracking, health checks ou alertas."
---

# Observabilidade

Antes de continuar, leia por completo (caminhos a partir da raiz do projeto):

1. `dev-standards/12-observability/observability.md`

Decisões específicas do projeto em `STACK.md`, `AGENTS.md` e `docs/adr/` têm prioridade sobre esses arquivos.

## Regras que não podem ser esquecidas

- Logs JSON com requestId; nunca dado sensível em log.
- Erro inesperado vai para o error tracking com contexto.

## Ao terminar

Rode o gate de verificação de `dev-standards/AI-GUIDELINES.md` (seção 3) e mostre a saída real.
