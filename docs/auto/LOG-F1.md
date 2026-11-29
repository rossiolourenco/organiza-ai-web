# Log da fase F1 (modo autônomo — Desktop)

> Uma linha por sub-tarefa concluída neste repositório, na ordem de execução.
> `gate` = `bash scripts/verify-premium.sh` rodado pelo orquestrador depois do commit da parte.
> **Limitação do ambiente:** o gate `--postgres` não roda nesta sessão do Desktop (o Ryuk do Testcontainers
> não consegue montar o socket do Colima: `mkdir .../docker.sock: operation not supported`, e a variável
> `TESTCONTAINERS_RYUK_DISABLED=true` não pode ser exportada no shell do agente). Toda parte que toca banco
> fica com a paridade PostgreSQL **pendente de verificação no CI** (job `web-postgres`) antes do merge da fase.

| Parte | Risco | Commits | Gate | Revisores | Veredito |
|---|---|---|---|---|---|
| F1-T01-api | sim (dinheiro, migration/RLS, contrato de API, segurança/rate limit) | `3ce3ab9` feat(financas): entrega CRUD de contas com auditoria e rate limit · `f645a5d` feat(financas): expõe Location e Retry-After no CORS · `aa32eb3`/`d67b671`/`801985f` docs · `4c9235e` docs: V008/V009 antes do jar 4.0 · `bb89843` fix: centavos inteiros e nome/ícone · `32d19c6` fix: exclusão concorrente 409 · `febd61d` feat: moeda no PUT e testes de contrato · `f9b1cde` docs: status/CAs PG/decisões · `8a4b997` docs: role e grants antes das migrations · `b7439c8` docs: 409 no DELETE da spec · `45b10ce` fix: data 0001–9999, nome NFC e erro do serviço · `9dc7608` test: centavos/data/nome/PUT · `adfe6d0` docs: contagem e decisões da rodada 2 | **gate do orquestrador** `bash scripts/verify-premium.sh` ✅ full (backend **259 H2**, 0 falhas/erros/skips + frontend/Admin verdes) · `--postgres` ❌ por ambiente (**34 ignorados**: 27 de `PostgresIntegrationTests` + 7 da base RLS; rodar `bash scripts/verify-premium.sh --postgres` no CI/Docker — job `web-postgres`; CA11/CA12 pendentes) | `reviewer` 2 rodadas (1ª APROVADO COM RESSALVAS com achado alto de evidência PG e médios de runbook/centavos/DELETE; 2ª confirmou os 8 achados resolvidos e deixou R1–R4, corrigidos na rodada 2 de correções; verificação final do orquestrador nos docs/testes) + `security-auditor` 2 rodadas (**SEM ACHADO BLOQUEANTE/ALTO**; médio de retenção de PII segue com a F1-T03/DD-03; baixos de XFF/rate limit por instância/payload registrados) | Concluída (API). `F1-T01-web`/`-mobile` pendentes; `--postgres` é condição de merge no CI |
