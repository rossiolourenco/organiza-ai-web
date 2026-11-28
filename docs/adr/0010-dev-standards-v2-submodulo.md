# ADR 0010: dev-standards v2.0.0 como submódulo Git

- **Status:** Aceito — substitui o mecanismo de cópia controlada do ADR-0001 (o restante do ADR-0001 continua valendo)
- **Data:** 2026-11-24
- **Decisores:** dono do produto

## Contexto

Os dois repositórios usam uma cópia da v1 do dev-standards validada por fingerprint (`SOURCE.md`, `MANIFEST.sha256`, `verify-premium.sh` com caminho absoluto `CANON`). A v2.0.0 traz permissões do OpenCode, skills `ds-*`, `PROGRESS.md`, Problem Details e regras de domínio financeiro, necessárias para o módulo Finanças.

O ADR-0001 descartou o submódulo por "complexidade operacional e de CI". O cenário mudou: são dois repositórios que precisam da mesma versão, o gate atual depende de um caminho absoluto da sua máquina (`CANON=/Users/...`), o que não funciona no CI nem em outra máquina, e a v2.0.0 tem tag de versão.

## Decisão

- Trocar a cópia v1 pelo submódulo Git `dev-standards/` fixado na tag `v2.0.0`, nos dois repositórios (tarefa F0-T01, antes de qualquer código financeiro).
- Remover `SOURCE.md`, `FINGERPRINT`, `MANIFEST.sha256` e a verificação por caminho absoluto; o gate passa a conferir que o submódulo está na tag registrada no `STACK.md`.
- O conteúdo de `dev-standards/PROJECT-SCOPE.md` (que era editado dentro da cópia) migra para `docs/DEV-STANDARDS-SCOPE.md` — nada é editado dentro do submódulo.
- `opencode.json` substituído por `opencode.jsonc` do boilerplate v2 (permissões + `instructions` enxuto + skills).
- CI faz checkout com `submodules: recursive`.

## Alternativas consideradas

| Alternativa | Prós | Contras | Motivo do descarte |
|---|---|---|---|
| v2.0.0 como cópia + fingerprint | Mecanismo atual | Atualização manual por diff; caminho absoluto da máquina no gate | Submódulo é a recomendação do framework |
| Manter v1 | Zero esforço | Sem permissões, skills, regras financeiras | Insuficiente para o módulo |

## Consequências

- Positivas: atualização por tag; mesma versão nos dois repositórios; gate portável (sem caminho da sua máquina).
- Negativas / débito técnico assumido: clonar com `--recurse-submodules`; o dev-standards precisa estar num repositório Git acessível ao CI.
- O que fica mais difícil de mudar depois desta decisão? Nada relevante.

## Regras para o agente de IA

- Nunca editar arquivos dentro de `dev-standards/`; exceções vão em `STACK.md`, ADRs, `AGENTS.md` ou `docs/DEV-STANDARDS-SCOPE.md`.

## Referências

- ADR-0001 (adoção do dev-standards)
