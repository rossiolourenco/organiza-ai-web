---
description: Delega ao subagente testador a ampliação de testes. Uso /testar <ID-parte>
agent: testador
subagent: true
---

Alvo: **$ARGUMENTS**

Analise o código alterado (`git diff`) e a spec em `docs/specs/`. Amplie os testes com foco em:
- cada critério de aceite desta sub-tarefa;
- regras RN-xxx (ID no nome do teste);
- limites de valores e datas;
- isolamento entre espaços com Testcontainers (código e RLS), idempotência e concorrência quando houver escrita financeira;
- contrato JSON (`valorCentavos`, `moeda`, `code`, `message`);
- teste baseado em propriedades para cálculos.

Rode os testes e reporte cenários, resultados e bugs (sem corrigir código de produção). Gate: `bash scripts/verify-premium.sh` (ou o modo da camada: `--backend`, `--frontend`, `--postgres`).
