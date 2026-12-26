package com.negociadororq.application.service

import com.negociadororq.application.port.output.IndirectFunderOfferSupplierQuotaOutputPort
import com.negociadororq.application.port.output.OperacionPendienteOutputPort
import com.negociadororq.domain.model.DescuentoCupos
import com.negociadororq.domain.model.OperacionPendiente
import com.negociadororq.domain.model.TipoOperacionPendiente
import org.springframework.transaction.support.TransactionCallback
import org.springframework.transaction.support.TransactionOperations
import spock.lang.Specification

import java.time.LocalDateTime
import java.util.function.Consumer

/** D-16 (J-135): la liberación por pago conciliado decide según el registro de lo descontado y el estado de la operación. */
class PagoConciliadoServiceSpec extends Specification {

    OperacionPendienteOutputPort operaciones = Mock()
    CupoReversionService cupos = Mock()
    IndirectFunderOfferSupplierQuotaOutputPort indirecto = Mock()
    TransactionOperations tx = Stub() {
        execute(_) >> { TransactionCallback c -> c.doInTransaction(null) }
        executeWithoutResult(_) >> { Consumer c -> c.accept(null) }
    }
    AuditoriaNegociacionService auditoria = Mock()
    CorreosReversionService correos = Mock()
    ReversionExactaService reversion = new ReversionExactaService(operaciones, cupos, indirecto, tx, auditoria, correos)
    PagoConciliadoService servicio = new PagoConciliadoService(operaciones, reversion, tx, auditoria)

    static final String CLAVE = "neg-1|CUFE-1"

    static OperacionPendiente registro(String estado, String datos) {
        new OperacionPendiente(1L, TipoOperacionPendiente.CREAR_NEGOCIACION, CLAVE, estado, datos, null, 0,
                LocalDateTime.now(), LocalDateTime.now(), null)
    }

    static String datos(List<DescuentoCupos.Descuento> d) {
        new DescuentoCupos(d, new DescuentoCupos.Contexto("FACTORING", "PROV", "PAG", "F1")).aJson()
    }

    private static final List<DescuentoCupos.Descuento> CINCO = [
            new DescuentoCupos.Descuento(DescuentoCupos.Tipo.OPERADOR, 1L, null, 10.01G),
            new DescuentoCupos.Descuento(DescuentoCupos.Tipo.EMPRESA, 2L, null, 10.01G),
            new DescuentoCupos.Descuento(DescuentoCupos.Tipo.FONDEADOR_FACTORING, 3L, 4L, 10.01G),
            new DescuentoCupos.Descuento(DescuentoCupos.Tipo.FONDEADOR_CONFIRMING, 3L, 5L, 10.01G),
            new DescuentoCupos.Descuento(DescuentoCupos.Tipo.INDIRECTO, 77L, 4L, 10.01G)]

    def "pago normal: CAS a PAGADA y devuelve exacto cada cupo (incluido el indirecto) con su auditoría"() {
        given:
        operaciones.buscar(TipoOperacionPendiente.CREAR_NEGOCIACION, CLAVE) >> Optional.of(registro("COMPLETADA", datos(CINCO)))

        when:
        def r = servicio.liberar("neg-1", "CUFE-1")

        then:
        r == PagoConciliadoService.Resultado.LIBERADA
        1 * operaciones.transicionar(TipoOperacionPendiente.CREAR_NEGOCIACION, CLAVE, "COMPLETADA", "PAGADA") >> true
        1 * cupos.revertirCupoUsuario(1L, 10.01G)
        1 * cupos.revertirCupoEmpresaEnTransaccionActual(2L, 10.01G)
        1 * cupos.revertirCupoFondeadorFactoring(3L, 4L, 10.01G)
        1 * cupos.revertirCupoFondeadorConfirming(3L, 5L, 10.01G)
        1 * indirecto.devolverCupo(77L, 4L, 10.01G) >> 1
        1 * auditoria.cuposLiberadosPago("neg-1", "CUFE-1", 5)
        0 * auditoria.cuposRevertidos(*_)
        0 * correos._
    }

    def "una creación que se quedó en CUPOS_DESCONTADOS también se libera"() {
        given:
        operaciones.buscar(*_) >> Optional.of(registro("CUPOS_DESCONTADOS", datos([CINCO[0]])))
        operaciones.transicionar(_, CLAVE, "COMPLETADA", "PAGADA") >> false
        operaciones.transicionar(_, CLAVE, "CUPOS_DESCONTADOS", "PAGADA") >> true

        expect:
        servicio.liberar("neg-1", "CUFE-1") == PagoConciliadoService.Resultado.LIBERADA
    }

    def "operación ya #estado: no libera nada y audita el caso ignorado (#motivo)"() {
        given:
        operaciones.buscar(*_) >> Optional.of(registro(estado, datos(CINCO)))

        when:
        def r = servicio.liberar("neg-1", "CUFE-1")

        then:
        r == resultado
        0 * operaciones.transicionar(*_)
        0 * cupos._
        0 * indirecto._
        1 * auditoria.pagoConciliadoIgnorado("neg-1", "CUFE-1", motivo)

        where:
        estado      || resultado                                   | motivo
        "REVERTIDA" || PagoConciliadoService.Resultado.YA_REVERTIDA | "YA_REVERTIDA"
        "PAGADA"    || PagoConciliadoService.Resultado.YA_PAGADA    | "YA_PAGADA"
    }

    def "CAS perdido (otro camino ganó entre la lectura y la transacción): no libera y audita el motivo releído"() {
        given:
        operaciones.buscar(*_) >>> [Optional.of(registro("COMPLETADA", datos(CINCO))),
                                    Optional.of(registro("PAGADA", datos(CINCO)))]
        operaciones.transicionar(*_) >> false

        when:
        def r = servicio.liberar("neg-1", "CUFE-1")

        then:
        r == PagoConciliadoService.Resultado.YA_PAGADA
        0 * cupos._
        1 * auditoria.pagoConciliadoIgnorado("neg-1", "CUFE-1", "YA_PAGADA")
        0 * auditoria.cuposLiberadosPago(*_)
    }

    def "si una devolución falla, la excepción sale (la transacción no confirma nada y el evento se reintenta)"() {
        given:
        operaciones.buscar(*_) >> Optional.of(registro("COMPLETADA", datos(CINCO)))
        operaciones.transicionar(_, CLAVE, "COMPLETADA", "PAGADA") >> true
        indirecto.devolverCupo(*_) >> 0

        when:
        servicio.liberar("neg-1", "CUFE-1")

        then:
        thrown(IllegalStateException)
    }

    def "sin registro de lo descontado (#caso): REVISION_MANUAL con la plantilla B, sin tocar cupos"() {
        given:
        operaciones.buscar(*_) >> registroOpt

        when:
        def r = servicio.liberar("neg-1", "CUFE-1")

        then:
        r == PagoConciliadoService.Resultado.SIN_REGISTRO
        1 * operaciones.registrar(TipoOperacionPendiente.PAGO_CONCILIADO, CLAVE, ReconciliadorOperacionesService.REVISION_MANUAL, _) >> true
        1 * correos.enRevision("neg-1", "CUFE-1", null)
        0 * cupos._
        0 * operaciones.transicionar(*_)

        where:
        caso              | registroOpt
        "no existe"       | Optional.empty()
        "sin datos"       | Optional.of(registro("COMPLETADA", null))
        "formato inválido" | Optional.of(registro("COMPLETADA", "{\"v\":9}"))
    }

    def "sin negociación o sin CUFE: IllegalArgumentException (queda en el DLT)"() {
        when:
        servicio.liberar(neg, cufe)

        then:
        thrown(IllegalArgumentException)
        0 * operaciones._

        where:
        neg     | cufe
        null    | "CUFE-1"
        "neg-1" | " "
    }
}
