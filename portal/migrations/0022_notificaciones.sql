-- Notificaciones del portal en tus compus y celulares (Web Push). Solo agrega tablas nuevas.

-- Cada navegador donde prendiste las notificaciones.
CREATE TABLE IF NOT EXISTS push_subs (
  endpoint TEXT PRIMARY KEY,              -- la dirección que dio el navegador para avisarle
  p256dh TEXT NOT NULL,
  auth TEXT NOT NULL,
  nombre TEXT NOT NULL DEFAULT '',        -- «Chrome en Windows», para reconocerla
  creado INTEGER NOT NULL,
  visto INTEGER NOT NULL DEFAULT 0,       -- hasta cuándo ya le contó el portal lo nuevo
  error TEXT
);

-- Lo que se avisó (el navegador lo pide al llegarle el aviso). Se borra solo a los 30 días.
CREATE TABLE IF NOT EXISTS push_notas (
  id TEXT PRIMARY KEY,
  titulo TEXT NOT NULL,
  texto TEXT NOT NULL,
  ruta TEXT NOT NULL DEFAULT '',
  tipo TEXT NOT NULL DEFAULT 'aviso',
  creado INTEGER NOT NULL,
  para TEXT                               -- solo para un navegador (la prueba); vacío: para todos
);
CREATE INDEX IF NOT EXISTS push_notas_creado ON push_notas (creado);
