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

### 2.1 Privilégios do usuário da aplicação (executar como `organiza_ai`, dono)

A V007 já concede o mínimo das tabelas do espaço financeiro (`espacos`, `espaco_membros`). Para o resto do
schema (Tarefas, Admin, conta), conceda DML e sequences — **sem** DDL, `TRUNCATE` ou `REFERENCES`:

```sql
GRANT CONNECT ON DATABASE organiza_ai TO organiza_ai_app;
GRANT USAGE ON SCHEMA public TO organiza_ai_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA public TO organiza_ai_app;
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO organiza_ai_app;

-- Tabelas e sequences que ainda nascerem com o owner de migração herdam o mesmo mínimo.
ALTER DEFAULT PRIVILEGES FOR ROLE organiza_ai IN SCHEMA public
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO organiza_ai_app;
ALTER DEFAULT PRIVILEGES FOR ROLE organiza_ai IN SCHEMA public
    GRANT USAGE, SELECT ON SEQUENCES TO organiza_ai_app;
```

- Isso vale para `organiza_ai_homolog` também (repita como owner do banco de ensaio).
- Tabelas *append-only* (ex.: futura `auditoria_financeira`) recebem privilégio restrito na migration delas —
  não use esta concessão larga como desculpa para dar `UPDATE`/`DELETE` nelas.

## 3. Migrações aplicadas

Ordem executada em homologação e depois em produção (como `organiza_ai`):

1. `database/schema.sql`
2. `V002__mobile_produtividade.sql`
3. `V003__premium_produtividade.sql`
4. `V004__admin_rbac_seguranca_firewall.sql`
5. `V005__planejamento_foco.sql`
6. `V006__financas_base.sql`
7. **`V007__financas_rls.sql`** — somente na janela de deploy da 4.0 com o backend novo (ver §3.1)

Resultado: **16 tabelas** em `public` após a V006.

### 3.1 Ordem obrigatória da janela da 4.0 (RLS)

A V007 liga `FORCE ROW LEVEL SECURITY`. Aplicá-la com o backend antigo (conectando como dono, sem contexto)
quebraria `GET /api/financas/espaco` e a exclusão de conta. Sequência:

1. Criar a role `organiza_ai_app` e conceder os privilégios do §2.1.
2. Publicar o backend com `DB_USERNAME=organiza_ai_app` e `DB_PASSWORD=<segredo-da-aplicacao>` (a aplicação já
   define o contexto de RLS; sem a V007 o `set_config` é inofensivo).
3. Aplicar a V006, se ainda não estiver aplicada (o backend exige: `ddl-auto=validate`).
4. Aplicar a **V007** como `organiza_ai`.
5. Smoke test (com `MODULOS_FINANCAS_HABILITADO=true` no ensaio): `GET /api/financas/espaco` → 200; exclusão de
   conta → 204; Tarefas intactas.

Reversão: voltar o backend **e** manter a role `organiza_ai_app` (funciona com ou sem as políticas); não há
`DROP POLICY` no runbook — as políticas não atrapalham o backend novo e a role de aplicação é o estado final.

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
- `SHOW`/log de startup mostra `current_user = organiza_ai_app` (nunca `postgres`).

### 5.2 Roles e RLS (executar como `postgres` ou como owner)

```sql
-- Nenhuma das roles pode ser superusuária nem ignorar RLS.
SELECT rolname, rolsuper, rolbypassrls, rolcreatedb, rolcreaterole
FROM pg_roles
WHERE rolname IN ('organiza_ai', 'organiza_ai_app');
-- esperado: rolsuper = f e rolbypassrls = f nas duas.

-- O dono de todas as tabelas é o usuário de migração.
SELECT tableowner, count(*) FROM pg_tables
WHERE schemaname = 'public' GROUP BY tableowner;
-- esperado: organiza_ai = 16 (nenhuma tabela de organiza_ai_app).

-- FORCE ligado nas duas tabelas do espaço.
SELECT relname, relrowsecurity, relforcerowsecurity FROM pg_class
WHERE relname IN ('espacos', 'espaco_membros');
-- esperado: t | t nas duas.

-- Políticas criadas (4 por tabela).
SELECT tablename, policyname, cmd FROM pg_policies
WHERE schemaname = 'public' AND tablename IN ('espacos', 'espaco_membros')
ORDER BY tablename, policyname;

-- Privilégios do usuário da aplicação nas tabelas do espaço (sem DDL/TRUNCATE/REFERENCES).
SELECT grantee, table_name, privilege_type FROM information_schema.role_table_grants
WHERE grantee = 'organiza_ai_app' AND table_name IN ('espacos', 'espaco_membros')
ORDER BY table_name, privilege_type;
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
| Tabelas | 14 (16 após a V006) |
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
