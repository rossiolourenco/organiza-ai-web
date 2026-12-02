# CSP da SPA e access log sem query — F1-T13-web (DD-07/DD-08)

> Tarefa **F1-T13-web** da Fase 1 (`docs/financas/ROADMAP-4.0.md`). Decisões do dono: **DD-07** (P6 — `?texto=` no
> `access.log`) e **DD-08** (P8 — CSP da SPA) em `docs/financas/DECISOES-DONO.md`. Dívidas **P6/P8** do
> `docs/financas/CHECKLIST-RELEASE-4.0.md` §7. Trechos versionados: `docs/deploy/nginx/` (README com os contextos de
> cada arquivo). Verificação: `scripts/verificar-csp-financas.mjs`.

## 1. O que foi entregue

| Artefato | Onde | Para que serve |
|---|---|---|
| `csp-spa-bloqueio.conf` | `docs/deploy/nginx/` | `Content-Security-Policy` (modo de bloqueio) da SPA — **produção** |
| `csp-spa-report-only.conf` | `docs/deploy/nginx/` | A **mesma** política em `Content-Security-Policy-Report-Only` — **ensaio** |
| `financas-log-sem-query.conf` | `docs/deploy/nginx/` | `log_format financas_sem_query` sem query string (contexto `http`) |
| `financas-location-sem-query.conf` | `docs/deploy/nginx/` | `location ^~ /api/financas/` com esse formato (contexto `server`) |
| `scripts/verificar-csp-financas.mjs` | `scripts/` | Verificação estática dos trechos + build de produção + SPA rodando sob a política (Chrome headless) |
| `build:verificar-csp` | `frontend/package.json` | Atalho para a verificação (`cd frontend && npm run build && npm run build:verificar-csp`) |
| `docs/DEPLOY-VM-NGINX.md` §4/§7 | `docs/` | Aponta os trechos e o novo arquivo de log |

**Aplicar no Nginx e validar com `nginx -t`/`reload` é do dono, na janela de deploy.** O executor não altera
`/etc/nginx`, não roda `nginx` e não faz deploy. Nenhuma dependência nova, nenhuma migration e nenhuma mudança de
código de produção: o frontend só ganhou um script de verificação.

## 2. Política da CSP (DD-08)

```
default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self'; font-src 'self';
connect-src 'self'; media-src 'none'; object-src 'none'; frame-src 'none'; frame-ancestors 'none';
base-uri 'self'; form-action 'self'
```

| Diretiva | Por que esse valor |
|---|---|
| `default-src 'self'` | Padrão fechado: todo recurso não listado só da própria origem |
| `script-src 'self'` | **Exigência da DD-08** ("scripts só do próprio domínio"): o build Angular emite só `<script src>` externo; sem `unsafe-inline`/`unsafe-eval`/`data:`/`blob:` e sem host externo |
| `style-src 'self' 'unsafe-inline'` | Estilos globais vêm de `styles-*.css`; o Angular injeta os estilos **de componente** em elementos `<style>` em runtime, o que exige `unsafe-inline` nesta diretiva. Não habilita script — o `script-src` continua `'self'`. Nonce/hash por request exigiria reescrever o HTML na borda (não é o desenho atual; o CLI 19.2 do projeto não tem `autoCsp`) |
| `img-src 'self'` | Só o `favicon.ico` é carregado; o build não usa `data:`/imagem externa (o verificador reprova se aparecer) |
| `font-src 'self'` | Sem Google Fonts/`@font-face` externo — o app usa fontes do sistema |
| `connect-src 'self'` | **"connect-src só da API" (DD-08)**: no deploy a SPA e a API são a **mesma origem** (`/api` proxied pelo Nginx), então `'self'` já restringe a API; não há chamada a terceiros |
| `media-src 'none'`, `object-src 'none'`, `frame-src 'none'` | O app não toca mídia, plugins/Flash e iframes; `object-src 'none'` é exigência da DD-08 |
| `frame-ancestors 'none'` | **Exigência da DD-08** (clickjacking). Complementa o `X-Frame-Options: DENY` já documentado |
| `base-uri 'self'` | **Exigência da DD-08**; impede que uma injeção mude a base dos links relativos |
| `form-action 'self'` | Formulários do app não fazem submit nativo para fora; impede exfiltração por formulário |

Sem `report-uri`/`report-to`: **não há coletor de relatórios nesta fase**. No ensaio (report-only), as violações
aparecem no **console do navegador** — é essa a evidência manual. Um coletor (endpoint + serviço) seria dependência
/ infraestrutura nova e não foi introduzido.

## 3. Onde colocar (e a armadilha do `add_header`)

1. **CSP no bloco `server`**, junto das linhas `add_header` de HSTS/nosniff/`X-Frame-Options`/`Referrer-Policy`/
   `Permissions-Policy`. **Não** dentro de `location`: no Nginx, um `location` que declara qualquer `add_header`
   deixa de herdar os `add_header` do `server` — a CSP num `location` faria o vhost perder os outros headers de
   segurança ali. O verificador reprova `add_header` dentro do `location` de `/api/financas/`.
   **Atenção à herança `http` → `server`:** um `server` que declara **qualquer** `add_header` deixa de herdar os
   `add_header` do bloco `http`. Se HSTS/nosniff/`X-Frame-Options`/`Referrer-Policy`/`Permissions-Policy` estiverem
   no `http`, repita-os no `server` junto da CSP (ou mantenha todos no `http` e inclua a CSP lá) — e **valide os
   cinco headers** depois do `reload` (§4).
2. **`log_format` no contexto `http`** (`financas-log-sem-query.conf`); o `location ^~ /api/financas/` vai no
   `server` (`financas-location-sem-query.conf`). Os dois arquivos existem separados justamente por causa do
   contexto — juntá-los num include só faria o `nginx -t` falhar. O `^~` garante que o location **não** seja
   avaliado por um `location ~` (regex) do vhost real: antes de aplicar, confira os regex existentes com
   `nginx -T | grep 'location ~'` (nenhum pode capturar `/api/financas/`).
3. **Um CSP por ambiente:** `csp-spa-report-only.conf` no ensaio, `csp-spa-bloqueio.conf` em produção. Nunca os
   dois juntos (seriam dois headers).

O `location ^~ /api/financas/` vence o `location /api/` do guia e qualquer regex do vhost: as chamadas continuam
chegando ao backend **com a query intacta** (`proxy_pass` sem URI preserva caminho + query) e só o **access log**
deixa de registrar a query. As demais rotas da API seguem no `access.log` padrão. `/api/financas` (sem a barra
final) não casa o location e fica no log padrão — não existe rota nesse caminho hoje.

**Nota sobre a API:** o `AutorizacaoFilter` já responde `Content-Security-Policy: default-src 'none';
frame-ancestors 'none'` em `/api/**` (F0-T02). Se o `location /api/` do vhost não declarar `add_header`, a política
da SPA também é herdada nas respostas da API — são dois headers, o do filtro é mais restritivo e o efeito é nulo
(JSON não executa script). Se o location da API declarar `add_header` próprio (ex.: `Cache-Control`), ele não herda
a CSP do `server` e continua só com a do filtro.

## 4. Janela: ensaio (report-only) → produção (bloqueio)

**Ensaio** (antes de ligar a flag em produção — DD-08):

1. Inclua `csp-spa-report-only.conf` no `server` do vhost do ensaio, `nginx -t`, `systemctl reload nginx`.
2. Abra a SPA no ensaio com a flag de Finanças ligada, navegue pelas telas financeiras (contas, categorias,
   lançamentos, resumo, contas/planejamento de Tarefas) e confira o console: **nenhuma violação** de CSP.
3. Confirme o header: `curl -sI https://<ensaio>/ | grep -i content-security-policy` deve mostrar
   `Content-Security-Policy-Report-Only`; confira também os demais headers de segurança (passo 6).
4. Registre a evidência no `CHECKLIST-RELEASE-4.0.md` §7/P8 (data, navegador, resultado).

**Produção** (na janela de deploy):

5. Troque o include pelo `csp-spa-bloqueio.conf`; `nginx -t`; `systemctl reload nginx`.
6. `curl -sI https://organizaai.evox.net.br/` deve mostrar `Content-Security-Policy` (sem `-Report-Only`) **e os
   demais headers de segurança**. Como um `server` com `add_header` não herda os do `http`, confira os cinco de uma
   vez:

   ```bash
   curl -sI https://organizaai.evox.net.br/ | grep -iE \
     '^(content-security-policy|strict-transport-security|x-content-type-options|referrer-policy|permissions-policy):'
   ```

   Devem aparecer HSTS (`max-age`), `X-Content-Type-Options: nosniff`, `Referrer-Policy` e `Permissions-Policy`
   além da CSP. Se algum sumiu, mova-o para o mesmo nível da CSP e recarregue — não siga com o header faltando.
7. Smoke test do roteiro `docs/financas/E2E-WEB.md` (§3/§4) no build de produção servido no ensaio. Se algo
   quebrar, o rollback é remover a linha de CSP e recarregar o Nginx (sem mudança de dados).

## 5. Log sem query (DD-07/R21)

- O texto da busca (`GET /api/financas/lancamentos/consulta?texto=...`) deixa de ir ao **access log** destas rotas:
  as requisições de `/api/financas/` vão para `/var/log/nginx/financas-access.log` no formato
  `"$request_method $uri $server_protocol"` (sem `$request`/`$request_uri`/`$args`/`$query_string`).
- **`$uri` é decodificado e normalizado pelo Nginx**, então o caminho pode conter caracteres que *parecem* uma query
  (ex.: `%3F` vira `?` no log) — é o **path**, não a query. Não há log forging: o módulo de log aplica o escape
  padrão (controla `"`/`\` e caracteres fora de 0x20–0x7E como `\xXX`), então `%0A` não cria linha nova. O
  `financas-access.log` fica na VM (R21/P12 já aceitos): não há envio para fora.
- **Validação:** `curl -s -o /dev/null 'https://<ensaio>/api/financas/contas?teste=segredo'` (sem token responde
  401) e `tail /var/log/nginx/financas-access.log`: a linha mostra `GET /api/financas/contas HTTP/1.1` e **não**
  mostra `teste=segredo`. Nas demais rotas (`/api/tarefas/...`) o formato padrão continua; `/api/financas` (sem a
  barra final) também fica no log padrão (§3).
- **Residual — `error.log`:** a DD-07 cobre o **access log**. Em erro de upstream, timeout ou 499 o Nginx grava no
  `error.log` a **linha inteira da requisição** (com `?texto=`), porque é ali que o detalhe do erro de upstream é
  registrado. Suprimir isso exigiria reduzir o nível de log/reescrever a mensagem e **perderia o detalhe de erro**
  (status do upstream, tempo, causa) — custo operacional que não se paga nesta fase; o log continua na VM e a P6
  registra o residual (conferir `error.log` além do `financas-access.log`). Se um dia houver coletor central, o
  residual sobe de severidade.
- O `financas-access.log` é coberto pelo `/etc/logrotate.d/nginx` (padrão `/var/log/nginx/*.log`); confira a
  rotação no ensaio.
- **O que não muda:** o contrato da API e o comportamento da busca. Se um dia a busca virar POST, o trecho de log
  pode ser simplificado — decisão de contrato, não desta tarefa.

## 6. Verificação automatizada

```bash
cd frontend && npm run build            # gera o build de produção
cd frontend && npm run build:verificar-csp
```

O script `scripts/verificar-csp-financas.mjs` (sem dependência nova; Node ≥ 18 + o Chrome que o Karma já exige):

1. **Trechos versionados:** headers corretos (bloqueio × report-only), **um único header CSP ativo por arquivo**
   (linha comentada não conta), políticas **idênticas** e **exatamente** as 12 diretivas esperadas — diretiva
   **extra** (`script-src-elem`, `script-src-attr`, …) ou **repetida** reprova —, `unsafe-inline` **só** em
   `style-src` e `unsafe-eval` em lugar nenhum, ausência de `*`/host externo, `log_format` com `$uri` e **sem**
   `$request`/`$request_uri`/`$args`/`$query_string`, `location ^~ /api/financas/` (sem o `^~` reprova) com o
   `access_log` certo, `proxy_pass` sem URI, os headers de proxy e sem `add_header`/`rewrite`. Os extratores
   ignoram linhas comentadas (`# add_header`, `# log_format`, `# location`) e são testados assim.
2. **Build de produção:** `index.html` sem `<script>`/`<style>`/handler inline, só caminhos relativos, CSS sem
   `@import`/URL externa/`data:`, e `angular.json` com `inlineCritical: false`.
3. **Runtime (Chrome headless):** sobe o `dist/` com uma API falsa (401) e abre `/login` quatro vezes — **sem CSP**
   (linha de base, precisa renderizar), **com a política versionada de bloqueio** (precisa renderizar),
   **report-only** (não bloqueia) e **controle negativo `default-src 'none'`** (precisa **não** renderizar). O
   controle negativo garante que "renderizou" não é um falso positivo do teste.

**Evidência:** **79 verificações, 0 falhas** (2026-12-02, Chrome 158, macOS), com prova por mutação nas camadas:
`script-src 'none'` no arquivo (políticas divergem e o runtime bloqueia); `$args` no `log_format`;
`script-src-elem 'unsafe-inline'` + `default-src` repetida (diretiva extra, repetida, `unsafe-inline` fora de
`style-src` e o runtime bloqueia os scripts); header CSP **comentado** (não conta); `location` **sem `^~`**
(reprovado). **O que ela não prova:** `nginx -t`/aplicação real no host, o ensaio com a flag ligada, o coletor de
relatórios (não existe), o residual do `error.log` (§5/§7) e leitor de tela — esses ficam com o dono (§4) e com o
roteiro `E2E-WEB.md`.

**Ela não roda no `verify-premium.sh`**: incluir um passo novo no gate é decisão do dono (mudança de gate). O
comando acima é o passo documentado para o ensaio/CI.

## 7. Riscos residuais e o que fica com o dono

- **`style-src 'unsafe-inline'`** é necessário para os estilos de componente do Angular e **não** habilita script;
  a DD-08 não exige nonce e não há `autoCsp` no CLI 19.2 deste projeto. Reavaliar se o app migrar para estilos
  críticos com hash/nonce (mudaria o build e a borda).
- **CSP não substitui a decisão do token (DD-09/R1):** o Bearer segue em `localStorage` na 4.0; a CSP reduz o
  vetor de XSS (sem script inline/eval/externo), mas não elimina o risco W9 (extensão/malware no aparelho).
- **`connect-src 'self'`** permite qualquer caminho da própria origem; é o mínimo sem lista de rotas (não existe
  CSP por rota). Um XSS que execute código **do mesmo domínio** ainda falaria com a API — a defesa principal é
  não ter XSS (Angular escapa, sem `innerHTML`, `message` sanitizada — W1/W6).
- **Residual — `error.log` (R21/P6):** a DD-07 fecha o **access log**; em 5xx/timeout/499 o `error.log` do Nginx
  ainda grava a linha da requisição com `?texto=` (§5). Suprimir exigiria baixar o nível de log/reescrever a
  mensagem e **perderia o detalhe do erro de upstream**; o arquivo fica na VM e a **P6 exige conferir os dois
  logs**. Reavaliar se o log for centralizado/exportado.
- **Aplicação no host:** os trechos são texto versionado; `nginx -t`, `nginx -T | grep 'location ~'`, a herança dos
  `add_header` (`server` × `http`), a validação dos cinco headers (§4) e a rotação do novo log são do dono
  (§3–§5). O CI não tem Nginx.
- **Report-only sem coletor:** a evidência do ensaio é o console do navegador; um coletor exigiria serviço/endpoint
  novo (fora do escopo, sem dependência nova).
