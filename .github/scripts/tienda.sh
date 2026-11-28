#!/usr/bin/env bash
# Capturas para la tienda (1920x1080) con la lista de ejemplo, y revisión de que la lista de ejemplo
# abre: es lo que usará quien revisa la app en Amazon.
set -u
OUT=recorrido
mkdir -p "$OUT"
PKG=com.fitotv.app.dev
T="$OUT/tienda.txt"
: > "$T"
note() { echo "$*" | tee -a "$T"; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; echo "captura $1"; }
key() { adb shell input keyevent "$@"; sleep 0.9; }
screen_has() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml 2>/dev/null | grep -q "$1"; }
wait_text() {
  for i in $(seq 1 "${2:-90}"); do
    if screen_has "$1"; then note "En pantalla: '$1' (${i} s)"; return 0; fi
    sleep 1
  done
  note "NO apareció: '$1'"
  return 1
}
rail() {
  for i in 1 2 3 4 5 6 7; do key KEYCODE_DPAD_LEFT; done
  for i in 1 2 3 4 5 6 7 8; do key KEYCODE_DPAD_UP; done
  for i in $(seq 1 "$1"); do key KEYCODE_DPAD_DOWN; done
  key KEYCODE_DPAD_CENTER
}

note "--- La lista de ejemplo y sus videos responden:"
DEMO=https://adolfomendozam.github.io/fitotv/demo/lista.m3u
note "$(curl -s -o /tmp/demo.m3u -m 20 -w '%{http_code}' "$DEMO") $DEMO ($(grep -c '^#EXTINF' /tmp/demo.m3u 2>/dev/null) entradas)"
for u in $(grep -v '^#' /tmp/demo.m3u 2>/dev/null | sort -u); do
  note "$(curl -s -o /dev/null -m 20 -r 0-2000 -w '%{http_code}' "$u") $u"
done

adb wait-for-device
adb shell pm path "$PKG" 2>/dev/null | grep -q package || adb install -r app/build/outputs/apk/github/debug/app-github-debug.apk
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
shot tienda-01-agregar
# Del nombre bajamos al enlace, a "Agregar lista" y al botón de la lista de ejemplo.
key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_DOWN
shot T02-boton-ejemplo
key KEYCODE_DPAD_CENTER
if wait_text "Ver mis canales" 60; then note "Lista de ejemplo agregada: OK"; else note "La lista de ejemplo NO se agregó"; shot T02b-error; fi
key KEYCODE_DPAD_CENTER
sleep 12; shot tienda-02-inicio
rail 3; sleep 6; shot tienda-03-peliculas
key KEYCODE_DPAD_DOWN; sleep 1
key KEYCODE_DPAD_CENTER
sleep 15
key KEYCODE_DPAD_CENTER; sleep 2; shot tienda-04-reproductor
key KEYCODE_BACK; sleep 3
rail 1; sleep 3
key KEYCODE_DPAD_UP; key KEYCODE_DPAD_UP; key KEYCODE_DPAD_UP; key KEYCODE_DPAD_RIGHT; key KEYCODE_DPAD_CENTER
sleep 3; shot tienda-05-grupos
key KEYCODE_BACK; sleep 2
rail 5; sleep 2
key KEYCODE_DPAD_CENTER; sleep 1; adb shell input text "s"; sleep 0.5; key KEYCODE_BACK
sleep 3; shot tienda-06-buscar
adb logcat -d > "$OUT/logcat-tienda.txt"
grep -E "FitoAudio" "$OUT/logcat-tienda.txt" | sed -E 's/^.*FitoAudio *: //' | awk '!seen[$0]++' >> "$T"
grep -q "FATAL EXCEPTION" "$OUT/logcat-tienda.txt" && note "LA APP SE CERRÓ"
cat "$T"
exit 0
