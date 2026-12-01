-- Etiqueta en la portada de las películas y series («Recién agregado» o «Nuevo episodio») y su calidad
-- (HD o 4K). La etiqueta se quita sola a las 2 semanas de ponerse (etiqueta_desde).
ALTER TABLE peliculas ADD COLUMN etiqueta TEXT;
ALTER TABLE peliculas ADD COLUMN etiqueta_desde INTEGER;
ALTER TABLE peliculas ADD COLUMN calidad TEXT;

ALTER TABLE series ADD COLUMN etiqueta TEXT;
ALTER TABLE series ADD COLUMN etiqueta_desde INTEGER;
ALTER TABLE series ADD COLUMN calidad TEXT;
