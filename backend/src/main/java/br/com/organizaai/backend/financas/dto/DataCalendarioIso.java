package br.com.organizaai.backend.financas.dto;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Data civil dentro do contrato ISO de quatro dígitos: ano entre {@code 0001} e {@code 9999}.
 *
 * <p>O {@code LocalDate} do Jackson aceita anos fora desse intervalo ({@code +999999999-12-31} vira
 * {@code LocalDate.MAX}). O PostgreSQL recusa a data como {@code 22008} e o {@code ErrosApi} genérico transforma
 * a violação em 409, um erro de contrato enganoso. A constraint recusa na borda com 400
 * {@code DADOS_INVALIDOS} e o campo, antes de qualquer efeito. Data nula fica para o {@code @NotNull}.</p>
 */
@Documented
@Constraint(validatedBy = DataCalendarioIsoValidator.class)
@Target({ElementType.FIELD, ElementType.RECORD_COMPONENT, ElementType.PARAMETER, ElementType.ANNOTATION_TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface DataCalendarioIso {

    String message() default "Data deve estar entre 0001-01-01 e 9999-12-31.";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
