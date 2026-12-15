-- Hoja de Google: lo que hace falta para sus métricas.

-- Qué días vio algo cada usuario (lo anota la tarea de cada 15 minutos con las teles que se usaron).
CREATE TABLE IF NOT EXISTS actividad_dia (
  dia INTEGER NOT NULL,            -- días desde 1970, en hora de México
  usuario_id TEXT NOT NULL,
  PRIMARY KEY (dia, usuario_id)
);

-- Cada vez que se renueva a alguien (desde el portal o porque renovaste su línea).
CREATE TABLE IF NOT EXISTS renovados (
  usuario_id TEXT NOT NULL,
  cuando INTEGER NOT NULL,
  vence INTEGER NOT NULL,          -- su fecha nueva
  PRIMARY KEY (usuario_id, vence)
);

-- Las de antes salen de los WhatsApp de renovación que ya se dejaron en la cola (clave renovacion-<id>-<vence>).
INSERT OR IGNORE INTO renovados (usuario_id, cuando, vence)
  SELECT usuario_id, programado, CAST(substr(clave, 13 + length(usuario_id)) AS INTEGER)
  FROM avisos WHERE tipo = 'renovacion' AND clave LIKE 'renovacion-%';

-- Y los días que ya se saben: el último en que se usó cada tele.
INSERT OR IGNORE INTO actividad_dia (dia, usuario_id)
  SELECT CAST((vista - 21600000) / 86400000 AS INTEGER), usuario_id FROM teles;
