package br.com.organizaai.backend.financas.dto;

/**
 * Resultado de uma ação em lote (F1-T06, RF-033).
 *
 * <p>{@code afetados} é a quantidade de lançamentos da seleção processada. A resposta não devolve os itens: o
 * cliente recarrega a consulta para ver as versões e o estado atuais.</p>
 */
public record AcaoLoteLancamentoResponse(int afetados) {
}
