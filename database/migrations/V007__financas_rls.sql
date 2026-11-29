-- Organiza Aí 4.0 — segunda camada de isolamento do módulo Finanças: Row-Level Security (ADR-0006).
-- Aditiva e idempotente; não altera colunas, não remove dados e não é aplicada automaticamente.
--
-- PostgreSQL 17 apenas: o H2 dos testes rápidos não implementa RLS nem GRANT de role, então esta migration
-- NÃO entra em `MigrationTests` (que roda em H2). Os testes de isolamento usam Testcontainers.
--
-- Contexto de sessão (definido por `ContextoEspacoRls` na transação corrente):
--   app.usuario_id          — usuário autenticado (bootstrap do próprio espaço e "meus espaços")
--   app.espaco_id           — espaço ativo (dados financeiros)
--   app.transferencia_posse — espaço cuja posse está sendo transferida (somente a exclusão de conta define);
--                             mantém a linha de `espacos` visível ao titular durante o UPDATE (D86)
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
--   * leitura: **somente o dono**, mais o espaço marcado em `app.transferencia_posse`: no UPDATE, o PostgreSQL
--     exige que a linha **nova** também passe na política de SELECT e, depois da troca, o dono é outro usuário —
--     sem essa exceção a transferência da exclusão de conta falharia com 42501 (D86). Não há leitura por
--     `app.espaco_id` nem por vínculo: um contexto apontando para o espaço de outra pessoa não revela a linha.
--     (Quando a Fase 4 criar espaços compartilhados, a leitura do membro entra numa migration própria — e o
--     `ContextoEspacoRls` passa a aceitar a associação.)
--   * inserção: só em nome do usuário do contexto (bootstrap do espaço pessoal);
--   * atualização: **somente o dono** (`USING`). O `WITH CHECK` aceita o novo dono apenas quando o espaço está
--     marcado em `app.transferencia_posse`, variável que só a exclusão de conta define (D39) — assim o titular
--     sai sem perder o direito de eliminação;
--   * exclusão: **somente o dono**. Membro não apaga o espaço de outra pessoa.
-- Nenhuma política desta tabela consulta `espaco_membros`: é o que permite a `espaco_membros` consultar
-- `espacos` (verificação de dono) sem recursão infinita entre as políticas das duas tabelas.
-- ---------------------------------------------------------------------------------------------------------
DROP POLICY IF EXISTS espacos_leitura ON espacos;
CREATE POLICY espacos_leitura ON espacos
    FOR SELECT
    USING (
        dono_usuario_id = nullif(current_setting('app.usuario_id', true), '')::bigint
        OR id = nullif(current_setting('app.transferencia_posse', true), '')::bigint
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
    )
    WITH CHECK (
        dono_usuario_id = nullif(current_setting('app.usuario_id', true), '')::bigint
        OR id = nullif(current_setting('app.transferencia_posse', true), '')::bigint
    );

DROP POLICY IF EXISTS espacos_exclusao ON espacos;
CREATE POLICY espacos_exclusao ON espacos
    FOR DELETE
    USING (
        dono_usuario_id = nullif(current_setting('app.usuario_id', true), '')::bigint
    );

-- ---------------------------------------------------------------------------------------------------------
-- espaco_membros: vínculo usuário×espaço.
--   * leitura: os próprios vínculos ("meus espaços") **ou** os vínculos de um espaço do qual o usuário é dono
--     (necessário para a exclusão de conta escolher o próximo DONO). Um `app.espaco_id` de espaço alheio não
--     abre nada: a condição por `espaco_id` exige que o usuário seja dono do espaço;
--   * escrita (INSERT/UPDATE): só no espaço em contexto, no próprio usuário e em espaço do qual ele é dono.
--     As três condições impedem auto-vínculo `DONO` em espaço alheio mesmo com contexto errado (escalada
--     persistente). O convite/papel da Fase 4 terá mecanismo próprio: a política de UPDATE abaixo será reescrita
--     naquela migration (não está "pronta" e o role não recebe UPDATE — ver GRANT);
--   * exclusão: os próprios vínculos ou os vínculos de um espaço do qual é dono.
-- `app.transferencia_posse` não entra nestas políticas: depois da troca o titular deixa de ser dono e só remove os
-- próprios vínculos (`usuario_id = app.usuario_id`). A marca existe para a linha de `espacos` continuar visível a
-- ele durante o UPDATE, não para dar leitura/escrita dos vínculos do espaço que passou a ser de outra pessoa.
-- A consulta a `espacos` aqui é segura porque as políticas de `espacos` não consultam `espaco_membros`.
-- ---------------------------------------------------------------------------------------------------------
DROP POLICY IF EXISTS espaco_membros_leitura ON espaco_membros;
CREATE POLICY espaco_membros_leitura ON espaco_membros
    FOR SELECT
    USING (
        usuario_id = nullif(current_setting('app.usuario_id', true), '')::bigint
        OR (
            espaco_id = nullif(current_setting('app.espaco_id', true), '')::bigint
            AND EXISTS (
                SELECT 1 FROM espacos e
                WHERE e.id = espaco_membros.espaco_id
                  AND e.dono_usuario_id = nullif(current_setting('app.usuario_id', true), '')::bigint
            )
        )
    );

DROP POLICY IF EXISTS espaco_membros_insercao ON espaco_membros;
CREATE POLICY espaco_membros_insercao ON espaco_membros
    FOR INSERT
    WITH CHECK (
        espaco_id = nullif(current_setting('app.espaco_id', true), '')::bigint
        AND usuario_id = nullif(current_setting('app.usuario_id', true), '')::bigint
        AND EXISTS (
            SELECT 1 FROM espacos e
            WHERE e.id = espaco_membros.espaco_id
              AND e.dono_usuario_id = nullif(current_setting('app.usuario_id', true), '')::bigint
        )
    );

DROP POLICY IF EXISTS espaco_membros_alteracao ON espaco_membros;
CREATE POLICY espaco_membros_alteracao ON espaco_membros
    FOR UPDATE
    USING (
        usuario_id = nullif(current_setting('app.usuario_id', true), '')::bigint
        OR (
            espaco_id = nullif(current_setting('app.espaco_id', true), '')::bigint
            AND EXISTS (
                SELECT 1 FROM espacos e
                WHERE e.id = espaco_membros.espaco_id
                  AND e.dono_usuario_id = nullif(current_setting('app.usuario_id', true), '')::bigint
            )
        )
    )
    WITH CHECK (
        espaco_id = nullif(current_setting('app.espaco_id', true), '')::bigint
        AND usuario_id = nullif(current_setting('app.usuario_id', true), '')::bigint
        AND EXISTS (
            SELECT 1 FROM espacos e
            WHERE e.id = espaco_membros.espaco_id
              AND e.dono_usuario_id = nullif(current_setting('app.usuario_id', true), '')::bigint
        )
    );

DROP POLICY IF EXISTS espaco_membros_exclusao ON espaco_membros;
CREATE POLICY espaco_membros_exclusao ON espaco_membros
    FOR DELETE
    USING (
        usuario_id = nullif(current_setting('app.usuario_id', true), '')::bigint
        OR (
            espaco_id = nullif(current_setting('app.espaco_id', true), '')::bigint
            AND EXISTS (
                SELECT 1 FROM espacos e
                WHERE e.id = espaco_membros.espaco_id
                  AND e.dono_usuario_id = nullif(current_setting('app.usuario_id', true), '')::bigint
            )
        )
    );

-- ---------------------------------------------------------------------------------------------------------
-- Privilégios do usuário da aplicação: sem dono das tabelas e sem BYPASSRLS, ele só precisa de DML nas tabelas
-- do espaço e de USAGE/SELECT na sequence de `espacos` (BIGSERIAL). Nada de DDL, TRUNCATE ou REFERENCES.
-- `espaco_membros` não recebe UPDATE: troca de papel (Fase 4) terá mecanismo próprio e só então ganhará o
-- privilégio — a política de UPDATE fica pronta para esse dia. O role é criado pelo DBA (runbook); se ainda não
-- existir, a migration não falha; o passo de deploy repete os GRANTs depois de criar o role.
-- ---------------------------------------------------------------------------------------------------------
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'organiza_ai_app') THEN
        EXECUTE 'GRANT SELECT, INSERT, UPDATE, DELETE ON espacos TO organiza_ai_app';
        EXECUTE 'GRANT SELECT, INSERT, DELETE ON espaco_membros TO organiza_ai_app';
        EXECUTE 'GRANT USAGE, SELECT ON SEQUENCE espacos_id_seq TO organiza_ai_app';
    END IF;
END $$;

COMMIT;
