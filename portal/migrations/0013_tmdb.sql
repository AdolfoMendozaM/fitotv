-- Fotos horizontales encontradas en TMDB para Novedades (solo la dirección; la imagen la pide la tele a TMDB).
-- Solo agrega: nada de lo anterior cambia.
CREATE TABLE IF NOT EXISTS tmdb_fondos (
  clave TEXT PRIMARY KEY,          -- peli|serie : título limpio : año
  fondo TEXT NOT NULL DEFAULT '',  -- '' si no se encontró (se vuelve a buscar a los 30 días)
  tmdb_id INTEGER,
  buscado INTEGER NOT NULL
);
