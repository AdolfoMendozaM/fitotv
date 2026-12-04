-- Como en la página de FitoTV: 3 teles por cuenta. Las que tenían 2 (lo de antes) suben a 3;
-- las que Fito dejó en 1 o subió a más se quedan como están.
UPDATE usuarios SET teles = 3 WHERE teles = 2;
