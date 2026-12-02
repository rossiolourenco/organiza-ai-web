# Spec F1-T07: Ajuste de saldo

> Modelo `docs/specs/_TEMPLATE.md`, no nível do exemplo `docs/specs/F1-T04-transferencias.md` e
> `docs/specs/F1-T05-saldos.md`.

- **Status:** Aprovada (modo autônomo, 2026-11-30) · partes `-api` e `-web` concluídas (entregas na §12/§13 e
  §14); `-mobile` pendente
- **Data:** 2026-11-30 · **Responsável:** dono do produto (aprovada pelo executor no modo autônomo)
- **Tarefa:** F1-T07 · **Fase:** 1 · **Prioridade:** P0 · **Release:** 4.0
- **Requisitos:** RF-014 · **Regras:** RN-001, RN-005, RN-012, RN-100, RN-101, RN-103, RN-110, RN-112 · **ADRs:**
  0003, 0004, 0005, 0006, 0007, 0008
- **Sub-tarefas:** `F1-T07-api` (organiza-ai-web) · `F1-T07-web` (organiza-ai-web) · `F1-T07-mobile` (organiza-ai)
- **Depende de:** F1-T01 (contas), F1-T03 (lançamentos), F1-T04 (transferências), F1-T05 (saldos), F1-T06
  (consulta/histórico)

## 1. Problema e objetivo

O usuário precisa **corrigir o saldo** de uma conta sem registrar uma receita/despesa inventada (que poluiria
relatórios de categoria). RF-014 pede que o "ajuste de saldo" **gere um lançamento de ajuste** — uma entrada ou
saída direta na conta (RN-012), sem categoria, que entra nos saldos realizado/previsto como qualquer outro
movimento. Sucesso: `POST /api/financas/ajustes` cria um lançamento `AJUSTE` (positivo ou negativo, em centavos
inteiros, sem ponto flutuante), com auditoria, isolamento por espaço/RLS, idempotência e o mesmo padrão de erro do
módulo; o saldo passa a refleti-lo.

## 2. Usuários e cenários

Dono do espaço pessoal (único papel até a F4-T01). Como Ana, percebo que esqueci de registrar um saque: ajusto a
"Conta corrente" em −R$ 50,00 na data de hoje; o realizado cai R$ 50,00. Como Carlos, ajusto um saldo inicial errado:
+ R$ 120,00 na data de abertura — sem criar uma "receita" que apareceria nos relatórios por categoria.

## 3. Requisitos funcionais

| ID | Requisito | Prioridade |
|---|---|---|
| RF-014 | Ajuste de saldo gera um lançamento de ajuste (entrada/saída por RN-012) na conta | Must |
| RF-014.1 | Direção `POSITIVO` (entrada) / `NEGATIVO` (saída); magnitude em centavos inteiros > 0 | Must |
| RF-014.2 | Ajuste **não tem categoria** (é correção de saldo, não receita/despesa) | Must |
| RF-014.3 | Criação idempotente (`Idempotency-Key`) e edição/exclusão com `versao` + trilha | Must |
| RF-014.4 | O ajuste entra no saldo realizado/previsto (RN-010/RN-011 via RN-012) | Must |

## 4. Regras de negócio

- **RN-012** o ajuste **positivo** soma ao saldo da conta (entrada) e o **negativo** subtrai (saída), com o mesmo
  mapa de sinal de receita/despesa/transferência. A magnitude é sempre **positiva** no banco (`valor_centavos > 0`);
  a direção vem de `direcao_ajuste` (`POSITIVO`/`NEGATIVO`), nunca de um valor negativo gravado (ADR-0003).
- **RN-001/RN-005** centavos inteiros (`long`), moeda da conta, uma moeda por espaço até a F4-T03; nenhum
  `float`/`double`. O ajuste não arredonda nada: guarda a magnitude exata e o saldo é soma/subtração exata
  (ADR-0003/0009).
- **RN-100/RN-101** criação com `Idempotency-Key` obrigatória: **mesma chave + mesmo conteúdo → replay idêntico**;
  **mesma chave + conteúdo diferente → 422 `CHAVE_IDEMPOTENCIA_REUTILIZADA`**; **chave diferente → nova criação**.
  Chave única por espaço, guardada ≥ 24 h.
- **RN-103** edição com `versao` obrigatória; divergência/corrida → 409 `CONFLITO_CONCORRENCIA`.
- **RN-110/RN-112/ADR-0008** o ajuste é um lançamento digitado pelo usuário: editável/excluível, com uma linha
  `auditoria_financeira` (entidade `LANCAMENTO_FINANCEIRO`) por criação/edição/exclusão, com antes/depois e sem
  expor IP/UA na leitura.
- **RN-014** um ajuste com `data` anterior à `data_saldo_inicial` da conta não entra nos saldos; `pagoEm` nulo =
  pendente (entra no previsto), preenchido = pago (entra no realizado a partir de `pagoEm`) — mesmas regras do
  lançamento (F1-T03/F1-T05).
- **Conta arquivada:** não aceita ajuste novo nem troca para ela; um ajuste que já a usa continua editável (mesma
  regra de lançamento/transferência, D77).

## 5. Fora de escopo

- Cartão/fatura, parcelamento, recorrência (F2); estorno (RN-111, F3/F2); relatórios por categoria (o ajuste não
  tem categoria e não entra neles — F3-T01); multi-moeda (F4-T03).
- Telas: `-web` e `-mobile` consomem este contrato nas sub-tarefas próprias.
- Nenhuma tabela, política RLS, `GRANT` ou índice novo: o ajuste é uma coluna + constraints aditivas sobre
  `lancamentos` (V011/V012), cuja RLS e privilégios já cobrem a linha inteira.

## 6. Critérios de aceite

- [ ] **CA1** — `POST /ajustes` com direção `POSITIVO`, valor R$ 50,00, conta e data cria 201 + `Location` e um
  lançamento `tipo=AJUSTE`, `direcaoAjuste=POSITIVO`, `valorCentavos=5000`, sem categoria, com uma linha na trilha.
- [ ] **CA2** — `POST` com direção `NEGATIVO` cria saída; `GET /saldos` reflete +R$ 50,00 (positivo) e −R$ 50,00
  (negativo) no realizado quando pago; pendente entra só no previsto (RN-010/011/012).
- [ ] **CA3** — edição (`PUT`) pela rota própria com `versao`/409 e exclusão (`DELETE`) sem corpo (409 só pela
  corrida do `@Version`), ambas com trilha `ALTERAR`/`EXCLUIR`; a rota individual de lançamento recusa o ajuste
  (422), como a transferência.
- [ ] **CA4** — idempotência: replay devolve o mesmo 201/corpo/`Location`; mesma chave com conteúdo diferente → 422.
- [ ] **CA-limite** — `valorCentavos` decimal/string/zero/negativo/fora do `long`/acima do teto → 400; direção
  inválida → 400; `data` fora de 0001–9999 → 400; conta inexistente/de outro espaço → 404; conta arquivada → 409;
  `moeda` divergente → 422; R$ 0,01 e centavos ímpares exatos; `pagoEm` nulo = pendente.
- [ ] **CA-isolamento** — ajuste de outro espaço não aparece nem influencia o saldo (filtro por `espaco_id` + RLS).
- [ ] **CA-flag** — flag desligada → 404 idêntico a rota inexistente, sem criar espaço.
- [ ] **CA-contrato** — JSON com `tipo=AJUSTE`, `direcaoAjuste`, `valorCentavos` + `moeda`, datas ISO; sem
  `espacoId`/dono; sem categoria.
- [ ] **CA-tarefas** — gates de Tarefas/Admin verdes; nenhum teste existente enfraquecido.

## 7. Requisitos não-funcionais

- **Segurança:** Bearer obrigatório; rota sob o guard da flag e `/api/financas/**`; id de espaço/usuário nunca vem do
  cliente; escrita consome o rate limit de 60/min (DD-02); 415/64 KB/JSON do filtro já se aplicam.
- **Dados pessoais:** nenhuma PII nova; nenhum valor financeiro em log (guarda `LogFinanceiroGuardaTests`).
- **Performance:** criação/edição são O(1) + trilha; a consulta de saldo já agrega por tipo/direção (o `AJUSTE`
  entra no agrupamento existente, sem consulta extra).

## 8. Contrato da API

### 8.1 Rotas

| Método | Rota | Request | Response | Erros |
|---|---|---|---|---|
| POST | `/api/financas/ajustes` | `AjusteSaldoCriacaoRequest` + `Idempotency-Key` | 201 `LancamentoFinanceiroResponse` + `Location` | 400 `DADOS_INVALIDOS`/`REQUISICAO_INVALIDA`/`CHAVE_IDEMPOTENCIA_INVALIDA` · 401 · 404 `NAO_ENCONTRADO` (conta/flag) · 409 `CONTA_ARQUIVADA` · 422 `MOEDA_INCOMPATIVEL`/`CHAVE_IDEMPOTENCIA_REUTILIZADA` · 429 |
| PUT | `/api/financas/ajustes/{id}` | `AjusteSaldoAtualizacaoRequest` | 200 `LancamentoFinanceiroResponse` | + 409 `CONFLITO_CONCORRENCIA` · 404 `NAO_ENCONTRADO` (ajuste/conta) |
| DELETE | `/api/financas/ajustes/{id}` | — | 204 | 404 `NAO_ENCONTRADO` · 409 `CONFLITO_CONCORRENCIA` |

Não há `GET` próprio: o ajuste aparece em `GET /api/financas/lancamentos` (lista legada) e em
`GET /api/financas/lancamentos/consulta` (paginada), com `tipo=AJUSTE` e `direcaoAjuste` — o cliente agrupa/exibe
como quiser. O `GET /api/financas/lancamentos/{id}` individual também devolve o ajuste.

```json
// POST /api/financas/ajustes  (Idempotency-Key: "9c1d...")  → 201
{
  "direcao": "POSITIVO",
  "valorCentavos": 5000,
  "data": "2026-12-05",
  "pagoEm": "2026-12-05",
  "contaId": 12,
  "descricao": "Correção do saldo inicial",
  "observacao": null,
  "moeda": "BRL"
}
```

```json
// 201 Location: /api/financas/ajustes/43 — LancamentoFinanceiroResponse
{
  "id": 43, "tipo": "AJUSTE", "direcaoAjuste": "POSITIVO",
  "descricao": "Correção do saldo inicial", "valorCentavos": 5000, "moeda": "BRL",
  "data": "2026-12-05", "pagoEm": "2026-12-05", "contaId": 12, "categoriaId": null,
  "grupoTransferenciaId": null, "direcaoTransferencia": null, "observacao": null,
  "versao": 0, "criadoEm": "2026-11-30T...", "atualizadoEm": "2026-11-30T..."
}
```

```json
// 400 — direção inválida (Bean Validation)
{
  "type": "about:blank", "title": "Dados inválidos", "status": 400,
  "detail": "Dados inválidos.", "code": "DADOS_INVALIDOS",
  "instance": "/api/financas/ajustes",
  "message": "Dados inválidos.",
  "errors": [{ "campo": "direcao", "mensagem": "Direção inválida. Use POSITIVO ou NEGATIVO." }]
}
```

### 8.2 Decisões de contrato

- **Direção por enum `POSITIVO`/`NEGATIVO** (literal de RN-012 "ajuste positivo/negativo"), no campo `direcao` do
  request e `direcaoAjuste` no response/entidade/coluna. A magnitude é sempre positiva; o sinal vem da direção.
- **Sem categoria e com conta obrigatória** (CHECK + serviço): o ajuste é uma correção direta da conta, fora dos
  relatórios por categoria.
- **`descricao`/`observacao` iguais ao lançamento** (mesma defesa de texto) — o ajuste é um lançamento e mantém o
  histórico legível; a conta é obrigatória e a moeda vem da conta.
- **`pagoEm` opcional** (nulo = pendente), como a transferência; o cliente de ajuste imediato envia `pagoEm` =
  `data` (ou hoje).
- **Replay com `Location`** no envelope da idempotência (mesmo mecanismo da F1-T01/T03).
- **GET individual devolve o ajuste; a rota individual de lançamento só recusa a escrita.** `GET
  /api/financas/lancamentos/{id}` (e a lista/consulta) devolvem o ajuste normalmente; `PUT`/`DELETE` na rota
  individual de lançamento o recusam com 422 `AJUSTE_EM_ROTA_PROPRIA` (mesma decisão da transferência, D123), porque a
  edição/exclusão tem um único caminho: `/api/financas/ajustes/{id}`.
- **`moeda` é opcional no request** (ausente = moeda da conta); o cliente web a omite, como no lançamento (D76).
- **Sem rota/tabela/política/`GRANT` novo:** `direcao_ajuste` é uma coluna aditiva; as 4 políticas e o privilégio da
  V011 já cobrem a linha inteira.

## 9. Impacto por camada

- **API (esta sub-tarefa):**
  - `V013__financas_ajustes.sql`: `ALTER TABLE lancamentos ADD COLUMN IF NOT EXISTS direcao_ajuste VARCHAR(8)`,
    amplia o `CHECK` do tipo para `... , 'AJUSTE'` e adiciona `ck_lancamentos_ajuste_obrigatoria`
    (AJUSTE ⇒ direção + conta, sem categoria), `ck_lancamentos_ajuste_exclusiva` (direção nula fora de AJUSTE) e
    `ck_lancamentos_direcao_ajuste` (`POSITIVO`/`NEGATIVO`). Sem tabela/política/`GRANT`.
  - `model`: `TipoLancamento.AJUSTE`, novo enum `DirecaoAjuste` (`POSITIVO`/`NEGATIVO`) e o campo
    `direcaoAjuste` na entidade, com os `@Check` espelhados.
  - `SinalLancamento` (RN-012): `AJUSTE` soma/subtrai pela direção, fail closed; a assinatura passa a receber as
    duas direções (transferência e ajuste).
  - `LancamentoFinanceiroRepository`: as somas de saldo agrupam também por `direcao_ajuste`.
  - `AjusteSaldoService` (`criar`/`atualizar`/`excluir`) + `AjusteSaldoController` (`POST/PUT/DELETE
    /api/financas/ajustes`), DTOs `AjusteSaldoCriacaoRequest`/`AjusteSaldoAtualizacaoRequest` e
    `LancamentoFinanceiroResponse` ganha `direcaoAjuste`.
  - `LancamentoFinanceiroService`: a rota individual de lançamento passa a recusar `AJUSTE` (422), como
    `TRANSFERENCIA`.
- **Web (`-web`, concluída em 2026-11-30 — §14):** formulário de ajuste na tela de lançamentos (modo “Ajuste de
  saldo”) com direção, valor, data, conta e descrição; `Idempotency-Key` por envio; edição/exclusão pela rota
  própria; exibição com sinal, filtro `tipo=AJUSTE` e ajuste fora do lote.
- **Mobile (`-mobile`, pendente):** idem no app.
- **Skills:** `ds-financial` + `organiza-financas-dominio`; `ds-code-java` + `organiza-financas-backend`;
  `ds-database`; `ds-testing`.
- **Threat model:** coberto pelo geral (F0-T09): o ajuste é um lançamento a mais, com a mesma trilha/RLS/erros.

## 10. Testes esperados

| Cenário | Camada | Tipo | Regra |
|---|---|---|---|
| Criação POSITIVO/NEGATIVO com trilha, `Location` e replay | API | JUnit HTTP H2 | RN-012/100/112 |
| Ajuste entra no realizado/previsto (pago/pendente, âncora RN-014) | API | JUnit HTTP H2 + domínio | RN-010/011/012/014 |
| Sinal `POSITIVO`/`NEGATIVO` e combinação incoerente falha alto | API | unitário | RN-012 |
| Propriedades: sinal × magnitude aleatórios fluem para o saldo | API | propriedades (200 casos) | RN-012/010 |
| Edição/exclusão pela rota própria; rota de lançamento recusa (422) | API | JUnit HTTP H2 | RN-110/103 |
| Idempotência: replay e 422 de conteúdo divergente | API | JUnit HTTP H2 | RN-100/101 |
| Borda: direção/valor/data/moeda/conta arquivada/404 | API | JUnit HTTP H2 | contrato §8 |
| Isolamento por código (H2) e RLS (Testcontainers) | API | HTTP H2 + Testcontainers | ADR-0005/0006 |
| Flag desligada → 404 | API | JUnit HTTP H2 | ADR-0011 |
| Guarda estática da V013 (colunas/CHECKs/sem tabela/sem GRANT/initdb) | API | guarda (JUnit) | V013 |

## 11. Questões em aberto

- Nenhuma. As escolhas foram fechadas no modo autônomo (D215–D2xx em `docs/auto/DECISOES-F1.md`): escopo só
  `-api`; `direcao` `POSITIVO`/`NEGATIVO` com magnitude positiva; sem categoria; `descricao`/`observacao`/
  `pagoEm` como no lançamento; `AJUSTE` no mapa de sinal (RN-012) e no agrupamento do saldo; rota própria
  `POST/PUT/DELETE /api/financas/ajustes`; 422 na rota individual de lançamento; `--postgres` como condição de
  merge no CI.

## 12. Entrega da parte `-api` (F1-T07-api, 2026-11-30)

### 12.1 O que foi entregue

- **Migration `V013__financas_ajustes.sql`** (aditiva): `ALTER TABLE lancamentos ADD COLUMN IF NOT EXISTS
  direcao_ajuste VARCHAR(8)`, amplia o `CHECK` do tipo para `RECEITA/DESPESA/TRANSFERENCIA/AJUSTE` e adiciona
  `ck_lancamentos_ajuste_obrigatoria` (AJUSTE ⇒ direção + conta, sem categoria), `ck_lancamentos_ajuste_exclusiva`
  (direção nula fora de AJUSTE) e `ck_lancamentos_direcao_ajuste` (`POSITIVO`/`NEGATIVO`). Sem tabela, política,
  `GRANT` ou índice novo; a RLS/`GRANT` da V011 cobrem a coluna.
- **Modelo:** `TipoLancamento.AJUSTE` + enum `DirecaoAjuste` (`POSITIVO`/`NEGATIVO`) e o campo `direcaoAjuste` na
  entidade, com os `@Check` espelhados para o H2.
- **Saldo (RN-012):** `SinalLancamento.sinal(tipo, direcaoTransferencia, direcaoAjuste)` ganha o caso `AJUSTE`
  (`POSITIVO`→+1, `NEGATIVO`→−1, fail closed); as duas consultas de saldo agrupam também por `direcao_ajuste` e
  expõem `direcaoAjuste` no `SomatorioLancamento`.
- **Serviço/controller:** `AjusteSaldoService` (`criar`/`atualizar`/`excluir`) e `AjusteSaldoController`
  (`POST/PUT/DELETE /api/financas/ajustes`) com `Idempotency-Key`/replay de `Location`, `versao` no `PUT`, 404
  indistinguível, 409 `CONTA_ARQUIVADA`/`CONFLITO_CONCORRENCIA`, 422 `MOEDA_INCOMPATIVEL`/
  `CHAVE_IDEMPOTENCIA_REUTILIZADA` e trilha `LANCAMENTO_FINANCEIRO` por operação. DTOs
  `AjusteSaldoCriacaoRequest`/`AjusteSaldoAtualizacaoRequest`; `LancamentoFinanceiroResponse` ganha `direcaoAjuste`.
- **Rota individual e lote:** `LancamentoFinanceiroService.exigirTipoIndividual` e o
  `LancamentoFinanceiroLoteService` passam a recusar `AJUSTE` (422 `AJUSTE_EM_ROTA_PROPRIA`), como a transferência;
  o filtro `tipo` da consulta aceita `AJUSTE`.
- **Sem dependência, serviço externo ou mudança em Tarefas/Admin.** Nenhum teste existente foi enfraquecido (os
  guardas de initdb só trocaram `13-privilegios.sql` → `14-privilegios.sql` e o filtro inválido trocou `AJUSTE` por
  `PAGAMENTO_FATURA`, agora realmente inválido).

### 12.2 Critérios de aceite desta sub-tarefa

- [x] **CA1** — `POST /ajustes` `POSITIVO` → 201 + `Location`, `tipo=AJUSTE`, `direcaoAjuste=POSITIVO`,
  `categoriaId` nulo e uma linha `CRIAR` na trilha com o retrato `direcaoAjuste`.
- [x] **CA2** — ajuste positivo soma e negativo subtrai no realizado; pendente (`pagoEm` nulo) entra no previsto
  (RN-010/011/012).
- [x] **CA3** — `PUT`/`DELETE` pela rota própria com `versao`/409 e trilha `ALTERAR`/`EXCLUIR`; a rota individual de
  lançamento (e o lote) recusam o ajuste com 422.
- [x] **CA4** — replay devolve o mesmo 201/`Location`; mesma chave com conteúdo diferente → 422.
- [x] **CA-limite** — direção inválida, valor decimal/zero/negativo/string, data fora do ano 0001–9999, conta
  inexistente/de outro espaço (404), conta arquivada (409), moeda divergente (422); R$ 0,01/centavos ímpares exatos.
- [ ] **CA-isolamento** — isolamento por código no H2 e cenários PostgreSQL escritos
  (`ajustesPersistemComDirecaoIdempotenciaEIsolamentoNoPostgreSQL` e `ajustesPorEspaco`); **pendente de execução no
  CI** (`--postgres` ignorado no ambiente) — condição de merge.
- [x] **CA-flag** — flag desligada → 404 idêntico a rota inexistente, sem criar espaço; sem token continua 401.
- [x] **CA-contrato** — `tipo=AJUSTE`, `direcaoAjuste`, `valorCentavos`+`moeda`, datas ISO; sem `espacoId`/dono;
  sem categoria.
- [x] **CA-tarefas** — suíte completa verde; nenhum teste existente enfraquecido.

### 12.3 Execução real (2026-11-30)

- `bash scripts/verify-premium.sh --backend` **verde** (`OK: backend compilado e testado` + `OK: gate Web/Admin
  concluído (backend)`). Suíte H2 (`./mvnw test -Dspring.profiles.active=local -Dtest='!PostgresIntegrationTests'`):
  **526 testes, 0 falhas, 0 erros, 0 ignorados** (501 anteriores + 25 novos: 10 de `AjustesSaldoApiTests`, 2 de
  `AjustesSaldoFlagDesligadaTests`, 4 de `AjustesSaldoBaseTests`, 5 de `AjusteSaldoServiceTests`, 2 de
  `AjusteSaldoPropriedadesTests`, 1 em `SaldoFinanceiroServiceTests` e 1 em `SinalLancamentoTests`).
- `bash scripts/verify-premium.sh --postgres` executou os **43 testes PostgreSQL** (41 anteriores + 2 novos do
  ajuste) e todos ficaram **ignorados** pelo ambiente: o Ryuk não sobe no Colima
  (`error while creating mount source path ... operation not supported`) e o gate falha no check `skipped="0"`.
  **Condição de merge:** rodar no CI (job `web-postgres`), como nas tarefas anteriores.
- Validação humana pendente: nenhuma tela nesta parte; a conferência visual fica com a `-web`.

### 12.4 Decisões da parte

`docs/auto/DECISOES-F1.md` D215–D224: escopo só `-api` com `V013` própria aditiva (D215); direção `POSITIVO`/
`NEGATIVO` com magnitude positiva (D216); sem categoria, conta obrigatória (D217); contrato
`POST/PUT/DELETE /ajustes` com `direcaoAjuste` no response (D218); `pagoEm` opcional (D219); `AJUSTE` no mapa de
sinal e no agrupamento do saldo (D220); 422 na rota individual e no lote (D221); sem tabela/política/`GRANT`/índice
(D222); propriedades/HTTP/guarda/PostgreSQL e `--postgres` condição de merge (D223); documentação sem ADR (D224).

### 12.5 Pendências desta parte

- **`-web`/`-mobile`:** consomem o contrato da §8; a `-web`/`-mobile` ficam para as sub-tarefas próprias.
- **`--postgres`/CA-isolamento:** condição de merge no CI (`web-postgres`), não executado neste ambiente.
- **Teto do saldo inicial (`> 2^53-1`)** continua com a F1-T10/owner (D165); o ajuste usa o teto de valor de
  lançamento (R$ 100 bi), dentro do inteiro seguro do JavaScript.

## 13. Correções da revisão/auditoria (rodada 1, 2026-11-30)

> `reviewer`: **APROVADO COM RESSALVAS** (2 médios + baixos). `security-auditor`: **SEM ACHADO BLOQUEANTE/ALTO**
> (1 baixo de replay cross-space). Nenhum teste foi enfraquecido; nenhum contrato de sucesso mudou. Os únicos
> comportamentos novos são a ordem da checagem de `versao` no `PUT` (409 antes de conta/moeda) e a extração de
> `observacao` para `CamposLancamento` (comportamento idêntico).

### 13.1 O que mudou

- **Leitura (médio #1):** novo teste `leituraDevolveAjuste` prova que `GET /lancamentos` (legada),
  `GET /lancamentos/consulta?tipo=AJUSTE` e `GET /lancamentos/{id}` devolvem `tipo=AJUSTE`/`direcaoAjuste`/
  `valorCentavos`/`moeda`; o filtro `tipo=AJUSTE` é aceito e a rota individual recusa `PUT`/`DELETE` com 422
  `AJUSTE_EM_ROTA_PROPRIA` (já coberto por `rotaIndividualDeLancamentoRecusaAjuste`).
- **Lote (médio #2):** novo teste `loteRecusaAjuste` — `MARCAR_PAGO`, `EXCLUIR` e `MUDAR_CATEGORIA` sobre um ajuste
  respondem 422 `AJUSTE_EM_ROTA_PROPRIA`, o ajuste permanece intacto (tipo/direção/valor) e nenhuma trilha parcial
  (`ALTERAR`/`EXCLUIR`) é gravada.
- **RLS PG (baixo #3):** `ajustesPorEspaco` captura a conta do espaço B e a usa no insert do ajuste de B — a FK
  composta `(espaco_id, conta_id)` fica satisfeita e só a política de RLS pode recusar (`42501`).
- **Bordas HTTP (baixo #4):** novo teste `bordasDeValorEContaDeOutroEspaco` — conta de outro espaço → 404; `1`,
  ímpar e `TETO_CENTAVOS` aceitos; `TETO+1` e `Long.MAX_VALUE` → 400 `DADOS_INVALIDOS` com `errors[valorCentavos]`.
- **Edição em conta arquivada (baixo #5):** novo teste `edicaoEmContaArquivada` — `PUT` mantendo a conta arquivada →
  200; trocando para outra arquivada → 409 `CONTA_ARQUIVADA` (D77).
- **Ordem da `versao` (baixo #6):** `AjusteSaldoService.atualizar` compara a `versao` logo após `carregar`, antes de
  conta/moeda/arquivamento (como `TransferenciaService`, D128); novo teste `versaoVencidaVenceOutrosErros` prova
  `409 CONFLITO_CONCORRENCIA` antes de `CONTA_ARQUIVADA`/`MOEDA_INCOMPATIVEL`.
- **Texto (baixos #7/#8/#10):** §4 corrige RN-100/RN-101 (mesma chave+conteúdo igual → replay; chave+conteúdo
  diferente → 422; chave diferente → criação); CA3 esclarece que o `DELETE` não tem corpo (409 só pela corrida do
  `@Version`); §12.3 passa a `501 anteriores + 25 novos` (inclui `SinalLancamentoTests`).
- **Javadocs (baixo #9):** `MODELO-DE-DADOS.md` (`categoria_id` nulo também em ajuste), `LancamentoFinanceiro`
  (sinal do tipo **e** da direção; parágrafo do ajuste), `RetratoLancamento` (F1-T07) e `CamposLancamento` (ajuste).
- **Duplicação (info #11):** `observacao`/`OBSERVACAO_INVALIDA` movidos para `CamposLancamento.observacao`
  (comportamento idêntico); `LancamentoFinanceiroService` e `AjusteSaldoService` passam a delegar.
- **Replay cross-space (segurança baixo #12):** cenário PG — B com a mesma chave K de A não recebe o id/resposta de
  A (mesmo corpo com a conta de A → 404; corpo próprio → 201 com id próprio), provando a chave única por espaço.
- **Compatibilidade do Web (médio #13, só documentação):** registrado em D231/spec §12.5/§13.4, PROGRESS e roadmap
  que a flag **não pode ser ligada** antes de `F1-T07-web`/`-mobile` tratarem `AJUSTE`/`direcaoAjuste` (sinal,
  edição/exclusão por `/ajustes`, filtros e lote) — a correção funcional fica na `F1-T07-web`.
- **Lock dos `ADD CONSTRAINT` (operacional baixo #14, só documentação):** nota no `database/migrations/README.md` e
  no `docs/DEPLOY-VM-POSTGRESQL.md` sobre a janela curta de lock dos `ADD CONSTRAINT ... CHECK` da V013 (se o volume
  crescer, `NOT VALID` + `VALIDATE CONSTRAINT` com `lock_timeout`), sem alterar a migration já revisada.

### 13.2 Execução real da rodada (2026-11-30)

- `bash scripts/verify-premium.sh --backend` **verde**: suíte H2 **531 testes, 0 falhas, 0 erros, 0 ignorados**
  (526 da entrega + 5 novos de `AjustesSaldoApiTests`: leitura, lote, bordas, conta arquivada e ordem da versão).
- `--postgres` continua **bloqueado no ambiente** (Ryuk/Colima): os **43 testes** (com os cenários de ajuste
  ampliados — RLS com conta do espaço B e replay cross-space) ficam ignorados; **condição de merge** no CI
  (`web-postgres`).

### 13.3 Decisões da rodada

`docs/auto/DECISOES-F1.md` D225–D232: ordem da `versao` no `PUT` (D225); `observacao` em `CamposLancamento` (D226);
testes de leitura/lote/bordas/conta arquivada (D227–D230); compatibilidade do Web — flag só após `-web`/`-mobile`
(D231); lock dos `ADD CONSTRAINT` da V013 (D232).

### 13.4 Pendências após a rodada

- **`-web`/`-mobile`** continuam pendentes; até lá a flag deve permanecer desligada em produção (D231).
- **`--postgres`/CA-isolamento:** condição de merge no CI.
- **Teto do saldo inicial (`> 2^53-1`)** segue com F1-T10/owner (D165).

## 14. Entrega da parte `-web` (F1-T07-web, 2026-11-30)

### 14.1 O que foi entregue

- **Formulário de ajuste na tela de lançamentos:** `/financas/lancamentos` ganhou o tipo **“Ajuste de saldo”** no
  formulário existente (sem rota/componente novo), com direção (`Entrada`/`Saída`), valor em centavos, data, conta,
  descrição, observação e o mesmo checkbox “Já foi pago” (`pagoEm` nulo = pendente). No modo ajuste a categoria e a
  conta de destino somem, o tipo fica travado na edição e a prévia do valor é assinada pela direção
  (D233/D234/D238).
- **`Idempotency-Key` por envio:** `AjusteSaldoService.criar` envia o header gerado por `chaveIdempotencia()`; a
  chave é reusada na retentativa do mesmo payload e renovada após sucesso ou alteração dos dados (mesma regra da
  F1-T03, RN-100).
- **Edição/exclusão pela rota própria:** `PUT/DELETE /api/financas/ajustes/{id}` com a `versao` lida e o tipo
  travado; 409 `CONFLITO_CONCORRENCIA` sai da edição e recarrega, 404 idem, e a rota individual de lançamento não é
  chamada para ajuste (D236). A exclusão mantém confirmação em dois passos, foco no “Confirmar” e retorno ao título
  da lista (WCAG 2.4.3).
- **Lista:** o ajuste aparece como linha própria com o sinal da direção (`+`/`-`), badge “Ajuste de entrada/saída”,
  “Sem categoria” e status pago/pendente; o histórico mostra o campo `direcaoAjuste` (“Direção do ajuste”). O ajuste
  **não** tem checkbox nem entra em “Selecionar todos”/ações em lote, então o 422 `AJUSTE_EM_ROTA_PROPRIA` da API
  não é provocado pela tela (D235/D237).
- **Filtro:** `AJUSTE` no select de tipo, aceito na URL (`?tipo=AJUSTE`) e enviado à consulta; valores inválidos
  continuam descartados.
- **Erros/acessibilidade:** Problem Details por campo (`direcao`, `valorCentavos`, `data`, `contaId`, `pagoEm`,
  `observacao`) com foco no primeiro campo inválido; o select de direção recebe `aria-invalid`, mensagem e foco
  quando o servidor o marca. Nenhum valor financeiro vai para `localStorage`/`sessionStorage` (W4).
- **Sem backend/migration/dependência:** nenhuma rota, DTO, tabela ou biblioteca nova; nenhum arquivo de
  Tarefas/Admin/shell. A flag `app.modulos.financas.habilitado` continua `false` por padrão.

### 14.2 Critérios de aceite desta sub-tarefa

- [x] **Formulário** de ajuste com direção, valor, data, conta e descrição; `pagoEm` opcional (nulo = pendente) e
  observação; `Idempotency-Key` em cada criação.
- [x] **Sinal/exibição** na lista: entrada soma (`+`), saída subtrai (`-`), sem categoria e sem misturar com
  receita/despesa.
- [x] **Edição/exclusão** pela rota própria com `versao`/409, confirmação de exclusão e trilha exibida no histórico.
- [x] **Filtro de tipo** aceita `AJUSTE` (select e URL).
- [x] **Ação em lote** nunca inclui ajuste (sem checkbox e fora da seleção/itens enviados).
- [x] **Sem regressão** em Tarefas/Admin; nenhum teste existente enfraquecido.

### 14.3 Execução real (2026-11-30)

- `bash scripts/verify-premium.sh` (gate **completo**) **verde**: backend H2 inalterado (**531 testes**) +
  `package`, `tsc --noEmit` sem erros, build Angular concluído (com o WARNING de budget de 650 kB já conhecido) e
  **397 testes Karma, 0 falhas** (376 anteriores + 17 da entrega + 4 da rodada 1: 3 de `AjusteSaldoService`, 1 do
  domínio de filtros, 1 do domínio de histórico, 1 de `agruparLancamentos` e 15 do componente — exibição/sinal,
  direção nula neutra, criação positiva e negativa pendente, idempotência, edição pela rota própria, 409, exclusão,
  lote, filtro, 400 da direção com foco, validação local/dica da direção, “data do ajuste”, 401 em ação com limpeza
  de estado e W4).
- `--postgres` não se aplica (nenhum arquivo de `backend/` ou `database/` foi alterado).
- Validação humana no navegador continua pendente (não há como fazê-la no modo autônomo).

### 14.4 Decisões da parte

`docs/auto/DECISOES-F1.md` D233–D241: modo “Ajuste de saldo” no formulário da tela de lançamentos (D233); request
`direcao`/response `direcaoAjuste` com `moeda` omitida e `pagoEm` pelo checkbox (D234); ajuste fora da seleção e do
lote (D235); edição/exclusão pela rota própria com `versao` e tipo travado (D236); exibição assinada, “Sem
categoria”, filtro na URL e direção no histórico (D237); direção com rótulos de entrada/saída e sem default de
pagamento (D238); sem ADR/dependência (D239); evidência de testes/gate (D240); D231 fecha para o web e a flag só
pode ser ligada após a `-mobile` (D241).

### 14.5 Pendências desta parte

- **`-mobile`:** consome o contrato da §8 com os mesmos comportamentos de exibição/edição/exclusão; a flag
  `app.modulos.financas.habilitado` continua **desligada** em produção até lá (D241).
- **`--postgres`/CA-isolamento da `-api`:** segue como condição de merge no CI (`web-postgres`).
- **Teto do saldo inicial (`> 2^53-1`)** segue com F1-T10/owner (D165).
