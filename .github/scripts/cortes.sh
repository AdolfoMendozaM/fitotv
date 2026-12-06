#!/usr/bin/env bash
# Señal en vivo que el «proveedor» corta cada 20 s y que, al volver a pedirla, arranca con sus últimos 4 s
# (como los servidores de verdad). Antes FitoTV se trababa y repetía esos segundos (Fito, 5 dic 2026);
# ahora debe reconectar por dentro, sin pararse y siguiendo justo donde iba.
set -u
OUT=recorrido
mkdir -p "$OUT"
PKG=com.fitotv.app.dev
S="$OUT/cortes.txt"
: > "$S"
DIR=/tmp/cortes
mkdir -p "$DIR"
cd "$DIR"
# 4 minutos de señal con reloj continuo (testsrc enseña el contador).
ffmpeg -hide_banner -loglevel error -f lavfi -t 240 -i testsrc=size=640x360:rate=25 -f lavfi -t 240 -i sine=frequency=500:sample_rate=48000 \
  -map 0:v -map 1:a -c:v libx264 -preset ultrafast -pix_fmt yuv420p -g 50 -b:v 1000k -maxrate 1000k -bufsize 500k \
  -c:a aac -b:a 96k -f mpegts senal.ts
cat > servidor.py <<'PY'
import http.server, os, socketserver, sys, time
F = "senal.ts"
SIZE = os.path.getsize(F)
DUR = 240.0
BPS = SIZE / DUR
T0 = time.time()
CORTE = float(os.environ.get("CORTE", "20"))
ATRAS = float(os.environ.get("ATRAS", "4"))

class H(http.server.BaseHTTPRequestHandler):
    def log_message(self, *a):
        pass

    def do_GET(self):
        if self.path.endswith(".m3u"):
            body = b'#EXTM3U\n#EXTINF:-1 tvg-id="cortes" group-title="Prueba",Cortes\nhttp://10.0.2.2:8771/vivo/1.ts\n'
            self.send_response(200)
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
            return
        if not self.path.startswith("/vivo"):
            self.send_response(404)
            self.end_headers()
            return
        vivo = (time.time() - T0) * BPS
        ini = max(0, int((vivo - ATRAS * BPS) // 188 * 188))
        self.send_response(200)
        self.send_header("Content-Type", "video/mp2t")
        self.end_headers()
        print(f"SERVIDOR abre desde {ini / BPS:.1f} s (el vivo va en {vivo / BPS:.1f} s)", flush=True)
        t = time.time()
        pos = ini
        try:
            with open(F, "rb") as fh:
                fh.seek(ini)
                while time.time() - t < CORTE:
                    hasta = (time.time() - T0) * BPS
                    if hasta - pos < 188:
                        time.sleep(0.02)
                        continue
                    chunk = fh.read(int(min(65536, hasta - pos)))
                    if not chunk:
                        break
                    self.wfile.write(chunk)
                    pos += len(chunk)
        except (BrokenPipeError, ConnectionResetError, OSError):
            print(f"SERVIDOR la tele cerró en {pos / BPS:.1f} s", flush=True)
            return
        print(f"SERVIDOR corta en {pos / BPS:.1f} s", flush=True)

socketserver.ThreadingTCPServer.allow_reuse_address = True
socketserver.ThreadingTCPServer(("", 8771), H).serve_forever()
PY
nohup python3 servidor.py > servidor.log 2>&1 &
cd - >/dev/null
sleep 1
shot() {
  adb exec-out screencap -p > "$OUT/$1.png"; echo "captura $1"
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
  --data-urlencode "enlace=http://10.0.2.2:8771/cortes.m3u" \
  http://127.0.0.1:8090/lista -o /dev/null && echo "lista enviada"
if wait_text "Ver mis canales"; then
  key KEYCODE_DPAD_CENTER
  sleep 6
  key KEYCODE_DPAD_CENTER
  sleep 5
  key KEYCODE_DPAD_CENTER
  # Tres cortes del proveedor (cada 20 s).
  sleep 12; shot K01-viendo
  sleep 30; shot K02-tras-cortes
  sleep 30; shot K03-sigue
  # Como en el control de la onn (sin ⏩): OK presionado un rato enseña los datos del video.
  adb shell input keyevent --longpress KEYCODE_DPAD_CENTER
  sleep 3; shot K04-datos
  adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1
  adb shell cat /sdcard/u.xml 2>/dev/null | grep -o 'Red: [^"&]*' | head -1 | tee -a "$S"
  check "$(adb shell cat /sdcard/u.xml 2>/dev/null | grep -q 'cortes sin repetir' && echo 1)" "OK presionado un rato enseña los datos (con los cortes sin repetir)"
fi
adb logcat -d > "$OUT/logcat-cortes.txt"
cortes=$(grep -c "SERVIDOR corta" "$DIR/servidor.log")
empalmes=$(grep -c "empalme: .*sigue justo donde iba" "$OUT/logcat-cortes.txt")
antes=$(grep -c "el proveedor cortó la transmisión; se vuelve a conectar" "$OUT/logcat-cortes.txt")
trabas=$(grep -c "se paró a cargar" "$OUT/logcat-cortes.txt")
echo "El proveedor cortó $cortes veces · empalmes sin repetir: $empalmes · reconexiones como antes: $antes · se paró a cargar: $trabas" | tee -a "$S"
check "$([ "$cortes" -ge 3 ] && echo 1)" "el proveedor cortó al menos 3 veces"
check "$([ "$empalmes" -ge 3 ] && echo 1)" "cada corte se empalmó sin repetir"
check "$([ "$antes" = 0 ] && echo 1)" "no hizo falta volver a abrir el canal como antes"
check "$([ "$trabas" = 0 ] && echo 1)" "el video no se paró a cargar"
check "$(grep -E 'vigilando Cortes: suena=true' "$OUT/logcat-cortes.txt" | tail -1 | grep -qv 'mostrados=0 ' && echo 1)" "y se sigue viendo"
echo "--- Servidor ---" >> "$S"; cat "$DIR/servidor.log" >> "$S"
echo "--- Lo que dice FitoTV del video ---" >> "$S"
grep -E "FitoVideo" "$OUT/logcat-cortes.txt" | grep -v vigilando | sed -E 's/^.*FitoVideo *: //' | head -60 >> "$S"
if grep -q "FATAL EXCEPTION" "$OUT/logcat-cortes.txt"; then
  falta=$((falta+1))
  echo "LA APP SE CERRÓ" | tee -a "$S"
  grep -A 25 "FATAL EXCEPTION" "$OUT/logcat-cortes.txt" | head -40 >> "$S"
fi
echo "Resultado: $ok OK, $falta FALTA" | tee -a "$S"
cat "$S"
