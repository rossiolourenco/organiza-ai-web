-- Organiza Aí 4.0 — base financeira: trilha de auditoria append-only e idempotência de criação (F0-T07).
-- Aditiva e idempotente: cria duas tabelas novas, não altera tabela existente, não remove dado e não é
-- aplicada automaticamente. As tabelas de negócio (contas, lançamentos, cartões, faturas, ...) nascem na Fase 1.
--
-- PostgreSQL 17 apenas: `JSONB`, Row-Level Security e `GRANT` de role não existem no H2 dos testes rápidos.
-- O comportamento em H2 usa uma tabela espelho em `src/test/resources/financas/v008-h2.sql` (guardada por
-- `IdempotenciaBaseTests`, que confere as colunas das duas definições); a migration de verdade é exercitada no
-- `PostgresIntegrationTests`, que a aplica no initdb do container.
--
-- Contexto de sessão (definido por `ContextoEspacoRls` na transação corrente, igual à V007):
--   app.espaco_id  — espaço ativo; TODAS as políticas abaixo filtram por ele (fail closed sem contexto)
--   app.usuario_id — usuário autenticado; a trilha só aceita `ator_usuario_id` do próprio usuário
BEGIN;

-- ---------------------------------------------------------------------------------------------------------
-- auditoria_financeira: trilha de criação/edição/exclusão de lançamento (ADR-0008), append-only por privilégio.
-- `antes`/`depois` são o retrato JSON do registro antes/depois da operação (NULL quando não existe).
-- `ator_usuario_id` fica NULL só para operações de sistema (Fase 2); a FK com SET NULL preserva a trilha se a
-- conta sair de um espaço compartilhado (hoje o espaço pessoal sai em cascata com a exclusão de conta).
-- ---------------------------------------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS auditoria_financeira (
    id BIGSERIAL PRIMARY KEY,
    espaco_id BIGINT NOT NULL REFERENCES espacos(id) ON DELETE CASCADE,
    ator_usuario_id BIGINT REFERENCES usuarios(id) ON DELETE SET NULL,
    ocorrido_em TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    ip VARCHAR(45),
    user_agent VARCHAR(255),
    entidade VARCHAR(30) NOT NULL,
    entidade_id BIGINT NOT NULL,
    operacao VARCHAR(10) NOT NULL CHECK (operacao IN ('CRIAR', 'ALTERAR', 'EXCLUIR', 'ESTORNAR')),
    antes JSONB,
    depois JSONB
);
-- Índices começam por `espaco_id`: toda consulta da trilha é do espaço em contexto.
CREATE INDEX IF NOT EXISTS idx_auditoria_financeira_espaco_data
    ON auditoria_financeira(espaco_id, ocorrido_em DESC);
CREATE INDEX IF NOT EXISTS idx_auditoria_financeira_entidade
    ON auditoria_financeira(espaco_id, entidade, entidade_id);

-- ---------------------------------------------------------------------------------------------------------
-- chaves_idempotencia: uma linha por criação financeira, única por espaço (RN-100/101).
-- A linha nasce no fim da transação da criação, já com `resposta` (envelope {"status":..,"corpo":..}); não há
-- estado "em processamento" persistido. `hash_requisicao` é SHA-256 do corpo canônico (64 hex). Expurgo após
-- 24 h (DELETE) é feito por job/tarefa própria, sempre no contexto do espaço.
-- ---------------------------------------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS chaves_idempotencia (
    espaco_id BIGINT NOT NULL REFERENCES espacos(id) ON DELETE CASCADE,
    chave VARCHAR(80) NOT NULL,
    hash_requisicao CHAR(64) NOT NULL,
    resposta JSONB NOT NULL,
    criado_em TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    CONSTRAINT pk_chaves_idempotencia PRIMARY KEY (espaco_id, chave)
);
CREATE INDEX IF NOT EXISTS idx_chaves_idempotencia_criado_em
    ON chaves_idempotencia(espaco_id, criado_em);

-- ---------------------------------------------------------------------------------------------------------
-- RLS por `app.espaco_id` nas duas tabelas (ADR-0006), com FORCE para alcançar também o dono.
-- `auditoria_financeira` não tem política de UPDATE/DELETE — além de o role não receber o privilégio, o banco
-- recusa a operação (append-only, ADR-0008). O INSERT da trilha exige o próprio usuário como ator: operação sem
-- ator (job da Fase 2) precisará de migration/política própria naquele momento.
-- ---------------------------------------------------------------------------------------------------------
ALTER TABLE auditoria_financeira ENABLE ROW LEVEL SECURITY;
ALTER TABLE auditoria_financeira FORCE ROW LEVEL SECURITY;
ALTER TABLE chaves_idempotencia ENABLE ROW LEVEL SECURITY;
ALTER TABLE chaves_idempotencia FORCE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS auditoria_financeira_leitura ON auditoria_financeira;
CREATE POLICY auditoria_financeira_leitura ON auditoria_financeira
    FOR SELECT
    USING (
        espaco_id = nullif(current_setting('app.espaco_id', true), '')::bigint
    );

DROP POLICY IF EXISTS auditoria_financeira_insercao ON auditoria_financeira;
CREATE POLICY auditoria_financeira_insercao ON auditoria_financeira
    FOR INSERT
    WITH CHECK (
        espaco_id = nullif(current_setting('app.espaco_id', true), '')::bigint
        AND ator_usuario_id = nullif(current_setting('app.usuario_id', true), '')::bigint
    );

DROP POLICY IF EXISTS chaves_idempotencia_leitura ON chaves_idempotencia;
CREATE POLICY chaves_idempotencia_leitura ON chaves_idempotencia
    FOR SELECT
    USING (
        espaco_id = nullif(current_setting('app.espaco_id', true), '')::bigint
    );

DROP POLICY IF EXISTS chaves_idempotencia_insercao ON chaves_idempotencia;
CREATE POLICY chaves_idempotencia_insercao ON chaves_idempotencia
    FOR INSERT
    WITH CHECK (
        espaco_id = nullif(current_setting('app.espaco_id', true), '')::bigint
    );

DROP POLICY IF EXISTS chaves_idempotencia_exclusao ON chaves_idempotencia;
CREATE POLICY chaves_idempotencia_exclusao ON chaves_idempotencia
    FOR DELETE
    USING (
        espaco_id = nullif(current_setting('app.espaco_id', true), '')::bigint
    );

-- ---------------------------------------------------------------------------------------------------------
-- Privilégios do usuário da aplicação (se o role existir; o DBA o cria no runbook).
-- `auditoria_financeira`: só SELECT/INSERT — e REVOKE defensivo de UPDATE/DELETE/TRUNCATE, porque TRUNCATE
-- não passa pela RLS e apagaria a trilha de todos os espaços.
-- `chaves_idempotencia`: SELECT/INSERT/DELETE (expurgo); sem UPDATE — a linha nasce com a resposta (NOT NULL).
-- `TRUNCATE` também é revogado: não passa pela RLS.
-- Backup: SELECT explícito na role dedicada, se ela existir (o runbook também tem ALTER DEFAULT PRIVILEGES).
-- ---------------------------------------------------------------------------------------------------------
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'organiza_ai_app') THEN
        EXECUTE 'GRANT SELECT, INSERT ON auditoria_financeira TO organiza_ai_app';
        EXECUTE 'REVOKE UPDATE, DELETE, TRUNCATE ON auditoria_financeira FROM organiza_ai_app';
        EXECUTE 'GRANT SELECT, INSERT, DELETE ON chaves_idempotencia TO organiza_ai_app';
        EXECUTE 'REVOKE TRUNCATE ON chaves_idempotencia FROM organiza_ai_app';
        EXECUTE 'GRANT USAGE, SELECT ON SEQUENCE auditoria_financeira_id_seq TO organiza_ai_app';
    END IF;
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'organiza_ai_backup') THEN
        EXECUTE 'GRANT SELECT ON auditoria_financeira, chaves_idempotencia TO organiza_ai_backup';
    END IF;
END $$;

COMMIT;
