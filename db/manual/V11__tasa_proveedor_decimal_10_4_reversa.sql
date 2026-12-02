-- Fase 28d (P-14): reversa de V11__tasa_proveedor_decimal_10_4.sql. Vuelve rate a DECIMAL(38,2) NULL DEFAULT NULL.
-- Volver a 2 decimales SÍ puede perder datos: si alguna tasa guardada después de la V11 tiene más de 2 decimales, la
-- reversa se DETIENE (SIGNAL) sin cambiar nada; hay que decidir con John qué hacer con esos valores antes de revertir.
-- La tabla tasas_respaldo_v11_negociador se conserva (borrarla a mano cuando ya no haga falta).
DROP PROCEDURE IF EXISTS v11nr_tasa_proveedor;

DELIMITER $$
CREATE PROCEDURE v11nr_tasa_proveedor()
BEGIN
  DECLARE v_n INT DEFAULT 0;
  SELECT COUNT(*) INTO v_n FROM indirect_funder_offer_supplier_quota WHERE rate <> ROUND(rate, 2);
  IF v_n > 0 THEN
    SET @v11nr_msg = CONCAT('Reversa V11 negociador detenida: ', v_n, ' tasas de más de 2 decimales (se perderían)');
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = @v11nr_msg;
  END IF;
  ALTER TABLE indirect_funder_offer_supplier_quota MODIFY COLUMN rate DECIMAL(38,2) NULL DEFAULT NULL;
END$$
DELIMITER ;

CALL v11nr_tasa_proveedor();
DROP PROCEDURE IF EXISTS v11nr_tasa_proveedor;
