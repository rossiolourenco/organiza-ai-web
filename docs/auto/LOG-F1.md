# Log da fase F1 (modo autônomo — Desktop)

> Uma linha por sub-tarefa concluída neste repositório, na ordem de execução.
> `gate` = `bash scripts/verify-premium.sh` rodado pelo orquestrador depois do commit da parte.
> **Limitação do ambiente:** o gate `--postgres` não roda nesta sessão do Desktop (o Ryuk do Testcontainers
> não consegue montar o socket do Colima: `mkdir .../docker.sock: operation not supported`, e a variável
> `TESTCONTAINERS_RYUK_DISABLED=true` não pode ser exportada no shell do agente). Toda parte que toca banco
> fica com a paridade PostgreSQL **pendente de verificação no CI** (job `web-postgres`) antes do merge da fase.

| Parte | Risco | Commits | Gate | Revisores | Veredito |
|---|---|---|---|---|---|
| F1-T01-api | sim (dinheiro, migration/RLS, contrato de API, segurança/rate limit) | `3ce3ab9` feat(financas): entrega CRUD de contas com auditoria e rate limit · `f645a5d` feat(financas): expõe Location e Retry-After no CORS · `aa32eb3` docs(financas): registra a F1-T01-api e atualiza o threat model | `--backend` ✅ (241 testes H2, 0 falhas; 32 novos) · `--frontend` ✅ (sem mudança no web; suíte existente verde) · `--postgres` ❌ por ambiente (27 testes ignorados — **RLS/cascade/`ddl-auto=validate` da V009 pendentes no CI**) | `reviewer` + `security-auditor` chamados pelo orquestrador após a entrega | Concluída (API). `F1-T01-web`/`-mobile` pendentes |
