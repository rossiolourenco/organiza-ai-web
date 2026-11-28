---
name: ds-database
description: "Use ao modelar tabelas, escrever queries, criar migrations, índices ou mexer em transações e cache."
---

# Banco de dados

Antes de continuar, leia por completo (caminhos a partir da raiz do projeto):

1. `dev-standards/02-database/general-principles.md`
2. `dev-standards/02-database/<sgbd do STACK.md>.md` (postgresql, mysql, sqlserver ou mongodb)
3. `dev-standards/02-database/redis.md` (se houver cache)

Decisões específicas do projeto em `STACK.md`, `AGENTS.md` e `docs/adr/` têm prioridade sobre esses arquivos.

## Regras que não podem ser esquecidas

- Instante → timestamp com timezone (UTC); data de negócio (vencimento, competência) → date.
- Toda mudança de schema por migration; destrutiva segue expand/contract; o agente gera, não aplica em ambiente compartilhado.
- Queries parametrizadas; paginação obrigatória; N+1 é bug.
- Multi-tenant: tenant_id em toda tabela + filtro no código + RLS.

## Ao terminar

Rode o gate de verificação de `dev-standards/AI-GUIDELINES.md` (seção 3) e mostre a saída real.
