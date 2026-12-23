package com.negociadororq.infrastructure.config

import com.factoring.commons.web.RateLimitFilter
import com.factoring.commons.web.RateLimitResponseWriter
import jakarta.servlet.http.HttpServlet
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.boot.autoconfigure.web.ServerProperties
import org.springframework.boot.autoconfigure.web.embedded.TomcatWebServerFactoryCustomizer
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.env.YamlPropertySourceLoader
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory
import org.springframework.boot.web.server.WebServer
import org.springframework.core.env.MapPropertySource
import org.springframework.core.env.StandardEnvironment
import org.springframework.core.io.ClassPathResource
import org.springframework.data.redis.core.StringRedisTemplate
import org.springframework.data.redis.core.script.RedisScript
import spock.lang.Specification

import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.concurrent.CopyOnWriteArrayList

/**
 * J-75 (condición a, las mismas pruebas que registro): la IP del cliente con la que este servicio cuenta el rate limit,
 * con un Tomcat real armado desde su application.yml (RemoteIpValve) y el RateLimitFilter de ms-commons-util 0.7.2.
 * Se mira la llave del contador.
 */
class IpClienteTomcatSpec extends Specification {

    static final String SERVICIO = "negociador-orq"

    static final String PREFIJO = "ratelimit:${SERVICIO}:"

    List<String> claves = new CopyOnWriteArrayList<>()
    WebServer servidor

    def cleanup() {
        servidor?.stop()
    }

    private int arrancar(Map<String, Object> extra = [:]) {
        def env = new StandardEnvironment()
        env.propertySources.addFirst(new MapPropertySource("prueba", extra))
        new YamlPropertySourceLoader().load("application.yml", new ClassPathResource("application.yml")).each {
            env.propertySources.addLast(it)
        }
        def propiedades = Binder.get(env).bind("server", ServerProperties).get()
        def factory = new TomcatServletWebServerFactory(0)
        new TomcatWebServerFactoryCustomizer(env, propiedades).customize(factory)

        def redis = Mock(StringRedisTemplate)
        redis.execute(_ as RedisScript, _ as List, *_) >> { args -> claves << (args[1] as List)[0]; 1L }
        def filtro = new RateLimitFilter(redis, SERVICIO, true, 100L, 60L,
                { HttpServletRequest req, HttpServletResponse resp -> resp.status = 429 } as RateLimitResponseWriter)
        servidor = factory.getWebServer({ contexto ->
            contexto.addFilter("rateLimit", filtro).addMappingForUrlPatterns(null, false, "/*")
            contexto.addServlet("eco", new HttpServlet() {
                @Override
                protected void doGet(HttpServletRequest req, HttpServletResponse resp) {
                    resp.status = 200
                }
            }).addMapping("/*")
        })
        servidor.start()
        servidor.port
    }

    private static int pedir(String host, int puerto, String xff = null) {
        def peticion = HttpRequest.newBuilder(URI.create("http://${host}:${puerto}/recurso"))
        if (xff != null) {
            peticion.header("X-Forwarded-For", xff)
        }
        HttpClient.newHttpClient().send(peticion.GET().build(), HttpResponse.BodyHandlers.discarding()).statusCode()
    }

    private static boolean hayLoopbackIpv6() {
        try {
            new Socket().withCloseable { it.connect(new InetSocketAddress(InetAddress.getByName("::1"), 1), 200) }
            true
        } catch (ConnectException ignored) {
            true   // respondió "rechazado": la pila IPv6 local existe
        } catch (IOException ignored) {
            false
        }
    }

    def "application.yml activa la válvula con el loopback como único proxy de confianza por defecto"() {
        given:
        def env = new StandardEnvironment()
        new YamlPropertySourceLoader().load("application.yml", new ClassPathResource("application.yml")).each {
            env.propertySources.addLast(it)
        }
        def propiedades = Binder.get(env).bind("server", ServerProperties).get()

        expect:
        propiedades.forwardHeadersStrategy == ServerProperties.ForwardHeadersStrategy.NATIVE
        propiedades.tomcat.remoteip.remoteIpHeader == "x-forwarded-for"
        propiedades.tomcat.remoteip.internalProxies == "127\\.0\\.0\\.1|::1|0:0:0:0:0:0:0:1"
    }

    def "una X-Forwarded-For falsificada (la conexión no viene de un proxy de confianza) se ignora"() {
        given: "solo se confía en un proxy que no es el que llama"
        def puerto = arrancar([PROXIES_INTERNOS: "10\\.255\\.255\\.254"])

        when:
        def estado = pedir("127.0.0.1", puerto, "198.51.100.7")

        then:
        estado == 200
        claves == [PREFIJO + "127.0.0.1"]
    }

    def "la que llega desde un proxy de confianza se respeta: primera IP no confiable de derecha a izquierda"() {
        given: "el loopback es el proxy de confianza por defecto"
        def puerto = arrancar()

        when: "el cliente antepone una IP falsa; el proxy agrega la real al final"
        pedir("127.0.0.1", puerto, "198.51.100.1, 203.0.113.5")

        then:
        claves == [PREFIJO + "203.0.113.5"]
    }

    def "dos IPv6 del mismo /64 comparten contador"() {
        given:
        def puerto = arrancar()

        when:
        pedir("127.0.0.1", puerto, "2001:db8:1:2::a")
        pedir("127.0.0.1", puerto, "2001:db8:1:2:ffff:eeee:dddd:cccc")
        pedir("127.0.0.1", puerto, "2001:db8:1:3::a")

        then:
        claves == [PREFIJO + "2001:db8:1:2::/64", PREFIJO + "2001:db8:1:2::/64", PREFIJO + "2001:db8:1:3::/64"]
    }

    def "::1 y 127.0.0.1 comparten contador"() {
        given:
        def puerto = arrancar()
        def ipv6 = hayLoopbackIpv6()

        when:
        pedir("127.0.0.1", puerto)
        if (ipv6) {
            pedir("[::1]", puerto)
        }

        then:
        claves.every { it == PREFIJO + "127.0.0.1" }
        claves.size() == (ipv6 ? 2 : 1)
    }

    def "un solo mecanismo (condición c): ninguna clase propia del servicio lee X-Forwarded-For"() {
        given:
        def fuentes = new File("src/main/java")
        def lectores = []
        fuentes.eachFileRecurse { archivo ->
            if (archivo.name.endsWith(".java") && archivo.getText("UTF-8") =~ /getHeader\(\s*"(?i:x-forwarded-for|x-real-ip)"/) {
                lectores << archivo.name
            }
        }

        expect:
        lectores == []
    }
}
