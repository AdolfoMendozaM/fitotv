-- Logos de los títulos, fotos sin letras y fechas (estreno y último episodio) de TMDB.
-- «detalle»: cuándo se pidieron por última vez (las series se revisan una vez al día).
ALTER TABLE tmdb_fondos ADD COLUMN logo TEXT;
ALTER TABLE tmdb_fondos ADD COLUMN poster_limpio TEXT;
ALTER TABLE tmdb_fondos ADD COLUMN estreno TEXT;
ALTER TABLE tmdb_fondos ADD COLUMN ultimo TEXT;
ALTER TABLE tmdb_fondos ADD COLUMN detalle INTEGER;
