package br.com.organizaai.backend.financas.dto;

import java.util.List;

/**
 * Página da consulta de lançamentos (F1-T06, RF-032).
 *
 * <p>O item é o mesmo {@link LancamentoFinanceiroResponse} da F1-T03. {@code proximoCursor} é opaco e só existe
 * quando {@code temMais=true}; o cliente o devolve como veio, com os mesmos filtros. Não há {@code total}: a
 * página é calculada por {@code limite + 1} e o espaço/dono nunca é exposto.</p>
 */
public record LancamentosConsultaResponse(

    List<LancamentoFinanceiroResponse> itens,
    String proximoCursor,
    boolean temMais
) {
}
