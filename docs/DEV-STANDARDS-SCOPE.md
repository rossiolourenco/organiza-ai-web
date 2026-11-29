# Escopo de aplicação do dev-standards — Web/Admin

O framework completo fica em `dev-standards/`, submódulo Git fixado na tag **v2.0.0** (ADR-0010).
Nada é editado dentro do submódulo: adaptações deste projeto ficam em `AGENTS.md`, `STACK.md`,
ADRs e neste documento.

A seleção abaixo define o que o OpenCode carrega automaticamente e o que é consultado sob demanda
pelas skills `ds-*` e `organiza-*`.

## 1. Carregado automaticamente

Definido em `opencode.jsonc` (chave `instructions`):

| Arquivo | Papel |
|---|---|
| `AGENTS.md` | Contexto do repositório, comandos e regras essenciais |
| `STACK.md` | Stack decidida, convenções e exceções |
| `dev-standards/AI-GUIDELINES.md` | Constituição do framework (sempre) |
| `dev-standards/04-security/security-core.md` | Núcleo de segurança para revisar todo diff (sempre) |

O restante do framework **não** é carregado inteiro: entra pelas skills, conforme o tema da tarefa.

## 2. Skills do projeto (`.opencode/skills/`)

| Skill | Quando é carregada |
|---|---|
| `ds-bootstrap` | Feature nova: discovery, decisão de stack, PRD/spec, `PROGRESS.md` |
| `ds-architecture` | Estrutura de pastas, camadas, módulos, monorepo, arquitetura mobile |
| `ds-code-java` | Código Java/Spring Boot |
| `ds-code-nodejs` | Código Node.js/TypeScript (inclui Next/Nest/Fastify/Express/ORM) |
| `ds-frontend` | Telas, componentes, formulários, layout, acessibilidade, performance |
| `ds-database` | Tabelas, queries, migrations, índices, transações, cache |
| `ds-financial` | Dinheiro, saldos, parcelas, juros, rateio, importação de extratos |
| `ds-api` | Endpoints REST, contratos, webhooks, integração entre serviços |
| `ds-security` | Autenticação, sessão, permissões, criptografia, upload, dependências |
| `ds-privacy` | Coleta, armazenamento, exibição, exportação e exclusão de dados pessoais |
| `ds-testing` | Escrita/revisão de testes e estratégia de cobertura |
| `ds-docs` | README, ADR, CHANGELOG, OpenAPI |
| `ds-git` | Branch, commit, PR, release |
| `ds-devops` | CI/CD, Docker, ambientes, deploy, infraestrutura |
| `ds-observability` | Logs, métricas, tracing, error tracking, health checks |
| `organiza-financas-backend` | Complementa `ds-code-java`/`ds-database`/`ds-api` no módulo Finanças |
| `organiza-financas-dominio` | Complementa `ds-financial` com as regras de dinheiro do produto |
| `organiza-financas-web` | Complementa `ds-frontend`/`ds-code-nodejs` no Finanças do Angular |

Agentes (`.opencode/agents/`): `arquiteto`, `reviewer`, `security-auditor`, `testador`.
Comandos (`.opencode/commands/`): `/spec`, `/feature`, `/bugfix`, `/review`, `/refactor`,
`/security-review`, `/adr`, `/testar`, `/proxima-tarefa`, `/wrap-up`.

## 3. Módulos do framework

| Caminho na v2.0.0 | Aplicação neste repositório |
|---|---|
| `00-bootstrap/*` | Obrigatório em feature nova |
| `01-code-standards/general-principles.md`, `frontend.md` | Obrigatório |
| `01-code-standards/nodejs-typescript.md` | Obrigatório (Angular/TS) |
| `01-code-standards/java-spring.md` | Obrigatório (backend) |
| `01-code-standards/dotnet-csharp.md`, `python.md`, `go.md`, `php-laravel.md` | Não aplicável |
| `02-database/general-principles.md`, `postgresql.md` | Obrigatório |
| `02-database/financial-domain.md` | Obrigatório no módulo Finanças (com `organiza-financas-dominio`) |
| `02-database/mongodb.md`, `mysql.md`, `sqlserver.md`, `redis.md` | Não aplicável |
| `03-api-design/rest-api-standards.md` | Obrigatório |
| `03-api-design/microservices-standards.md` | Não aplicável (monólito modular) |
| `04-security/security-core.md` | Obrigatório — carregado em toda sessão |
| `04-security/security-checklist.md` | Obrigatório ao fechar fluxo sensível |
| `04-security/ai-agent-security.md`, `supply-chain.md`, `threat-model-template.md` | Obrigatório ao tocar o tema |
| `05-architecture/architecture-guidelines.md`, `ui-design-system.md` | Obrigatório |
| `05-architecture/mobile-architecture.md` | Não aplicável neste repositório (vale no repo Mobile) |
| `06-testing/testing-strategy.md` | Obrigatório |
| `07-documentation/*` | Obrigatório ao documentar |
| `08-versioning/*` | Obrigatório ao versionar |
| `09-prompts/*` | Referência de trabalho (origem dos comandos) |
| `10-boilerplate/*` | Referência; arquivos de raiz já instalados pela v2 |
| `11-devops/*` | Obrigatório ao mexer em CI/CD |
| `12-observability/*` | Obrigatório ao adicionar logs/métricas |
| `13-privacy-lgpd/*` | Obrigatório ao tratar dados pessoais |
| `14-open-source-fork/*` | Não aplicável (não há fork de terceiros) |

## 4. Exceções deste projeto ao framework

Registradas em `AGENTS.md` (tabela "Exceções deste projeto") e nos ADRs: edição de lançamento pago
com auditoria (ADR-0008), plano com aprovação obrigatória só em tarefa de risco, nomes em português (ADR-0004),
migrations manuais e specs nomeadas pelo ID do roadmap.

## 5. Dívidas conhecidas (não corrigidas nesta intervenção)

- Sem Checkstyle/Spotless no backend e sem lint/Prettier no frontend (P2).
- Entidades JPA ainda retornadas diretamente em `UsuarioController` (P2).
- API sem versionamento por path (`/v1`) e sem OpenAPI (P2).
- Envelope de erro ainda não é Problem Details — ADR-0007, tarefa F0-T02 (planejada).
- Testes rápidos usam H2; a paridade com PostgreSQL depende de `PostgresIntegrationTests`
  (Testcontainers), executado no modo `--postgres` do gate — verificar a execução antes de
  declarar conformidade.
- `confirm()` nativo na exclusão de categoria (P3).

## 6. Atualização do submódulo

```bash
git submodule update --init --recursive     # primeira vez / após clonar
git -C dev-standards describe --tags --exact-match   # deve casar com o STACK.md
bash scripts/verify-premium.sh
```

Trocar a versão do framework exige atualizar a tag no `STACK.md` (o gate lê a tag de lá) e o
`dev-standards` não pode ser editado no projeto.
