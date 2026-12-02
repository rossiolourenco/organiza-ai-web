# Migrações — Organiza Aí 3.0

O backend permanece com `ddl-auto=validate`. Nenhuma migração é executada automaticamente e nenhuma conexão com o Supabase foi feita neste trabalho.

## Ordem de aplicação

1. Fazer backup do ambiente de destino e ensaiar em cópia PostgreSQL.
2. Executar **uma vez** `V002__mobile_produtividade.sql` (se ainda não aplicada).
3. Executar **uma vez** `V003__premium_produtividade.sql`.
4. Executar **uma vez** `V004__admin_rbac_seguranca_firewall.sql`.
5. Executar **uma vez** `V005__planejamento_foco.sql` (3.3.1; se ainda não aplicada).
6. Criar o usuário de banco da aplicação (`organiza_ai_app`, sem dono e sem `BYPASSRLS`) e conceder os
   privilégios mínimos — `docs/DEPLOY-VM-POSTGRESQL.md` §2.1. **Antes da V006/V008/V009/V010/V011**: os `GRANT`
   dessas migrations só rodam quando o role já existe (`IF EXISTS (pg_roles)`). Criar a role depois deixa
   `contas_financeiras`, `categorias_financeiras`, `lancamentos`, `auditoria_financeira` e `chaves_idempotencia`
   sem privilégio (erro `42501` no smoke test) e induz a um `GRANT ALL` que reabre a trilha append-only. Se a
   V008/V009/V010/V011 já tiverem sido aplicadas sem a role, repita o bloco idempotente de `GRANT`s da §2.1 antes
   de subir o backend.
7. Executar **uma vez** `V006__financas_base.sql` **antes** de subir a API da 4.0 (a API valida o schema com
   `ddl-auto=validate`; sem a V006 o backend não inicia).
8. Executar **uma vez** `V008__financas_idempotencia_auditoria.sql` (aditiva: `auditoria_financeira` e
   `chaves_idempotencia`, com RLS e `GRANT` próprio). **Antes do jar 4.0**; pode entrar junto da V006.
9. Executar **uma vez** `V009__financas_contas.sql` (aditiva: `contas_financeiras`, com RLS `FORCE`, políticas
   por `app.espaco_id` e `GRANT` próprio). **V009 antes do jar 4.0** — o jar com `ContaFinanceira` não sobe sem a
   tabela (`ddl-auto=validate`); pode entrar junto da V006/V008.
10. Executar **uma vez** `V010__financas_categorias.sql` (aditiva: `categorias_financeiras`, com RLS `FORCE`,
    quatro políticas por `app.espaco_id`, índices únicos e `GRANT` próprio). **V010 antes do jar 4.0** — o jar
    com `CategoriaFinanceira` não sobe sem a tabela (`ddl-auto=validate`); pode entrar junto da V006/V008/V009.
11. Executar **uma vez** `V011__financas_lancamentos.sql` (aditiva: `lancamentos`, RLS `FORCE`, 4 políticas com
    a autoria técnica nas duas colunas, FKs compostas por espaço `RESTRICT`, trigger de defesa da trilha e a
    exceção de expurgo da trilha), **antes do jar 4.0** — o
    jar com `LancamentoFinanceiro` não sobe sem a tabela (`ddl-auto=validate`); **depois** da V009/V010 (a FK
    composta usa o `UNIQUE (espaco_id, id)` de contas e as categorias).
12. Executar **uma vez** `V012__financas_transferencias.sql` (aditiva: colunas de transferência, CHECKs e índice
    único parcial em `lancamentos`; nenhuma tabela, política ou `GRANT` novo), **antes do jar 4.0** — a validação do
    `LancamentoFinanceiro` exige as colunas; **depois** da V011. Pode entrar junto da V006/V008/V009/V010/V011.
13. Executar **uma vez** `V013__financas_ajustes.sql` (aditiva: coluna `direcao_ajuste`, CHECK do tipo ampliado para
    incluir `AJUSTE` e três CHECKs da linha de ajuste; nenhuma tabela, política ou `GRANT` novo), **antes do jar
    4.0** — a validação do `LancamentoFinanceiro` exige a coluna; **depois** da V011/V012. Pode entrar junto da
    V006/V008/V009/V010/V011/V012.
14. Subir o backend com `DB_USERNAME=organiza_ai_app` e `DB_PASSWORD=<segredo-da-aplicacao>` (as
    V006/V008/V009/V010/V011/V012/V013 já aplicadas; a V007 ainda não).
15. Executar **uma vez** `V007__financas_rls.sql` **depois** do backend novo no ar (a migration liga `FORCE ROW
    LEVEL SECURITY` em `espacos`/`espaco_membros`; ver a ordem da janela em `docs/DEPLOY-VM-POSTGRESQL.md` §3.1).
    É a única migration que fica para o fim da janela.
16. Implantar o Web atualizado junto do backend. O login mantém `id/nome/email` e acrescenta `token`;
    as requisições exigem `Authorization: Bearer ...`. Sessões antigas exigem novo login.
17. Provisionar o primeiro SUPER_ADMIN com `ADMIN_BOOTSTRAP_EMAIL` e `ADMIN_BOOTSTRAP_PASSWORD`.
18. Validar cadastro, login, CRUD, lixeira, hábitos, exclusão de categoria, recorrência, console `/admin`,
    `GET /api/financas/espaco`, o CRUD de contas/categorias/lançamentos/transferências/ajustes (com a flag ligada no
    ensaio) e a exclusão de conta. Faça o smoke test do CRUD **antes** da V007 (backend novo +
    V006/V008/V009/V010/V011/V012/V013) e repita espaço/CRUD/exclusão **depois** dela. A rotina de expurgo de PII roda
    1 h após o start (flag ligada).

## V002 — sessões, detalhes e histórico

Adiciona `sessoes`, `tarefa_conclusoes` e os campos `tarefas.detalhes` / `tarefas.proxima_gerada`.
Não há renomeação, exclusão ou backfill de dados pessoais. `detalhes` é JSON validado pelo serviço,
armazenado em TEXT para manter compatibilidade PostgreSQL/H2. O Web antigo não envia esse campo e o
serviço preserva seu valor.

## V003 — lixeira e hábitos

- `tarefas.excluida_em`: exclusão lógica reversível. Registros antigos permanecem com `NULL` e continuam visíveis.
  A listagem normal filtra `excluida_em IS NULL`; a lixeira lista os demais.
- `habitos`: hábitos por usuário (`DIARIA`/`SEMANAL`, meta de 1 a 7 dias por semana, cor, ativo).
- `habito_registros`: um registro por hábito e data civil, garantido por `UNIQUE (habito_id, data)`;
  repetir a mesma data é idempotente. Excluir o hábito remove seus registros por cascata.
- Índices adicionais para lixeira e consultas de hábitos.

O script é aditivo, usa `IF NOT EXISTS` e não remove dados. O teste `MigrationTests` executa
`schema.sql`, V002 e V003 em **H2 modo PostgreSQL**, insere e lê hábitos, preserva uma tarefa anterior e
verifica `ON DELETE SET NULL`. Isso não substitui ensaio em PostgreSQL real.

## Reversão

Para reverter a aplicação, mantenha as estruturas aditivas no banco e restaure as versões coordenadas dos
clientes/backend. Isso preserva os novos dados. Não é fornecido rollback que apague sessões, detalhes,
histórico, lixeira ou hábitos. Voltar ao backend 1.x restaura a confiança indevida em `usuarioId`.

## Lixeira

- `DELETE /api/tarefas/{id}` move para a lixeira e retorna 204.
- `GET /api/tarefas/lixeira` lista apenas itens removidos do usuário autenticado.
- `POST /api/tarefas/{id}/restaurar` devolve a tarefa à listagem.
- `DELETE /api/tarefas/{id}/definitivo` só funciona para item já na lixeira e apaga também checklist,
  etiquetas, histórico e recorrência associada.
- Itens na lixeira não aparecem em listagens, filtros, indicadores ou no Kanban.
- A restauração preserva o estado anterior (status, prazo e detalhes). A interface oferece "Desfazer" após excluir.

## Hábitos

- `GET/POST /api/habitos`, `PUT/DELETE /api/habitos/{id}`.
- `POST /api/habitos/{id}/registros` com `{ "data": "AAAA-MM-DD" }` é idempotente.
- `DELETE /api/habitos/{id}/registros?data=AAAA-MM-DD` remove o registro.
- Datas são civis, sem conversão UTC. A sequência é calculada no cliente, sempre a partir dessas datas.
- A meta semanal é a referência para hábitos diários e semanais; a frequência altera a unidade da sequência.

## Recorrência e histórico

- A primeira transição para CONCLUIDA de uma ocorrência recorrente gera exatamente uma próxima tarefa na mesma transação.
- Bloqueio pessimista e `proxima_gerada` persistido impedem duas gerações concorrentes.
- Prazo é DATE civil. Fuso IANA é obrigatório na recorrência e identifica o contexto do horário opcional.
- Próximo prazo = prazo anterior + 1 dia / 1 semana / 1 mês, com ajuste ao último dia válido.
- Excluir uma tarefa (para a lixeira ou definitivamente) não apaga a ocorrência seguinte já gerada.
- Cada transição não-concluída → concluída acrescenta um instante UTC ao histórico; repetir enquanto concluída não duplica.
- Tarefas na lixeira mantêm o histórico até a exclusão definitiva.

## Sessão

Tokens aleatórios de 256 bits, somente hash SHA-256 armazenado, validade de sete dias, revogação em logout
online. Em produção, usar HTTPS. Não registrar tokens.


## V004 — Admin 1.0

Adiciona RBAC, status de conta, bloqueio temporário, auditoria, tentativas de login, política de
segurança, firewall DEMO e estado de monitoramento persistido.

- `usuarios`: `papel`, `status`, `bloqueado_ate`, `motivo_bloqueio`, `ultimo_login_em`,
  `senha_alterada_em`, `deve_trocar_senha`.
- `sessoes`: criação, último uso, revogação, IP e user agent.
- Novas tabelas: `tentativas_login`, `auditoria_admin`, `politicas_seguranca`,
  `firewall_regras`, `firewall_historico`, `firewall_snapshots`, `firewall_estado`.
- Linhas singletons: `politicas_seguranca(1)` e `firewall_estado(1)`.
- Nenhuma coluna existente é removida. Usuários antigos passam a `USER/ATIVO`.

O teste `MigrationTests` aplica V004 após V002/V003 e valida papel/status, firewall, auditoria e
política. O console exige essa migração antes de iniciar com `ddl-auto=validate`.

### Provisionamento do primeiro SUPER_ADMIN

Não existe endpoint público. Use variáveis de ambiente no backend:

```bash
ADMIN_BOOTSTRAP_EMAIL=admin@seudominio.com
ADMIN_BOOTSTRAP_PASSWORD=...   # 12+, maiúscula, minúscula e número
ADMIN_BOOTSTRAP_NOME="Administrador"
```

O bootstrap só age se não existir SUPER_ADMIN ativo. Remova a senha do ambiente após o primeiro acesso.

### Rollback

Mantenha as estruturas aditivas. A reversão de aplicação deve restaurar backend/Web anteriores
coordenados; não há script destrutivo de rollback de V004.

## V005 — planejamento e foco centralizados (3.3.1)

- `planejamentos`: plano diário por usuário (`UNIQUE usuario_id+data`), itens em JSON, controle
  otimista por `versao` (409 em edição concorrente).
- `sessoes_foco`: sessões de foco concluídas, com vínculo opcional a `tarefas` (`ON DELETE SET NULL`).
- Aditiva e idempotente (`IF NOT EXISTS`). Não aplicada em produção nesta rodada.
- Consumida por `GET/PUT /api/produtividade/planejamento` e `GET/POST /api/produtividade/foco`.

## V006 — espaço financeiro (4.0)

- `espacos`: dono dos dados do módulo Finanças (ADR-0005). `dono_usuario_id` tem FK para `usuarios` **sem**
  cascade e `UNIQUE (dono_usuario_id)` — enquanto só existe o espaço pessoal, um espaço por usuário; é essa
  restrição que torna a criação automática idempotente sob concorrência.
- `espaco_membros`: vínculo usuário×espaço com PK composta `(espaco_id, usuario_id)`, `papel` restrito a
  `DONO/EDITOR/LEITOR` e FKs `ON DELETE CASCADE`.
- **Sem política RLS nesta migration.** A RLS, o `ContextoEspacoRls` e o usuário de banco sem `BYPASSRLS` são da
  F0-T06 (ADR-0006); as tabelas financeiras de negócio nascem na Fase 1, cada uma com sua política.
  **(Atualização F0-T06: as políticas de `espacos`/`espaco_membros` chegaram na `V007__financas_rls.sql`.)**
- Aditiva e idempotente (`IF NOT EXISTS`); nenhuma tabela existente é alterada. O `MigrationTests` aplica
  `schema.sql` + V002…V006 em H2 modo PostgreSQL e **exercita `espacos`/`espaco_membros`** (`UNIQUE`,
  `CHECK` de `papel` e `ON DELETE CASCADE`); a checagem explícita de existência de cada tabela é do
  `PostgresIntegrationTests`, ainda **pendente**: os testes foram ignorados neste ambiente pelo
  Testcontainers/Ryuk (Colima) e rodar o `--postgres` contra PostgreSQL real é **pré-requisito do release** —
  pendência registrada no `PROGRESS.md`.
- Consequência de deploy: a API da 4.0 com as entidades de `financas.model` exige a V006 aplicada antes de
  iniciar (`ddl-auto=validate`). A branch `release/3.3.1` não contém essa mudança.
- Consumida por `GET /api/financas/espaco` (cria no primeiro acesso) e por `DELETE /api/usuarios/conta`
  (remove os espaços em que o titular é o único dono e o retira dos demais).

## V007 — RLS do espaço financeiro (4.0, F0-T06)

- **Só PostgreSQL 17.** O H2 dos testes rápidos não implementa RLS nem `GRANT` de role: esta migration **não** é
  aplicada no `MigrationTests` (o guarda de conteúdo é o `RlsMigrationTests`, que lê o arquivo) e os testes de
  comportamento usam Testcontainers (`PostgresIntegrationTests`, que herda os cenários de
  `PostgresRlsIsolationTests` e conecta como `organiza_ai_app`).
- `ALTER TABLE espacos|espaco_membros ENABLE ROW LEVEL SECURITY` **e** `FORCE ROW LEVEL SECURITY` — o dono
  também fica sujeito às políticas, por isso a aplicação usa um usuário não-dono (ADR-0006).
- Contexto de sessão por transação (definido pelo `ContextoEspacoRls`, com `set_config(..., true)`):
  `app.usuario_id` (usuário autenticado), `app.espaco_id` (espaço ativo) e `app.transferencia_posse` (espaço cuja
  posse está sendo transferida; só a exclusão de conta define). Sem contexto, as políticas não casam nenhuma
  linha (fail closed).
- Políticas idempotentes (`DROP POLICY IF EXISTS` antes de `CREATE POLICY`), quatro por tabela:
  - `espacos`: leitura **só do dono** (`dono_usuario_id = app.usuario_id`), mais o espaço marcado em
    `app.transferencia_posse` — o PostgreSQL exige que a linha nova do `UPDATE` passe também na política de
    `SELECT`, e depois da troca o dono é outro usuário; sem `app.espaco_id` e sem consultar `espaco_membros` (é o
    que evita recursão entre as políticas); inserção com `WITH CHECK` do dono (bootstrap); atualização só do dono
    (`USING`), com `WITH CHECK` aceitando o novo dono apenas quando o espaço está em `app.transferencia_posse`;
    exclusão só do dono. Membro não apaga nem assume o espaço de outra pessoa.
  - `espaco_membros`: leitura dos próprios vínculos **ou** dos vínculos de um espaço do qual o usuário é dono;
    inserção/atualização só no espaço em contexto, no próprio usuário e em espaço do qual ele é dono (bloqueia
    auto-vínculo `DONO` em espaço alheio mesmo com contexto errado); exclusão dos próprios vínculos ou dos
    vínculos de espaço próprio. A marca de transferência **não** se aplica aqui: o titular remove só os próprios
    vínculos e não lê/escreve os do espaço que passou a ser de outra pessoa.
- `GRANT SELECT, INSERT, UPDATE, DELETE` em `espacos` (o UPDATE é da transferência de posse) e
  `SELECT, INSERT, DELETE` em `espaco_membros` (sem UPDATE: troca de papel da Fase 4 terá mecanismo próprio),
  mais `USAGE, SELECT` na `espacos_id_seq`, ao role `organiza_ai_app`, **se ele existir** (o role é criado pelo DBA
  no runbook `docs/DEPLOY-VM-POSTGRESQL.md` §2). Sem DDL, `TRUNCATE`, `REFERENCES` ou `BYPASSRLS`.
- **Aditiva e idempotente**; não altera coluna nem remove dado. Reverter a aplicação sem reverter a RLS exige o
  backend com `ContextoEspacoRls` (as políticas ficam); `NO FORCE`/`DISABLE` só como último recurso, com registro.
- **Ordem:** depois do backend com `DB_USERNAME=organiza_ai_app` no ar — ver `docs/DEPLOY-VM-POSTGRESQL.md` §3.1.
- **Atenção em migration/manutenção:** `FORCE` também vale para o dono. Um `UPDATE`/`DELETE` em tabela financeira
  rodando como `organiza_ai` (dono) **sem contexto** afeta 0 linhas em silêncio — não é "sem dados". Defina
  `set_config` na sessão ou use `postgres`/a role de backup para inspeção e correção manual.
- No H2 dos testes as variáveis de sessão são no-op, mas o guard de `ContextoEspacoRls` (transação, usuário antes
  do espaço e associação) continua valendo; rotas e contratos são os mesmos da V006.
- **Fase 4 (fora desta migration):** quando existir espaço compartilhado, a leitura de `espacos` para o membro e
  o `UPDATE` de `espaco_membros` (papel) entram em migration própria; hoje o contexto de `definirEspaco` exige
  espaço do qual o usuário é dono.

## V008 — auditoria financeira e idempotência (4.0, F0-T07)

- Cria **duas tabelas novas** (nenhuma tabela existente é alterada):
  - `auditoria_financeira` (append-only, ADR-0008): `id`, `espaco_id` (FK `ON DELETE CASCADE`),
    `ator_usuario_id` (FK `ON DELETE SET NULL`), `ocorrido_em`, `ip`, `user_agent`, `entidade`, `entidade_id`,
    `operacao` (`CRIAR/ALTERAR/EXCLUIR/ESTORNAR`) e `antes`/`depois` em `JSONB`.
  - `chaves_idempotencia` (RN-100/101): PK `(espaco_id, chave)`, `chave VARCHAR(80)`, `hash_requisicao CHAR(64)`
    (SHA-256 de operação + corpo canônico), `resposta JSONB NOT NULL` (envelope `{"status":..,"corpo":..}`) e
    `criado_em`; expurgo após 24 h por `DELETE` no contexto do espaço.
- **Só PostgreSQL 17.** O H2 não tem `JSONB`, RLS nem `GRANT` de role: a V008 **não** entra no `MigrationTests`
  (H2) e é exercitada pelo `PostgresIntegrationTests` (initdb do container). O comportamento da idempotência em
  H2 usa o espelho `backend/src/test/resources/financas/v008-h2.sql`, com **as mesmas colunas** (conferidas por
  `IdempotenciaBaseTests`) e `resposta` textual.
- RLS `ENABLE` + `FORCE` nas duas tabelas, políticas por `app.espaco_id` na mesma migration (ADR-0006):
  `auditoria_financeira` só `SELECT`/`INSERT` (a inserção exige `ator_usuario_id = app.usuario_id`; operação de
  sistema/job da Fase 2 terá política própria); `chaves_idempotencia` `SELECT`/`INSERT`/`DELETE`.
- `GRANT` ao role `organiza_ai_app` (se existir): `SELECT, INSERT` na trilha com
  `REVOKE UPDATE, DELETE, TRUNCATE` (**TRUNCATE não passa pela RLS**), `SELECT, INSERT, DELETE` nas chaves com
  `REVOKE TRUNCATE` e `USAGE, SELECT` na sequence da trilha. `organiza_ai_backup` recebe `SELECT` explícito, se
  existir.
- **Aditiva e idempotente**; não altera coluna nem remove dado. Nada no backend atual depende dela até a primeira
  criação financeira (F1-T01); pode ser aplicada junto da V007 na janela da 4.0.
- Consumida por `IdempotenciaFinanceira`/`TransacoesIdempotencia` (header `Idempotency-Key`) e, a partir da Fase 1,
  por `AuditoriaFinanceiraService.registrar(...)`.

## V009 — contas financeiras (4.0, F1-T01)

- Cria a primeira tabela de **negócio** do módulo: `contas_financeiras` (`id`, `espaco_id` FK `ON DELETE CASCADE`,
  `nome VARCHAR(80)`, `tipo VARCHAR(20)` com `CHECK` `CORRENTE/POUPANCA/CARTEIRA/INVESTIMENTO/OUTRA`,
  `saldo_inicial_centavos BIGINT` (pode ser negativo, RN-010), `data_saldo_inicial DATE`,
  `moeda CHAR(3) DEFAULT 'BRL'`, `cor VARCHAR(7)`, `icone VARCHAR(40)`, `arquivado_em TIMESTAMPTZ`,
  `criado_em`/`atualizado_em TIMESTAMPTZ`, `versao INTEGER DEFAULT 0`) e o índice
  `(espaco_id, arquivado_em, nome)`.
- **RLS na mesma migration** (ADR-0006): `ENABLE` + `FORCE`, quatro políticas por `app.espaco_id`
  (`SELECT`/`INSERT`/`UPDATE`/`DELETE`), `GRANT SELECT, INSERT, UPDATE, DELETE` ao `organiza_ai_app`,
  `REVOKE TRUNCATE` (não passa pela RLS), `USAGE, SELECT` na sequence e `SELECT` ao `organiza_ai_backup`, se
  existirem.
- **Só PostgreSQL 17** na parte de RLS/`GRANT` (`DO $$`): o H2 dos testes rápidos usa o schema gerado pelo
  Hibernate para `contas_financeiras` e o espelho da V008 para a trilha; a paridade de tipos é guardada por
  `ContasFinanceirasMapeamentoTests` e `ContasBaseTests`, e o comportamento real (políticas, `FORCE`, cascade)
  pelo `PostgresIntegrationTests`.
- **Aditiva e idempotente**; não altera coluna nem remove dado. Consumida por `GET/POST/PUT/DELETE
  /api/financas/contas` e por `/arquivar`/`/desarquivar` (F1-T01). A exclusão de conta apaga as contas do espaço
  em cascata.
- **Efeito no deploy:** o jar 4.0 com as entidades de `financas.model` exige a V009 aplicada **antes de subir**
  (`ddl-auto=validate`); como a migration é aditiva, aplique-a antes do jar (junto da V006/V008) e deixe só a V007
  para depois do backend novo (§3.1 do guia de deploy). O saldo realizado/previsto (F1-T05) e os lançamentos
  (F1-T03) ainda não leem a tabela.

## V010 — categorias financeiras (4.0, F1-T02)

- Cria `categorias_financeiras` (`id`, `espaco_id` FK `ON DELETE CASCADE`, `categoria_pai_id` FK autorreferente
  `ON DELETE RESTRICT`, `nome VARCHAR(60)`, `natureza VARCHAR(10)` com `CHECK` `RECEITA/DESPESA`,
  `cor VARCHAR(7)`, `icone VARCHAR(40)`, `arquivado_em TIMESTAMPTZ`, `criado_em`/`atualizado_em TIMESTAMPTZ`,
  `versao INTEGER DEFAULT 0`) e o índice `(espaco_id, natureza, categoria_pai_id, nome)`.
- **Dois níveis (RN-070):** a raiz tem `categoria_pai_id` nulo; a filha aponta para uma raiz. A natureza da filha
  é igual à da raiz (RN-071) e não muda. A FK do pai é `RESTRICT` — nenhuma exclusão de raiz apaga filhas em
  cascata; a exclusão de conta remove primeiro as filhas e depois as raízes em `ExclusaoContaFinancas`.
- **Unicidade (MODELO-DE-DADOS):** único `(espaco_id, categoria_pai_id, nome, natureza)` para filhas e único
  **parcial** `(espaco_id, nome, natureza) WHERE categoria_pai_id IS NULL` para raízes (o PostgreSQL trata `NULL`
  como distinto num índice único comum).
- **RLS na mesma migration** (ADR-0006): `ENABLE` + `FORCE`, quatro políticas por `app.espaco_id`
  (`SELECT`/`INSERT`/`UPDATE`/`DELETE`), `GRANT SELECT, INSERT, UPDATE, DELETE` ao `organiza_ai_app`,
  `REVOKE TRUNCATE`, `USAGE, SELECT` na sequence e `SELECT` ao `organiza_ai_backup`, se existirem.
- **Só PostgreSQL 17** na parte de RLS/`GRANT` (`DO $$`): o H2 dos testes rápidos usa o schema gerado pelo
  Hibernate para `categorias_financeiras` e o espelho da V008 para a trilha; a paridade de tipos é guardada por
  `CategoriasFinanceirasMapeamentoTests` e `CategoriasBaseTests`, e o comportamento real (políticas, `FORCE`,
  índice parcial, cascade) pelo `PostgresIntegrationTests`.
- **FK composta e auto-referência:** além da FK simples do pai (`RESTRICT`), a tabela tem
  `(espaco_id, categoria_pai_id) → categorias_financeiras(espaco_id, id) ON DELETE RESTRICT` (destino
  `UNIQUE (espaco_id, id)`) e `CHECK (categoria_pai_id IS NULL OR categoria_pai_id <> id)`. O pai precisa ser do
  mesmo espaço e uma categoria não pode ser pai de si mesma. A FK simples é defesa em profundidade redundante à
  composta, mantida pelo nome explícito do erro (`fk_categorias_financeiras_pai_fkey`); o índice
  `(categoria_pai_id)` apoia a busca de filhas e o `RESTRICT` da FK simples no `DELETE` de uma raiz.
- **Exclusão manual de espaço por SQL:** a partir da V010, `DELETE FROM espacos WHERE id = ...` **pode** falhar
  com `23503` quando o espaço tem raízes **com filhas** ou lançamentos: a cascata de `espacos` apaga as tabelas
  em ordem não controlada e o `RESTRICT` da FK do pai/lançamento bloqueia. Sem filhas/lançamentos, a cascata
  funciona. Para excluir um espaço com dados, apague primeiro os **lançamentos** (`DELETE ... WHERE espaco_id = ?`),
  depois as filhas e as raízes das categorias (`DELETE ... WHERE espaco_id = ? AND categoria_pai_id IS NOT NULL` e,
  em seguida, `WHERE espaco_id = ?`) — a mesma ordem de `ExclusaoContaFinancas` — ou use o fluxo de exclusão de
  conta da API. Não use `TRUNCATE`: ele não passa pela RLS e a role da aplicação não tem o privilégio.
- **Aditiva e idempotente**; não altera coluna nem remove dado. Consumida por `GET/POST/PUT/DELETE
  /api/financas/categorias` e por `/arquivar`/`/desarquivar` (F1-T02). O conjunto padrão (36 categorias) é
  semeado pelo backend na criação do espaço pessoal, não pela migration.
- **Rascunho anterior da V010 (somente desenvolvimento):** `CREATE TABLE IF NOT EXISTS` não atualiza uma tabela
  já criada por um rascunho anterior. Um ambiente de desenvolvimento que aplicou esse rascunho deve executar
  `DROP TABLE categorias_financeiras` (sem dado de produção; a 4.0 não foi publicada) e aplicar a V010 final.
  Não há script destrutivo no repositório.
- **Efeito no deploy:** o jar 4.0 com `CategoriaFinanceira` exige a V010 aplicada **antes de subir**
  (`ddl-auto=validate`), junto da V006/V008/V009/V011; a V007 continua sendo a única que fica para depois do
  backend novo (§3.1 do guia de deploy).

## V011 — lançamentos de receita/despesa e expurgo de PII (4.0, F1-T03)

- Cria `lancamentos` (`id`, `espaco_id` FK `ON DELETE CASCADE`, `tipo VARCHAR(20)` com `CHECK`
  `RECEITA/DESPESA`, `descricao VARCHAR(200)`, `valor_centavos BIGINT CHECK (> 0)`, `moeda CHAR(3)`,
  `data DATE`, `pago_em DATE` (nulo = pendente), `conta_id`/`categoria_id`, `observacao TEXT`,
  `criado_por`/`atualizado_por` FKs `ON DELETE SET NULL`, `criado_em`/`atualizado_em TIMESTAMPTZ`,
  `versao INTEGER DEFAULT 0`) e os índices `(espaco_id, data DESC, id DESC)`, `(espaco_id, conta_id, data)` e
  `(espaco_id, categoria_id, data)`.
- **Escopo:** só receita/despesa. Os campos de transferência (F1-T04), cartão/fatura e parcelamento (F2),
  recorrência (F2-T05) e importação/estorno (F3) entram com as tarefas donas, ampliando o `CHECK` do tipo por
  migration aditiva. A coluna `chave_idempotencia` do modelo não é criada: o mecanismo é `chaves_idempotencia`
  (V008).
- **FKs compostas por espaço:** `(espaco_id, conta_id) → contas_financeiras(espaco_id, id)` e
  `(espaco_id, categoria_id) → categorias_financeiras(espaco_id, id)`, ambas `ON DELETE RESTRICT`; a V011
  acrescenta o destino `UNIQUE (espaco_id, id)` em `contas_financeiras` (o de categorias já existe desde a V010).
  A conta/categoria precisa ser do mesmo espaço mesmo em SQL manual. Conta/categoria com lançamento não é
  apagada (409 `CONTA_COM_LANCAMENTOS`/`CATEGORIA_COM_LANCAMENTOS`); o caminho é arquivar ou excluir/reclassificar
  os lançamentos.
- **Exclusão de conta:** `ExclusaoContaFinancas` remove **lançamentos → filhas/raízes de categoria → espaço**; a
  cascata do espaço apaga as contas. A ordem manual está na nota da V010.
- **RLS na mesma migration** (ADR-0006): `ENABLE` + `FORCE`, quatro políticas por `app.espaco_id`
  (`SELECT`/`INSERT`/`UPDATE`/`DELETE`), `GRANT SELECT, INSERT, UPDATE, DELETE`, `REVOKE TRUNCATE`, `USAGE,
  SELECT` na sequence e `SELECT` ao `organiza_ai_backup`, se existirem.
- **Expurgo de PII (DD-03/ADR-0012):** **sem índice novo na trilha** — o job filtra `espaco_id + ocorrido_em` e
  usa o `idx_auditoria_financeira_espaco_data (espaco_id, ocorrido_em DESC)` da V008 (um índice global em
  `ocorrido_em` seria redundante). `GRANT UPDATE (ip, user_agent)` (nunca UPDATE de tabela) e política
  `auditoria_financeira_expurgo_pii FOR UPDATE TO organiza_ai_app` com `espaco_id = app.espaco_id`,
  `ocorrido_em < now() - interval '6 months'` e `WITH CHECK (ip IS NULL AND user_agent IS NULL)`. É a única
  exceção ao append-only da trilha; DELETE/TRUNCATE e qualquer outra coluna continuam negados.
  **Trigger `trg_auditoria_financeira_somente_pii`** (`BEFORE UPDATE`, defesa em profundidade para um role com
  UPDATE de tabela): compara `to_jsonb(NEW) - 'ip' - 'user_agent' - 'ator_usuario_id'` com o `OLD` (cobre
  qualquer coluna atual/futura, sem lista fixa), recusa PII nova e recusa trocar o ator; aceita
  `ator_usuario_id` indo a `NULL` porque a FK `ON DELETE SET NULL` da exclusão de conta faz um UPDATE de
  integridade referencial (o PostgreSQL ignora a RLS nessa verificação) e a trilha de um espaço que sobrevive
  (outro `DONO`) precisa ser preservada. O job `@Scheduled` do backend percorre os espaços no contexto de RLS
  (usuário → espaços → UPDATE escopado) com a flag ligada (1 h após o start, depois a cada 24 h); a condição do
  job usa o parser da flag (`TRUE`/`" true "` também ligam).
- **Autoria técnica (A4):** as políticas `lancamentos_insercao` e `lancamentos_alteracao` exigem **as duas**
  colunas (`criado_por` e `atualizado_por`) nulas ou iguais a `app.usuario_id` — o INSERT não nasce com
  `atualizado_por` alheio e o UPDATE não troca `criado_por` nem assina com outro usuário. A anulação pela FK
  `ON DELETE SET NULL` ignora a RLS e é coberta pelo teste PG da exclusão de conta.
- **Só PostgreSQL 17** na parte de RLS/GRANT (`DO $$`): o H2 usa o schema do Hibernate para `lancamentos` e o
  espelho da V008 para a trilha; a paridade é guardada por `LancamentosFinanceirosMapeamentoTests`/
  `LancamentosBaseTests` e o comportamento real (políticas, FKs compostas, cascade e expurgo) pelo
  `PostgresIntegrationTests`.
- **Aditiva e idempotente**; a única alteração em tabela existente é o `UNIQUE (espaco_id, id)` em
  `contas_financeiras`, necessário à FK composta. Não remove dado. Consumida por `GET/POST/PUT/DELETE
  /api/financas/lancamentos` (F1-T03).
- **Efeito no deploy:** o jar 4.0 com `LancamentoFinanceiro` exige a V011 aplicada **antes de subir**
  (`ddl-auto=validate`), **depois** da V009/V010 e junto da V006/V008; a V007 continua sendo a única que fica
  para depois do backend novo (§3.1 do guia de deploy).

## V012 — transferências entre contas (4.0, F1-T04)

- **Aditiva e idempotente:** acrescenta a `lancamentos` (V011) as colunas `grupo_transferencia_id UUID` e
  `direcao_transferencia VARCHAR(7)` (nulas fora de transferência), amplia o `CHECK` de `tipo` para
  `RECEITA/DESPESA/TRANSFERENCIA` (`DROP CONSTRAINT IF EXISTS` + `ADD`) e acrescenta três `CHECK`s:
  transferência exige grupo, direção e conta e **não** tem categoria; grupo/direção são nulos fora do tipo
  `TRANSFERENCIA`; direção só `SAIDA`/`ENTRADA`. Nenhuma coluna existente muda de tipo, nenhum dado é removido.
- **Unicidade do par:** índice único parcial
  `uk_lancamentos_transferencia_perna (espaco_id, grupo_transferencia_id, direcao_transferencia) WHERE
  grupo_transferencia_id IS NOT NULL` — no máximo uma perna de cada direção por grupo/espaço. O mesmo índice serve
  à busca do par pelo serviço (prefixo `espaco_id, grupo_transferencia_id`), então não há índice redundante.
- **Sem RLS/política/`GRANT` novo:** as quatro políticas da V011 filtram a linha inteira por `app.espaco_id` (e a
  autoria por `app.usuario_id`); o privilégio de tabela (`SELECT, INSERT, UPDATE, DELETE`, com `TRUNCATE`
  revogado) já cobre as colunas novas. A FK composta `(espaco_id, conta_id)` continua impedindo conta de outro
  espaço em SQL manual; transferência de outro espaço é 404 e não aparece na lista.
- **H2:** o schema rápido é gerado pelas anotações da entidade (CHECKs espelhados em `@Check`; a unicidade parcial
  não existe no H2 e é provada no PostgreSQL). Guardas:
  `TransferenciasMapeamentoTests`/`TransferenciasBaseTests`; comportamento real (RLS, constraints, cascade) no
  `PostgresIntegrationTests`/`PostgresRlsIsolationTests`.
- **Consumida por** `POST/PUT/DELETE /api/financas/transferencias` (F1-T04); a lista vem de
  `GET /api/financas/lancamentos`, com `grupoTransferenciaId`/`direcaoTransferencia` em cada perna.
- **Exclusão de conta:** as duas pernas saem junto do espaço/lançamentos (a exclusão de conta já remove
  `lancamentos` antes de categorias/contas e a cascata do espaço cobre o resto).

## V013 — ajuste de saldo (4.0, F1-T07)

- **Aditiva e idempotente:** acrescenta a `lancamentos` (V011/V012) a coluna `direcao_ajuste VARCHAR(8)` (nula fora
  do tipo `AJUSTE`), amplia o `CHECK` de `tipo` para `RECEITA/DESPESA/TRANSFERENCIA/AJUSTE` (`DROP CONSTRAINT IF
  EXISTS` + `ADD`) e acrescenta três `CHECK`s: ajuste exige direção e conta e **não** tem categoria; direção nula
  fora do tipo `AJUSTE`; direção só `POSITIVO`/`NEGATIVO`. Nenhuma coluna existente muda de tipo, nenhum dado é
  removido.
- **Sinal (RN-012):** o valor é sempre positivo em centavos (ADR-0003); a direção `POSITIVO` soma e `NEGATIVO`
  subtrai no saldo da conta — o mesmo mapa de sinal de receita/despesa/transferência (`SinalLancamento`, F1-T05).
- **Sem RLS/política/`GRANT`/índice novo:** as quatro políticas da V011 filtram a linha inteira por `app.espaco_id`
  (e a autoria por `app.usuario_id`); o privilégio de tabela já cobre a coluna nova. A FK composta
  `(espaco_id, conta_id)` continua impedindo conta de outro espaço em SQL manual; ajuste de outro espaço é 404 e
  não aparece na lista.
- **H2:** o schema rápido é gerado pelas anotações da entidade (CHECKs espelhados em `@Check`). Guardas:
  `AjustesSaldoBaseTests`; comportamento real (RLS, constraints, cascade) no
  `PostgresIntegrationTests`/`PostgresRlsIsolationTests`.
- **Consumida por** `POST/PUT/DELETE /api/financas/ajustes` (F1-T07); o ajuste aparece em
  `GET /api/financas/lancamentos` (e `/consulta`), com `tipo=AJUSTE` e `direcaoAjuste`. A rota individual de
  lançamento recusa o ajuste (422 `AJUSTE_EM_ROTA_PROPRIA`), como a transferência.
- **Exclusão de conta:** o ajuste sai junto do espaço/lançamentos (a exclusão de conta já remove `lancamentos`
  antes de categorias/contas e a cascata do espaço cobre o resto).
- **Lock dos `ADD CONSTRAINT ... CHECK` (operacional):** os três `ADD CONSTRAINT ... CHECK` e o `DROP`/`ADD` do
  `ck_lancamentos_tipo` validam a tabela inteira sob lock exclusivo — janela curta no volume pessoal do MVP. Se
  `lancamentos` crescer, migre para `ADD CONSTRAINT ... NOT VALID` + `ALTER TABLE ... VALIDATE CONSTRAINT` com
  `lock_timeout` em janela própria, sem reescrever esta migration (D232).
