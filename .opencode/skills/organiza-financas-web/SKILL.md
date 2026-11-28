---
name: organiza-financas-web
description: Complementa ds-frontend e ds-code-nodejs com as convenções do módulo Finanças no Angular do Organiza Aí. Use ao criar ou alterar telas, rotas, serviços ou componentes de Finanças no frontend web.
---

# Módulo Finanças no Angular

**Carregue antes `ds-frontend` e `ds-code-nodejs`.** Siga o design system existente (`docs/UIUX-3.1-DESIGN-SYSTEM.md`) e os componentes standalone já usados.

## Estrutura
- `frontend/src/app/financas/financas.routes.ts` — rotas lazy em `/financas/...`, filhas do `AppShellComponent`, com `authGuard`; ocultas se `GET /api/modulos` não habilitar Finanças.
- `pages/` (resumo, lancamentos, lancamento-form, contas, cartoes, fatura, orcamentos, metas, relatorios, categorias), `components/` (campo-dinheiro, lista-lancamentos…), `services/` (HttpClient via `api.config.ts` e `auth.interceptor.ts` existentes), `models/` (tipos espelhando os DTOs).
- Seletor de módulo no topo do `AppShellComponent` (ADR-0011); o menu do módulo Tarefas não muda.

## Convenções
- Componentes standalone, `strict`, sem `any`; serviços tipados com os DTOs da spec (seção 8).
- Valores: `valorCentavos` + `moeda`; exibir com `Intl.NumberFormat('pt-BR')`; `campo-dinheiro` converte a digitação para centavos sem `parseFloat` (skill `organiza-financas-dominio`).
- Erros: ler `code`/`errors` do Problem Details e marcar o campo; fallback para `message`.
- Criação: gerar `Idempotency-Key` (`crypto.randomUUID()`) por envio de formulário e desabilitar o botão durante o envio.
- Estados carregando/vazio/erro; responsivo; acessível (labels, foco, contraste).
- Testes Karma/Jasmine para serviços e componentes; gate `bash scripts/verify-premium.sh --frontend`.
