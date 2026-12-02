#!/usr/bin/env bash
# Videos e imágenes de prueba para el servidor de prueba del piloto: todo hecho aquí con ffmpeg
# (barras de color, tonos y texto). Uso: bash medios.sh <carpeta>
set -euo pipefail
OUT="${1:-/tmp/medios}"
mkdir -p "$OUT"
FONT="$(pwd)/app/src/main/res/font/jakarta_bold.ttf"
X264="-c:v libx264 -preset veryfast -pix_fmt yuv420p -g 50"

# Canales en vivo: 15 minutos cada uno, con su nombre y un reloj del video.
for n in 1 2 3 4 5 6; do
  ffmpeg -hide_banner -loglevel error -y \
    -f lavfi -i "testsrc2=size=640x360:rate=25" -f lavfi -i "sine=frequency=$((300 + n * 60)):sample_rate=48000" -t 900 \
    -vf "hue=h=$((n * 55)),drawbox=y=ih-70:w=iw:h=70:color=black@0.6:t=fill,drawtext=fontfile=$FONT:text='Canal de prueba $n':x=24:y=h-56:fontsize=30:fontcolor=white,drawtext=fontfile=$FONT:text='%{pts\:hms}':x=w-tw-24:y=h-52:fontsize=24:fontcolor=white" \
    $X264 -b:v 280k -maxrate 350k -bufsize 700k -c:a aac -b:a 64k -f mpegts "$OUT/canal-$n.ts"
  ffmpeg -hide_banner -loglevel error -y -f lavfi -i "color=c=0x$(printf '%02X%02X%02X' $((40 + n * 30)) $((80 + n * 20)) $((220 - n * 20))):s=256x256" \
    -vf "drawtext=fontfile=$FONT:text='$n':x=(w-tw)/2:y=(h-th)/2-10:fontsize=120:fontcolor=white,drawtext=fontfile=$FONT:text='PRUEBA':x=(w-tw)/2:y=h-50:fontsize=26:fontcolor=white" \
    -frames:v 1 "$OUT/logo-$n.png"
done

# Películas: 5 minutos, dos idiomas (español e inglés) y dos subtítulos.
printf '1\n00:00:01,000 --> 00:02:30,000\nSubtítulo de prueba en español\n\n2\n00:02:30,500 --> 00:05:00,000\nSegunda parte en español\n' > /tmp/es.srt
printf '1\n00:00:01,000 --> 00:02:30,000\nTest subtitle in English\n\n2\n00:02:30,500 --> 00:05:00,000\nSecond part in English\n' > /tmp/en.srt
for k in 1 2 3; do
  ffmpeg -hide_banner -loglevel error -y \
    -f lavfi -i "smptehdbars=size=854x480:rate=25" -f lavfi -i "sine=frequency=440:sample_rate=48000" -f lavfi -i "sine=frequency=660:sample_rate=48000" \
    -i /tmp/es.srt -i /tmp/en.srt -t 300 \
    -map 0:v -map 1:a -map 2:a -map 3 -map 4 \
    -vf "hue=h=$((k * 90)),drawtext=fontfile=$FONT:text='Película de prueba $k':x=(w-tw)/2:y=40:fontsize=36:fontcolor=white:box=1:boxcolor=black@0.5:boxborderw=12,drawtext=fontfile=$FONT:text='%{pts\:hms}':x=(w-tw)/2:y=h-70:fontsize=28:fontcolor=white" \
    $X264 -b:v 450k -maxrate 550k -bufsize 1100k -c:a aac -b:a 64k -c:s srt \
    -metadata:s:a:0 language=spa -metadata:s:a:1 language=eng -metadata:s:s:0 language=spa -metadata:s:s:1 language=eng \
    "$OUT/pelicula-$k.mkv"
  ffmpeg -hide_banner -loglevel error -y -f lavfi -i "color=c=0x$(printf '%02X%02X%02X' $((30 + k * 50)) 40 $((120 + k * 30))):s=400x600" \
    -vf "drawtext=fontfile=$FONT:text='Película':x=(w-tw)/2:y=220:fontsize=48:fontcolor=white,drawtext=fontfile=$FONT:text='de prueba $k':x=(w-tw)/2:y=290:fontsize=40:fontcolor=white" \
    -frames:v 1 "$OUT/portada-pelicula-$k.jpg"
  ffmpeg -hide_banner -loglevel error -y -f lavfi -i "testsrc2=size=1280x720" \
    -vf "hue=h=$((k * 90)):s=0.6,drawtext=fontfile=$FONT:text='FitoTV · prueba':x=60:y=h-120:fontsize=56:fontcolor=white" \
    -frames:v 1 "$OUT/fondo-$k.jpg"
  ffmpeg -hide_banner -loglevel error -y -f lavfi -i "color=c=0x$(printf '%02X%02X%02X' 30 $((90 + k * 40)) $((80 + k * 30))):s=400x600" \
    -vf "drawtext=fontfile=$FONT:text='Serie':x=(w-tw)/2:y=220:fontsize=52:fontcolor=white,drawtext=fontfile=$FONT:text='de prueba $k':x=(w-tw)/2:y=290:fontsize=40:fontcolor=white" \
    -frames:v 1 "$OUT/portada-serie-$k.jpg"
done

# Episodios: 3 minutos.
for k in 1 2; do
  ffmpeg -hide_banner -loglevel error -y \
    -f lavfi -i "testsrc2=size=854x480:rate=25" -f lavfi -i "sine=frequency=$((500 + k * 100)):sample_rate=48000" -t 180 \
    -vf "hue=h=$((k * 120)),drawtext=fontfile=$FONT:text='Episodio de prueba $k':x=(w-tw)/2:y=40:fontsize=36:fontcolor=white:box=1:boxcolor=black@0.5:boxborderw=12,drawtext=fontfile=$FONT:text='%{pts\:hms}':x=(w-tw)/2:y=h-70:fontsize=28:fontcolor=white" \
    $X264 -b:v 400k -maxrate 500k -bufsize 1000k -c:a aac -b:a 64k -movflags +faststart "$OUT/episodio-$k.mp4"
done
ls -la "$OUT"
