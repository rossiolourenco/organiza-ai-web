-- =====================================================================================================================
-- Organiza Aí 4.0 — limpeza da carga sintética da medição de p95 (F1-T12, DD-06/P4).
--
-- NÃO é migration e NÃO roda automaticamente: remove do banco de ENSAIO só o que a `carga-financas.sql` criou,
-- identificado pelo marcador `CARGA4.0`, e só no espaço em contexto. Dado real do mesmo espaço e carga de outro
-- espaço não são tocados. Rodar duas vezes é inofensivo (a segunda remove 0).
--
-- Uso (o psql pede a senha e ela nunca vai para arquivo):
--   psql "host=<host> dbname=<banco> user=organiza_ai_app" -v ON_ERROR_STOP=1 \
--        -c "SET carga.ambiente = 'ENSAIO'" \
--        -v espaco_id=<id> -v usuario_id=<dono> \
--        -f scripts/carga-financas-limpar.sql
--
-- Guarda de ambiente (obrigatória, S1): `carga.ambiente = 'ENSAIO'` na sessão; sem ela o script falha fechado
-- antes de remover qualquer linha. É trava de operação, não de segurança (S11): quem tem a credencial do role
-- ainda pode mentir a variável.
--
-- A ordem importa: lançamentos → categorias → conta. As FKs de `lancamentos` são RESTRICT, então a conta e as
-- categorias só saem depois que as linhas da carga saíram; o `NOT EXISTS` é a defesa extra para nunca apagar uma
-- conta/categoria que ainda tenha qualquer lançamento (inclusive real) e uma raiz `CARGA4.0` que tenha filha
-- (S10: a FK do pai é RESTRICT e abortaria a limpeza inteira).
-- =====================================================================================================================

BEGIN;

SET LOCAL app.usuario_id = :'usuario_id';
SET LOCAL app.espaco_id = :'espaco_id';

DO $$
DECLARE
    v_espaco  bigint := current_setting('app.espaco_id')::bigint;
    v_usuario bigint := current_setting('app.usuario_id')::bigint;
    v_dono    bigint;
BEGIN
    IF current_setting('carga.ambiente', true) IS DISTINCT FROM 'ENSAIO' THEN
        RAISE EXCEPTION 'Ambiente nao autorizado: defina a variavel carga.ambiente como ENSAIO antes de rodar a limpeza (somente ensaio; producao e proibida).';
    END IF;
    IF v_espaco <= 0 OR v_usuario <= 0 THEN
        RAISE EXCEPTION 'Informe espaco_id e usuario_id positivos (espaco=%, usuario=%).',
            v_espaco, v_usuario;
    END IF;

    SELECT dono_usuario_id INTO v_dono FROM espacos WHERE id = v_espaco;
    IF v_dono IS NULL OR v_dono <> v_usuario THEN
        RAISE EXCEPTION 'Espaco % inexistente ou nao pertencente ao usuario %.', v_espaco, v_usuario;
    END IF;
END $$;

WITH removidos AS (
    DELETE FROM lancamentos
     WHERE espaco_id = :'espaco_id' AND starts_with(descricao, 'CARGA4.0 ')
    RETURNING 1
)
SELECT count(*) AS lancamentos_removidos FROM removidos;

WITH removidas AS (
    DELETE FROM categorias_financeiras
     WHERE espaco_id = :'espaco_id' AND categoria_pai_id IS NULL AND starts_with(nome, 'CARGA4.0')
       AND NOT EXISTS (SELECT 1 FROM lancamentos l
                        WHERE l.categoria_id = categorias_financeiras.id)
       AND NOT EXISTS (SELECT 1 FROM categorias_financeiras f
                        WHERE f.categoria_pai_id = categorias_financeiras.id)
    RETURNING 1
)
SELECT count(*) AS categorias_removidas FROM removidas;

WITH removidas AS (
    DELETE FROM contas_financeiras
     WHERE espaco_id = :'espaco_id' AND nome = 'CARGA4.0 Conta'
       AND NOT EXISTS (SELECT 1 FROM lancamentos l
                        WHERE l.conta_id = contas_financeiras.id)
    RETURNING 1
)
SELECT count(*) AS contas_removidas FROM removidas;

-- Conferência: tudo deve voltar 0 e nenhum dado real é listado (só o marcador).
SELECT (SELECT count(*) FROM lancamentos
         WHERE espaco_id = :'espaco_id' AND starts_with(descricao, 'CARGA4.0 ')) AS lancamentos_de_carga,
       (SELECT count(*) FROM categorias_financeiras
         WHERE espaco_id = :'espaco_id' AND starts_with(nome, 'CARGA4.0')) AS categorias_de_carga,
       (SELECT count(*) FROM contas_financeiras
         WHERE espaco_id = :'espaco_id' AND nome = 'CARGA4.0 Conta') AS contas_de_carga;

COMMIT;
