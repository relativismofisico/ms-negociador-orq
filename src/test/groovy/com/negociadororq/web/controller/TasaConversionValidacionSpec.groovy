package com.negociadororq.web.controller

import com.negociadororq.application.service.TasaConversionServiceImpl
import com.negociadororq.web.exception.GlobalExceptionHandler
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean
import spock.lang.Specification
import spock.lang.Unroll

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

/**
 * Fase 28d (decisión de John J-39): POST /tasas/conversion valida máximo 2 decimales en la ENTRADA (400 con el mismo
 * mensaje que el resto de la captura de tasas); la SALIDA sigue con 4 decimales y el rechazo técnico a partir del
 * 100 % mes anticipado (D-20, J-37) no cambia. Controlador real, servicio real y GlobalExceptionHandler real.
 */
class TasaConversionValidacionSpec extends Specification {

    MockMvc mvc

    def setup() {
        def validador = new LocalValidatorFactoryBean()
        validador.afterPropertiesSet()
        mvc = MockMvcBuilders.standaloneSetup(new TasaConversionController(new TasaConversionServiceImpl()))
                .setControllerAdvice(new GlobalExceptionHandler())
                .setValidator(validador)
                .build()
    }

    def convertir(String valor, String tipo) {
        mvc.perform(post("/tasas/conversion").contentType(MediaType.APPLICATION_JSON)
                .content("{\"valor\": ${valor}, \"tipoTasa\": \"${tipo}\"}"))
    }

    @Unroll
    def "entrada #valor (#tipo) con más de 2 decimales: 400 VALIDACION_FALLIDA con el mensaje en el campo valor"() {
        expect:
        convertir(valor, tipo)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath('$.codigo').value("VALIDACION_FALLIDA"))
                .andExpect(jsonPath('$.fieldErrors[0].field').value("valor"))
                .andExpect(jsonPath('$.fieldErrors[0].message').value("La tasa admite máximo 2 decimales"))

        where:
        valor     | tipo
        "2.105"   | "TASA_MES_VENCIDO"
        "28.3244" | "TASA_EFECTIVA_ANUAL"
        "99.9999" | "TASA_MES_ANTICIPADO"
    }

    def "entrada de 2 decimales: 200 y la salida sigue con 4 decimales (2,10 % MV = 28,3243 % EA = 2,0568 % MA)"() {
        expect:
        convertir("2.10", "TASA_MES_VENCIDO")
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.tasaEfectivaAnual').value(28.3243))
                .andExpect(jsonPath('$.tasaMesVencido').value(2.1))
                .andExpect(jsonPath('$.tasaMesAnticipado').value(2.0568))
    }

    def "ceros a la derecha: 2.100 cabe en 2 decimales y se acepta"() {
        expect:
        convertir("2.100", "TASA_MES_VENCIDO").andExpect(status().isOk())
    }

    def "D-20 sin cambios: 99,99 % MA es válida (MV 999.900 %) y 100 % MA se rechaza con 400"() {
        expect:
        convertir("99.99", "TASA_MES_ANTICIPADO")
                .andExpect(status().isOk())
                .andExpect(jsonPath('$.tasaMesVencido').value(999900.0))
        convertir("100", "TASA_MES_ANTICIPADO")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath('$.mensaje').value("Una tasa mes anticipado debe ser menor a 100%"))
    }
}
