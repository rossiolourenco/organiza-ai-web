# ADR 0008: Edição de lançamentos com trilha de auditoria (exceção à imutabilidade)

- **Status:** Aceito
- **Data:** 2026-11-24
- **Decisores:** dono do produto

## Contexto

`dev-standards/02-database/financial-domain.md` §4 determina lançamento confirmado imutável (correção por estorno). Em finanças pessoais o usuário digita e corrige os próprios lançamentos com frequência; forçar estorno polui listas e relatórios.

## Decisão

1. Lançamentos digitados pelo usuário (pagos ou pendentes) podem ser editados e excluídos.
2. Toda criação, edição e exclusão grava, na mesma transação, um registro em `auditoria_financeira` (ator, quando, IP/user-agent, operação, antes/depois em JSON).
3. `auditoria_financeira` é append-only: o usuário de banco da aplicação tem só `INSERT`/`SELECT` nela. (A `auditoria_admin` existente continua para eventos administrativos e de segurança.)
   **Atualização F1-T03 (2026-11-29, DD-03/ADR-0012):** a única exceção é o expurgo de PII — a aplicação pode
   anular **somente** `ip`/`user_agent` de linhas do espaço em contexto com mais de 6 meses, via `GRANT UPDATE
   (ip, user_agent)` e a política `auditoria_financeira_expurgo_pii` (V011). Qualquer outra coluna, `DELETE` e
   `TRUNCATE` continuam negados. Um trigger `BEFORE UPDATE` (`trg_auditoria_financeira_somente_pii`, V011) usa
   comparação genérica (`to_jsonb(NEW) - 'ip' - 'user_agent' - 'ator_usuario_id'`) e recusa mudanças no conteúdo
   ou a escrita de PII nova — mesmo para um role com `UPDATE` de tabela (defesa em profundidade; a
   política/coluna é a primeira camada para `organiza_ai_app`). **Exceção de integridade referencial:** a FK
   `ator_usuario_id ... ON DELETE SET NULL` da exclusão de conta dispara um `UPDATE` que anula o ator; o trigger
   aceita `ator_usuario_id` indo a `NULL` (a trilha de um espaço que sobrevive a outro `DONO` é preservada) e
   continua recusando trocá-lo por outro usuário. Lançamentos com `criado_por`/`atualizado_por` também têm a
   autoria anulada por FK na exclusão de conta; as políticas exigem as duas colunas na criação e na edição.
4. Imutáveis (correção só por estorno ligado ao original): lançamentos importados/sincronizados já conciliados e lançamentos de fatura fechada ou paga → `LancamentoImutavelException`.
5. O usuário vê o histórico de alterações de um lançamento.

**Nota F1-T03 (verificação final, 2026-11-29) — autoria no espaço compartilhado (gatilho F4-T01):** as políticas de
INSERT/UPDATE de `lancamentos` (V011) exigem `criado_por` **e** `atualizado_por` nulos ou iguais a
`app.usuario_id`. Hoje o espaço é pessoal (só o `DONO` escreve), então isso é defesa em profundidade da trilha.
Na Fase 4, num espaço compartilhado, um `EDITOR` que tente editar um lançamento criado pelo `DONO` receberá
`42501` da política de UPDATE — consequência **consciente** desta decisão, não um bug silencioso. A F4-T01 é a
dona de rever a regra (política própria por papel/membro, separando "quem criou" de "quem pode editar" e,
se preciso, um trigger que impeça trocar `criado_por` sem exigir que o editor seja o autor). Até lá, a API não
expõe edição de lançamento de outro autor (o espaço é pessoal).

## Alternativas consideradas

| Alternativa | Prós | Contras | Motivo do descarte |
|---|---|---|---|
| Estorno por baixo dos panos | Segue o framework | Relatórios e listas precisam esconder pares de estorno | Complexidade |
| Imutável de verdade | Rastreabilidade máxima | Fricção incomum em app pessoal | Retenção |

## Consequências

- Positivas: edição simples com histórico completo.
- Negativas / débito técnico assumido: crescimento da trilha (retenção definida na F3-T07); no espaço
  compartilhado (F4) a autoria amarrada ao usuário do contexto impede um `EDITOR` de editar lançamento do
  `DONO` (`42501`) — a política por papel/membro é da **F4-T01** (ver nota acima).
- O que fica mais difícil de mudar depois desta decisão? Migrar para ledger imutável.

## Regras para o agente de IA

- Sobrepõe só o §4 do `financial-domain.md`, e só para lançamentos digitados pelo usuário.
- Todo serviço que cria, altera ou exclui lançamento chama `AuditoriaFinanceiraService.registrar(...)` na mesma transação.

## Referências

- `docs/financas/REGRAS-DE-NEGOCIO.md` RN-021, RN-037, RN-110 a RN-112
