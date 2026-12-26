package com.negociadororq.infrastructure.kafka.consumer;

import com.factoring.commons.outbox.idempotencia.ConsumoIdempotente;
import com.negociadororq.application.service.PagoConciliadoService;
import com.negociadororq.domain.event.PagoConciliadoEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * D-16 (J-135): consume el pago conciliado (reserva LIBERADA) de ms-postliquidacion-util y libera exactamente los cupos
 * descontados por la factura. La marca de ConsumoIdempotente (evento_procesado) va en la misma transacción que la
 * liberación; el CAS de la operación (PAGADA) cubre además una reentrega con otro id. Inerte hasta que llegue el evento.
 * Si falla, el error handler reintenta y deja el evento en el DLT.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PagoConciliadoConsumer {

    /** Consumidor en evento_procesado. */
    static final String CONSUMIDOR = "negociador.pago-conciliado";

    private final PagoConciliadoService pagos;
    private final ObjectProvider<ConsumoIdempotente> consumoIdempotente;

    /**
     * @param evento pago conciliado
     */
    @KafkaListener(
            topics = "${topics.pago-conciliado:pago.conciliado}",
            groupId = "negociador-group",
            containerFactory = "pagoConciliadoKafkaListenerContainerFactory"
    )
    public void consumir(PagoConciliadoEvent evento) {
        String clave = evento.idEvento();
        if (clave == null || clave.isBlank()) {
            clave = "pago-conciliado|" + evento.cufe();
        }
        ConsumoIdempotente idempotente = consumoIdempotente.getIfAvailable();
        if (idempotente == null) {
            // sin el almacén de marcas: el CAS de la operación ya impide liberar dos veces
            pagos.liberar(evento.negociacionId(), evento.cufe());
            return;
        }
        boolean aplicado = idempotente.procesar(CONSUMIDOR, clave,
                () -> pagos.liberar(evento.negociacionId(), evento.cufe()));
        if (!aplicado) {
            log.info("[PAGO-CONCILIADO-DUPLICADO] {}: ya procesado, se ignora", clave);
        }
    }
}
