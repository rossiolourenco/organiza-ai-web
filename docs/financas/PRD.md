# PRD — Módulo Finanças do Organiza Aí

> Versão 1.0 do PRD do módulo. Dono do produto: você. Lançamento previsto: Organiza Aí 4.0.
> Referência de mercado: Meu Dinheiro Web, Mobills, Organizze.
> O Organiza Aí passa a ter dois módulos — **Tarefas** (existente) e **Finanças** — com uma única conta.

## 1. Visão

Ajudar pessoas e famílias brasileiras a saber **para onde vai o dinheiro, quanto vão ter no fim do mês e se estão no caminho dos seus objetivos** — com o mínimo de digitação possível.

## 2. Problema

- Controle em planilha é trabalhoso e propenso a erro.
- Apps existentes são completos, mas a entrada manual de dados cansa e a pessoa abandona.
- Cartão de crédito (faturas, parcelas) é a principal fonte de confusão no orçamento do brasileiro.

## 3. Público-alvo e personas

| Persona | Descrição | Necessidade principal |
|---|---|---|
| **Ana, 32, CLT** | Salário fixo, 2 cartões, financiamento | Saber quanto pode gastar até o fim do mês; controlar faturas |
| **Carlos, 45, autônomo** | Renda variável, mistura PF e PJ | Separar gastos, ver fluxo de caixa futuro, carnê-leão |
| **Família Souza** | Casal + filhos | Orçamento compartilhado, gastos por filho (centros) |

## 4. Objetivos e métricas de sucesso

| Objetivo | Métrica | Meta (6 meses pós-lançamento) |
|---|---|---|
| Ativação | % de novos usuários que lançam ≥10 transações na 1ª semana | ≥ 40% |
| Retenção | Usuários ativos na semana 4 / cadastrados | ≥ 25% |
| Eficiência | Tempo médio para registrar um lançamento | ≤ 15 s |
| Qualidade | Bugs de cálculo de saldo reportados | 0 |

## 5. Escopo funcional

Prioridade: **P0** = MVP (Fase 1), **P1** = Fase 2–3, **P2** = Fase 4+.

### 5.1 Conta de usuário e espaço (P0)
- RF-001 Cadastro, login, sessão, perfil, troca de senha e exclusão de conta: **já existem** no Organiza Aí e são reaproveitados.
- RF-002 Ao acessar Finanças pela primeira vez, o usuário recebe um **espaço financeiro pessoal** (ADR-0005).
- RF-003 Configurações do espaço: moeda padrão (BRL), fuso horário, dia de início do mês financeiro.
- RF-004 A exclusão de conta existente passa a remover os dados financeiros; exportação dos dados financeiros (LGPD) — P1.
- RF-005 Autenticação em 2 fatores para a conta — P1 (beneficia os dois módulos).
- RF-006 Seletor de módulo Tarefas | Finanças no web e no app (ADR-0011).

### 5.2 Contas financeiras (P0)
- RF-010 CRUD de contas financeiras: corrente, poupança, carteira (dinheiro), investimento, outros.
- RF-011 Saldo inicial e data do saldo inicial.
- RF-012 Saldo atual (realizado) e saldo previsto (inclui pendentes até uma data).
- RF-013 Arquivar conta (some das listas, mantém histórico).
- RF-014 Ajuste de saldo (gera lançamento de ajuste).

### 5.3 Categorias (P0)
- RF-020 Categorias de receita e despesa, com subcategorias (2 níveis).
- RF-021 Conjunto padrão criado no cadastro; editável; ícone e cor.
- RF-022 Não permitir excluir categoria em uso sem reatribuir os lançamentos.

### 5.4 Lançamentos (P0)
- RF-030 Receita, despesa e transferência entre contas.
- RF-031 Campos: descrição, valor, data, conta, categoria, status (pago/pendente), observação.
- RF-032 Filtros: período, conta, categoria, status, tipo, texto, tags. Busca.
- RF-033 Edição e exclusão com histórico de alterações; ações em lote (marcar pago, excluir, mudar categoria). Lançamentos importados conciliados e de fatura fechada são corrigidos por estorno (ADR-0008).
- RF-034 Lançamento parcelado (N parcelas) — P1.
- RF-035 Lançamento recorrente (diário, semanal, mensal, anual; com fim ou infinito) — P1.
- RF-036 Edição de recorrência/parcelas: "só este", "este e próximos", "todos" — P1.
- RF-037 Rateio: um lançamento dividido em várias categorias — P1.
- RF-038 Anexo de comprovante (imagem/PDF) — P1.
- RF-039 Tags livres — P1.

### 5.5 Cartões de crédito (P1)
- RF-040 Cadastro de cartão: nome, bandeira, limite, dia de fechamento, dia de vencimento, conta de pagamento padrão e regra da compra feita no dia do fechamento (padrão: próxima fatura).
- RF-041 Compras no cartão vão para a fatura correta conforme a data de fechamento.
- RF-042 Faturas: aberta, fechada, paga, paga parcialmente; total; limite disponível.
- RF-043 Pagamento de fatura (gera transferência conta → cartão).
- RF-044 Compras parceladas no cartão distribuídas nas faturas futuras.
- RF-045 Estorno/crédito na fatura.

### 5.6 Planejamento (P1)
- RF-050 Orçamento mensal por categoria, com % consumido e alerta em 80% e 100%.
- RF-051 Metas (objetivos): valor-alvo, data-alvo, aportes, progresso.
- RF-052 Contas a pagar/receber: visão de pendentes e vencidos.
- RF-053 Lembretes por e-mail (e push no app, P2) antes do vencimento.
- RF-054 Fluxo de caixa projetado (próximos 3/6/12 meses) com recorrências e parcelas.

### 5.7 Relatórios e dashboard
- RF-060 Dashboard (P0): saldo total, receitas × despesas do mês, saldo previsto do fim do mês, despesas por categoria, próximas contas.
- RF-061 Relatório por categoria por período, com comparação entre meses (P1).
- RF-062 Evolução mensal de receitas, despesas e patrimônio (P1).
- RF-063 Exportação CSV/Excel/PDF (P1).

### 5.8 Organização avançada (P1/P2)
- RF-070 Centros de custo (por filho, veículo, imóvel) — P1.
- RF-071 Projetos (viagem, reforma) com orçamento próprio — P1.
- RF-072 Importação de extrato OFX e CSV, com detecção de duplicados e conciliação — P1.
- RF-073 Regras de categorização automática (se descrição contém X → categoria Y) — P1.

### 5.9 Diferenciais (P2)
- RF-080 Categorização automática por IA, com aprendizado a partir das correções do usuário.
- RF-081 Open Finance via agregador (ex.: Pluggy, Belvo) para sincronizar contas e cartões.
- RF-082 Compartilhamento do espaço financeiro com familiares, papéis DONO, EDITOR, LEITOR (ADR-0005).
- RF-083 Multimoedas com cotação por lançamento.
- RF-084 Controle de investimentos (ações, FIIs, renda fixa, Tesouro, cripto) e patrimônio líquido.
- RF-085 Exportação para Carnê-Leão.
- RF-086 Resumo integrado no Início (tarefas do dia + saldo e contas a vencer).
- RF-087 Planos e assinatura (billing) — se o produto passar a cobrar.

## 6. Requisitos não funcionais

| ID | Requisito |
|---|---|
| RNF-01 | Valores monetários exatos: inteiros em centavos, nunca ponto flutuante |
| RNF-02 | Resposta de páginas principais < 300 ms (p95) com 10 mil lançamentos por usuário |
| RNF-03 | Web responsivo e app Expo com paridade funcional no MVP |
| RNF-04 | Acessibilidade WCAG 2.1 AA |
| RNF-05 | LGPD: consentimento, exportação, exclusão, minimização, registro de acesso |
| RNF-06 | Isolamento total de dados entre usuários/organizações (teste automatizado) |
| RNF-07 | Backups diários, RPO ≤ 24 h, RTO ≤ 4 h |
| RNF-08 | Toda regra RN-xxx coberta por teste nomeado; cobertura ≥ 80% em `domain/` e `application/` (cobertura é indicador, não meta — `dev-standards/06-testing` §4) |
| RNF-09 | Interface em pt-BR; datas `dd/mm/aaaa`; moeda `R$ 1.234,56` |
| RNF-14 | Módulo Tarefas sem regressão (gates existentes verdes) |
| RNF-15 | Módulo desligável por feature flag sem afetar Tarefas |
| RNF-10 | Logs estruturados sem dados pessoais sensíveis |
| RNF-11 | Operações de criação financeira idempotentes; concorrência sem saldo/limite errado (RN-100 a RN-103) |
| RNF-12 | Trilha de auditoria append-only de alterações financeiras (ADR-0008) |
| RNF-13 | Erros de API e formulários em Problem Details (RFC 9457) |

## 7. Fora de escopo (v1)
- Emissão de nota fiscal, folha de pagamento, ERP empresarial.
- Pagamentos/transferências reais iniciados pelo app.
- Consultoria de investimentos.

## 8. Premissas e riscos

| Risco | Mitigação |
|---|---|
| Erros de cálculo destroem a confiança | Regras em `REGRAS-DE-NEGOCIO.md` + testes exaustivos + property-based tests |
| Open Finance tem custo e regulação | Deixar para Fase 4, via agregador homologado |
| Abandono por digitação manual | Atalhos, lançamento rápido, importação, IA |
| Vazamento de dados financeiros | `SEGURANCA-LGPD.md`, revisão de segurança por tarefa |

## 9. Critério de lançamento do 4.0
Todas as RF P0 implementadas na API, no web e no app; Definition of Done cumprida; Tarefas sem regressão; testes ponta a ponta: login → abrir Finanças → criar conta financeira → lançar receita/despesa/transferência → resumo correto, nos dois clientes.
