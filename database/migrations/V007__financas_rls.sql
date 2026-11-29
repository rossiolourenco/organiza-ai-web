-- Organiza Aí 4.0 — segunda camada de isolamento do módulo Finanças: Row-Level Security (ADR-0006).
-- Aditiva e idempotente; não altera colunas, não remove dados e não é aplicada automaticamente.
--
-- PostgreSQL 17 apenas: o H2 dos testes rápidos não implementa RLS nem GRANT de role, então esta migration
-- NÃO entra em `MigrationTests` (que roda em H2). Os testes de isolamento usam Testcontainers.
--
-- Contexto de sessão (definido por `ContextoEspacoRls` na transação corrente):
--   app.usuario_id — usuário autenticado (bootstrap do próprio espaço e "meus espaços")
--   app.espaco_id  — espaço ativo (dados financeiros)
-- `current_setting(nome, true)` devolve NULL quando a variável nunca foi definida e `nullif(..., '')` cobre
-- também o valor vazio: nos dois casos a comparação é NULL e a linha não casa (fail closed, nunca leitura ampla).
--
-- Ordem de deploy (docs/DEPLOY-VM-POSTGRESQL.md): aplicar somente com o backend que define o contexto no ar e
-- com a aplicação conectando como `organiza_ai_app` (não dona, sem BYPASSRLS). Com FORCE, o dono das tabelas
-- também fica sujeito às políticas.
BEGIN;

-- `FORCE` é o que alcança o dono da tabela; sem `FORCE`, um dono (ou superusuário) ignora as políticas.
ALTER TABLE espacos ENABLE ROW LEVEL SECURITY;
ALTER TABLE espacos FORCE ROW LEVEL SECURITY;
ALTER TABLE espaco_membros ENABLE ROW LEVEL SECURITY;
ALTER TABLE espaco_membros FORCE ROW LEVEL SECURITY;

-- ---------------------------------------------------------------------------------------------------------
-- espacos: raiz do isolamento, sem `espaco_id`.
--   * leitura: o próprio espaço (dono) **ou** um espaço do qual o usuário é membro (Fase 4). Não há leitura
--     pelo `app.espaco_id`: um contexto apontando para o espaço de outra pessoa não revela a linha;
--   * inserção: só em nome do usuário do contexto (bootstrap do espaço pessoal);
--   * atualização: as mesmas condições de leitura, com WITH CHECK equivalente (a transferência de posse da
--     exclusão de conta roda com o titular ainda como membro);
--   * exclusão: dono ou membro.
-- ---------------------------------------------------------------------------------------------------------
DROP POLICY IF EXISTS espacos_leitura ON espacos;
CREATE POLICY espacos_leitura ON espacos
    FOR SELECT
    USING (
        dono_usuario_id = nullif(current_setting('app.usuario_id', true), '')::bigint
        OR EXISTS (
            SELECT 1 FROM espaco_membros m
            WHERE m.espaco_id = espacos.id
              AND m.usuario_id = nullif(current_setting('app.usuario_id', true), '')::bigint
        )
    );

DROP POLICY IF EXISTS espacos_insercao ON espacos;
CREATE POLICY espacos_insercao ON espacos
    FOR INSERT
    WITH CHECK (
        dono_usuario_id = nullif(current_setting('app.usuario_id', true), '')::bigint
    );

DROP POLICY IF EXISTS espacos_alteracao ON espacos;
CREATE POLICY espacos_alteracao ON espacos
    FOR UPDATE
    USING (
        dono_usuario_id = nullif(current_setting('app.usuario_id', true), '')::bigint
        OR EXISTS (
            SELECT 1 FROM espaco_membros m
            WHERE m.espaco_id = espacos.id
              AND m.usuario_id = nullif(current_setting('app.usuario_id', true), '')::bigint
        )
    )
    WITH CHECK (
        dono_usuario_id = nullif(current_setting('app.usuario_id', true), '')::bigint
        OR EXISTS (
            SELECT 1 FROM espaco_membros m
            WHERE m.espaco_id = espacos.id
              AND m.usuario_id = nullif(current_setting('app.usuario_id', true), '')::bigint
        )
    );

DROP POLICY IF EXISTS espacos_exclusao ON espacos;
CREATE POLICY espacos_exclusao ON espacos
    FOR DELETE
    USING (
        dono_usuario_id = nullif(current_setting('app.usuario_id', true), '')::bigint
        OR EXISTS (
            SELECT 1 FROM espaco_membros m
            WHERE m.espaco_id = espacos.id
              AND m.usuario_id = nullif(current_setting('app.usuario_id', true), '')::bigint
        )
    );

-- ---------------------------------------------------------------------------------------------------------
-- espaco_membros: vínculo usuário×espaço.
--   * leitura: o espaço em contexto ou os vínculos do usuário do contexto ("meus espaços", inclusive espaço de
--     terceiro na Fase 4). O contexto é definido pelo servidor depois de conferir a associação (`EspacoAtual`);
--     a leitura de `espacos` é restrita ao dono ou a um vínculo do usuário e não usa o contexto;
--   * escrita (INSERT/UPDATE): somente no espaço em contexto. O `OR usuario_id` vale só para leitura, então
--     inserir um vínculo em espaço alheio é recusado pelo banco;
--   * exclusão: espaço em contexto ou vínculo do próprio usuário (remoção no fluxo de exclusão de conta).
-- ---------------------------------------------------------------------------------------------------------
DROP POLICY IF EXISTS espaco_membros_leitura ON espaco_membros;
CREATE POLICY espaco_membros_leitura ON espaco_membros
    FOR SELECT
    USING (
        espaco_id = nullif(current_setting('app.espaco_id', true), '')::bigint
        OR usuario_id = nullif(current_setting('app.usuario_id', true), '')::bigint
    );

DROP POLICY IF EXISTS espaco_membros_insercao ON espaco_membros;
CREATE POLICY espaco_membros_insercao ON espaco_membros
    FOR INSERT
    WITH CHECK (
        espaco_id = nullif(current_setting('app.espaco_id', true), '')::bigint
    );

DROP POLICY IF EXISTS espaco_membros_alteracao ON espaco_membros;
CREATE POLICY espaco_membros_alteracao ON espaco_membros
    FOR UPDATE
    USING (
        espaco_id = nullif(current_setting('app.espaco_id', true), '')::bigint
        OR usuario_id = nullif(current_setting('app.usuario_id', true), '')::bigint
    )
    WITH CHECK (
        espaco_id = nullif(current_setting('app.espaco_id', true), '')::bigint
    );

DROP POLICY IF EXISTS espaco_membros_exclusao ON espaco_membros;
CREATE POLICY espaco_membros_exclusao ON espaco_membros
    FOR DELETE
    USING (
        espaco_id = nullif(current_setting('app.espaco_id', true), '')::bigint
        OR usuario_id = nullif(current_setting('app.usuario_id', true), '')::bigint
    );

-- ---------------------------------------------------------------------------------------------------------
-- Privilégios do usuário da aplicação: sem dono das tabelas e sem BYPASSRLS, ele só precisa de DML nas tabelas
-- do espaço e de USAGE/SELECT na sequence de `espacos` (BIGSERIAL). Nada de DDL, TRUNCATE ou REFERENCES.
-- O role é criado pelo DBA (runbook) — se ainda não existir, a migration não falha; o passo de deploy repete
-- os GRANTs depois de criar o role.
-- ---------------------------------------------------------------------------------------------------------
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'organiza_ai_app') THEN
        EXECUTE 'GRANT SELECT, INSERT, UPDATE, DELETE ON espacos, espaco_membros TO organiza_ai_app';
        EXECUTE 'GRANT USAGE, SELECT ON SEQUENCE espacos_id_seq TO organiza_ai_app';
    END IF;
END $$;

COMMIT;
