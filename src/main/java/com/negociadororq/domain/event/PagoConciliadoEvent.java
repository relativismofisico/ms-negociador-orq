package com.negociadororq.domain.event;

import java.time.LocalDateTime;

/**
 * D-16 (J-135): la reserva de una factura liquidada quedó LIBERADA al conciliar su pago (ms-postliquidacion-util, topic
 * {@code pago.conciliado}). Con AJUSTADA no se publica. El negociador libera exactamente lo que la creación de la
 * negociación descontó para esa factura.
 *
 * @param idEvento          id determinista por reserva ({@code pago-conciliado|<cufe>})
 * @param negociacionId     negociación
 * @param cufe              CUFE de la factura
 * @param numeroFactura     número de la factura (informativo)
 * @param fechaConciliacion cuándo se concilió
 */
public record PagoConciliadoEvent(String idEvento, String negociacionId, String cufe, String numeroFactura,
        LocalDateTime fechaConciliacion) {
}
