package br.com.organizaai.backend.financas.dto;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Campo JSON de dinheiro em centavos: aceita somente um número <b>inteiro</b> que caiba em {@code long}.
 *
 * <p>O Jackson, por padrão, converte {@code 1234.56} em {@code 1234} num campo {@code Long} (truncando em
 * silêncio) e aceita {@code "1234"} como string. Num campo monetário isso permitiria duas representações do
 * mesmo valor e um hash de idempotência diferente para o mesmo formulário (RN-100). A constraint é aplicada sobre
 * o {@code JsonNode} bruto, antes da coerção, e rejeita decimal, string, {@code null} explícito e inteiro fora do
 * intervalo de {@code long} com 400 {@code DADOS_INVALIDOS} (ADR-0003).</p>
 *
 * <p>{@link #positivo()} restringe o valor a {@code > 0} (lançamento: o sinal vem do tipo, RN-012); o padrão
 * {@code false} mantém o saldo inicial de conta, que aceita negativo e zero (RN-010). {@link #maximo()} define o
 * teto de negócio do campo (o padrão é o próprio {@code long}: sem teto além do tipo).</p>
 */
@Documented
@Constraint(validatedBy = CentavosInteirosValidator.class)
@Target({ElementType.FIELD, ElementType.RECORD_COMPONENT, ElementType.PARAMETER, ElementType.ANNOTATION_TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface CentavosInteiros {

    String message() default "Informe o valor em centavos inteiros (sem casas decimais).";

    /** {@code true} exige valor positivo ({@code > 0}), como no lançamento de receita/despesa. */
    boolean positivo() default false;

    /**
     * Teto de negócio em centavos (inclusive). O padrão {@link Long#MAX_VALUE} não impõe teto além do próprio
     * {@code long}; o lançamento define o teto da tarefa (protege somas e a precisão dos clientes).
     */
    long maximo() default Long.MAX_VALUE;

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
