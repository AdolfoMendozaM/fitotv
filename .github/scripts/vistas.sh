#!/usr/bin/env bash
# Recorrido visual de las pantallas nuevas: deja capturas chicas en el registro (para revisarlas desde fuera).
set -u
OUT=recorrido; mkdir -p "$OUT"
PKG=com.fitotv.app.dev
APK=app/build/outputs/apk/github/debug/app-github-debug.apk
nohup python3 .github/scripts/xtream_falso.py 8766 300 200 40 >/dev/null 2>&1 &
sleep 2
adb install -r "$APK" >/dev/null && echo "instalada"
shot() {
  adb exec-out screencap -p > "$OUT/$1.png"; echo "captura $1"
  ffmpeg -hide_banner -loglevel error -y -i "$OUT/$1.png" -vf scale=640:-1 -q:v 7 "/tmp/$1.jpg" && {
    echo "IMG-INICIO $1"; base64 -w 0 "/tmp/$1.jpg"; echo; echo "IMG-FIN $1"; }
}
key() { adb shell input keyevent "$@"; sleep 0.8; }
hay_texto() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml 2>/dev/null | grep -q "$1"; }

adb shell pm clear "$PKG" >/dev/null
adb shell am start -n "$PKG/com.fitotv.MainActivity" >/dev/null
sleep 0.5; shot V01-carga-medio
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
adb forward tcp:8090 tcp:8090 >/dev/null
curl -s -m 30 --data-urlencode "tipo=usuario" --data-urlencode "nombre=Fuente Autorizada" \
  --data-urlencode "servidor=http://10.0.2.2:8766" --data-urlencode "usuario=prueba" --data-urlencode "contrasena=1234" \
  http://127.0.0.1:8090/lista -o /dev/null && echo "lista enviada"
for i in $(seq 1 200); do adb shell run-as "$PKG" ls files/lists 2>/dev/null | grep -q "channels.bin" && break; sleep 1; done
for i in $(seq 1 60); do hay_texto "Ver mis canales" && break; sleep 1; done
key KEYCODE_DPAD_CENTER
sleep 10; shot V02-inicio
sleep 9; shot V03-inicio-paso-sola
key KEYCODE_DPAD_RIGHT; sleep 1.5; shot V04-novedades-siguiente
for i in 1 2 3 4 5 6; do key KEYCODE_DPAD_LEFT; done
sleep 1; shot V05-menu-abierto
key KEYCODE_DPAD_DOWN; sleep 0.6; shot V06-menu-caja
key KEYCODE_DPAD_RIGHT; sleep 1; shot V07-menu-cerrado
# Canal en vivo con los controles nuevos
for i in 1 2 3 4 5 6; do key KEYCODE_DPAD_LEFT; done
for i in 1 2 3 4 5 6 7 8; do key KEYCODE_DPAD_UP; done
key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_CENTER
sleep 5; shot V08-tv
key KEYCODE_DPAD_RIGHT; key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_CENTER
sleep 6; shot V09-canal-controles
key KEYCODE_DPAD_RIGHT; key KEYCODE_DPAD_RIGHT; sleep 0.6; shot V10-canal-boton
key KEYCODE_BACK; sleep 1; key KEYCODE_BACK; sleep 3
# Película con los controles nuevos
for i in 1 2 3 4 5 6; do key KEYCODE_DPAD_LEFT; done
for i in 1 2 3 4 5 6 7 8; do key KEYCODE_DPAD_UP; done
for i in 1 2 3 4; do key KEYCODE_DPAD_DOWN; done; key KEYCODE_DPAD_CENTER
sleep 5; shot V11-peliculas
key KEYCODE_DPAD_RIGHT; key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_CENTER; sleep 5; shot V12-ficha
key KEYCODE_DPAD_CENTER; sleep 8; shot V13-pelicula-controles
key KEYCODE_DPAD_RIGHT; sleep 0.5; shot V14-pelicula-adelanta
key KEYCODE_DPAD_DOWN; sleep 0.6; shot V15-pelicula-botones
key KEYCODE_BACK; sleep 1; key KEYCODE_BACK; sleep 1; key KEYCODE_BACK; sleep 3
# Perfiles: el fondo animado y el avatar que vuela al menú
for i in 1 2 3 4 5 6; do key KEYCODE_DPAD_LEFT; done
for i in 1 2 3 4 5 6 7 8; do key KEYCODE_DPAD_UP; done
key KEYCODE_DPAD_CENTER; sleep 3; shot V16-perfiles
key KEYCODE_DPAD_CENTER; sleep 0.35; shot V17-avatar-volando
sleep 2; shot V18-inicio-tras-perfil
# Ajustes
for i in 1 2 3 4 5 6; do key KEYCODE_DPAD_LEFT; done
for i in 1 2 3 4 5 6 7 8 9 10; do key KEYCODE_DPAD_DOWN; done
key KEYCODE_DPAD_CENTER; sleep 3; shot V19-ajustes
# Arranque de nuevo: la carga y los perfiles
adb shell am force-stop "$PKG"; sleep 1
adb shell am start -n "$PKG/com.fitotv.MainActivity" >/dev/null
sleep 0.45; shot V20-carga-plays
sleep 0.5; shot V21-carga-nombre
sleep 2; shot V22-tras-carga
adb logcat -d > "$OUT/logcat-vistas.txt"
grep -E "FATAL EXCEPTION" -A 25 "$OUT/logcat-vistas.txt" | head -60
pkill -f xtream_falso.py || true
exit 0
