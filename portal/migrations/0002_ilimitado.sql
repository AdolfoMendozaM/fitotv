-- Acceso ilimitado: no vence y no le llegan recordatorios.
ALTER TABLE usuarios ADD COLUMN ilimitado INTEGER NOT NULL DEFAULT 0;
