#!/usr/bin/env bash
# Prueba: un canal cambia de dirección en la lista (como hacen muchas listas gratis). La tele tiene
# la copia vieja; al abrir el canal, la dirección vieja ya no existe (404). FitoTV debe volver a
# bajar la lista, encontrar la dirección nueva y verse sin que hagas nada.
set -u
OUT=recorrido
mkdir -p "$OUT"
PKG=com.fitotv.app.dev
R="$OUT/canales.txt"
: > "$R"
DIR=/tmp/canales
mkdir -p "$DIR"
cp /tmp/sonido/aac.ts "$DIR/video.ts"

cat > "$DIR/servidor.py" <<'PY'
import http.server, os, sys
VERSION = [1]
DIR = os.path.dirname(os.path.abspath(__file__))
class H(http.server.BaseHTTPRequestHandler):
    def log_message(self, *a):
        pass
    def log_request(self, code="-", size="-"):
        sys.stderr.write("%s %s\n" % (self.path, code))
        sys.stderr.flush()
    def send(self, code, body, ctype):
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)
    def do_GET(self):
        v = VERSION[0]
        if self.path == "/lista.m3u":
            body = ("#EXTM3U\n#EXTINF:-1 tvg-id=\"cambia\" group-title=\"Pruebas\",Canal que cambia\n"
                    f"http://10.0.2.2:8769/v{v}/canal.ts?llave=abc{v}\n").encode()
            return self.send(200, body, "audio/x-mpegurl")
        if self.path == "/cambiar":
            VERSION[0] += 1
            return self.send(200, str(VERSION[0]).encode(), "text/plain")
        if self.path.startswith(f"/v{v}/canal.ts"):
            body = open(os.path.join(DIR, "video.ts"), "rb").read()
            return self.send(200, body, "video/mp2t")
        return self.send(404, b"no existe", "text/plain")
http.server.ThreadingHTTPServer(("0.0.0.0", 8769), H).serve_forever()
PY
nohup python3 "$DIR/servidor.py" 2> "$DIR/pedidos.log" >/dev/null &
sleep 1

shot() { adb exec-out screencap -p > "$OUT/$1.png"; echo "captura $1"; }
key() { adb shell input keyevent "$@"; sleep 0.8; }
wait_text() {
  for i in $(seq 1 90); do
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
adb logcat -c
adb shell am start -n "$PKG/com.fitotv.MainActivity" >/dev/null
sleep 6
key KEYCODE_DPAD_CENTER; key KEYCODE_DPAD_CENTER; key KEYCODE_DPAD_CENTER
sleep 1.5
key KEYCODE_DPAD_CENTER; sleep 1.5
adb shell input text "Canales"; sleep 0.5
key KEYCODE_ENTER; sleep 1
key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_RIGHT; key KEYCODE_DPAD_CENTER
key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_DOWN
key KEYCODE_DPAD_CENTER
sleep 3
adb forward tcp:8090 tcp:8090 >/dev/null
curl -s -m 30 --data-urlencode "tipo=enlace" --data-urlencode "nombre=Cambiante" \
  --data-urlencode "enlace=http://10.0.2.2:8769/lista.m3u" \
  http://127.0.0.1:8090/lista -o /dev/null && echo "lista enviada" | tee -a "$R"
wait_text "Ver mis canales" && key KEYCODE_DPAD_CENTER
sleep 6; shot C01-inicio

# 1) Inicio está vacío: "Ver canales" lleva a TV; ahí OK abre el canal. Se ve con la dirección 1.
key KEYCODE_DPAD_CENTER
sleep 4; shot C01b-tv
key KEYCODE_DPAD_CENTER
sleep 10; shot C02-se-ve-v1
key KEYCODE_BACK; sleep 3

# 2) La lista cambia la dirección del canal; la de antes ya no existe.
echo "La lista cambió a la versión $(curl -s http://127.0.0.1:8769/cambiar)" | tee -a "$R"
# La copia de la tele ya tiene más de medio minuto (FitoTV no vuelve a bajar una lista recién bajada).
sleep 35
: > "$DIR/pedidos-antes.log"; cp "$DIR/pedidos.log" "$DIR/pedidos-antes.log"
key KEYCODE_DPAD_CENTER
sleep 16; shot C03-se-arregla-solo
adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1
adb shell cat /sdcard/u.xml > "$OUT/C03.xml" 2>/dev/null

{
  echo "--- pedidos al servidor de prueba ---"
  cat "$DIR/pedidos.log"
} >> "$R"
pedidos_v1_404=$(grep -c "^/v1/canal.ts.* 404" "$DIR/pedidos.log" || true)
pedidos_v2=$(grep -c "^/v2/canal.ts.* 200" "$DIR/pedidos.log" || true)
listas=$(grep -c "^/lista.m3u" "$DIR/pedidos.log" || true)
echo "Dirección vieja rechazada: $pedidos_v1_404 · lista bajada: $listas veces · dirección nueva vista: $pedidos_v2" | tee -a "$R"
if [ "$pedidos_v2" -gt 0 ] && ! grep -q "no respondió\|no está disponible\|ya no existe" "$OUT/C03.xml"; then
  echo "RESULTADO: OK, el canal se arregló solo con la dirección nueva" | tee -a "$R"
else
  echo "RESULTADO: FALLÓ, no usó la dirección nueva" | tee -a "$R"
fi
adb logcat -d | grep -i "ExoPlayer\|FitoTV\|AndroidRuntime" | grep -v "Finsky\|GCM\|BroadcastQueue\|ActivityManager" | tail -120 > "$OUT/canales-logcat.txt"
