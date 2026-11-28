---
name: ds-api
description: "Use ao criar ou alterar endpoints REST, contratos de API, webhooks ou comunicação entre serviços."
---

# Design de API

Antes de continuar, leia por completo (caminhos a partir da raiz do projeto):

1. `dev-standards/03-api-design/rest-api-standards.md`
2. `dev-standards/03-api-design/microservices-standards.md` (só se houver mais de um serviço)

Decisões específicas do projeto em `STACK.md`, `AGENTS.md` e `docs/adr/` têm prioridade sobre esses arquivos.

## Regras que não podem ser esquecidas

- Erros em Problem Details (RFC 9457); 400 formato inválido, 422 regra de negócio.
- Checagem de posse em toda consulta por ID; DTO aceita só campos previstos.
- Idempotency-Key em POST com efeito financeiro/externo; ETag/If-Match em atualização.

## Ao terminar

Rode o gate de verificação de `dev-standards/AI-GUIDELINES.md` (seção 3) e mostre a saída real.
