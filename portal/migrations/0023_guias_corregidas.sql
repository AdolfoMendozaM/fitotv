-- «Corregir guía» para todas las teles: lo último que alguien eligió para cada canal.
-- [clave]: la del canal en la guía (su id de guía o su nombre normalizado), igual en todas las teles.
-- [alt]: la señal elegida («dirección de una guía pública|id» o «proveedor|id»; vacío: automática).
-- [correr]: minutos que se corre la hora. [guia]: cómo se llama esa señal (para mostrarla).
-- Al quitarla desde el portal queda como automática (alt vacío, correr 0), para que las teles regresen.
CREATE TABLE IF NOT EXISTS guias_corregidas (
  clave TEXT PRIMARY KEY,
  alt TEXT NOT NULL DEFAULT '',
  guia TEXT NOT NULL DEFAULT '',
  correr INTEGER NOT NULL DEFAULT 0,
  canal TEXT NOT NULL DEFAULT '',
  num INTEGER NOT NULL DEFAULT 0,
  quien TEXT NOT NULL DEFAULT '',
  cambiada INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS guias_corregidas_cambiada ON guias_corregidas (cambiada);
