---
name: ds-devops
description: "Use ao mexer em CI/CD, GitHub Actions, Dockerfile, docker compose, ambientes, deploy ou infraestrutura."
---

# CI/CD e containers

Antes de continuar, leia por completo (caminhos a partir da raiz do projeto):

1. `dev-standards/11-devops/ci-cd.md`
2. `dev-standards/11-devops/containers-and-environments.md`
3. `dev-standards/04-security/supply-chain.md`

Decisões específicas do projeto em `STACK.md`, `AGENTS.md` e `docs/adr/` têm prioridade sobre esses arquivos.

## Regras que não podem ser esquecidas

- Actions fixadas por SHA; permissions mínimas; nunca pull_request_target com código do PR.
- Imagem multi-stage, não-root, base por digest.
- O agente propõe mudança de infra; não aplica.

## Ao terminar

Rode o gate de verificação de `dev-standards/AI-GUIDELINES.md` (seção 3) e mostre a saída real.
