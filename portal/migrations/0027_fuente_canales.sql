-- La guía de la Fuente para el Roku.
-- El Roku, desde la casa de quien la usa, manda una vez al día la lista de canales de su Fuente:
-- solo número de canal, grupo, id de guía y nombre (nunca direcciones ni contraseñas). GitHub la pide
-- cada hora (con su token), arma la guía con las guías públicas y la deja en la rama «guias-listas».
-- Así GitHub nunca entra al proveedor.
-- [texto]: «FITOTV-FUENTE 1», luego «#g<TAB>n<TAB>grupo» y «stream<TAB>n<TAB>id de guía<TAB>nombre».
-- [firma]: la que manda el Roku (si no cambió, no se vuelve a guardar).
CREATE TABLE IF NOT EXISTS fuente_canales (
  fuente_id TEXT PRIMARY KEY,
  texto TEXT NOT NULL,
  firma TEXT NOT NULL DEFAULT '',
  cuantos INTEGER NOT NULL DEFAULT 0,
  subida INTEGER NOT NULL
);
