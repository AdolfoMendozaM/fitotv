#!/usr/bin/env bash
# Imagen congelada con el sonido corriendo (1.0.48). Un canal cuyo video va 60 s adelantado al sonido:
# la tele muestra un cuadro y se queda esperando mientras suena, igual que el Fire Stick de Fito con
# las fuentes autenticadas. FitoTV debe darse cuenta, enseñar el recuadro de datos y cambiar al
# decodificador de video de FitoTV. Con un canal normal no debe aparecer nada, y ⏩ enseña los datos.
set -u
OUT=recorrido
mkdir -p "$OUT"
PKG=com.fitotv.app.dev
S="$OUT/congelada.txt"
: > "$S"
DIR=/tmp/congelada
mkdir -p "$DIR"
cd "$DIR"
ffmpeg -hide_banner -loglevel error -f lavfi -t 50 -i testsrc2=size=1280x720:rate=25 -f lavfi -t 50 -i sine=frequency=440:sample_rate=48000 \
  -map 0:v -map 1:a -vf "setpts=PTS+60/TB" -c:v libx264 -preset ultrafast -pix_fmt yuv420p -g 50 -c:a aac -b:a 96k -f mpegts desfasada.ts
ffmpeg -hide_banner -loglevel error -f lavfi -t 120 -i testsrc2=size=1280x720:rate=25 -f lavfi -t 120 -i sine=frequency=660:sample_rate=48000 \
  -map 0:v -map 1:a -c:v libx264 -preset ultrafast -pix_fmt yuv420p -g 50 -c:a aac -b:a 96k -f mpegts normal.ts
# Señal con separadores AUD (como las de las fuentes autenticadas): se ve cuántos pedazos le llegan al
# decodificador por cada cuadro.
ffmpeg -hide_banner -loglevel error -f lavfi -t 120 -i testsrc2=size=1280x720:rate=25 -f lavfi -t 120 -i sine=frequency=550:sample_rate=48000 \
  -map 0:v -map 1:a -c:v libx264 -preset ultrafast -pix_fmt yuv420p -g 50 -x264-params aud=1 -c:a aac -b:a 96k -f mpegts aud.ts
# Un canal que dice ser .ts pero en realidad es HLS (lo que parece pasarle a Canal 5).
ffmpeg -hide_banner -loglevel error -f lavfi -t 120 -i testsrc2=size=1280x720:rate=25 -f lavfi -t 120 -i sine=frequency=770:sample_rate=48000 \
  -map 0:v -map 1:a -c:v libx264 -preset ultrafast -pix_fmt yuv420p -g 50 -c:a aac -b:a 96k \
  -f hls -hls_time 4 -hls_list_size 0 -hls_segment_filename 'seg%03d.ts' lista.m3u8
cp lista.m3u8 falso.ts
# Un canal que el "proveedor" corta a los 15 s (como el Fire Stick de Fito a los ~2 minutos).
ffmpeg -hide_banner -loglevel error -f lavfi -t 15 -i testsrc2=size=1280x720:rate=25 -f lavfi -t 15 -i sine=frequency=330:sample_rate=48000 \
  -map 0:v -map 1:a -c:v libx264 -preset ultrafast -pix_fmt yuv420p -g 50 -c:a aac -b:a 96k -f mpegts corto.ts
# Una señal que reinicia su reloj a los 20 s (como el Fire Stick de Fito: el sonido brincó de 43 s a cero).
ffmpeg -hide_banner -loglevel error -f lavfi -t 20 -i testsrc2=size=1280x720:rate=25 -f lavfi -t 20 -i sine=frequency=480:sample_rate=48000 \
  -map 0:v -map 1:a -c:v libx264 -preset ultrafast -pix_fmt yuv420p -g 50 -c:a aac -b:a 96k -f mpegts salto-a.ts
ffmpeg -hide_banner -loglevel error -f lavfi -t 90 -i testsrc2=size=1280x720:rate=25 -f lavfi -t 90 -i sine=frequency=520:sample_rate=48000 \
  -map 0:v -map 1:a -c:v libx264 -preset ultrafast -pix_fmt yuv420p -g 50 -c:a aac -b:a 96k -f mpegts salto-b.ts
cat salto-a.ts salto-b.ts > salto.ts
{
  echo "#EXTM3U"
  echo '#EXTINF:-1 tvg-id="desfasada" group-title="Prueba",Congelada desfasada'
  echo "http://10.0.2.2:8769/desfasada.ts"
  echo '#EXTINF:-1 tvg-id="normal" group-title="Prueba",Congelada normal'
  echo "http://10.0.2.2:8769/normal.ts"
  echo '#EXTINF:-1 tvg-id="aud" group-title="Prueba",Congelada aud'
  echo "http://10.0.2.2:8769/aud.ts"
  echo '#EXTINF:-1 tvg-id="falso" group-title="Prueba",Congelada falso'
  echo "http://10.0.2.2:8769/falso.ts"
  echo '#EXTINF:-1 tvg-id="corto" group-title="Prueba",Congelada corto'
  echo "http://10.0.2.2:8769/corto.ts"
  echo '#EXTINF:-1 tvg-id="salto" group-title="Prueba",Congelada salto'
  echo "http://10.0.2.2:8769/salto.ts"
} > congelada.m3u
nohup python3 -m http.server 8769 >/dev/null 2>&1 &
cd - >/dev/null
sleep 1
ls -la "$DIR" | tee -a "$S"
shot() {
  adb exec-out screencap -p > "$OUT/$1.png"; echo "captura $1"
  # Una copia chica en el registro (los artefactos no se pueden bajar desde fuera).
  ffmpeg -hide_banner -loglevel error -y -i "$OUT/$1.png" -vf scale=480:-1 -q:v 8 "/tmp/$1.jpg" && {
    echo "IMG-INICIO $1"; base64 -w 0 "/tmp/$1.jpg"; echo; echo "IMG-FIN $1"; }
}
key() { adb shell input keyevent "$@"; sleep 0.8; }
wait_text() {
  for i in $(seq 1 90); do
    adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1
    if adb shell cat /sdcard/u.xml 2>/dev/null | grep -q "$1"; then return 0; fi
    sleep 1
  done
  echo "No apareció '$1'" | tee -a "$S"
  return 1
}
ok=0; falta=0
check() { if [ "$1" = 1 ]; then ok=$((ok+1)); echo "OK   $2" | tee -a "$S"; else falta=$((falta+1)); echo "FALTA $2" | tee -a "$S"; fi; }
adb wait-for-device
adb shell pm path "$PKG" 2>/dev/null | grep -q package || adb install -r app/build/outputs/apk/github/debug/app-github-debug.apk
adb logcat -c
adb shell pm clear "$PKG" >/dev/null
adb shell am start -n "$PKG/com.fitotv.MainActivity" >/dev/null
sleep 6
key KEYCODE_DPAD_CENTER; key KEYCODE_DPAD_CENTER; key KEYCODE_DPAD_CENTER
sleep 1.5
key KEYCODE_DPAD_CENTER; sleep 1.5
adb shell input text "Prueba"; sleep 0.5
key KEYCODE_ENTER; sleep 1
key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_RIGHT; key KEYCODE_DPAD_CENTER
key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_DOWN
key KEYCODE_DPAD_CENTER
sleep 3
adb forward tcp:8090 tcp:8090 >/dev/null
curl -s -m 30 --data-urlencode "tipo=enlace" --data-urlencode "nombre=Prueba" \
  --data-urlencode "enlace=http://10.0.2.2:8769/congelada.m3u" \
  http://127.0.0.1:8090/lista -o /dev/null && echo "lista enviada"
if wait_text "Ver mis canales"; then
  key KEYCODE_DPAD_CENTER
  sleep 6; shot C01-inicio
  # Inicio sin canales vistos: OK va a TV (foco en el primer canal, el desfasado) y otro OK lo abre en grande.
  key KEYCODE_DPAD_CENTER
  sleep 5; shot C01b-tv
  key KEYCODE_DPAD_CENTER
  sleep 14; shot C02-detenida
  adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml > "$OUT/congelada-ui.xml" 2>/dev/null
  check "$(grep -q 'Imagen detenida' "$OUT/congelada-ui.xml" && echo 1)" "el recuadro aparece con la imagen detenida"
  check "$(grep -q 'Decodificador de video' "$OUT/congelada-ui.xml" && echo 1)" "el recuadro trae el decodificador de video"
  check "$(adb logcat -d | grep -q 'ahora con cuadros por AUD' && echo 1)" "primero prueba cuadros por AUD"
  sleep 10; shot C03-con-aud
  check "$(adb logcat -d | grep -q 'ahora con decodificador de FitoTV' && echo 1)" "luego el decodificador de FitoTV"
  shot C03b-con-fitotv
  # Al canal normal (flecha abajo): no debe aparecer el recuadro.
  key KEYCODE_DPAD_DOWN
  sleep 16; shot C04-normal
  adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1
  n=$(adb logcat -d | grep -c "imagen detenida en Congelada normal")
  check "$([ "$n" = 0 ] && ! adb shell cat /sdcard/u.xml 2>/dev/null | grep -q 'Imagen detenida' && echo 1)" "el canal normal no enseña el recuadro"
  # ⏩ enseña los datos a pedido.
  key KEYCODE_MEDIA_FAST_FORWARD
  sleep 3; shot C05-datos
  adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1
  check "$(adb shell cat /sdcard/u.xml 2>/dev/null | grep -q 'Datos del video' && echo 1)" "⏩ enseña los datos del video"
  key KEYCODE_MEDIA_FAST_FORWARD
  sleep 2
  adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1
  check "$(! adb shell cat /sdcard/u.xml 2>/dev/null | grep -q 'Datos del video' && echo 1)" "⏩ otra vez lo quita"
  # Señal con AUD: cuántos pedazos le llegan al decodificador por cada cuadro (de por sí).
  key KEYCODE_DPAD_DOWN
  sleep 14
  key KEYCODE_MEDIA_FAST_FORWARD
  sleep 3; shot C06-aud
  adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1
  adb shell cat /sdcard/u.xml 2>/dev/null | grep -o 'Cuadros: [^"&]*' | head -1 | sed 's/^/Con AUD (de por sí): /' | tee -a "$S"
  key KEYCODE_MEDIA_FAST_FORWARD
  # El .ts que en realidad es HLS: debe abrir al segundo intento.
  key KEYCODE_DPAD_DOWN
  sleep 16; shot C07-falso
  check "$(adb logcat -d | grep -q 'otra vez como application/x-mpegURL' && echo 1)" "el .ts que es HLS se vuelve a abrir como HLS"
  check "$(adb logcat -d | grep -E 'vigilando Congelada falso: suena=true' | grep -qv 'mostrados=0 ' && echo 1)" "y se ve"
  # El que se corta: debe volver a conectarse solo.
  key KEYCODE_DPAD_DOWN
  sleep 30; shot C07b-corto
  check "$(adb logcat -d | grep -q 'canal=Congelada corto: el proveedor cortó la transmisión; se vuelve a conectar' && echo 1)" "si el proveedor corta, se vuelve a conectar solo"
  check "$(adb logcat -d | grep -E 'vigilando Congelada corto: suena=true' | tail -1 | grep -qv 'mostrados=0 ' && echo 1)" "y sigue viéndose"
  # La señal que reinicia su reloj: se vuelve a conectar, sin cambiar de decodificador.
  key KEYCODE_DPAD_DOWN
  sleep 40; shot C07c-salto
  # En el emulador, un .ts pegado a otro no siempre provoca el salto de reloj del sonido: solo se anota.
  echo "Salto de reloj: $(adb logcat -d | grep -cE 'canal=Congelada salto: (la señal reinició su reloj; se vuelve a conectar|se vuelve a conectar)') reconexiones" | tee -a "$S"
  check "$(! adb logcat -d | grep -q 'canal=Congelada salto: imagen congelada' && echo 1)" "y no cambia de decodificador"
  check "$(adb logcat -d | grep -E 'vigilando Congelada salto: suena=true' | tail -1 | grep -qv 'mostrados=0 ' && echo 1)" "y sigue viéndose"
  adb logcat -d | grep -E "FitoVideo.*(salto|reloj)" | sed -E 's/^.*FitoVideo *: //' | head -8 | tee -a "$S"
  key KEYCODE_BACK; sleep 2
  # Lo aprendido se recuerda: con "cuadros por AUD" guardado para este servidor, el canal abre así directo
  # y le llega un pedazo por cuadro.
  adb shell am force-stop "$PKG"
  adb shell "run-as $PKG sh -c 'mkdir -p shared_prefs; cat > shared_prefs/video.xml'" <<'XML'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <int name="modo2:10.0.2.2" value="1" />
</map>
XML
  adb shell am start -n "$PKG/com.fitotv.MainActivity" >/dev/null
  sleep 10; shot C08-reinicio
  key KEYCODE_DPAD_CENTER
  sleep 8
  key KEYCODE_3
  sleep 16
  key KEYCODE_MEDIA_FAST_FORWARD
  sleep 3; shot C09-aud-aprendido
  adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1
  adb shell cat /sdcard/u.xml 2>/dev/null | grep -o 'Cuadros: [^"&]*' | head -1 | sed 's/^/Con AUD (cuadros por AUD): /' | tee -a "$S"
  check "$(adb logcat -d | grep -q 'se abre con decodificador de la tele, cuadros por AUD (aprendido' && echo 1)" "abre directo con lo aprendido"
fi
adb logcat -d > "$OUT/logcat-congelada.txt"
echo "--- Lo que dice FitoTV del video ---" >> "$S"
grep -E "FitoVideo" "$OUT/logcat-congelada.txt" | sed -E 's/^.*FitoVideo *: //' | head -80 >> "$S"
echo "--- Reproductor ---" >> "$S"
grep -E "ExoPlayerImpl|MediaCodecVideoRenderer|ExoPlayerImplInternal" "$OUT/logcat-congelada.txt" | grep -v http | head -30 >> "$S"
if grep -q "FATAL EXCEPTION" "$OUT/logcat-congelada.txt"; then
  falta=$((falta+1))
  echo "LA APP SE CERRÓ" | tee -a "$S"
  grep -A 25 "FATAL EXCEPTION" "$OUT/logcat-congelada.txt" | head -40 >> "$S"
fi
echo "Resultado: $ok OK, $falta FALTA" | tee -a "$S"
cat "$S"
