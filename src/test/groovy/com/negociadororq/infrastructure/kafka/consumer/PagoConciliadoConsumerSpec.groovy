package com.negociadororq.infrastructure.kafka.consumer

import com.factoring.commons.outbox.idempotencia.ConsumoIdempotente
import com.negociadororq.application.service.PagoConciliadoService
import com.negociadororq.domain.event.PagoConciliadoEvent
import org.springframework.beans.factory.ObjectProvider
import spock.lang.Specification

/** D-16: el consumidor marca el evento y libera en la misma unidad; sin almacén de marcas libera igual (CAS). */
class PagoConciliadoConsumerSpec extends Specification {

    PagoConciliadoService pagos = Mock()
    ConsumoIdempotente idempotente = Mock()

    def evento(String id) { new PagoConciliadoEvent(id, "neg-1", "CUFE-1", "F1", null) }

    def "con almacén de marcas: procesa con la clave del evento"() {
        given:
        def consumidor = new PagoConciliadoConsumer(pagos, [getIfAvailable: { idempotente }] as ObjectProvider)

        when:
        consumidor.consumir(evento("pago-conciliado|CUFE-1"))

        then:
        1 * idempotente.procesar(PagoConciliadoConsumer.CONSUMIDOR, "pago-conciliado|CUFE-1", _) >> { c, k, Runnable r -> r.run(); true }
        1 * pagos.liberar("neg-1", "CUFE-1")
    }

    def "evento ya procesado: no libera"() {
        given:
        def consumidor = new PagoConciliadoConsumer(pagos, [getIfAvailable: { idempotente }] as ObjectProvider)

        when:
        consumidor.consumir(evento("pago-conciliado|CUFE-1"))

        then:
        1 * idempotente.procesar(*_) >> false
        0 * pagos._
    }

    def "sin id de evento: usa la clave natural por CUFE"() {
        given:
        def consumidor = new PagoConciliadoConsumer(pagos, [getIfAvailable: { idempotente }] as ObjectProvider)

        when:
        consumidor.consumir(evento(null))

        then:
        1 * idempotente.procesar(_, "pago-conciliado|CUFE-1", _) >> true
    }

    def "sin almacén de marcas: libera directo (el CAS impide liberar dos veces)"() {
        given:
        def consumidor = new PagoConciliadoConsumer(pagos, [getIfAvailable: { null }] as ObjectProvider)

        when:
        consumidor.consumir(evento("x"))

        then:
        1 * pagos.liberar("neg-1", "CUFE-1")
    }
}
