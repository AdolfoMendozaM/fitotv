-- El aviso de 401/403 decía que la señal solo se ve desde ciertas conexiones, «como la de tu casa».
-- No es así: el servidor rechaza al portal, pero en las teles sí se ve. Se cambia el texto ya guardado.
UPDATE canales SET senal_detalle = REPLACE(REPLACE(senal_detalle,
    'No se pudo revisar desde fuera: el servidor solo deja ver la señal desde ciertas conexiones, como la de tu casa (',
    'El portal no pudo revisarlo porque este servidor no lo deja entrar ('),
    '). Si en VLC o en tu tele se ve, está bien;',
    '), aunque en las teles sí puede verse. Si se ve en tu tele o en VLC, está bien;')
  WHERE senal_detalle LIKE 'No se pudo revisar desde fuera:%';

UPDATE peliculas SET senal_detalle = REPLACE(REPLACE(senal_detalle,
    'No se pudo revisar desde fuera: el servidor solo deja ver la señal desde ciertas conexiones, como la de tu casa (',
    'El portal no pudo revisarlo porque este servidor no lo deja entrar ('),
    '). Si en VLC o en tu tele se ve, está bien;',
    '), aunque en las teles sí puede verse. Si se ve en tu tele o en VLC, está bien;')
  WHERE senal_detalle LIKE 'No se pudo revisar desde fuera:%';

UPDATE episodios SET senal_detalle = REPLACE(REPLACE(senal_detalle,
    'No se pudo revisar desde fuera: el servidor solo deja ver la señal desde ciertas conexiones, como la de tu casa (',
    'El portal no pudo revisarlo porque este servidor no lo deja entrar ('),
    '). Si en VLC o en tu tele se ve, está bien;',
    '), aunque en las teles sí puede verse. Si se ve en tu tele o en VLC, está bien;')
  WHERE senal_detalle LIKE 'No se pudo revisar desde fuera:%';
