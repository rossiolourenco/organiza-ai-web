---
name: ds-security
description: "Use ao tocar autenticação, sessão, permissões, criptografia, upload, entrada de usuário, integrações externas, dependências ou ao revisar segurança."
---

# Segurança

Antes de continuar, leia por completo (caminhos a partir da raiz do projeto):

1. `dev-standards/04-security/security-checklist.md`
2. `dev-standards/04-security/supply-chain.md`
3. `dev-standards/04-security/threat-model-template.md` (features sensíveis)
4. `dev-standards/04-security/ai-agent-security.md`

Decisões específicas do projeto em `STACK.md`, `AGENTS.md` e `docs/adr/` têm prioridade sobre esses arquivos.

## Regras que não podem ser esquecidas

- Negar por padrão e falhar fechado.
- Dependência nova: verificar no registro oficial e pedir aprovação.
- Feature sensível: threat model STRIDE leve antes de implementar.

## Ao terminar

Rode o gate de verificação de `dev-standards/AI-GUIDELINES.md` (seção 3) e mostre a saída real.
