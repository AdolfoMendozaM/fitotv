#!/usr/bin/env bash
# Recorrido del rediseño: Inicio nuevo, TV con "Ahora" y "Después", panel de grupos, canales
# anteriores en el reproductor, Recientes, animaciones en Ajustes y la guía (con nombres reales de
# canales de paga, para ver qué tanto la encuentra). También: Corregir guía, los cuatro cuadros de
# Inicio con pocos canales vistos, la portada que se abre con vista previa y Sigue viendo.
set -u
OUT=recorrido
mkdir -p "$OUT"
PKG=com.fitotv.app.dev
F="$OUT/rediseno.txt"
: > "$F"

# Las copias de las guías en jsDelivr (las usa la app si GitHub no da la guía).
for u in "https://cdn.jsdelivr.net/gh/AdolfoMendozaM/fitotv@guia/fitotv.xml.gz" "https://cdn.jsdelivr.net/gh/acidjesuz/EPGTalk@master/Latino_guide.xml.gz" "https://cdn.jsdelivr.net/gh/acidjesuz/EPGTalk@master/US_guide.xml.gz"; do
  echo "copia $(curl -s -o /dev/null -w '%{http_code} %{size_download}' --max-time 60 "$u") $u" | tee -a "$OUT/rediseno.txt"
done

# Portadas (verticales) y fotos horizontales de prueba para el proveedor falso.
colores=("0x3de0be:0x0d2d5e" "0xff9a3d:0x5b1e6e" "0xff4a4a:0x1a0a14" "0x9db2ff:0x1b2a6b")
for i in 0 1 2 3; do
  a=${colores[$i]%%:*}; b=${colores[$i]##*:}
  ffmpeg -y -loglevel error -f lavfi -i "gradients=s=1280x720:c0=$a:c1=$b:x0=900:y0=180:x1=120:y1=700" -frames:v 1 /tmp/pistas/fondo$i.jpg \
    || ffmpeg -y -loglevel error -f lavfi -i "testsrc2=size=1280x720" -frames:v 1 /tmp/pistas/fondo$i.jpg
  ffmpeg -y -loglevel error -f lavfi -i "gradients=s=400x600:c0=$a:c1=$b:x0=280:y0=120:x1=60:y1=560" -frames:v 1 /tmp/pistas/portada$i.jpg \
    || ffmpeg -y -loglevel error -f lavfi -i "testsrc2=size=400x600" -frames:v 1 /tmp/pistas/portada$i.jpg
done
ls /tmp/pistas

FALSO_PANTALLAS=4 # Película de prueba más larga (el fragmento de la portada abierta empieza a los 2 minutos).
ffmpeg -y -loglevel error -f lavfi -i testsrc2=size=640x360:rate=25 -f lavfi -i sine=frequency=440:sample_rate=48000 -t 300 \
  -c:v libx264 -preset ultrafast -pix_fmt yuv420p -g 50 -c:a aac -b:a 96k /tmp/pistas/larga.mkv && mv /tmp/pistas/larga.mkv /tmp/pistas/pista.mkv

FALSO_MODO=realista FALSO_MEDIA=/tmp/pistas nohup python3 .github/scripts/xtream_falso.py 8769 >/dev/null 2>&1 &
sleep 1

# Guía preparada para la lista de prueba, como la arma GitHub cada 3 horas (con las guías de verdad),
# servida en el 8771; la app la usa en lugar de bajar todas las guías.
pip install -q lxml >/dev/null 2>&1 || true
GUIA_LISTAS="http://10.0.2.2:8769/get.php?username=prueba&password=1234&type=m3u_plus&output=ts" GUIA_REEMPLAZO="10.0.2.2=127.0.0.1" \
  timeout 900 python3 .github/scripts/guias_listas.py /tmp/guias-prueba 2>&1 | tee -a "$OUT/rediseno.txt"
cp /tmp/guias-prueba/reporte-*.txt "$OUT/" 2>/dev/null || true
nohup python3 -m http.server 8771 --directory /tmp/guias-prueba >/dev/null 2>&1 &

shot() { adb exec-out screencap -p > "$OUT/$1.png"; echo "captura $1"; }
key() { adb shell input keyevent "$@"; sleep 0.9; }
note() { echo "$*" | tee -a "$F"; }
screen_has() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml 2>/dev/null | grep -q "$1"; }
wait_text() {
  for i in $(seq 1 "${2:-90}"); do
    if screen_has "$1"; then note "En pantalla: '$1' (${i} s)"; return 0; fi
    sleep 1
  done
  note "NO apareció: '$1'"
  return 1
}
texts() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml 2>/dev/null | grep -o 'text="[^"]*"' | sed 's/text="//;s/"$//' | grep -v '^$' | tr '\n' '|'; echo; }
type_in() {
  key KEYCODE_DPAD_CENTER
  sleep 1
  adb shell input text "$1"
  sleep 0.6
  key KEYCODE_BACK
  sleep 0.6
}
# Menú lateral: entra con la izquierda, sube hasta el avatar y baja N lugares
# (1 Inicio, 2 TV, 3 Recientes, 4 Películas, 5 Series, 6 Buscar).
rail() {
  for i in 1 2 3 4 5 6 7; do key KEYCODE_DPAD_LEFT; done
  for i in 1 2 3 4 5 6 7 8; do key KEYCODE_DPAD_UP; done
  for i in $(seq 1 "$1"); do key KEYCODE_DPAD_DOWN; done
  key KEYCODE_DPAD_CENTER
}

adb wait-for-device
adb shell settings put global window_animation_scale 1
adb install -r app/build/outputs/apk/github/debug/app-github-debug.apk >/dev/null
adb shell pm clear "$PKG" >/dev/null
adb logcat -c
adb shell am start -n "$PKG/com.fitotv.MainActivity" --es guias "http://10.0.2.2:8771/" >/dev/null
sleep 6
key KEYCODE_DPAD_CENTER; key KEYCODE_DPAD_CENTER; key KEYCODE_DPAD_CENTER
sleep 1.5
key KEYCODE_DPAD_CENTER; sleep 1.5
adb shell input text "Fito"; sleep 0.5
key KEYCODE_ENTER; sleep 1
key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_RIGHT; key KEYCODE_DPAD_CENTER
key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_DOWN
key KEYCODE_DPAD_CENTER
sleep 3

# ---------------------------------------------------------------- Agregar la lista (usuario y contraseña)
key KEYCODE_DPAD_UP
key KEYCODE_DPAD_CENTER
key KEYCODE_DPAD_DOWN
type_in "Premium"
key KEYCODE_DPAD_DOWN
type_in "http://10.0.2.2:8769"
key KEYCODE_DPAD_DOWN
type_in "prueba"
key KEYCODE_DPAD_RIGHT
type_in "1234"
key KEYCODE_DPAD_DOWN
key KEYCODE_DPAD_CENTER
if wait_text "Ver mis canales" 60; then note "Lista agregada: OK"; else note "La lista NO se agregó"; fi
key KEYCODE_DPAD_CENTER
sleep 5; shot R10-inicio-sin-recientes
note "Inicio sin recientes: $(texts)"

# ---------------------------------------------------------------- La guía (con varias fuentes)
note "Esperando la guía…"
for i in $(seq 1 60); do
  if adb logcat -d | grep -q "FitoEPG.*listo:"; then break; fi
  sleep 5
done
adb logcat -d | grep "FitoEPG" | sed -E 's/^.*FitoEPG *: //' | tee -a "$F"

# ---------------------------------------------------------------- TV
rail 2; sleep 5; shot R11-tv
note "TV: $(texts)"
key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_DOWN; sleep 3; shot R12-tv-foco-canal
# Corregir guía: arriba de la lista están el grupo y, más arriba, Ver ahora, la estrella y Corregir guía.
for i in 1 2 3 4; do key KEYCODE_DPAD_UP; done
key KEYCODE_DPAD_RIGHT; key KEYCODE_DPAD_RIGHT; sleep 1; shot R12a-boton-corregir-guia
key KEYCODE_DPAD_CENTER; sleep 2; shot R12b-panel-corregir-guia
note "Corregir guía: $(texts)"
key KEYCODE_DPAD_DOWN; sleep 1; shot R12c-panel-otra-senal
key KEYCODE_DPAD_CENTER; sleep 1.5; shot R12d-panel-senal-elegida
for i in 1 2 3 4 5 6 7 8; do key KEYCODE_DPAD_DOWN; done
key KEYCODE_DPAD_RIGHT; key KEYCODE_DPAD_RIGHT; key KEYCODE_DPAD_CENTER; sleep 1.5; shot R12e-panel-hora-corrida
note "Corregir guía con +1 h: $(texts)"
key KEYCODE_BACK; sleep 2; shot R12f-tv-guia-corregida
note "TV con la guía corregida: $(texts)"
# Del botón Corregir guía, abajo está el botón del grupo; OK abre el panel de grupos.
key KEYCODE_DPAD_DOWN
sleep 1; shot R13-boton-grupo
key KEYCODE_DPAD_CENTER; sleep 2; shot R14-panel-grupos
note "Panel de grupos: $(texts)"
key KEYCODE_DPAD_DOWN; sleep 1; shot R15-panel-foco
key KEYCODE_DPAD_CENTER; sleep 3; shot R16-tv-otro-grupo
note "Otro grupo: $(texts)"

# ---------------------------------------------------------------- Ver canales (para que haya recientes)
key KEYCODE_DPAD_DOWN
key KEYCODE_DPAD_CENTER
sleep 9; shot R17-canal
# Desde la 1.0.46 el canal se conecta en grande con su propio reproductor (la vista previa se corta).
note "Abrir desde la vista previa: $(adb logcat -d | grep -c 'sin empezar de nuevo') pasadas tal cual (deben ser 0) · errores: $(adb logcat -d | grep -c 'FitoPlayer.*rror')"
# Con un solo canal visto, Inicio completa los cuatro cuadros (favoritos o los primeros canales).
key KEYCODE_BACK; sleep 3
rail 1; sleep 6; shot R17a-inicio-un-canal
note "Inicio con un canal visto: $(texts)"
rail 2; sleep 4
key KEYCODE_DPAD_CENTER; sleep 9
key KEYCODE_DPAD_UP; sleep 9; shot R18-otro-canal
key KEYCODE_DPAD_UP; sleep 9
# ◀: canales anteriores
key KEYCODE_DPAD_LEFT; sleep 0.6; shot R19-anteriores-entrando
sleep 1.5; shot R20-anteriores
note "Anteriores: $(texts)"
key KEYCODE_DPAD_DOWN; sleep 1; shot R21-anteriores-foco
key KEYCODE_DPAD_CENTER; sleep 8; shot R22-cambio-desde-anteriores
note "Vistas previas que pasaron en grande tal cual: $(adb logcat -d | grep -c 'sin empezar de nuevo') (deben ser 0)"
key KEYCODE_BACK; sleep 3; shot R23-de-regreso-en-tv

# ---------------------------------------------------------------- Inicio con recientes
rail 1; sleep 7; shot R24-inicio
note "Inicio: $(texts)"
# El grande siempre en vivo y los chicos al seleccionarlos: cuántos reproductores se crearon y qué tan fluido va.
adb shell dumpsys gfxinfo "$PKG" reset >/dev/null 2>&1
note "Reproductores activos: $(adb logcat -d | grep -c 'ExoPlayerImpl.*Init') creados en total"
key KEYCODE_DPAD_RIGHT; sleep 5; shot R25-inicio-cuadro-chico
key KEYCODE_DPAD_DOWN; sleep 4; shot R26-inicio-otro-chico
# Abajo, las películas: la portada enfocada se abre a lo ancho y a los 2 s arranca la vista previa.
key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_DOWN; sleep 0.2; shot R27-portada-abierta
sleep 4; shot R27a-vista-previa
note "Portada abierta: $(texts)"
key KEYCODE_DPAD_RIGHT; sleep 0.3; shot R27b-otra-portada-abriendo
sleep 2; shot R27c-otra-portada
key KEYCODE_DPAD_DOWN; sleep 3; shot R27d-serie-abierta
note "Serie abierta: $(texts)"
note "Fluidez en Inicio (grande siempre en vivo y vistas previas): $(adb shell dumpsys gfxinfo "$PKG" | grep -E 'Total frames|Janky frames|90th|95th' | tr -s ' ' | tr '\n' ';')"

# ---------------------------------------------------------------- Recientes
rail 3; sleep 5; shot R28-recientes
note "Recientes: $(texts)"
key KEYCODE_DPAD_DOWN; sleep 3; shot R29-recientes-foco

# ---------------------------------------------------------------- Películas y Series (la lista sí trae)
rail 4; sleep 4; shot R30-peliculas
key KEYCODE_DPAD_DOWN; sleep 3; shot R30a-peliculas-portada-abierta
note "Películas: $(texts)"
# Tráiler (las películas pares traen uno de YouTube) o, si no hay, un fragmento avanzado.
sleep 5; shot R30a1-trailer-o-fragmento
# Video de la fila: la portada elegida queda al inicio y la fila corre debajo (ida y vuelta).
adb shell screenrecord --time-limit 30 /sdcard/fila.mp4 >/dev/null 2>&1 &
REC=$!
sleep 1
key KEYCODE_DPAD_RIGHT; sleep 4; shot R30a2-la-siguiente
key KEYCODE_DPAD_RIGHT; sleep 4; shot R30a3-otra-mas
key KEYCODE_DPAD_RIGHT; sleep 3
key KEYCODE_DPAD_LEFT; sleep 3; shot R30a4-de-regreso
key KEYCODE_DPAD_LEFT; sleep 3
wait $REC
adb pull /sdcard/fila.mp4 "$OUT/fila.mp4" >/dev/null 2>&1 || note "Sin video de la fila"
note "Tráilers: $(adb logcat -d | grep FitoTrailer | sed -E 's/^.*FitoTrailer *: //' | tail -20 | tr '\n' '|')"
# La pantalla de la película: empieza sola de fondo; "Reproducir" sigue en grande sin empezar de nuevo.
key KEYCODE_DPAD_CENTER; sleep 7; shot R30d-detalle-pelicula
note "Detalle de película: $(texts)"
key KEYCODE_DPAD_CENTER; sleep 9; shot R30e-en-grande
key KEYCODE_BACK; sleep 5; shot R30f-detalle-al-regresar
note "Detalle al regresar: $(texts)"
key KEYCODE_BACK; sleep 3
sleep 2; shot R30b-peliculas-sigue-viendo
note "Películas con Sigue viendo: $(texts)"
for i in 1 2 3; do key KEYCODE_DPAD_UP; done; sleep 2; shot R30b2-peliculas-sigue-viendo-arriba
rail 1; sleep 5
for i in 1 2 3 4; do key KEYCODE_DPAD_DOWN; done; sleep 2; shot R30c-inicio-sigue-viendo
note "Inicio con Sigue viendo: $(texts)"
rail 5; sleep 4; shot R31-series
key KEYCODE_DPAD_DOWN; sleep 2; key KEYCODE_DPAD_CENTER; sleep 8; shot R31a-detalle-serie
note "Detalle de serie: $(texts)"
for i in 1 2; do key KEYCODE_DPAD_DOWN; done; sleep 2; shot R31b-detalle-serie-capitulos
key KEYCODE_BACK; sleep 3

# ---------------------------------------------------------------- Ajustes: animaciones
for i in 1 2 3 4 5 6 7 8; do key KEYCODE_DPAD_LEFT; done
for i in 1 2 3 4 5 6 7 8 9 10; do key KEYCODE_DPAD_DOWN; done
key KEYCODE_DPAD_CENTER
sleep 4; shot R32-ajustes
key KEYCODE_DPAD_DOWN; sleep 1; shot R33-animaciones-enfocado
key KEYCODE_DPAD_CENTER; sleep 1; shot R34-animaciones-apagadas
note "Ajustes: $(texts)"
key KEYCODE_DPAD_CENTER; sleep 1

# Cerrar y volver a abrir: Inicio con los recientes guardados.
adb shell am force-stop "$PKG"
sleep 1
adb shell am start -n "$PKG/com.fitotv.MainActivity" --es guias "http://10.0.2.2:8771/" >/dev/null
sleep 9; shot R35-inicio-al-abrir
key KEYCODE_DPAD_DOWN; sleep 3; shot R36-inicio-sigue-viendo-foco
note "Inicio, Sigue viendo: $(texts)"

adb logcat -d > "$OUT/logcat-rediseno.txt"
grep -E "FitoEPG|FitoFrames|FitoTrailer|FitoDetalle" "$OUT/logcat-rediseno.txt" | sed -E 's/^.*(FitoEPG|FitoFrames) *: //' | awk '!seen[$0]++' >> "$F"
if grep -q "FATAL EXCEPTION" "$OUT/logcat-rediseno.txt"; then
  note "LA APP SE CERRÓ"
  grep -A 30 "FATAL EXCEPTION" "$OUT/logcat-rediseno.txt" | head -60 >> "$F"
else
  note "Sin cierres inesperados."
fi
cat "$F"
pkill -f "xtream_falso.py 8769" || true
exit 0
