package br.com.organizaai.backend.financas.model;

/**
 * Tipo de lançamento financeiro (RF-030, {@code MODELO-DE-DADOS.md}).
 *
 * <p>Nesta tarefa (F1-T03) só existem receita e despesa. Transferência (F1-T04), ajuste (F1-T07), pagamento de
 * fatura (F2-T03) e estorno (F3/F2) entram com as tarefas donas, por migration aditiva que amplia o CHECK de
 * {@code lancamentos.tipo}. O valor é sempre positivo; o tipo define a direção (RN-012).</p>
 */
public enum TipoLancamento {

    RECEITA,
    DESPESA
}
