-- Organiza Aí 4.0 — categorias financeiras de receita/despesa (F1-T02, RF-020..022, RN-070/071).
-- Aditiva e idempotente: cria uma tabela nova, não altera tabela existente e não remove dado.
-- Não é aplicada automaticamente (database/migrations/README.md); a API da 4.0 exige esta migration antes de
-- subir (`ddl-auto=validate`).
--
-- PostgreSQL 17 apenas na parte de RLS/GRANT (`DO $$`): o H2 dos testes rápidos usa o schema gerado pelo
-- Hibernate para `categorias_financeiras` e o espelho `src/test/resources/financas/v008-h2.sql` para a trilha.
-- O comportamento completo (políticas, FORCE, índice parcial, cascade) é exercitado no `PostgresIntegrationTests`.
--
-- Contexto de sessão (definido por `ContextoEspacoRls` na transação corrente, igual à V007/V008/V009):
--   app.espaco_id — espaço ativo; TODAS as políticas abaixo filtram por ele (fail closed sem contexto)
--
-- Regras do negócio (MODELO-DE-DADOS.md, F1-T02): no máximo dois níveis (RN-070); a filha herda a natureza da
-- raiz (RN-071); `arquivado_em` é arquivamento visível, não exclusão; `versao` é o controle otimista (RN-103).
BEGIN;

CREATE TABLE IF NOT EXISTS categorias_financeiras (
    id BIGSERIAL PRIMARY KEY,
    espaco_id BIGINT NOT NULL,
    -- Relação pai/filha com no máximo dois níveis validada no serviço (RN-070). RESTRICT impede apagar uma
    -- raiz com filhas por engano (inclusive em SQL manual); a exclusão do espaço/conta remove as filhas e as
    -- raízes explicitamente em `ExclusaoContaFinancas` antes de apagar o espaço (LGPD).
    categoria_pai_id BIGINT,
    nome VARCHAR(60) NOT NULL,
    natureza VARCHAR(10) NOT NULL CHECK (natureza IN ('RECEITA', 'DESPESA')),
    cor VARCHAR(7),
    icone VARCHAR(40),
    arquivado_em TIMESTAMP WITH TIME ZONE,
    criado_em TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    atualizado_em TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    versao INTEGER NOT NULL DEFAULT 0,
    -- Nomes explícitos terminando em `_fkey`: o serviço reconhece a violação por SQLState 23503 + sufixo, sem
    -- depender de substring da mensagem. A FK composta é a garantia de que o pai é do MESMO espaço (a simples
    -- sozinha aceitaria o id de outro espaço, que a RLS não alcança no INSERT). A FK simples é defesa em
    -- profundidade redundante à composta, mantida pelo nome explícito do erro e pela clareza no SQL manual.
    CONSTRAINT fk_categorias_financeiras_espaco_fkey
        FOREIGN KEY (espaco_id) REFERENCES espacos(id) ON DELETE CASCADE,
    CONSTRAINT fk_categorias_financeiras_pai_fkey
        FOREIGN KEY (categoria_pai_id) REFERENCES categorias_financeiras(id) ON DELETE RESTRICT,
    -- `MATCH SIMPLE` (padrão): com `categoria_pai_id` nulo a composta não é verificada, por isso a simples acima
    -- continua necessária. O destino exige o único `(espaco_id, id)` abaixo.
    CONSTRAINT fk_categorias_financeiras_pai_espaco_fkey
        FOREIGN KEY (espaco_id, categoria_pai_id)
        REFERENCES categorias_financeiras(espaco_id, id) ON DELETE RESTRICT,
    -- Uma categoria não pode ser pai de si mesma.
    CONSTRAINT ck_categorias_financeiras_pai_proprio
        CHECK (categoria_pai_id IS NULL OR categoria_pai_id <> id),
    -- Destino da FK composta; `id` já é único na PK e o par começa pelo `espaco_id`.
    CONSTRAINT uk_categorias_financeiras_espaco_id UNIQUE (espaco_id, id)
);

-- Listagem do espaço: natureza, raiz e nome cobrem a ordenação e o agrupamento feitos pelo serviço.
CREATE INDEX IF NOT EXISTS idx_categorias_financeiras_espaco
    ON categorias_financeiras(espaco_id, natureza, categoria_pai_id, nome);

-- Apoio à busca de filhas e ao `RESTRICT` da FK simples no DELETE de uma raiz: o trigger da FK simples filtra
-- só `categoria_pai_id`, e os índices de listagem/unicidade começam por `espaco_id` (o de unicidade não serve
-- como prefixo invertido). Um índice por `categoria_pai_id` evita varrer a tabela global.
CREATE INDEX IF NOT EXISTS idx_categorias_financeiras_pai
    ON categorias_financeiras(categoria_pai_id);

-- Unicidade de nome por espaço, pai e natureza (MODELO-DE-DADOS.md). Filhas usam o índice completo; raízes
-- precisam do índice parcial porque o PostgreSQL trata NULL como distinto num índice único comum — sem ele,
-- duas raízes "Mercado" (DESPESA) no mesmo espaço passariam.
CREATE UNIQUE INDEX IF NOT EXISTS uk_categorias_financeiras_nome
    ON categorias_financeiras(espaco_id, categoria_pai_id, nome, natureza);
CREATE UNIQUE INDEX IF NOT EXISTS uk_categorias_financeiras_raiz
    ON categorias_financeiras(espaco_id, nome, natureza)
    WHERE categoria_pai_id IS NULL;

-- ---------------------------------------------------------------------------------------------------------
-- RLS por `app.espaco_id` com FORCE (o dono também é filtrado; a aplicação conecta como role não-dona sem
-- BYPASSRLS — ADR-0006). Sem política de UPDATE/DELETE fora do espaço: um id de outro espaço é
-- indistinguível de inexistente (0 linhas) e a API responde 404.
-- ---------------------------------------------------------------------------------------------------------
ALTER TABLE categorias_financeiras ENABLE ROW LEVEL SECURITY;
ALTER TABLE categorias_financeiras FORCE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS categorias_financeiras_leitura ON categorias_financeiras;
CREATE POLICY categorias_financeiras_leitura ON categorias_financeiras
    FOR SELECT
    USING (
        espaco_id = nullif(current_setting('app.espaco_id', true), '')::bigint
    );

DROP POLICY IF EXISTS categorias_financeiras_insercao ON categorias_financeiras;
CREATE POLICY categorias_financeiras_insercao ON categorias_financeiras
    FOR INSERT
    WITH CHECK (
        espaco_id = nullif(current_setting('app.espaco_id', true), '')::bigint
    );

DROP POLICY IF EXISTS categorias_financeiras_alteracao ON categorias_financeiras;
CREATE POLICY categorias_financeiras_alteracao ON categorias_financeiras
    FOR UPDATE
    USING (
        espaco_id = nullif(current_setting('app.espaco_id', true), '')::bigint
    )
    WITH CHECK (
        espaco_id = nullif(current_setting('app.espaco_id', true), '')::bigint
    );

DROP POLICY IF EXISTS categorias_financeiras_exclusao ON categorias_financeiras;
CREATE POLICY categorias_financeiras_exclusao ON categorias_financeiras
    FOR DELETE
    USING (
        espaco_id = nullif(current_setting('app.espaco_id', true), '')::bigint
    );

-- ---------------------------------------------------------------------------------------------------------
-- Privilégios do usuário da aplicação (se o role existir; o DBA o cria no runbook). DML completo (a categoria
-- é editável e excluível), `USAGE, SELECT` na sequence, `REVOKE TRUNCATE` (não passa pela RLS e apagaria as
-- categorias de todos os espaços) e `SELECT` para a role de backup, se existir.
-- ---------------------------------------------------------------------------------------------------------
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'organiza_ai_app') THEN
        EXECUTE 'GRANT SELECT, INSERT, UPDATE, DELETE ON categorias_financeiras TO organiza_ai_app';
        EXECUTE 'REVOKE TRUNCATE ON categorias_financeiras FROM organiza_ai_app';
        EXECUTE 'GRANT USAGE, SELECT ON SEQUENCE categorias_financeiras_id_seq TO organiza_ai_app';
    END IF;
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'organiza_ai_backup') THEN
        EXECUTE 'GRANT SELECT ON categorias_financeiras TO organiza_ai_backup';
    END IF;
END $$;

COMMIT;
