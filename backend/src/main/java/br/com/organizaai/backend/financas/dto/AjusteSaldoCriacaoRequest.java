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
 * Criação de ajuste de saldo ({@code POST /api/financas/ajustes}, RF-014, F1-T07).
 *
 * <p>DTO na borda: só os campos previstos (sem mass assignment); a entidade nunca é recebida do cliente.
 * {@code espacoId}/id do dono não existem aqui — vêm da sessão. {@code direcao} é {@code String} com padrão para o
 * erro sair como {@code DADOS_INVALIDOS} com o campo; o serviço converte para
 * {@link br.com.organizaai.backend.financas.model.DirecaoAjuste} ({@code POSITIVO}/{@code NEGATIVO}).</p>
 *
 * <p>{@code valorCentavos} é a magnitude em centavos inteiros ({@code > 0}, até
 * {@link LimiteValorLancamento#TETO_CENTAVOS}), validada por {@link CentavosInteiros#positivo()}; o sinal vem da
 * direção (RN-012), nunca de um valor negativo. {@code data}/{@code pagoEm} são {@code AAAA-MM-DD} no ano
 * 0001–9999; {@code pagoEm} ausente/nulo = pendente. {@code contaId} é obrigatória (sem categoria — RF-014.2);
 * {@code descricao}/{@code observacao}/{@code moeda} seguem a mesma defesa do lançamento (F1-T03).</p>
 */
public record AjusteSaldoCriacaoRequest(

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
    String moeda
) {
}
