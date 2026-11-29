-- Organiza Aí 4.0 — base do módulo Finanças: espaço financeiro (ADR-0005).
-- Aditiva e idempotente: não altera nenhuma tabela existente, não remove dados e não é aplicada
-- automaticamente. Criar o espaço pessoal de cada usuário é responsabilidade do backend, no primeiro
-- acesso ao módulo (idempotente); esta migration só prepara a estrutura.
--
-- Escopo desta migration: apenas `espacos` e `espaco_membros`. As demais tabelas financeiras
-- (contas, categorias, lançamentos, cartões, faturas, orçamentos, metas, auditoria, idempotência)
-- nascem na Fase 1. As políticas RLS destas e das futuras tabelas são da F0-T06 (ADR-0006).
BEGIN;

-- Espaço financeiro: dono dos dados de Finanças. Um usuário tem um espaço pessoal (uk_espacos_dono_usuario);
-- quando a Fase 4 criar espaços compartilhados, a unicidade vira índice parcial numa migration própria.
CREATE TABLE IF NOT EXISTS espacos (
    id BIGSERIAL PRIMARY KEY,
    nome VARCHAR(80) NOT NULL,
    dono_usuario_id BIGINT NOT NULL REFERENCES usuarios(id),
    moeda_padrao CHAR(3) NOT NULL DEFAULT 'BRL',
    fuso VARCHAR(40) NOT NULL DEFAULT 'America/Sao_Paulo',
    dia_inicio_mes SMALLINT NOT NULL DEFAULT 1 CHECK (dia_inicio_mes BETWEEN 1 AND 28),
    criado_em TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    CONSTRAINT uk_espacos_dono_usuario UNIQUE (dono_usuario_id)
);
-- Sem índice extra em dono_usuario_id: a constraint UNIQUE já cria o índice (PostgreSQL e H2).

-- Vínculo entre usuário e espaço. PK composta garante um papel por par; `ON DELETE CASCADE` nas duas FKs
-- porque o vínculo é dado derivado (o espaço é apagado pelo fluxo de exclusão de conta, ADR-0005).
CREATE TABLE IF NOT EXISTS espaco_membros (
    espaco_id BIGINT NOT NULL REFERENCES espacos(id) ON DELETE CASCADE,
    usuario_id BIGINT NOT NULL REFERENCES usuarios(id) ON DELETE CASCADE,
    papel VARCHAR(10) NOT NULL CHECK (papel IN ('DONO', 'EDITOR', 'LEITOR')),
    criado_em TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    CONSTRAINT pk_espaco_membros PRIMARY KEY (espaco_id, usuario_id)
);

CREATE INDEX IF NOT EXISTS idx_espaco_membros_usuario ON espaco_membros(usuario_id, espaco_id);
CREATE INDEX IF NOT EXISTS idx_espaco_membros_espaco_papel ON espaco_membros(espaco_id, papel);

COMMIT;
