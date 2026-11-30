package br.com.organizaai.backend.financas.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;

/**
 * Item de uma ação em lote (F1-T06, RF-033).
 *
 * <p>Cada item carrega a {@code versao} lida na consulta (RN-103): a versão vencida recusa a operação inteira
 * com 409, sem aplicação parcial. O id precisa ser positivo e a versão não pode ser negativa.</p>
 */
public record ItemAcaoLoteRequest(

    @NotNull(message = "Lançamento obrigatório.")
    @Positive(message = "Lançamento inválido.")
    Long id,

    @NotNull(message = "Versão obrigatória.")
    @PositiveOrZero(message = "Versão inválida.")
    Integer versao
) {
}
