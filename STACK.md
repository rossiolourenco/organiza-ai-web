# STACK.md — Organiza Aí Web/Admin

- **Projeto:** Organiza Aí Web + Admin 1.0
- **Data da decisão:** 2026-11-20
- **Responsável:** decisão do usuário no prompt 3.2 (projeto existente)
- **Situação:** projeto em desenvolvimento; stack detectada e preservada. Release Candidate 3.3
  (`3.3.0-rc.1`) em preparação para publicação.

## Stack

| Camada | Escolha | Justificativa |
|---|---|---|
| Frontend | Angular 19.2 + TypeScript 5.7 (`strict: true`) | SPA existente, rotas e Admin |
| Backend | Java 21 + Spring Boot 4.1.1 | API existente, RBAC, auditoria |
| Banco | PostgreSQL 17 em produção; H2 em testes locais | banco existente; testes rápidos |
| API | REST sob `/api` | contrato atual do Web e Mobile |
| Autenticação | Bearer token opaco, hash SHA-256 no banco, BCrypt para senha | implementação existente |
| Infraestrutura | VM Debian 13, Nginx, HTTPS, systemd | produção atual |
| Testes | JUnit 5 + Spring Boot Test + **Testcontainers/PostgreSQL 17**; Karma/Jasmine no Angular | suíte existente; paridade real de banco no CI |
| Admin | Angular com RBAC USER/ADMIN/SUPER_ADMIN e firewall DEMO | Admin 1.0 |
| Módulos | **Tarefas** (produção) e **Finanças** (4.0, feature flag `app.modulos.financas.habilitado`) com uma conta | ADR-0002, ADR-0011 |
| Framework de padrões | dev-standards **v2.0.0**, submódulo Git em `dev-standards/` | ADR-0010 |

## Convenções do projeto

| Item | Decisão |
|---|---|
| Erros de domínio | Exceções tipadas `ErroDominio` (código + status) — padrão idiomático Spring (ADR-0007) |
| Formato de erro da API | Problem Details (RFC 9457) em toda a API, mantendo `message` para os clientes atuais (ADR-0007) |
| Idioma | Código, banco e rotas em português sem acento (ADR-0004); UI e docs em pt-BR; commits em pt-BR, verbo no presente |
| Dinheiro (Finanças) | Centavos `BIGINT` + moeda `CHAR(3)`; `Dinheiro` no Java; JSON `valorCentavos` + `moeda` (ADR-0003) |
| Arredondamento | `HALF_UP`; sobra do parcelamento na 1ª parcela; rateio por maior resto (ADR-0009) |
| Escopo dos dados de Finanças | `espaco_id` (espaço financeiro pessoal; compartilhável na Fase 4) + RLS (ADR-0005, ADR-0006) |
| Edição de lançamentos | Permitida com `auditoria_financeira` append-only; importados conciliados e de fatura fechada imutáveis (ADR-0008) |
| Idempotência / concorrência | Header `Idempotency-Key` nas criações financeiras; `@Version` e `FOR UPDATE` (RN-100 a 103) |
| Datas | Datas de negócio `DATE` sem fuso; instantes `TIMESTAMPTZ`/`Instant` |
| Migrations | SQL manual versionado em `database/migrations/` (`V006+` para Finanças), aditivo; `ddl-auto=validate` |
| Meta de cobertura | Toda RN com teste nomeado; ≥ 80% em `financas.dominio` e `financas.service` |
| Branch / versão | Trunk-based, `feature/<ID>-<parte>`, squash; `VERSION` único; Finanças = 4.0.0 |
| Specs do produto | `docs/specs/<ID>-<nome>.md` (este repositório é a fonte da verdade também para o Mobile) |

## Alternativas consideradas

Não aplicável: o projeto já existe e a stack foi preservada. Não foi introduzida uma segunda
linguagem, framework ou banco.

## Confirmação

- [x] Stack existente apresentada e confirmada pelo usuário
- [x] Nenhuma migração de tecnologia nesta intervenção

## Observações

- O Mobile compartilha o mesmo backend e a mesma API.
- Testes rápidos de backend usam H2; a paridade com PostgreSQL é validada por
  `PostgresIntegrationTests` (Testcontainers + PostgreSQL 17 + `ddl-auto=validate`) no CI
  (`web-postgres`). A dívida de paridade foi encerrada no RC 3.3.
- O 3.3 RC não altera o schema: nenhuma migration nova. As migrations V002–V004 continuam
  manuais e são validadas em PostgreSQL real.
- `spring.jpa.show-sql=false` por padrão (produção não registra SQL/parâmetros).
- O frontend ainda não possui script de lint/Prettier; dívida P2.
- A API atual não tem versionamento por path (`/v1`); dívida P2 de contrato.
- 3.3.1: Web com shell (sidebar/bottom nav) e telas de dashboard, planejamento, revisão, foco,
  hábitos, categorias e lixeira; paridade funcional com o Mobile documentada em
  `docs/FUNCTIONAL-PARITY-3.3.1.md`.
- Versão do release centralizada em `VERSION`, validada contra `frontend/package.json` e
  `backend/pom.xml` pelo gate.

## Referências

- `dev-standards/AI-GUIDELINES.md`
- `docs/DEV-STANDARDS-SCOPE.md` (antigo `dev-standards/PROJECT-SCOPE.md`, ADR-0010)
- `docs/DEV-STANDARDS-COMPLIANCE.md`
- `docs/financas/` (PRD, regras, modelo, arquitetura, roadmap 4.0)
