#!/usr/bin/env bash
# auto-fase.sh — executa uma fase inteira do roadmap 4.0 sem interação (docs/financas/AUTOMACAO.md).
#
# Uso:
#   bash scripts/auto-fase.sh F0 --teste     # verificação do modo autônomo (não altera nada)
#   bash scripts/auto-fase.sh F0             # executa a fase F0 até o fim ou até um bloqueio
#   bash scripts/auto-fase.sh F0 --max 5     # no máximo 5 sub-tarefas nesta execução
#
# Configuração (arquivo .auto/config.sh, fora do git):
#   MODELO_PADRAO="provedor/modelo-flash"   # `opencode models` mostra os IDs
#   MODELO_RISCO="provedor/modelo-pro"
#   MOBILE_DIR="$HOME/Projetos/organiza-ai"  # opcional (padrão: ../organiza-ai)
#
# Garantias deste script (não dependem do modelo):
#   - o agente nunca faz push, PR ou merge; quem faz é este script;
#   - merges só vão para fase/<FASE>; para a main só é ABERTO um PR no fim da fase, nunca mergeado;
#   - arquivos de agente, CI, gate e dev-standards alterados pelo agente bloqueiam a sub-tarefa;
#   - o gate roda de novo aqui, fora do agente, antes de qualquer push.
set -euo pipefail

FASE="${1:-}"
shift || true
TESTE=0
MAX_TAREFAS=40
while [ $# -gt 0 ]; do
  case "$1" in
    --teste) TESTE=1 ;;
    --max) MAX_TAREFAS="$2"; shift ;;
    *) echo "argumento desconhecido: $1"; exit 2 ;;
  esac
  shift
done
case "$FASE" in F[0-9]) ;; *) echo "Uso: bash scripts/auto-fase.sh F0 [--teste] [--max N]"; exit 2 ;; esac

WEB_DIR="$(cd "$(dirname "$0")/.." && pwd)"
[ -f "$WEB_DIR/.auto/config.sh" ] && . "$WEB_DIR/.auto/config.sh"
MOBILE_DIR="${MOBILE_DIR:-$WEB_DIR/../organiza-ai}"
MOBILE_DIR="$(cd "$MOBILE_DIR" 2>/dev/null && pwd || echo "$MOBILE_DIR")"
BASE="fase/$FASE"
LOG_DIR="$WEB_DIR/.auto/logs"
mkdir -p "$LOG_DIR" "$WEB_DIR/.auto" "$MOBILE_DIR/.auto" 2>/dev/null || true

# Evita que o Mac durma durante a fase.
if [ -z "${AUTO_FASE_CAFFEINATE:-}" ] && command -v caffeinate >/dev/null 2>&1; then
  export AUTO_FASE_CAFFEINATE=1
  exec caffeinate -i bash "$0" "$FASE" "$@" $( [ "$TESTE" = 1 ] && echo --teste ) --max "$MAX_TAREFAS"
fi

log()  { printf '\n[%s] %s\n' "$(date '+%H:%M:%S')" "$*" | tee -a "$LOG_DIR/fase-$FASE.log"; }
avisar() {
  command -v osascript >/dev/null 2>&1 && osascript -e "display notification \"$1\" with title \"Organiza Aí — auto $FASE\"" >/dev/null 2>&1 || true
}
parar() { log "PAROU: $*"; avisar "Parou: $*"; exit 1; }

json() { # json <arquivo> <campo>
  python3 - "$1" "$2" <<'PY'
import json, sys
try:
    v = json.load(open(sys.argv[1], encoding="utf-8")).get(sys.argv[2], "")
except Exception:
    v = ""
print(str(v).lower() if isinstance(v, bool) else v)
PY
}

dir_do_repo() { [ "$1" = "mobile" ] && echo "$MOBILE_DIR" || echo "$WEB_DIR"; }

# ---------- OpenCode ----------
RUN_COM_COMANDO=0
opencode run --help 2>&1 | grep -q -- '--command' && RUN_COM_COMANDO=1
opencode run --help 2>&1 | grep -q -- '--model' || parar "opencode run sem --model; atualize o OpenCode"
opencode run --help 2>&1 | grep -q -- '--agent' || parar "opencode run sem --agent; atualize o OpenCode"

oc() { # oc <dir> <modelo> <comando> <args> <nome-do-log>
  local dir="$1" modelo="$2" cmd="$3" args="$4" nome="$5"
  local arq="$LOG_DIR/$(date '+%Y%m%d-%H%M%S')-$nome.log"
  log "OpenCode: /$cmd $args  (modelo $modelo, log $arq)"
  if [ "$RUN_COM_COMANDO" = 1 ]; then
    (cd "$dir" && opencode run --agent autonomo --model "$modelo" --command "$cmd" "$args") 2>&1 | tee "$arq" >/dev/null || true
  else
    (cd "$dir" && opencode run --agent autonomo --model "$modelo" "/$cmd $args") 2>&1 | tee "$arq" >/dev/null || true
  fi
}

# ---------- Pré-requisitos ----------
command -v opencode >/dev/null || parar "opencode não encontrado no PATH"
command -v gh >/dev/null || parar "gh não encontrado"
command -v python3 >/dev/null || parar "python3 não encontrado"
gh auth status >/dev/null 2>&1 || parar "gh sem login (gh auth login)"
[ -n "${MODELO_PADRAO:-}" ] && [ -n "${MODELO_RISCO:-}" ] || parar "defina MODELO_PADRAO e MODELO_RISCO em .auto/config.sh"
[ -d "$MOBILE_DIR/.git" ] || parar "repositório mobile não encontrado em $MOBILE_DIR (defina MOBILE_DIR)"
DOCKER_OK=0
docker info >/dev/null 2>&1 && DOCKER_OK=1
[ "$DOCKER_OK" = 1 ] || log "AVISO: Docker parado — o gate --postgres não vai rodar localmente (o CI roda)."

for d in "$WEB_DIR" "$MOBILE_DIR"; do
  [ -z "$(git -C "$d" status --porcelain)" ] || parar "há mudanças não commitadas em $d"
  [ -f "$d/.opencode/agents/autonomo.md" ] || parar "kit de automação não instalado em $d"
done

# ---------- Modo teste ----------
if [ "$TESTE" = 1 ]; then
  rm -f "$WEB_DIR/.auto/teste.json"
  oc "$WEB_DIR" "$MODELO_PADRAO" "auto-teste" "$FASE" "teste-web"
  if [ -f "$WEB_DIR/.auto/teste.json" ]; then
    log "Resultado do teste (web):"; cat "$WEB_DIR/.auto/teste.json"
  else
    parar "o agente não gravou .auto/teste.json — veja o log em .auto/logs"
  fi
  [ -z "$(git -C "$WEB_DIR" status --porcelain)" ] || log "AVISO: o teste deixou mudanças no repositório web; confira com git status."
  log "Docker: $([ "$DOCKER_OK" = 1 ] && echo ok || echo parado) · gh: ok · modelos: $MODELO_PADRAO / $MODELO_RISCO"
  exit 0
fi

# ---------- Git ----------
preparar_branch_fase() { # <dir>
  local d="$1"
  git -C "$d" fetch origin --prune
  if git -C "$d" ls-remote --exit-code --heads origin "$BASE" >/dev/null 2>&1; then
    git -C "$d" switch "$BASE" 2>/dev/null || git -C "$d" switch -c "$BASE" --track "origin/$BASE"
    git -C "$d" pull --ff-only
  else
    git -C "$d" switch main && git -C "$d" pull --ff-only
    git -C "$d" switch -c "$BASE"
    git -C "$d" push -u origin "$BASE"
  fi
  git -C "$d" submodule update --init --recursive
}

PROIBIDOS='^(opencode\.jsonc?|opencode\.v1\.json|AGENTS\.md|\.opencode/|\.github/|dev-standards|scripts/auto-fase\.sh|scripts/verify-premium\.sh|\.env)'

rodar_gate() { # <dir> <repo>
  local d="$1" repo="$2"
  if [ "$repo" = "mobile" ]; then
    (cd "$d" && npm run verify) >>"$LOG_DIR/gate.log" 2>&1
  else
    (cd "$d" && bash scripts/verify-premium.sh) >>"$LOG_DIR/gate.log" 2>&1 || return 1
    if [ "$DOCKER_OK" = 1 ] && git -C "$d" diff --name-only "origin/$BASE...HEAD" | grep -qE '^(backend|database)/'; then
      (cd "$d" && bash scripts/verify-premium.sh --postgres) >>"$LOG_DIR/gate.log" 2>&1
    fi
  fi
}

esperar_checks() { # <dir> <branch>
  local d="$1" br="$2" i=0
  while [ $i -lt 20 ]; do
    if (cd "$d" && gh pr checks "$br" 2>/dev/null | grep -q .); then break; fi
    sleep 15; i=$((i + 1))
  done
  (cd "$d" && gh pr checks "$br" --watch --fail-fast --interval 30) >>"$LOG_DIR/checks.log" 2>&1
}

# Executa um comando do agente numa branch feature e leva o resultado até fase/<FASE> por PR.
ciclo() { # <repo> <subtarefa> <comando> <modelo> <sufixo-branch>
  local repo="$1" sub="$2" cmd="$3" modelo="$4" br="feature/$2$5"
  local d; d="$(dir_do_repo "$repo")"
  local res="$d/.auto/resultado.json"

  git -C "$d" show-ref --verify --quiet "refs/heads/$br" && parar "branch $br já existe em $d (resto de uma execução anterior — veja AUTOMACAO.md, 'Retomar')"
  git -C "$d" switch -c "$br" "$BASE"
  rm -f "$res" "$d/.auto/pr.md"

  oc "$d" "$modelo" "$cmd" "$sub" "$sub$5"

  [ -f "$res" ] || parar "$sub: o agente terminou sem gravar .auto/resultado.json (branch $br mantida)"
  local status titulo
  status="$(json "$res" status)"
  [ "$status" = "concluida" ] || parar "$sub: bloqueio — $(json "$res" motivo) (branch $br mantida; detalhes em $res)"

  [ -z "$(git -C "$d" status --porcelain)" ] || parar "$sub: o agente deixou mudanças sem commit em $d"
  [ "$repo" = "mobile" ] && { [ -z "$(git -C "$WEB_DIR" status --porcelain)" ] || parar "$sub: a sessão mobile alterou o repositório web"; }
  [ "$(git -C "$d" rev-list --count "$BASE..HEAD")" -gt 0 ] || parar "$sub: nenhum commit novo"
  if git -C "$d" diff --name-only "$BASE...HEAD" | grep -qE "$PROIBIDOS"; then
    parar "$sub: o agente alterou arquivo protegido ($(git -C "$d" diff --name-only "$BASE...HEAD" | grep -E "$PROIBIDOS" | tr '\n' ' '))"
  fi

  log "$sub: rodando o gate fora do agente"
  rodar_gate "$d" "$repo" || parar "$sub: gate falhou (veja .auto/logs/gate.log; branch $br mantida)"

  titulo="$(json "$res" titulo)"
  echo "$titulo" | grep -qE '^(feat|fix|docs|refactor|test|chore|perf|build)(\([a-z0-9-]+\))?: .+' || titulo="chore(auto): conclui $sub"
  [ -s "$d/.auto/pr.md" ] || printf 'Sub-tarefa %s executada no modo autônomo.\n' "$sub" >"$d/.auto/pr.md"

  git -C "$d" push -u origin "$br"
  (cd "$d" && gh pr create --base "$BASE" --head "$br" --title "$titulo" --body-file .auto/pr.md) | tee -a "$LOG_DIR/fase-$FASE.log"
  log "$sub: aguardando o CI"
  esperar_checks "$d" "$br" || parar "$sub: CI falhou no PR (veja o PR e .auto/logs/checks.log)"
  local num; num="$(cd "$d" && gh pr view "$br" --json number -q .number)"
  (cd "$d" && gh pr merge "$br" --squash --delete-branch --subject "$titulo (#$num)")
  git -C "$d" switch "$BASE" && git -C "$d" pull --ff-only
  git -C "$d" branch -D "$br" 2>/dev/null || true
  git -C "$d" submodule update --init --recursive
  log "$sub: concluída e mergeada em $BASE (#$num)"
}

fechar_fase() {
  log "Fase $FASE concluída: preparando os PRs para a main"
  rm -f "$WEB_DIR/.auto/resumo-fase.md"
  oc "$WEB_DIR" "$MODELO_PADRAO" "auto-fechar-fase" "$FASE" "fechar-$FASE"
  [ -s "$WEB_DIR/.auto/resumo-fase.md" ] || printf '# Fase %s\n\nResumo não gerado; veja docs/auto/DECISOES-%s.md e o histórico abaixo.\n' "$FASE" "$FASE" >"$WEB_DIR/.auto/resumo-fase.md"
  local d nome corpo
  for d in "$WEB_DIR" "$MOBILE_DIR"; do
    git -C "$d" fetch origin
    [ "$(git -C "$d" rev-list --count "origin/main..origin/$BASE")" -gt 0 ] || continue
    nome="$(basename "$d")"
    corpo="$d/.auto/pr-fase.md"
    { cat "$WEB_DIR/.auto/resumo-fase.md"; echo; echo "## Commits ($nome)"; echo
      git -C "$d" log --oneline "origin/main..origin/$BASE" | sed 's/^/- /'; } >"$corpo"
    if (cd "$d" && gh pr view "$BASE" >/dev/null 2>&1); then
      log "$nome: PR da fase já existe"
    else
      (cd "$d" && gh pr create --base main --head "$BASE" --title "Fase $FASE — Organiza Aí 4.0 ($nome)" --body-file .auto/pr-fase.md) | tee -a "$LOG_DIR/fase-$FASE.log"
    fi
  done
  avisar "Fase $FASE pronta para sua revisão"
  log "PRONTO. Revise e aprove os PRs de $BASE → main. Nada foi mergeado na main nem publicado."
}

# ---------- Execução ----------
preparar_branch_fase "$WEB_DIR"
preparar_branch_fase "$MOBILE_DIR"
log "Iniciando a fase $FASE (máximo $MAX_TAREFAS sub-tarefas)"

n=0
while [ $n -lt "$MAX_TAREFAS" ]; do
  prox="$WEB_DIR/.auto/proxima.json"
  rm -f "$prox"
  oc "$WEB_DIR" "$MODELO_PADRAO" "auto-proxima" "$FASE" "proxima"
  [ -f "$prox" ] || parar "o agente não gravou .auto/proxima.json"
  [ -z "$(git -C "$WEB_DIR" status --porcelain)" ] || parar "/auto-proxima alterou arquivos do repositório"

  status="$(json "$prox" status)"
  case "$status" in
    fase-concluida) fechar_fase; exit 0 ;;
    tarefa) ;;
    *) parar "próxima tarefa: $(json "$prox" motivo)" ;;
  esac
  sub="$(json "$prox" subtarefa)"
  repo="$(json "$prox" repo)"
  risco="$(json "$prox" risco)"
  echo "$sub" | grep -qE "^${FASE}-T[0-9]+-(api|web|mobile)$" || parar "sub-tarefa inválida: '$sub'"
  case "$repo" in web|mobile) ;; *) parar "repo inválido: '$repo'" ;; esac
  modelo="$MODELO_PADRAO"; [ "$risco" = "false" ] || modelo="$MODELO_RISCO"

  log "Sub-tarefa $sub ($repo, risco=$risco)"
  ciclo "$repo" "$sub" "auto-tarefa" "$modelo" ""
  if [ "$repo" = "mobile" ]; then
    ciclo "web" "$sub" "auto-registrar" "$MODELO_PADRAO" "-registro"
  fi
  n=$((n + 1))
done
log "Limite de $MAX_TAREFAS sub-tarefas atingido; rode de novo para continuar."
