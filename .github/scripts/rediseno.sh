#!/usr/bin/env bash
# Recorrido del rediseño: Inicio nuevo, TV con "Ahora" y "Después", panel de grupos, canales
# anteriores en el reproductor, Recientes, animaciones en Ajustes y la guía (con nombres reales de
# canales de paga, para ver qué tanto la encuentra).
set -u
OUT=recorrido
mkdir -p "$OUT"
PKG=com.fitotv.app.dev
F="$OUT/rediseno.txt"
: > "$F"

FALSO_MODO=realista FALSO_MEDIA=/tmp/pistas nohup python3 .github/scripts/xtream_falso.py 8769 >/dev/null 2>&1 &
sleep 1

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
adb shell am start -n "$PKG/com.fitotv.MainActivity" >/dev/null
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
# Arriba del primer canal está el botón del grupo; OK abre el panel de grupos.
for i in 1 2 3; do key KEYCODE_DPAD_UP; done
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
key KEYCODE_DPAD_UP; sleep 9; shot R18-otro-canal
key KEYCODE_DPAD_UP; sleep 9
# ◀: canales anteriores
key KEYCODE_DPAD_LEFT; sleep 0.6; shot R19-anteriores-entrando
sleep 1.5; shot R20-anteriores
note "Anteriores: $(texts)"
key KEYCODE_DPAD_DOWN; sleep 1; shot R21-anteriores-foco
key KEYCODE_DPAD_CENTER; sleep 8; shot R22-cambio-desde-anteriores
key KEYCODE_BACK; sleep 3; shot R23-de-regreso-en-tv

# ---------------------------------------------------------------- Inicio con recientes
rail 1; sleep 7; shot R24-inicio
note "Inicio: $(texts)"
key KEYCODE_DPAD_RIGHT; sleep 5; shot R25-inicio-cuadro-chico
key KEYCODE_DPAD_DOWN; sleep 4; shot R26-inicio-otro-chico
for i in 1 2 3; do key KEYCODE_DPAD_DOWN; done; sleep 2; shot R27-inicio-abajo
note "Inicio abajo: $(texts)"

# ---------------------------------------------------------------- Recientes
rail 3; sleep 5; shot R28-recientes
note "Recientes: $(texts)"
key KEYCODE_DPAD_DOWN; sleep 3; shot R29-recientes-foco

# ---------------------------------------------------------------- Películas y Series (la lista sí trae)
rail 4; sleep 4; shot R30-peliculas
rail 5; sleep 4; shot R31-series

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
adb shell am start -n "$PKG/com.fitotv.MainActivity" >/dev/null
sleep 9; shot R35-inicio-al-abrir

adb logcat -d > "$OUT/logcat-rediseno.txt"
grep -E "FitoEPG|FitoFrames" "$OUT/logcat-rediseno.txt" | sed -E 's/^.*(FitoEPG|FitoFrames) *: //' | awk '!seen[$0]++' >> "$F"
if grep -q "FATAL EXCEPTION" "$OUT/logcat-rediseno.txt"; then
  note "LA APP SE CERRÓ"
  grep -A 30 "FATAL EXCEPTION" "$OUT/logcat-rediseno.txt" | head -60 >> "$F"
else
  note "Sin cierres inesperados."
fi
cat "$F"
pkill -f "xtream_falso.py 8769" || true
exit 0
