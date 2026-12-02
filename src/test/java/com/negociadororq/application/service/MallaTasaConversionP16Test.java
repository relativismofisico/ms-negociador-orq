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

    /**
     * Diferencia aceptada por John (J-33, 2026-11-29): 99,9999 % mes anticipado. El double perdía precisión (MV
     * 99.999.899,9971 %); el valor exacto es 0,999999 / 0,000001 = 999.999, es decir, MV 99.999.900,0000 %. La EA es
     * astronómica en los dos casos. Formato: referencia -> actual.
     */
    static final List<String> DIFERENCIAS_ESPERADAS = List.of("TASA_MES_ANTICIPADO;99.9999;"
            + "99999999965493240000000000000000000000000000000000000000000000000000000000.0000;99999899.9971;99.9999 -> "
            + "TASA_MES_ANTICIPADO;99.9999;"
            + "100000000000000000000000000000000000000000000000000000000000000000000000000.0000;99999900.0000;99.9999");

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
    void la_potencia_decimal_reproduce_la_malla_de_conversion() throws IOException {
        List<String> referencia = Files.readAllLines(REFERENCIA, StandardCharsets.UTF_8);
        List<String> actual = generar();
        List<String> diferencias = new ArrayList<>();
        for (int i = 0; i < referencia.size(); i++) {
            if (!referencia.get(i).equals(actual.get(i))) {
                diferencias.add(referencia.get(i) + " -> " + actual.get(i));
            }
        }
        Files.createDirectories(Path.of("build/malla-p16"));
        Files.write(Path.of("build/malla-p16/conversion-diferencias.txt"), diferencias, StandardCharsets.UTF_8);
        assertThat(actual).hasSameSizeAs(referencia);
        assertThat(diferencias).as("conversiones distintas de la referencia (build/malla-p16/conversion-diferencias.txt)")
                .isEqualTo(DIFERENCIAS_ESPERADAS);
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "MALLA_P16_CAPTURAR", matches = "1")
    void captura_la_referencia_con_el_codigo_en_double() throws IOException {
        Path carpeta = REFERENCIA.toAbsolutePath().getParent();
        if (carpeta != null) {
            Files.createDirectories(carpeta);
        }
        Files.write(REFERENCIA, generar(), StandardCharsets.UTF_8);
    }
}
