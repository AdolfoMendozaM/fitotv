-- Sinopsis en español (TMDB) y calificaciones (Rotten Tomatoes e IMDb, de OMDb) de cada título.
-- Solo agrega columnas: nada de lo anterior cambia.
ALTER TABLE tmdb_fondos ADD COLUMN sinopsis TEXT NOT NULL DEFAULT '';
ALTER TABLE tmdb_fondos ADD COLUMN imdb_id TEXT NOT NULL DEFAULT '';
ALTER TABLE tmdb_fondos ADD COLUMN rt TEXT NOT NULL DEFAULT '';          -- «92%» (Rotten Tomatoes)
ALTER TABLE tmdb_fondos ADD COLUMN imdb_nota TEXT NOT NULL DEFAULT '';   -- «7.8» (IMDb)
ALTER TABLE tmdb_fondos ADD COLUMN calificado INTEGER;                   -- cuándo se preguntó a OMDb
