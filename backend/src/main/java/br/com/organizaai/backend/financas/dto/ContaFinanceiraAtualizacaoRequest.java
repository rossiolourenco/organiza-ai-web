package br.com.organizaai.backend.financas.dto;

import br.com.organizaai.backend.financas.dominio.LimiteCentavos;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import tools.jackson.databind.JsonNode;

import java.time.LocalDate;

/**
 * Atualização completa de conta financeira ({@code PUT /api/financas/contas/{id}}, F1-T01).
 *
 * <p>Substituição completa (RC-04): os mesmos campos da criação, incluindo {@code moeda} opcional — a moeda da
 * conta é a do espaço e não muda: enviá-la igual é aceito, divergente é 422 {@code MOEDA_INCOMPATIVEL} (D20).
 * {@code versao} é obrigatória (RN-103): é a versão que o cliente leu e quer sobrescrever; divergência vira 409
 * {@code CONFLITO_CONCORRENCIA}. {@code saldoInicialCentavos} segue a mesma regra de inteiro do POST
 * ({@link CentavosInteiros}), incluindo o teto seguro {@code [-(2^53 - 1), 2^53 - 1]} (DD-05); nome/ícone
 * mantêm as restrições de D19.</p>
 */
public record ContaFinanceiraAtualizacaoRequest(

    @NotBlank(message = "Nome obrigatório.")
    @Size(max = 80, message = "Nome deve ter até 80 caracteres.")
    @Pattern(regexp = "^(?=.*[\\p{L}\\p{N}])[^\\p{Cntrl}\\p{Cf}\\p{Cs}\\p{Co}<>]*$",
        message = "Nome deve ter ao menos uma letra ou número e não pode conter caracteres invisíveis, de controle, '<' ou '>'.")
    String nome,

    @NotBlank(message = "Tipo obrigatório.")
    @Pattern(regexp = "CORRENTE|POUPANCA|CARTEIRA|INVESTIMENTO|OUTRA",
        message = "Tipo inválido. Use CORRENTE, POUPANCA, CARTEIRA, INVESTIMENTO ou OUTRA.")
    String tipo,

    @NotNull(message = "Saldo inicial obrigatório.")
    @CentavosInteiros(message = LimiteCentavos.MENSAGEM_SALDO_INICIAL)
    JsonNode saldoInicialCentavos,

    @NotNull(message = "Data do saldo inicial obrigatória.")
    @DataCalendarioIso
    LocalDate dataSaldoInicial,

    @Pattern(regexp = "[A-Z]{3}",
        message = "Moeda deve ser um código ISO 4217 de três letras maiúsculas.")
    String moeda,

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
