package com.negociadororq.application.util;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;

/**
 * Fase 28d (P-16): potencia decimal exacta para las tasas de la liquidación, sin double en el resultado.
 *
 * <p>Todos los exponentes de la liquidación son racionales de denominador pequeño: (1 + f)^(días/30), (1 + f)^(1/12) y
 * (1 + r)^(365/días). Por eso {@code x^(p/q)} se calcula como la raíz q-ésima de la potencia entera {@code x^p}:
 * la potencia entera es exacta con {@link BigDecimal#pow(int, MathContext)} y la raíz se obtiene por Newton
 * ({@code r ← ((q − 1)·r + x^p / r^(q − 1)) / q}), con 50 dígitos internos. El resultado se redondea a
 * {@link MathContext#DECIMAL128} (34 dígitos). El error frente al valor exacto queda por debajo de 1e-30.</p>
 *
 * <p>El valor inicial de Newton sale de un {@code double} (o de la magnitud decimal, si no cabe en un double). Solo es
 * la semilla: el resultado lo fija la convergencia de Newton a 50 dígitos, no el double. Ver
 * {@code fase28d/diseno_potencia_decimal_P16.md}; misma clase que en ms-liquidador-neg, para que la tasa mostrada coincida con la liquidada.</p>
 */
public final class PotenciaDecimal {

    /** Precisión del resultado: 34 dígitos. */
    public static final MathContext RESULTADO = MathContext.DECIMAL128;

    private static final MathContext INTERNO = new MathContext(50, RoundingMode.HALF_EVEN);
    private static final BigDecimal TOLERANCIA = new BigDecimal("1E-48");
    private static final int MAX_ITERACIONES = 200;

    private PotenciaDecimal() { }

    /**
     * {@code base^(numerador/denominador)}, redondeado a 34 dígitos.
     *
     * @param base        base positiva
     * @param numerador   exponente: numerador (≥ 0)
     * @param denominador exponente: denominador (≥ 1)
     * @return la potencia
     */
    public static BigDecimal elevar(BigDecimal base, long numerador, long denominador) {
        if (base.signum() <= 0) {
            throw new ArithmeticException("PotenciaDecimal: la base debe ser positiva");
        }
        if (numerador < 0 || denominador < 1) {
            throw new ArithmeticException("PotenciaDecimal: exponente inválido " + numerador + "/" + denominador);
        }
        if (numerador == 0) {
            return BigDecimal.ONE;
        }
        BigDecimal potencia = base.pow(Math.toIntExact(numerador), INTERNO);
        return raiz(potencia, denominador).round(RESULTADO);
    }

    /**
     * Factor compuesto de una tasa en porcentaje: {@code (1 + tasa/100)^(dias/base) − 1}, a 34 dígitos.
     *
     * @param tasaPorcentaje tasa en porcentaje (p. ej. 2.5 para 2,5 %)
     * @param dias           numerador del exponente
     * @param base           denominador del exponente
     * @return el factor
     */
    public static BigDecimal factorCompuesto(BigDecimal tasaPorcentaje, long dias, long base) {
        BigDecimal unoMasFraccion = BigDecimal.ONE.add(fraccion(tasaPorcentaje));
        return elevar(unoMasFraccion, dias, base).subtract(BigDecimal.ONE, RESULTADO);
    }

    /**
     * Porcentaje a fracción (exacto: corre la coma dos lugares).
     *
     * @param porcentaje valor en porcentaje
     * @return la fracción
     */
    public static BigDecimal fraccion(BigDecimal porcentaje) {
        return porcentaje.movePointLeft(2);
    }

    private static BigDecimal raiz(BigDecimal x, long q) {
        if (q == 1) {
            return x;
        }
        BigDecimal qBd = BigDecimal.valueOf(q);
        BigDecimal qMenosUno = BigDecimal.valueOf(q - 1);
        int qMenosUnoInt = Math.toIntExact(q - 1);
        BigDecimal r = semilla(x, q);
        for (int i = 0; i < MAX_ITERACIONES; i++) {
            BigDecimal siguiente = qMenosUno.multiply(r, INTERNO)
                    .add(x.divide(r.pow(qMenosUnoInt, INTERNO), INTERNO), INTERNO)
                    .divide(qBd, INTERNO);
            BigDecimal cambio = siguiente.subtract(r, INTERNO).abs();
            r = siguiente;
            if (cambio.compareTo(TOLERANCIA.multiply(r.abs(), INTERNO)) <= 0) {
                return r;
            }
        }
        throw new ArithmeticException("PotenciaDecimal: la raíz no convergió en " + MAX_ITERACIONES + " iteraciones");
    }

    /** Valor inicial de Newton: la raíz en double si cabe; si no, por la magnitud decimal de x. */
    private static BigDecimal semilla(BigDecimal x, long q) {
        double d = x.doubleValue();
        if (!Double.isInfinite(d) && d > 0) {
            return new BigDecimal(Math.pow(d, 1.0 / q), INTERNO);
        }
        int exponente10 = x.precision() - x.scale() - 1;
        return BigDecimal.ONE.scaleByPowerOfTen((int) (exponente10 / q));
    }
}
