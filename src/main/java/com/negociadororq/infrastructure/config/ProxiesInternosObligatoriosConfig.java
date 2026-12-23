package com.negociadororq.infrastructure.config;

import org.springframework.beans.factory.InitializingBean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * L-41 b (J-75): en qa y prod la lista de proxies de confianza de la válvula de Tomcat ({@code PROXIES_INTERNOS})
 * es obligatoria. Sin ella, la IP del cliente sería la del balanceador (todos compartirían el contador del rate limit
 * y la evidencia de IP no valdría), así que el servicio no arranca. Los perfiles qa y prod activan la exigencia con
 * {@code ip-cliente.proxies-internos-obligatorio: true} y dejan {@code internal-proxies} sin valor por defecto; en DEV
 * queda el valor por defecto de {@code application.yml} (solo el loopback).
 */
@Configuration
public class ProxiesInternosObligatoriosConfig implements InitializingBean {

    static final String CLAVE_OBLIGATORIO = "ip-cliente.proxies-internos-obligatorio";

    static final String CLAVE_PROXIES = "server.tomcat.remoteip.internal-proxies";

    private final Environment entorno;

    /**
     * @param entorno entorno de Spring con los perfiles activos
     */
    public ProxiesInternosObligatoriosConfig(final Environment entorno) {
        this.entorno = entorno;
    }

    /** Falla el arranque si la exigencia está activa y la lista está vacía o no está definida. */
    @Override
    public void afterPropertiesSet() {
        if (Boolean.TRUE.equals(entorno.getProperty(CLAVE_OBLIGATORIO, Boolean.class, Boolean.FALSE))) {
            final String proxies = entorno.getProperty(CLAVE_PROXIES);
            if (proxies == null || proxies.isBlank()) {
                throw new IllegalStateException("PROXIES_INTERNOS es obligatorio en qa y prod (L-41): debe contener la "
                        + "regex de Tomcat con el rango de IP del balanceador. El servicio no arranca sin ella.");
            }
        }
    }
}
