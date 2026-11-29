package br.com.organizaai.testes;

import jakarta.validation.constraints.NotBlank;

/**
 * DTO de teste com restrição de classe: produz um erro global (sem campo), que o
 * {@code ErrosApi} deve mapear para {@code _global} no Problem Details (RC-06).
 */
@SemCombinacaoValida
public record ValidacaoGlobalRequest(
    @NotBlank String nome
) {
}
