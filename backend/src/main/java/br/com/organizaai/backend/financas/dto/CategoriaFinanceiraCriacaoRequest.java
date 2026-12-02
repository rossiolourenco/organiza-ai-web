package br.com.organizaai.backend.financas.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Criação de categoria financeira ({@code POST /api/financas/categorias}, F1-T02).
 *
 * <p>DTO na borda: só os campos previstos (sem mass assignment) e validação declarativa; a entidade nunca é
 * recebida do cliente. {@code espacoId}/id do dono não existem aqui — vêm da sessão. O {@code tipo} é
 * {@code String} com padrão para o erro sair como {@code DADOS_INVALIDOS} com o campo; o serviço converte para
 * {@link br.com.organizaai.backend.financas.model.NaturezaCategoria}.</p>
 *
 * <p>{@code categoriaPaiId} ausente/nulo cria uma raiz; presente precisa ser uma raiz do mesmo espaço e da
 * mesma natureza (máximo dois níveis, RN-070/RN-071). O nome segue a RC-03 da F1-T01/D24: até 60, sem
 * caracteres de controle, invisíveis (formato/bidi, par substituto solto, uso privado) nem {@code <}/{@code >},
 * com ao menos uma letra ou número e normalização em NFC pelo serviço. O ícone é um slug minúsculo.</p>
 */
public record CategoriaFinanceiraCriacaoRequest(

    @NotBlank(message = "Nome obrigatório.")
    @Size(max = 60, message = "Nome deve ter até 60 caracteres.")
    @Pattern(regexp = "^(?=.*[\\p{L}\\p{N}])[^\\p{Cntrl}\\p{Cf}\\p{Cs}\\p{Co}<>]*$",
        message = "Nome deve ter ao menos uma letra ou número e não pode conter caracteres invisíveis, de controle, '<' ou '>'.")
    String nome,

    @NotBlank(message = "Natureza obrigatória.")
    @Pattern(regexp = "RECEITA|DESPESA",
        message = "Natureza inválida. Use RECEITA ou DESPESA.")
    String natureza,

    @Positive(message = "Categoria pai inválida.")
    Long categoriaPaiId,

    @Pattern(regexp = "^#[0-9A-Fa-f]{6}$", message = "Cor deve estar no formato #RRGGBB.")
    String cor,

    @Size(max = 40, message = "Ícone deve ter até 40 caracteres.")
    @Pattern(regexp = "^$|^[a-z0-9][a-z0-9-]{0,39}$",
        message = "Ícone deve usar apenas minúsculas, números e hífen, até 40 caracteres.")
    String icone
) {
}
