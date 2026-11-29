-- Privilégios do usuário da aplicação no container de teste (F0-T06, A1).
-- Espelha o runbook (docs/DEPLOY-VM-POSTGRESQL.md §2.1) para o teste que sobe a aplicação conectada como
-- `organiza_ai_app`: DML nas tabelas de Tarefas/conta/Admin, sequences para BIGSERIAL. As tabelas financeiras
-- recebem o mínimo da própria V007 (`espacos`: S/I/U/D; `espaco_membros`: S/I/D), portanto não são listadas
-- aqui. Executa depois das migrations (nome 08 no initdb).

GRANT SELECT, INSERT, UPDATE, DELETE ON
    usuarios, categorias, tarefas, sessoes, tarefa_conclusoes, habitos, habito_registros,
    tentativas_login, auditoria_admin, politicas_seguranca, firewall_regras, firewall_historico,
    firewall_snapshots, firewall_estado, planejamentos, sessoes_foco
TO organiza_ai_app;

GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO organiza_ai_app;
