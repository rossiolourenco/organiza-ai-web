package br.com.organizaai.backend.financas.dto;

/**
 * Despesa do mês agrupada pela categoria <b>raiz</b> ({@code despesasPorCategoria[]}, RF-060, F1-T08).
 *
 * <p>{@code categoriaId}/{@code nome}/{@code cor} são da raiz; {@code centavos} soma a raiz e as filhas do
 * mês na moeda do resumo (RN-060/RN-070, centavos + moeda no topo do payload — ADR-0003). A soma das linhas
 * é igual a {@code despesasMesCentavos}. O DTO não expõe espaço/dono.</p>
 */
public record DespesaCategoriaResponse(

    Long categoriaId,
    String nome,
    String cor,
    long centavos
) {
}
