# ADR 0011: Seletor de módulo na navegação (Tarefas | Finanças)

- **Status:** Aceito
- **Data:** 2026-11-24
- **Decisores:** dono do produto

## Contexto

O app tem 5 abas (Início, Tarefas, Planejar, Foco, Perfil) e o web uma barra lateral equivalente. Finanças precisa de várias telas próprias (resumo, lançamentos, contas, cartões, orçamentos, relatórios).

## Decisão

- **Seletor de módulo** "Tarefas | Finanças": no topo do app (componente no cabeçalho/aba Início) e no topo da barra lateral do web.
- Cada módulo tem suas próprias abas/itens de menu:
  - Tarefas: as atuais, sem alteração.
  - Finanças (mobile): Resumo, Lançamentos, botão central "+" (lançamento rápido), Planejar (orçamentos/metas), Perfil.
  - Finanças (web): Resumo, Lançamentos, Contas, Cartões, Orçamentos, Metas, Relatórios, Categorias.
- Perfil, conta, segurança e tema são comuns aos módulos.
- O último módulo usado é lembrado por aparelho (preferência local) e o seletor só aparece quando `GET /api/modulos` indica Finanças habilitado.

## Alternativas consideradas

| Alternativa | Prós | Contras | Motivo do descarte |
|---|---|---|---|
| Aba "Finanças" extra | Simples | Finanças inteira espremida numa aba | Não escala |
| Início unificado | Visão geral | Navegação profunda mais longa | Pode vir depois como widget no Início |

## Consequências

- Positivas: escala para módulos futuros; Tarefas permanece intacto.
- Negativas / débito técnico assumido: novo grupo de rotas no Expo Router e no Angular.
- O que fica mais difícil de mudar depois desta decisão? A estrutura de rotas.

## Regras para o agente de IA

- Não alterar abas, telas ou fluxos de Tarefas ao implementar Finanças.
- Mobile: rotas em `app/(main)/financas/` com layout de abas próprio; web: rota lazy `financas` no `app.routes.ts` dentro do `AppShellComponent`.

## Referências

- `docs/financas/ARQUITETURA.md` §5
