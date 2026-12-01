-- Películas y Series: el catálogo VOD que el portal entrega a las teles en /api/catalogo.
-- Solo agrega tablas nuevas; no toca canales, listas, usuarios, vigencias, avisos ni logos.
-- Se puede correr más de una vez sin duplicar nada.

-- Las filas de Películas y Series en la tele (aparte de las categorías de canales).
CREATE TABLE IF NOT EXISTS vod_categorias (
  id TEXT PRIMARY KEY,
  nombre TEXT NOT NULL UNIQUE,
  orden INTEGER NOT NULL DEFAULT 0,
  infantil INTEGER NOT NULL DEFAULT 0,    -- 1: la ven los perfiles infantiles
  creada INTEGER NOT NULL
);

-- Etiquetas de cada título (varias por título).
CREATE TABLE IF NOT EXISTS generos (
  id TEXT PRIMARY KEY,
  nombre TEXT NOT NULL UNIQUE,
  creado INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS titulo_generos (
  titulo_id TEXT NOT NULL,                -- id de una película o de una serie
  genero_id TEXT NOT NULL,
  PRIMARY KEY (titulo_id, genero_id)
);
CREATE INDEX IF NOT EXISTS titulo_generos_genero ON titulo_generos (genero_id);

CREATE TABLE IF NOT EXISTS peliculas (
  id TEXT PRIMARY KEY,                    -- permanente: la tele guarda el progreso con él
  titulo TEXT NOT NULL,
  anio INTEGER,
  duracion INTEGER,                       -- minutos
  sinopsis TEXT NOT NULL DEFAULT '',
  categoria_id TEXT,
  portada TEXT NOT NULL DEFAULT '',       -- link o /img/<id>/portada
  fondo TEXT NOT NULL DEFAULT '',
  video TEXT NOT NULL,                    -- link autorizado; el video no pasa por Cloudflare
  activo INTEGER NOT NULL DEFAULT 1,
  orden INTEGER NOT NULL DEFAULT 0,
  senal TEXT NOT NULL DEFAULT 'sin_revisar',
  senal_detalle TEXT NOT NULL DEFAULT '',
  revisado INTEGER,
  origen TEXT NOT NULL DEFAULT '',
  origen_nota TEXT NOT NULL DEFAULT '',
  creado INTEGER NOT NULL,
  cambiado INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS peliculas_orden ON peliculas (categoria_id, orden);

CREATE TABLE IF NOT EXISTS series (
  id TEXT PRIMARY KEY,
  titulo TEXT NOT NULL,
  anio INTEGER,
  anio_fin INTEGER,
  sinopsis TEXT NOT NULL DEFAULT '',
  categoria_id TEXT,
  portada TEXT NOT NULL DEFAULT '',
  fondo TEXT NOT NULL DEFAULT '',
  activo INTEGER NOT NULL DEFAULT 1,
  orden INTEGER NOT NULL DEFAULT 0,
  origen TEXT NOT NULL DEFAULT '',
  origen_nota TEXT NOT NULL DEFAULT '',
  creado INTEGER NOT NULL,
  cambiado INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS series_orden ON series (categoria_id, orden);

CREATE TABLE IF NOT EXISTS temporadas (
  id TEXT PRIMARY KEY,
  serie_id TEXT NOT NULL,
  numero INTEGER NOT NULL,
  nombre TEXT NOT NULL DEFAULT '',
  anio INTEGER,
  portada TEXT NOT NULL DEFAULT '',
  orden INTEGER NOT NULL DEFAULT 0,
  creada INTEGER NOT NULL,
  UNIQUE (serie_id, numero)
);

CREATE TABLE IF NOT EXISTS episodios (
  id TEXT PRIMARY KEY,                    -- permanente: la tele guarda el progreso con él
  serie_id TEXT NOT NULL,
  temporada_id TEXT NOT NULL,
  numero INTEGER NOT NULL,
  titulo TEXT NOT NULL DEFAULT '',
  descripcion TEXT NOT NULL DEFAULT '',
  duracion INTEGER,
  imagen TEXT NOT NULL DEFAULT '',
  video TEXT NOT NULL,
  activo INTEGER NOT NULL DEFAULT 1,
  senal TEXT NOT NULL DEFAULT 'sin_revisar',
  senal_detalle TEXT NOT NULL DEFAULT '',
  revisado INTEGER,
  creado INTEGER NOT NULL,
  cambiado INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS episodios_temporada ON episodios (temporada_id, numero);
CREATE INDEX IF NOT EXISTS episodios_serie ON episodios (serie_id);

-- Portadas, fondos e imágenes de episodio subidas desde el portal (ya achicadas en el navegador).
-- Las sirve el portal en /img/<dueño>/<rol>.
CREATE TABLE IF NOT EXISTS imagenes (
  id TEXT PRIMARY KEY,                    -- <dueño>:<rol>
  dueno TEXT NOT NULL,
  rol TEXT NOT NULL,                      -- portada | fondo | imagen
  tipo TEXT NOT NULL,
  datos BLOB NOT NULL,
  ancho INTEGER,
  alto INTEGER,
  nombre TEXT NOT NULL DEFAULT '',
  cambiado INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS imagenes_dueno ON imagenes (dueno);

INSERT OR IGNORE INTO vod_categorias (id, nombre, orden, infantil, creada) VALUES
  ('estrenos', 'Estrenos', 1, 0, CAST(strftime('%s', 'now') AS INTEGER) * 1000),
  ('accion', 'Acción', 2, 0, CAST(strftime('%s', 'now') AS INTEGER) * 1000),
  ('comedia', 'Comedia', 3, 0, CAST(strftime('%s', 'now') AS INTEGER) * 1000),
  ('drama', 'Drama', 4, 0, CAST(strftime('%s', 'now') AS INTEGER) * 1000),
  ('suspenso', 'Suspenso', 5, 0, CAST(strftime('%s', 'now') AS INTEGER) * 1000),
  ('documentales-vod', 'Documentales', 6, 0, CAST(strftime('%s', 'now') AS INTEGER) * 1000),
  ('infantiles-vod', 'Infantiles', 7, 1, CAST(strftime('%s', 'now') AS INTEGER) * 1000);

INSERT OR IGNORE INTO generos (id, nombre, creado) VALUES
  ('drama', 'Drama', CAST(strftime('%s', 'now') AS INTEGER) * 1000),
  ('comedia', 'Comedia', CAST(strftime('%s', 'now') AS INTEGER) * 1000),
  ('accion', 'Acción', CAST(strftime('%s', 'now') AS INTEGER) * 1000),
  ('suspenso', 'Suspenso', CAST(strftime('%s', 'now') AS INTEGER) * 1000),
  ('romance', 'Romance', CAST(strftime('%s', 'now') AS INTEGER) * 1000),
  ('animacion', 'Animación', CAST(strftime('%s', 'now') AS INTEGER) * 1000),
  ('familia', 'Familia', CAST(strftime('%s', 'now') AS INTEGER) * 1000),
  ('aventura', 'Aventura', CAST(strftime('%s', 'now') AS INTEGER) * 1000),
  ('documental', 'Documental', CAST(strftime('%s', 'now') AS INTEGER) * 1000),
  ('terror', 'Terror', CAST(strftime('%s', 'now') AS INTEGER) * 1000),
  ('ciencia-ficcion', 'Ciencia ficción', CAST(strftime('%s', 'now') AS INTEGER) * 1000),
  ('crimen', 'Crimen', CAST(strftime('%s', 'now') AS INTEGER) * 1000);
