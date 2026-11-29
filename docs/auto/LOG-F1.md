# Log da fase F1 (modo autônomo — Desktop)

> Uma linha por sub-tarefa concluída neste repositório, na ordem de execução.
> `gate` = `bash scripts/verify-premium.sh` rodado pelo orquestrador depois do commit da parte.
> **Limitação do ambiente:** o gate `--postgres` não roda nesta sessão do Desktop (o Ryuk do Testcontainers
> não consegue montar o socket do Colima: `mkdir .../docker.sock: operation not supported`, e a variável
> `TESTCONTAINERS_RYUK_DISABLED=true` não pode ser exportada no shell do agente). Toda parte que toca banco
> fica com a paridade PostgreSQL **pendente de verificação no CI** (job `web-postgres`) antes do merge da fase.

| Parte | Risco | Commits | Gate | Revisores | Veredito |
|---|---|---|---|---|---|
| F1-T01-api | sim (dinheiro, migration/RLS, contrato de API, segurança/rate limit) | `3ce3ab9` feat(financas): entrega CRUD de contas com auditoria e rate limit · `f645a5d` feat(financas): expõe Location e Retry-After no CORS · `4c9235e` docs(financas): aplica V008/V009 antes do jar 4.0 · `bb89843` fix(financas): exige centavos inteiros e valida nome/icone · `32d19c6` fix(financas): trata exclusao concorrente como 409 · `febd61d` feat(financas): valida moeda no PUT e amplia testes de contrato · `aa32eb3`/`d67b671`/`801985f` docs | `--backend` ✅ (255 testes H2, 0 falhas; 14 novos na rodada 1) · `--frontend` ✅ (sem mudança no web; suíte existente verde) · `--postgres` ❌ por ambiente (27 testes ignorados; rodar `bash scripts/verify-premium.sh --postgres` no CI/Docker — job `web-postgres`; CA11/CA12 pendentes) | `reviewer` + `security-auditor` (rodada 1: ordem de deploy, centavos fracionários, DELETE 500, PUT/moeda, docs, testes e espelho H2; correções aplicadas) | Concluída (API, correções da rodada 1). `F1-T01-web`/`-mobile` pendentes |
