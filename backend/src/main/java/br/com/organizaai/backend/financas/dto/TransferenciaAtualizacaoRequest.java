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
 * Atualização completa de uma transferência ({@code PUT /api/financas/transferencias/{grupoId}}, F1-T04).
 *
 * <p>Substituição completa (RC-06) das duas pernas: contas, valor, moeda, data, {@code pagoEm} (nulo = pendente) e
 * descrição. {@code versao} é obrigatória (RN-103): é a versão das duas pernas que o cliente leu; divergência vira
 * 409 {@code CONFLITO_CONCORRENCIA}. {@code moeda} opcional, se enviada precisa ser a da conta (422
 * {@code MOEDA_INCOMPATIVEL}). As regras de texto/valor/data são as mesmas da criação.</p>
 */
public record TransferenciaAtualizacaoRequest(

    @NotNull(message = "Conta de origem obrigatória.")
    @Positive(message = "Conta de origem inválida.")
    Long contaOrigemId,

    @NotNull(message = "Conta de destino obrigatória.")
    @Positive(message = "Conta de destino inválida.")
    Long contaDestinoId,

    @NotNull(message = "Valor obrigatório.")
    @CentavosInteiros(positivo = true, maximo = LimiteValorLancamento.TETO_CENTAVOS,
        message = "Informe o valor em centavos inteiros, maior que zero e até R$ 100.000.000.000,00.")
    JsonNode valorCentavos,

    @Pattern(regexp = "[A-Z]{3}",
        message = "Moeda deve ser um código ISO 4217 de três letras maiúsculas.")
    String moeda,

    @NotNull(message = "Data obrigatória.")
    @DataCalendarioIso
    LocalDate data,

    @DataCalendarioIso
    LocalDate pagoEm,

    @NotBlank(message = "Descrição obrigatória.")
    @Size(max = 200, message = "Descrição deve ter até 200 caracteres.")
    @Pattern(regexp = "^(?=.*[\\p{L}\\p{N}])[^\\p{Cntrl}\\p{Cf}\\p{Cs}\\p{Co}<>]*$",
        message = "Descrição deve ter ao menos uma letra ou número e não pode conter caracteres invisíveis, de controle, '<' ou '>'.")
    String descricao,

    @NotNull(message = "Versão obrigatória.")
    @Min(value = 0, message = "Versão inválida.")
    Integer versao
) {
}
