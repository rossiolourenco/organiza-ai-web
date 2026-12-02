package br.com.organizaai.backend.financas.dto;

import br.com.organizaai.backend.financas.dominio.LimiteCentavos;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import tools.jackson.databind.JsonNode;

/**
 * Valida {@link CentavosInteiros}: o nó JSON precisa ser número inteiro, caber em {@code long} e respeitar o
 * intervalo de negócio do campo.
 *
 * <p>Um nó nulo (campo ausente) é deixado para o {@code @NotNull} do DTO; um {@code NullNode} explícito
 * ({@code "saldoInicialCentavos": null}) não é inteiro e é recusado. {@code 1234.56}, {@code 1234.0},
 * {@code "1234"} e {@code 9223372036854775808} reprovam; {@code 1234} passa. O intervalo é
 * {@code [minimo, maximo]}, com o padrão seguro dos clientes {@code [-(2^53 - 1), 2^53 - 1]}
 * ({@link LimiteCentavos#TETO_SEGURO}, DD-05); {@code maximo} menor fecha o topo (o lançamento recusa acima de
 * R$ 100 bi em centavos). Com {@code positivo = true}, zero e negativo também reprovam (lançamento; o saldo
 * inicial de conta usa o padrão, que os aceita — RN-010).</p>
 */
public class CentavosInteirosValidator implements ConstraintValidator<CentavosInteiros, JsonNode> {

    private boolean positivo;
    private long minimo;
    private long maximo;

    @Override
    public void initialize(CentavosInteiros anotacao) {
        this.positivo = anotacao != null && anotacao.positivo();
        this.minimo = anotacao == null ? -LimiteCentavos.TETO_SEGURO : anotacao.minimo();
        this.maximo = anotacao == null ? LimiteCentavos.TETO_SEGURO : anotacao.maximo();
    }

    @Override
    public boolean isValid(JsonNode valor, ConstraintValidatorContext contexto) {
        if (valor == null) {
            return true;
        }
        if (!valor.isIntegralNumber() || !valor.canConvertToLong()) {
            return false;
        }
        long centavos = valor.longValue();
        if (centavos < minimo || centavos > maximo) {
            return false;
        }
        return !positivo || centavos > 0;
    }
}
