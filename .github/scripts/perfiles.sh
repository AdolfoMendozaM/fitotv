#!/usr/bin/env bash
# Fase 2 de fuentes autenticadas, versión con cuenta: el progreso y los perfiles entre teles.
#   Prueba 4: una película abre 1 conexión y su progreso queda en la cuenta.
#   Prueba 5: un episodio queda en «Seguir viendo».
#   Prueba 12: lo que se vio en otra tele sigue en el mismo minuto aquí (y lo de aquí se sube al irse).
#   Prueba 13: dos perfiles no ven lo del otro.
#   Mezcla: lo que hizo otra tele mientras esta tenía cambios sin subir no se pierde.
# La "otra tele" es otra sesión de la misma cuenta contra el portal local (otra_tele.mjs).
set -u
OUT=recorrido
mkdir -p "$OUT"
PKG=com.fitotv.familia.dev
F="$OUT/perfiles.txt"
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
ok() { note "OK: $*"; }
falta() { note "FALTA: $*"; }

# ---------------------------------------------------------------- videos de prueba (propios) y servidores
MEDIA=/tmp/perfiles
mkdir -p "$MEDIA/hls"
v="-f lavfi -i testsrc2=size=640x360:rate=25 -f lavfi -i sine=frequency=440:sample_rate=48000 -map 0:v -map 1:a -c:v libx264 -preset ultrafast -pix_fmt yuv420p -g 50 -c:a aac -b:a 96k"
ffmpeg -hide_banner -loglevel error -y $v -t 600 -f mpegts "$MEDIA/aac.ts"
ffmpeg -hide_banner -loglevel error -y -i "$MEDIA/aac.ts" -c copy -f segment -segment_time 6 -segment_format mpegts "$MEDIA/hls/seg%03d.ts"
ffmpeg -hide_banner -loglevel error -y $v -t 300 "$MEDIA/pista.mkv"
for i in 0 1 2 3 4 5 6 7; do
  ffmpeg -y -loglevel error -f lavfi -i "testsrc2=size=1280x720" -frames:v 1 "$MEDIA/fondo$i.jpg"
  ffmpeg -y -loglevel error -f lavfi -i "testsrc2=size=400x600" -frames:v 1 "$MEDIA/portada$i.jpg"
done
REG="$OUT/perfiles-registro.jsonl"
: > "$REG"
FALSO_MODO=realista FALSO_MEDIA="$MEDIA" FALSO_PANTALLAS=3 FALSO_CONTAR=1 FALSO_TS_DURACION=600 FALSO_REGISTRO="$REG" \
  nohup python3 .github/scripts/xtream_falso.py 8769 >/dev/null 2>&1 &
X=http://127.0.0.1:8769
(
  cd portal
  npm install --no-audit --no-fund --loglevel=error >/dev/null 2>&1
  printf 'ADMIN_CLAVE="prueba-emulador"\n' > .dev.vars
  npx wrangler d1 migrations apply fitotv --local >/dev/null 2>&1
  nohup npx wrangler dev --port 8787 --ip 0.0.0.0 --local > /tmp/wrangler.log 2>&1 &
)
B=http://127.0.0.1:8787
for i in $(seq 1 60); do curl -fs -o /dev/null "$B/" && break; sleep 2; done
note "Portal local: $(curl -s -o /dev/null -w '%{http_code}' "$B/")"
LISTA="http://10.0.2.2:8769/get.php?username=prueba&password=1234&type=m3u_plus&output=ts"
SEM=$(cd portal && node semilla.mjs "$B" "$LISTA")
note "Semilla: $(echo "$SEM" | sed 's/"cookie":"[^"]*"//')"
OTRA=$(node .github/scripts/otra_tele.mjs "$B" entrar)
otra() { local c="$1"; shift; node .github/scripts/otra_tele.mjs "$B" "$c" "$OTRA" "$@"; }
resumen() { otra resumen "$1"; }
activas() { curl -s --max-time 3 "$X/_estado" | python3 -c 'import sys,json;print(json.load(sys.stdin)["activas"])' 2>/dev/null || echo "?"; }
abiertas_desde() { python3 - "$REG" "$1" <<'P'
import json, sys
n = 0
for l in open(sys.argv[1]):
    d = json.loads(l)
    n += d["t"] >= float(sys.argv[2]) and d["evento"] == "abre"
print(n)
P
}
segundos() { echo "$1" | grep -o "$2:[A-Z]*:[0-9]*s" | head -1 | grep -o '[0-9]*s$' | tr -d 's'; }

adb wait-for-device
adb logcat -G 8M >/dev/null 2>&1
adb install -r app/build/outputs/apk/github/debug/app-github-debug.apk >/dev/null
adb shell pm clear "$PKG" >/dev/null
adb logcat -c
launch() { adb shell am start -n "$PKG/com.fitotv.MainActivity" --es portal "http://10.0.2.2:8787" --ez sinRecorrido true >/dev/null; }
launch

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
wait_text "Hola, Ana" 20
sleep 14; shot P00-inicio
note "Inicio: $(texts)"

# ================================================================ Prueba 4: película
note ""
note "=== Prueba 4: película (1 conexión; el progreso se guarda) ==="
menu 4; sleep 2; shot P01-peliculas
key KEYCODE_DPAD_RIGHT; sleep 1; key KEYCODE_DPAD_CENTER; sleep 6; shot P02-ficha
note "Ficha: $(texts)"
note "Conexiones con la ficha abierta (sin verla): $(activas)"
T0=$(date +%s.%N)
for i in 1 2 3; do key KEYCODE_DPAD_LEFT; done
key KEYCODE_DPAD_CENTER
sleep 20
note "Viendo la película: $(activas) conexión(es) abiertas"
sleep 20
key KEYCODE_DPAD_CENTER; sleep 3; shot P03-pelicula-en-pausa
note "En pausa: $(texts)"
key KEYCODE_BACK; sleep 5
note "Conexiones que abrió la película: $(abiertas_desde "$T0") (pedazos uno tras otro; a la vez nunca más de 1)"
R=$(resumen perfilana1); note "La cuenta tiene: $R"
MOVIE=$(echo "$R" | grep -o 'xm[0-9]*:MOVIE' | head -1 | cut -d: -f1)
S=$(segundos "$R" "$MOVIE")
if [ -n "$MOVIE" ] && [ "${S:-0}" -ge 30 ]; then ok "prueba 4: la película $MOVIE quedó en la cuenta en ${S} s"; else falta "prueba 4: la película no quedó en la cuenta con su progreso"; fi
NOMBRE_PELI="Película número $(( ${MOVIE#xm} - 100000 ))"
key KEYCODE_BACK; sleep 2

# ================================================================ Prueba 5: episodio
note ""
note "=== Prueba 5: episodio (queda en «Seguir viendo») ==="
menu 5; sleep 2; key KEYCODE_DPAD_RIGHT; sleep 1; key KEYCODE_DPAD_CENTER; sleep 8; shot P04-ficha-serie
note "Ficha de la serie: $(texts)"
for i in 1 2 3; do key KEYCODE_DPAD_LEFT; done
key KEYCODE_DPAD_CENTER
sleep 30
note "Viendo el episodio: $(activas) conexión(es) abiertas"
key KEYCODE_BACK; sleep 2; key KEYCODE_BACK; sleep 2
menu 1; sleep 8; shot P05-inicio-seguir-viendo
INICIO=$(texts); note "Inicio: $INICIO"
R=$(resumen perfilana1); note "La cuenta tiene: $R"
if echo "$R" | grep -q ':SERIES:'; then ok "prueba 5: el episodio quedó en «Seguir viendo» de la cuenta"; else falta "prueba 5: el episodio no quedó en la cuenta"; fi

# ================================================================ Prueba 12: progreso en otra tele
note ""
note "=== Prueba 12: progreso en otra tele ==="
note "$(otra avanzar perfilana1 "$MOVIE" 150000)"
note "$(otra favorito perfilana1 xl5)"
# La tele se entera al volver a FitoTV (revisa la cuenta). En Películas, «Sigue viendo» va primero.
key KEYCODE_HOME; sleep 3; launch; sleep 10
adb logcat -c
menu 4; sleep 3; shot P06-peliculas-sigue-viendo
key KEYCODE_DPAD_CENTER; sleep 6
if screen_has "Reproducir\|Continuar"; then note "Se abrió la ficha: $(texts)"; for i in 1 2 3; do key KEYCODE_DPAD_LEFT; done; key KEYCODE_DPAD_CENTER; fi
sleep 12; shot P07-sigue-donde-iba
ABRE=$(adb logcat -d -s FitoDetalle | grep -o "abre $MOVIE en [0-9]* s" | tail -1)
note "La tele: $ABRE"
S=$(echo "$ABRE" | grep -o '[0-9]* s' | tr -d ' s')
if [ "${S:-0}" -ge 140 ] && [ "${S:-0}" -le 150 ]; then ok "prueba 12: siguió en el minuto de la otra tele (${S} s)"; else falta "prueba 12: no siguió en el minuto de la otra tele (${S:-?} s)"; fi

note "--- Botón Inicio con la película: se guarda y se sube al momento"
note "Antes de Inicio: $(activas) conexión(es)"
key KEYCODE_HOME; sleep 4
note "4 s después de Inicio: $(activas) conexión(es)"
SUELTA=$(adb logcat -d -s FitoConexiones | grep -o "se suelta la película en [0-9]* s" | tail -1)
note "La tele: $SUELTA"
EN=$(echo "$SUELTA" | grep -o '[0-9]* s' | tr -d ' s')
R=$(resumen perfilana1); note "La cuenta tiene: $R"
S=$(segundos "$R" "$MOVIE")
if [ -n "$EN" ] && [ "${S:-0}" -ge $(( EN - 1 )) ] && [ "${S:-0}" -ge 150 ]; then ok "al irse a segundo plano se subió dónde iba (${S} s)"; else falta "al irse a segundo plano no se subió dónde iba (cuenta ${S:-?} s, tele ${EN:-?} s)"; fi
launch; sleep 6; shot P08-al-volver
VUELVE=$(adb logcat -d -s FitoConexiones | grep -o "la película queda en pausa en [0-9]* s" | tail -1)
note "La tele: $VUELVE"
if [ -n "$VUELVE" ] && echo "$VUELVE" | grep -q "en $EN s\|en $(( EN + 1 )) s"; then ok "al volver, la película está en pausa donde iba"; else falta "al volver, la película no quedó en pausa donde iba"; fi
key KEYCODE_BACK; sleep 3; key KEYCODE_BACK; sleep 2

note "--- Mezcla: la otra tele agrega un favorito mientras esta tiene un cambio sin subir"
menu 2; sleep 4; key KEYCODE_DPAD_RIGHT; sleep 2; key KEYCODE_DPAD_CENTER; sleep 6
note "$(otra favorito perfilana1 xl9)"
sleep 5; key KEYCODE_BACK; sleep 6
R=$(resumen perfilana1); note "La cuenta tiene: $R"
if echo "$R" | grep -q 'xl9' && echo "$R" | grep -q 'xl5' && echo "$R" | grep -q ':LIVE:'; then ok "mezcla: quedaron los favoritos de la otra tele y el canal que vio esta"; else falta "mezcla: se perdió algo de una de las dos teles"; fi

# ================================================================ Prueba 13: perfiles separados
note ""
note "=== Prueba 13: perfiles separados ==="
note "$(otra perfil perfilbeto1 Beto xm100050 60000)"
key KEYCODE_HOME; sleep 3; launch; sleep 10
menu 0; sleep 3; shot P09-perfiles
note "Perfiles: $(texts)"
key KEYCODE_DPAD_RIGHT; key KEYCODE_DPAD_CENTER; sleep 12; shot P10-inicio-beto
T=$(texts); note "Inicio de Beto: $T"
if echo "$T" | grep -q 'Película número 50'; then ok "Beto ve lo suyo («Película número 50»)"; else falta "Beto no ve su película a medias"; fi
if echo "$T" | grep -q "$NOMBRE_PELI"; then falta "Beto ve la película de Ana ($NOMBRE_PELI)"; else ok "Beto no ve la película de Ana"; fi
menu 2; sleep 4; key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_CENTER; sleep 10; key KEYCODE_BACK; sleep 6
RB=$(resumen perfilbeto1); note "Beto en la cuenta: $RB"
RA=$(resumen perfilana1); note "Ana en la cuenta: $RA"
if echo "$RA" | grep -q 'xm100050\|xl7'; then falta "prueba 13: lo de Beto apareció en Ana"; else ok "prueba 13: lo de Beto no está en Ana"; fi
if echo "$RB" | grep -q "$MOVIE\|xl5\|xl9"; then falta "prueba 13: lo de Ana apareció en Beto"; else ok "prueba 13: lo de Ana no está en Beto"; fi
menu 0; sleep 3; key KEYCODE_DPAD_LEFT; key KEYCODE_DPAD_CENTER; sleep 12; shot P11-inicio-ana
T=$(texts); note "Inicio de Ana otra vez: $T"
if echo "$T" | grep -q 'Película número 50'; then falta "Ana ve la película de Beto"; else ok "Ana no ve la película de Beto"; fi

python3 - "$REG" <<'P' | tee -a "$F"
import json, sys
ev = [json.loads(l) for l in open(sys.argv[1])]
mx = max([e["activas"] for e in ev] or [0])
print(f"Conexiones en todo el recorrido: {sum(e['evento'] == 'abre' for e in ev)} abiertas, {sum(e['evento'] == 'rechaza' for e in ev)} rechazadas, máximo a la vez {mx}")
P
adb logcat -d | grep -E "FitoConexiones|FitoDetalle|AndroidRuntime" | tail -80 > "$OUT/perfiles-logcat.txt"
note "Listo."
