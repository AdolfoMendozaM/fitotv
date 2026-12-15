-- «Igual que su línea»: el acceso a SAGA+ copia solo la fecha y hora de la línea de su proveedor.
-- Apagado en las cuentas que ya existen (nada cambia hasta que lo prendas); prendido en las nuevas con línea.
ALTER TABLE usuarios ADD COLUMN sigue_linea INTEGER NOT NULL DEFAULT 0;
