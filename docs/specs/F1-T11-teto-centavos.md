# Spec F1-T11: Teto `2^53-1` nos valores em centavos

> Modelo `docs/specs/_TEMPLATE.md`, no nível das specs da F1 (`F1-T03-lancamentos.md`, `F1-T07-ajuste-de-saldo.md`).
> Decisão do dono: **DD-05** (`docs/financas/DECISOES-DONO.md`); dívida P2 do `CHECKLIST-RELEASE-4.0.md §7`
> (D165). Decisões do executor: D291–D298 em `docs/auto/DECISOES-F1.md`.

- **Status:** Aprovada (modo autônomo, 2026-12-02) · parte `-api` concluída (§12)
- **Data:** 2026-12-02 · **Responsável:** dono do produto (aprovada pelo executor no modo autônomo)
- **Tarefa:** F1-T11 · **Fase:** 1 · **Prioridade:** P2 · **Release:** 4.0.x
- **Requisitos:** RNF-01 (valores exatos em centavos) · **Regras:** RN-001, RN-005 · **ADRs:** 0003, 0007
- **Sub-tarefas:** `F1-T11-api` (organiza-ai-web) — **somente API**; Web/Mobile não são partes desta tarefa
- **Depende de:** F1-T01 (contas), F1-T03 (lançamentos), F1-T04 (transferências), F1-T07 (ajustes)

## 1. Problema e objetivo

Os valores financeiros viajam no JSON como número inteiro em centavos (ADR-0003). O maior inteiro que o
JavaScript dos clientes (web e app) representa **exatamente** é `2^53-1` = `9.007.199.254.740.991`
(`Number.MAX_SAFE_INTEGER`). Acima disso o cliente lê um valor diferente do gravado — ex.: `Long.MAX_VALUE`
(`9223372036854775807`) chega como `9223372036854776000` —, o que pode exibir um saldo errado ou fazer a edição
devolver outro número.

Hoje o lançamento, a transferência e o ajuste já têm teto de negócio menor (`R$ 100 bilhões` =
`10.000.000.000.000` centavos, F1-T03/D89) e, portanto, já cabem no inteiro seguro. O vazamento está no
**saldo inicial da conta**: `saldoInicialCentavos` aceita qualquer `long` (F1-T01/D18). A decisão do dono
**(DD-05)**: recusar na API, com **400 e erro por campo**, todo valor em centavos acima de `2^53-1` ou abaixo de
`-(2^53-1)`, **sem mudar o JSON numérico** (continua inteiro, não vira string).

Sucesso: nenhum valor que o cliente não consiga representar entra pela API; a borda e o serviço recusam com o
mesmo contrato de erro; o valor limite é aceito e devolvido exatamente; lançamento/transferência/ajuste continuam
com o teto de negócio mais restrito; nenhum status/código existente muda.

## 2. Usuários e cenários

Dono do espaço pessoal (único papel até a F4-T01). Como Ana, importo o extrato de uma conta e digito o saldo
inicial alto (mas real) — até `R$ 90.071.992.547.409,91` é aceito e volta idêntico ao web e ao app. Se eu digitar
um valor absurdo (ou um cliente defeituoso enviar `Long.MAX_VALUE`), recebo 400 no campo `saldoInicialCentavos`
com a faixa permitida, sem nada gravado — em vez de criar uma conta que apareceria diferente em cada aparelho.

## 3. Requisitos funcionais

| ID | Requisito | Prioridade |
|---|---|---|
| RF-T11.1 | `POST /api/financas/contas` e `PUT /api/financas/contas/{id}` recusam `saldoInicialCentavos` fora de `[-(2^53-1), 2^53-1]` com **400 `DADOS_INVALIDOS`** e `errors[].campo = "saldoInicialCentavos"` | Must |
| RF-T11.2 | Os limites `±(2^53-1)` são **inclusivos** e devolvidos/gravados sem truncar | Must |
| RF-T11.3 | O serviço repete a regra (defesa em profundidade) para chamadas internas, com 400 `VALOR_INVALIDO` e o mesmo `errors[]` | Must |
| RF-T11.4 | Nenhum outro status, código de erro ou formato de sucesso muda; JSON de dinheiro continua número inteiro | Must |
| RF-T11.5 | Lançamento, transferência e ajuste continuam com o teto menor de `R$ 100 bilhões` (nenhuma mudança de comportamento) | Must |

## 4. Regras de negócio

- **RNF-01/RN-001** todo valor é inteiro em centavos (`long`/`BIGINT`), sem `float`/`double`; nenhum
  arredondamento nesta tarefa (não há cálculo novo: a regra é de **representação/contrato**).
- **DD-05** a API recusa na borda qualquer **valor ou saldo inicial** em centavos fora de
  `[-(2^53-1), 2^53-1]`; `2^53-1 = 9.007.199.254.740.991` centavos = **R$ 90.071.992.547.409,91**.
  - Exemplos aceitos: `0`, `-5000` (−R$ 50,00), `9007199254740991` (+R$ 90.071.992.547.409,91),
    `-9007199254740991` (o mesmo valor negativo).
  - Exemplos recusados (400, campo `saldoInicialCentavos`): `9007199254740992` (limite + 1),
    `-9007199254740992`, `9223372036854775807` (`Long.MAX_VALUE`) e `-9223372036854775808` (`Long.MIN_VALUE`);
    decimal (`1234.56`), string (`"1234"`) e inteiro fora do `long` continuam 400 como na F1-T01.
- **RN-005** a moeda continua a do espaço (422 `MOEDA_INCOMPATIVEL` para divergência) — inalterada.
- **Lançamento/transferência/ajuste** já recusam acima de `10.000.000.000.000` centavos (D89); `10^13 < 2^53-1`,
  então esses campos continuam cobertos pela regra sem mudar teto, mensagem ou teste.
- **Dado legado:** uma conta já gravada acima do teto (só ambientes de desenvolvimento — a 4.0 não foi publicada)
  continua sendo lida como hoje: a leitura com movimento que estoura falha em 500 genérico (D161/D165) e a conta
  parada devolve o número gravado (o cliente mostra `—` quando não é seguro). **Não há backfill**: a próxima
  edição da conta passa a exigir um valor dentro da faixa.

## 5. Fora de escopo

- Trocar `valorCentavos`/`saldoInicialCentavos` por string no JSON (opção (c) do P2; exigiria versão maior).
- Limitar **agregados de saída** (saldo total, resumo): a tarefa limita a **entrada**; um total pode, em tese,
  somar duas contas no teto — volume irreal no espaço pessoal e o cliente já mostra `—` para valor não seguro.
  Registrado como pendência com gatilho (F3-T03/exportação).
- Migração de dados, alteração de schema, coluna, índice ou RLS: **nenhuma**.
- Web/Mobile: não há parte `-web`/`-mobile` nesta tarefa; os clientes não precisam mudar (o web já exibe `—` para
  valor não seguro e o app valida a resposta). O valor aceito continua número.
- Rate limit, idempotência, auditoria: inalterados (a requisição recusada não grava conta, chave de idempotência
  nem trilha — a validação acontece antes do serviço).

## 6. Critérios de aceite

- [x] **CA1** — `POST /financas/contas` com `9007199254740991` e com `-9007199254740991` responde **201**, devolve
  o mesmo número e grava o mesmo valor no banco.
- [x] **CA2** — `POST` com `9007199254740992`, `-9007199254740992`, `Long.MAX_VALUE` ou `Long.MIN_VALUE` responde
  **400 `DADOS_INVALIDOS`**, `errors[]` com `saldoInicialCentavos` e a mensagem da faixa; **nenhuma** conta é
  gravada.
- [x] **CA3** — `PUT` com valor fora da faixa responde **400** no campo e **não** altera nome, saldo nem `versao`
  da conta.
- [x] **CA-limite** — `0`, `1`, `-1` e os limites inclusivos continuam aceitos; `1234.56`, `1234.0`, `"1234"`,
  `true`, `null`, `{}`, `[]`, `1e3` e inteiro de 1001 dígitos continuam 400 (testes da F1-T01 preservados);
  `Long.MAX_VALUE`/`Long.MIN_VALUE` deixam de ser aceitos (contrato novo do DD-05).
- [x] **CA-serviço** — chamada interna ao serviço com centavos fora da faixa lança `ValorInvalidoException`
  (`VALOR_INVALIDO`, 400) com `ErroCampo("saldoInicialCentavos", ...)`; coberto por
  `servicoRecusaSaldoForaDoTetoSeguro` (chamada direta ao serviço, sem passar pela borda) e pela propriedade do
  validador.
- [x] **CA-propriedade** — teste de propriedades sobre 1.000 `long` gerados: o validador aceita **se e somente se**
  o valor está em `[-teto, teto]`; valores gerados dentro da faixa são sempre aceitos e o texto do JSON volta
  idêntico (sem truncar).
- [x] **CA-teto-lançamento** — o teto de `R$ 100 bilhões` do lançamento/transferência/ajuste continua inclusivo e
  inalterado (testes existentes verdes, sem alteração de expectativa).
- [x] **CA-isolamento** — nenhum dado de outro espaço é tocado (a validação é de entrada; testes de isolamento da
  F1-T10 continuam verdes).
- [x] **CA-flag** — com a flag desligada, as rotas continuam 404 antes da validação (nenhum caminho novo).
- [ ] **CA-postgres** — comportamento idêntico no PostgreSQL 17 (BIGINT já armazena o limite). **Coberto pelo job
  `web-postgres` na condição de merge da fase; não executado localmente** (Docker indisponível) — a regra é de
  validação Java e não muda schema, então não há `--postgres` exigido por este diff.
- [x] **CA-tarefas** — nenhum arquivo de Tarefas/Admin; gate completo verde, sem teste enfraquecido.

## 7. Requisitos não-funcionais

- **Segurança:** a validação é na borda e no serviço (defesa em profundidade); não há novo endpoint, cabeçalho ou
  campo; nenhum valor é ecoado em log; o 400 segue o Problem Details (ADR-0007) com `message`/`code`/`errors`.
- **Dados pessoais:** nenhuma PII nova.
- **Performance:** uma comparação de `long` por campo (`O(1)`), sem consulta ou alocação relevante.
- **Compatibilidade:** JSON numérico mantido; nenhum status/código existente muda; clientes atuais que enviam
  valores reais continuam funcionando. Um cliente que legitimamente tente `> R$ 90 trilhões` passa a receber 400
  (decisão do dono).

## 8. Contrato da API

### 8.1 Rotas afetadas (nenhuma rota nova)

| Método | Rota | Request | Response | Erros (novos/alterados) |
|---|---|---|---|---|
| POST | `/api/financas/contas` | `ContaFinanceiraCriacaoRequest` (`saldoInicialCentavos` inteiro em `[-(2^53-1), 2^53-1]`) | 201 `ContaFinanceiraResponse` + `Location` | 400 `DADOS_INVALIDOS` (`saldoInicialCentavos` fora da faixa/decimal/string) |
| PUT | `/api/financas/contas/{id}` | `ContaFinanceiraAtualizacaoRequest` (mesma regra + `versao`) | 200 `ContaFinanceiraResponse` | 400 `DADOS_INVALIDOS` (idem) · 409 `CONTA_ARQUIVADA`/`CONFLITO_CONCORRENCIA` (inalterados) |

Os demais campos e rotas da F1 não mudam. `GET`/`DELETE`/`/arquivar`/`/desarquivar` não recebem centavos.

### 8.2 Problem Details do valor fora da faixa

```json
// POST /api/financas/contas  →  400
{
  "type": "https://organizaai.evox.net.br/erros/dados-invalidos",
  "title": "Dados inválidos",
  "status": 400,
  "detail": "Confira os campos informados.",
  "message": "Confira os campos informados.",
  "code": "DADOS_INVALIDOS",
  "instance": "/api/financas/contas",
  "errors": [
    {
      "campo": "saldoInicialCentavos",
      "mensagem": "Saldo inicial em centavos inteiros, entre -R$ 90.071.992.547.409,91 e R$ 90.071.992.547.409,91."
    }
  ]
}
```

A chamada interna ao serviço usa o mesmo campo e a mesma mensagem, mas com `code = "VALOR_INVALIDO"` (o mesmo
padrão das demais validações de serviço — D25 da F1-T01).

### 8.3 Limite aceito no sucesso

```json
// POST /api/financas/contas  →  201
{
  "id": 42,
  "nome": "Conta principal",
  "tipo": "CORRENTE",
  "saldoInicialCentavos": 9007199254740991,
  "dataSaldoInicial": "2026-12-02",
  "moeda": "BRL",
  "cor": null,
  "icone": null,
  "arquivada": false,
  "arquivadoEm": null,
  "versao": 0
}
```

## 9. Impacto por camada

- **API:** nova constante `financas.dominio.LimiteCentavos.TETO_SEGURO`; `@CentavosInteiros` ganha `minimo()` e
  passa a ter o teto seguro como padrão (`maximo`); `CentavosInteirosValidator` valida os dois lados;
  `ContaFinanceiraCriacaoRequest`/`ContaFinanceiraAtualizacaoRequest` declaram a mensagem da faixa;
  `ContaFinanceiraService.centavos` repete a regra. **Sem migration, entidade, rota, dependência ou RLS.**
- **Web:** nada. O campo de saldo da F1-T01-web já mostra `—` para valor não seguro e nunca envia decimal; o
  teto aceito é representável.
- **Mobile:** nada (o app valida a resposta e formata; não há campo acima do teto no fluxo normal).
- **Skills:** `ds-code-java`, `organiza-financas-backend`, `ds-financial`, `organiza-financas-dominio`,
  `ds-testing`, `ds-security`.
- **Threat model:** não; é validação de entrada aditiva, sem novo ativo/fluxo. T5 (adulterar valor) ganha uma
  linha de defesa na sua descrição (valores não representáveis recusados).

## 10. Testes esperados

| Cenário | Camada | Tipo | Regra |
|---|---|---|---|
| `±(2^53-1)` aceitos e gravados exatamente (POST) | API HTTP H2 | integração | CA1/RF-T11.2 |
| `2^53`, `-(2^53)`, `Long.MAX_VALUE`, `Long.MIN_VALUE` → 400 no campo, nada gravado | API HTTP H2 | integração | CA2/DD-05 |
| `PUT` fora da faixa → 400 no campo e registro intacto (saldo/versão) | API HTTP H2 | integração | CA3 |
| 1.000 `long` (fixos + aleatórios dentro e fora): aceita se e somente se `[-teto, teto]`; JSON volta idêntico | validador | propriedades | CA-propriedade |
| Teto inclusivo nos dois sentidos e recusa em `teto ± 1`/`Long.MIN/MAX` | validador | unidade | CA-propriedade |
| Chamada direta ao serviço com `teto + 1` → `VALOR_INVALIDO` no campo e nada gravado | serviço | unidade/integração H2 | CA-serviço |
| `-teto - 1`, `Long.MAX_VALUE` e `Long.MIN_VALUE` no serviço → `VALOR_INVALIDO` (os dois lados) | serviço | unidade/integração H2 | CA-serviço |
| DTO sem `message` próprio → mensagem padrão com a faixa segura (não "sem casas decimais") | validador | unidade | CA-limite/B3 |
| 400 de saldo fora da faixa não grava `chaves_idempotencia`; a mesma chave com corpo válido cria | API HTTP H2 | integração | RN-100/DD-05 |
| Decimal/string/bool/`null`/`[]`/`1e3` continuam reprovando | validador/HTTP | unidade + integração | CA-limite |
| Lançamento/transferência/ajuste: teto de R$ 100 bi inclusivo e `teto + 1` recusado | API HTTP H2 | integração (existente) | CA-teto-lançamento |
| Dado legado acima do teto (gravado por SQL) na leitura de saldo → 500 genérico | API HTTP H2 | integração | §4 (dado legado) |

## 11. Questões em aberto

Nenhuma: a decisão de produto é do dono (DD-05) e as escolhas de implementação estão em D291–D298
(`docs/auto/DECISOES-F1.md`).

## 12. Entrega da sub-tarefa `-api` (2026-12-02, modo autônomo)

- **Código:** `LimiteCentavos.TETO_SEGURO = 9_007_199_254_740_991` (2^53-1); `@CentavosInteiros` com `minimo()`
  e `maximo()` padrão no teto seguro; validador conferindo os dois lados; mensagem da faixa nos DTOs de criação e
  edição; `ContaFinanceiraService.centavos` recusando fora da faixa com `VALOR_INVALIDO` + `ErroCampo`.
- **Sem migration/dependência:** nenhuma mudança de schema (BIGINT já comporta `2^53-1`) e nenhuma rota nova.
- **Testes:** `ContasFinanceirasApiTests` (limites aceitos com `isIntegralNumber()`, recusados, `PUT` sem efeito, a
  defesa em profundidade do serviço com os dois lados da faixa e `Long.MIN/MAX`, e a chave de idempotência não
  consumida por um 400), teste de propriedades `LancamentoValorPropriedadesTests` estendido (aceita se e somente se
  dentro da faixa; 1.000 casos; mensagem padrão com a faixa), `SaldosFinanceirosApiTests` com o cenário de dado
  legado gravado por SQL (a API não cria mais esse estado). Nenhum teste existente foi removido ou enfraquecido: as
  expectativas de `Long.MAX_VALUE` mudaram **porque a regra de contrato mudou** (DD-05), e o cenário correspondente
  foi mantido com a nova regra.
- **Evidência do gate:** `bash scripts/verify-premium.sh --backend` → **566 H2**, 0 falhas/erros/ignorados
  (562 + 4 testes novos da tarefa: propriedade, mensagem padrão, serviço e idempotência). O gate **full** já estava
  verde na entrega; a rodada de correções rodou `--backend` (frontend/Admin sem mudança neste diff). `--postgres`
  não se aplica a uma mudança de validação sem schema; segue no CI (`web-postgres`) como condição de merge da fase.
