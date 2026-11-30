# Canales: cómo funciona, cómo se publica y cómo regresar

Portal (Canales) → D1 (`canales`, `categorias`, `ajustes`) → Worker `fitotv-playlist` → `/playlist.m3u` → teles.
El video nunca pasa por Cloudflare: la lista solo trae las direcciones.

## Qué hay en el repositorio

| Archivo | Qué hace |
|---|---|
| `portal/migrations/0003_canales.sql` | Tablas nuevas `categorias`, `canales`, `ajustes` y las 8 categorías iniciales. Solo agrega (`IF NOT EXISTS`, `INSERT OR IGNORE`). |
| `portal/src/canales.js` | Rutas `/admin/api/canales…` y `/admin/api/categorias…` (misma sesión y cabecera `x-fitotv` del portal), prueba de señales sin SSRF, importar, exportar, llave de la lista. |
| `portal/src/portal.html` | Sección **Canales**: tablero, editar, importar con vista previa y categorías. |
| `portal/src/index.js` | Conecta las rutas de Canales. `pedirLista()` usa el Service Binding `PLAYLIST` para la lista propia. |
| `portal/wrangler.toml` | Bindings `DB` (D1 `fitotv`) y `PLAYLIST` (Worker `fitotv-playlist`). |
| `playlist/src/index.js`, `playlist/src/m3u.js` | El Worker `fitotv-playlist`: arma la lista con los canales activos (orden de categoría y luego el del canal). Si no hay ninguno contesta 503 (las teles se quedan con su copia). |
| `playlist/wrangler.toml` | Binding `DB` a la misma base `fitotv`. |
| `.github/workflows/portal.yml` | Publica el portal y aplica las migraciones. |
| `.github/workflows/playlist.yml` | Publica `fitotv-playlist`, **solo si ya hay canales activos** en el portal. |

Todo se publica desde GitHub. Lo que se cambie a mano en el editor de Cloudflare se pierde en la siguiente publicación.

## Primera vez (en este orden)

1. Se publica el portal (migración 0003 incluida). El Worker `fitotv-playlist` de antes sigue sirviendo la misma lista.
2. En el portal: **Canales → Importar mi lista actual** → revisar la vista previa → Importar.
3. Se publica `fitotv-playlist` (flujo *Lista FitoTV*). Desde ahí la lista sale de lo que guardes en Canales.
4. Opcional: **Hacerla privada**. La lista pide una llave (`?k=`); las listas del portal que apuntan a ella se actualizan solas y las teles reciben la dirección nueva en su siguiente revisión de la cuenta. La dirección sin llave sigue sirviendo una hora.

## Respaldo y regresar

- **Datos**: D1 Time Travel (plan gratis: 7 días). Ver el punto al que regresar y restaurar:
  `npx wrangler d1 time-travel info fitotv --timestamp=<fecha ISO>` y `npx wrangler d1 time-travel restore fitotv --bookmark=<bookmark>`.
  Al restaurar te da otro bookmark para deshacerlo. (No se guarda un respaldo en GitHub porque el repositorio es público y la base tiene teléfonos de los usuarios.)
- **Código**: revertir el commit en GitHub vuelve a publicar la versión anterior. Las tablas nuevas no estorban al código viejo.
- **Lista**: Cloudflare guarda las versiones del Worker; en *Workers → fitotv-playlist → Deployments* se puede regresar a una anterior.
- **Llave**: *Quitar llave* en Canales deja la lista como antes (sin llave).

## Pruebas

Local, con las dos partes y la misma base:

```sh
cd portal && npx wrangler d1 migrations apply fitotv --local --persist-to /tmp/fstate
(cd ../playlist && npx wrangler dev --port 8788 --inspector-port 9230 --persist-to /tmp/fstate)   # .dev.vars: GRACIA_MS="0"
npx wrangler dev --port 8787 --persist-to /tmp/fstate                                              # .dev.vars: ADMIN_CLAVE, GUIA_TOKEN
node prueba.mjs     # lo de antes (cuentas, listas, vigencias, avisos) y Canales, de punta a punta
```

`prueba.mjs` revisa, entre otras cosas: sesión y cabecera obligatorias, validaciones, que un salto de línea en un nombre no meta renglones en la lista, orden por categoría, apagar/encender, arrastrar, importar, que no se puedan probar direcciones de la red local (SSRF), exportar, y la llave (sin llave no, con llave sí, cambiar, quitar).
