@smoke @regression @full @production-safe
Feature: POST /tasas/conversion — Conversión de tasas

  # Rol permitido (security.rol.conversion-tasa en application.yml): ADMINISTRADOR, OPERARIO, EMPRESA, FONDEADOR
  # Operación de solo lectura / cálculo puro, sin efectos secundarios ni dependencia de datos en BD —
  # a diferencia del resto de los endpoints financieros de este repo, el happy path es 100% determinista.

  Background:
    * url baseUrl
    * def endpoint = '/tasas/conversion'
    * def schemaConversion =
      """
      {
        valorOriginal: '#number',
        tipoTasaOriginal: '#string',
        tasaEfectivaAnual: '#number',
        tasaMesVencido: '#number',
        tasaMesAnticipado: '#number'
      }
      """

  @smoke @regression @full @production-safe
  Scenario: Convertir una Tasa Mes Vencido — 200 con las 3 equivalencias, el original se conserva
    Given path endpoint
    And header Authorization = 'Bearer ' + tokenAdmin
    And request { valor: 2.1, tipoTasa: 'TASA_MES_VENCIDO' }
    When method POST
    Then status 200
    And match response == schemaConversion
    And match response.valorOriginal == 2.1
    And match response.tipoTasaOriginal == 'TASA_MES_VENCIDO'
    # Convertir una tasa a su propia unidad es la identidad
    And match response.tasaMesVencido == 2.1

  @regression @full @production-safe
  Scenario: Convertir una Tasa Efectiva Anual — la identidad se cumple en esa unidad
    Given path endpoint
    And header Authorization = 'Bearer ' + tokenAdmin
    # J-39: la entrada admite máximo 2 decimales (antes la entrada era 28,3244)
    And request { valor: 28.32, tipoTasa: 'TASA_EFECTIVA_ANUAL' }
    When method POST
    Then status 200
    And match response.tasaEfectivaAnual == 28.32

  @regression @full @production-safe
  Scenario: Convertir una Tasa Mes Anticipado — la identidad se cumple en esa unidad
    Given path endpoint
    And header Authorization = 'Bearer ' + tokenAdmin
    # J-39: la entrada admite máximo 2 decimales (antes la entrada era 2,0568)
    And request { valor: 2.06, tipoTasa: 'TASA_MES_ANTICIPADO' }
    When method POST
    Then status 200
    And match response.tasaMesAnticipado == 2.06

  @regression @full @production-safe
  Scenario: OPERARIO puede convertir tasas (rol permitido)
    Given path endpoint
    And header Authorization = 'Bearer ' + tokenOperario
    And request { valor: 2.1, tipoTasa: 'TASA_MES_VENCIDO' }
    When method POST
    Then status 200

  @regression @full @production-safe
  Scenario: FONDEADOR puede convertir tasas (rol permitido)
    Given path endpoint
    And header Authorization = 'Bearer ' + tokenFondeador
    And request { valor: 2.1, tipoTasa: 'TASA_MES_VENCIDO' }
    When method POST
    Then status 200

  @smoke @regression @full @production-safe
  Scenario: tipoTasa con un valor no soportado — 400
    Given path endpoint
    And header Authorization = 'Bearer ' + tokenAdmin
    And request { valor: 2.1, tipoTasa: 'TASA_INVENTADA' }
    When method POST
    Then status 400

  @regression @full @production-safe
  Scenario: Body sin valor — 400
    Given path endpoint
    And header Authorization = 'Bearer ' + tokenAdmin
    And request { tipoTasa: 'TASA_MES_VENCIDO' }
    When method POST
    Then status 400

  @smoke @regression @full @production-safe
  Scenario: Convertir tasas sin Authorization — 401 TOKEN_AUSENTE
    Given path endpoint
    And request { valor: 2.1, tipoTasa: 'TASA_MES_VENCIDO' }
    When method POST
    Then status 401
    And match response.codigo == 'TOKEN_AUSENTE'

  @regression @full
  # No @production-safe: requiere tokenBadRol (generado con JWT_SECRET, solo dev/qa)
  Scenario: Rol no reconocido por la plataforma — rechazado
    Given path endpoint
    And header Authorization = 'Bearer ' + tokenBadRol
    And request { valor: 2.1, tipoTasa: 'TASA_MES_VENCIDO' }
    When method POST
    Then assert responseStatus >= 400

  # ─── D-20 (decisión de John J-37): rechazo técnico a partir del 100 % mes anticipado ───
  # Solo el límite técnico (i_mv = i_ma / (1 - i_ma) no existe en 100 %); los topes de negocio los define
  # cada fondeador, no la plataforma.

  @regression @full @production-safe
  Scenario Outline: D-20: <valor> % mes anticipado se rechaza con 400 (a partir del 100 %)
    Given path endpoint
    And header Authorization = 'Bearer ' + tokenAdmin
    And request { valor: <valor>, tipoTasa: 'TASA_MES_ANTICIPADO' }
    When method POST
    Then status 400
    And match response.mensaje contains 'menor a 100%'

    Examples:
      | valor  |
      | 100    |
      | 100.01 |
      | 150    |

  @regression @full @production-safe
  Scenario: D-20: 99.99 % mes anticipado es válida (200), MV = 999.900 % exacto
    Given path endpoint
    And header Authorization = 'Bearer ' + tokenAdmin
    And request { valor: 99.99, tipoTasa: 'TASA_MES_ANTICIPADO' }
    When method POST
    Then status 200
    And match response.tasaMesAnticipado == 99.99
    And match response.tasaMesVencido == 999900

  # ─── J-39 (2026-11-30): la ENTRADA admite máximo 2 decimales; la SALIDA sigue con 4 por diseño ───

  @regression @full @production-safe
  Scenario Outline: J-39: valor <valor> (<caso>) responde 400 VALIDACION_FALLIDA con el mensaje en el campo
    Given path endpoint
    And header Authorization = 'Bearer ' + tokenAdmin
    And request { valor: <valor>, tipoTasa: '<tipo>' }
    When method POST
    Then status 400
    And match response.codigo == 'VALIDACION_FALLIDA'
    And match response.fieldErrors contains { field: 'valor', rejectedValue: '#notnull', message: 'La tasa admite máximo 2 decimales' }

    Examples:
      | valor   | tipo                | caso                         |
      | 2.105   | TASA_MES_VENCIDO    | 3 decimales                  |
      | 28.3244 | TASA_EFECTIVA_ANUAL | 4 decimales                  |
      | 99.999  | TASA_MES_ANTICIPADO | 3 decimales cerca del borde  |

  @regression @full @production-safe
  Scenario: J-39: con 2 decimales pasa y la salida sigue con 4 decimales (2,1 % MV = 28,3243 % EA y 2,0568 % MA)
    Given path endpoint
    And header Authorization = 'Bearer ' + tokenAdmin
    And request { valor: 2.10, tipoTasa: 'TASA_MES_VENCIDO' }
    When method POST
    Then status 200
    And match response.tasaEfectivaAnual == 28.3243
    And match response.tasaMesAnticipado == 2.0568

