-- Si el tráiler de TMDB está en español (para preferirlo al del proveedor, que suele venir en inglés).
-- Los tráilers ya guardados se vuelven a buscar para preferir los de español latino.
ALTER TABLE tmdb_fondos ADD COLUMN trailer_es INTEGER;
UPDATE tmdb_fondos SET trailer = NULL;
