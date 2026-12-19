#!/usr/bin/env bash
# Señal en vivo que el «proveedor» corta cada 18 s y que, al volver a pedirla, arranca con sus últimos 45 s
# (como el proveedor de verdad: 40 a 55 s de golpe, a 6 Mb/s unos 33 MB). Antes FitoTV se trababa y repetía esos
# segundos (Fito, 5 dic 2026) y, con ráfagas así de grandes, se quedaba «cargando» (14 dic 2026): debe reconectar por
# dentro, sin pararse y siguiendo donde iba. Cada dos conexiones el servidor «rearma» los paquetes (cambia sus
# contadores), como hacen algunos servidores: ahí los bytes no coinciden y se debe seguir por el reloj del video.
# Y a veces no deja volver a entrar luego luego (18 dic 2026: en la onn de Fito tardó 3 y 21 s): tras el 3.er corte
# contesta 403 dos veces y tras el 5.º no deja entrar durante 6 s; la onn debe reintentar sin pararse (le alcanza lo
# guardado). Y la 7.ª conexión llega 25 s más atrasada que las demás (lo que sigue de donde iba tarda 25 s en llegar):
# la onn debe esperarla mientras le alcance lo guardado, sin volver a abrir el canal (antes se rendía a los 20 s).
# Desde la 8.ª, el servidor va 90 s atrasado (más de lo que alcanza lo guardado, como el de verdad a las 15:50 que iba
# 4 a 5 min atrás): la onn debe volver a pedir el canal 2 veces y, como todas vienen atrasadas, seguir con la atrasada
# sin «cargando» (se repite ese rato).
set -u
OUT=recorrido
mkdir -p "$OUT"
PKG=com.fitotv.app.dev
S="$OUT/cortes.txt"
: > "$S"
DIR=/tmp/cortes
mkdir -p "$DIR"
cd "$DIR"
# 7 minutos de señal con reloj continuo (testsrc enseña el contador), a 6 Mb/s parejos.
ffmpeg -hide_banner -loglevel error -f lavfi -t 420 -i testsrc=size=640x360:rate=25 -f lavfi -t 420 -i sine=frequency=500:sample_rate=48000 \
  -map 0:v -map 1:a -c:v libx264 -preset ultrafast -pix_fmt yuv420p -g 50 -b:v 6000k -minrate 6000k -maxrate 6000k -bufsize 3000k \
  -x264-params nal-hrd=cbr -c:a aac -b:a 96k -f mpegts senal.ts
ls -la senal.ts
cat > servidor.py <<'PY'
import http.server, os, socketserver, sys, time
F = "senal.ts"
SIZE = os.path.getsize(F)
DUR = 420.0
BPS = SIZE / DUR
T0 = time.time()
CORTE = float(os.environ.get("CORTE", "18"))
ATRAS = float(os.environ.get("ATRAS", "45"))
N = [0]
RECHAZOS = [0]      # cuántas veces más contesta 403
NO_DEJA_HASTA = [0.0]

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
        if RECHAZOS[0] > 0 or time.time() < NO_DEJA_HASTA[0]:
            if RECHAZOS[0] > 0:
                RECHAZOS[0] -= 1
            print("SERVIDOR no deja entrar (403)", flush=True)
            self.send_response(403)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        N[0] += 1
        atraso = 25.0 if N[0] == 7 else (90.0 if N[0] >= 8 else 0.0)
        corte = 50.0 if N[0] == 7 else (300.0 if N[0] >= 8 else CORTE)
        vivo = (time.time() - T0 - atraso) * BPS
        ini = max(0, int((vivo - ATRAS * BPS) // 188 * 188))
        # Los contadores cambian cada dos conexiones (1: +0; 2 y 3: +5; 4 y 5: +10): del 1 al 2 y del 3 al 4 los bytes
        # no coinciden (se sigue por el reloj del video); del 2 al 3 y del 4 al 5 sí (se empalma por bytes).
        rearma = (N[0] // 2) * 5 % 16
        self.send_response(200)
        self.send_header("Content-Type", "video/mp2t")
        self.end_headers()
        print(f"SERVIDOR abre desde {ini / BPS:.1f} s (el vivo va en {vivo / BPS:.1f} s) · conexión {N[0]} · contadores +{rearma}" + (f" · {atraso:.0f} s atrasada" if atraso else ""), flush=True)
        t = time.time()
        pos = ini
        try:
            with open(F, "rb") as fh:
                fh.seek(ini)
                while time.time() - t < corte:
                    hasta = (time.time() - T0 - atraso) * BPS
                    if hasta - pos < 188:
                        time.sleep(0.02)
                        continue
                    cuanto = int(min(65536, hasta - pos)) // 188 * 188
                    if cuanto < 188:
                        time.sleep(0.02)
                        continue
                    chunk = fh.read(cuanto)
                    if not chunk:
                        break
                    if rearma:
                        c = bytearray(chunk)
                        for i in range(3, len(c), 188):
                            c[i] = (c[i] & 0xF0) | (((c[i] & 0x0F) + rearma) & 0x0F)
                        chunk = bytes(c)
                    self.wfile.write(chunk)
                    pos += len(chunk)
        except (BrokenPipeError, ConnectionResetError, OSError):
            print(f"SERVIDOR la tele cerró en {pos / BPS:.1f} s", flush=True)
            return
        print(f"SERVIDOR corta en {pos / BPS:.1f} s", flush=True)
        if N[0] == 3:
            RECHAZOS[0] = 2
        if N[0] == 5:
            NO_DEJA_HASTA[0] = time.time() + 6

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
  # Cinco o seis cortes del proveedor (cada 18 s), dos de ellos sin dejar entrar luego luego.
  sleep 12; shot K01-viendo
  sleep 40; shot K02-tras-cortes
  sleep 40; shot K03-sigue
  sleep 30; shot K03b-sigue
  sleep 35; shot K03c-sigue
  sleep 50; shot K03d-atrasada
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
empalmes=$(grep -c "empalme: .*sigue justo donde iba" "$OUT/logcat-cortes.txt")
porreloj=$(grep -c "empalme: .*sigue por el reloj del video" "$OUT/logcat-cortes.txt")
antes=$(grep -c "el proveedor cortó la transmisión; se vuelve a conectar" "$OUT/logcat-cortes.txt")
trabas=$(grep -c "se paró a cargar" "$OUT/logcat-cortes.txt")
echo "El proveedor cortó $cortes veces · empalmes por bytes: $empalmes · por el reloj del video: $porreloj · reconexiones como antes: $antes · se paró a cargar: $trabas" | tee -a "$S"
check "$([ "$cortes" -ge 5 ] && echo 1)" "el proveedor cortó al menos 5 veces"
rechazos=$(grep -c "SERVIDOR no deja entrar" "$DIR/servidor.log")
reintentos=$(grep -c "empalme: .*el proveedor no dejó entrar" "$OUT/logcat-cortes.txt")
echo "El proveedor no dejó entrar $rechazos veces · la onn reintentó $reintentos veces" | tee -a "$S"
check "$([ "$rechazos" -ge 2 ] && [ "$reintentos" -ge 2 ] && echo 1)" "cuando el proveedor no dejaba entrar, reintentó (sin volver a abrir el canal)"
# (si lo último que llegó era casi puro relleno, que en esta señal de prueba pasa mucho, se va por el reloj: no es falla)
echo "Con los mismos bytes se empalmó $empalmes veces (si lo último era relleno, se va por el reloj)" | tee -a "$S"
check "$([ "$porreloj" -ge 1 ] && echo 1)" "con los paquetes rearmados, siguió por el reloj del video"
# (el último corte puede caer justo cuando la prueba ya terminó de leer el registro)
conatraso=$(grep -c "empalme: .*siguió con la señal atrasada" "$OUT/logcat-cortes.txt")
check "$([ $((empalmes + porreloj + conatraso)) -ge $((cortes - 1)) ] && echo 1)" "todos los cortes se empalmaron (o siguieron con la señal atrasada)"
saltos=$(grep -c "reinició su reloj" "$OUT/logcat-cortes.txt")
echo "Saltos del reloj del sonido después de empalmar (la imagen sigue, no se reconecta): $saltos" | tee -a "$S"
check "$([ "$porreloj" -ge 2 ] && echo 1)" "los cortes con paquetes rearmados (del 1 al 2 y del 3 al 4) siguieron por el reloj"
espera=$(grep -oE "empalme: .*sigue .*\(.* ([0-9]+) ms sin datos" "$OUT/logcat-cortes.txt" | grep -oE "[0-9]+ ms sin datos" | grep -oE "^[0-9]+" | sort -n | tail -1)
echo "Lo más que esperó a que llegara lo que seguía: ${espera:-0} ms" | tee -a "$S"
check "$([ "${espera:-0}" -ge 20000 ] && echo 1)" "con la señal 25 s atrasada, esperó a que llegara lo que seguía y siguió"
atrasadas=$(grep -c "empalme: .*llegó atrasada" "$OUT/logcat-cortes.txt")
siguio=$(grep -c "empalme: .*siguió con la señal atrasada" "$OUT/logcat-cortes.txt")
echo "Llegó atrasada $atrasadas veces · siguió con la atrasada: $siguio" | tee -a "$S"
check "$([ "$atrasadas" -ge 2 ] && [ "$siguio" -ge 1 ] && echo 1)" "con el servidor 90 s atrasado: volvió a pedir el canal (2 veces si alcanza lo guardado) y siguió con la atrasada"
conreserva=$(grep -c "empalme: .*s antes de lo más nuevo" "$OUT/logcat-cortes.txt")
check "$([ "$conreserva" -ge 1 ] && echo 1)" "al seguir con la atrasada se quedó con reserva (desde un cuadro clave antes de lo más nuevo)"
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
