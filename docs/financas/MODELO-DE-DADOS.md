# Modelo de dados do módulo Finanças

Convenções (padrão do Organiza Aí + ADRs do módulo):
- Tabelas e colunas em português, `snake_case`, plural, sem acento (ADR-0004).
- `id BIGSERIAL PRIMARY KEY`; FKs `BIGINT`.
- Dinheiro: `valor_centavos BIGINT NOT NULL CHECK (valor_centavos >= 0)` + `moeda CHAR(3) NOT NULL DEFAULT 'BRL'` (ADR-0003).
- Datas de negócio (`data`, `pago_em`, vencimentos): `DATE`, sem fuso. Instantes (`criado_em`, `atualizado_em`): `TIMESTAMPTZ`.
- Toda tabela financeira: `espaco_id BIGINT NOT NULL REFERENCES espacos(id)` + índice começando por `espaco_id` + política RLS (ADR-0005, ADR-0006).
- RLS vigente desde a `V007__financas_rls.sql`: contexto de sessão `app.usuario_id` (usuário autenticado),
  `app.espaco_id` (espaço ativo) e `app.transferencia_posse` (só na exclusão de conta), definidos por
  `ContextoEspacoRls` na transação; `espacos` (raiz, sem `espaco_id`) é lido/alterado/apagado **somente pelo dono**
  (a leitura abre exceção para o espaço em `app.transferencia_posse` durante a troca de posse) e `espaco_membros` lê
  os próprios vínculos ou os de um espaço que o usuário possui. `FORCE ROW LEVEL SECURITY`
  nas duas: a aplicação conecta com role não-dono e sem `BYPASSRLS` (`docs/DEPLOY-VM-POSTGRESQL.md`); o backup usa
  role dedicada com `BYPASSRLS`. A `contas_financeiras` (V009, F1-T01) nasceu com o mesmo `ENABLE`/`FORCE` e
  quatro políticas por `app.espaco_id`; a `categorias_financeiras` (V010, F1-T02) segue o mesmo padrão. No H2 as
  variáveis de sessão são no-op (não há RLS), mas os guards do componente continuam valendo.
- `arquivado_em` = arquivamento visível ao usuário (não é exclusão).
- Migrations: `database/migrations/V006__financas_base.sql` em diante.

## Visão geral

```
usuarios ─┬─< espaco_membros >── espacos
          │                         │
          │   ┌──────────────┬──────┼──────────────┬──────────────┐
          │   │              │      │              │              │
          │ contas_financeiras  categorias_financeiras  cartoes_credito  orcamentos   metas
          │   │              │      │              │              │
          │   │              │      │          faturas        aportes_meta
          │   │              │      │              │
          │   └────────< lancamentos >─────────────┘
          │                 │   │
          │   grupos_parcelamento   regras_recorrencia
          │
          └── auditoria_financeira (append-only) · chaves_idempotencia · lotes_importacao (Fase 3)
```

## Tabelas

### espacos
`id, nome, dono_usuario_id → usuarios, moeda_padrao CHAR(3) DEFAULT 'BRL', fuso VARCHAR(40) DEFAULT 'America/Sao_Paulo', dia_inicio_mes SMALLINT (1–28) DEFAULT 1, criado_em`
Único: `dono_usuario_id` (`uk_espacos_dono_usuario`) — enquanto só existe o espaço pessoal, um espaço por usuário;
a Fase 4 troca por índice parcial (`pessoal`). A FK **não** tem `ON DELETE CASCADE`: a exclusão de conta apaga o
espaço explicitamente (ADR-0005).

### espaco_membros
`espaco_id → espacos ON DELETE CASCADE, usuario_id → usuarios ON DELETE CASCADE, papel VARCHAR(10) CHECK IN ('DONO','EDITOR','LEITOR'), criado_em` — PK `(espaco_id, usuario_id)`.

### contas_financeiras
`id, espaco_id, nome VARCHAR(80), tipo VARCHAR(20) CHECK IN ('CORRENTE','POUPANCA','CARTEIRA','INVESTIMENTO','OUTRA'), saldo_inicial_centavos BIGINT (pode ser negativo), data_saldo_inicial DATE, moeda CHAR(3), cor VARCHAR(7) (#RRGGBB), icone VARCHAR(40) (slug), arquivado_em TIMESTAMPTZ, criado_em, atualizado_em, versao INTEGER`
(`V009__financas_contas.sql`, F1-T01): RLS `FORCE` com quatro políticas por `app.espaco_id`, índice
`(espaco_id, arquivado_em, nome)` e `@Version` (RN-103). `arquivado_em` é arquivamento visível (RF-013), não
exclusão. Sem unicidade de nome (o modelo não a define). A V011 acrescenta `UNIQUE (espaco_id, id)` como destino
da FK composta de `lancamentos.conta_id`. **Borda:** `saldo_inicial_centavos` só aceita número
inteiro JSON dentro de `long` **e do teto seguro `[-(2^53-1), 2^53-1]`** (DD-05, `LimiteCentavos.TETO_SEGURO`:
9.007.199.254.740.991 centavos; decimal/string/fora da faixa → 400, D18/F1-T11), `nome` não aceita controle/`<`/`>`
e `icone` é slug `[a-z0-9-]` (D19). Retrato da criação/edição/exclusão em `auditoria_financeira` (entidade
`CONTA_FINANCEIRA`).

### categorias_financeiras
`id, espaco_id, categoria_pai_id → categorias_financeiras (máx. 2 níveis), nome VARCHAR(60), natureza VARCHAR(10) CHECK IN ('RECEITA','DESPESA'), cor VARCHAR(7), icone VARCHAR(40), arquivado_em, criado_em, atualizado_em, versao INTEGER`
Único: `(espaco_id, categoria_pai_id, nome, natureza)` (filhas) e único parcial `(espaco_id, nome, natureza) WHERE categoria_pai_id IS NULL` (raízes; o PostgreSQL trata `NULL` como distinto em índice único comum). Separadas das `categorias` de tarefas.
(`V010__financas_categorias.sql`, F1-T02): RLS `FORCE` com quatro políticas por `app.espaco_id`, índice
`(espaco_id, natureza, categoria_pai_id, nome)`, FK do pai `ON DELETE RESTRICT` (simples **e** composta
`(espaco_id, categoria_pai_id) → (espaco_id, id)`: o pai é do mesmo espaço; a simples é defesa em profundidade
redundante à composta, mantida pelo nome explícito do erro), `CHECK` de auto-referência,
índice de apoio `(categoria_pai_id)` e `@Version` (RN-103). No máximo
dois níveis (RN-070) e a filha herda a natureza da raiz (RN-071), validado no serviço. O conjunto padrão (36
categorias: 30 de despesa e 6 de receita, em dois níveis) é semeado na criação do espaço, sem trilha, e é
editável/arquivável/excluível; excluir uma padrão não a recria. A exclusão de conta remove filhas e raízes antes
do espaço. **Borda:** nome igual ao da conta (60, NFC, sem controle/invisíveis/`<`/`>`), `cor #RRGGBB`, `icone`
slug; `categoriaPaiId` só aponta para uma raiz do mesmo espaço/natureza (ou 404/422), e `natureza`/`categoriaPaiId`
não mudam no `PUT`.

### cartoes_credito
`id, espaco_id, nome, bandeira, limite_centavos, moeda, dia_fechamento SMALLINT (1–31), dia_vencimento SMALLINT (1–31), compra_no_dia_fechamento VARCHAR(10) CHECK IN ('PROXIMA','ATUAL') DEFAULT 'PROXIMA' (RN-030), conta_pagamento_padrao_id → contas_financeiras, arquivado_em, versao INTEGER`

### faturas
`id, espaco_id, cartao_id → cartoes_credito, mes_referencia DATE (dia 1), data_fechamento DATE, data_vencimento DATE, status VARCHAR(10) CHECK IN ('ABERTA','FECHADA','PAGA','PARCIAL'), versao INTEGER`
Único: `(cartao_id, mes_referencia)`. Total calculado a partir dos lançamentos.

### lancamentos
| Coluna | Tipo | Observação |
|---|---|---|
| id | BIGSERIAL | |
| espaco_id | BIGINT | obrigatório, RLS |
| tipo | VARCHAR(20) | `RECEITA`, `DESPESA` na V011; `TRANSFERENCIA` na V012; `AJUSTE` na V013 (F1-T07); `PAGAMENTO_FATURA`, `ESTORNO` entram com as tarefas donas |
| descricao | VARCHAR(200) | |
| valor_centavos | BIGINT | `> 0`; o sinal vem do tipo/direção (RN-012) |
| moeda | CHAR(3) | igual à da conta |
| data | DATE | competência/ocorrência |
| pago_em | DATE NULL | `NULL` = pendente |
| conta_id | BIGINT NULL → contas_financeiras | FK composta por espaço; `NULL` em compra no cartão |
| cartao_id / fatura_id | BIGINT NULL | compra no cartão (F2; colunas entram naquela migration) |
| categoria_id | BIGINT NULL → categorias_financeiras | FK composta por espaço; `NULL` em transferência e em ajuste |
| grupo_transferencia_id | UUID NULL | liga as duas pernas (RN-020; F1-T04, V012) |
| direcao_transferencia | VARCHAR(7) NULL | `SAIDA` / `ENTRADA` (F1-T04, V012) |
| direcao_ajuste | VARCHAR(8) NULL | `POSITIVO` / `NEGATIVO` (F1-T07, V013; nula fora do tipo `AJUSTE`) |
| grupo_parcelamento_id, parcela_numero, parcela_total | | parcelamento (F2-T04) |
| regra_recorrencia_id, data_ocorrencia | | recorrência (F2-T05) |
| estorno_de_id | BIGINT NULL → lancamentos | estorno ligado ao original (RN-111; F3/F2) |
| id_externo, lote_importacao_id, conciliado_em | | importação (Fase 3) |
| observacao | TEXT | limite de 2000 na borda |
| versao | INTEGER | `@Version` (RN-103) |
| criado_por / atualizado_por | BIGINT → usuarios | `ON DELETE SET NULL` |
| criado_em / atualizado_em | TIMESTAMPTZ | |

O `Idempotency-Key` não é coluna: o mecanismo é `chaves_idempotencia` (V008, F0-T07).

(`V011__financas_lancamentos.sql`, F1-T03): RLS `FORCE` com quatro políticas por `app.espaco_id`; CHECK de tipo
(`RECEITA`/`DESPESA` por enquanto), valor positivo e conta/categoria obrigatórias nesses tipos; FKs compostas
`(espaco_id, conta_id) → contas_financeiras(espaco_id, id)` e `(espaco_id, categoria_id) →
categorias_financeiras(espaco_id, id)`, ambas `ON DELETE RESTRICT` (conta/categoria com lançamento não é apagada;
409 `CONTA_COM_LANCAMENTOS`/`CATEGORIA_COM_LANCAMENTOS`); índices `(espaco_id, data DESC, id DESC)`,
`(espaco_id, conta_id, data)` e `(espaco_id, categoria_id, data)`. A exclusão de conta remove lançamentos →
categorias (filhas/raízes) → espaço. **Borda:** descrição 200 (NFC, sem controle/invisíveis/`<`/`>`, ao menos uma
letra/número), observação 2000 (aceita `<`/`>`), valor inteiro JSON `> 0`, datas `AAAA-MM-DD` no ano 0001–9999,
`pagoEm` nulo = pendente, moeda da conta, categoria de natureza compatível; corpo declarado > 64 KB → 413.
Retrato em `auditoria_financeira` (entidade `LANCAMENTO_FINANCEIRO`).

(`V012__financas_transferencias.sql`, F1-T04): acrescenta `grupo_transferencia_id UUID` e
`direcao_transferencia VARCHAR(7)` (nulas fora de transferência), amplia o CHECK de `tipo` para
`RECEITA`/`DESPESA`/`TRANSFERENCIA` e adiciona `ck_lancamentos_transferencia_obrigatoria` (tipo
`TRANSFERENCIA` exige grupo, direção e conta e **não** tem categoria), `ck_lancamentos_transferencia_exclusiva`
(grupo/direção nulos fora do tipo) e `ck_lancamentos_direcao_transferencia` (`SAIDA`/`ENTRADA`), além do índice
único parcial `uk_lancamentos_transferencia_perna (espaco_id, grupo_transferencia_id, direcao_transferencia)
WHERE grupo_transferencia_id IS NOT NULL` (uma perna por direção em cada grupo/espaço). Nenhuma tabela, política
ou `GRANT` novo: as quatro políticas da V011 filtram a linha inteira por `app.espaco_id` e o privilégio de tabela
cobre as colunas. **Borda:** a transferência é criada/editada/excluída como par por
`/api/financas/transferencias` (`grupoId`); sem categoria; mesmo valor/moeda/data/`pagoEm`/descrição nas duas
pernas; origem ≠ destino; contas do mesmo espaço, ativas e com a mesma moeda; `Idempotency-Key` na criação. As
pernas aparecem na lista de lançamentos com `grupoTransferenciaId`/`direcaoTransferencia`.

(`V013__financas_ajustes.sql`, F1-T07): acrescenta `direcao_ajuste VARCHAR(8)` (nula fora do tipo `AJUSTE`), amplia
o CHECK de `tipo` para `RECEITA`/`DESPESA`/`TRANSFERENCIA`/`AJUSTE` e adiciona `ck_lancamentos_ajuste_obrigatoria`
(tipo `AJUSTE` exige direção e conta e **não** tem categoria), `ck_lancamentos_ajuste_exclusiva` (direção nula fora
do tipo) e `ck_lancamentos_direcao_ajuste` (`POSITIVO`/`NEGATIVO`). Nenhuma tabela, política ou `GRANT` novo: as
quatro políticas da V011 filtram a linha inteira por `app.espaco_id` e o privilégio de tabela cobre a coluna.
**Borda:** o ajuste é criado/editado/excluído por `/api/financas/ajustes` (uma linha, `tipo=AJUSTE`, sem categoria);
a magnitude é sempre positiva e a direção define o sinal no saldo (RN-012); `Idempotency-Key` na criação e `versao`
no `PUT`. O ajuste aparece na lista de lançamentos com `tipo=AJUSTE`/`direcaoAjuste` e a rota individual de
lançamento o recusa (422).

### grupos_parcelamento
`id, espaco_id, valor_total_centavos, moeda, quantidade_parcelas, primeira_data DATE`

### regras_recorrencia
`id, espaco_id, modelo JSONB (campos do lançamento), frequencia VARCHAR(10) CHECK IN ('DIARIA','SEMANAL','MENSAL','ANUAL'), intervalo SMALLINT, data_inicio, data_fim NULL, quantidade NULL`

### orcamentos
`id, espaco_id, categoria_id, mes DATE (dia 1), valor_centavos, moeda` — único `(espaco_id, categoria_id, mes)`.

### metas / aportes_meta
`metas: id, espaco_id, nome, valor_alvo_centavos, moeda, data_alvo, conta_id NULL`
`aportes_meta: id, espaco_id, meta_id, valor_centavos, moeda, data`

### auditoria_financeira (append-only — ADR-0008)
`id, espaco_id, ator_usuario_id, ocorrido_em TIMESTAMPTZ, ip, user_agent, entidade VARCHAR(30), entidade_id BIGINT, operacao VARCHAR(10) CHECK IN ('CRIAR','ALTERAR','EXCLUIR','ESTORNAR'), antes JSONB, depois JSONB`
Usuário de banco da aplicação: só `INSERT`/`SELECT` (com `REVOKE UPDATE, DELETE, TRUNCATE` na V008). RLS por
`espaco_id`. A tabela nasce na `V008__financas_idempotencia_auditoria.sql` (F0-T07); a escrita
(`AuditoriaFinanceiraService.registrar`) entrou na F1-T01 (contas) e cobre categorias e lançamentos desde
F1-T02/F1-T03. **Exceção única (DD-03/ADR-0012):** a V011 concede `UPDATE (ip, user_agent)` (nunca UPDATE de
tabela) e a política `auditoria_financeira_expurgo_pii` permite anular essas duas colunas em linhas do espaço em
contexto (`app.espaco_id`) com mais de 6 meses, com `WITH CHECK` nulo; o job `@Scheduled` percorre os espaços. A
retenção completa/IP e UA definidos na F3-T07/DD-03.

### chaves_idempotencia
`espaco_id, chave VARCHAR(80), hash_requisicao CHAR(64), resposta JSONB, criado_em` — PK `(espaco_id, chave)`;
expurgo após 24 h (RN-100, RN-101) no contexto do espaço, a cada nova chave (F1-T01, R9). `hash_requisicao` é o
SHA-256 da operação + corpo canônico e `resposta` é o envelope `{"status":<int>,"corpo":<json|null>,"headers":{...}}`
(V008, F0-T07; `headers` desde a F1-T01 para o replay do `Location`).

### Fase 3+
`lotes_importacao`, `tags_financeiras` / `lancamento_tags`, `centros_custo`, `projetos_financeiros`, `anexos_lancamento`, `regras_categorizacao`.

## Integridade
- `valor_centavos > 0` em lançamentos (o sinal vem do tipo; na transferência, da direção `SAIDA`/`ENTRADA`; no
  ajuste, da direção `POSITIVO`/`NEGATIVO` — RN-012).
- Transferência: exatamente duas linhas com o mesmo `grupo_transferencia_id`, uma `SAIDA` e uma `ENTRADA`, mesmo valor e moeda.
- Ajuste: uma linha `AJUSTE` com `direcao_ajuste` `POSITIVO`/`NEGATIVO`, conta obrigatória e sem categoria (RF-014).
- `categoria.natureza` compatível com `lancamento.tipo`.
- Toda FK aponta para registro do **mesmo espaço** (verificado no service + RLS + FK composta/teste).
- Conta/categoria com lançamento não é excluída (`RESTRICT` + 409); o caminho é arquivar ou reclassificar/excluir os lançamentos.

## Exclusão de conta do usuário (LGPD)
O fluxo existente `DELETE /api/usuarios/conta` passa a: remover espaços em que o usuário é o único `DONO` (com todos os dados financeiros, incluindo auditoria após o prazo de retenção definido na F3-T07) e removê-lo dos demais espaços.
