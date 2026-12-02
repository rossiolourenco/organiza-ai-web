-- =====================================================================================================================
-- Organiza Aí 4.0 — carga sintética de lançamentos para a medição de p95 (F1-T12, DD-06/P4, RNF-02).
--
-- NÃO é migration e NÃO é aplicada automaticamente: roda só no banco de ENSAIO, por decisão do dono (DD-06), e
-- nunca em produção. Gera 10 mil lançamentos de receita/despesa por SQL direto (a API tem rate limit de 60
-- escritas/min, DD-02) numa conta e em seis categorias próprias da carga, identificadas pelo prefixo `CARGA4.0`.
--
-- Uso (PostgreSQL 17; o psql pede a senha e ela nunca vai para arquivo):
--   psql "host=<host> dbname=<banco> user=organiza_ai_app" -v ON_ERROR_STOP=1 \
--        -v espaco_id=<id> -v usuario_id=<dono> -v quantidade=10000 \
--        -f scripts/carga-financas.sql
--
-- Parâmetros (obrigatórios): espaco_id (espaço financeiro), usuario_id (dono do espaço, o mesmo do login que
-- abriu o espaço) e quantidade (1..20000; a medição usa 10000). `espaco_id`/`usuario_id` saem do
-- `GET /api/financas/espaco` e do login, respectivamente (ver docs/financas/CARGA-E-P95.md).
--
-- Guarda de ambiente (obrigatória, S1): o operador precisa definir `carga.ambiente = 'ENSAIO'` na sessão antes de
-- rodar o arquivo (`psql ... -c "SET carga.ambiente = 'ENSAIO'" -v ... -f ...`). Sem isso o script falha fechado
-- antes de qualquer escrita. É uma trava de operação, não de segurança: quem tem a credencial do role ainda pode
-- mentir a variável (risco residual S11, registrado no threat model/runbook).
--
-- Segurança e escopo:
--   * roda numa transação única: ou entram os 10 mil, ou nada;
--   * define `app.usuario_id`/`app.espaco_id` na transação, como a API faz (ADR-0006). Com o role
--     `organiza_ai_app` (sem BYPASSRLS, tabelas com FORCE) as políticas de RLS são a autoridade; o guard abaixo
--     confere o dono do espaço também quando o script roda como administrador do ensaio;
--   * as linhas da carga têm `criado_por`/`atualizado_por` NULOS de propósito (dado de volume, não mutação de
--     usuário) e NÃO geram trilha em `auditoria_financeira` — a trilha é escrita pelo serviço da API (ADR-0008);
--   * `descricao` sempre começa com `CARGA4.0 ` — é o marcador que a limpeza usa; nenhum outro dado é tocado;
--   * a conta da carga nasce com `data_saldo_inicial` em 01/01/2000 para todos os lançamentos entrarem nos
--     saldos (RN-014), e as datas dos lançamentos ficam nos últimos dois anos;
--   * só SQL padrão (nenhum meta-comando do psql; os parâmetros usam a variável do psql), para o mesmo arquivo
--     ser exercitado pelo teste em PostgreSQL (`PostgresIntegrationTests`) e pelo psql do ensaio.
-- =====================================================================================================================

BEGIN;

SET LOCAL app.usuario_id = :'usuario_id';
SET LOCAL app.espaco_id = :'espaco_id';
SET LOCAL app.carga_quantidade = :'quantidade';

DO $$
DECLARE
    v_espaco     bigint  := current_setting('app.espaco_id')::bigint;
    v_usuario    bigint  := current_setting('app.usuario_id')::bigint;
    v_quantidade integer := current_setting('app.carga_quantidade')::integer;
    v_dono       bigint;
BEGIN
    IF current_setting('carga.ambiente', true) IS DISTINCT FROM 'ENSAIO' THEN
        RAISE EXCEPTION 'Ambiente nao autorizado: defina a variavel carga.ambiente como ENSAIO antes de rodar a carga (somente ensaio; producao e proibida).';
    END IF;
    IF v_espaco <= 0 OR v_usuario <= 0 THEN
        RAISE EXCEPTION 'Informe espaco_id e usuario_id positivos (espaco=%, usuario=%).',
            v_espaco, v_usuario;
    END IF;
    IF v_quantidade < 1 OR v_quantidade > 20000 THEN
        RAISE EXCEPTION 'quantidade fora da faixa 1..20000: %.', v_quantidade;
    END IF;

    SELECT dono_usuario_id INTO v_dono FROM espacos WHERE id = v_espaco;
    IF v_dono IS NULL OR v_dono <> v_usuario THEN
        RAISE EXCEPTION 'Espaco % inexistente ou nao pertencente ao usuario %.', v_espaco, v_usuario;
    END IF;

    IF EXISTS (SELECT 1 FROM lancamentos
                WHERE espaco_id = v_espaco AND starts_with(descricao, 'CARGA4.0 ')) THEN
        RAISE EXCEPTION 'Ja existe carga no espaco %; rode scripts/carga-financas-limpar.sql antes de semear de novo.',
            v_espaco;
    END IF;
END $$;

-- Conta da carga: o NOT EXISTS cobre uma execução interrompida depois da conta e antes dos lançamentos.
INSERT INTO contas_financeiras (espaco_id, nome, tipo, saldo_inicial_centavos, data_saldo_inicial, moeda)
SELECT :'espaco_id', 'CARGA4.0 Conta', 'CORRENTE', 0, DATE '2000-01-01',
       (SELECT moeda_padrao FROM espacos WHERE id = :'espaco_id')
 WHERE NOT EXISTS (SELECT 1 FROM contas_financeiras
                    WHERE espaco_id = :'espaco_id' AND nome = 'CARGA4.0 Conta');

-- Categorias raiz da carga (4 de despesa e 2 de receita): dão volume a `despesasPorCategoria` (RN-060), ao
-- agrupamento do resumo e aos filtros de categoria. Nomes sem acento (ADR-0004).
INSERT INTO categorias_financeiras (espaco_id, nome, natureza)
SELECT :'espaco_id', v.nome, v.natureza
  FROM (VALUES ('CARGA4.0 Moradia', 'DESPESA'),
               ('CARGA4.0 Alimentacao', 'DESPESA'),
               ('CARGA4.0 Transporte', 'DESPESA'),
               ('CARGA4.0 Saude', 'DESPESA'),
               ('CARGA4.0 Salario', 'RECEITA'),
               ('CARGA4.0 Reembolso', 'RECEITA')) AS v(nome, natureza)
 WHERE NOT EXISTS (SELECT 1 FROM categorias_financeiras c
                    WHERE c.espaco_id = :'espaco_id' AND c.categoria_pai_id IS NULL
                      AND c.nome = v.nome AND c.natureza = v.natureza);

-- As `quantidade` linhas numa única instrução: 80% despesa / 20% receita (`n % 10 IN (0, 1)` = Salario/Reembolso,
-- os dois de natureza RECEITA; as demais nas quatro raízes de despesa — RN-071), 80% pagas / 20% pendentes, valores
-- de R$ 1,00 a R$ 500,99 em centavos inteiros (nunca float, ADR-0003), datas espalhadas nos últimos dois anos.
-- As subconsultas de conta/categoria não são correlacionadas: o PostgreSQL as resolve uma vez por instrução.
WITH inseridos AS (
    INSERT INTO lancamentos (espaco_id, tipo, descricao, valor_centavos, moeda, data, pago_em,
                             conta_id, categoria_id, observacao)
    SELECT :'espaco_id',
           CASE WHEN n % 10 IN (0, 1) THEN 'RECEITA' ELSE 'DESPESA' END,
           'CARGA4.0 #' || n,
           100 + (n * 37) % 50000,
           (SELECT moeda_padrao FROM espacos WHERE id = :'espaco_id'),
           current_date - ((n * 7) % 730)::integer,
           CASE WHEN n % 5 = 0 THEN NULL ELSE current_date - ((n * 7) % 730)::integer END,
           (SELECT id FROM contas_financeiras
             WHERE espaco_id = :'espaco_id' AND nome = 'CARGA4.0 Conta'),
           CASE n % 10
               WHEN 0 THEN (SELECT id FROM categorias_financeiras WHERE espaco_id = :'espaco_id'
                             AND categoria_pai_id IS NULL AND nome = 'CARGA4.0 Salario')
               WHEN 1 THEN (SELECT id FROM categorias_financeiras WHERE espaco_id = :'espaco_id'
                             AND categoria_pai_id IS NULL AND nome = 'CARGA4.0 Reembolso')
               WHEN 2 THEN (SELECT id FROM categorias_financeiras WHERE espaco_id = :'espaco_id'
                             AND categoria_pai_id IS NULL AND nome = 'CARGA4.0 Moradia')
               WHEN 3 THEN (SELECT id FROM categorias_financeiras WHERE espaco_id = :'espaco_id'
                             AND categoria_pai_id IS NULL AND nome = 'CARGA4.0 Alimentacao')
               WHEN 4 THEN (SELECT id FROM categorias_financeiras WHERE espaco_id = :'espaco_id'
                             AND categoria_pai_id IS NULL AND nome = 'CARGA4.0 Transporte')
               WHEN 5 THEN (SELECT id FROM categorias_financeiras WHERE espaco_id = :'espaco_id'
                             AND categoria_pai_id IS NULL AND nome = 'CARGA4.0 Saude')
               WHEN 6 THEN (SELECT id FROM categorias_financeiras WHERE espaco_id = :'espaco_id'
                             AND categoria_pai_id IS NULL AND nome = 'CARGA4.0 Moradia')
               WHEN 7 THEN (SELECT id FROM categorias_financeiras WHERE espaco_id = :'espaco_id'
                             AND categoria_pai_id IS NULL AND nome = 'CARGA4.0 Alimentacao')
               WHEN 8 THEN (SELECT id FROM categorias_financeiras WHERE espaco_id = :'espaco_id'
                             AND categoria_pai_id IS NULL AND nome = 'CARGA4.0 Transporte')
               ELSE        (SELECT id FROM categorias_financeiras WHERE espaco_id = :'espaco_id'
                             AND categoria_pai_id IS NULL AND nome = 'CARGA4.0 Saude')
           END,
           'Carga sintetica da F1-T12 (DD-06/P4); sem PII.'
      FROM generate_series(1, current_setting('app.carga_quantidade')::integer) AS n
    RETURNING 1
)
SELECT count(*) AS lancamentos_inseridos FROM inseridos;

-- Resumo para a evidência do ensaio (não imprime 10 mil linhas).
SELECT (SELECT count(*) FROM lancamentos
         WHERE espaco_id = :'espaco_id' AND starts_with(descricao, 'CARGA4.0 ')) AS lancamentos_de_carga,
       (SELECT count(*) FROM contas_financeiras
         WHERE espaco_id = :'espaco_id' AND nome = 'CARGA4.0 Conta') AS contas_de_carga,
       (SELECT count(*) FROM categorias_financeiras
         WHERE espaco_id = :'espaco_id' AND starts_with(nome, 'CARGA4.0')) AS categorias_de_carga;

COMMIT;
