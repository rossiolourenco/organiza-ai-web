package br.com.organizaai.backend.financas.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * Atualização completa de conta financeira ({@code PUT /api/financas/contas/{id}}, F1-T01).
 *
 * <p>Substituição completa (RC-04): os mesmos campos da criação, sem {@code moeda} — a moeda da conta é a do
 * espaço e não muda até a Fase 4. {@code versao} é obrigatória (RN-103): é a versão que o cliente leu e quer
 * sobrescrever; divergência vira 409 {@code CONFLITO_CONCORRENCIA}.</p>
 */
public record ContaFinanceiraAtualizacaoRequest(

    @NotBlank(message = "Nome obrigatório.")
    @Size(max = 80, message = "Nome deve ter até 80 caracteres.")
    String nome,

    @NotBlank(message = "Tipo obrigatório.")
    @Pattern(regexp = "CORRENTE|POUPANCA|CARTEIRA|INVESTIMENTO|OUTRA",
        message = "Tipo inválido. Use CORRENTE, POUPANCA, CARTEIRA, INVESTIMENTO ou OUTRA.")
    String tipo,

    @NotNull(message = "Saldo inicial obrigatório.")
    Long saldoInicialCentavos,

    @NotNull(message = "Data do saldo inicial obrigatória.")
    LocalDate dataSaldoInicial,

    @Pattern(regexp = "^#[0-9A-Fa-f]{6}$", message = "Cor deve estar no formato #RRGGBB.")
    String cor,

    @Size(max = 40, message = "Ícone deve ter até 40 caracteres.")
    String icone,

    @NotNull(message = "Versão obrigatória.")
    @Min(value = 0, message = "Versão inválida.")
    Integer versao
) {
}
