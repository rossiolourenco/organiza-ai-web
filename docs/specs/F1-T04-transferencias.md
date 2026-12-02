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
| 422 do servidor foca `contaDestinoId`/`contaOrigemId`; erro sem campo foca o aviso | Web | Jasmine | CA-web-9 |
| Par `parcial` × `divergente` com orientação e ações desabilitadas | Web | Jasmine | RN-103/CA-web-8 |
| Editar/excluir distingue transferências de mesma descrição (contas + data) | Web | Jasmine | CA-web-9 |
| `Content-Type: application/json` nas escritas (evita 415) | Web | Jasmine | contrato §8 |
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

## 12. Entrega da parte `-web` (F1-T04-web)

### 12.1 O que foi entregue

- **Formulário (mesma tela `/financas/lancamentos`):** o seletor de tipo ganhou **Transferência**. Nesse modo o
  formulário mostra **conta de origem**, **conta de destino**, valor (`app-campo-dinheiro`), data (`app-campo-data`),
  descrição e pago/pendente (`pagoEm`), e esconde categoria/observação — a transferência não tem categoria e não
  recebe sinal (RN-020/RN-022). O tipo fica travado ao editar uma transferência e não é oferecido ao editar um
  lançamento comum (D133/D136).
- **Contrato de escrita:** `POST /api/financas/transferencias` com
  `{contaOrigemId, contaDestinoId, valorCentavos, data, pagoEm, descricao}` + `Idempotency-Key` por envio (reusada
  só na retentativa do mesmo payload e renovada após sucesso/alteração/`401`); `PUT /{grupoId}` com a `versao` das
  duas pernas; `DELETE /{grupoId}` sem corpo. `moeda`, `observacao`, `categoriaId`, ids de espaço/usuário e `versao`
  na criação não vão no corpo (D135).
- **Lista:** as duas pernas de `GET /api/financas/lancamentos` viram **uma linha** (serviço/domínio
  `agruparLancamentos`), com `Origem → Destino`, valor neutro, status pago/pendente, badges de transferência e de
  conta arquivada, e editar/excluir pela unidade. O par é classificado em `completa`/`parcial`/`divergente`: perna
  faltando aparece como "Incompleta"/"Par incompleto", versões diferentes (ou perna repetida) como "Versões
  divergentes" com orientação de recarregar — nos dois casos as ações ficam desabilitadas, nunca é escondido nem
  tratado como receita/despesa (D134/D143). O resumo conta a transferência como um lançamento.
- **Erros e concorrência:** `errors[]` de `contaOrigemId`/`contaDestinoId` marcam a conta certa (incluindo o 422
  `TRANSFERENCIA_MESMA_CONTA`/`MOEDAS_DIFERENTES`); `409`/`404` na edição encerram e recarregam; na criação o
  formulário e a chave são preservados; `401` descarta formulário/edição/chave (W4). Aviso não bloqueante quando as
  contas escolhidas usam moedas diferentes (a autoridade é o 422 da API).
- **Contas arquivadas:** só contas ativas são oferecidas para uma transferência nova; na edição, as duas pontas já
  usadas continuam selecionáveis (D77); a origem não é oferecida como destino (RN-022, D137).
- **Acessibilidade/UX:** foco no primeiro inválido (descrição → valor → data → pagamento → origem → destino) e nos
  campos que o servidor marca (`contaOrigemId`/`contaDestinoId`), aviso de erro focável (`tabindex="-1"`) quando não
  há campo reconhecido, foco no "Confirmar" e retorno ao "Excluir" (`Escape`), foco no título da lista após excluir e
  no título do formulário após salvar; nome acessível dos botões da transferência com descrição + contas + data;
  bloqueio durante operação em voo/recarga; nenhum valor em `localStorage`/`sessionStorage` (D139/D142/D144).
- **Sem backend/migration/dependência:** nenhum arquivo de backend, banco, Tarefas, Admin ou shell foi alterado.

### 12.2 Critérios de aceite da parte `-web`

- [x] **CA-web-1** — com a flag ligada, a tela de lançamentos oferece "Transferência"; `/financas` continua abrindo
  contas e a navegação do módulo não mudou.
- [x] **CA-web-2** — criar envia origem/destino/valor/data/`pagoEm`/descrição + `Idempotency-Key`, sem `moeda`,
  `observacao`, `categoriaId`, ids de espaço/usuário ou `versao`; sucesso recarrega e limpa o formulário; a chave é
  reusada na retentativa idêntica e renovada após sucesso/payload diferente/`401`.
- [x] **CA-web-3** — a lista consolida as duas pernas em uma linha na ordem do servidor, com valor neutro
  (`R$ 500,00`, nunca `- R$ 500,00`), origem → destino, status e badge; o resumo conta uma linha.
- [x] **CA-web-4** — editar preenche origem/destino/valor/data/`pagoEm`/descrição, envia a `versao` das duas pernas e
  usa `PUT /transferencias/{grupoId}`; o seletor de tipo fica travado; `409`/`404` encerram a edição e recarregam.
- [x] **CA-web-5** — excluir pede confirmação, devolve o foco ao "Excluir"/título, usa `DELETE /transferencias/{grupoId}`
  e recarrega; `409` mostra a mensagem do servidor.
- [x] **CA-web-6** — origem igual ao destino é recusada no formulário (sem chamar a API) e o 422 do servidor marca o
  `contaDestinoId`; a origem não aparece nas opções de destino.
- [x] **CA-web-7** — contas arquivadas não são oferecidas para uma transferência nova; as já usadas continuam
  selecionáveis na edição; moedas diferentes geram aviso não bloqueante e continuam recusadas pela API.
- [x] **CA-web-8** — par incompleto/versões divergentes aparece marcado e sem editar/excluir; nunca é exibido como
  receita/despesa.
- [x] **CA-web-9** — formulário inválido não chama a API; centavos > 0 e ≤ teto, descrição ≤ 200 e datas seguem a
  borda; `422`/`409`/`404`/`401`/5xx exibem texto seguro e o foco vai ao campo certo.
- [x] **CA-web-10** — nenhum valor financeiro em storage; Tarefas/Admin/shell intactos; sem dependência nova.

### 12.3 Execução real (2026-11-29)

`bash scripts/verify-premium.sh --frontend` **verde** — `tsc --noEmit`, build Angular (WARNING de budget já
conhecido: 663,05 kB contra 650 kB) e **313 testes Karma**, 0 falhas (283 anteriores + 30 novos: 6 do domínio
`transferencias` — inclusive propriedade com 200 rodadas —, 3 do `TransferenciaService` e 21 do componente). O
**gate completo** (`bash scripts/verify-premium.sh`) também rodou **verde** no HEAD de código `a5c7d0f`: backend
**423 H2**, 0 falhas/erros/skips + `package` + tsc/build + os 313 testes Karma. `--postgres` não se aplica ao diff
(nenhum arquivo de backend/banco/migration). A primeira execução full falhou em
`AdminApiTests.adminManagesUsersButNotAdminsOrRoles` (login 401, teste fora do diff); `--backend` isolado e a
segunda execução full passaram com os mesmos 423 — registrado como flake de ambiente (D147).

Validação humana pendente: conferir no navegador a troca para "Transferência", a digitação do valor, o
pago/pendente, os selects de origem/destino (inclusive arquivadas na edição), o aviso de moedas diferentes e o
anúncio de erro com leitor de tela; não há teste visual/E2E.

### 12.4 Decisões da parte `-web`

`docs/auto/DECISOES-F1.md` D133–D148: modo transferência na tela existente (D133); consolidação pura das pernas
(D134); contrato de escrita sem `moeda`/`observacao` e com a chave por payload (D135); edição pela unidade e tipo
travado (D136); contas arquivadas e moedas diferentes (D137); mapeamento de erros (D138); foco/W4 (D139); evidência
de testes (D140); documentação (D141); foco no campo marcado e aviso focável (D142); `parcial` × `divergente`
(D143); nome acessível com contas/data (D144); cobertura 409/422 e `Content-Type` (D145); remoção de `tipos` (D146);
evidência/flake (D147); risco da chave em memória (D148).

### 12.5 Pendências desta parte

- **`-mobile`:** continua pendente no `organiza-ai`; a tela web desta §12 e o contrato da §8 são a referência.
- **Filtro por conta:** a lista não tem filtro por conta nesta fase, então "mostrar a perna daquela conta" (RF-03)
  não tem caso de uso; a F1-T06 (paginação/filtros) é dona do contrato e do estado "carregar mais".
- **Saldos/totais:** a tela não soma nada (F1-T05 calcula no backend); o valor da transferência é exibido sem sinal.
- **`--postgres`/CA-isolamento:** segue condição de merge no CI (`web-postgres`), não tocado por esta parte.
- **Chave de idempotência em memória (A2, baixo — aceito):** recarregar/fechar a aba perde a `Idempotency-Key`; se a
  resposta de uma criação se perder, reenviar o mesmo payload pode duplicar a transferência. Registrado como **W12**
  no threat model; persistir em `sessionStorage` com TTL fica com a **F1-T06/F1-T10**. Hoje nenhum valor/estado
  financeiro vai ao storage (W4).

### 12.6 Correções da revisão/auditoria (rodada 1, 2026-11-29)

`reviewer` **APROVADO COM RESSALVAS** (5 baixos) e `security-auditor` **SEM ACHADO BLOQUEANTE/ALTO** (A1–A5).
Aplicado em commits por bloco (todos com `Refs F1-T04-web`):

1. **Foco (CA-web-9):** `tratarErroDeEscrita` percorre a ordem da tela com `controle.invalid` **ou** `errors[]`;
   422 de `contaDestinoId`/`contaOrigemId` foca o select e o aviso de erro virou focável (`tabindex="-1"`) para
   429/5xx/rede (D142).
2. **Cobertura:** `DELETE` da transferência com 409 (mensagem + recarga) e 422 `MOEDAS_DIFERENTES` no
   `contaDestinoId`, com `aria-invalid` e foco (D145).
3. **Par inconsistente:** `estado` distingue `parcial` × `divergente`, com texto e orientação próprios; teste do
   divergente no domínio e no componente (D143).
4. **`aria-label`:** editar/excluir/confirmar/cancelar da transferência passam a incluir contas e data; teste com
   duas descrições iguais (D144).
5. **Limpeza:** `readonly tipos` removido (D146).
6. **Security A4:** `Content-Type` JSON asserido nos specs de escrita de transferência e de lançamento via
   `detectContentTypeHeader()` (D145).
7. **Security A2 (aceito):** W12 no threat model + pendência acima; A1 já é W11, A4 fechado e A3/A5 registrados sem
   ação nesta parte (D148).

Nenhum teste foi enfraquecido (só ganhou asserções/cenários) e Tarefas/Admin/shell/backend/banco não foram tocados.
