#!/usr/bin/env bash
# Top 10 en FitoTV en la versión de lanzamiento: el portal en la compu (wrangler) con películas y series,
# varios perfiles de la familia que ya vieron algunas (así entran al Top), y la app mostrando las filas
# en Inicio, Películas y Series. Al final, una película vista un rato cuenta para el Top (le avisa al portal).
set -u
OUT=recorrido
mkdir -p "$OUT"
PKG=com.fitotv.familia.dev
F="$OUT/top10.txt"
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
type_in() { key KEYCODE_DPAD_CENTER; sleep 1; adb shell input text "$1"; sleep 0.6; key KEYCODE_BACK; sleep 0.6; }
menu() { for i in 1 2 3 4 5 6 7; do key KEYCODE_DPAD_LEFT; done; for i in 1 2 3 4 5 6; do key KEYCODE_DPAD_UP; done; for i in $(seq 1 "$1"); do key KEYCODE_DPAD_DOWN; done; key KEYCODE_DPAD_CENTER; sleep 3; }

# ---------------------------------------------------------------- portadas y fondos de prueba
colores=("0x3de0be:0x0d2d5e" "0xff9a3d:0x5b1e6e" "0xff4a4a:0x1a0a14" "0x9db2ff:0x1b2a6b" "0xffc53d:0x3d2a0a" "0xf48fb1:0x2b0d1e" "0xaed581:0x10301a" "0x7fb3d5:0x12355b" "0xb39ddb:0x1d0f3a" "0x80cbc4:0x0b2a28")
for i in 0 1 2 3 4 5 6 7 8 9; do
  a=${colores[$i]%%:*}; b=${colores[$i]##*:}
  ffmpeg -y -loglevel error -f lavfi -i "gradients=s=1280x720:c0=$a:c1=$b:x0=900:y0=180:x1=120:y1=700" -frames:v 1 /tmp/pistas/fondo$i.jpg \
    || ffmpeg -y -loglevel error -f lavfi -i "testsrc2=size=1280x720" -frames:v 1 /tmp/pistas/fondo$i.jpg
  ffmpeg -y -loglevel error -f lavfi -i "gradients=s=400x600:c0=$a:c1=$b:x0=280:y0=120:x1=60:y1=560" -frames:v 1 /tmp/pistas/portada$i.jpg \
    || ffmpeg -y -loglevel error -f lavfi -i "testsrc2=size=400x600" -frames:v 1 /tmp/pistas/portada$i.jpg
done

# ---------------------------------------------------------------- servidor
FALSO_MEDIA=/tmp/pistas nohup python3 .github/scripts/xtream_falso.py 8769 30 0 0 >/dev/null 2>&1 &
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
COOKIE=$(echo "$SEM" | node -e 'let s="";process.stdin.on("data",d=>s+=d).on("end",()=>console.log(JSON.parse(s).cookie))')
admin() { curl -s -X "$1" -H "content-type: application/json" -H "x-fitotv: 1" -H "cookie: $COOKIE" "http://127.0.0.1:8787$2" ${3:+-d "$3"}; echo; }
db() { (cd portal && npx wrangler d1 execute fitotv --local --json --command "$1" 2>/dev/null) | python3 -c 'import json,sys
try:
  d = json.load(sys.stdin); print("; ".join(" · ".join(str(v) for v in r.values()) for r in d[0]["results"]) or "nada")
except Exception as e: print("sin respuesta", e)'; }

# ---------------------------------------------------------------- películas y series (títulos inventados)
V="http://10.0.2.2:8769"
n=0
for t in "Marea Alta|2026|112|estrenos|drama|nuevo|4K" "La Última Función|2025|98|suspenso|suspenso||HD" "Noches de Puerto|2025|124|accion|accion||" "Vuelo Nocturno|2026|107|accion|accion|nuevo|HD" "Tres Veranos|2025|89|comedia|comedia||" "Casa del Lago|2024|101|drama|drama||" "El Faro del Norte|2023|95|drama|drama||HD"; do
  IFS='|' read -r tit anio dur cat gen etq cal <<< "$t"
  note "Película $tit: $(admin POST /admin/api/peliculas "{\"titulo\":\"$tit\",\"anio\":$anio,\"duracion\":$dur,\"categoria_id\":\"$cat\",\"generos\":[\"$gen\"],\"sinopsis\":\"Sinopsis de $tit, cargada desde el portal de FitoTV.\",\"portada\":\"$V/img/portada$n.jpg\",\"fondo\":\"$V/img/fondo$n.jpg\",\"video\":\"$V/movie/u/p/$((100000 + n)).mkv\",\"etiqueta\":\"$etq\",\"calidad\":\"$cal\"}" | head -c 120)"
  n=$((n + 1))
done
s=0
for t in "Ruta al Sur|2026" "Cuentos de la Nube|2025" "Mesa de Análisis|2026" "Barrio Bravo|2025"; do
  IFS='|' read -r tit anio <<< "$t"
  note "Serie $tit: $(admin POST /admin/api/series/lote "{\"serie\":{\"titulo\":\"$tit\",\"anio\":$anio,\"categoria_id\":\"drama\",\"generos\":[\"Drama\"],\"sinopsis\":\"De qué trata $tit.\",\"portada\":\"$V/img/portada$((s + 6)).jpg\",\"fondo\":\"$V/img/fondo$((s + 6)).jpg\"},\"episodios\":[{\"temporada\":1,\"numero\":1,\"titulo\":\"Primero\",\"duracion\":45,\"video\":\"$V/series/u/p/$((300 + s)).mkv\"}]}" | head -c 120)"
  s=$((s + 1))
done

# ---------------------------------------------------------------- la familia ya vio algunas (desde otra cuenta y sus perfiles)
note "Otra cuenta: $(admin POST /admin/api/usuarios '{"nombre":"Beto Familia","telefono":"","acceso":"1m","clave":"beto-clave-123","listas":"todas"}' | head -c 80)"
BETO=$(admin GET /admin/api/inicio | python3 -c 'import json,sys; print([u["usuario"] for u in json.load(sys.stdin)["usuarios"] if u["nombre"].startswith("Beto")][0])')
TOK=$(curl -s -X POST -H "content-type: application/json" http://127.0.0.1:8787/api/entrar -d "{\"usuario\":\"$BETO\",\"clave\":\"beto-clave-123\",\"tele\":{\"nombre\":\"Sala de Beto\"}}" | python3 -c 'import json,sys; print(json.load(sys.stdin)["token"])')
visto() { curl -s -X POST -H "content-type: application/json" -H "authorization: Bearer $TOK" http://127.0.0.1:8787/api/top/visto -d "{\"perfil\":\"$1\",\"tipo\":\"$2\",\"nombre\":\"$3\",\"anio\":\"$4\"}" >/dev/null; }
# Cuántos perfiles vieron cada una (de más a menos): así sale el orden del Top. (El portal pide perfiles de 4 letras o más.)
for p in perfil1 perfil2 perfil3 perfil4; do visto $p peli "Vuelo Nocturno" 2026; done
for p in perfil1 perfil2 perfil3; do visto $p peli "Marea Alta" 2026; done
for p in perfil1 perfil2 perfil3; do visto $p peli "La Última Función" 2025; done
for p in perfil1 perfil2; do visto $p peli "Noches de Puerto" 2025; done
for p in perfil1 perfil2; do visto $p peli "Tres Veranos" 2025; done
visto perfil1 peli "Casa del Lago" 2024
for p in perfil1 perfil2 perfil3; do visto $p serie "Mesa de Análisis" 2026; done
for p in perfil1 perfil2; do visto $p serie "Ruta al Sur" 2026; done
for p in perfil1 perfil2; do visto $p serie "Barrio Bravo" 2025; done
TOP=$(curl -s -H "authorization: Bearer $TOK" http://127.0.0.1:8787/api/top10)
note "Top del portal: $TOP"
case "$TOP" in *'"vuelo nocturno"'*'"marea alta"'*) note "OK: el portal arma el Top con lo que vio la familia (en orden)";; *) note "FALTA: el Top del portal no salió como se esperaba";; esac
case "$TOP" in *'"casa del lago"'*) note "FALTA: «Casa del Lago» (1 perfil) no debía entrar";; *) note "OK: lo que vio un solo perfil no entra";; esac

adb wait-for-device
adb install -r app/build/outputs/apk/github/debug/app-github-debug.apk >/dev/null
adb shell pm clear "$PKG" >/dev/null
adb logcat -c
launch() { adb shell am start -n "$PKG/com.fitotv.MainActivity" --es portal "http://10.0.2.2:8787" --ez sinRecorrido true >/dev/null; }
launch

# ---------------------------------------------------------------- entrar
wait_text "Inicia sesión" 40; sleep 4
type_in "ana.robles"
key KEYCODE_DPAD_DOWN
type_in "mora-tigre-421"
key KEYCODE_DPAD_DOWN
key KEYCODE_DPAD_CENTER
wait_text "Pon una contraseña tuya" 30; sleep 1
key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_RIGHT; sleep 1
key KEYCODE_DPAD_CENTER
if wait_text "Tus canales ya están aquí" 20; then
  for i in 1 2 3 4; do key KEYCODE_DPAD_CENTER; sleep 1; done
fi
wait_text "Hola, Ana" 20
sleep 14; shot X01-inicio

# ---------------------------------------------------------------- Inicio: las filas del Top
for i in 1 2 3 4 5 6; do
  key KEYCODE_DPAD_DOWN; sleep 1.5
  if screen_has "Top 10 películas en FitoTV"; then break; fi
done
sleep 2; shot X02-inicio-top10-peliculas
note "Inicio (Top 10): $(texts)"
if screen_has "Top 10 películas en FitoTV"; then note "OK: Inicio trae «Top 10 películas en FitoTV»"; else note "FALTA: no salió la fila Top 10 películas en Inicio"; fi
for i in 1 2 3; do
  key KEYCODE_DPAD_DOWN; sleep 1.5
  if screen_has "Top 10 series en FitoTV"; then break; fi
done
sleep 2; shot X03-inicio-top10-series
if screen_has "Top 10 series en FitoTV"; then note "OK: Inicio trae «Top 10 series en FitoTV»"; else note "FALTA: no salió la fila Top 10 series en Inicio"; fi
# ¿Brinca la pantalla al pasar por una fila del Top 10? Se graba Inicio bajando fila por fila y se mide,
# cuadro por cuadro, cuánto se mueve todo hacia arriba o hacia abajo (un brinquito se ve como un segundo
# movimiento chiquito después del normal, o uno de regreso).
for i in 1 2 3 4 5 6 7 8 9 10 11 12; do key KEYCODE_DPAD_UP; done; sleep 3
adb shell rm -f /sdcard/brinco.mp4
adb shell screenrecord --time-limit 20 --size 640x360 /sdcard/brinco.mp4 &
REC=$!
sleep 1.5
for i in 1 2 3 4 5 6 7 8 9 10; do adb shell input keyevent KEYCODE_DPAD_DOWN; echo "tecla ▼ $i a los $(( i * 17 / 10 )) s aprox"; sleep 1.7; done
wait $REC
adb pull /sdcard/brinco.mp4 "$OUT/brinco.mp4" >/dev/null 2>&1 && echo "grabación lista"
pip install -q numpy >/dev/null 2>&1 || pip install -q --break-system-packages numpy >/dev/null 2>&1
medir_brinco() {
ffmpeg -loglevel error -y -i "$1" -vf "fps=30,crop=iw*0.85:ih:iw*0.15:0,scale=160:90,format=gray" -f rawvideo -pix_fmt gray /tmp/brinco.gray
python3 - <<'PY'
import numpy as np
w, h = 160, 90
d = np.fromfile('/tmp/brinco.gray', dtype=np.uint8)
n = len(d) // (w * h)
f = d[:n * w * h].reshape(n, h, w).astype(np.float32)
prof = f.mean(axis=2)                      # perfil vertical de cada cuadro
mov = []
for i in range(1, n):
    a, b = prof[i - 1], prof[i]
    mejor, err = 0, 1e9
    for s in range(-20, 21):
        if s >= 0: e = np.abs(a[s:] - b[:h - s]).mean() if s < h else 1e9
        else: e = np.abs(a[:h + s] - b[-s:]).mean()
        if e < err: mejor, err = s, e
    cambio = np.abs(a - b).mean()
    mov.append(mejor * 8 if cambio > 0.6 else 0)   # en pixeles de la tele (720 de alto)
# Movimientos: rachas de cuadros que se mueven, separadas por 3 o más quietos.
grupos, i = [], 0
while i < len(mov):
    if mov[i] != 0:
        j, quietos = i, 0
        k = i
        while k < len(mov) and quietos < 3:
            quietos = quietos + 1 if mov[k] == 0 else 0
            k += 1
        tramo = mov[i:k]
        grupos.append((i / 30, sum(tramo), len([x for x in tramo if x]) / 30, tramo))
        i = k
    else:
        i += 1
print(f"BRINCO cuadros={n}")
for t, total, dur, tramo in grupos:
    print(f"BRINCO movimiento a los {t:5.2f} s: {total:+5d} px en {dur:.2f} s  [{' '.join(str(x) if x else '.' for x in tramo)}]")
PY
}
medir_brinco "$OUT/brinco.mp4"
# Ahora subiendo despacio desde abajo (2.6 s en cada fila: se alcanzan a abrir las portadas), como en el video.
for i in 1 2 3 4 5 6 7 8 9 10 11 12; do key KEYCODE_DPAD_DOWN; done; sleep 3
adb shell rm -f /sdcard/brinco2.mp4
adb shell screenrecord --time-limit 26 --size 640x360 /sdcard/brinco2.mp4 &
REC=$!
sleep 1.5
for i in 1 2 3 4 5 6 7 8 9; do adb shell input keyevent KEYCODE_DPAD_UP; echo "tecla ▲ $i"; sleep 2.6; done
wait $REC
adb pull /sdcard/brinco2.mp4 "$OUT/brinco2.mp4" >/dev/null 2>&1 && echo "grabación 2 lista"
echo "BRINCO --- subiendo ---"
medir_brinco "$OUT/brinco2.mp4"

# ---------------------------------------------------------------- Películas: arriba el Top con su foto
menu 4; sleep 4; shot X04-peliculas-top10
note "Películas: $(texts)"
if screen_has "La vieron 4 de tu familia esta semana"; then note "OK: arriba dice por qué está en el Top (Vuelo Nocturno, 4 perfiles)"; else note "FALTA: arriba no dice «La vieron 4 de tu familia esta semana»"; fi
key KEYCODE_DPAD_RIGHT; sleep 3; shot X05-peliculas-top10-2
note "Películas, el 2: $(texts)"
if screen_has "La vieron 3 de tu familia esta semana"; then note "OK: al moverte cambia lo de arriba (el 2, 3 perfiles)"; else note "FALTA: lo de arriba no cambió al moverte"; fi
key KEYCODE_DPAD_RIGHT; sleep 2; key KEYCODE_DPAD_RIGHT; sleep 3; shot X06-peliculas-top10-4
key KEYCODE_DPAD_DOWN; sleep 3; shot X07-peliculas-abajo
key KEYCODE_DPAD_UP; sleep 3; shot X08-peliculas-regresa-al-top
# Al regresar al Top 10 desde abajo, el bloque de arriba (logo y datos) se ve completo, en el mismo lugar que
# antes de bajar: si la lista se quedó recorrida, el logo sale cortado y la sección brinca (video de Fito, 5 dic).
python3 - "$OUT/X04-peliculas-top10.png" "$OUT/X06-peliculas-top10-4.png" "$OUT/X08-peliculas-regresa-al-top.png" <<'PY' | tee -a "$F"
import sys, subprocess
import numpy as np
def perfil(p):
    # La franja izquierda (logo, datos y la fila), sin la foto grande de la derecha.
    raw = subprocess.run(["ffmpeg", "-loglevel", "error", "-i", p, "-vf", "crop=iw*0.30:ih*0.75:iw*0.08:0,scale=96:270,format=gray",
                          "-f", "rawvideo", "-pix_fmt", "gray", "-"], capture_output=True).stdout
    return np.frombuffer(raw, dtype=np.uint8).reshape(270, 96).astype(np.float32).mean(axis=1)
def corrimiento(a, b):
    h = len(a); mejor, err = 0, 1e9
    for s in range(-40, 41):
        e = np.abs(a[s:] - b[:h - s]).mean() if s >= 0 else np.abs(a[:h + s] - b[-s:]).mean()
        if e < err: mejor, err = s, e
    return round(mejor * 0.75 * 720 / 270)   # en pixeles de una tele de 720 de alto
x04, x06, x08 = (perfil(p) for p in sys.argv[1:4])
for nombre, px in (("al moverte por el Top 10", corrimiento(x04, x06)), ("al regresar al Top 10 desde abajo", corrimiento(x06, x08))):
    if abs(px) <= 4: print(f"OK: {nombre} la lista no se recorre ({px:+d} px)")
    else: print(f"FALTA: {nombre} la lista se recorrió {px:+d} px (el logo se corta y la sección brinca)")
PY
# Las capturas de Películas van en el registro para revisar el acomodo (logo completo, portada completa).
for c in X04-peliculas-top10 X06-peliculas-top10-4 X08-peliculas-regresa-al-top; do
  ffmpeg -hide_banner -loglevel error -y -i "$OUT/$c.png" -vf scale=960:-1 -q:v 5 "/tmp/$c.jpg" && {
    echo "IMG-INICIO $c"; base64 -w 0 "/tmp/$c.jpg"; echo; echo "IMG-FIN $c"; }
done
# Categorías: ▲ desde el Top 10 llega al botón junto al título; OK abre el panel por la derecha; Atrás lo cierra.
key KEYCODE_DPAD_UP; sleep 1; shot X08b-boton-categorias
key KEYCODE_DPAD_CENTER; sleep 1.5; shot X08c-panel-categorias
if screen_has "Categorías"; then note "OK: el botón abre el panel de categorías"; else note "FALTA: no se abrió el panel de categorías"; fi
key KEYCODE_BACK; sleep 1.2
if screen_has "Elegir"; then note "FALTA: Atrás no cerró el panel de categorías"; else note "OK: Atrás cierra el panel de categorías"; fi
key KEYCODE_DPAD_DOWN; sleep 1

# ---------------------------------------------------------------- Series
menu 5; sleep 4; shot X09-series-top10
note "Series: $(texts)"
if screen_has "La ven 3 de tu familia esta semana"; then note "OK: Series trae su Top (Mesa de Análisis, 3 perfiles)"; else note "FALTA: Series no trae su Top"; fi

# ---------------------------------------------------------------- ver un rato cuenta para el Top
# La película de prueba dura 90 s: con la mitad ya cuenta (las de verdad, con 10 minutos).
menu 4; sleep 4
for i in 1 2 3 4; do key KEYCODE_DPAD_RIGHT; done
sleep 2; key KEYCODE_DPAD_CENTER; sleep 4; shot X10-ficha-desde-top
note "Ficha desde el Top: $(texts)"
key KEYCODE_DPAD_CENTER; sleep 55; shot X11-viendo
key KEYCODE_BACK; sleep 3; key KEYCODE_BACK; sleep 3
VISTAS=$(db "SELECT clave FROM top_vistas WHERE perfil NOT IN (SELECT perfil FROM top_vistas WHERE clave LIKE 'peli:vuelo nocturno%' LIMIT 4) ORDER BY clave")
note "Lo que avisó la tele para el Top: $VISTAS"
case "$VISTAS" in *"peli:"*) note "OK: ver un rato una película le avisa al portal (cuenta para el Top)";; *) note "FALTA: la tele no avisó lo que se vio";; esac
note "Registro: $(adb logcat -d | grep -i 'top' | grep -i 'fitotv' | tail -5 | tr '\n' '|')"
