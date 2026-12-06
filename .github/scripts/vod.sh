#!/usr/bin/env bash
# Recorrido de Películas y Series del portal en la versión de lanzamiento: el portal en la compu (wrangler)
# con películas y series cargadas, y la app mostrándolas en Inicio, Películas, Series y Buscar,
# reproduciendo una, guardando «Sigue viendo» y recibiendo una película nueva sin reinstalar nada.
set -u
OUT=recorrido
mkdir -p "$OUT"
PKG=com.fitotv.familia.dev
F="$OUT/vod.txt"
: > "$F"
note() { echo "$*" | tee -a "$F"; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; echo "captura $1"; }
key() { adb shell input keyevent "$@"; sleep 0.9; }
texts() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml 2>/dev/null | grep -o 'text="[^"]*"' | sed 's/text="//;s/"$//' | grep -v '^$' | tr '\n' '|'; echo; }
screen_has() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml 2>/dev/null | grep -q "$1"; }
wait_text() {
  for i in $(seq 1 "${2:-60}"); do
    if screen_has "$1"; then note "En pantalla: '$1' (${i} s)"; return 0; fi
    sleep 1
  done
  note "NO apareció: '$1'"; return 1
}
type_in() { key KEYCODE_DPAD_CENTER; sleep 1; adb shell input text "$1"; sleep 0.6; key KEYCODE_BACK; sleep 0.6; }
menu() { for i in 1 2 3 4 5 6 7; do key KEYCODE_DPAD_LEFT; done; for i in 1 2 3 4 5 6; do key KEYCODE_DPAD_UP; done; for i in $(seq 1 "$1"); do key KEYCODE_DPAD_DOWN; done; key KEYCODE_DPAD_CENTER; sleep 3; }

# ---------------------------------------------------------------- portadas y fondos de prueba
colores=("0x3de0be:0x0d2d5e" "0xff9a3d:0x5b1e6e" "0xff4a4a:0x1a0a14" "0x9db2ff:0x1b2a6b" "0xffc53d:0x3d2a0a" "0xf48fb1:0x2b0d1e" "0xaed581:0x10301a" "0x7fb3d5:0x12355b")
for i in 0 1 2 3 4 5 6 7; do
  a=${colores[$i]%%:*}; b=${colores[$i]##*:}
  ffmpeg -y -loglevel error -f lavfi -i "gradients=s=1280x720:c0=$a:c1=$b:x0=900:y0=180:x1=120:y1=700" -frames:v 1 /tmp/pistas/fondo$i.jpg \
    || ffmpeg -y -loglevel error -f lavfi -i "testsrc2=size=1280x720" -frames:v 1 /tmp/pistas/fondo$i.jpg
  ffmpeg -y -loglevel error -f lavfi -i "gradients=s=400x600:c0=$a:c1=$b:x0=280:y0=120:x1=60:y1=560" -frames:v 1 /tmp/pistas/portada$i.jpg \
    || ffmpeg -y -loglevel error -f lavfi -i "testsrc2=size=400x600" -frames:v 1 /tmp/pistas/portada$i.jpg
done

# ---------------------------------------------------------------- servidor: una lista solo con canales (como la de FitoTV)
FALSO_MEDIA=/tmp/pistas nohup python3 .github/scripts/xtream_falso.py 8769 30 0 0 >/dev/null 2>&1 &
(
  cd portal
  npm install --no-audit --no-fund --loglevel=error >/dev/null 2>&1
  printf 'ADMIN_CLAVE="prueba-emulador"\n' > .dev.vars
  npx wrangler d1 migrations apply fitotv --local >/dev/null 2>&1
  nohup npx wrangler dev --port 8787 --ip 0.0.0.0 --local > /tmp/wrangler.log 2>&1 &
)
for i in $(seq 1 60); do curl -fs -o /dev/null http://127.0.0.1:8787/ && break; sleep 2; done
note "Servidor: $(curl -s -o /dev/null -w '%{http_code}' http://127.0.0.1:8787/)"
LISTA="http://10.0.2.2:8769/get.php?username=prueba&password=1234&type=m3u_plus&output=ts"
SEM=$(cd portal && node semilla.mjs http://127.0.0.1:8787 "$LISTA")
COOKIE=$(echo "$SEM" | node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>console.log(JSON.parse(s).cookie))')
admin() { curl -s -X "$1" -H "content-type: application/json" -H "x-fitotv: 1" -H "cookie: $COOKIE" "http://127.0.0.1:8787$2" ${3:+-d "$3"}; echo; }

# ---------------------------------------------------------------- películas y series en el portal
V="http://10.0.2.2:8769"
n=0
# Algunas con etiqueta en la portada («Recién agregado») y calidad (HD o 4K).
for t in "La Casa del Lago|2019|112|estrenos|drama|nuevo|4K" "Ruta 57|2021|98|accion|accion|nuevo|HD" "Marea Alta|2018|124|suspenso|suspenso||HD" "El Último Verano|2022|107|comedia|comedia||" "Cielo de Papel|2020|89|infantiles-vod|animacion||"; do
  n=$((n + 1))
  IFS='|' read -r tit anio dur cat gen etq cal <<< "$t"
  note "Película $tit: $(admin POST /admin/api/peliculas "{\"titulo\":\"$tit\",\"anio\":$anio,\"duracion\":$dur,\"categoria_id\":\"$cat\",\"generos\":[\"$gen\"],\"sinopsis\":\"Sinopsis de $tit, cargada desde el portal de FitoTV.\",\"portada\":\"$V/img/portada$n.jpg\",\"fondo\":\"$V/img/fondo$n.jpg\",\"video\":\"$V/movie/u/p/$((100000 + n)).mkv\",\"etiqueta\":\"$etq\",\"calidad\":\"$cal\"}")"
done
BN=$(admin POST /admin/api/series/lote "{\"origen\":\"propia\",\"serie\":{\"titulo\":\"Barrio Norte\",\"anio\":2023,\"categoria_id\":\"drama\",\"generos\":[\"Drama\"],\"sinopsis\":\"Mateo regresa al barrio donde creció.\",\"portada\":\"$V/img/portada6.jpg\",\"fondo\":\"$V/img/fondo6.jpg\"},\"episodios\":[{\"temporada\":1,\"numero\":1,\"titulo\":\"El regreso\",\"duracion\":48,\"video\":\"$V/series/u/p/111.mkv\"},{\"temporada\":1,\"numero\":2,\"titulo\":\"La tienda\",\"video\":\"$V/series/u/p/112.mkv\"},{\"temporada\":2,\"numero\":1,\"titulo\":\"Otra vez\",\"video\":\"$V/series/u/p/121.mkv\"}]}")
note "Serie Barrio Norte: $BN"
BN_ID=$(echo "$BN" | python3 -c 'import json,sys; print(json.load(sys.stdin)["serie_id"])')
# Un episodio más después: la serie se pone sola «Nuevo episodio».
note "Episodio nuevo de Barrio Norte: $(admin POST /admin/api/series/lote "{\"serie_id\":\"$BN_ID\",\"episodios\":[{\"temporada\":2,\"numero\":2,\"titulo\":\"De vuelta\",\"video\":\"$V/series/u/p/122.mkv\"}]}")"
note "Serie Expedición Sierra: $(admin POST /admin/api/series/lote "{\"serie\":{\"titulo\":\"Expedición Sierra\",\"anio\":2022,\"categoria_id\":\"documentales-vod\",\"portada\":\"$V/img/portada7.jpg\"},\"episodios\":[{\"temporada\":1,\"numero\":1,\"video\":\"$V/series/u/p/211.mkv\"}]}")"

# Una segunda lista para la cuenta: arriba salen las dos como botones.
note "Segunda lista: $(admin POST /admin/api/listas "{\"nombre\":\"FitoTV\",\"url\":\"http://10.0.2.2:8769/get.php?username=otra&password=5678&type=m3u_plus&output=ts\",\"publicada\":true}" | head -c 160)"

# Los canales de la lista de prueba también están en el portal (como los de la lista de FitoTV), con
# la dirección que arma la app (la lista de prueba es Xtream):
# así el portal reconoce por su dirección el canal que la tele no pudo abrir.
CANALES=$(python3 -c 'import json; print(json.dumps({"origen": "otro", "canales": [{"nombre": f"Canal {i} HD", "url": f"http://10.0.2.2:8769/live/prueba/1234/{i}.ts"} for i in range(1, 31)]}))')
note "Canales en el portal: $(admin POST /admin/api/canales/lote "$CANALES" | head -c 120)"
db() { (cd portal && npx wrangler d1 execute fitotv --local --json --command "$1" 2>/dev/null) | python3 -c 'import json,sys
try:
  d = json.load(sys.stdin); print("; ".join(" · ".join(str(v) for v in r.values()) for r in d[0]["results"]) or "nada")
except Exception as e: print("sin respuesta", e)'; }

adb wait-for-device
adb install -r app/build/outputs/apk/github/debug/app-github-debug.apk >/dev/null
adb shell pm clear "$PKG" >/dev/null
adb logcat -c
launch() { adb shell am start -n "$PKG/com.fitotv.MainActivity" --es portal "http://10.0.2.2:8787" --ez sinRecorrido true >/dev/null; }
launch

# ---------------------------------------------------------------- entrar
wait_text "Inicia sesión" 40; sleep 4
type_in "ana.robles"
key KEYCODE_DPAD_DOWN
type_in "mora-tigre-421"
key KEYCODE_DPAD_DOWN
key KEYCODE_DPAD_CENTER
wait_text "Pon una contraseña tuya" 30; sleep 1
key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_RIGHT; sleep 1
key KEYCODE_DPAD_CENTER

# ---------------------------------------------------------------- tutorial (la primera vez en esta tele)
if wait_text "Tus canales ya están aquí" 20; then
  note "OK: sale el tutorial al entrar por primera vez"
  sleep 1; shot T01-tutorial-listas
  note "Tutorial 1: $(texts)"
  key KEYCODE_DPAD_CENTER; sleep 1; key KEYCODE_DPAD_CENTER; sleep 2; shot T03-tutorial-peliculas
  note "Tutorial 3: $(texts)"
  key KEYCODE_DPAD_CENTER; sleep 2; shot T04-tutorial-canales
  if screen_has "Empezar"; then note "OK: el último paso dice «Empezar»"; else note "FALTA: el último paso no dice «Empezar»"; fi
  key KEYCODE_DPAD_CENTER
else
  note "FALTA: no salió el tutorial"
fi
wait_text "Hola, Ana" 20
sleep 14; shot V01-inicio
note "Inicio: $(texts)"

# ---------------------------------------------------------------- Películas
menu 4; shot V02-peliculas
note "Películas: $(texts)"
if screen_has "Recién agregado"; then note "OK: las portadas traen «Recién agregado»"; else note "FALTA: no salió «Recién agregado» en las portadas"; fi
if screen_has '"4K"\|"HD"'; then note "OK: las portadas traen su sello de calidad"; else note "FALTA: no salió el sello HD/4K"; fi
key KEYCODE_DPAD_RIGHT; sleep 1; key KEYCODE_DPAD_CENTER; sleep 4; shot V03-ficha-pelicula
note "Ficha: $(texts)"
# Mi lista en la película: el botón después de Reproducir (luego va «Tráiler» si tiene); el mismo botón la quita.
key KEYCODE_DPAD_RIGHT
key KEYCODE_DPAD_CENTER; sleep 1; shot V03b-pelicula-en-mi-lista
note "Película a Mi lista: $(texts)"
if screen_has "En Mi lista"; then note "OK: la película quedó en Mi lista"; else note "FALTA: la película no cambió a «En Mi lista»"; fi
sleep 3; key KEYCODE_DPAD_CENTER; sleep 1; shot V03c-pelicula-quitada
note "Película quitada: $(texts)"
if screen_has "Se quitó de la lista"; then note "OK: el mismo botón la quita"; else note "FALTA: no se quitó con el mismo botón"; fi
sleep 3; key KEYCODE_DPAD_CENTER; sleep 3
# Tráiler (Fito, 5 dic 2026): el botón después de Mi lista abre el tráiler a pantalla completa; Atrás regresa.
if screen_has '"Tráiler"'; then
  key KEYCODE_DPAD_RIGHT; key KEYCODE_DPAD_CENTER; sleep 2; shot V03d-trailer
  if screen_has "Cargando tráiler" || screen_has "para salir del tráiler"; then note "OK: «Tráiler» abre el tráiler a pantalla completa"; else note "FALTA: «Tráiler» no abrió el tráiler"; fi
  key KEYCODE_BACK; sleep 2; shot V03e-trailer-atras
  if screen_has '"Mi lista"\|"En Mi lista"' && ! screen_has "para salir del tráiler"; then note "OK: Atrás regresa a la ficha"; else note "FALTA: Atrás no regresó a la ficha"; fi
else
  note "Esta película de prueba no trae tráiler (no sale el botón)"
fi
for i in 1 2 3 4; do key KEYCODE_DPAD_LEFT; done
key KEYCODE_DPAD_CENTER; sleep 12; shot V04-reproduciendo
note "Reproduciendo: $(texts)"
key KEYCODE_BACK; sleep 2; key KEYCODE_BACK; sleep 2

# ---------------------------------------------------------------- Series
menu 5; shot V05-series
note "Series: $(texts)"
if screen_has "Nuevo episodio"; then note "OK: Barrio Norte trae «Nuevo episodio» (se puso sola)"; else note "FALTA: no salió «Nuevo episodio»"; fi
key KEYCODE_DPAD_RIGHT; sleep 1; key KEYCODE_DPAD_CENTER; sleep 5; shot V06-ficha-serie
note "Ficha serie: $(texts)"

# ---------------------------------------------------------------- Mi lista: el botón después de «Ver»
key KEYCODE_DPAD_RIGHT
key KEYCODE_DPAD_CENTER; sleep 1; shot V06b-serie-en-mi-lista
note "Serie a Mi lista: $(texts)"
if screen_has "En Mi lista"; then note "OK: la serie quedó en Mi lista"; else note "FALTA: la serie no cambió a «En Mi lista»"; fi
key KEYCODE_BACK; sleep 2

# ---------------------------------------------------------------- Inicio: «Sigue viendo», «Mi lista» y recién añadidas
menu 1; sleep 6; shot V07-inicio-sigue-viendo
note "Inicio después de ver: $(texts)"
key KEYCODE_DPAD_DOWN; sleep 2; key KEYCODE_DPAD_DOWN; sleep 3; shot V07b-inicio-mi-lista
note "Inicio con Mi lista: $(texts)"
if screen_has "2 títulos guardados"; then note "OK: la fila Mi lista sale en Inicio con la película y la serie"; else note "FALTA: la fila Mi lista no trae los 2 títulos"; fi
# Desde Mi lista se abre la ficha (la película ya empezada: Continuar, Desde el inicio y En Mi lista).
key KEYCODE_DPAD_CENTER; sleep 4; shot V07c-ficha-desde-mi-lista
note "Ficha desde Mi lista: $(texts)"
key KEYCODE_BACK; sleep 2

# Mi lista se guarda en la cuenta (para las demás teles): se sube unos segundos después de cambiar.
sleep 14
GUARDADA=$(cd portal && npx wrangler d1 execute fitotv --local --json --command "SELECT datos FROM perfil_datos" 2>/dev/null | grep -o 'miLista[^]]*' | grep -o 'channelId' | wc -l)
note "Mi lista en la cuenta: $GUARDADA títulos"
# La película que se vio 12 s: la tele ya le avisó al portal que se ve bien.
VISTA=$(db "SELECT titulo FROM peliculas WHERE tele_ok IS NOT NULL")
note "Se vio bien en una tele (según el portal): $VISTA"
case "$VISTA" in *"Ruta 57"*) note "OK: el portal sabe que Ruta 57 se ve en las teles";; *) note "FALTA: el portal no recibió el aviso de Ruta 57";; esac

# ---------------------------------------------------------------- una película nueva llega sola (al volver a la app)
note "Nueva: $(admin POST /admin/api/peliculas "{\"titulo\":\"Película Recién Subida\",\"anio\":2026,\"categoria_id\":\"estrenos\",\"video\":\"$V/movie/u/p/100009.mkv\"}")"
key KEYCODE_HOME; sleep 3; launch; sleep 15
menu 4; sleep 2; shot V08-peliculas-con-la-nueva
if screen_has "Película Recién Subida"; then note "OK: la película nueva ya sale en la tele"; else note "FALTA: la película nueva no salió"; fi

# ---------------------------------------------------------------- canales: se ve bien y luego no abre
# Un canal que se ve unos segundos: la tele le avisa al portal (lo reconoce por su dirección).
menu 2; sleep 4; key KEYCODE_DPAD_RIGHT; sleep 2; key KEYCODE_DPAD_CENTER; sleep 16; shot V10-canal-se-ve
key KEYCODE_BACK; sleep 3
VISTO=$(db "SELECT nombre FROM canales WHERE tele_ok IS NOT NULL")
note "Canal que se vio bien (según el portal): $VISTO"
case "$VISTO" in *"Canal"*) note "OK: el portal sabe qué canal se ve en las teles";; *) note "FALTA: el portal no recibió el aviso del canal";; esac
# El mismo canal ahora contesta 404: tras sus reintentos, la tele avisa la falla.
touch /tmp/pistas/canales-rotos
key KEYCODE_DPAD_CENTER; sleep 35; shot V11-canal-no-abre
note "Canal que no abre: $(texts)"
key KEYCODE_BACK; sleep 3
rm -f /tmp/pistas/canales-rotos
FALLA=$(db "SELECT nombre, tele_falla_detalle FROM canales WHERE tele_falla IS NOT NULL")
note "Falló en una tele (según el portal): $FALLA"
case "$FALLA" in *"404"*) note "OK: el portal sabe que ese canal falló en una tele";; *) note "FALTA: el portal no recibió la falla del canal";; esac
note "Avisos en el registro: $(adb logcat -d -s FitoSenal | grep 'aviso al portal' | sed 's/.*aviso/aviso/' | tr '\n' '|')"

# ---------------------------------------------------------------- las listas como botones (arriba en Inicio)
menu 1; sleep 5; key KEYCODE_DPAD_RIGHT; sleep 1
for i in 1 2 3 4 5 6; do key KEYCODE_DPAD_UP; done
sleep 1; shot V12-listas-botones
note "Inicio arriba: $(texts)"
if screen_has "FitoTV"; then note "OK: las dos listas salen como botones"; else note "FALTA: no salió la segunda lista arriba"; fi
# Al subir, el control queda en «FitoTV» (la que no está abierta): OK cambia de lista.
key KEYCODE_DPAD_CENTER; sleep 10; shot V13-cambio-de-lista
note "Después de cambiar de lista: $(texts)"
LISTA_PERFIL=$(db "SELECT l.nombre FROM perfiles p JOIN listas l ON p.lista_id IN (l.id, 's' || l.id)")
note "Lista del perfil en la cuenta: $LISTA_PERFIL"
case "$LISTA_PERFIL" in *FitoTV*) note "OK: con OK cambió a la otra lista ahí mismo";; *) note "FALTA: no cambió de lista";; esac

# ---------------------------------------------------------------- Buscar
menu 6; sleep 1; key KEYCODE_DPAD_RIGHT; sleep 1; adb shell input text "Barrio"; sleep 3; shot V09-buscar
note "Buscar: $(texts)"

adb logcat -d | grep -E "FitoTV|AndroidRuntime|FATAL" | tail -80 > "$OUT/logcat-vod.txt"
grep -q "FATAL" "$OUT/logcat-vod.txt" && note "ERROR: la app se cerró (ver logcat-vod.txt)" || note "Sin cierres de la app"
tail -40 /tmp/wrangler.log > "$OUT/wrangler.txt"
