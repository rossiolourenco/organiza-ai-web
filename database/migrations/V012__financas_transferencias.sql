-- Organiza Aí 4.0 — transferências entre contas financeiras (F1-T04, RF-030, RN-020..022/100/103/110/112).
-- Aditiva e idempotente: acrescenta duas colunas nulas e constraints à `lancamentos` (V011); não renomeia, não
-- remove e não altera dado existente. Não é aplicada automaticamente (database/migrations/README.md); a API da 4.0
-- exige esta migration antes de subir (`ddl-auto=validate`).
--
-- Modelo (`MODELO-DE-DADOS.md`, F1-T04): UMA transferência = DUAS linhas de `lancamentos` com o mesmo
-- `grupo_transferencia_id` (UUID gerado pelo servidor), uma `SAIDA` na conta de origem e uma `ENTRADA` na de
-- destino, mesmo `valor_centavos`, `moeda`, `data`, `pago_em` e `descricao`, `categoria_id` nula. A atomicidade,
-- a igualdade dos campos e a autoria são do serviço, na mesma transação (RN-020/RN-021); a migration garante a
-- forma da linha e a unicidade da perna.
--
-- PostgreSQL 17 apenas na parte declarativa: o H2 dos testes rápidos gera `lancamentos` pelas anotações da
-- entidade (os CHECKs são espelhados em `@Check`); a V012 de verdade é exercitada pelo `PostgresIntegrationTests`.
BEGIN;

-- `NULL` fora de transferência (receita/despesa); obrigatórias no tipo TRANSFERENCIA pela constraint abaixo.
ALTER TABLE lancamentos ADD COLUMN IF NOT EXISTS grupo_transferencia_id UUID;
ALTER TABLE lancamentos ADD COLUMN IF NOT EXISTS direcao_transferencia VARCHAR(7);

-- O CHECK da V011 só conhecia RECEITA/DESPESA. `DROP` + `ADD` é idempotente e não valida dado existente contra
-- uma regra nova: só amplia o domínio aceito.
ALTER TABLE lancamentos DROP CONSTRAINT IF EXISTS ck_lancamentos_tipo;
ALTER TABLE lancamentos ADD CONSTRAINT ck_lancamentos_tipo
    CHECK (tipo IN ('RECEITA', 'DESPESA', 'TRANSFERENCIA'));

DO $$
BEGIN
    -- A perna de transferência precisa do grupo, da direção e da conta da sua ponta, e NÃO tem categoria
    -- (RN-022). Sem esta constraint, um TRANSFERENCIA sem direção passaria (a RN-012 não teria como aplicar o
    -- sinal no saldo da F1-T05).
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
         WHERE conname = 'ck_lancamentos_transferencia_obrigatoria'
           AND conrelid = 'lancamentos'::regclass
    ) THEN
        ALTER TABLE lancamentos ADD CONSTRAINT ck_lancamentos_transferencia_obrigatoria
            CHECK (tipo <> 'TRANSFERENCIA'
                   OR (grupo_transferencia_id IS NOT NULL
                       AND direcao_transferencia IS NOT NULL
                       AND conta_id IS NOT NULL
                       AND categoria_id IS NULL));
    END IF;

    -- Fora da transferência, grupo/direção são nulos: impede uma perna de transferência disfarçada de despesa
    -- (ou o contrário) e mantém os CHECKs de receita/despesa da V011 válidos sem alteração.
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
         WHERE conname = 'ck_lancamentos_transferencia_exclusiva'
           AND conrelid = 'lancamentos'::regclass
    ) THEN
        ALTER TABLE lancamentos ADD CONSTRAINT ck_lancamentos_transferencia_exclusiva
            CHECK ((grupo_transferencia_id IS NULL AND direcao_transferencia IS NULL)
                   OR tipo = 'TRANSFERENCIA');
    END IF;

    -- Domínio da direção (VARCHAR(7) aceitaria qualquer texto).
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
         WHERE conname = 'ck_lancamentos_direcao_transferencia'
           AND conrelid = 'lancamentos'::regclass
    ) THEN
        ALTER TABLE lancamentos ADD CONSTRAINT ck_lancamentos_direcao_transferencia
            CHECK (direcao_transferencia IS NULL
                   OR direcao_transferencia IN ('SAIDA', 'ENTRADA'));
    END IF;
END $$;

-- Uma perna por direção em cada grupo/espaço: um retry fora da idempotência ou um bug do serviço não cria uma
-- terceira linha nem duas SAIDA no mesmo grupo. O índice parcial também serve à busca do par por
-- (espaco_id, grupo_transferencia_id) feita pelo serviço (prefixo do índice; a pré-condição `IS NOT NULL` é
-- implicada pelo valor constante da consulta), então não há índice redundante.
CREATE UNIQUE INDEX IF NOT EXISTS uk_lancamentos_transferencia_perna
    ON lancamentos(espaco_id, grupo_transferencia_id, direcao_transferencia)
    WHERE grupo_transferencia_id IS NOT NULL;

-- ---------------------------------------------------------------------------------------------------------
-- Sem política de RLS nova: as quatro políticas da V011 (`leitura`/`insercao`/`alteracao`/`exclusao`) filtram a
-- LINHA inteira por `app.espaco_id` e por `app.usuario_id` (autoria), e as colunas novas acompanham a linha. A
-- perna de um espaço continua invisível e inalterável no contexto de outro; a FK composta (espaco_id, conta_id)
-- da V011 impede que uma perna aponte para conta de outro espaço por SQL direto.
--
-- Sem GRANT novo: o privilégio de tabela (`SELECT, INSERT, UPDATE, DELETE`) concedido na V011 cobre as colunas
-- novas. TRUNCATE segue revogado; nenhum DDL destrutivo é executado aqui.
-- ---------------------------------------------------------------------------------------------------------

COMMIT;
