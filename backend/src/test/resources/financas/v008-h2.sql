-- Espelho H2 da V008 para os testes rápidos (F0-T07).
-- O H2 não tem JSONB, RLS nem GRANT de role: as colunas têm os mesmos nomes da migration, com VARCHAR no lugar de
-- JSONB, e as políticas/grants são provados no PostgreSQL (PostgresIntegrationTests/CI). `IdempotenciaBaseTests`
-- confere que a lista de colunas das duas definições continua igual — mudar uma sem a outra reprova a suíte.
-- `antes`/`depois`/`resposta` são VARCHAR de propósito: no H2, inserir texto numa coluna JSON grava uma *string*
-- JSON (e `CAST(texto AS JSON)` trata o conteúdo como string), então o texto cru é o único round-trip fiel.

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
    antes VARCHAR,
    depois VARCHAR
);

-- `resposta` textual de propósito: no H2, `CAST(texto AS JSON)` trata o conteúdo como uma *string* JSON; o
-- round-trip do envelope (`{"status":..,"corpo":..}`) só funciona com o texto cru. NOT NULL como na V008: a
-- linha nasce no fim da transação, já com a resposta.
CREATE TABLE IF NOT EXISTS chaves_idempotencia (
    espaco_id BIGINT NOT NULL REFERENCES espacos(id) ON DELETE CASCADE,
    chave VARCHAR(80) NOT NULL,
    hash_requisicao CHAR(64) NOT NULL,
    resposta VARCHAR NOT NULL,
    criado_em TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    CONSTRAINT pk_chaves_idempotencia PRIMARY KEY (espaco_id, chave)
);
