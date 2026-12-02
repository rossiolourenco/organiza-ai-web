# Trechos de Nginx versionados — Organiza Aí 4.0

> Tarefa **F1-T13-web** (DD-07/DD-08, `docs/financas/DECISOES-DONO.md`). Runbook completo:
> `docs/financas/CSP-E-NGINX.md`. Verificação automatizada: `cd frontend && npm run build && npm run build:verificar-csp`.

Estes arquivos são a **fonte versionada** dos trechos aplicados no Nginx da VM. O dono aplica na janela de
deploy (`docs/DEPLOY-VM-NGINX.md`); o executor não altera `/etc/nginx`, não roda `nginx` e não faz deploy.

| Arquivo | Contexto no Nginx | Para que serve |
|---|---|---|
| `csp-spa-bloqueio.conf` | `server` (junto dos outros `add_header`) | CSP da SPA em **modo de bloqueio** — produção (DD-08) |
| `csp-spa-report-only.conf` | `server` (junto dos outros `add_header`) | CSP da SPA em **`Content-Security-Policy-Report-Only`** — ensaio (DD-08) |
| `financas-log-sem-query.conf` | `http` (onde ficam os `log_format`) | `log_format financas_sem_query` sem query string (DD-07/R21) |
| `financas-location-sem-query.conf` | `server` (vhost) | `location ^~ /api/financas/` usando o formato acima (DD-07/R21) |

## Regras de aplicação

1. **CSP:** use **um** dos arquivos de CSP. No ensaio, `csp-spa-report-only.conf` (a política não bloqueia e as
   violações aparecem no console do navegador). Em produção, `csp-spa-bloqueio.conf`. Nunca os dois juntos.
2. **`add_header` no `server`, não no `location`:** no Nginx, um `location` que declara qualquer `add_header`
   deixa de herdar os `add_header` do `server` — a CSP dentro de um `location` faria o vhost perder HSTS,
   `nosniff`, `Referrer-Policy` e `Permissions-Policy` naquele location. Cole a linha no bloco `server`, ao lado
   dos outros headers. **Atenção:** um `server` com `add_header` também deixa de herdar os do `http`; se os outros
   headers estiverem lá, repita-os no `server` e valide os cinco com `curl -sI` (runbook §4).
3. **`log_format` no `http`:** o `log_format` não é aceito dentro de `server`/`location`. O `location ^~` de
   `/api/financas/` tem precedência sobre o `location /api/` do guia e sobre os `location ~` (regex) do vhost —
   confira com `nginx -T | grep 'location ~'` antes de aplicar. O `proxy_pass` **sem URI** mantém o caminho e a
   query string que vão ao backend; só o **access log** deixa de registrar a query (o `error.log` ainda pode
   registrar a linha em 5xx/timeout — residual da P6, ver runbook §5/§7).
4. **Validação:** `nginx -t` e `systemctl reload nginx` (dono, na janela). A verificação estática do
   repositório (`npm run build:verificar-csp`) confere o texto dos trechos e o build de produção sob a política; ela **não**
   substitui `nginx -t` nem a aplicação real.
