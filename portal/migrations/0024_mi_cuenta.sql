-- Mi cuenta: el portal donde tus amigos ven su vigencia, piden renovar y cambian su contraseña, sus perfiles y sus teles.

-- Sesiones de Mi cuenta (en el navegador; las de las teles siguen en «teles»).
CREATE TABLE IF NOT EXISTS sesiones_cuenta (
  token_hash TEXT PRIMARY KEY,
  usuario_id TEXT NOT NULL,
  creada INTEGER NOT NULL,
  vista INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS sesiones_cuenta_usuario ON sesiones_cuenta (usuario_id);

-- El código que le llega por WhatsApp para cambiar la contraseña que olvidó (uno a la vez, vence en 10 minutos).
CREATE TABLE IF NOT EXISTS codigos_clave (
  usuario_id TEXT PRIMARY KEY,
  codigo_hash TEXT NOT NULL,
  creado INTEGER NOT NULL,
  intentos INTEGER NOT NULL DEFAULT 0
);

-- Lo que pidió renovar. Sigue pendiente mientras su fecha no cambie (cuando le extiendes el acceso, ya no se muestra).
CREATE TABLE IF NOT EXISTS renovaciones (
  usuario_id TEXT PRIMARY KEY,
  plan TEXT NOT NULL,                     -- 1m | 3m | 6m | 9m | 1a
  pedida INTEGER NOT NULL,
  vence_antes INTEGER                     -- su fecha cuando lo pidió
);
