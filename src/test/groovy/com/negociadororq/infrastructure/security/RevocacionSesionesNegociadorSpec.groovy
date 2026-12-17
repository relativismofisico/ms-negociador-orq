package com.negociadororq.infrastructure.security

import com.factoring.commons.redis.CortocircuitoRedis
import com.factoring.commons.revocacion.ResultadoRevocacion
import com.factoring.commons.revocacion.RevocacionConstantes
import com.factoring.commons.revocacion.RevocacionSesionFilter
import com.factoring.commons.revocacion.RevocacionSesiones
import com.fasterxml.jackson.databind.ObjectMapper
import jakarta.servlet.FilterChain
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.core.ValueOperations
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken
import spock.lang.Specification

import java.nio.charset.StandardCharsets
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * S-12 en negociador: DatosSesionJwtFilter deja iat y uid del JWT validado; RevocacionSesionFilter (commons) corta con
 * 401 SESION_REVOCADA y el cuerpo de este servicio (codigo/mensaje) más code/message del contrato común.
 */
class RevocacionSesionesNegociadorSpec extends Specification {

    static final long IAT = 1_800_000_000L
    ValueOperations<String, String> valores = Mock()
    StringRedisTemplate redis = Stub() { opsForValue() >> valores }
    RevocacionSesiones revocacion = new RevocacionSesiones(redis, new CortocircuitoRedis("prueba"), null,
            Duration.ofHours(25), Clock.systemUTC())
    ObjectMapper mapper = new ObjectMapper().findAndRegisterModules()
    def exportador = new DatosSesionJwtFilter()
    def corte = new RevocacionSesionFilter(revocacion, new RevocacionErrorWriter(mapper, null))

    def cleanup() {
        SecurityContextHolder.clearContext()
    }

    static Jwt jwt(Map claims, Instant iat = Instant.ofEpochSecond(IAT)) {
        def b = Jwt.withTokenValue("t").header("alg", "HS384").claim("sub", "u").claims { it.putAll(claims) }
        if (iat != null) {
            b.issuedAt(iat)
        }
        b.build()
    }

    /** Pasa la petición por los dos filtros, en el orden de SecurityConfig; devuelve si llegó al controlador. */
    boolean cadena(MockHttpServletRequest request, MockHttpServletResponse response) {
        boolean llego = false
        FilterChain fin = { req, res -> llego = true } as FilterChain
        exportador.doFilter(request, response, { req, res -> corte.doFilter(req, res, fin) } as FilterChain)
        llego
    }

    def "token #caso -> #esperado"() {
        given:
        SecurityContextHolder.context.authentication = new JwtAuthenticationToken(jwt(claims))
        valores.get(RevocacionConstantes.claveCorte(42L)) >> corteMs
        def request = new MockHttpServletRequest(metodo, "/negociaciones")
        def response = new MockHttpServletResponse()

        when:
        def llego = cadena(request, response)

        then:
        llego == pasa
        if (!pasa) {
            assert response.status == 401
            def cuerpo = mapper.readValue(response.getContentAsString(StandardCharsets.UTF_8), Map)
            assert cuerpo.code == "SESION_REVOCADA"
            assert cuerpo.codigo == "SESION_REVOCADA"
            assert cuerpo.message == RevocacionErrorWriter.MENSAJE_SESION_REVOCADA
            assert cuerpo.mensaje == RevocacionErrorWriter.MENSAJE_SESION_REVOCADA
            assert cuerpo.path == "/negociaciones"
        }

        where:
        caso                                   | claims     | corteMs                    | metodo | pasa
        "cortado (iat en el segundo del corte)" | [uid: 42]  | String.valueOf(IAT * 1000) | "GET"  | false
        "cortado (iat antes del corte)"        | [uid: 42]  | String.valueOf(IAT * 1000 + 5000) | "POST" | false
        "posterior al corte"                   | [uid: 42]  | String.valueOf(IAT * 1000 - 1000) | "POST" | true
        "sin corte"                            | [uid: 42]  | null                       | "GET"  | true
        "sin uid (J-18)"                       | [:]        | null                       | "GET"  | false
        esperado = pasa ? "pasa" : "401 SESION_REVOCADA"
    }

    def "cuenta de servicio (Basic) o petición anónima: sin atributos, el filtro no la toca"() {
        given:
        SecurityContextHolder.context.authentication = autenticacion
        def request = new MockHttpServletRequest("POST", "/negociaciones")

        when:
        def llego = cadena(request, new MockHttpServletResponse())

        then:
        llego
        request.getAttribute(RevocacionConstantes.ATRIBUTO_IAT) == null
        0 * valores._

        where:
        autenticacion << [new UsernamePasswordAuthenticationToken("ms-liquidador-neg", null, []), null]
    }

    def "exportar: iat en segundos y uid Long; uid no numérico se ignora; sin iat no deja iat"() {
        given:
        def request = new MockHttpServletRequest()

        when:
        DatosSesionJwtFilter.exportar(request, jwt(claims, iat))

        then:
        request.getAttribute(RevocacionConstantes.ATRIBUTO_IAT) == iatEsperado
        request.getAttribute(RevocacionConstantes.ATRIBUTO_UID) == uidEsperado

        where:
        claims         | iat                         | iatEsperado | uidEsperado
        [uid: 42]      | Instant.ofEpochSecond(IAT)  | IAT         | 42L
        [uid: "x"]     | Instant.ofEpochSecond(IAT)  | IAT         | null
        [uid: 7L]      | null                        | null        | 7L
    }

    def "writer: 503 REVOCACION_SIN_SINCRONIZAR y texto configurable (vacío vuelve al del plan)"() {
        given:
        def response = new MockHttpServletResponse()

        when:
        new RevocacionErrorWriter(mapper, configurado).escribir(new MockHttpServletRequest("POST", "/x"), response, resultado)
        def cuerpo = mapper.readValue(response.getContentAsString(StandardCharsets.UTF_8), Map)

        then:
        cuerpo.status == status
        cuerpo.code == code
        cuerpo.message == mensaje

        where:
        resultado                           | configurado | status | code                         | mensaje
        ResultadoRevocacion.SIN_SINCRONIZAR | null        | 503    | "REVOCACION_SIN_SINCRONIZAR" | RevocacionErrorWriter.MENSAJE_SIN_SINCRONIZAR
        ResultadoRevocacion.REVOCADA        | "Otro"      | 401    | "SESION_REVOCADA"            | "Otro"
        ResultadoRevocacion.REVOCADA        | " "         | 401    | "SESION_REVOCADA"            | RevocacionErrorWriter.MENSAJE_SESION_REVOCADA
    }

    def "application.yml: revocación activa, texto del plan, timeout de 100 ms y respaldo JDBC"() {
        given:
        def yml = new org.yaml.snakeyaml.Yaml().load(new File("src/main/resources/application.yml").newInputStream())

        expect:
        yml.revocacion.enabled == '${REVOCACION_ENABLED:true}'
        yml.revocacion["mensaje-sesion-revocada"] ==
                '${REVOCACION_MENSAJE_SESION_REVOCADA:' + RevocacionErrorWriter.MENSAJE_SESION_REVOCADA + '}'
        yml.revocacion.cortocircuito.timeout == '${REVOCACION_REDIS_TIMEOUT:100ms}'
        yml.revocacion["respaldo-jdbc"].enabled == '${REVOCACION_RESPALDO_JDBC_ENABLED:true}'
    }
}
