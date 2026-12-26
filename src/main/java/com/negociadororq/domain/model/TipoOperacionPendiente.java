package com.negociadororq.domain.model;

/** Fase 28d, opción A: las operaciones mixtas que se registran en {@code operacion_pendiente}. */
public enum TipoOperacionPendiente {
    /** Cupos (MySQL) y negociación + factura NEGOCIADA (Mongo). */
    CREAR_NEGOCIACION,
    /** Reversión de cupos y reclamo (MySQL) y estado en Mongo. */
    RECHAZO,
    /** Ídem, por endoso rechazado. */
    ENDOSO_RECHAZADO,
    /** Ídem, por liquidación fallida. */
    LIQUIDACION_FALLIDA,
    /** Ídem, por vencimiento de la factura. */
    VENCIMIENTO,
    /** Fase 28d (A4): solicitud de liquidación en seguimiento hasta su resultado (reenvíos y cancelación). */
    LIQUIDACION_PENDIENTE,
    /** Fase 28d (A4): reversión por una liquidación sin resultado cancelada en el liquidador (con la plantilla A). */
    LIQUIDACION_CANCELADA,
    /** Fase 28d (A5b): reversión de una creación cuya factura ya tenía otra negociación viva; sin plantilla A (el
     * cliente recibe el error FACTURA_CON_NEGOCIACION_VIVA en la misma respuesta). */
    NEGOCIACION_VIVA,
    /** D-16 (J-135): liberación de cupos por pago conciliado sin registro de lo descontado (queda en REVISION_MANUAL). */
    PAGO_CONCILIADO
}
