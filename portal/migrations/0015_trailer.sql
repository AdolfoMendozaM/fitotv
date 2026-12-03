-- Tráiler de YouTube de TMDB para lo que el proveedor no trae con tráiler (vacío si no hay; sin valor si
-- todavía no se buscó). Solo agrega una columna: nada de lo anterior cambia.
ALTER TABLE tmdb_fondos ADD COLUMN trailer TEXT;
