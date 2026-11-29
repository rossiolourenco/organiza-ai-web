# Metodologia — desenvolvimento do módulo Finanças com IA

> Framework: dev-standards **v2.0.0** (submódulo, ADR-0010). Fluxo do `dev-standards/AI-GUIDELINES.md` §4:
> spec → plano → implementação → gate → revisão. Hierarquia: sua instrução explícita > `STACK.md`, ADRs e
> `AGENTS.md` > `AI-GUIDELINES.md` > módulos do dev-standards.

## 1. Dois repositórios, uma feature

| Repositório | Contém | Fonte da verdade de |
|---|---|---|
| `organiza-ai-web` | API Spring, web Angular, banco/migrations | Specs, regras de negócio, modelo de dados, ADRs do produto, roadmap |
| `organiza-ai` | App Expo | ADRs e decisões só do app |

Toda tarefa com trabalho em mais de um lugar é dividida em sub-tarefas e feita **nesta ordem**:

1. `F1-T03-api` em `organiza-ai-web` (backend + migration + testes + contrato documentado)
2. `F1-T03-web` em `organiza-ai-web` (Angular)
3. `F1-T03-mobile` em `organiza-ai` (Expo), lendo a spec em `../organiza-ai-web/docs/specs/`

Uma sessão do OpenCode por repositório. A spec é escrita uma vez, no web, e referenciada pelo mobile. Na primeira leitura de `../organiza-ai-web`, o OpenCode pode pedir permissão para acessar a pasta vizinha: autorize apenas leitura.

## 2. Ciclo de cada (sub)tarefa

```
/proxima-tarefa → /spec <ID>  (só no web; você aprova) → git switch -c feature/<ID>-<parte>
  → /feature <ID>-<parte> → (você aprova o plano, se for tarefa de risco) → implementação em passos → gate
  → /testar → /review [/security-review] → (você valida no navegador/aparelho)
  → /wrap-up <ID>-<parte> → commit + PR → CI verde → squash merge → /new
```

| Comando | O que faz |
|---|---|
| `/proxima-tarefa` | Lê `docs/PROGRESS.md` e o roadmap; indica a próxima (sub)tarefa |
| `/spec <ID>` | (web) Até 5 perguntas; escreve `docs/specs/<ID>-<nome>.md` com seções de API, Web e Mobile |
| `/feature <ID>-<parte>` | Carrega skills; apresenta o plano e **espera aprovação se for tarefa de risco** (lista no `AGENTS.md`); senão, segue direto; implementa; roda o gate |
| `/testar` | Amplia testes: RN, limites, isolamento, idempotência, concorrência |
| `/review` · `/security-review` | Revisão só leitura (critérios do framework + checklist do módulo) |
| `/bugfix` · `/refactor` | Correção pela causa raiz · refatoração sem mudar comportamento |
| `/adr` | ADR "Proposto" |
| `/wrap-up` | Gate, Definition of Done, roadmap, CHANGELOG/notas de release, PROGRESS |

## 3. Regras de ouro para este projeto

- **Tarefas não pode quebrar.** Todo PR roda os gates existentes (`verify-premium.sh` no web, `npm run verify` no app).
- **Feature flag sempre.** Nada de Finanças aparece em produção com a flag desligada.
- **Contrato primeiro.** A sub-tarefa `-api` termina com os DTOs e exemplos JSON na spec; web e mobile seguem esse contrato.
- **Cálculo só no backend.** Clientes não recalculam saldo, fatura ou parcela.
- **Migrations aditivas** e manuais, conforme `database/migrations/README.md`; nunca aplicadas pelo agente.
- **Uma (sub)tarefa por sessão;** termine com `/wrap-up`. O `docs/PROGRESS.md` leva o contexto à próxima sessão.

## 4. Boas práticas com DeepSeek no OpenCode
- Plano antes do código; diffs pequenos ("só o passo 1"); feche o ciclo com o compilador e os testes.
- Para Spring Boot 4.1, Angular 19 e Expo SDK 54, cole trechos da documentação oficial da versão em `docs/referencias/` quando a API for pouco comum (o `AGENTS.md` do app já exige a doc do Expo 54).
- Desconfie de "pronto": confira a saída real do gate.
- `/new` quando o agente repetir erros; prompt de destravamento: "Pare. Resuma objetivo, tentativas, erro exato, hipótese e duas alternativas."

## 5. Git e release
- Trunk-based, branch por (sub)tarefa, squash merge, Conventional Commits em pt-BR com o padrão já usado (`feat(financas): adiciona transferências entre contas` + `Refs F1-T04`).
- Versão: `VERSION` centralizada (o gate já valida). Finanças entra como **4.0.0**; até lá, `4.0.0-alpha.N` na `main` com a flag desligada.
- Push e deploy só por você.
