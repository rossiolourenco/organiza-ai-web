package br.com.organizaai.backend.financas.dto;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

import java.time.LocalDate;

/**
 * Valida {@link DataCalendarioIso}: o ano precisa caber no contrato ISO de quatro dígitos (0001–9999).
 *
 * <p>{@code 0001-01-01} e {@code 9999-12-31} passam; {@code +999999999-12-31} (equivalente a
 * {@code LocalDate.MAX}) e anos negativos/zero reprovam. A faixa é a mesma que o PostgreSQL e os clientes
 * esperam de uma data civil {@code AAAA-MM-DD}.</p>
 */
public class DataCalendarioIsoValidator implements ConstraintValidator<DataCalendarioIso, LocalDate> {

    @Override
    public boolean isValid(LocalDate valor, ConstraintValidatorContext contexto) {
        return valor == null || (valor.getYear() >= 1 && valor.getYear() <= 9999);
    }
}
