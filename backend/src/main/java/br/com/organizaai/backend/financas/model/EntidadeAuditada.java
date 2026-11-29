package br.com.organizaai.backend.financas.model;

/**
 * Entidades que aparecem em {@code auditoria_financeira.entidade} (ADR-0008, {@code entidade VARCHAR(30)}).
 *
 * <p>O nome do enum é o valor gravado. Novas entidades auditadas (lançamento, transferência, fatura, ...) entram
 * aqui junto do serviço que as escreve, na tarefa dona do recurso.</p>
 */
public enum EntidadeAuditada {

    /** Conta financeira (RF-010..013, F1-T01). */
    CONTA_FINANCEIRA,

    /** Categoria financeira de receita/despesa (RF-020..022, F1-T02). */
    CATEGORIA_FINANCEIRA,

    /** Lançamento de receita/despesa (RF-030/031/033, F1-T03). */
    LANCAMENTO_FINANCEIRO
}
