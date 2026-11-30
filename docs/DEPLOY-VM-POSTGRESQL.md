# Deploy VM — PostgreSQL

> Atualizado na F0-T06 (RLS, ADR-0006): a aplicação passa a conectar com um usuário **sem dono das tabelas e sem
> `BYPASSRLS`** (`organiza_ai_app`) e as migrations continuam com o usuário dono (`organiza_ai`). Senhas nunca
> aparecem neste documento: use `<segredo>` e o cofre do projeto.

## 1. Instalação

PostgreSQL 17.12 instalado via Debian, cluster `17/main`, escutando apenas em loopback.

```bash
pg_lsclusters
ss -lntp | grep 5432
```

## 2. Objetos e usuários de banco

O banco e os objetos são do usuário de **migração**; a API conecta com o usuário de **aplicação**, que não é
dono de nada e não pode ignorar a RLS.

```sql
-- Migração/owner (já existe hoje): dono das tabelas, aplica as migrations.
CREATE ROLE organiza_ai LOGIN PASSWORD '<segredo-do-migrador>'
    NOSUPERUSER NOBYPASSRLS NOCREATEDB NOCREATEROLE;

-- Aplicação (runtime): só DML, sem BYPASSRLS — a RLS alcança este usuário.
CREATE ROLE organiza_ai_app LOGIN PASSWORD '<segredo-da-aplicacao>'
    NOSUPERUSER NOBYPASSRLS NOCREATEDB NOCREATEROLE;

CREATE DATABASE organiza_ai OWNER organiza_ai;
CREATE DATABASE organiza_ai_homolog OWNER organiza_ai;  -- usado no ensaio
```

- A aplicação usa `organiza_ai_app`, nunca `postgres` nem o dono.
- `organiza_ai_homolog` e `organiza_ai_restore_test` existem apenas para ensaio.
- Nenhuma das duas roles é superusuária e nenhuma tem `BYPASSRLS`.
- O **backup** usa uma terceira role, `organiza_ai_backup`, só leitura e com `BYPASSRLS` (ou o superusuário
  `postgres` via `runuser`): o usuário da aplicação não serve para `pg_dump` sob `FORCE` — ver
  `DEPLOY-VM-BACKUP.md`.

### 2.1 Privilégios do usuário da aplicação (executar como `organiza_ai`, dono)

**Crie a role antes das migrations financeiras.** A V007 já concede o mínimo das tabelas do espaço financeiro
(`espacos`: SELECT/INSERT/UPDATE/DELETE; `espaco_membros`: SELECT/INSERT/DELETE, sem UPDATE), a V008 faz o mesmo
para `auditoria_financeira` (SELECT/INSERT, com `REVOKE UPDATE, DELETE, TRUNCATE`) e `chaves_idempotencia`
(SELECT/INSERT/DELETE), a V009 concede SELECT/INSERT/UPDATE/DELETE em `contas_financeiras` (com
`REVOKE TRUNCATE`), a V010 faz o mesmo em `categorias_financeiras` e a V011 em `lancamentos` — além de
`UPDATE (ip, user_agent)` na trilha + a política `auditoria_financeira_expurgo_pii` (DD-03/ADR-0012). Os `GRANT`
dessas migrations só rodam
**se a role já existir** (`IF EXISTS (pg_roles)`): criar `organiza_ai_app` depois delas deixa as tabelas sem
privilégio (`42501` no smoke test) — repita o bloco idempotente abaixo. Para o resto do schema (Tarefas, Admin,
conta), conceda DML por grupo de tabelas —
**sem** DDL, `TRUNCATE` ou `REFERENCES`:

```sql
GRANT CONNECT ON DATABASE organiza_ai TO organiza_ai_app;
GRANT USAGE ON SCHEMA public TO organiza_ai_app;

-- Tarefas, conta e Admin: DML explícito (finanças ficam com o GRANT da V007, mais restrito).
GRANT SELECT, INSERT, UPDATE, DELETE ON
    usuarios, categorias, tarefas, sessoes, tarefa_conclusoes, habitos, habito_registros,
    tentativas_login, auditoria_admin, politicas_seguranca, firewall_regras, firewall_historico,
    firewall_snapshots, firewall_estado, planejamentos, sessoes_foco
TO organiza_ai_app;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO organiza_ai_app;

-- Tabelas que nascerem com o owner de migração herdam apenas SELECT/INSERT por padrão.
-- UPDATE/DELETE são concedidos explicitamente na migration de cada tabela que precise deles,
-- para uma tabela nova não nascer com escrita ampla por esquecimento.
ALTER DEFAULT PRIVILEGES FOR ROLE organiza_ai IN SCHEMA public
    GRANT SELECT, INSERT ON TABLES TO organiza_ai_app;
ALTER DEFAULT PRIVILEGES FOR ROLE organiza_ai IN SCHEMA public
    GRANT USAGE, SELECT ON SEQUENCES TO organiza_ai_app;
```

**Repetição idempotente dos `GRANT`s financeiros** (rode **depois de criar a role** se a V008/V009/V010 já
estavam aplicadas sem ela; é seguro executar antes das migrations — só age nas tabelas/sequence que existirem):

```sql
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'organiza_ai_app') THEN
        IF to_regclass('public.auditoria_financeira') IS NOT NULL THEN
            EXECUTE 'GRANT SELECT, INSERT ON auditoria_financeira TO organiza_ai_app';
            EXECUTE 'REVOKE UPDATE, DELETE, TRUNCATE ON auditoria_financeira FROM organiza_ai_app';
            EXECUTE 'GRANT UPDATE (ip, user_agent) ON auditoria_financeira TO organiza_ai_app';
            EXECUTE 'DROP POLICY IF EXISTS auditoria_financeira_expurgo_pii ON auditoria_financeira';
            EXECUTE 'CREATE POLICY auditoria_financeira_expurgo_pii ON auditoria_financeira
                FOR UPDATE TO organiza_ai_app
                USING (espaco_id = nullif(current_setting(''app.espaco_id'', true), '''')::bigint
                       AND ocorrido_em < now() - interval ''6 months''
                       AND (ip IS NOT NULL OR user_agent IS NOT NULL))
                WITH CHECK (ip IS NULL AND user_agent IS NULL)';
            EXECUTE 'CREATE OR REPLACE FUNCTION auditoria_financeira_somente_pii() RETURNS trigger AS $funcao$
                BEGIN
                    IF (to_jsonb(NEW) - ''ip'' - ''user_agent'' - ''ator_usuario_id'')
                       IS DISTINCT FROM (to_jsonb(OLD) - ''ip'' - ''user_agent'' - ''ator_usuario_id'') THEN
                        RAISE EXCEPTION ''auditoria_financeira e append-only: somente ip e user_agent podem ser anulados'';
                    END IF;
                    IF NEW.ator_usuario_id IS DISTINCT FROM OLD.ator_usuario_id
                       AND NEW.ator_usuario_id IS NOT NULL THEN
                        RAISE EXCEPTION ''auditoria_financeira: o ator somente pode ser anulado'';
                    END IF;
                    IF (NEW.ip IS DISTINCT FROM OLD.ip AND NEW.ip IS NOT NULL)
                       OR (NEW.user_agent IS DISTINCT FROM OLD.user_agent AND NEW.user_agent IS NOT NULL) THEN
                        RAISE EXCEPTION ''auditoria_financeira: ip e user_agent somente podem ser anulados'';
                    END IF;
                    RETURN NEW;
                END;
                $funcao$ LANGUAGE plpgsql';
            EXECUTE 'DROP TRIGGER IF EXISTS trg_auditoria_financeira_somente_pii ON auditoria_financeira';
            EXECUTE 'CREATE TRIGGER trg_auditoria_financeira_somente_pii
                BEFORE UPDATE ON auditoria_financeira
                FOR EACH ROW EXECUTE FUNCTION auditoria_financeira_somente_pii()';
            EXECUTE 'GRANT USAGE, SELECT ON SEQUENCE auditoria_financeira_id_seq TO organiza_ai_app';
        END IF;
        IF to_regclass('public.chaves_idempotencia') IS NOT NULL THEN
            EXECUTE 'GRANT SELECT, INSERT, DELETE ON chaves_idempotencia TO organiza_ai_app';
            EXECUTE 'REVOKE TRUNCATE ON chaves_idempotencia FROM organiza_ai_app';
        END IF;
        IF to_regclass('public.contas_financeiras') IS NOT NULL THEN
            EXECUTE 'GRANT SELECT, INSERT, UPDATE, DELETE ON contas_financeiras TO organiza_ai_app';
            EXECUTE 'REVOKE TRUNCATE ON contas_financeiras FROM organiza_ai_app';
            EXECUTE 'GRANT USAGE, SELECT ON SEQUENCE contas_financeiras_id_seq TO organiza_ai_app';
        END IF;
        IF to_regclass('public.categorias_financeiras') IS NOT NULL THEN
            EXECUTE 'GRANT SELECT, INSERT, UPDATE, DELETE ON categorias_financeiras TO organiza_ai_app';
            EXECUTE 'REVOKE TRUNCATE ON categorias_financeiras FROM organiza_ai_app';
            EXECUTE 'GRANT USAGE, SELECT ON SEQUENCE categorias_financeiras_id_seq TO organiza_ai_app';
        END IF;
        IF to_regclass('public.lancamentos') IS NOT NULL THEN
            EXECUTE 'GRANT SELECT, INSERT, UPDATE, DELETE ON lancamentos TO organiza_ai_app';
            EXECUTE 'REVOKE TRUNCATE ON lancamentos FROM organiza_ai_app';
            EXECUTE 'GRANT USAGE, SELECT ON SEQUENCE lancamentos_id_seq TO organiza_ai_app';
        END IF;
    END IF;
END $$;
```

- `auditoria_financeira` é append-only: `SELECT`/`INSERT`, com `REVOKE UPDATE, DELETE, TRUNCATE`. A única exceção
  é o expurgo de PII (DD-03/ADR-0012): `UPDATE (ip, user_agent)` (coluna, não tabela) + política
  `auditoria_financeira_expurgo_pii` por espaço/6 meses + trigger `trg_auditoria_financeira_somente_pii` (recusa
  conteúdo fora de `ip`/`user_agent` por comparação genérica e PII nova; aceita `ator_usuario_id` → `NULL` na
  exclusão de conta pela FK `ON DELETE SET NULL`). Nunca troque por `GRANT ALL`/`GRANT ... ON ALL TABLES` —
  reabriria a trilha (ADR-0008).
- `chaves_idempotencia` não tem sequence (PK `(espaco_id, chave)`) e recebe `DELETE` para o expurgo de 24 h.
- `contas_financeiras`, `categorias_financeiras` e `lancamentos` recebem DML completo e `REVOKE TRUNCATE` (não
  passa pela RLS). Conta/categoria com lançamento não é apagada (FK composta `RESTRICT`; a API responde 409).

- Isso vale para `organiza_ai_homolog` também (repita como owner do banco de ensaio).
- Tabelas *append-only* recebem só `INSERT`/`SELECT`: `auditoria_financeira` (V008) já nasce assim e a migration
  faz `REVOKE UPDATE, DELETE, TRUNCATE` caso o default ou um `GRANT` anterior tenha concedido algo a mais.
- `espaco_membros` **não** recebe `UPDATE`: troca de papel (Fase 4) terá mecanismo próprio e concederá o
  privilégio junto da regra.
- Não use `GRANT ... ON ALL TABLES` depois da V007: reabriria `UPDATE` em `espaco_membros`.

## 3. Migrações aplicadas

Ordem executada em homologação e depois em produção (como `organiza_ai`). A role `organiza_ai_app` e os
privilégios do §2.1 são criados **antes** da V006/V008/V009/V010/V011/V012/V013 (ver §3.1), para os `GRANT`
condicionais das migrations valerem:

1. `database/schema.sql`
2. `V002__mobile_produtividade.sql`
3. `V003__premium_produtividade.sql`
4. `V004__admin_rbac_seguranca_firewall.sql`
5. `V005__planejamento_foco.sql`
6. `V006__financas_base.sql` — **antes** do jar 4.0 (`ddl-auto=validate` exige `espacos`/`espaco_membros`)
7. `V008__financas_idempotencia_auditoria.sql` — auditoria e idempotência (F0-T07); aditiva, **antes** do jar 4.0
   e pode entrar junto da V006
8. `V009__financas_contas.sql` — contas financeiras (F1-T01); aditiva, **antes do jar 4.0** (o jar com
   `ContaFinanceira` não sobe sem ela) e pode entrar junto da V006/V008
9. `V010__financas_categorias.sql` — categorias financeiras (F1-T02); aditiva, **antes do jar 4.0** (o jar com
   `CategoriaFinanceira` não sobe sem ela) e pode entrar junto da V006/V008/V009
10. `V011__financas_lancamentos.sql` — lançamentos e expurgo de PII (F1-T03); aditiva, **antes do jar 4.0** (o jar
    com `LancamentoFinanceiro` não sobe sem ela), **depois da V009/V010** (FK composta usa o `UNIQUE (espaco_id,
    id)` de contas e as categorias) e pode entrar junto da V006/V008/V009/V010
11. `V012__financas_transferencias.sql` — transferências (F1-T04); aditiva (colunas `grupo_transferencia_id`/
    `direcao_transferencia`, CHECKs e índice único parcial em `lancamentos`), **antes do jar 4.0** (o
    `ddl-auto=validate` do `LancamentoFinanceiro` exige as colunas) e **depois da V011**; não cria tabela nem
    concede privilégio novo (o `GRANT` de tabela da V011 cobre as colunas)
12. `V013__financas_ajustes.sql` — ajuste de saldo (F1-T07); aditiva (coluna `direcao_ajuste`, CHECK do tipo
    ampliado e três CHECKs da linha de ajuste em `lancamentos`), **antes do jar 4.0** (o `ddl-auto=validate` do
    `LancamentoFinanceiro` exige a coluna) e **depois da V011/V012**; não cria tabela nem concede privilégio novo
    (o `GRANT` de tabela da V011 cobre a coluna). Os `ADD CONSTRAINT ... CHECK` validam a tabela inteira sob lock
    exclusivo (janela curta no MVP); se `lancamentos` crescer, usar `NOT VALID` + `VALIDATE CONSTRAINT` com
    `lock_timeout` (D232)
13. **`V007__financas_rls.sql`** — **somente depois** do backend 4.0 com `ContextoEspacoRls` no ar (a migration liga
    `FORCE ROW LEVEL SECURITY` em `espacos`/`espaco_membros`; ver §3.1)

Resultado: **21 tabelas** em `public` após a V013 (nenhuma tabela nova desde a V011).

> **Exclusão manual de espaço com a V010/V011 aplicada.** A FK autorreferente de `categorias_financeiras` é
> `RESTRICT` (simples e composta por espaço) e as FKs compostas de `lancamentos` para conta/categoria também são
> `RESTRICT`. Um `DELETE FROM espacos WHERE id = ...` **pode** falhar com SQLState **`23503`**
> (`fk_categorias_financeiras_pai_fkey`/`fk_categorias_financeiras_pai_espaco_fkey`/
> `fk_lancamentos_conta_espaco_fkey`/`fk_lancamentos_categoria_espaco_fkey`) quando o espaço tem raízes **com
> filhas** ou lançamentos: a cascata apaga em ordem não controlada e o `RESTRICT` bloqueia. Remova primeiro os
> lançamentos (`WHERE espaco_id = ?`), depois as filhas das categorias (`categoria_pai_id IS NOT NULL`) e as
> raízes, ou use o fluxo de exclusão de conta da API (mesma ordem em `ExclusaoContaFinancas`, que também apaga a
> trilha/chaves). Não use `TRUNCATE` (não passa pela RLS e a role da aplicação não tem o privilégio).

### 3.1 Ordem obrigatória da janela da 4.0 (RLS)

A V007 liga `FORCE ROW LEVEL SECURITY` em `espacos`/`espaco_membros`. Aplicá-la com o backend antigo (conectando
como dono, sem contexto) quebraria `GET /api/financas/espaco` e a exclusão de conta. As
V006/V008/V009/V010/V011/V012/V013 são aditivas e precisam estar aplicadas **antes** do jar 4.0 (senão o
`ddl-auto=validate` não deixa o backend subir); a V012 depois da V011 e a V013 depois da V012. Sequência:

1. Criar a role `organiza_ai_app` e conceder os privilégios do §2.1.
2. Aplicar a V006, se ainda não estiver aplicada: o backend valida o schema com `ddl-auto=validate` e **não sobe**
   sem `espacos`/`espaco_membros`.
3. Aplicar a **V008**, a **V009**, a **V010**, a **V011**, a **V012** e a **V013** (aditivas: `auditoria_financeira`,
   `chaves_idempotencia`, `contas_financeiras`, `categorias_financeiras`, `lancamentos`, as colunas de
   transferência e a coluna/direção de ajuste, todas com RLS e `GRANT` próprio — a V012 e a V013 não criam tabela e
   herdam a RLS/`GRANT` de `lancamentos`;
   a V011 também cria a exceção de expurgo de PII), **antes do jar 4.0**. Nenhuma delas exige o backend
   novo; os `GRANT` só entram se a role do passo 1 existir (senão, repita o bloco idempotente do §2.1). Podem
   entrar junto da V006; a V011 depois da V009/V010, a V012 depois da V011 e a V013 depois da V012.
4. Publicar o backend 4.0 com `DB_USERNAME=organiza_ai_app` e `DB_PASSWORD=<segredo-da-aplicacao>` (as
   V006/V008/V009/V010/V011/V012/V013 já estão no lugar; a aplicação define o contexto de RLS). **`DB_USERNAME` não
   tem default**:
   sem a variável o backend não sobe — é proposital, para nunca cair em `postgres` e deixar a RLS decorativa.
   A verificação `app.rls.exigir-usuario-restrito` (padrão `true`) falha o startup se o usuário for superusuário,
   tiver `BYPASSRLS` ou for dono de `espacos`/`espaco_membros`/`contas_financeiras`/`categorias_financeiras`/
   `lancamentos`; desligue só em teste/diagnóstico.
5. Aplicar a **V007** como `organiza_ai`, **depois** do backend novo no ar (a única migration que fica para o fim da
   janela; liga o `FORCE` em `espacos`/`espaco_membros`).
6. Smoke test (com `MODULOS_FINANCAS_HABILITADO=true` no ensaio):
   - **antes da V007** (backend novo + V006/V008/V009/V010/V011/V012/V013): `GET /api/financas/espaco` → 200 com as 36
     categorias padrão; `POST /api/financas/contas`, `POST /api/financas/categorias`,
     `POST /api/financas/lancamentos`, `POST /api/financas/transferencias` e `POST /api/financas/ajustes` com
     `Idempotency-Key` → 201 + `Location`
     (nos três primeiros e no ajuste; a transferência não tem `Location` e o replay devolve o mesmo 201/corpo);
     `GET` das listas
     → 200; exclusão de conta → 204; a rotina de expurgo de PII inicia 1 h após o start (flag ligada) e pode ser
     conferida no log pela contagem;
   - **depois da V007**: repetir `GET /api/financas/espaco`, o CRUD de conta/categoria/lançamento, a transferência
     (201/replay), o ajuste (201/replay) e a exclusão de conta; Tarefas intactas.

Reversão: voltar o backend **exige um backend que defina o contexto** (`ContextoEspacoRls`) e a role
`organiza_ai_app` — as políticas permanecem e não atrapalham. Reverter para um backend anterior à F0-T06 com a
V007 aplicada **quebra** `GET /api/financas/espaco` e a exclusão de conta. `ALTER TABLE ... NO FORCE ROW LEVEL
SECURITY`/`DISABLE ROW LEVEL SECURITY` só como último recurso, com registro do motivo, janela e restauração
imediata depois; não há `DROP POLICY` no runbook.

## 4. Correção de ownership

As migrações foram executadas como `postgres` na primeira instalação; as tabelas nasceram com owner `postgres` e
o backend recebeu “permissão negada”. Correção aplicada nos dois bancos:

```sql
DO $$
DECLARE r RECORD;
BEGIN
  FOR r IN SELECT tablename FROM pg_tables WHERE schemaname='public' LOOP
    EXECUTE 'ALTER TABLE public.'||quote_ident(r.tablename)||' OWNER TO organiza_ai';
  END LOOP;
  FOR r IN SELECT sequence_name FROM information_schema.sequences WHERE sequence_schema='public' LOOP
    EXECUTE 'ALTER SEQUENCE public.'||quote_ident(r.sequence_name)||' OWNER TO organiza_ai';
  END LOOP;
END $$;
GRANT ALL ON SCHEMA public TO organiza_ai;
```

O owner continua sendo o usuário de **migração** (`organiza_ai`). Não transfira a posse para
`organiza_ai_app`: `FORCE ROW LEVEL SECURITY` alcança o dono, e a aplicação precisa de um usuário comum.

## 5. Validação

### 5.1 Schema

- Backend inicia com `ddl-auto=validate`.
- Hibernate conectou em `jdbc:postgresql://127.0.0.1:5432/organiza_ai`.
- Dialect PostgreSQL, versão 17.12.
- Nenhum erro de validação após ownership.
- `SHOW`/log de startup mostra `current_user = organiza_ai_app` (nunca `postgres`); a verificação de startup
  (`app.rls.exigir-usuario-restrito`) não falhou.

### 5.2 Roles e RLS (executar como `postgres` ou como owner)

> **Atenção:** com `FORCE ROW LEVEL SECURITY`, consultas manuais feitas **como dono** (`organiza_ai`) em
> `espacos`/`espaco_membros` também são filtradas (sem `app.usuario_id`/`app.espaco_id` no `psql`, o resultado é
> vazio). Para inspeção use o superusuário `postgres`, a role de backup (`BYPASSRLS`) ou defina o contexto na
> sessão (`SET app.usuario_id = ...`). O `pg_dump` segue a mesma regra — ver `DEPLOY-VM-BACKUP.md`.
>
> Isso vale também para **DML em migration/script de manutenção**: `UPDATE`/`DELETE` em tabela financeira rodando
> como dono sob `FORCE` afeta **0 linhas em silêncio** — confira a contagem e defina o contexto (ou rode como
> `postgres`) quando a intenção for corrigir dados.

```sql
-- Nenhuma das roles pode ser superusuária nem ignorar RLS (a de backup é a exceção: BYPASSRLS).
SELECT rolname, rolsuper, rolbypassrls, rolcreatedb, rolcreaterole
FROM pg_roles
WHERE rolname IN ('organiza_ai', 'organiza_ai_app', 'organiza_ai_backup');
-- esperado: organiza_ai/organiza_ai_app com rolsuper = f e rolbypassrls = f;
--           organiza_ai_backup com rolbypassrls = t (somente leitura, ver DEPLOY-VM-BACKUP.md).

-- O dono de todas as tabelas é o usuário de migração.
SELECT tableowner, count(*) FROM pg_tables
WHERE schemaname = 'public' GROUP BY tableowner;
-- esperado: organiza_ai = 21 (nenhuma tabela de organiza_ai_app).

-- FORCE ligado nas duas tabelas do espaço.
SELECT relname, relrowsecurity, relforcerowsecurity FROM pg_class
WHERE relname IN ('espacos', 'espaco_membros');
-- esperado: t | t nas duas.

-- Políticas criadas (4 por tabela de negócio; a trilha tem 3 com a exceção de PII): espacos por dono, com a marca
-- de transferência no WITH CHECK e na leitura (a linha nova do UPDATE também passa pelo SELECT); espaco_membros por
-- usuário/dono do espaço (sem leitura ampla pelo contexto); lancamentos por app.espaco_id; auditoria com a
-- política de expurgo por espaço/idade.
SELECT tablename, policyname, cmd FROM pg_policies
WHERE schemaname = 'public' AND tablename IN ('espacos', 'espaco_membros', 'lancamentos', 'auditoria_financeira')
ORDER BY tablename, policyname;

-- Privilégios do usuário da aplicação nas tabelas do espaço (sem DDL/TRUNCATE/REFERENCES).
SELECT grantee, table_name, privilege_type FROM information_schema.role_table_grants
WHERE grantee = 'organiza_ai_app' AND table_name IN ('espacos', 'espaco_membros')
ORDER BY table_name, privilege_type;
-- esperado: espacos S/I/U/D; espaco_membros S/I/D (sem UPDATE).
-- A exceção de PII é de coluna: confira com
SELECT grantee, table_name, column_name, privilege_type FROM information_schema.role_column_grants
WHERE grantee = 'organiza_ai_app' AND table_name = 'auditoria_financeira'
ORDER BY column_name, privilege_type;
-- esperado: ip e user_agent com UPDATE; nenhuma outra coluna.
```

Prova funcional (sem expor dado real): conectar como `organiza_ai_app` e, em transação, conferir que sem
contexto não há linhas e que o `set_config` funciona:

```sql
BEGIN;
SELECT count(*) FROM espacos;                          -- esperado: 0 (sem app.usuario_id)
SELECT set_config('app.usuario_id', '<id-de-teste>', true);
SELECT count(*) FROM espacos;                          -- esperado: 1 (o espaço do próprio usuário)
SELECT set_config('app.espaco_id', '<id-do-espaco>', true);
SELECT count(*) FROM espaco_membros;                   -- esperado: >= 1 (vínculos do usuário/espaço)
ROLLBACK;
```

`app.usuario_id` é o que permite ler o próprio espaço (`dono_usuario_id`) e os próprios vínculos;
`app.espaco_id` habilita os dados do espaço ativo (em `espaco_membros`, a escrita). O servidor define os dois
depois de autenticar e conferir a associação — nunca a partir de parâmetro do cliente.

## 6. Dados atuais

| Item | Quantidade |
|---|---:|
| Tabelas | 14 (16 após a V006; 18 após a V008; 19 após a V009; 20 após a V010; 21 após a V011) |
| Usuários | 3 (1 SUPER_ADMIN ativo + 2 contas de teste anonimizadas) |
| Tarefas | 0 |
| Categorias | 0 |
| Hábitos | 0 |
| Política de segurança | 1 |
| Regras firewall DEMO | 5 |

As contas de teste foram anonimizadas após a homologação; nenhum dado de demonstração foi mantido.

## 7. Acesso

```bash
sudo -u postgres psql -d organiza_ai
sudo -u postgres psql -d organiza_ai -c '\dt'
```

A role da aplicação acessa via TCP local com senha (SCRAM). Porta 5432 não é exposta.

## 8. Backup e restauração

Ver `DEPLOY-VM-BACKUP.md`. O dump foi restaurado em banco isolado e apresentou 14 tabelas,
1 SUPER_ADMIN e a política de segurança. Restauração posterior à V007 exige recriar as roles antes de conceder os
privilégios do §2.1 (`pg_dump` não leva roles).
