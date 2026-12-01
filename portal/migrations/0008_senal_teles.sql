-- Lo que avisan las teles: cuándo se vio bien un canal, una película o un episodio, y cuándo
-- falló por el servidor (con su código). No se guarda qué tele ni qué usuario lo vio.
ALTER TABLE canales ADD COLUMN tele_ok INTEGER;
ALTER TABLE canales ADD COLUMN tele_falla INTEGER;
ALTER TABLE canales ADD COLUMN tele_falla_detalle TEXT;

ALTER TABLE peliculas ADD COLUMN tele_ok INTEGER;
ALTER TABLE peliculas ADD COLUMN tele_falla INTEGER;
ALTER TABLE peliculas ADD COLUMN tele_falla_detalle TEXT;

ALTER TABLE episodios ADD COLUMN tele_ok INTEGER;
ALTER TABLE episodios ADD COLUMN tele_falla INTEGER;
ALTER TABLE episodios ADD COLUMN tele_falla_detalle TEXT;
