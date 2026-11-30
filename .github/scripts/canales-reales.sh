#!/usr/bin/env bash
# Reproduce TODOS los canales en vivo de la lista de Fito (secreto GUIA_LISTAS) con el reproductor
# de la app, uno por uno, y anota cuáles se ven. Nunca escribe la dirección de la lista ni de los
# canales: solo nombres, grupos y el resultado.
set -u
OUT=recorrido
mkdir -p "$OUT"
PKG=com.fitotv.app.dev
R="$OUT/canales-reales.txt"
: > "$R"
LISTA=$(printf '%s\n' "${GUIA_LISTAS:-}" | grep -m1 '^http' || true)
if [ -z "$LISTA" ]; then echo "No está el secreto GUIA_LISTAS" | tee -a "$R"; exit 0; fi

key() { adb shell input keyevent "$@"; sleep 0.8; }
wait_text() {
  for i in $(seq 1 180); do
    adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1
    if adb shell cat /sdcard/u.xml 2>/dev/null | grep -q "$1"; then return 0; fi
    sleep 1
  done
  echo "No apareció '$1'" | tee -a "$R"
  return 1
}

adb wait-for-device
adb install -r app/build/outputs/apk/github/debug/app-github-debug.apk >/dev/null
adb shell pm clear "$PKG" >/dev/null
adb shell am start -n "$PKG/com.fitotv.MainActivity" >/dev/null
sleep 6
key KEYCODE_DPAD_CENTER; key KEYCODE_DPAD_CENTER; key KEYCODE_DPAD_CENTER
sleep 1.5
key KEYCODE_DPAD_CENTER; sleep 1.5
adb shell input text "Revisar"; sleep 0.5
key KEYCODE_ENTER; sleep 1
key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_RIGHT; key KEYCODE_DPAD_CENTER
key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_DOWN
key KEYCODE_DPAD_CENTER
sleep 3
adb forward tcp:8090 tcp:8090 >/dev/null
curl -s -m 120 --data-urlencode "tipo=enlace" --data-urlencode "nombre=Fito" \
  --data-urlencode "enlace=$LISTA" http://127.0.0.1:8090/lista -o /dev/null && echo "lista enviada" | tee -a "$R"
wait_text "Ver mis canales" || exit 0
sleep 3

# Se reinicia la app con la orden de revisar (lee la lista guardada, sin tocar la pantalla).
adb shell am force-stop "$PKG"
adb logcat -G 16M >/dev/null 2>&1 || true
adb logcat -c
# Se guarda todo lo que anota la revisión mientras pasa (el registro del emulador se llena y borra lo viejo).
adb logcat -s FitoRevisar:I -v raw > /tmp/revisar-crudo.txt 2>/dev/null &
LOGPID=$!
adb shell am start -n "$PKG/com.fitotv.MainActivity" --ez revisar true >/dev/null
inicio=$(date +%s)
while true; do
  sleep 20
  if grep -q "REVISAR|fin" /tmp/revisar-crudo.txt; then break; fi
  if [ $(( $(date +%s) - inicio )) -gt 3300 ]; then echo "Se acabó el tiempo: resultado parcial" | tee -a "$R"; break; fi
done
kill $LOGPID 2>/dev/null
grep -o "REVISAR|.*" /tmp/revisar-crudo.txt | sed -E 's#[a-z]+://[^ |]+#<dir>#g' > "$OUT/revisar.txt"

python3 - "$OUT/revisar.txt" >> "$R" <<'PY'
import sys
from collections import Counter, defaultdict
rows = []
for line in open(sys.argv[1], encoding="utf-8", errors="replace"):
    p = line.rstrip("\n").split("|")
    if len(p) < 3 or not p[1].isdigit():
        continue
    i, res = int(p[1]), p[2]
    if res == "ok":
        rows.append((i, "ok", p[3], p[4], "|".join(p[5:])))
    elif res == "error":
        rows.append((i, "error", p[3] + (" HTTP " + p[4] if p[4] else ""), p[5], "|".join(p[6:])))
    else:
        rows.append((i, res, p[3], p[4], "|".join(p[5:])))
ok = [r for r in rows if r[1] == "ok"]
bad = [r for r in rows if r[1] != "ok"]
print(f"Canales revisados: {len(rows)} · se ven: {len(ok)} · no se ven: {len(bad)}")
if ok:
    ms = sorted(int(r[2]) for r in ok)
    print(f"Tiempo para empezar (los que se ven): mediana {ms[len(ms)//2]/1000:.1f} s, el más lento {ms[-1]/1000:.1f} s")
print("Por qué no se ven: " + ", ".join(f"{k}: {v}" for k, v in Counter(r[1] + " " + r[2] for r in bad).most_common()))
by = defaultdict(lambda: [0, 0])
for r in rows:
    by[r[3]][0 if r[1] == "ok" else 1] += 1
print("Por grupo (se ven / no se ven):")
for g, (a, b) in sorted(by.items(), key=lambda x: -sum(x[1])):
    print(f"  {g}: {a} / {b}")
print("No se ven:")
for r in bad:
    print(f"  - {r[4]} [{r[3]}] · {r[1]} {r[2]}")
print("Sí se ven:")
for r in ok:
    print(f"  - {r[4]} [{r[3]}] · {int(r[2])/1000:.1f} s")
PY
cat "$R" | head -40
