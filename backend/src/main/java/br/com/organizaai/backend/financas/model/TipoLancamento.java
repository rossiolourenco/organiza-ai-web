package br.com.organizaai.backend.financas.model;

/**
 * Tipo de lançamento financeiro (RF-030, {@code MODELO-DE-DADOS.md}).
 *
 * <p>Receita/despesa entraram na F1-T03; transferência na F1-T04 ({@code V012}, duas pernas com o mesmo grupo e
 * direção própria); ajuste na F1-T07 ({@code V013}, uma linha com {@code direcao_ajuste}). Pagamento de fatura
 * (F2-T03) e estorno (F3/F2) entram com as tarefas donas, por migration aditiva que amplia o CHECK de
 * {@code lancamentos.tipo}. O valor é sempre positivo; o tipo (e a direção da transferência/ajuste) define o sinal
 * (RN-012).</p>
 */
public enum TipoLancamento {

    RECEITA,
    DESPESA,
    TRANSFERENCIA,
    AJUSTE
}
