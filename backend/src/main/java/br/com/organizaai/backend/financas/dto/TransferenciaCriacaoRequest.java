package br.com.organizaai.backend.financas.dto;

import br.com.organizaai.backend.financas.dominio.LimiteValorLancamento;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;

/**
 * Criação de transferência entre contas ({@code POST /api/financas/transferencias}, F1-T04, RN-020..022/RN-100).
 *
 * <p>DTO na borda: só os campos previstos (sem mass assignment); id de espaço, grupo e categoria nunca vêm do
 * cliente. As duas pernas nascem do mesmo corpo e o servidor gera o {@code grupoId}. {@code valorCentavos} é
 * inteiro JSON positivo até o teto (ADR-0003, {@link LimiteValorLancamento}); {@code data}/{@code pagoEm} são
 * {@code AAAA-MM-DD} no ano 0001–9999 e {@code pagoEm} ausente/nulo = pendente (D75). {@code moeda} é opcional: se
 * enviada, precisa ser a da conta (RN-005). A descrição segue a defesa de texto do lançamento (NFC no serviço, sem
 * controle/invisíveis/`<`/`>`, ao menos uma letra/número, até 200).</p>
 */
public record TransferenciaCriacaoRequest(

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
    String descricao
) {
}
