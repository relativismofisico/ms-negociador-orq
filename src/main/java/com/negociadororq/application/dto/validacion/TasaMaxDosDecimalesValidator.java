package com.negociadororq.application.dto.validacion;

import java.math.BigDecimal;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

/**
 * Validador de {@link TasaMaxDosDecimales} (J-36): máximo 2 decimales significativos.
 */
public class TasaMaxDosDecimalesValidator implements ConstraintValidator<TasaMaxDosDecimales, BigDecimal> {

    /** Máximo de decimales de una tasa capturada (J-36). */
    public static final int MAX_DECIMALES = 2;

    @Override
    public boolean isValid(BigDecimal valor, ConstraintValidatorContext contexto) {
        return valor == null || valor.stripTrailingZeros().scale() <= MAX_DECIMALES;
    }
}
