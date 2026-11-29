package com.negociadororq.infrastructure.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.mongodb.core.convert.MongoCustomConversions;
import org.springframework.data.mongodb.core.convert.MongoCustomConversions.BigDecimalRepresentation;

/**
 * Fase 28d (P-15, punto 6): el dinero en Mongo se guarda como Decimal128 (NumberDecimal), no como texto.
 *
 * <p>Spring Data MongoDB 4.5 guarda {@code BigDecimal} como String si no se configura, y Spring Boot 3.5 no tiene
 * propiedad para cambiarlo: por eso este bean. Los documentos viejos, con el dinero como texto, se siguen leyendo (la
 * conversión de String a BigDecimal es la de siempre). No sumar ni comparar dinero como texto en consultas Mongo.</p>
 */
@Configuration
public class MongoDineroConfig {

    /**
     * Conversiones de Mongo con BigDecimal como Decimal128.
     *
     * @return las conversiones
     */
    @Bean
    public MongoCustomConversions mongoCustomConversions() {
        return MongoCustomConversions.create(a -> a.bigDecimal(BigDecimalRepresentation.DECIMAL128));
    }
}
