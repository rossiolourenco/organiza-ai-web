---
name: ds-code-nodejs
description: "Use ao escrever ou revisar código Node.js/TypeScript, incluindo Next.js, NestJS, Fastify, Express, Drizzle ou Prisma."
---

# Código Node.js / TypeScript

Antes de continuar, leia por completo (caminhos a partir da raiz do projeto):

1. `dev-standards/01-code-standards/general-principles.md`
2. `dev-standards/01-code-standards/nodejs-typescript.md`

Decisões específicas do projeto em `STACK.md`, `AGENTS.md` e `docs/adr/` têm prioridade sobre esses arquivos.

## Regras que não podem ser esquecidas

- TypeScript strict; proibido any sem justificativa; validar toda entrada com zod nas bordas.
- Server Actions e Route Handlers são endpoints públicos: autenticar e autorizar em cada um.
- Erros de domínio no padrão do projeto (exceções ou Result, ver STACK.md) → Problem Details na borda.
- Nunca segredo em variável NEXT_PUBLIC_*; módulos com segredo importam server-only.

## Ao terminar

Rode o gate de verificação de `dev-standards/AI-GUIDELINES.md` (seção 3) e mostre a saída real.
