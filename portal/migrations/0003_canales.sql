-- Canales: el catálogo que arma la lista de FitoTV (Worker fitotv-playlist).
-- Solo agrega tablas nuevas; no toca usuarios, listas, vigencias ni avisos.
-- Se puede correr más de una vez sin duplicar nada.

CREATE TABLE IF NOT EXISTS categorias (
  id TEXT PRIMARY KEY,
  nombre TEXT NOT NULL UNIQUE,
  orden INTEGER NOT NULL DEFAULT 0,       -- orden en que salen los grupos en la lista
  creada INTEGER NOT NULL
);

CREATE TABLE IF NOT EXISTS canales (
  id TEXT PRIMARY KEY,                     -- permanente: no cambia aunque cambie su señal o su nombre
  nombre TEXT NOT NULL,
  url TEXT NOT NULL,                       -- la señal autorizada
  logo TEXT NOT NULL DEFAULT '',
  categoria_id TEXT,                       -- vacío: sale en "Otros"
  tvg_id TEXT NOT NULL DEFAULT '',         -- para la guía
  pais TEXT NOT NULL DEFAULT '',           -- dos letras: MX, US…
  orden INTEGER NOT NULL DEFAULT 0,
  activo INTEGER NOT NULL DEFAULT 1,
  senal TEXT NOT NULL DEFAULT 'sin_revisar',   -- ok | falla | sin_revisar
  senal_detalle TEXT NOT NULL DEFAULT '',
  origen TEXT NOT NULL DEFAULT '',             -- publica | permiso | licencia | otro
  origen_nota TEXT NOT NULL DEFAULT '',        -- de dónde sale y por qué se puede usar
  creado INTEGER NOT NULL,
  cambiado INTEGER NOT NULL,
  revisado INTEGER                             -- última prueba de la señal
);
CREATE INDEX IF NOT EXISTS canales_orden ON canales (orden);
CREATE INDEX IF NOT EXISTS canales_categoria ON canales (categoria_id);

-- Ajustes sueltos (por ahora, la llave de la lista).
CREATE TABLE IF NOT EXISTS ajustes (
  clave TEXT PRIMARY KEY,
  valor TEXT NOT NULL
);

INSERT OR IGNORE INTO categorias (id, nombre, orden, creada) VALUES
  ('tv-abierta', 'Televisión abierta mexicana', 1, CAST(strftime('%s', 'now') AS INTEGER) * 1000),
  ('noticias', 'Noticias', 2, CAST(strftime('%s', 'now') AS INTEGER) * 1000),
  ('deportes', 'Deportes', 3, CAST(strftime('%s', 'now') AS INTEGER) * 1000),
  ('entretenimiento', 'Entretenimiento', 4, CAST(strftime('%s', 'now') AS INTEGER) * 1000),
  ('documentales', 'Documentales', 5, CAST(strftime('%s', 'now') AS INTEGER) * 1000),
  ('infantiles', 'Infantiles', 6, CAST(strftime('%s', 'now') AS INTEGER) * 1000),
  ('musica', 'Música', 7, CAST(strftime('%s', 'now') AS INTEGER) * 1000),
  ('internacionales', 'Canales internacionales', 8, CAST(strftime('%s', 'now') AS INTEGER) * 1000);
