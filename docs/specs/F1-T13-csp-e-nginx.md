# Spec F1-T13: CSP da SPA versionada e testada + trechos de Nginx (DD-07, DD-08)

> Modelo `docs/specs/_TEMPLATE.md`, no nível das specs da F1. Decisões do dono: **DD-07** (P6 — `?texto=` no
> `access.log`) e **DD-08** (P8 — CSP da SPA) em `docs/financas/DECISOES-DONO.md`. Dívidas **P6/P8** do
> `docs/financas/CHECKLIST-RELEASE-4.0.md` §7. Decisões do executor: D328–D333 em `docs/auto/DECISOES-F1.md`.

- **Status:** Aprovada (modo autônomo, 2026-12-02) · parte `-web` entregue (§12)
- **Data:** 2026-12-02 · **Responsável:** dono do produto (aprovada pelo executor no modo autônomo)
- **Tarefa:** F1-T13 · **Fase:** 1 · **Prioridade:** P6/P8 (antes de ligar a flag em produção; aplicação na janela
  de deploy) · **Release:** 4.0.0
- **Requisitos:** RNF de segurança (§6.5 do `THREAT-MODEL.md`) · **Decisões do dono:** DD-07, DD-08 · **Regras:**
  nenhuma RN de negócio · **ADRs:** 0002 (módulo), 0007 (Problem Details — só leitura), 0011 (seletor/módulo) — não
  há ADR novo
- **Sub-tarefas:** `F1-T13-web` (organiza-ai-web). **API e Mobile não se aplicam** (a API já responde
  `Content-Security-Policy: default-src 'none'; frame-ancestors 'none'` desde a F0-T02; o app não usa Nginx).
- **Depende de:** F1-T12 (entregue), do build de produção do Angular (F0-T04/F1-T01-web) e da janela de deploy da
  F1-T14/F1-T15.

## 1. Problema e objetivo

A DD-08 decidiu que a **CSP da SPA entra antes de ligar a flag de Finanças em produção**, adequada ao Angular
(scripts só do próprio domínio, `connect-src` só da API, `frame-ancestors 'none'`, `object-src 'none'`,
`base-uri 'self'`), testada com build de produção, em **report-only no ensaio** e **bloqueio no deploy**. A DD-07
decidiu que o Nginx grava **só o caminho, sem query string, nas rotas `/api/financas/`**, para o texto da busca
(`?texto=`, risco aceito R21/D204) não ir ao `access.log`.

Hoje a CSP da SPA **não está versionada** — o guia de Nginx só a cita, e o §6.5 do `THREAT-MODEL.md` diz
expressamente que ela "não conta como mitigação ativa até existir e ser testada". Não há teste que prove que o
build de produção funciona sob a política, e não existe trecho versionado do `log_format` sem query. Sem esta
tarefa, o P8 e o P6 não podem ser assinados no release e o `?texto=` continua indo ao log.

**Sucesso:** o dono cola **um** include versionado no `server` do ensaio (report-only) e **um** no de produção
(bloqueio), cola o `log_format` no `http` e o `location` no `server`, valida com `nginx -t` e prova no console que
não há violação; o repositório tem um teste repetível que confere os trechos e **abre o build de produção real no
Chrome sob a política de bloqueio**.

## 2. Usuários e cenários

O **dono/infraestrutura** aplica os trechos na janela de deploy (§4/§5 do runbook). O **desenvolvedor** roda
`cd frontend && npm run build && npm run build:verificar-csp` e vê 79 verificações verdes; se alguém enfraquecer a
política (diretiva extra/repetida, `script-src-elem`, `unsafe-eval`, host externo, header comentado) ou voltar a
query ao log, o comando falha. O **revisor** audita o texto versionado e o runbook sem precisar de acesso à VM. O
**QA** navega o ensaio com report-only e confere o console.

## 3. Requisitos funcionais

| ID | Requisito | Prioridade |
|---|---|---|
| RF-T13.1 | A CSP da SPA é versionada em `docs/deploy/nginx/csp-spa-bloqueio.conf` (produção) e `csp-spa-report-only.conf` (ensaio), com **a mesma política** e só o header diferente | Must |
| RF-T13.2 | A política contém **exatamente** as 12 diretivas `default-src 'self'`, `script-src 'self'`, `style-src 'self' 'unsafe-inline'`, `img-src 'self'`, `font-src 'self'`, `connect-src 'self'`, `media-src 'none'`, `object-src 'none'`, `frame-src 'none'`, `frame-ancestors 'none'`, `base-uri 'self'` e `form-action 'self'`; diretiva extra (`script-src-elem`/`script-src-attr`) ou repetida reprova; `unsafe-inline` só em `style-src`; não usa `*`, host externo, `report-uri`/`report-to`, `unsafe-eval` nem `data:`/`blob:` em `script-src`; cada arquivo tem **um único header CSP ativo** (linha comentada não conta) | Must |
| RF-T13.3 | O teste **abre o build de produção** (`frontend/dist/frontend/browser`) no Chrome headless servido com a política de bloqueio e prova que o login renderiza; um **controle negativo** (`default-src 'none'`) prova que o mesmo teste detectaria o bloqueio; o report-only não bloqueia | Must |
| RF-T13.4 | O teste confere que o build não tem `<script>`/`<style>`/handler inline, só referências relativas, CSS sem `@import`/URL externa/`data:` e `angular.json` com `inlineCritical: false` | Must |
| RF-T13.5 | O Nginx grava **só o caminho, sem query string, no access log de `/api/financas/`**: `log_format financas_sem_query` sem `$request`/`$request_uri`/`$args`/`$query_string`, com `$uri`, usado por um `location ^~ /api/financas/` versionado (sem o `^~` reprova); o residual do `error.log` em 5xx/timeout é registrado e aceito pela P6 | Must |
| RF-T13.6 | O `location ^~` de `/api/financas/` mantém o contrato da API: `proxy_pass` para o loopback **sem URI** (caminho + query chegam ao backend), os mesmos headers de proxy e `proxy_read_timeout` do `/api/` do guia, sem `rewrite` e sem `add_header` | Must |
| RF-T13.7 | Os trechos e a verificação são documentados (`docs/deploy/nginx/README.md`, `docs/financas/CSP-E-NGINX.md`) e o guia de deploy aponta para eles | Must |
| RF-T13.8 | O teste reprova sem Chrome (não pode ser "pulado" em silêncio), ignora linhas comentadas nos extratores e não tem dependência nova; roda como `npm run build:verificar-csp` no `frontend` | Must |

## 4. Regras e restrições

- **DD-08 (literal):** CSP antes de ligar a flag; scripts só do próprio domínio; `connect-src` só da API;
  `frame-ancestors 'none'`; `object-src 'none'`; `base-uri 'self'`; **report-only no ensaio e bloqueio no deploy**.
- **DD-07 (literal):** Nginx grava só o caminho, **sem query string**, nas rotas `/api/financas/`, com
  `log_format` dedicado; **sem mudança de código/contrato**. O dono aplicará na janela. A decisão cobre o **access
  log**; o `error.log` em 5xx/timeout/499 ainda registra a linha com a query (residual registrado na P6 — suprimir
  exigiria perder o detalhe do erro de upstream).
- **Mesma origem:** no deploy a SPA e a API são o mesmo host (`/api` proxied), então `connect-src 'self'` é "só da
  API"; não há chamada a terceiro no app (verificado no build).
- **`style-src 'unsafe-inline'`:** necessário para os estilos de componente que o Angular injeta em runtime; **não**
  habilita script (`script-src 'self'`). Nonce/hash exigiria reescrever o HTML na borda; o CLI 19.2 do projeto não
  tem `autoCsp`.
- **`add_header` no `server`:** um `location` que declara `add_header` deixa de herdar os do `server` (Nginx);
  colocar a CSP num `location` derrubaria HSTS/nosniff/frame/Referrer/Permissions naquele location. O teste reprova
  `add_header` no `location`. Um `server` com `add_header` também deixa de herdar os do `http` — os cinco headers
  precisam estar no mesmo nível da CSP e são validados no `curl -sI` (§4 do runbook).
- **`log_format` no `http`:** o Nginx não aceita `log_format` em `server`/`location`; por isso são **dois** arquivos.
- **`location ^~`:** o modificador garante precedência sobre qualquer `location ~` (regex) do vhost real; sem ele,
  um regex poderia tratar `/api/financas/` sem o log dedicado. O pré-requisito `nginx -T | grep 'location ~'` está
  no runbook §3.
- **Extratores:** os scripts de verificação ancoram `^add_header`/`^log_format`/`^location` e ignoram `#` — uma
  diretiva comentada não pode passar como ativa (teste próprio).
- **Sem coletor de relatórios:** não há endpoint/serviço novo; o ensaio valida pelo console do navegador.
- **Sem dependência nova e sem mudança de produção:** só Node ≥ 18 e o Chrome que o Karma já exige; nenhum bundle,
  contrato, backend, banco ou migration. `frontend/package.json` ganha apenas o script.
- **Gate intacto:** a verificação **não** entra no `verify-premium.sh` — mudança de gate é decisão do dono
  (critério de escalonamento do modo autônomo).
- **Aplicação no host é do dono:** nenhum comando de Nginx, deploy ou alteração de `/etc` pelo agente.

## 5. Fora de escopo

- Aplicar os trechos no Nginx, `nginx -t`, `reload`, medir no ensaio e assinar P6/P8 (dono, janela de deploy).
- Coletor de relatórios de CSP (`report-uri`/`report-to` + endpoint/serviço) — exigiria infraestrutura nova.
- Nonce/hash de estilo (`autoCsp`/borda) e migração do token para cookie `HttpOnly` (DD-09 — pós-4.0).
- Mudar a busca para POST ou qualquer contrato da API.
- Nginx do Admin/mobile: a política é a do vhost da SPA; o app não usa Nginx.
- Entrar no gate/CI (decisão do dono) e testes com Playwright/Cypress (dependência nova).

## 6. Critérios de aceite

- [x] **CA1** — os dois arquivos de CSP existem, têm o header correto e **a mesma política** (verificado).
- [x] **CA2** — as diretivas são **exatamente** as 12 exigidas, sem extra (`script-src-elem`/`script-src-attr`) nem
  repetida; `unsafe-inline` só em `style-src`, `unsafe-eval` em lugar nenhum; sem `*`/host externo; um header CSP
  ativo por arquivo (comentado não conta) (verificado).
- [x] **CA3** — o build de produção abre **e renderiza o login** com a política de bloqueio servida como header;
  o controle negativo `default-src 'none'` **não** renderiza; o report-only renderiza (verificado no Chrome 158).
- [x] **CA4** — o build não tem script/estilo/handler inline, só referências relativas, CSS sem origem externa e
  `inlineCritical: false` (verificado).
- [x] **CA5** — `log_format` versionado sem query (`$uri`, sem `$request`/`$request_uri`/`$args`/`$query_string`);
  `location ^~ /api/financas/` usa o formato, mantém `proxy_pass` sem URI, headers de proxy e timeout; sem `^~`
  reprova (verificado).
- [x] **CA6** — o teste falha na ausência do build e na ausência de Chrome, sem dependência nova (provado por
  execução; a ausência de Chrome é erro, não skip).
- [x] **CA-limite** — mutação: `script-src 'none'` → políticas divergem e o runtime bloqueia; `$args` no
  `log_format`; `script-src-elem 'unsafe-inline'` + `default-src` repetida (extra, repetida, `unsafe-inline` fora de
  `style-src` e runtime bloqueando); header CSP **comentado** (não conta); `location` **sem `^~`** — todas
  reprovadas numa execução (7 falhas) e revertidas.
- [x] **CA-tarefas** — nenhum arquivo de Tarefas/Admin/backend/migration tocado; `docs/DEPLOY-VM-NGINX.md` só ganhou
  referências; o gate full rodou verde (§12).
- **CA-dono** (não concluído por desenho) — aplicar report-only no ensaio, conferir console sem violação, aplicar
  bloqueio em produção, validar o log sem query **e o residual do `error.log`** (P6) e os cinco headers de segurança,
  e registrar em P6/P8 do checklist. **Dono: infraestrutura/produto.**

## 7. Requisitos não-funcionais

- **Segurança:** reduz o vetor de XSS (R1/W1) e clickjacking (W2) com defesa em profundidade; o **access log**
  deixa de registrar texto de busca (R21), com o residual do `error.log` em falhas registrado e aceito pela P6
  (suprimir custaria o detalhe do erro de upstream). Não elimina W9 (extensão/malware) nem substitui a DD-09.
- **Operação:** trechos de texto versionados, sem dependência; rollback = remover a linha de CSP e recarregar.
- **Privacidade:** nenhum dado novo coletado; o `financas-access.log` e o residual do `error.log` ficam na VM
  (P12 já aceito).
- **Compatibilidade:** nenhum contrato/HTML/bundle alterado; a API responde igual (query preservada).

## 8. Contrato da API

Não se aplica: a tarefa não cria/altera rota, DTO, erro ou header da API. A API continua respondendo
`Content-Security-Policy: default-src 'none'; frame-ancestors 'none'` (F0-T02) e recebe as mesmas requisições.

## 9. Impacto por camada

- **API:** nenhum arquivo. **Banco:** nenhum. **Mobile:** nenhum.
- **Web:** `frontend/package.json` (script `build:verificar-csp`); `scripts/verificar-csp-financas.mjs` (novo);
  `docs/deploy/nginx/*` (4 trechos novos + README); `docs/financas/CSP-E-NGINX.md` (novo); `docs/DEPLOY-VM-NGINX.md`
  (§4/§7); docs de processo/tarefa (spec, roadmap, PROGRESS, checklist, threat model, decisões).
- **Skills:** `ds-devops` (Nginx), `ds-security`, `ds-testing`; `organiza-financas-web` (contexto do módulo).
- **Threat model:** sim — §4/§6/§9 e R1/R21/W1/W2 passam a apontar o artefato versionado.

## 10. Testes esperados

| Cenário | Camada | Tipo | Regra |
|---|---|---|---|
| Política versionada idêntica e completa (bloqueio × report-only) | scripts (Node) | estático | DD-08/RF-T13.1/2 |
| Conjunto exato de diretivas, sem extra/repetida/`script-src-elem`/`script-src-attr`; `unsafe-inline` só em `style-src` | scripts (Node) | estático | RF-T13.2 |
| Extratores ignoram comentários; um header CSP ativo por arquivo | scripts (Node) | estático | RF-T13.2/8 |
| `log_format` sem query e `location ^~` com o contrato | scripts (Node) | estático | DD-07/RF-T13.5/6 |
| Build de produção sem inline/origem externa | scripts (Node) | estático | RF-T13.4 |
| SPA renderiza sob a política de bloqueio | Chrome headless | runtime | DD-08/CA3 |
| `default-src 'none'` bloqueia (controle negativo) / report-only não bloqueia | Chrome headless | runtime | CA3 |
| Mutação (`script-src 'none'`, `$args`, diretiva extra/repetida, header comentado, `location` sem `^~`) reprova | scripts (Node) | regressão | CA-limite |

## 11. Questões em aberto

Nenhuma: DD-07 e DD-08 respondem o que decidir. O que depende de humano está no **CA-dono** (§6) — aplicação e
assinatura no checklist, com o agente proibido de tocar `/etc/nginx`/deploy.

## 12. Entrega (`F1-T13-web`, 2026-12-02)

- **Arquivos:** `docs/deploy/nginx/{csp-spa-bloqueio,csp-spa-report-only,financas-log-sem-query,financas-location-sem-query}.conf`
  + `README.md`; `docs/financas/CSP-E-NGINX.md`; `scripts/verificar-csp-financas.mjs`;
  `frontend/package.json` (`build:verificar-csp`); `docs/DEPLOY-VM-NGINX.md` §4/§7; docs de processo.
- **Evidência:** `cd frontend && npm run build` (WARNING de budget já conhecido, `663,35 kB`) e
  `cd frontend && npm run build:verificar-csp` → **79 verificações, 0 falhas** (2026-12-02, Chrome 158.0.8127.107),
  incluindo os quatro cenários de runtime (sem CSP, bloqueio, report-only, controle negativo) e a prova por mutação:
  `script-src 'none'` (políticas divergem + runtime bloqueia), `$args` no `log_format`, `script-src-elem
  'unsafe-inline'` + `default-src` repetida (extra/repetida/`unsafe-inline` fora de `style-src` + runtime bloqueia),
  header CSP comentado (não conta) e `location` sem `^~` — **7 falhas** na execução de mutação, revertidas e verdes.
- **Decisões:** D328–D340 em `docs/auto/DECISOES-F1.md` (D328–D333 na entrega; D334–D340 na rodada 1).
- **Pendências:** aplicação no ensaio/produção e assinatura P6/P8 são do dono (§6, CA-dono); o teste não entra no
  gate por decisão de escopo (D331). Nenhuma parte `-api`/`-mobile`; **F1-T13 fica ✅** no roadmap.
