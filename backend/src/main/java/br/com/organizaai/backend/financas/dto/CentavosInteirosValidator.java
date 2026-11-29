package br.com.organizaai.backend.financas.dto;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import tools.jackson.databind.JsonNode;

/**
 * Valida {@link CentavosInteiros}: o nó JSON precisa ser número inteiro, caber em {@code long} e respeitar o
 * teto de negócio do campo.
 *
 * <p>Um nó nulo (campo ausente) é deixado para o {@code @NotNull} do DTO; um {@code NullNode} explícito
 * ({@code "saldoInicialCentavos": null}) não é inteiro e é recusado. {@code 1234.56}, {@code 1234.0},
 * {@code "1234"} e {@code 9223372036854775808} reprovam; {@code 1234} e {@code -9223372036854775808} passam. Com
 * {@code positivo = true}, zero e negativo também reprovam (lançamento; o saldo inicial de conta usa o padrão,
 * que os aceita — RN-010). {@code maximo} fecha o topo do intervalo (o lançamento recusa acima de R$ 100 bi em
 * centavos; o padrão é o próprio {@code long}).</p>
 */
public class CentavosInteirosValidator implements ConstraintValidator<CentavosInteiros, JsonNode> {

    private boolean positivo;
    private long maximo;

    @Override
    public void initialize(CentavosInteiros anotacao) {
        this.positivo = anotacao != null && anotacao.positivo();
        this.maximo = anotacao == null ? Long.MAX_VALUE : anotacao.maximo();
    }

    @Override
    public boolean isValid(JsonNode valor, ConstraintValidatorContext contexto) {
        if (valor == null) {
            return true;
        }
        if (!valor.isIntegralNumber() || !valor.canConvertToLong()) {
            return false;
        }
        if (valor.longValue() > maximo) {
            return false;
        }
        return !positivo || valor.longValue() > 0;
    }
}
