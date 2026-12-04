-- Top 10 en FitoTV: qué película o serie vio cada perfil, una vez por día (para contar cuántos perfiles
-- distintos la vieron en la semana). Del perfil solo se guarda una huella: no su nombre ni de qué cuenta es.
-- Se borra sola a los 8 días. Solo agrega: nada de lo anterior cambia.
CREATE TABLE IF NOT EXISTS top_vistas (
  clave TEXT NOT NULL,             -- peli|serie : título limpio : año (igual que en tmdb_fondos)
  perfil TEXT NOT NULL,            -- huella del perfil
  dia INTEGER NOT NULL,            -- días desde 1970, en hora de México
  nombre TEXT NOT NULL DEFAULT '', -- como lo trae la lista (solo para mostrarlo en el portal)
  tmdb_id INTEGER,
  PRIMARY KEY (clave, perfil, dia)
);
CREATE INDEX IF NOT EXISTS top_vistas_dia ON top_vistas (dia);
