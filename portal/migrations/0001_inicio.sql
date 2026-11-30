-- FitoTV (versión de lanzamiento): cuentas que da Fito, listas que manda Fito, perfiles en la cuenta.

-- Cada persona: entra con usuario y contraseña; el teléfono solo es para avisos por WhatsApp.
CREATE TABLE usuarios (
  id TEXT PRIMARY KEY,
  nombre TEXT NOT NULL,
  usuario TEXT NOT NULL UNIQUE,
  telefono TEXT NOT NULL DEFAULT '',
  avisos INTEGER NOT NULL DEFAULT 1,          -- aceptó avisos por WhatsApp
  clave_hash TEXT NOT NULL,
  clave_sal TEXT NOT NULL,
  cambiar_clave INTEGER NOT NULL DEFAULT 1,   -- al entrar la primera vez la cambia por una suya
  estado TEXT NOT NULL DEFAULT 'activo',      -- activo | pausado | baja
  prueba INTEGER NOT NULL DEFAULT 0,          -- 1: acceso de prueba de una hora
  prueba_inicio INTEGER,                      -- cuándo empezó la hora (al entrar por primera vez)
  vence INTEGER,                              -- hasta cuándo tiene acceso (ms)
  teles INTEGER NOT NULL DEFAULT 2,           -- cuántas teles puede tener conectadas
  todas_listas INTEGER NOT NULL DEFAULT 1,
  creado INTEGER NOT NULL
);

CREATE TABLE listas (
  id TEXT PRIMARY KEY,
  nombre TEXT NOT NULL,
  url TEXT NOT NULL,
  publicada INTEGER NOT NULL DEFAULT 1,
  orden INTEGER NOT NULL DEFAULT 0,
  canales INTEGER NOT NULL DEFAULT 0,
  revisada INTEGER,
  estado TEXT NOT NULL DEFAULT 'sin revisar',  -- funciona | no responde | sin revisar
  creada INTEGER NOT NULL
);

-- Las listas de quien no ve "todas".
CREATE TABLE usuario_listas (
  usuario_id TEXT NOT NULL,
  lista_id TEXT NOT NULL,
  PRIMARY KEY (usuario_id, lista_id)
);

-- Cada tele con la sesión abierta.
CREATE TABLE teles (
  id TEXT PRIMARY KEY,
  usuario_id TEXT NOT NULL,
  token_hash TEXT NOT NULL UNIQUE,
  nombre TEXT NOT NULL DEFAULT 'Tele',
  modelo TEXT NOT NULL DEFAULT '',
  creada INTEGER NOT NULL,
  vista INTEGER NOT NULL,
  viendo TEXT NOT NULL DEFAULT '',
  viendo_desde INTEGER
);
CREATE INDEX teles_usuario ON teles (usuario_id);

-- Entrar con el celular: la tele muestra un código y espera a que alguien lo apruebe.
CREATE TABLE codigos_tele (
  codigo TEXT PRIMARY KEY,
  creado INTEGER NOT NULL,
  nombre TEXT NOT NULL DEFAULT 'Tele',
  modelo TEXT NOT NULL DEFAULT '',
  token TEXT,
  usuario_id TEXT
);

CREATE TABLE perfiles (
  id TEXT PRIMARY KEY,
  usuario_id TEXT NOT NULL,
  nombre TEXT NOT NULL,
  avatar TEXT NOT NULL DEFAULT '',
  infantil INTEGER NOT NULL DEFAULT 0,
  lista_id TEXT,
  creado INTEGER NOT NULL,
  cambiado INTEGER NOT NULL,
  borrado INTEGER NOT NULL DEFAULT 0
);
CREATE INDEX perfiles_usuario ON perfiles (usuario_id);

-- Favoritos, Sigue viendo, recientes… de cada perfil (como los guarda la tele).
CREATE TABLE perfil_datos (
  perfil_id TEXT PRIMARY KEY,
  datos TEXT NOT NULL,
  cambiado INTEGER NOT NULL
);

-- Avisos por WhatsApp: los que se mandaron y los que faltan.
CREATE TABLE avisos (
  id TEXT PRIMARY KEY,
  usuario_id TEXT NOT NULL,
  tipo TEXT NOT NULL,
  clave TEXT NOT NULL UNIQUE,      -- para no mandar dos veces el mismo
  datos TEXT NOT NULL,             -- lo que va en el mensaje (JSON)
  programado INTEGER NOT NULL,
  estado TEXT NOT NULL DEFAULT 'pendiente',   -- pendiente | enviado | leido | error | apagado
  enviado INTEGER,
  error TEXT,
  wa_id TEXT
);
CREATE INDEX avisos_usuario ON avisos (usuario_id);
CREATE INDEX avisos_pendientes ON avisos (estado, programado);

CREATE TABLE avisos_config (
  tipo TEXT PRIMARY KEY,
  activo INTEGER NOT NULL DEFAULT 1
);

CREATE TABLE sesiones_admin (
  token_hash TEXT PRIMARY KEY,
  creada INTEGER NOT NULL
);

CREATE TABLE intentos (
  clave TEXT PRIMARY KEY,
  cuantos INTEGER NOT NULL,
  desde INTEGER NOT NULL
);
