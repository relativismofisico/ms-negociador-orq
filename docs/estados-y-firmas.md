# Estados y firmas de la factura

Modelo confirmado por John (15-dic-2026, L-34). Cada fila se verificó con el código; los archivos son de este repositorio
salvo que se indique otro. El documento Factura (colección `Facturas`) tiene dos campos:

- `estadoNegociacion`, con el vocabulario de `EstadoFactura` (`src/main/java/com/negociadororq/domain/enums/EstadoFactura.java:13-20`);
- `estadoFirma`, con el vocabulario de `EstadoFirma` (`src/main/java/com/negociadororq/domain/enums/EstadoFirma.java:8-15`).

`EstadoNegociacion` (`domain/enums/EstadoNegociacion.java`) es el vocabulario interno de la negociación. Al documento
Factura siempre llega traducido por `EstadoFacturaMapper` (`application/mapper/EstadoFacturaMapper.java:32`):
APROBADA, ENDOSADA, LIQUIDADA, EN_APROBACION, PENDIENTE y PARCIAL se guardan NEGOCIADA, y RECHAZADA se guarda RECHAZADA.
Desde L-34 el endoso tampoco escribe ENDOSADA: guarda NEGOCIADA con firma EN_REVISION.

## Estados de la factura (`estadoNegociacion`)

| Estado | Quién lo escribe | Dónde |
|---|---|---|
| CARGADA | ms-cargaFacturas-neg, al cargar | `ms-cargaFacturas-neg/.../ServicioCargaFacturaImpl.java:185` |
| SIN_NEGOCIAR | nadie en producción hoy; lo escribirá ms-gestionRadian (L-24) al confirmar RADIAN. En DEV lo simulan los guiones de prueba | `integrity-infra/pruebas/lote-dev/simular_gestion_radian.mongo.js` |
| NEGOCIADA | negociador, al crear la negociación (compare-and-set desde SIN_NEGOCIAR) | `infrastructure/persistence/repository/FacturaPatchRepository.java:89-95` |
| NEGOCIADA (se mantiene) | endoso o descuento (L-34), aprobación parcial y firma final | `FacturaPatchRepository.java:75`, `:138`, `:166` |
| LIQUIDADA | ms-liquidador-neg, compare-and-set NEGOCIADA → LIQUIDADA; no toca la firma | `ms-liquidador-neg/.../LiquidacionFacturasServiceImpl.java:549`, `FacturaCustomRepository.java:28-29` |
| RECHAZADA | negociador, cuando un actor requerido rechaza | `application/service/AprobacionEndosoDescuentoServiceImpl.java:346-347` |
| VENCIDA | job nocturno de vencimiento; endoso rechazado por vigencia (A3) | `FacturaPatchRepository.java:188`; `application/service/EndosoDescuentoServiceImpl.java:146-147` |
| VENDIDA, BLOQUEADA, INEXISTENTE | **nadie hoy**; futuros de ms-gestionRadian. Se leen como estados terminales | `FacturaPatchRepository.java:45-46` |

## Firmas por operación (`estadoFirma`)

### Factoring

Firmantes requeridos: PAGADOR y FONDEADOR (`AprobacionEndosoDescuentoServiceImpl.java:562-565`).

| Firma | Significado | Dónde se escribe |
|---|---|---|
| SIN_FIRMA | cargada. No está en el enum del negociador | `ms-cargaFacturas-neg/.../ServicioCargaFacturaImpl.java:184` |
| SIN_CESION | negociada, sin endoso solicitado | `ProcesarFacturaNegociacionServiceImpl.java:708` → `marcarComoNegociada` (`:256`, `FacturaPatchRepository.java:89`) |
| EN_REVISION | endoso solicitado, sin aprobaciones | `EndosoDescuentoServiceImpl.java:190-191` (`FacturaPatchRepository.java:65-80`) |
| EN_APROBACION | aprobó alguno de PAGADOR y FONDEADOR, pero no todos | `AprobacionEndosoDescuentoServiceImpl.java:417-418` |
| CESION | aprobaron los dos; en la misma transacción se escribe la solicitud de liquidación | `AprobacionEndosoDescuentoServiceImpl.java:367`, `FacturaPatchRepository.java:165` |
| RECHAZADA | ver «Orígenes de la firma RECHAZADA» | — |

### Confirming

Firmante requerido: solo el PROVEEDOR (`AprobacionEndosoDescuentoServiceImpl.java:567`).

| Firma | Significado | Dónde se escribe |
|---|---|---|
| SIN_FIRMA | cargada | `ms-cargaFacturas-neg/.../ServicioCargaFacturaImpl.java:184` |
| SIN_DESCUENTO | negociada, sin descuento solicitado | `ProcesarFacturaNegociacionServiceImpl.java:705` |
| EN_REVISION | descuento solicitado, sin aprobación | `EndosoDescuentoServiceImpl.java:190-191` |
| DESCUENTO | aprobó el PROVEEDOR; solicitud de liquidación en la misma transacción | `AprobacionEndosoDescuentoServiceImpl.java:369`, `FacturaPatchRepository.java:165` |
| RECHAZADA | ver «Orígenes de la firma RECHAZADA» | — |

EN_APROBACION **no se alcanza en confirming**: con un solo firmante, «alguno aprobó» y «todos aprobaron» coinciden
(`AprobacionEndosoDescuentoServiceImpl.java:359-360`). No se elimina del enum porque factoring lo usa. Ningún front debe
mostrarla ni ofrecerla en confirming.

### Firmas sin uso

- **APROBACION**: no la escribe nadie. Solo la lee el vencimiento como firma protegida
  (`FacturaVencimientoService.java:48-49`). Pendiente de eliminar en negociador, liquidador y consultas (L-32).
- **FIRMADO**: eliminada del enum de ms-liquidador-neg (PR #62). El `FIRMADO` de `EstadoFirmaOtp` es otro enum (estado de
  la solicitud OTP) y sigue vivo.

## Orígenes de la firma RECHAZADA

| Origen | Estado | Firma | Cupos | Dónde |
|---|---|---|---|---|
| (i) un actor requerido rechaza | RECHAZADA | RECHAZADA | devueltos | `AprobacionEndosoDescuentoServiceImpl.java:339, 346-347` |
| (ii) la factura vence antes de completar la firma | en la negociación: RECHAZADA, con el error `FACTURA_VENCIDA`. El documento Factura queda VENCIDA, porque el job ganó el compare-and-set | RECHAZADA en la negociación | los devuelve el job de vencimiento | `AprobacionEndosoDescuentoServiceImpl.java:396-404` (firma final) y `:425-430` (aprobación parcial) |
| (iii) la liquidación falla o se cancela | **NEGOCIADA** (único caso con estado NEGOCIADA) | RECHAZADA | devueltos | `ReversionCuposServiceImpl.java:83-84, 91-92`; `SeguimientoLiquidacionService.java:239-240` |

Consultas usa el par NEGOCIADA + RECHAZADA en su listado de facturas rechazadas. L-35 (decidido, sin implementar)
cambiará el caso (iii) de la FALLIDA: volverá a NEGOCIADA con CESION o DESCUENTO, sin devolver cupos, para reintentarla.
La CANCELADA quedará igual.

## Secuencia

```
CARGADA + SIN_FIRMA                                  (carga)
  → SIN_NEGOCIAR                                     (ms-gestionRadian, futuro)
  → NEGOCIADA + SIN_CESION | SIN_DESCUENTO           (negociación; consultable en GET /sin-cesion)
  → NEGOCIADA + EN_REVISION                          (solicitud de endoso o descuento)
  → NEGOCIADA + EN_APROBACION                        (solo factoring: aprobó uno de dos)
  → NEGOCIADA + CESION | DESCUENTO                   (firma final + solicitud de liquidación, una transacción)
  → LIQUIDADA + CESION | DESCUENTO                   (el liquidador conserva la firma)
```

«Negociada sin solicitar» es solo el par NEGOCIADA con SIN_CESION o SIN_DESCUENTO (`GET /sin-cesion` de
ms-consultasFacturas-neg, `ConsultaFacturaController.java:242`).

## Un fondeador por factura (regla transitoria, bloque MN)

Hasta que se implemente D-21 (varios fondeadores por factura, con porcentaje, y aprobación de todos), cada factura de
`POST /negociar/factura` debe traer **exactamente un** fondeador: el de su lista `fondeadores` o, si viene vacía, el
de `fondeadoresGlobales` (la misma regla que usa el descuento de cupos, `ProcesarFacturaNegociacionServiceImpl
.fondeadoresDe`). Cero o más de uno rechazan la solicitud entera con 400 `UN_FONDEADOR_POR_FACTURA`, antes de reservar
cupos (`NegociacionFactoringComfirmingServiceImpl.validarUnFondeadorPorFactura`). El front de operador ya manda
siempre uno; la guarda protege a los demás clientes de la API.
