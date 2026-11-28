# ADR 0002: Módulo Finanças na stack existente do Organiza Aí

- **Status:** Aceito
- **Data:** 2026-11-24
- **Decisores:** dono do produto

## Contexto

O Organiza Aí (tarefas) está em produção com API Java 21 + Spring Boot 4.1, web Angular 19, app Expo SDK 54 e PostgreSQL 17, com login, RBAC, auditoria e deploy próprios. Queremos um segundo módulo, **Finanças** (estilo Meu Dinheiro Web), acessível pela mesma conta. O `dev-standards/AI-GUIDELINES.md` §0 manda continuar na stack de um projeto existente.

## Decisão

- O módulo Finanças é construído **na mesma stack e nos mesmos repositórios**: API no backend Spring existente, telas no Angular (`organiza-ai-web`) e no app Expo (`organiza-ai`), tabelas no mesmo PostgreSQL.
- Arquitetura de **monólito modular**: no backend, todo o código financeiro fica sob o pacote `br.com.organizaai.backend.financas`, com dependência de mão única para o núcleo (`Usuario`, sessão, auditoria). O núcleo nunca importa `financas`.
- Rotas da API sob `/api/financas/...`.
- Lançamento como **Organiza Aí 4.0**, depois da publicação do 3.3.1. O desenvolvimento acontece na `main`, atrás da feature flag `app.modulos.financas.habilitado` (padrão `false` em produção), exposta aos clientes por `GET /api/modulos`.
- O plano Next.js/Drizzle do kit original fica **substituído** por este ADR.

## Alternativas consideradas

| Alternativa | Prós | Contras | Motivo do descarte |
|---|---|---|---|
| Serviço separado em Next.js (kit original) | Stack moderna em TypeScript | Segundo backend, segundo deploy, login federado, experiência de dois sistemas | Duplica infraestrutura e viola a regra de projeto existente |
| Microsserviço Spring separado | Isolamento de deploy | Mesma conta exige integração de sessão; sem carga que justifique | Monólito modular é o padrão do framework |

## Consequências

- Positivas: reaproveita login, RBAC, auditoria, testes, CI, deploy e release.
- Negativas / débito técnico assumido: o backend cresce; disciplina de pacote necessária (teste de arquitetura).
- O que fica mais difícil de mudar depois desta decisão? Extrair Finanças para serviço próprio exigirá separar o banco.

## Regras para o agente de IA

- Nunca introduzir outra linguagem, framework, ORM ou banco para o módulo.
- Código financeiro só em `...backend.financas` (backend), `frontend/src/app/financas/` (web) e `src/features/financas/` + `app/(main)/financas/` (mobile).
- Nada no núcleo pode importar `financas`; criar teste de arquitetura que garanta isso (F0-T03).
- Toda rota, tela ou job financeiro respeita a feature flag.

## Referências

- `docs/financas/ARQUITETURA.md`, `docs/financas/ROADMAP-4.0.md`
