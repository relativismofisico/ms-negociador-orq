package com.negociadororq.application.util

import spock.lang.Specification
import spock.lang.Unroll

/**
 * Fase 28d (P-16): casos de borde de PotenciaDecimal que la malla de caracterización no recorre (validación de la
 * entrada y semilla de Newton cuando el valor no cabe en un double).
 */
class PotenciaDecimalSpec extends Specification {

    @Unroll
    def "base #base no positiva: ArithmeticException"() {
        when:
        PotenciaDecimal.elevar(new BigDecimal(base), 1, 2)

        then:
        def e = thrown(ArithmeticException)
        e.message.contains("la base debe ser positiva")

        where:
        base << ["0", "-1.5"]
    }

    @Unroll
    def "exponente #numerador/#denominador inválido: ArithmeticException"() {
        when:
        PotenciaDecimal.elevar(BigDecimal.TEN, numerador, denominador)

        then:
        def e = thrown(ArithmeticException)
        e.message.contains("exponente inválido")

        where:
        numerador | denominador
        -1        | 1
        1         | 0
    }

    def "exponente 0: el resultado es exactamente 1"() {
        expect:
        PotenciaDecimal.elevar(new BigDecimal("1.0245"), 0, 30) == BigDecimal.ONE
    }

    @Unroll
    def "raíz de #x (no cabe en un double: la semilla sale de la magnitud decimal) = #esperado"() {
        expect:
        PotenciaDecimal.elevar(new BigDecimal(x), 1, 2).compareTo(new BigDecimal(esperado)) == 0

        where:
        x        | esperado
        "1E+400" | "1E+200"
        "1E-400" | "1E-200"
        "4E+600" | "2E+300"
    }

    def "potencia entera y raíz exactas en casos de control"() {
        expect:
        PotenciaDecimal.elevar(new BigDecimal("4"), 1, 2).compareTo(new BigDecimal("2")) == 0
        PotenciaDecimal.elevar(new BigDecimal("1.02"), 2, 1) == new BigDecimal("1.0404")
        PotenciaDecimal.factorCompuesto(new BigDecimal("2"), 30, 30).compareTo(new BigDecimal("0.02")) == 0
        PotenciaDecimal.fraccion(new BigDecimal("2.5")) == new BigDecimal("0.025")
    }
}
