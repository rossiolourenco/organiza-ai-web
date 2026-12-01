# Spec F1-T10: Testes ponta a ponta do MVP, isolamento geral e checklist de release 4.0

> Modelo `docs/specs/_TEMPLATE.md`, no nível das specs `F1-T03-lancamentos.md`,
> `F1-T06-lista-de-lancamentos.md` e `F1-T08-resumo-financeiro.md`.

- **Status:** Aprovada (modo autônomo, 2026-12-01) · partes `-api` e `-web` concluídas em 2026-12-01
  (entregas nas §12 e §13); `-mobile` pendente na própria parte
- **Data:** 2026-12-01 · **Responsável:** dono do produto (aprovada pelo executor no modo autônomo)
- **Tarefa:** F1-T10 · **Fase:** 1 · **Prioridade:** P0 · **Release:** 4.0
- **Requisitos:** RNF-02 (p95 medido com 10 mil lançamentos; dívida), RNF-05 (LGPD/retenção),
  RNF-06 (isolamento total com teste automatizado), RNF-08 (toda RN com teste nomeado),
  RNF-12 (trilha append-only), RNF-14 (Tarefas sem regressão), RNF-15 (flag) ·
  **Regras:** RN-010..015, RN-020..022, RN-030, RN-060, RN-070, RN-080, RN-100..103, RN-110..112 ·
  **ADRs:** 0002, 0003, 0005, 0006, 0007, 0008, 0010, 0011, 0012
- **Sub-tarefas:** `F1-T10-api` (organiza-ai-web, **esta**) · `F1-T10-web` (organiza-ai-web) ·
  `F1-T10-mobile` (organiza-ai)
- **Depende de:** F0-T03/F0-T05/F0-T06/F0-T07 (flag, espaço, RLS, dinheiro/idempotência/trilha),
  F1-T01..F1-T09 (`-api` e `-web` concluídas; `-mobile` seguem pendentes)

## 1. Problema e objetivo

A Fase 1 entregou as telas e contratos do MVP, mas cada tarefa provou o próprio recorte: a F1-T01
cobriu contas, a F1-T03 lançamentos, a F1-T04 transferências, a F1-T06 consulta/lote e assim por
diante. Nenhum teste percorre o **fluxo inteiro** de uma pessoa no MVP — cria o espaço, recebe as
categorias padrão, cadastra contas, lança receita/despesa, transfere, ajusta, consulta, opera em
lote, confere saldos e resumo e arquiva/exclui — com os valores conferidos ponta a ponta. Também não
há uma prova única de **isolamento entre dois espaços em todas as rotas**, e o release 4.0 não tem
um checklist operacional verificável (versão, migrations, RLS, roles, flag, LGPD, CI e dívidas).

**Objetivo da parte `-api`:**
1. um teste **ponta a ponta do MVP** por HTTP real no H2, com `Idempotency-Key`, `versao`, trilha e
   **valores exatos** nos pontos-chave;
2. um teste de **isolamento geral** com dois espaços, tentando ler/alterar/excluir cada recurso por
   id do outro em todas as rotas financeiras, sempre com 404 indistinguível e sem vazar valores;
3. um cenário **PostgreSQL** com o fluxo e o isolamento rodando contra o role restrito
   `organiza_ai_app` (RLS `FORCE`), condição de merge no CI (`web-postgres`);
4. o **checklist de release 4.0** em itens verificáveis, incluindo a revisão de **R14 (pinning)** e
   dos gaps do `THREAT-MODEL-MOBILE.md`, com dono/ação no repositório `organiza-ai`.

`-web` e `-mobile` ficam com as próprias partes (E2E de tela, build, aparelho e smoke do app).

## 2. Usuários e cenários

- **Ana (primeiro acesso):** entra no módulo, recebe o espaço pessoal e as 36 categorias padrão,
  cadastra as contas e começa a lançar.
- **Ana (mês típico):** salário pago, mercado pago, aluguel pendente, farmácia no cartão, energia
  pendente e um freela futuro; transfere para a poupança, ajusta a conciliação e confere o dashboard.
- **Ana (operação em lote):** marca a energia como paga e o mercado como pendente de uma vez e vê o
  efeito no histórico e nos saldos.
- **Ana (organização):** arquiva o cartão (continua no bloco de arquivadas e nos fluxos do mês),
  tenta excluir conta/categoria em uso (409) e exclui lançamento/transferência/ajuste (204).
- **Mallory (outra conta):** conhece ids de recursos de Ana e tenta lê-los, alterá-los, excluí-los,
  arquivá-los, operá-los em lote ou lê-los no histórico → **404 igual ao de recurso inexistente**;
  listas, saldos e resumo de Mallory não contêm nada de Ana.
- **Operação/desenvolvedor:** segue o checklist de release 4.0 na janela de deploy e sabe o que é
  dívida aceita, o que depende do dono e o que depende do repositório mobile.

## 3. Requisitos funcionais

| ID | Requisito | Prioridade |
|---|---|---|
| RF-100.1 | Um único teste (classe nova, HTTP real no H2) percorre o MVP na ordem: espaço → categorias padrão (36 = 30 despesa + 6 receita) → contas → lançamentos receita/despesa (pago e pendente) → transferência → ajuste → consulta/filtros → lote → histórico → saldos → resumo → arquivar → exclusões | Must |
| RF-100.2 | O E2E confere **valores exatos** em saldos (realizado/previsto por conta e totais), resumo (saldo ativo, arquivadas, previsto do mês, receitas, despesas, resultado, despesas por raiz e próximas contas) e nas respostas de criação/edição | Must |
| RF-100.3 | O E2E prova `Idempotency-Key` (replay idêntico com `Location` e 422 de conteúdo divergente), `versao` (200 na vigente e 409 na vencida) e trilha (histórico com antes/depois, autor e sem IP/UA) | Must |
| RF-100.4 | Um teste de isolamento geral (classe nova) cria dois espaços e tenta, por id do outro, **ler, editar, excluir, arquivar e desarquivar** contas e categorias; **ler, editar e excluir** lançamentos/ajustes; **ler histórico**; **editar/excluir o grupo** de transferência; **operar em lote** (inclusive misto) e **ler listas, consulta, saldos e resumo** | Must |
| RF-100.5 | Em todas as tentativas de RF-100.4 a resposta é 404 idêntico (status, `code`, `message`) ao de um id inexistente na mesma rota, e o corpo não contém nome/descrição/valor do outro espaço; o estado e a trilha do dono não mudam | Must |
| RF-100.6 | As listas (`contas`, `categorias`, `lancamentos`, `consulta`), `saldos` e `resumo` do outro espaço trazem **só** os próprios dados, com totais exatos | Must |
| RF-100.7 | Um cenário PostgreSQL novo sobe uma aplicação secundária com `DB_USERNAME=organiza_ai_app`, executa o fluxo E2E/isolamento por HTTP e prova, com o role restrito, que contagens e `UPDATE` só enxergam o espaço em contexto | Must |
| RF-100.8 | O checklist de release 4.0 cobre versão/3.3.1, migrations V006–V013 na ordem, `ddl-auto=validate`, RLS/`FORCE`/roles, backup, flag, retenção/PII, privacidade/termos, tokens/CSP/LGPD, `--postgres` no CI, dívidas e R14/gaps mobile, com dono e evidência | Must |
| RF-100.9 | Nenhuma decisão de produto/owner é implementada nesta parte (remover a rota legada, aplicar o teto `2^53-1`, tornar o resumo a entrada do módulo): ficam como opções/recomendação com dono e gatilho | Must |
| RF-100.10 | Nenhum contrato, schema, dependência, gate/CI, `opencode.jsonc`, `.opencode/`, `AGENTS.md` ou `dev-standards/` muda; Tarefas/Admin sem regressão | Must |

## 4. Regras de negócio

- **RN-010/RN-011/RN-014/RN-080:** saldos com o "hoje" fixo no fuso do espaço (`America/Sao_Paulo`);
  realizado = saldo inicial + pagos até a data; previsto = saldo inicial + pagos até hoje +
  pendentes até a data; âncora na data do saldo inicial; entrada anterior fica fora.
- **RN-012:** receita soma, despesa/`SAIDA`/ajuste `NEGATIVO` subtraem, transferência `ENTRADA` e
  ajuste `POSITIVO` somam — o E2E verifica o sinal pelo resultado dos saldos.
- **RN-015:** conta arquivada sai da lista/total padrão de `/saldos` e do total do resumo, mas
  permanece no bloco `saldoArquivadasCentavos` e nos fluxos do mês (D243).
- **RN-020..022:** transferência é um par `SAIDA`/`ENTRADA` com a mesma versão, não é receita/despesa
  e não aparece nas próximas contas; excluir o grupo remove as duas pernas.
- **RN-060/RN-070:** despesas do resumo são agrupadas pela **raiz** e a soma das raízes é igual às
  despesas do mês; o filtro `categoriaId` da consulta inclui as filhas.
- **RN-100/RN-101:** `Idempotency-Key` obrigatória na criação; replay devolve exatamente a resposta
  (status, corpo e `Location`); mesma chave com conteúdo/operação diferente → 422
  `CHAVE_IDEMPOTENCIA_REUTILIZADA`.
- **RN-103:** `PUT` exige a versão lida; divergência → 409 `CONFLITO_CONCORRENCIA`, sem efeito.
- **RN-110..112/ADR-0008:** toda escrita de receita/despesa/transferência/ajuste grava trilha
  append-only; o histórico lê a trilha sem IP/UA e exige o lançamento no espaço.
- **Isolamento (ADR-0005/0006, RNF-06):** nenhum id de espaço/usuário vem do cliente; recurso de
  outro espaço é 404 indistinguível de inexistente; a RLS é a segunda camada e é provada no PG com
  o role restrito.
- **DD-02:** 60 escritas/min por conta; os cenários ficam abaixo do limite (leituras não contam).
- **DD-03:** exclusão de conta apaga espaço/trilha; IP/UA da trilha são anonimizados após 6 meses
  (não exercitado de novo aqui; evidência na F1-T03).

## 5. Fora de escopo

- `F1-T10-web` (E2E de navegador/tela, smoke do build) e `F1-T10-mobile` (app: fluxo, build e
  aparelho) — cada parte entrega o seu.
- Implementar pinning no app, upgrade do Expo SDK, guarda de build, 401 em chamadas diretas do app,
  backup do token ou caches locais: são ações do repositório `organiza-ai` (F1-T01-mobile/3.4/LGPD),
  apenas revisadas e cobradas no checklist.
- Remover a rota legada `GET /api/financas/lancamentos`, aplicar o teto `2^53-1` ao saldo inicial,
  tornar `/financas/resumo` a entrada do módulo, medir p95 com 10 mil lançamentos, criar índice de
  busca/`pg_trgm`, mudar o lote para consulta única, `REPEATABLE READ`, política de CSP/`log_format`
  do Nginx, rate limit distribuído, TLS app↔banco ou criptografia do backup: decisões/documentação
  no checklist (dono/gatilho), sem implementação nesta parte.
- Alterar qualquer arquivo de Tarefas/Admin/frontend, schema, migration, dependência, gate/CI,
  `opencode.jsonc`, `.opencode/`, `AGENTS.md` ou `dev-standards/`.

## 6. Critérios de aceite

- [x] **CA1** — E2E no H2 cobre o fluxo da RF-100.1 com os valores exatos da RF-100.2 (inclui a
  arquivada fora do total padrão e dentro do bloco próprio, e o resumo igual ao `--postgres`). Evidência: §12.2
  e §12.5 (`FinanceiroE2EApiTests`, 562 H2 verdes).
- [x] **CA2** — `Idempotency-Key` e `versao` provadas na RF-100.3, com `Location` no replay e 409 sem
  efeito na versão vencida. Evidência: §12.2 (itens 2–3 e lote).
- [x] **CA3** — trilha/histórico com `CRIAR`/`ALTERAR`, antes/depois, autor e **sem** `ip`,
  `userAgent` ou `espacoId`; a leitura não grava trilha. Evidência: §12.2 (itens 7 e 13) e as contagens por
  `entidade`/`operacao`.
- [x] **CA4** — isolamento geral da RF-100.4/100.5 em todas as rotas listadas, com 404 idêntico ao
  inexistente, corpo/valores sem vazamento e estado/trilha do dono inalterados. Evidência: §12.3 e §12.5.
- [x] **CA5** — listas, consulta, saldos e resumo do outro espaço só com os próprios dados e totais
  exatos (RF-100.6). Evidência: §12.3.
- [ ] **CA6** — cenário PG compilado e escrito para o job `web-postgres` (aplicação como
  `organiza_ai_app`, RLS `FORCE`, saldos/resumo e isolamento); fica **ignorado no ambiente local**
  por Ryuk/Colima e é condição de merge no CI. **Pendente:** rodar com `skipped="0"` no CI (§12.5).
- [x] **CA7** — `docs/financas/CHECKLIST-RELEASE-4.0.md` cobre todos os itens da RF-100.8, com
  comando/evidência, dono e o que é dívida aceita; R14/pinning e gaps mobile com dono `organiza-ai`.
  Evidência: §12.5 (checklist §1–§11, P1–P15 e §6.6 de supply chain).
- [x] **CA8** — decisões de produto registradas em `docs/auto/DECISOES-F1.md` (a partir de D271), sem
  implementação (RF-100.9). Evidência: D271–D277 (produto) e D278/D279 (evidência da rodada 1).
- [x] **CA-limite** — valores exatos incluem centavos, pendente de 1ª parcela/pagamento, virada de
  mês (30/11) e um lançamento de dezembro fora do mês. Evidência: §12.2 (itens 3, 8–9) e o bloco de **centavos
  ímpares** (item 12) com `123457`.
- [x] **CA-isolamento** — RF-100.4/100.5 + CA6. Evidência: §12.3 (H2) e §12.4 (PG, pendente de CI).
- [x] **CA-flag** — a suíte sobe com `app.modulos.financas.habilitado=true` (as classes de flag
  continuam provando o 404 com a flag desligada); nenhuma rota/contrato novo. Evidência: §12.5 (562 H2, classes
  `*FlagDesligadaTests` verdes).
- [x] **CA-tarefas** — gate completo verde, incluindo a suíte de Tarefas/Admin existente. Evidência: §12.5
  (`bash scripts/verify-premium.sh` full).

## 7. Requisitos não-funcionais

- **Segurança:** nenhuma rota nova; o isolamento é provado por código e por RLS com o role restrito;
  nenhuma resposta vaza nome/descrição/valor de outro espaço; nenhuma consulta sem `espaco_id`.
- **Dados pessoais/LGPD:** os testes usam e-mails `@demo.invalid`/`@postgres.invalid`; nenhum dado
  real; o checklist cobre retenção (DD-03/R16/F3-T07) e privacidade/termos.
- **Performance:** o E2E não mede p95 (dívida RNF-02 no checklist: 10 mil lançamentos, índice,
  `REPEATABLE READ`, N+1 do lote, teto `2^53-1`).
- **Confiabilidade:** relógio fixo (2026-11-29T12:00Z) para nunca depender da data da máquina;
  cada método cria usuários novos e não depende de ordem; rate limit abaixo do limite por usuário.
- **Acessibilidade:** não se aplica (parte de API/testes).

## 8. Contrato da API

Sem mudança de contrato, DTO, rota, status ou formato de erro. As rotas exercitadas são as já
aprovadas nas specs das tarefas donas:

| Método | Rota | Uso no E2E/isolamento |
|---|---|---|
| GET | `/api/financas/espaco` | bootstrap do espaço e categorias padrão |
| GET/POST | `/api/financas/contas` | lista e criação (idempotente) |
| GET/PUT/DELETE | `/api/financas/contas/{id}` | leitura, `versao`, exclusão |
| POST | `/api/financas/contas/{id}/arquivar` e `/desarquivar` | arquivamento |
| GET/POST | `/api/financas/categorias` | lista e criação |
| GET/PUT/DELETE | `/api/financas/categorias/{id}` | leitura, edição, exclusão |
| POST | `/api/financas/categorias/{id}/arquivar` e `/desarquivar` | arquivamento |
| GET/POST | `/api/financas/lancamentos` | lista legada (array, `Deprecation`) e criação |
| GET/PUT/DELETE | `/api/financas/lancamentos/{id}` | leitura, edição, exclusão |
| GET | `/api/financas/lancamentos/{id}/historico` | histórico sem IP/UA |
| GET | `/api/financas/lancamentos/consulta` | filtros e cursor |
| POST | `/api/financas/lancamentos/acoes-em-lote` | lote atômico |
| GET | `/api/financas/saldos` | realizado/previsto por conta |
| GET | `/api/financas/resumo` | dashboard |
| POST/PUT/DELETE | `/api/financas/transferencias` e `/{grupoId}` | unidade de duas pernas |
| POST/PUT/DELETE | `/api/financas/ajustes` e `/{id}` | ajuste de saldo |

Problem Details inalterado: `code` (`NAO_ENCONTRADO`, `CONTA_COM_LANCAMENTOS`,
`CATEGORIA_COM_LANCAMENTOS`, `CATEGORIA_COM_SUBCATEGORIAS`, `CONFLITO_CONCORRENCIA`,
`CHAVE_IDEMPOTENCIA_REUTILIZADA`), `message` e `errors[]` são os já aprovados.

## 9. Impacto por camada

- **API:** só testes (`FinanceiroE2EApiTests`, `FinanceiroIsolamentoApiTests`, cenário em
  `PostgresIntegrationTests`) e documentação. Sem migration/entidade/service/controller/DTO.
- **Web:** fora desta parte (F1-T10-web).
- **Mobile:** fora desta parte (F1-T10-mobile); o checklist registra R14/gaps com dono `organiza-ai`.
- **Skills:** `ds-code-java`, `organiza-financas-backend`, `ds-testing`, `ds-financial` +
  `organiza-financas-dominio`, `ds-security`, `ds-privacy`, `ds-database`, `ds-docs`.
- **Threat model:** sim — R14, R16, R19, R21, R22 e os riscos SM/RA do mobile entram no checklist com
  dono/gatilho; nenhum risco novo de código.

## 10. Testes esperados

| Cenário | Camada | Tipo | Regra |
|---|---|---|---|
| Espaço + 36 categorias padrão (30/6) | API/H2 | HTTP E2E | RF-021, ADR-0005 |
| Conta: idempotência (replay/422), `versao` (200/409), arquivar/desarquivar | API/H2 | HTTP E2E | RN-100/101/103, RN-015 |
| Receita/despesa paga e pendente, transferência e ajuste | API/H2 | HTTP E2E | RN-012/020/021/022/030/110 |
| Consulta por período/tipo/conta/categoria raiz/status/texto/cursor | API/H2 | HTTP E2E | RF-032, RN-070 |
| Lote marcar pago/pendente e histórico | API/H2 | HTTP E2E | RF-033, RN-103/112 |
| Saldos realizado/previsto e resumo (valores exatos) | API/H2 | HTTP E2E | RNF-06, RN-010/011/014/015/060/080 |
| Exclusões 409/204 e efeito nos saldos | API/H2 | HTTP E2E | RC-07, RN-015 |
| Isolamento por id em todas as rotas | API/H2 | HTTP isolamento | RNF-06, ADR-0005 |
| Listas/consulta/saldos/resumo sem vazamento | API/H2 | HTTP isolamento | RNF-06 |
| Flow E2E + isolamento com `organiza_ai_app`/RLS | API/PG | Testcontainers | RNF-06, ADR-0006 |
| Checklist de release verificável | Docs | Revisão | RNF-05/14/15, R14 |

## 11. Questões em aberto

Respondidas no modo autônomo (decisões D271–D277 em `docs/auto/DECISOES-F1.md`): escopo da parte (`-api`),
formato dos testes (HTTP real no H2 + PG sob RLS, sem dependência nova), critério de "404 indistinguível",
conteúdo/estrutura do checklist, tratamento de R14/mobile e das decisões de produto (não implementadas; dono e
gatilho).

## 12. Entrega da parte `-api` (F1-T10-api, 2026-12-01)

### 12.1 Arquivos

| Arquivo | Conteúdo |
|---|---|
| `backend/src/test/java/br/com/organizaai/backend/FinanceiroE2EApiTests.java` | **novo** — E2E do MVP por HTTP real no H2 (1 `@Test`, relógio fixo) |
| `backend/src/test/java/br/com/organizaai/backend/FinanceiroIsolamentoApiTests.java` | **novo** — isolamento geral entre dois espaços (2 `@Test`) |
| `backend/src/test/java/br/com/organizaai/backend/PostgresIntegrationTests.java` | **+1 `@Test`** — E2E/isolamento sob RLS com a aplicação secundária como `organiza_ai_app` |
| `backend/src/main/java/.../financas/controller/LancamentoFinanceiroController.java` | **só Javadoc** — alinha a rota legada à P1 (remoção após a última parte `-mobile`), sem mudança de comportamento |
| `docs/financas/CHECKLIST-RELEASE-4.0.md` | **novo** — checklist verificável da §1 à §11 (inclui R14/gaps mobile) |
| `docs/specs/F1-T10-e2e-e-release.md` | esta spec |
| `docs/auto/DECISOES-F1.md`, `docs/PROGRESS.md`, `docs/financas/ROADMAP-4.0.md`, `docs/financas/THREAT-MODEL.md` | decisões, progresso, roadmap e revisão de R14 |

Sem migration, entidade, service, controller (com mudança de comportamento), DTO, dependência, gate/CI,
`opencode.jsonc`, `.opencode/`, `AGENTS.md` ou `dev-standards/`; nenhum arquivo de Tarefas/Admin/frontend. A única
linha de produção tocada é o Javadoc da rota legada (tabela acima) e o comportamento de todas as rotas é o mesmo.

### 12.2 O que o E2E cobre (valores exatos)

Fluxo de uma conta (09:00 de 29/11/2026, fuso do espaço; mês de novembro):

1. **Espaço e categorias padrão** — `GET /financas/espaco` cria o espaço pessoal (`Espaço pessoal`, BRL,
   `America/Sao_Paulo`, dia 1); a lista traz **36** categorias (30 despesa, 6 receita).
2. **Contas** — Corrente (100000, 01/01), Poupanca (0) e Cartao (5000). `Idempotency-Key`: replay devolve o
   mesmo id/`Location` e 422 `CHAVE_IDEMPOTENCIA_REUTILIZADA` com corpo divergente; `versao`: `PUT` 200 (0→1) e
   409 `CONFLITO_CONCORRENCIA` na versão vencida, sem alterar o registro.
3. **Lançamentos** — salário 300000 pago 05/11 (replay do `POST` devolve o mesmo id/`Location`), mercado 45000
   pago 10/11, aluguel 120000 pendente 30/11, farmácia 3500 paga 15/11 no cartão, energia 8000 pendente 28/11 e
   freela 20000 pendente 05/12.
4. **Transferência** — Corrente→Poupanca 50000 paga 20/11 (duas pernas no banco, `grupoId`/`versao 0`) e
   **ajuste** `POSITIVO` 2500 pago 21/11 (sem categoria, `Location` em `/ajustes`).
5. **Consulta** — período/tipo (4 despesas em ordem `data desc, id desc`), raiz inclui filhas (Aluguel+Energia),
   `status=PENDENTE` (freela, aluguel, energia), busca `aluguel`, cursor com `limite=2` em duas páginas sem repetir
   e a lista legada em array (9 linhas, `Deprecation: true`).
6. **Lote** — `MARCAR_PAGO` na energia (pago 28/11, versão 1), `MARCAR_PENDENTE` no mercado e versão vencida → 409
   sem efeito.
7. **Histórico** — `ALTERAR` com antes (`pagoEm` nulo) e depois (`2026-11-28`), autor; segunda página `CRIAR`;
   leitura não grava trilha; sem `ip`/`userAgent`/`espacoId`.
8. **Saldos em 30/11** — Corrente 344500 realizado / 179500 previsto, Poupanca 50000/50000, Cartao 1500/1500;
   totais 396000/231000; sem `data`, `data` = hoje (29/11).
9. **Resumo** — saldo ativo 396000, arquivadas 0, previsto do fim do mês 231000, receitas 300000, despesas 176500,
   resultado 123500; despesas por raiz Moradia 128000 > Alimentação 45000 > Saúde 3500 (soma = despesas); próximas
   contas: aluguel 120000 em 30/11 e freela 20000 em 05/12.
10. **Arquivar cartão** — lista 2/3, saldos 394500/229500 (padrão) e 396000/231000 (com arquivadas); resumo 394500
    ativo + 1500 arquivadas, previsto 229500 e despesas do mês inalteradas; arquivar/desarquivar categoria.
11. **Exclusões** — conta/categoria em uso 409 (`CONTA_COM_LANCAMENTOS`/`CATEGORIA_COM_LANCAMENTOS`), raiz com
    filhas 409; 204 para lançamento, transferência (as duas pernas), ajuste, categoria vazia e conta vazia.
12. **Centavos ímpares** — despesa de **123457** paga em 29/11: o `GET` devolve o mesmo valor (sem arredondamento), os
    saldos caem exatamente 123457 (Corrente 268543/103543; totais 270043/105043 com o cartão arquivado), o resumo fica
    com despesas 299957, resultado 43 e Alimentação 168457 (soma das raízes igual às despesas); a exclusão volta aos
    números redondos.
13. **Efeito final** — Corrente 392000/227000, Poupanca 0/0, cartão arquivado 1500; resumo 392000 + 1500 arquivadas,
    previsto 227000, uma próxima conta; 401 sem token; **trilha conferida por `entidade`/`operacao`** (CRIAR do
    salário, ALTERAR do lote na energia e no mercado, EXCLUIR do freela, CRIAR/EXCLUIR do ajuste e CRIAR/EXCLUIR nas
    duas pernas da transferência).

### 12.3 O que o isolamento cobre

Dois espaços completos; B tenta, pelos ids de A: conta (`GET/PUT/DELETE`, arquivar/desarquivar), categoria raiz e
filha (`GET/PUT/DELETE`, arquivar/desarquivar), lançamento (`GET/PUT/DELETE`), perna de transferência, histórico,
lote (item de A e lote misto com um item do próprio B — 404 atômico, sem aplicar o item de B), transferência
(`PUT/DELETE` do grupo) e ajuste (`PUT/DELETE`). Em todas: **404 com o mesmo `status`/`code`/`message` do id
inexistente**, `code` **`NAO_ENCONTRADO`**, corpo sem nome/descrição/valor de A (inclusive `100000`/`7000`/`1000`/
`500`), estado e trilha de A intactos e nenhuma trilha nova em B.

O **caminho do dono com 200** é exercitado antes dos pares de 404 nas rotas cujo sucesso não é provado em outro
teste (`PUT` de categoria/lançamento/transferência/ajuste), então o 404 não pode vir de payload inválido; no `PUT` da
transferência o corpo é `contaB1 → contaB2`, que o mesmo espaço de B aceita (um `POST` idêntico é criado antes, 201).

Também cobre **ids de A no corpo de uma criação**: `POST` de categoria (pai), lançamento (conta/categoria),
transferência (contas) e ajuste (conta) responde 404 igual ao de id inexistente e **não cria nada em B** (contagens
conferidas; `POST /contas` não recebe id de outro espaço) e a **mesma `Idempotency-Key` usada por A e por B** devolve
201 nos dois, cada registro no próprio espaço (RN-100/ADR-0006: a chave é única por `(espaco_id, chave)`).

Listas, consulta (inclusive `contaId`/`categoriaId` de A → 404, e busca por descrição de A → 0), saldos (20000
realizado; 20000 hoje e 19500 em 30/11 para o previsto, com a segunda conta de B zerada) e resumo
(20000/19500/500/−500/1 raiz/1 próxima) só com os dados de B; A continua 93500/93500 e 7000 de despesa.

### 12.4 PostgreSQL sob RLS

Novo `fluxoE2EIsolamentoSobRlsNoPostgreSQL` em `PostgresIntegrationTests`: inicia a aplicação secundária com
`DB_USERNAME=organiza_ai_app`, valida `current_user`, cria A/B, exercita contas/categorias/lançamentos/
transferência/ajuste, confere saldos (130500/128500; Corrente 80500/78500) e resumo (130500 ativo, arquivadas 0,
previsto 130500 e uma próxima conta) e prova os 404 de B sobre os recursos de A **comparando status, `code` e
`message` com o id inexistente** (conta, lançamento, histórico, transferência, ajuste e filtro `contaId`), com os
e-mails `@postgres.invalid`. As datas do cenário são de **2020**
e a pendência é de **2999**, então os valores independem da data da máquina (não precisa de relógio fixo na aplicação
secundária). Com o role restrito em transação, confirma contagens por espaço e `UPDATE` por id alheio em **0 linhas**
(`FORCE` + política), com A intacto.

### 12.5 Evidência

- `cd backend && ./mvnw test -Dspring.profiles.active=local` → **`Tests run: 608, Failures: 0, Errors: 0,
  Skipped: 46`** (linha do Maven): 608 − 46 do `PostgresIntegrationTests` = **562 testes H2 executados**, 0 falhas.
  A linha do Maven é a evidência autoritativa; a contagem estática de `@Test` não é um proxy confiável (há
  anotações na mesma linha do método e execuções herdadas da base abstrata, que a soma por arquivo não reproduz).
  Os 3 testes novos continuam sendo 1 E2E + 2 de isolamento (**562 = 559 + 3**) e
  `FinanceiroE2EApiTests`/`FinanceiroIsolamentoApiTests` seguem com 1 e 2 `@Test`.
- `./mvnw test -Dtest='FinanceiroE2EApiTests,FinanceiroIsolamentoApiTests'` → **3 testes, 0 falhas** (H2) — evidência
  da entrega da rodada 0; nesta rodada de correções o par roda dentro da suíte H2 completa acima (o shell do
  Desktop só aceita o comando de testes do `AGENTS.md`, sem `-Dtest`).
- `bash scripts/verify-premium.sh` **full verde** (`OK: gate Web/Admin concluído (full)`): backend **562 H2**
  (0 falhas/erros/skips), `package`, `tsc`, build Angular e **450 Karma** (inalterado; nenhum arquivo de
  frontend).
- `bash scripts/verify-premium.sh --postgres`: o cenário novo compila e aparece no relatório, mas o ambiente local
  **ignora os 46 testes** (Ryuk/Colima: o container não monta o socket) e o script aborta em `skipped="0"` —
  **condição de merge no CI** (`web-postgres`), como nas tarefas anteriores. Contagem esperada no CI: **46**
  (`PostgresRlsIsolationTests` 23 herdados + 23 de `PostgresIntegrationTests`).
- `git diff --check` sem saída.
- Checklist: `docs/financas/CHECKLIST-RELEASE-4.0.md` (§1–§11), com R14/gaps mobile e o dono `organiza-ai`, `P12–
  P15` (R17/R18/R10/W10) e o item §6.6 de supply chain.

### 12.6 Pendências desta parte

- `F1-T10-web` e `F1-T10-mobile` seguem nas próprias partes (E2E de tela, build e aparelho); a tarefa F1-T10 fica 🟨.
- `--postgres` no CI/Docker (rodar e anexar o relatório com `skipped="0"`).
- Decisões do dono P1–P15 do checklist (rota legada, teto `2^53-1`, entrada do módulo, p95/índice/REPEATABLE READ,
  N+1 do lote, R21, rate limit por instância, CSP, Expo/P0 3.4, rota individual, ids do histórico, R17, R18, R10 e
  W10) — registradas, **não implementadas**.
- **Supply chain (§6.6 do checklist)** — auditoria de dependências com bloqueio crítica/alta, SBOM, Dependabot/Renovate
  e `permissions:`/SHA das actions: é mudança de CI, fica com segurança/CI antes do merge da fase.
- R14/pinning, ATS, token/backup, caches, guarda de build e revisão humana do threat model mobile: dono
  `organiza-ai` (F1-T01-mobile/3.4/LGPD), cobrados no §10 do checklist.

### 12.7 Revisão

- **`reviewer`, rodada 1 — APROVADO COM RESSALVAS** (nenhum bloqueante/alto): contagem H2 vs. contagem estática,
  CA do §6 desmarcados, §2.8 do checklist ensinando errado o efeito de `TRUNCATE`/`DROP`, ausência de centavos
  ímpares, `mesmo404` sem `code`/valores e sem o caminho do dono, referências de A no corpo e mesma chave de A/B não
  cobertas, trilha `> 0`, `PUT` de transferência com payload inválido, PG só por status, token na mensagem de
  assert, supply chain/R17/R18/R10/W10 e contagem do threat model.
- **`security-auditor`, rodada 1 — SEM ACHADO BLOQUEANTE/ALTO**: 1 médio (checklist sem R17) e baixos B1–B7;
  todos endereçados na rodada 1 (P12–P15, §6.6, 404 mais forte, referências/chave, trilha, payload válido, PG,
  token e threat model).
- **`reviewer`, verificação final — APROVADO COM RESSALVAS**: todos os itens confirmados; restou apenas a
  **derivação** da contagem (a linha do Maven prova **562**; a explicação "576 + 32" estava errada) — corrigida
  nesta verificação substituindo-a pela evidência do Maven. Nenhum achado de código/segurança remanescente.
- **`--postgres`:** 46 testes compilados e ignorados no ambiente (Ryuk/Colima); **CA6 segue condição de merge no CI**
  (`web-postgres`, `skipped="0"`).

## 13. Entrega da parte `-web` (F1-T10-web, 2026-12-01)

### 13.1 Arquivos

| Arquivo | Conteúdo |
|---|---|
| `frontend/src/app/financas/financas-mvp.e2e.spec.ts` | **novo** — E2E de tela integrado: rotas lazy reais + componentes reais + `HttpTestingController` (8 cenários) |
| `frontend/src/app/financas/financas.routes.spec.ts` | +1 teste de **wiring real**: importa `app.routes.ts` e exige `loadChildren` + `canActivate: [financasGuard]` na entrada `financas` (rodada 1) |
| `frontend/src/app/financas/pages/resumo/resumo.component.ts/.html` | foco no erro/carregando/título e filtros dos links materializados (dívidas da F1-T08) |
| `frontend/src/app/financas/pages/resumo/resumo.component.spec.ts` | +3 testes de regressão (foco e objetos estáveis de `[queryParams]`) |
| `docs/financas/E2E-WEB.md` | **novo** — roteiro manual no navegador/leitor de tela (W1–W22) e o que não foi automatizado |
| `docs/financas/CHECKLIST-RELEASE-4.0.md` | §8 reescrita em itens verificáveis (8.1–8.12), com evidência, dono/gatilho e dívidas |
| `docs/specs/F1-T10-e2e-e-release.md` | esta §13, critérios da parte e status |
| `docs/auto/DECISOES-F1.md`, `docs/PROGRESS.md`, `docs/financas/ROADMAP-4.0.md` | decisões, progresso e roadmap |

Sem backend, migration, entidade, controller, DTO, dependência, gate/CI, `opencode.jsonc`, `.opencode/`, `AGENTS.md`,
shell, Tarefas ou Admin; a flag continua `false`. A única mudança de produção é o comportamento de foco/estabilidade
do resumo (sem tocar no contrato HTTP nem nos dados).

### 13.2 O que o E2E automatizado cobre

`financas-mvp.e2e.spec.ts` monta o `RouterTestingHarness` com as **rotas lazy reais** (`FINANCAS_ROUTES` +
`financasGuard`, com `ModulosService` stubado para ligar/desligar a flag), os **componentes reais** e
`provideHttpClient` + `provideHttpClientTesting`; nada de Playwright/Cypress e nenhuma dependência nova. Cada
resposta é servida por `HttpTestingController`, então o teste prova o **contrato de rede** (método, rota, corpo,
`Idempotency-Key`) e o **DOM/estado** ao mesmo tempo. Sessão de teste em `localStorage` (`usuario` id 7) é limpa no
`afterEach`, que também roda `http.verify()` (nenhuma requisição pendente).

1. **Navegação, carga, erro/retry e vazio** — `/financas` abre `contas`; "Carregando contas…/saldos…"; 500 na lista
   vira "Não foi possível carregar as contas." e o "Tentar novamente" recarrega e mostra "Nenhuma conta ainda" com
   totais `R$ 0,00`; a sub-nav tem **Resumo, Contas, Lançamentos, Categorias** nessa ordem, com `aria-current="page"`
   no item atual; as quatro telas abrem pela nav com o estado vazio de cada uma (lançamentos "0 carregados", resumo
   sem despesas/próximas).
2. **Flag desligada** — `/financas` cai em `/home` (a rota é lazy e protegida) sem revelar o módulo.
3. **Contas** — cria "Corrente" (`POST`, corpo exato, `Idempotency-Key` UUID), recarrega lista/saldos e mostra
   `R$ 3.945,00`; arquiva (some das ativas, entra em "Contas arquivadas"); exclui com confirmação, com o foco indo
   para o "Confirmar" e depois para o título da lista (`document.activeElement`), `DELETE 204`, sem `setItem`.
4. **Categorias e lançamentos** — cria "Mercado" (`POST` + chave) e lista seis lançamentos do servidor como **cinco
   linhas** ("5 carregados · 4 pagos · 1 pendente"), com receita/despesa assinadas, transferência consolidada em **uma**
   linha com "Corrente → Poupança" e valor neutro (asserção dentro do `li.lancamento-item.transferencia`, porque as
   contas também aparecem nos `<option>` dos filtros) e ajuste "Ajuste de entrada"; abre o histórico
   (`GET …/historico`, `limite=50`) com `ALTERAR` antes/depois, autor "Você", `role="dialog"`, foco no título, `Escape`
   fechando e devolvendo o foco ao botão que abriu.
5. **Transferência e ajuste pelo formulário** — `POST /transferencias` com as duas contas/valor/data/`pagoEm` nulo e
   `Idempotency-Key`; `POST /ajustes` com `direcao`, sem categoria, `observacao` nula e chave; a lista recarrega e
   mostra o par consolidado **pendente** (badge "Pendente" dentro da linha, não o `<option>` do filtro) e o ajuste.
6. **Lançamento rápido** — `Alt+N` consome o evento, prepara despesa/data de hoje/pendente, foca a descrição e
   oferece só Despesa/Receita; salva (`POST` com `pagoEm` nulo e chave); `?novo=1` prepara e a URL é canonicalizada
   sem `novo`; `?novo=0` não prepara (lido só no `ngOnInit`, D269).
7. **Lote e 401/W4** — seleciona dois lançamentos, `MARCAR_PAGO` com `{acao,pagoEm,itens[{id,versao}]}` e **sem**
   `Idempotency-Key`, recarrega e mostra "2 lançamentos marcados como pagos."; no 401 da consulta a tela descarta
   listas/filtros/seleção (e a memória do rápido é limpa pelo mesmo handler), mostra a mensagem de sessão, não deixa
   "Mercado" na tela e não gravou em storage.
8. **Saldos e resumo** — saldos padrão `R$ 3.945,00`/`R$ 2.295,00` (sem somar `R$ 15,00` da arquivada); ao ligar
   "Incluir arquivadas" o servidor devolve `R$ 3.960,00`/`R$ 2.310,00` e o bloco da conta arquivada aparece; o resumo
   mostra exatamente `396000/1500/231000/300000/176500/123500`, as raízes na ordem Moradia/Alimentação/Saúde, as
   próximas contas, o link "Ver lançamentos do mês" com `de`/`ate` e a navegação para a lista com os mesmos
   parâmetros (sem `texto`).

**Não automatizado** (coberto pelo roteiro manual): renderização/CSS/responsividade, foco visível e leitor de tela
real, 401 com o `authInterceptor` e navegação para o login, CORS/headers/`Cache-Control` no navegador, histórico do
navegador, `Storage` real no DevTools, build/console do navegador e a data do rápido no fuso do espaço (dívida com
dono, §13.6).

### 13.3 Roteiro manual (`docs/financas/E2E-WEB.md`)

W1–W22 em sete blocos: pré-condições; o que já é automatizado; contas; categorias/lançamentos; saldos/resumo/
arquivamento; 401/storage/CORS/flag; teclado/leitor de tela/renderização; e a tabela de registro da execução
(commit, navegador, leitor de tela, responsável, evidências, bugs) que autoriza a assinatura da frente Web no §11 do
checklist. A §4 fixa os valores da conferência numérica e alerta para **não** ajustar a tela se o servidor divergir
(seria bug de contrato).

### 13.4 Checklist de release (§8)

A §8 foi reescrita em 8.1–8.12: E2E automatizado (8.1), roteiro manual (8.2), carga/vazio/erro/401 (8.3),
401/storage real (8.4), rotas com a flag desligada (8.5), `?novo=1` (8.6), teclado/ARIA/foco (8.7), leitor de
tela/responsivo (8.8), build sem WARNING novo (8.9), dívidas da F1-T08 fechadas (8.10), dívidas web com dono/gatilho
(8.11, sem implementar P1–P15) e assinatura (8.12). Os itens com evidência desta entrega estão marcados; os de
execução manual ficam abertos até a janela.

### 13.5 Dívidas da F1-T08 fechadas (sem mudança de contrato; D281)

- **Foco após erro/retry no resumo.** O `h1` ganhou `tabindex="-1"`; o card de erro e o de "carregando" têm título
  focável (`#tituloErro`/`#tituloCarregando` com setters de `ViewChild` e pedido de foco pendente). Na falha o foco
  vai ao título do erro; ao clicar "Tentar novamente" vai ao "Carregando…" (o botão/card anterior sai do DOM) e, no
  sucesso, ao título do resumo; uma atualização com conteúdo também devolve o foco ao título — nada fica no `body`
  (WCAG 2.4.3). Testes: erro → carregando → título e atualização → título.
- **`[queryParams]` chamando método.** Os filtros do mês/categoria/próxima conta são **materializados uma vez na
  resposta válida** em mapas/objeto estável; os getters devolvem a mesma referência até a próxima resposta e um objeto
  vazio congelado quando não há resumo (também estável no 401). O `RouterLink` deixa de recriar a URL a cada detecção
  de mudanças. Teste: duas detecções devolvem o mesmo objeto e os valores continuam iguais.
- Nenhuma rota, DTO, serviço de API, storage ou cálculo mudou; os testes existentes do resumo continuam iguais (mais
  asserções, nada enfraquecido).

### 13.6 Pendências e dívidas com dono/gatilho (não implementadas)

- **Data do rápido no fuso do espaço (dono API/produto; gatilho F4/primeira reclamação).** O rápido usa
  `dataHojeApi` (relógio do dispositivo), como o formulário completo da F1-T03; alinhar ao "hoje" do espaço exige um
  `Clock`/endpoint novo (mudança de backend/contrato), fora desta parte. Registrado em D282 e no checklist §8.11.
- **Atalho global de Finanças (dono produto/UX).** O `Alt+N` vive na tela de lançamentos; levá-lo ao
  `app-financas-nav`/shell é decisão de UX, não regressão desta parte.
- **P3 — entrada do módulo (dono produto/UX; gatilho métrica/F1-T10-web do checklist).** `/financas` continua
  abrindo contas (D27); o resumo é o 1º item do nav (D257). Não foi alterado.
- **`financas-placeholder` sem rota (dono do produto; gatilho wrap-up da fase).** Arquivo morto da F0-T04 mantido
  como histórico; a remoção é do dono, não do agente.
- **R21/CSP/token no `localStorage` (donos infraestrutura/segurança).** `?texto=` no `access.log` (P6), CSP
  versionada/testada (P8) e R1 continuam como no §5/§7 do checklist; o web não muda isso.
- **`normalizeServer` e demais gaps do mobile (dono `organiza-ai`).** P9/§10 do checklist; a parte `-mobile` segue
  pendente.
- **P1–P15 do checklist:** nenhuma decisão do dono foi implementada; opções/recomendações/dono/gatilho continuam no
  §7 e em D276.

### 13.7 Evidência

- `cd frontend && npm test -- --watch=false --browsers=ChromeHeadless` → **462 SUCCESS, 0 falhas** (450 anteriores +
  **12 novos**: 8 do E2E integrado, 3 do resumo e 1 do wiring real das rotas na rodada 1; a entrega original fechou
  com 461). Execuções focadas: `financas-mvp.e2e.spec.ts` **8/8**, `financas.routes.spec.ts` **10/10** e
  `resumo.component.spec.ts` **35/35**.
- `bash scripts/verify-premium.sh` **full verde** (`OK: gate Web/Admin concluído (full)`): `tsc`, build Angular,
  Karma **462**, backend H2 (suíte do gate) e `package`. Nenhum arquivo de backend no diff; a contagem H2 segue a da
  `-api` (562) e o `--postgres` não se aplica (nenhum arquivo de backend/banco).
- Build de produção: os assets (`main`/`styles`/`polyfills`) e o chunk lazy `financas-routes` são gerados e o gate
  falharia em asset ausente; o único WARNING é o **budget já conhecido** — `bundle initial exceeded maximum budget.
  Budget 650.00 kB was not met by 13.35 kB with a total of 663.35 kB` —, sem WARNING novo. Nenhuma dependência nova
  (`package.json`/`package-lock.json` inalterados).
- `git diff --check` sem saída (o gate roda antes dos testes).
- Checklist §8 com 8.1/8.3/8.5/8.6/8.7/8.9/8.10 marcados com a evidência acima; 8.11 é item de **registro** marcado
  `[x]` (dívidas com dono/gatilho, sem bloquear); 8.2/8.4/8.8 dependem da execução manual/janela e 8.12 da assinatura.

### 13.8 Revisão

- **`reviewer` (rodada 1) — APROVADO COM RESSALVAS:** 2 médios + baixos, todos de **evidência/documentação**: a
  tabela do previsto no `E2E-WEB.md` §4 só fechava com `data=30/11` enquanto o texto dizia "hoje 29/11"; o W4 exigia
  um foco que a tela de contas não tem; o W5 mandava arquivar/desarquivar o cartão e excluir a Corrente, contra a
  RN-015 e o §4; `toContain("Pendente")` era vacuamente verdadeiro pelo `<option>` do filtro; "Corrente"/"Poupança"
  apareciam nos `<option>`; o trap de `Tab` não é provado pelo cenário 4; o 8.11 estava `[ ]` sendo item de
  registro; o regex do `Idempotency-Key` aceitava qualquer hex/hífen de 32–36; e esta §13.8 apontava para um
  `.auto/revisao.md` inexistente. **Corrigidos na rodada 1 (D285).**
- **`security-auditor` (rodada 1) — SEM ACHADO BLOQUEANTE/ALTO/MÉDIO:** 6 baixos de evidência/doc — **A1** (o E2E
  recria a árvore de rotas; faltava provar o wiring real), **A2** (o spy de `Storage` era instalado depois da carga
  inicial nos cenários 3 e 7), **A3** (o build de produção do roteiro precisa dizer que roda no ensaio), **A4**
  (caminhos relativos no 8.5), **A5** (referências cruzadas) e **A6** (`usuario` com nome/e-mail é PII da decisão do
  dono). **Corrigidos na rodada 1 (D285):** nova spec de wiring em `financas.routes.spec.ts`, spy antes do
  harness/navegação nos cenários 3/7/8, §1/§7 do roteiro e 8.2 com o ensaio explícito, 8.5 com os caminhos
  completos e as specs da guarda, referências ajustadas e PII vinculada a R1/P8.
- Nenhum achado de código de produção: as correções ficam em specs e docs; a mudança de produção desta parte (foco
  e estabilidade do resumo, D281) não foi alterada na rodada e nenhum teste existente foi enfraquecido.

### 13.9 Critérios da parte `-web`

- [x] **CA-web1** — E2E integrado cobre o fluxo do MVP (contas → categorias → lançamentos → transferência → ajuste →
  consulta/lote → histórico → saldos → resumo → arquivar/excluir) com estados de carga/vazio/erro/retry. Evidência:
  §13.2 itens 1–8.
- [x] **CA-web2** — Teclado/foco: `Alt+N`, `Escape` no histórico com retorno de foco, foco no "Confirmar" e no
  título/erro após exclusão/retry; `aria-live`/`role` e listas rotuladas nas specs. Evidência: §13.2 itens 3, 4, 6 e
  `resumo.component.spec.ts`.
- [x] **CA-web3** — W4: nenhum valor financeiro em storage, 401 descarta listas/filtros/seleção/memória; `?novo=1`
  só com `novo=1`. Evidência: §13.2 itens 2, 6, 7.
- [x] **CA-web4** — Rotas lazy/protegidas com a flag desligada; `/financas` → `/home`; flag continua `false`.
  Evidência: §13.2 item 2 e `financas.routes.spec.ts`.
- [x] **CA-web5** — Nenhum backend/migration/dependência/gate/CI/`opencode.jsonc`/`.opencode/`/`AGENTS.md`, shell,
  Tarefas ou Admin; a mudança de produção é só foco/estabilidade do resumo. Evidência: §13.1 e `git diff --stat`.
- [x] **CA-web6** — Build de produção sem WARNING novo e sem dependência nova. Evidência: §13.7.
- [x] **CA-web7** — Checklist §8 verificável, com dono/gatilho para o que não foi implementado (P1–P15 preservadas).
  Evidência: §13.4 e checklist §8.
- [x] **CA-web8** — Roteiro manual honesto sobre o que **não** é automatizado. Evidência: §13.2/§13.3 e
  `docs/financas/E2E-WEB.md` §8.
- [ ] **CA-web9** — Execução manual no navegador/leitor de tela e assinatura da frente Web na janela de release
  (8.2/8.4/8.8/8.12). **Pendente:** depende de ensaio com a flag ligada e do dono.
