package br.com.organizaai.testes;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Restrição de classe exclusiva de teste: sempre inválida, para exercitar o erro global. */
@Documented
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = SemCombinacaoValida.Validador.class)
@interface SemCombinacaoValida {

    String message() default "Combinação de dados inválida.";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validador implements ConstraintValidator<SemCombinacaoValida, ValidacaoGlobalRequest> {
        @Override
        public boolean isValid(ValidacaoGlobalRequest valor, ConstraintValidatorContext contexto) {
            return false;
        }
    }
}
