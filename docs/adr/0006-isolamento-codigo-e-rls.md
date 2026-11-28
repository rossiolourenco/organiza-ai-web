# ADR 0006: Isolamento em duas camadas: filtro no código + RLS

- **Status:** Aceito
- **Data:** 2026-11-24
- **Decisores:** dono do produto

## Contexto

Vazamento de dados financeiros entre usuários é o maior risco do módulo. O dev-standards v2 exige filtro no código **e** Row-Level Security (`02-database/general-principles.md` §6.1, `financial-domain.md` §7).

## Decisão

1. **Código:** todo repositório financeiro recebe `espacoId` e filtra por ele; IDs vindos do cliente (conta, categoria, cartão, fatura) são verificados no espaço antes do uso.
2. **RLS** em todas as tabelas financeiras, com política `espaco_id = current_setting('app.espaco_id', true)::bigint`.
3. Um componente `ContextoEspacoRls` (aspecto/interceptor transacional) executa `SET LOCAL app.espaco_id = ?` no início de cada transação financeira.
4. A aplicação conecta ao PostgreSQL com um **usuário sem privilégio de dono das tabelas** e sem `BYPASSRLS`; migrations rodam com outro usuário. Ajuste documentado em `docs/DEPLOY-VM-POSTGRESQL.md` antes do 4.0.
5. Testes de isolamento rodam **com Testcontainers/PostgreSQL** (o H2 local não suporta RLS); no H2, só o filtro do código é exercitado.

## Alternativas consideradas

| Alternativa | Prós | Contras | Motivo do descarte |
|---|---|---|---|
| Só filtro no código | Simples | Um filtro esquecido vira vazamento | Framework exige duas camadas |
| Banco/schema por usuário | Isolamento máximo | Operação inviável | Custo |

## Consequências

- Positivas: defesa em profundidade.
- Negativas / débito técnico assumido: operações financeiras exigem transação explícita; mudança de usuário do banco em produção (passo de deploy).
- O que fica mais difícil de mudar depois desta decisão? A forma de abrir transações financeiras.

## Regras para o agente de IA

- Todo serviço financeiro de escrita/leitura é `@Transactional` e passa pelo `ContextoEspacoRls`.
- Tabela financeira nova → `espaco_id` + política RLS na migration + teste de isolamento em `PostgresIntegrationTests` (ou classe dedicada com Testcontainers).
- Recurso de outro espaço responde 404 ("não encontrado"), nunca 403.

## Referências

- ADR-0005, `docs/financas/SEGURANCA-LGPD.md`
