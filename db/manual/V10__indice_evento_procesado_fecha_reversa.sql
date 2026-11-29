-- Reversa de la V10 del negociador: NO hace nada a propósito, como la reversa de la V8. El índice está sobre la tabla
-- COMPARTIDA evento_procesado y no cambia ningún dato: quitarlo solo vuelve lenta la purga por fecha de registro, security
-- y el negociador. Si hiciera falta quitarlo (decisión explícita), la sentencia es:
--   DROP INDEX ix_evento_procesado_fecha ON evento_procesado;
DO 0;
