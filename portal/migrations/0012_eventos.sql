-- Eventos que Fito agrega a mano desde el portal (partidos, conciertos, especiales). Solo agrega: nada de lo
-- anterior cambia, así que la versión anterior del portal sigue funcionando con esta migración aplicada.
-- Los que la app encuentra sola en la guía no se guardan aquí: cada tele los busca en su guía.
CREATE TABLE IF NOT EXISTS eventos (
  id TEXT PRIMARY KEY,
  titulo TEXT NOT NULL,
  canal TEXT NOT NULL,                         -- el nombre del canal; la tele lo busca en sus listas
  tipo TEXT NOT NULL DEFAULT '',               -- Partido, Pelea, Carrera, Concierto, Evento especial…
  inicio INTEGER NOT NULL,                     -- ms
  fin INTEGER NOT NULL,                        -- ms
  en_fila INTEGER NOT NULL DEFAULT 1,          -- casilla ①: fila «En vivo y más tarde»
  en_novedades INTEGER NOT NULL DEFAULT 0,     -- casilla ②: en grande en Novedades
  imagen_fila TEXT NOT NULL DEFAULT '',        -- 16:9 (1920 × 1080)
  imagen_novedades TEXT NOT NULL DEFAULT '',   -- alargada (3200 × 900)
  creado INTEGER NOT NULL,
  cambiado INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS eventos_fin ON eventos (fin);
