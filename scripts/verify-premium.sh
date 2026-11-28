#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"
MODE="${1:-full}"
MODE="${MODE#--}"

fail() { echo "FAIL: $*" >&2; exit 1; }
ok() { echo "OK: $*"; }

case "$MODE" in
  full|frontend|backend|admin|postgres|release) ;;
  *) echo "uso: $0 [full|frontend|backend|admin|postgres|release]" >&2; exit 2 ;;
esac

echo "== Organiza Aí Web/Admin — premium gate ($MODE) =="
echo "commit: $(git rev-parse --short HEAD 2>/dev/null || echo 'sem git')"
echo "branch: $(git rev-parse --abbrev-ref HEAD 2>/dev/null || echo 'sem git')"

# Versão única e rastreável do release.
[ -f VERSION ] || fail "VERSION ausente"
RELEASE_VERSION="$(tr -d '[:space:]' < VERSION)"
[ -n "$RELEASE_VERSION" ] || fail "VERSION vazio"
normalizar() { printf '%s' "$1" | tr 'A-Z' 'a-z' | tr -d '.-'; }
FRONTEND_VERSION="$(node -e "console.log(require('./frontend/package.json').version)")"
[ "$(normalizar "$FRONTEND_VERSION")" = "$(normalizar "$RELEASE_VERSION")" ] \
  || fail "versão do frontend ($FRONTEND_VERSION) diferente de VERSION ($RELEASE_VERSION)"
BACKEND_VERSION="$(sed -n '/<artifactId>backend<\/artifactId>/{n;s/.*<version>\(.*\)<\/version>.*/\1/p;}' backend/pom.xml)"
[ "$(normalizar "$BACKEND_VERSION")" = "$(normalizar "$RELEASE_VERSION")" ] \
  || fail "versão do backend ($BACKEND_VERSION) diferente de VERSION ($RELEASE_VERSION)"
ok "versões de release consistentes ($RELEASE_VERSION)"

# Framework: submódulo Git fixado na tag registrada no STACK.md (ADR-0010).
[ -f AGENTS.md ] || fail "AGENTS.md ausente"
[ -f STACK.md ] || fail "STACK.md ausente"
[ -f opencode.jsonc ] || fail "opencode.jsonc ausente"
python3 - <<'PY' || fail "opencode.jsonc inválido"
import json, re

texto = open("opencode.jsonc", encoding="utf-8").read()
texto = re.sub(r"(?m)^\s*//.*$", "", texto)
texto = re.sub(r",\s*([}\]])", r"\1", texto)
json.loads(texto)
PY

[ -f dev-standards/AI-GUIDELINES.md ] || fail "submódulo dev-standards não inicializado (git submodule update --init)"
git config -f .gitmodules --get submodule.dev-standards.url >/dev/null 2>&1 \
  || fail "dev-standards ausente do .gitmodules"
TAG_DECLARADA="$(grep -oE 'dev-standards \*\*v[0-9]+\.[0-9]+\.[0-9]+\*\*' STACK.md \
  | grep -oE 'v[0-9]+\.[0-9]+\.[0-9]+' | head -1 || true)"
[ -n "$TAG_DECLARADA" ] || fail "tag do dev-standards não declarada no STACK.md"
TAG_ATUAL="$(git -C dev-standards describe --tags --exact-match 2>/dev/null || true)"
[ "$TAG_ATUAL" = "$TAG_DECLARADA" ] \
  || fail "dev-standards em '${TAG_ATUAL:-sem tag exata}', esperado '$TAG_DECLARADA' (ADR-0010)"
ok "dev-standards é submódulo na tag $TAG_DECLARADA"

# Componentes premium, rotas e contrato do Admin.
[ -f frontend/src/app/pages/perfil/perfil.component.ts ] || fail "PerfilComponent ausente"
[ -f frontend/src/app/pages/home/home.component.ts ] || fail "HomeComponent ausente"
[ -f frontend/src/app/pages/home/home.premium.spec.ts ] || fail "teste estrutural da Home Premium ausente"

# Paridade funcional 3.3.1: componentes, testes e matriz obrigatórios.
[ -f docs/FUNCTIONAL-PARITY-3.3.1.md ] || fail "matriz de paridade 3.3.1 ausente"
[ -f frontend/src/app/shell/app-shell.component.spec.ts ] || fail "teste do shell ausente"
[ -f frontend/src/app/services/productivity.spec.ts ] || fail "teste de produtividade ausente"
for componente in \
  shell/app-shell.component.ts \
  pages/dashboard/dashboard.component.ts \
  pages/planejamento/planejamento.component.ts \
  pages/revisao/revisao.component.ts \
  pages/foco/foco.component.ts \
  pages/habitos/habitos.component.ts \
  pages/categorias/categorias.component.ts \
  pages/lixeira/lixeira.component.ts; do
  [ -f "frontend/src/app/$componente" ] || fail "componente 3.3.1 ausente: $componente"
done
grep -q 'path: "habitos"' frontend/src/app/app.routes.ts || fail "rota /habitos ausente"
grep -q 'path: "lixeira"' frontend/src/app/app.routes.ts || fail "rota /lixeira ausente"
grep -q 'path: "planejamento"' frontend/src/app/app.routes.ts || fail "rota /planejamento ausente"
[ -f database/migrations/V005__planejamento_foco.sql ] || fail "migration V005 ausente"
[ -f backend/src/main/java/br/com/organizaai/backend/controller/ProdutividadeController.java ] || fail "controller de produtividade ausente"
ok "paridade funcional 3.3.1 presente"
[ -f frontend/src/app/admin/admin-layout.component.ts ] || fail "Admin ausente"
[ -f frontend/src/app/services/admin.guard.ts ] || fail "adminGuard ausente"
[ -f frontend/src/app/services/admin.guard.spec.ts ] || fail "teste do adminGuard ausente"
grep -q "Suas tarefas" frontend/src/app/pages/home/home.component.html || fail "marcador Home premium ausente"
grep -q "Meu perfil" frontend/src/app/pages/perfil/perfil.component.html || fail "marcador Perfil ausente"
grep -q "Security Console" frontend/src/app/admin/admin-layout.component.html || fail "marcador Admin ausente"
grep -q 'path: "perfil"' frontend/src/app/app.routes.ts || fail "rota /perfil ausente"
grep -q 'path: "admin"' frontend/src/app/app.routes.ts || fail "rota /admin ausente"
grep -q "adminGuard" frontend/src/app/app.routes.ts || fail "adminGuard não aplicado nas rotas"
ok "componentes, rotas e Admin presentes"

# Não aceitar o layout acadêmico no código ativo.
if grep -Rq "IP do servidor\|Organize suas tarefas de forma simples" \
  frontend/src backend/src --include='*.ts' --include='*.html' --include='*.java' 2>/dev/null; then
  fail "marcador do layout acadêmico encontrado no código ativo"
fi
ok "sem marcadores do layout acadêmico no código ativo"

git diff --check || fail "whitespace/erro de diff"

if [ "$MODE" = "full" ] || [ "$MODE" = "frontend" ] || [ "$MODE" = "release" ]; then
  echo "== TypeScript =="
  (cd frontend && npx tsc --noEmit -p tsconfig.app.json)
  echo "== Angular build =="
  (cd frontend && npm run build)
  echo "== Angular testes =="
  (cd frontend && npm test -- --watch=false --browsers="${KARMA_BROWSER:-ChromeHeadless}")
  INDEX="frontend/dist/frontend/browser/index.html"
  [ -f "$INDEX" ] || fail "index.html do build ausente"
  for ASSET in $(grep -oE '(main|styles|polyfills)-[A-Z0-9]+\.(js|css)' "$INDEX"); do
    [ -f "frontend/dist/frontend/browser/$ASSET" ] || fail "asset ausente: $ASSET"
  done
  ok "build e assets do Angular presentes"
fi

if [ "$MODE" = "admin" ] || [ "$MODE" = "release" ]; then
  echo "== Teste focado do Admin/RBAC =="
  (cd frontend && npm test -- --watch=false --browsers="${KARMA_BROWSER:-ChromeHeadless}" \
    --include='src/app/services/admin.guard.spec.ts')
  ok "teste do adminGuard executado"
fi

if [ "$MODE" = "full" ] || [ "$MODE" = "backend" ] || [ "$MODE" = "release" ]; then
  echo "== Backend testes (H2) =="
  # O teste PostgreSQL roda no modo --postgres (job web-postgres), com Docker obrigatório.
  (cd backend && ./mvnw -B -q test -Dspring.profiles.active=local -Dtest='!PostgresIntegrationTests')
  echo "== Backend package =="
  (cd backend && ./mvnw -B -q -DskipTests package)
  ok "backend compilado e testado"
fi

if [ "$MODE" = "postgres" ] || [ "$MODE" = "release" ]; then
  echo "== Backend PostgreSQL real (Testcontainers) =="
  (cd backend && ./mvnw -B -Dtest=PostgresIntegrationTests test)
  RELATORIO="backend/target/surefire-reports/TEST-br.com.organizaai.backend.PostgresIntegrationTests.xml"
  [ -f "$RELATORIO" ] || fail "relatório do teste PostgreSQL ausente"
  grep -q 'skipped="0"' "$RELATORIO" || fail "teste PostgreSQL foi ignorado (Docker indisponível?)"
  grep -q 'failures="0"' "$RELATORIO" || fail "teste PostgreSQL com falhas"
  grep -q 'errors="0"' "$RELATORIO" || fail "teste PostgreSQL com erros"
  ok "PostgreSQL 17 validado em container isolado"
fi

ok "gate Web/Admin concluído ($MODE)"
