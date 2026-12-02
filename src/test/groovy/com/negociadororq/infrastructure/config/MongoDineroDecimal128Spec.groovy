package com.negociadororq.infrastructure.config

import org.bson.Document
import org.bson.types.Decimal128
import org.springframework.data.mongodb.core.convert.MappingMongoConverter
import org.springframework.data.mongodb.core.convert.NoOpDbRefResolver
import org.springframework.data.mongodb.core.mapping.MongoMappingContext
import spock.lang.Specification
import spock.lang.Unroll

/**
 * Fase 28d (P-15): con MongoDineroConfig el dinero se escribe como Decimal128, ida y vuelta exacta, y un documento viejo
 * con el dinero como texto se sigue leyendo. Usa el MappingMongoConverter real, sin base.
 */
class MongoDineroDecimal128Spec extends Specification {

    MappingMongoConverter converter() {
        def conversiones = new MongoDineroConfig().mongoCustomConversions()
        def contexto = new MongoMappingContext()
        contexto.setSimpleTypeHolder(conversiones.getSimpleTypeHolder())
        contexto.afterPropertiesSet()
        def c = new MappingMongoConverter(NoOpDbRefResolver.INSTANCE, contexto)
        c.setCustomConversions(conversiones)
        c.afterPropertiesSet()
        return c
    }

    @Unroll
    def "#clase.simpleName.#campo: se escribe como Decimal128 y la ida y vuelta es exacta"() {
        given:
        def c = converter()
        def doc = c.read(clase, new Document(campo, new Decimal128(new BigDecimal("1000000000.55"))))

        when:
        def salida = new Document()
        c.write(doc, salida)

        then:
        salida.get(campo) instanceof Decimal128
        ((Decimal128) salida.get(campo)).bigDecimalValue() == new BigDecimal("1000000000.55")
        c.read(clase, salida)."$campo" == new BigDecimal("1000000000.55")

        where:
        [clase, campo] << [[com.negociadororq.infrastructure.persistence.entity.FacturaDocument, "valorNetoFactura"], [com.negociadororq.infrastructure.persistence.entity.NegociacionDocument, "totalNegociado"]]
    }

    @Unroll
    def "#clase.simpleName.#campo: un documento viejo con el dinero como texto se sigue leyendo"() {
        expect:
        converter().read(clase, new Document(campo, "1000.10"))."$campo" == new BigDecimal("1000.10")

        where:
        [clase, campo] << [[com.negociadororq.infrastructure.persistence.entity.FacturaDocument, "valorNetoFactura"], [com.negociadororq.infrastructure.persistence.entity.NegociacionDocument, "totalNegociado"]]
    }
}
