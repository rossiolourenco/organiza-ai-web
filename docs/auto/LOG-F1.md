# Log da fase F1 (modo autônomo — Desktop)

> Uma linha por sub-tarefa concluída neste repositório, na ordem de execução.
> `gate` = `bash scripts/verify-premium.sh` rodado pelo orquestrador depois do commit da parte.
> **Limitação do ambiente:** o gate `--postgres` não roda nesta sessão do Desktop (o Ryuk do Testcontainers
> não consegue montar o socket do Colima: `mkdir .../docker.sock: operation not supported`, e a variável
> `TESTCONTAINERS_RYUK_DISABLED=true` não pode ser exportada no shell do agente). Toda parte que toca banco
> fica com a paridade PostgreSQL **pendente de verificação no CI** (job `web-postgres`) antes do merge da fase.

| Parte | Risco | Commits | Gate | Revisores | Veredito |
|---|---|---|---|---|---|
| F1-T01-api | sim (dinheiro, migration/RLS, contrato de API, segurança/rate limit) | `3ce3ab9` feat(financas): entrega CRUD de contas com auditoria e rate limit · `f645a5d` feat(financas): expõe Location e Retry-After no CORS · `4c9235e` docs(financas): aplica V008/V009 antes do jar 4.0 · `bb89843` fix(financas): exige centavos inteiros e valida nome/icone · `32d19c6` fix(financas): trata exclusao concorrente como 409 · `febd61d` feat(financas): valida moeda no PUT e amplia testes de contrato · `8a4b997` docs(financas): cria role e grants antes das migrations financeiras · `b7439c8` docs(financas): registra 409 na exclusao concorrente da spec · `45b10ce` fix(financas): valida data, reforca nome e padroniza erro do servico · `9dc7608` test(financas): cobre centavos invalidos, data, nome e isolamento no PUT · `aa32eb3`/`d67b671`/`801985f` docs | `--backend` ✅ (**259 testes H2**, 0 falhas; 4 novos na rodada 2) · `--frontend` ✅ (sem mudança no web; suíte existente verde) · `--postgres` ❌ por ambiente (27 testes ignorados; rodar `bash scripts/verify-premium.sh --postgres` no CI/Docker — job `web-postgres`; CA11/CA12 pendentes) | `reviewer` + `security-auditor` (rodada 1: APROVADO COM RESSALVAS/SEM ACHADO BLOQUEANTE; rodada 2 corrigiu ordem de deploy/grants, 409 do DELETE na spec, faixa da data, casos de centavos/PUT e nome com invisíveis/NFC) | Concluída (API, correções das rodadas 1 e 2). `F1-T01-web`/`-mobile` pendentes |
