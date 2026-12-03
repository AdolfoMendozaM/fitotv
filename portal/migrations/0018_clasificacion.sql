-- La clasificación por edad («13+») y los géneros en español de TMDB, para la línea de datos bajo el logo.
ALTER TABLE tmdb_fondos ADD COLUMN clasif TEXT;
ALTER TABLE tmdb_fondos ADD COLUMN generos TEXT;
