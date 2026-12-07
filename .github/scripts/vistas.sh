#!/usr/bin/env bash
# Recorrido visual de las pantallas nuevas: deja capturas chicas en el registro (para revisarlas desde fuera).
set -u
OUT=recorrido; mkdir -p "$OUT"
PKG=com.fitotv.app.dev
APK=app/build/outputs/apk/github/debug/app-github-debug.apk
# Fotos horizontales y portadas de prueba (para ver Novedades con su imagen)
# Van junto a los videos de prueba (misma carpeta que usa el servidor falso).
export FALSO_MEDIA="${FALSO_MEDIA:-/tmp/sonido}" FALSO_EVENTOS=1 FALSO_LOGOS=1; mkdir -p "$FALSO_MEDIA"
# Logos de prueba: negro sin fondo, de color con fondo blanco y blanco sin fondo (para ver los logos en blanco).
python3 - "$FALSO_MEDIA" <<'PY'
import struct, zlib, sys, os
def png(path, w, h, px):
    raw = b"".join(b"\x00" + bytes(c for x in range(w) for c in px(x, y)) for y in range(h))
    def chunk(t, d): return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xffffffff)
    open(path, "wb").write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0)) + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b""))
def forma(x, y):  # un círculo y una barra, como un logo sencillo
    return ((x - 60) ** 2 + (y - 50) ** 2 < 900) or (100 <= x <= 230 and 35 <= y <= 65)
d = sys.argv[1]
png(os.path.join(d, "logo0.png"), 260, 100, lambda x, y: (20, 20, 30, 255) if forma(x, y) else (0, 0, 0, 0))
png(os.path.join(d, "logo1.png"), 260, 100, lambda x, y: (220, 40, 60, 255) if forma(x, y) else (255, 255, 255, 255))
png(os.path.join(d, "logo2.png"), 260, 100, lambda x, y: (255, 255, 255, 255) if forma(x, y) else (0, 0, 0, 0))
PY
colores=("0x2ee6d6:0x2a1f70" "0xff4fa3:0x16143f" "0xffb347:0x3a0f2e" "0x7c5cff:0x0b0a24")
for i in 0 1 2 3; do
  a=${colores[$i]%%:*}; b=${colores[$i]##*:}
  ffmpeg -y -loglevel error -f lavfi -i "gradients=s=1280x720:c0=$a:c1=$b:x0=900:y0=100:x1=200:y1=700" -frames:v 1 "$FALSO_MEDIA/fondo$i.jpg" || ffmpeg -y -loglevel error -f lavfi -i "testsrc2=size=1280x720" -frames:v 1 "$FALSO_MEDIA/fondo$i.jpg"
  ffmpeg -y -loglevel error -f lavfi -i "gradients=s=400x600:c0=$a:c1=$b" -frames:v 1 "$FALSO_MEDIA/portada$i.jpg" || ffmpeg -y -loglevel error -f lavfi -i "testsrc2=size=400x600" -frames:v 1 "$FALSO_MEDIA/portada$i.jpg"
done
FALSO_PARTIDOS=1 nohup python3 .github/scripts/xtream_falso.py 8766 300 200 40 >/dev/null 2>&1 &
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
# Los canales 2 a 4 son de evento (Agenda Sports): en la guía y en la tarjeta va el partido con su hora.
key KEYCODE_DPAD_RIGHT; key KEYCODE_DPAD_DOWN; sleep 1.2; shot V08b-tv-evento
key KEYCODE_DPAD_CENTER
sleep 3.5; shot V09-canal-controles
key KEYCODE_DPAD_RIGHT; sleep 0.6; shot V10-canal-boton
# La Guía desde el canal (botón Guía) y recorrerla: no se debe cerrar la app.
adb logcat -c
sleep 7; key KEYCODE_DPAD_CENTER; key KEYCODE_DPAD_LEFT; key KEYCODE_DPAD_LEFT; key KEYCODE_DPAD_CENTER; sleep 3; shot V10b-guia
for i in 1 2 3 4 5 6 7 8; do key KEYCODE_DPAD_DOWN; done
for i in 1 2 3; do key KEYCODE_DPAD_RIGHT; done
for i in 1 2 3 4; do key KEYCODE_DPAD_UP; done
for i in 1 2; do key KEYCODE_DPAD_LEFT; done
sleep 1; shot V10c-guia-recorrida
for i in 1 2 3 4 5 6 7 8 9 10; do key KEYCODE_DPAD_UP; done
sleep 0.6; shot V10d-guia-arriba
key KEYCODE_DPAD_DOWN; sleep 1; shot V10e-guia-regresa
key KEYCODE_DPAD_CENTER; sleep 3; key KEYCODE_DPAD_CENTER; sleep 3; shot V10f-guia-ok
echo "--- ¿Se cerró la app en la Guía? ---"
adb logcat -d -b crash 2>/dev/null | head -60
adb logcat -d | grep -A45 "FATAL EXCEPTION" | head -60
[ "$(adb shell "ps -A" | grep -c fitotv)" -gt 0 ] && echo "la app sigue abierta" || echo "LA APP SE CERRÓ"
key KEYCODE_BACK; sleep 1; key KEYCODE_BACK; sleep 3
# Película con los controles nuevos
for i in 1 2 3 4 5 6; do key KEYCODE_DPAD_LEFT; done
for i in 1 2 3 4 5 6 7 8; do key KEYCODE_DPAD_UP; done
for i in 1 2 3 4; do key KEYCODE_DPAD_DOWN; done; key KEYCODE_DPAD_CENTER
sleep 5; shot V11-peliculas
key KEYCODE_DPAD_RIGHT; key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_CENTER; sleep 5; shot V12-ficha
key KEYCODE_DPAD_RIGHT; key KEYCODE_DPAD_RIGHT; sleep 0.8
adb logcat -c
key KEYCODE_DPAD_CENTER; sleep 8; shot V12b-trailer-8s
sleep 20; shot V12c-trailer-28s
echo "TRAILER-LOG: $(adb logcat -d | grep -a "FitoTrailer\|ActivityTaskManager: START" | tail -20 | cut -c1-240 | tr '\n' '~')"
echo "PAQUETES-YT: $(adb shell pm list packages | grep -i youtube | tr '\n' ' ')"
key KEYCODE_BACK; sleep 3; shot V12e-atras
key KEYCODE_BACK; sleep 2; shot V12g-atras2
key KEYCODE_DPAD_LEFT; key KEYCODE_DPAD_LEFT; sleep 0.5
key KEYCODE_DPAD_CENTER; sleep 8; shot V13-pelicula-controles
key KEYCODE_DPAD_RIGHT; sleep 0.5; shot V14-pelicula-adelanta
key KEYCODE_DPAD_DOWN; sleep 0.6; shot V15-pelicula-botones
key KEYCODE_BACK; sleep 1; key KEYCODE_BACK; sleep 1; key KEYCODE_BACK; sleep 3
# Serie: llegar al final de un episodio (el video chico a la izquierda y el siguiente a la derecha)
for i in 1 2 3 4 5 6; do key KEYCODE_DPAD_LEFT; done
for i in 1 2 3 4 5 6 7 8; do key KEYCODE_DPAD_UP; done
for i in 1 2 3 4 5; do key KEYCODE_DPAD_DOWN; done; key KEYCODE_DPAD_CENTER
sleep 5; key KEYCODE_DPAD_RIGHT; key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_CENTER; sleep 5; shot V15b-serie
key KEYCODE_DPAD_CENTER; sleep 8; shot V15c-episodio
key KEYCODE_DPAD_UP; sleep 0.4
for i in $(seq 1 36); do adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 0.25; done
sleep 4; shot V15d-final-episodio
sleep 3; shot V15e-final-episodio-2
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
# (Se hace aquí, ya con la app recién abierta: antes de esto el recorrido a veces termina fuera de la app.)
# La app ya abre en el Inicio con el último perfil (un OK aquí abriría la novedad).
sleep 6; shot V22b-inicio
for i in 1 2 3 4 5 6; do key KEYCODE_DPAD_LEFT; done
for i in 1 2 3 4 5 6 7 8 9 10; do key KEYCODE_DPAD_DOWN; done
key KEYCODE_DPAD_CENTER; sleep 3; shot V22c-ajustes
# El recorrido de la app y los atajos del control (desde Ajustes)
for i in 1 2 3 4 5; do key KEYCODE_DPAD_DOWN; done
sleep 0.6; shot V19a-ajustes-recorrido
key KEYCODE_DPAD_CENTER; sleep 1.5; shot V19-recorrido-01
for n in 02 03 04 05 06 07 08 09 10 11 12 13; do key KEYCODE_DPAD_CENTER; sleep 0.6; shot V19-recorrido-$n; done
key KEYCODE_BACK; sleep 1.5
key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_CENTER; sleep 1.5; shot V19e-atajos
key KEYCODE_BACK; sleep 1
# Canal en grande: ▼ consulta el de abajo sin cambiar la señal; Atrás regresa a tu canal.
for i in 1 2 3 4 5 6; do key KEYCODE_DPAD_LEFT; done
for i in 1 2 3 4 5 6 7 8; do key KEYCODE_DPAD_UP; done
key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_CENTER
sleep 5; key KEYCODE_DPAD_CENTER; sleep 2.5; key KEYCODE_DPAD_CENTER; sleep 5; shot V23-canal
key KEYCODE_DPAD_DOWN; sleep 0.8; shot V23a-canal-consulta
key KEYCODE_DPAD_DOWN; sleep 0.8; shot V23b-canal-consulta-2
key KEYCODE_BACK; sleep 0.8; shot V23c-canal-regresa
# ◀ la guía de lado: empieza en tu canal; ▼ baja; ▶ Recientes; Atrás cierra.
key KEYCODE_DPAD_LEFT; sleep 1.2; shot V23d-guia-lateral
key KEYCODE_DPAD_DOWN; sleep 0.6; shot V23e-guia-lateral-abajo
key KEYCODE_DPAD_RIGHT; sleep 0.8; shot V23f-recientes
key KEYCODE_BACK; sleep 1
# Info del canal → Corregir guía (el último botón) con el video a la derecha.
key KEYCODE_DPAD_CENTER; sleep 1; shot V23g-info-botones
for i in 1 2 3 4; do key KEYCODE_DPAD_RIGHT; done; sleep 0.5; shot V23h-info-corregir
key KEYCODE_DPAD_CENTER; sleep 1.5; shot V23i-corregir-en-canal
# «Correr la hora»: hasta abajo y ▶ ▶ (+10 min, se ve al momento); Atrás cierra el panel.
for i in 1 2 3 4 5 6 7 8 9 10; do key KEYCODE_DPAD_DOWN; done
key KEYCODE_DPAD_RIGHT; key KEYCODE_DPAD_RIGHT; sleep 0.8; shot V23j-correr-la-hora
if hay_texto "+10 min"; then echo "OK: «Correr la hora» cambia al momento (+10 min)"; else echo "FALTA: «Correr la hora» no cambió a +10 min"; fi
key KEYCODE_DPAD_LEFT; key KEYCODE_DPAD_LEFT; sleep 0.5
key KEYCODE_BACK; sleep 1.2; shot V23k-corregir-cerrado
if hay_texto "Correr la hora"; then echo "FALTA: Atrás no cerró «Corregir guía»"; else echo "OK: Atrás cierra «Corregir guía»"; fi
key KEYCODE_BACK; sleep 1; key KEYCODE_BACK; sleep 2
# TV: la vista previa sigue en el cuadro aunque bajes por la guía (cambia hasta que le das OK a otro canal).
for i in 1 2 3 4 5 6; do key KEYCODE_DPAD_LEFT; done
for i in 1 2 3 4 5 6 7 8; do key KEYCODE_DPAD_UP; done
key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_CENTER; sleep 5
for g in 1 2 3 4 5; do
  key KEYCODE_DPAD_UP; key KEYCODE_DPAD_RIGHT; key KEYCODE_DPAD_CENTER; sleep 2; key KEYCODE_DPAD_DOWN; sleep 1
  key KEYCODE_DPAD_CENTER; sleep 4; key KEYCODE_DPAD_DOWN; sleep 1.5
  if hay_texto "En pantalla ·"; then break; fi
done
shot V24-previa-sigue-al-bajar
if hay_texto "En pantalla ·"; then echo "OK: la vista previa sigue en el cuadro al bajar por la guía"; else echo "FALTA: no se vio que la vista previa siguiera al bajar"; fi
key KEYCODE_DPAD_CENTER; sleep 4; shot V24b-previa-cambia-con-ok
if hay_texto "En pantalla ·"; then echo "FALTA: con OK la vista previa no cambió al canal nuevo"; else echo "OK: con OK la vista previa cambia al canal nuevo"; fi
key KEYCODE_BACK; sleep 2
adb logcat -d > "$OUT/logcat-vistas.txt"
grep -E "FATAL EXCEPTION" -A 25 "$OUT/logcat-vistas.txt" | head -60
pkill -f xtream_falso.py || true
exit 0
