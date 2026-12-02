-- Fuentes autenticadas (fase 3). Solo agrega: nada de lo anterior cambia de nombre ni se borra, así que
-- la versión anterior del portal sigue funcionando con esta migración ya aplicada.

-- Cada servidor con su autorización. Sin autorización se puede revisar, pero no asignar a nadie.
CREATE TABLE IF NOT EXISTS fuentes (
  id TEXT PRIMARY KEY,
  nombre TEXT NOT NULL,
  servidor TEXT NOT NULL,                      -- http(s)://host[:puerto][/ruta]
  autorizacion TEXT NOT NULL DEFAULT '',       -- '' (falta) | prueba | propia | contrato
  nota TEXT NOT NULL DEFAULT '',               -- comprobante o nota del permiso
  max_conexiones INTEGER NOT NULL DEFAULT 3,   -- las que permite por cuenta
  comparte INTEGER NOT NULL DEFAULT 0,         -- 1: una misma cuenta puede ir en varias cuentas de FitoTV
  activa INTEGER NOT NULL DEFAULT 1,
  estado TEXT NOT NULL DEFAULT 'sin revisar',  -- funciona | no responde | por fuera | sin revisar
  revisada INTEGER,
  creada INTEGER NOT NULL
);

-- Usuario y contraseña de reproducción de cada usuario de FitoTV. La contraseña va cifrada (AES-GCM con
-- el secreto FUENTES_LLAVE del Worker): en D1 nunca queda en claro.
CREATE TABLE IF NOT EXISTS cuentas_externas (
  id TEXT PRIMARY KEY,
  usuario_id TEXT NOT NULL,
  fuente_id TEXT NOT NULL,
  usuario TEXT NOT NULL,
  clave_cifrada TEXT NOT NULL,
  max_conexiones INTEGER NOT NULL DEFAULT 3,   -- nunca más que la fuente
  vence INTEGER,                               -- ms; vacío si no se sabe o no vence
  vence_por TEXT,                              -- quién lo dijo: a mano, el portal o una tele
  vence_confirmado INTEGER,
  estado TEXT NOT NULL DEFAULT 'sin revisar',  -- funciona | vencida | suspendida | no responde | sin revisar
  revisada INTEGER,
  creada INTEGER NOT NULL,
  cambiada INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS cuentas_externas_fuente ON cuentas_externas (fuente_id, usuario);
CREATE INDEX IF NOT EXISTS cuentas_externas_usuario ON cuentas_externas (usuario_id);

-- Qué cuenta externa usa cada usuario de FitoTV (vacía: solo listas M3U, como hasta ahora).
ALTER TABLE usuarios ADD COLUMN cuenta_externa_id TEXT;

-- Las teles que están reproduciendo de cada cuenta externa. Una tele que deja de mandar su latido
-- por 90 s se da por terminada. Se guarda el nombre de lo que ve, nunca su dirección.
CREATE TABLE IF NOT EXISTS reproducciones (
  id TEXT PRIMARY KEY,
  cuenta_externa_id TEXT NOT NULL,
  usuario_id TEXT NOT NULL,
  tele_id TEXT NOT NULL,
  perfil_id TEXT,
  contenido TEXT NOT NULL DEFAULT '',
  inicio INTEGER NOT NULL,
  latido INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS reproducciones_cuenta ON reproducciones (cuenta_externa_id, latido);
CREATE INDEX IF NOT EXISTS reproducciones_tele ON reproducciones (tele_id);

-- Canales, Películas y Series en el menú del portal (1 se ven, 0 ocultas) y el interruptor general:
-- mientras fuentes_activas sea 0, ninguna tele recibe fuentes ni se cuentan reproducciones.
INSERT OR IGNORE INTO ajustes (clave, valor) VALUES ('contenido_propio_visible', '1');
INSERT OR IGNORE INTO ajustes (clave, valor) VALUES ('fuentes_activas', '0');
