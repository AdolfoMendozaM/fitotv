-- La app de Roku (la de la tienda) solo recibe las listas marcadas «En Roku»; las demás siguen llegando a la onn y
-- al Fire TV como siempre. El ajuste «fuentes_roku» (en ajustes, apagado si no existe) decide si las fuentes
-- autenticadas también llegan al Roku.
ALTER TABLE listas ADD COLUMN roku INTEGER NOT NULL DEFAULT 0;
