-- Fase 28d (riesgo 3 de riesgos_abiertos.md): índice ix_evento_procesado_fecha de la tabla COMPARTIDA evento_procesado,
-- creado solo si falta. La V8 lo declara dentro de su CREATE TABLE IF NOT EXISTS, pero si la tabla ya la había creado
-- ms-registroempresa-neg (V11) o ms-security-util (V9), que no declaran el índice, esa sentencia no hace nada y el índice
-- no existe (una purga por fecha recorre la tabla entera). Esta migración lo crea sin importar quién creó la tabla, y
-- no hace nada si ya está. No edita la V8. Copia exacta de src/main/resources/db/migration/V10__indice_evento_procesado_fecha.sql.
-- Requiere la V8 (la tabla existe).
SET @v10n_sql = (SELECT IF(COUNT(*) > 0, 'DO 0',
                           'CREATE INDEX ix_evento_procesado_fecha ON evento_procesado (fecha_procesado)')
                   FROM information_schema.statistics
                  WHERE table_schema = DATABASE() AND table_name = 'evento_procesado'
                    AND index_name = 'ix_evento_procesado_fecha');
PREPARE v10n_st FROM @v10n_sql;
EXECUTE v10n_st;
DEALLOCATE PREPARE v10n_st;
