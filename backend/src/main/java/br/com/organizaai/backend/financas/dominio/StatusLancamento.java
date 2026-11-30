package br.com.organizaai.backend.financas.dominio;

/**
 * Filtro de status da lista de lançamentos (F1-T06, RF-032).
 *
 * <p>O status não é uma coluna: {@code PAGO} = {@code pago_em} preenchido e {@code PENDENTE} = nulo (RF-031). O
 * enum existe só para o filtro da consulta; o lançamento continua guardando a data de pagamento.</p>
 */
public enum StatusLancamento {

    PAGO,
    PENDENTE
}
