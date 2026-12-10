-- La lista «Canales»: la arma el portal con los canales de su pestaña Canales (propia = 1).
-- No se da de alta en Listas M3U; se prende y se apaga desde Canales y se elige en Usuarios como las demás.
ALTER TABLE listas ADD COLUMN propia INTEGER NOT NULL DEFAULT 0;
