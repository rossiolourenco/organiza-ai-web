---
name: ds-financial
description: "Use sempre que a tarefa envolver dinheiro, saldos, lançamentos, parcelas, juros, rateio, transferências ou importação de extratos (OFX/CSV)."
---

# Domínio financeiro

Antes de continuar, leia por completo (caminhos a partir da raiz do projeto):

1. `dev-standards/02-database/financial-domain.md`

Decisões específicas do projeto em `STACK.md`, `AGENTS.md` e `docs/adr/` têm prioridade sobre esses arquivos.

## Regras que não podem ser esquecidas

- Nunca float para dinheiro (banco, código, JSON, front-end); moeda junto do valor.
- Lançamento confirmado é imutável: correção por estorno.
- Operações e importações idempotentes; concorrência controlada no saldo.
- Arredondamento centralizado; soma das parcelas = total, com teste.

## Ao terminar

Rode o gate de verificação de `dev-standards/AI-GUIDELINES.md` (seção 3) e mostre a saída real.
