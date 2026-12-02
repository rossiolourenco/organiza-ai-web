# Spec F1-T02: Categorias financeiras (CRUD 2 níveis + conjunto padrão)

> Modelo `docs/specs/_TEMPLATE.md`. Segunda tabela de negócio do módulo Finanças: categorias de receita e
> despesa com até dois níveis, conjunto padrão por espaço, arquivamento e trilha de auditoria. A parte `-api`
> entrega o contrato; `-web` e `-mobile` ficam para as respectivas sub-tarefas.

- **Status:** Aprovada (modo autônomo, 2026-11-29) · partes `-api` e `-web` concluídas em 2026-11-29 (CAs que
  dependem de PostgreSQL **pendentes de CI**, ver CA12/CA13)
- **Data:** 2026-11-29 · **Aprovada em:** 2026-11-29 (modo autônomo) · **Responsável:** dono do produto
- **Tarefa:** F1-T02 · **Fase:** 1 · **Prioridade:** P0 · **Release:** 4.0
- **Requisitos:** RF-020, RF-021, RF-022, RF-001 (espaço), RNF-16 (isolamento) · **Regras:** RN-001/RN-005
  (moeda não se aplica a categoria), RN-012 (natureza), RN-070, RN-071, RN-100/RN-101 (idempotência),
  RN-103 (concorrência), ADR-0008 (auditoria)
- **ADRs:** 0002, 0004, 0005, 0006, 0007, 0008
- **Sub-tarefas:** `F1-T02-api` (organiza-ai-web, **concluída**) · `F1-T02-web` (organiza-ai-web, **concluída**) ·
  `F1-T02-mobile` (organiza-ai, pendente)
- **Depende de:** F1-T01 ✅ (`contas_financeiras`, `AuditoriaFinanceiraService`, rate limit e padrão de tabela
  financeira), F0-T05 ✅ (espaço), F0-T06 ✅ (RLS), F0-T07 ✅ (`ErroDominio`, idempotência), F0-T09 ✅ (threat
  model).

## 1. Problema e objetivo

A F1-T01 entregou contas financeiras, mas um lançamento (F1-T03) precisa de categoria para ser classificado em
receita/despesa e para os relatórios/orçamentos (F2/F3). O `MODELO-DE-DADOS.md` já declara
`categorias_financeiras` (máximo 2 níveis, natureza, cor, ícone, arquivamento); a PRD exige um **conjunto
padrão criado no cadastro** (RF-021) e a RN-070 fixa o limite de dois níveis.

**Objetivo:** entregar (a) a migration aditiva `V010` com `categorias_financeiras` (RLS `FORCE`, quatro
políticas por `app.espaco_id`, `GRANT` mínimo), (b) o CRUD autenticado de categorias com hierarquia de dois
níveis, natureza, cor e ícone, (c) o conjunto padrão criado junto do espaço pessoal, (d) arquivar/desarquivar
com as regras de subcategoria e (e) a trilha de auditoria de criação/edição/arquivamento/exclusão. Sucesso
observável: ao usar Finanças pela primeira vez, o usuário já tem um conjunto editável de categorias de receita
e despesa; cria/edita/arquiva/exclui categorias e subcategorias; nomes duplicados no mesmo nível são recusados;
outro usuário não enxerga nada; Tarefas/Admin não regridem.

## 2. Usuários e cenários

- **Pessoa (web/app):** "já tenho categorias de despesa (Moradia, Alimentação, Transporte…) e de receita
  (Salário, Freelance…) no primeiro acesso; renomeio, mudo cor/ícone, crio uma subcategoria e arquivo a que não
  uso mais".
- **Pessoa organizada:** "não quero duas categorias 'Mercado' em Alimentação; a API recusa e mantém a lista
  limpa".
- **Pessoa com pressa:** "toquei em salvar duas vezes e a categoria não duplicou".
- **Dono do produto/operação:** "a V010 é aditiva, entra antes do jar 4.0 e a API não sobe sem ela
  (`ddl-auto=validate`); o conjunto padrão é editável e não volta sozinho depois de excluído".
- **Segurança/LGPD:** "categoria de outro espaço responde 404 como inexistente; a trilha registra quem
  criou/alterou/arquivou/excluiu, com IP/UA já limitados".
- **Desenvolvedor (F1-T03+):** "o id da categoria é validado no espaço antes de gravar, a FK de
  `lancamentos.categoria_id` pode ser `RESTRICT` e o padrão de RLS/`GRANT`/teste está pronto para copiar".

## 3. Requisitos funcionais

| ID | Requisito | Prioridade |
|---|---|---|
| RF-01 | `V010__financas_categorias.sql` cria `categorias_financeiras` conforme `MODELO-DE-DADOS.md` (colunas, `CHECK` de natureza, FK do pai, índices e unicidade), aditiva e idempotente | Must |
| RF-02 | A tabela nasce com `ENABLE`/`FORCE ROW LEVEL SECURITY`, quatro políticas por `app.espaco_id` e `GRANT` mínimo ao role da aplicação, na mesma migration (ADR-0006) | Must |
| RF-03 | `GET /api/financas/categorias` lista as categorias do espaço (ativas por padrão; `incluirArquivadas=true` inclui as arquivadas), ordenadas por natureza, raiz e nome | Must |
| RF-04 | `GET /api/financas/categorias/{id}` devolve a categoria do espaço ou 404 — id de outro espaço é indistinguível de inexistente | Must |
| RF-05 | `POST /api/financas/categorias` (Bearer + `Idempotency-Key`) cria a categoria e responde 201 com corpo e `Location`; repetir a chave devolve a mesma resposta sem criar de novo | Must |
| RF-06 | `PUT /api/financas/categorias/{id}` substitui nome, cor e ícone, exigindo a `versao` atual; versão vencida → 409 `CONFLITO_CONCORRENCIA` (RN-103). `natureza` e `categoriaPaiId`, se enviados, precisam ser iguais aos atuais | Must |
| RF-07 | `DELETE /api/financas/categorias/{id}` exclui a categoria (204) e registra a trilha; categoria com subcategorias → 409; id inexistente/outro espaço → 404 | Must |
| RF-08 | `POST /api/financas/categorias/{id}/arquivar` e `/desarquivar` mudam `arquivado_em`; a arquivada some da lista padrão, continua no histórico, não pode ser editada e não pode ter filha ativa | Must |
| RF-09 | Toda criação/edição/exclusão/arquivamento grava `auditoria_financeira` (`CRIAR`/`ALTERAR`/`EXCLUIR`), com ator, IP/UA e snapshots `antes`/`depois` (ADR-0008) | Must |
| RF-10 | Hierarquia de no máximo dois níveis (RN-070): o pai precisa ser raiz e da mesma natureza; filha de filha → 422 `NIVEL_CATEGORIA_INVALIDO`; pai inexistente/outro espaço → 404 | Must |
| RF-11 | Nome único por espaço, pai e natureza (raiz: por espaço e natureza) → 409 `CATEGORIA_DUPLICADA`; o nome é normalizado em NFC e usa as mesmas defesas de texto de contas (sem controle/invisíveis/`<`/`>`, ao menos uma letra/número, `VARCHAR(60)`) | Must |
| RF-12 | O conjunto padrão (RF-021) é criado na criação do espaço pessoal, uma única vez, sem trilha (é inicialização de sistema, não edição do usuário) e é integralmente editável/arquivável/excluível | Must |
| RF-13 | Com a flag desligada, qualquer método em rota de categorias responde o mesmo 404 do guard — o 405 não vaza o caminho; o **415 de mídia** é uniforme da allowlist do `AutorizacaoFilter` desde a F1-T03 (não revela a rota) (R7); sem token → 401 | Must |
| RF-14 | A categoria nova entra em `VerificacaoUsuarioRls.TABELAS_FINANCEIRAS` e no initdb do `PostgresIntegrationTests`; `RlsCoberturaMigracoesTests` continua verde | Must |
| RF-15 | Nenhuma rota, tela ou comportamento de Tarefas, Conta ou Admin muda | Must |

## 4. Regras de negócio

- **RN-070** máximo de dois níveis; excluir categoria em uso exige destino (F1-T03). Nesta tarefa não há
  lançamentos, então a exclusão definitiva é permitida; a partir da F1-T03 a FK de `lancamentos.categoria_id`
  será `RESTRICT` e a exclusão com histórico responderá 409, com arquivamento como caminho (mesma decisão da
  conta, RC-05 da F1-T01).
- **RN-071** despesas só em categorias despesa e receitas só em receita. A subcategoria herda a natureza da raiz:
  a borda exige a natureza no request e a API recusa divergência (422 `NATUREZA_INCOMPATIVEL`). A natureza não
  muda depois de criada.
- **RN-012** natureza `RECEITA`/`DESPESA` é o que dará o sinal ao lançamento; a categoria em si não guarda
  valor nem moeda (RN-001/RN-005 não se aplicam a esta tabela).
- **RN-100/RN-101** a criação usa `Idempotency-Key` semelhante à conta (mesma chave + mesmo corpo = replay com
  `Location`; conteúdo divergente = 422), porque repetir o cadastro por duplo clique/toque não pode duplicar a
  categoria.
- **RN-103** `versao` obrigatória no `PUT`; divergência → 409; a corrida real do `@Version` também vira 409.
- **ADR-0008** edição/exclusão/arquivamento com trilha append-only; arquivar é `ALTERAR`. A trilha não é exposta
  por esta API (histórico visível é F1-T06).
- Regras de contrato (RC) desta spec:
  - **RC-01** `categorias_financeiras`: `id`, `espaco_id` (FK `ON DELETE CASCADE`), `categoria_pai_id` (FK
    autorreferente **`ON DELETE RESTRICT`** — D46: excluir uma raiz com filhas nunca apaga filhas em cascata; a
    exclusão de conta remove **filhas → raízes** antes do espaço em `ExclusaoContaFinancas`, e o SQL manual segue
    a mesma ordem, ver o runbook), `nome VARCHAR(60) NOT NULL`, `natureza VARCHAR(10) NOT NULL CHECK`
    (`RECEITA`,`DESPESA`), `cor VARCHAR(7)`, `icone VARCHAR(40)`, `arquivado_em TIMESTAMPTZ`,
    `criado_em`/`atualizado_em TIMESTAMPTZ NOT NULL`, `versao INTEGER NOT NULL DEFAULT 0` (ARQUITETURA §3 —
    toda entidade financeira editável nasce com `@Version`; o `MODELO-DE-DADOS.md` foi atualizado).
    Ainda na V010: FK composta `(espaco_id, categoria_pai_id) → categorias_financeiras(espaco_id, id)`
    `ON DELETE RESTRICT` (o pai precisa ser **do mesmo espaço**, o que a FK simples sozinha não garante) com o
    destino `UNIQUE (espaco_id, id)`, e `CHECK (categoria_pai_id IS NULL OR categoria_pai_id <> id)` (categoria
    não é pai de si mesma); a FK simples do pai é mantida porque a composta não é verificada quando
    `categoria_pai_id` é nulo (`MATCH SIMPLE`).
    Índice de listagem `(espaco_id, natureza, categoria_pai_id, nome)` e índice de apoio
    `(categoria_pai_id)` para a busca de filhas e o `RESTRICT` da FK simples do DELETE (o trigger filtra só o id
    do pai); único `(espaco_id, categoria_pai_id, nome, natureza)` para filhas e único parcial
    `(espaco_id, nome, natureza) WHERE categoria_pai_id IS NULL` para raízes (PostgreSQL trata `NULL` como
    distinto em índice único). A FK simples do pai é defesa em profundidade redundante à composta, mantida pelo
    nome explícito do erro (`fk_categorias_financeiras_pai_fkey`).
  - **RC-02** rotas sob `/api/financas/categorias`; `espaco_id` nunca vem do cliente; 404 é a resposta para
    "não é seu" e "não existe". Lista padrão só ativas (`arquivado_em IS NULL`).
  - **RC-03** `natureza` é enum (`NaturezaCategoria`) — json desconhecido é 400 `DADOS_INVALIDOS`;
    `categoriaPaiId` é inteiro positivo opcional; `cor` aceita `#RRGGBB` (7 caracteres) ou nulo; `icone` é slug
    `[a-z0-9-]` (1–40) ou vazio/nulo; `nome` segue a RC-03 da F1-T01/D24 (NFC, sem controle/invisíveis/`<`/`>`,
    ao menos uma letra/número, até 60).
  - **RC-04** `PUT` substitui nome, cor e ícone e exige `versao`; `natureza` e `categoriaPaiId` são opcionais e,
    se presentes, precisam ser iguais aos atuais (`natureza` divergente → 422 `NATUREZA_INCOMPATIVEL`;
    `categoriaPaiId` divergente — inclusive **`null` explícito numa filha**, que a tornaria raiz — → 400
    `VALOR_INVALIDO` no campo; na raiz, `null` explícito continua válido; omitir o campo não muda nada). Não
    atualiza categoria arquivada (409 `CATEGORIA_ARQUIVADA`). `arquivar`/`desarquivar` não recebem corpo e são
    idempotentes.
  - **RC-05** excluir categoria com qualquer subcategoria (ativa ou arquivada) → 409
    `CATEGORIA_COM_SUBCATEGORIAS`; arquivar raiz com subcategoria **ativa** → o mesmo 409; arquivar filha é
    sempre permitido; desarquivar filha com a raiz arquivada → 409 `CATEGORIA_ARQUIVADA` com a mensagem do pai.
  - **RC-06** conjunto padrão: catálogo fixo no código (8 raízes de despesa com 22 filhas e 5 raízes de receita
    com 1 filha = **36 categorias**; 30 de despesa e 6 de receita), criado na mesma transação da criação do
    espaço, com todas as linhas salvas e um único `flush` explícito no fim (com `IDENTITY` cada `save` já executa
    o INSERT; o flush não reduz idas ao banco). Não é semeado de novo se o espaço já tem categoria (guarda de
    idempotência, com `CriacaoEspacoPessoal` como único chamador); se um chamador futuro vencer essa guarda, a
    violação de integridade — inclusive a unicidade do nome do catálogo — **propaga** e desfaz a transação do
    chamador inteira (espaço e categorias): duplicidade é erro de programação e a semeadura falha fechado, sem
    mascarar FK/CHECK. Excluir todas as padrão **não** as recria. Espaços criados
    antes desta migration (apenas ambientes de desenvolvimento — a 4.0 não foi publicada) não recebem o conjunto
    automaticamente; o web/app pode oferecer o cadastro manual.
  - **RC-07** rate limit: as escritas de categorias entram no limite existente de 60/min por conta (DD-02), sem
    configuração nova; leituras não contam.
  - **RC-08** sem dependência nova, sem job agendado, sem cache; migrations manuais e aditivas.

## 5. Fora de escopo

- `F1-T02-mobile` (telas, rotas e formulários no app). O contrato da §8 é a fonte; a `-web` foi entregue em
  `frontend/src/app/financas/` (ver §13).
- Reatribuição de lançamentos ao excluir categoria (RF-022/F1-T03), exclusão com histórico (409/RESTRICT),
  categoria em orçamentos (F2-T07) e relatórios (F3-T01).
- Mover categoria entre pais/níveis (a relação pai é imutável após a criação); multimoeda; tags.
- Importação/categorização automática (F3-T05), compartilhamento do espaço (F4-T01).
- Expurgo de IP/UA da trilha (DD-03/F1-T03), retenção da trilha (F3-T07).

## 6. Critérios de aceite

- [x] **CA1** — autenticado e com a flag ligada, `POST /api/financas/categorias` com `Idempotency-Key` e
  `{nome:"Mercado", natureza:"DESPESA", cor:"#DC2626", icone:"utensils"}` → 201,
  `Location: /api/financas/categorias/{id}`, corpo com `natureza`, `categoriaPaiId: null`, `arquivada:false`,
  `versao:0`, e uma linha em `categorias_financeiras` + uma em `auditoria_financeira` (`CRIAR`).
- [x] **CA2** — repetir o mesmo POST com a mesma chave devolve o mesmo `id`/`Location` e não cria segunda
  categoria nem segunda linha de trilha; conteúdo diferente com a mesma chave → 422
  `CHAVE_IDEMPOTENCIA_REUTILIZADA`.
- [x] **CA3** — criar filha com `categoriaPaiId` de uma raiz do espaço → 201 com `categoriaPaiId`; a lista
  devolve raiz seguida das filhas, agrupadas por natureza e ordenadas por nome; filha de filha → 422
  `NIVEL_CATEGORIA_INVALIDO`; pai de outro espaço/inexistente → 404.
- [x] **CA4/RF-021** — no primeiro acesso ao módulo (`GET /api/financas/espaco` ou qualquer rota de Finanças),
  o espaço nasce com as **36 categorias padrão** (30 de despesa, 6 de receita, em dois níveis) e uma segunda
  chamada não duplica; as padrão podem ser editadas/arquivadas/excluídas como qualquer outra e não voltam
  depois de excluídas.
- [x] **CA5** — `PUT` com a `versao` atual → 200 com `versao` incrementada e trilha `ALTERAR` com
  `antes`/`depois`; repetir com a versão antiga → 409 `CONFLITO_CONCORRENCIA` sem gravar; `natureza` divergente
  → 422 e `categoriaPaiId` divergente → 400, sem gravar.
- [x] **CA6** — arquivar raiz com filha ativa → 409 `CATEGORIA_COM_SUBCATEGORIAS`; arquivar filha → 200; depois
  arquivar a raiz → 200; `PUT` em qualquer arquivada → 409 `CATEGORIA_ARQUIVADA`; desarquivar filha com a raiz
  arquivada → 409; desarquivar a raiz e a filha → 200 e o `PUT` volta a funcionar; arquivar de novo é
  idempotente e não duplica trilha.
- [x] **CA7** — `DELETE` → 204, some do `GET`, trilha `EXCLUIR` com o retrato anterior; segundo `DELETE` → 404;
  excluir raiz com filha (ativa ou arquivada) → 409 `CATEGORIA_COM_SUBCATEGORIAS`; excluir a filha e depois a
  raiz → 204.
- [x] **CA8** — categoria de outro usuário: `GET`/`PUT`/`DELETE`/`arquivar` respondem 404 `NAO_ENCONTRADO`
  (mesmo corpo do inexistente) e não alteram nada; a lista de cada um só tem as próprias.
- [x] **CA9** — validações: nome vazio/maior que 60/controle/`<`/`>`/invisíveis, natureza inválida, cor
  inválida, ícone fora do slug, `categoriaPaiId` zero/negativo, `versao` ausente no PUT e nome duplicado no
  mesmo nível → 400/409/422 conforme o caso, sem gravar.
- [x] **CA10** — flag desligada: `GET`/`POST`/`PUT`/`DELETE`/arquivar/desarquivar e os métodos não mapeados
  (POST em rota só GET) respondem 404 com o mesmo corpo do 404 de rota inexistente, sem `Allow`/`Accept`; sem
  token → 401.
- [x] **CA11** — escritas de categoria contam no rate limit de 60/min por conta (DD-02); a 61ª → 429
  `MUITAS_REQUISICOES` com `Retry-After` e `GET` não consome cota (mecanismo existente coberto pela suíte do
  limitador; nenhuma configuração nova).
- [ ] **CA12** — PostgreSQL 17: `ddl-auto=validate` sobe com a V010, a tabela tem `FORCE`/4 políticas,
  leitura/escrita cruzada recebe 0 linhas/`42501`, o índice parcial recusa raiz duplicada, a FK composta recusa
  pai de outro espaço (e o `CHECK` recusa auto-referência), duas criações concorrentes da mesma raiz terminam
  uma 201/outra 409, e a exclusão de conta remove **filhas → raízes** antes do espaço. **Pendente de CI — não
  concluído** (`bash scripts/verify-premium.sh --postgres`, job `web-postgres`): os testes PG ficam ignorados no
  ambiente local (Ryuk/Colima) e a evidência é condição de merge.
- [ ] **CA13** — RLS `FORCE` e `GRANT` mínimos da V010 provados pelo `PostgresIntegrationTests`/cenário de
  isolamento (leitura/escrita por `organiza_ai_app`). **Pendente de CI — não concluído** (mesmo gate).
- [x] **CA-limite** — nome com 60 caracteres é aceito e 61 é 400; `categoriaPaiId` no limite do `long`
  inexistente → 404; acentos e NFC preservados; `Long.MAX_VALUE` em `categoriaPaiId` não quebra a consulta.
- [x] **CA-isolamento** — nenhum id de espaço no request; listagem e busca filtram pelo espaço do usuário; RLS
  no PostgreSQL (a parte RLS é coberta por CA12/CA13/CI).
- [x] **CA-flag** — CA10.
- [x] **CA-tarefas** — suíte existente (Tarefas, Admin, Conta, Módulos, Espaço, Contas) verde; nenhum teste
  enfraquecido.

## 7. Requisitos não-funcionais

- **Segurança/permissões:** Bearer obrigatório (qualquer conta ativa; sem RBAC extra); `espaco_id`/`usuario_id`
  sempre do servidor; RLS como segunda camada; 404 indistinguível; 409/422 sem detalhe interno; `Location`
  calculado pelo servidor e exposto no CORS; entrada validada na borda (nome, natureza, cor, ícone, pai,
  `versao`); sem segredo/log de conteúdo.
- **Dados pessoais e retenção:** nenhum dado pessoal novo além de nomes de categoria escolhidos pelo titular
  (não são dados de terceiros). Trilha com IP/UA limitados (45/255) e PII de retenção da F1-T03.
- **Performance:** listagem por `(espaco_id, natureza, categoria_pai_id, nome)`; busca por PK; sem N+1 (uma
  consulta de lista, uma de pai ao criar); conjunto padrão em lote na criação do espaço; rate limit O(1).
- **Concorrência:** `@Version` (RN-103) e 409 explícito; unicidade garantida pelo índice (PostgreSQL) e
  pré-checagem + tradução da violação nomeada (H2/PG).
- **Compatibilidade:** rotas novas e aditivas; Tarefas/Admin intocadas; V010 aditiva, sem DDL destrutivo.
- **Observabilidade:** sem log em caminho feliz; 429 não é erro interno; falhas inesperadas seguem no
  `ErrosFinancasApi`/`ErrosApi`.

## 8. Contrato da API

### 8.1 Rotas

| Método | Rota | Request | Response | Erros (`code`, status) |
|---|---|---|---|---|
| GET | `/api/financas/categorias` | query `incluirArquivadas` (opcional, padrão `false`) | 200 lista de categorias | 400 `REQUISICAO_INVALIDA` (query inválida); 401; 404 flag |
| GET | `/api/financas/categorias/{id}` | — | 200 categoria | 401; 404 `NAO_ENCONTRADO` (inexistente/outro espaço/flag) |
| POST | `/api/financas/categorias` | header `Idempotency-Key`, JSON de criação | 201 + `Location` + categoria | 400 `CHAVE_IDEMPOTENCIA_INVALIDA`/`DADOS_INVALIDOS`/`REQUISICAO_INVALIDA`; 401; 404 flag/pai; 415 `MIDIA_NAO_SUPORTADA`; 409 `CATEGORIA_DUPLICADA`/`CATEGORIA_ARQUIVADA` (pai arquivado); 422 `CHAVE_IDEMPOTENCIA_REUTILIZADA`/`NATUREZA_INCOMPATIVEL`/`NIVEL_CATEGORIA_INVALIDO`; 429 `MUITAS_REQUISICOES` |
| PUT | `/api/financas/categorias/{id}` | JSON de atualização (com `versao`) | 200 categoria | 400; 401; 404; 409 `CONFLITO_CONCORRENCIA`/`CATEGORIA_ARQUIVADA`/`CATEGORIA_DUPLICADA`; 415; 422 `NATUREZA_INCOMPATIVEL`; 429 |
| DELETE | `/api/financas/categorias/{id}` | — | 204 | 401; 404; 409 `CONFLITO_CONCORRENCIA`/`CATEGORIA_COM_SUBCATEGORIAS`; 429 |
| POST | `/api/financas/categorias/{id}/arquivar` | — | 200 categoria | 401; 404; 409 `CONFLITO_CONCORRENCIA`/`CATEGORIA_COM_SUBCATEGORIAS`; 429 |
| POST | `/api/financas/categorias/{id}/desarquivar` | — | 200 categoria | 401; 404; 409 `CONFLITO_CONCORRENCIA`/`CATEGORIA_ARQUIVADA` (pai arquivado); 429 |

`Content-Type` de sucesso: `application/json`. Erros: `application/problem+json`. Sem `espacoId`/`usuarioId` em
query, corpo ou path (exceto o id da própria categoria e o `categoriaPaiId`).

### 8.2 Corpos

**Criação** (`POST`, `application/json`):
```json
{
  "nome": "Mercado",
  "natureza": "DESPESA",
  "categoriaPaiId": 12,
  "cor": "#DC2626",
  "icone": "utensils"
}
```
`categoriaPaiId` é opcional (ausente/nulo = raiz). `cor`/`icone` são opcionais. `natureza` é obrigatória e,
quando há pai, precisa ser igual à dele. `nome` até 60, NFC, sem controle/invisíveis/`<`/`>`, com ao menos uma
letra ou número.

**Resposta de categoria** (201/200):
```json
{
  "id": 34,
  "nome": "Mercado",
  "natureza": "DESPESA",
  "categoriaPaiId": 12,
  "cor": "#DC2626",
  "icone": "utensils",
  "arquivada": false,
  "arquivadoEm": null,
  "versao": 0,
  "criadoEm": "2026-11-29T15:04:05.123456Z",
  "atualizadoEm": "2026-11-29T15:04:05.123456Z"
}
```

**Atualização** (`PUT`, substituição de nome/cor/ícone; `natureza`/`categoriaPaiId` opcionais e imutáveis):
```json
{
  "nome": "Supermercado",
  "natureza": "DESPESA",
  "categoriaPaiId": 12,
  "cor": null,
  "icone": "utensils",
  "versao": 3
}
```
`natureza` divergente → 422 `NATUREZA_INCOMPATIVEL`; `categoriaPaiId` divergente → 400 `VALOR_INVALIDO` no
campo (o `null` explícito numa filha também é divergência; na raiz ele é aceito e não altera nada); `versao`
ausente → 400 `DADOS_INVALIDOS`.

**201 com `Location`**:
```http
HTTP/1.1 201 Created
Location: /api/financas/categorias/34
Content-Type: application/json

{"id":34, ...}
```

**409 — nome duplicado no mesmo nível**:
```json
{
  "type": "https://organizaai.evox.net.br/erros/categoria-duplicada",
  "title": "Categoria duplicada",
  "status": 409,
  "detail": "Já existe uma categoria com esse nome neste nível.",
  "message": "Já existe uma categoria com esse nome neste nível.",
  "code": "CATEGORIA_DUPLICADA",
  "instance": "/api/financas/categorias",
  "errors": [{"campo": "nome", "mensagem": "Já existe uma categoria com esse nome neste nível."}]
}
```

**409 — categoria com subcategorias**:
```json
{
  "type": "https://organizaai.evox.net.br/erros/categoria-com-subcategorias",
  "title": "Categoria com subcategorias",
  "status": 409,
  "detail": "Exclua ou arquive as subcategorias antes.",
  "message": "Exclua ou arquive as subcategorias antes.",
  "code": "CATEGORIA_COM_SUBCATEGORIAS",
  "instance": "/api/financas/categorias/12"
}
```

**404 com a flag desligada** — idêntico ao 404 de rota inexistente (inclusive para método/mídia não
suportados); sem `Allow`/`Accept`:
```json
{
  "type": "https://organizaai.evox.net.br/erros/nao-encontrado",
  "title": "Não encontrado",
  "status": 404,
  "detail": "Recurso não encontrado.",
  "message": "Recurso não encontrado.",
  "code": "NAO_ENCONTRADO",
  "instance": "/api/financas/categorias"
}
```

### 8.3 Conjunto padrão (RF-021)

Criado junto do espaço pessoal, sem trilha, com estas raízes e filhas (cor/ícone definidos no catálogo do
código):

| Natureza | Raiz | Filhas |
|---|---|---|
| DESPESA | Moradia | Aluguel, Condomínio, Energia, Água, Internet |
| DESPESA | Alimentação | Mercado, Restaurantes, Delivery |
| DESPESA | Transporte | Combustível, Transporte público, Estacionamento |
| DESPESA | Saúde | Farmácia, Consultas, Plano de saúde |
| DESPESA | Educação | Cursos, Material escolar |
| DESPESA | Lazer | Streaming, Viagens, Hobbies |
| DESPESA | Compras | Roupas, Eletrônicos, Casa |
| DESPESA | Outros | — |
| RECEITA | Salário | — |
| RECEITA | Freelance | — |
| RECEITA | Investimentos | Dividendos |
| RECEITA | Vendas | — |
| RECEITA | Outros | — |

Total: **36 categorias** (30 de despesa, 6 de receita). Todas são linhas comuns, editáveis, arquiváveis e
excluíveis; excluir uma padrão não a recria.

## 9. Impacto por camada

- **API**
  - `database/migrations/V010__financas_categorias.sql` (novo): tabela, FK composta espaço/pai + `UNIQUE
    (espaco_id, id)` + `CHECK` de auto-referência, FK do pai `RESTRICT`, índices únicos (raiz e filha), índice de
    listagem, índice de apoio `(categoria_pai_id)`, RLS `FORCE`, 4 políticas por `app.espaco_id`,
    `GRANT SELECT/INSERT/UPDATE/DELETE` + sequence + `REVOKE TRUNCATE` ao `organiza_ai_app`, `SELECT` ao
    `organiza_ai_backup` (se existirem). Aditiva e idempotente.
  - `financas/model/CategoriaFinanceira`, `NaturezaCategoria` (novos); `EntidadeAuditada` ganha
    `CATEGORIA_FINANCEIRA`.
  - `financas/repository/CategoriaFinanceiraRepository` (novo): por espaço, por id+espaço, por pai, unicidade e
    contagem.
  - `financas/dto` (novos): criação e resposta em record, atualização em classe com marcador de presença de
    `categoriaPaiId` (ausente ≠ `null` explícito); entidade nunca serializada.
  - `financas/dominio` (novos): `CategoriaNaoEncontradaException` (404), `CategoriaDuplicadaException` (409),
    `CategoriaComSubcategoriasException` (409), `CategoriaArquivadaException` (409),
    `NaturezaIncompativelException` (422), `NivelCategoriaInvalidoException` (422) — todas `ErroDominio`.
  - `financas/service/CategoriaFinanceiraService` (novo): CRUD transacional com `ContextoEspacoRls`, regras de
    hierarquia/unicidade, `@Version` e trilha.
  - `financas/service/CategoriasPadrao` + `CategoriasPadraoService` (novos): catálogo fixo e semeadura na
    criação do espaço; `CriacaoEspacoPessoal` chama a semeadura na mesma transação.
  - `financas/controller/CategoriaFinanceiraController` (novo): rotas, `@Valid`, `IdempotenciaFinanceira` na
    criação.
  - `financas/config/VerificacaoUsuarioRls`: `categorias_financeiras` na lista única.
  - `src/test`: `CategoriasFinanceirasApiTests`, `CategoriasFinanceirasConcorrenciaTests`,
    `CategoriasFinanceirasFlagDesligadaTests`, `CategoriasFinanceirasMapeamentoTests`, `CategoriasBaseTests`,
    `CategoriasPadraoTests`; atualização de `ContasFinanceirasFlagDesligadaTests`/`ContasBaseTests` e dos testes
    PostgreSQL (initdb, cenário de isolamento e fluxo de categorias).
- **Web:** concluída (`F1-T02-web`) — `financas/models/categoria-financeira.ts`,
  `financas/services/categoria-financeira.service.ts`, `financas/components/financas-nav` e
  `financas/pages/categorias` (lista em dois níveis agrupada por natureza, criação de raiz e subcategoria com
  `Idempotency-Key`, edição com `versao`, arquivamento e exclusão); rota `/financas/categorias` e o aviso de nome
  reservado por categoria arquivada.
- **Mobile:** pendente (`F1-T02-mobile`) no repositório `organiza-ai`; o contrato da §8 é a fonte.
- **Skills:** `ds-code-java`, `ds-database`, `organiza-financas-backend`, `ds-security`, `ds-privacy`,
  `ds-testing`, `ds-api`.
- **Threat model:** atualizar a linha de tabelas financeiras (V010) e a cobertura de isolamento.
- **ADR:** nenhuma nova — ADR-0005/0006/0007/0008 decidem o desenho; as escolhas de contrato e implementação
  ficam em `docs/auto/DECISOES-F1.md` (D45–D61).

## 10. Testes esperados

| Cenário | Camada | Tipo | Regra |
|---|---|---|---|
| Criar raiz → 201, `Location`, corpo e trilha `CRIAR` | API | HTTP H2 | RF-05/09, CA1 |
| Replay da mesma chave → mesmo id/Location e sem novo efeito; conteúdo divergente → 422 | API | HTTP H2 | RN-100/101, CA2 |
| `POST` sem chave/chave inválida → 400 **sem** criar espaço nem as 36 categorias | API | HTTP H2 | RN-100, CA2 |
| `PUT` com `categoriaPaiId` divergente ou `null` explícito numa filha → 400; mesmo pai → 200; raiz com `null` → 200 | API | HTTP H2 | RC-04, CA5 |
| Criar filha → 201 com `categoriaPaiId`; filha de filha → 422; pai de outro espaço → 404 | API | HTTP H2 | RF-10, RN-070, CA3 |
| Conjunto padrão: 36 categorias no primeiro acesso, segunda chamada não duplica, excluir não recria | API | HTTP H2 | RF-12, CA4 |
| `PUT` com versão atual → 200 + `versao+1` + trilha; versão antiga → 409; natureza/pai divergentes → 422/400 | API | HTTP H2 | RN-103, CA5 |
| Arquivar raiz com filha ativa → 409; arquivar/desarquivar e bloqueio de edição; filha sob raiz arquivada → 409 | API | HTTP H2 | RF-08, CA6 |
| Excluir → 204 + trilha; segunda → 404; raiz com filha → 409; ordem filha→raiz → 204 | API | HTTP H2 | RF-07, CA7 |
| Categoria de outro usuário: GET/PUT/DELETE/arquivar → 404 e nada muda | API | HTTP H2 | RF-04, CA8 |
| Validações de nome/natureza/cor/ícone/pai/versão/duplicidade → 400/409/422 sem gravar | API | HTTP H2 | RC-03/RC-04, CA9 |
| Flag desligada: rotas e 405 → 404 igual ao de rota inexistente, sem `Allow`/`Accept`; 415 de mídia é uniforme da borda; sem token 401 | API | HTTP H2 | RF-13, CA10 |
| Concorrência: duas criações do mesmo nome → 201/409; dois PUTs com a mesma versão → 200/409; arquivar/excluir sem 500 | API | H2 transações reais | RN-103/CA5, CA7 |
| Corrida arquivar raiz × criar filha: a criação espera a trava, recebe 409 e não nasce filha ativa sob raiz arquivada | API | H2 transações reais | RF-08, RN-070, CA6 |
| Tipos JDBC do mapeamento e DDL da V010 | API | JUnit | RF-01, RC-01 |
| Guarda estática da V010 (colunas, CHECK, índice único, RLS, `GRANT`, lista de startup, sem destrutivo) | Repo | JUnit | RF-02/14 |
| Catálogo padrão: 2 níveis, naturezas coerentes, nomes únicos, slug/cor válidos | Repo | JUnit | RF-12, RC-06 |
| Semeadura: lote com um `flush`, guarda por contagem e violações (incluindo unicidade de nome) propagam — fail closed | Service | JUnit | RF-12, RC-06, A4 |
| Detecção de constraint por SQLState + nome (`23503`/`_fkey`, `23505` de nome) sem substring genérica | Service | JUnit | RF-05/07, CA7 |
| Suíte existente (Tarefas/Admin/Conta/Módulos/Espaço/Contas/Idempotência) verde | API | suíte | RF-15, CA-tarefas |
| RLS/`FORCE`/índice parcial/FK composta/`CHECK`/cascade e fluxo de categorias no PostgreSQL | Banco | Testcontainers | RF-02/14, CA12/CA13 |
| Duas criações concorrentes da mesma raiz via API no PostgreSQL → 201/409 | Banco | Testcontainers | D53, CA12 |
| Gate `--backend` e `--postgres` | repo | script | DoD |

Execução em 2026-11-29 (rodada de correções da revisão/auditoria): `bash scripts/verify-premium.sh` **full verde**
— **306 testes H2**, 0 falhas/erros/skips, e frontend/Admin verdes. Destaques: `CategoriasFinanceirasApiTests`
(17 — criação/`Location`/trilha, replay/422, filha/terceiro nível/natureza/pai alheio, conjunto padrão de 36 e
exclusão que não recria, `PUT` com versão e campos imutáveis (inclusive `null` explícito na filha), arquivamento
com subcategorias, exclusão com filhas, isolamento, validações, NFC, ordem despesa/receita e raiz/filha, 405/415,
snapshot JSON), `CategoriasFinanceirasConcorrenciaTests` (5 — duplicidade de filha 201/409, dois `PUT` 200/409,
arquivamento e exclusão sem 500, arquivar raiz × criar filha com trava pessimista → 409 e zero filha ativa),
`CategoriasFinanceirasFlagDesligadaTests` (3 — 404 em todas as rotas, 405/415
sem `Allow`/`Accept`, 401), `CategoriasFinanceirasMapeamentoTests` (2), `CategoriasBaseTests` (4),
`CategoriasPadraoTests` (5), `RlsCoberturaMigracoesTests` (5 — a FK composta espaço/pai),
`CategoriaFinanceiraDeteccaoTests` (4 — SQLState + nome, sem substring), `CategoriasPadraoServiceTests` (5 —
guarda/lote/propagação fail closed) e o caso de categorias no `LimiteEscritasFinanceirasApiTests` (a 4ª escrita
com limite 3 vira 429 e o GET continua liberado). O gate PostgreSQL continua **pendente de CI/Docker**
(Testcontainers/Ryuk no Colima), como nas tarefas anteriores; a evidência de RLS/`FORCE`/índice parcial/FK
composta/`CHECK`/cascade e da corrida de raiz da V010 fica no job `web-postgres`
(`bash scripts/verify-premium.sh --postgres`), que executa
**30 testes** e os mantém ignorados no ambiente local.

## 12. Entrega da parte `-api` (F1-T02-api)

- **Migration:** `V010__financas_categorias.sql` com RLS `FORCE`/4 políticas, índices únicos (inclusive o parcial
  das raízes), `GRANT` mínimo, `versao`, FK do pai `RESTRICT`, FK composta `(espaco_id, categoria_pai_id)` +
  `UNIQUE (espaco_id, id)`, `CHECK` de auto-referência e índice de apoio `(categoria_pai_id)`; a
  exclusão de conta remove filhas e raízes antes do espaço (H2 e PostgreSQL).
- **API:** CRUD e arquivamento em `/api/financas/categorias`, `Idempotency-Key` validada antes de resolver o
  espaço (sem efeito quando ausente/inválida) com replay de `Location`, `versao` no `PUT` (e `categoriaPaiId`
  `null` explícito recusado na filha), erros novos (409/422) e trilha `auditoria_financeira`
  (`CATEGORIA_FINANCEIRA`).
- **Conjunto padrão:** catálogo fixo de 36 categorias (30 de despesa, 6 de receita) semeado na criação do
  espaço, sem trilha, sem recriar depois de excluído e com falha fechada: uma violação de integridade propaga e
  desfaz espaço + categorias (não há no-op de "já semeado").
- **Concorrência da hierarquia:** arquivar raiz × criar filha (e desarquivar filha) usam travas pessimistas
  (`PESSIMISTIC_WRITE` na raiz no arquivamento; `PESSIMISTIC_READ` no pai na criação/desarquivamento), provadas
  por teste de concorrência — sem filha ativa sob raiz arquivada.
- **Fora de escopo:** telas web/app (sub-tarefas próprias), lançamentos/orçamentos, teto/paginação de categorias
  (A3, decisão de produto com gatilho F1-T06/Fase 4) e backfill de espaços antigos de desenvolvimento.
- **Decisões:** D45–D61 em `docs/auto/DECISOES-F1.md`; pendências no fim do mesmo arquivo.
- **Evidência:** 306 testes H2 verdes no gate `full` (2026-11-29); PostgreSQL 17 **pendente de CI/Docker**
  (CA12/CA13), condição de merge.

## 11. Questões em aberto

Nenhuma. Spec **aprovada em 2026-11-29 (modo autônomo)**; decisões em `docs/auto/DECISOES-F1.md` (D45–D60) e
pendências no fim do mesmo arquivo.

**Pendências registradas (sem código nesta parte):**

- **CA12/CA13 — evidência PostgreSQL:** pendentes de CI/Docker (job `web-postgres`); são condição de merge, não
  critério concluído.
- **Teto/paginação de categorias (auditor A3, baixo):** decisão de produto com gatilho na F1-T06 (histórico) ou
  no início da Fase 4; a lista atual não pagina.
- **Nome arquivado reservado no `-web` (reviewer #9, baixo):** a unicidade mantém o nome ocupado depois de
  arquivar e a lista padrão esconde a arquivada; a tela `F1-T02-web` precisa explicar o 409 ao usuário.
  **Resolvido na F1-T02-web (D64):** o filtro "Mostrar arquivadas" vem ligado e o 409 `CATEGORIA_DUPLICADA` ganha a
  explicação de que o nome está reservado por uma categoria arquivada no mesmo nível.

## 13. Entrega da parte `-web` (F1-T02-web)

- **Rota:** `/financas/categorias` (lazy, filha do `AppShellComponent`, com `financasGuard`); a sub-navegação
  `app-financas-nav` (`Contas` · `Categorias`) aparece no topo das duas telas para a tela nova não ficar órfã.
  `/financas` continua abrindo `contas` (D27) e o menu de Tarefas não mudou.
- **Tela (`financas/pages/categorias`):** lista em dois níveis agrupada por natureza (despesa → receita) com raízes
  e filhas na ordem do servidor; "Mostrar arquivadas" ligado por padrão e badge "Arquivada"; criação de raiz e de
  subcategoria (atalho "Adicionar subcategoria" na raiz, que herda a natureza), `Idempotency-Key` por envio com
  reuso seguro na retentativa, edição de nome/cor/ícone com a `versao` lida, arquivar/desarquivar e exclusão com
  confirmação (foco no "Confirmar", `Escape` cancela, foco devolvido ao "Excluir" e ao título da lista).
- **Contrato de escrita:** `PUT` envia só `nome`, `cor`, `icone` e `versao` — `natureza` e `categoriaPaiId` são
  imutáveis e ficam de fora (o RC-04 os aceita opcionais e o `null` explícito numa filha seria 400). A tela mostra
  natureza/nível como texto fixo e explica que não mudam depois de criados.
- **Erros:** Problem Details por campo (`nome`, `natureza`, `categoriaPaiId`, `cor`, `icone`) com `aria-invalid`/
  `aria-describedby`; 409/422 do servidor exibidos sem detalhe interno; `CATEGORIA_DUPLICADA` acrescido do aviso de
  nome reservado por arquivada (comparação NFC + `strip`, sensível a caixa — só para o texto, a autoridade segue no
  servidor); 409/404 na edição saem da edição e recarregam; 401 descarta o formulário e a chave pendente (W4).
- **Acessibilidade/UX:** pt-BR, estados carregando/vazio/erro/sucesso, `role="alert"` para erro e `role="status"`
  para sucesso, foco no primeiro inválido, ações bloqueadas durante operação em voo e recarga.
- **Testes:** `CategoriaFinanceiraService` (5), `FinancasNavComponent` (2), `CategoriasFinanceirasComponent` (25) e
  5 cenários em `financas.routes.spec.ts` (2 novos) — **34 testes** somados, suíte frontend **234 verdes** no gate
  `--frontend` (tsc + build + Karma) e nenhum teste existente enfraquecido. A rodada 1 da revisão renomeou o
  componente para não colidir com a tela de Tarefas e acrescentou: foco no título do formulário depois de salvar,
  contagem de subcategorias arquivadas ("N ativas · M arquivadas"), bloqueio de editar/enviar durante a recarga
  provado por mutação, 409 sem `message` sem o sufixo de arquivada e `/financas/categorias` com a flag desligada.
- **Decisões:** D62–D71 em `docs/auto/DECISOES-F1.md`; pendências no fim do mesmo arquivo.
- **Fora desta parte:** `-mobile`, teto/paginação da lista (A3; quando paginar, `montarSecoes` não pode descartar
  filha cuja raiz ficou fora da página), mover categoria de nível e qualquer mudança de contrato/backend/migration.
