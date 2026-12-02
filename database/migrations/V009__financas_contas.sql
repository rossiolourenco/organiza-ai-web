-- Organiza Aí 4.0 — primeira tabela de negócio do módulo Finanças: contas financeiras (F1-T01).
-- Aditiva e idempotente: cria uma tabela nova, não altera tabela existente e não remove dado.
-- Não é aplicada automaticamente (database/migrations/README.md); a API da 4.0 exige esta migration antes de
-- subir (`ddl-auto=validate`).
--
-- PostgreSQL 17 apenas na parte de RLS/GRANT (`DO $$`): o H2 dos testes rápidos usa o schema gerado pelo
-- Hibernate para `contas_financeiras` e o espelho `src/test/resources/financas/v008-h2.sql` para a trilha.
-- O comportamento completo (políticas, FORCE, cascade) é exercitado no `PostgresIntegrationTests`.
--
-- Contexto de sessão (definido por `ContextoEspacoRls` na transação corrente, igual à V007/V008):
--   app.espaco_id — espaço ativo; TODAS as políticas abaixo filtram por ele (fail closed sem contexto)
--
-- Regras do negócio (MODELO-DE-DADOS.md, F1-T01): `saldo_inicial_centavos` pode ser negativo (RN-010); a moeda
-- acompanha o valor (ADR-0003) e no 4.0 é a do espaço (`espacos.moeda_padrao`, RN-005); `arquivado_em` é
-- arquivamento visível ao usuário, não exclusão (RF-013); `versao` é o controle otimista (RN-103).
BEGIN;

CREATE TABLE IF NOT EXISTS contas_financeiras (
    id BIGSERIAL PRIMARY KEY,
    espaco_id BIGINT NOT NULL REFERENCES espacos(id) ON DELETE CASCADE,
    nome VARCHAR(80) NOT NULL,
    tipo VARCHAR(20) NOT NULL CHECK (tipo IN ('CORRENTE', 'POUPANCA', 'CARTEIRA', 'INVESTIMENTO', 'OUTRA')),
    -- Pode ser negativo: a conta pode começar no cheque especial (MODELO-DE-DADOS.md, RN-010).
    saldo_inicial_centavos BIGINT NOT NULL,
    data_saldo_inicial DATE NOT NULL,
    moeda CHAR(3) NOT NULL DEFAULT 'BRL',
    cor VARCHAR(7),
    icone VARCHAR(40),
    arquivado_em TIMESTAMP WITH TIME ZONE,
    criado_em TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    atualizado_em TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    versao INTEGER NOT NULL DEFAULT 0
);

-- Índice começa por `espaco_id` (toda consulta é do espaço em contexto); `arquivado_em` cobre a lista padrão
-- (só ativas) e `nome` a ordenação da lista.
CREATE INDEX IF NOT EXISTS idx_contas_financeiras_espaco
    ON contas_financeiras(espaco_id, arquivado_em, nome);

-- ---------------------------------------------------------------------------------------------------------
-- RLS por `app.espaco_id` com FORCE (o dono também é filtrado; a aplicação conecta como role não-dona sem
-- BYPASSRLS — ADR-0006). Sem política de UPDATE/DELETE fora do espaço: um id de outro espaço é
-- indistinguível de inexistente (0 linhas) e a API responde 404.
-- ---------------------------------------------------------------------------------------------------------
ALTER TABLE contas_financeiras ENABLE ROW LEVEL SECURITY;
ALTER TABLE contas_financeiras FORCE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS contas_financeiras_leitura ON contas_financeiras;
CREATE POLICY contas_financeiras_leitura ON contas_financeiras
    FOR SELECT
    USING (
        espaco_id = nullif(current_setting('app.espaco_id', true), '')::bigint
    );

DROP POLICY IF EXISTS contas_financeiras_insercao ON contas_financeiras;
CREATE POLICY contas_financeiras_insercao ON contas_financeiras
    FOR INSERT
    WITH CHECK (
        espaco_id = nullif(current_setting('app.espaco_id', true), '')::bigint
    );

DROP POLICY IF EXISTS contas_financeiras_alteracao ON contas_financeiras;
CREATE POLICY contas_financeiras_alteracao ON contas_financeiras
    FOR UPDATE
    USING (
        espaco_id = nullif(current_setting('app.espaco_id', true), '')::bigint
    )
    WITH CHECK (
        espaco_id = nullif(current_setting('app.espaco_id', true), '')::bigint
    );

DROP POLICY IF EXISTS contas_financeiras_exclusao ON contas_financeiras;
CREATE POLICY contas_financeiras_exclusao ON contas_financeiras
    FOR DELETE
    USING (
        espaco_id = nullif(current_setting('app.espaco_id', true), '')::bigint
    );

-- ---------------------------------------------------------------------------------------------------------
-- Privilégios do usuário da aplicação (se o role existir; o DBA o cria no runbook). DML completo (a conta é
-- editável e excluível), `USAGE, SELECT` na sequence, `REVOKE TRUNCATE` (não passa pela RLS e apagaria as
-- contas de todos os espaços) e `SELECT` para a role de backup, se existir.
-- ---------------------------------------------------------------------------------------------------------
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'organiza_ai_app') THEN
        EXECUTE 'GRANT SELECT, INSERT, UPDATE, DELETE ON contas_financeiras TO organiza_ai_app';
        EXECUTE 'REVOKE TRUNCATE ON contas_financeiras FROM organiza_ai_app';
        EXECUTE 'GRANT USAGE, SELECT ON SEQUENCE contas_financeiras_id_seq TO organiza_ai_app';
    END IF;
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'organiza_ai_backup') THEN
        EXECUTE 'GRANT SELECT ON contas_financeiras TO organiza_ai_backup';
    END IF;
END $$;

COMMIT;
