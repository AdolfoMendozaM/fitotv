#!/usr/bin/env bash
# Mide qué tan fluida va FitoTV con una versión igual a la publicada (compactada, sin depuración):
# - cuánto tarda en abrir hasta que se puede usar Inicio (5 veces, en frío);
# - cuántos cuadros salen tarde al moverse por Inicio, TV, Películas y Series.
# Lo mismo se corre antes y después de los cambios para comparar con números, no a ojo.
set -u
OUT=recorrido
mkdir -p "$OUT"
PKG=com.fitotv.app.medicion
APK=$(ls app/build/outputs/apk/github/medicion/*.apk | head -1)
M="$OUT/fluidez.txt"
: > "$M"
echo "Versión medida: $(git log --oneline -1)" | tee -a "$M"

# Proveedor de prueba con un tamaño parecido al real: 3 mil canales, 20 mil películas y 2 mil series.
nohup python3 .github/scripts/xtream_falso.py 8766 3000 20000 2000 >/dev/null 2>&1 &
sleep 2
adb install -r "$APK" >/dev/null && echo "instalada $APK"

shot() {
  adb exec-out screencap -p > "$OUT/$1.png"; echo "captura $1"
  # Una copia chica en el registro (los artefactos no se pueden bajar desde fuera).
  ffmpeg -hide_banner -loglevel error -y -i "$OUT/$1.png" -vf scale=480:-1 -q:v 8 "/tmp/$1.jpg" && {
    echo "IMG-INICIO $1"; base64 -w 0 "/tmp/$1.jpg"; echo; echo "IMG-FIN $1"; }
}
key() { adb shell input keyevent "$@"; sleep 0.8; }
rafaga() { adb shell input keyevent "$@"; }   # varias teclas seguidas, sin pausa
alive() { [ -n "$(adb shell pidof $PKG | tr -d '\r')" ]; }
hay_texto() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml 2>/dev/null | grep -q "$1"; }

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
curl -s -m 30 --data-urlencode "tipo=usuario" --data-urlencode "nombre=Proveedor" \
  --data-urlencode "servidor=http://10.0.2.2:8766" --data-urlencode "usuario=prueba" --data-urlencode "contrasena=1234" \
  http://127.0.0.1:8090/lista -o /dev/null && echo "lista enviada"
for i in $(seq 1 300); do
  adb shell run-as "$PKG" ls files/lists 2>/dev/null | grep -q "channels.bin" && break
  sleep 1
done
for i in $(seq 1 60); do hay_texto "Ver mis canales" && break; sleep 1; done
key KEYCODE_DPAD_CENTER
sleep 8; shot F00-inicio

# ---------- 1) Arranque en frío (en esta medición sale «¿Quién va a ver?»: solo una vez)
for n in 1; do
  adb shell am force-stop "$PKG"; sleep 2
  t0=$(date +%s%N)
  primer=$(adb shell am start -W -n "$PKG/com.fitotv.MainActivity" | grep TotalTime | tr -dc '0-9')
  listo=""
  for i in $(seq 1 40); do
    if hay_texto "Viste hace poco"; then listo=$(( ($(date +%s%N) - t0) / 1000000 )); break; fi
  done
  echo "arranque $n: primer cuadro ${primer} ms · Inicio lista a los ${listo:-?} ms (±600 ms por la revisión de pantalla)" | tee -a "$M"
  [ "$n" = 1 ] && shot F01-arranque
done
sleep 3

# ---------- 1b) Con dos perfiles: «¿Quién va a ver?», 2 s para elegir y OK; cuánto tarda Inicio después de elegir
adb shell am force-stop "$PKG"; sleep 1
adb shell run-as "$PKG" cat files/fitotv.json > /tmp/st.json
python3 - <<'PY'
import json
d = json.load(open('/tmp/st.json'))
p = d['profiles'][0]
q = dict(p); q['id'] = 'perfil-dos'; q['name'] = 'Dos'; q['activeListId'] = None
if not any(x['id'] == 'perfil-dos' for x in d['profiles']): d['profiles'].append(q)
d.setdefault('settings', {})['lastProfileId'] = p['id']
json.dump(d, open('/tmp/st2.json', 'w'))
print('perfiles:', [x['name'] for x in d['profiles']])
PY
adb push /tmp/st2.json /data/local/tmp/st2.json >/dev/null
adb shell chmod 644 /data/local/tmp/st2.json
adb shell run-as "$PKG" cp /data/local/tmp/st2.json files/fitotv.json
for n in 1 2 3 4 5; do
  adb shell am force-stop "$PKG"; sleep 2
  adb logcat -c
  adb shell am start -n "$PKG/com.fitotv.MainActivity" >/dev/null
  for i in $(seq 1 40); do hay_texto "va a ver" && break; done
  sleep 2
  adb shell input keyevent KEYCODE_DPAD_CENTER
  t0=$(date +%s%N)
  listo=""
  for i in $(seq 1 60); do
    if hay_texto "Viste hace poco"; then listo=$(( ($(date +%s%N) - t0) / 1000000 )); break; fi
  done
  echo "perfil $n: Inicio lista a los ${listo:-?} ms después de elegir perfil (±600 ms)" | tee -a "$M"
  adb logcat -d -s SAGA-carga:I | tail -4 | sed "s/^/    /" | tee -a "$M"
  [ "$n" = 1 ] && shot F01b-perfiles
done
echo "--- fin de la medición con perfiles ---" | tee -a "$M"
exit 0

hilo_ini() { # junta los tiempos por cuadro mientras corre una prueba (dumpsys solo guarda los últimos 120)
  rm -f /tmp/fs.txt
  ( while true; do timeout 8 adb shell dumpsys gfxinfo "$PKG" framestats >> /tmp/fs.txt 2>/dev/null; sleep 1; done ) &
  HILO=$!
}
hilo_fin() { # tiempo del hilo principal (armar y medir la pantalla), sin contar el dibujo
  pkill -P $HILO 2>/dev/null; kill $HILO 2>/dev/null; wait $HILO 2>/dev/null
  python3 - "$1" <<'PY' | tee -a "$M"
import sys
filas = {}
todos = {}
cab = None
for l in open("/tmp/fs.txt", errors="ignore"):
    l = l.strip()
    if l.startswith("Flags,"):
        cab = l.split(","); continue
    if cab and l and l[0].isdigit() and "," in l:
        v = l.split(",")
        if len(v) < len(cab): continue
        d = dict(zip(cab, v))
        try:
            todos[int(d["IntendedVsync"])] = d
            if int(d["Flags"]) != 0: continue
            ini = int(d["HandleInputStart"]); fin = int(d["SyncQueued"])
            filas[int(d["IntendedVsync"])] = (fin - ini) / 1e6
        except Exception:
            pass
t = sorted(filas.values())
def p(q): return t[min(len(t) - 1, int(q * len(t)))] if t else 0
print(f"  trabajo del hilo principal por cuadro ({sys.argv[1]}): {len(t)} cuadros · mediana {p(.5):.1f} ms · 90% {p(.9):.1f} ms · 99% {p(.99):.1f} ms · más de 50 ms: {sum(1 for x in t if x > 50)} · más de 100 ms: {sum(1 for x in t if x > 100)}")
# Los cuadros de más de 250 ms, desglosados: dónde se fue el tiempo (para saber si es la app, el dibujo o la tele).
def ms(d, a, b):
    try:
        x, y = int(d[a]), int(d[b])
        return f"{(y - x) / 1e6:.0f}" if x > 0 and y > 0 else "-"
    except Exception:
        return "-"
if todos:
    ini = min(todos)
    for k in sorted(todos):
        d = todos[k]
        try:
            total = (int(d["FrameCompleted"]) - k) / 1e6
        except Exception:
            continue
        if total > 250:
            print(f"  LENTO ({sys.argv[1]}) a los {(k - ini) / 1e9:.1f} s: {total:.0f} ms · flags {d['Flags']} · espera {ms(d, 'IntendedVsync', 'HandleInputStart')} · hilo {ms(d, 'HandleInputStart', 'SyncQueued')} · sync {ms(d, 'SyncStart', 'IssueDrawCommandsStart')} · dibujo {ms(d, 'IssueDrawCommandsStart', 'SwapBuffers')} · dequeue {int(d.get('DequeueBufferDuration', 0) or 0) / 1e6:.0f} · gpu {ms(d, 'SwapBuffers', 'GpuCompleted')}")
PY
}
cuadros() { # resumen de cuadros desde el último reinicio
  adb shell dumpsys gfxinfo "$PKG" | grep -E "Graphics info for pid|Stats since" | sed "s/^/  /" | tee -a "$M"
  adb shell dumpsys gfxinfo "$PKG" | grep -E "Total frames rendered|Janky frames|50th percentile|90th percentile|95th percentile|99th percentile|Number Slow UI thread|Number Slow bitmap uploads|Number Slow issue draw commands" | sed "s/^/  /" | tee -a "$M"
}
rail() { # va al menú lateral y baja N lugares desde arriba
  for i in 1 2 3 4 5 6 7; do key KEYCODE_DPAD_LEFT; done
  for i in 1 2 3 4 5 6 7 8; do key KEYCODE_DPAD_UP; done
  for i in $(seq 1 "$1"); do key KEYCODE_DPAD_DOWN; done
  key KEYCODE_DPAD_CENTER
}

# ---------- 2) Moverse por Inicio
adb shell dumpsys gfxinfo "$PKG" reset >/dev/null
hilo_ini
rafaga KEYCODE_DPAD_DOWN KEYCODE_DPAD_DOWN KEYCODE_DPAD_DOWN; sleep 1
rafaga $(for i in $(seq 1 12); do echo KEYCODE_DPAD_RIGHT; done); sleep 1
rafaga $(for i in $(seq 1 12); do echo KEYCODE_DPAD_LEFT; done); sleep 1
rafaga KEYCODE_DPAD_DOWN KEYCODE_DPAD_DOWN KEYCODE_DPAD_UP KEYCODE_DPAD_UP KEYCODE_DPAD_UP; sleep 2
echo "Inicio:" | tee -a "$M"; hilo_fin inicio; cuadros; shot F02-inicio-movido

# ---------- 3) TV (cuánto tarda en entrar y qué tan pesado es el primer cuadro)
adb shell dumpsys gfxinfo "$PKG" reset >/dev/null
adb logcat -c 2>/dev/null
hilo_ini
t0=$(date +%s%N); rail 2
for i in $(seq 1 30); do if hay_texto "Corregir guía" || hay_texto "Grupos"; then break; fi; done
echo "entrar a TV: la pantalla lista a los $(( ($(date +%s%N) - t0) / 1000000 )) ms (±600 ms por la revisión de pantalla; incluye ~3 s de teclas del menú)" | tee -a "$M"
sleep 2
echo "Entrar a TV:" | tee -a "$M"; hilo_fin entrar-tv; cuadros
adb logcat -d | grep -E "Choreographer.*Skipped" | tail -4 | tee -a "$M"
shot F03-tv
adb shell dumpsys gfxinfo "$PKG" reset >/dev/null
hilo_ini
rafaga $(for i in $(seq 1 25); do echo KEYCODE_DPAD_DOWN; done); sleep 1
rafaga $(for i in $(seq 1 25); do echo KEYCODE_DPAD_UP; done); sleep 1
rafaga KEYCODE_DPAD_RIGHT KEYCODE_DPAD_RIGHT KEYCODE_DPAD_LEFT KEYCODE_DPAD_LEFT; sleep 2
echo "TV:" | tee -a "$M"; hilo_fin tv; cuadros; shot F04-tv-movido

# ---------- 4) Películas
rail 4; sleep 5; shot F05-peliculas
adb shell dumpsys gfxinfo "$PKG" reset >/dev/null
hilo_ini
rafaga $(for i in $(seq 1 10); do echo KEYCODE_DPAD_RIGHT; done); sleep 1
rafaga $(for i in $(seq 1 15); do echo KEYCODE_DPAD_DOWN; done); sleep 1
rafaga $(for i in $(seq 1 15); do echo KEYCODE_DPAD_UP; done); sleep 2
echo "Películas:" | tee -a "$M"; hilo_fin peliculas; cuadros; shot F06-peliculas-movido

# ---------- 5) Series
rail 5; sleep 5; shot F07-series
adb shell dumpsys gfxinfo "$PKG" reset >/dev/null
rafaga $(for i in $(seq 1 10); do echo KEYCODE_DPAD_RIGHT; done); sleep 1
rafaga $(for i in $(seq 1 12); do echo KEYCODE_DPAD_DOWN; done); sleep 2
echo "Series:" | tee -a "$M"; cuadros; shot F08-series-movido

# ---------- 6) Inicio paso a paso, como se usa: una portada a la vez, abrir una ficha y regresar, menú
rail 1; sleep 6
adb shell dumpsys gfxinfo "$PKG" reset >/dev/null
hilo_ini
key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_DOWN
for i in $(seq 1 8); do key KEYCODE_DPAD_RIGHT; done
for v in 1 2; do key KEYCODE_DPAD_CENTER; sleep 2.5; key KEYCODE_BACK; sleep 2.5; key KEYCODE_DPAD_RIGHT; done
for i in 1 2 3 4 5 6 7 8 9 10; do key KEYCODE_DPAD_LEFT; done
sleep 1; key KEYCODE_DPAD_RIGHT; sleep 1.5
echo "Inicio paso a paso (portadas, ficha y regreso, menú):" | tee -a "$M"; hilo_fin paso; cuadros; shot F09-inicio-paso
# ---------- 7) Cambiar de sección con el menú: Inicio, Películas, Series, TV, Inicio (dos vueltas)
adb shell dumpsys gfxinfo "$PKG" reset >/dev/null
hilo_ini
for v in 1 2; do rail 4; sleep 2; rail 5; sleep 2; rail 2; sleep 2; rail 1; sleep 2; done
echo "Cambiar de sección (dos vueltas por el menú):" | tee -a "$M"; hilo_fin secciones; cuadros
echo "--- ¿Se trabó o se cerró al cambiar de sección? ---" | tee -a "$M"
alive && echo "la app sigue abierta" | tee -a "$M" || echo "LA APP NO ESTÁ ABIERTA" | tee -a "$M"
adb logcat -d -b crash 2>/dev/null | head -60 | tee -a "$M"
adb logcat -d | grep -E "ANR in|FATAL EXCEPTION|Input dispatching timed out" -A 12 | head -60 | tee -a "$M"
shot F10-secciones
alive && echo "la app sigue abierta" | tee -a "$M"
adb logcat -d > "$OUT/logcat-fluidez.txt"
grep -E "FATAL EXCEPTION" -A 20 "$OUT/logcat-fluidez.txt" | head -40 | tee -a "$M"
grep -E "Choreographer.*Skipped" "$OUT/logcat-fluidez.txt" | tail -8 | tee -a "$M"
echo "----- RESUMEN"; cat "$M"
pkill -f xtream_falso.py || true
exit 0
