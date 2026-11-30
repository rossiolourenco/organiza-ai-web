-- Organiza Aí 4.0 — ajuste de saldo (F1-T07, RF-014, RN-001/005/012/100/103/110/112).
-- Aditiva e idempotente: acrescenta uma coluna nula e constraints à `lancamentos` (V011/V012); não renomeia, não
-- remove e não altera dado existente. Não é aplicada automaticamente (database/migrations/README.md); a API da 4.0
-- exige esta migration antes de subir (`ddl-auto=validate`).
--
-- Modelo (`MODELO-DE-DADOS.md`, F1-T07): UM ajuste de saldo = UMA linha de `lancamentos` com `tipo = 'AJUSTE'` e
-- `direcao_ajuste` `POSITIVO` (entrada, soma no saldo) ou `NEGATIVO` (saída, subtrai no saldo) — RN-012. A magnitude
-- (`valor_centavos`) continua sempre POSITIVA (ADR-0003); o sinal vem da direção. O ajuste tem conta obrigatória e
-- NÃO tem categoria (é correção de saldo, fora dos relatórios por categoria). A integridade, a moeda da conta, a
-- autoria e a trilha são do serviço (`AjusteSaldoService`), na mesma transação; a migration garante a forma da linha.
--
-- PostgreSQL 17 apenas na parte declarativa: o H2 dos testes rápidos gera `lancamentos` pelas anotações da
-- entidade (os CHECKs são espelhados em `@Check`); a V013 de verdade é exercitada pelo `PostgresIntegrationTests`.
BEGIN;

-- `NULL` fora do ajuste (receita/despesa/transferência); obrigatória no tipo AJUSTE pela constraint abaixo.
ALTER TABLE lancamentos ADD COLUMN IF NOT EXISTS direcao_ajuste VARCHAR(8);

-- O CHECK da V012 só conhecia RECEITA/DESPESA/TRANSFERENCIA. `DROP` + `ADD` é idempotente e não valida dado
-- existente contra uma regra nova: só amplia o domínio aceito.
ALTER TABLE lancamentos DROP CONSTRAINT IF EXISTS ck_lancamentos_tipo;
ALTER TABLE lancamentos ADD CONSTRAINT ck_lancamentos_tipo
    CHECK (tipo IN ('RECEITA', 'DESPESA', 'TRANSFERENCIA', 'AJUSTE'));

DO $$
BEGIN
    -- O ajuste precisa da direção e da conta, e NÃO tem categoria (RN-012/RN-022). Sem esta constraint, um AJUSTE
    -- sem direção passaria e o sinal do saldo (F1-T05) não teria como ser aplicado.
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
         WHERE conname = 'ck_lancamentos_ajuste_obrigatoria'
           AND conrelid = 'lancamentos'::regclass
    ) THEN
        ALTER TABLE lancamentos ADD CONSTRAINT ck_lancamentos_ajuste_obrigatoria
            CHECK (tipo <> 'AJUSTE'
                   OR (direcao_ajuste IS NOT NULL
                       AND conta_id IS NOT NULL
                       AND categoria_id IS NULL));
    END IF;

    -- Fora do ajuste, a direção é nula: impede uma direção de ajuste disfarçada em receita/despesa/transferência
    -- e mantém os CHECKs da V011/V012 válidos sem alteração.
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
         WHERE conname = 'ck_lancamentos_ajuste_exclusiva'
           AND conrelid = 'lancamentos'::regclass
    ) THEN
        ALTER TABLE lancamentos ADD CONSTRAINT ck_lancamentos_ajuste_exclusiva
            CHECK (direcao_ajuste IS NULL OR tipo = 'AJUSTE');
    END IF;

    -- Domínio da direção do ajuste (VARCHAR(8) aceitaria qualquer texto).
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint
         WHERE conname = 'ck_lancamentos_direcao_ajuste'
           AND conrelid = 'lancamentos'::regclass
    ) THEN
        ALTER TABLE lancamentos ADD CONSTRAINT ck_lancamentos_direcao_ajuste
            CHECK (direcao_ajuste IS NULL OR direcao_ajuste IN ('POSITIVO', 'NEGATIVO'));
    END IF;
END $$;

-- ---------------------------------------------------------------------------------------------------------
-- Sem política de RLS nova: as quatro políticas da V011 (`leitura`/`insercao`/`alteracao`/`exclusao`) filtram a
-- LINHA inteira por `app.espaco_id` e por `app.usuario_id` (autoria), e a coluna nova acompanha a linha. O ajuste de
-- um espaço continua invisível e inalterável no contexto de outro; a FK composta (espaco_id, conta_id) da V011
-- impede que um ajuste aponte para conta de outro espaço por SQL direto.
--
-- Sem GRANT novo: o privilégio de tabela (`SELECT, INSERT, UPDATE, DELETE`) concedido na V011 cobre a coluna nova.
-- Sem índice novo: as consultas de saldo já filtram por `(espaco_id, conta_id, data)` da V011 e o agrupamento por
-- `direcao_ajuste` não muda o plano de execução. TRUNCATE segue revogado; nenhum DDL destrutivo é executado aqui.
-- ---------------------------------------------------------------------------------------------------------

COMMIT;
