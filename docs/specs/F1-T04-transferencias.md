# Spec F1-T04: Transferências entre contas financeiras

> Exemplo de spec completa no modelo `docs/specs/_TEMPLATE.md`.

- **Status:** Rascunho
- **Data:** 2026-11-24 · **Responsável:** dono do produto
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
- Dois lançamentos `TRANSFERENCIA` na mesma transação, mesmo `grupo_transferencia_id`, `direcao_transferencia` `SAIDA` na origem e `ENTRADA` no destino, mesmo `valor_centavos`, `moeda`, `data`, `pago_em` e descrição (RN-020).
- Sem categoria; fora dos totais de receita/despesa (RN-022).
- Origem ≠ destino; valor > 0; contas do mesmo espaço, não arquivadas, mesma moeda.
- Editar/excluir qualquer perna afeta as duas, com registro em `auditoria_financeira` (RN-021, ADR-0008).
- `Idempotency-Key` obrigatório na criação; repetir devolve a mesma transferência (RN-100).
- Exemplo: Corrente R$ 1.000,00 e Poupança R$ 0,00; transferência paga de R$ 500,00 → R$ 500,00 e R$ 500,00; saldo total R$ 1.000,00.

## 5. Fora de escopo
Recorrentes (F2-T05), entre moedas (F4-T03), para cartão (pagamento de fatura, F2-T03).

## 6. Critérios de aceite
- [ ] **CA1** — Dado Corrente R$ 1.000,00 e Poupança R$ 0,00, quando transfiro R$ 500,00 pago, então Corrente = R$ 500,00, Poupança = R$ 500,00 e saldo total R$ 1.000,00.
- [ ] **CA2** — Transferência pendente futura não muda o saldo realizado; o previsto na data reflete a transferência (RN-011).
- [ ] **CA3** — Mesma conta em origem e destino → 422 `TRANSFERENCIA_MESMA_CONTA`, campo `contaDestinoId` marcado; nada gravado.
- [ ] **CA4** — Editar o valor para R$ 300,00 pela perna de destino atualiza as duas pernas; auditoria registra antes R$ 500,00 e depois R$ 300,00.
- [ ] **CA5** — Excluir remove as duas pernas, saldos voltam ao original, exclusão registrada na auditoria.
- [ ] **CA6** — Transferências fora de "Receitas do mês" e "Despesas do mês".
- [ ] **CA-limite** — R$ 0,01 aceito; 0 → 400; falha na 2ª inserção não deixa perna órfã.
- [ ] **CA-isolamento** — Conta de outro espaço → 404 `RECURSO_NAO_ENCONTRADO`; bloqueado também pela RLS (Testcontainers).
- [ ] **CA-idempotência** — Dois POST com a mesma `Idempotency-Key` → uma transferência.
- [ ] **CA-flag** — Flag desligada → 404 e telas ocultas.
- [ ] **CA-tarefas** — Gates de Tarefas verdes.

## 7. Requisitos não-funcionais
Só dono/editor do espaço; valores e descrições fora dos logs; criação < 300 ms (p95); formulários acessíveis (web e app).

## 8. Contrato da API
| Método | Rota | Request | Response | Erros |
|---|---|---|---|---|
| POST | `/api/financas/transferencias` | `TransferenciaRequest` + header `Idempotency-Key` | 201 `TransferenciaResponse` | 400 validação · 404 `RECURSO_NAO_ENCONTRADO` · 422 `TRANSFERENCIA_MESMA_CONTA`, `MOEDAS_DIFERENTES`, `CHAVE_IDEMPOTENCIA_REUTILIZADA` |
| PUT | `/api/financas/transferencias/{grupoId}` | `TransferenciaRequest` + `versao` | 200 `TransferenciaResponse` | 409 `CONFLITO_CONCORRENCIA` · os acima |
| DELETE | `/api/financas/transferencias/{grupoId}` | — | 204 | 404 |

```json
// TransferenciaRequest
{ "contaOrigemId": 12, "contaDestinoId": 15, "valorCentavos": 50000, "moeda": "BRL",
  "data": "2026-12-05", "pago": true, "descricao": "Transferência", "versao": null }

// TransferenciaResponse
{ "grupoId": "7b0d…", "contaOrigemId": 12, "contaDestinoId": 15, "valorCentavos": 50000, "moeda": "BRL",
  "data": "2026-12-05", "pagoEm": "2026-12-05", "descricao": "Transferência", "versao": 0 }
```

## 9. Impacto por camada
- **API:** `TransferenciaService.criar/alterar/excluir` em `financas.service`; `TransferenciaController`; erros `TransferenciaMesmaContaException`, `MoedasDiferentesException`; uso de `ContextoEspacoRls`, `AuditoriaFinanceiraService`, `IdempotenciaService`. Constraint de transferência na migration da F1-T03 (ou V0xx próprio).
- **Web:** aba "Transferência" em `financas/pages/lancamento-form`; linha própria na lista; serviço `financas-transferencias.service.ts`.
- **Mobile:** opção "Transferência" em `novoLancamento`; linha própria em `lancamentos`; funções em `src/services/financas.ts`; `Idempotency-Key` por envio.
- **Skills:** `ds-financial` + `organiza-financas-dominio`; `ds-code-java` + `organiza-financas-backend`; `ds-frontend` + `organiza-financas-web` / `organiza-financas-mobile`; `ds-testing`.
- **Threat model:** coberto pelo geral (F0-T09).

## 10. Testes esperados
| Cenário | Camada | Tipo | Regra |
|---|---|---|---|
| Duas pernas consistentes | API | serviço (JUnit) | RN-020 |
| Saldo total inalterado (valores aleatórios) | API | domínio (propriedades) | RN-020 |
| Mesma conta rejeitada → 422 | API | MockMvc | RN-022 |
| Editar/excluir em par + auditoria | API | integração | RN-021, ADR-0008 |
| Rollback em falha | API | integração | RN-020 |
| Idempotência | API | integração (Testcontainers) | RN-100 |
| Isolamento código + RLS | API | integração (Testcontainers) | ADR-0006 |
| Formulário marca `contaDestinoId` com Problem Details | Web | Jasmine | ADR-0007 |
| Envio único com `Idempotency-Key` | Mobile | Jest | RN-100 |

## 11. Questões em aberto
- Nenhuma.
