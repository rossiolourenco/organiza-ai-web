-- Organiza Aí 4.0 — lançamentos de receita e despesa (F1-T03, RF-030/031/033, RN-001/005/012/070/071/103/112).
-- Aditiva e idempotente: cria uma tabela nova, não altera coluna existente e não remove dado. A única alteração
-- em tabela existente é o UNIQUE (espaco_id, id) em contas_financeiras, destino da FK composta que exige a conta
-- do mesmo espaço.
-- Não é aplicada automaticamente (database/migrations/README.md); a API da 4.0 exige esta migration antes de
-- subir (`ddl-auto=validate`).
--
-- PostgreSQL 17 apenas na parte de RLS/GRANT (`DO $$`): o H2 dos testes rápidos usa o schema gerado pelo
-- Hibernate para `lancamentos`/`contas_financeiras`/`categorias_financeiras` e o espelho
-- `src/test/resources/financas/v008-h2.sql` para a trilha. O comportamento completo (políticas, FORCE, FKs
-- compostas, cascade e expurgo de PII) é exercitado no `PostgresIntegrationTests`.
--
-- Contexto de sessão (definido por `ContextoEspacoRls` na transação corrente, igual à V007/V008/V009/V010):
--   app.espaco_id  — espaço ativo; TODAS as políticas de `lancamentos` filtram por ele (fail closed sem contexto)
--   app.usuario_id — ator autenticado; a autoria técnica (criado_por/atualizado_por) não pode contradizê-lo
--
-- Escopo desta migration (MODELO-DE-DADOS.md, F1-T03): só os campos de receita/despesa. Os campos de
-- transferência (grupo/direção), cartão/fatura, parcelamento, recorrência, estorno e importação entram com as
-- tarefas donas (F1-T04, F2, F3) por migration aditiva; o CHECK do tipo é ampliado naquela migration.
-- `chave_idempotencia` não é coluna: o mecanismo é `chaves_idempotencia` (V008).
BEGIN;

-- Destino da FK composta da conta (o de categoria já existe desde a V010 como
-- uk_categorias_financeiras_espaco_id). Precisa existir ANTES do CREATE TABLE de lancamentos: o PostgreSQL exige
-- que as colunas referenciadas pela FK já tenham a unicidade. `IF NOT EXISTS` por nome/tabela, não por posição.
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
          FROM pg_constraint
         WHERE conname = 'uk_contas_financeiras_espaco_id'
           AND conrelid = 'contas_financeiras'::regclass
    ) THEN
        ALTER TABLE contas_financeiras
            ADD CONSTRAINT uk_contas_financeiras_espaco_id UNIQUE (espaco_id, id);
    END IF;
END $$;

CREATE TABLE IF NOT EXISTS lancamentos (
    id BIGSERIAL PRIMARY KEY,
    espaco_id BIGINT NOT NULL,
    tipo VARCHAR(20) NOT NULL,
    descricao VARCHAR(200) NOT NULL,
    -- Sempre positivo: o sinal vem do tipo/direção (RN-012) e é aplicado no saldo (F1-T05).
    valor_centavos BIGINT NOT NULL,
    moeda CHAR(3) NOT NULL,
    -- Datas de negócio civis (DATE, sem fuso): competência/ocorrência e pagamento (RN-080).
    data DATE NOT NULL,
    pago_em DATE,
    -- `NULL` no banco para as compras no cartão (F2) e a transferência (F1-T04); para os tipos desta tarefa os
    -- CHECKs abaixo exigem conta e categoria.
    conta_id BIGINT,
    categoria_id BIGINT,
    observacao TEXT,
    -- Autoria técnica; a trilha guarda o ator de negócio. `SET NULL` preserva o lançamento se a conta de um
    -- espaço compartilhado sair (F4-T01).
    criado_por BIGINT,
    atualizado_por BIGINT,
    criado_em TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    atualizado_em TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    -- Controle otimista (RN-103).
    versao INTEGER NOT NULL DEFAULT 0,

    CONSTRAINT fk_lancamentos_espaco_fkey
        FOREIGN KEY (espaco_id) REFERENCES espacos(id) ON DELETE CASCADE,
    CONSTRAINT fk_lancamentos_criado_por_fkey
        FOREIGN KEY (criado_por) REFERENCES usuarios(id) ON DELETE SET NULL,
    CONSTRAINT fk_lancamentos_atualizado_por_fkey
        FOREIGN KEY (atualizado_por) REFERENCES usuarios(id) ON DELETE SET NULL,
    -- FK composta por espaço: a conta/categoria precisa ser do MESMO espaço (a FK simples aceitaria o id de
    -- outro espaço, que a RLS não alcança no INSERT). Nomes terminando em `_fkey` para o serviço reconhecer a
    -- violação por SQLState 23503 + nome. `ON DELETE RESTRICT`: conta/categoria com histórico não é apagada pelo
    -- banco; a API responde 409 e o caminho é arquivar (RC-07). A exclusão de conta remove os lançamentos antes
    -- de categorias/contas (`ExclusaoContaFinancas`).
    CONSTRAINT fk_lancamentos_conta_espaco_fkey
        FOREIGN KEY (espaco_id, conta_id) REFERENCES contas_financeiras(espaco_id, id) ON DELETE RESTRICT,
    CONSTRAINT fk_lancamentos_categoria_espaco_fkey
        FOREIGN KEY (espaco_id, categoria_id) REFERENCES categorias_financeiras(espaco_id, id) ON DELETE RESTRICT,
    CONSTRAINT ck_lancamentos_tipo CHECK (tipo IN ('RECEITA', 'DESPESA')),
    CONSTRAINT ck_lancamentos_valor_positivo CHECK (valor_centavos > 0),
    -- Regra por tipo: receita/despesa exigem conta e categoria (a FK composta não é verificada com a coluna
    -- nula, `MATCH SIMPLE`). Quando a F1-T04/F2 ampliarem o CHECK do tipo, estes CHECKs continuam valendo só
    -- para os tipos que os exigem.
    CONSTRAINT ck_lancamentos_conta_obrigatoria
        CHECK (tipo NOT IN ('RECEITA', 'DESPESA') OR conta_id IS NOT NULL),
    CONSTRAINT ck_lancamentos_categoria_obrigatoria
        CHECK (tipo NOT IN ('RECEITA', 'DESPESA') OR categoria_id IS NOT NULL)
);

-- Lista do espaço: data desc e id desc resolvem a ordenação (empate por id) sem sort extra.
CREATE INDEX IF NOT EXISTS idx_lancamentos_espaco_data
    ON lancamentos(espaco_id, data DESC, id DESC);
-- Apoio às FKs compostas (conta/categoria) e às consultas de saldo/uso por conta/categoria. Os triggers da FK
-- composta filtram por (espaco_id, conta_id)/(espaco_id, categoria_id), cobertos pelos índices abaixo.
CREATE INDEX IF NOT EXISTS idx_lancamentos_conta_data
    ON lancamentos(espaco_id, conta_id, data);
CREATE INDEX IF NOT EXISTS idx_lancamentos_categoria_data
    ON lancamentos(espaco_id, categoria_id, data);

-- ---------------------------------------------------------------------------------------------------------
-- RLS por `app.espaco_id` com FORCE (o dono também é filtrado; a aplicação conecta como role não-dona sem
-- BYPASSRLS — ADR-0006). Sem política de UPDATE/DELETE fora do espaço: um id de outro espaço é indistinguível
-- de inexistente (0 linhas) e a API responde 404.
-- ---------------------------------------------------------------------------------------------------------
ALTER TABLE lancamentos ENABLE ROW LEVEL SECURITY;
ALTER TABLE lancamentos FORCE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS lancamentos_leitura ON lancamentos;
CREATE POLICY lancamentos_leitura ON lancamentos
    FOR SELECT
    USING (
        espaco_id = nullif(current_setting('app.espaco_id', true), '')::bigint
    );

DROP POLICY IF EXISTS lancamentos_insercao ON lancamentos;
CREATE POLICY lancamentos_insercao ON lancamentos
    FOR INSERT
    WITH CHECK (
        espaco_id = nullif(current_setting('app.espaco_id', true), '')::bigint
        -- Autoria técnica coerente com o ator do contexto (defesa em profundidade da trilha): um lançamento
        -- não pode nascer atribuído a outro usuário em NENHUMA das colunas. `IS NULL` cobre as cargas de
        -- sistema/fixture; o serviço sempre grava o usuário autenticado. A anulação pela FK
        -- (`ON DELETE SET NULL`) não passa por esta política: o PostgreSQL executa as verificações de
        -- integridade referencial ignorando a RLS (o delete da conta continua permitido).
        AND (criado_por IS NULL
             OR criado_por = nullif(current_setting('app.usuario_id', true), '')::bigint)
        AND (atualizado_por IS NULL
             OR atualizado_por = nullif(current_setting('app.usuario_id', true), '')::bigint)
    );

DROP POLICY IF EXISTS lancamentos_alteracao ON lancamentos;
CREATE POLICY lancamentos_alteracao ON lancamentos
    FOR UPDATE
    USING (
        espaco_id = nullif(current_setting('app.espaco_id', true), '')::bigint
    )
    WITH CHECK (
        espaco_id = nullif(current_setting('app.espaco_id', true), '')::bigint
        -- A edição também não pode atribuir a autoria técnica a outro usuário — nas duas colunas. A troca de
        -- `criado_por` também é recusada (o ator da criação não muda na edição); anular é permitido só para
        -- cargas de fixture, porque a anulação da FK na exclusão de conta ignora a RLS.
        AND (criado_por IS NULL
             OR criado_por = nullif(current_setting('app.usuario_id', true), '')::bigint)
        AND (atualizado_por IS NULL
             OR atualizado_por = nullif(current_setting('app.usuario_id', true), '')::bigint)
    );

DROP POLICY IF EXISTS lancamentos_exclusao ON lancamentos;
CREATE POLICY lancamentos_exclusao ON lancamentos
    FOR DELETE
    USING (
        espaco_id = nullif(current_setting('app.espaco_id', true), '')::bigint
    );

-- Não há índice novo na trilha: o expurgo filtra `espaco_id + ocorrido_em` e usa o
-- `idx_auditoria_financeira_espaco_data (espaco_id, ocorrido_em DESC)` da V008; um índice global em
-- `ocorrido_em` seria redundante para o job e só custaria escrita na tabela append-only.

-- ---------------------------------------------------------------------------------------------------------
-- Defesa em profundidade da trilha (ADR-0008/ADR-0012): mesmo um role com UPDATE de TABELA em
-- `auditoria_financeira` (configuração errada futura) não consegue reescrever conteúdo — o trigger usa uma
-- comparação genérica (`to_jsonb`) para cobrir qualquer coluna atual/futura e recusa atribuir uma PII nova (só
-- anular). A única exceção adicional é `ator_usuario_id` indo para NULL: a FK `ON DELETE SET NULL` da exclusão
-- de conta dispara um UPDATE de RI e a trilha de um espaço que sobrevive (outro DONO) precisa ser preservada.
-- O privilégio de coluna e a política de 6 meses continuam sendo a primeira camada para `organiza_ai_app`.
-- ---------------------------------------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION auditoria_financeira_somente_pii() RETURNS trigger AS $funcao$
BEGIN
    -- Conteúdo: `ip`/`user_agent` têm a regra própria abaixo e `ator_usuario_id` pode ser anulado pela FK;
    -- qualquer outra diferença (inclusive uma coluna nova que alguém acrescente depois) é reescrita de trilha.
    IF (to_jsonb(NEW) - 'ip' - 'user_agent' - 'ator_usuario_id')
       IS DISTINCT FROM (to_jsonb(OLD) - 'ip' - 'user_agent' - 'ator_usuario_id') THEN
        RAISE EXCEPTION 'auditoria_financeira e append-only: somente ip e user_agent podem ser anulados';
    END IF;
    -- O ator só pode ser anulado (delete da conta via RI), nunca trocado por outro usuário.
    IF NEW.ator_usuario_id IS DISTINCT FROM OLD.ator_usuario_id
       AND NEW.ator_usuario_id IS NOT NULL THEN
        RAISE EXCEPTION 'auditoria_financeira: o ator somente pode ser anulado';
    END IF;
    IF (NEW.ip IS DISTINCT FROM OLD.ip AND NEW.ip IS NOT NULL)
       OR (NEW.user_agent IS DISTINCT FROM OLD.user_agent AND NEW.user_agent IS NOT NULL) THEN
        RAISE EXCEPTION 'auditoria_financeira: ip e user_agent somente podem ser anulados';
    END IF;
    RETURN NEW;
END;
$funcao$ LANGUAGE plpgsql;

DROP TRIGGER IF EXISTS trg_auditoria_financeira_somente_pii ON auditoria_financeira;
CREATE TRIGGER trg_auditoria_financeira_somente_pii
    BEFORE UPDATE ON auditoria_financeira
    FOR EACH ROW
    EXECUTE FUNCTION auditoria_financeira_somente_pii();

-- ---------------------------------------------------------------------------------------------------------
-- Privilégios do usuário da aplicação (se o role existir; o DBA o cria no runbook). DML completo no lançamento
-- (editável/excluível, RN-110), `USAGE, SELECT` na sequence, `REVOKE TRUNCATE` (não passa pela RLS) e `SELECT`
-- para a role de backup, se existir.
--
-- Exceção estreita ao append-only da trilha (DD-03, ADR-0012): o job de expurgo pode anular SOMENTE
-- `ip`/`user_agent` de linhas do espaço em contexto (`app.espaco_id`, o job percorre os espaços) com mais de 6
-- meses. O privilégio é de coluna (nunca UPDATE de tabela) e a política é restrita ao role da aplicação, à idade
-- mínima e a novos valores nulos. UPDATE de qualquer outra coluna, DELETE e TRUNCATE continuam negados.
-- ---------------------------------------------------------------------------------------------------------
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'organiza_ai_app') THEN
        EXECUTE 'GRANT SELECT, INSERT, UPDATE, DELETE ON lancamentos TO organiza_ai_app';
        EXECUTE 'REVOKE TRUNCATE ON lancamentos FROM organiza_ai_app';
        EXECUTE 'GRANT USAGE, SELECT ON SEQUENCE lancamentos_id_seq TO organiza_ai_app';
        EXECUTE 'GRANT UPDATE (ip, user_agent) ON auditoria_financeira TO organiza_ai_app';
        EXECUTE 'DROP POLICY IF EXISTS auditoria_financeira_expurgo_pii ON auditoria_financeira';
        EXECUTE 'CREATE POLICY auditoria_financeira_expurgo_pii ON auditoria_financeira
            FOR UPDATE TO organiza_ai_app
            USING (espaco_id = nullif(current_setting(''app.espaco_id'', true), '''')::bigint
                   AND ocorrido_em < now() - interval ''6 months''
                   AND (ip IS NOT NULL OR user_agent IS NOT NULL))
            WITH CHECK (ip IS NULL AND user_agent IS NULL)';
    END IF;
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'organiza_ai_backup') THEN
        EXECUTE 'GRANT SELECT ON lancamentos TO organiza_ai_backup';
    END IF;
END $$;

COMMIT;
