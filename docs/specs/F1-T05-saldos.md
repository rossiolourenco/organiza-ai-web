# Spec F1-T05: Saldos realizado e previsto

> Modelo `docs/specs/_TEMPLATE.md`, no nível do exemplo `docs/specs/F1-T04-transferencias.md`.

- **Status:** Aprovada (modo autônomo, 2026-11-29) · parte `-api` concluída em 2026-11-30 (entrega na §12) · parte
  `-web` concluída em 2026-11-30 (entrega na §13; correções da revisão na §13.6); `-mobile` pendente
- **Data:** 2026-11-29 · **Responsável:** dono do produto (aprovada pelo executor no modo autônomo)
- **Tarefa:** F1-T05 · **Fase:** 1 · **Prioridade:** P0 · **Release:** 4.0
- **Requisitos:** RF-012 (RF-060 consome) · **Regras:** RN-001, RN-005, RN-010, RN-011, RN-012, RN-013, RN-014,
  RN-015, RN-080 · **ADRs:** 0003, 0004, 0005, 0006, 0007
- **Sub-tarefas:** `F1-T05-api` (organiza-ai-web) · `F1-T05-web` (organiza-ai-web) · `F1-T05-mobile`
  (organiza-ai)
- **Depende de:** F1-T01 (contas e saldo inicial), F1-T03 (lançamentos pagos/pendentes), F1-T04 (transferências)

## 1. Problema e objetivo

O usuário precisa saber **quanto tem** em cada conta e **quanto terá** em uma data (fim do mês, por exemplo) sem
fazer conta. Hoje o módulo guarda saldo inicial, lançamentos pagos/pendentes e transferências, mas não expõe
saldo nenhum. Sucesso: a API devolve, por conta, o saldo **realizado** na data pedida (RN-010) e o **previsto**
na mesma data (RN-011), com o total das contas ativas para o dashboard (RF-060), calculado **só no backend**
(ADR-0003).

## 2. Usuários e cenários

Dono do espaço pessoal (único papel até a F4-T01). Como Ana, abro Finanças e vejo "Corrente: R$ 1.250,00" e
"Previsto no fim do mês: R$ 1.100,00" — a API entrega os dois números prontos; o web/app só formatam centavos.

## 3. Requisitos funcionais

| ID | Requisito | Prioridade |
|---|---|---|
| RF-012 | Saldo atual (realizado) e saldo previsto (inclui pendentes até uma data) por conta | Must |
| RF-012.1 | Data de referência opcional (`data`), padrão "hoje" no fuso do espaço (RN-080) | Must |
| RF-012.2 | Contas arquivadas com saldo calculável, fora da lista e do total por padrão (RN-015) | Must |
| RF-012.3 | Total realizado e previsto das contas devolvidas, na moeda do espaço (RF-060) | Must |

## 4. Regras de negócio

- **RN-010** realizado(D) = saldo inicial + Σ(entradas pagas com `pagoEm ≤ D`) − Σ(saídas pagas com
  `pagoEm ≤ D`). Exemplo: conta nasce com R$ 1.000,00 em 01/01; receita paga de R$ 300,00 em 10/01; despesa paga
  de R$ 100,00 em 01/02; receita paga de R$ 50,00 em 01/03 → realizado em 15/02 = R$ 1.200,00 e em 31/03 =
  R$ 1.250,00.
- **RN-011** previsto(D) = **realizado hoje** + Σ(entradas pendentes com `data ≤ D`) − Σ(saídas pendentes com
  `data ≤ D`). Exemplo do item acima com despesa pendente de R$ 200,00 em 20/12: previsto em 31/12 =
  R$ 1.250,00 − R$ 200,00 = R$ 1.050,00; previsto em 30/11 (D antes de hoje) = R$ 1.250,00 (a despesa vence
  depois de D). Pendente **atrasada** (data no passado e ainda não paga) entra na conta — é o literal da regra.
- **RN-012** entradas somam: receita, transferência `ENTRADA`, ajuste positivo; saídas subtraem: despesa,
  transferência `SAIDA`, `PAGAMENTO_FATURA`, ajuste negativo. Até esta tarefa existem `RECEITA`, `DESPESA` e
  `TRANSFERENCIA` (com `direcaoTransferencia`); o mapa de sinal é fechado e falha alto em combinação incoerente
  (transferência sem direção). Uma transferência muda as duas contas e **não muda** o total do espaço.
- **RN-013** compra no cartão não afeta saldo de conta (só o pagamento da fatura afeta). Não há tipo de cartão até
  a F2; o mapa de sinal não inclui compra e a tarefa dona (F2-T02/T03) estende o mapa respeitando esta regra.
- **RN-014** lançamento com `data` anterior à `data_saldo_inicial` da conta **não entra** em nenhum dos saldos
  (pago ou pendente); a data exata do saldo inicial conta. Um pagamento com `pagoEm` anterior à data inicial também
  fica fora do realizado — o saldo inicial já é o retrato da conta naquela data e contá-lo seria contar duas vezes o
  mesmo dinheiro. Exemplo: conta com saldo inicial em 01/02 e despesa paga em 15/01 → a despesa é ignorada.
- **RN-015** conta arquivada continua com o saldo calculável, mas por padrão não aparece na resposta nem soma no
  total; `incluirArquivadas=true` devolve a conta e o total passa a somar exatamente as contas devolvidas.
- **RN-005/RN-001** todos os valores são centavos inteiros (`long`) na moeda do espaço; nenhum `float`/`double`.
  `Dinheiro` soma com estouro detectado (`Math.addExact`), nunca com valor errado.
- **RN-080** "hoje" é o dia no fuso do espaço (`espacos.fuso`, padrão `America/Sao_Paulo`), nunca UTC. A resposta
  devolve `hoje` e `data` (a data efetivamente usada) para o cliente não recalcular.
- **`pagoEm` no futuro:** um lançamento pago com `pagoEm > D` não entra em realizado(D); como a RN-011 projeta
  apenas **pendentes**, ele **não** entra em previsto(D) até ser efetivamente "de hoje" (o previsto é ancorado no
  realizado do dia). Registrado no contrato (§8.2).
- **Idempotência e auditoria:** não se aplicam — a rota é **somente leitura** (nenhum efeito, nenhuma chave, nenhuma
  linha de trilha). RN-100..103 seguem valendo para as escritas que alimentam o cálculo.

## 5. Fora de escopo

- Dashboard/resumo financeiro e alertas (F1-T08); filtros, busca, paginação e histórico (F1-T06); ajuste de saldo
  (F1-T07); cartão/fatura (F2); parcelamento/recorrência (F2); relatórios (Fase 3); multi-moeda (F4-T03).
- Migration, tabela, view materializada ou índice novo: o cálculo é leitura sobre `contas_financeiras` e
  `lancamentos` (índice `(espaco_id, conta_id, data)` da V011 já atende o filtro principal).
- Telas: a parte `-web` e a `-mobile` consomem este contrato nas sub-tarefas próprias.

## 6. Critérios de aceite

- [ ] **CA1** — Dado conta com saldo inicial R$ 1.000,00 em 01/01, receita paga R$ 300,00 em 10/01, despesa paga
  R$ 100,00 em 01/02 e receita paga R$ 50,00 em 01/03, quando `GET /saldos?data=2026-02-15`, então realizado =
  R$ 1.200,00 (a receita de 01/03 ainda não conta).
- [ ] **CA2** — Dado o mesmo cenário com uma despesa **pendente** de R$ 200,00 em 20/12, quando `?data=2026-12-31`,
  então previsto = realizado de hoje − R$ 200,00; quando `?data=2026-11-30`, então a pendente de 20/12 não entra.
  Pendente atrasada (data no passado, não paga) entra em previsto(D) com D ≥ a data.
- [ ] **CA3** — Transferência paga de R$ 500,00 da Corrente para a Poupança: Corrente − R$ 500,00, Poupança
  + R$ 500,00, total do espaço inalterado; a transferência não é contada como receita nem despesa (RN-012/022).
- [ ] **CA4** — Lançamento com `data` anterior à `data_saldo_inicial` (pago ou pendente) não altera realizado nem
  previsto; o lançamento na própria data inicial altera (RN-014).
- [ ] **CA5** — Conta arquivada: fora da lista e do total por padrão; com `incluirArquivadas=true` aparece com o
  saldo calculado e entra no total (RN-015).
- [ ] **CA-limite** — Espaço sem conta (lista vazia, totais 0, moeda do espaço); conta sem lançamento (realizado =
  saldo inicial); saldo inicial negativo; R$ 0,01 e centavos ímpares somados exatamente; virada de mês/ano; 29/02
  em ano bissexto (2028); `data` antes da data inicial (realizado = saldo inicial e previsto = realizado de hoje);
  pago com `pagoEm` > D fora do realizado(D) e do previsto(D); `data` inválida/fora de 0001–9999 → 400
  `VALOR_INVALIDO` com `errors[data]`; `?data=` vazio usa o padrão.
- [ ] **CA-isolamento** — Contas e lançamentos de outro espaço não aparecem nem influenciam os saldos (filtro por
  `espaco_id` no repositório **e** RLS no PostgreSQL).
- [ ] **CA-flag** — Flag desligada → `GET`/método errado em `/api/financas/saldos` respondem o mesmo 404 de rota
  inexistente, sem criar espaço.
- [ ] **CA-contrato** — JSON com `hoje`, `data`, `moeda`, `contas[]` (cada uma com `moeda` e datas ISO) e os dois
  totais em centavos; nenhum valor sem moeda (RN-001); sem `versao`/trilha (leitura).
- [ ] **CA-tarefas** — Gates de Tarefas/Admin verdes; nenhum teste existente enfraquecido.

## 7. Requisitos não-funcionais

- **Segurança:** Bearer obrigatório (401 sem token), rota sob o guard da flag e sob `/api/financas/**`; nenhum id
  de espaço/usuário vem do cliente; leitura só do próprio espaço (ADR-0005/0006). Leituras **não** consomem o
  rate limit de escritas (DD-02).
- **Dados pessoais:** só nome/tipo de conta e valores; nada de PII nova e nenhum valor financeiro em log.
- **Performance:** consultas **agregadas** por conta/tipo/direção (não carrega lançamentos na memória); 2–3
  consultas por conta, cobertas pelo índice `(espaco_id, conta_id, data)`. O custo cresce com **nº de contas ×
  consultas por conta** (D155); a medição de p95 da F1-T08 deve medir esse fator e só então avaliar a consulta
  única por `join`/índice novo. O `GET` continua **fora** do rate limit de escritas (DD-02).
- **Acessibilidade/UX dos clientes:** formatação pt-BR (`R$ 1.234,56`, `-R$ 1.234,56`) e `dd/mm/aaaa`, como F0-T08;
  é `-web`/`-mobile`.

## 8. Contrato da API

### 8.1 Rotas

| Método | Rota | Request | Response | Erros |
|---|---|---|---|---|
| GET | `/api/financas/saldos?data=AAAA-MM-DD&incluirArquivadas=false` | query `data` (opcional, ISO; padrão = hoje no fuso do espaço) e `incluirArquivadas` (opcional, padrão `false`) | 200 `SaldosResponse` | 400 `VALOR_INVALIDO` (`errors[data]`) · 401 `NAO_AUTENTICADO` · 404 `NAO_ENCONTRADO` (flag desligada) |

Não há rota por conta: a lista já entrega o saldo de cada conta e o cliente escolhe (mesma decisão da F1-T04 para
`/transferencias`). Não há `POST`/`PUT`/`DELETE`: a rota é somente leitura.

```json
// GET /api/financas/saldos?data=2026-12-31  (Idempotency-Key não se aplica)
{
  "hoje": "2026-11-29",
  "data": "2026-12-31",
  "moeda": "BRL",
  "contas": [
    {
      "contaId": 12,
      "nome": "Corrente",
      "tipo": "CORRENTE",
      "moeda": "BRL",
      "arquivada": false,
      "saldoInicialCentavos": 100000,
      "dataSaldoInicial": "2026-01-01",
      "saldoRealizadoCentavos": 124900,
      "saldoPrevistoCentavos": 104900
    }
  ],
  "totalRealizadoCentavos": 124900,
  "totalPrevistoCentavos": 104900
}
```

```json
// 400 — data fora do ISO/intervalo
{
  "type": "about:blank", "title": "Valor inválido", "status": 400,
  "detail": "Data inválida. Use AAAA-MM-DD.", "code": "VALOR_INVALIDO",
  "instance": "/api/financas/saldos",
  "message": "Data inválida. Use AAAA-MM-DD.",
  "errors": [{ "campo": "data", "mensagem": "Data inválida. Use AAAA-MM-DD." }]
}
```

### 8.2 Decisões de contrato

- **`data` aplica-se aos dois saldos:** realizado(D) pela RN-010 e previsto(D) pela RN-011 (que ancora no
  **realizado de hoje**). O corpo devolve `hoje` **e** `data` para o cliente não inferir o fuso.
- **`data` como texto validado na borda** (`AAAA-MM-DD`, ano 0001–9999): erro de entrada vira
  `VALOR_INVALIDO`/`errors[data]`, que o web já traduz por campo (F0-T08); `?data=` vazio = padrão.
- **Totais = soma exatamente das contas devolvidas.** `incluirArquivadas=false` (padrão) realiza a RN-015 (arquivada
  fora do total); `true` inclui a arquivada na lista e no total, porque foi pedido explicitamente.
- **Borda RN-015 × transferência arquivada (decisão de produto da F1-T08):** como o total é a soma das contas
  devolvidas (D153), com `incluirArquivadas=false` uma transferência com **uma perna em conta arquivada** entra
  só pela perna da conta ativa. O total pode então **aumentar ou diminuir** pelo valor da transferência, embora a
  operação não crie nem destrua dinheiro no espaço (CA3 vale para as duas contas visíveis). O dashboard (F1-T08)
  decide a apresentação: total de todas as contas, bloco separado de arquivadas ou exclusão do par inteiro —
  registrado em D164 e na pendência da F1-T08.
- **`moeda` no topo e em cada conta:** RN-001/RN-005 (valor sempre com moeda); uma moeda por espaço até a F4-T03.
- **Sem `versao` e sem `Location`:** leitura pura, sem controle otimista nem criação.
- **Nome dos campos em português sem acento** (ADR-0004): `saldoRealizadoCentavos`, `saldoPrevistoCentavos`,
  `saldoInicialCentavos`, `totalRealizadoCentavos`, `totalPrevistoCentavos`.

## 9. Impacto por camada

- **API (esta sub-tarefa):**
  - `financas.dominio.CalculadoraSaldo` (função pura, Java puro) + `MovimentoSaldo` (centavos assinados, `data`,
    `pagoEm`).
  - `financas.service.SaldoFinanceiroService` (`@Transactional(readOnly = true)`, contexto de RLS, `Clock`
    injetável para o "hoje" no fuso do espaço, mapa de sinal RN-012 fail closed) e `SaldosDoEspaco` (resultado
    interno com `Dinheiro`).
  - `LancamentoFinanceiroRepository`: duas consultas agregadas (`somarPagosPorTipo`,
    `somarPendentesPorTipo`) por `espaco_id`/`conta_id`, com a âncora `data_saldo_inicial` (RN-014) e o limite da
    data (RN-010/011); agrupadas por tipo/direção para o sinal ser aplicado em Java (RN-012), sem `CASE` no SQL.
  - `financas.controller.SaldoFinanceiroController` (`GET /api/financas/saldos`) e DTOs `SaldosResponse` /
    `ContaSaldoResponse`.
  - **Sem migration**, sem entidade nova, sem dependência, sem auditoria/idempotência (leitura).
- **Web (`-web`, concluída em 2026-11-30):** card de saldos na tela de contas com data de referência, "Hoje",
  `incluirArquivadas` e os totais do servidor; cada linha mostra realizado/previsto. Só formata centavos e datas —
  nenhuma soma no cliente (§13, D166–D173).
- **Mobile (`-mobile`, pendente):** idem no app.
- **Skills:** `ds-financial` + `organiza-financas-dominio`; `ds-code-java` + `organiza-financas-backend`;
  `ds-testing`; `ds-frontend`/`organiza-financas-web` na parte `-web`.
- **Threat model:** coberto pelo geral (F0-T09): leitura isolada por espaço/RLS, sem PII nova, sem escritas; a
  agregação não expõe lançamento individual.

## 10. Testes esperados

| Cenário | Camada | Tipo | Regra |
|---|---|---|---|
| Realizado na data (pago ≤ D; limites inclusivos) | API | JUnit HTTP H2 | RN-010 |
| Previsto ancorado no realizado de hoje (pendentes ≤ D; atrasada entra) | API | JUnit HTTP H2 | RN-011 |
| Sinais de receita/despesa/transferência (`SAIDA`/`ENTRADA`), total do espaço inalterado | API | JUnit HTTP H2 | RN-012 |
| Lançamento antes da data inicial ignorado; na data inicial conta | API | JUnit HTTP H2 + domínio | RN-014 |
| Arquivada fora da lista/total por padrão; `incluirArquivadas=true` inclui | API | JUnit HTTP H2 | RN-015 |
| "Hoje" no fuso do espaço (instante fixo: São Paulo × Tóquio) | API | unitário (Mockito + `Clock`) | RN-080 |
| Comparação com soma independente em valores/datas aleatórios | API | propriedades (200 casos) | RN-010/011 |
| Invariância à ordem dos movimentos; delta do realizado por `pagoEm`; âncora | API | propriedades | RN-010/014 |
| Saldo inicial negativo, 1 centavo, zero, 29/02, virada de ano, sem movimento, espaço vazio | API | HTTP/domínio | RN-001/RN-010 |
| `data` inválida e fora do intervalo → 400 com `errors[data]`; `?data=` vazio | API | HTTP H2 | contrato §8 |
| Isolamento por código (espaço de B não entra no saldo de A) | API | HTTP H2 | ADR-0005 |
| Isolamento por RLS no PostgreSQL (dois espaços) | API | Testcontainers | ADR-0006 |
| Flag desligada → 404 idêntico a rota inexistente; sem espaço criado | API | HTTP H2 | ADR-0011 |
| Total do espaço = soma das contas; nenhum valor sem moeda | API | HTTP H2 | RN-001/RN-015 |

## 11. Questões em aberto

- Nenhuma. As escolhas foram fechadas no modo autônomo (D149–D160 em `docs/auto/DECISOES-F1.md`): escopo só
  `-api`; `GET /api/financas/saldos` com `data`/`incluirArquivadas`; RN-010/011/014 literais com a âncora dupla do
  realizado; mapa de sinal RN-012 no serviço; `Clock` injetável para a RN-080; sem migration/índice; `--postgres`
  como condição de merge no CI.

## 12. Entrega da parte `-api` (F1-T05-api, 2026-11-30)

### 12.1 O que foi entregue

- **Domínio (`financas.dominio`, Java puro):** `MovimentoSaldo` (centavos assinados, `data`, `pagoEm` nulo =
  pendente) e `CalculadoraSaldo` — `calcular` implementa as RN-010/011/014 sobre movimentos individuais
  (implementação de referência, comparada com a consulta no teste) e `compor` concentra as fórmulas que o serviço
  usa (realizado = inicial + pagos até D; previsto = inicial + pagos até hoje + pendentes até D). Somas com
  `Dinheiro`/`Math.addExact`; nenhum arredondamento (saldo é soma exata); estouro falha alto.
- **Repositório:** `LancamentoFinanceiroRepository.somarPagosPorTipo` e `somarPendentesPorTipo` — agregações por
  conta e por tipo/direção, com a âncora `data >= dataSaldoInicial` (RN-014), `pagoEm` entre a âncora e o limite
  (realizado) ou `data <= limite` (pendente) e filtro explícito por `espaco_id`. Consulta parametrizada, sem
  `CASE` no SQL.
- **Serviço:** `SaldoFinanceiroService` (`@Transactional(readOnly = true)`, contexto de RLS, `espacos.fuso` para o
  "hoje" com `Clock` injetável, `SinalLancamento` fechado para RN-012, totais em `Dinheiro`, escolha
  ativa/arquivada da RN-015) e `SaldosDoEspaco` como resultado interno.
- **Borda:** `GET /api/financas/saldos` com `data` (texto `AAAA-MM-DD`, vazio/ausente = hoje) e
  `incluirArquivadas` (padrão `false`), DTOs `SaldosResponse`/`ContaSaldoResponse` (centavos + `moeda`, datas ISO)
  e `400 VALOR_INVALIDO` com `errors[data]` para data inválida. Rota somente leitura: sem `Idempotency-Key`,
  `Location`, trilha ou lock; leituras não consomem o rate limit (DD-02). Moeda vinda do banco fora da lista ou
  conta em moeda divergente da do espaço falha alto (500), nunca 400/422 de entrada (D160/D161).
- **Sem migration, entidade nova, dependência ou alteração no núcleo/Tarefas/Admin/shell/frontend.** Nenhuma
  linha de trilha é gravada (a leitura não tem efeito); a RLS da V009/V011 continua sendo a segunda camada.

### 12.2 Critérios de aceite desta sub-tarefa

- [x] **CA1** — `GET /saldos?data=2026-03-31` no cenário do teste HTTP devolve realizado R$ 1.201,00 (a receita paga
  em 01/03 ainda não conta; a de 2025 fica fora da âncora) e o caso de 15/02 com R$ 1.200,00 está em
  `CalculadoraSaldoTests`.
- [x] **CA2** — previsto ancorado no realizado de hoje: despesa pendente de 20/12 não entra em 31/03 e entra em
  31/12; pendente atrasada entra; pago no futuro não entra no previsto (RN-011 literal); D antes de hoje também
  tem teste.
- [x] **CA3** — transferência paga de R$ 500,00: origem −R$ 500,00, destino +R$ 500,00, total do espaço inalterado
  (H2; o mesmo cenário está escrito no PostgreSQL).
- [x] **CA4** — lançamento (pago ou pendente) antes da data do saldo inicial não altera os saldos; o da própria data
  inicial conta; pagamento com `pagoEm` anterior à âncora também fica fora (decisão D151).
- [x] **CA5** — arquivada fora da lista e do total por padrão; `incluirArquivadas=true` a devolve com saldo e soma no
  total (RN-015).
- [x] **CA-limite** — espaço vazio (lista vazia, totais 0, moeda do espaço), conta sem movimento, saldo inicial
  negativo, centavos ímpares, pendente de 1 centavo, 29/02/2028, 31/12/9999, D antes da âncora, `pagoEm` > D,
  `data` inválida/fora de 0001–9999 → 400 com `errors[data]`, `?data=` vazio.
- [ ] **CA-isolamento** — código e agregação por espaço verdes no H2 e cenário PostgreSQL escrito
  (`saldosRealizadoEPrevistoNoPostgreSQL` e `saldosAgregadosPorEspaco`, este com o role restrito);
  **pendente de execução no CI** (`--postgres` ignorado neste ambiente) — condição de merge.
- [x] **CA-flag** — flag desligada → 404 idêntico ao de rota inexistente em `GET` e no método errado, sem `Allow`/
  `Accept` e sem criar espaço; sem token continua 401.
- [x] **CA-contrato** — `hoje`, `data`, `moeda`, `contas[]` com `moeda`/datas ISO e os dois totais em centavos;
  nenhum valor sem moeda; sem `versao`/`Location`/trilha.
- [x] **CA-tarefas** — suíte completa verde; nenhum teste existente enfraquecido ou alterado.

### 12.3 Execução real (2026-11-30)

- `bash scripts/verify-premium.sh --backend` **verde** (`OK: backend compilado e testado`), com `package` OK.
  Suíte H2 medida em `./mvnw test -Dspring.profiles.active=local -Dtest='!PostgresIntegrationTests'`:
  **469 testes, 0 falhas, 0 erros, 0 ignorados** (464 da entrega + 5 correções da rodada 1: 1 HTTP de relógio
  fixo no passado/futuro, 1 HTTP de moeda divergente no banco, 2 unitários de dado corrompido e 1 de arquitetura
  do DTO). `SaldosFinanceirosApiTests` 9, `SaldoFinanceiroServiceTests` 10 e `ArquiteturaModulosTests` 4.
- `bash scripts/verify-premium.sh` **completo verde** (`OK: gate Web/Admin concluído (full)`): backend 469 +
  `package` + `tsc`/build Angular + Karma (313, sem arquivo de frontend alterado).
- `bash scripts/verify-premium.sh --postgres` executou os **40 testes PostgreSQL** (38 anteriores + 2 novos) e
  todos ficaram **ignorados** pelo ambiente: o Ryuk não sobe no Colima
  (`error while creating mount source path '/Users/.../.colima/default/docker.sock': operation not supported`), então
  o gate falha no check `skipped="0"`. **Condição de merge:** rodar no CI (`job web-postgres`), como nas tarefas
  anteriores. Os cenários novos são `saldosRealizadoEPrevistoNoPostgreSQL` (fluxo + `ddl-auto=validate` + isolamento
  por espaço) e `saldosAgregadosPorEspaco` (agregação sob RLS com `organiza_ai_app`).
- Validação humana pendente: nenhuma tela nesta parte; a conferência visual dos números fica com a `-web`.

### 12.4 Decisões da parte

`docs/auto/DECISOES-F1.md` D149–D164: escopo só `-api` sem migration (D149); contrato `GET /saldos` com
`data`/`incluirArquivadas` e sem rota por conta (D150); RN-010/011/014 literais com âncora dupla do realizado
(D151); RN-012 no serviço e agregação por tipo/direção (D152); totais = contas devolvidas (D153); "hoje" no fuso do
espaço com `Clock` injetável (D154); 2–3 consultas agregadas por conta, sem índice novo (D155); `data` como texto
validado na borda (D156); domínio de referência × produção (D157); cobertura e `--postgres` (D158); documentação
sem ADR (D159); moeda corrompida no banco falha alto em vez de 400 (D160); moeda divergente/data inicial nula falham
alto antes da consulta (D161); DTO montado no mapper do serviço (D162); relógio fixo no HTTP/PG e teste passado/futuro
(D163); borda do total com perna arquivada e fator de medição da F1-T08 (D164); estouro de dado gravado na leitura
vira 500 e teto do saldo inicial fica com a F1-T10/owner (D165).

### 12.5 Pendências desta parte

- **`-mobile`:** pendente (a `-web` foi entregue na §13). A tela de contas da §13 e o contrato da §8 são a
  referência de comportamento: mesma data/`hoje` do servidor, arquivadas sob demanda e nenhuma soma no cliente.
- **`--postgres`/CA-isolamento:** condição de merge no CI (`web-postgres`), não executado neste ambiente.
- **Performance:** medição de p95 e eventual consulta única por `join` (ou índice novo) ficam com F1-T08/F1-T10, com
  dados reais; hoje o endpoint faz no máximo 3 agregações indexadas por conta, e a medição da F1-T08 deve incluir o
  fator **nº de contas × consultas por conta** (D155/D164). O `GET` segue fora do rate limit de escritas (DD-02).
  A leitura em `READ COMMITTED` não garante foto única do total sob escrita concorrente entre duas consultas (cada
  conta é consistente); se o dashboard exigir foto, avaliar `REPEATABLE READ` nessa leitura (D155).
- **F1-T08 — borda do total com conta arquivada:** com `incluirArquivadas=false`, uma transferência com uma perna em
  conta arquivada entra só pela perna ativa e faz o total variar pelo valor da transferência (D153/D164). O dashboard
  decide a apresentação de produto (total de todas as contas, arquivadas em bloco separado ou exclusão do par).
- **RLS × JPQL:** o cenário `saldosAgregadosPorEspaco` usa SQL equivalente em conexão crua do role `organiza_ai_app`
  (transação e `SET LOCAL` próprios), não a consulta JPQL do repositório. Ligar o mesmo JPQL exigiria um segundo
  datasource/repositório no role restrito — não é barato; fica registrado para a F1-T10 (D163).
- **F1-T06:** filtros/paginação da lista não mudam este contrato; se a lista passar a ser paginada, o saldo continua
  sendo do espaço inteiro (não da página).
- **F1-T10/owner — teto do saldo inicial:** `saldoInicialCentavos` aceita qualquer `long` (F1-T01); acima de
  `2^53-1` o número JSON perde precisão no JavaScript dos clientes. A leitura trata estouro de dado gravado como 500
  (D165), mas o teto de contrato (proposta `2^53-1`), a migração de contas acima dele e o texto dos clientes ficam
  com a **F1-T10/owner**; não foi aplicado nesta correção para não mudar o contrato da F1-T01.

### 12.6 Correções da revisão/auditoria (rodada 1, 2026-11-30)

- **Determinismo do `previsto`:** o bean `Clock` do módulo passou a ser injetado no serviço; H2 e PostgreSQL
  substituem por `RelogioAjustavel` (`@TestConfiguration`/`@Primary`) e o teste
  `previstoIndependenteDoRelogioDaMaquina` roda com relógio fixo em **2025** e **2027**, calculando o esperado por
  `CalculadoraSaldo.calcular` a partir do `hoje` devolvido (sem constante acoplada à máquina). O `hoje` fixo
  (29/11/2026) é asserido no H2 e no PG (D163).
- **Moeda da conta ≠ moeda do espaço:** validada no início de `saldoDaConta`; falha `IllegalStateException` → 500
  genérico, nunca 422 de entrada (D160/D161). Teste H2 corrompe a coluna no banco e confere o 500/`ERRO_INTERNO`
  sem detalhe interno.
- **`dataSaldoInicial` nulo:** guarda antes da consulta (`IllegalStateException`), com teste unitário que verifica
  que o repositório de lançamentos não é chamado (D161).
- **`dto` → `service`:** a montagem foi para `SaldosResponseMapper` (pacote `service`); `dto` só importa primitivos e
  `model`, e o teste de arquitetura proíbe `import ...financas.service` em `dto` (D162).
- **Comparação agregada:** o fixture agora tem uma transferência paga (uma perna por conta), e a comparação roda
  nas duas contas com o sinal de `TRANSFERENCIA` calculado de forma independente no teste; os totais são a soma das
  contas (D163).
- **Medição/custo:** D155 confirmada (2–3 consultas por conta, `GET` fora do rate limit); o fator
  **contas × consultas** entrou na medição da F1-T08 (D164).
- **Borda de arquivada:** registrada na §8.2, na §12.5 e no roadmap como item de produto da F1-T08 (D153/D164).

### 12.7 Verificação final (2026-11-30)

- **Estouro na leitura → 500:** com conta de `saldoInicialCentavos = Long.MAX_VALUE` e uma receita paga de 1
  centavo, o `GET /api/financas/saldos` passou a devolver **500 `ERRO_INTERNO`** com `correlationId` e sem ecoar
  valores (antes vazava `422 ESTOURO_ARITMETICO`). O serviço converte `EstouroAritmeticoException` em
  `IllegalStateException` (`falhaAlta`) e o `Math.multiplyExact` do sinal também vira o mesmo erro de domínio antes
  da conversão. Coberto por `SaldosFinanceirosApiTests.estouroNaLeituraVira500Generico` e
  `SaldoFinanceiroServiceTests.estouroDeValorGravadoFalhaAlto` (D165).
- **Causa × suprimido:** o `ExceptionHandlerExceptionResolver` do Spring procura handler também na cadeia de causas;
  um `ErroDominio` como causa fazia o 500 voltar como 400/422. O original vai como **suprimido** em `falhaAlta`, e o
  mesmo furo da moeda corrompida (D160) foi fechado com
  `SaldosFinanceirosApiTests.moedaComCodigoInvalidoNoBancoFalhaCom500Generico`.
- **Teto do saldo inicial:** **não** aplicado nesta correção (mudaria o contrato da F1-T01). Fica como pendência de
  produto com dono **F1-T10/owner** e efeito nos clientes `> 2^53-1` registrado na §12.5 e no `PROGRESS.md` (D165).
- **`RelogioAjustavel`:** o javadoc agora proíbe configurar a suíte para execução paralela (bean singleton mutável,
  leitura em outro thread) e o instante é `volatile`; `ThreadLocal` não serve porque o servidor HTTP lê o relógio de
  outro thread.
- **Formatação:** corpo de `transferenciaMudaAsContasENaoOTotal` quebrado após a assinatura (sem mudança de teste).
- **Gate (2026-11-30):** `bash scripts/verify-premium.sh` **full verde** — backend **472 H2** (464 da entrega + 5 da
  revisão + 3 desta verificação), 0 falhas/erros/skips + `package` + tsc/build + **313 Karma**, 0 falhas.
  `--postgres` segue ignorado no ambiente (Ryuk/Colima; **40 testes PG**), condição de merge no CI
  (`web-postgres`).

## 13. Entrega da parte `-web` (F1-T05-web, 2026-11-30)

### 13.1 O que foi entregue

- **Card "Saldos" na tela `/financas/contas`:** data de referência (`app-campo-data` da F0-T08), botão **Ver saldo**,
  botão **Hoje** e checkbox **Incluir contas arquivadas no saldo**; abaixo, os totais **realizado** e **previsto** da
  data com a moeda do espaço. A dica do card lembra que o total soma as contas devolvidas e que as arquivadas ficam
  fora por padrão (RN-015/D153); quando `data ≠ hoje`, uma segunda dica explica que o previsto parte do realizado de
  hoje (RN-011). A tela só formata centavos (`R$ 1.234,56`) e datas (`dd/mm/aaaa`), nunca soma (D168).
  Após a rodada 1, a dica diz que os totais somam as contas **incluídas no saldo** (não as "exibidas") e os totais
  ficam em uma região viva persistente com `aria-busy` na seção enquanto a consulta corre (§13.6).
- **Valores por conta:** cada linha da lista (ativa ou arquivada devolvida pela consulta) ganhou
  "Realizado R$ ... · Previsto R$ ..." com a moeda da própria conta. Conta arquivada fora do saldo por padrão mantém
  só a linha de saldo inicial; ao marcar o checkbox ela entra na consulta, na lista de saldos e no total.
- **Data e fuso (RN-080):** a primeira carga **omite `data`** e o campo recebe o `hoje` devolvido pelo servidor — a
  data do navegador nunca é usada como "hoje". **Hoje** consulta de novo sem `data`; **Ver saldo** aplica a data
  digitada. A **data aplicada** é guardada separada da digitação, então recargas em segundo plano não consultam uma
  data parcial nem sobrescrevem o campo (D167/D171).
- **Recarga:** o botão "Atualizar" e as escritas de conta (criar, editar, arquivar, desarquivar e excluir) relêem a
  lista **e** os saldos com a última data aplicada (D171).
- **Estados e erros (D170):** carregando, vazio (espaço sem conta → totais `R$ 0,00` e aviso "Nenhuma conta para
  exibir saldo."), erro dos saldos independente da lista ("Não foi possível carregar os saldos." + "Tentar novamente
  os saldos") e `400 VALOR_INVALIDO` com `errors[data]` marcando o campo. Valor fora do intervalo seguro de `number`
  vira `—` (RN-001/D165). Nenhum valor/estado financeiro vai para `localStorage`/`sessionStorage` (W4).
- **Sem backend, migration, dependência ou rota nova:** o contrato da §8 foi consumido como está; Tarefas, Admin,
  shell e a navegação de Finanças não mudaram. O card está em `/financas/contas` (D166), sem item novo de menu.

### 13.2 Critérios de aceite da parte `-web`

- [x] **CA-web-1** — com a flag ligada, `/financas/contas` mostra o card de saldos e a lista; `/financas` continua
  redirecionando para contas e a navegação não mudou.
- [x] **CA-web-2** — primeira carga sem `data`; campo preenchido com o `hoje` do servidor; "Hoje" consulta sem `data`;
  "Ver saldo" envia `data=AAAA-MM-DD`; data vazia ou parcial não chama a API, mostra mensagem e foca o campo.
- [x] **CA-web-3** — realizado e previsto por conta e totais **exatamente** como o servidor devolveu (centavos +
  moeda; totais divergentes da soma das linhas continuam sendo os do servidor), sem soma/arredondamento no cliente.
- [x] **CA-web-4** — `incluirArquivadas` alterna a consulta: padrão, arquivada fora da lista de saldos e do total;
  marcado, entra na chamada, na linha da conta e no total (RN-015).
- [x] **CA-web-5** — o previsto usa o `hoje`/`data` do servidor e a dica de âncora aparece quando `data ≠ hoje`
  (RN-011/RN-080).
- [x] **CA-web-6** — erro dos saldos não esconde as contas, tem retry próprio e `errors[data]` marca o campo
  (ADR-0007).
- [x] **CA-web-7** — criar/editar/arquivar/desarquivar/excluir e "Atualizar" relêem os saldos com a última data
  aplicada; a digitação em andamento não é usada nem apagada.
- [x] **CA-web-8** — valor não seguro mostra `—`; nenhum valor/estado financeiro em storage (W4).
- [x] **CA-web-9** — Tarefas/Admin/shell intactos; nenhuma dependência nova; gate completo verde.

### 13.3 Execução real (2026-11-30)

`bash scripts/verify-premium.sh` **full verde**: backend **472 H2**, 0 falhas/erros/skips + `package` + tsc/build
Angular + **325 testes Karma**, 0 falhas (313 anteriores + 12 novos: 3 do `SaldoFinanceiroService` e 9 do
componente). `--postgres` não se aplica ao diff (nenhum arquivo de backend/banco/migration); a condição de merge da
`F1-T05-api` no CI (`web-postgres`) segue valendo. Nenhum teste existente foi enfraquecido — os specs de contas e o
de rotas só ganharam o provider/fixture do serviço de saldos e helpers de seletor.

Validação humana pendente: conferir no navegador a digitação da data, o botão "Hoje", o checkbox de arquivadas, os
totais em telas estreitas e o anúncio das mudanças por leitor de tela; não há teste visual/E2E.

### 13.4 Decisões da parte

`docs/auto/DECISOES-F1.md` D166–D177: tela de contas sem rota nova (D166); data explícita com "Ver saldo"/"Hoje" e
`hoje` do servidor (D167); totais/linhas literais do servidor, sem soma no cliente (D168); resumo no topo e valores
nas linhas existentes (D169); erros independentes e `errors[data]` no campo (D170); data aplicada × digitação e
recarga pós-escrita (D171); testes/evidência (D172); documentação sem ADR (D173); **correções da rodada 1:** data
pedida no retry/recargas e primeira carga sem apagar digitação (D174), shape da resposta fora do contrato vira erro
com retry (D175), `data`/`incluirArquivadas` fora da URL com dono F1-T06 (D176) e moeda válida sem escala 2 exibe
`—` (D177).

### 13.5 Pendências desta parte

- **`-mobile`:** continua pendente no repositório `organiza-ai`; esta §13 e o contrato da §8 são a referência.
- **F1-T08 (dashboard):** herda a decisão de apresentação do total quando uma transferência tem uma perna em conta
  arquivada e `incluirArquivadas=false` (D153/D164) e a medição de p95 do endpoint; o card desta parte mostra o total
  literal do contrato, sem corrigi-lo no cliente.
- **F1-T06 — filtros/lista:** `data` e `incluirArquivadas` do card vivem só no estado do componente (sem query
  string); persistir na URL, se necessário, é decisão junto do formato dos filtros da lista (D176). A `F1-T06-api`
  (2026-11-30) entregou a consulta paginada e o histórico; o contrato de saldos desta spec não muda e a URL do card
  continua com a `F1-T06-web`.
- **Validação humana:** conferência visual/acessibilidade no navegador (não há E2E), incluindo o anúncio dos totais
  pela região viva e o `aria-busy` da seção.
- **`--postgres`/CA-isolamento:** segue condição de merge da API no CI (`web-postgres`), não tocada por esta parte.

### 13.6 Correções da revisão/auditoria (rodada 1, 2026-11-30)

- **Data pedida × data aplicada (D174):** `dataSolicitada` é gravada no início de toda consulta e é o que o retry
  ("Tentar novamente"), o checkbox de arquivadas, o "Atualizar" e as recargas pós-escrita enviam; a data efetiva da
  resposta (`dataAplicada = saldos.data`) alimenta só o rótulo "Realizado/Previsto em ...". Assim uma recarga de
  fundo não descarta um "Ver saldo" em voo nem repete uma data antiga depois de falha. A primeira carga só preenche
  o campo quando ele está pristine, preservando a data digitada enquanto a resposta não chega.
- **Controles durante a consulta:** campo e checkbox seguem editáveis (o submit explícito continua bloqueado por
  `saldosCarregando`), e a consulta em voo é substituída pela recarga mais nova pela geração.
- **Resposta fora do contrato (D175):** `respostaDeSaldosValida` valida lista de contas, datas/moeda e centavos
  inteiros antes de montar o `Map`; resposta malformada limpa os saldos, encerra o "Carregando" e mostra o erro
  genérico com retry, sem detalhe interno.
- **Acessibilidade:** a seção tem `aria-busy` enquanto `saldosCarregando` e os totais ficam em uma região viva
  persistente (`aria-live="polite" aria-atomic="true"`), criada com o componente e não junto do conteúdo.
- **Moeda (D177):** `formatarValor` só formata moeda ISO de escala 2; `JPY` (ou outra escala) exibe `—` em vez de
  ser trocado por `BRL`.
- **Copy:** a dica padrão passa a dizer que os totais vêm do servidor e somam as contas **incluídas no saldo**
  (arquivadas ficam fora por padrão), sem sugerir soma no cliente.
- **URL (D176):** `data`/`incluirArquivadas` não são persistidos em query string nesta parte; a decisão fica com a
  F1-T06 (filtros/lista) e está registrada na §13.5.
- **Testes (D172):** 9 testes novos no componente (primeira carga com `Subject`, retry com a data pedida, recarga
  de fundo durante "Ver saldo", região viva/`aria-busy`, 3 respostas fora do contrato, recarga pós-escrita com data
  aplicada, moeda fora da escala 2) e asserções de argumentos nas recargas existentes. Nenhum teste enfraquecido;
  a suíte anterior continua com as mesmas asserções (a única troca de texto é a copy da dica, corrigida com o novo
  conteúdo). Tarefas/Admin/shell e backend intactos.
- **Gate (2026-11-30):** `bash scripts/verify-premium.sh` **full verde** — backend **472 H2**, 0
  falhas/erros/skips + `package` + tsc/build Angular + **334 Karma**, 0 falhas (325 + 9 do componente).
  `--postgres` não se aplica ao diff (nenhum arquivo de backend/banco/migration); a condição de merge da
  `F1-T05-api` no CI (`web-postgres`) segue valendo.
