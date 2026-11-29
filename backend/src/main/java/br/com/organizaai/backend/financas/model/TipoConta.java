package br.com.organizaai.backend.financas.model;

/**
 * Tipo de conta financeira do espaço (RF-010, {@code MODELO-DE-DADOS.md}).
 *
 * <p>O nome do enum é o valor gravado em {@code contas_financeiras.tipo} ({@code VARCHAR(20)} com CHECK). O
 * conjunto é fechado de propósito: o CHECK do banco e o DTO falam a mesma língua e um valor novo exige migration
 * (aditiva) e decisão de produto.</p>
 */
public enum TipoConta {

    /** Conta corrente bancária. */
    CORRENTE,

    /** Poupança. */
    POUPANCA,

    /** Dinheiro em espécie (carteira). */
    CARTEIRA,

    /** Investimento (corretora, CDB, Tesouro, ...). */
    INVESTIMENTO,

    /** Outros tipos não cobertos acima. */
    OUTRA
}
