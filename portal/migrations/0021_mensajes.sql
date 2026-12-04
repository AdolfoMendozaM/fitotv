-- WhatsApp con la API de Meta: lo que tus amigos le escriben al número FitoTV y lo que tú les contestas.
-- Solo agrega tablas nuevas; no toca usuarios, vigencias, avisos ni listas.

CREATE TABLE IF NOT EXISTS mensajes (
  id TEXT PRIMARY KEY,
  telefono TEXT NOT NULL,                 -- con lada y sin el «1» de los celulares de México
  usuario_id TEXT,                        -- si es uno de tus usuarios
  nombre TEXT NOT NULL DEFAULT '',        -- el nombre que trae su WhatsApp (si no es usuario)
  direccion TEXT NOT NULL,                -- entra (te escribieron) | sale (tú contestaste)
  texto TEXT NOT NULL,
  via TEXT NOT NULL DEFAULT '',           -- whatsapp | portal (desde dónde contestaste)
  wa_id TEXT,
  estado TEXT NOT NULL DEFAULT '',        -- lo que salió: enviado | leido | error
  error TEXT,
  reenviado INTEGER NOT NULL DEFAULT 1,   -- lo que entra: ya te llegó a tu WhatsApp
  leido INTEGER NOT NULL DEFAULT 0,       -- lo que entra: ya lo viste o ya contestaste
  creado INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS mensajes_telefono ON mensajes (telefono, creado);
CREATE INDEX IF NOT EXISTS mensajes_wa ON mensajes (wa_id);
CREATE INDEX IF NOT EXISTS mensajes_por_reenviar ON mensajes (reenviado, creado);

-- Cada mensaje que FitoTV te pasa a ti, y de quién era: así, al deslizarlo, tu respuesta va a esa persona.
CREATE TABLE IF NOT EXISTS reenvios (
  wa_id TEXT PRIMARY KEY,
  telefono TEXT NOT NULL,
  creado INTEGER NOT NULL
);

-- Los mensajes que ya se tomaron (Meta a veces avisa dos veces del mismo).
CREATE TABLE IF NOT EXISTS wa_vistos (
  wa_id TEXT PRIMARY KEY,
  creado INTEGER NOT NULL
);
