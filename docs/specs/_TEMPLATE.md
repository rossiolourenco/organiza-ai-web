# Spec <ID>: <nome da tarefa>

> Modelo = `dev-standards/00-bootstrap/prd-template.md` + campos do Organiza Aí (★).
> Salvar como `docs/specs/<ID>-<nome>.md` no `organiza-ai-web`. Exemplo: `docs/specs/F1-T04-transferencias.md`.

- **Status:** Rascunho | Aprovada | Em implementação | Concluída
- **Data:** AAAA-MM-DD · **Responsável:**
- ★ **Tarefa:** <ID> · **Fase:** <0–4> · **Prioridade:** P0/P1/P2 · **Release:** 4.0 / 4.1 / …
- ★ **Requisitos:** RF-xxx · **Regras:** RN-xxx · **ADRs:** ADR-xxxx
- ★ **Sub-tarefas:** `<ID>-api` (organiza-ai-web) · `<ID>-web` (organiza-ai-web) · `<ID>-mobile` (organiza-ai) — remova as que não se aplicam
- ★ **Depende de:** <IDs>

## 1. Problema e objetivo
## 2. Usuários e cenários
## 3. Requisitos funcionais
| ID | Requisito | Prioridade |
|---|---|---|

## 4. Regras de negócio
- RN aplicáveis de `docs/financas/REGRAS-DE-NEGOCIO.md`, com exemplos numéricos em reais.
- ★ Editável ou imutável (ADR-0008)? Idempotência/concorrência (RN-100 a 103)?

## 5. Fora de escopo

## 6. Critérios de aceite
- [ ] **CA1** — Dado …, quando …, então …
- [ ] **CA-limite** — centavos, dias 29/30/31, fevereiro, virada de ano, zero, máximo
- [ ] **CA-isolamento** — usuário de outro espaço não lê nem altera (código e RLS)
- [ ] ★ **CA-flag** — com a feature flag desligada, rota responde 404 e a tela não aparece
- [ ] ★ **CA-tarefas** — módulo Tarefas sem regressão

## 7. Requisitos não-funcionais
- Segurança/permissões · Dados pessoais e retenção · Performance · Acessibilidade

## 8. ★ Contrato da API (preenchido na sub-tarefa `-api`)
| Método | Rota | Request | Response | Erros (`code`, status) |
|---|---|---|---|---|

Exemplos JSON de request, response e Problem Details.

## 9. ★ Impacto por camada (preenchido no plano)
- **API:** migration `V0xx`, entidades, services, controllers, erros novos (`ErroDominio`), RLS
- **Web:** rotas em `financas.routes.ts`, páginas, componentes, services
- **Mobile:** rotas em `app/(main)/financas/`, telas em `src/features/financas/`, chamadas em `src/services/financas.ts`
- **Skills:** `ds-*` + `organiza-financas-*`
- **Threat model** necessário? (sim/não)

## 10. ★ Testes esperados
| Cenário | Camada | Tipo | Regra |
|---|---|---|---|

## 11. Questões em aberto
