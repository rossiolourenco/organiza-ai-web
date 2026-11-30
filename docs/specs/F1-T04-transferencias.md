# Spec F1-T04: Transferências entre contas financeiras

> Exemplo de spec completa no modelo `docs/specs/_TEMPLATE.md`.

- **Status:** Aprovada (modo autônomo, 2026-11-29)
- **Data:** 2026-11-24 · **Responsável:** dono do produto (aprovada pelo executor no modo autônomo)
- **Tarefa:** F1-T04 · **Fase:** 1 · **Prioridade:** P0 · **Release:** 4.0
- **Requisitos:** RF-030 · **Regras:** RN-001, RN-005, RN-012, RN-020, RN-021, RN-022, RN-100, RN-110, RN-112 · **ADRs:** 0003, 0004, 0005, 0006, 0007, 0008
- **Sub-tarefas:** `F1-T04-api` · `F1-T04-web` · `F1-T04-mobile`
- **Depende de:** F1-T01 (contas), F1-T03 (lançamentos)

## 1. Problema e objetivo
Mover dinheiro entre duas contas financeiras do usuário sem contar como receita ou despesa. Sucesso: saldos das duas contas corretos e totais do mês inalterados.

## 2. Usuários e cenários
Dono ou editor do espaço. Como Ana, quero registrar que passei R$ 500 da corrente para a poupança, para ter os saldos certos sem distorcer meus gastos.

## 3. Requisitos funcionais
| ID | Requisito | Prioridade |
|---|---|---|
| RF-01 | Criar transferência (origem, destino, valor, data, pago, descrição) | Must |
| RF-02 | Editar e excluir a transferência como unidade | Must |
| RF-03 | Exibir como uma linha na lista; filtrando por conta, mostrar a perna daquela conta | Must |

## 4. Regras de negócio
- Dois lançamentos `TRANSFERENCIA` na mesma transação, mesmo `grupo_transferencia_id` (UUID gerado pelo servidor), `direcao_transferencia` `SAIDA` na origem e `ENTRADA` no destino, mesmo `valor_centavos`, `moeda`, `data`, `pago_em` e descrição (RN-020). Cada perna tem o `conta_id` da sua ponta e `categoria_id` nulo.
- Sem categoria; fora dos totais de receita/despesa (RN-022).
- Origem ≠ destino (422 `TRANSFERENCIA_MESMA_CONTA`, campo `contaDestinoId`); valor > 0 até o teto de R$ 100 bi; contas do mesmo espaço (404), ativas (409 `CONTA_ARQUIVADA`) e com a mesma moeda (422 `MOEDAS_DIFERENTES`); `moeda` enviada precisa ser a da conta (422 `MOEDA_INCOMPATIVEL`).
- Pago/pendente segue o padrão da F1-T03 (D75): `pagoEm` nulo = pendente; preenchido = pago, independente da `data` (RN-011).
- Editar/excluir qualquer perna afeta as duas (a unidade é o `grupoId`), com registro em `auditoria_financeira` na mesma transação — uma linha por perna (RN-021/RN-112, ADR-0008). O `PUT` exige a `versao` das duas pernas (RN-103); divergência é 409.
- Conta arquivada: criação nova é 409; na edição, manter a conta histórica é permitido e trocar para uma arquivada é 409 (mesma regra do lançamento, D77).
- `Idempotency-Key` obrigatório na criação; repetir devolve a mesma transferência (RN-100). Perna editada/excluída por `/api/financas/lancamentos/{id}` → 422 `TRANSFERENCIA_EM_PAR` (nunca perna órfã).
- Exemplo: Corrente R$ 1.000,00 e Poupança R$ 0,00; transferência paga de R$ 500,00 → R$ 500,00 e R$ 500,00; saldo total R$ 1.000,00.

## 5. Fora de escopo
Recorrentes (F2-T05), entre moedas (F4-T03), para cartão (pagamento de fatura, F2-T03).

## 6. Critérios de aceite
- [x] **CA1** — Dado Corrente R$ 1.000,00 e Poupança R$ 0,00, quando transfiro R$ 500,00 pago, então Corrente = R$ 500,00, Poupança = R$ 500,00 e saldo total R$ 1.000,00. Na API: `POST` 201 com duas pernas `TRANSFERENCIA` (`SAIDA`/`ENTRADA`), mesmo grupo/valor/moeda/data/`pagoEm`/descrição e `categoria_id` nulo; soma assinada das pernas = 0 (propriedade).
- [x] **CA2** — Transferência pendente futura não muda o saldo realizado; o previsto na data reflete a transferência (RN-011). Na API, a perna nasce com `pagoEm` nulo e `data` futura (o cálculo é F1-T05).
- [x] **CA3** — Mesma conta em origem e destino → 422 `TRANSFERENCIA_MESMA_CONTA`, campo `contaDestinoId` marcado; nada gravado.
- [x] **CA4** — Editar o valor para R$ 300,00 pela perna de destino atualiza as duas pernas; auditoria registra antes R$ 500,00 e depois R$ 300,00 nas duas (entidade `LANCAMENTO_FINANCEIRO`). Versão vencida → 409 sem gravar.
- [x] **CA5** — Excluir remove as duas pernas, saldos voltam ao original (soma assinada), exclusão registrada na auditoria; segundo `DELETE` → 404.
- [x] **CA6** — Transferências fora de "Receitas do mês" e "Despesas do mês": as pernas são `TRANSFERENCIA` e não têm categoria; a lista as expõe com `grupoTransferenciaId`/`direcaoTransferencia` para o cliente desenhar uma linha.
- [x] **CA-limite** — R$ 0,01 aceito; 0/negativo/decimal/string/acima do teto → 400; falha na 2ª inserção não deixa perna órfã (rollback provado com spy no repositório). `PUT`/`DELETE` de perna por `/lancamentos/{id}` → 422 `TRANSFERENCIA_EM_PAR`.
- [ ] **CA-isolamento** — Conta de outro espaço → 404 `NAO_ENCONTRADO`; grupo de outro espaço em `PUT`/`DELETE` → 404; bloqueado também pela RLS (Testcontainers) — cenário escrito, **pendente de CI** (`--postgres` não roda neste ambiente).
- [x] **CA-idempotência** — Dois POST com a mesma `Idempotency-Key` → uma transferência (mesmo `grupoId`, mesmas pernas, uma linha de trilha por perna); conteúdo diferente → 422; chave ausente → 400 sem criar espaço.
- [x] **CA-flag** — Flag desligada → 404 idêntico ao de rota inexistente em `POST`/`PUT`/`DELETE` e no método errado, sem `Allow`/`Accept`; telas ocultas é `-web`/`-mobile`.
- [x] **CA-tarefas** — Gates de Tarefas verdes; nenhum teste existente enfraquecido.

## 7. Requisitos não-funcionais
Só dono/editor do espaço; valores e descrições fora dos logs; criação < 300 ms (p95); formulários acessíveis (web e app).

## 8. Contrato da API

### 8.1 Rotas

| Método | Rota | Request | Response | Erros |
|---|---|---|---|---|
| POST | `/api/financas/transferencias` | `TransferenciaCriacaoRequest` + header `Idempotency-Key` | 201 `TransferenciaResponse` (sem `Location`: a leitura canônica é a lista) | 400 `CHAVE_IDEMPOTENCIA_INVALIDA`/`DADOS_INVALIDOS`/`REQUISICAO_INVALIDA`/`VALOR_INVALIDO` · 401 · 404 `NAO_ENCONTRADO` (conta) · 409 `CONTA_ARQUIVADA` · 413 `CORPO_MUITO_GRANDE` · 415 `MIDIA_NAO_SUPORTADA` · 422 `TRANSFERENCIA_MESMA_CONTA`, `MOEDAS_DIFERENTES`, `MOEDA_INCOMPATIVEL`, `CHAVE_IDEMPOTENCIA_REUTILIZADA` · 429 `MUITAS_REQUISICOES` |
| PUT | `/api/financas/transferencias/{grupoId}` | `TransferenciaAtualizacaoRequest` (com `versao`) | 200 `TransferenciaResponse` | os 400/401/404/409/413/415/422 acima + 409 `CONFLITO_CONCORRENCIA` |
| DELETE | `/api/financas/transferencias/{grupoId}` | — | 204 | 401 · 404 `NAO_ENCONTRADO` · 409 `CONFLITO_CONCORRENCIA` · 429 |

`grupoId` inválido (não UUID) é 404 — indistinguível de inexistente. `PUT`/`DELETE` de uma perna em
`/api/financas/lancamentos/{id}` → 422 `TRANSFERENCIA_EM_PAR`.

```json
// TransferenciaCriacaoRequest (Idempotency-Key: <uuid por envio>)
{ "contaOrigemId": 12, "contaDestinoId": 15, "valorCentavos": 50000, "moeda": "BRL",
  "data": "2026-12-05", "pagoEm": "2026-12-05", "descricao": "Transferência" }

// TransferenciaAtualizacaoRequest = o mesmo + "versao": 0
// TransferenciaResponse
{ "grupoId": "7b0d1e2a-4c3f-4a55-9b7e-2f8c1d0a6e44", "contaOrigemId": 12, "contaDestinoId": 15,
  "valorCentavos": 50000, "moeda": "BRL", "data": "2026-12-05", "pagoEm": "2026-12-05",
  "descricao": "Transferência", "versao": 0 }

// GET /api/financas/lancamentos (cada perna; campos novos são nulos fora de transferência)
{ "id": 40, "tipo": "TRANSFERENCIA", "descricao": "Transferência", "valorCentavos": 50000, "moeda": "BRL",
  "data": "2026-12-05", "pagoEm": "2026-12-05", "contaId": 12, "categoriaId": null,
  "grupoTransferenciaId": "7b0d1e2a-4c3f-4a55-9b7e-2f8c1d0a6e44", "direcaoTransferencia": "SAIDA",
  "observacao": null, "versao": 0, "criadoEm": "...", "atualizadoEm": "..." }
```

O `versao` da resposta é o das duas pernas (atualizadas juntas); o cliente o devolve no `PUT`. O corpo da
requisição aceita somente os campos acima (DTO na borda; `espacoId`/`grupoId`/`categoriaId` nunca vêm do cliente).

### 8.2 Decisões de contrato
- `pagoEm` (DATE) em vez de `pago` booleano do rascunho: mantém D75/`pagoEm` da F1-T03 e o próprio `pago_em` do
  modelo; evita estado duplicado (D118).
- 404 `NAO_ENCONTRADO` em vez de `RECURSO_NAO_ENCONTRADO`: o código já é o contrato das contas/categorias/
  lançamentos (D14); trocar criaria dois códigos para o mesmo 404 (D118).
- Sem rota `GET /transferencias/{grupoId}`: a lista de lançamentos já entrega as duas pernas com o grupo; uma rota
  nova exigiria contrato e teste sem necessidade para a F1 (D118/D124). Se a F1-T06 paginar, a carga pontual entra
  com ela.
- IDs de perna não são expostos no `TransferenciaResponse`; a unidade pública é o `grupoId`.

## 9. Impacto por camada
- **API:** `TransferenciaService.criar/alterar/excluir` em `financas.service`; `TransferenciaController`; erros
  `TransferenciaMesmaContaException`, `MoedasDiferentesException`, `TransferenciaNaoEncontradaException`,
  `TransferenciaEmParException`; uso de `ContextoEspacoRls`, `AuditoriaFinanceiraService` e
  `IdempotenciaFinanceira`. `V012__financas_transferencias.sql` adiciona `grupo_transferencia_id` (UUID),
  `direcao_transferencia` (SAIDA/ENTRADA) e os CHECKs/índice único parcial do par a `lancamentos` (V011), ampliando
  `ck_lancamentos_tipo`. `LancamentoFinanceiroResponse` ganha os campos do grupo (aditivo) e o serviço de
  lançamento recusa editar/excluir perna de transferência. Auditoria por perna, entidade `LANCAMENTO_FINANCEIRO`.
- **Web:** aba "Transferência" em `financas/pages/lancamento-form`; linha própria na lista; serviço
  `financas-transferencias.service.ts`. Consome POST/PUT/DELETE por `grupoId` e agrupa as pernas da lista.
- **Mobile:** opção "Transferência" em `novoLancamento`; linha própria em `lancamentos`; funções em
  `src/services/financas.ts`; `Idempotency-Key` por envio.
- **Skills:** `ds-financial` + `organiza-financas-dominio`; `ds-code-java` + `organiza-financas-backend`;
  `ds-frontend` + `organiza-financas-web` / `organiza-financas-mobile`; `ds-testing`.
- **Threat model:** coberto pelo geral (F0-T09); a trilha por perna e o bloqueio da rota de lançamento reduzem a
  superfície de perna órfã (T1/T3/T4).

## 10. Testes esperados
| Cenário | Camada | Tipo | Regra |
|---|---|---|---|
| Duas pernas consistentes (valor/moeda/data/`pagoEm`/descrição, `SAIDA`/`ENTRADA`, categoria nula) | API | JUnit HTTP H2 + serviço | RN-020/022 |
| Saldo total inalterado com valores aleatórios (200 casos, inclui 1 e teto) | API | propriedades | RN-020 |
| Mesma conta rejeitada → 422 no `contaDestinoId` | API | HTTP H2 | RN-022 |
| Editar/excluir em par + auditoria antes/depois nas duas pernas | API | HTTP H2 | RN-021, ADR-0008 |
| Rollback da 2ª inserção (spy persiste a 1ª perna e falha a 2ª) | API | integração H2 | RN-020 |
| Idempotência: replay do mesmo corpo, 422 para corpo diferente, 400 sem chave | API | HTTP H2 | RN-100/101 |
| `versao` vencida e dois PUT concorrentes (200/409) | API | concorrência H2 | RN-103 |
| Isolamento por código (conta/grupo de outro espaço → 404) | API | HTTP H2 | ADR-0005 |
| Isolamento por RLS (grupo de A invisível/inalterável no contexto de B) | API | Testcontainers | ADR-0006 |
| `--postgres`: `ddl-auto=validate` com a V012, fluxo completo, cascade e FK composta | API | Testcontainers | RN-020/ADR-0006 |
| Flag desligada → 404 igual a rota inexistente | API | HTTP H2 | ADR-0011 |
| V012 aditiva: colunas/CHECKs/índices/unicidade, sem DDL destrutivo, RLS/GRANT herdados | API | estático | ADR-0005/0008 |
| Formulário marca `contaDestinoId` com Problem Details | Web | Jasmine | ADR-0007 |
| Envio único com `Idempotency-Key` | Mobile | Jest | RN-100 |

**Evidência da API (2026-11-29):** `bash scripts/verify-premium.sh` completo verde com **423 testes H2** (420 +
3 de `TransferenciaResponseTests`), 0 falhas/erros/skips, `package` e tsc/build/Karma (283) verdes. Os cenários de
RLS/constraints/`ddl-auto=validate` da V012 seguem **pendentes de CI** (`--postgres`, job `web-postgres`), condição
de merge. Correções da revisão rodada 1 (D127–D132): defesa de entrada compartilhada (`CamposLancamento`), versão
única nas duas pernas com 409 antes das demais validações, trilha por perna/direção, replay sem `Location`,
CA-limite com `-1`/`-teto` e §3.1 do deploy com a V012 antes do jar.

## 11. Questões em aberto
- Nenhuma. As escolhas do rascunho foram fechadas no modo autônomo (D117–D126 em `docs/auto/DECISOES-F1.md`):
  escopo só `-api`, `V012` aditiva, `pagoEm` em vez de `pago`, 404 `NAO_ENCONTRADO`, sem `GET` por grupo, auditoria
  por perna, bloqueio da rota de lançamento e `--postgres` como condição de merge no CI.
