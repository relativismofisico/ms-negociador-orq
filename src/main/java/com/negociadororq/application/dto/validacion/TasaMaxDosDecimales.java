package com.negociadororq.application.dto.validacion;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

/**
 * Fase 28d (decisión de John J-36): una tasa se captura con máximo 2 decimales. La base sigue en DECIMAL(10,4) (P-14):
 * esta validación va SOLO en los DTO de entrada, así que una tasa ya guardada con 3 o 4 decimales se sigue leyendo.
 *
 * <p>Regla: se valida el valor, no cómo viene escrito ({@code stripTrailingZeros().scale() <= 2}): 1.5, 1.50 y 1.500
 * se aceptan; 1.505 y 1.2345 no; 1.5E1 sí y 1.25E-1 no. {@code null}, el signo y el cero los deciden las demás
 * anotaciones del campo ({@code @NotNull}, {@code @Positive}, los rangos).</p>
 */
@Documented
@Constraint(validatedBy = TasaMaxDosDecimalesValidator.class)
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.RECORD_COMPONENT})
@Retention(RetentionPolicy.RUNTIME)
public @interface TasaMaxDosDecimales {

    /**
     * Mensaje del 400.
     *
     * @return el mensaje
     */
    String message() default "La tasa admite máximo 2 decimales";

    /**
     * Grupos de validación.
     *
     * @return los grupos
     */
    Class<?>[] groups() default {};

    /**
     * Carga útil de la validación.
     *
     * @return la carga útil
     */
    Class<? extends Payload>[] payload() default {};
}
