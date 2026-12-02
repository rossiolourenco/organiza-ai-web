package br.com.organizaai.backend.financas.dto;

import br.com.organizaai.backend.financas.dominio.LimiteValorLancamento;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;

/**
 * Atualização completa de um ajuste de saldo ({@code PUT /api/financas/ajustes/{id}}, RF-014, F1-T07).
 *
 * <p>Substituição completa (RC-06): direção, valor, data, {@code pagoEm}, conta, descrição e observação —
 * {@code pagoEm} nulo volta o ajuste para pendente. {@code versao} é obrigatória (RN-103): divergência vira 409
 * {@code CONFLITO_CONCORRENCIA}. Sem categoria (RF-014.2). {@code moeda} é opcional e, se enviada, precisa ser
 * igual à da conta (422 {@code MOEDA_INCOMPATIVEL}). As regras de texto/valor/data são as mesmas da criação.</p>
 */
public record AjusteSaldoAtualizacaoRequest(

    @NotBlank(message = "Direção obrigatória.")
    @Pattern(regexp = "POSITIVO|NEGATIVO", message = "Direção inválida. Use POSITIVO ou NEGATIVO.")
    String direcao,

    @NotNull(message = "Valor obrigatório.")
    @CentavosInteiros(positivo = true, maximo = LimiteValorLancamento.TETO_CENTAVOS,
        message = "Informe o valor em centavos inteiros, maior que zero e até R$ 100.000.000.000,00.")
    JsonNode valorCentavos,

    @NotNull(message = "Data obrigatória.")
    @DataCalendarioIso
    LocalDate data,

    @DataCalendarioIso
    LocalDate pagoEm,

    @NotNull(message = "Conta obrigatória.")
    @Positive(message = "Conta inválida.")
    Long contaId,

    @NotBlank(message = "Descrição obrigatória.")
    @Size(max = 200, message = "Descrição deve ter até 200 caracteres.")
    @Pattern(regexp = "^(?=.*[\\p{L}\\p{N}])[^\\p{Cntrl}\\p{Cf}\\p{Cs}\\p{Co}<>]*$",
        message = "Descrição deve ter ao menos uma letra ou número e não pode conter caracteres invisíveis, de controle, '<' ou '>'.")
    String descricao,

    @Size(max = 2000, message = "Observação deve ter até 2000 caracteres.")
    @Pattern(regexp = "^[^\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\x7F-\\x9F\\p{Cf}\\p{Cs}\\p{Co}<>]*$",
        message = "Observação não pode conter caracteres de controle, invisíveis, '<' ou '>'.")
    String observacao,

    @Pattern(regexp = "[A-Z]{3}",
        message = "Moeda deve ser um código ISO 4217 de três letras maiúsculas.")
    String moeda,

    @NotNull(message = "Versão obrigatória.")
    @Min(value = 0, message = "Versão inválida.")
    Integer versao
) {
}
