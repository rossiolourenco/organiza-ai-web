# Spec F1-T01: Contas financeiras (CRUD + arquivar) e rate limit das escritas

> Modelo `docs/specs/_TEMPLATE.md`. Primeira tabela de negócio do módulo Finanças: cria o CRUD de contas, a
> trilha de auditoria do primeiro recurso financeiro e o rate limit das escritas (DD-02). A parte `-web` entrega a
> tela de contas; a `-mobile` fica para a respectiva sub-tarefa.

- **Status:** Aprovada (modo autônomo, 2026-11-29) · partes `-api` e `-web` concluídas em 2026-11-29 (CAs que
  dependem de PostgreSQL **pendentes de CI**, ver CA11/CA12)
- **Data:** 2026-11-29 · **Aprovada em:** 2026-11-29 (modo autônomo) · **Responsável:** dono do produto
- **Tarefa:** F1-T01 · **Fase:** 1 · **Prioridade:** P0 · **Release:** 4.0
- **Requisitos:** RF-010, RF-011, RF-013, RF-001 (espaço), RNF-16 (isolamento) · **Regras:** RN-001 a RN-005,
  RN-010 (contrato do saldo inicial), RN-100 a RN-103 · **ADRs:** 0002, 0003, 0004, 0005, 0006, 0007, 0008, 0009
- **Sub-tarefas:** `F1-T01-api` (organiza-ai-web, **concluída**) · `F1-T01-web` (organiza-ai-web, **concluída em
  2026-11-29**) · `F1-T01-mobile` (pendente)
- **Depende de:** F0-T03 ✅ (flag/404), F0-T05 ✅ (espaço), F0-T06 ✅ (RLS), F0-T07 ✅ (`Dinheiro`, auditoria,
  idempotência), F0-T08 ✅ (componentes de dinheiro/data), F0-T09 ✅ (threat model, riscos R6/R7/R9/B10).

## 1. Problema e objetivo

O módulo Finanças tem espaço, RLS, dinheiro, trilha de auditoria e idempotência, mas **nenhuma tabela de negócio**
e nenhuma rota de escrita. A F1-T01 é a primeira entrega funcional do 4.0: sem contas financeiras não há
lançamento, saldo, fatura ou relatório. O threat model deixou para esta tarefa quatro gatilhos: rate limit das
escritas (R6, DD-02), 405/415 do guard da flag (R7), expurgo de `chaves_idempotencia` (R9) e perda de atualização
(`@Version`, B10).

**Objetivo:** entregar (a) a migration aditiva `V009` com `contas_financeiras` (RLS `FORCE`, políticas por
`app.espaco_id`, `GRANT` mínimo), (b) o CRUD autenticado de contas com saldo inicial e data, tipo, cor, ícone e
arquivamento, (c) a criação idempotente (`Idempotency-Key`) com `Location`, (d) a trilha de auditoria de
criação/edição/exclusão/arquivamento (ADR-0008), (e) o rate limit de 60 escritas/min por conta em
`/api/financas/**` (429 Problem Details + `Retry-After`) e (f) o guard da flag cobrindo 405/415. Sucesso
observável: o usuário cria uma conta em centavos com a moeda do espaço, repete o envio sem duplicar, edita com
versão, arquiva/desarquiva, exclui, e outro usuário não enxerga nada; Tarefas/Admin não regridem.

## 2. Usuários e cenários

- **Pessoa (web/app, F1-T01-web/mobile):** "cadastro minhas contas (corrente, poupança, carteira, investimento,
  outra) com saldo inicial e a data dele; se eu tocar em salvar duas vezes, não duplica; consigo arquivar uma
  conta antiga sem perder o histórico e desarquivar se precisar".
- **Pessoa com dois aparelhos:** "edito a mesma conta nos dois; a segunda gravação com versão velha recebe
  conflito e me pede para recarregar, em vez de sobrescrever".
- **Dono do produto/operação:** "a V009 é aditiva, entra na janela com RLS e `GRANT` do `organiza_ai_app`; a API
  não sobe sem ela (`ddl-auto=validate`); um script que escreva 200 lançamentos por minuto recebe 429 e as
  leituras continuam funcionando".
- **Segurança/LGPD:** "a trilha registra quem criou/alterou/excluiu com IP/UA já limitados; o expurgo das chaves
  de idempotência (24 h) roda no contexto do próprio espaço; nada de outro espaço aparece, nem por id".
- **Desenvolvedor (F1-T03+):** "o escritor da trilha e o padrão de tabela financeira (RLS + política + `GRANT` +
  lista de startup) já estão prontos para copiar; o `@Version` e o 409 de concorrência funcionam de verdade".

## 3. Requisitos funcionais

| ID | Requisito | Prioridade |
|---|---|---|
| RF-01 | `V009__financas_contas.sql` cria `contas_financeiras` conforme `MODELO-DE-DADOS.md` (colunas, `CHECK` de tipo, FK, índices), aditiva e idempotente | Must |
| RF-02 | A tabela nasce com `ENABLE`/`FORCE ROW LEVEL SECURITY`, políticas por `app.espaco_id` (SELECT/INSERT/UPDATE/DELETE) e `GRANT` mínimo ao role da aplicação, na mesma migration (ADR-0006) | Must |
| RF-03 | `GET /api/financas/contas` lista as contas do espaço do usuário (ativas por padrão; `incluirArquivadas=true` inclui as arquivadas), ordenadas por nome | Must |
| RF-04 | `GET /api/financas/contas/{id}` devolve a conta do espaço ou 404 — id de outro espaço é indistinguível de inexistente | Must |
| RF-05 | `POST /api/financas/contas` (Bearer + `Idempotency-Key`) cria a conta e responde 201 com corpo e `Location`; repetir a chave devolve a mesma resposta sem criar de novo | Must |
| RF-06 | `PUT /api/financas/contas/{id}` atualiza nome, tipo, saldo inicial, data do saldo, cor e ícone, exigindo a `versao` atual; versão vencida → 409 `CONFLITO_CONCORRENCIA` (RN-103) | Must |
| RF-07 | `DELETE /api/financas/contas/{id}` exclui a conta (204) e registra a trilha; id inexistente/outro espaço → 404 | Must |
| RF-08 | `POST /api/financas/contas/{id}/arquivar` e `/desarquivar` mudam `arquivado_em`; conta arquivada some da lista padrão, continua no histórico e não pode ser editada até ser desarquivada | Must |
| RF-09 | Toda criação/edição/exclusão/arquivamento grava `auditoria_financeira` (`CRIAR`/`ALTERAR`/`EXCLUIR`), com ator, IP/UA e snapshots `antes`/`depois` (ADR-0008) | Must |
| RF-10 | A moeda da conta é a do espaço (`espacos.moeda_padrao`); `moeda` divergente no request é 422 `MOEDA_INCOMPATIVEL` | Must |
| RF-11 | Escritas em `/api/financas/**` são limitadas a 60/min por conta (DD-02), em memória, com 429 Problem Details `MUITAS_REQUISICOES` e `Retry-After`; leituras não contam | Must |
| RF-12 | Com a flag desligada, qualquer método em rota financeira existente responde o mesmo 404 do guard — o 405 não vaza o caminho; o **415 de mídia** é uniforme da allowlist do `AutorizacaoFilter` desde a F1-T03 (não revela a rota) (R7) | Must |
| RF-13 | O expurgo de `chaves_idempotencia` com mais de 24 h roda no contexto do espaço (R9), junto de cada nova chave | Must |
| RF-14 | A conta nova entra em `VerificacaoUsuarioRls.TABELAS_FINANCEIRAS` e no initdb do `PostgresIntegrationTests`; `RlsCoberturaMigracoesTests` continua verde | Must |
| RF-15 | Nenhuma rota, tela ou comportamento de Tarefas, Conta ou Admin muda | Must |

## 4. Regras de negócio

- **RN-001** dinheiro em centavos (`long`/`BIGINT`), nunca `float`: `saldo_inicial_centavos BIGINT` no banco e
  `saldoInicialCentavos` no JSON. **RN-005** todo valor tem moeda; hoje só a do espaço é aceita.
- **RN-002** formatação é do cliente (F0-T08); a API devolve inteiro + moeda.
- **RN-010** o saldo inicial é a base do saldo realizado; esta tarefa **não calcula saldo** (F1-T05), só guarda
  `saldo_inicial_centavos` e `data_saldo_inicial`. O valor pode ser negativo (`MODELO-DE-DADOS.md`).
- **RN-100 a RN-103** criação com `Idempotency-Key` (chave única por espaço, hash de operação + corpo, replay =
  mesmo status/corpo/headers), `espaco_id` sempre do servidor, `@Version` e 409 em perda de atualização.
- **ADR-0008** edição/exclusão com trilha append-only; arquivamento é `ALTERAR`. A trilha não é exposta por esta
  API (o histórico visível é F1-T06).
- Regras de contrato (RC) desta spec:
  - **RC-01** `contas_financeiras`: `id`, `espaco_id` (FK `ON DELETE CASCADE`), `nome VARCHAR(80) NOT NULL`,
    `tipo VARCHAR(20) NOT NULL CHECK` (`CORRENTE`,`POUPANCA`,`CARTEIRA`,`INVESTIMENTO`,`OUTRA`),
    `saldo_inicial_centavos BIGINT NOT NULL` (sem `CHECK >= 0`), `data_saldo_inicial DATE NOT NULL`,
    `moeda CHAR(3) NOT NULL DEFAULT 'BRL'`, `cor VARCHAR(7)`, `icone VARCHAR(40)` (slug), `arquivado_em`
    TIMESTAMPTZ, `criado_em`/`atualizado_em TIMESTAMPTZ NOT NULL`, `versao INTEGER NOT NULL DEFAULT 0`. Índice
    `(espaco_id, arquivado_em, nome)`. Sem unicidade de nome (o modelo não define; duas contas homônimas são
    permitidas e o cliente desempata pelo id).
  - **RC-02** rotas sob `/api/financas/contas`; `espaco_id` nunca vem do cliente; 404 é a resposta para "não é
    seu" e "não existe". Lista padrão só ativas (`arquivado_em IS NULL`).
  - **RC-03** `tipo` é enum (`TipoConta`) — json desconhecido é 400 `DADOS_INVALIDOS`/`REQUISICAO_INVALIDA`;
    `cor` aceita `#RRGGBB` (7 caracteres) ou nulo; `icone` é slug minúsculo `[a-z0-9-]` (1–40) ou vazio/nulo;
    `nome` não aceita caracteres de controle nem `<`/`>` (acentos válidos), exige ao menos uma letra ou número e
    recusa invisíveis (formato/bidi `Cf`, par substituto solto `Cs`, uso privado `Co`) — NBSP puro é 400; o serviço
    normaliza em NFC antes de `strip()` (D19/D24); `dataSaldoInicial` está no contrato
    ISO (`AAAA-MM-DD`) com ano entre `0001` e `9999` — `+999999999-12-31` e equivalentes são 400
    `DADOS_INVALIDOS` no campo (D23); `saldoInicialCentavos` precisa ser
    **número inteiro JSON** dentro de `long` — `1234.56`, `1234.0`, `"1234"` e inteiro fora do intervalo são 400
    (D18/D19), sem a coerção silenciosa do Jackson.
  - **RC-04** `PUT` é substituição completa (nome, tipo, saldo, data, cor, icone) + `versao`; `moeda` é opcional
    e só pode ser igual à da conta (divergente → 422 `MOEDA_INCOMPATIVEL`, D20); não atualiza conta arquivada
    (409 `CONTA_ARQUIVADA`). `arquivar`/`desarquivar` não recebem corpo e são idempotentes.
  - **RC-05** exclusão é definitiva nesta tarefa (não há lançamentos ainda); a partir da F1-T03 a FK de
    `lancamentos.conta_id` será `RESTRICT` e a exclusão com histórico passa a responder 409, com arquivamento
    como caminho — pendência registrada.
  - **RC-06** rate limit: janela fixa de 60 s, 60 escritas por conta (POST/PUT/PATCH/DELETE em
    `/api/financas/**`), `Retry-After` em segundos (≥ 1), contador em memória por instância (DD-02); a
    configuração `app.financas.limite-escritas-por-minuto` existe para teste/ensaio e não muda o padrão.
  - **RC-07** com a flag desligada, o 404 do guard e o 404 do resolver de 405 têm o mesmo corpo e `Content-Type`
    do 404 de rota inexistente, sem headers `Allow`/`Accept` (que revelariam método). Desde a F1-T03, o **415 de
    mídia** é da allowlist JSON do `AutorizacaoFilter` (uniforme, antes do guard, sem revelar a rota).
  - **RC-08** expurgo: `DELETE` das chaves do espaço atual com `criado_em` anterior a 24 h, executado na mesma
    transação em que uma chave nova é gravada; chave de outro espaço não é tocada.
  - **RC-09** sem dependência nova, sem job agendado, sem cache; migrations manuais e aditivas.

## 5. Fora de escopo

- `F1-T01-mobile` (telas, rotas e formulários no app `organiza-ai`). O contrato desta spec é a fonte. A parte
  `-web` foi entregue em 2026-11-29 (ver §12).
- Saldo realizado/previsto (F1-T05), lançamentos (F1-T03), ajuste de saldo (F1-T07), transferências (F1-T04),
  histórico de alterações visível (F1-T06) e resumo (F1-T08).
- Cartões, categorias, orçamentos, metas, importação, exportação e multi-moeda (F2/F3/F4).
- Edição do saldo inicial depois que existirem lançamentos (regra a decidir quando a F1-T03 chegar).
- Expurgo de IP/UA da trilha (DD-03/F1-T03), retenção da trilha (F3-T07), criptografia do backup e TLS.
- Rate limit distribuído/multi-instância (o contador é em memória, uma instância — DD-02).

## 6. Critérios de aceite

- [x] **CA1** — autenticado e com a flag ligada, `POST /api/financas/contas` com `Idempotency-Key` e
  `{nome:"Conta corrente", tipo:"CORRENTE", saldoInicialCentavos:123456, dataSaldoInicial:"2026-11-01"}` →
  201, `Location: /api/financas/contas/{id}`, corpo com `moeda:"BRL"`, `versao:0`, `arquivada:false`, e uma
  linha em `contas_financeiras` + uma em `auditoria_financeira` (`CRIAR`).
- [x] **CA2** — repetir o mesmo POST com a mesma chave devolve o mesmo `id`, o mesmo `Location` e não cria
  segunda conta nem segunda linha de trilha; conteúdo diferente com a mesma chave → 422
  `CHAVE_IDEMPOTENCIA_REUTILIZADA`.
- [x] **CA3** — `PUT` com a `versao` atual → 200 com `versao` incrementada e trilha `ALTERAR` com
  `antes`/`depois`; repetir com a versão antiga → 409 `CONFLITO_CONCORRENCIA` sem gravar; duas transações reais
  com a mesma versão → uma 200 e a outra 409 (nunca 500 nem perda silenciosa).
- [x] **CA4** — arquivar → 200, some da lista padrão, aparece com `incluirArquivadas=true`; `PUT` na conta
  arquivada → 409 `CONTA_ARQUIVADA`; desarquivar → 200 e o `PUT` volta a funcionar; dois arquivamentos
  simultâneos → um 200 e o outro 409 (sem 500).
- [x] **CA5** — `DELETE` → 204, some do `GET`, trilha `EXCLUIR` com o retrato anterior; segundo `DELETE` → 404;
  duas exclusões simultâneas → uma 204 e a outra 409 (sem 500).
- [x] **CA6** — conta de outro usuário: `GET`/`PUT`/`DELETE`/`arquivar` respondem 404 `NAO_ENCONTRADO` (mesmo
  corpo do inexistente) e não alteram nada; a lista de cada um só tem as próprias.
- [x] **CA7** — validações: nome vazio/maior que 80/controle/`<`/`>`, tipo inválido, cor inválida, ícone fora do
  slug, data ausente/impossível/fora do ISO, `versao` ausente no PUT, `saldoInicialCentavos` decimal/string/fora
  do `long` e `moeda` fora do formato/diferente do espaço → 400/422 conforme o caso, sem gravar; `PUT` com
  `moeda` igual à da conta é aceito (D20).
- [x] **CA8** — flag desligada: `GET`/`POST`/`PUT`/`DELETE` e os métodos não mapeados (POST em rota só GET)
  respondem 404 com o mesmo corpo do 404 de rota inexistente, sem `Allow`/`Accept`; sem token → 401.
- [x] **CA9** — 61ª escrita no mesmo minuto → 429 `MUITAS_REQUISICOES` com `Retry-After`; `GET` não consome
  cota; outra conta não é afetada.
- [x] **CA10** — chave de idempotência com 25 h é removida na próxima criação do espaço; chave recente e chave
  de outro espaço permanecem (R9).
- [ ] **CA11** — `DELETE /api/usuarios/conta` remove a trilha do espaço junto (cascade, provado no H2); no
  PostgreSQL a conta financeira também sai em cascata (FK `ON DELETE CASCADE`). **A parte PostgreSQL está
  pendente de CI/Docker** (`bash scripts/verify-premium.sh --postgres`, job `web-postgres`), porque o
  Testcontainers não roda neste ambiente (Ryuk/Colima).
- [ ] **CA12** — PostgreSQL 17: `ddl-auto=validate` sobe com a V009, a tabela tem `FORCE`/4 políticas,
  leitura/escrita cruzada recebe 0 linhas/`42501` e a exclusão de conta remove a conta financeira. **Pendente de
  CI/Docker** (`bash scripts/verify-premium.sh --postgres`, job `web-postgres`): 27 testes PG ignorados no
  ambiente local.
- [x] **CA-limite** — `saldoInicialCentavos` negativo (ex.: −5.000) é aceito e devolvido igual; zero idem;
  `Long.MAX_VALUE`/`MIN_VALUE` não são truncados (nenhum cálculo).
  **Revogado em parte pela F1-T11/DD-05 (2026-12-02):** `Long.MAX_VALUE`/`MIN_VALUE` e qualquer valor fora de
  `[-(2^53-1), 2^53-1]` em `saldoInicialCentavos` passam a ser **400 por campo**; o restante do CA (negativo, zero)
  continua válido.
- [x] **CA-isolamento** — nenhum id de espaço no request; listagem e busca filtram pelo espaço do usuário; RLS
  no PostgreSQL (a parte RLS é coberta por CA12/CI).
- [x] **CA-flag** — CA8.
- [x] **CA-tarefas** — suíte existente (Tarefas, Admin, Conta, Módulos, espaço) verde; nenhum teste enfraquecido.

## 7. Requisitos não-funcionais

- **Segurança/permissões:** Bearer obrigatório (qualquer conta ativa; sem RBAC extra); `espaco_id`/`usuario_id`
  sempre do servidor; RLS como segunda camada; 404 indistinguível; 429 com `Retry-After` e sem `Cache-Control`
  público (o filtro já manda `no-store`); `Location` validado pelo próprio servidor; `Location`/`Retry-After`
  expostos no CORS para o web; entrada validada na borda (centavos estritamente inteiros, slug de ícone, nome sem
  controle/`<`/`>`, `versao` obrigatória); sem segredo/detalhe interno.
- **Dados pessoais e retenção:** nenhum dado pessoal novo além do nome da conta (escolhido pelo titular).
  Trilha com IP/UA limitados (45/255) e PII de retenção da F1-T03; chaves de idempotência expurgadas em 24 h.
- **Performance:** listagem por `(espaco_id, arquivado_em, nome)`; criação/edição por PK; sem N+1; trilha por
  `INSERT` único; rate limit O(1) por requisição.
- **Concorrência:** `@Version` (RN-103) e 409 explícito; idempotência com uma linha por `(espaco_id, chave)`.
- **Compatibilidade:** rotas novas e aditivas; Tarefas/Admin intocadas; V009 aditiva, sem DDL destrutivo.
- **Observabilidade:** sem log em caminho feliz; 429 não é erro interno; falhas inesperadas seguem no `ErrosApi`
  com `correlationId`.

## 8. Contrato da API

### 8.1 Rotas

| Método | Rota | Request | Response | Erros (`code`, status) |
|---|---|---|---|---|
| GET | `/api/financas/contas` | query `incluirArquivadas` (opcional, padrão `false`) | 200 lista de contas | 400 `REQUISICAO_INVALIDA` (query inválida); 401; 404 flag; 429 não se aplica (leitura) |
| GET | `/api/financas/contas/{id}` | — | 200 conta | 401; 404 `NAO_ENCONTRADO` (inexistente/outro espaço/flag) |
| POST | `/api/financas/contas` | header `Idempotency-Key`, JSON de criação | 201 + `Location` + conta | 400 `CHAVE_IDEMPOTENCIA_INVALIDA`/`DADOS_INVALIDOS`/`REQUISICAO_INVALIDA`; 401; 404 flag; 415 `MIDIA_NAO_SUPORTADA`; 422 `CHAVE_IDEMPOTENCIA_REUTILIZADA`/`MOEDA_INCOMPATIVEL`; 429 `MUITAS_REQUISICOES` |
| PUT | `/api/financas/contas/{id}` | JSON de atualização (com `versao`) | 200 conta | 400; 401; 404; 409 `CONFLITO_CONCORRENCIA`/`CONTA_ARQUIVADA`; 415; 422 `MOEDA_INCOMPATIVEL`; 429 |
| DELETE | `/api/financas/contas/{id}` | — | 204 | 401; 404; 409 `CONFLITO_CONCORRENCIA` (exclusão perdedora da corrida, D21); 429 |
| POST | `/api/financas/contas/{id}/arquivar` | — | 200 conta | 401; 404; 409 `CONFLITO_CONCORRENCIA`; 429 |
| POST | `/api/financas/contas/{id}/desarquivar` | — | 200 conta | 401; 404; 409 `CONFLITO_CONCORRENCIA`; 429 |

`Content-Type` de sucesso: `application/json`. Erros: `application/problem+json`. Sem `espacoId`/`usuarioId` em
query, corpo ou path (exceto o id da própria conta).

### 8.2 Corpos

**Criação** (`POST`, `application/json`):
```json
{
  "nome": "Conta corrente",
  "tipo": "CORRENTE",
  "saldoInicialCentavos": 123456,
  "dataSaldoInicial": "2026-11-01",
  "moeda": "BRL",
  "cor": "#2F6FED",
  "icone": "bank"
}
```
`moeda`, `cor` e `icone` são opcionais; `moeda` ausente assume a do espaço; `saldoInicialCentavos` aceita
negativo, mas precisa ser **número inteiro JSON** (`1234.56`, `1234.0`, `"1234"` e inteiro fora do `long` → 400
`DADOS_INVALIDOS`). `dataSaldoInicial` é `AAAA-MM-DD` com ano `0001`–`9999` (fora disso → 400 no campo, D23).
`nome` não aceita controle/`<`/`>` nem invisíveis (`Cf`/`Cs`/`Co`), exige ao menos uma letra ou número e é
normalizado em NFC (acentos válidos; NBSP puro → 400); `icone` é slug `[a-z0-9-]` (1–40) ou vazio/nulo
(D18/D19/D24).

**Resposta de conta** (201/200):
```json
{
  "id": 42,
  "nome": "Conta corrente",
  "tipo": "CORRENTE",
  "saldoInicialCentavos": 123456,
  "dataSaldoInicial": "2026-11-01",
  "moeda": "BRL",
  "cor": "#2F6FED",
  "icone": "bank",
  "arquivada": false,
  "arquivadoEm": null,
  "versao": 0,
  "criadoEm": "2026-11-29T15:04:05.123456Z",
  "atualizadoEm": "2026-11-29T15:04:05.123456Z"
}
```

**Atualização** (`PUT`, substituição completa; `moeda` opcional e igual à da conta):
```json
{
  "nome": "Conta corrente principal",
  "tipo": "CORRENTE",
  "saldoInicialCentavos": 200000,
  "dataSaldoInicial": "2026-11-01",
  "moeda": "BRL",
  "cor": null,
  "icone": "bank",
  "versao": 3
}
```
`moeda` divergente da conta → 422 `MOEDA_INCOMPATIVEL`; `versao` ausente → 400 `DADOS_INVALIDOS`.

**201 com `Location`**:
```http
HTTP/1.1 201 Created
Location: /api/financas/contas/42
Content-Type: application/json

{"id":42, ...}
```

**409 — versão vencida**:
```json
{
  "type": "https://organizaai.evox.net.br/erros/conflito-concorrencia",
  "title": "Conflito de concorrência",
  "status": 409,
  "detail": "A conta foi alterada por outra sessão. Recarregue e tente novamente.",
  "message": "A conta foi alterada por outra sessão. Recarregue e tente novamente.",
  "code": "CONFLITO_CONCORRENCIA",
  "instance": "/api/financas/contas/42"
}
```

**429 — acima do limite** (`Retry-After: 42`):
```json
{
  "type": "https://organizaai.evox.net.br/erros/muitas-requisicoes",
  "title": "Muitas requisições",
  "status": 429,
  "detail": "Muitas requisições. Aguarde e tente novamente.",
  "message": "Muitas requisições. Aguarde e tente novamente.",
  "code": "MUITAS_REQUISICOES",
  "instance": "/api/financas/contas"
}
```

**404 com a flag desligada** — idêntico ao 404 de rota inexistente (inclusive para método/mídia não suportados);
sem `Allow`/`Accept`:
```json
{
  "type": "https://organizaai.evox.net.br/erros/nao-encontrado",
  "title": "Não encontrado",
  "status": 404,
  "detail": "Recurso não encontrado.",
  "message": "Recurso não encontrado.",
  "code": "NAO_ENCONTRADO",
  "instance": "/api/financas/contas"
}
```

## 9. Impacto por camada

- **API**
  - `database/migrations/V009__financas_contas.sql` (novo): tabela, índice, RLS `FORCE`, 4 políticas por
    `app.espaco_id`, `GRANT SELECT/INSERT/UPDATE/DELETE` + sequence + `REVOKE TRUNCATE` ao `organiza_ai_app`,
    `SELECT` ao `organiza_ai_backup` (se existirem). Aditiva e idempotente.
  - `financas/model/ContaFinanceira`, `TipoConta`, `OperacaoAuditoria`, `EntidadeAuditada` (novos).
  - `financas/repository/ContaFinanceiraRepository` (novo): por espaço e por id+espaço, ordenado por nome.
  - `financas/dto` (novos): criação, atualização e resposta (record; entidade nunca serializada);
    `CentavosInteiros`/`CentavosInteirosValidator` validam o centavo como número inteiro JSON antes do hash.
  - `financas/dominio` (novos): `ContaNaoEncontradaException` (404), `ContaArquivadaException` (409),
    `ConflitoConcorrenciaException` (409) — todas `ErroDominio`.
  - `financas/service/ContaFinanceiraService` (novo): CRUD transacional com `ContextoEspacoRls`, moeda do espaço,
    `@Version` e trilha; `delete` concorrente também vira 409.
  - `financas/service/AuditoriaFinanceiraService` (novo): `registrar(...)` via `JdbcTemplate`, snapshots JSON,
    `jsonb` no PostgreSQL/texto no H2, ator/IP/UA.
  - `financas/controller/ContaFinanceiraController` (novo): rotas, `@Valid`, `IdempotenciaFinanceira` na criação.
  - `financas/config`: `FinancasDesligado` (helper do 404), `ModuloFinancasErrosResolver` (405/415 → 404 com a
    flag desligada), `LimiteEscritasFinancas` + `LimiteEscritasFinancasInterceptor` (DD-02); `FinancasWebConfig`
    registra o 2º interceptor e o resolver. `CorsConfig` expõe `Location`/`Retry-After`.
  - `IdempotenciaFinanceira`/`TransacoesIdempotencia`/`JsonFinanceiro`: envelope com `headers` opcional e expurgo
    de 24 h no contexto do espaço.
  - `VerificacaoUsuarioRls`: `contas_financeiras` na lista única; `application.properties`: limite configurável.
  - `src/test`: `ContasFinanceirasApiTests` (26), `ContasFinanceirasConcorrenciaTests` (4), guardas e testes PG.
- **Web:** entregue na `F1-T01-web` (2026-11-29) — detalhes na §12. Tela `pages/contas` em `/financas/contas` (e
  `/financas` redireciona para ela), serviço `financas/services/conta-financeira.service.ts`, tipos em
  `financas/models/conta-financeira.ts`, `dominio/idempotencia.ts`, `dataHojeApi` em `dominio/data.ts`, rotas em
  `financas.routes.ts` e testes `contas.component.spec.ts` (22), `conta-financeira.service.spec.ts` (5),
  `idempotencia.spec.ts` (3), `+2` em `data.spec.ts` e `financas.routes.spec.ts` atualizado. Nenhum arquivo de
  Tarefas/Admin alterado; nenhuma dependência nova.
- **Mobile:** pendente (`F1-T01-mobile`) no repositório `organiza-ai`; o contrato da §8 é a fonte.
- **Skills:** `ds-code-java`, `ds-database`, `organiza-financas-backend`, `ds-financial`,
  `organiza-financas-dominio`, `ds-security`, `ds-privacy`, `ds-testing`, `ds-api`.
- **Threat model:** atualizado (R6/R7/R9/B10 e a linha de tabelas financeiras da Fase 1).
- **ADR:** nenhuma nova — ADR-0003/0005/0006/0007/0008/0009 decidem o desenho; as escolhas de contrato e de
  implementação ficam em `docs/auto/DECISOES-F1.md` (D1–D25).

## 10. Testes esperados

| Cenário | Camada | Tipo | Regra |
|---|---|---|---|
| Criar conta → 201, `Location`, corpo em centavos/moeda do espaço e trilha `CRIAR` | API | HTTP H2 | RF-01/05/09/10, CA1 |
| Replay da mesma chave → mesmo id/Location e sem novo efeito; conteúdo divergente → 422 | API | HTTP H2 | RN-100/101, CA2 |
| `PUT` com versão atual → 200 + `versao+1` + trilha `ALTERAR`; versão antiga → 409; duas transações reais → 200/409 | API | HTTP H2 | RN-103, CA3 |
| Arquivar/desarquivar idempotentes; lista padrão sem arquivadas; edição de arquivada → 409; arquivamentos concorrentes → 200/409 | API | HTTP H2 | RF-03/08, CA4 |
| Excluir → 204 + trilha `EXCLUIR`; segunda exclusão → 404; exclusões concorrentes → 204/409 | API | HTTP H2 | RF-07/09, CA5 |
| Conta de outro usuário: GET/PUT/DELETE/arquivar → 404 e nada muda | API | HTTP H2 | RF-04, CA6/CA-isolamento |
| Validações de nome/tipo/cor/ícone/data/moeda/versão e centavos não inteiros → 400/422 sem gravar | API | HTTP H2 | RC-03/RC-04, CA7 |
| Flag desligada: GET/POST/PUT/DELETE e 405 → 404 igual ao de rota inexistente, sem `Allow`/`Accept`; 415 de mídia é uniforme da borda; sem token 401 | API | HTTP H2 | RF-12, CA8/CA-flag |
| Flag ligada: método/mídia errados seguem 405/415 com `Allow`/`Accept` | API | HTTP H2 | RF-12 |
| Rate limit: 60 permitidas, 61ª → 429 + `Retry-After`; GET fora; outra conta livre | Serviço e API | JUnit + HTTP H2 | RF-11, CA9 |
| Expurgo de chaves > 24 h no espaço; recente e de outro espaço permanecem | API | HTTP H2 | RF-13, CA10 |
| Exclusão de conta remove a trilha do espaço (cascade) | API | HTTP H2 | RF-09, CA11 |
| Cascade da conta financeira e RLS `FORCE`/políticas/leitura cruzada | Banco | Testcontainers | RF-02/14, CA11/CA12 |
| Tipos JDBC do mapeamento e DDL da V009 | API | JUnit | RF-01, RC-01 |
| Guarda estática da V009 (colunas, índice, RLS, `GRANT`, lista de startup, sem destrutivo) | Repo | JUnit | RF-02/14 |
| Suíte existente (Tarefas/Admin/Conta/Módulos/Espaço/Idempotência) verde | API | suíte | RF-15, CA-tarefas |
| Contas no web: lista ativas/arquivadas, formatos pt-BR (valor/data/moeda) e estados carregando/vazio/erro | Web | Karma/TestBed | RF-03/08, CA4/CA6 |
| Contas no web: criação com `Idempotency-Key` por envio, retentativa com a mesma chave e bloqueio de duplo envio | Web | Karma | RF-05, RN-100/101, CA1/CA2 |
| Contas no web: `PUT` com a `versao` lida, 409 (conflito/arquivada) e recarga da lista | Web | Karma | RF-06, RN-103, CA3 |
| Contas no web: saldo negativo, arquivamento/desarquivamento, exclusão com confirmação e 429 | Web | Karma | RF-07/08/11, CA4/CA5/CA9 |
| Contas no web: validação de UX espelhando a borda e `errors[]` por campo | Web | Karma | CA7, RC-03/RC-04 |
| Gate `--backend` e `--postgres` | repo | script | DoD |

Execução em 2026-11-29 (rodada 2): `bash scripts/verify-premium.sh --backend` **verde** — **259 testes H2**, 0
falhas/erros/skips. Destaques: `ContasFinanceirasApiTests` (26 — criação/`Location`/trilha, replay/422,
centavos inteiros e limites do `long` (inclui `1e3`, `1E+3`, `{}`, `[]`, `null` e inteiro de 1001 dígitos),
nome/ícone (U+202E, NBSP puro e NFC), `GET` por id, `versao` ausente, `PUT` com moeda igual/divergente (e o 404 do
id de outro espaço), moeda fora do formato, data impossível e fora da faixa 0001–9999 (limites aceitos), versão
vencida 409, arquivamento, exclusão/trilha, isolamento, 405/415 com a flag ligada, cascata da trilha, lista
ordenada e snapshot JSON), `ContasFinanceirasConcorrenciaTests` (4 — PUT,
arquivamento e exclusão com duas transações reais, mais o delete do repositório), `ContasFinanceirasFlagDesligadaTests`
(3 — 404 em todas as rotas, 405/415 sem `Allow`/`Accept`, 401), `ContasFinanceirasMapeamentoTests` (2),
`ContasBaseTests` (4 — guarda estática da V009), `LimiteEscritasFinancasTests` (6 — unidade do contador),
`LimiteEscritasFinanceirasApiTests` (2 — 429/`Retry-After`, leitura fora do limite, cota por conta),
`ExpurgoChavesIdempotenciaTests` (1 — 24 h no contexto do espaço) e `JsonFinanceiroTests` (7 — headers, datas ISO e
validação de header); `PostgresIntegrationTests`/`PostgresRlsIsolationTests` ganharam o fluxo de contas
(create/replay/409/arquivamento) e o cenário `contasFinanceirasPorEspaco`. A suíte existente (Tarefas, Admin, Conta,
Módulos, Espaço, Idempotência) segue verde.

`bash scripts/verify-premium.sh --postgres` **não roda neste ambiente** (não é falha de código): o Ryuk do
Testcontainers não sobe no Colima (`mkdir .../docker.sock: operation not supported`) e os **27 testes de
`PostgresIntegrationTests` ficam ignorados**, então o gate reprova por isso. A evidência de RLS/`FORCE`/cascade da
V009 e do `ddl-auto=validate` contra PostgreSQL 17 fica **pendente no CI/Docker** — rodar
`bash scripts/verify-premium.sh --postgres` no job `web-postgres` antes do PR da fase.

## 11. Questões em aberto

Nenhuma. Spec **aprovada em 2026-11-29 (modo autônomo)**; decisões em `docs/auto/DECISOES-F1.md`
(D1–D36) e pendências da tarefa no fim do mesmo arquivo. Os CA11/CA12 dependem de PostgreSQL e ficam
**pendentes de CI/Docker** (`bash scripts/verify-premium.sh --postgres`, job `web-postgres`).

## 12. Entrega da parte `-web` (F1-T01-web)

### 12.1 O que foi entregue

- **Rota:** `/financas` redireciona para `/financas/contas` (primeira tela real do módulo); `financasGuard` continua
  barrando o módulo com a flag desligada (→ `/home`).
- **Tela `pages/contas`:** lista as contas do espaço via `GET /api/financas/contas?incluirArquivadas=true`, separadas
  em **Ativas** (editar/arquivar/excluir) e **Arquivadas** (desarquivar/excluir, sem editar); mostra valor
  (`formatarCentavos`), data (`dd/mm/aaaa`), tipo, cor e estado vazio/carregando/erro com "Tentar novamente".
- **Formulário:** nome, tipo, saldo inicial (`app-campo-dinheiro` em centavos), data (`app-campo-data`), cor e ícone
  opcionais. O saldo inicial negativo usa um controle de sinal explícito (checkbox) com prévia `-R$ 0,00`, porque o
  campo da F0-T08 coleta apenas magnitude (D31).
- **Criação idempotente:** `Idempotency-Key` gerada por envio e **reusada na retentativa do mesmo payload**; nova
  chave depois de sucesso ou de alteração dos dados (D29). Botão desabilitado durante o envio.
- **Edição concorrente:** `PUT` envia a `versao` lida; 409 (`CONFLITO_CONCORRENCIA`/`CONTA_ARQUIVADA`) e 404 (conta
  excluída em outra sessão) mostram a mensagem do servidor, recarregam a lista e encerram a edição (D32).
- **Erros:** `traduzirErroApi` (F0-T08) para mensagem e `errors[]` por campo, ligados a `nome`, `tipo`,
  `saldoInicialCentavos`, `dataSaldoInicial`, `cor` e `icone`; validação local espelha a borda (RC-03/RC-04) e bloqueia
  envio inválido (D33).
- **Nenhuma mudança de contrato:** `PUT` omite `moeda` (opcional na §8.2) e os ids de espaço/usuário nunca vão no
  request (D30); nenhuma rota nova na API.

### 12.2 Critérios de aceite da parte `-web`

- [x] **CA-web-1** — com a flag ligada, `/financas` abre `/financas/contas`; com a flag desligada, `/home` (inclusive
  no link direto para `contas`); sem token, o `authGuard` segue barrando a área antes da tela (suíte existente).
- [x] **CA-web-2** — a lista mostra ativas e arquivadas com valor em centavos formatado na moeda da conta, data
  `dd/mm/aaaa` e o resumo com plural; conta arquivada não oferece "Editar".
- [x] **CA-web-3** — criar envia `{nome,tipo,saldoInicialCentavos,dataSaldoInicial,cor,icone}` + `Idempotency-Key`
  não vazia; o mesmo payload em retentativa reusa a chave; sucesso recarrega, limpa o formulário e mostra
  "Conta criada.".
- [x] **CA-web-4** — duplo clique/envio com requisição em voo não dispara segunda criação e o botão fica desabilitado.
- [x] **CA-web-5** — editar preenche o formulário (incluindo sinal do saldo) e envia a `versao` da conta; 409
  (versão vencida/arquivada) e 404 (conta excluída) encerram a edição, mostram a mensagem e recarregam a lista.
- [x] **CA-web-6** — saldo inicial negativo marcado envia centavos negativos; desmarcado envia positivos; a prévia
  mostra o valor assinado.
- [x] **CA-web-7** — arquivar/desarquivar/excluir usam as rotas do contrato; exclusão pede confirmação; 429 exibe
  texto seguro do servidor e mantém a lista.
- [x] **CA-web-8** — formulário inválido não chama a API e mostra as mensagens por campo; `errors[]` do 400 aparece
  nos campos correspondentes; erros do servidor somem ao editar.
- [x] **CA-web-9** — cor e ícone atuais são preservados na substituição completa; "sem cor"/"sem ícone" enviam `null`;
  ícone fora da lista da tela é mantido como "Ícone atual".
- [x] **CA-web-10** — Tarefas/Admin/shell intactos; nenhuma dependência nova; suíte existente verde.

### 12.3 Execução real (2026-11-29)

`bash scripts/verify-premium.sh --frontend` **verde** — `tsc --noEmit`, build do Angular e **200 testes
Karma/Jasmine**, 0 falhas (178 da entrega + 15 da rodada 1 + 7 da rodada 2: 1 de regressão do `campo-data` e 6 na
tela — 401 resetando formulário/chave, bloqueio na recarga, mensagem de 409 preservada sobre erro de recarga e
foco/`Escape` na confirmação de exclusão). O build mantém o `WARNING` de budget inicial já conhecido (664,43 kB
contra 650 kB de aviso; erro em 1 MB) — herdado da F0-T04 e ampliado pelo chunk lazy de Finanças.
`--backend`/`--postgres` não se aplicam ao diff: nenhum arquivo de backend, banco, migration ou SQL foi tocado nesta
parte.

O **gate completo** do repositório (`bash scripts/verify-premium.sh`, sem modo) também rodou **verde** no fim da
tarefa e de novo após as correções: backend H2 (259 testes, inalterado) + `package`, `tsc`, build e os 200 testes
Karma; `--postgres` não se aplica (sem mudança de backend/banco).

Validação humana pendente: conferir no navegador digitação/cola do saldo, máscara de data, checkbox de saldo
negativo, cor/ícone, o foco após o envio/na confirmação e o anúncio de erro com leitor de tela (não há teste visual).

### 12.4 Decisões da parte `-web`

`docs/auto/DECISOES-F1.md` D26–D44: escopo só web, `/financas` → `contas`, lista única com
`incluirArquivadas=true`, `Idempotency-Key` por envio com retentativa segura, `PUT` sem `moeda` e com `versao`,
controle de sinal do saldo, 409 recarregando e saindo da edição, validação de UX espelhando a borda, cor/ícone
preservados, `dataHojeApi`, ausência de dependência/backend, fallback da chave por `crypto.getRandomValues` (D37),
as correções de foco/aria/bloqueio/`POST` preservado (D38) e as da rodada 2 (D39–D44: `writeValue`, foco/`Escape`,
401, bloqueio na recarga, evidência W4 e moeda padrão).

### 12.5 Correções da revisão/auditoria (rodada 1, 2026-11-29)

| Item | Correção | Evidência |
|---|---|---|
| 1 | `app-campo-data.writeValue` limpa `erroInterno` em valor válido/`null`: reset/cancelar não deixa "Data inválida." nem `aria-invalid` | regressão no `campo-data.component.spec.ts` |
| 2 | Teste de renovação da `Idempotency-Key` assere os 5 envios e a chave nova após sucesso; prova por mutação local (remover `chavePendente = null`) fez o teste falhar e foi restaurada | `contas.component.spec.ts` (RN-100) |
| 3 | Foco no primeiro inválido ao enviar (nome → saldo → data); os CVAs ganharam `focar()` | teste com `document.activeElement` |
| 4 | "Confirmar" da exclusão recebe foco ao entrar no DOM (setter do `ViewChild`) e tem `aria-label` com o nome da conta | teste de foco/aria |
| 5 | `cor`/`icone` com `id` na mensagem, `aria-invalid`/`aria-describedby` no controle; rótulos dos campos customizados ligados por `idCampo`/`<label for>` | teste do `errors[]` e dos rótulos |
| 6 | `404`/`409` no `POST` preservam o formulário e a chave pendente; só a edição (`PUT`) reseta/recarrega | testes dos dois status no `POST` |
| 7 | `409`/`404` em arquivar/desarquivar/excluir, `errors[]` de cor/ícone, envio com `icone: null` (CA-web-9) e RN-010 no título do teste de saldo negativo | `contas.component.spec.ts` |
| 8 | `bloqueado = salvando \|\| ocupado` desabilita Editar/Excluir/Atualizar/envio (e arquivar/desarquivar/confirmar) durante operação em voo | testes com `Subject` em voo e no envio duplicado |
| 9 | Fallback da `Idempotency-Key` usa `crypto.getRandomValues` (32 hex), sem `Math.random`, com fonte injetável (D37) | `idempotencia.spec.ts` |
| 10 | W4 provado para a tela: nada gravado via `Storage.prototype.setItem` na carga, criação, exclusão e 401; a rodada 2 fortaleceu a evidência (exclusão confirmada, `localStorage.length`/`sessionStorage.length` zero e reset do formulário no 401) — ver §12.6 | testes W4 no `contas.component.spec.ts` + `THREAT-MODEL.md` W4/§9.2 |
| 11 | Casca `financas-placeholder` continua sem rota e a remoção de arquivo segue pendência do dono; contagem de testes e referências atualizadas para 193 (200 após a rodada 2) | `docs/PROGRESS.md`, este §12.3 |

Nenhum teste existente foi enfraquecido ou removido; Tarefas/Admin/shell e o backend não foram tocados.

### 12.6 Correções da revisão/auditoria (rodada 2, 2026-11-29)

| Item | Correção | Evidência |
|---|---|---|
| 1 | `writeValue` do `app-campo-data` unificado: limpa `erroInterno` também ao descartar valor fora do contrato (campo não fica vazio e vermelho) e mantém o descarte | novo teste de regressão no `campo-data.component.spec.ts` |
| 2 | W4 alinhado ao que o teste prova: exclusão **confirmada** no primeiro teste, `localStorage.length`/`sessionStorage.length` zero e segundo teste renomeado para "não persiste o formulário no 401 e nada vai ao storage ao destruir" | 2 testes W4 + `THREAT-MODEL.md` W4/§9.2 |
| 3 | Foco devolvido ao "Excluir" da conta ao cancelar (setter do `ViewChildren` por `id`), `Escape` cancela a confirmação e, após excluir, o foco vai para o título da lista (`tabindex="-1"`) | testes de foco/cancelamento/`Escape` e de foco no título |
| 4 | 401 encerra a edição, descarta `chavePendente` e reseta o formulário no componente, sem depender da navegação do interceptor; a retentativa usa chave nova | teste de 401 com renovação da chave |
| 5 | `acoesBloqueadas = bloqueado \|\| carregando` desabilita ações/envio durante a recarga; `carregar(true)` preserva a mensagem de 409/404 sobre erro de recarga | testes com `Subject` (recarga pendente e recarga que falha) |
| 6 | Moeda em espaço vazio: fallback `BRL` explícito no código, sem `GET /api/financas/espaco` extra; pendência registrada com o gatilho "primeira moeda diferente de BRL / F4-T03" (D44) | comentário no `get moeda()` + `DECISOES-F1` D44/`PROGRESS.md` |
