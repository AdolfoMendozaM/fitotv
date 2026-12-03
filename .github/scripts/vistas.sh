#!/usr/bin/env bash
# Recorrido visual de las pantallas nuevas: deja capturas chicas en el registro (para revisarlas desde fuera).
set -u
OUT=recorrido; mkdir -p "$OUT"
PKG=com.fitotv.app.dev
APK=app/build/outputs/apk/github/debug/app-github-debug.apk
# Fotos horizontales y portadas de prueba (para ver Novedades con su imagen)
# Van junto a los videos de prueba (misma carpeta que usa el servidor falso).
export FALSO_MEDIA="${FALSO_MEDIA:-/tmp/sonido}" FALSO_EVENTOS=1; mkdir -p "$FALSO_MEDIA"
colores=("0x2ee6d6:0x2a1f70" "0xff4fa3:0x16143f" "0xffb347:0x3a0f2e" "0x7c5cff:0x0b0a24")
for i in 0 1 2 3; do
  a=${colores[$i]%%:*}; b=${colores[$i]##*:}
  ffmpeg -y -loglevel error -f lavfi -i "gradients=s=1280x720:c0=$a:c1=$b:x0=900:y0=100:x1=200:y1=700" -frames:v 1 "$FALSO_MEDIA/fondo$i.jpg" || ffmpeg -y -loglevel error -f lavfi -i "testsrc2=size=1280x720" -frames:v 1 "$FALSO_MEDIA/fondo$i.jpg"
  ffmpeg -y -loglevel error -f lavfi -i "gradients=s=400x600:c0=$a:c1=$b" -frames:v 1 "$FALSO_MEDIA/portada$i.jpg" || ffmpeg -y -loglevel error -f lavfi -i "testsrc2=size=400x600" -frames:v 1 "$FALSO_MEDIA/portada$i.jpg"
done
nohup python3 .github/scripts/xtream_falso.py 8766 300 200 40 >/dev/null 2>&1 &
sleep 2
adb install -r "$APK" >/dev/null && echo "instalada"
# En la rama de «guía» las capturas salen grandes (para el instructivo).
ANCHO=640; CAL=7
case "${GITHUB_REF_NAME:-}" in *guia*) ANCHO=1280; CAL=3 ;; esac
shot() {
  adb exec-out screencap -p > "$OUT/$1.png"; echo "captura $1"
  ffmpeg -hide_banner -loglevel error -y -i "$OUT/$1.png" -vf scale=$ANCHO:-1 -q:v $CAL "/tmp/$1.jpg" && {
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
key KEYCODE_DPAD_DOWN; sleep 1.2; shot V04b-eventos-fila
key KEYCODE_DPAD_RIGHT; sleep 0.8; shot V04c-eventos-segundo
key KEYCODE_DPAD_UP; sleep 0.8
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
sleep 3.5; shot V09-canal-controles
key KEYCODE_DPAD_RIGHT; sleep 0.6; shot V10-canal-boton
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
