# ADR 0005: Espaço financeiro como dono dos dados de Finanças

- **Status:** Aceito
- **Data:** 2026-11-24
- **Decisores:** dono do produto

## Contexto

Tarefas pertencem a um usuário (`usuario_id`). O PRD de Finanças prevê compartilhamento familiar (Fase 4). Migrar todas as tabelas financeiras de `usuario_id` para um dono compartilhado depois seria caro e arriscado.

## Decisão

- Nova tabela `espacos` (dono: `usuario_id`, nome, moeda padrão, fuso, dia de início do mês) e `espaco_membros` (`espaco_id`, `usuario_id`, `papel`: `DONO`, `EDITOR`, `LEITOR`).
- Cada usuário recebe um **espaço pessoal** criado automaticamente no primeiro acesso ao módulo (idempotente).
- Toda tabela financeira tem `espaco_id BIGINT NOT NULL REFERENCES espacos(id)`.
- O espaço ativo vem do servidor (membros do usuário autenticado), nunca de um `espacoId` livre do cliente; quando houver mais de um espaço (Fase 4), o cliente informa qual e o servidor confere a associação.
- Excluir a conta do usuário (fluxo existente `DELETE /api/usuarios/conta`) remove os espaços em que ele é o único dono, com todos os dados financeiros, e o retira dos demais.

## Alternativas consideradas

| Alternativa | Prós | Contras | Motivo do descarte |
|---|---|---|---|
| Por usuário, como tarefas | Mais simples agora | Compartilhamento familiar exigiria migrar todas as tabelas | Retrabalho certo na Fase 4 |

## Consequências

- Positivas: compartilhamento futuro só adiciona membros; isolamento com chave única.
- Negativas / débito técnico assumido: uma tabela e uma resolução de espaço a mais por requisição.
- O que fica mais difícil de mudar depois desta decisão? O dono dos dados financeiros.

## Regras para o agente de IA

- Toda tabela, consulta e caso de uso financeiro usa `espaco_id`, resolvido pelo `EspacoAtual` no servidor.
- Exclusão de conta e exportação LGPD devem cobrir os dados do espaço (F0-T05, F3-T07).

## Referências

- ADR-0006, `docs/financas/MODELO-DE-DADOS.md`
