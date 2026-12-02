# Spec F1-T03: Lançamentos de receita e despesa (CRUD com auditoria) + expurgo de PII da trilha

> Modelo `docs/specs/_TEMPLATE.md`. Terceira tabela de negócio do módulo Finanças: lançamentos de receita e
> despesa com conta, categoria, status pago/pendente, observação, trilha de auditoria e o primeiro job agendado do
> módulo (expurgo de IP/UA da trilha após 6 meses, DD-03). A parte `-api` entrega o contrato; `-web` e `-mobile`
> ficam para as respectivas sub-tarefas.

- **Status:** Aprovada (modo autônomo, 2026-11-29) · parte `-api` concluída em 2026-11-29, com as rodadas de
  correções da revisão e a verificação final de segurança (IDOR de `usuarioId` no corpo fechado pela **allowlist
  JSON em escritas** — form, multipart e `Content-Type` malformado → 415 — e prova A1 sob RLS com o role restrito;
  CAs que dependem de PostgreSQL **pendentes de CI**, ver CA13/CA14) · parte `-web` concluída em 2026-11-29 (§13);
  `-mobile` pendente no repositório `organiza-ai`
- **Data:** 2026-11-29 · **Aprovada em:** 2026-11-29 (modo autônomo) · **Responsável:** dono do produto
- **Tarefa:** F1-T03 · **Fase:** 1 · **Prioridade:** P0 · **Release:** 4.0
- **Requisitos:** RF-030, RF-031, RF-033, RF-022 (categoria em uso), RF-001 (espaço), RNF-16 (isolamento) ·
  **Regras:** RN-001, RN-005, RN-010 (referência do saldo inicial), RN-012, RN-014 (aviso), RN-070, RN-071,
  RN-100/RN-101 (idempotência), RN-103 (concorrência), RN-110, RN-112 (auditoria) · **ADRs:** 0002, 0003, 0004,
  0005, 0006, 0007, 0008, 0009, **0012** (primeiro job e expurgo de PII)
- **Sub-tarefas:** `F1-T03-api` (organiza-ai-web, **concluída**) · `F1-T03-web` (organiza-ai-web, **concluída** em
  2026-11-29, §13) · `F1-T03-mobile` (organiza-ai, pendente)
- **Depende de:** F1-T01 ✅ (`contas_financeiras`, trilha, rate limit), F1-T02 ✅ (`categorias_financeiras`,
  natureza), F0-T05 ✅ (espaço), F0-T06 ✅ (RLS), F0-T07 ✅ (`ErroDominio`, idempotência, `auditoria_financeira`),
  F0-T09 ✅ (threat model), DD-03 (retenção de IP/UA).

## 1. Problema e objetivo

A F1-T01 entregou contas e a F1-T02, categorias, mas o módulo ainda não registra **movimentação**: o usuário não
consegue lançar uma receita ou despesa, ver o que já lançou, corrigir um valor, marcar como pago ou excluir. Sem
lançamento não há saldo (F1-T05), relatório (Fase 3) nem orçamento (F2-T07). O `MODELO-DE-DADOS.md` já declara
`lancamentos`, e a `ADR-0008` permite editar/excluir lançamento digitado pelo usuário com trilha append-only; a
DD-03 exige que IP e user-agent da trilha sejam anulados após 6 meses.

**Objetivo:** entregar (a) a migration aditiva `V011` com `lancamentos` (RLS `FORCE`, quatro políticas por
`app.espaco_id`, `GRANT` mínimo, FKs compostas por espaço `RESTRICT`), (b) o CRUD autenticado de receita/despesa
com `Idempotency-Key` na criação, `versao` no `PUT` e trilha `CRIAR`/`ALTERAR`/`EXCLUIR`, (c) a validação de conta
e categoria do espaço, natureza compatível, moeda do lançamento e datas civis, (d) a exclusão de conta/categoria
bloqueada quando há lançamento (409, com arquivamento como caminho), (e) os limites de descrição/observação/corpo
(R6/D1) e (f) o **primeiro job agendado** do módulo: expurgo de IP/UA da trilha após 6 meses (DD-03), com uma
exceção estreita e testada ao append-only (ADR-0012). Sucesso observável: o usuário cria/edita/exclui receitas e
despesas pagas ou pendentes, a lista respeita o espaço, a trilha guarda antes/depois e a conta/categoria com
histórico não pode ser apagada por acidente.

## 2. Usuários e cenários

- **Pessoa (web/app):** "lanço um almoço de R$ 42,90 no cartão da conta corrente, categoria Alimentação, pago
  hoje; depois vejo a lista, corrijo a descrição e excluo um lançamento errado".
- **Pessoa com renda:** "registro o salário de R$ 5.000,00 como receita na conta corrente, pendente até cair".
- **Pessoa com duas abas:** "editei o mesmo lançamento em duas abas; a segunda recebe 409 e recarrega em vez de
  sobrescrever".
- **Pessoa com pressa:** "toquei em salvar duas vezes; o lançamento não duplicou".
- **Dono do produto/operação:** "a V011 é aditiva, entra antes do jar 4.0 e a API não sobe sem ela
  (`ddl-auto=validate`); a exclusão de conta continua funcionando (lançamentos saem antes de contas/categorias)".
- **Segurança/LGPD:** "lançamento de outro espaço responde 404 como inexistente; a trilha registra quem
  criou/alterou/excluiu; IP/UA antigos são anonimizados pela rotina e não podem ser reescritos pela aplicação".
- **Desenvolvedor (F1-T04+):** "o lançamento tem `tipo` extensível por migration, a FK composta por espaço e o
  padrão de RLS/idempotência/trilha está pronto para transferência (F1-T04), cartão (F2) e ajuste (F1-T07)".

## 3. Requisitos funcionais

| ID | Requisito | Prioridade |
|---|---|---|
| RF-01 | `V011__financas_lancamentos.sql` cria `lancamentos` conforme `MODELO-DE-DADOS.md` (colunas de receita/despesa, CHECKs, FK composta por espaço, índices), aditiva e idempotente | Must |
| RF-02 | A tabela nasce com `ENABLE`/`FORCE ROW LEVEL SECURITY`, quatro políticas por `app.espaco_id` e `GRANT` mínimo ao role da aplicação, na mesma migration (ADR-0006) | Must |
| RF-03 | `GET /api/financas/lancamentos` lista os lançamentos do espaço, ordenados por `data` desc e `id` desc; `GET /{id}` devolve um lançamento do espaço ou 404 | Must |
| RF-04 | `POST /api/financas/lancamentos` (Bearer + `Idempotency-Key`) cria receita/despesa e responde 201 com corpo e `Location`; repetir a chave devolve a mesma resposta sem criar de novo | Must |
| RF-05 | `PUT /api/financas/lancamentos/{id}` substitui tipo, descrição, valor, data, pago, conta, categoria e observação, exigindo a `versao` atual; versão vencida → 409 `CONFLITO_CONCORRENCIA` (RN-103) | Must |
| RF-06 | `DELETE /api/financas/lancamentos/{id}` exclui (204) e registra a trilha; id inexistente/outro espaço → 404 | Must |
| RF-07 | Toda criação/edição/exclusão grava `auditoria_financeira` (`CRIAR`/`ALTERAR`/`EXCLUIR`) com ator, IP/UA e snapshots `antes`/`depois` (RN-112, ADR-0008) | Must |
| RF-08 | Conta e categoria são obrigatórias e precisam ser do mesmo espaço; categoria com natureza diferente do tipo → 422 `NATUREZA_INCOMPATIVEL`; moeda divergente da conta → 422 `MOEDA_INCOMPATIVEL` | Must |
| RF-09 | Conta/categoria arquivada não aceita **novo** lançamento nem troca para ela (409); editar um lançamento que já usa a conta/categoria arquivada continua permitido | Must |
| RF-10 | Excluir conta ou categoria com lançamento responde 409 (`CONTA_COM_LANCAMENTOS`/`CATEGORIA_COM_LANCAMENTOS`), com arquivamento como caminho; a exclusão de conta remove os lançamentos antes de categorias/contas | Must |
| RF-11 | Entrada limitada na borda: descrição até 200 e observação até 2000 (NFC, sem controle/invisíveis na descrição), valor em centavos inteiro e > 0, datas `AAAA-MM-DD` no ano 0001–9999, corpo declarado até 64 KB → 413 `CORPO_MUITO_GRANDE` | Must |
| RF-12 | IP e user-agent de `auditoria_financeira` com mais de 6 meses são anulados por job agendado do backend (DD-03, ADR-0012), sem alterar nenhuma outra coluna e sem tocar em linha recente | Must |
| RF-13 | Guarda estática reprova log (no pacote `financas`) de valor, descrição, saldo, e-mail, senha, token, IP ou user-agent; `show-sql`/`format_sql` continuam desligados | Must |
| RF-14 | Com a flag desligada, qualquer método em rota de lançamentos responde o mesmo 404 do guard — o 405 continua 404; o **415 de mídia** é uniforme da allowlist do `AutorizacaoFilter` (antes do guard, sem revelar a rota) (R7); sem token → 401 | Must |
| RF-15 | O lançamento novo entra em `VerificacaoUsuarioRls.TABELAS_FINANCEIRAS` e no initdb do `PostgresIntegrationTests`; `RlsCoberturaMigracoesTests` continua verde | Must |
| RF-16 | Nenhuma rota, tela ou comportamento de Tarefas, Conta ou Admin muda; o núcleo continua sem importar `financas` | Must |

## 4. Regras de negócio

- **RN-001/RN-005** todo valor é inteiro em centavos (`long`/`BIGINT`) com moeda ISO (`CHAR(3)`), nunca `float`;
  o `valorCentavos` do lançamento é **positivo** (`> 0`): o sinal vem do `tipo`/direção (RN-012) e é aplicado no
  cálculo de saldo (F1-T05). A moeda é a da conta (e do espaço até a F4-T03); `moeda` no request é opcional e
  divergente → 422 `MOEDA_INCOMPATIVEL`.
- **RN-012** `RECEITA` entra e `DESPESA` sai; a API guarda valor positivo e tipo, sem duplicar a direção.
- **RN-014** lançamento anterior à `dataSaldoInicial` da conta é **aceito** (não entra no saldo, F1-T05); o web/app
  avisa o usuário ao criar. A API não bloqueia nem inventa regra.
- **RN-070/RN-071** a categoria pode ser raiz ou filha, mas a natureza precisa ser a do tipo: receita só em
  categoria de receita e despesa só em despesa → 422 `NATUREZA_INCOMPATIVEL` no campo `categoriaId`.
- **RN-100/RN-101** a criação usa `Idempotency-Key` (mesma chave + mesmo corpo = replay com `Location`; conteúdo
  divergente = 422). A chave inválida é recusada **antes** de resolver o espaço (nenhum espaço/categoria padrão é
  criado por uma requisição inválida).
- **RN-103** `versao` obrigatória no `PUT`; divergência → 409; a corrida real do `@Version` também vira 409. A
  mensagem do conflito é do lançamento ("O lançamento foi alterado por outra sessão").
- **RN-110** lançamento digitado pelo usuário (pago ou pendente) pode ser editado/excluído. **RN-111** não se
  aplica nesta tarefa: não há lançamento importado/conciliado nem de fatura fechada até F3-T04/F2; a imutabilidade
  desses casos entra com a tarefa que os cria (o campo/estado não existe ainda).
- **RN-112/ADR-0008** criação/edição/exclusão gravam na trilha na mesma transação; `DELETE` grava `antes` e
  `depois` nulo. O histórico visível é F1-T06.
- **DD-03/ADR-0012** a trilha é append-only por privilégio, com **uma** exceção: o job pode anular somente
  `ip`/`user_agent` de linhas **do espaço em contexto** (`app.espaco_id`) com mais de 6 meses. A política de
  UPDATE é `TO organiza_ai_app`, exige `espaco_id = app.espaco_id`, `ocorrido_em < now() - interval '6 months'` e
  `WITH CHECK (ip IS NULL AND user_agent IS NULL)`; o grant é de coluna (`UPDATE (ip, user_agent)`), sem UPDATE
  de tabela. Um trigger `BEFORE UPDATE` (`trg_auditoria_financeira_somente_pii`) usa comparação genérica
  (`to_jsonb(NEW) - 'ip' - 'user_agent' - 'ator_usuario_id'` × `OLD`, cobrindo coluna futura sem lista fixa) e
  recusa qualquer mudança de conteúdo e qualquer escrita de PII nova, como defesa em profundidade para um role
  com UPDATE de tabela. A FK `ator_usuario_id ON DELETE SET NULL` da exclusão de conta dispara um UPDATE de
  integridade referencial (ignora a RLS) e o trigger aceita o ator indo a `NULL` (trilha de espaço que sobrevive
  a outro `DONO` preservada), recusando troca por outro usuário. O job percorre usuários → espaços, define o
  contexto de cada espaço e executa o UPDATE escopado **um espaço por transação** (`TransactionTemplate` com
  `REQUIRES_NEW`; sem `@Transactional` nos métodos autochamados); um espaço com problema não aborta o run. A
  condição do agendador/job usa o parser da flag (`TRUE`/`" true "` também ligam). `DELETE`/`TRUNCATE` da trilha
  continuam negados.
- **RN-001 (teto)** o `valorCentavos` do lançamento é positivo **e limitado a `10_000_000_000_000` centavos
  (R$ 100 bi)** — teto de negócio em `LimiteValorLancamento`, acima do qual a resposta é 400 (`DADOS_INVALIDOS`
  na borda, `VALOR_INVALIDO` no serviço). Protege as somas de saldo/relatório (F1-T05/Fase 3) e a precisão dos
  clientes (o teto cabe no inteiro seguro do JavaScript).
- **Autoria técnica** `lancamentos.criado_por`/`atualizado_por` não podem contradizer o usuário do contexto:
  **as duas políticas** (INSERT e UPDATE) exigem `criado_por` e `atualizado_por` nulos ou iguais a
  `app.usuario_id` (defesa em profundidade da trilha; o serviço sempre grava o autenticado). A anulação pela FK
  `ON DELETE SET NULL` na exclusão de conta ignora a RLS e é provada no PostgreSQL (autoria fica `NULL`, o
  lançamento e a trilha permanecem).
- Regras de contrato (RC) desta spec:
  - **RC-01** `lancamentos` (F1-T03): `id`, `espaco_id` (FK `ON DELETE CASCADE`), `tipo VARCHAR(20)` com `CHECK`
    (`RECEITA`,`DESPESA` — os demais tipos entram com F1-T04/F1-T07/F2/F3 por migration aditiva),
    `descricao VARCHAR(200) NOT NULL`, `valor_centavos BIGINT NOT NULL CHECK (> 0)`,
    `moeda CHAR(3) NOT NULL`, `data DATE NOT NULL`, `pago_em DATE` (`NULL` = pendente),
    `conta_id BIGINT` e `categoria_id BIGINT` (obrigatórios no contrato e garantidos pelo CHECK de tipo),
    `observacao TEXT`, `criado_por`/`atualizado_por` (FK `usuarios` `ON DELETE SET NULL`),
    `criado_em`/`atualizado_em TIMESTAMPTZ NOT NULL`, `versao INTEGER NOT NULL DEFAULT 0` (RN-103).
    A coluna `chave_idempotencia` do modelo **não** é criada: o mecanismo é `chaves_idempotencia` (F0-T07).
  - **RC-02** FKs compostas por espaço: `(espaco_id, conta_id) → contas_financeiras(espaco_id, id)` e
    `(espaco_id, categoria_id) → categorias_financeiras(espaco_id, id)`, ambas `ON DELETE RESTRICT`, com nomes
    `fk_lancamentos_conta_espaco_fkey`/`fk_lancamentos_categoria_espaco_fkey` (o id sozinho não cruza espaço).
    Destino em `contas_financeiras`: `UNIQUE (espaco_id, id)` acrescentado na V011; em `categorias_financeiras` o
    único já existe desde a V010. As colunas ficam `NULL` no banco (compra no cartão/transferência futuras), mas
    o CHECK do tipo atual exige conta/categoria para `RECEITA`/`DESPESA`; o serviço sempre exige as duas.
  - **RC-03** índices: `(espaco_id, data DESC, id DESC)` para a lista, `(espaco_id, conta_id, data)` e
    `(espaco_id, categoria_id, data)` para as FKs compostas/saldo/categoria. **Sem índice novo na trilha:** o
    expurgo filtra `espaco_id + ocorrido_em` e usa o `idx_auditoria_financeira_espaco_data (espaco_id,
    ocorrido_em DESC)` da V008; um índice global em `(ocorrido_em)` seria redundante para o job e custaria
    escrita na tabela append-only.
  - **RC-04** rotas sob `/api/financas/lancamentos`; `espaco_id` nunca vem do cliente; 404 é a resposta para
    "não é seu" e "não existe" (lançamento, conta ou categoria). A lista não expõe espaço/dono nem dados internos.
  - **RC-05** `tipo` é enum (`TipoLancamento` só `RECEITA`/`DESPESA` nesta tarefa); json desconhecido é 400
    `DADOS_INVALIDOS`. `descricao` segue a defesa de texto das contas (NFC, sem controle/invisíveis/`<`/`>`, ao
    menos uma letra/número, até 200). `observacao` é opcional, até 2000, NFC, sem controle (exceto
    `\n`/`\t`/`\r`), sem invisíveis e **sem `<`/`>`** (mesma defesa da descrição: o texto é devolvido cru para
    web/app e não pode virar HTML). `valorCentavos` é número inteiro JSON `> 0` e `<= 10_000_000_000_000`
    (`@CentavosInteiros(positivo=true, maximo=...)`); decimal, string, zero, negativo, acima do teto e fora do
    `long` são 400 com o campo (sem coerção do Jackson).
    `data`/`pagoEm` são `AAAA-MM-DD` no ano 0001–9999 (`@DataCalendarioIso`); `pagoEm` nulo = pendente.
  - **RC-06** `PUT` é substituição completa (tipo, descrição, valor, data, `pagoEm`, conta, categoria,
    observação) + `versao`; `moeda` é opcional e precisa ser igual à da conta. Conta/categoria arquivada: novo
    lançamento ou troca para ela é 409; manter a já usada é permitido (histórico editável). Arquivar conta ou
    categoria não altera lançamentos existentes.
  - **RC-07** exclusão: lançamento → 204 + trilha; segundo → 404; conta/categoria com lançamento → 409
    `CONTA_COM_LANCAMENTOS`/`CATEGORIA_COM_LANCAMENTOS`; sem lançamento continua 204. Exclusão de conta
    (`DELETE /usuarios/conta`) remove lançamentos → categorias (filhas/raízes) → espaço.
  - **RC-08** limites: corpo declarado acima de **64 KB** → 413 `CORPO_MUITO_GRANDE` (depois do guard da flag e
    **depois do rate limit**: o 413 consome uma escrita da cota, para um cliente não floodar o servidor com
    corpos gigantes sem limite). Corpo sem `Content-Length` (`Transfer-Encoding: chunked`) é limitado de verdade
    pelo `LimiteCorpoFinancasFiltro` (drena 64 KB + 1 e responde o mesmo 413, também consumindo a cota quando há
    identidade; **com a cota esgotada responde 429 `MUITAS_REQUISICOES` + `Retry-After`**, sem contar duas
    vezes); dentro do limite, o corpo é entregue ao MVC por um wrapper em memória. O `FormContentFilter` do
    Spring está desligado (`spring.mvc.formcontent.filter.enabled=false`): a API não usa formulários e um
    PUT/PATCH de formulário sem token não pode drenar o corpo antes do 401. **Escritas com corpo sob `/api/**`
    passam por uma allowlist de `Content-Type`**: a base (antes do `;`, `trim`, minúsculas) precisa ser
    `application/json`; form, multipart, `text/plain`, cabeçalho ausente e valor malformado recebem 415
    `MIDIA_NAO_SUPORTADA` ("Envie o conteúdo como application/json.") depois da autenticação/autorização e antes
    do controller, só pelos cabeçalhos e sem ler o corpo. A allowlist (em vez de listar tipos proibidos) fecha o
    valor malformado `application/x-www-form-urlencoded;=x`, que o Tomcat normaliza e parseia mas
    `MediaType.parseMediaType` rejeita; sem a regra, um `usuarioId` no corpo viraria `@RequestParam` (IDOR em
    rotas legadas como `POST /api/tarefas/{id}/restaurar`). JSON (inclusive `charset` e `chunked`) e escritas sem
    corpo (`DELETE` sem `Content-Length`/`Transfer-Encoding`) seguem normais; a importação multipart da F3-T04
    exigirá **carve-out explícito** (rota com `consumes` próprio e sem `@RequestParam` de usuário). O rate limit
    existente (DD-02) conta as escritas de lançamento; leituras não.
  - **RC-11** autoria técnica: **as duas** políticas (INSERT e UPDATE) de `lancamentos` exigem `criado_por` **e**
    `atualizado_por` nulos ou iguais a `app.usuario_id`; o serviço sempre grava o usuário autenticado e um SQL
    direto com o autor de outro usuário (em qualquer das colunas/operações) é `42501`. A anulação pela FK
    `ON DELETE SET NULL` na exclusão de conta ignora a RLS (comportamento do PostgreSQL) e é coberta no PG.
    **Consequência consciente para a Fase 4:** num espaço compartilhado, um `EDITOR` não conseguirá editar um
    lançamento criado pelo `DONO` (`42501` na política de UPDATE, que compara `criado_por` com o usuário do
    contexto). A **F4-T01** é a dona de rever a autoria por papel/membro (política própria ou trigger de
    imutabilidade de `criado_por`), como registrado no ADR-0008 e em `DECISOES-F1` (D104).
  - **RC-09** expurgo de PII: job `@Scheduled` (primeira execução após 1 h, depois a cada 24 h) condicionado à
    flag **no `@EnableScheduling` e no bean do job** (`CondicaoModuloFinancas`, o parser da flag — `TRUE` e
    `" true "` também ligam); percorre usuários → espaços e, no
    contexto de cada espaço, executa `UPDATE auditoria_financeira SET ip = NULL, user_agent = NULL WHERE espaco_id
    = ? AND ocorrido_em < corte AND (ip IS NOT NULL OR user_agent IS NOT NULL)` em **transação própria por espaço**
    (`TransactionTemplate` com `REQUIRES_NEW`; sem `@Transactional` nos métodos internos autochamados), com a
    contagem agregada no log; um espaço com problema não aborta o run. Os métodos internos (`expurgarEspaco`,
    `espacosDoUsuario`) são **package-private**: não existe caminho transacional externo para eles — fora do
    pacote só se alcança `expurgar()`/`expurgar(corte)`, que abrem o template e o contexto de RLS (ADR-0012 §6);
    o teste PG usa o caminho público inclusive para a falha isolada. Sem linha de trilha
    para o próprio expurgo (manutenção de sistema). O corte de 6 meses existe no serviço (`RETENCAO_MESES`) e na
    política; mudar a retenção exige migration + teste. O serviço recusa corte nulo ou posterior a agora − 6
    meses (a política do banco é a autoridade em produção).
  - **RC-10** sem dependência nova; sem cache; migrations manuais e aditivas; nenhum arquivo de Tarefas/Admin.

## 5. Fora de escopo

- `F1-T03-web` e `F1-T03-mobile` (telas/formulários/listas nos clientes); o contrato da §8 é a fonte.
- Transferência (F1-T04), ajuste de saldo (F1-T07), cartão/fatura (F2), parcelamento (F2-T04), recorrência
  (F2-T05), rateio/tags/anexos (F2-T11), importação/estorno (F3) e saldos realizado/previsto (F1-T05).
- Filtros, busca, paginação, ações em lote e histórico visível de alterações (RF-032/RF-033): F1-T06. A lista
  desta tarefa devolve todos os lançamentos do espaço em ordem fixa.
- Reatribuição automática de lançamentos ao excluir categoria (RF-022): o 409 explica e o usuário reclassifica/
  exclui manualmente; a ação em lote é F1-T06.
- Imutabilidade de lançamentos importados/conciliados e de fatura fechada (RN-111): F2/F3, quando esses
  lançamentos existirem.
- Retenção completa da trilha e decisão do espaço compartilhado (F3-T07/F4-T01); esta tarefa anonimiza só IP/UA.
- Multimoeda (F4-T03), espaço compartilhado (F4-T01), rate limit distribuído (R6) e criptografia do backup (R3).

## 6. Critérios de aceite

- [x] **CA1** — autenticado e com a flag ligada, `POST /api/financas/lancamentos` com `Idempotency-Key` e
  `{tipo:"DESPESA", descricao:"Almoço", valorCentavos:4290, data:"2026-11-29", pagoEm:"2026-11-29",
  contaId:1, categoriaId:2, observacao:"Restaurante"}` → 201, `Location: /api/financas/lancamentos/{id}`, corpo
  com `moeda` da conta, `versao:0`, e uma linha em `lancamentos` + uma em `auditoria_financeira` (`CRIAR`,
  entidade `LANCAMENTO_FINANCEIRO`).
- [x] **CA2** — repetir o mesmo POST com a mesma chave devolve o mesmo `id`/`Location` e não cria segundo
  lançamento nem segunda linha de trilha; conteúdo diferente com a mesma chave → 422
  `CHAVE_IDEMPOTENCIA_REUTILIZADA`; chave ausente/inválida → 400 **sem** criar espaço/categoria padrão.
- [x] **CA3** — `PUT` com a `versao` atual → 200 com `versao` incrementada e trilha `ALTERAR` com
  `antes`/`depois` (valor/descrição/data/pago/conta/categoria); repetir com a versão antiga → 409
  `CONFLITO_CONCORRENCIA` sem gravar; duas transações reais com a mesma versão → uma 200 e a outra 409.
- [x] **CA4** — `DELETE` → 204, some do `GET`, trilha `EXCLUIR` com o retrato anterior; segundo `DELETE` → 404.
- [x] **CA5** — `GET` lista por `data` desc/id desc, sem `espacoId`; `GET /{id}` de outro espaço → 404 igual a
  inexistente; a lista de cada usuário só tem os próprios lançamentos.
- [x] **CA6** — conta ou categoria de outro espaço/inexistente → 404 (`Conta não encontrada.`/
  `Categoria não encontrada.`), sem gravar; categoria de natureza diferente do tipo → 422
  `NATUREZA_INCOMPATIVEL` com `errors[].campo = categoriaId`; `moeda` divergente → 422 `MOEDA_INCOMPATIVEL`.
- [x] **CA7** — conta/categoria arquivada: `POST` novo → 409 `CONTA_ARQUIVADA`/`CATEGORIA_ARQUIVADA`; `PUT` que
  muda para uma arquivada → 409; `PUT` que mantém a arquivada já usada (só descrição/valor) → 200; desarquivar
  volta a permitir novo.
- [x] **CA8** — `DELETE /api/financas/contas/{id}` com lançamento → 409 `CONTA_COM_LANCAMENTOS`;
  `DELETE /api/financas/categorias/{id}` com lançamento → 409 `CATEGORIA_COM_LANCAMENTOS`; arquivar a conta/
  categoria → 200; excluir o lançamento e então a conta/categoria → 204; `DELETE /usuarios/conta` remove os
  lançamentos junto do espaço (lançamentos → categorias → contas).
- [x] **CA9** — validações: tipo desconhecido; descrição vazia/maior que 200/controle/invisíveis/`<`/`>`;
  valor decimal/string/zero/negativo/acima do teto/fora do `long` → 400 com campo; data/pagoEm impossível/fora do
  ISO → 400; observação > 2000 ou com invisível/controle/`<`/`>` → 400; `versao` ausente no `PUT`; todos sem
  gravar. A observação é recusada também pelo serviço (`VALOR_INVALIDO`, defesa em profundidade).
- [x] **CA10** — corpo declarado > 64 KB → 413 `CORPO_MUITO_GRANDE` (Problem Details), consumindo uma escrita da
  cota; corpo normal não é afetado; corpo em `chunked` (sem `Content-Length`) acima de 64 KB → o mesmo 413 (e um
  chunked normal continua 201); com a flag desligada a mesma requisição gigante (declarada ou chunked) → 404 do
  guard.
- [x] **CA11** — rate limit: escritas de lançamento contam no limite de 60/min (DD-02); a 61ª (aqui a 4ª com
  limite 3) → 429 `MUITAS_REQUISICOES` com `Retry-After`; `GET` não consome.
- [x] **CA12** — flag desligada: `GET`/`POST`/`PUT`/`DELETE` e 405 respondem o mesmo 404 de rota inexistente,
  sem `Allow`/`Accept`; sem token → 401. O 415 de mídia (CA-form) é do `AutorizacaoFilter` e responde **antes** do
  guard (regra de método/mídia, uniforme em toda a API e sem revelar a rota), portanto com a flag desligada uma
  escrita com corpo não JSON também é 415 — não é um caminho que vaze a existência da rota.
- [x] **CA-form (IDOR)** — escrita (`POST`/`PUT`/`PATCH`/`DELETE`) com corpo e `Content-Type` cuja base não é
  `application/json` (form-urlencoded, multipart, `text/plain`, ausente ou malformado como
  `application/x-www-form-urlencoded;=x`) depois do 401 → **415 `MIDIA_NAO_SUPORTADA`** ("Envie o conteúdo como
  application/json.") antes do controller, sem ler o corpo, em qualquer rota `/api/**` (inclusive inexistente);
  JSON (com `charset` e/ou `chunked`) e escritas sem corpo passam. B autenticado com form **ou multipart**
  `usuarioId=A` em `POST /api/tarefas/{id}/restaurar` não restaura a tarefa de A (continua na lixeira) e o caminho
  legítimo com `usuarioId` na query → 200; o mesmo vetor é recusado em Hábitos e Categorias. Sem token continua 401
  sem drenar o corpo.
- [x] **CA13** — expurgo de PII: em H2, linha com `ocorrido_em` de 7 meses tem `ip`/`user_agent` anulados e
  `entidade`/`antes`/`depois` intactos; linha recente e de outro espaço recente ficam; a segunda execução não
  altera nada; corte nulo/futuro é recusado e nada é anonimizado; um espaço com falha não aborta o run (unidade).
  Em PostgreSQL, a política restringe a atualização a linhas antigas **do espaço em contexto**, o grant é só de
  coluna, o `UPDATE` de outra coluna/DELETE continuam `42501` e o trigger recusa reescrever conteúdo/PII. O job
  roda **de verdade** com o role restrito (`organiza_ai_app`) na aplicação secundária pelo **caminho público**
  (`expurgar(corte)`, os métodos internos são package-private): linha antiga de **dois espaços** anonimizada nos
  dois, linha recente dos dois intacta, idempotência e um espaço com falha simulada que não derruba o outro
  (transação desfeita, contagem só do concluído); outro espaço não tocado no contexto alheio é provado em
  `PostgresRlsIsolationTests.expurgoDePiiDaTrilhaPorIdade`.
- [ ] **CA14** — PostgreSQL 17: `ddl-auto=validate` sobe com a V011, `FORCE`/4 políticas em `lancamentos`, a FK
  composta recusa conta/categoria de outro espaço por SQL direto, a autoria (`criado_por`/`atualizado_por`) de
  outro usuário é `42501`, o cascade da exclusão de conta remove os lançamentos, a exclusão de conta/categoria
  com lançamento é 409 e a política/trigger de expurgo se comportam como em CA13. **A1 sob RLS:** com o role
  restrito, apagar a conta de um titular cujo espaço sobrevive a outro `DONO` anula `ator_usuario_id`,
  `criado_por` e `atualizado_por` pela FK, mantém conteúdo/lançamento e não toca no outro espaço
  (`PostgresRlsIsolationTests.exclusaoDeContaAnulaAutoriaSobRlsComRoleRestrito`). **Pendente de CI — não
  concluído** (`bash scripts/verify-premium.sh --postgres`, job `web-postgres`): os testes PG ficam ignorados
  neste ambiente (Ryuk/Colima); é condição de merge.
- [x] **CA-limite** — o teto de R$ 100 bi em centavos (`10_000_000_000_000`) é aceito e devolvido/gravado sem
  truncar; `teto + 1` e `Long.MAX_VALUE` → 400 com o campo (nenhum cálculo); `0`/negativo → 400; descrição com
  200 e observação com 2000 são aceitas; 201/2001 → 400; data `0001-01-01`/`9999-12-31` aceita e
  `+999999999-12-31` → 400; pago/pendente (`pagoEm` nulo) ida e volta.
- [x] **CA-isolamento** — nenhum id de espaço no request; listagem/busca/escrita filtram pelo espaço; a RLS é a
  segunda camada (CA14/CI).
- [x] **CA-flag** — CA12.
- [x] **CA-tarefas** — suíte existente (Tarefas, Admin, Conta, Módulos, Espaço, Contas, Categorias, Idempotência,
  Rate limit) verde; nenhum teste enfraquecido.

## 7. Requisitos não-funcionais

- **Segurança/permissões:** Bearer obrigatório (qualquer conta ativa; sem RBAC extra); `espaco_id`/`usuario_id`
  sempre do servidor; RLS como segunda camada; 404 indistinguível; 409/422 sem detalhe interno; entrada validada
  na borda (tipo, texto, centavos, datas, ids, moeda, `versao`); trilha append-only com a exceção estreita de
  PII (ADR-0012); sem segredo/log de conteúdo.
- **Dados pessoais e retenção:** a descrição/observação são dados pessoais do titular (não de terceiros);
  IP/UA da trilha são anonimizados após 6 meses (DD-03/ADR-0012); a trilha em si segue na F3-T07; a exclusão de
  conta remove lançamentos e trilha (hoje espaço pessoal; F4-T01 revisa).
- **Performance:** lista por `(espaco_id, data DESC, id DESC)`; criação/edição por PK; FKs apoiadas por índice;
  expurgo por `(espaco_id, ocorrido_em DESC)` da V008 (um espaço por transação); sem N+1; a lista não pagina
  (volume do MVP; F1-T06 decide paginação — risco aceito registrado em `DECISOES-F1`/PROGRESS).
- **Concorrência:** `@Version` (RN-103) e 409 explícito; idempotência com uma linha por `(espaco_id, chave)`;
  expurgo idempotente por natureza (UPDATE condicional).
- **Compatibilidade:** rotas novas e aditivas; Tarefas/Admin intocadas; V011 aditiva, sem DDL destrutivo
  (acrescenta um único `UNIQUE (espaco_id, id)` em `contas_financeiras`, necessário à FK composta).
- **Observabilidade:** sem log em caminho feliz; o job loga só a contagem quando anonimiza (sem valor/descrição/
  e-mail/IP/UA); 429/413 não são erros internos; falhas inesperadas seguem no `ErrosFinancasApi`/`ErrosApi`.

## 8. Contrato da API

### 8.1 Rotas

| Método | Rota | Request | Response | Erros (`code`, status) |
|---|---|---|---|---|
| GET | `/api/financas/lancamentos` | — | 200 lista de lançamentos (data desc, id desc) | 401; 404 flag |
| GET | `/api/financas/lancamentos/{id}` | — | 200 lançamento | 401; 404 `NAO_ENCONTRADO` (inexistente/outro espaço/flag) |
| POST | `/api/financas/lancamentos` | header `Idempotency-Key`, JSON de criação | 201 + `Location` + lançamento | 400 `CHAVE_IDEMPOTENCIA_INVALIDA`/`DADOS_INVALIDOS`/`REQUISICAO_INVALIDA`/`VALOR_INVALIDO`; 401; 404 `NAO_ENCONTRADO` (conta/categoria/flag); 409 `CONTA_ARQUIVADA`/`CATEGORIA_ARQUIVADA`; 413 `CORPO_MUITO_GRANDE`; 415 `MIDIA_NAO_SUPORTADA`; 422 `CHAVE_IDEMPOTENCIA_REUTILIZADA`/`NATUREZA_INCOMPATIVEL`/`MOEDA_INCOMPATIVEL`; 429 `MUITAS_REQUISICOES` |
| PUT | `/api/financas/lancamentos/{id}` | JSON de atualização (com `versao`) | 200 lançamento | 400; 401; 404; 409 `CONFLITO_CONCORRENCIA`/`CONTA_ARQUIVADA`/`CATEGORIA_ARQUIVADA`; 413; 415; 422 `NATUREZA_INCOMPATIVEL`/`MOEDA_INCOMPATIVEL`; 429 |
| DELETE | `/api/financas/lancamentos/{id}` | — | 204 | 401; 404; 409 `CONFLITO_CONCORRENCIA`; 429 |

`Content-Type` de sucesso: `application/json`. Erros: `application/problem+json`. Sem `espacoId`/`usuarioId` em
query, corpo ou path (exceto o id do próprio lançamento, `contaId` e `categoriaId`). Escritas com corpo exigem
`application/json` (base antes do `;`): qualquer outra mídia é `415 MIDIA_NAO_SUPORTADA` no `AutorizacaoFilter`
(regra de toda a API), sem ler o corpo e sem virar `@RequestParam` (CA-form). A importação multipart futura
(F3-T04) terá carve-out próprio na rota, com `consumes` explícito e sem `@RequestParam` de usuário.

> **F1-T06 (lista):** a consulta filtrada/paginada é `GET /api/financas/lancamentos/consulta` (contrato na spec
> `F1-T06-lista-de-lancamentos.md` §8). A rota `GET /api/financas/lancamentos` desta spec continua como **array de
> compatibilidade**, agora limitada a 1.000 (acima → 422 `CONSULTA_MUITO_AMPLA`), com `Deprecation: true` e
> **query ignorada**; o CRUD, o `Location` e os erros desta spec não mudam.

### 8.2 Corpos

**Criação** (`POST`, `application/json`):

```json
{
  "tipo": "DESPESA",
  "descricao": "Almoço",
  "valorCentavos": 4290,
  "data": "2026-11-29",
  "pagoEm": "2026-11-29",
  "contaId": 12,
  "categoriaId": 34,
  "observacao": "Restaurante",
  "moeda": "BRL"
}
```

`tipo` só `RECEITA`/`DESPESA` nesta tarefa; `moeda` é opcional (ausente = moeda da conta; divergente = 422);
`pagoEm` ausente/nulo = pendente; `observacao` opcional; `descricao` até 200; `valorCentavos` inteiro > 0;
`data`/`pagoEm` `AAAA-MM-DD`.

**Resposta de lançamento** (201/200):

```json
{
  "id": 71,
  "tipo": "DESPESA",
  "descricao": "Almoço",
  "valorCentavos": 4290,
  "moeda": "BRL",
  "data": "2026-11-29",
  "pagoEm": "2026-11-29",
  "contaId": 12,
  "categoriaId": 34,
  "observacao": "Restaurante",
  "versao": 0,
  "criadoEm": "2026-11-29T15:04:05.123456Z",
  "atualizadoEm": "2026-11-29T15:04:05.123456Z"
}
```

`pagoEm` nulo = pendente. O espaço/dono não é exposto.

**Atualização** (`PUT`, substituição completa + `versao`):

```json
{
  "tipo": "DESPESA",
  "descricao": "Almoço de equipe",
  "valorCentavos": 5990,
  "data": "2026-11-29",
  "pagoEm": null,
  "contaId": 12,
  "categoriaId": 34,
  "observacao": null,
  "versao": 0
}
```

**201 com `Location`**:

```http
HTTP/1.1 201 Created
Location: /api/financas/lancamentos/71
Content-Type: application/json

{"id":71, ...}
```

**409 — conta/categoria com lançamentos**:
```json
{
  "type": "https://organizaai.evox.net.br/erros/conta-com-lancamentos",
  "title": "Conta com lançamentos",
  "status": 409,
  "detail": "Esta conta tem lançamentos. Arquive-a para manter o histórico.",
  "message": "Esta conta tem lançamentos. Arquive-a para manter o histórico.",
  "code": "CONTA_COM_LANCAMENTOS",
  "instance": "/api/financas/contas/12"
}
```

**413 — corpo acima do limite**:

```json
{
  "type": "https://organizaai.evox.net.br/erros/corpo-muito-grande",
  "title": "Corpo muito grande",
  "status": 413,
  "detail": "O corpo da requisição excede o limite de 64 KB.",
  "message": "O corpo da requisição excede o limite de 64 KB.",
  "code": "CORPO_MUITO_GRANDE",
  "instance": "/api/financas/lancamentos"
}
```

**404 com a flag desligada** — idêntico ao 404 de rota inexistente (inclusive para método/mídia não suportados);
sem `Allow`/`Accept` (mesmo corpo da F1-T02 §8).

### 8.3 Expurgo de PII (DD-03/ADR-0012)

Não há rota. O job roda na aplicação com a flag ligada, em transação própria **por espaço**, uma vez a cada 24 h
(primeira execução 1 h após o start): percorre os espaços no contexto de RLS e executa
`UPDATE auditoria_financeira SET ip = NULL, user_agent = NULL WHERE espaco_id = ? AND ocorrido_em < corte AND
(ip IS NOT NULL OR user_agent IS NOT NULL)`, corte = agora − 6 meses. A política de RLS (espaço + idade +
`WITH CHECK` nulo), o `GRANT` de coluna e o trigger `trg_auditoria_financeira_somente_pii` impedem qualquer outra
alteração; o trigger aceita o `ator_usuario_id` indo a `NULL` na exclusão de conta (UPDATE de integridade
referencial da FK, que ignora a RLS) e preserva a trilha do espaço que sobrevive. Um espaço com falha não
aborta o run e a contagem agregada vai para o log. O único caminho é o público (`expurgar()`/`expurgar(corte)`):
os métodos internos (`expurgarEspaco`, `espacosDoUsuario`) são package-private e só rodam dentro do
`TransactionTemplate` — não existe chamada transacional externa (ADR-0012 §6). O teste PG usa esse caminho com o
role restrito, dois espaços, linha recente intacta e falha simulada em um espaço.

## 9. Impacto por camada

- **API**
  - `database/migrations/V011__financas_lancamentos.sql` (novo): tabela, CHECKs, FKs compostas por espaço
    `RESTRICT`, `UNIQUE (espaco_id, id)` em `contas_financeiras`, índices, RLS `FORCE`, 4 políticas por
    `app.espaco_id` (INSERT/UPDATE com as **duas** colunas de autoria amarradas a `app.usuario_id`), `GRANT`
    mínimo, `SELECT` ao backup, exceção de PII (grant de coluna + política `TO organiza_ai_app` limitada a 6
    meses) e trigger `trg_auditoria_financeira_somente_pii` com comparação genérica (defesa em profundidade) —
    aditiva e idempotente, sem índice novo na trilha.
  - `financas/model/LancamentoFinanceiro`, `TipoLancamento` (novos); `EntidadeAuditada` ganha
    `LANCAMENTO_FINANCEIRO`; `ContaFinanceira` espelha `UNIQUE (espaco_id, id)`.
  - `financas/repository/LancamentoFinanceiroRepository` (novo): por espaço, por id+espaço, existência por
    conta/categoria e remoção por espaço.
  - `financas/dto` (novos): criação/atualização/resposta; `@CentavosInteiros` ganha a opção `positivo=true`.
  - `financas/dominio` (novos): `LancamentoNaoEncontradoException`, `ContaComLancamentosException`,
    `CategoriaComLancamentosException`; `NaturezaIncompativelException`/`ConflitoConcorrenciaException`/
    `ContaArquivadaException` ganham construtor com mensagem/campo (compatível com os usos atuais).
  - `financas/service/LancamentoFinanceiroService` (novo): CRUD transacional com `ContextoEspacoRls`, validação de
    conta/categoria/natureza/moeda/arquivamento, `@Version` e trilha.
  - `ContaFinanceiraService`/`CategoriaFinanceiraService`: 409 com lançamento (pré-checagem + FK nomeada);
    `ExclusaoContaFinancas`: remove lançamentos antes de categorias/contas.
  - `config/AutorizacaoFilter` (verificação final): **allowlist JSON para escritas com corpo** — base do
    `Content-Type` diferente de `application/json` (form, multipart, `text/plain`, ausente ou malformado) → 415
    depois do 401/RBAC e antes do controller, só pelos cabeçalhos — fecha o IDOR de `usuarioId` no corpo das rotas
    legadas de Tarefas/Hábitos/Categorias; JSON (com `charset`/`chunked`) e escrita sem corpo intactos.
  - `financas/service/ExpurgoPiiAuditoriaService` + `financas/config/ExpurgoPiiAuditoriaJob` +
    `FinancasAgendamentoConfig` (novos): `@Scheduled` condicionado à flag (no agendador **e** no bean do job),
    um espaço por transação, corte validado; métodos internos package-private (fronteira = `TransactionTemplate`);
    sem dependência nova.
  - `financas/config/LimiteCorpoFinancasInterceptor` + `LimiteCorpoFinancasFiltro` (novos) registrados/ordenados
    no `FinancasWebConfig`/filtros (o rate limit antes do limite declarado; o filtro de chunked depois da
    autorização); `VerificacaoUsuarioRls` ganha `lancamentos`.
  - `financas/dominio/LimiteValorLancamento` (novo): teto de R$ 100 bi em centavos para o lançamento; o
    `@CentavosInteiros` ganha `maximo()` (aditivo — contas mantêm o padrão `long`).
    **Revogado pela F1-T11/DD-05 (2026-12-02):** o padrão de `@CentavosInteiros` passa a ser o teto seguro
    `[-(2^53-1), 2^53-1]` e `saldoInicialCentavos` recusa fora dele com 400 por campo; o teto de R$ 100 bi do
    lançamento (e das transferências/ajustes) continua explícito e inalterado.
  - `financas/controller/LancamentoFinanceiroController` (novo): rotas, `@Valid`, `IdempotenciaFinanceira` na
    criação.
  - `src/test`: `LancamentosFinanceirosApiTests`, `LancamentosFinanceirosConcorrenciaTests`,
    `LancamentosFinanceirosExclusaoConcorrenciaTests` (editar × excluir com barreira no repositório),
    `LancamentosFinanceirosFlagDesligadaTests`, `LancamentosFinanceirosMapeamentoTests`, `LancamentosBaseTests`,
    `LancamentoValorPropriedadesTests`, `ExpurgoPiiAuditoriaTests`, `ExpurgoPiiAuditoriaServiceTests`,
    `ExpurgoPiiAuditoriaJobTests`, `LogFinanceiroGuardaTests` e os casos de 413/cota/chunked/form 415 em
    `LancamentosFinanceirosApiTests`/`LimiteEscritasFinanceirasApiTests`/`AutorizacaoFilterSegurancaTests`/
    `AutorizacaoFilterParametrosTests`; a regressão de Tarefas
    (`PremiumApiTests.formComUsuarioIdDeOutroNaoRestauraTarefaAlheia`); ajustes em
    `IdempotenciaBaseTests`, `ContasBaseTests`, `CategoriasBaseTests`, `RlsCoberturaMigracoesTests`,
    `PostgresRlsIsolationTests` (A1 sob RLS com o role restrito) e `PostgresIntegrationTests`.
- **Web:** concluída (`F1-T03-web`) — `financas/models/lancamento-financeiro.ts`,
  `financas/services/lancamento-financeiro.service.ts` e `financas/pages/lancamentos/` (lista + formulário, carga
  conjunta de lançamentos/contas/categorias com `incluirArquivadas=true`), item **Lançamentos** na
  `financas-nav` e rota lazy `/financas/lancamentos`; `Idempotency-Key` por envio, `versao` no `PUT`,
  pago/pendente por `pagoEm`, aviso de RN-014, conta/categoria arquivada tratada e erros por campo. Detalhes e
  CAs na §13; nenhum arquivo de backend/banco/migration.
- **Mobile:** pendente (`F1-T03-mobile`) no `organiza-ai`; o contrato da §8 e a tela web da §13 são a referência.
- **Skills:** `ds-code-java`, `ds-database`, `organiza-financas-backend`, `ds-financial` +
  `organiza-financas-dominio`, `ds-security`, `ds-privacy`, `ds-testing`, `ds-api`.
- **Threat model:** T1 (exceção de PII), T5/T11/REP1/I1/I6/I7/D1/R2 e as listas 9.1/9.2 são atualizados.
- **ADR:** **ADR-0012** (primeiro job agendado + expurgo de PII e exceção estreita ao append-only); ADR-0008
  recebe a nota da exceção. Decisões de contrato/implementação em `docs/auto/DECISOES-F1.md` (D72+).

## 10. Testes esperados

| Cenário | Camada | Tipo | Regra |
|---|---|---|---|
| Criar lançamento → 201, `Location`, moeda da conta, trilha `CRIAR` | API | HTTP H2 | RF-04/07, CA1 |
| Replay da mesma chave → mesmo id/Location sem novo efeito; conteúdo divergente → 422; sem chave → 400 sem espaço | API | HTTP H2 | RN-100/101, CA2 |
| `PUT` com a versão atual → 200 + `versao+1` + trilha `ALTERAR`; versão antiga → 409 sem gravar | API | HTTP H2 | RN-103, CA3 |
| Duas edições concorrentes → 200/409 (sem 500 nem perda silenciosa) | API | H2 transações reais | RN-103, CA3 |
| `DELETE` → 204 + trilha `EXCLUIR`; segundo → 404 | API | HTTP H2 | RF-06, CA4 |
| Editar × excluir concorrentes (barreira entre carregar e excluir) → 409, sem 500 e sem trilha na perdedora | API | H2 transações reais | RN-103, CA4/CA3 |
| Lista ordenada (data desc/id desc), sem espaço; outro usuário não vê nem altera | API | HTTP H2 | RF-03, CA5 |
| Conta/categoria de outro espaço/inexistente → 404; natureza divergente → 422; moeda divergente → 422 | API | HTTP H2 | RF-08, CA6 |
| Conta/categoria arquivada: novo → 409; manter na edição → 200; trocar para arquivada → 409 | API | HTTP H2 | RF-09, CA7 |
| Excluir conta/categoria com lançamento → 409; arquivar → 200; excluir lançamento e então a conta/categoria → 204 | API | HTTP H2 | RF-10, CA8 |
| Exclusão de conta remove lançamentos → categorias → espaço (ordem) | API | HTTP H2 + JUnit | RF-10, CA8 |
| Validações de tipo/descrição/valor/data/pagoEm/observação/`versao` → 400 sem gravar | API | HTTP H2 | RC-05, CA9 |
| Teto de R$ 100 bi aceito; `teto+1`/`Long.MAX_VALUE`/0/negativo/decimal/string → 400; datas nos limites | API | HTTP H2 | RC-05, CA-limite |
| Corpo > 64 KB → 413 e consome cota; chunked > 64 KB → 413; chunked normal → 201; flag desligada → 404 | API | HTTP H2 | RC-08, CA10 |
| Escritas de lançamento contam no rate limit; 4ª com limite 3 → 429 + `Retry-After`; GET livre | API | HTTP H2 | DD-02, CA11 |
| Flag desligada: rotas e 405 → 404 igual ao de rota inexistente, sem `Allow`/`Accept`; 415 de mídia é uniforme da borda; sem token 401 | API | HTTP H2 | RF-14, CA12 |
| Escrita com body não JSON (form/multipart/texto/malformado, declarado e chunked) → 415 antes do controller, sem ler o corpo; JSON com charset e escrita sem corpo normais | API | HTTP H2 + JUnit | RC-08, CA-form |
| B com form **ou multipart** `usuarioId=A` em `POST /tarefas/{id}/restaurar` → 415 e tarefa de A intacta; caminho legítimo 200 | Tarefas (regressão) | HTTP H2 | CA-form, RF-16 |
| B com multipart `usuarioId=A` em `/habitos` e `/categorias` → 415; dados de A intactos | Hábitos/Categorias (regressão) | HTTP H2 | CA-form, RF-16 |
| `Content-Type: application/x-www-form-urlencoded;=x` com corpo → 415 (allowlist não usa `parseMediaType`); JSON `charset` e `DELETE` sem corpo seguem | API | HTTP H2 | CA-form |
| Expurgo de IP/UA: antigo anonimizado, recente intacto, outras colunas intactas, idempotente, corte futuro recusado | Service | H2 + JUnit | RF-12, CA13 |
| Um espaço com falha não aborta o run (transação por espaço) e o job só existe com a flag ligada | Service/Config | JUnit | ADR-0012, RF-12 |
| Política de expurgo/grant de coluna, trigger genérico da trilha (ator anulável) e autoria nas duas colunas no INSERT/UPDATE | Banco | Testcontainers | RF-12, RC-11, CA13/CA14 |
| Job rodando com o role restrito (`organiza_ai_app`) em dois espaços, pelo caminho público, com falha isolada | Banco | Testcontainers | RF-12, CA13/CA14 |
| Exclusão de conta anula `ator_usuario_id`/`criado_por`/`atualizado_por` sob RLS (role restrito), conteúdo e outro espaço intactos | Banco | Testcontainers | A1, CA14 |
| Guarda estática de log financeiro (inclui controle positivo, multilinha e o handler do núcleo) | Repo | JUnit | RF-13 |
| Propriedade de representação monetária: 1.000 `long` aleatórios preservados no JSON/validação | Domínio | JUnit | RN-001, CA-limite |
| Tipos JDBC do mapeamento e DDL da V011 | API | JUnit | RF-01, RC-01 |
| Guarda estática da V011 (colunas, CHECKs, FKs compostas, índices, RLS, autoria, trigger de PII, sem destrutivo) | Repo | JUnit | RF-01/02/12/15 |
| `lancamentos` no initdb/PG e no cenário de RLS; FK composta recusa outro espaço; cascade por API | Banco | Testcontainers | RF-15, CA14 |
| Suíte existente (Tarefas/Admin/Conta/Módulos/Espaço/Contas/Categorias/Idempotência) verde | API | suíte | RF-16, CA-tarefas |
| Gate `--backend` e `--postgres` | repo | script | DoD |

Execução em 2026-11-29: `bash scripts/verify-premium.sh --backend` **verde** (contagem no §12). O gate
`--postgres` segue **pendente de CI/Docker** (Ryuk/Colima) e é condição de merge. A parte `-web` tem a execução
própria na §13.3 (gate `--frontend` e gate completo verdes, nenhum teste enfraquecido).

## 11. Questões em aberto

Nenhuma. Spec **aprovada em 2026-11-29 (modo autônomo)**; decisões D72–D96 em `docs/auto/DECISOES-F1.md` e
pendências no fim do mesmo arquivo.

**Pendências registradas (sem código nesta parte):**

- **CA14 — evidência PostgreSQL:** pendente de CI/Docker (job `web-postgres`); é condição de merge, não
  critério concluído.
- **Job de expurgo por espaço:** resolvido nesta rodada (uma transação por espaço, falha isolada e corte
  validado); duas instâncias continuam seguras pelo UPDATE condicional (a trava distribuída é da F2-T05).
- **Teto de parcelas:** não se aplica à F1-T03 (não há parcelamento); o teto entra com a F2-T04 e o limite de
  payload desta tarefa já cobre o corpo. Registrado no threat model.
- **Reatribuição automática ao excluir categoria (RF-022):** o 409 `CATEGORIA_COM_LANCAMENTOS` bloqueia e o
  usuário reclassifica/exclui manualmente; a ação em lote é F1-T06.
- **Lista sem paginação (risco aceito, F1-T06):** a API devolve todos os lançamentos do espaço, sem `limit`, e
  as leituras ficam fora do rate limit; o único freio atual é o `60/min` das escritas (DD-02). A F1-T06 é dona
  do contrato de paginação/filtros e deve entrar com teste de volume. Registrado em `DECISOES-F1` (D94) e no
  PROGRESS; um `limit` defensivo opcional não foi adicionado para não inventar contrato antes da tarefa dona.
- **Web/Mobile:** `-web` concluída na §13; falta **`F1-T03-mobile`** consumir o mesmo contrato (lista, formulário,
  `Idempotency-Key`, `versao`, pago/pendente, aviso de RN-014, 409 de conta/categoria arquivada e de exclusão em uso,
  413/429), usando a tela web como referência de comportamento.
- **Dívida estrutural de segurança (dono: F1-T10 ou tarefa própria):** Tarefas/Hábitos/Categorias ainda derivam o
  usuário de `@RequestParam Long usuarioId` (legado de compatibilidade com os clientes) em vez de
  `request.getAttribute("usuarioAutenticado")`. A allowlist JSON fecha o vetor de escrita com corpo, mas o desenho
  continua dependendo da borda; a tarefa dona deve trocar os controllers/serviços para o usuário da sessão e
  ajustar o contrato com Web/Mobile. Registrado também como **R18** no threat model.
- **Importação multipart (F3-T04):** a allowlist recusa `multipart/form-data` em escrita; a rota de importação
  precisará de carve-out explícito no filtro/rota, `consumes = MULTIPART_FORM_DATA`, limite de corpo próprio e sem
  `@RequestParam` de usuário (o espaço/usuário vem da sessão).

## 12. Entrega da parte `-api` (F1-T03-api)

- **Migration:** `V011__financas_lancamentos.sql` com a tabela, CHECKs, FKs compostas por espaço `RESTRICT`,
  `UNIQUE (espaco_id, id)` em `contas_financeiras`, índices (lista/FKs), RLS `FORCE`/4 políticas com autoria
  amarrada ao usuário do contexto, `GRANT` mínimo, a exceção de PII (grant de coluna + política `TO
  organiza_ai_app` de 6 meses) e o trigger `trg_auditoria_financeira_somente_pii`; sem índice novo na trilha.
- **API:** CRUD em `/api/financas/lancamentos`, `Idempotency-Key` validada antes de resolver o espaço (sem
  efeito quando ausente/inválida) com replay de `Location`, `versao` no `PUT`, 409/422/413, trilha
  `LANCAMENTO_FINANCEIRO` (`CRIAR`/`ALTERAR`/`EXCLUIR`), conta/categoria do espaço com natureza/moeda e
  arquivamento tratados, limites de texto/valor/corpo e a defesa de `observacao`/teto de valor.
- **Exclusões protegidas:** conta/categoria com lançamento → 409 (`CONTA_COM_LANCAMENTOS`/
  `CATEGORIA_COM_LANCAMENTOS`); exclusão de conta remove lançamentos → categorias → espaço; exclusão × edição
  concorrentes → 409 sem trilha na perdedora.
- **PII/DD-03:** `ExpurgoPiiAuditoriaService` + job `@Scheduled` (1 h/24 h, condicionado à flag no agendador e
  no bean pelo parser da flag) percorre os espaços no contexto de RLS, **um espaço por transação**
  (`TransactionTemplate`), e anonimiza IP/UA com mais de 6 meses; a política de RLS (espaço + idade) e o trigger
  (comparação genérica; ator pode ir a `NULL` na exclusão de conta) impedem qualquer outra alteração; os métodos
  internos são package-private (só o caminho público `expurgar`/`expurgar(corte)` alcança o template); ADR-0012.
- **Guarda de log:** `LogFinanceiroGuardaTests` une chamadas multilinha, varre o pacote `financas` e o handler
  de erro do núcleo, reprova log de valor/descrição/saldo/e-mail/senha/token/IP/UA (inclusive `valorCentavos`,
  `getDescricao`, `logger` e `getIp`) e confere `show-sql=false`/`format_sql=false`.
- **Borda/A2:** o `FormContentFilter` do Spring está desligado, o `AutorizacaoFilter` lê o `usuarioId` legado
  da query string e aplica a **allowlist JSON** em escritas com corpo: base diferente de `application/json` (form,
  multipart, `text/plain`, ausente ou malformado) → 415 (só os cabeçalhos, sem ler o corpo) — fecha o IDOR de
  `usuarioId` no corpo das rotas de Tarefas (regressão form **e** multipart em `PremiumApiTests`, além de
  Hábitos/Categorias); PUT/PATCH de formulário sem token responde 401 sem drenar o corpo e a fronteira
  65 536/65 537 bytes do filtro chunked é provada em unidade. JSON `charset`/`chunked` e `DELETE` sem corpo
  continuam funcionando. A importação multipart da F3-T04 exigirá carve-out explícito.
- **Fora de escopo:** telas web/app, filtros/paginação (F1-T06), transferência/ajuste/cartão/parcelamento/
  recorrência/importação, reatribuição automática e retenção completa da trilha (F3-T07/F4-T01).
- **Decisões:** D72–D107 em `docs/auto/DECISOES-F1.md`; pendências no fim do mesmo arquivo.
- **Evidência:** `bash scripts/verify-premium.sh` verde em 2026-11-29 (rodada da allowlist JSON) — **394
  testes H2**, 0 falhas/erros/skips: `LancamentosFinanceirosApiTests` (25), `LancamentosFinanceirosConcorrenciaTests` (1),
  `LancamentosFinanceirosExclusaoConcorrenciaTests` (1), `LancamentosFinanceirosFlagDesligadaTests` (3),
  `LancamentosFinanceirosMapeamentoTests` (2), `LancamentosBaseTests` (7), `LancamentoValorPropriedadesTests` (3),
  `ExpurgoPiiAuditoriaTests` (2), `ExpurgoPiiAuditoriaServiceTests` (4), `ExpurgoPiiAuditoriaJobTests` (2),
  `LogFinanceiroGuardaTests` (7), `LimiteEscritasFinanceirasApiTests` (7), `LimiteCorpoFinancasFiltroTests` (5),
  `LimiteCorpoChunkedCotaTests` (1), `AutorizacaoFilterParametrosTests` (7),
  `AutorizacaoFilterSegurancaTests` (8), `PremiumApiTests` (12), `ExclusaoContaEspacoTests` (4) e
  `RlsCoberturaMigracoesTests` (9). Angular: **234 testes Karma verdes**, build e tsc verdes.
  PostgreSQL 17 **pendente de CI/Docker** (a suíte PG continua ignorada no ambiente: `PostgresIntegrationTests`
  + base RLS, **36 testes** — 17 do fluxo + 19 da base —, agora com o cenário A1 sob RLS com o role restrito e o
  expurgo pelo caminho público com falha isolada; CA14), condição de merge.

## 13. Entrega da parte `-web` (F1-T03-web)

### 13.1 O que foi entregue

- **Rota e navegação:** `/financas/lancamentos` (lazy, filha do `AppShellComponent`, protegida pelo `financasGuard`);
  item **Lançamentos** na `app-financas-nav` entre Contas e Categorias. `/financas` continua abrindo `contas` (D27) e
  o menu de Tarefas não mudou.
- **Tela (`financas/pages/lancamentos`):** carga conjunta de lançamentos + contas + categorias
  (`incluirArquivadas=true`, D108); lista na ordem do servidor (`data desc`, `id desc`) com data `dd/mm/aaaa`,
  descrição, conta, caminho da categoria (raiz › filha), status `Pago em ...`/`Pendente`, valor formatado em centavos
  com o **sinal de exibição do tipo** (`+` receita / `-` despesa) e badges de conta/categoria arquivadas. Sem
  filtros, busca, paginação, somas ou saldos (F1-T05/F1-T06). Estados de carregando, vazio, erro com "Tentar
  novamente" e sucesso.
- **Formulário:** tipo (despesa/receita), descrição, valor (`app-campo-dinheiro`), data (`app-campo-data`), conta,
  categoria filtrada pela natureza do tipo e observação; **pago/pendente** por checkbox "Já foi pago" + data do
  pagamento (`pagoEm` nulo = pendente) e prévia assinada do valor. Conta/categoria arquivadas não são oferecidas
  para novo; na edição, a que o lançamento já usa continua disponível (RF-09) e o aviso de "nenhuma conta ativa"
  não aparece quando ela é a única selecionável (D110). Ao trocar o tipo, uma categoria de natureza incompatível é
  limpa (RN-071). **Aviso de RN-014** quando a data é anterior à `dataSaldoInicial` da conta, sem bloquear o envio.
  O `<form>` usa `autocomplete="off"` (além da descrição) para reduzir a retenção de valores no dispositivo (A4).
- **Contrato de escrita:** `POST` envia `{tipo,descricao,valorCentavos,data,pagoEm,contaId,categoriaId,observacao}`
  + `Idempotency-Key` por envio (reusada só na retentativa do mesmo payload e renovada após sucesso/alteração/
  `401`); `PUT` é substituição completa com a `versao` lida. `moeda`, `pago` e ids de espaço/usuário não vão no
  corpo (D111). `GET` não leva id de espaço/usuário.
- **Erros e concorrência:** Problem Details por campo (`tipo`, `descricao`, `valorCentavos`, `data`, `pagoEm`,
  `contaId`, `categoriaId`, `observacao`) com `aria-invalid`/`aria-describedby`; 409 `CONFLITO_CONCORRENCIA`
  (`versao` vencida), `CONTA_ARQUIVADA`/`CATEGORIA_ARQUIVADA` e 404 encerram a edição e recarregam; no `POST` (409/
  404/422/413/429) o formulário e a chave são preservados; `401` reseta o formulário e descarta a chave; 422
  `NATUREZA_INCOMPATIVEL` aparece em `categoriaId`. O `409` de conta/categoria com lançamentos
  (`CONTA_COM_LANCAMENTOS`/`CATEGORIA_COM_LANCAMENTOS`) já era exibido nas telas de contas/categorias pela
  `message` do servidor; a regressão ganhou teste nas duas telas.
- **Acessibilidade/UX:** pt-BR, `role="alert"`/`role="status"`, foco no primeiro inválido (descrição → valor →
  data → pagamento → conta → categoria), foco no "Confirmar" e retorno ao "Excluir" (`Escape` cancela), foco no
  título da lista após excluir e no título do formulário após salvar; formulário e títulos ficam montados durante a
  recarga (só o corpo da lista mostra "Carregando…"), então o foco chega ao destino mesmo com resposta assíncrona e
  o `focus()` deixa de ser um no-op; ações bloqueadas durante operação em voo e recarga. Nenhum dado financeiro em
  `localStorage`/`sessionStorage` (W4).
- **Sem mudança de contrato/backend:** nenhuma rota, DTO, migration ou arquivo de backend foi tocado; nenhuma
  dependência nova; Tarefas/Admin/shell intactos.

### 13.2 Critérios de aceite da parte `-web`

- [x] **CA-web-1** — com a flag ligada, `/financas/lancamentos` abre a tela e a navegação do módulo mostra
  Contas · Lançamentos · Categorias; com a flag desligada, o link direto cai em `/home`; `/financas` continua
  abrindo contas.
- [x] **CA-web-2** — a lista mostra os lançamentos na ordem do servidor, com valor em centavos na moeda do
  lançamento (sinal de exibição por tipo), data pt-BR, conta, caminho da categoria, status pago/pendente e badges
  de arquivamento; o resumo usa plural correto; nenhuma soma/saldo é calculada.
- [x] **CA-web-3** — criar envia o corpo do contrato + `Idempotency-Key` não vazia, sem `moeda`/`pago`/`espacoId`;
  sucesso recarrega e limpa o formulário; a mesma chave é reusada na retentativa do mesmo payload e renovada após
  sucesso ou alteração dos dados.
- [x] **CA-web-4** — envio duplicado e ações da lista ficam bloqueados enquanto a requisição está em voo e durante
  a recarga.
- [x] **CA-web-5** — "Já foi pago" liga a data do pagamento (padrão: data do lançamento ou hoje) e envia `pagoEm`;
  desmarcado envia `null` (pendente) e esconde o campo; data inválida bloqueia o envio com mensagem.
- [x] **CA-web-6** — editar preenche o formulário e envia a `versao` lida; 409 (concorrência/arquivada) e 404
  encerram a edição, mostram a mensagem do servidor e recarregam; 401 reseta e descarta a chave.
- [x] **CA-web-7** — conta/categoria arquivadas não são oferecidas para novo lançamento; a já usada pelo lançamento
  em edição permanece selecionável e editável; trocar o tipo filtra as categorias e limpa a incompatível.
- [x] **CA-web-8** — data anterior ao saldo inicial da conta mostra o aviso de RN-014 (com a data formatada) e não
  bloqueia o envio.
- [x] **CA-web-9** — formulário inválido não chama a API e mostra mensagens por campo; centavos inteiros > 0 e ≤
  teto de R$ 100 bi, descrição até 200 e observação até 2000 seguem a borda; `errors[]` do 400/422 aparece nos
  campos correspondentes; 413/429 exibem texto seguro.
- [x] **CA-web-10** — exclusão pede confirmação, devolve o foco e recarrega; 409 da exclusão mostra a mensagem do
  servidor; nenhum valor financeiro vai para storage; Tarefas/Admin/shell intactos e nenhuma dependência nova.

### 13.3 Execução real (2026-11-29)

`bash scripts/verify-premium.sh --frontend` **verde** — `tsc --noEmit`, build Angular e **283 testes Karma**, 0
falhas (234 anteriores + 49 novos: 4 do `LancamentoFinanceiroService`, **41 do componente** — 40 `it` com um caso
parametrizado em 404/409 —, 2 das rotas (abre com a flag ligada e protege o link direto com a flag desligada) e 1
em cada tela de contas/categorias para o 409 de registro em uso). Na rodada 1 da revisão, os 7 testes novos cobrem
o foco com recarga assíncrona (`Subject`/`whenStable`) após salvar, após excluir e na recarga que falha, o aviso de
categoria nos dois sentidos (com o texto real de "ativa"), o aviso de conta quando a arquivada é a única
selecionável, a primeira carga com erro sem os avisos de lista vazia e o `autocomplete="off"`. O build mantém o
`WARNING` de budget inicial já conhecido (663,05 kB contra 650 kB de aviso; erro em 1 MB). O **gate completo**
(`bash scripts/verify-premium.sh`) também rodou **verde** no fim da tarefa e de novo depois das correções — backend
H2 (394 testes, inalterado) + `package` + tsc/build + os 283 testes Karma. `--postgres` não se aplica ao diff
(nenhum arquivo de backend/banco/migration).

Validação humana pendente: conferir no navegador a digitação do valor, o checkbox de pago e a data do pagamento,
o aviso de RN-014, os selects de conta/categoria (inclusive arquivadas na edição) e o anúncio de erro com leitor de
tela; não há teste visual.

### 13.4 Decisões da parte `-web`

`docs/auto/DECISOES-F1.md` D108–D116: escopo só web com carga conjunta das três listas (D108); pago/pendente por
checkbox + `pagoEm` (D109); conta/categoria arquivada e filtragem por natureza na tela (D110); `Idempotency-Key`/
payload/`versao` (D111); lista plana sem filtros/totais e sinal de exibição (D112); tratamento de 409/404/401 e do
409 de registro em uso (D113); foco/aria/W4 reusados (D114); sem dependência/backend, gate e testes (D115);
correções da rodada 1 (D116 — foco com recarga assíncrona, asserção do aviso de categoria, aviso de conta e
`autocomplete="off"`).

### 13.5 Pendências desta parte

- **`-mobile`:** continua pendente no `organiza-ai`; a tela web desta §13 e o contrato da §8 são a referência.
- **Paginação/filtros:** a tela renderiza todos os lançamentos que a API devolve; a F1-T06 é dona do contrato
  (risco aceito D94) e, quando paginar, a tela precisa de busca/filtro e de um estado de "carregar mais".
- **Saldo/totais:** não há soma na tela por decisão (F1-T05 calcula no backend); o usuário não vê saldo aqui até a
  tarefa dona.
- **`--postgres`/CA14:** segue condição de merge no CI (não tocado por esta parte).