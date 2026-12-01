-- Lo que encuentra GitHub cada 3 horas para cada canal de la lista de FitoTV (por el nombre):
-- el logo real del canal (de otra de tus listas o de su guía) y su guía (id, de qué guía y si fue
-- por el nombre o por su TVG-ID). El logo automático solo se usa si el canal no tiene logo propio.
ALTER TABLE canales ADD COLUMN logo_auto TEXT;
ALTER TABLE canales ADD COLUMN guia_auto TEXT;
ALTER TABLE canales ADD COLUMN guia_fuente TEXT;
ALTER TABLE canales ADD COLUMN guia_como TEXT;
ALTER TABLE canales ADD COLUMN auto_revisado INTEGER;
