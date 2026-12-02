@regression @full
Feature: Cupo propio de autofondeo: tasas con máximo 2 decimales (Fase 28d, decisión de John J-36)

  # J-36: «las tasas se capturan y validan con máximo 2 decimales en front y back. La BD se queda en DECIMAL(10,4)».
  # PUT /companies/{id}/cupo-propio-fondeo (tasa, tarifaPlena, porcentajeReserva) y PATCH .../rentabilidad-minima (valor):
  #   - con 3 decimales: 400 VALIDACION_FALLIDA con «La tasa admite máximo 2 decimales» en el campo;
  #   - con 2 decimales la validación pasa y la petición llega al chequeo de propiedad: 403 con una empresa ajena.
  # No se muta el autofondeo del seed (empresa 7004).

  Background:
    * url baseUrl
    * def JwtGen = Java.type('com.negociadororq.auth.JwtTestHelper')
    * def authAjena = { Authorization: '#("Bearer " + JwtGen.generate("KARATE-AJENA", "EMPRESA", jwtSecret))' }
    * def basePath = '/companies/7004/cupo-propio-fondeo'
    * def mensaje = 'La tasa admite máximo 2 decimales'
    * def politica =
      """
      function(c, v) {
        var b = { cupoPropio: 400000, tasa: 2.5, tipoDescuento: 'FIJO', vigenciaDescuento: 'TODO_EL_PLAZO', porcentajeReserva: 0 };
        b[c] = v;
        return b;
      }
      """

  @regression @full
  Scenario Outline: PUT cupo propio con <campo> de 3 decimales: 400; con 2 decimales pasa la validación (403, empresa ajena)
    Given path basePath
    And headers authAjena
    And request politica('<campo>', 1.255)
    When method PUT
    Then status 400
    And match response.codigo == 'VALIDACION_FALLIDA'
    And match response.fieldErrors contains { field: '<campo>', rejectedValue: '#notnull', message: '#(mensaje)' }

    Given path basePath
    And headers authAjena
    And request politica('<campo>', 1.25)
    When method PUT
    Then status 403

    Examples:
      | campo             |
      | tasa              |
      | tarifaPlena       |
      | porcentajeReserva |

  @regression @full
  Scenario: PATCH rentabilidad-minima con valor de 3 decimales: 400; con 2 decimales pasa la validación (403, empresa ajena)
    Given path basePath, 'rentabilidad-minima'
    And headers authAjena
    And request { activa: true, valor: 12.555 }
    When method PATCH
    Then status 400
    And match response.fieldErrors contains { field: 'valor', rejectedValue: '#notnull', message: '#(mensaje)' }

    Given path basePath, 'rentabilidad-minima'
    And headers authAjena
    And request { activa: true, valor: 12.55 }
    When method PATCH
    Then status 403
