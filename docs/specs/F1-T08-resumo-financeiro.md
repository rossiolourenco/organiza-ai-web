# Spec F1-T08: Resumo financeiro (dashboard)

> Modelo `docs/specs/_TEMPLATE.md`, no nível das specs `F1-T05-saldos.md` e
> `F1-T06-lista-de-lancamentos.md`.

- **Status:** Aprovada (modo autônomo, 2026-11-30) · partes `-api` e `-web` concluídas em 2026-11-30
  (entregas na §12 e na §13); `-mobile` pendente
- **Data:** 2026-11-30 · **Responsável:** dono do produto (aprovada pelo executor no modo autônomo)
- **Tarefa:** F1-T08 · **Fase:** 1 · **Prioridade:** P0 · **Release:** 4.0
- **Requisitos:** RF-060 (consome RF-012) · **Regras:** RN-001, RN-005, RN-010, RN-011, RN-012,
  RN-014, RN-015, RN-020..022, RN-060 (analogia do agrupamento), RN-070, RN-080 · **ADRs:** 0002,
  0003, 0004, 0005, 0006, 0007, 0011
- **Sub-tarefas:** `F1-T08-api` (organiza-ai-web, **concluída**) · `F1-T08-web` (organiza-ai-web,
  **concluída**) · `F1-T08-mobile` (organiza-ai, pendente)
- **Depende de:** F1-T01 (contas/saldo inicial), F1-T02 (categorias em dois níveis), F1-T03
  (lançamentos pagos/pendentes), F1-T04 (transferências sem receita/despesa), F1-T05 (saldos e
  `Clock` do fuso), F1-T06 (consulta/serviço de lançamentos), F1-T07 (ajuste fora de receita/despesa)

## 1. Problema e objetivo

O módulo já tem conta, categoria, lançamento, transferência, saldo e ajuste, mas nenhuma rota
entrega a **visão do mês** que a RF-060 pede: saldo total, receitas × despesas do mês, saldo
previsto do fim do mês, despesas por categoria e próximas contas. Hoje cada cliente teria que
chamar `/saldos`, `/lancamentos/consulta` e `/categorias` e **somar no cliente** — proibido pelo
ADR-0003 (cálculo financeiro só no backend) e pela skill `organiza-financas-dominio`.

**Objetivo:** entregar `GET /api/financas/resumo`, somente leitura, que devolve todos os números do
dashboard **prontos**, em centavos + moeda, calculados no backend: o saldo realizado de hoje das
contas ativas e o das arquivadas em bloco separado (RN-015), o previsto do fim do mês ancorado no
realizado de hoje (RN-011), as receitas e despesas do mês por competência (RN-001/RN-022), o
resultado do mês (receitas − despesas, fórmula no `financas.dominio`), as despesas do mês por
categoria raiz (RN-060/RN-070) e as próximas contas pendentes (limite 10). Reaproveita
`SaldoFinanceiroService`/`CalculadoraSaldo`/`SinalLancamento` (F1-T05), o `Clock`/fuso do espaço
(RN-080) e as consultas de lançamentos (F1-T06), **sem migration, entidade, índice ou dependência
nova** e sem mudar o contrato de `/saldos`.

## 2. Usuários e cenários

- **Pessoa:** "abri Finanças e já vejo quanto tenho hoje, quanto entrou e saiu neste mês, quanto vou
  ter no fim do mês, onde gastei mais e o que vence nos próximos dias" — uma única chamada.
- **Pessoa com conta antiga arquivada:** "meu total considera as contas ativas; o dinheiro que ficou
  na conta arquivada aparece à parte, não misturado ao total" (RN-015).
- **Pessoa com transferência entre conta ativa e arquivada:** "o valor saiu da ativa e está na
  arquivada; o dashboard mostra o total das ativas e o bloco das arquivadas, sem inventar uma soma
  no cliente" (decisão de produto desta tarefa, D243).
- **Pessoa com lançamentos pendentes:** "as próximas contas mostram só o que ainda não foi pago e
  vence a partir de hoje; o que venceu antes continua no previsto, e a tela de contas a pagar com
  lembretes é a F2-T09".
- **Dono do produto/operação:** "uma leitura só, sem efeito, sem migration; os índices da V011
  atendem as agregações e o p95 com 10 mil lançamentos é medido na F1-T10 (RNF-02)".
- **Segurança/LGPD:** "o espaço vem da sessão; nenhum id de espaço/usuário no request; RLS é a
  segunda camada; nenhum valor financeiro vai para log e nenhum dado é gravado".
- **Desenvolvedor (`-web`/`-mobile`):** "o contrato entrega `hoje`/`mesInicio`/`mesFim` prontos; o
  cliente só formata centavos e datas e nunca soma/arredonda".

## 3. Requisitos funcionais

| ID | Requisito | Prioridade |
|---|---|---|
| RF-060.1 | `GET /api/financas/resumo` devolve, numa resposta, todos os blocos do dashboard; somente leitura, sem query nem corpo | Must |
| RF-060.2 | `saldoTotalCentavos` = realizado hoje das **contas ativas** (RN-010/RN-015), idêntico ao total padrão de `GET /api/financas/saldos` | Must |
| RF-060.3 | `saldoArquivadasCentavos` = realizado hoje das **contas arquivadas**, em bloco separado e fora do total (RN-015) | Must |
| RF-060.4 | `saldoPrevistoFimMesCentavos` = previsto no fim do mês civil do `hoje` para as contas ativas (RN-011) | Must |
| RF-060.5 | `receitasMesCentavos`/`despesasMesCentavos` = soma por competência (`data`) no mês do `hoje`, pagas **e** pendentes, só `RECEITA`/`DESPESA` (transferência e ajuste fora — RN-022/RN-012) | Must |
| RF-060.6 | `resultadoMesCentavos` = receitas − despesas, calculado no backend/domínio, sem soma no cliente | Must |
| RF-060.7 | `despesasPorCategoria[]` = despesas do mês agrupadas pela **categoria raiz** (raiz + filhas, RN-060/RN-070), com `categoriaId`, `nome`, `cor` e `centavos`; a soma bate com `despesasMesCentavos` | Must |
| RF-060.8 | `proximasContas[]` = lançamentos **pendentes** de receita/despesa com `data >= hoje`, em `data asc, id asc`, no máximo **10**; transferências e ajustes ficam fora | Must |
| RF-060.9 | `hoje`, `mesInicio` e `mesFim` vêm do servidor no fuso do espaço (RN-080); o cliente não calcula data | Must |
| RF-060.10 | Flag desligada → mesmo 404 de rota inexistente; sem token → 401; nenhuma escrita financeira/trilha/chave nem consumo do rate limit de escritas (o primeiro GET cria o espaço pessoal/categorias padrão — bootstrap herdado de `/espaco` e `/saldos`; com a flag desligada nada é criado) | Must |
| RF-060.11 | Nenhuma rota/tela de Tarefas/Admin/núcleo muda; `/api/financas/saldos` mantém o contrato da F1-T05; sem dependência nova | Must |
| RF-060.12 | Erro de dado gravado (moeda, agregado, categoria desaparecida, estouro) vira 500 genérico com correlação, nunca 4xx de entrada | Must |

## 4. Regras de negócio

- **RN-010/RN-014 via F1-T05:** `saldoTotalCentavos` é o realizado de **hoje** (saldo inicial + entradas
  pagas com `pagoEm ≤ hoje` − saídas pagas), com a âncora dupla do realizado (competência e `pagoEm` a
  partir de `data_saldo_inicial`). O dashboard **reusa** `SaldoFinanceiroService.calcular`; não repete a
  fórmula numa consulta nova.
- **RN-011:** `saldoPrevistoFimMesCentavos` = realizado de **hoje** + entradas pendentes com `data ≤ fim
  do mês` − saídas pendentes com `data ≤ fim do mês`. Pendente atrasada (data no passado, não paga)
  entra; lançamento **pago** com `pagoEm` no futuro não entra (o previsto projeta só pendentes), como
  na F1-T05. O `hoje` e o fim do mês são do fuso do espaço (RN-080).
- **RN-015:** o padrão do dashboard é o **total das contas ativas**; as arquivadas continuam com saldo
  calculável e aparecem em `saldoArquivadasCentavos` (realizado de hoje), **fora** do total. O
  contrato de `/saldos` não muda: continua somando exatamente as contas devolvidas (D153).
  - **Borda herdada (D164):** uma transferência com uma perna em conta arquivada entra só pela perna
    ativa no `saldoTotalCentavos`; a perna arquivada aparece em `saldoArquivadasCentavos`. A soma dos
    dois blocos não é calculada no dashboard nem no cliente; cada bloco é um número do servidor. A
    opção "total de todas as contas" e a "exclusão do par inteiro" foram descartadas (D243) para não
    mudar a semântica da RN-015 nem contradizer o saldo real de cada conta.
- **RN-001/RN-005:** todos os valores são `long` de centavos na moeda do espaço (uma moeda por espaço
  até a F4-T03), somados com `Dinheiro` (`Math.addExact`); estouro de valor gravado vira 500 (D165),
  nunca um número errado. O topo da resposta tem a `moeda` que vale para todos os valores.
- **RN-012/RN-022:** receitas × despesas e o agrupamento por categoria consideram **somente** `RECEITA`
  e `DESPESA`; transferência não é receita/despesa e ajuste é correção de saldo, então os dois ficam
  fora dos fluxos e das categorias (mas continuam no saldo, via F1-T05/F1-T07).
- **RN-060/RN-070 (analogia):** "despesas por categoria" soma a categoria **e suas subcategorias**
  (máximo dois níveis) e a apresenta na raiz; a categoria raiz leva o nome/cor dela. Uma despesa numa
  filha entra no total da raiz; a soma de todas as linhas é exatamente `despesasMesCentavos`.
- **Competência × caixa:** o mês do dashboard é o **mês civil** do `hoje` (primeiro ao último dia).
  Receitas/despesas e categorias usam a **competência** (`data`), pagas e pendentes; o `pagoEm` não
  define o mês. O mês financeiro de `espacos.dia_inicio_mes`/RN-061 é do orçamento (F2-T07) e não muda
  este contrato.
- **Contas arquivadas nos fluxos:** a RN-015 exclui a arquivada do **saldo total**, não dos fluxos do
  mês; um lançamento de conta arquivada continua sendo receita/despesa do espaço e entra no mês e nas
  categorias. A mesma regra vale para lançamento anterior à `data_saldo_inicial` da conta: a RN-014 é
  regra de **saldo**, não de competência; o lançamento entra no fluxo do mês (e continua fora do saldo).
- **Próximas contas:** "conta" aqui é **lançamento pendente futuro** (`pagoEm` nulo e `data >= hoje`),
  de receita ou despesa, em ordem de vencimento e limitado a 10. Vencido e ainda pendente **não** é
  "próxima" (entra no previsto); contas a pagar/receber com lembretes, recorrência e notificação são a
  **F2-T09** — o dashboard não cria entidade nem agenda nada.
- **Leitura pura:** sem `Idempotency-Key`, `Location`, trilha, `versao` ou lock; o `GET` não consome o
  rate limit de escritas (DD-02). Nenhuma linha financeira é gravada e nenhuma trilha é criada. O
  **primeiro** GET do usuário executa o bootstrap do espaço (espaço pessoal + categorias padrão) via
  `EspacoPessoalService.garantirPessoal`, herdado de `/espaco`, `/saldos` e das demais rotas do módulo;
  com a flag desligada o guard responde 404 antes do controller e nada é criado.

## 5. Fora de escopo

- Contas a pagar/receber, lembretes e notificações (F2-T09); recorrência/parcelamento (F2); cartão e
  fatura (F2); orçamentos/metas/alertas (F2-T07/T08); fluxo de caixa projetado de 3/6/12 meses
  (F2-T10); relatórios e evolução/patrimônio (F3); exportação/importação (F3); multi-moeda (F4-T03);
  resumo integrado no Início (F4-T06).
- Escolha de data/período no dashboard: esta rota é o **hoje** do espaço; relatórios por período são
  F3.
- Telas: `-web` e `-mobile` consomem este contrato nas sub-tarefas próprias (formatação centavos/data,
  sem somar).
- Migration, tabela, view materializada, índice ou cache novo: as consultas usam `contas_financeiras`,
  `categorias_financeiras` e `lancamentos` com os índices da V009/V010/V011. Medição de p95 com 10 mil
  lançamentos e eventual consulta única por `join` ficam com a **F1-T10** (RNF-02/D155).
- Otimização do N+1 do lote da F1-T06 (`findByIdInAndEspacoId`): o dashboard não usa o lote; a dívida
  continua com a F1-T10 (D195).
- Snapshot único sob escrita concorrente (`REPEATABLE READ`): a leitura segue `READ COMMITTED` como o
  resto do módulo; cada número é consistente e o cliente recarrega. Se o produto exigir foto única,
  avaliar na F1-T10 (D155).

## 6. Critérios de aceite

- [ ] **CA1** — Espaço sem conta: 200 com `hoje`/`mesInicio`/`mesFim` do relógio fixo, `moeda=BRL`,
  todos os totais zero, `despesasPorCategoria=[]` e `proximasContas=[]`.
- [ ] **CA2** — Saldos: conta ativa com saldo inicial e movimentos pagos/pendentes; `saldoTotalCentavos`
  = realizado de hoje (RN-010) e igual ao `totalRealizadoCentavos` padrão de `/saldos`;
  `saldoPrevistoFimMesCentavos` = realizado de hoje + pendentes até o fim do mês (RN-011); pendente
  depois do fim do mês e pago com `pagoEm` futuro ficam fora do previsto.
- [ ] **CA3** — Arquivadas/transferência: arquivada fora de `saldoTotalCentavos` e presente em
  `saldoArquivadasCentavos`; transferência ativa→arquivada reduz o total ativo pelo valor da perna e
  aumenta o bloco das arquivadas, sem mudar `/saldos`; transferência entre duas ativas não muda o
  total (RN-012/RN-015/D243).
- [ ] **CA4** — Fluxos: receitas/despesas do mês por competência incluem pagas e pendentes, excluem
  mês anterior/seguinte, transferência e ajuste; `resultadoMesCentavos = receitas − despesas`
  (inclusive negativo).
- [ ] **CA5** — Categorias: despesa em raiz e em filha somam na raiz; outra raiz aparece separada;
  categorias sem despesa no mês não aparecem; `Σ despesasPorCategoria = despesasMesCentavos`; ordem
  por valor desc.
- [ ] **CA6** — Próximas: pendente de hoje/amanhã/mês seguinte aparece em `data asc`; pendente
  passada, transferência pendente e ajuste pendente não aparecem; receita pendente aparece com
  `tipo=RECEITA`; 12 pendentes devolvem só 10.
- [ ] **CA-limite** — Saldo inicial negativo; R$ 0,01; centavos ímpares exatos; mês com 30/31 dias;
  29/02 em ano bissexto no `mesFim` (teste de serviço com relógio fixo); virada de ano; mês em que
  `hoje` é o último dia (reaproveita o cálculo de saldo, uma chamada); espaço sem despesa.
- [ ] **CA-isolamento** — Conta/lançamento/categoria de outro espaço não entram em nenhum total,
  categoria ou próxima conta (filtro por `espaco_id` e RLS).
- [ ] **CA-flag** — Flag desligada → `GET /api/financas/resumo` responde o mesmo 404 de rota
  inexistente, sem criar espaço; sem token → 401.
- [ ] **CA-contrato** — JSON com `hoje`, `mesInicio`, `mesFim`, `moeda`, os centavos inteiros, datas
  ISO e as duas listas; sem `espacoId`/dono/IP/UA; `Content-Type: application/json` no sucesso e
  `application/problem+json` no erro; sem `versao`/`Location`/trilha.
- [ ] **CA-performance** — O serviço chama o cálculo de saldos **duas** vezes (hoje e fim do mês) e
  cada agregação **uma**; quando o fim do mês é o próprio hoje, uma chamada; nenhuma consulta carrega
  lançamentos além das até 10 próximas contas; depois das três consultas de lançamento lê categorias e
  contas do espaço (uma consulta cada) para resolver nomes e agrupamento.
- [ ] **CA-postgres** — Fluxo completo e isolamento no PostgreSQL 17 com `ddl-auto=validate`, e a
  agregação do resumo filtrada pela RLS com o role `organiza_ai_app`; **condição de merge no CI**
  (`web-postgres`) se o ambiente local não tiver Docker.
- [ ] **CA-tarefas** — Suíte existente (Tarefas/Admin/Conta/Módulos/Contas/Categorias/Lançamentos/
  Transferências/Saldos/Ajustes/Cota/Idempotência) verde; nenhum teste enfraquecido.

## 7. Requisitos não-funcionais

- **Segurança/permissões:** Bearer obrigatório (401 sem token), rota sob `/api/financas/**` e sob o
  guard da flag; `espaco_id`/`usuario_id` só da sessão; todas as consultas filtram o espaço e a RLS é a
  segunda camada; nenhum parâmetro de entrada (sem idor de espaço/data); `Cache-Control: no-store` já
  aplicado pelo `AutorizacaoFilter`. O primeiro GET cria o espaço pessoal/categorias padrão pelo
  bootstrap herdado (`EspacoPessoalService.garantirPessoal`), sem escrita financeira/trilha; com a flag
  desligada o guard responde 404 e nada é criado.
- **Dados pessoais e retenção:** o resumo expõe só valores agregados do próprio espaço e até 10
  lançamentos pendentes (descrição/categoria/conta) que o usuário já vê na lista; nenhuma PII nova;
  nenhum valor/descrição em log; nada é persistido ou copiado para storage.
- **Performance:** custo estimado = 2 chamadas ao cálculo de saldos (hoje e fim do mês) com **2–3
  consultas agregadas por conta** (F1-T05/D155) + 3 agregações fixas (receitas/despesas, despesas por
  categoria, próximas) + 1 leitura de categorias + 1 leitura de contas, **as duas últimas depois das
  três consultas de lançamento** (a leitura de contas fornece só os nomes; os totais continuam vindo de
  `hojeSaldos`); com `fimMes == hoje`, 1 chamada. Nenhuma consulta carrega lançamentos (exceto as ≤10
  próximas). Índices: `(espaco_id, data)` para o período e
  `(espaco_id, categoria_id, data)` para categorias (V011); `(espaco_id, conta_id, data)` para o saldo
  (V011). A medição de p95 com 10 mil lançamentos (RNF-02) e eventual consulta única/índice novo ficam
  com a **F1-T10**; não se inventa número agora.
- **Precisão no JSON:** os centavos vão como inteiro; acima de `2^53-1` o JavaScript perde precisão ao
  ler (D165). O backend soma exato e falha alto em estouro de `long`, mas o teto/representação dos
  clientes continua com a **F1-T10/owner**, como na F1-T05.
- **Consistência:** `READ COMMITTED` como o resto do módulo; cada número é consistente, mas uma
  escrita concorrente entre as consultas pode deixar o conjunto levemente heterogêneo; o cliente
  recarrega. Os mapas de conta/categoria são lidos **depois** das três consultas de lançamento, então
  um lançamento criado por outra requisição entre elas encontra a conta/categoria já existente (as FKs
  `RESTRICT` impedem removê-las em uso) e o resumo resolve os nomes em vez de falhar com 500. Foto única
  (`REPEATABLE READ`) fica registrada para a F1-T10 (D155).
- **Compatibilidade:** rota **aditiva**, sem alterar `/saldos`, `/lancamentos`, `/contas`,
  `/categorias`, `/transferencias` ou `/ajustes`; Tarefas/Admin/núcleo intactos; sem dependência nova.
- **Observabilidade:** 4xx não é erro interno; dado corrompido/estouro vira 500 `ERRO_INTERNO` com
  `correlationId` e log sem valores; a guarda `LogFinanceiroGuardaTests` continua verde.

## 8. Contrato da API

### 8.1 Rotas

| Método | Rota | Request | Response | Erros (`code`, status) |
|---|---|---|---|---|
| GET | `/api/financas/resumo` | — (sem query e sem corpo) | 200 `ResumoFinanceiroResponse` | 401 `NAO_AUTENTICADO` · 404 `NAO_ENCONTRADO` (flag desligada) · 500 `ERRO_INTERNO` (dado gravado/estouro) |

Sem `POST/PUT/DELETE`: a rota é somente leitura. `Content-Type: application/json` no sucesso;
erros `application/problem+json`. Nenhum id de espaço/usuário/data vem do cliente.

```json
// GET /api/financas/resumo  (Bearer; hoje = 2026-11-29 no fuso do espaço)
{
  "hoje": "2026-11-29",
  "mesInicio": "2026-11-01",
  "mesFim": "2026-11-30",
  "moeda": "BRL",
  "saldoTotalCentavos": 120000,
  "saldoArquivadasCentavos": 21000,
  "saldoPrevistoFimMesCentavos": 115000,
  "receitasMesCentavos": 30000,
  "despesasMesCentavos": 15000,
  "resultadoMesCentavos": 15000,
  "despesasPorCategoria": [
    { "categoriaId": 7, "nome": "Moradia", "cor": "#AABBCC", "centavos": 10000 },
    { "categoriaId": 9, "nome": "Alimentação", "cor": "#112233", "centavos": 5000 }
  ],
  "proximasContas": [
    {
      "id": 91, "tipo": "DESPESA", "descricao": "Aluguel", "valorCentavos": 5000,
      "moeda": "BRL", "data": "2026-11-30", "contaId": 12, "contaNome": "Corrente",
      "categoriaId": 8, "categoriaNome": "Aluguel"
    }
  ]
}
```

```json
// 404 — flag desligada (mesmo corpo de rota inexistente)
{
  "type": "about:blank", "title": "Recurso não encontrado", "status": 404,
  "detail": "Recurso não encontrado.", "code": "NAO_ENCONTRADO",
  "instance": "/api/financas/resumo",
  "message": "Recurso não encontrado."
}
```

### 8.2 Decisões de contrato

- **Uma rota, sem parâmetros:** o dashboard é sempre o "hoje" do espaço (RN-080), como um resumo;
  escolher data/período é relatório (F3). O cliente não envia espaço, usuário nem data.
- **Mês civil do `hoje`:** `mesInicio` = primeiro dia e `mesFim` = último dia do mês do `hoje`; o
  `hoje` vem no fuso do espaço. `espacos.dia_inicio_mes`/RN-061 (mês financeiro do orçamento) não é
  aplicado aqui (F2-T07).
- **Totais:** `saldoTotalCentavos` é o total padrão de `/saldos` (contas ativas, RN-015) e
  `saldoArquivadasCentavos` é o realizado das arquivadas em bloco separado. O cliente exibe os dois
  como vieram; **não soma** (RN-001/ADR-0003).
- **Previsto:** ancorado no realizado de hoje (RN-011), no fim do mês, só contas ativas; pendente
  depois do fim do mês, pago futuro e arquivadas fora.
- **Fluxos:** `receitasMesCentavos`/`despesasMesCentavos` são competência no mês, pagas e pendentes,
  só `RECEITA`/`DESPESA`; `resultadoMesCentavos` = receitas − despesas (pode ser negativo). O
  agrupamento por categoria usa a mesma competência/status e mostra a raiz (RN-060/RN-070).
- **Arquivadas e âncora nos fluxos:** o bloco de saldo das arquivadas é só o realizado de hoje; os
  fluxos do mês incluem lançamentos de contas arquivadas e anteriores à `data_saldo_inicial` (RN-014
  é regra de saldo, não de competência). As **próximas contas** também incluem pendentes de conta
  arquivada — a arquivada só sai do saldo/previsto; a obrigação pendente continua existindo. Registrado
  para os clientes não somarem os blocos.
- **Próximas contas:** `data >= hoje`, `pagoEm` nulo, só receita/despesa, `data asc, id asc`, máximo
  **10**; é uma lista de leitura, não o módulo da F2-T09. A `descricao` é a do lançamento; `contaNome`
  e `categoriaNome` vêm de uma leitura de categorias e uma de contas feitas **depois** das três
  consultas de lançamento (sem N+1) — a conta é lida por `findByEspacoIdOrderByNomeAsc` e os totais de
  saldo continuam vindo de `hojeSaldos`. Assim, um lançamento recém-criado por outra requisição
  encontra a conta/categoria já visível e não vira 500 por corrida benigna.
- **Moeda:** só no topo (`moeda`), porque há uma moeda por espaço até a F4-T03; todo campo
  `*Centavos` está nela. O item de próxima conta repete `moeda` porque é um lançamento do espaço, mas
  todos os valores são da mesma moeda.
- **Sem `versao`/`Location`/trilha:** leitura pura, sem escrita financeira nem trilha. O **primeiro**
  GET executa o bootstrap herdado do módulo (espaço pessoal + categorias padrão via
  `EspacoPessoalService.garantirPessoal`); com a flag desligada o guard responde 404 e nada é criado.
  Nomes em português sem acento (ADR-0004).
- **Erros:** não há entrada a validar nesta rota; moeda/agregado/categoria/estouro de dado gravado
  viram 500 genérico com correlação, sem detalhe interno (D160/D161/D165). As mensagens de falha citam
  no máximo o id da conta/categoria — nunca o valor em centavos (que iria ao log).

## 9. Impacto por camada

- **API (esta sub-tarefa):**
  - `financas.dominio.ResumoFinanceiro`: `resultadoDoMes(Dinheiro, Dinheiro)` e
    `agruparDespesasPorRaiz(List<CategoriaDaArvore>, Map<Long, Dinheiro>)` — Java puro, somas em
    `Dinheiro`, ordenação determinística e falha alta em árvore/dado incoerente.
  - `LancamentoFinanceiroRepository`: `somarPorTipoNoPeriodo`, `somarDespesasPorCategoriaNoPeriodo` e
    `proximasPendentes` (JPQL parametrizado, filtro por `espaco_id`, `Pageable` de 10).
  - `financas.service.ResumoFinanceiroService` (`@Transactional(readOnly = true)`, contexto de RLS):
    reusa `SaldoFinanceiroService.calcular(..., incluirArquivadas=true)` para `hoje` e `fimMes`
    (uma chamada quando `fimMes == hoje`), separa ativas/arquivadas, agrega fluxos/categorias/próximas
    e converte estouro em falha alta. Depois das três consultas de lançamento lê as categorias
    (`findByEspacoId`) e as contas (`findByEspacoIdOrderByNomeAsc`) para resolver nomes/agrupamento;
    `ResumoDoEspaco` interno e `ResumoFinanceiroResponseMapper`.
  - `financas.controller.ResumoFinanceiroController` (`GET /api/financas/resumo`) e DTOs
    `ResumoFinanceiroResponse`/`DespesaCategoriaResponse`/`ProximaContaResponse`.
  - **Sem migration**, entidade, dependência, trilha ou alteração de Tarefas/Admin/núcleo.
- **Web (`-web`, concluída em 2026-11-30):** tela de resumo em `/financas/resumo` consumindo a rota;
  só formatação (`R$ 1.234,56`, `dd/mm/aaaa`), sem somar; blocos de ativas/arquivadas e lista de
  próximas com link para a lista filtrada (F1-T06); entrada do módulo continua em `contas` (D27) e o
  resumo entra como primeiro item da sub-navegação `app-financas-nav` (D257). Detalhes na §13.
- **Mobile (`-mobile`, pendente):** idem no app, na aba Resumo.
- **Skills:** `ds-financial` + `organiza-financas-dominio`; `ds-code-java` + `organiza-financas-backend`;
  `ds-database`; `ds-testing`.
- **Threat model:** coberto pelo geral (F0-T09): leitura isolada por espaço/RLS, sem PII nova, sem
  escritas; as próximas contas expõem só o que a lista já expõe; nenhum valor em log.

## 10. Testes esperados

| Cenário | Camada | Tipo | Regra |
|---|---|---|---|
| Resultado = receitas − despesas, inclusive negativo/zero e estouro | Domínio | JUnit + propriedades | RN-001/ADR-0003 |
| Agrupamento por raiz (raiz + filhas), conservação da soma, ordem desc e dado incoerente | Domínio | JUnit + propriedades (200 casos) | RN-060/RN-070 |
| Duas chamadas de saldo (hoje/fim do mês), uma quando iguais; agregações uma vez cada; contas/categorias lidas depois das consultas | Serviço | unitário (Mockito/`InOrder`) | CA-performance/F1-T05 |
| Conta/categoria criada depois do cálculo de saldos resolve nas próximas sem 500 | Serviço | unitário (Mockito) | RF-060.8 |
| Fuso/mês civil do `hoje`, 29/02/2028, 31/12 e virada 31/12→01/01, arquivadas separadas | Serviço/API | unitário (`Clock`) + HTTP H2 | RN-080/RN-015 |
| Mensagem de agregado negativo não contém o valor em centavos | Domínio | JUnit | Segurança/log |
| Estouro de soma/categoria desaparecida/moeda corrompida → falha alta (500) | Serviço | unitário | D160/D165 |
| Contrato completo, totais e previsto, fluxos, categorias e próximas | API | JUnit HTTP H2 | RF-060/§8 |
| Arquivada e transferência com perna arquivada; total igual ao `/saldos` padrão | API | HTTP H2 | RN-015/D243 |
| Pendente atrasada/futura, pago futuro, mês anterior/seguinte, transferência/ajuste fora | API | HTTP H2 | RN-011/RN-012/RN-022 |
| Mês segue o `hoje` do servidor (relógio fixo) e datas ISO | API | HTTP H2 | RN-080/CA-contrato |
| Limite de 10 próximas em ordem, categorias sem despesa ausentes | API | HTTP H2 | RF-060.7/8 |
| Isolamento por código (espaço B não entra em nenhum bloco, inclusive nas próximas futuras) | API | HTTP H2 | ADR-0005 |
| Flag desligada → 404 idêntico; sem token → 401; sem espaço criado | API | HTTP H2 | ADR-0011 |
| Fluxo completo e isolamento no PostgreSQL 17 com `validate` | Banco | Testcontainers | CA-postgres |
| Agregação do resumo sob RLS com `organiza_ai_app` | Banco | Testcontainers | ADR-0006 |
| Suíte existente e guarda de log | Repo/API | JUnit/HTTP | CA-tarefas |

Execução em 2026-11-30: preenchida na §12 (API) e na §13 (web); `--postgres` fica como condição de merge no CI.

## 11. Questões em aberto

Nenhuma. As escolhas foram fechadas no modo autônomo (D243–D256 em `docs/auto/DECISOES-F1.md`):
escopo só `-api`; `GET /api/financas/resumo` sem parâmetros; total ativo + bloco de arquivadas
(RN-015/D243); previsto pelo F1-T05; fluxos por competência, pagos + pendentes, sem
transferência/ajuste; categorias pela raiz; próximas pendentes futuras, limite 10; sem migration/
índice/dependência; p95/N+1/snapshot com a F1-T10; `--postgres` como condição de merge no CI.

## 12. Entrega da parte `-api` (F1-T08-api, 2026-11-30)

### 12.1 O que foi entregue

- **Domínio (`financas.dominio`):** `ResumoFinanceiro` com `resultadoDoMes(receitas, despesas)` (RN-001/
  ADR-0003, inclusive negativo) e `agruparDespesasPorRaiz(arvore, porCategoria)` (RN-060/RN-070: raiz +
  filhas, nome/cor da raiz, ordem valor desc/id asc, soma conservada). Java puro, `Dinheiro` em todas as
  somas, sem `float`, estouro detectado e falha alta em árvore/dado incoerente.
- **Repositório:** `LancamentoFinanceiroRepository.somarPorTipoNoPeriodo` (receitas/despesas por
  competência), `somarDespesasPorCategoriaNoPeriodo` (despesas por categoria) e `proximasPendentes`
  (pendentes de receita/despesa com `data >= hoje`, `Pageable` de 10), todas JPQL parametrizadas, com
  `espaco_id` explícito e cobertas pelos índices da V011 (`(espaco_id, data)`,
  `(espaco_id, categoria_id, data)`, `(espaco_id, conta_id, data)`). Sem N+1 e sem carregar lançamentos
  além das próximas contas.
- **Serviço:** `ResumoFinanceiroService` (`@Transactional(readOnly = true)`, `ContextoEspacoRls`) reusa
  `SaldoFinanceiroService.calcular(..., incluirArquivadas=true)` sem data (hoje do fuso, RN-080) e no fim
  do mês (uma chamada quando `fimMes == hoje`); separa ativas (`saldoTotal`) e arquivadas
  (`saldoArquivadas`) — RN-015/D243 —, projeta `saldoPrevistoFimMes` só das ativas (RN-011), agrega os
  fluxos (só `RECEITA`/`DESPESA`, pagos + pendentes, sem transferência/ajuste — RN-022/RN-012) e só
  **depois das três consultas de lançamento** lê as categorias e as contas
  (`findByEspacoIdOrderByNomeAsc`) para o agrupamento e os nomes das próximas; os totais de saldo
  continuam vindo de `hojeSaldos`. Assim um lançamento criado por outra requisição entre as consultas
  encontra conta/categoria já existentes (FK `RESTRICT`) e não vira 500 por corrida benigna. Estouro de
  valor gravado vira `IllegalStateException` (500 com correlação; original suprimido — D160/D161/D165).
  `ResumoDoEspaco` interno + `ResumoFinanceiroResponseMapper`.
- **Borda:** `GET /api/financas/resumo` (somente leitura, sem query/corpo), DTOs
  `ResumoFinanceiroResponse`/`DespesaCategoriaResponse`/`ProximaContaResponse`; moeda no topo, datas ISO,
  centavos inteiros e nenhum `espacoId`/dono/`versao`/`Location`/trilha. Flag/Bearer/`no-store` já valem
  pelo guard e pelo filtro; o GET não consome o rate limit de escritas (DD-02). Nenhuma escrita
  financeira/trilha; o **primeiro** GET cria o espaço pessoal/categorias padrão pelo bootstrap herdado
  (`EspacoPessoalService.garantirPessoal`, como `/espaco` e `/saldos`), e com a flag desligada o guard
  responde 404 antes do controller sem criar nada.
- **Sem migration, entidade, índice ou dependência nova; nenhuma alteração em Tarefas/Admin/núcleo e
  nenhum efeito em `/saldos`.**

### 12.2 Critérios de aceite desta sub-tarefa

- [x] **CA1** — espaço vazio devolve 200 com `hoje=2026-11-29`, `mesInicio=2026-11-01`,
  `mesFim=2026-11-30`, `moeda=BRL`, totais zero e listas vazias; 401 sem token.
- [x] **CA2/CA6** — ativas no total, arquivadas no bloco separado, previsto do fim do mês ancorado no
  realizado de hoje; saldo total igual ao `totalRealizadoCentavos` padrão de `/saldos`; pendente depois
  do fim do mês e pago futuro fora do previsto.
- [x] **CA3 (D243)** — transferência ativa→arquivada reduz o total ativo pela perna `SAIDA` e aparece no
  bloco das arquivadas; `/saldos` sem e com `incluirArquivadas` mantém o contrato da F1-T05.
- [x] **CA4** — fluxos por competência incluem pagos e pendentes, excluem mês anterior/seguinte,
  transferência e ajuste; `resultadoMes = receitas − despesas` (inclusive negativo).
- [x] **CA5** — despesa em raiz e filha soma na raiz, outra raiz separada, categoria sem despesa
  ausente, `Σ despesasPorCategoria = despesasMes` e ordem por valor desc.
- [x] **CA6/RF-060.8** — próximas pendentes de hoje/amanhã/próximo mês em `data asc`, limite 10,
  receita inclusa; vencida, transferência e ajuste fora.
- [x] **CA-limite** — saldo inicial negativo, centavos ímpares, 1 centavo, 29/02/2028 e 31/12 no
  `mesFim`, virada de ano (31/12 e 01/01 em meses distintos), mês em que hoje é o último dia
  (reaproveita a chamada) e espaço sem despesa.
- [x] **CA-isolamento** — conta/lançamento/categoria de outro espaço não entram em nenhum bloco nem nas
  próximas contas, inclusive uma pendente futura (H2; cenário de RLS escrito para o PostgreSQL).
- [x] **CA-flag** — `GET`/`POST` em `/api/financas/resumo` com a flag desligada respondem o mesmo 404 de
  rota inexistente e não criam espaço.
- [x] **CA-contrato** — campos/datas/centavos do §8, sem `espacoId`/dono/`versao`; `Content-Type`
  `application/json` e `application/problem+json` no erro; leitura sem trilha.
- [x] **CA-performance** — duas chamadas ao cálculo de saldos (hoje/fim do mês) e uma de cada agregação;
  uma chamada quando o fim do mês é o próprio hoje; nenhuma consulta carrega lançamentos além de 10.
- [ ] **CA-postgres** — cenários escritos (`resumoFinanceiroNoPostgreSQL` e `resumoAgregadosPorEspaco`),
  **ignorados no ambiente** (Ryuk/Colima); **condição de merge no CI** (`web-postgres`).
- [x] **CA-tarefas** — suíte existente verde; nenhum teste enfraquecido ou alterado para baixo.

### 12.3 Execução real (2026-11-30)

- `bash scripts/verify-premium.sh --backend` **verde** (`OK: backend compilado e testado`), com
  `package` OK. Suíte H2: **557 testes, 0 falhas, 0 erros, 0 ignorados** (531 anteriores + 26 novos:
  6 `ResumoFinanceiroTests` + 3 `ResumoFinanceiroPropriedadesTests` + 7
  `ResumoFinanceiroServiceTests` + 9 `ResumoFinanceiroApiTests` + 1
  `SaldosFinanceirosFlagDesligadaTests`).
- `bash scripts/verify-premium.sh --postgres` executou **45 testes PostgreSQL** (43 anteriores + 2
  novos: `resumoFinanceiroNoPostgreSQL` e `resumoAgregadosPorEspaco`) e todos ficaram **ignorados** pelo
  ambiente: o Ryuk não sobe no Colima (`error while creating mount source path
  '/Users/.../.colima/default/docker.sock': operation not supported`), então o gate falha no check
  `skipped="0"`. **Condição de merge:** rodar no CI (`job web-postgres`), como nas tarefas anteriores.
- `bash scripts/verify-premium.sh` **completo verde** (`OK: gate Web/Admin concluído (full)`): backend
  **557 H2** + `package` + `tsc`/build Angular + Karma (**397**, nenhum arquivo de frontend alterado).
- **Rodada 1 de correções (revisão, 2026-11-30):** backend **559 H2** (557 + 1 de serviço para a corrida
  benigna + 1 de domínio para a mensagem de log), 0 falhas/erros/skips; frontend inalterado (397 Karma).
  O cenário `resumoFinanceiroNoPostgreSQL` teve a aritmética corrigida para 31500/22500 e os demais
  números conferidos contra o fixture (saldo 129000, arquivadas 500, previsto 122000, despesas e
  categorias 9000, próximas 3 em ordem). `--postgres` continua **condição de merge no CI**
  (`web-postgres`): os 45 testes PostgreSQL seguem ignorados no ambiente (Ryuk/Colima).
- Gate completo e veredito dos revisores: ver §12.7 e §12.6.

### 12.4 Decisões da parte

`docs/auto/DECISOES-F1.md` D243–D256: total ativo + arquivadas em bloco separado (D243); rota sem
parâmetros e mês civil (D244); fluxos por competência/pagos + pendentes/só receita-despesa e resultado
no domínio (D245); categorias pela raiz (D246); próximas pendentes futuras, limite 10, sem F2-T09
(D247); reuso das duas chamadas de saldo e custo registrado (D248); N+1 do lote fora do escopo (D249);
propriedades de 200 casos (D250); DTO/mapper/moeda no topo (D251); dado gravado/estouro em 500 (D252);
sem migration/índice/dependência/ADR e threat model R22 (D253); evidência/testes e gate (D254);
pendências/handoff (D255); mapas de conta/categoria depois das consultas de lançamento (D256).

### 12.5 Pendências desta parte

- **`-web` e `-mobile`:** pendentes; esta §8 é o contrato (o cliente só formata centavos/datas e não
  soma os blocos de saldo).
- **`--postgres`/CA-postgres:** condição de merge no CI (`web-postgres`); não executado aqui (Ryuk/
  Colima). Os dois cenários novos estão escritos.
- **Performance/RNF-02:** p95 com 10 mil lançamentos, consulta única por `join`, índice novo e foto
  `REPEATABLE READ` ficam com a **F1-T10** (D155/D248); o custo atual é 2 × (2–3 por conta) + 3
  agregações fixas + categorias.
- **N+1 do lote da F1-T06:** não é usado pelo dashboard e continua com a **F1-T10** (D195/D249).
- **Precisão JavaScript > `2^53-1`:** mesma pendência da F1-T05/D165, com a **F1-T10/owner**; o backend
  soma exato e falha alto em estouro de `long`.
- **Flag em produção:** continua desligada por padrão até a `F1-T07-mobile` (D231/D241); esta API é
  aditiva e não muda a condição.
- **Threat model:** R22 registra o custo de leitura agregada sem rate limit, com dono F1-T10.

### 12.6 Revisão

A revisão por `reviewer`/`security-auditor` **não foi executada dentro do executor** (limite de
profundidade de subagentes = 1); o orquestrador do modo Desktop chamou os dois depois da entrega.

- **`reviewer`, rodada 1 — REPROVADO.** 1 **bloqueante**: expectativa errada do cenário
  `resumoFinanceiroNoPostgreSQL` (`receitasMesCentavos`/`resultadoMesCentavos` esperavam 30500/21500;
  o fixture dá **31500/22500**). 1 **médio**: `ResumoFinanceiroService` montava os mapas de conta e
  categoria antes de `proximasPendentes`, então uma conta/categoria criada com lançamento pendente
  entre as consultas não estava no mapa e o resumo falhava com 500 em concorrência normal. Baixos:
  valor financeiro na mensagem de exceção que vai ao log, cobertura de isolamento de
  `proximasPendentes` no H2, virada de ano, “leitura pura” × bootstrap do espaço, import/ordem/mocks.
- **`security-auditor`, rodada 1 — SEM ACHADO BLOQUEANTE/ALTO.** Baixos: valor em mensagem de
  exceção/log; cobertura de isolamento/virada de ano; doc do bootstrap do espaço.
- **Correções da rodada 1:** asserções do PG corrigidas e demais números conferidos contra o fixture;
  mapas de conta/categoria lidos **depois** das três consultas de lançamento (conta por
  `findByEspacoIdOrderByNomeAsc`, totais ainda de `hojeSaldos`; D256/D248) com teste de serviço por
  `InOrder`; mensagens de agregado negativo só com `categoriaId` e teste de regressão; isolamento H2
  com pendente futura em A; virada 31/12→01/01 provada nos dois meses; bootstrap documentado no
  controller e na spec; import `HashMap` removido, totais dos mocks alinhados à soma das contas, ordem
  de `despesasPorCategoria` e `saldoPrevistoFimMes` × `/saldos?data=mesFim` asseridos no HTTP. Nenhum
  teste enfraquecido e nenhuma mudança em Tarefas/Admin/núcleo.
- **`--postgres`:** continua **condição de merge no CI** (`web-postgres`); o ambiente local não roda
  Testcontainers (Ryuk/Colima). O `.auto/revisao.md` registra a tentativa original do executor.
- **Verificação final (rodada 2) — APROVADO COM RESSALVAS.** Bloqueante e médio **fechados**: aritmética do
  cenário PG (31500/9000/22500) e mapas de conta/categoria lidos depois das três consultas de lançamento
  (D256, provado por `InOrder`; resta só a corrida destrutiva, com o snapshot da F1-T10). Ressalvas
  remanescentes apenas de documentação (contagens do roadmap/D254, faixa D243–D256 e precisão da garantia
  do D256) e o endurecimento da asserção para `categoria 7`; nenhum achado funcional.

### 12.7 Gate final do executor (2026-11-30)

- `bash scripts/verify-premium.sh` **full verde** (`OK: gate Web/Admin concluído (full)`): backend
  **559 H2** (0 falhas/erros/skips) + `package` + `tsc`/build Angular + **397 Karma** (nenhum arquivo de
  frontend alterado na rodada).
- `bash scripts/verify-premium.sh --backend` verde na árvore final (`OK: backend compilado e testado`);
  `--postgres` segue **ignorado no ambiente** (Ryuk/Colima: os 45 testes PostgreSQL, incluindo os dois
  cenários desta tarefa, ficam para o CI) — **condição de merge no CI** (`web-postgres`), como na §12.3.
- Comparação em 2026-11-30: **559 H2** (531 antes da entrega + 26 da entrega + 2 da rodada 1 de
  correções: 1 de serviço e 1 de domínio); **45 PG** (43 antes + 2 novos, condição de merge);
  nenhum teste existente enfraquecido, Tarefas/Admin/núcleo sem alteração e nenhuma migration.
- **Gate final do orquestrador (2026-11-30, HEAD `0daf04c` + docs/asserção desta verificação):**
  `bash scripts/verify-premium.sh` **full verde** (backend **559 H2**, 0 falhas/erros/skips + `package`
  + `tsc`/build + **397 Karma**, 0 falhas); `--postgres` executou **45 e ignorou todos** (Ryuk/Colima) —
  condição de merge no CI (`web-postgres`), como nas tarefas anteriores.

## 13. Entrega da parte `-web` (F1-T08-web, 2026-11-30)

### 13.1 O que foi entregue

- **Modelo/serviço:** `financas/models/resumo-financeiro.ts` espelha o §8 e
  `ResumoFinanceiroService.consultar()` faz `GET /api/financas/resumo` sem query, corpo,
  `Idempotency-Key` ou `Location`; o Bearer, o guard da flag e o `no-store` continuam os do módulo.
  Nenhum valor é calculado no cliente.
- **Tela:** componente standalone `pages/resumo` (`app-financas-resumo`) em `/financas/resumo`:
  - **Saldos:** realizado de hoje das contas ativas (`saldoTotalCentavos`) e previsto do fim do mês
    (`saldoPrevistoFimMesCentavos`) no card; o saldo das arquivadas (`saldoArquivadasCentavos`)
    aparece em bloco **separado e fora do total**, com a explicação de que a tela não soma os dois
    (RN-015/D243).
  - **Fluxos do mês:** receitas, despesas e resultado (`resultadoMesCentavos` literal — aceita
    negativo e zero), o período `mesInicio`–`mesFim` e o link "Ver lançamentos do mês".
  - **Despesas por categoria raiz** na ordem do servidor, com nome/cor (só `#RRGGBB` vira estilo; o
    resto cai no neutro), valor formatado e link para a lista filtrada da F1-T06
    (`de`/`ate` do mês + `tipo=DESPESA` + `categoriaId`, que já inclui as filhas).
  - **Próximas contas pendentes:** data `dd/mm/aaaa`, tipo (Receita/Despesa), descrição, conta,
    categoria, valor com o sinal de exibição da RN-012 e link para a lista filtrada pelo dia, tipo e
    conta/categoria do item (sem `status`, para continuar visível se for pago).
- **Formatadores/limites:** `formatarCentavos`/`formatarDataApi` da F0-T08 (centavos inteiros, sem
  `float`/`toFixed`; data sem `Date`/fuso); moeda fora da escala 2 e centavos fora do intervalo
  seguro viram `—`; o nome do mês sai da própria string `AAAA-MM` (`novembro de 2026`), sem `Date`.
  Nenhum `innerHTML`, nenhuma soma, subtração, divisão ou percentual.
- **Estados/erros/W4:** carga (`role="status"`), sucesso, vazio ("Nenhuma despesa registrada no
  mês."/"Nenhuma conta pendente a partir de hoje."), erro 4xx com a `message` do Problem Details,
  5xx/rede genéricos e "Tentar novamente"; resposta fora do §8 vira "formato inesperado" com retry
  (defesa A4); "Atualizar" descarta a resposta de uma carga antiga (geração); 401 descarta o resumo
  da memória (W4), sem gravar nada em `localStorage`/`sessionStorage` e sem escrita financeira.
- **Rota/nav:** `/financas/resumo` é aditiva; `/financas` **continua** redirecionando para `contas`
  (D27) e o seletor de módulo/bottom nav do shell não mudam. O `app-financas-nav` ganhou **Resumo**
  como primeiro item (Resumo · Contas · Lançamentos · Categorias), então o dashboard é alcançável de
  qualquer tela do módulo (D257).
- **Sem backend, migration, dependência ou arquivo de Tarefas/Admin/shell; a flag continua `false`
  por padrão.**

### 13.2 Critérios de aceite desta sub-tarefa

- [x] **CA-web-1** — `GET /api/financas/resumo` é a única leitura da tela; serviço sem parâmetros,
  corpo ou `Idempotency-Key` (`ResumoFinanceiroService` + teste HTTP).
- [x] **CA-web-2** — saldo das ativas e previsto no card, arquivadas em bloco separado e **nunca
  somadas**; nenhum número é recalculado (fixture incoerente prova os valores literais).
- [x] **CA-web-3** — receitas, despesas e resultado do mês formatados; resultado negativo e zero
  exibidos com o sinal/valor do servidor, sem subtração local.
- [x] **CA-web-4** — despesas por categoria raiz na ordem do servidor, com cor validada e link
  `de`/`ate`/`tipo=DESPESA`/`categoriaId` para a lista da F1-T06; valores e datas em pt-BR.
- [x] **CA-web-5** — próximas contas com data/tipo/descrição/conta/categoria/valor e link filtrado
  pelo dia/tipo/conta/categoria; conta/categoria nulas não quebram a tela nem geram filtro vazio.
- [x] **CA-web-6** — estados carregando/erro/retry/401/vazio, shape inválido, moeda/valor inseguro e
  resposta antiga descartada, com `role="status"`/`role="alert"`, `aria-live` nos totais e links com
  nome acessível.
- [x] **CA-web-7** — `/financas` continua abrindo `contas`; `/financas/contas`,
  `/financas/categorias` e `/financas/lancamentos` seguem funcionando; `/financas/resumo` abre o
  dashboard e a flag desligada continua redirecionando para `/home`.
- [x] **CA-web-8** — nenhum arquivo de Tarefas/Admin/shell, backend ou migration foi alterado; a
  suíte existente continua verde e nenhum teste foi enfraquecido.

### 13.3 Execução real (2026-11-30)

- `bash scripts/verify-premium.sh` **full verde** (`OK: gate Web/Admin concluído (full)`): backend
  **559 H2** (0 falhas/erros/skips; nenhum arquivo de backend alterado) + `package` + `tsc`/build
  Angular + **419 Karma** (0 falhas).
- **22 testes frontend novos:** 17 do `ResumoFinanceiroComponent`, 2 do
  `ResumoFinanceiroService`, 2 do `financas.routes.spec` (`/financas/resumo` e a flag desligada) e 1
  do `FinancasNavComponent` (`/financas/resumo` ativo); comparação **397 → 419 Karma**.
- **Rodada 1 de correções (revisão/auditoria, 2026-11-30):** `bash scripts/verify-premium.sh` **full
  verde**; **434 Karma** (419 + 15 líquidos) e backend **559 H2** inalterado. Detalhes na §13.6.
- `--postgres` **não se aplica** (nenhuma alteração de backend/banco/migration); backend e
  Tarefas/Admin/shell seguem como na `-api`.

### 13.4 Decisões da parte

`docs/auto/DECISOES-F1.md` D257–D262: resumo em `/financas/resumo` com a entrada do módulo em
`contas` e o item Resumo no nav (D257); composição da tela e proibição de soma no cliente (D258);
links para a lista filtrada da F1-T06 (D259); leitura pura/W4/shape inválido (D260); evidência e
pendências (D261); hardening do shape na rodada 1 — nulos × omitidos, datas do domínio, tetos
10/1.000 e label in name (D262).

### 13.5 Pendências desta parte

- **`-mobile`:** a tela equivalente na aba Resumo continua pendente no repositório `organiza-ai`;
  esta §13 e o §8 são a referência de comportamento (só formatação, sem somar os blocos).
- **Entrada do módulo:** o dashboard ainda não é a rota de `/financas` (D27 preservada por D257); se
  o produto quiser que Finanças abra no resumo, é uma mudança de uma linha no redirect, a decidir com
  a F1-T10/owner.
- **Performance/precisão:** p95 com 10 mil lançamentos, consulta única/índice, `REPEATABLE READ` e o
  teto `2^53-1` continuam com a **F1-T10/owner** (D155/D165/D248); no cliente, valor fora do
  intervalo seguro vira `—` (mesmo padrão da F1-T05).
- **Flag em produção:** continua desligada por padrão até a `F1-T07-mobile` (D231/D241).
- **Foco após erro/retry (baixo, dívida consciente — dono F1-T10; fechada na F1-T10-web em 2026-12-01, spec
  F1-T10 §13.5/D281):** o botão "Tentar novamente" e o card de erro saem do DOM quando a carga seguinte
  começa/sucede, então o foco cai no `body`; o mesmo vale para o card que some durante uma atualização. **Motivo de adiar:** a correção exige escolher o
  alvo (título do resumo, região viva ou próximo controle) e usar `ViewChild`/`afterNextRender` em
  todos os estados; não há impacto de segurança, dado ou contrato, e a tela continua operável pelo
  teclado. Corrigir junto da revisão de acessibilidade/performance do dashboard na **F1-T10**.
- **`[queryParams]` chamando método (baixo, dívida consciente — dono F1-T10; fechada na F1-T10-web em 2026-12-01,
  spec F1-T10 §13.5/D281):**
  `filtrosDaCategoria`, `filtrosDaProxima` e `filtrosDoMes` devolvem um objeto novo a cada detecção de
  mudanças, e cada `RouterLink` compara/reprocessa a URL a cada CD. **Motivo de adiar:** o volume da
  tela é pequeno (até 10 próximas + categorias do mês) e não há regressão funcional; memoizar em
  campos derivados/getters estáveis pertence à revisão de performance do dashboard (p95) da
  **F1-T10**, junto da consulta única/índice.

### 13.6 Correções da revisão/auditoria (rodada 1, 2026-11-30)

- **A11y (WCAG 2.5.3 — label in name):** o nome acessível do link da próxima conta passou a ser
  `Ver na lista: {descrição}`; o texto visível "Ver na lista" abre o nome e continua sendo substring
  dele. O teste fixa o novo nome e a relação texto visível × nome acessível.
- **Shape — nulos × omitidos:** `cor`, `contaId`, `contaNome`, `categoriaId` e `categoriaNome` aceitam
  `null` explícito **ou** chave ausente (`== null`/`!= null`) no validador e em `filtrosDaProxima`,
  mantendo os fallbacks "Conta não informada"/"Sem categoria" e sem filtro vazio na URL. Testes: um
  caso com `null` e outro com todos os opcionais omitidos (inclusive `cor`).
- **Shape — datas e tetos:** `hoje`, `mesInicio`, `mesFim` e `item.data` são validados por
  `dataApiValida` (calendário real, sem `Date`); data inválida ou com caractere de controle/bidi cai
  em "formato inesperado" com retry. `proximasContas` respeita o teto do contrato (10) e
  `despesasPorCategoria` tem teto defensivo de 1.000; o excedente é rejeitado no shape. `formatarData`
  mostra `—` para valor inválido (nunca a string crua).
- **Testes de shape:** o caso único virou tabela — `despesasPorCategoria` nula, próxima conta vazia,
  `tipo=TRANSFERENCIA`, `valorCentavos` como texto, categoria sem `centavos`, item nulo, `hoje` com
  bidi, `data` com controle, mês impossível, 11 próximas e 1.001 categorias —, com caso de retry
  após shape inválido e o teto de 10 aceito.
- **Nomes das RNs:** os títulos dos testes que cobrem as regras passam a citar `(RN-015/D243)`,
  `(RN-011)`, `(RN-080)` e `(RN-001)`, no padrão das telas de contas/lançamentos.
- **Copy:** o bloco "Previsto no fim do mês" diz explicitamente "só contas ativas" e o hint das
  arquivadas fala em "realizado e previsto acima", removendo a ambiguidade com o bloco das arquivadas.
- **Dívidas conscientes (F1-T10):** foco após erro/retry e `[queryParams]` chamando método ficam
  registrados na §13.5 com o motivo; não foram corrigidos nesta rodada.
- **Evidência:** **434 Karma** (419 + 15 líquidos: a tabela de 11 casos substituiu o caso único e
  acrescentou retry, campos omitidos, `cor` omitida, `formatarData` e teto de 10 aceito) e
  `bash scripts/verify-premium.sh` **full verde**; backend **559 H2** inalterado. Nenhum teste
  existente enfraquecido e nenhuma mudança de contrato/produção.
