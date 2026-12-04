#!/usr/bin/env bash
# Fase 5, antes del piloto: la app 1.0.45 contra el servidor de prueba de Cloudflare (worker.js corriendo
# aquí con wrangler) y los videos de prueba de la versión «fuente-prueba» de GitHub. Revisa que la tele
# abra canales, películas y episodios que llegan por redirección, y que el progreso avance.
set -u
OUT=recorrido
mkdir -p "$OUT"
PKG=com.fitotv.familia.dev
F="$OUT/piloto.txt"
: > "$F"
note() { echo "$*" | tee -a "$F"; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; echo "captura $1"; }
key() { adb shell input keyevent "$@"; sleep 0.9; }
texts() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml 2>/dev/null | grep -o 'text="[^"]*"' | sed 's/text="//;s/"$//' | grep -v '^$' | tr '\n' '|'; echo; }
screen_has() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml 2>/dev/null | grep -q "$1"; }
wait_text() { for i in $(seq 1 "${2:-60}"); do if screen_has "$1"; then note "En pantalla: '$1' (${i} s)"; return 0; fi; sleep 1; done; note "NO apareció: '$1'"; return 1; }
type_in() { key KEYCODE_DPAD_CENTER; sleep 1; adb shell input text "$1"; sleep 0.6; key KEYCODE_BACK; sleep 0.6; }
menu() { for i in 1 2 3 4 5 6 7; do key KEYCODE_DPAD_LEFT; done; for i in 1 2 3 4 5 6; do key KEYCODE_DPAD_UP; done; for i in $(seq 1 "$1"); do key KEYCODE_DPAD_DOWN; done; key KEYCODE_DPAD_CENTER; sleep 3; }
: > "$OUT/piloto-cuenta.txt"
ok() { note "OK: $*"; echo OK >> "$OUT/piloto-cuenta.txt"; }
falta() { note "FALTA: $*"; echo FALTA >> "$OUT/piloto-cuenta.txt"; }
segundos() { echo "$1" | grep -o "$2:[A-Z]*:[0-9]*s" | head -1 | grep -o '[0-9]*s$' | tr -d 's'; }

note "Videos de prueba en GitHub: $(curl -s -o /dev/null -w '%{http_code}' -L -r 0-99 https://github.com/AdolfoMendozaM/fitotv/releases/download/fuente-prueba/canal-1.ts)"
MEDIA=/tmp/piloto; mkdir -p "$MEDIA"
ffmpeg -hide_banner -loglevel error -y -f lavfi -i testsrc2=size=640x360:rate=25 -f lavfi -i sine=frequency=440 -t 120 -c:v libx264 -preset ultrafast -c:a aac -f mpegts "$MEDIA/aac.ts"
FALSO_MODO=realista FALSO_MEDIA="$MEDIA" nohup python3 .github/scripts/xtream_falso.py 8770 >/dev/null 2>&1 &
(
  cd portal
  npm install --no-audit --no-fund --loglevel=error >/dev/null 2>&1
  printf 'ADMIN_CLAVE="prueba-emulador"\nFUENTES_LLAVE="llave-solo-para-el-emulador"\n' > .dev.vars
  npx wrangler d1 migrations apply fitotv --local >/dev/null 2>&1
  nohup npx wrangler dev --port 8787 --ip 0.0.0.0 --local > /tmp/wrangler.log 2>&1 &
)
(
  cd .github/scripts/fuente-prueba
  printf 'PRUEBA_CLAVE=clave-emulador\n' > .dev.vars
  nohup ../../../portal/node_modules/.bin/wrangler dev --port 8796 --ip 0.0.0.0 --inspector-port 9236 --local > /tmp/fuente-prueba.log 2>&1 &
)
B=http://127.0.0.1:8787
for i in $(seq 1 60); do curl -fs -o /dev/null "$B/" && curl -fs -o /dev/null http://127.0.0.1:8796/ && break; sleep 2; done
note "Portal local: $(curl -s -o /dev/null -w '%{http_code}' "$B/"); servidor de prueba: $(curl -s http://127.0.0.1:8796/)"
SEM=$(cd portal && node semilla.mjs "$B" "http://10.0.2.2:8770/get.php?username=prueba&password=1234&type=m3u_plus&output=ts")
PREP=$(FUENTE_USUARIO=prueba1 node .github/scripts/portal_fuente.mjs "$B" preparar "http://10.0.2.2:8796" "clave-emulador")
note "Fuente asignada: $PREP"
UID_=$(echo "$PREP" | python3 -c 'import sys,json;print(json.load(sys.stdin)["usuario"])')
OTRA=$(node .github/scripts/otra_tele.mjs "$B" entrar)
resumen() { node .github/scripts/otra_tele.mjs "$B" resumen "$OTRA" "$1"; }
ficha() { node .github/scripts/portal_fuente.mjs "$B" ficha "$UID_"; }

adb wait-for-device
adb install -r app/build/outputs/apk/github/debug/app-github-debug.apk >/dev/null
adb shell pm clear "$PKG" >/dev/null
adb logcat -c
adb shell am start -n "$PKG/com.fitotv.MainActivity" --es portal "http://10.0.2.2:8787" --ez sinRecorrido true >/dev/null
wait_text "Inicia sesión" 40; sleep 4
type_in "ana.robles"; key KEYCODE_DPAD_DOWN; type_in "mora-tigre-421"; key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_CENTER
wait_text "Pon una contraseña tuya" 30; sleep 1
key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_RIGHT; sleep 1; key KEYCODE_DPAD_CENTER
if wait_text "Tus canales ya están aquí" 20; then for i in 1 2 3 4; do key KEYCODE_DPAD_CENTER; sleep 1; done; fi
sleep 25; shot PI-01-inicio
I=$(texts); note "Inicio: $I"
if echo "$I" | grep -q "Servidor de prueba FitoTV" && echo "$I" | grep -q "Película de prueba"; then ok "la fuente de prueba llegó con sus películas"; else falta "no se ve la fuente de prueba"; fi

menu 2; sleep 5; shot PI-02-tv; note "TV: $(texts)"
key KEYCODE_DPAD_RIGHT; sleep 2; key KEYCODE_DPAD_CENTER; sleep 25; shot PI-03-canal
note "Viendo un canal: portal $(ficha)"
ERR=$(adb logcat -d | grep -c "FitoPlayer.*error\|PlaybackException\|Source error")
if ficha | grep -q "reproduciendo=1" && [ "$ERR" = "0" ]; then ok "el canal de prueba se ve (llega por redirección a GitHub)"; else falta "el canal de prueba no se vio ($ERR errores)"; fi
key KEYCODE_BACK; sleep 4

menu 4; sleep 3; shot PI-04-peliculas; note "Películas: $(texts)"
key KEYCODE_DPAD_RIGHT; sleep 1; key KEYCODE_DPAD_CENTER; sleep 8; shot PI-05-ficha
for i in 1 2 3; do key KEYCODE_DPAD_LEFT; done; key KEYCODE_DPAD_CENTER
sleep 45; shot PI-06-pelicula
key KEYCODE_BACK; sleep 5
R=$(resumen perfilana1); note "La cuenta: $R"
MOVIE=$(echo "$R" | grep -o 'xm[0-9]*:MOVIE' | head -1 | cut -d: -f1); S=$(segundos "$R" "$MOVIE")
if [ "${S:-0}" -ge 25 ]; then ok "la película de prueba avanzó ${S} s"; else falta "la película no avanzó (${S:-?} s)"; fi
key KEYCODE_BACK; sleep 2

menu 5; sleep 3; shot PI-07-series; note "Series: $(texts)"
key KEYCODE_DPAD_RIGHT; sleep 1; key KEYCODE_DPAD_CENTER; sleep 10; shot PI-08-serie
for i in 1 2 3; do key KEYCODE_DPAD_LEFT; done; key KEYCODE_DPAD_CENTER
sleep 40; shot PI-09-episodio
key KEYCODE_BACK; sleep 2; key KEYCODE_BACK; sleep 3
R=$(resumen perfilana1); note "La cuenta: $R"
if echo "$R" | grep -q ':SERIES:[1-9]'; then ok "el episodio de prueba avanzó"; else falta "el episodio no avanzó"; fi
note "Portal al final: $(ficha)"
note "Resultado: $(grep -c OK "$OUT/piloto-cuenta.txt") OK, $(grep -c FALTA "$OUT/piloto-cuenta.txt") FALTA"
adb logcat -d | grep -E "FitoConexiones|FitoDetalle|ExoPlayer|AndroidRuntime" | grep -v "clave-emulador" | tail -80 > "$OUT/piloto-logcat.txt"
note "Listo."
