package br.com.organizaai.backend.financas.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * Criação de conta financeira ({@code POST /api/financas/contas}, F1-T01).
 *
 * <p>DTO na borda: só os campos previstos (sem mass assignment) e validação declarativa; a entidade nunca é
 * recebida do cliente. {@code espacoId}/id do dono não existem aqui — vêm da sessão. O {@code tipo} é
 * {@code String} com padrão para o erro sair como {@code DADOS_INVALIDOS} com o campo, em vez de um JSON
 * ilegível; o serviço converte para {@link br.com.organizaai.backend.financas.model.TipoConta}.</p>
 *
 * <p>{@code saldoInicialCentavos} aceita negativo (RN-010) e {@code moeda} é opcional: ausente assume a do
 * espaço; presente precisa ser igual (D4). {@code dataSaldoInicial} é {@code AAAA-MM-DD} (DATE, sem fuso).</p>
 */
public record ContaFinanceiraCriacaoRequest(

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

    @Pattern(regexp = "[A-Z]{3}",
        message = "Moeda deve ser um código ISO 4217 de três letras maiúsculas.")
    String moeda,

    @Pattern(regexp = "^#[0-9A-Fa-f]{6}$", message = "Cor deve estar no formato #RRGGBB.")
    String cor,

    @Size(max = 40, message = "Ícone deve ter até 40 caracteres.")
    String icone
) {
}
