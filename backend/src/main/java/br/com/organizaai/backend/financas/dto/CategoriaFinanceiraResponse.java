package br.com.organizaai.backend.financas.dto;

import br.com.organizaai.backend.financas.model.CategoriaFinanceira;

import java.time.Instant;

/**
 * Categoria financeira na borda ({@code F1-T02}). DTO na borda: a entidade nunca é serializada.
 *
 * <p>{@code categoriaPaiId} nulo identifica uma raiz; a lista é plana e ordenada por natureza, raiz e nome (o
 * cliente agrupa). {@code natureza} é {@code RECEITA}/{@code DESPESA} e {@code versao} é a que o cliente deve
 * devolver no {@code PUT}. O espaço/dono não é exposto: é sempre o do usuário autenticado.</p>
 */
public record CategoriaFinanceiraResponse(

    Long id,
    String nome,
    String natureza,
    Long categoriaPaiId,
    String cor,
    String icone,
    boolean arquivada,
    Instant arquivadoEm,
    int versao,
    Instant criadoEm,
    Instant atualizadoEm
) {

    public static CategoriaFinanceiraResponse de(CategoriaFinanceira categoria) {
        return new CategoriaFinanceiraResponse(
            categoria.getId(),
            categoria.getNome(),
            categoria.getNatureza().name(),
            categoria.getCategoriaPaiId(),
            categoria.getCor(),
            categoria.getIcone(),
            categoria.arquivada(),
            categoria.getArquivadoEm(),
            categoria.getVersao() == null ? 0 : categoria.getVersao(),
            categoria.getCriadoEm(),
            categoria.getAtualizadoEm());
    }
}
