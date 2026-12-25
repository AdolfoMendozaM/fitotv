#!/usr/bin/env bash
# Recorrido de la versión de lanzamiento: servidor de FitoTV en la compu (wrangler) y la app entrando
# con usuario y contraseña, viendo sus listas, quedándose sin acceso y entrando con el celular.
set -u
OUT=recorrido
mkdir -p "$OUT"
PKG=com.fitotv.familia.dev
F="$OUT/lanzamiento.txt"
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
pasar_tutorial() { if wait_text "Tus canales ya están aquí" 20; then for i in 1 2 3 4; do key KEYCODE_DPAD_CENTER; sleep 1; done; fi; }
type_in() { key KEYCODE_DPAD_CENTER; sleep 1; adb shell input text "$1"; sleep 0.6; key KEYCODE_BACK; sleep 0.6; }

# ---------------------------------------------------------------- servidor y lista de prueba
rm -f /tmp/reg.jsonl; FALSO_MODO=realista FALSO_CONTAR=1 FALSO_PANTALLAS=3 FALSO_FORMATOS=ts FALSO_REGISTRO=/tmp/reg.jsonl nohup python3 .github/scripts/xtream_falso.py 8769 >/dev/null 2>&1 &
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
note "Semilla: $(echo "$SEM" | sed 's/"cookie":"[^"]*"//')"
UID_=$(echo "$SEM" | node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>console.log(JSON.parse(s).id))')
COOKIE=$(echo "$SEM" | node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>console.log(JSON.parse(s).cookie))')
admin() { curl -s -X "$1" -H "content-type: application/json" -H "x-fitotv: 1" -H "cookie: $COOKIE" "http://127.0.0.1:8787$2" ${3:+-d "$3"}; echo; }

adb wait-for-device
adb install -r app/build/outputs/apk/github/debug/app-github-debug.apk >/dev/null
adb shell pm clear "$PKG" >/dev/null
adb logcat -c
launch() { adb shell am start -n "$PKG/com.fitotv.MainActivity" --es portal "http://10.0.2.2:8787" --ez sinRecorrido true >/dev/null; }
launch

# ---------------------------------------------------------------- entrar con usuario y contraseña
wait_text "Inicia sesión" 40; sleep 4; shot L01-iniciar-sesion
note "Inicio de sesión: $(texts)"
type_in "ana.robles"
key KEYCODE_DPAD_DOWN
type_in "mora-tigre-421"
screen_has "mora-tigre-421" && note "MAL: la contraseña se ve sin pedirlo" || note "OK: la contraseña sale con puntos"
key KEYCODE_DPAD_RIGHT; sleep 1; shot Z01-ojito
key KEYCODE_DPAD_CENTER; sleep 1; shot Z02-se-ve
screen_has "mora-tigre-421" && note "OK: con el ojito se ve" || note "MAL: con el ojito no se ve"
key KEYCODE_DPAD_CENTER; sleep 1
screen_has "mora-tigre-421" && note "MAL: no se escondió" || note "OK: otro OK la esconde"
key KEYCODE_DPAD_DOWN
sleep 1; shot L02-datos-escritos
key KEYCODE_DPAD_CENTER
wait_text "Pon una contraseña tuya" 30; sleep 1; shot L03-contrasena-propia
note "Contraseña propia: $(texts)"
type_in "girasol24"; key KEYCODE_DPAD_RIGHT; key KEYCODE_DPAD_CENTER; sleep 1; shot Z03-nueva-se-ve
key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_LEFT; sleep 1; shot L03b-guardar
key KEYCODE_DPAD_CENTER
for v in $(seq 1 25); do
  if screen_has "Paso [0-9] de"; then key KEYCODE_DPAD_CENTER; sleep 2
  elif screen_has "Hola, Ana"; then break; else sleep 1; fi
done
sleep 14; shot Z03b-inicio
note "La nueva contraseña entra: $(curl -s -X POST -H 'content-type: application/json' -d '{"usuario":"ana.robles","clave":"girasol24"}' http://127.0.0.1:8787/api/entrar | head -c 12)"
menu() { for i in 1 2 3 4 5 6 7; do key KEYCODE_DPAD_LEFT; done; for i in 1 2 3 4 5 6; do key KEYCODE_DPAD_UP; done; for i in $(seq 1 "$1"); do key KEYCODE_DPAD_DOWN; done; key KEYCODE_DPAD_CENTER; sleep 3; }
abre() { grep -c '"evento": "abre"' /tmp/reg.jsonl 2>/dev/null || true; }
menu 2; sleep 5; shot Z04-tv
key KEYCODE_DPAD_RIGHT; sleep 2; key KEYCODE_DPAD_CENTER; sleep 8; shot Z04b-cuadro
for v in 1 2 3 4; do screen_has "LO QUE SIGUE" || break; key KEYCODE_DPAD_CENTER; sleep 8; done
key KEYCODE_DPAD_CENTER; sleep 1; shot Z05-canal
note "Canal abierto: $(texts)"
A=$(abre); key KEYCODE_DPAD_DOWN; sleep 1; shot Z06-abajo; note "Abajo: $(texts)"; sleep 7; shot Z07-ya-se-ve
B=$(abre); [ $((B-A)) = 1 ] && note "OK: una vez abajo abrió el siguiente canal sin OK" || note "MAL: abajo abrió $((B-A))"
adb shell input keyevent KEYCODE_DPAD_DOWN KEYCODE_DPAD_DOWN KEYCODE_DPAD_DOWN; sleep 8; shot Z08-tres-abajo; key KEYCODE_DPAD_RIGHT; note "Tres abajo: $(texts)"
C=$(abre); [ $((C-B)) -le 2 ] && [ $((C-B)) -ge 1 ] && note "OK: pasar rápido por tres abrió $((C-B))" || note "MAL: tres rápidos abrió $((C-B))"
key KEYCODE_DPAD_UP; sleep 8; D=$(abre); [ $((D-C)) = 1 ] && note "OK: arriba regresó un canal" || note "MAL: arriba abrió $((D-C))"
shot Z09-arriba
note "Señales: $(python3 -c "import json;e=[json.loads(l) for l in open('/tmp/reg.jsonl')];v=[x for x in e if x['evento']=='abre'];print([x['stream'] for x in v],'máximo a la vez',max(x['activas'] for x in e))")"
cp /tmp/reg.jsonl "$OUT/reg.jsonl"
adb logcat -d | grep -E "FitoTV|FitoDetalle|FitoVideo|AndroidRuntime|FATAL" | tail -80 > "$OUT/logcat-zap.txt"
