#!/usr/bin/env bash
# FitoTV para enseñar (rama prueba-lanzamiento-presenta): la versión de lanzamiento en una tele de prueba,
# con el portal en la compu y TODO inventado (canales, programas, películas, series, eventos y la familia).
# Deja capturas 1920x1080 y videos de la pantalla en recorrido/ para armar la página y el video para amigos.
set -u
OUT=recorrido
mkdir -p "$OUT"
PKG=com.fitotv.familia.dev
F="$OUT/presenta.txt"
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
# menu 0 es tu perfil (arriba), 1 Inicio, 2 TV, 3 Recientes, 4 Películas, 5 Series.
menu() { for i in 1 2 3 4 5 6 7; do key KEYCODE_DPAD_LEFT; done; for i in 1 2 3 4 5 6; do key KEYCODE_DPAD_UP; done; for i in $(seq 1 "$1"); do key KEYCODE_DPAD_DOWN; done; key KEYCODE_DPAD_CENTER; sleep 3; }
# Grabar la pantalla (máximo 3 min por video); fin_rec la corta y la baja.
RECPID=""
rec() { adb shell rm -f "/sdcard/$1.mp4"; adb shell screenrecord --bit-rate 8000000 --size 1280x720 --time-limit "${2:-175}" "/sdcard/$1.mp4" & RECPID=$!; sleep 1.2; note "grabando $1"; }
fin_rec() { sleep 1; adb shell pkill -INT screenrecord >/dev/null 2>&1; wait "$RECPID" 2>/dev/null; sleep 1.5; adb pull "/sdcard/$1.mp4" "$OUT/$1.mp4" >/dev/null 2>&1 && note "video $1 listo ($(du -h "$OUT/$1.mp4" | cut -f1))"; }

# ---------------------------------------------------------------- arte y videos inventados
MEDIA=/tmp/presenta
mkdir -p "$MEDIA"
pip install --quiet pillow >/dev/null 2>&1 || pip install --quiet --break-system-packages pillow >/dev/null 2>&1
python3 .github/presenta/arte.py "$MEDIA"
# Un video por grupo de canales: la imagen se mueve despacio, como una toma de cámara.
vid() {
  ffmpeg -hide_banner -loglevel error -y -loop 1 -i "$1" -f lavfi -i anullsrc=r=48000:cl=stereo \
    -vf "scale=1920:1080,zoompan=z='1.08+0.08*sin(on/260)':d=1:x='iw/2-(iw/zoom/2)+60*sin(on/210)':y='ih/2-(ih/zoom/2)+20*sin(on/330)':s=1280x720:fps=25" \
    -t "${3:-240}" -map 0:v -map 1:a -c:v libx264 -preset veryfast -pix_fmt yuv420p -g 50 -c:a aac -b:a 64k -shortest $4 "$2"
}
vid "$MEDIA/ev_partido_fila.jpg" "$MEDIA/vivo_Deportes.ts" 180 "-f mpegts"
vid "$MEDIA/ev_concierto_fila.jpg" "$MEDIA/vivo_Música.ts" 180 "-f mpegts"
vid "$MEDIA/fondo0.jpg" "$MEDIA/vivo_Noticias.ts" 180 "-f mpegts"
vid "$MEDIA/fondo9.jpg" "$MEDIA/vivo_Infantil.ts" 180 "-f mpegts"
vid "$MEDIA/fondo2.jpg" "$MEDIA/vivo_Cine.ts" 180 "-f mpegts"
vid "$MEDIA/fondo11.jpg" "$MEDIA/vivo_Novelas.ts" 180 "-f mpegts"
vid "$MEDIA/fondo5.jpg" "$MEDIA/vivo_Documentales.ts" 180 "-f mpegts"
cp "$MEDIA/vivo_Noticias.ts" "$MEDIA/aac.ts"
vid "$MEDIA/fondo1.jpg" "$MEDIA/pista.mkv" 150 "-f matroska"
ls -la "$MEDIA" | head -80

# ---------------------------------------------------------------- servidores
FALSO_MODO=presenta FALSO_MEDIA="$MEDIA" FALSO_FORMATOS=ts FALSO_SIN_TRAILER=1 \
  nohup python3 .github/scripts/xtream_falso.py 8769 20 0 0 >/tmp/falso.log 2>&1 &
(
  cd portal
  npm install --no-audit --no-fund --loglevel=error >/dev/null 2>&1
  printf 'ADMIN_CLAVE="prueba-emulador"\n' > .dev.vars
  npx wrangler d1 migrations apply fitotv --local >/dev/null 2>&1
  nohup npx wrangler dev --port 8787 --ip 0.0.0.0 --local > /tmp/wrangler.log 2>&1 &
)
B=http://127.0.0.1:8787
for i in $(seq 1 60); do curl -fs -o /dev/null "$B/" && break; sleep 2; done
note "Portal: $(curl -s -o /dev/null -w '%{http_code}' "$B/")"
LISTA="http://10.0.2.2:8769/get.php?username=prueba&password=1234&type=m3u_plus&output=ts"
SEM=$(cd portal && node semilla.mjs "$B" "$LISTA")
jsonv() { node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>console.log(JSON.parse(s)[process.argv[1]]))' "$1"; }
COOKIE=$(echo "$SEM" | jsonv cookie)
LID=$(echo "$SEM" | jsonv lista)
USUARIO=$(echo "$SEM" | jsonv usuario)
admin() { curl -s -X "$1" -H "content-type: application/json" -H "x-fitotv: 1" -H "cookie: $COOKIE" "$B$2" ${3:+-d "$3"}; echo; }
note "Lista: $(admin PATCH "/admin/api/listas/$LID" '{"nombre":"Canales"}')"

# ---------------------------------------------------------------- la familia: 4 perfiles (uno de los peques)
TOK=$(curl -s -X POST -H "content-type: application/json" "$B/api/entrar" -d "{\"usuario\":\"$USUARIO\",\"clave\":\"mora-tigre-421\",\"tele\":{\"nombre\":\"Recámara\"}}" | jsonv token)
perfil() { curl -s -X PUT -H "content-type: application/json" -H "authorization: Bearer $TOK" "$B/api/perfiles/$1" -d "{\"nombre\":\"$2\",\"avatar\":\"$3\",\"infantil\":$4,\"creado\":$5,\"cambiado\":$(date +%s000)}"; echo; }
note "Perfil Beto: $(perfil perfilbeto1 Beto papa false 2)"
note "Perfil Abue: $(perfil perfilabue1 Abue abuela false 3)"
note "Perfil Peques: $(perfil perfilpeques1 Peques ajolote true 4)"

# ---------------------------------------------------------------- películas y series (títulos inventados)
V="http://10.0.2.2:8769"
n=0
for t in "Marea Alta|2026|112|estrenos|drama|nuevo|4K" "Vuelo Nocturno|2026|107|accion|accion|nuevo|HD" "La Última Función|2025|98|suspenso|suspenso||HD" \
         "Noches de Puerto|2025|124|accion|accion||" "Tres Veranos|2025|89|comedia|comedia||" "Casa del Lago|2024|101|drama|drama||" \
         "El Faro del Norte|2023|95|drama|drama||HD" "Luces de Neón|2026|103|estrenos|drama|nuevo|HD"; do
  IFS='|' read -r tit anio dur cat gen etq cal <<< "$t"
  note "Película $tit: $(admin POST /admin/api/peliculas "{\"titulo\":\"$tit\",\"anio\":$anio,\"duracion\":$dur,\"categoria_id\":\"$cat\",\"generos\":[\"$gen\"],\"sinopsis\":\"Una historia inventada para enseñar cómo se ve FitoTV: así se ve la ficha de cada película.\",\"portada\":\"$V/img/portada$n.jpg\",\"fondo\":\"$V/img/fondo$n.jpg\",\"video\":\"$V/movie/u/p/$((100000 + n)).mkv\",\"etiqueta\":\"$etq\",\"calidad\":\"$cal\"}" | head -c 100)"
  n=$((n + 1))
done
s=0
for t in "Ruta al Sur|2026" "Cuentos de la Nube|2025" "Mesa de Análisis|2026" "Barrio Bravo|2025"; do
  IFS='|' read -r tit anio <<< "$t"
  k=$((s + 8))
  note "Serie $tit: $(admin POST /admin/api/series/lote "{\"serie\":{\"titulo\":\"$tit\",\"anio\":$anio,\"categoria_id\":\"drama\",\"generos\":[\"Drama\"],\"sinopsis\":\"Una serie inventada para enseñar cómo se ve FitoTV.\",\"portada\":\"$V/img/portada$k.jpg\",\"fondo\":\"$V/img/fondo$k.jpg\"},\"episodios\":[{\"temporada\":1,\"numero\":1,\"titulo\":\"El comienzo\",\"duracion\":45,\"video\":\"$V/series/u/p/$((300 + s)).mkv\"},{\"temporada\":1,\"numero\":2,\"titulo\":\"La otra orilla\",\"duracion\":44,\"video\":\"$V/series/u/p/$((310 + s)).mkv\"}]}" | head -c 100)"
  s=$((s + 1))
done

# Lo más visto por la familia esta semana (Top 10): varios perfiles ya vieron algunas.
visto() { curl -s -X POST -H "content-type: application/json" -H "authorization: Bearer $TOK" "$B/api/top/visto" -d "{\"perfil\":\"$1\",\"tipo\":\"$2\",\"nombre\":\"$3\",\"anio\":\"$4\"}" >/dev/null; }
for p in perfilana1 perfilbeto1 perfilabue1 perfilpeques1; do visto $p peli "Vuelo Nocturno" 2026; done
for p in perfilana1 perfilbeto1 perfilabue1; do visto $p peli "Marea Alta" 2026; done
for p in perfilana1 perfilbeto1; do visto $p peli "La Última Función" 2025; visto $p peli "Tres Veranos" 2025; done
for p in perfilana1 perfilbeto1 perfilabue1; do visto $p serie "Mesa de Análisis" 2026; done
for p in perfilana1 perfilbeto1; do visto $p serie "Ruta al Sur" 2026; visto $p serie "Barrio Bravo" 2025; done

# ---------------------------------------------------------------- eventos del portal (con su imagen)
AHORA=$(date +%s000)
MIN=60000
evento() {  # titulo canal tipo inicio_min fin_min en_novedades imagen_fila imagen_novedades
  local id
  id=$(admin POST /admin/api/eventos "{\"titulo\":\"$1\",\"canal\":\"$2\",\"tipo\":\"$3\",\"inicio\":$((AHORA + $4 * MIN)),\"fin\":$((AHORA + $5 * MIN)),\"en_fila\":true,\"en_novedades\":$6}" | jsonv id)
  note "Evento $1: $id"
  [ -n "$7" ] && curl -s -X POST -H "x-fitotv: 1" -H "cookie: $COOKIE" -H "Host: 10.0.2.2:8787" -H "content-type: image/jpeg" -H "x-ancho: 1280" -H "x-alto: 720" --data-binary "@$MEDIA/$7" "$B/admin/api/eventos/$id/imagen/fila" | head -c 80; echo
  [ -n "$8" ] && curl -s -X POST -H "x-fitotv: 1" -H "cookie: $COOKIE" -H "Host: 10.0.2.2:8787" -H "content-type: image/jpeg" -H "x-ancho: 1920" -H "x-alto: 640" --data-binary "@$MEDIA/$8" "$B/admin/api/eventos/$id/imagen/novedades" | head -c 80; echo
}
evento "Final: Leones vs Halcones" "Arena Deportes" "Partido" -35 85 true ev_partido_fila.jpg ev_partido_novedades.jpg
evento "Concierto de Fin de Año" "Vitrola TV" "Concierto" 120 240 true ev_concierto_fila.jpg ev_concierto_novedades.jpg
evento "Noche de Box: Campeonato" "Ring Total" "Pelea" 300 420 false ev_pelea_fila.jpg ""
evento "Gran Premio de la Ciudad" "Pista Motor" "Carrera" 1380 1500 false ev_carrera_fila.jpg ""
note "Imágenes de eventos: $(admin GET /admin/api/eventos | grep -o '"imagen_[a-z]*":"[^"]*"' | head -6 | tr '\n' ' ')"

# ---------------------------------------------------------------- la tele
adb wait-for-device
# La hora de México (la tele de prueba viene en UTC).
adb shell cmd alarm set-timezone America/Mexico_City >/dev/null 2>&1 || adb shell service call alarm 3 s16 America/Mexico_City >/dev/null 2>&1
adb install -r app/build/outputs/apk/github/debug/app-github-debug.apk >/dev/null
adb shell pm clear "$PKG" >/dev/null
adb logcat -c
launch() { adb shell am start -n "$PKG/com.fitotv.MainActivity" --es portal "http://10.0.2.2:8787" --ez sinRecorrido true >/dev/null; }
# Si un Atrás de más sacó la app (o abrió otra), se vuelve a abrir.
en_app() {
  if ! adb shell dumpsys window 2>/dev/null | grep -E "mCurrentFocus|mFocusedApp" | grep -q "$PKG"; then
    note "La app no estaba al frente ($1): se abre otra vez"; launch; sleep 8
    if screen_has "va a ver"; then key KEYCODE_DPAD_CENTER; sleep 8; fi
  fi
}
launch

# 1. Entrar con usuario y contraseña (los que manda Fito por WhatsApp)
wait_text "Inicia sesión" 40; sleep 3; shot A01-inicia-sesion
type_in "$USUARIO"
key KEYCODE_DPAD_DOWN
type_in "mora-tigre-421"
key KEYCODE_DPAD_DOWN
sleep 1; shot A02-inicia-sesion-lleno
key KEYCODE_DPAD_CENTER
wait_text "Pon una contraseña tuya" 30; sleep 1.5; shot A03-tu-contrasena
key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_RIGHT; sleep 1
key KEYCODE_DPAD_CENTER
if wait_text "Tus canales ya están aquí" 20; then
  sleep 1.5; shot A04-tutorial-1
  for i in 1 2 3 4; do key KEYCODE_DPAD_CENTER; sleep 1.2; shot "A05-tutorial-$((i + 1))"; done
fi
wait_text "va a ver" 30; sleep 3; shot B00-quien-va-a-ver-primera
note "Perfiles: $(texts)"

# 2. Primera pasada (sin grabar): que lleguen Novedades y eventos, y ver un canal para que haya recientes.
key KEYCODE_DPAD_CENTER; sleep 25
note "Inicio (primera vez): $(texts)"
menu 2; sleep 5
key KEYCODE_DPAD_UP; sleep 1; for i in 1 2 3; do key KEYCODE_DPAD_RIGHT; sleep 1; done; sleep 1; key KEYCODE_DPAD_DOWN; sleep 2
key KEYCODE_DPAD_CENTER; sleep 3; key KEYCODE_DPAD_CENTER; sleep 10
key KEYCODE_BACK; sleep 3
en_app "primera pasada"
note "TV (primera vez): $(texts)"

# 3. ¿Quién va a ver? y el avatar que vuela al menú → Inicio (grabado)
menu 0; sleep 4
rec r1-perfiles-inicio
sleep 2.5; shot B01-quien-va-a-ver
key KEYCODE_DPAD_RIGHT; sleep 1.3; key KEYCODE_DPAD_LEFT; sleep 1.3
key KEYCODE_DPAD_CENTER; sleep 0.35; shot B02-avatar-vuela
sleep 4; shot C01-inicio
key KEYCODE_DPAD_UP; sleep 1.2; key KEYCODE_DPAD_UP; sleep 3; shot C02-inicio-novedades
sleep 3; shot C02b-inicio-novedades-2
key KEYCODE_DPAD_RIGHT; sleep 3.5; shot C03-inicio-novedades-siguiente
key KEYCODE_DPAD_DOWN; sleep 3; shot C04-inicio-eventos
key KEYCODE_DPAD_RIGHT; sleep 2.5; shot C05-inicio-eventos-2
key KEYCODE_DPAD_DOWN; sleep 3; shot C06-inicio-fila-3
key KEYCODE_DPAD_DOWN; sleep 3; shot C07-inicio-fila-4
key KEYCODE_DPAD_DOWN; sleep 3; shot C08-inicio-fila-5
fin_rec r1-perfiles-inicio
note "Inicio: $(texts)"
key KEYCODE_DPAD_DOWN; sleep 2; shot C09-inicio-fila-6
key KEYCODE_DPAD_DOWN; sleep 2; shot C10-inicio-fila-7
for i in 1 2 3 4 5 6 7 8 9 10; do key KEYCODE_DPAD_UP; done; sleep 2
en_app "Inicio"

# 4. TV: la guía, ver un canal, consultar los de abajo sin cambiar y la guía de lado (grabado)
rec r2-tv
menu 2; sleep 4; shot D01-tv
key KEYCODE_DPAD_DOWN; sleep 1.5; shot D02-tv-guia
key KEYCODE_DPAD_DOWN; sleep 1.5; shot D03-tv-guia-2
key KEYCODE_DPAD_UP; sleep 1; key KEYCODE_DPAD_UP; sleep 1; key KEYCODE_DPAD_UP; sleep 1.5; shot D04-tv-pestanas
for i in 1 2 3; do key KEYCODE_DPAD_RIGHT; sleep 1; done; sleep 1.5; shot D05-tv-deportes
key KEYCODE_DPAD_DOWN; sleep 2; shot D06-tv-deportes-canal
key KEYCODE_DPAD_CENTER; sleep 3.5; shot D07-tv-vista-previa
key KEYCODE_DPAD_CENTER; sleep 5; shot E01-canal
key KEYCODE_DPAD_DOWN; sleep 2; shot E02-canal-consulta
key KEYCODE_DPAD_DOWN; sleep 2; shot E03-canal-consulta-2
key KEYCODE_DPAD_CENTER; sleep 4; shot E04-canal-cambio
key KEYCODE_DPAD_LEFT; sleep 2; shot E05-guia-de-lado
key KEYCODE_DPAD_DOWN; sleep 1.2; key KEYCODE_DPAD_DOWN; sleep 1.2; shot E06-guia-de-lado-abajo
key KEYCODE_BACK; sleep 2
fin_rec r2-tv
note "Canal: $(texts)"
key KEYCODE_BACK; sleep 3
en_app "TV"

# 5. Películas y series (grabado)
rec r3-peliculas
menu 4; sleep 4; shot F01-peliculas
key KEYCODE_DPAD_RIGHT; sleep 2.5; shot F02-peliculas-2
key KEYCODE_DPAD_DOWN; sleep 2.5; shot F03-peliculas-abajo
key KEYCODE_DPAD_UP; sleep 2
key KEYCODE_DPAD_CENTER; sleep 4; shot F04-ficha
key KEYCODE_DPAD_CENTER; sleep 7; shot F05-pelicula
key KEYCODE_DPAD_CENTER; sleep 1.5; shot F06-pelicula-pausa
fin_rec r3-peliculas
note "Película: $(texts)"
key KEYCODE_BACK; sleep 2
en_app "película"
note "Después de la película: $(texts)"
if screen_has "Reproducir\|Continuar\|Seguir viendo"; then key KEYCODE_BACK; sleep 2; fi
en_app "ficha"
rec r3b-series
menu 5; sleep 4; shot G01-series
key KEYCODE_DPAD_CENTER; sleep 4; shot G02-serie-ficha
fin_rec r3b-series
key KEYCODE_BACK; sleep 2
en_app "series"

# 6. Inicio otra vez (con lo que viste) y Recientes
menu 1; sleep 5; shot H01-inicio-con-recientes
key KEYCODE_DPAD_DOWN; sleep 2; key KEYCODE_DPAD_DOWN; sleep 2; shot H02-inicio-abajo
for i in 1 2 3 4; do key KEYCODE_DPAD_UP; done; sleep 1
menu 3; sleep 4; shot H03-recientes
en_app "recientes"

# 7. El perfil de los peques: solo canales infantiles (grabado)
rec r4-peques
menu 0; sleep 3; shot K01-cambiar-perfil
for i in 1 2 3; do key KEYCODE_DPAD_RIGHT; done; sleep 1.5; shot K02-peques-enfocado
key KEYCODE_DPAD_CENTER; sleep 10; shot K03-peques-inicio
menu 2; sleep 5; shot K04-peques-tv
fin_rec r4-peques
note "Peques: $(texts)"

# 8. La pantalla de arranque (al volver a abrir FitoTV)
adb shell am force-stop "$PKG"; sleep 1
rec r5-arranque 30
launch
sleep 0.6; shot N01-arranque
sleep 1.2; shot N02-arranque-2
sleep 6; shot N03-tras-arranque
fin_rec r5-arranque

# ---------------------------------------------------------------- revisión
adb logcat -d -b crash 2>/dev/null | head -40
[ "$(adb shell "ps -A" | grep -c fitotv)" -gt 0 ] && note "la app sigue abierta" || note "LA APP SE CERRÓ"
ls -la "$OUT"
