-- «Películas del portal» por usuario: lo que se sube al portal (Películas y Series) solo lo ve quien lo tenga prendido.
-- Las cuentas que ya ven TV en vivo (con fuente o con listas) empiezan apagadas; las que solo ven películas siguen igual.
-- Las cuentas nuevas empiezan apagadas (se prende en Usuarios).
ALTER TABLE usuarios ADD COLUMN peliculas INTEGER NOT NULL DEFAULT 1;
UPDATE usuarios SET peliculas = 0
  WHERE cuenta_externa_id IS NOT NULL OR todas_listas = 1
     OR EXISTS (SELECT 1 FROM usuario_listas ul WHERE ul.usuario_id = usuarios.id);
