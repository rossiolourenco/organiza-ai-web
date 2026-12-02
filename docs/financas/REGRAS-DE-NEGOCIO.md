# Regras de negócio — módulo Finanças

> Fonte da verdade dos cálculos do módulo. Implementadas no backend (`financas.dominio`); web e app só exibem.
> Cada regra tem ID (RN-xxx) que aparece no nome do teste que a cobre.

> Fonte da verdade para todo cálculo financeiro. Cada regra tem um ID (RN-xxx) que deve aparecer no nome/descrição do teste que a cobre.

## Dinheiro
- **RN-001** Todo valor é inteiro em centavos (`BIGINT` no banco, `Dinheiro` (centavos + moeda) no Java — skill `organiza-financas-dominio` e ADR-0003). Proibido `float` para dinheiro. **Na entrada da API, qualquer valor ou saldo inicial acima de `2^53-1` (9.007.199.254.740.991 centavos) ou abaixo de `-(2^53-1)` é recusado com 400 e erro por campo** (DD-05, F1-T11): acima disso o JavaScript dos clientes lê outro número; o JSON continua numérico.
- **RN-002** Formatação pt-BR: `R$ 1.234,56`; negativo `-R$ 1.234,56`. Entrada aceita `1234,56`, `1.234,56` e `1234.56`.
- **RN-003** Parcelamento: valor base = divisão inteira em centavos; **toda a sobra vai para a 1ª parcela** (R$ 100,00 em 3x → 33,34 + 33,33 + 33,33). Rateio por proporção: método do maior resto. Soma das partes = total, sempre (ADR-0009).
- **RN-004** Arredondamento: meio para cima (half-up), numa única função, só no resultado final de cada cálculo (ADR-0009).
- **RN-005** Todo valor tem moeda (ISO 4217, `BRL` por padrão); operações entre moedas diferentes são rejeitadas até a F4-T03 (ADR-0003).

## Saldos
- **RN-010** Saldo realizado da conta na data D = saldo inicial + Σ(entradas pagas com `paid_at ≤ D`) − Σ(saídas pagas com `paid_at ≤ D`).
- **RN-011** Saldo previsto na data D = saldo realizado hoje + Σ(entradas pendentes com `date ≤ D`) − Σ(saídas pendentes com `date ≤ D`).
- **RN-012** Entradas: receita, transferência de entrada, ajuste positivo. Saídas: despesa, transferência de saída, `PAGAMENTO_FATURA` (na conta), ajuste negativo.
- **RN-013** Compras no cartão **não** afetam saldo de conta; só o pagamento da fatura afeta.
- **RN-014** Lançamentos anteriores à `data_saldo_inicial` da conta não entram no saldo (validação: avisar o usuário ao criar).
- **RN-015** Contas arquivadas continuam com saldo calculável, mas não somam no "saldo total" do dashboard por padrão.

## Transferências
- **RN-020** Uma transferência cria dois lançamentos na mesma transação de banco com o mesmo `grupo_transferencia_id`.
- **RN-021** Editar/excluir uma perna edita/exclui as duas, com registro na trilha de auditoria (ADR-0008).
- **RN-022** Conta de origem ≠ conta de destino. Transferência não tem categoria e não entra em relatórios de receita/despesa.

## Cartão de crédito
- **RN-030** Compra feita **antes** do dia de fechamento entra na fatura atual; compra feita **depois** entra na próxima. Compra feita **no** dia do fechamento segue a configuração do cartão (`compra_no_dia_fechamento`): `PROXIMA` (padrão) → próxima fatura; `ATUAL` → fatura atual. *(Decidido em 2026-11-20.)*
- **RN-031** Se `dia_fechamento`/`dia_vencimento` não existem no mês (ex.: 31 em fevereiro), usar o último dia do mês.
- **RN-032** Vencimento: se `due_day > closing_day`, vence no mesmo mês do fechamento; senão, no mês seguinte.
- **RN-033** Total da fatura = Σ compras − Σ estornos/créditos da fatura.
- **RN-034** Limite disponível = limite − Σ(compras não pagas de todas as faturas abertas/fechadas, incluindo parcelas futuras).
- **RN-035** Pagamento de fatura = transação `PAGAMENTO_FATURA` saindo da conta escolhida. Pagamento ≥ total → `paid`; menor → `partial` (saldo restante permanece devido).
- **RN-036** Compra parcelada em N vezes: N transações, uma em cada fatura consecutiva a partir da fatura da data da compra, valores pela RN-003.
- **RN-037** Fatura fechada não aceita novas compras retroativas sem confirmação explícita. Compras e pagamentos de fatura **fechada ou paga** são imutáveis: correção só por estorno (crédito na fatura aberta) — ADR-0008.

## Parcelamento (fora do cartão)
- **RN-040** Parcelas mensais a partir da `primeira_data`; dia inexistente → último dia do mês (RN-031).
- **RN-041** Descrição recebe sufixo `(i/N)`.
- **RN-042** Excluir "este e próximos" remove parcelas `≥ i`; o grupo mantém as anteriores. Parcelas em fatura fechada/paga não são removidas (RN-037).

## Recorrência
- **RN-050** Ocorrências são materializadas como transações pendentes numa janela móvel de 12 meses (job diário, idempotente por `regra_recorrencia_id + data_ocorrencia`).
- **RN-051** Editar "este" altera só a ocorrência (e a desvincula do template). "Este e próximos" encerra a regra atual na data anterior e cria uma nova. "Todos" altera o template e as ocorrências **pendentes**; ocorrências pagas nunca são alteradas.
- **RN-052** Mensal no dia 31 → último dia nos meses curtos, voltando ao 31 quando existir.

## Orçamentos e metas
- **RN-060** Consumido do orçamento = Σ despesas (pagas e pendentes) da categoria **e suas subcategorias** no mês financeiro.
- **RN-061** Mês financeiro começa em `espacos.dia_inicio_mes` (padrão 1).
- **RN-062** Alertas em 80% e 100% (uma vez por limiar por mês).
- **RN-063** Progresso da meta = Σ aportes / alvo, limitado a 100% na exibição (valor real pode exceder).

## Categorias
- **RN-070** Máximo 2 níveis. Excluir categoria em uso exige escolher categoria de destino.
- **RN-071** Despesas só em categorias despesa; receitas só em receita.

## Datas e fuso
- **RN-080** Fuso do espaço (padrão `America/Sao_Paulo`) define "hoje" e o mês corrente. Datas de lançamento são `data` (sem hora) — nunca converter para UTC.

## Importação (Fase 3)
- **RN-090** Duplicado = mesmo `id_externo` (`FITID` no OFX, id da instituição no Open Finance) ou hash estável (conta + data + valor + descrição normalizada). Importar o mesmo arquivo duas vezes não muda nada. Casos parecidos mas não idênticos (data ±2 dias, descrição similar) são mostrados ao usuário para decidir.
- **RN-091** Cada importação é um lote com origem, arquivo, data e usuário; o lote inteiro pode ser desfeito enquanto não conciliado.

## Idempotência e concorrência
- **RN-100** Criar lançamento, transferência, parcelamento ou pagamento de fatura aceita `Idempotency-Key` (gerada pelo cliente por envio de formulário; header `Idempotency-Key` na API). Repetir com a mesma chave devolve o resultado original, sem novo efeito. Chave única por espaço, guardada por 24 h no mínimo.
- **RN-101** Mesma chave com conteúdo diferente → erro `CHAVE_IDEMPOTENCIA_REUTILIZADA` (422).
- **RN-102** Pagamento de fatura, compra no cartão e fechamento de fatura bloqueiam a linha da fatura/cartão (`SELECT ... FOR UPDATE`) para que operações simultâneas não deixem status ou limite errados.
- **RN-103** Edições concorrentes do mesmo lançamento: controle otimista por `versao` (`@Version`); a segunda gravação recebe `CONFLITO_CONCORRENCIA` (409) e recarrega.

## Edição e auditoria (ADR-0008)
- **RN-110** Lançamentos digitados pelo usuário podem ser editados e excluídos, pagos ou pendentes.
- **RN-111** São imutáveis (correção só por estorno ligado ao original): lançamentos importados/sincronizados já conciliados e lançamentos de fatura fechada ou paga. Tentativa de edição → `LANCAMENTO_IMUTAVEL` (422).
- **RN-112** Toda criação, edição e exclusão de lançamento grava, na mesma transação, um registro append-only em `auditoria_financeira` (quem, quando, origem, operação, antes e depois). O usuário pode ver o histórico de um lançamento.
