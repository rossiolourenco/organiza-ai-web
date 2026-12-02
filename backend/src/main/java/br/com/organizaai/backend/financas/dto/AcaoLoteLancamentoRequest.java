package br.com.organizaai.backend.financas.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;

/**
 * Ação em lote sobre lançamentos (F1-T06, RF-033).
 *
 * <p>{@code acao} é uma das quatro operações do contrato; {@code pagoEm} é obrigatório em {@code MARCAR_PAGO} e
 * {@code categoriaId} em {@code MUDAR_CATEGORIA} (o serviço valida a presença com o campo no Problem Details).
 * {@code itens} tem 1..100 elementos, sem ids repetidos (o serviço recusa a repetição) e sem elemento nulo (o
 * {@code @NotNull} do tipo do elemento vira {@code errors[itens[i]]}). Erros de bean validation saem como 400
 * {@code DADOS_INVALIDOS}; regras de campo do serviço saem como 400 {@code VALOR_INVALIDO}. A operação é atômica:
 * qualquer item inválido/vencido/inexistente desfaz tudo. Não há {@code Idempotency-Key} — a versão por item é a
 * barreira contra reaplicação (D189).</p>
 */
public record AcaoLoteLancamentoRequest(

    @NotNull(message = "Ação obrigatória.")
    @Pattern(regexp = "MARCAR_PAGO|MARCAR_PENDENTE|MUDAR_CATEGORIA|EXCLUIR",
        message = "Ação inválida. Use MARCAR_PAGO, MARCAR_PENDENTE, MUDAR_CATEGORIA ou EXCLUIR.")
    String acao,

    @DataCalendarioIso
    LocalDate pagoEm,

    @Positive(message = "Categoria inválida.")
    Long categoriaId,

    @NotEmpty(message = "Informe ao menos um lançamento.")
    @Size(max = 100, message = "Uma ação em lote aceita no máximo 100 lançamentos.")
    List<@NotNull(message = "Lançamento obrigatório.") @Valid ItemAcaoLoteRequest> itens
) {
}
