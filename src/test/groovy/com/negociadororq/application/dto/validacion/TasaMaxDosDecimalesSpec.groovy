package com.negociadororq.application.dto.validacion

import com.negociadororq.application.dto.ActualizarCupoPropioRequestDto
import com.negociadororq.application.dto.RentabilidadMinimaRequestDto
import jakarta.validation.Validation
import jakarta.validation.Validator
import spock.lang.Shared
import spock.lang.Specification
import spock.lang.Unroll

/**
 * Fase 28d (decisión de John J-36): las tasas se capturan con máximo 2 decimales. Se valida el valor
 * (stripTrailingZeros), no la forma en que viene escrito; el signo y el cero los deciden las demás anotaciones.
 */
class TasaMaxDosDecimalesSpec extends Specification {

    @Shared
    Validator validator = Validation.buildDefaultValidatorFactory().validator

    TasaMaxDosDecimalesValidator regla = new TasaMaxDosDecimalesValidator()

    @Unroll
    def "#valor -> #valida (#caso)"() {
        expect:
        regla.isValid(valor == null ? null : new BigDecimal(valor), null) == valida

        where:
        valor      | valida | caso
        "2"        | true   | "entero"
        "1.5"      | true   | "1 decimal"
        "1.25"     | true   | "2 decimales"
        "1.255"    | false  | "3 decimales"
        "1.2345"   | false  | "4 decimales"
        "1.50"     | true   | "cero a la derecha"
        "1.500"    | true   | "1.500: el valor significativo cabe en 2 decimales"
        "1.2500"   | true   | "1.2500: cabe en 2 decimales"
        "1.2350"   | false  | "1.2350: el valor significativo tiene 3 decimales"
        "1.5E1"    | true   | "notación científica, 15"
        "1E+3"     | true   | "notación científica, 1000"
        "1.25E-1"  | false  | "notación científica, 0,125"
        "2.5E-2"   | false  | "notación científica, 0,025"
        "-1.25"    | true   | "negativo con 2 decimales: el signo lo decide @Positive"
        "-1.255"   | false  | "negativo con 3 decimales"
        "0"        | true   | "cero: lo decide @Positive o @PositiveOrZero"
        "0.000"    | true   | "cero con ceros a la derecha"
        null       | true   | "null: la obligatoriedad la da @NotNull"
    }

    @Unroll
    def "cupo propio: #campo con 3 decimales se rechaza con el mensaje; con 2 decimales pasa"() {
        given:
        def dto = ActualizarCupoPropioRequestDto.builder().cupoPropio(new BigDecimal("400000")).tasa(new BigDecimal("2.5"))
                .tipoDescuento("FIJO").vigenciaDescuento("TODO_EL_PLAZO").porcentajeReserva(BigDecimal.ZERO).build()

        when:
        dto."$campo" = new BigDecimal("1.255")

        then:
        validator.validate(dto).collect { [it.propertyPath.toString(), it.message] } == [[campo, "La tasa admite máximo 2 decimales"]]

        when:
        dto."$campo" = new BigDecimal("1.25")

        then:
        validator.validate(dto).isEmpty()

        where:
        campo << ["tasa", "porcentajeReserva", "tarifaPlena"]
    }

    def "rentabilidad mínima: el valor con 3 decimales se rechaza; con 2 pasa"() {
        expect:
        validator.validate(new RentabilidadMinimaRequestDto(true, new BigDecimal("12.555")))*.message ==
                ["La tasa admite máximo 2 decimales"]
        validator.validate(new RentabilidadMinimaRequestDto(true, new BigDecimal("12.55"))).isEmpty()
    }
}
