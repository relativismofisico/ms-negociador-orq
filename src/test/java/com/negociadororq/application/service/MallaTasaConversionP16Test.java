package com.negociadororq.application.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.negociadororq.application.dto.TasaConversionResponseDto;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/**
 * Fase 28d (P-16): malla de caracterización de TasaConversionServiceImpl. La referencia se capturó con el código en double
 * ANTES de cambiar la primitiva (src/test/resources/malla-p16/conversion-referencia.csv) y no se toca después. Los tres
 * resultados (EA, MV, MA a 4 decimales) deben quedar IDÉNTICOS con la potencia decimal.
 */
class MallaTasaConversionP16Test {

    static final Path REFERENCIA = Path.of("src/test/resources/malla-p16/conversion-referencia.csv");
    static final String[] TIPOS = {"TASA_EFECTIVA_ANUAL", "TASA_MES_VENCIDO", "TASA_MES_ANTICIPADO"};

    static List<String> generar() {
        TasaConversionServiceImpl servicio = new TasaConversionServiceImpl();
        List<String> filas = new ArrayList<>();
        filas.add("tipo;valor;ea;mv;ma");
        List<BigDecimal> valores = new ArrayList<>();
        for (int i = 0; i <= 3000; i++) {
            valores.add(new BigDecimal(i).movePointLeft(2));
        }
        for (String v : new String[] {"1.2345", "0.0001", "5.4321", "9.9999", "26.8242", "99.9999", "45.6789"}) {
            valores.add(new BigDecimal(v));
        }
        for (String tipo : TIPOS) {
            for (BigDecimal v : valores) {
                String res;
                try {
                    TasaConversionResponseDto r = servicio.convertir(v, tipo);
                    res = r.getTasaEfectivaAnual().toPlainString() + ";" + r.getTasaMesVencido().toPlainString() + ";"
                            + r.getTasaMesAnticipado().toPlainString();
                } catch (RuntimeException e) {
                    res = e.getClass().getSimpleName() + ";;";
                }
                filas.add(tipo + ";" + v.toPlainString() + ";" + res);
            }
        }
        return filas;
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "MALLA_P16_CAPTURAR", matches = "1")
    void captura_la_referencia_con_el_codigo_en_double() throws IOException {
        Files.createDirectories(REFERENCIA.getParent());
        Files.write(REFERENCIA, generar(), StandardCharsets.UTF_8);
    }
}
