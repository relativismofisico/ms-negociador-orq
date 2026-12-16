@regression @full
Feature: Bloque MN — cada factura debe tener EXACTAMENTE un fondeador (guarda transitoria hasta D-21)

  # Decisión de John (2026-12-15): cero o más de un fondeador por factura rechazan la solicitud entera con
  # 400 UN_FONDEADOR_POR_FACTURA, antes de reservar cupos (no crea nada, el escenario se puede repetir).
  # Seed _e2e-infra/seed/ms-negociador-orq.mongo.js (= .github/ci/post-seed.mongo.js):
  # - FACTORING: FE-KARATE-SIN-CUPO-IND del proveedor KARATE-PAYERD (7008) con el pagador KARATE-DESTINO (7004).
  # - CONFIRMING: la misma factura negociada por su pagador KARATE-DESTINO (7004, CONFIRMING habilitado, como 7008).
  # El caso de exactamente un fondeador está en los demás features (negociacion, sin-cupo-indirecto, etc.).

  Background:
    * url baseUrl
    * def endpoint = '/negociar/factura'
    * def F1 = { rutFondeador: 'KARATE-FUNDER', nombreFondeador: 'Karate Funder' }
    * def F2 = { rutFondeador: 'KARATE-CF-FON', nombreFondeador: 'Karate CF Fondeador' }
    * def cuerpo =
      """
      function(tipo, fondeadores) {
        var factoring = tipo == 'FACTORING';
        return {
          rutEmpresa: factoring ? 'KARATE-PAYERD' : 'KARATE-DESTINO',
          rolEmpresa: factoring ? 'PROVEEDOR' : 'PAGADOR',
          tipoOperacion: { tipo: tipo, clase: factoring ? 'CON_RESPONSABILIDAD' : 'TRADICIONAL' },
          rutOperador: factoring ? 'op-e2e-prov' : 'op-destino',
          facturas: [ { numeroFactura: 'FE-KARATE-SIN-CUPO-IND', cufe: 'CUFE-FE-KARATE-SIN-CUPO-IND',
                        rutProveedor: 'KARATE-PAYERD', rutPagador: 'KARATE-DESTINO', valorFactura: 2100000.00,
                        fondeadores: fondeadores } ]
        };
      }
      """

  Scenario Outline: <tipo> con <caso> fondeadores en la factura -> 400 UN_FONDEADOR_POR_FACTURA
    Given path endpoint
    And header Authorization = 'Bearer ' + tokenAdmin
    And request cuerpo('<tipo>', <fondeadores>)
    When method POST
    Then status 400
    And match response.codigo == 'UN_FONDEADOR_POR_FACTURA'
    And match response.mensaje contains 'exactamente un fondeador'
    And match response.mensaje !contains 'Exception'

    Examples:
      | tipo       | caso | fondeadores |
      | FACTORING  | cero | []          |
      | FACTORING  | dos  | [F1, F2]    |
      | CONFIRMING | cero | []          |
      | CONFIRMING | dos  | [F1, F2]    |
