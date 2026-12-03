-- Reparto (5 nombres) y dirección de TMDB, para la ficha cuando el proveedor no los trae.
ALTER TABLE tmdb_fondos ADD COLUMN reparto TEXT;
ALTER TABLE tmdb_fondos ADD COLUMN direccion TEXT;
