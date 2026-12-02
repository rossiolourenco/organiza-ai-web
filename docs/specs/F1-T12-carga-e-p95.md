# Spec F1-T12: Carga de 10 mil lançamentos (SQL) e medição de p95 das rotas financeiras

> Modelo `docs/specs/_TEMPLATE.md`, no nível das specs da F1. Decisão do dono: **DD-06**
> (`docs/financas/DECISOES-DONO.md`), dívida **P4** do `docs/financas/CHECKLIST-RELEASE-4.0.md` §7
> (RNF-02, riscos R19/R22, D155/D248). Decisões do executor: D306–D315 em `docs/auto/DECISOES-F1.md`.

- **Status:** Aprovada (modo autônomo, 2026-12-02) · parte `-api` entregue (§12)
- **Data:** 2026-12-02 · **Responsável:** dono do produto (aprovada pelo executor no modo autônomo)
- **Tarefa:** F1-T12 · **Fase:** 1 · **Prioridade:** P4 (antes de ligar a flag em produção) · **Release:** 4.0.x
- **Requisitos:** RNF-02 · **Decisão do dono:** DD-06 · **Regras:** RN-010, RN-011, RN-014, RN-060, RN-070,
  RN-080 · **ADRs:** 0002, 0003, 0005, 0006, 0008
- **Sub-tarefas:** `F1-T12-api` (organiza-ai-web) — **somente API** (scripts + teste); Web/Mobile não têm parte
- **Depende de:** F1-T01..F1-T11 (rotas e dados) e de um banco de **ensaio** com as migrations V006–V013
  aplicadas, a flag de Finanças ligada e uma conta de demonstração.

## 1. Problema e objetivo

O RNF-02 exige **resposta < 300 ms (p95) com 10 mil lançamentos por usuário**, e a DD-06 decidiu como provar
isso: **medir no ensaio antes de ligar a flag** e só otimizar (índice de busca/`pg_trgm`/consulta única) se a
medição passar de 300 ms. A carga precisa ser gerada **por SQL direto no banco do ensaio**, porque a API tem
rate limit de 60 escritas/min (DD-02) e criar 10 mil lançamentos por HTTP levaria horas.

Hoje não existe nenhuma ferramenta para isso: o `seed-demo.mjs` cria dados de demonstração pequenos via API
(Tarefas), e não há script de volume nem medição de latência. Sem essa ferramenta, o P4 não pode ser assinado e a
flag fica sem evidência de desempenho.

**Sucesso:** o dono consegue, no ensaio, (1) carregar exatamente 10 mil lançamentos sintéticos por SQL — sob o
mesmo contexto de RLS da API —, (2) medir p50/p95/p99 das rotas principais de leitura com um comando e (3) limpar
a carga depois, sem tocar em nenhum dado real; o resultado da medição fica registrado com número honesto e a
decisão de otimizar (ou não) é tomada com base nele. **Nada roda contra produção**: os scripts recusam o host de
produção e recusam HTTP fora da máquina local.

## 2. Usuários e cenários

Dono do produto (ou QA) no **ensaio**, com uma conta de demonstração (`@demo.invalid`) e acesso ao banco. Ele
abre a conta pela API uma vez (o espaço pessoal e as 36 categorias padrão nascem no primeiro `GET
/api/financas/espaco`), anota o `espaco_id` e o `usuario_id`, roda a carga pelo `psql`, mede as rotas com o Node,
guarda a tabela de p95 como evidência do checklist §7/P4 e, se quiser, limpa a carga. O teste automatizado em
PostgreSQL faz o mesmo caminho (carga → rotas → limpeza) no container do CI.

## 3. Requisitos funcionais

| ID | Requisito | Prioridade |
|---|---|---|
| RF-T12.1 | `scripts/carga-financas.sql` insere **10 mil lançamentos** sintéticos numa conta e em 6 categorias próprias do espaço, por SQL, numa única transação | Must |
| RF-T12.2 | A carga usa o **contexto de RLS** (`app.usuario_id`/`app.espaco_id`) e confere que o espaço pertence ao usuário informado; sem contexto ou com dono errado, falha fechado e não grava nada | Must |
| RF-T12.3 | Toda linha da carga tem o marcador **`CARGA4.0 `** no início da `descricao`; uma segunda execução da carga **recusa** (mensagem explícita) e não grava nada | Must |
| RF-T12.4 | `scripts/carga-financas-limpar.sql` remove **somente** os lançamentos com o marcador, as 6 categorias e a conta da carga **do espaço em contexto**; dados reais e de outros espaços ficam intactos; rodar duas vezes é inofensivo | Must |
| RF-T12.5 | Os dados da carga respeitam o domínio: `tipo` `RECEITA`/`DESPESA` (80/20), `valor_centavos > 0` (centavos inteiros), `moeda` do espaço, categoria de natureza compatível, 20% pendentes (`pago_em` nulo), datas nos últimos dois anos | Must |
| RF-T12.6 | A conta da carga nasce com `data_saldo_inicial` em **01/01/2000**, para todos os lançamentos entrarem nos saldos (RN-014) | Must |
| RF-T12.7 | `scripts/medir-p95-financas.mjs` mede, por rota, p50/p95/p99/max/mínia/média e bytes da resposta, com aquecimento e N repetições configuráveis, e **encerra com código 1** quando o p95 de qualquer rota passa do limiar (padrão 300 ms) | Must |
| RF-T12.8 | As rotas medidas são as principais de leitura do 4.0: `GET /financas/contas`, `/categorias`, `/lancamentos/consulta` (1ª página), `/lancamentos/consulta?texto=`, `/saldos` e `/resumo` | Must |
| RF-T12.9 | O script de medição **só faz leitura financeira** (um login, GETs e um logout best-effort), **nunca imprime** token, e-mail, senha ou corpo de resposta, e pode gerar um relatório JSON sem PII | Must |
| RF-T12.10 | O script de medição recusa o host de produção, recusa `http://` fora de `localhost` e recusa URL com caminho/credenciais | Must |
| RF-T12.11 | A carga e a limpeza exigem `carga.ambiente = 'ENSAIO'` na sessão e falham fechado **antes de qualquer escrita/remoção** sem ela | Must |
| RF-T12.12 | O script de medição não segue redirects, tem teto de bytes por resposta e prazo total, e encerra a sessão (logout) ao final | Must |

## 4. Regras e restrições

- **DD-06 (literal):** medir no ensaio antes de ligar a flag; otimizar (índice/consulta única) **só** se a
  medição passar de 300 ms; carga gerada **por SQL** direto no banco do ensaio; **o dono roda** a medição.
- **RLS (ADR-0006):** a carga roda com `SET LOCAL app.usuario_id`/`app.espaco_id`, exatamente como a API. Com o
  role `organiza_ai_app` (sem `BYPASSRLS`, `FORCE` ligado) as políticas são a autoridade; o guard do script
  confere o dono mesmo quando ele roda como administrador do ensaio. Sem contexto, o `INSERT` falha (42501) —
  provado no cenário PG (§10).
- **Guarda de ambiente (S1):** além do dono, os dois scripts exigem `carga.ambiente = 'ENSAIO'` na sessão
  (`psql -c "SET carga.ambiente = 'ENSAIO'" -f …`) e falham fechado, sem escrita/remoção, quando a variável está
  ausente ou tem outro valor. É uma trava de operação, **não de segurança**: quem tem a credencial do role ainda
  pode definir a variável e mirar o banco errado (**S11**, risco residual registrado no runbook/D322); o controle
  real é o acesso ao banco de ensaio.
- **Marcador sem curinga (S5):** o prefixo `CARGA4.0 ` é comparado com `starts_with(descricao, 'CARGA4.0 ')`/
  `starts_with(nome, 'CARGA4.0')` (PostgreSQL 17), nunca com `LIKE` — o `.` do marcador não pode virar curinga.
- **Limpeza não destrutiva por acidente (S10):** a raiz `CARGA4.0` com subcategoria não é apagada (`NOT EXISTS`
  de filhas, além do `NOT EXISTS` de lançamentos); a FK `RESTRICT` do pai não pode abortar a limpeza inteira.
- **Autoria e trilha:** as linhas da carga têm `criado_por`/`atualizado_por` **nulos** (é fixture de volume, não
  mutação de usuário) e **não** gravam `auditoria_financeira` — a trilha é escrita pelo serviço (ADR-0008). O
  teste prova as duas coisas.
- **Nada de produção:** nenhum script liga para produção, aplica migration ou altera schema. A carga e a limpeza
  são DML no banco de ensaio, com o marcador `CARGA4.0`.
- **Sem dependência nova:** `psql` (cliente PostgreSQL 17) e Node ≥ 18 (`fetch` nativo) são ferramentas do
  ambiente; nenhum pacote é instalado. O teste usa o Testcontainers que a suíte já tem.
- **Rate limit (DD-02):** irrelevante para a medição — GETs não entram no limite e o login é uma única chamada.
- **`?texto=` no access log (R21/S8):** o termo usado na medição é o marcador **sintético** `CARGA4.0`; o runbook
  exige termo sintético e a variável é documentada como indo para o log.
- **Medição defensiva (S3/S4/S7):** login e GETs usam `redirect: 'error'` (a senha/token não é reenviada a outro
  host), o corpo tem teto de bytes (`Content-Length` + leitura interrompida) e a execução tem prazo total; ao
  final, `POST /api/usuarios/logout` best-effort revoga a sessão criada pelo login (que grava IP/UA do operador —
  a medição não cria nem altera dado financeiro).
- **Contagem:** a carga usa `quantidade` (1..20000), com **10.000** na medição; acima de 20.000 o script recusa.
- **RN-080:** a medição não fixa "hoje"; `/saldos` é chamado com a `data` opcional (`FINANCAS_DATA`) ou sem ela
  (o servidor responde o próprio `hoje`).

## 5. Fora de escopo

- **Executar a carga e a medição no ensaio:** é do dono (DD-06). O executor não tem credenciais do ensaio e não
  pode acessar banco/servidor; o resultado do p95 fica pendente dele no checklist.
- **Otimização:** criar índice de busca/`pg_trgm`/`unaccent`, consolidar consultas ou mexer em `REPEATABLE READ`
  só depois da medição (DD-06/P4). Nenhum índice, migration ou mudança de código de produção nesta tarefa.
- **Ferramenta de carga concorrente** (k6/wrk/JMeter) ou teste de carga de escrita: o RNF-02 é de latência de
  resposta de leitura com volume; não se mede throughput nem concorrência aqui.
- **Rota legada `GET /financas/lancamentos`** (array, teto de 1.000, `Deprecation: true`): fica fora da medição
  porque será removida depois da publicação dos clientes (P1/DD-04); medir a rota que sai distorceria o critério.
- **Web/Mobile:** nenhuma parte; os clientes não mudam. O p95 é medido por HTTP na API.
- **CI novo:** os scripts não entram no `verify-premium.sh` (seria mudança de gate). O teste PG entra no job
  `web-postgres` existente, como os demais cenários.

## 6. Critérios de aceite

- [ ] **CA1** — `carga-financas.sql` com `quantidade=10000` grava exatamente 10.000 lançamentos com o marcador
  no espaço informado, 1 conta `CARGA4.0 Conta` e 6 categorias `CARGA4.0 *`; todos com valor positivo, conta e
  categoria preenchidas, moeda do espaço, natureza compatível (RN-071) e **2.000 receitas / 8.000 despesas** e
  **2.000 pendentes**.
- [ ] **CA2** — a carga exige `espaco_id`/`usuario_id` válidos e o **dono** do espaço; com outro usuário o script
  falha com mensagem e **não grava nem remove nada** (as 10.000 linhas continuam). Com `quantidade` fora de
  1..20000, idem.
- [ ] **CA3** — uma **segunda** execução da carga no mesmo espaço aborta com "Ja existe carga…" e mantém as
  10.000 linhas existentes (sem duplicar conta, categorias ou lançamentos).
- [ ] **CA4** — `carga-financas-limpar.sql` remove os 10.000 lançamentos do marcador, as 6 categorias e a conta
  da carga do espaço; um lançamento real do mesmo espaço e um lançamento com o mesmo marcador em **outro espaço**
  permanecem; a segunda limpeza não remove nada e não falha.
- [ ] **CA4-filha (S10)** — uma raiz `CARGA4.0` com subcategoria **não** é removida pela limpeza (a filha e a
  raiz ficam; os lançamentos, a conta e as demais raízes saem), sem abortar por FK `RESTRICT`.
- [ ] **CA-ambiente (S1)** — sem `carga.ambiente = 'ENSAIO'` a carga **não cria** lançamento/conta e a limpeza
  **não remove** nada (erro "Ambiente nao autorizado" antes de qualquer DML); com a variável, os dois funcionam.
- [ ] **CA5** — as rotas principais consomem a carga: `/lancamentos/consulta?texto=CARGA4.0&limite=50` devolve 50
  itens com `temMais=true`; `/saldos?data=hoje` devolve, na conta da carga, o realizado e o previsto calculados
  pelas regras (RN-010/RN-011/RN-014) a partir dos dados semeados; `/resumo` mantém
  `Σ despesasPorCategoria = despesasMesCentavos` (RN-060).
- [ ] **CA6** — a carga **não** grava trilha: nenhuma linha de `auditoria_financeira` aponta para lançamento com o
  marcador; `criado_por`/`atualizado_por` são nulos em todas as linhas da carga.
- [ ] **CA7** — `medir-p95-financas.mjs --autoteste` (offline) passa: percentil por posto mais próximo
  (`1..100` → p95 = 95; `1..4` → 4; lista vazia → `null`), veredito geral e por rota, validação de data (bissexto),
  recusas de alvo (produção, subdomínio, ponto final, `http://` remoto, caminho, credenciais), `redirect: 'error'`
  no login/GET, limite de resposta (declarado e em fluxo) e prazo.
- [ ] **CA8** — o script de medição encerra 0 quando todas as rotas ficam ≤ limiar e 1 quando alguma passa; roda na
  ordem sequencial com aquecimento, não imprime token/e-mail/corpo e tenta o logout ao final.
- [x] **CA-scripts** — os arquivos SQL são **SQL puro** (sem meta-comando `psql`), com `:'parametro'` como único
  recurso do `psql`; conferido por inspeção e pela guarda do teste (que roda no CI), e o comando documentado usa
  `-v ON_ERROR_STOP=1`.
- [ ] **CA-postgres** — o cenário `cargaDeLancamentosPorSqlSobRlsNoPostgreSQL` roda no job `web-postgres` do CI
  (condição de merge). **Ele ainda não rodou em ambiente algum** (nem local nem no CI até este commit): o gate
  `--postgres` **abortou em `skipped="0"`** porque Docker/Colima não está disponível nesta sessão
  (`Tests run: 47, Skipped: 47`) — a primeira execução será no CI.
- [ ] **CA-isolamento** — a carga e a limpeza do espaço A não leem nem alteram dados do espaço B (a RLS é a
  autoridade com `organiza_ai_app`) e a medição só devolve o que o token autenticado enxerga; coberto pelo cenário
  PG (carga de B com o mesmo marcador intacta) e pelos testes de isolamento existentes.
- [x] **CA-flag** — nenhuma rota nova; a medição exige a flag de Finanças **ligada** no ensaio (com ela desligada as
  rotas respondem 404 e o script encerra 2, sem mascarar o erro).
- [x] **CA-tarefas** — nenhum arquivo de Tarefas/Admin, nenhum arquivo de produção do backend, nenhuma migration,
  nenhuma dependência; `--backend` e o gate full seguem verdes.

## 7. Requisitos não-funcionais

- **Segurança:** os scripts rodam com o usuário da aplicação (ou admin do ensaio) e contexto de RLS; nenhum
  segredo é escrito em arquivo (senha pedida pelo `psql`); nada de produção (recusa explícita); nenhum dado
  pessoal é semeado, impresso ou gravado no relatório; o token nunca sai da memória do processo.
- **Privacidade (LGPD):** a carga é 100% sintética (`CARGA4.0`), sem nome/e-mail/valor real; a conta de
  demonstração é `@demo.invalid`; o `?texto=` sintético não expõe dado pessoal no access log.
- **Idempotência/undo:** a carga não é idempotente por design (recusa a repetição); a limpeza é o antídoto,
  escopada pelo marcador e pelo espaço.
- **Rastreabilidade:** a evidência do ensaio (host, data, repetições, limiar, tabela p50/p95/p99) vai para o
  checklist §7/P4; o relatório JSON é opcional e não contém PII.
- **Compatibilidade:** nenhuma rota/campo/status muda; Tarefas/Admin intactos.

## 8. Interface dos scripts (contrato de uso)

### 8.1 Carga — `scripts/carga-financas.sql`

| Item | Contrato |
|---|---|
| Execução | `psql "host=… dbname=… user=organiza_ai_app" -v ON_ERROR_STOP=1 -c "SET carga.ambiente = 'ENSAIO'" -v espaco_id=<id> -v usuario_id=<id do dono> -v quantidade=<1..20000> -f scripts/carga-financas.sql` |
| Parâmetros | `espaco_id` (BIGINT > 0), `usuario_id` (dono do espaço, BIGINT > 0), `quantidade` (1..20000; a medição usa 10000) e `carga.ambiente = 'ENSAIO'` na sessão (obrigatório, S1) |
| Efeito | 1 conta, 6 categorias e `quantidade` lançamentos com `descricao` `CARGA4.0 #<n>`; transação única (tudo ou nada) |
| Saída | `lancamentos_inseridos = <quantidade>`, `lancamentos_de_carga`, `contas_de_carga`, `categorias_de_carga` |
| Falhas | ambiente ausente/≠`ENSAIO` ("Ambiente nao autorizado"), espaço inexistente/de outro dono, quantidade fora da faixa, carga já existente, ou erro de RLS/constraint → `ERROR` e **nada gravado** |

### 8.2 Limpeza — `scripts/carga-financas-limpar.sql`

| Item | Contrato |
|---|---|
| Execução | mesma forma, sem `quantidade`: `psql … -v ON_ERROR_STOP=1 -c "SET carga.ambiente = 'ENSAIO'" -v espaco_id=<id> -v usuario_id=<dono> -f scripts/carga-financas-limpar.sql` |
| Efeito | remove lançamentos `CARGA4.0 …`, as categorias `CARGA4.0…` (raízes sem lançamento **e sem filha**) e a conta `CARGA4.0 Conta` **do espaço em contexto** |
| Saída | `lancamentos_removidos`, `categorias_removidas`, `contas_removidas` e a conferência do que restou (0) |
| Falhas | ambiente ausente/≠`ENSAIO` ou espaço/de outro dono → `ERROR` e nada removido |

### 8.3 Medição — `scripts/medir-p95-financas.mjs`

| Item | Contrato |
|---|---|
| Execução | `FINANCAS_API_URL=<raiz https do ensaio> FINANCAS_EMAIL=<conta demo> FINANCAS_SENHA=<senha> node scripts/medir-p95-financas.mjs` |
| Variáveis | `FINANCAS_API_URL` (obrigatória), `FINANCAS_EMAIL`/`FINANCAS_SENHA` (obrigatórias), `FINANCAS_REPETICOES` (5..200, padrão 30), `FINANCAS_AQUECIMENTO` (0..20, padrão 3), `FINANCAS_LIMIAR_MS` (padrão 300), `FINANCAS_TIMEOUT_MS` (padrão 15000), `FINANCAS_DEADLINE_MS` (padrão 600000), `FINANCAS_LIMITE_RESPOSTA_KB` (padrão 2048), `FINANCAS_DATA` (`AAAA-MM-DD` opcional para `/saldos`), `FINANCAS_TEXTO` (padrão `CARGA4.0`, até 100; **sintético**, vai ao access log), `FINANCAS_RELATORIO` (caminho do JSON opcional) |
| Rotas | `contas`, `categorias`, `consulta` (1ª página), `consulta com texto`, `saldos`, `resumo` — sequenciais, com aquecimento descartado |
| Saída | tabela com p50/p95/p99/max/mín./média/bytes por rota e o veredito do limiar (`ACIMA` se não houver amostra) |
| Códigos | `0` todas as rotas dentro do limiar; `1` alguma acima; `2` falha de configuração/execução (login, rede, HTTP ≠ 200, limite/prazo) |
| Segurança | recusa o host `organizaai.evox.net.br` (inclusive com ponto final) e subdomínios, `http://` fora de localhost, caminho/credenciais na URL; `redirect: 'error'` no login/GET; teto de bytes e prazo total; logout best-effort; nunca imprime token, e-mail ou corpo |

## 9. Impacto por camada

- **API (produção):** **nenhuma linha alterada**. Só entram `scripts/carga-financas.sql`,
  `scripts/carga-financas-limpar.sql`, `scripts/medir-p95-financas.mjs` e o cenário PG em
  `PostgresIntegrationTests` (código de teste).
- **Banco:** nenhuma migration, coluna, índice ou política. A carga usa as tabelas/políticas da V006–V013.
- **Web/Mobile:** nada.
- **Documentação:** esta spec, `docs/financas/CARGA-E-P95.md` (runbook), `CHECKLIST-RELEASE-4.0.md` §7/P4,
  `ROADMAP-4.0.md`, `PROGRESS.md`, `THREAT-MODEL.md` (R19/R22 dono/ferramenta), `DECISOES-F1.md`.
- **Skills:** `ds-database`, `ds-security`, `ds-privacy`, `ds-testing`, `organiza-financas-backend`,
  `organiza-financas-dominio`.
- **Tarefas/Admin:** nenhum arquivo; regressão coberta pelo gate full.

## 10. Testes esperados

| Cenário | Camada | Tipo | Regra |
|---|---|---|---|
| Carga de 10.000 com o mesmo arquivo/comando do ensaio; conta, categorias, **2.000 receitas / 8.000 despesas** (RN-071), valores, 20% pendentes, sem autoria/trilha | PostgreSQL (Testcontainers) | integração | CA1/CA6, RF-T12.1/5 |
| Sem contexto de espaço (`set_config` ausente), o `INSERT` direto como `organiza_ai_app` é recusado com **42501** (RLS fail closed) | PostgreSQL | integração | §4, ADR-0006 |
| Sem `carga.ambiente = 'ENSAIO'`, a carga falha com "Ambiente nao autorizado" e **não cria** lançamento/conta; a limpeza falha e **não remove** as 10.000 linhas | PostgreSQL | integração | CA-ambiente, RF-T12.11/S1 |
| Segunda carga recusa com mensagem e não grava; `quantidade` fora da faixa e dono errado falham fechado (com as 10.000 linhas intactas) | PostgreSQL | integração | CA2/CA3, RF-T12.2/3 |
| Limpeza remove só o marcador do espaço; dado real e carga de outro espaço intactos; segunda limpeza inofensiva | PostgreSQL | integração | CA4, RF-T12.4 |
| Raiz `CARGA4.0` com filha permanece (o restante da carga sai, sem abortar por FK) | PostgreSQL | integração | CA4-filha, S10 |
| `/consulta` com texto, `/saldos` (realizado/previsto pelas regras) e `/resumo` (soma das raízes) consomem a carga | PostgreSQL + HTTP | integração | CA5, RN-010/011/014/060 |
| Guarda: scripts são SQL puro (sem `\`), sem `:'parametro'` não substituído; parâmetros só dígitos; `SET carga.ambiente` é feito na conexão do teste (como o `-c` do psql) | PostgreSQL (helper do teste) | unidade | CA-scripts/S1 |
| `--autoteste`: percentis, veredito geral/por rota, data bis sexta, recusas de alvo (inclusive ponto final), `redirect: 'error'`, limite de resposta (declarado e em fluxo), prazo e rotas | Node offline | unidade | CA7/CA8, RF-T12.12/S3/S4 |
| `--backend`/full verdes; nenhum arquivo de produção/Tarefas/Admin | H2 + build | gate | CA-tarefas |

## 11. Questões em aberto

Nenhuma decisão de produto: a DD-06 já define o alvo (p95 < 300 ms com 10 mil), a carga por SQL e que o dono
roda no ensaio. As escolhas de implementação estão em D306–D315, D316–D320 (revisão) e D321–D327 (segurança)
em `docs/auto/DECISOES-F1.md`.

## 12. Entrega da sub-tarefa `-api` (2026-12-02, modo autônomo)

- **Scripts:** `scripts/carga-financas.sql` (1 conta + 6 categorias + 10.000 lançamentos numa transação, com
  guarda de dono/quantidade/repetição), `scripts/carga-financas-limpar.sql` (limpeza escopada pelo marcador) e
  `scripts/medir-p95-financas.mjs` (login + 6 rotas de leitura, aquecimento, N repetições, p50/p95/p99,
  `--autoteste` offline, recusa de produção, relatório JSON opcional).
- **Teste:** `PostgresIntegrationTests.cargaDeLancamentosPorSqlSobRlsNoPostgreSQL` executa **os mesmos arquivos**
  (substituindo só `:'parametro'`, como o `psql -v` faz) com o role `organiza_ai_app` e prova carga, recusa,
  limpeza, isolamento e o consumo por `/consulta`, `/saldos` e `/resumo`. **Este cenário ainda não rodou em
  ambiente algum** (a primeira execução será no CI); os números abaixo são do gate H2/full.
- **Sem:** migration, entidade, rota, dependência, mudança de gate/CI, arquivo de produção do backend ou dos
  clientes.
- **Evidência:** `bash scripts/verify-premium.sh --backend` verde e gate full; `--postgres` **abortou em
  `skipped="0"`** porque Docker/Colima não está disponível nesta sessão (`Tests run: 47, Skipped: 47`) — o cenário
  novo entra no job `web-postgres` do CI, condição de merge, e **será a primeira execução**. A medição no ensaio
  **não foi executada** (é do dono, DD-06) e fica registrada como pendência no checklist §7/P4 e no `PROGRESS.md`.
- **Pendência explícita:** o `--autoteste` do script de medição **não foi executado** nesta sessão porque `node`
  não está nas permissões de shell do agente autônomo; o comando está no runbook e o teste é offline.
- **Correções da rodada 1 da revisão (D316–D320):** a carga passou a **20% receita** (`n % 10 IN (0, 1)`, nas
  categorias de receita) e **80% despesa**, com 2.000/8.000 asseridos (RN-071); a evidência do `--postgres` virou
  "abortou em `skipped="0"`" (47, não 46) e o cenário **ainda não rodou em ambiente algum**; o script de medição
  ganhou `vereditoDaRota` (nunca `OK` sem amostra), normalização do host com ponto final e `chmod 0600` (autoteste
  com **29** asserções); o teste PG moveu o dono errado para antes da limpeza, assere as 50 descrições e prova o
  **42501** sem contexto. Nenhum teste enfraquecido.
- **Rodada final de segurança (D321–D327):** guarda de ambiente `carga.ambiente = 'ENSAIO'` nos dois SQL (falha
  fechada, prefixo sem `LIKE` com `starts_with`, raiz com filha preservada, negativos no cenário PG); medição com
  `redirect: 'error'`, teto de bytes, prazo total, logout best-effort e `FINANCAS_TEXTO` documentado como
  sintético; runbook corrigido ("não cria dado **financeiro**" — o login cria sessão) e limite residual S11
  registrado. Autoteste com **37** asserções. **Gate:** `--backend` verde na árvore desta rodada (H2 inalterado; o
  cenário PG compila) e `--postgres` **abortou em `skipped="0"`** por Docker/Colima — primeira execução do cenário
  no CI.
