# Conformidade com o dev-standards — Web/Admin

Data da avaliação: 2026-11-20. Revisão do mecanismo de integração: 2026-11-28 (F0-T01).
Classificação: **Conforme**, **Parcialmente conforme**, **Não conforme**, **Não aplicável**.
Nenhuma refatoração ampla foi feita nesta intervenção.

> A F0-T01 trocou o mecanismo de integração (cópia v1 → submódulo v2.0.0, ADR-0010). As
> classificações abaixo continuam sendo as de 2026-11-20: **nenhuma nova conformidade foi
> verificada nesta tarefa**. Onde a evidência depende de execução, o item diz "verificar".

## 1. Resumo

| Camada | Classificação | Evidência |
|---|---|---|
| Framework dev-standards | Conforme (mecanismo) | submódulo na tag `v2.0.0` conferida pelo gate; `security-core.md`, skills `ds-*` e `financial-domain.md` presentes |
| Angular/TypeScript | Parcialmente conforme | `strict`, componentes/rotas, testes 42/42 medidos na F0-T01 (inclui adminGuard); falta lint/Prettier |
| Spring Boot/Java | Parcialmente conforme | camadas, DTOs de perfil/senha, testes 44/44 medidos na F0-T01; há entidades expostas e H2 |
| PostgreSQL | Conforme | migrations versionadas, índices, constraints; teste usa H2 |
| API REST | Parcialmente conforme | recursos e status coerentes; envelope de erro e versionamento a evoluir |
| Segurança | Parcialmente conforme | BCrypt, sessões revogáveis, RBAC, HTTPS/HSTS/CSP; token Web em localStorage |
| Admin/RBAC | Conforme | RBAC, auditoria, firewall DEMO explícito, testes |
| Testes | Conforme com ressalvas | 35 backend, 19 Angular (inclui adminGuard); falta Testcontainers |
| Documentação | Conforme | docs 3.2, ADR, integração, conformidade, workflow |
| Versionamento | Conforme | branches `chore/`, Conventional Commits, SemVer documentado |

## 2. Prioridades

### P0 — Crítico

Nenhum achado.

### P1 — Alto

Nenhuma falha funcional no código atual. A divergência visual observada era ambiental:

- cópia acadêmica `organiza-ai - cópia` em `5bb727f`, com app 1.0.0 e login por IP;
- cache/aba antiga em produção, embora o servidor entregue o bundle 3.2 (`main-NXMTECUN.js`).

O uso dos repositórios oficiais e a limpeza de cache eliminam o sintoma; nenhuma tela foi
redesenhada.

### P2 — Médio (não corrigido nesta fase)

1. Testes rápidos de backend usam H2; a paridade com PostgreSQL depende de
   `PostgresIntegrationTests` (Testcontainers) no job `web-postgres` — verificar o modo
   `--postgres` do gate antes de declarar conformidade.
2. `UsuarioController` ainda retorna entidades JPA em `GET /usuarios` e `POST /usuarios`; o correto
   é DTO de resposta.
3. Sem Checkstyle/Spotless e sem análise estática no backend.
4. Sem ESLint/Prettier/script de lint no frontend Angular.
5. API sem versionamento por path (`/v1`) e sem OpenAPI.
6. Envelope de erro atual é `{ "message": ... }`; o Problem Details compatível está decidido no
   ADR-0007 e planejado na tarefa F0-T02 (ainda não implementado).
7. Token Web em `localStorage`, sem refresh token de curta duração; é um risco XSS conhecido.
8. Sem MFA para contas administrativas.
9. Recuperação de senha autoatendida ausente (depende de SMTP/produto).

### P3 — Baixo

- `confirm()` nativo na exclusão de categoria.
- README contém seções históricas da entrega acadêmica; os docs 3.2 complementam.
- Cobertura de testes não medida formalmente.

## 3. Correções realizadas

- Integração do framework v1 (cópia com fingerprint e escopo) em 2026-11-20.
- `AGENTS.md`, `STACK.md` e `opencode.json` carregados pelo OpenCode (v1).
- `.editorconfig`, PR template, ADR e gate local.
- Documentação de integração/conformidade/workflow/regressão/execução/validação.
- Nenhuma alteração de UI, backend, banco ou contrato.

## 4. Integração v2.0.0 (F0-T01)

- Submódulo `dev-standards/` fixado na tag `v2.0.0`; verificação por fingerprint (`SOURCE.md`,
  `MANIFEST.sha256`, `FINGERPRINT`, `diff` com caminho absoluto) removida do gate.
- `opencode.json` → `opencode.jsonc` (instructions enxuto + permissões + modelo), com skills
  `ds-*`/`organiza-*`, agentes e comandos.
- `security-core.md` e `AI-GUIDELINES.md` carregados em toda sessão; `financial-domain.md` e as
  skills de Finanças disponíveis para o módulo 4.0.
- Escopo do projeto migrado para `docs/DEV-STANDARDS-SCOPE.md`.
- CI passou a fazer checkout com `submodules: recursive`, `fetch-depth: 0` e
  `token: ${{ secrets.DEV_STANDARDS_TOKEN }}` — **não executado** nesta tarefa.

O que **não** foi verificado nesta revisão: execução do workflow no GitHub Actions, modo
`--postgres` do gate, e qualquer mudança funcional no módulo Tarefas (não houve).

## 5. Plano separado para P2/P3

1. Adicionar Testcontainers e rodar os testes de integração no PostgreSQL.
2. Introduzir DTOs de resposta no `UsuarioController` e testes de contrato.
3. Adicionar Spotless/Checkstyle e ESLint/Prettier com gates no CI.
4. Padronizar envelope de erro e versionar API (`/v1`) com OpenAPI.
5. Avaliar refresh token/expiração curta e MFA administrativo.
6. Implementar recuperação de senha com SMTP real e token de uso único.

Cada item deve ser um PR próprio, com teste e ADR quando mudar contrato/arquitetura.
