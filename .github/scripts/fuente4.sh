#!/usr/bin/env bash
# Fase 4 de fuentes autenticadas: la app 1.0.45 con la fuente de la cuenta, en el emulador.
# Las 16 pruebas aprobadas en el documento, contra:
#   - el portal local (wrangler dev) con la fuente asignada a Ana y el interruptor general prendido;
#   - un servidor Xtream de prueba (nuestro, videos hechos aquí) que cuenta conexiones, permite 3 y
#     solo acepta la contraseña vigente (para la prueba 14);
#   - otro servidor de prueba sin límite para la lista M3U (prueba 15);
#   - «otras teles» simuladas: sesiones del portal y clientes que abren videos en el servidor.
# Nada de esto usa una fuente real. El resumen va a recorrido/fuente4.txt.
set -u
OUT=recorrido
mkdir -p "$OUT"
PKG=com.fitotv.familia.dev
F="$OUT/fuente4.txt"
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
# menu 0 es tu perfil (arriba), 1 Inicio, 2 TV, 3 Recientes, 4 Películas, 5 Series.
menu() { for i in 1 2 3 4 5 6 7; do key KEYCODE_DPAD_LEFT; done; for i in 1 2 3 4 5 6; do key KEYCODE_DPAD_UP; done; for i in $(seq 1 "$1"); do key KEYCODE_DPAD_DOWN; done; key KEYCODE_DPAD_CENTER; sleep 3; }
ok() { note "OK: $*"; echo "OK" >> "$OUT/fuente4-cuenta.txt"; }
falta() { note "FALTA: $*"; echo "FALTA" >> "$OUT/fuente4-cuenta.txt"; }
: > "$OUT/fuente4-cuenta.txt"
ahora() { date +%s.%N; }

# ---------------------------------------------------------------- videos de prueba (propios) y servidores
MEDIA=/tmp/fuente4
mkdir -p "$MEDIA/hls"
v="-f lavfi -i testsrc2=size=640x360:rate=25 -f lavfi -i sine=frequency=440:sample_rate=48000 -map 0:v -map 1:a -c:v libx264 -preset ultrafast -pix_fmt yuv420p -g 50 -c:a aac -b:a 96k"
ffmpeg -hide_banner -loglevel error -y $v -t 600 -f mpegts "$MEDIA/aac.ts"
ffmpeg -hide_banner -loglevel error -y -i "$MEDIA/aac.ts" -c copy -f segment -segment_time 6 -segment_format mpegts "$MEDIA/hls/seg%03d.ts"
ffmpeg -hide_banner -loglevel error -y $v -t 300 "$MEDIA/pista.mkv"
for i in 0 1 2 3 4 5 6 7; do
  ffmpeg -y -loglevel error -f lavfi -i "testsrc2=size=1280x720" -frames:v 1 "$MEDIA/fondo$i.jpg"
  ffmpeg -y -loglevel error -f lavfi -i "testsrc2=size=400x600" -frames:v 1 "$MEDIA/portada$i.jpg"
done
CLAVE1="clave-prueba-uno"
CLAVE2="clave-prueba-dos"
REG="$OUT/fuente4-registro.jsonl"
: > "$REG"
# La fuente: cuenta conexiones, permite 3 y solo acepta la contraseña vigente.
FALSO_MODO=realista FALSO_MEDIA="$MEDIA" FALSO_PANTALLAS=3 FALSO_CONTAR=1 FALSO_FORMATOS=ts FALSO_TS_DURACION=600 FALSO_REGISTRO="$REG" FALSO_CLAVE="$CLAVE1" \
  nohup python3 .github/scripts/xtream_falso.py 8769 >/dev/null 2>&1 &
# La lista M3U de la cuenta: otro servidor, sin límite.
REG_M3U="$OUT/fuente4-registro-m3u.jsonl"
: > "$REG_M3U"
FALSO_MODO=realista FALSO_MEDIA="$MEDIA" FALSO_CONTAR=1 FALSO_PANTALLAS=99 FALSO_FORMATOS=ts FALSO_TS_DURACION=600 FALSO_REGISTRO="$REG_M3U" \
  nohup python3 .github/scripts/xtream_falso.py 8770 >/dev/null 2>&1 &
X=http://127.0.0.1:8769
(
  cd portal
  npm install --no-audit --no-fund --loglevel=error >/dev/null 2>&1
  printf 'ADMIN_CLAVE="prueba-emulador"\nFUENTES_LLAVE="llave-solo-para-el-emulador"\n' > .dev.vars
  npx wrangler d1 migrations apply fitotv --local >/dev/null 2>&1
  nohup npx wrangler dev --port 8787 --ip 0.0.0.0 --local > /tmp/wrangler.log 2>&1 &
)
B=http://127.0.0.1:8787
for i in $(seq 1 60); do curl -fs -o /dev/null "$B/" && break; sleep 2; done
note "Portal local: $(curl -s -o /dev/null -w '%{http_code}' "$B/")"
LISTA="http://10.0.2.2:8770/get.php?username=prueba&password=1234&type=m3u_plus&output=ts"
SEM=$(cd portal && node semilla.mjs "$B" "$LISTA")
note "Semilla: $(echo "$SEM" | sed 's/"cookie":"[^"]*"//')"
PREP=$(node .github/scripts/portal_fuente.mjs "$B" preparar "http://10.0.2.2:8769" "$CLAVE1")
note "Fuente asignada a Ana en el portal: $PREP"
UID_=$(echo "$PREP" | python3 -c 'import sys,json;print(json.load(sys.stdin)["usuario"])')
OTRA=$(node .github/scripts/otra_tele.mjs "$B" entrar)
otra() { local c="$1"; shift; node .github/scripts/otra_tele.mjs "$B" "$c" "$OTRA" "$@"; }
resumen() { otra resumen "$1"; }
ficha() { node .github/scripts/portal_fuente.mjs "$B" ficha "$UID_"; }
activas() { curl -s --max-time 3 "$X/_estado" | python3 -c 'import sys,json;print(json.load(sys.stdin)["activas"])' 2>/dev/null || echo "?"; }
eventos_desde() { python3 - "$REG" "$1" "$2" <<'P'
import json, sys
n = 0
for l in open(sys.argv[1]):
    d = json.loads(l)
    n += d["t"] >= float(sys.argv[2]) and d["evento"] == sys.argv[3]
print(n)
P
}
max_desde() { python3 - "$REG" "$1" <<'P'
import json, sys
m = 0
for l in open(sys.argv[1]):
    d = json.loads(l)
    if d["t"] >= float(sys.argv[2]) and d["evento"] in ("abre", "cierra"):
        m = max(m, d["activas"] + (1 if d["evento"] == "cierra" else 0))
print(m)
P
}
segundos() { echo "$1" | grep -o "$2:[A-Z]*:[0-9]*s" | head -1 | grep -o '[0-9]*s$' | tr -d 's'; }
# Una «otra tele» que reproduce: pide lugar al portal y abre el video en el servidor (como haría su app).
declare -A SIM_PID SIM_TOK SIM_LAT
sim_ver() {
  local nombre="$1" canal="$2"
  local tok="${SIM_TOK[$nombre]:-}"
  [ -z "$tok" ] && tok=$(node .github/scripts/otra_tele.mjs "$B" entrar-como "$nombre")
  SIM_TOK[$nombre]=$tok
  local r; r=$(node .github/scripts/otra_tele.mjs "$B" iniciar "$tok" "Canal $canal")
  note "  $nombre pide lugar: ${r%% *}"
  SIM_CODE="${r%% *}"
  if [ "${r%% *}" = "200" ]; then
    curl -s -o /dev/null --max-time 900 "$X/live/ana.prueba/$CLAVE1/$canal.ts" &
    SIM_PID[$nombre]=$!
    node .github/scripts/otra_tele.mjs "$B" latir "$tok" "Canal $canal" 600 >/dev/null 2>&1 &
    SIM_LAT[$nombre]=$!
  fi
}
sim_parar() {
  local nombre="$1"
  [ -n "${SIM_PID[$nombre]:-}" ] && kill "${SIM_PID[$nombre]}" 2>/dev/null
  [ -n "${SIM_LAT[$nombre]:-}" ] && kill "${SIM_LAT[$nombre]}" 2>/dev/null
  [ -n "${SIM_TOK[$nombre]:-}" ] && node .github/scripts/otra_tele.mjs "$B" terminar "${SIM_TOK[$nombre]}" >/dev/null
  SIM_PID[$nombre]=""
}

adb wait-for-device
adb logcat -G 8M >/dev/null 2>&1
adb install -r app/build/outputs/apk/github/debug/app-github-debug.apk >/dev/null
adb shell pm clear "$PKG" >/dev/null
adb logcat -c
launch() { adb shell am start -n "$PKG/com.fitotv.MainActivity" --es portal "http://10.0.2.2:8787" --ez sinRecorrido true >/dev/null; }
launch

# ================================================================ Prueba 1: entrar con FitoTV
note ""
note "=== Prueba 1: entrar con FitoTV (sin pedir datos de la fuente) ==="
wait_text "Inicia sesión" 40; sleep 4
type_in "ana.robles"
key KEYCODE_DPAD_DOWN
type_in "mora-tigre-421"
key KEYCODE_DPAD_DOWN
key KEYCODE_DPAD_CENTER
wait_text "Pon una contraseña tuya" 30; sleep 1
key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_RIGHT; sleep 1
key KEYCODE_DPAD_CENTER
if wait_text "Tus canales ya están aquí" 20; then for i in 1 2 3 4; do key KEYCODE_DPAD_CENTER; sleep 1; done; fi
wait_text "Hola, Ana" 30
sleep 20; shot F4-01-inicio
I1=$(texts); note "Inicio: $I1"
if echo "$I1" | grep -q "Servidor de prueba FitoTV" && echo "$I1" | grep -q "Película número"; then ok "prueba 1: entró solo con su usuario y contraseña de FitoTV y ya ve la fuente"; else falta "prueba 1: no llegó al inicio con la fuente"; fi
note "Conexiones con el inicio abierto: $(activas)"

# ================================================================ Prueba 2: catálogo
note ""
note "=== Prueba 2: catálogo de la fuente en sus secciones ==="
menu 2; sleep 6; shot F4-02-tv
TV=$(texts); note "TV: $TV"
menu 4; sleep 5; shot F4-03-peliculas
PE=$(texts); note "Películas: $PE"
menu 5; sleep 5; shot F4-04-series
SE=$(texts); note "Series: $SE"
if echo "$PE" | grep -q "Película número" && echo "$SE" | grep -qi "serie"; then ok "prueba 2: canales, películas y series de la fuente en sus secciones"; else falta "prueba 2: falta algo del catálogo"; fi
note "Conexiones después de navegar: $(activas)"

# ================================================================ Prueba 3: canal en vivo
note ""
note "=== Prueba 3: canal en vivo (1 conexión) ==="
adb logcat -c
menu 2; sleep 4; key KEYCODE_DPAD_RIGHT; sleep 2; key KEYCODE_DPAD_CENTER; sleep 15; shot F4-05-canal
A=$(activas); note "Viendo un canal: $A conexión(es) en el servidor; portal: $(ficha)"
if [ "$A" = "1" ] && ficha | grep -q "reproduciendo=1"; then ok "prueba 3: 1 conexión y el portal cuenta 1"; else falta "prueba 3: se esperaba 1 conexión y 1 reproducción"; fi
note "La tele: $(adb logcat -d -s FitoConexiones | grep -o 'portal: .*' | tail -2 | tr '\n' '|')"
key KEYCODE_BACK; sleep 5
note "Al salir: $(activas) conexión(es); portal: $(ficha)"
if [ "$(activas)" = "0" ] && ficha | grep -q "reproduciendo=0"; then ok "al salir del canal se soltó en el servidor y en el portal"; else falta "al salir quedó algo abierto"; fi

# ================================================================ Prueba 4: película
note ""
note "=== Prueba 4: película (1 conexión; el progreso se guarda) ==="
menu 4; sleep 2; key KEYCODE_DPAD_RIGHT; sleep 1; key KEYCODE_DPAD_CENTER; sleep 6; shot F4-06-ficha
for i in 1 2 3; do key KEYCODE_DPAD_LEFT; done
key KEYCODE_DPAD_CENTER
sleep 40
A=$(activas); note "Viendo la película: $A conexión(es); portal: $(ficha)"
key KEYCODE_BACK; sleep 5
R=$(resumen perfilana1); note "La cuenta tiene: $R"
MOVIE=$(echo "$R" | grep -o 'xm[0-9]*:MOVIE' | head -1 | cut -d: -f1)
S=$(segundos "$R" "$MOVIE")
if [ "$A" = "1" ] && [ -n "$MOVIE" ] && [ "${S:-0}" -ge 25 ]; then ok "prueba 4: 1 conexión y la película $MOVIE quedó en ${S} s"; else falta "prueba 4: conexiones $A, progreso ${S:-?} s"; fi
key KEYCODE_BACK; sleep 2

# ================================================================ Prueba 5: episodio
note ""
note "=== Prueba 5: episodio (queda en «Seguir viendo») ==="
menu 5; sleep 2; key KEYCODE_DPAD_RIGHT; sleep 1; key KEYCODE_DPAD_CENTER; sleep 8; shot F4-07-serie
for i in 1 2 3; do key KEYCODE_DPAD_LEFT; done
key KEYCODE_DPAD_CENTER
sleep 30
A=$(activas); note "Viendo el episodio: $A conexión(es); portal: $(ficha)"
key KEYCODE_BACK; sleep 2; key KEYCODE_BACK; sleep 2
R=$(resumen perfilana1); note "La cuenta tiene: $R"
D=$(otra datos perfilana1)
if echo "$D" | grep -q 'clave-prueba'; then falta "los datos del perfil en el portal llevan la contraseña de la fuente"; else ok "los datos del perfil en el portal no llevan la contraseña de la fuente"; fi
if [ "$A" = "1" ] && echo "$R" | grep -q ':SERIES:'; then ok "prueba 5: 1 conexión y el episodio quedó en «Seguir viendo»"; else falta "prueba 5: conexiones $A o el episodio no quedó"; fi

# ================================================================ Prueba 6: 3 teles a la vez
note ""
note "=== Prueba 6: 3 teles a la vez (esta + 2 simuladas) ==="
menu 2; sleep 4; key KEYCODE_DPAD_RIGHT; sleep 2; key KEYCODE_DPAD_CENTER; sleep 12
sim_ver "Recámara" 11
sim_ver "Cocina" 12
sleep 5
A=$(activas); note "Servidor: $A conexión(es); portal: $(ficha)"
if [ "$A" = "3" ] && ficha | grep -q "reproduciendo=3"; then ok "prueba 6: 3 conexiones y 3 reproducciones"; else falta "prueba 6: se esperaban 3"; fi

# ================================================================ Prueba 7: una cuarta tele
note ""
note "=== Prueba 7: una cuarta tele ==="
T7=$(ahora)
sim_ver "Cuarto" 13; C=$SIM_CODE
sleep 3
A=$(activas); note "Servidor: $A conexión(es) (rechazos desde entonces: $(eventos_desde "$T7" rechaza))"
if [ "$C" = "409" ] && [ "$A" = "3" ]; then ok "prueba 7: la cuarta tele recibe el aviso del portal y el servidor sigue en 3"; else falta "prueba 7: la cuarta contestó $C y el servidor tiene $A"; fi
note "--- Ahora la cuarta es esta tele: sale el aviso y no abre nada"
key KEYCODE_BACK; sleep 5
sim_ver "Cuarto" 13
sleep 4
T7B=$(ahora)
menu 2; sleep 4; key KEYCODE_DPAD_RIGHT; sleep 2; key KEYCODE_DPAD_CENTER; sleep 8; shot F4-08-aviso-limite
AV=$(texts); note "Aviso: $AV"
note "Servidor: $(activas) conexión(es); intentos de esta tele: $(eventos_desde "$T7B" abre) abiertas, $(eventos_desde "$T7B" rechaza) rechazadas"
if echo "$AV" | grep -q "Has alcanzado el máximo" && echo "$AV" | grep -q "Se está viendo en" && [ "$(eventos_desde "$T7B" abre)" = "0" ] && [ "$(eventos_desde "$T7B" rechaza)" = "0" ]; then
  ok "prueba 7: en esta tele sale el aviso con dónde se está viendo, sin tocar el servidor"
else falta "prueba 7: el aviso en la tele no salió como se esperaba"; fi
for t in Recámara Cocina Cuarto; do echo "$AV" | grep -q "$t" && note "  el aviso nombra a: $t"; done

# ================================================================ Prueba 8: navegar desde la cuarta
note ""
note "=== Prueba 8: navegar desde la cuarta tele (0 conexiones nuevas) ==="
key KEYCODE_BACK; sleep 3
T8=$(ahora)
for m in 1 2 3 4 5; do menu "$m"; sleep 5; key KEYCODE_DPAD_RIGHT; sleep 3; key KEYCODE_DPAD_DOWN; sleep 3; done
shot F4-09-navegando
N=$(eventos_desde "$T8" abre); RZ=$(eventos_desde "$T8" rechaza)
note "Navegando Inicio, TV, Recientes, Películas y Series: $N abiertas, $RZ rechazadas; servidor: $(activas)"
if [ "$N" = "0" ] && [ "$RZ" = "0" ]; then ok "prueba 8: navegar no abrió ninguna conexión"; else falta "prueba 8: navegar abrió $N y le rechazaron $RZ"; fi
for t in Recámara Cocina Cuarto; do sim_parar "$t"; done
sleep 4
note "Sin las simuladas: servidor $(activas); portal: $(ficha)"

# ================================================================ Prueba 9: apagar una tele
note ""
note "=== Prueba 9: apagar una tele (reposo y cierre forzado) ==="
menu 2; sleep 4; key KEYCODE_DPAD_RIGHT; sleep 2; key KEYCODE_DPAD_CENTER; sleep 12
note "Viendo: servidor $(activas); portal: $(ficha)"
T9=$(ahora)
adb shell input keyevent KEYCODE_SLEEP
for i in $(seq 1 30); do [ "$(activas)" = "0" ] && break; sleep 1; done
S9=$(python3 -c "import time;print(round(time.time()-$T9,1))")
note "Reposo: el servidor soltó la conexión en ${S9} s; portal: $(ficha)"
if ficha | grep -q "reproduciendo=0"; then ok "prueba 9 (reposo): el portal la soltó al momento"; else falta "prueba 9 (reposo): el portal la sigue contando"; fi
adb shell input keyevent KEYCODE_WAKEUP; sleep 2; launch; sleep 12
note "Al despertar: servidor $(activas); portal: $(ficha); la tele: $(adb logcat -d -s FitoConexiones | grep -o 'al volver.*' | tail -2 | tr '\n' '|')"
T9B=$(ahora)
adb shell am force-stop "$PKG"
for i in $(seq 1 30); do [ "$(activas)" = "0" ] && break; sleep 1; done
S9B=$(python3 -c "import time;print(round(time.time()-$T9B,1))")
note "Cierre forzado: el servidor soltó la conexión en ${S9B} s (TS: se corta con la conexión)"
for i in $(seq 1 30); do ficha | grep -q "reproduciendo=0" && break; sleep 5; done
S9C=$(python3 -c "import time;print(round(time.time()-$T9B,1))")
note "Cierre forzado: el portal liberó el lugar a los ${S9C} s (90 s después del último latido, que fue hace 0 a 30 s)"
if python3 -c "import sys;sys.exit(0 if 55 <= $S9C <= 125 else 1)"; then ok "prueba 9: tras un cierre forzado el portal libera el lugar a los ${S9C} s (90 s desde el último latido)"; else falta "prueba 9: el portal tardó ${S9C} s"; fi
note "HLS: medido en la fase 1 (la sesión caduca 30 s después del último pedazo)"

# ================================================================ Prueba 10: cerrar la app
note ""
note "=== Prueba 10: botón Inicio (se suelta en menos de 2 s) ==="
launch; sleep 12
menu 2; sleep 4; key KEYCODE_DPAD_RIGHT; sleep 2; key KEYCODE_DPAD_CENTER; sleep 12
note "Viendo: servidor $(activas); portal: $(ficha)"
T10=$(ahora)
adb shell input keyevent KEYCODE_HOME
for i in $(seq 1 20); do [ "$(activas)" = "0" ] && break; sleep 0.5; done
S10=$(python3 -c "import time;print(round(time.time()-$T10,1))")
sleep 2
note "Inicio: el servidor soltó en ${S10} s; portal: $(ficha)"
if python3 -c "import sys;sys.exit(0 if $S10 <= 2.5 else 1)" && ficha | grep -q "reproduciendo=0"; then ok "prueba 10: se soltó en ${S10} s y el portal también"; else falta "prueba 10: tardó ${S10} s o el portal la sigue contando"; fi

# ================================================================ Prueba 11: cambiar rápido de canal
note ""
note "=== Prueba 11: 10 cambios de canal seguidos (nunca más de 1) ==="
launch; sleep 8
note "Al volver a FitoTV: servidor $(activas); portal: $(ficha)"
T11=$(ahora)
adb shell input keyevent KEYCODE_DPAD_UP KEYCODE_DPAD_UP KEYCODE_DPAD_UP KEYCODE_DPAD_UP KEYCODE_DPAD_UP KEYCODE_DPAD_UP KEYCODE_DPAD_UP KEYCODE_DPAD_UP KEYCODE_DPAD_UP KEYCODE_DPAD_UP
sleep 12; shot F4-10-tras-cambios
M=$(max_desde "$T11"); N=$(eventos_desde "$T11" abre)
note "10 cambios: máximo a la vez $M, abiertas $N; servidor ahora $(activas); portal: $(ficha)"
if [ "$M" -le 1 ] && ficha | grep -q "reproduciendo=1"; then ok "prueba 11: nunca más de 1 conexión y el portal cuenta 1"; else falta "prueba 11: hubo $M a la vez"; fi
key KEYCODE_BACK; sleep 4

# ================================================================ Prueba 12: progreso en otra tele
note ""
note "=== Prueba 12: progreso en otra tele ==="
note "$(otra avanzar perfilana1 "$MOVIE" 150000)"
note "$(otra favorito perfilana1 xl5)"
key KEYCODE_HOME; sleep 3; launch; sleep 10
adb logcat -c
menu 4; sleep 3; key KEYCODE_DPAD_CENTER; sleep 6
if screen_has "Reproducir\|Continuar"; then for i in 1 2 3; do key KEYCODE_DPAD_LEFT; done; key KEYCODE_DPAD_CENTER; fi
sleep 12; shot F4-11-sigue-donde-iba
ABRE=$(adb logcat -d -s FitoDetalle | grep -o "abre $MOVIE en [0-9]* s" | tail -1)
S=$(echo "$ABRE" | grep -o '[0-9]* s' | tr -d ' s')
note "La tele: $ABRE"
if [ "${S:-0}" -ge 140 ] && [ "${S:-0}" -le 150 ]; then ok "prueba 12: siguió en el minuto de la otra tele (${S} s)"; else falta "prueba 12: no siguió donde iba (${S:-?} s)"; fi
key KEYCODE_BACK; sleep 3; key KEYCODE_BACK; sleep 2

# ================================================================ Prueba 13: perfiles separados
note ""
note "=== Prueba 13: perfiles separados ==="
note "$(otra perfil perfilbeto1 Beto xm100050 60000)"
key KEYCODE_HOME; sleep 3; launch; sleep 10
menu 0; sleep 3
key KEYCODE_DPAD_RIGHT; key KEYCODE_DPAD_CENTER; sleep 12; shot F4-12-inicio-beto
T=$(texts); note "Inicio de Beto: $T"
NOMBRE_PELI="Película número $(( ${MOVIE#xm} - 100000 ))"
if echo "$T" | grep -q 'Película número 50' && ! echo "$T" | grep -q "$NOMBRE_PELI"; then ok "prueba 13: Beto ve lo suyo y no lo de Ana"; else falta "prueba 13: los perfiles se mezclaron"; fi
RA=$(resumen perfilana1); note "Ana en la cuenta: $RA"
if echo "$RA" | grep -q 'xm100050'; then falta "prueba 13: lo de Beto apareció en Ana"; else ok "prueba 13: lo de Beto no está en Ana"; fi
menu 0; sleep 3; key KEYCODE_DPAD_LEFT; key KEYCODE_DPAD_CENTER; sleep 10

# ================================================================ Prueba 14: renovar credenciales
note ""
note "=== Prueba 14: Fito renueva la contraseña de reproducción en el portal ==="
ANTES=$(resumen perfilana1)
node .github/scripts/portal_fuente.mjs "$B" clave "$UID_" "$CLAVE2" | tee -a "$F"
curl -s "$X/_clave?nueva=$CLAVE2" >/dev/null
note "El servidor de prueba ya solo acepta la contraseña nueva"
key KEYCODE_HOME; sleep 3; launch; sleep 12
T14=$(ahora)
adb logcat -c
menu 4; sleep 3; key KEYCODE_DPAD_CENTER; sleep 6
if screen_has "Reproducir\|Continuar"; then for i in 1 2 3; do key KEYCODE_DPAD_LEFT; done; key KEYCODE_DPAD_CENTER; fi
sleep 15; shot F4-13-con-clave-nueva
A=$(activas); RC=$(eventos_desde "$T14" rechaza-clave)
note "Con la contraseña nueva: servidor $A conexión(es), $RC rechazos por contraseña; la tele: $(adb logcat -d -s FitoDetalle | grep -o "abre $MOVIE en [0-9]* s" | tail -1)"
key KEYCODE_BACK; sleep 4; key KEYCODE_BACK; sleep 2
DESPUES=$(resumen perfilana1); note "La cuenta tiene: $DESPUES"
FAV_A=$(echo "$ANTES" | grep -o 'favoritos=\[[^]]*\]'); FAV_D=$(echo "$DESPUES" | grep -o 'favoritos=\[[^]]*\]')
if [ "$A" = "1" ] && [ "$RC" = "0" ] && [ "$FAV_A" = "$FAV_D" ] && echo "$DESPUES" | grep -q "$MOVIE"; then ok "prueba 14: abre con la contraseña nueva; favoritos y progreso siguen"; else falta "prueba 14: conexiones $A, rechazos $RC, favoritos antes $FAV_A y después $FAV_D"; fi

# ================================================================ Prueba 15: lista M3U junto a la fuente
note ""
note "=== Prueba 15: la lista M3U de la cuenta también funciona ==="
menu 1; sleep 5; key KEYCODE_DPAD_RIGHT; sleep 1
# Al subir, el control queda en la lista que no está abierta («TV de prueba»).
for i in 1 2 3 4 5 6; do key KEYCODE_DPAD_UP; done
sleep 1; shot F4-14-listas-botones
note "Inicio arriba: $(texts)"
key KEYCODE_DPAD_CENTER; sleep 12
T15=$(ahora)
adb logcat -c
menu 2; sleep 5; shot F4-15-tv-m3u
note "TV con la lista M3U: $(texts)"
key KEYCODE_DPAD_RIGHT; sleep 2; key KEYCODE_DPAD_CENTER; sleep 15; shot F4-16-canal-m3u
V=$(texts); note "Viendo un canal de la lista M3U: $V"
note "Servidor de la fuente: $(eventos_desde "$T15" abre) conexiones nuevas; portal: $(ficha); la tele: $(adb logcat -d -s FitoConexiones | grep -o 'portal: .*' | tail -1)"
M3U=$(python3 - "$REG_M3U" "$T15" <<'P'
import json, sys
print(sum(1 for l in open(sys.argv[1]) if json.loads(l)["t"] >= float(sys.argv[2]) and json.loads(l)["evento"] == "abre"))
P
)
note "Servidor de la lista M3U: $M3U conexión(es) abiertas"
if [ "$(eventos_desde "$T15" abre)" = "0" ] && [ "${M3U:-0}" -ge 1 ]; then ok "prueba 15: la lista M3U abre por su lado y no gasta lugar de la fuente"; else falta "prueba 15: la lista M3U no se vio ($M3U) o usó la fuente"; fi
key KEYCODE_BACK; sleep 3

# ================================================================ Lo que no debe salir de la tele
note ""
note "=== Revisión: la contraseña no sale de la tele ==="
adb logcat -d > /tmp/logcat-completo.txt
if grep -q "$CLAVE1\|$CLAVE2" /tmp/logcat-completo.txt; then falta "la contraseña de la fuente aparece en el registro de la tele"; else ok "la contraseña de la fuente no aparece en el registro de la tele"; fi
if grep -q "$CLAVE1\|$CLAVE2" /tmp/wrangler.log; then falta "la contraseña aparece en el registro del portal"; else ok "la contraseña no aparece en el registro del portal"; fi

python3 - "$REG" <<'P' | tee -a "$F"
import json, sys
ev = [json.loads(l) for l in open(sys.argv[1])]
mx = max([e["activas"] for e in ev] or [0])
print(f"Conexiones en todo el recorrido: {sum(e['evento'] == 'abre' for e in ev)} abiertas, {sum(e['evento'] == 'rechaza' for e in ev)} rechazadas por el límite, {sum(e['evento'] == 'rechaza-clave' for e in ev)} por contraseña; máximo a la vez {mx} (el servidor permite 3)")
P
note "Resultado: $(grep -c OK "$OUT/fuente4-cuenta.txt") OK, $(grep -c FALTA "$OUT/fuente4-cuenta.txt") FALTA"
adb logcat -d | grep -E "FitoConexiones|FitoDetalle|AndroidRuntime" | tail -120 > "$OUT/fuente4-logcat.txt"
grep -v "$CLAVE1\|$CLAVE2" /tmp/wrangler.log | tail -60 > "$OUT/fuente4-wrangler.txt"
note "Listo."
