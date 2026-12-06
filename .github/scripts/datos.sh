#!/usr/bin/env bash
# Datos del portal (foto horizontal, descripción, IMDb, tráiler): la app de lanzamiento con la fuente
# de la cuenta, en el emulador, debe pedir a /api/fondos los títulos que va mostrando.
# Las 16 pruebas aprobadas en el documento, contra:
#   - el portal local (wrangler dev) con la fuente asignada a Ana y el interruptor general prendido;
#   - un servidor Xtream de prueba (nuestro, videos hechos aquí) que cuenta conexiones, permite 3 y
#     solo acepta la contraseña vigente (para la prueba 14);
#   - otro servidor de prueba sin límite para la lista M3U (prueba 15);
#   - «otras teles» simuladas: sesiones del portal y clientes que abren videos en el servidor.
# Nada de esto usa una fuente real. El resumen va a recorrido/fuente4.txt.
set -u
OUT=recorrido
mkdir -p "$OUT"
PKG=com.fitotv.familia.dev
F="$OUT/datos.txt"
: > "$F"
note() { echo "$*" | tee -a "$F"; }
shot() {
  adb exec-out screencap -p > "$OUT/$1.png"; echo "captura $1"
  # Las del tráiler también van en el registro (los archivos de la prueba no se pueden bajar desde la sesión).
  case "$1" in D-T*) ffmpeg -hide_banner -loglevel error -y -i "$OUT/$1.png" -vf scale=640:-1 -q:v 7 "/tmp/$1.jpg" && {
    echo "IMG-INICIO $1"; base64 -w 0 "/tmp/$1.jpg"; echo; echo "IMG-FIN $1"; } ;; esac
}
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
ok() { note "OK: $*"; echo "OK" >> "$OUT/fuente4-cuenta.txt"; }
falta() { note "FALTA: $*"; echo "FALTA" >> "$OUT/fuente4-cuenta.txt"; }
: > "$OUT/fuente4-cuenta.txt"
ahora() { date +%s.%N; }

# ---------------------------------------------------------------- videos de prueba (propios) y servidores
MEDIA=/tmp/fuente4
mkdir -p "$MEDIA/hls"
v="-f lavfi -i testsrc2=size=640x360:rate=25 -f lavfi -i sine=frequency=440:sample_rate=48000 -map 0:v -map 1:a -c:v libx264 -preset ultrafast -pix_fmt yuv420p -g 50 -c:a aac -b:a 96k"
ffmpeg -hide_banner -loglevel error -y $v -t 600 -f mpegts "$MEDIA/aac.ts"
ffmpeg -hide_banner -loglevel error -y -i "$MEDIA/aac.ts" -c copy -f segment -segment_time 6 -segment_format mpegts "$MEDIA/hls/seg%03d.ts"
ffmpeg -hide_banner -loglevel error -y $v -t 300 "$MEDIA/pista.mkv"
for i in 0 1 2 3 4 5 6 7; do
  ffmpeg -y -loglevel error -f lavfi -i "testsrc2=size=1280x720" -frames:v 1 "$MEDIA/fondo$i.jpg"
  ffmpeg -y -loglevel error -f lavfi -i "testsrc2=size=400x600" -frames:v 1 "$MEDIA/portada$i.jpg"
done
CLAVE1="clave-prueba-uno"
CLAVE2="clave-prueba-dos"
REG="$OUT/fuente4-registro.jsonl"
: > "$REG"
# La fuente: cuenta conexiones, permite 3 y solo acepta la contraseña vigente.
# Logo de título de prueba (letras blancas sin fondo), para ver las portadas con logo.
ffmpeg -y -loglevel error -f lavfi -i "color=c=black@0.0:s=600x220,format=rgba" -vf "drawtext=text='FARO DEL NORTE':fontcolor=white:fontsize=68:x=(w-tw)/2:y=(h-th)/2:borderw=3:bordercolor=0xFF4FA3" -frames:v 1 "$MEDIA/logo_titulo.png" || true
FALSO_RECIENTES=1 FALSO_MODO=realista FALSO_MEDIA="$MEDIA" FALSO_PANTALLAS=3 FALSO_CONTAR=1 FALSO_FORMATOS=ts FALSO_TS_DURACION=600 FALSO_REGISTRO="$REG" FALSO_CLAVE="$CLAVE1" \
  nohup python3 .github/scripts/xtream_falso.py 8769 >/dev/null 2>&1 &
# La lista M3U de la cuenta: otro servidor, sin límite.
REG_M3U="$OUT/fuente4-registro-m3u.jsonl"
: > "$REG_M3U"
FALSO_MODO=realista FALSO_MEDIA="$MEDIA" FALSO_CONTAR=1 FALSO_PANTALLAS=99 FALSO_FORMATOS=ts FALSO_TS_DURACION=600 FALSO_REGISTRO="$REG_M3U" \
  nohup python3 .github/scripts/xtream_falso.py 8770 >/dev/null 2>&1 &
X=http://127.0.0.1:8769
(
  cd portal
  npm install --no-audit --no-fund --loglevel=error >/dev/null 2>&1
  printf 'ADMIN_CLAVE="prueba-emulador"\nFUENTES_LLAVE="llave-solo-para-el-emulador"\nTMDB_TOKEN="falso-solo-para-el-emulador"\n' > .dev.vars
  npx wrangler d1 migrations apply fitotv --local >/dev/null 2>&1
  # Datos de TMDB de prueba ya guardados para unas cuantas (con logo y póster sin letras), así se ven sin internet.
  AHORA=$(date +%s)000; HOY=$(date -u +%F); IMG=http://10.0.2.2:8769/img
  FILAS=""
  for n in 120 119 118 117 116 115 114 113; do
    anio=$((1990 + n % 36))
    est=$([ $((n % 2)) -eq 0 ] && echo "$HOY" || echo "2001-05-01")
    for a in $anio 2026; do
      FILAS="$FILAS('peli:pelicula numero $n:$a','$IMG/fondo$((n % 8)).jpg',$n,$AHORA,'Una guardafaros descubre que la luz de su faro guía a alguien más.','tt0000001','','7.4',$AHORA,'dQw4w9WgXcQ',1,'$IMG/logo_titulo.png','$( [ $((n % 3)) = 0 ] || echo "$IMG/portada$((n % 8)).jpg")','$est','',$AHORA,'13+','Drama, Misterio','dQw4w9WgXcQ:lat,jNQXAC9IVRw:en'),"
    done
  done
  for n in 40 39 38; do
    ult=$([ $n -eq 40 ] && echo "2|1|$HOY" || echo "1|5|$HOY")
    for a in "" 2021 2020; do
      FILAS="$FILAS('serie:serie $n:$a','$IMG/fondo$((n % 8)).jpg',$n,$AHORA,'Una serie de prueba.','','','8.1',$AHORA,'',0,'$IMG/logo_titulo.png','$IMG/portada$((n % 8)).jpg','2020-01-01','$ult',$AHORA,'14+','Comedia',''),"
    done
  done
  npx wrangler d1 execute fitotv --local --command "INSERT OR REPLACE INTO tmdb_fondos (clave, fondo, tmdb_id, buscado, sinopsis, imdb_id, rt, imdb_nota, calificado, trailer, trailer_es, logo, poster_limpio, estreno, ultimo, detalle, clasif, generos, trailers) VALUES ${FILAS%,}" >/dev/null 2>&1 && echo "tmdb de prueba: listo" >> "$F"
  nohup npx wrangler dev --port 8787 --ip 0.0.0.0 --local > /tmp/wrangler.log 2>&1 &
)
B=http://127.0.0.1:8787
for i in $(seq 1 60); do curl -fs -o /dev/null "$B/" && break; sleep 2; done
note "Portal local: $(curl -s -o /dev/null -w '%{http_code}' "$B/")"
LISTA="http://10.0.2.2:8770/get.php?username=prueba&password=1234&type=m3u_plus&output=ts"
SEM=$(cd portal && node semilla.mjs "$B" "$LISTA")
note "Semilla: $(echo "$SEM" | sed 's/"cookie":"[^"]*"//')"
PREP=$(node .github/scripts/portal_fuente.mjs "$B" preparar "http://10.0.2.2:8769" "$CLAVE1")
note "Fuente asignada a Ana en el portal: $PREP"
UID_=$(echo "$PREP" | python3 -c 'import sys,json;print(json.load(sys.stdin)["usuario"])')
OTRA=$(node .github/scripts/otra_tele.mjs "$B" entrar)
otra() { local c="$1"; shift; node .github/scripts/otra_tele.mjs "$B" "$c" "$OTRA" "$@"; }
resumen() { otra resumen "$1"; }
ficha() { node .github/scripts/portal_fuente.mjs "$B" ficha "$UID_"; }
activas() { curl -s --max-time 3 "$X/_estado" | python3 -c 'import sys,json;print(json.load(sys.stdin)["activas"])' 2>/dev/null || echo "?"; }
eventos_desde() { python3 - "$REG" "$1" "$2" <<'P'
import json, sys
n = 0
for l in open(sys.argv[1]):
    d = json.loads(l)
    n += d["t"] >= float(sys.argv[2]) and d["evento"] == sys.argv[3]
print(n)
P
}
max_desde() { python3 - "$REG" "$1" <<'P'
import json, sys
m = 0
for l in open(sys.argv[1]):
    d = json.loads(l)
    if d["t"] >= float(sys.argv[2]) and d["evento"] in ("abre", "cierra"):
        m = max(m, d["activas"] + (1 if d["evento"] == "cierra" else 0))
print(m)
P
}
segundos() { echo "$1" | grep -o "$2:[A-Z]*:[0-9]*s" | head -1 | grep -o '[0-9]*s$' | tr -d 's'; }
# Una «otra tele» que reproduce: pide lugar al portal y abre el video en el servidor (como haría su app).
declare -A SIM_PID SIM_TOK SIM_LAT
sim_ver() {
  local nombre="$1" canal="$2"
  local tok="${SIM_TOK[$nombre]:-}"
  [ -z "$tok" ] && tok=$(node .github/scripts/otra_tele.mjs "$B" entrar-como "$nombre")
  SIM_TOK[$nombre]=$tok
  local r; r=$(node .github/scripts/otra_tele.mjs "$B" iniciar "$tok" "Canal $canal")
  note "  $nombre pide lugar: ${r%% *}"
  SIM_CODE="${r%% *}"
  if [ "${r%% *}" = "200" ]; then
    curl -s -o /dev/null --max-time 900 "$X/live/ana.prueba/$CLAVE1/$canal.ts" &
    SIM_PID[$nombre]=$!
    node .github/scripts/otra_tele.mjs "$B" latir "$tok" "Canal $canal" 600 >/dev/null 2>&1 &
    SIM_LAT[$nombre]=$!
  fi
}
sim_parar() {
  local nombre="$1"
  [ -n "${SIM_PID[$nombre]:-}" ] && kill "${SIM_PID[$nombre]}" 2>/dev/null
  [ -n "${SIM_LAT[$nombre]:-}" ] && kill "${SIM_LAT[$nombre]}" 2>/dev/null
  [ -n "${SIM_TOK[$nombre]:-}" ] && node .github/scripts/otra_tele.mjs "$B" terminar "${SIM_TOK[$nombre]}" >/dev/null
  SIM_PID[$nombre]=""
}

adb wait-for-device
adb logcat -G 8M >/dev/null 2>&1
adb install -r app/build/outputs/apk/github/debug/app-github-debug.apk >/dev/null
adb shell pm clear "$PKG" >/dev/null
adb logcat -c
launch() { adb shell am start -n "$PKG/com.fitotv.MainActivity" --es portal "http://10.0.2.2:8787" --ez sinRecorrido true >/dev/null; }
launch

note ""
note "=== Prueba 1: entrar con FitoTV (sin pedir datos de la fuente) ==="
wait_text "Inicia sesión" 40; sleep 4
type_in "ana.robles"
key KEYCODE_DPAD_DOWN
type_in "mora-tigre-421"
key KEYCODE_DPAD_DOWN
key KEYCODE_DPAD_CENTER
wait_text "Pon una contraseña tuya" 30; sleep 1
key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_RIGHT; sleep 1
key KEYCODE_DPAD_CENTER
if wait_text "Tus canales ya están aquí" 20; then for i in 1 2 3 4; do key KEYCODE_DPAD_CENTER; sleep 1; done; fi
wait_text "Hola, Ana" 30
sleep 20; shot F4-01-inicio
I1=$(texts); note "Inicio: $I1"
if echo "$I1" | grep -q "Servidor de prueba FitoTV" && echo "$I1" | grep -q "Película número"; then ok "prueba 1: entró solo con su usuario y contraseña de FitoTV y ya ve la fuente"; else falta "prueba 1: no llegó al inicio con la fuente"; fi
note "Conexiones con el inicio abierto: $(activas)"


fondos() { grep -c "POST /api/fondos" /tmp/wrangler.log 2>/dev/null || echo 0; }
titulos() { grep -o "fondos llegan=[0-9]*" /tmp/wrangler.log | cut -d= -f2 | paste -sd+ | bc 2>/dev/null || echo 0; }
estado() { note "  $1: $(fondos) pedidos, $(titulos) títulos"; }
note ""
note "=== Datos del portal ==="
estado "con el inicio abierto"
shot D-00-inicio
key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_DOWN; sleep 2; key KEYCODE_DPAD_DOWN; sleep 3; shot D-00b-inicio-filas
# Al menú lateral y de regreso: el foco y la pantalla deben quedar donde estaban.
key KEYCODE_DPAD_RIGHT; sleep 1.5; shot D-00c-antes-del-menu
key KEYCODE_DPAD_LEFT; key KEYCODE_DPAD_LEFT; key KEYCODE_DPAD_LEFT; sleep 2; shot D-00d-menu
key KEYCODE_DPAD_RIGHT; sleep 3; shot D-00e-regreso-del-menu
key KEYCODE_DPAD_DOWN; sleep 2; key KEYCODE_DPAD_LEFT; key KEYCODE_DPAD_LEFT; key KEYCODE_DPAD_LEFT; key KEYCODE_DPAD_LEFT; sleep 2; key KEYCODE_DPAD_RIGHT; sleep 3; shot D-00f-regreso-del-menu-2
key KEYCODE_DPAD_UP; key KEYCODE_DPAD_UP; key KEYCODE_DPAD_UP; sleep 1
menu 4; sleep 8; shot D-01-peliculas
key KEYCODE_DPAD_RIGHT; sleep 4; shot D-01b-portada-abierta
key KEYCODE_DPAD_LEFT; sleep 1
note "Películas: $(texts | cut -c1-300)"
for i in 1 2 3 4 5 6; do key KEYCODE_DPAD_RIGHT; sleep 1.5; done
sleep 5; estado "Películas, primera fila recorrida"
for f in 1 2 3; do
  key KEYCODE_DPAD_DOWN; sleep 3
  for i in 1 2 3 4 5 6 7 8; do key KEYCODE_DPAD_RIGHT; sleep 1.2; done
  sleep 5; shot D-02-fila$f; estado "Películas, fila $((f + 1)) recorrida"
done
menu 5; sleep 8
for f in 1 2; do
  for i in 1 2 3 4 5 6; do key KEYCODE_DPAD_RIGHT; sleep 1.2; done
  key KEYCODE_DPAD_DOWN; sleep 3
done
sleep 5; shot D-03-series; estado "Series recorridas"
B0=$(titulos)
menu 4; sleep 2; key KEYCODE_DPAD_DOWN; sleep 2; key KEYCODE_DPAD_DOWN; sleep 2
for i in $(seq 1 12); do key KEYCODE_DPAD_RIGHT; sleep 1; done
sleep 6; estado "Películas otra vez, más adentro"
N=$(fondos); T=$(titulos)
if [ "$T" -gt 40 ]; then ok "la tele pidió datos de lo que fue mostrando ($T títulos en $N pedidos)"; else falta "la tele pidió pocos títulos ($T en $N pedidos)"; fi
note "Lo que vio el portal (rutas, sin datos):"
grep -oE "(GET|POST) /api/[a-z/]+[^ ]* [0-9]{3}" /tmp/wrangler.log | sed -E 's#/api/perfiles/[^/ ]+#/api/perfiles/…#; s#/api/catalogo/serie/[^ ]+#/api/catalogo/serie/…#; s#/api/codigo/[^ ]+#/api/codigo/…#' | sort | uniq -c | sort -rn | head -20 | tee -a "$F"
note ""
note "=== Tráiler: idioma y subtítulos ==="
# Desde Novedades (la primera es una película con tráilers de prueba en latino e inglés).
adb shell am force-stop "$PKG"; sleep 1; launch
if wait_text "Pon una contraseña tuya" 25; then sleep 1; key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_RIGHT; sleep 1; key KEYCODE_DPAD_CENTER; fi
if wait_text "Tus canales ya están aquí" 10; then for i in 1 2 3 4; do key KEYCODE_DPAD_CENTER; sleep 1; done; fi
# En cuanto sale Novedades, OK sobre la primera (después pasa sola a las demás).
wait_text "más novedades" 30; shot D-T00-inicio
adb logcat -c
key KEYCODE_DPAD_CENTER; sleep 6; shot D-T0-ficha
key KEYCODE_DPAD_RIGHT; key KEYCODE_DPAD_RIGHT; sleep 1; shot D-T0b-boton-trailer
key KEYCODE_DPAD_CENTER; sleep 7; shot D-T1-trailer-latino
key KEYCODE_DPAD_DOWN; sleep 4; shot D-T2-subtitulos
key KEYCODE_DPAD_UP; sleep 1; shot D-T3-menu-idioma
key KEYCODE_DPAD_DOWN; sleep 0.5; key KEYCODE_DPAD_CENTER; sleep 7; shot D-T4-ingles
key KEYCODE_BACK; sleep 2; shot D-T5-atras
note "Tráiler (registro): $(adb logcat -d | grep -a "FitoTrailer" | tail -10 | cut -c1-200 | tr '\n' ' ')"
note "Tráiler (textos): $(texts | cut -c1-300)"
note "La tele (cierres):"
adb logcat -d | grep -E "FATAL|E AndroidRuntime" | tail -20 | tee -a "$F"
