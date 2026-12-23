package com.negociadororq.infrastructure.config

import org.springframework.boot.env.YamlPropertySourceLoader
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.core.env.MapPropertySource
import org.springframework.core.io.ClassPathResource
import spock.lang.Specification
import spock.lang.Unroll

/**
 * L-41 b (J-75): con los application*.yml reales del servicio, en qa y prod el arranque falla si
 * PROXIES_INTERNOS falta o está vacío; en DEV arranca con el valor por defecto (loopback).
 */
class ProxiesInternosObligatoriosSpec extends Specification {

    /** Entorno como lo arma Spring: application.yml y, encima, el del perfil; PROXIES_INTERNOS por encima de todo. */
    private static ApplicationContextRunner runner(String perfil, Map<String, Object> variables) {
        new ApplicationContextRunner()
                .withInitializer({ contexto ->
                    def fuentes = contexto.environment.propertySources
                    fuentes.addFirst(new MapPropertySource("variables", variables))
                    def cargador = new YamlPropertySourceLoader()
                    if (perfil != null) {
                        cargador.load("application-${perfil}.yml", new ClassPathResource("application-${perfil}.yml"))
                                .each { fuentes.addLast(it) }
                    }
                    cargador.load("application.yml", new ClassPathResource("application.yml")).each { fuentes.addLast(it) }
                })
                .withUserConfiguration(ProxiesInternosObligatoriosConfig)
    }

    @Unroll
    def "en #perfil, sin PROXIES_INTERNOS el servicio no arranca"() {
        expect:
        runner(perfil, [:]).run { contexto ->
            assert contexto.startupFailure != null
            assert rootCause(contexto.startupFailure).message.contains("PROXIES_INTERNOS es obligatorio")
        }

        where:
        perfil << ["qa", "prod"]
    }

    @Unroll
    def "en #perfil, con PROXIES_INTERNOS vacío o en blanco el servicio no arranca"() {
        expect:
        runner(perfil, [PROXIES_INTERNOS: valor]).run { contexto ->
            assert contexto.startupFailure != null
        }

        where:
        perfil | valor
        "qa"   | ""
        "qa"   | "   "
        "prod" | ""
    }

    @Unroll
    def "en #perfil, con PROXIES_INTERNOS definido arranca y la válvula usa ese valor"() {
        expect:
        runner(perfil, [PROXIES_INTERNOS: "10\\.20\\.\\d+\\.\\d+"]).run { contexto ->
            assert contexto.startupFailure == null
            assert contexto.environment.getProperty("server.tomcat.remoteip.internal-proxies") == "10\\.20\\.\\d+\\.\\d+"
        }

        where:
        perfil << ["qa", "prod"]
    }

    def "en DEV (sin perfil qa ni prod) arranca con el valor por defecto: solo el loopback"() {
        expect:
        runner("dev", [:]).run { contexto ->
            assert contexto.startupFailure == null
            assert contexto.environment.getProperty("server.tomcat.remoteip.internal-proxies") ==
                    "127\\.0\\.0\\.1|::1|0:0:0:0:0:0:0:1"
        }
    }

    private static Throwable rootCause(Throwable error) {
        def causa = error
        while (causa.cause != null && causa.cause != causa) {
            causa = causa.cause
        }
        causa
    }
}
