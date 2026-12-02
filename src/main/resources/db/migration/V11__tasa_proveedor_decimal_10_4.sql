-- Fase 28d (P-14, punto 6, decisión de John): la tasa por proveedor del cupo indirecto
-- (indirect_funder_offer_supplier_quota.rate, hoy DECIMAL(38,2)) pasa a DECIMAL(10,4), como las tasas de registro (su V17).
-- La misma sentencia va en db/manual/V11__tasa_proveedor_decimal_10_4.sql, con su reversa en
-- db/manual/V11__tasa_proveedor_decimal_10_4_reversa.sql. Requiere la V1 (la tabla).
-- DECIMAL(10,4) agranda los decimales pero ACHICA la parte entera a 6 dígitos.
-- Pasos: 1. respaldo (tasas_respaldo_v11_negociador); 2. verificación previa: si algún valor no cabe (|valor| >= 10^6) o
-- tiene más de 4 decimales, se DETIENE (SIGNAL) sin cambiar nada; 3. ALTER solo si el tipo no es DECIMAL(10,4); 4. cada
-- valor idéntico a su respaldo, si no, SIGNAL. Idempotente.

CREATE TABLE IF NOT EXISTS tasas_respaldo_v11_negociador (
  fila_id        BIGINT        NOT NULL,
  valor          DECIMAL(38,6) NULL,
  respaldado_en  DATETIME(6)   NOT NULL,
  PRIMARY KEY (fila_id)
);

DROP PROCEDURE IF EXISTS v11n_tasa_proveedor;

DELIMITER $$
CREATE PROCEDURE v11n_tasa_proveedor()
BEGIN
  DECLARE v_existe INT DEFAULT 0;
  DECLARE v_precision INT DEFAULT NULL;
  DECLARE v_escala INT DEFAULT NULL;
  DECLARE v_n INT DEFAULT 0;
  SELECT COUNT(*), MAX(numeric_precision), MAX(numeric_scale) INTO v_existe, v_precision, v_escala
    FROM information_schema.columns
   WHERE table_schema = DATABASE() AND table_name = 'indirect_funder_offer_supplier_quota' AND column_name = 'rate';
  IF v_existe = 1 THEN
    -- 1. respaldo
    REPLACE INTO tasas_respaldo_v11_negociador (fila_id, valor, respaldado_en)
      SELECT id, rate, NOW(6) FROM indirect_funder_offer_supplier_quota;
    -- 2. verificación previa
    SELECT COUNT(*) INTO v_n FROM indirect_funder_offer_supplier_quota WHERE ABS(rate) >= 1000000 OR rate <> ROUND(rate, 4);
    IF v_n > 0 THEN
      SET @v11n_msg = CONCAT('V11 negociador detenida: ', v_n,
                             ' valores de indirect_funder_offer_supplier_quota.rate no caben en DECIMAL(10,4)');
      SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = @v11n_msg;
    END IF;
    -- 3. ALTER
    IF NOT (v_precision = 10 AND v_escala = 4) THEN
      ALTER TABLE indirect_funder_offer_supplier_quota MODIFY COLUMN rate DECIMAL(10,4) NULL DEFAULT NULL;
    END IF;
    -- 4. cada valor idéntico a su respaldo
    SELECT COUNT(*) INTO v_n FROM tasas_respaldo_v11_negociador r
      JOIN indirect_funder_offer_supplier_quota t ON t.id = r.fila_id WHERE NOT (t.rate <=> r.valor);
    IF v_n > 0 THEN
      SET @v11n_msg = CONCAT('V11 negociador detenida: ', v_n, ' valores de rate cambiaron al convertir');
      SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = @v11n_msg;
    END IF;
  END IF;
END$$
DELIMITER ;

CALL v11n_tasa_proveedor();
DROP PROCEDURE IF EXISTS v11n_tasa_proveedor;
