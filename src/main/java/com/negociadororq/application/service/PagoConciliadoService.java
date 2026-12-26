package com.negociadororq.application.service;

import java.util.Optional;
import java.util.logging.Logger;

import com.negociadororq.application.port.output.OperacionPendienteOutputPort;
import com.negociadororq.domain.model.DescuentoCupos;
import com.negociadororq.domain.model.OperacionPendiente;
import com.negociadororq.domain.model.TipoOperacionPendiente;
import org.springframework.transaction.support.TransactionOperations;

/**
 * D-16 (J-135): al conciliarse el pago de una factura (reserva LIBERADA) devuelve exactamente lo que la creación de la
 * negociación descontó en cada cupo, con tope en el techo (J-10), una sola vez por operación.
 *
 * <ul>
 *   <li>UNA transacción MySQL: el CAS de la operación CREAR_NEGOCIACION ({@code COMPLETADA} o
 *       {@code CUPOS_DESCONTADOS} → {@value #PAGADA}), cada devolución (la misma de {@link ReversionExactaService}) y la
 *       auditoría {@code CUPOS_LIBERADOS_PAGO}. Si una devolución falla, no queda nada confirmado.</li>
 *   <li>Ya revertida (rechazo, vencimiento, liquidación fallida o cancelada) o ya pagada: no libera nada y audita
 *       {@code PAGO_CONCILIADO_IGNORADO} con el motivo.</li>
 *   <li>Sin registro de lo descontado o con otro formato: no adivina; REVISION_MANUAL con la plantilla B, como la
 *       reversión ({@link ReversionExactaService#atascada}).</li>
 * </ul>
 * La factura sigue LIQUIDADA en Mongo: PAGADA es solo el estado de la operación (fase 0, D16_FASE0 punto 5).
 */
public class PagoConciliadoService {

    /** Estado terminal de CREAR_NEGOCIACION: los cupos se liberaron por el pago (una vez). */
    public static final String PAGADA = "PAGADA";
    /** Motivo de auditoría: la operación ya se había revertido. */
    static final String YA_REVERTIDA = "YA_REVERTIDA";
    /** Motivo de auditoría: la operación ya se había pagado. */
    static final String YA_PAGADA = "YA_PAGADA";

    private static final Logger LOG = Logger.getLogger(PagoConciliadoService.class.getName());

    /** Resultado de la liberación. */
    public enum Resultado {
        /** Esta llamada liberó los cupos. */
        LIBERADA,
        /** La operación ya estaba revertida: nada cambió. */
        YA_REVERTIDA,
        /** La operación ya estaba pagada: nada cambió. */
        YA_PAGADA,
        /** No hay registro de lo descontado: REVISION_MANUAL, nada cambió. */
        SIN_REGISTRO
    }

    private final OperacionPendienteOutputPort operaciones;
    private final ReversionExactaService reversion;
    private final TransactionOperations transaccion;
    private final AuditoriaNegociacionService auditoria;

    /**
     * @param operaciones {@code operacion_pendiente}
     * @param reversion   devoluciones exactas y revisión manual (sin cambiar su comportamiento)
     * @param transaccion transacción MySQL
     * @param auditoria   auditoría (outbox JDBC, en la transacción)
     */
    public PagoConciliadoService(final OperacionPendienteOutputPort operaciones, final ReversionExactaService reversion,
            final TransactionOperations transaccion, final AuditoriaNegociacionService auditoria) {
        this.operaciones = operaciones;
        this.reversion = reversion;
        this.transaccion = transaccion;
        this.auditoria = auditoria;
    }

    /**
     * @param negociacionId negociación
     * @param cufe          CUFE de la factura
     * @return qué pasó
     * @throws IllegalArgumentException si falta la negociación o el CUFE
     */
    public Resultado liberar(final String negociacionId, final String cufe) {
        if (negociacionId == null || negociacionId.isBlank() || cufe == null || cufe.isBlank()) {
            throw new IllegalArgumentException("[EVENTO-SIN-CUFE] pago conciliado sin negociación o sin CUFE");
        }
        final String clave = OperacionPendiente.clave(negociacionId, cufe);
        final Optional<OperacionPendiente> registro = operaciones.buscar(TipoOperacionPendiente.CREAR_NEGOCIACION,
                clave);
        if (registro.isEmpty() || registro.get().datos() == null) {
            reversion.atascada(TipoOperacionPendiente.PAGO_CONCILIADO, negociacionId, cufe, null, "pago conciliado",
                    "sin registro de lo descontado");
            return Resultado.SIN_REGISTRO;
        }
        final Optional<Resultado> terminal = terminal(registro.get().estado());
        if (terminal.isPresent()) {
            ignorar(negociacionId, cufe, terminal.get());
            return terminal.get();
        }
        final DescuentoCupos descuento;
        try {
            descuento = DescuentoCupos.deJson(registro.get().datos());
        } catch (IllegalArgumentException e) {
            reversion.atascada(TipoOperacionPendiente.PAGO_CONCILIADO, negociacionId, cufe, null, "pago conciliado",
                    e.getMessage());
            return Resultado.SIN_REGISTRO;
        }
        final Boolean liberada = transaccion.execute(estado -> {
            if (!operaciones.transicionar(TipoOperacionPendiente.CREAR_NEGOCIACION, clave,
                    ReversionExactaService.COMPLETADA, PAGADA)
                    && !operaciones.transicionar(TipoOperacionPendiente.CREAR_NEGOCIACION, clave,
                            ReversionExactaService.CUPOS_DESCONTADOS, PAGADA)) {
                return false;
            }
            descuento.descuentos().forEach(reversion::devolver);
            auditoria.cuposLiberadosPago(negociacionId, cufe, descuento.descuentos().size());
            return true;
        });
        if (Boolean.TRUE.equals(liberada)) {
            LOG.info(() -> "[PAGO-CONCILIADO] " + clave + ": " + descuento.descuentos().size()
                    + " cupo(s) liberados exactamente");
            return Resultado.LIBERADA;
        }
        // CAS perdido: otro camino (reversión o una entrega concurrente del pago) cambió el estado entre la lectura y
        // la transacción. Se relee para auditar el motivo real.
        final Resultado motivo = operaciones.buscar(TipoOperacionPendiente.CREAR_NEGOCIACION, clave)
                .flatMap(o -> terminal(o.estado()))
                .orElse(Resultado.YA_REVERTIDA);
        ignorar(negociacionId, cufe, motivo);
        return motivo;
    }

    private static Optional<Resultado> terminal(final String estado) {
        if (ReversionExactaService.REVERTIDA.equals(estado)) {
            return Optional.of(Resultado.YA_REVERTIDA);
        }
        if (PAGADA.equals(estado)) {
            return Optional.of(Resultado.YA_PAGADA);
        }
        return Optional.empty();
    }

    private void ignorar(final String negociacionId, final String cufe, final Resultado motivo) {
        String texto = YA_REVERTIDA;
        if (motivo == Resultado.YA_PAGADA) {
            texto = YA_PAGADA;
        }
        final String registrado = texto;
        transaccion.executeWithoutResult(estado -> auditoria.pagoConciliadoIgnorado(negociacionId, cufe, registrado));
        LOG.info(() -> "[PAGO-CONCILIADO-IGNORADO] " + OperacionPendiente.clave(negociacionId, cufe) + ": " + registrado
                + "; no se libera nada");
    }
}
