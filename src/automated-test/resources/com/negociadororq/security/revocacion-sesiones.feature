@regression @full
Feature: Revocación de sesiones S-12 (diseño D+): token de usuario sin uid (J-18)

  # Todo token de usuario lleva uid desde S-12; uno sin uid se rechaza con 401 SESION_REVOCADA, con el texto del plan.
  # KARATE-FUNDER existe en el pre-seed (el decoder exige que el usuario exista).

  Background:
    * url baseUrl
    * def JwtGen = Java.type('com.negociadororq.auth.JwtTestHelper')

  Scenario: J-18: un token de usuario sin uid recibe 401 SESION_REVOCADA
    Given path '/validaciones/facturas/vencimiento'
    And header Authorization = 'Bearer ' + JwtGen.generateConUid('KARATE-FUNDER', 'EMPRESA', jwtSecret, null)
    And request { numeroFactura: 'FAC-X', fechaProceso: '2024-01-15' }
    When method POST
    Then status 401
    And match response.code == 'SESION_REVOCADA'
    And match response.codigo == 'SESION_REVOCADA'
    And match response.message == 'Tu sesión fue cerrada. Vuelve a iniciar sesión.'
    And match response.mensaje == 'Tu sesión fue cerrada. Vuelve a iniciar sesión.'

  Scenario: S-12: el mismo usuario con uid pasa el filtro de revocación (no 401)
    Given path '/validaciones/facturas/vencimiento'
    And header Authorization = 'Bearer ' + JwtGen.generate('KARATE-FUNDER', 'EMPRESA', jwtSecret)
    And request { numeroFactura: 'FAC-X', fechaProceso: '2024-01-15' }
    When method POST
    Then assert responseStatus != 401
