#!/usr/bin/env bash
# Video de SAGA+ para el portafolio de Fito (rama prueba-lanzamiento-video): la versión de lanzamiento en una
# tele de prueba, con una cuenta solo de películas (sin TV ni listas) y películas abiertas de Blender
# (Creative Commons). Graba la pantalla: el logo, «¿Quién va a ver?», Películas, la ficha y la película.
# Todo queda en recorrido/ (videos .mp4 y capturas), sin tocar el portal ni las teles de nadie.
set -u
OUT=recorrido
mkdir -p "$OUT"
PKG=com.fitotv.familia.dev
F="$OUT/video.txt"
: > "$F"
note() { echo "$*" | tee -a "$F"; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; echo "captura $1"; }
key() { adb shell input keyevent "$@"; sleep 0.9; }
# Tecla con su pausa (para que en el video se vea con calma).
k() { adb shell input keyevent "$1"; sleep "${2:-1.3}"; }
# Multiplica (para la toma en cámara lenta).
x() { awk -v a="$1" -v b="$2" 'BEGIN{print a*b}'; }
texts() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml 2>/dev/null | grep -o 'text="[^"]*"' | sed 's/text="//;s/"$//' | grep -v '^$' | tr '\n' '|'; echo; }
screen_has() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml 2>/dev/null | grep -q "$1"; }
wait_text() {
  for i in $(seq 1 "${2:-60}"); do
    if screen_has "$1"; then note "En pantalla: '$1' (${i} s)"; return 0; fi
    sleep 1
  done
  note "NO apareció: '$1'"; return 1
}
type_in() { key KEYCODE_DPAD_CENTER; sleep 1; adb shell input text "$1"; sleep 0.6; key KEYCODE_BACK; sleep 0.6; }
RECPID=""
rec() { adb shell rm -f "/sdcard/$1.mp4"; adb shell screenrecord --bit-rate 12000000 --time-limit "${2:-170}" "/sdcard/$1.mp4" & RECPID=$!; sleep 1.2; note "grabando $1"; }
fin_rec() { sleep 1; adb shell pkill -INT screenrecord >/dev/null 2>&1; wait "$RECPID" 2>/dev/null; sleep 2; adb pull "/sdcard/$1.mp4" "$OUT/$1.mp4" >/dev/null 2>&1 && note "video $1 listo ($(du -h "$OUT/$1.mp4" | cut -f1))"; }

# ---------------------------------------------------------------- películas abiertas de Blender
MEDIA=/tmp/blender
mkdir -p "$MEDIA"
cp /tmp/sonido/aac.ts "$MEDIA/aac.ts" 2>/dev/null || true
# Título | año | minutos | categoría | género | etiqueta | calidad | sinopsis (la última se agrega al final: es la que se abre)
cat > /tmp/pelis.txt <<'EOF'
Elephants Dream|2006|11|drama|drama|||Dos hombres recorren una máquina enorme y extraña donde nada es lo que parece.
Caminandes 3: Llamigos|2016|3|comedia|comedia||HD|Koro, la llama de la Patagonia, se pelea con un pingüino por unas bayas.
Cosmos Laundromat|2015|12|drama|drama||HD|Una oveja desanimada recibe una oferta que la lleva a vivir otras vidas.
Tears of Steel|2012|12|accion|accion||HD|En Ámsterdam, científicos y guerreros reviven un momento del pasado para salvar al mundo de los robots.
Agent 327: Operation Barbershop|2017|4|accion|accion||HD|El agente secreto 327 sigue una pista hasta una peluquería que esconde más de lo que parece.
Wing It!|2023|4|comedia|comedia|nuevo|4K|Un gato y un perro arman un cohete con lo que encuentran en la granja.
Coffee Run|2020|3|comedia|comedia||HD|Una mañana a toda velocidad, impulsada por el café.
Sintel|2010|15|accion|accion||HD|Una joven cruza tierras peligrosas para encontrar al pequeño dragón que le quitaron.
Sprite Fright|2021|29|comedia|comedia|nuevo|4K|Unos adolescentes acampan en el bosque y descubren que sus pequeños habitantes no son tan tiernos.
Big Buck Bunny|2008|10|estrenos|animacion|nuevo|4K|Un conejo enorme y bonachón decide darles una lección a tres roedores que no lo dejan en paz.
EOF
# Portadas y fotos horizontales de TMDB (las de cada película); si no hay, un degradado.
TMDB_TOKEN="${TMDB_TOKEN:-}" python3 - "$MEDIA" <<'PY' 2>&1 | tee -a "$F"
import json, os, sys, urllib.request, urllib.parse
media = sys.argv[1]
tok = os.environ.get("TMDB_TOKEN", "")
H = {"authorization": f"Bearer {tok}", "accept": "application/json"}
def get(url):
    return json.load(urllib.request.urlopen(urllib.request.Request(url, headers=H), timeout=20))
def bajar(url, dest):
    with urllib.request.urlopen(url, timeout=30) as r, open(dest, "wb") as f:
        f.write(r.read())
for i, linea in enumerate(open("/tmp/pelis.txt", encoding="utf-8")):
    t, anio = linea.split("|")[:2]
    ok = False
    if tok:
        try:
            r = get("https://api.themoviedb.org/3/search/movie?" + urllib.parse.urlencode({"query": t, "year": anio, "include_adult": "false"}))
            res = r.get("results") or []
            if not res:
                res = get("https://api.themoviedb.org/3/search/movie?" + urllib.parse.urlencode({"query": t})).get("results") or []
            import re
            norm = lambda x: re.sub(r"[^a-z0-9]", "", x.lower().replace("caminandes 3", "caminandes"))
            m = next((x for x in res if norm(x.get("title", "")) == norm(t) or norm(x.get("original_title", "")) == norm(t)), None)
            if m and m.get("poster_path"):
                bajar("https://image.tmdb.org/t/p/w500" + m["poster_path"], f"{media}/portada{i}.jpg")
                if m.get("backdrop_path"):
                    bajar("https://image.tmdb.org/t/p/w1280" + m["backdrop_path"], f"{media}/fondo{i}.jpg")
                ok = True
                print(f"TMDB {t}: {m.get('title')} ({m.get('release_date', '')[:4]})")
        except Exception as e:
            print(f"TMDB {t}: {e}")
    if not ok:
        print(f"TMDB {t}: sin portada correcta (no se agrega)")
        open(f"{media}/sin{i}", "w").close()
PY
colores=("0x3de0be:0x0d2d5e" "0xff9a3d:0x5b1e6e" "0xff4a4a:0x1a0a14" "0x9db2ff:0x1b2a6b" "0xffc53d:0x3d2a0a" "0xf48fb1:0x2b0d1e")
for i in $(seq 0 11); do
  c=${colores[$((i % 6))]}; a=${c%%:*}; b=${c##*:}
  [ -s "$MEDIA/portada$i.jpg" ] || ffmpeg -y -loglevel error -f lavfi -i "gradients=s=400x600:c0=$a:c1=$b:x0=280:y0=120:x1=60:y1=560" -frames:v 1 "$MEDIA/portada$i.jpg"
  [ -s "$MEDIA/fondo$i.jpg" ] || ffmpeg -y -loglevel error -f lavfi -i "gradients=s=1280x720:c0=$a:c1=$b:x0=900:y0=180:x1=120:y1=700" -frames:v 1 "$MEDIA/fondo$i.jpg"
done
# Un pedazo de Big Buck Bunny (la que se abre), en 720p para que la tele de prueba la mueva bien.
CLIP=""
for u in "https://download.blender.org/peach/bigbuckbunny_movies/big_buck_bunny_720p_h264.mov" \
         "http://distribution.bbb3d.renderfarming.net/video/mp4/bbb_sunflower_1080p_30fps_normal.mp4" \
         "https://download.blender.org/peach/bigbuckbunny_movies/BigBuckBunny_640x360.m4v"; do
  if timeout 300 ffmpeg -hide_banner -loglevel error -y -ss 62 -i "$u" -t 50 -vf "scale=1280:720:force_original_aspect_ratio=decrease,pad=1280:720:(ow-iw)/2:(oh-ih)/2,fps=30" \
       -c:v libx264 -preset veryfast -crf 20 -pix_fmt yuv420p -g 60 -c:a aac -b:a 128k -ac 2 /tmp/clip.mkv && [ -s /tmp/clip.mkv ]; then
    CLIP="$u"; break
  fi
done
if [ -n "$CLIP" ]; then
  mv /tmp/clip.mkv "$MEDIA/pista.mkv"; note "Película: pedazo de Big Buck Bunny de $CLIP"
  cp "$MEDIA/pista.mkv" "$OUT/pelicula-original.mkv"
else
  note "FALTA: no se pudo bajar Big Buck Bunny (se usa una imagen en movimiento)"
  ffmpeg -hide_banner -loglevel error -y -loop 1 -i "$MEDIA/fondo11.jpg" -f lavfi -i anullsrc=r=48000:cl=stereo \
    -vf "scale=1280:720,zoompan=z='1.05+0.05*sin(on/200)':d=1:s=1280x720:fps=30" -t 60 -map 0:v -map 1:a -c:v libx264 -preset veryfast -pix_fmt yuv420p -c:a aac -shortest "$MEDIA/pista.mkv"
fi
cp "$MEDIA"/portada*.jpg "$OUT/" 2>/dev/null || true
ls -la "$MEDIA" | tee -a "$F"

# ---------------------------------------------------------------- servidores (todo aquí, en la compu de prueba)
FALSO_MEDIA="$MEDIA" FALSO_SIN_TRAILER=1 nohup python3 .github/scripts/xtream_falso.py 8769 5 0 0 >/tmp/falso.log 2>&1 &
(
  cd portal
  npm install --no-audit --no-fund --loglevel=error >/dev/null 2>&1
  printf 'ADMIN_CLAVE="prueba-emulador"\n' > .dev.vars
  npx wrangler d1 migrations apply fitotv --local >/dev/null 2>&1
  nohup npx wrangler dev --port 8787 --ip 0.0.0.0 --local > /tmp/wrangler.log 2>&1 &
)
B=http://127.0.0.1:8787
for i in $(seq 1 60); do curl -fs -o /dev/null "$B/" && break; sleep 2; done
note "Portal: $(curl -s -o /dev/null -w '%{http_code}' "$B/")"
jsonv() { node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>{try{console.log(JSON.parse(s)[process.argv[1]])}catch(e){console.log("")}})' "$1"; }
COOKIE=$(curl -s -i -X POST -H "content-type: application/json" -H "x-fitotv: 1" "$B/admin/api/entrar" -d '{"clave":"prueba-emulador"}' | grep -i '^set-cookie:' | head -1 | sed 's/^[Ss]et-[Cc]ookie: *//; s/;.*//')
admin() { curl -s -X "$1" -H "content-type: application/json" -H "x-fitotv: 1" -H "cookie: $COOKIE" "$B$2" ${3:+-d "$3"}; echo; }

# La cuenta: sin listas (nada de TV), con «Películas del portal» prendido.
U=$(admin POST /admin/api/usuarios '{"nombre":"Ana Robles","telefono":"55 1234 5678","acceso":"1m","clave":"mora-tigre-421","listas":[]}')
note "Usuario: $(echo "$U" | head -c 200)"
UID_=$(echo "$U" | jsonv id)
USUARIO=$(echo "$U" | jsonv usuario)
note "Teles: $(admin PATCH "/admin/api/usuarios/$UID_" '{"teles":4}' | head -c 80)"
note "Películas del portal: $(admin POST "/admin/api/usuarios/$UID_/peliculas" '{"on":true}')"

# Las películas (la última que se agrega sale primero en «Lo más nuevo»: Big Buck Bunny).
V="http://10.0.2.2:8769"
n=0
while IFS='|' read -r tit anio dur cat gen etq cal sin; do
  body=$(TIT="$tit" ANIO="$anio" DUR="$dur" CAT="$cat" GEN="$gen" ETQ="$etq" CAL="$cal" SIN="$sin" N="$n" V="$V" python3 -c 'import json,os
e=os.environ; n=int(e["N"])
v=e["V"]
print(json.dumps({"titulo":e["TIT"],"anio":int(e["ANIO"]),"duracion":int(e["DUR"]),"categoria_id":e["CAT"],"generos":[e["GEN"]],"sinopsis":e["SIN"],
  "portada":v+"/img/portada%d.jpg" % n,"fondo":v+"/img/fondo%d.jpg" % n,"video":v+"/movie/u/p/%d.mkv" % (100000+n),"etiqueta":e["ETQ"],"calidad":e["CAL"],"plataformas":["android","roku"]}))')
  if [ -e "$MEDIA/sin$n" ]; then note "Película $tit: no se agrega (sin portada correcta)"; else
  note "Película $tit: $(admin POST /admin/api/peliculas "$body" | head -c 90)"; fi
  n=$((n + 1))
  sleep 1.1
done < /tmp/pelis.txt

# La familia: 4 perfiles.
TOK=$(curl -s -X POST -H "content-type: application/json" "$B/api/entrar" -d "{\"usuario\":\"$USUARIO\",\"clave\":\"mora-tigre-421\",\"tele\":{\"nombre\":\"Sala\"}}" | jsonv token)
perfil() { curl -s -X PUT -H "content-type: application/json" -H "authorization: Bearer $TOK" "$B/api/perfiles/$1" -d "{\"nombre\":\"$2\",\"avatar\":\"$3\",\"infantil\":$4,\"creado\":$5,\"cambiado\":$(date +%s000)}"; echo; }
note "Contraseña nueva: $(curl -s -X POST -H "content-type: application/json" -H "authorization: Bearer $TOK" "$B/api/clave" -d '{"nueva":"luna-sala-2026"}')"
note "Perfil Ana: $(perfil perfilana1 Ana mama false 1)"
note "Perfil Beto: $(perfil perfilbeto1 Beto papa false 2)"
note "Perfil Abue: $(perfil perfilabue1 Abue abuela false 3)"
note "Perfil Peques: $(perfil perfilpeques1 Peques ajolote true 4)"
note "Catálogo: $(curl -s -H "authorization: Bearer $TOK" "$B/api/catalogo" | head -c 300)"

# ---------------------------------------------------------------- la tele
adb wait-for-device
adb shell cmd alarm set-timezone America/Mexico_City >/dev/null 2>&1 || true
adb install -r app/build/outputs/apk/github/debug/app-github-debug.apk >/dev/null
adb shell pm clear "$PKG" >/dev/null
adb logcat -c
launch() { adb shell am start -n "$PKG/com.fitotv.MainActivity" --es portal "http://10.0.2.2:8787" --ez sinRecorrido true >/dev/null; }
launch
# Entrar (una vez, sin grabar)
wait_text "Inicia sesión" 50; sleep 3
type_in "$USUARIO"
key KEYCODE_DPAD_DOWN
type_in "luna-sala-2026"
key KEYCODE_DPAD_DOWN
key KEYCODE_DPAD_CENTER
sleep 6
if screen_has "Pon una contraseña tuya"; then note "Pidió contraseña nueva: Ahora no"; key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_RIGHT; sleep 1; key KEYCODE_DPAD_CENTER; fi
if wait_text "Un perfil para cada quien" 25; then
  for i in 1 2 3; do sleep 1.2; screen_has "va a ver" && break; key KEYCODE_DPAD_CENTER; done
fi
wait_text "va a ver" 30; sleep 2; shot P00-perfiles-primera
note "Perfiles: $(texts)"
# Primera pasada (sin grabar): el mismo camino, para que bajen las portadas y las fotos.
key KEYCODE_DPAD_CENTER; sleep 20
shot P01-peliculas-primera
note "Películas (primera vez): $(texts)"
camino() {  # $1 = cuánto más lento (1 = normal)
  local e=$1
  k KEYCODE_DPAD_RIGHT "$(x 1.6 $e)"; k KEYCODE_DPAD_RIGHT "$(x 1.6 $e)"; k KEYCODE_DPAD_RIGHT "$(x 2 $e)"
  k KEYCODE_DPAD_DOWN "$(x 2.4 $e)"; k KEYCODE_DPAD_DOWN "$(x 2.4 $e)"
  k KEYCODE_DPAD_RIGHT "$(x 1.6 $e)"; k KEYCODE_DPAD_RIGHT "$(x 2 $e)"
  k KEYCODE_DPAD_UP "$(x 2.4 $e)"
}
camino 1
shot P02-antes-de-abrir
note "Antes de abrir: $(texts)"
k KEYCODE_DPAD_CENTER 5; shot P03-ficha-primera
note "Ficha (primera vez): $(texts)"
k KEYCODE_DPAD_CENTER 8; shot P04-pelicula-primera
note "Película (primera vez): $(texts)"
k KEYCODE_BACK 3; k KEYCODE_BACK 3
note "Regreso: $(texts)"

# ---------------------------------------------------------------- las tomas (grabadas)
T0=0
marca() { note "marca $1 $(awk -v a="$(date +%s.%N)" -v b="$T0" 'BEGIN{printf "%.2f", a-b}')"; }
# $1 número, $2 cuánto más lento se mueve la app (las animaciones), $3 «compu» o «tele» (quién graba)
toma() {
  local n=$1 e=$2 quien=$3
  adb shell am force-stop "$PKG"; sleep 3
  adb shell settings put global animator_duration_scale "$e"
  local archivo
  if [ "$quien" = compu ]; then
    archivo="$PWD/$OUT/toma$n.webm"
    note "emu: $(adb emu screenrecord start --time-limit 180 --fps 30 "$archivo" 2>&1 | tr '\n' ' ')"
  else
    rec "toma$n" 170
  fi
  T0=$(date +%s.%N)
  sleep 1.5
  marca abrir; launch
  sleep "$(x 5 $e)"; sleep 5
  marca perfiles
  k KEYCODE_DPAD_RIGHT "$(x 1.4 $e)"; k KEYCODE_DPAD_RIGHT "$(x 1.4 $e)"; k KEYCODE_DPAD_LEFT "$(x 1.2 $e)"; k KEYCODE_DPAD_LEFT "$(x 1.6 $e)"
  marca elegir; k KEYCODE_DPAD_CENTER "$(x 6 $e)"
  marca peliculas; camino "$e"
  marca ficha; k KEYCODE_DPAD_CENTER "$(x 4.5 $e)"
  adb shell settings put global animator_duration_scale 1
  marca reproducir; k KEYCODE_DPAD_CENTER 11
  marca fin
  if [ "$quien" = compu ]; then adb emu screenrecord stop >/dev/null 2>&1; sleep 4; note "toma$n: $(du -h "$archivo" 2>/dev/null | cut -f1)"; else fin_rec "toma$n"; fi
  shot "toma$n-final"
  note "Toma $n al final: $(texts)"
  k KEYCODE_BACK 2; k KEYCODE_BACK 2
}
toma 1 1 compu
toma 2 3 compu
toma 3 1 tele
adb shell settings put global animator_duration_scale 1

# Capturas fijas del mismo camino (en grande, para elegir), sin grabar.
adb shell am force-stop "$PKG"; sleep 3
launch; sleep 11; shot C01-perfiles
k KEYCODE_DPAD_CENTER 7; shot C02-peliculas
k KEYCODE_DPAD_RIGHT 2; shot C03-peliculas-2
k KEYCODE_DPAD_RIGHT 2; k KEYCODE_DPAD_RIGHT 2.2; shot C04-peliculas-3
k KEYCODE_DPAD_DOWN 2.6; k KEYCODE_DPAD_DOWN 2.6; shot C05-categorias
k KEYCODE_DPAD_RIGHT 1.6; k KEYCODE_DPAD_RIGHT 2; k KEYCODE_DPAD_UP 2.6; shot C06-antes-de-abrir
k KEYCODE_DPAD_CENTER 5; shot C07-ficha
note "Ficha: $(texts)"
k KEYCODE_DPAD_CENTER 10; shot C08-pelicula
note "Película: $(texts)"
adb logcat -d -t 400 > "$OUT/logcat.txt" 2>/dev/null || true
ls -la "$OUT" | tee -a "$F"
