-- Logos que se suben desde el portal (en lugar de un link). Los sirve el Worker fitotv-playlist en /logos/<canal>.
CREATE TABLE IF NOT EXISTS logos (
  canal_id TEXT PRIMARY KEY,
  tipo TEXT NOT NULL,            -- image/png | image/jpeg | image/webp | image/gif
  datos BLOB NOT NULL,
  ancho INTEGER,
  alto INTEGER,
  nombre TEXT NOT NULL DEFAULT '',
  cambiado INTEGER NOT NULL
);
