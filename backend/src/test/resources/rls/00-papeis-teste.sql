-- Papéis de teste do isolamento por RLS (F0-T06).
-- Executado pelo `docker-entrypoint-initdb.d` do container, como superusuário, ANTES das migrations, para a
-- V007 encontrar `organiza_ai_app` e conceder os privilégios. Só existe no container descartável do teste:
-- a senha abaixo é fixa de teste e não é usada em nenhum ambiente real.

CREATE ROLE organiza_ai_app LOGIN PASSWORD 'senha-de-teste-rls'
    NOSUPERUSER NOBYPASSRLS NOCREATEDB NOCREATEROLE;

GRANT USAGE ON SCHEMA public TO organiza_ai_app;
