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
| RF-03 | `espacos` tem política de **leitura** por `dono_usuario_id = app.usuario_id` **ou** por existência de vínculo do usuário (`EXISTS` em `espaco_membros`); **inserção** com `WITH CHECK` de `dono_usuario_id = app.usuario_id` (bootstrap do próprio espaço); **atualização** e **exclusão** com as mesmas condições de leitura e `WITH CHECK` correspondente | Must |
| RF-04 | `espaco_membros` tem **leitura** por `espaco_id = app.espaco_id` **ou** `usuario_id = app.usuario_id` (resolver "meus espaços"); **inserção** com `WITH CHECK` de `espaco_id = app.espaco_id`; **atualização** e **exclusão** com as condições de leitura e `WITH CHECK` na escrita | Must |
| RF-05 | A migration concede ao usuário da aplicação somente `SELECT`/`INSERT`/`UPDATE`/`DELETE` nas duas tabelas e `USAGE`/`SELECT` na sequence de `espacos` — nunca DDL, `TRUNCATE`, `REFERENCES` ou `BYPASSRLS` | Must |
| RF-06 | `ContextoEspacoRls.definirUsuario(Long)`/`definirEspaco(Long)` executam `set_config('app.usuario_id'/'app.espaco_id', valor, true)` (equivalente a `SET LOCAL`) na **transação corrente**, com valor parametrizado | Must |
| RF-07 | O componente é **no-op** quando o banco não é PostgreSQL (H2 dos testes rápidos) e **falha fechado** (`IllegalStateException`) quando chamado sem transação ativa ou com valor nulo | Must |
| RF-08 | Os fluxos existentes usam o contexto: criação do espaço pessoal (leitura e `REQUIRES_NEW`), `GET /api/financas/espaco` e `ExclusaoContaFinancas` (por espaço, antes de ler/transferir/apagar) | Must |
| RF-09 | Teste de isolamento com Testcontainers/PostgreSQL 17 conectando **como o usuário da aplicação**: sem contexto não há leitura; o espaço de outra pessoa não é lido nem escrito (mesmo com `app.espaco_id` apontando para ele); bootstrap do próprio espaço funciona; `INSERT` com `espaco_id` alheio falha | Must |
| RF-10 | Nenhuma rota, contrato, status ou corpo muda; Tarefas, Conta e Admin não regridem | Must |
| RF-11 | O guia de deploy (`docs/DEPLOY-VM-POSTGRESQL.md`) descreve a criação dos dois usuários/roles, os `GRANT`s, a ordem de deploy e as consultas de validação, sem senha real | Must |

## 4. Regras de negócio

Nenhuma RN de dinheiro se aplica (não há valor, saldo, parcela nem cálculo). As regras abaixo são de contrato
(RC) desta spec e aparecem nos nomes dos testes.

- **RC-01** Fail closed: sem `app.usuario_id`/`app.espaco_id` na transação, as políticas não casam nenhuma linha
  (`current_setting(..., true)` nulo/`''` → `NULL` → condição desconhecida). A ausência de contexto nunca vira
  leitura ampla.
- **RC-02** O `espaco_id` é sempre derivado no servidor (sessão autenticada + associação conferida); o cliente
  nunca o envia. A RLS reforça o filtro do código, não o substitui.
- **RC-03** `espacos` é a raiz do isolamento e **não tem `espaco_id`**: a política é de bootstrap
  (`dono_usuario_id = app.usuario_id`) somada à leitura por associação (`EXISTS` de vínculo do usuário) — e
  **não** por `app.espaco_id`, para que um contexto apontando para o espaço de outra pessoa não revele a linha.
  O `INSERT` de `espacos` só passa com o dono igual ao usuário do contexto — ninguém cria espaço em nome de
  outro.
- **RC-04** `espaco_membros` precisa da leitura por `usuario_id` para responder "de quais espaços eu participo"
  (inclusive espaço de terceiro na Fase 4) e por `espaco_id` para o titular listar os membros do espaço ativo
  (fluxo de exclusão de conta). O `app.espaco_id` é definido no servidor depois de conferir a associação
  (`EspacoAtual`, F1-T01): a RLS é a segunda camada de *tenant* e não substitui essa checagem.
- **RC-05** Escrita de `espaco_membros` só no espaço em contexto (`espaco_id = app.espaco_id`). Assim, inserir
  um vínculo em espaço alheio é recusado pelo banco (o `OR usuario_id = app.usuario_id` vale para leitura, não
  para escrita).
- **RC-06** `FORCE ROW LEVEL SECURITY` alcança o dono das tabelas; por isso a aplicação usa um usuário
  **não-dono** e sem `BYPASSRLS`, e as migrations rodam com outro usuário. Enquanto o usuário da aplicação for o
  dono, a RLS fica inócua (com `FORCE`, na prática, quebra a própria aplicação) — é o passo de deploy que a
  V007 exige.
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

- [ ] **CA1** — Dada a V007 aplicada em PostgreSQL 17 após a V006, então `espacos` e `espaco_membros` têm
  `relrowsecurity = true` **e** `relforcerowsecurity = true`, e as políticas de leitura/inserção/atualização/
  exclusão existem para as duas tabelas.
- [ ] **CA2** — Conectado como `organiza_ai_app` (`rolsuper=false`, `rolbypassrls=false`, não dono), sem definir
  contexto, `SELECT count(*) FROM espacos` e `FROM espaco_membros` devolvem `0`.
- [ ] **CA3** — Com `app.usuario_id` e `app.espaco_id` do próprio espaço, a linha do próprio espaço é lida, a
  do outro **não**, e um `UPDATE` no próprio espaço afeta 1 linha.
- [ ] **CA4** — Com `app.espaco_id` de outro espaço, o espaço alheio **não** é lido (nem a configuração) e o
  `UPDATE` nele afeta 0 linhas; o próprio espaço continua visível apenas pela política de bootstrap (dono).
- [ ] **CA5** — Com `app.usuario_id` do titular e sem espaço, o bootstrap funciona: `SELECT` do próprio espaço
  (por `dono_usuario_id`) devolve a linha e `INSERT` de um espaço novo para ele é aceito.
- [ ] **CA6** — Com o contexto do próprio espaço, `INSERT INTO espaco_membros(espaco_id = <alheio>, …)` falha com
  violação de política (SQLState `42501`); criar espaço em nome de outro usuário também.
- [ ] **CA7** — No H2, `ContextoEspacoRls` é no-op dentro de transação, `suportaRls()` é `false` e chamar sem
  transação (ou com id nulo) lança `IllegalStateException`.
- [ ] **CA8** — `EspacoPessoalService` e `ExclusaoContaFinancas` chamam `definirUsuario`/`definirEspaco` (teste
  com `@MockitoSpyBean`), e a suíte H2 existente segue verde.
- [ ] **CA9** — `RlsMigrationTests` (lê a V007 em disco) reprova se faltar `ENABLE`/`FORCE`, `WITH CHECK`,
  `DROP POLICY IF EXISTS`, `set_config`/`current_setting` de `app.usuario_id`/`app.espaco_id`, `GRANT` mínimo,
  ou se aparecer `DROP TABLE`/`DROP COLUMN`/`BYPASSRLS`.
- [ ] **CA10** — Nenhuma rota nova; `GET /api/financas/espaco` e `DELETE /api/usuarios/conta` mantêm status,
  corpo e erros; flag desligada continua 404.
- [ ] **CA-tarefas** — `GET /api/tarefas`, `/api/categorias`, `/api/habitos`, `/api/produtividade`,
  `/api/modulos`, Admin e a suíte existente verdes; nenhum teste enfraquecido.

## 7. Requisitos não-funcionais

- **Segurança:** defesa em profundidade real (usuário sem `BYPASSRLS`, sem dono, `FORCE`), contexto parametrizado
  (sem concatenação), fail closed sem transação. `GRANT` mínimo (DML + sequence), nada de DDL.
- **Deploy:** a V007 **não** pode ser aplicada em ambiente que ainda rode o backend sem `ContextoEspacoRls` nem
  com o usuário da aplicação sendo dono: com `FORCE`, a aplicação antiga deixaria de ver/escrever `espacos` e a
  exclusão de conta falharia na FK (500). Ordem obrigatória: roles/`GRANT`s → backend novo com
  `DB_USERNAME=organiza_ai_app` → V006 (se ainda não aplicada) → V007. A flag continua `false` até a Fase 1.
- **Performance:** duas chamadas `set_config` por transação (sem round-trip extra além do próprio comando);
  nenhum lock novo; nenhuma consulta nova.
- **Compatibilidade:** H2 inalterado (no-op); PostgreSQL 17 com `ddl-auto=validate`; Tarefas/Admin sem RLS.
- **Observabilidade:** nenhum log novo em caminho feliz; falha ao definir contexto vira erro interno genérico
  (500) sem detalhe ao cliente.
- **Rollback:** a V007 é aditiva em relação ao schema. Reverter o backend mantendo a V007 quebra a aplicação
  antiga (ver acima); reverter exige voltar o backend **e** manter o usuário `organiza_ai_app` (que funciona com
  ou sem as políticas) — não há `DROP POLICY` no runbook.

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
    idempotentes de `espacos`/`espaco_membros`, `GRANT` mínimo ao role `organiza_ai_app` (se existir).
  - `database/migrations/README.md` (alterado): V007 na ordem, aviso de ordem de deploy e comportamento no H2.
  - `financas/config/ContextoEspacoRls.java` (novo): `definirUsuario`, `definirEspaco`, `suportaRls`; no-op no
    H2; `IllegalStateException` sem transação/valor nulo.
  - `financas/service/EspacoPessoalService.java` (alterado): leitura em transação `readOnly` + contexto.
  - `financas/service/CriacaoEspacoPessoal.java` (alterado): contexto de usuário e, após o `INSERT`, do espaço
    novo.
  - `financas/service/ExclusaoContaFinancas.java` (alterado): contexto de usuário + contexto do espaço em cada
    iteração.
  - `docs/DEPLOY-VM-POSTGRESQL.md` (alterado): dois usuários/roles, `GRANT`s, ordem, validação e smoke test.
  - `src/test`: `ContextoEspacoRlsTests`, `RlsMigrationTests`, `PostgresRlsIsolationTests` (novos); verificações
    de chamada em `EspacoPessoalServiceTests`/`ExclusaoContaEspacoTests`; V007 no `initdb` de
    `PostgresIntegrationTests`.
- **Web:** nenhuma mudança.
- **Mobile:** nenhuma mudança.
- **Skills:** `ds-database` + `ds-code-java` + `organiza-financas-backend` + `ds-security` + `ds-privacy` +
  `ds-testing`.
- **Threat model:** não nesta tarefa (F0-T09); riscos tratados: vazamento entre espaços (RLS + `FORCE`),
  escalada por `INSERT` (WITH CHECK), contexto esquecido (fail closed), app como dono (deploy).
- **ADR:** nenhuma nova. A ADR-0006 já decide as duas camadas, o `FORCE`, o usuário não-dono e o teste com
  Testcontainers; esta tarefa implementa. A escolha do nome do role e o formato de `set_config` ficam em
  `DECISOES-F0` (D31–D38).

## 10. Testes esperados

| Cenário | Camada | Tipo | Regra |
|---|---|---|---|
| V007 declara `ENABLE`/`FORCE`, 4 políticas por tabela, `WITH CHECK`, `current_setting` de `app.usuario_id`/`app.espaco_id`, `GRANT` mínimo e nada destrutivo | repo | JUnit (lê o arquivo) | RF-01..05, CA9 |
| Sem contexto → zero linhas nas duas tabelas (usuário da aplicação) | PostgreSQL | Testcontainers | RF-09, CA2, RC-01 |
| `app.espaco_id` próprio → lê o próprio, não o alheio, e atualiza o próprio | PostgreSQL | Testcontainers | RF-03, CA3 |
| `app.espaco_id` alheio → não lê nem escreve o espaço alheio (próprio só pelo bootstrap) | PostgreSQL | Testcontainers | RF-03, CA4, RC-01 |
| Bootstrap por `app.usuario_id` (ler e criar o próprio espaço) | PostgreSQL | Testcontainers | RF-03, CA5, RC-03 |
| `INSERT` de vínculo com `espaco_id` alheio é recusado (`42501`) | PostgreSQL | Testcontainers | RF-04, CA6, RC-05 |
| `organiza_ai_app` é `NOSUPERUSER NOBYPASSRLS` e não é dono | PostgreSQL | Testcontainers | RF-05, RC-06 |
| No H2: no-op em transação, `suportaRls()==false`, falha fechada sem transação/id nulo | API | JUnit (H2) | RF-06/07, CA7 |
| Serviços definem usuário/espaço no contexto | API | JUnit (`@MockitoSpyBean`) | RF-08, CA8 |
| Fluxo HTTP e exclusão de conta seguem verdes (H2) | API | integração HTTP | RF-10, CA10, CA-tarefas |
| `ddl-auto=validate` e runbook com V007 no PostgreSQL | repo | Testcontainers | RF-01/02 |
| Gate `--backend` e `--postgres` | repo | script | DoD |

### Resultado real da execução (2026-11-29)

- `bash scripts/verify-premium.sh --backend`: **verde** — **154 testes H2**, 0 falhas/erros/skips (144 da F0-T05 +
  4 de `ContextoEspacoRlsTests` + 5 de `RlsMigrationTests` + 1 de `EspacoPessoalServiceTests` que verifica a
  chamada do contexto), além da verificação no `ExclusaoContaEspacoTests`.
- `bash scripts/verify-premium.sh --postgres`: **não roda neste ambiente** — o container `ryuk` não sobe
  (`operation not supported` no socket do Colima) e o Testcontainers **ignora** os testes: o gate executa
  `18` testes (`11` de `PostgresIntegrationTests` + `7` herdados de RLS) e todos ficam `Skipped`, reprovando
  exatamente por isso. Não há evidência local de `ddl-auto=validate` com a V007 nem das políticas em PostgreSQL
  real — precisam rodar no CI/na máquina com Docker antes do PR da fase.

## 11. Questões em aberto

Nenhuma. Spec **aprovada em 2026-11-29 (modo autônomo)**; decisões (contexto, opções, escolha e motivo) em
`docs/auto/DECISOES-F0.md`:

- **D31 — Escopo e V007 separada:** a V006 (publicada como arquivo) não é editada; a RLS chega na V007, aditiva.
- **D32 — Políticas de `espacos`/`espaco_membros`:** bootstrap por `dono_usuario_id`/`usuario_id`, leitura de
  `espacos` por dono ou vínculo (nunca só pelo contexto) e escrita restrita ao espaço em contexto.
- **D33 — `ContextoEspacoRls`:** `set_config` parametrizado (equivalente a `SET LOCAL`), no-op no H2, fail closed
  sem transação; chamadas explícitas nos serviços (sem AOP/dependência nova).
- **D34 — Leitura do espaço pessoal em transação:** `garantirPessoal` passa a `readOnly` para a RLS ver o
  contexto; o `REQUIRES_NEW` da criação continua sendo a transação que grava.
- **D35 — Dois usuários de banco:** `organiza_ai` (atual, dono/migração) e `organiza_ai_app` (runtime, sem
  `BYPASSRLS`, `GRANT` só DML), com ordem de deploy e validação no guia.
- **D36 — Testes:** Testcontainers com role de aplicação e script de papéis no `initdb`; guarda estática da V007
  no H2; verificação de chamada do contexto nos serviços.
- **D37 — Efeito no H2 e em produção:** o H2 não muda; em produção nada muda até a V007 + `DB_USERNAME` serem
  aplicados juntos, e a flag continua `false`.
