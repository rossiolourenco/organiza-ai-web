package br.com.organizaai.backend.financas.model;

/**
 * Operações registradas em {@code auditoria_financeira} (ADR-0008, {@code V008}).
 *
 * <p>O nome do enum é o valor gravado em {@code operacao VARCHAR(10) CHECK IN (...)}. {@link #ESTORNAR} ainda
 * não é usado pela F1-T01; existe porque a coluna e o CHECK já o aceitam e o estorno (RN-111) é da Fase 1/3.</p>
 */
public enum OperacaoAuditoria {

    CRIAR,

    ALTERAR,

    EXCLUIR,

    ESTORNAR
}
