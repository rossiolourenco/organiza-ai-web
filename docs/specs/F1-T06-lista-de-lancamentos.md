# Spec F1-T06: Lista de lançamentos — filtros, busca, paginação, ações em lote e histórico

> Modelo `docs/specs/_TEMPLATE.md`. A F1-T03 entregou o CRUD e a lista completa em ordem fixa; esta tarefa é a
> **dona do contrato da lista** (RF-032/RF-033): filtros, busca, paginação estável, ações em lote e o histórico
> de alterações que a trilha da ADR-0008 já grava. A parte `-api` entrega o contrato; `-web` e `-mobile` ficam
> para as respectivas sub-tarefas.

- **Status:** Aprovada (modo autônomo, 2026-11-30) · partes `-api` e `-web` concluídas em 2026-11-30
- **Data:** 2026-11-30 · **Aprovada em:** 2026-11-30 (modo autônomo) · **Responsável:** dono do produto
- **Tarefa:** F1-T06 · **Fase:** 1 · **Prioridade:** P0 · **Release:** 4.0
- **Requisitos:** RF-030, RF-031, RF-032, RF-033, RF-001 (espaço), RNF-16 (isolamento) ·
  **Regras:** RN-001, RN-005, RN-012, RN-014, RN-015 (leitura de contas arquivadas), RN-070/071, RN-103,
  RN-110, RN-112 · **ADRs:** 0002, 0003, 0004, 0005, 0006, 0007, 0008, 0012
- **Sub-tarefas:** `F1-T06-api` (organiza-ai-web, **concluída**) · `F1-T06-web` (organiza-ai-web, **concluída**) ·
  `F1-T06-mobile` (organiza-ai, pendente)
- **Depende de:** F1-T03 ✅ (lançamentos, trilha, listas), F1-T04 ✅ (transferências em par), F1-T05 ✅ (saldos e
  `Clock` do fuso), F0-T05 ✅ (espaço), F0-T06 ✅ (RLS), F0-T07 ✅ (erros, idempotência, trilha), DD-02 (rate
  limit de escritas), D94 (risco aceito da lista sem paginação).

## 1. Problema e objetivo

A F1-T03 devolve **todos** os lançamentos do espaço, sem filtro, sem busca e sem limite (risco aceito em D94 com
dono nesta tarefa). Com um histórico real o usuário não consegue responder "quanto saiu da conta X neste mês?",
"o que ainda está pendente?", "onde está aquele almoço?" nem corrigir vários lançamentos de uma vez; e o
histórico de alterações que a trilha append-only já guarda (RN-112) não tem rota de leitura. A RF-032 pede
filtros/período/conta/categoria/status/tipo/texto, a RF-033 pede ações em lote e a RN-112 diz que o usuário pode
ver o histórico de um lançamento.

**Objetivo:** entregar na API (a) uma **consulta paginada e filtrável** com ordem estável e cursor (sem `offset`,
para não pular/duplicar com escrita concorrente), (b) a **busca por texto** na descrição/observação, (c) o
**histórico de alterações** de um lançamento lido da trilha (sem IP/UA), (d) **ações em lote** atômicas
(marcar pago/pendente, mudar categoria e excluir) com `versao` por item e (e) um teto explícito para a rota antiga,
que deixa de ser ilimitada. Tudo escopado ao espaço, com RLS como segunda camada; nenhuma migration, entidade ou
dependência nova.

## 2. Usuários e cenários

- **Pessoa:** "quero ver só as despesas de novembro da conta corrente, as pendentes primeiro; rolei a lista e
  carreguei mais sem perder o que já tinha na tela".
- **Pessoa:** "procuro 'mercado' e acho tanto a descrição quanto a observação, sem diferenciar maiúsculas".
- **Pessoa:** "selecionei 8 lançamentos e marquei todos como pagos hoje; um deles tinha sido editado em outra aba e
  a operação inteira foi recusada com 409 — recarreguei e refiz".
- **Pessoa:** "troquei a categoria de vários lançamentos de uma vez; uma categoria de receita não pode ir para uma
  despesa (422) e uma categoria arquivada pede desarquivar (409)".
- **Pessoa:** "vi no histórico quem criou/alterou o lançamento, quando, com o antes/depois; o IP e o user-agent não
  aparecem".
- **Pessoa com duas abas:** "a segunda aba recebeu 409 e não sobrescreveu o lançamento da primeira".
- **Pessoa com histórico grande:** "a rota antiga avisa que há mais de 1.000 lançamentos e me manda para a lista
  paginada; nada é truncado em silêncio".
- **Dono do produto/operação:** "nenhuma migration; a V011/V012 e os índices existentes continuam valendo; a
  consulta não carrega lançamentos na memória para somar".
- **Segurança/LGPD:** "lançamento/conta/categoria/conta de outro espaço é indistinguível de inexistente; o
  histórico só devolve o espaço em contexto e não expõe IP/UA; a busca não vira SQL".
- **Desenvolvedor (F1-T06-web/-mobile):** "o cursor é opaco e devolvido como veio; o item da lista é o mesmo DTO
  da F1-T03; a ação em lote devolve 200 com `afetados` e o cliente recarrega".

## 3. Requisitos funcionais

| ID | Requisito | Prioridade |
|---|---|---|
| RF-01 | `GET /api/financas/lancamentos/consulta` lista o espaço em `data desc`/`id desc`, com paginação por cursor; `limite` padrão 50, máximo 100 | Must |
| RF-02 | Filtros opcionais combináveis: `de`/`ate` (`data`, inclusivos), `contaId`, `categoriaId` (raiz inclui as filhas), `status` (`PAGO`/`PENDENTE`), `tipo` (`RECEITA`/`DESPESA`/`TRANSFERENCIA`), `texto` (descrição e observação) | Must |
| RF-03 | A resposta é `{itens, proximoCursor, temMais}`, com `itens` no mesmo DTO da F1-T03; `proximoCursor` é opaco e volta como veio; `temMais` é calculado por `limite + 1` (sem `COUNT`) | Must |
| RF-04 | A rota legada `GET /api/financas/lancamentos` continua devolvendo o array, agora limitada a **1.000** itens; acima disso responde 422 `CONSULTA_MUITO_AMPLA` (nunca truncar em silêncio). Marca a rota como compatibilidade/depreciada (`Deprecation: true`) e **ignora qualquer query** (`limite`, `status`, ...) | Must |
| RF-05 | `GET /api/financas/lancamentos/{id}/historico` lê `auditoria_financeira` (`entidade = LANCAMENTO_FINANCEIRO`, `entidade_id = id`, mesmo espaço) em `id desc`, com `limite` (padrão 50, máximo 100) e cursor; 404 se o lançamento não existe/é de outro espaço | Must |
| RF-06 | O histórico devolve `id`, `ocorridoEm`, `autorUsuarioId` (nulo quando o ator foi anulado), `operacao`, `antes` e `depois` (JSON) — **nunca** `ip`, `user_agent`, `espacoId` ou dado interno | Must |
| RF-07 | `POST /api/financas/lancamentos/acoes-em-lote` executa `MARCAR_PAGO` (com `pagoEm`), `MARCAR_PENDENTE`, `MUDAR_CATEGORIA` (com `categoriaId`) e `EXCLUIR` em 1..100 itens `{id, versao}`; a operação é atômica (tudo ou nada) e devolve 200 `{afetados}` | Must |
| RF-08 | Versão vencida em qualquer item → 409 `CONFLITO_CONCORRENCIA` sem efeito; item inexistente/de outro espaço → 404 sem efeito; perna de transferência → 422 `TRANSFERENCIA_EM_PAR` (a transferência é editada/excluída em par pela rota própria) | Must |
| RF-09 | `MUDAR_CATEGORIA` exige categoria **ativa**, do espaço e com a natureza do tipo de **cada** lançamento; arquivada → 409 `CATEGORIA_ARQUIVADA`; natureza divergente → 422 `NATUREZA_INCOMPATIVEL` com `errors[].campo = categoriaId` | Must |
| RF-10 | Cada ação em lote grava uma linha `ALTERAR`/`EXCLUIR` por lançamento na mesma transação, com antes/depois (ADR-0008); a exclusão grava `antes` e `depois` nulo | Must |
| RF-11 | Valores de filtro/parâmetro inválidos (data, `de > ate`, `contaId`/`categoriaId` não positivos, `status`/`tipo` desconhecidos, `texto` > 100, `limite` fora de 1..100, cursor inválido, `pagoEm`/`categoriaId` ausentes, ids repetidos) → 400 `VALOR_INVALIDO` com `errors[].campo`; erros de bean validation do corpo do lote (`acao` desconhecida, `id`/`versao` ausentes ou inválidos, item nulo, lista vazia/maior) → 400 `DADOS_INVALIDOS`, como nas demais rotas com `@Valid`; nada é gravado | Must |
| RF-12 | Conta/categoria de filtro inexistente ou de outro espaço → 404 (`Conta não encontrada.`/`Categoria não encontrada.`), sem revelar existência | Must |
| RF-13 | A busca usa parâmetro vinculado (`locate`, sem concatenar SQL), é *case-insensitive*, cobre descrição e observação, aceita `%`/`_` como literais e não faz *fold* de acento (documentado) | Must |
| RF-14 | Cada item de uma ação em lote consome uma escrita da cota de 60/min (DD-02): a requisição conta 1 no interceptor e os `n − 1` itens restantes são registrados no serviço/controller; acima da cota → 429 `MUITAS_REQUISICOES` + `Retry-After`, sem efeito | Must |
| RF-15 | Com a flag desligada, todas as rotas novas respondem o mesmo 404 de rota inexistente (inclusive método/mídia); sem token → 401; nenhuma cria espaço/lançamento | Must |
| RF-16 | Nenhuma rota/tela/comportamento de Tarefas, Conta ou Admin muda; o núcleo continua sem importar `financas`; nenhuma dependência nova | Must |

## 4. Regras de negócio

- **RN-001/RN-005** os itens da consulta mantêm `valorCentavos` + `moeda` como na F1-T03; a consulta não soma
  nem converte valores. Filtros não mudam o valor devolvido.
- **RN-012** o sinal continua sendo do tipo/direção; a lista não aplica sinal (o cliente exibe `+`/`-`).
- **RN-014/RN-015** lançamento anterior ao saldo inicial continua listado (a regra é do saldo, F1-T05); a consulta
  não filtra por conta arquivada — quem filtra por conta é o cliente, e a conta arquivada ainda pode ser filtro
  (o histórico dela existe).
- **RN-070/RN-071** o filtro por `categoriaId` de uma **raiz** inclui as filhas diretas (máximo dois níveis); o
  filtro por filha é exato. A ação `MUDAR_CATEGORIA` respeita a natureza de cada lançamento.
- **RN-103** `versao` de cada item é obrigatória na ação em lote; divergência → 409 antes de qualquer efeito; a
  corrida real do `@Version` no `flush` também vira 409 (transação inteira desfeita).
- **RN-110** lançamentos digitados pelo usuário (pagos ou pendentes) podem ser editados/excluídos em lote. A
  **RN-111** (importado conciliado/fatura fechada) não se aplica até F3/F2; quando existir, a ação em lote deverá
  recusar os imutáveis com o mesmo código da edição individual.
- **RN-112/ADR-0008** a trilha é a fonte do histórico: cada ação em lote grava uma linha por lançamento na mesma
  transação; a leitura é append-only e não grava nada. A história de um lançamento excluído não é acessível pela
  rota (o lançamento deixa de existir); a trilha continua no banco para retenção/auditoria.
- **Busca:** `texto` é normalizado NFC e `strip()`; vazio = sem filtro; até 100 caracteres; `locate(lower(texto),
  lower(campo)) > 0` na descrição **ou** observação; sem *fold* de acento (`almo` acha `Almoço`, `almoco` não).
  `%` e `_` são literais. O volume da página é limitado pelo cursor; a busca é full scan do espaço (sem índice de
  texto nesta fase — custo aceito para o volume pessoal, medir na F1-T08/F1-T10).
- **Paginação:** chave `(data, id)` decrescente, a mesma do índice `idx_lancamentos_espaco_data`; o cursor é
  `base64url(data + ":" + id)` e vale para o **mesmo conjunto de filtros** (documentado). Não há `total` nem
  `offset`; `temMais` vem de `limite + 1`. Inserir um lançamento novo com data mais recente não desloca uma
  página já carregada (keyset). **Limite:** editar a `data` de um lançamento ou excluir um item entre páginas
  pode pular/duplicar linhas; depois de editar/excluir, o cliente recarrega a primeira página (sem cursor).
- **Legado:** a rota antiga não pagina e **ignora qualquer query**; devolve no máximo 1.000 itens e responde
  `Deprecation: true`. Acima de 1.000, 422 `CONSULTA_MUITO_AMPLA` para não truncar em silêncio nem manter leitura
  ilimitada — esse 422 permanece até Web/Mobile migrarem. A remoção da rota legada fica para a F1-T10.
- **Ação em lote:** 1..100 itens; sem ids repetidos; um item de transferência recusa o lote inteiro (422), porque
  a unidade é o par. `MARCAR_PAGO` exige `pagoEm` (ano 0001–9999); `MARCAR_PENDENTE` desfaz o pagamento;
  `MUDAR_CATEGORIA` não muda tipo/valor/data; `EXCLUIR` remove os lançamentos e grava a trilha antes.
- **Rate limit:** uma ação em lote é `n` escritas. O interceptor já contou 1; o controller registra `n − 1` antes
  de resolver o espaço. Se a cota não permitir, 429 antes de qualquer leitura/escrita de lançamento. A leitura
  (consulta/histórico) não consome cota.

## 5. Fora de escopo

- Tags (F2-T11), reatribuição automática de categoria (a ação em lote é manual), centros de custo/anexos.
- Totais/somas na lista e dashboard (F1-T08); saldos continuam em `/api/financas/saldos` (F1-T05).
- Exportação/importação (F3), relatórios (F3), parcelamento/recorrência (F2), cartão/fatura (F2), ajuste (F1-T07)
  e imutabilidade de importados/fatura (F2/F3).
- Edição de transferência em lote: a transferência continua sendo editada/excluída **em par** pela rota
  `/api/financas/transferencias/{grupoId}` (F1-T04).
- Filtro por `pagoEm` separado de `data`; período é sempre a competência (`data`). Um filtro por data de pagamento
  pode ser adicionado em tarefa futura com índice próprio.
- UI, textos, foco/acessibilidade e persistência de filtros na URL (F1-T06-web/-mobile; D176 é decisão de cliente).
- Persistir a chave de idempotência em `sessionStorage` (W12): decisão de cliente (F1-T06-web/-mobile/F1-T10);
  a API não muda a criação.
- Rate limit distribuído (R6) e multi-instância.

## 6. Critérios de aceite

- [x] **CA1** — `GET /consulta` sem filtros devolve `itens` em `data desc`/`id desc`, `limite` padrão 50, sem
  `espacoId`; `limite=2` em 3 lançamentos devolve 2 + `temMais=true` + cursor, e o cursor devolve o restante com
  `temMais=false`/`proximoCursor=null`; nenhum item se repete entre páginas.
- [x] **CA2** — filtros combinados: `de`/`ate` inclusivos (bordas), `contaId`, `categoriaId` de raiz inclui filha
  e de filha é exato, `status=PAGO/PENDENTE`, `tipo=RECEITA/DESPESA/TRANSFERENCIA`, `texto` acha descrição e
  observação sem diferenciar caixa, trata `%`/`_` literais e não faz fold de acento.
- [x] **CA3** — parâmetros inválidos (`de` impossível, `de > ate`, `contaId=0`, `status=X`, `tipo=X`, `texto` >
  100, `limite=0/101`, cursor adulterado, `pagoEm` ausente no `MARCAR_PAGO`, `categoriaId` ausente no
  `MUDAR_CATEGORIA`, item repetido) → 400 `VALOR_INVALIDO` com o campo; bean validation do lote (`acao=X`, lista
  vazia/maior, item nulo, `id`/`versao` ausentes ou inválidos) → 400 `DADOS_INVALIDOS` com o campo; nada é gravado.
- [x] **CA4** — conta/categoria de filtro de outro espaço/inexistente → 404 `NAO_ENCONTRADO`; B não vê nenhum
  lançamento de A em `/consulta` e o histórico de A responde 404 para B.
- [x] **CA5** — histórico: após criar + editar + (excluir não acessível), a rota devolve `CRIAR`/`ALTERAR` em
  `id desc`, com `antes`/`depois`, `autorUsuarioId` e `ocorridoEm`; **não** há `ip`/`userAgent`/`espacoId`;
  `limite`/cursor paginam; lançamento inexistente/outro espaço → 404; nada é gravado na trilha pela leitura.
- [x] **CA6** — lote `MARCAR_PAGO` em 2 itens com as versões atuais → 200 `{afetados:2}`, `pagoEm` e `versao+1`
  nos dois, uma trilha `ALTERAR` por item e a consulta reflete; `MARCAR_PENDENTE` desfaz; `MUDAR_CATEGORIA`
  atualiza a categoria dos dois.
- [x] **CA7** — lote atômico: uma versão vencida (segundo item) → 409 e **nenhum** item alterado; id de outro
  espaço/inexistente → 404 e nenhum item alterado; perna de transferência → 422 e nada alterado; categoria
  arquivada → 409; natureza divergente → 422 `errors[categoriaId]`; tudo sem trilha na perdedora.
- [x] **CA8** — `EXCLUIR` em lote → 200, os itens somem da consulta, trilha `EXCLUIR` com `antes` e `depois` nulo;
  repetir → 404 sem efeito.
- [x] **CA9** — rota legada: até 1.000 itens devolve o array (mesmo DTO); com 1.001 → 422 `CONSULTA_MUITO_AMPLA`
  e mensagem que aponta a consulta paginada; a rota nova pagina os 1.001 em 11 páginas de 100.
- [x] **CA10** — rate limit: com limite 2, um lote de 2 itens consome 2 (1 do interceptor + 1 extra) e um segundo
  lote é 429 com `Retry-After`, sem alterar nada; um lote de 1 item consome 1.
- [x] **CA11** — flag desligada: `GET /consulta`, `GET /{id}/historico`, `POST /acoes-em-lote`, `GET` no caminho
  de ação e 405 → o mesmo 404 do guard, sem `Allow`/`Accept`; sem token → 401; nenhum espaço/lançamento criado.
- [x] **CA12** — `GET` não consome cota; consulta e histórico não alteram dados nem trilha; a consulta não expõe
  `espaco_id`/dono/IP/UA.
- [ ] **CA13** — PostgreSQL 17: as consultas/JPQL (`locate`, cursor, filtros), o histórico em `jsonb` e as ações em
  lote funcionam com o schema `validate`; **pendente de CI/Docker** (Ryuk/Colima), como nas tarefas anteriores.
- [x] **CA-tarefas** — suíte existente (Tarefas, Admin, Conta, Módulos, Espaço, Contas, Categorias, Lançamentos,
  Transferências, Saldos, Idempotência, Rate limit) verde; nenhum teste enfraquecido.

## 7. Requisitos não-funcionais

- **Segurança/permissões:** Bearer obrigatório (qualquer conta ativa; sem RBAC extra); `espaco_id`/`usuario_id`
  sempre do servidor; todas as consultas filtram pelo espaço e a RLS é a segunda camada; 404 indistinguível para
  recurso de outro espaço; filtros de texto/id vinculados como parâmetros (sem SQL concatenado); a trilha de
  histórico não expõe IP/UA; `Cache-Control: no-store` já aplicado pelo `AutorizacaoFilter`.
- **Dados pessoais e retenção:** descrição/observação e o histórico são dados do próprio espaço; a leitura do
  histórico não copia PII para log; a anonimização de IP/UA da trilha (DD-03/ADR-0012) continua valendo e não é
  afetada pela leitura; a exclusão de conta remove espaço/trilha como hoje.
- **Performance:** consulta com chave `(espaco_id, data DESC, id DESC)` e no máximo 100 linhas por página; filtros
  por conta/categoria usam os índices da V011; sem N+1 e sem carregar todos os lançamentos; `temMais` sem
  `COUNT`; busca textual é full scan do espaço (sem índice de texto nesta fase; medir no dashboard/F1-T10);
  histórico usa `idx_auditoria_financeira_entidade (espaco_id, entidade, entidade_id)` + `id desc` com limite.
- **Concorrência:** `@Version` por item + versão obrigatória no lote; o `flush` de qualquer item desfaz a
  transação inteira; a corrida real vira 409, nunca 500.
- **Compatibilidade:** rota legada preservada (array, limite de 1.000 e erro explícito acima); rota nova aditiva;
  nenhuma alteração em Tarefas/Admin; sem migration.
- **Observabilidade:** sem log de valor/descrição/IP/UA em caminho feliz; 4xx de filtro não é erro interno; o
  histórico não loga o conteúdo; a guarda `LogFinanceiroGuardaTests` continua verde.

## 8. Contrato da API

### 8.1 Rotas

| Método | Rota | Request | Response | Erros (`code`, status) |
|---|---|---|---|---|
| GET | `/api/financas/lancamentos` | — (legado; query ignorada) | 200 array de lançamentos (máx. 1.000) + `Deprecation: true` | 401; 404 flag; 422 `CONSULTA_MUITO_AMPLA` (> 1.000) |
| GET | `/api/financas/lancamentos/consulta` | query `de`, `ate`, `contaId`, `categoriaId`, `status`, `tipo`, `texto`, `limite`, `cursor` (todos opcionais) | 200 `{itens, proximoCursor, temMais}` | 400 `VALOR_INVALIDO`; 401; 404 `NAO_ENCONTRADO` (flag/conta/categoria); 429 não se aplica (GET) |
| GET | `/api/financas/lancamentos/{id}/historico` | query `limite`, `cursor` (opcionais) | 200 `{itens, proximoCursor, temMais}` | 400 `VALOR_INVALIDO` (antes do 404); 401; 404 `NAO_ENCONTRADO` |
| POST | `/api/financas/lancamentos/acoes-em-lote` | JSON `{acao, pagoEm?, categoriaId?, itens:[{id, versao}]}` | 200 `{afetados}` | 400 `DADOS_INVALIDOS` (bean validation) / `VALOR_INVALIDO` (regra do serviço); 401; 404; 409 `CONFLITO_CONCORRENCIA`/`CATEGORIA_ARQUIVADA`; 413; 415; 422 `TRANSFERENCIA_EM_PAR`/`NATUREZA_INCOMPATIVEL`; 429 `MUITAS_REQUISICOES` |

`Content-Type` de sucesso: `application/json`; erros `application/problem+json`. Sem `espacoId`/`usuarioId` em
query, corpo ou path (exceto o id do lançamento, `contaId`/`categoriaId` de filtro e os ids dos itens do lote).
O `GET` não consome a cota de escrita (DD-02). A rota antiga é **compatibilidade/depreciada**: responde
`Deprecation: true`, ignora qualquer query (`limite`, `status`, ...) e os clientes novos usam `/consulta`; acima
de 1.000 lançamentos ela responde 422 `CONSULTA_MUITO_AMPLA` até Web/Mobile migrarem (F1-T10), quando a rota e o
teto saem.

### 8.2 Consulta paginada

`GET /api/financas/lancamentos/consulta?de=2026-11-01&ate=2026-11-30&contaId=12&status=PENDENTE&limite=2`

```json
{
  "itens": [
    {
      "id": 72, "tipo": "DESPESA", "descricao": "Mercado", "valorCentavos": 15990,
      "moeda": "BRL", "data": "2026-11-29", "pagoEm": null, "contaId": 12,
      "categoriaId": 34, "grupoTransferenciaId": null, "direcaoTransferencia": null,
      "observacao": "Compra da semana", "versao": 0,
      "criadoEm": "2026-11-29T15:04:05.123456Z", "atualizadoEm": "2026-11-29T15:04:05.123456Z"
    },
    {
      "id": 71, "tipo": "DESPESA", "descricao": "Almoço", "valorCentavos": 4290,
      "moeda": "BRL", "data": "2026-11-29", "pagoEm": null, "contaId": 12,
      "categoriaId": 35, "grupoTransferenciaId": null, "direcaoTransferencia": null,
      "observacao": "Restaurante", "versao": 0,
      "criadoEm": "2026-11-29T15:00:00Z", "atualizadoEm": "2026-11-29T15:00:00Z"
    }
  ],
  "proximoCursor": "MjAyNi0xMS0yOTo3MQ",
  "temMais": true
}
```

Regras do contrato:

- `de`/`ate` são `AAAA-MM-DD` no ano 0001–9999 e inclusivos; vazios = sem filtro; `de > ate` → 400
  `errors[ate]`.
- `contaId`/`categoriaId` positivos; a conta/categoria precisa existir no espaço (404). `categoriaId` de raiz
  inclui as filhas diretas; de filha é exato.
- `status` = `PAGO` (com `pagoEm`) ou `PENDENTE` (`pagoEm` nulo); `tipo` = `RECEITA`, `DESPESA` ou
  `TRANSFERENCIA` (os tipos futuros entram com a tarefa dona).
- `texto` tem até 100 caracteres, é NFC/`strip`, busca na descrição **ou** observação sem diferenciar caixa;
  `%`/`_` são literais; sem fold de acento.
- `limite` 1..100 (padrão 50); `cursor` é opaco (devolva o `proximoCursor` como veio) e vale para os mesmos
  filtros; sem cursor = primeira página. Inserir um lançamento mais recente não desloca a página, mas **editar a
  `data` ou excluir um item entre páginas pode pular/duplicar linhas**: depois de editar/excluir, recarregue a
  primeira página (sem `cursor`).
- `temMais=true` significa que há pelo menos mais uma linha depois das devolvidas; `proximoCursor` é nulo quando
  `temMais=false`. Não há `total` (sem `COUNT` por página).
- Ordem fixa: `data desc`, `id desc`. O item é o mesmo DTO da F1-T03 (sem `espacoId`/dono).

### 8.3 Histórico de alterações

`GET /api/financas/lancamentos/71/historico?limite=2`

```json
{
  "itens": [
    {
      "id": 902, "ocorridoEm": "2026-11-30T12:00:00.123456Z", "autorUsuarioId": 7,
      "operacao": "ALTERAR",
      "antes": {"id": 71, "tipo": "DESPESA", "descricao": "Almoço", "valorCentavos": 4290,
                 "moeda": "BRL", "data": "2026-11-29", "pagoEm": "2026-11-29", "contaId": 12,
                 "categoriaId": 34, "grupoTransferenciaId": null, "direcaoTransferencia": null,
                 "observacao": "Restaurante", "versao": 0},
      "depois": {"id": 71, "tipo": "DESPESA", "descricao": "Almoço de equipe", "valorCentavos": 5990,
                 "moeda": "BRL", "data": "2026-11-29", "pagoEm": null, "contaId": 12,
                 "categoriaId": 34, "grupoTransferenciaId": null, "direcaoTransferencia": null,
                 "observacao": null, "versao": 1}
    },
    {
      "id": 901, "ocorridoEm": "2026-11-29T15:00:00Z", "autorUsuarioId": 7,
      "operacao": "CRIAR",
      "antes": null,
      "depois": {"id": 71, "tipo": "DESPESA", "descricao": "Almoço", "valorCentavos": 4290,
                 "moeda": "BRL", "data": "2026-11-29", "pagoEm": "2026-11-29", "contaId": 12,
                 "categoriaId": 34, "grupoTransferenciaId": null, "direcaoTransferencia": null,
                 "observacao": "Restaurante", "versao": 0}
    }
  ],
  "proximoCursor": "901",
  "temMais": false
}
```

- Ordem `id desc` (mais recente primeiro); `limite` 1..100 (padrão 50); cursor é o id do último evento e volta
  como veio. `autorUsuarioId` é nulo quando o ator foi anulado pela exclusão de conta (FK `SET NULL`).
- Não há `ip`, `user_agent`, `espacoId` nem qualquer campo interno. A leitura não grava trilha.
- Lançamento inexistente/outro espaço → 404 `NAO_ENCONTRADO` (mesmo corpo). Depois de excluído, o histórico não é
  acessível pela rota (a trilha permanece no banco para retenção/auditoria).

### 8.4 Ações em lote

`POST /api/financas/lancamentos/acoes-em-lote`

```json
{
  "acao": "MARCAR_PAGO",
  "pagoEm": "2026-11-30",
  "itens": [
    {"id": 71, "versao": 0},
    {"id": 72, "versao": 3}
  ]
}
```

```json
{"afetados": 2}
```

- `acao`: `MARCAR_PAGO` (exige `pagoEm`), `MARCAR_PENDENTE`, `MUDAR_CATEGORIA` (exige `categoriaId`) ou `EXCLUIR`.
- `itens`: 1..100, sem ids repetidos e sem elemento nulo; cada item exige `id` positivo e `versao` atual (lida
  na consulta). A operação é atômica: um item inválido/vencido/inexistente/de outro espaço/transferência desfaz
  tudo, sem trilha parcial. Erros de bean validation de um item chegam em `errors[].campo` como `itens[i].campo`
  (ex.: `itens[0].id`, `itens[0].versao`, `itens[0]` para item nulo) com 400 `DADOS_INVALIDOS`; o campo repetido
  no serviço é `itens` com 400 `VALOR_INVALIDO`.
- `MARCAR_PAGO`/`MARCAR_PENDENTE` não mudam valor/data/conta/categoria; `MUDAR_CATEGORIA` não muda tipo/valor/data;
  `EXCLUIR` remove e grava a trilha. A resposta não devolve os lançamentos: o cliente recarrega a consulta.
- `429` com `Retry-After` quando a cota de escritas não cobre `n` itens; `409` de versão/categoria arquivada;
  `422` de transferência/natureza; `404` de lançamento; `400` de forma. Nenhum efeito antes do erro.
- Não usa `Idempotency-Key`: a `versao` por item torna a retentativa segura (a segunda tentativa é 409/404, nunca
  uma segunda aplicação silenciosa). Reenviar após um sucesso exige recarregar.

### 8.5 Problem Details (exemplos)

**400 — filtro inválido:**

```json
{
  "type": "https://organizaai.evox.net.br/erros/valor-invalido",
  "title": "Valor inválido", "status": 400,
  "detail": "Data inválida. Use AAAA-MM-DD.",
  "message": "Data inválida. Use AAAA-MM-DD.",
  "code": "VALOR_INVALIDO", "instance": "/api/financas/lancamentos/consulta",
  "errors": [{"campo": "de", "mensagem": "Data inválida. Use AAAA-MM-DD."}]
}
```

**422 — rota legada acima do teto:**

```json
{
  "type": "https://organizaai.evox.net.br/erros/consulta-muito-ampla",
  "title": "Consulta muito ampla", "status": 422,
  "detail": "Há mais de 1000 lançamentos. Use a listagem paginada em /api/financas/lancamentos/consulta.",
  "message": "Há mais de 1000 lançamentos. Use a listagem paginada em /api/financas/lancamentos/consulta.",
  "code": "CONSULTA_MUITO_AMPLA", "instance": "/api/financas/lancamentos"
}
```

**429 — lote acima da cota:** o 429 canônico do módulo (`MUITAS_REQUISICOES` + `Retry-After`), sem detalhe
interno. O 409/422/404 usam os corpos já existentes das F1-T03/F1-T04.

## 9. Impacto por camada

- **API**
  - `financas/dominio/CursorLancamentos` (novo): codifica/decodifica `data:id` em base64url; falha com
    `ValorInvalidoException` (`campo=cursor`). `LimitesConsulta` (novo: padrão 50/teto 100, usado pela consulta,
    histórico e repositório), `StatusLancamento` (novo: `PAGO`/`PENDENTE`), `ConsultaMuitoAmplaException` (422) e
    `MuitasRequisicoesException` (429 + `Retry-After`).
  - `financas/repository/LancamentoFinanceiroConsultaRepository` (novo, `EntityManager`): JPQL dinâmico por
    filtros, cursor e `setMaxResults(limite + 1)`; sem SQL concatenado. `CategoriaFinanceiraRepository` ganha as
    filhas de uma raiz; `LancamentoFinanceiroRepository` ganha a sobrecarga paginada
    `findByEspacoIdOrderByDataDescIdDesc(espacoId, Pageable)` para buscar 1.001 e detectar o teto legado (sem
    `COUNT`).
  - `financas/dto` (novos): `LancamentosConsultaResponse`, `HistoricoLancamentoResponse` +
    `EventoHistoricoLancamentoResponse`, `AcaoLoteLancamentoRequest`/`ItemAcaoLoteRequest`,
    `AcaoLoteLancamentoResponse`; o `LancamentoFinanceiroResponse` da F1-T03 é reutilizado.
  - `financas/service` (novos): `FiltrosConsultaLancamentos` (query object), `LancamentosConsultaMapper`,
    `HistoricoLancamentoService` (JdbcTemplate na trilha, sem IP/UA) e `LancamentoFinanceiroLoteService` (lote
    atômico + trilha por item). `LancamentoFinanceiroService` ganha `consultar` e o teto da lista legada.
  - `financas/controller/LancamentoFinanceiroController`: `/consulta`, `/{id}/historico` e `/acoes-em-lote`;
    validação de query com `VALOR_INVALIDO` por campo; `GET/PUT/DELETE /{id:\d+}` para o caminho literal do lote
    cair no 405 (e não no 400 de conversão de `/{id}`); a rota antiga fica documentada como compatibilidade com
    `Deprecation: true` e query ignorada.
  - `financas/config/LimiteEscritasFinancas` ganha `registrar(usuarioId, n)` (n créditos na mesma janela);
    `ErrosFinancasApi` acrescenta `Retry-After` no 429 de `MuitasRequisicoesException`. Ordem/flag/limite de
    corpo atuais cobrem as rotas novas automaticamente.
  - **Sem migration/entidade nova**; sem dependência. Nenhum arquivo de Tarefas/Admin.
- **Web (F1-T06-web, concluída):** a lista usa `/consulta`, barra de filtros/período/conta/categoria/
  status/tipo/texto, "carregar mais" com o cursor, seleção múltipla com as ações em lote, diálogo de histórico,
  erros 409/422/429 e persistência dos filtros estruturados na URL (D176/D196; o texto de busca fica em memória).
- **Mobile (F1-T06-mobile, pendente):** a mesma consulta com *pull to refresh* + "carregar mais", filtros em
  *bottom sheet*, ações em lote na seleção e histórico em tela própria; o contrato da §8 é a fonte.
- **Skills:** `ds-code-java`, `ds-api`, `ds-database`, `organiza-financas-backend`, `ds-financial` +
  `organiza-financas-dominio`, `ds-security`, `ds-privacy`, `ds-testing`.
- **Threat model:** D3 (busca/relatório sem paginação) passa a mitigado parcialmente pela consulta nova; a rota
  legada ganha teto de 1.000. O histórico não expõe IP/UA. A ação em lote consome a cota por item. Atualizar §9.

## 10. Testes esperados

| Cenário | Camada | Tipo | Regra |
|---|---|---|---|
| Consulta: 3 lançamentos, `limite=2` → 2 + `temMais` + cursor; próxima página → 1, sem repetir/`temMais=false` | API | HTTP H2 | RF-01/03, CA1 |
| Ordem `data desc`/`id desc` com datas iguais e diferentes; filtros `de`/`ate` nas bordas | API | HTTP H2 | RF-01/02, CA1/CA2 |
| Filtros `contaId`, `categoriaId` (raiz inclui filha; filha exata), `status`, `tipo`, `texto` (descrição/observação, caixa, `%`/`_`, acento negativo `almoco` × `Almoço`) | API | HTTP H2 | RF-02/13, CA2 |
| Parâmetros inválidos → 400 `VALOR_INVALIDO`/`DADOS_INVALIDOS` com `errors[].campo`, sem gravar; entrada inválida do histórico é 400 antes do 404 | API | HTTP H2 | RF-11, CA3 |
| Conta/categoria de filtro de outro espaço/inexistente → 404; B não vê A | API | HTTP H2 | RF-12/15, CA4 |
| Histórico: CRIAR + ALTERAR em `id desc`, `antes`/`depois`, autor, `ocorridoEm` ISO-8601, sem `ip`/`userAgent`/`espacoId`; `limite`/cursor; 404 alheio; leitura não grava | API | HTTP H2 | RF-05/06, RN-112, CA5 |
| Última página exatamente cheia (`linhas == limite`) → `temMais=false`/`proximoCursor` nulo | API | HTTP H2 | RF-03, CA1 |
| Lote: `[null]` e nulo no meio → 400 `DADOS_INVALIDOS` (`itens[i]`), nada gravado e cota só da requisição | API | HTTP H2 | RF-07/14, CA3/CA10 |
| Lote marcar pago/pendente e mudar categoria: 200, versões, trilha, consulta reflete | API | HTTP H2 | RF-07/10, CA6 |
| Lote atômico: versão vencida 409, id alheio 404, transferência 422, categoria arquivada 409, natureza 422, sem efeito parcial | API | HTTP H2 | RF-07/08/09, RN-103, CA7 |
| Corrida real do `@Version` no flush (`TransactionTemplate` + transação que muda a versão entre load e flush) → 409 e nenhum efeito/trilha | API | Serviço H2 | RN-103, CA7 |
| Lote excluir: 200, some da consulta, trilha `EXCLUIR`; repetir 404 | API | HTTP H2 | RF-07/10, CA8 |
| Volume: 1.001 linhas; legado 422 `CONSULTA_MUITO_AMPLA`; 1.000 com `Deprecation: true` e query ignorada; `/consulta?limite=100` percorre 11 páginas sem repetir | API | HTTP H2 | RF-04/D94, CA9 |
| Rate limit: limite 2, lote de 2 consome 2, segundo lote 429 + `Retry-After`, nada alterado; lote de 1 consome 1 | API | HTTP H2 | RF-14/DD-02, CA10 |
| Flag desligada: rotas novas, 405 e sem token → 404/401; nada criado | API | HTTP H2 | RF-15, CA11 |
| `GET` livre; consulta/histórico não gravam trilha; sem `espacoId` | API | HTTP H2 | RF-06/12, CA12 |
| Consultas/JPQL, histórico em `jsonb` e lote no PostgreSQL 17 com `validate` | Banco | Testcontainers | CA13 (CI) |
| Cursor: round-trip, lixo, id/data fora da faixa, tamanho; erros de domínio novos | Domínio | JUnit | RF-11/14 |
| Guarda de log, RLS/isolamento da trilha/lançamentos e suíte existente | Repo/API | JUnit/HTTP | RF-16, CA-tarefas |

Execução em 2026-11-30: gate `bash scripts/verify-premium.sh` completo verde na árvore da entrega (backend
**501 H2** + frontend/Admin); `--postgres` **pendente de CI/Docker** (Ryuk/Colima), como nas tarefas anteriores. A
parte `-api` tem a execução no §12 e a `-web` no §13.

## 11. Questões em aberto

Nenhuma. Spec **aprovada em 2026-11-30 (modo autônomo)**; decisões D178–D195 (API) e D196–D203 (Web) em
`docs/auto/DECISOES-F1.md`.

**Pendências registradas (sem código nesta parte):**

- **`--postgres`/CA13:** a consulta JPQL (`locate`, cursor), o histórico em `jsonb` e o lote só ficam provados no
  PostgreSQL 17 real (`bash scripts/verify-premium.sh --postgres`, job `web-postgres`); o teste PG está escrito e
  é **condição de merge**.
- **Clientes:** `F1-T06-web` **concluída** em 2026-11-30 (a tela usa `/consulta`, filtros, "carregar mais",
  lote, histórico e URL); `F1-T06-mobile` implementa o mesmo contrato. A rota legada continua só para o app até a
  migração; **acima de 1.000 lançamentos ela responde 422** `CONSULTA_MUITO_AMPLA` (não há plano B antes da
  migração).
- **Remoção da rota legada:** quando Web/Mobile migrarem, remover `GET /api/financas/lancamentos` (array) em
  tarefa de limpeza/F1-T10, junto do teto, do header `Deprecation` e do teste de 1.000. Hoje ela é compatibilidade
  explícita e ignora qualquer query.
- **N+1 do lote (F1-T08):** a validação carrega um lançamento por item (até 100 SELECTs por lote). Aceitável no
  volume pessoal; na F1-T08 avaliar `findByIdInAndEspacoId(ids, espacoId)` (uma consulta + mapa por id) quando o
  dashboard medir o p95.
- **Aceitos na revisão da F1-T06-api:** busca textual é full scan do espaço sem rate limit de leitura (risco
  documentado; medir na F1-T08/F1-T10); o cursor é forjável mas só devolve o próprio espaço (sem vazamento) e os
  ids globais do histórico devem ser revistos na F4 (espaço compartilhado); o XFF herdado segue o R5 (F1-T10);
  `--postgres`/CA13 é condição de merge no CI.
- **Busca sem índice de texto:** full scan do espaço por página; sem *fold* de acento. Medir com volume na
  F1-T08/F1-T10 e decidir `pg_trgm`/`unaccent` em migration própria se necessário.
- **Filtro por `pagoEm`:** fora desta tarefa; período é a competência (`data`). Um filtro por data de pagamento
  exige decisão de UX e índice próprio.
- **W12 (chave de idempotência em memória):** a API não muda a criação; no web a decisão é **manter em memória**
  (D202), porque o W4 proíbe dado financeiro em storage. O mobile e a F1-T10 avaliam a própria política.
- **Ids globais do histórico (F4):** o diálogo mostra `Você`/`Usuário #id`/"Autor não disponível"; a F4 (espaço
  compartilhado) revisa a numeração/escopo e passa a exibir nome/apelido do autor, sem mudar o contrato agora
  (R20/D213).
- **Rate limit da ação em lote:** a cota é consumida por item; o contador continua em memória/por instância (R6).
  Um lote de 100 itens com cota de 60 é recusado antes do efeito.

## 12. Entrega da parte `-api` (F1-T06-api)

- **Consulta:** `GET /api/financas/lancamentos/consulta` com cursor keyset (`data`, `id`), `limite` 50/100,
  filtros de período/conta/categoria (raiz inclui filhas)/status/tipo/texto e resposta
  `{itens, proximoCursor, temMais}`; sem `COUNT`, sem `espacoId` e sem carregar o espaço inteiro.
- **Histórico:** `GET /api/financas/lancamentos/{id}/historico` lê `auditoria_financeira` via `JdbcTemplate`, em
  `id desc`, com cursor/limite, `antes`/`depois` em JSON e **sem IP/UA**; 404 para lançamento alheio e **400 de
  `limite`/`cursor` antes do 404**.
- **Lote:** `POST /api/financas/lancamentos/acoes-em-lote` atômico (marcar pago/pendente, mudar categoria,
  excluir), `versao` por item, recusa de transferência em par, trilha por item e 429 com `Retry-After` quando a
  cota por item não cobre o lote; item nulo/lista inválida → 400 `DADOS_INVALIDOS` (`errors[itens[i]]`) e regra de
  campo do serviço → 400 `VALOR_INVALIDO`.
- **Compatibilidade:** `GET /api/financas/lancamentos` continua array, limitado a 1.000 (422
  `CONSULTA_MUITO_AMPLA` acima), com `Deprecation: true` e query ignorada; será removido quando Web/Mobile
  migrarem (F1-T10).
- **Sem migration/entidade/dependência:** a V011/V012 e seus índices cobrem a consulta; a busca textual é
  full scan do espaço (documentada). Nenhum arquivo de Tarefas/Admin.
- **Testes:** `LancamentosConsultaApiTests`, `LancamentosLoteApiTests`, `CursorLancamentosTests`,
  `LimiteEscritasFinancasTests` (n créditos), `LancamentosFinanceirosFlagDesligadaTests` (rotas novas),
  `LancamentosLoteCotaApiTests`, `LancamentosLoteConcorrenciaTests` (corrida do `@Version`),
  `LancamentoFinanceiroLoteServiceTests` (defesa do serviço), `PostgresIntegrationTests` (consulta/histórico/lote
  no PG) e `ErrosFinancasDominioTests` (códigos novos).
- **Execução (2026-11-30):** gate `bash scripts/verify-premium.sh --backend` **verde com 501 testes H2**
  (472 + 29 novos: 23 da entrega + 6 da revisão), 0 falhas/erros/skips; o **gate completo**
  (`bash scripts/verify-premium.sh`) também ficou verde (backend 501 H2 + frontend/Admin; Karma inalterado em 334).
  `--postgres` **pendente de CI/Docker** (Ryuk/Colima): o cenário PG está escrito e é condição de merge.
- **Nenhum teste enfraquecido:** os testes da F1-T03/F1-T04/F1-T05 continuam verdes; a rota legada segue devolvendo
  o array (até 1.000) e os cenários de flag/415/rate limit existentes foram ampliados para as rotas novas.

## 13. Entrega da parte `-web` (F1-T06-web)

- **Consulta na tela:** `/financas/lancamentos` passou a carregar `GET /api/financas/lancamentos/consulta` com
  `limite=50`, cursor keyset e os filtros aplicados; a rota legada não é mais chamada pelo web. "Carregar mais"
  envia o `proximoCursor` como veio e anexa sem repetir id; qualquer escrita recarrega a primeira página sem cursor
  (D193/D197).
- **Filtros:** barra de período (`de`/`ate`), conta, categoria, status, tipo e texto; aplicação explícita com
  validação local espelhando a borda (data, `de <= ate`, `texto` até 100) e erros por campo do Problem Details. A
  busca é NFC/`strip` no cliente e a API continua sendo a autoridade; não há *fold* de acento (a dica da tela
  avisa).
- **URL:** só os filtros estruturados (`de`, `ate`, `contaId`, `categoriaId`, `status`, `tipo`) são persistidos,
  com os mesmos nomes da API. O `texto` fica em memória (D196/W4): descrição/observação não vai para histórico do
  navegador, bookmarks ou links compartilhados. **A consulta à API ainda usa `?texto=` e o Nginx pode registrá-la
  no access log — risco aceito R21, dono infraestrutura/F1-T10 (`log_format` sem query ou busca por POST); o
  contrato não mudou nesta tarefa (D204).** Valores inválidos da URL são ignorados, `de > ate` descarta o período,
  a abertura normaliza a URL uma vez com `replaceUrl` (removendo inválidos/`texto`) e o voltar/avançar do navegador
  aplica a URL preservando o texto em memória, sem recarregar duas vezes no eco da própria navegação. Um 404 com
  `contaId`/`categoriaId` do link descarta o recorte, recarrega uma vez e avisa qual filtro veio da URL (D206/D207).
- **Ações em lote:** checkbox por lançamento simples (transferência não entra; par parcial permanece visível com
  aviso, D134/D198), "Selecionar todos" com teto de 100, "Marcar pago" com data, "Marcar pendente", "Mudar
  categoria" (só com uma natureza na seleção, categorias ativas) e "Excluir selecionados" com confirmação. O
  corpo envia `{acao, pagoEm?/categoriaId?, itens:[{id, versao}]}` sem `Idempotency-Key` (D189) e o sucesso mostra
  `afetados`, limpa a seleção, recarrega e devolve o foco ao título.
- **Erros do lote:** 409/404 limpam a seleção e recarregam preservando a mensagem; 429 mantém a seleção e mostra os
  segundos do `Retry-After`; 422 de natureza/categoria marca `categoriaId` e foca o select; 400/5xx usam o aviso
  focável. Nenhum item é reaplicado com versão velha (D199/D200).
- **Histórico:** botão por lançamento e por transferência (abre a perna de saída e permite trocar quando as duas
  estão carregadas); a perna sem `grupoId` fica com o botão desabilitado e nome acessível próprio (D208). Diálogo
  `role="dialog"`/`aria-modal` com título focável, `Escape`, trap de Tab (título e foco externo contam como antes
  do primeiro), retorno de foco ao gatilho, `antes`/`depois` dos campos conhecidos, autor ("Você"/`Usuário #id`/
  "Autor não disponível") e `ocorridoEm` no fuso do aparelho; `ip`/`user_agent`/campos desconhecidos do JSON nunca
  são renderizados. A paginação usa o cursor do histórico e a leitura não grava trilha (D201).
- **Sem backend/migration/dependência:** nenhuma rota, DTO, tabela ou biblioteca nova. `listar()` saiu do serviço
  do web (a rota legada continua na API para o app até a F1-T10, D202). Nenhum arquivo de Tarefas/Admin/shell.
- **Testes (2026-11-30):** **365 Karma verdes** (334 + 31) na entrega: 15 do componente (URL/voltar-avançar,
  aplicar/limpar filtros, período inválido, cursor/dedupe, vazio de filtro, seleção/teto, marcar pago, naturezas
  mistas, 422, 409 × 429, exclusão em lote, histórico com PII ignorada/Escape/cursor, perna de transferência), 3 do
  `LancamentoFinanceiroService` (consulta/histórico/lote), 6 do domínio de filtros, 5 do domínio de histórico, 2 de
  `formatarDataHoraApi` e a migração dos testes de `listar` para `consultar` sem perda de asserção. A **rodada 1 da
  revisão** acrescentou 11 e fechou em **376 Karma verdes** (365 + 11: trap de Tab/título, texto preservado no
  back/forward, URL canônica e inválida, 404 de filtro morto, histórico sem grupo, `errors[categoriaId]` no 409,
  `Retry-After` limitado e 401 na lista/histórico). Nenhum teste existente enfraquecido; W4 (sem storage) continua
  provado.
- **Execução (2026-11-30):** gate completo `bash scripts/verify-premium.sh` verde (backend 501 H2 + `package` +
  `tsc`/build Angular + Karma 365); `--postgres` não se aplica (sem backend/banco). Build mantém o WARNING de
  budget já conhecido.
