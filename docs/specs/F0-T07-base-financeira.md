# Spec F0-T07: Base financeira — `Dinheiro`, arredondamento, erros, auditoria e idempotência

> Modelo `docs/specs/_TEMPLATE.md`. Tarefa de fundação da Fase 0: entrega o valor monetário, o arredondamento
> único, as subclasses de erro do módulo, as tabelas de auditoria/idempotência e a infraestrutura do header
> `Idempotency-Key`. Não cria rota de negócio, tela nem entidade de lançamento; não toca no módulo Tarefas.

- **Status:** Aprovada (modo autônomo, 2026-11-29) · parte `-api` implementada em 2026-11-29
- **Data:** 2026-11-29 · **Aprovada em:** 2026-11-29 (modo autônomo) · **Responsável:** dono do produto
- **Tarefa:** F0-T07 · **Fase:** 0 · **Prioridade:** P0 · **Release:** 4.0
- **Requisitos:** RN-001..005, RN-100..103 · **ADRs:** 0003, 0007, 0008, 0009, 0005, 0006
- **Sub-tarefas:** `F0-T07-api` (organiza-ai-web, **esta entrega**). Web e Mobile **não se aplicam** (coluna `—`
  no roadmap): os componentes de dinheiro/data dos clientes são a F0-T08.
- **Depende de:** F0-T02 ✅ (`ErroDominio`/Problem Details), F0-T05 ✅ (`espacos`), F0-T06 ✅ (RLS, `ContextoEspacoRls`,
  role `organiza_ai_app`).

## 1. Problema e objetivo

A Fase 1 começa a escrever dinheiro. Antes disso é preciso ter **uma única forma de representar valor** (centavos
+ moeda, sem ponto flutuante), **um único ponto de arredondamento**, erros de domínio tipados, e as duas
infraestruturas que toda criação financeira usa: a trilha de auditoria append-only (ADR-0008) e a idempotência por
`Idempotency-Key` (RN-100/101), sem deixar isso para ser inventado no primeiro endpoint.

**Objetivo:** (a) `Moeda`/`Dinheiro` em `financas.dominio` com soma/subtração exatas, parcelamento com sobra na 1ª
parcela, rateio por maior resto, `arredondar` HALF_UP num só lugar e formatação pt-BR; (b) subclasses de
`ErroDominio` para moeda incompatível, valor inválido, estouro, divisão por zero e idempotência; (c)
`V008__financas_idempotencia_auditoria.sql` com `auditoria_financeira` e `chaves_idempotencia`, RLS `FORCE` por
`app.espaco_id` e privilégios mínimos (trilha append-only); (d) `IdempotenciaFinanceira`, que valida o header,
calcula o hash canônico de operação + corpo, grava/reaproveita a chave e devolve a resposta original, provada por uma rota de
teste; (e) a regra de `@Version` documentada para as entidades editáveis da Fase 1.

Sucesso observável: R$ 100,00 em 3x = 33,34 + 33,33 + 33,33; em milhares de casos aleatórios a soma das parcelas
e das partes do rateio é igual ao total; repetir o `POST` com a mesma `Idempotency-Key` devolve a mesma resposta e
não duplica o efeito; o mesmo header com corpo diferente responde 422; no PostgreSQL a trilha não aceita
`UPDATE`/`DELETE`/`TRUNCATE` e as duas tabelas não são lidas sem contexto.

## 2. Usuários e cenários

- **Pessoa:** "o valor que vejo na parcela é o mesmo da fatura (33,34 na primeira) e o total nunca some 1 centavo".
- **Desenvolvedor (F1-T01):** "crio um lançamento chamando `IdempotenciaFinanceira.executar(...)`; não preciso
  pensar em hash, replay nem em transação para a chave funcionar".
- **Dono do produto/operação:** "a trilha de auditoria não pode ser apagada nem reescrita pela aplicação, e a V008
  não quebra nada do que já existe".
- **Suporte:** "um duplo clique no formulário não cria dois lançamentos; se o app repetir o envio, recebe a mesma
  resposta".

## 3. Requisitos funcionais

| ID | Requisito | Prioridade |
|---|---|---|
| RF-01 | `Moeda` é ISO 4217 (BRL é o padrão); `Dinheiro` é imutável, em `long` de centavos + moeda, sem `float`/`double` em nenhum cálculo | Must |
| RF-02 | `Dinheiro`: `somar`/`subtrair` com `Math.addExact`/`subtractExact`, `multiplicar` exato, comparação/igualdade por centavos e moeda; estouro vira erro de domínio | Must |
| RF-03 | `dividirEmParcelas(int)`: divisão inteira, **toda a sobra na 1ª parcela**; soma das parcelas == total | Must |
| RF-04 | `ratear(List<Long>)`: proporcional por **maior resto**, empate pela ordem; soma das partes == total; parte difere da exata em no máximo 1 centavo | Must |
| RF-05 | `Dinheiro.arredondar(BigDecimal, Moeda)` é o **único** ponto com `HALF_UP`; usado só no resultado final | Must |
| RF-06 | `formatar()` em pt-BR (`R$ 1.234,56`, negativo `-R$ 1.234,56`), a partir de `BigDecimal` (nunca `double`) | Must |
| RF-07 | Subclasses de `ErroDominio` com `codigo` UPPER_SNAKE e status coerente: `MOEDA_INVALIDA` (400), `MOEDA_INCOMPATIVEL` (422), `VALOR_INVALIDO` (400), `DIVISAO_POR_ZERO` (400), `ESTOURO_ARITMETICO` (422), `CHAVE_IDEMPOTENCIA_INVALIDA` (400), `CHAVE_IDEMPOTENCIA_REUTILIZADA` (422) | Must |
| RF-08 | `V008` aditiva e idempotente: `auditoria_financeira` e `chaves_idempotencia` com as colunas do `MODELO-DE-DADOS`, FK para `espacos` (cascade), índices começando por `espaco_id` e `antes`/`depois`/`resposta` em `JSONB` | Must |
| RF-09 | RLS na mesma migration: `ENABLE` + `FORCE`, políticas por `app.espaco_id`; a trilha só `SELECT`/`INSERT` e a inserção exige o próprio usuário como ator (`app.usuario_id`) | Must |
| RF-10 | Privilégios mínimos para `organiza_ai_app` (se existir): trilha `SELECT, INSERT` com `REVOKE UPDATE, DELETE, TRUNCATE`; chaves `SELECT, INSERT, DELETE`; sequence da trilha; `organiza_ai_backup` só `SELECT` | Must |
| RF-11 | `Idempotency-Key` (RN-100/101): valida 8–80 caracteres `[A-Za-z0-9._:-]`; hash SHA-256 de **operação + corpo canônico**; mesma chave + mesmo conteúdo/operação devolve a **resposta original** sem novo efeito; mesma chave com conteúdo **ou** operação diferente é `CHAVE_IDEMPOTENCIA_REUTILIZADA` (422); chave é única **por espaço** (RN-100) — a operação entra no hash para não haver replay silencioso entre rotas | Must |
| RF-12 | A chave é gravada com a resposta na **mesma transação** do efeito, com o `ContextoEspacoRls`; requisições simultâneas com a mesma chave executam uma vez | Must |
| RF-13 | CORS passa a permitir `Idempotency-Key` no preflight (pendência registrada na F0-T03) | Must |
| RF-14 | Nenhuma rota de negócio, contrato, status ou corpo existente muda; Tarefas, Conta e Admin não regridem | Must |
| RF-15 | A regra de `@Version` (RN-103) para entidades financeiras editáveis fica documentada; nenhuma entidade/tabela especulativa em `src/main` | Must |
| RF-16 | `database/migrations/README.md` e o guia de deploy descrevem a V008, a ordem e a janela sem senha real | Must |

## 4. Regras de negócio

- **RN-001..005 / ADR-0003** — dinheiro é inteiro em centavos com moeda; proibido `double`/`float`; nenhum valor
  sem moeda.
- **RN-003/ADR-0009** — arredondamento `HALF_UP` num único ponto; parcelamento com sobra na 1ª parcela.
- **RN-100** — criação financeira aceita `Idempotency-Key`; repetir a chave devolve o resultado original sem novo
  efeito; chave única por espaço, guardada por 24 h no mínimo (expurgo na Fase 1/2).
- **RN-101** — mesma chave com conteúdo diferente → `CHAVE_IDEMPOTENCIA_REUTILIZADA` (422).
- **RN-103** — edição concorrente usa `@Version`; a segunda gravação recebe `CONFLITO_CONCORRENCIA` (409).

**Regras de contrato desta spec (RC):**

- **RC-01** Centavos `long`; nenhum cálculo em ponto flutuante. `BigDecimal` só em `arredondar`, na formatação e
  no produto intermediário do rateio (via `BigInteger`, exato).
- **RC-02** A moeda acompanha o valor; operação entre moedas diferentes falha, nunca converte em silêncio.
- **RC-03** O hash é do **conteúdo canônico com a operação**: a operação vem primeiro (ex.: `lancamentos.criar`),
  seguida do JSON com campos de objeto em ordem alfabética, sem espaços, arrays na ordem original, números sem
  escala supérflua e decimais em `BigDecimal` (nunca `double`). Reordenar campos no JSON não é "conteúdo
  diferente"; trocar a operação, sim.
- **RC-04** A chave é reivindicada e a resposta é gravada na mesma transação do efeito. Não existe estado "em
  processamento" persistido: se a transação falha, tudo é desfeito e a chave pode ser reutilizada.
- **RC-05** No PostgreSQL, a violação da chave primária aborta a transação: a requisição perdedora relê a
  vencedora **em transação nova** (por isso a execução usa `REQUIRES_NEW`).
- **RC-06** O espaço é sempre resolvido no servidor; o cliente nunca envia `espaco_id`.
- **RC-07** `auditoria_financeira` é append-only **por privilégio** (sem `UPDATE`/`DELETE`/`TRUNCATE`); `TRUNCATE`
  precisa de `REVOKE` porque não passa pela RLS.
- **RC-08** A V008 é PostgreSQL-only (JSONB/RLS/GRANT); o H2 usa um espelho de teste com as mesmas colunas,
  guardado por teste, e o CI prova a migration real.
- **RC-09** Nomes em português sem acento; códigos de erro em UPPER_SNAKE.

## 5. Fora de escopo

- Endpoints de criação/edição financeira e entidades de lançamento/conta/cartão/fatura (Fase 1).
- `AuditoriaFinanceiraService.registrar(...)` e o histórico visível ao usuário (F1-T01; a tabela nasce aqui).
- Expurgo automático das chaves após 24 h (job/tarefa da F1/F2), retenção da trilha (F3-T07).
- Concorrência otimista "de verdade" numa entidade financeira (F1-T01); aqui a regra fica documentada.
- Multi-moeda com cotação (Fase 4), rateio de juros/descontos complexos.
- Componentes de dinheiro/data nos clientes (F0-T08).
- Rodar `--postgres` neste ambiente: o Ryuk/Colima segue bloqueado (resultado real na §10).

## 6. Critérios de aceite

> Marcação: `[x]` = provado no gate `--backend` (H2/estático); `[ ]` = depende de PostgreSQL/Testcontainers e só
> fecha no CI/Docker (o `--postgres` não roda neste ambiente — ver §10).

- [x] **CA1** — R$ 100,00 em 3x devolve 33,34 + 33,33 + 33,33 e a soma é 10 000 centavos; 1 centavo em 3x =
  1 + 0 + 0; zero em Nx = N zeros.
- [x] **CA2** — Em 3 000 casos aleatórios (seed fixa) a soma das parcelas é o total, cada parcela é a base ou a
  base + sobra e a sobra fica na 1ª; a mensagem de falha mostra o caso (total e N).
- [x] **CA3** — Em 3 000 casos aleatórios a soma das partes do rateio é o total, cada parte é o piso ou o piso + 1
  e pesos zero não recebem sobra; empate de resto é resolvido pela ordem.
- [x] **CA4** — Soma/subtração/multiplicação exatas (inclusive negativos e `2^53 + 1`, que um `double` perderia);
  estouro de `long` vira `ESTOURO_ARITMETICO`; moeda diferente falha em somar/subtrair/comparar.
- [x] **CA5** — `arredondar` HALF_UP (100,005 → 100,01; −0,005 → −0,01), nulo inválido e estouro de escala;
  `formatar` devolve `R$ 1.234,56`, `R$ 0,01`, `-R$ 1.234,56` e valores grandes.
- [x] **CA6** — `ChaveIdempotencia` aceita UUID e 8–80 caracteres válidos e recusa ausente, vazio, curto, longo e
  caractere proibido com `CHAVE_IDEMPOTENCIA_INVALIDA` (400).
- [x] **CA7** — Hash canônico: mesma ordem de campos → mesmo hash; valor, lista reordenada ou campo a mais → hash
  diferente; a **operação** muda o hash (mesma chave em outra rota não é replay); decimais grandes
  (`12345678901234567.88` × `…89`) não colidem; 64 hex; vetor conhecido do SHA-256.
- [x] **CA8** — `POST` de teste com `Idempotency-Key`: primeira chamada cria (201) e grava 1 linha na trilha e 1
  na chave; repetir devolve o mesmo corpo sem novo efeito; corpo **ou operação** diferente → 422; header inválido
  → 400 sem efeito; chaves diferentes (mesmo com operações diferentes) criam duas vezes; a mesma string em outro
  espaço não colide; unicidade de outra entidade dentro do efeito → 409 e a chave não é gravada.
- [x] **CA9** — Seis requisições simultâneas com a mesma chave devolvem o mesmo recurso, com 1 efeito e 1 chave.
- [x] **CA10** — A V008 declara as duas tabelas, as colunas do modelo, `JSONB`, PK `(espaco_id, chave)`, índices
  por `espaco_id`, `ENABLE`/`FORCE`, 5 políticas idempotentes por `app.espaco_id`, trilha sem política de
  UPDATE/DELETE, `GRANT` mínimo, `REVOKE TRUNCATE`, backup e nenhum DDL destrutivo.
- [x] **CA11** — O espelho H2 tem exatamente as mesmas colunas da V008 (mudar um lado reprova a suíte).
- [x] **CA12** — CORS permite `Idempotency-Key` no preflight.
- [ ] **CA13** — No PostgreSQL 17 real: RLS/FORCE nas duas tabelas, sem contexto zero linhas, contexto próprio lê
  só o próprio, chave duplicada `23505`, chave em espaço alheio `42501`, ator de outro usuário ou sem ator `42501`,
  `UPDATE`/`DELETE`/`TRUNCATE` na trilha negados (`42501`/`has_table_privilege` falso). *(PG/CI)*
- [ ] **CA14** — A V008 aplica no initdb do `PostgresIntegrationTests` e as colunas `antes`/`depois`/`resposta`
  são `jsonb` (prova de `ddl` no PostgreSQL real). *(PG/CI)*
- [x] **CA-backend** — Gate `--backend` verde com **204 testes H2** (163 anteriores + 41 desta tarefa), nenhum
  teste enfraquecido; Tarefas/Admin verdes.

## 7. Requisitos não-funcionais

- **Segurança:** a trilha não pode ser alterada/apagada pela aplicação (`GRANT` + `REVOKE TRUNCATE`); RLS `FORCE`
  nas duas tabelas novas; a chave é única por espaço e a resposta é por espaço; o hash não guarda o corpo original
  (só SHA-256); nenhum segredo/dado pessoal é logado.
- **LGPD:** a trilha guarda o retrato antes/depois (necessário ao direito de correção) e só o ator, IP e
  user-agent; a exclusão de conta remove o espaço em cascata (hoje o espaço pessoal) e a retenção fica para a
  F3-T07.
- **Performance:** uma leitura por chave + um `INSERT`; índice único `(espaco_id, chave)` decide a corrida; os
  índices da trilha começam por `espaco_id`.
- **Compatibilidade:** H2 (testes) usa espelho e o mesmo serviço; PostgreSQL 17 com `ddl-auto=validate` (a V008
  não tem entidade, então não entra na validação — provada por `information_schema` no CI). Tarefas/Admin
  inalterados.
- **Rollback:** V008 é aditiva e nada do backend atual depende dela; reverter o backend mantendo a V008 não afeta
  Tarefas. Não há `DROP TABLE` no runbook.
- **Observabilidade:** nenhum log novo em caminho feliz; falha de formato/hash vira Problem Details sem detalhe
  interno; resposta gravada em formato inválido falha fechado (500 genérico).

## 8. Contrato da API

**Nenhuma rota de negócio, campo ou status novo para os clientes.** A F0-T07 entrega o serviço que a F1-T01 vai
chamar; a única rota que exercita a idempotência é de teste (`/api/financas/teste-idempotencia`, `src/test`).
A mudança de contrato visível hoje é o header `Idempotency-Key` liberado no CORS (não obrigatório em rota
existente).

| Elemento | Diferença |
|---|---|
| `Idempotency-Key` (header) | validado pelo serviço nas criações financeiras futuras; 400 `CHAVE_IDEMPOTENCIA_INVALIDA`, 422 `CHAVE_IDEMPOTENCIA_REUTILIZADA` |
| CORS | `Idempotency-Key` incluído em `Access-Control-Allow-Headers` |
| Rotas existentes | nenhuma mudança |

## 9. Impacto por camada

- **API/domínio** (novos): `financas/dominio/Moeda`, `Dinheiro`, `ChaveIdempotencia` e as exceções
  `MoedaInvalidaException`, `MoedaIncompativelException`, `ValorInvalidoException`, `DivisaoPorZeroException`,
  `EstouroAritmeticoException`, `ChaveIdempotenciaInvalidaException`, `ChaveIdempotenciaReutilizadaException`.
- **API/serviço** (novos): `financas/service/JsonFinanceiro` (hash canônico + envelope),
  `TransacoesIdempotencia` (leitura e execução com `REQUIRES_NEW`), `IdempotenciaFinanceira` (orquestração,
  replay e conflito); `financas/config/DialetoBanco` (jsonb × json no H2).
- **API/config:** `CorsConfig` passa a permitir `Idempotency-Key`.
- **Banco:** `database/migrations/V008__financas_idempotencia_auditoria.sql` (novo) e
  `database/migrations/README.md`; `docs/DEPLOY-VM-POSTGRESQL.md` (V008 na ordem/janela e privilégios).
- **Testes:** `DinheiroTests` (15), `ChaveIdempotenciaTests` (2), `ErrosFinancasDominioTests` (1),
  `JsonFinanceiroTests` (6), `IdempotenciaBaseTests` (7, guarda estática + espelho H2 + lista da verificação de
  startup), `IdempotenciaFinanceiraApiTests` (10) e o `FinancasIdempotenciaTesteController` (rota de teste com
  `operacao` e `falha=unique`); 2 cenários em `PostgresRlsIsolationTests` (herdados pelo
  `PostgresIntegrationTests`), V008 no `initdb` e conferência de `jsonb`/tabelas; CORS estendido em
  `ErrosContratoComplementoTests`.
- **Web/Mobile:** nenhuma mudança (componentes de dinheiro/data são a F0-T08).
- **Skills:** `ds-financial` + `organiza-financas-dominio`, `ds-database`, `ds-code-java` +
  `organiza-financas-backend`, `ds-security`, `ds-privacy`, `ds-testing`.
- **ADR:** nenhuma nova. As ADR-0003/0007/0008/0009 já decidem valor, erro, auditoria e arredondamento; as
  escolhas de implementação ficam em `DECISOES-F0` (D48–D58).

## 10. Testes esperados

| Cenário | Camada | Tipo | Regra |
|---|---|---|---|
| Exemplo do ADR, limites, inválidos, estouro, moeda incompatível, arredondamento, formatação e valores grandes | API | JUnit (domínio puro) | RF-01..07, CA1/CA4/CA5 |
| Parcelamento e rateio em milhares de casos aleatórios (seed fixa) | API | JUnit (laço de propriedades) | RF-03/04, CA2/CA3 |
| Formato da chave e hash canônico (operação + corpo + decimais)/envelope | API | JUnit | RF-11, CA6/CA7 |
| Replay, corpo/operação divergente, ordem de campos, header inválido, chaves diferentes, chave por espaço, unicidade do efeito e corrida de 6 | API | integração HTTP (H2) | RF-11/12, CA8/CA9 |
| Conteúdo da V008 e paridade de colunas com o espelho H2 | repo | JUnit (lê os arquivos) | RF-08..10, CA10/CA11 |
| CORS com `Idempotency-Key` | API | integração HTTP (H2) | RF-13, CA12 |
| RLS, append-only, unicidade e RLS da trilha no PostgreSQL | PostgreSQL | Testcontainers | RF-08..10, CA13/CA14 |
| Rota existente/Tarefas/Admin sem regressão | API | suíte existente | RF-14, CA-backend |
| Gate `--backend` e `--postgres` | repo | script | DoD |

### Resultado real da execução (2026-11-29)

- `bash scripts/verify-premium.sh --backend`: **verde** — **204 testes H2**, 0 falhas/erros/skips (163 da
  F0-T06 + 41 desta tarefa: 15 `DinheiroTests`, 2 `ChaveIdempotenciaTests`, 1 `ErrosFinancasDominioTests`,
  6 `JsonFinanceiroTests`, 7 `IdempotenciaBaseTests`, 10 `IdempotenciaFinanceiraApiTests`).
- `bash scripts/verify-premium.sh --postgres`: **não roda neste ambiente** — o `ryuk` falha ao montar o socket
  do Colima (`operation not supported`) e o gate executa **25 testes** de `PostgresIntegrationTests` (11 de fluxo
  + 13 cenários de RLS herdados + o Spring+JPA como `organiza_ai_app`), todos `Skipped`, reprovando exatamente
  por isso.
- **Provado em H2/estático:** domínio (parcelas, rateio, valores no limite de `long`, estouro, moeda, formatação),
  hash canônico com operação e decimais grandes, validação do header, replay/conflito/corrida por HTTP, unicidade
  do efeito sem virar replay, guarda da V008 (RLS/FORCE/políticas/GRANT/REVOKE/append-only, `resposta NOT NULL`),
  paridade de colunas com o espelho, verificação de startup cobrindo as quatro tabelas e CORS; suíte anterior
  intacta.
- **Pendente no CI/PostgreSQL real:** políticas e `FORCE` efetivos nas duas tabelas novas, `42501` dos cenários de
  ataque, `23505` da chave única, as colunas `jsonb` e a **corrida ponta a ponta da idempotência em PostgreSQL**
  (o teste de 6 threads roda em H2; o bloqueio/relançamento com a PK real só é observável no CI). É a evidência
  que fecha a tarefa antes do PR da fase.
- **Pendências funcionais (não bloqueiam a F0-T07):** `AuditoriaFinanceiraService.registrar` (escritor da trilha),
  expurgo das chaves após 24 h e limite de parcelas na borda entram na F1-T01/F2.

## 11. Questões em aberto

Nenhuma. Spec **aprovada em 2026-11-29 (modo autônomo)**; decisões (contexto, opções, escolha e motivo) em
`docs/auto/DECISOES-F0.md`:

- **D48** — escopo só `-api`; a trilha nasce na V008 e a escrita (`AuditoriaFinanceiraService`) fica na F1-T01.
- **D49** — `Moeda` enum (BRL padrão, USD/EUR para o tipo ser honesto) e `Dinheiro` em centavos, `BigDecimal` só
  no arredondamento/formatação.
- **D50** — parcelamento e rateio com divisão inteira e distribuição determinística; `BigInteger` no produto
  intermediário, resultado validado em `long`.
- **D51** — códigos e status das subclasses de erro.
- **D52** — V008 com JSONB/RLS/`FORCE`, trilha append-only por privilégio (com `REVOKE TRUNCATE` nas duas
  tabelas) e chaves sem UPDATE; `resposta` é `NOT NULL` (a linha nasce no fim da transação).
- **D53** — idempotência como serviço (não filtro), leitura em transação própria e efeito + chave em
  `REQUIRES_NEW` com a linha no fim, por causa do aborto da transação no PostgreSQL; só a violação da PK da
  chave é tratada como corrida (`CorridaIdempotenciaException`).
- **D54** — hash canônico de **operação + corpo** e envelope `{"status":..,"corpo":..}` dentro de `resposta
  JSONB` (o modelo não tem coluna de status).
- **D55** — H2 com espelho de teste e `DialetoBanco` só para o cast do JSON; guarda de paridade de colunas.
- **D56** — `@Version` documentado (RN-103) sem entidade especulativa; o mecanismo já existe em `planejamentos`.
- **D57** — `Idempotency-Key` no CORS (pendência da F0-T03 encerrada).
- **D58** — correções da revisão: operação no hash, lista única das tabelas na verificação de startup, `resposta
  NOT NULL`, `REVOKE TRUNCATE` nas chaves, captura estreita da corrida, capacidade inicial do parcelamento,
  `BigDecimal` no hash e testes no limite de `long`. A mesma chave em outra operação é **422**, não duas
  execuções (RN-100 fixa a chave única por espaço e o desenho da tabela não muda).
