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
FALSO_MODO=realista nohup python3 .github/scripts/xtream_falso.py 8769 >/dev/null 2>&1 &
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
key KEYCODE_DPAD_DOWN
sleep 1; shot L02-datos-escritos
key KEYCODE_DPAD_CENTER
wait_text "Pon una contraseña tuya" 30; sleep 1; shot L03-contrasena-propia
note "Contraseña propia: $(texts)"
key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_RIGHT; sleep 1; shot L03b-ahora-no
key KEYCODE_DPAD_CENTER
# La primera vez en esta tele sale el tutorial (4 pasos): se pasa con OK.
pasar_tutorial
# Ya tenía un perfil (creado en "otra tele"): va directo a su inicio.
wait_text "Hola, Ana" 20 && shot L04-hola
sleep 12; shot L05-inicio
note "Inicio: $(texts)"
note "Portal (perfil y teles): $(admin GET /admin/api/usuarios/$UID_ | head -c 900)"

# ---------------------------------------------------------------- tus listas y tu cuenta (Ajustes)
# Ajustes es lo último del menú lateral; ahí la tercera fila es "Tu cuenta y tus listas".
for i in 1 2 3 4 5 6 7; do key KEYCODE_DPAD_LEFT; done
for i in $(seq 1 12); do key KEYCODE_DPAD_DOWN; done
key KEYCODE_DPAD_CENTER; sleep 3; shot L06-ajustes
note "Ajustes: $(texts)"
key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_DOWN
key KEYCODE_DPAD_CENTER; sleep 3; shot L07-tus-listas
note "Tus listas: $(texts)"
key KEYCODE_BACK; sleep 1; key KEYCODE_BACK; sleep 2

# ---------------------------------------------------------------- se queda sin acceso (pausa) y vuelve
note "Pausa: $(admin POST /admin/api/usuarios/$UID_/estado '{"estado":"pausado"}')"
key KEYCODE_HOME; sleep 3; launch
wait_text "pausa" 30; sleep 1; shot L08-en-pausa
note "En pausa: $(texts)"
note "Quitar la pausa: $(admin POST /admin/api/usuarios/$UID_/estado '{"estado":"activo"}')"
key KEYCODE_DPAD_CENTER
wait_text "Hola, Ana" 20; sleep 8; shot L09-de-vuelta

# ---------------------------------------------------------------- entrar con el celular (código)
adb shell pm clear "$PKG" >/dev/null
launch
wait_text "Entra con tu celular" 40; sleep 3
CODE=$(texts | grep -oE '[A-Z0-9]{3}-[A-Z0-9]{3}' | head -1)
shot L10-codigo
note "Código en la tele: $CODE"
note "El celular aprueba: $(curl -s -X POST -H 'content-type: application/json' -d '{"usuario":"ana.robles","clave":"mora-tigre-421"}' http://127.0.0.1:8787/api/codigo/$CODE/aprobar)"
pasar_tutorial
wait_text "Hola, Ana" 25 || wait_text "contraseña tuya" 5
sleep 2; shot L11-entro-con-celular
note "Después del código: $(texts)"

note "Portal al final: $(admin GET /admin/api/usuarios/$UID_ | head -c 1200)"
adb logcat -d | grep -E "FitoTV|AndroidRuntime|FATAL" | tail -60 > "$OUT/logcat-lanzamiento.txt"
tail -40 /tmp/wrangler.log > "$OUT/wrangler.txt"
