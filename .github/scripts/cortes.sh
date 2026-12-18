#!/usr/bin/env bash
# Señal en vivo que el «proveedor» corta cada 20 s (Fito, 5 dic 2026; 18 dic 2026). Al abrir manda 30 s de
# golpe (como el de verdad: la onn junta 36–46 s de reserva) y en cada corte hace algo distinto:
#   1) vuelve a mandar sus últimos 4 s igualitos            → debe seguir justo donde iba
#   2) manda lo mismo pero empaquetado distinto              → debe seguir por la hora del video
#   3) no deja entrar 2 veces (403) y luego el empaque original → reintenta y sigue por la hora
#   4) no deja entrar 6 s y luego manda desde el vivo         → reintenta y sigue con un brinco (en cuadro clave)
# En ninguno debe volver a abrir el canal ni pararse a cargar (la reserva alcanza).
set -u
OUT=recorrido
mkdir -p "$OUT"
PKG=com.fitotv.app.dev
S="$OUT/cortes.txt"
: > "$S"
DIR=/tmp/cortes
mkdir -p "$DIR"
cd "$DIR"
# 5 minutos de señal con reloj continuo (testsrc enseña el contador), con cuadros B como la tele de verdad,
# y la misma señal empaquetada distinto (mismas horas, otros bytes).
ffmpeg -hide_banner -loglevel error -f lavfi -t 300 -i testsrc=size=640x360:rate=25 -f lavfi -t 300 -i sine=frequency=500:sample_rate=48000 \
  -map 0:v -map 1:a -c:v libx264 -preset ultrafast -bf 2 -pix_fmt yuv420p -g 50 -b:v 1000k -maxrate 1000k -bufsize 500k \
  -c:a aac -b:a 96k -f mpegts senal.ts
ffmpeg -hide_banner -loglevel error -i senal.ts -map 0 -c copy -copyts -muxdelay 0 -muxpreload 0 -pcr_period 47 -pat_period 0.07 \
  -mpegts_flags +resend_headers -f mpegts senal_b.ts
cat > servidor.py <<'PY'
import http.server, os, socketserver, sys, time
DUR = 300.0
T0 = time.time()
CORTE = float(os.environ.get("CORTE", "20"))
INICIO = 35.0     # el vivo empieza en el segundo 35 de la señal (para poder mandar 30 s de golpe al abrir)
MODOS = ["igual", "distinto", "original", "desde el vivo"]
reconexiones = 0      # cuántas veces volvieron a pedirla después de que el servidor cortó
recien_corte = False  # la siguiente petición es una reconexión (si no, es abrir el canal: 30 s de golpe)
rechazos = 0
no_deja_hasta = 0.0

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
        global reconexiones, recien_corte, rechazos, no_deja_hasta
        ahora = time.time()
        # 3) y 4): el proveedor todavía no deja entrar
        if rechazos > 0 or ahora < no_deja_hasta:
            if rechazos > 0:
                rechazos -= 1
            print("SERVIDOR no deja entrar (403)", flush=True)
            self.send_response(403)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        if recien_corte:
            modo = MODOS[reconexiones % 4]
            reconexiones += 1
            recien_corte = False
        else:
            modo = "primera"
        F = "senal_b.ts" if modo == "distinto" else "senal.ts"
        BPS = os.path.getsize(F) / DUR
        vivo = INICIO + (ahora - T0)
        atras = 30.0 if modo == "primera" else (0.0 if modo == "desde el vivo" else 4.0)
        ini = max(0, int((vivo - atras) * BPS // 188 * 188))
        self.send_response(200)
        self.send_header("Content-Type", "video/mp2t")
        self.end_headers()
        print(f"SERVIDOR abre ({modo}, {F}) desde {ini / BPS:.1f} s (el vivo va en {vivo:.1f} s)", flush=True)
        t = time.time()
        pos = ini
        try:
            with open(F, "rb") as fh:
                fh.seek(ini)
                while time.time() - t < CORTE:
                    hasta = (INICIO + time.time() - T0) * BPS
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
        # lo que hará la próxima vez que la pidan
        recien_corte = True
        if reconexiones % 4 == 2:
            rechazos = 2
        if reconexiones % 4 == 3:
            no_deja_hasta = time.time() + 6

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
  # Cinco cortes del proveedor (cada 20 s), uno de cada tipo.
  sleep 12; shot K01-viendo
  sleep 30; shot K02-tras-cortes
  sleep 30; shot K03-sigue
  sleep 30; shot K03b-sigue
  sleep 25; shot K03c-sigue
  # Como en el control de la onn (sin ⏩): OK presionado un rato enseña los datos del video.
  adb shell input keyevent --longpress KEYCODE_DPAD_CENTER
  sleep 3; shot K04-datos
  adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1
  adb shell cat /sdcard/u.xml 2>/dev/null | grep -o 'Red: [^"&]*' | head -1 | tee -a "$S"
  adb shell cat /sdcard/u.xml 2>/dev/null | grep -o 'Cortes del proveedor[^"&]*' | head -1 | tee -a "$S"
  check "$(adb shell cat /sdcard/u.xml 2>/dev/null | grep -q 'Cortes del proveedor' && echo 1)" "OK presionado un rato enseña los datos (con los cortes del proveedor)"
fi
adb logcat -d > "$OUT/logcat-cortes.txt"
cortes=$(grep -c "SERVIDOR corta" "$DIR/servidor.log")
igual=$(grep -c "corte: .*siguió justo donde iba" "$OUT/logcat-cortes.txt")
hora=$(grep -c "corte: .*siguió por la hora del video" "$OUT/logcat-cortes.txt")
brinco=$(grep -c "corte: .*siguió por la hora del video (se brincó" "$OUT/logcat-cortes.txt")
reintentos=$(grep -c "corte: .*el proveedor no dejó entrar" "$OUT/logcat-cortes.txt")
antes=$(grep -c "corte: .*se vuelve a abrir como antes" "$OUT/logcat-cortes.txt")
trabas=$(grep -c "se paró a cargar" "$OUT/logcat-cortes.txt")
echo "El proveedor cortó $cortes veces · igualito: $igual · por la hora: $hora (con brinco: $brinco) · reintentos: $reintentos · como antes: $antes · se paró a cargar: $trabas" | tee -a "$S"
check "$([ "$cortes" -ge 5 ] && echo 1)" "el proveedor cortó al menos 5 veces"
check "$([ "$igual" -ge 1 ] && echo 1)" "con los mismos bytes siguió justo donde iba"
check "$([ "$hora" -ge 3 ] && echo 1)" "empaquetado distinto o desde el vivo: siguió por la hora del video"
check "$([ "$reintentos" -ge 2 ] && echo 1)" "cuando el proveedor no dejaba entrar, reintentó"
check "$([ "$brinco" -ge 1 ] && echo 1)" "desde el vivo: siguió con un brinco"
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
