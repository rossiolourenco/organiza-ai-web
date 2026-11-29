# Spec F0-T06: RLS do módulo Finanças (usuário de banco sem bypass, `ContextoEspacoRls`, políticas)

> Modelo `docs/specs/_TEMPLATE.md`. Tarefa de fundação da Fase 0: fecha a segunda camada de isolamento
> decidida na ADR-0006. Não cria rota, tela nem cálculo de dinheiro; não toca no módulo Tarefas.

- **Status:** Aprovada (modo autônomo, 2026-11-29) · parte `-api` implementada em 2026-11-29
- **Data:** 2026-11-29 · **Aprovada em:** 2026-11-29 (modo autônomo) · **Responsável:** dono do produto
- **Tarefa:** F0-T06 · **Fase:** 0 · **Prioridade:** P0 · **Release:** 4.0
- **Requisitos:** RNF-16 (isolamento) · **Regras:** nenhuma RN de dinheiro se aplica (RN-100 a 103 são de escrita
  financeira, F0-T07/F1-T01) · **ADRs:** 0006, 0005, 0004
- **Sub-tarefas:** `F0-T06-api` (organiza-ai-web, **esta entrega**). Web e Mobile **não se aplicam** (coluna `—`
  no roadmap): não há contrato nem tela novos.
- **Depende de:** F0-T05 ✅ (`espacos`/`espaco_membros` na V006), F0-T03 ✅ (flag e guard), F0-T02 ✅ (Problem
  Details).

## 1. Problema e objetivo

A ADR-0006 decidiu isolamento em duas camadas: filtro no código **e** Row-Level Security. A F0-T05 entregou
`espacos`/`espaco_membros` **sem** política (decisão D21), porque faltava o resto da camada: políticas, o
componente que informa o espaço ativo à transação e, principalmente, um **usuário de banco que a RLS realmente
alcance**. Hoje a aplicação conecta como dona das tabelas — e o dono ignora políticas; um `SET LOCAL` sozinho
seria decorativo.

**Objetivo:** entregar (a) a migration aditiva `V007__financas_rls.sql` com `ENABLE`/`FORCE ROW LEVEL SECURITY`,
políticas idempotentes para `espacos` e `espaco_membros` e os `GRANT`s mínimos do usuário da aplicação; (b) o
componente `ContextoEspacoRls`, que define `app.usuario_id`/`app.espaco_id` na transação corrente, é no-op no H2
e falha fechado sem transação; (c) a adaptação dos únicos fluxos financeiros existentes (espaço pessoal e
exclusão de conta) para usar o contexto; (d) testes de isolamento com Testcontainers **conectando como o usuário
da aplicação** (não como dono/superusuário); (e) o guia de deploy com os dois usuários de banco e como validar.

Sucesso observável: conectado como `organiza_ai_app` (sem `BYPASSRLS`, não dono), `SELECT` em `espacos` sem
contexto devolve **zero** linhas; um `espaco_id` de outra pessoa não expõe a linha nem permite escrita nela; o
bootstrap do próprio espaço (por `usuario_id`) funciona; `INSERT` com `espaco_id` alheio é recusado pelo banco.

## 2. Usuários e cenários

- **Pessoa:** "meus dados financeiros nunca aparecem para outra conta, nem por um filtro esquecido no código".
- **Dono do produto/operação:** "consigo aplicar a V007 sem quebrar Tarefas, com ordem de deploy clara, e
  consigo provar que a aplicação não é dona das tabelas nem tem `BYPASSRLS`".
- **Desenvolvedor (F1-T01):** "`ContextoEspacoRls.definirEspaco(espacoId)` é a única coisa que preciso chamar no
  início de cada transação financeira; esquecer falha fechado".
- **Suporte:** "com a V007 aplicada e o backend novo, `GET /api/financas/espaco` continua respondendo 200 e a
  exclusão de conta continua 204".

## 3. Requisitos funcionais

| ID | Requisito | Prioridade |
|---|---|---|
| RF-01 | `V007__financas_rls.sql` é aditiva, idempotente (`DROP POLICY IF EXISTS` antes de `CREATE POLICY`) e não tem DDL destrutivo | Must |
| RF-02 | `espacos` e `espaco_membros` recebem `ENABLE` **e** `FORCE ROW LEVEL SECURITY` | Must |
| RF-03 | `espacos`: **leitura só do dono** (`dono_usuario_id = app.usuario_id`), mais o espaço marcado em `app.transferencia_posse` (o PostgreSQL exige que a linha nova do `UPDATE` passe também na política de `SELECT`), sem consultar `espaco_membros`; **inserção** com `WITH CHECK` do dono (bootstrap); **atualização** só do dono (`USING`), com `WITH CHECK` aceitando o novo dono apenas quando o espaço está em `app.transferencia_posse`; **exclusão** só do dono | Must |
| RF-04 | `espaco_membros`: **leitura** dos próprios vínculos (`usuario_id = app.usuario_id`) **ou** dos vínculos de um espaço do qual o usuário é dono; **inserção/atualização** com `WITH CHECK` de `espaco_id = app.espaco_id` **e** `usuario_id = app.usuario_id` **e** dono do espaço (bloqueia auto-vínculo `DONO` em espaço alheio com contexto errado); **exclusão** dos próprios vínculos ou de espaço próprio | Must |
| RF-05 | A migration concede ao usuário da aplicação `SELECT`/`INSERT`/`UPDATE`/`DELETE` em `espacos` (o UPDATE é da transferência de posse), `SELECT`/`INSERT`/`DELETE` em `espaco_membros` (sem UPDATE) e `USAGE`/`SELECT` na sequence de `espacos` — nunca DDL, `TRUNCATE`, `REFERENCES` ou `BYPASSRLS` | Must |
| RF-06 | `ContextoEspacoRls.definirUsuario(Long)`/`definirEspaco(Long)`/`definirTransferenciaDePosse(Long)` executam `set_config('app.usuario_id'/'app.espaco_id'/'app.transferencia_posse', valor, true)` (equivalente a `SET LOCAL`) na **transação corrente**, com valor parametrizado | Must |
| RF-07 | O componente é **no-op** para as variáveis de sessão quando o banco não é PostgreSQL (H2), mas os guards continuam: **falha fechado** (`IllegalStateException`) sem transação ativa, com valor nulo, sem `definirUsuario` antes de `definirEspaco` e quando o espaço não existe ou não é do usuário | Must |
| RF-08 | Os fluxos existentes usam o contexto: criação do espaço pessoal (leitura e `REQUIRES_NEW`), `GET /api/financas/espaco` e `ExclusaoContaFinancas` (por espaço, antes de ler/transferir/apagar, com a marca de transferência) | Must |
| RF-09 | Teste de isolamento com Testcontainers/PostgreSQL 17 conectando **como o usuário da aplicação**: sem contexto não há leitura; o espaço de outra pessoa não é lido nem escrito (mesmo com `app.espaco_id` apontando para ele); membro não apaga nem assume posse; auto-vínculo/vínculo em nome de outro falham (`42501`); bootstrap do próprio espaço funciona; a troca de dono exige a marca de transferência; a **aplicação Spring** conectada como `organiza_ai_app` faz `GET /api/financas/espaco` → 200 e `DELETE /api/usuarios/conta` → 204 | Must |
| RF-10 | Nenhuma rota, contrato, status ou corpo muda; Tarefas, Conta e Admin não regridem | Must |
| RF-11 | O guia de deploy (`docs/DEPLOY-VM-POSTGRESQL.md`) descreve a criação dos usuários/roles (aplicação, migração e backup), os `GRANT`s, a ordem de deploy, a validação e o efeito no backup, sem senha real | Must |
| RF-12 | `spring.datasource.username` **não tem default** (`${DB_USERNAME}`): sem a variável o backend não sobe, em vez de cair em `postgres`; a inicialização falha (PostgreSQL) quando o usuário for superusuário, tiver `BYPASSRLS` ou for dono das tabelas financeiras, controlada por `app.rls.exigir-usuario-restrito` (padrão `true`) | Must |

## 4. Regras de negócio

Nenhuma RN de dinheiro se aplica (não há valor, saldo, parcela nem cálculo). As regras abaixo são de contrato
(RC) desta spec e aparecem nos nomes dos testes.

- **RC-01** Fail closed: sem `app.usuario_id`/`app.espaco_id` na transação, as políticas não casam nenhuma linha
  (`current_setting(..., true)` nulo/`''` → `NULL` → condição desconhecida). A ausência de contexto nunca vira
  leitura ampla.
- **RC-02** O `espaco_id` é sempre derivado no servidor (sessão autenticada + associação conferida); o cliente
  nunca o envia. A RLS reforça o filtro do código, não o substitui.
- **RC-03** `espacos` é a raiz do isolamento e **não tem `espaco_id`**: a leitura é **só do dono**
  (`dono_usuario_id = app.usuario_id`), mais o espaço marcado em `app.transferencia_posse` — o PostgreSQL exige
  que a linha nova do `UPDATE` passe também na política de `SELECT`, e depois da troca o dono é outro usuário —,
  sem `app.espaco_id` e sem consultar `espaco_membros` — é o que evita recursão entre as políticas das duas
  tabelas e impede um contexto alheio de revelar a linha. A criação exige o dono igual ao usuário do contexto. A
  troca de dono (exclusão de conta) exige a variável `app.transferencia_posse` e continua exigindo que o usuário
  seja o dono atual (`USING`).
- **RC-04** `espaco_membros` lê os próprios vínculos ("de quais espaços eu participo") **ou** os vínculos de um
  espaço do qual o usuário é dono (necessário para a exclusão de conta escolher o próximo `DONO`). Um
  `app.espaco_id` de espaço alheio não abre nada.
- **RC-05** Escrita de `espaco_membros` exige três condições: espaço em contexto, **o próprio usuário** e que ele
  seja dono do espaço. Assim, auto-vínculo `DONO` em espaço alheio (mesmo com contexto errado) e vínculo em nome
  de outra pessoa são recusados pelo banco.
- **RC-06** `FORCE ROW LEVEL SECURITY` alcança o dono das tabelas; por isso a aplicação usa um usuário
  **não-dono** e sem `BYPASSRLS`, as migrations rodam com outro usuário e o **backup** usa uma role dedicada com
  `BYPASSRLS`. A inicialização falha se o usuário da aplicação for superusuário, tiver `BYPASSRLS` ou for dono
  (`app.rls.exigir-usuario-restrito`).
- **RC-07** `set_config(..., true)` é a forma parametrizável de `SET LOCAL`: vale só até o fim da transação
  (sem vazamento entre requisições no pool). `SET LOCAL` puro não aceita parâmetro — concatenar valor em SQL
  seria injeção.
- **RC-08** A RLS é do PostgreSQL: no H2 o componente é no-op e a V007 **não** é aplicada (o H2 não implementa
  RLS/`GRANT` de role). O H2 continua exercitando o filtro do código e o fluxo HTTP.
- **RC-09** Nomes em português sem acento; políticas com prefixo da tabela (`espacos_leitura`,
  `espacos_insercao`, …) para `DROP POLICY IF EXISTS` ser específico.
- **RC-10** Sem dependência nova: nada de AOP/ArchUnit; o contexto é chamado explicitamente pelos `service`s e
  coberto por teste (inclusive verificando a chamada), sem proxy próprio.

## 5. Fora de escopo

- Tabelas financeiras de negócio (`contas_financeiras`, `lancamentos`, `auditoria_financeira`, …): cada uma nasce
  na sua tarefa da Fase 1 com `espaco_id`, índice, política e `GRANT` próprios (ADR-0006).
- `EspacoAtual`/troca de espaço, papéis `EDITOR`/`LEITOR`, convite de membros (Fase 4).
- `Idempotency-Key`, auditoria financeira e `@Version` (F0-T07).
- Rate limit, threat model (F0-T09), exportação LGPD (F3-T07).
- Criar role no PostgreSQL pela aplicação/migration (é operação de DBA, documentada no guia de deploy).
- Rodar `--postgres` neste ambiente: o Ryuk/Colima segue bloqueado (resultado real na §10).

## 6. Critérios de aceite

> Marcação: `[x]` = provado no gate `--backend` (H2/estático); `[ ]` = depende de PostgreSQL/Testcontainers e só
> fecha no CI/Docker (o `--postgres` não roda neste ambiente — ver §10).

- [ ] **CA1** — Dada a V007 aplicada em PostgreSQL 17 após a V006, então `espacos` e `espaco_membros` têm
  `relrowsecurity = true` **e** `relforcerowsecurity = true`, e as políticas de leitura/inserção/atualização/
  exclusão existem para as duas tabelas. *(PG/CI)*
- [ ] **CA2** — Conectado como `organiza_ai_app` (`rolsuper=false`, `rolbypassrls=false`, não dono), sem definir
  contexto, `SELECT count(*) FROM espacos` e `FROM espaco_membros` devolvem `0`. *(PG/CI)*
- [ ] **CA3** — Com `app.usuario_id` e `app.espaco_id` do próprio espaço, a linha do próprio espaço é lida, a
  do outro **não**, e um `UPDATE` no próprio espaço afeta 1 linha. *(PG/CI)*
- [ ] **CA4** — Com `app.espaco_id` de outro espaço, o espaço alheio **não** é lido (nem a configuração) e o
  `UPDATE` nele afeta 0 linhas; o próprio espaço continua visível apenas pela política de bootstrap (dono). *(PG/CI)*
- [ ] **CA5** — Com `app.usuario_id` do titular e sem espaço, o bootstrap funciona: `SELECT` do próprio espaço
  (por `dono_usuario_id`) devolve a linha e `INSERT` de um espaço novo para ele é aceito. *(PG/CI)*
- [ ] **CA6** — Com o contexto do próprio espaço, `INSERT INTO espaco_membros(espaco_id = <alheio>, …)` falha com
  violação de política (SQLState `42501`); criar espaço em nome de outro usuário também. *(PG/CI)*
- [x] **CA7** — No H2, as variáveis de sessão são no-op dentro de transação, `suportaRls()` é `false` e chamar
  sem transação (ou com id nulo), `definirEspaco` sem `definirUsuario` ou com espaço inexistente/de outro usuário
  lança `IllegalStateException`; a verificação de usuário restrito é no-op.
- [x] **CA8** — `EspacoPessoalService` e `ExclusaoContaFinancas` chamam `definirUsuario`/`definirEspaco`,
  `definirTransferenciaDePosse` e a transferência é flushada na hora (`saveAndFlush`, spy de repositório); a suíte
  H2 existente segue verde.
- [x] **CA9** — `RlsMigrationTests` (lê a V007 em disco) reprova se faltar `ENABLE`/`FORCE`, `WITH CHECK`,
  `DROP POLICY IF EXISTS`, `current_setting` das variáveis, `GRANT` mínimo (sem UPDATE em `espaco_membros`),
  dono-only na exclusão, marca de transferência, `usuario_id` no INSERT de vínculo, ou se aparecer
  `DROP TABLE`/`DROP COLUMN`/`BYPASSRLS`.
- [x] **CA10** — Nenhuma rota nova; `GET /api/financas/espaco` e `DELETE /api/usuarios/conta` mantêm status,
  corpo e erros; flag desligada continua 404 (H2).
- [ ] **CA11 (A2)** — Com `app.espaco_id` alheio, auto-vínculo `DONO` e vínculo em nome de outro usuário falham
  (`42501`); membro não apaga nem assume a posse do espaço; a troca de dono exige `app.transferencia_posse`
  (marca certa/errada). *(PG/CI)*
- [x] **CA12 (A1)** — `DB_USERNAME` sem default; verificação de startup ligada por padrão e desligada só no
  perfil `postgres-it`; `ConfiguracaoRlsTests` reprova se a configuração ou os runbooks regredirem.
- [ ] **CA13 (Spring + JPA)** — Aplicação conectada como `organiza_ai_app` (não dono, sem `BYPASSRLS`) faz
  `GET /api/financas/espaco` → 200 e `DELETE /api/usuarios/conta` → 204, com `current_user = organiza_ai_app`.
  *(PG/CI)*
- [x] **CA-backup** — O runbook de backup usa role dedicada com `BYPASSRLS` (ou `postgres`), `ALTER DEFAULT
  PRIVILEGES` de SELECT para tabelas futuras, smoke test do dump com tabela financeira; consultas manuais como
  dono sob `FORCE` estão documentadas.
- [x] **CA-tarefas** — `GET /api/tarefas`, `/api/categorias`, `/api/habitos`, `/api/produtividade`,
  `/api/modulos`, Admin e a suíte existente verdes (H2); nenhum teste enfraquecido.

## 7. Requisitos não-funcionais

- **Segurança:** defesa em profundidade real (usuário sem `BYPASSRLS`, sem dono, `FORCE`), contexto parametrizado
  (sem concatenação), fail closed sem transação e sem associação, escrita de vínculo amarrada ao próprio usuário e
  ao dono do espaço. `GRANT` mínimo (DML + sequence), nada de DDL; `espaco_membros` sem UPDATE.
- **Deploy:** a V007 **não** pode ser aplicada em ambiente que ainda rode o backend sem `ContextoEspacoRls` nem
  com o usuário da aplicação sendo dono: com `FORCE`, a aplicação antiga deixaria de ver/escrever `espacos` e a
  exclusão de conta falharia na FK (500). Ordem obrigatória: roles/`GRANT`s → backend novo com
  `DB_USERNAME=organiza_ai_app` → V006 (se ainda não aplicada) → V007. A flag continua `false` até a Fase 1.
  `DB_USERNAME` sem default e a verificação de startup tornam o erro de configuração barulhento.
- **Performance:** até três chamadas `set_config` por transação e uma consulta indexada de associação em
  `definirEspaco` (índice único de dono + `idx_espaco_membros_usuario`); nenhum lock novo.
- **Compatibilidade:** no H2 as variáveis são no-op, mas os guards de transação/usuário/associação continuam
  valendo; PostgreSQL 17 com `ddl-auto=validate`; Tarefas/Admin sem RLS.
- **Observabilidade:** nenhum log novo em caminho feliz; falha ao definir contexto vira erro interno genérico
  (500) sem detalhe ao cliente; falha da verificação de startup encerra o processo com mensagem clara (sem senha).
- **Rollback:** a V007 é aditiva em relação ao schema. Reverter o backend mantendo a V007 exige um backend que
  defina o contexto; `NO FORCE`/`DISABLE ROW LEVEL SECURITY` só como último recurso, com registro, e restauração
  imediata. Não há `DROP POLICY` no runbook.

## 8. Contrato da API

**Nenhuma rota nova, nenhum campo novo, nenhum status novo.** As rotas existentes que tocam o espaço financeiro
mantêm o contrato da F0-T05:

| Método | Rota | Diferença |
|---|---|---|
| GET | `/api/financas/espaco` | nenhuma (200/401/404/500 idênticos) |
| DELETE | `/api/usuarios/conta` | nenhuma (204 e erros idênticos) |

## 9. Impacto por camada

- **API**
  - `database/migrations/V007__financas_rls.sql` (novo): `ENABLE`/`FORCE ROW LEVEL SECURITY`, políticas
    idempotentes de `espacos`/`espaco_membros` (dono-only na leitura — com o espaço marcado em
    `app.transferencia_posse` durante a troca — e na exclusão de `espacos`, marca de transferência no `UPDATE`,
    vínculo amarrado ao próprio usuário e ao dono do espaço) e `GRANT` mínimo ao role `organiza_ai_app` (se
    existir; `espaco_membros` sem UPDATE).
  - `database/migrations/README.md` (alterado): V007 na ordem, aviso de ordem de deploy e comportamento no H2.
  - `financas/config/ContextoEspacoRls.java` (novo): `definirUsuario`, `definirEspaco` (com usuário prévio e
    associação confirmada por `SELECT`), `definirTransferenciaDePosse`, `suportaRls`; variáveis no-op no H2;
    `IllegalStateException` sem transação/valor nulo/sem associação.
  - `financas/config/VerificacaoUsuarioRls.java` (novo): `ApplicationRunner` que falha a inicialização em
    PostgreSQL quando o usuário é superusuário, tem `BYPASSRLS` ou é dono das tabelas financeiras; pode ser
    desligado por `app.rls.exigir-usuario-restrito` (padrão `true`).
  - `financas/service/EspacoPessoalService.java` (alterado): leitura em transação `readOnly` + contexto.
  - `financas/service/CriacaoEspacoPessoal.java` (alterado): contexto de usuário e, após o `INSERT`, do espaço
    novo.
  - `financas/service/ExclusaoContaFinancas.java` (alterado): contexto de usuário, contexto do espaço em cada
    iteração e marca de transferência antes do `UPDATE` de dono.
  - `application.properties` (alterado): `DB_USERNAME` sem default e `app.rls.exigir-usuario-restrito`.
  - `docs/DEPLOY-VM-POSTGRESQL.md` (alterado): usuários/roles (aplicação, migração e backup), `GRANT`s por grupo
    de tabelas, `ALTER DEFAULT PRIVILEGES` só SELECT/INSERT, ordem, validação, efeito de `FORCE` em consultas
    manuais e reversão.
  - `docs/DEPLOY-VM-BACKUP.md` (alterado): backup com role dedicada `BYPASSRLS` (ou `postgres`), não com o
    usuário da aplicação; restauração recria roles/`GRANT`s.
  - `src/test`: `ContextoEspacoRlsTests` (7), `RlsMigrationTests` (5), `ConfiguracaoRlsTests` (4),
    `PostgresRlsIsolationTests` (base abstrata, 11 cenários herdados por `PostgresIntegrationTests`) e o teste
    Spring+JPA com a role de aplicação dentro de `PostgresIntegrationTests`; verificações de chamada em
    `EspacoPessoalServiceTests`/`ExclusaoContaEspacoTests`; `initdb` com papéis e privilégios de teste.
- **Web:** nenhuma mudança.
- **Mobile:** nenhuma mudança.
- **Skills:** `ds-database` + `ds-code-java` + `organiza-financas-backend` + `ds-security` + `ds-privacy` +
  `ds-testing`.
- **Threat model:** não nesta tarefa (F0-T09); riscos tratados: vazamento entre espaços (RLS + `FORCE`),
  escalada por `INSERT`/contexto errado (WITH CHECK + guard de associação), app como dono ou com `BYPASSRLS`
  (verificação de startup), contexto esquecido (fail closed), backup sob `FORCE`.
- **ADR:** nenhuma nova. A ADR-0006 já decide as duas camadas, o `FORCE`, o usuário não-dono e o teste com
  Testcontainers; esta tarefa implementa. As escolhas de role/papel, variáveis e verificações ficam em
  `DECISOES-F0` (D31–D45).

## 10. Testes esperados

| Cenário | Camada | Tipo | Regra |
|---|---|---|---|
| V007 declara `ENABLE`/`FORCE`, 4 políticas por tabela, dono-only na exclusão, marca de transferência, `usuario_id` no INSERT de vínculo, `GRANT` mínimo (sem UPDATE em `espaco_membros`) e nada destrutivo | repo | JUnit (lê o arquivo) | RF-01..05, CA9 |
| Sem contexto → zero linhas nas duas tabelas (usuário da aplicação) | PostgreSQL | Testcontainers | RF-09, CA2, RC-01 |
| `app.espaco_id` próprio → lê o próprio, não o alheio, e atualiza o próprio | PostgreSQL | Testcontainers | RF-03, CA3 |
| `app.espaco_id` alheio → não lê nem escreve o espaço alheio (próprio só pelo bootstrap) | PostgreSQL | Testcontainers | RF-03, CA4, RC-01 |
| Bootstrap por `app.usuario_id` (ler e criar o próprio espaço) | PostgreSQL | Testcontainers | RF-03, CA5, RC-03 |
| `INSERT` de vínculo com `espaco_id` alheio, para si com contexto alheio e em nome de outro é recusado (`42501`) | PostgreSQL | Testcontainers | RF-04, CA6/CA11, RC-05 |
| Membro não apaga nem assume a posse do espaço; troca de dono exige `app.transferencia_posse` | PostgreSQL | Testcontainers | RF-03, CA11, RC-03 |
| `organiza_ai_app` é `NOSUPERUSER NOBYPASSRLS` e não é dono | PostgreSQL | Testcontainers | RF-05, RC-06 |
| Aplicação Spring conectada como `organiza_ai_app`: `GET /api/financas/espaco` 200 e `DELETE /api/usuarios/conta` 204 | PostgreSQL | Testcontainers (`PostgresIntegrationTests`) | RF-09, CA13 |
| No H2: variáveis no-op, `suportaRls()==false`, falha fechada sem transação/id nulo/usuário/associação; verificação no-op | API | JUnit (H2) | RF-06/07, CA7/CA12 |
| Serviços definem usuário/espaço e a exclusão marca a transferência | API | JUnit (`@MockitoSpyBean`) | RF-08, CA8 |
| `DB_USERNAME` sem default, verificação ligada e documentação do runbook/backup | repo | JUnit (lê arquivos) | RF-12, CA12/CA-backup |
| Fluxo HTTP e exclusão de conta seguem verdes (H2) | API | integração HTTP | RF-10, CA10, CA-tarefas |
| `ddl-auto=validate` e runbook com V007 no PostgreSQL | repo | Testcontainers | RF-01/02 |
| Gate `--backend` e `--postgres` | repo | script | DoD |

### Resultado real da execução (2026-11-29, com as correções da auditoria/revisão)

- `bash scripts/verify-premium.sh --backend`: **verde** — **163 testes H2**, 0 falhas/erros/skips (161 da rodada
  anterior + 1 de `ExclusaoContaEspacoTests` que prova o flush imediato da transferência/M1 + 1 de
  `ConfiguracaoRlsTests` que guarda os runbooks de deploy).
- `bash scripts/verify-premium.sh --postgres`: **não roda neste ambiente** — o container `ryuk` não sobe
  (`operation not supported` no socket do Colima) e o Testcontainers **ignora** os testes: o gate executa
  `23` testes (`11` de `PostgresIntegrationTests` + `11` cenários de RLS herdados + o teste Spring+JPA como
  `organiza_ai_app`) e todos ficam `Skipped`, reprovando exatamente por isso.
- **Provado em H2:** guards de transação/usuário/associação do `ContextoEspacoRls`, no-op das variáveis, guarda
  estática da V007 e da configuração (incl. dono-only, transferência, `usuario_id`, `GRANT` sem UPDATE), ordem do
  flush da transferência de posse, runbooks usando `organiza_ai_app`, fluxo HTTP e exclusão de conta sem regressão.
- **Pendente no CI/PostgreSQL real:** políticas e `FORCE` efetivos, os cinco cenários de ataque (`42501`),
  `ddl-auto=validate` com a V007 e o fluxo Spring+JPA conectado como `organiza_ai_app`. É a evidência que fecha
  a tarefa antes do PR da fase.

## 11. Questões em aberto

Nenhuma. Spec **aprovada em 2026-11-29 (modo autônomo)**; decisões (contexto, opções, escolha e motivo) em
`docs/auto/DECISOES-F0.md`:

- **D31 — Escopo e V007 separada:** a V006 (publicada como arquivo) não é editada; a RLS chega na V007, aditiva.
- **D32 — Políticas de `espacos`/`espaco_membros`:** leitura de `espacos` só do dono (sem recursão), escrita
  restrita ao espaço em contexto/dono e ao próprio usuário; detalhes na correção D39.
- **D33 — `ContextoEspacoRls`:** `set_config` parametrizado (equivalente a `SET LOCAL`), no-op no H2 para as
  variáveis, fail closed sem transação; chamadas explícitas nos serviços (sem AOP/dependência nova).
- **D34 — Leitura do espaço pessoal em transação:** `garantirPessoal` passa a `readOnly` para a RLS ver o
  contexto; o `REQUIRES_NEW` da criação continua sendo a transação que grava.
- **D35 — Usuários de banco:** `organiza_ai` (dono/migração), `organiza_ai_app` (runtime, sem `BYPASSRLS`) e
  `organiza_ai_backup` (dump com `BYPASSRLS`), com ordem de deploy e validação no guia.
- **D36 — Testes:** Testcontainers com role de aplicação e scripts no `initdb`; guardas estáticas da V007 e da
  configuração no H2; verificação de chamada do contexto nos serviços.
- **D37 — Efeito no H2 e em produção:** o H2 não muda funcionalmente; em produção nada muda até a V007 +
  `DB_USERNAME` serem aplicados juntos, e a flag continua `false`.
- **D39–D45 (correções da auditoria/revisão):** associação e `usuario_id` no vínculo, `DB_USERNAME` obrigatório
  e verificação de startup, dono-only + marca de transferência, `espaco_membros` sem UPDATE, default privileges
  mínimos, backup sob `FORCE` e a prova Spring+JPA com a role de aplicação.
- **D46–D47 (ajustes finais):** a Fase 4 troca a unicidade por índice parcial **antes** de habilitar `DONO`
  adicional; e os sete ajustes pontuais (flush da transferência, `verify` da marca, defaults do backup, runbooks,
  ordem da janela, dono restrito ao schema `public` e comentários) sem mudança de desenho.
