# ADR 0004: Nomenclatura em português, como o restante do sistema

- **Status:** Aceito
- **Data:** 2026-11-24
- **Decisores:** dono do produto

## Contexto

O Organiza Aí usa português em entidades, tabelas e rotas (`Usuario`, `Tarefa`, `usuarios`, `/api/tarefas`). O kit original previa inglês. Misturar idiomas faz o agente criar nomes duplicados.

## Decisão

Código, banco e rotas do módulo em **português, sem acentos**, seguindo o padrão existente (classes `PascalCase`, tabelas e colunas `snake_case` no plural, rotas em minúsculas). Interface e documentação em pt-BR. Commits seguem o padrão já usado no repositório (`feat(financas): adiciona ...`).

Glossário obrigatório:

| Conceito (UI) | Classe Java / tipo TS | Tabela | Rota |
|---|---|---|---|
| Espaço financeiro | `Espaco` | `espacos` | `/api/financas/espaco` |
| Membro do espaço | `MembroEspaco` | `espaco_membros` | — |
| Conta (corrente, carteira…) | `ContaFinanceira` | `contas_financeiras` | `/api/financas/contas` |
| Categoria financeira | `CategoriaFinanceira` | `categorias_financeiras` | `/api/financas/categorias` |
| Lançamento | `Lancamento` | `lancamentos` | `/api/financas/lancamentos` |
| Tipo do lançamento | `TipoLancamento` (`RECEITA`, `DESPESA`, `TRANSFERENCIA`, `AJUSTE`, `PAGAMENTO_FATURA`, `ESTORNO`) | coluna `tipo` | — |
| Transferência | `Transferencia` (dois lançamentos ligados) | coluna `grupo_transferencia_id` | `/api/financas/transferencias` |
| Cartão de crédito | `CartaoCredito` | `cartoes_credito` | `/api/financas/cartoes` |
| Fatura | `Fatura` | `faturas` | `/api/financas/cartoes/{id}/faturas` |
| Parcelamento | `GrupoParcelamento` | `grupos_parcelamento` | — |
| Recorrência | `RegraRecorrencia` | `regras_recorrencia` | — |
| Orçamento | `Orcamento` | `orcamentos` | `/api/financas/orcamentos` |
| Meta / aporte | `Meta` / `AporteMeta` | `metas` / `aportes_meta` | `/api/financas/metas` |
| Trilha de auditoria | `AuditoriaFinanceira` | `auditoria_financeira` | — |
| Chave de idempotência | `ChaveIdempotencia` | `chaves_idempotencia` | header `Idempotency-Key` |
| Valor | `Dinheiro` | `valor_centavos` + `moeda` | `valorCentavos` + `moeda` |
| Saldo realizado / previsto | `saldoRealizado` / `saldoPrevisto` | — | — |

"Conta financeira" evita confusão com a **conta do usuário** (login, exclusão de conta). "Categoria financeira" é separada das categorias de tarefas.

## Alternativas consideradas

| Alternativa | Prós | Contras | Motivo do descarte |
|---|---|---|---|
| Inglês só no módulo novo | Alinha com exemplos do framework | Dois idiomas no mesmo sistema | Inconsistência |
| Migrar tudo para inglês | Padronização total | Renomear tabelas em produção; alto risco | Custo sem benefício ao usuário |

## Consequências

- Positivas: um nome por conceito, coerente com o código existente.
- Negativas / débito técnico assumido: exemplos do dev-standards (em inglês) precisam ser traduzidos mentalmente.
- O que fica mais difícil de mudar depois desta decisão? Renomear tabelas e contratos.

## Regras para o agente de IA

- Usar exatamente o glossário; conceito novo → propor o termo e adicioná-lo aqui.
- Nunca identificador com acento nem em inglês no módulo Finanças.

## Referências

- `docs/financas/MODELO-DE-DADOS.md`
