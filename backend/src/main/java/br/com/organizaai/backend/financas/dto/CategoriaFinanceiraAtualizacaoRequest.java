package br.com.organizaai.backend.financas.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Atualização de categoria financeira ({@code PUT /api/financas/categorias/{id}}, F1-T02).
 *
 * <p>Substituição de nome, cor e ícone (RC-04). {@code natureza} e {@code categoriaPaiId} são opcionais e, se
 * enviados, precisam ser iguais aos atuais: a natureza é imutável (RN-071) e a relação pai/filha é definida na
 * criação (mover categoria entre níveis não está no escopo). {@code versao} é obrigatória (RN-103): é a versão
 * que o cliente leu e quer sobrescrever; divergência vira 409 {@code CONFLITO_CONCORRENCIA}.</p>
 */
public record CategoriaFinanceiraAtualizacaoRequest(

    @NotBlank(message = "Nome obrigatório.")
    @Size(max = 60, message = "Nome deve ter até 60 caracteres.")
    @Pattern(regexp = "^(?=.*[\\p{L}\\p{N}])[^\\p{Cntrl}\\p{Cf}\\p{Cs}\\p{Co}<>]*$",
        message = "Nome deve ter ao menos uma letra ou número e não pode conter caracteres invisíveis, de controle, '<' ou '>'.")
    String nome,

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
    String icone,

    @NotNull(message = "Versão obrigatória.")
    @Min(value = 0, message = "Versão inválida.")
    Integer versao
) {
}
