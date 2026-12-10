-- Dónde se ve cada película: «android» (onn, Google TV y Fire TV) y/o «roku» (la app de la tienda), separadas por coma.
-- Las que ya existen siguen como hoy: solo en Android.
ALTER TABLE peliculas ADD COLUMN plataformas TEXT NOT NULL DEFAULT 'android';
