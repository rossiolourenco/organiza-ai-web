# Integração do dev-standards — Web/Admin

> Mecanismo vigente: **submódulo Git na tag v2.0.0** (ADR-0010), que substitui a cópia v1 com
> fingerprint. As seções históricas da v1 ficam registradas no fim do documento.

## 1. Origem

- **Repositório do framework:** `https://github.com/rossiolourenco/dev-standards.git` (privado)
- **Integração:** submódulo `dev-standards/` na tag **v2.0.0** (ADR-0010)
- **Commit fixado:** `4e655cf1eddce327bf56dd7b389a746891f010c0` (tag `v2.0.0`)
- **Versão do framework:** `dev-standards/VERSION` = `2.0.0`
- **Registro da versão:** `STACK.md` — o gate lê a tag de lá e a compara com
  `git -C dev-standards describe --tags --exact-match`

O framework é **metodológico**: não é dependência de runtime do Angular, do Spring Boot ou do banco.

## 2. Estrutura adotada

```text
organiza-ai-web/
├── AGENTS.md
├── STACK.md
├── opencode.jsonc            # permissões + instructions + modelo
├── .gitmodules               # submódulo dev-standards
├── .editorconfig
├── .github/pull_request_template.md
├── .opencode/
│   ├── agents/               # arquiteto, reviewer, security-auditor, testador
│   ├── commands/             # /spec, /feature, /bugfix, /review, /wrap-up, ...
│   └── skills/               # ds-* e organiza-*
├── dev-standards/            # submódulo Git fixado na tag v2.0.0 (não editar)
├── docs/
│   ├── adr/0001-adopt-dev-standards.md      # histórico (mecanismo v1)
│   ├── adr/0010-dev-standards-v2-submodulo.md
│   ├── DEV-STANDARDS-SCOPE.md
│   ├── DEV-STANDARDS-INTEGRATION.md
│   ├── DEV-STANDARDS-COMPLIANCE.md
│   ├── PROGRESS.md
│   ├── DEVELOPMENT-WORKFLOW.md
│   ├── REGRESSION-PREVENTION.md
│   ├── LOCAL-EXECUTION.md
│   └── VALIDATION-REPORT.md                 # histórico da integração 3.2
├── scripts/verify-premium.sh
├── frontend/
└── backend/
```

O escopo do framework aplicado a este repositório está em `docs/DEV-STANDARDS-SCOPE.md`
(antes era `dev-standards/PROJECT-SCOPE.md`, editado dentro da cópia v1).

## 3. Configuração do OpenCode

- `AGENTS.md` na raiz é descoberto automaticamente.
- `opencode.jsonc` declara `instructions` enxuto: `dev-standards/AI-GUIDELINES.md`,
  `dev-standards/04-security/security-core.md` e `STACK.md`.
- O restante do framework é carregado **sob demanda** pelas skills `ds-*` e `organiza-*`
  (`.opencode/skills/`), o que mantém o contexto enxuto.
- O arquivo é específico deste repositório; não altera a configuração global.
- Permissões relevantes do `opencode.jsonc`: leitura ampla exceto `.env`/chaves; shell pede
  confirmação por padrão, com negação de `psql`, `ssh`, `scp`, `systemctl`, `nginx` e `git push`;
  edição de `AGENTS.md`, `opencode.json*`, `.github/*`, `.opencode/*`, `dev-standards/*` e
  `*migrations/*` exige confirmação.

### Evidência de carregamento

Nesta sessão (F0-T01) o OpenCode injetou automaticamente `AGENTS.md`, `STACK.md`,
`dev-standards/AI-GUIDELINES.md` e `dev-standards/04-security/security-core.md`, confirmando o
`instructions` do `opencode.jsonc`.

## 4. Escopo

Ver `docs/DEV-STANDARDS-SCOPE.md`. Os arquivos de linguagens/banco não usados permanecem no
submódulo (reprodutibilidade) e não são carregados.

## 5. Atualização

```bash
# 1. sincronizar o submódulo
git submodule update --init --recursive

# 2. conferir a tag fixada
git -C dev-standards describe --tags --exact-match   # deve casar com o STACK.md

# 3. rodar o gate
bash scripts/verify-premium.sh
```

Para subir de versão: mudar o submódulo para a nova tag, atualizar a tag registrada no `STACK.md`
e revisar este documento/`DEV-STANDARDS-SCOPE.md`. **Não edite arquivos dentro de `dev-standards/`**;
adaptações vão em `STACK.md`, `AGENTS.md`, ADRs ou `docs/`.

## 6. Limitações

- Clonar o repositório exige `--recurse-submodules` (ou `git submodule update --init` depois).
- O repositório do framework é privado: o CI precisa do secret `DEV_STANDARDS_TOKEN`.
- O workflow atualizado (`submodules: recursive`, `fetch-depth: 0`, `token`) ainda **não foi
  executado** no GitHub Actions — a validação desta tarefa foi local.
- A integração não altera o comportamento da aplicação.

## 7. CI/CD

- Workflow: `.github/workflows/ci.yml` (`CI Web`).
- Triggers: PR para `main`, push em `main` e `workflow_dispatch`.
- Jobs: `web-angular`, `web-backend`, `web-postgres`, `web-admin`.
- Permissões: `contents: read`; checkout com `persist-credentials: false`.
- Actions fixadas por SHA: `actions/checkout`, `actions/setup-node`, `actions/setup-java`.
- **Checkout do submódulo:** todos os jobs usam `submodules: recursive`,
  `fetch-depth: 0` (o padrão `1` faz clone raso e não traz as tags) e
  `token: ${{ secrets.DEV_STANDARDS_TOKEN }}` (framework privado).
- `web-angular`: Node 22, `npm ci`, TypeScript, build, Karma/ChromeHeadless, assets e gate `--frontend`.
- `web-backend`: Java 21, testes Maven e package via gate `--backend`.
- `web-postgres`: Docker + Testcontainers/PostgreSQL 17 via gate `--postgres`.
- `web-admin`: teste focado de `adminGuard`/RBAC via gate `--admin`.
- Checks obrigatórios planejados para `main`: `web-angular`, `web-backend`, `web-admin`.

## 8. Histórico — integração v1 (substituída pelo ADR-0010)

- A v1 foi instalada como cópia em `dev-standards/`, com `SOURCE.md`, `PROJECT-SCOPE.md`,
  `FINGERPRINT` e `MANIFEST.sha256`, validada por `sha256sum -c` e por `diff` contra
  `/Users/rossiolourenco/Framework-Projetos/dev-standards`.
- Consolidação 3.2: commit `0a32f36`, branch `chore/dev-standards-3.2`,
  PR https://github.com/rossiolourenco/organiza-ai-web/pull/1. Detalhes em
  `docs/VALIDATION-REPORT.md`.
- Esses arquivos de controle e o caminho absoluto `CANON` foram removidos do gate na F0-T01.
