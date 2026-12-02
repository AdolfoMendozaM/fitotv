#!/usr/bin/env bash
# Fuentes autenticadas: cuántas conexiones de video abre la app al navegar, al cambiar de canal, al
# salir y al irse a segundo plano, contra un servidor de prueba que cuenta conexiones (máximo 3, como
# una cuenta de verdad). Primero con canales en TS (una conexión por video) y luego en HLS (sesión que
# caduca 30 s después del último pedido). Fase 1 midió la app de antes; desde la fase 2 revisa que:
# navegar no abre nada, cambiar de canal deja máximo 1, Inicio/reposo sueltan en menos de 2 s, al
# volver el canal se reabre y la película queda en pausa, y la cuarta tele ve el aviso con un intento.
set -u
OUT=recorrido
mkdir -p "$OUT"
PKG=com.fitotv.app.dev
F="$OUT/fuentes.txt"
: > "$F"
MEDIA=/tmp/fuentes
B=http://127.0.0.1:8769

shot() { adb exec-out screencap -p > "$OUT/$1.png"; echo "captura $1"; }
key() { adb shell input keyevent "$@"; sleep 0.9; }
note() { echo "$*" | tee -a "$F"; }
screen_has() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml 2>/dev/null | grep -q "$1"; }
wait_text() {
  for i in $(seq 1 "${2:-90}"); do
    if screen_has "$1"; then return 0; fi
    sleep 1
  done
  note "NO apareció: '$1'"
  return 1
}
texts() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb shell cat /sdcard/u.xml 2>/dev/null | grep -o 'text="[^"]*"' | sed 's/text="//;s/"$//' | grep -v '^$' | tr '\n' '|'; echo; }
type_in() { key KEYCODE_DPAD_CENTER; sleep 1; adb shell input text "$1"; sleep 0.6; key KEYCODE_BACK; sleep 0.6; }
rail() {
  for i in 1 2 3 4 5 6 7; do key KEYCODE_DPAD_LEFT; done
  for i in 1 2 3 4 5 6 7 8; do key KEYCODE_DPAD_UP; done
  for i in $(seq 1 "$1"); do key KEYCODE_DPAD_DOWN; done
  key KEYCODE_DPAD_CENTER
}
activas() { curl -s --max-time 3 "$B/_estado" | python3 -c 'import sys,json;print(json.load(sys.stdin)["activas"])' 2>/dev/null || echo "?"; }
# paso ID "descripción": desde aquí, todo lo que abra la app cuenta para este paso (lo anota el servidor).
paso() { curl -s -G --max-time 3 "$B/_marca" --data-urlencode "paso=$1" --data-urlencode "desc=$2" >/dev/null; echo "paso $1: $2"; }
# espera N: deja pasar N segundos preguntando al servidor cada segundo (así caducan a tiempo las sesiones HLS).
espera() { for i in $(seq 1 "$1"); do curl -s --max-time 2 "$B/_estado" >/dev/null; sleep 1; done; }
# Abre la app desde cero (proceso nuevo) en Inicio.
abrir() { adb shell am force-stop "$PKG"; sleep 2; adb shell am start -n "$PKG/com.fitotv.MainActivity" >/dev/null; sleep 9; }
ver_canal() { abrir; rail 2; sleep 3; key KEYCODE_DPAD_CENTER; espera 12; }
# Regresa a FitoTV como lo hace el menú de la tele (sin cerrarla).
volver() { adb shell am start -n "$PKG/com.fitotv.MainActivity" >/dev/null; }

# ---------------------------------------------------------------- videos y portadas de prueba (propios)
mkdir -p "$MEDIA/hls"
# Video de prueba tranquilo (degradado azul con «Video de prueba» y la hora), para que en las capturas
# se lea lo que pone la app encima. Si este ffmpeg no lo sabe armar, barras de colores.
video_prueba() { # video_prueba SALIDA SEGUNDOS [formato]
  local font=app/src/main/res/font/jakarta_bold.ttf
  local fondo="gradients=s=640x360:c0=0x0d2d5e:c1=0x1f4fa0:c2=0x2a8f9a:nb_colors=3:x0=0:y0=0:x1=640:y1=360:speed=0.004:rate=25"
  local letras="drawtext=fontfile=$font:text='Video de prueba':fontcolor=white@0.80:fontsize=30:x=(w-text_w)/2:y=(h-text_h)/2-16,drawtext=fontfile=$font:text='%{pts\\:hms}':fontcolor=white@0.55:fontsize=18:x=(w-text_w)/2:y=h/2+22"
  local audio="-f lavfi -i sine=frequency=440:sample_rate=48000 -map 0:v -map 1:a -c:v libx264 -preset ultrafast -pix_fmt yuv420p -g 50 -c:a aac -b:a 96k"
  ffmpeg -hide_banner -loglevel error -y -f lavfi -i "$fondo,$letras" $audio -t "$2" ${3:+-f $3} "$1" \
    || ffmpeg -hide_banner -loglevel error -y -f lavfi -i testsrc2=size=640x360:rate=25 $audio -t "$2" ${3:+-f $3} "$1"
}
video_prueba "$MEDIA/aac.ts" 900 mpegts
ffmpeg -hide_banner -loglevel error -y -i "$MEDIA/aac.ts" -c copy -f segment -segment_time 6 -segment_format mpegts "$MEDIA/hls/seg%03d.ts"
video_prueba "$MEDIA/pista.mkv" 300
colores=("0x3de0be:0x0d2d5e" "0xff9a3d:0x5b1e6e" "0xff4a4a:0x1a0a14" "0x9db2ff:0x1b2a6b")
for i in 0 1 2 3; do
  a=${colores[$i]%%:*}; b=${colores[$i]##*:}
  ffmpeg -y -loglevel error -f lavfi -i "gradients=s=1280x720:c0=$a:c1=$b" -frames:v 1 "$MEDIA/fondo$i.jpg" || ffmpeg -y -loglevel error -f lavfi -i "testsrc2=size=1280x720" -frames:v 1 "$MEDIA/fondo$i.jpg"
  ffmpeg -y -loglevel error -f lavfi -i "gradients=s=400x600:c0=$a:c1=$b" -frames:v 1 "$MEDIA/portada$i.jpg" || ffmpeg -y -loglevel error -f lavfi -i "testsrc2=size=400x600" -frames:v 1 "$MEDIA/portada$i.jpg"
done
ls -la "$MEDIA" | head -20

servidor() { # servidor FORMATO REGISTRO
  pkill -f "xtream_falso.py 8769" 2>/dev/null; sleep 1
  REG="$2"; : > "$REG"
  FALSO_MODO=realista FALSO_MEDIA="$MEDIA" FALSO_PANTALLAS=3 FALSO_CONTAR=1 FALSO_TS_DURACION=900 FALSO_HLS_TTL=30 FALSO_FORMATOS="$1" FALSO_REGISTRO="$REG" \
    nohup python3 .github/scripts/xtream_falso.py 8769 >/dev/null 2>&1 &
  sleep 1
}

entrar_y_lista() { # tele nueva: perfil y la lista de prueba con usuario y contraseña
  adb shell pm clear "$PKG" >/dev/null
  adb logcat -c
  adb shell am start -n "$PKG/com.fitotv.MainActivity" >/dev/null
  sleep 6
  key KEYCODE_DPAD_CENTER; key KEYCODE_DPAD_CENTER; key KEYCODE_DPAD_CENTER
  sleep 1.5
  key KEYCODE_DPAD_CENTER; sleep 1.5
  adb shell input text "Fito"; sleep 0.5
  key KEYCODE_ENTER; sleep 1
  key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_RIGHT; key KEYCODE_DPAD_CENTER
  key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_DOWN
  key KEYCODE_DPAD_CENTER
  sleep 3
  key KEYCODE_DPAD_UP; key KEYCODE_DPAD_CENTER; key KEYCODE_DPAD_DOWN
  type_in "Prueba"
  key KEYCODE_DPAD_DOWN; type_in "http://10.0.2.2:8769"
  key KEYCODE_DPAD_DOWN; type_in "prueba"
  key KEYCODE_DPAD_RIGHT; type_in "1234"
  key KEYCODE_DPAD_DOWN; key KEYCODE_DPAD_CENTER
  if wait_text "Ver mis canales" 90; then note "Lista de prueba agregada"; else note "La lista NO se agregó: $(texts)"; fi
  key KEYCODE_DPAD_CENTER
  sleep 4
}

adb wait-for-device
adb logcat -G 8M >/dev/null 2>&1
adb shell settings put global window_animation_scale 1
adb install -r app/build/outputs/apk/github/debug/app-github-debug.apk >/dev/null

note "FitoTV · fase 1 · conexiones de video con la app actual ($(date -u +%Y-%m-%dT%H:%MZ))"
note "Servidor de prueba: máximo 3 conexiones por cuenta. «conexiones abiertas en el paso» cuenta cada video que se abrió."
note ""

# ================================================================ 1) Canales en TS
note "=== Canales en TS (una conexión por video) ==="
servidor ts "$OUT/fuentes-registro-ts.jsonl"
paso M00 "Entrar y agregar la lista (tele nueva)"
entrar_y_lista
shot F01-inicio
paso M01 "Inicio, sin tocar nada (30 s)"
espera 30
paso M02 "Inicio, moviendo el foco por los cuadros"
key KEYCODE_DPAD_RIGHT; espera 4; key KEYCODE_DPAD_DOWN; espera 4; key KEYCODE_DPAD_RIGHT; espera 6
paso M03n "Ir a TV"
rail 2; espera 3
paso M03 "TV, pasando por 6 canales (3 s en cada uno)"
for i in 1 2 3 4 5 6; do adb shell input keyevent KEYCODE_DPAD_DOWN; espera 3; done
espera 5
shot F03-tv
paso M04 "Recientes"
rail 3; espera 8
paso M05 "Películas, con el foco en las portadas"
rail 4; espera 2; key KEYCODE_DPAD_DOWN; espera 5; key KEYCODE_DPAD_RIGHT; espera 5; key KEYCODE_DPAD_RIGHT; espera 8
shot F05-peliculas
paso M06 "Series, con el foco en las portadas"
rail 5; espera 2; key KEYCODE_DPAD_DOWN; espera 5; key KEYCODE_DPAD_RIGHT; espera 8
shot F06-series
paso M07 "Abrir un canal desde TV y verlo 20 s (app recién abierta)"
ver_canal; espera 8
shot F07-canal
paso M08 "Cambiar de canal 10 veces, una por segundo"
for i in 1 2 3 4 5 6 7 8 9 10; do adb shell input keyevent KEYCODE_DPAD_UP; sleep 0.3; done
espera 15
paso M08r "Cambiar de canal 10 veces de golpe (ráfaga)"
adb shell input keyevent KEYCODE_DPAD_UP KEYCODE_DPAD_UP KEYCODE_DPAD_UP KEYCODE_DPAD_UP KEYCODE_DPAD_UP KEYCODE_DPAD_UP KEYCODE_DPAD_UP KEYCODE_DPAD_UP KEYCODE_DPAD_UP KEYCODE_DPAD_UP
espera 15
shot F08-tras-cambios
paso M09 "Salir del reproductor (Atrás) y quedarse 20 s en TV"
key KEYCODE_BACK; espera 20
shot F09-tv-sin-video
paso M09i "Inicio con canales vistos (cuadro grande), 20 s"
rail 1; espera 20
shot F09-inicio-vistos
note "Inicio con canales vistos: $(texts)"
paso M10 "Abrir una película (ficha y Reproducir) y verla 25 s"
rail 4; espera 2; key KEYCODE_DPAD_DOWN; espera 2; key KEYCODE_DPAD_CENTER; espera 6
shot F10-ficha
key KEYCODE_DPAD_CENTER; espera 25
key KEYCODE_DPAD_CENTER; sleep 1; key KEYCODE_DPAD_CENTER; sleep 2
note "Película antes de Inicio: $(texts)"
paso M10h "Botón Inicio de la tele con la película (20 s)"
key KEYCODE_HOME; espera 20
paso M10v "Volver a FitoTV con la película (15 s)"
volver; espera 15
shot F10-pelicula-al-volver
note "Película al volver: $(texts)"
paso M10b "Salir de la película y quedarse 15 s"
key KEYCODE_BACK; espera 2; key KEYCODE_BACK; espera 15
paso M11a "Ver un canal (proceso nuevo)"
ver_canal
note "Viendo un canal antes de apretar Inicio: $(activas) conexiones"
paso M11 "Botón Inicio de la tele mientras se ve un canal (30 s)"
key KEYCODE_HOME; espera 30
note "30 s después de apretar Inicio: $(activas) conexiones"
paso M11v "Volver a FitoTV (20 s)"
volver; espera 20
shot F11-canal-al-volver
note "Al volver: $(activas) conexiones"
paso M12 "La tele entra en reposo mientras se ve un canal (30 s)"
adb shell input keyevent KEYCODE_SLEEP; espera 30
note "30 s después del reposo: $(activas) conexiones"
paso M12v "La tele despierta (20 s)"
adb shell input keyevent KEYCODE_WAKEUP; sleep 2; volver; espera 18
note "Al despertar: $(activas) conexiones"
paso M13 "La app se cierra de golpe mientras se ve un canal (20 s)"
adb shell am force-stop "$PKG"; espera 20
note "20 s después de cerrarla: $(activas) conexiones"

# Tres teles ya viendo (simuladas desde la compu) y una cuarta intenta abrir un canal.
paso M14a "Otras 3 teles (simuladas) ocupan los lugares"
for s in 9 10 11; do (curl -s -o /dev/null --max-time 110 "$B/live/prueba/1234/$s.ts" &); done
espera 3
note "Otras teles simuladas viendo: $(activas) de 3"
paso M14 "Cuarta tele intenta reproducir con 3 ya ocupadas (30 s)"
ver_canal
shot F14-cuarta-tele
note "Lo que ve la cuarta tele: $(texts)"
espera 18
shot F14b-cuarta-tele-30s
paso M14r "Cuarta tele: «Intentar de nuevo»"
key KEYCODE_DPAD_RIGHT; key KEYCODE_DPAD_CENTER; espera 12
shot F14c-intentar-de-nuevo
note "Tras «Intentar de nuevo»: $(texts)"
paso M15 "Cuarta tele: Volver y navegar por TV (sin reproducir)"
key KEYCODE_BACK; espera 2
for i in 1 2 3; do adb shell input keyevent KEYCODE_DPAD_DOWN; espera 3; done
shot F15-cuarta-navega
espera 30
paso M16 "Terminan las teles simuladas"
espera 3
note "Al terminar las teles simuladas: $(activas)"

# Cuenta llena con esta tele viendo: cambiar de canal no debe dar el aviso (el proveedor tarda en notar que se soltó el anterior).
paso M17a "Otras 2 teles (simuladas) viendo y esta tele viendo un canal (3 de 3)"
for s in 9 10; do (curl -s -o /dev/null --max-time 80 "$B/live/prueba/1234/$s.ts" &); done
espera 2
ver_canal
note "Con esta tele viendo: $(activas) de 3"
paso M17 "Cambiar de canal 3 veces con la cuenta llena (uno cada 5 s)"
for i in 1 2 3; do adb shell input keyevent KEYCODE_DPAD_UP; sleep 2; shot F17-cambio-$i; espera 3; done
espera 4
shot F17-cambio-con-cuenta-llena
note "Tras cambiar con la cuenta llena: $(texts)"
adb shell am force-stop "$PKG"
espera 40

# ================================================================ 2) Canales en HLS
note ""
note "=== Canales en HLS (sesión que caduca 30 s después del último pedido) ==="
servidor m3u8 "$OUT/fuentes-registro-hls.jsonl"
paso H00 "Entrar y agregar la lista (tele nueva)"
entrar_y_lista
paso H01 "Inicio, sin tocar nada (20 s)"
espera 20
paso H03n "Ir a TV"
rail 2; espera 3
paso H03 "TV, pasando por 6 canales (3 s en cada uno)"
for i in 1 2 3 4 5 6; do adb shell input keyevent KEYCODE_DPAD_DOWN; espera 3; done
espera 5
paso H07 "Abrir un canal y verlo 20 s (app recién abierta)"
ver_canal; espera 8
shot H07-canal
paso H08 "Cambiar de canal 10 veces de golpe (ráfaga)"
adb shell input keyevent KEYCODE_DPAD_UP KEYCODE_DPAD_UP KEYCODE_DPAD_UP KEYCODE_DPAD_UP KEYCODE_DPAD_UP KEYCODE_DPAD_UP KEYCODE_DPAD_UP KEYCODE_DPAD_UP KEYCODE_DPAD_UP KEYCODE_DPAD_UP
espera 15
paso H09 "Salir del reproductor y esperar 40 s"
key KEYCODE_BACK; espera 40
paso H11a "Ver un canal (proceso nuevo)"
ver_canal
paso H11 "Botón Inicio de la tele mientras se ve (45 s)"
key KEYCODE_HOME; espera 45
paso H11v "Volver a FitoTV (20 s)"
volver; espera 20
paso H13 "La app se cierra de golpe (45 s)"
adb shell am force-stop "$PKG"; espera 45
paso FIN "fin"

# ================================================================ resumen por paso, desde el registro del servidor
python3 - "$OUT/fuentes-registro-ts.jsonl" "$OUT/fuentes-registro-hls.jsonl" <<'P' | tee -a "$F"
import json, sys
for reg in sys.argv[1:]:
    try:
        ev = [json.loads(l) for l in open(reg)]
    except FileNotFoundError:
        continue
    print(f"\n--- {reg.split('/')[-1]} ---")
    print("paso | qué se hizo | conexiones abiertas | rechazadas | máximo a la vez | abiertas al terminar | primera que se soltó (s después de empezar el paso) | cuánto duraron las que se cerraron (s)")
    pasos, cur = [], None
    for e in ev:
        if e["evento"] == "marca":
            if cur:
                cur["fin"] = e["activas"]
                pasos.append(cur)
            cur = {"id": e["stream"], "desc": e.get("desc", ""), "t": e["t"], "ab": 0, "re": 0, "mx": e["activas"], "fin": None, "dur": [], "suelta": None}
            continue
        if cur is None:
            continue
        if e["evento"] == "abre":
            cur["ab"] += 1
        if e["evento"] == "rechaza":
            cur["re"] += 1
        if e["evento"] in ("cierra", "caduca"):
            if e.get("dur") is not None:
                cur["dur"].append(e["dur"])
            if cur["suelta"] is None:
                cur["suelta"] = round(e["t"] - cur["t"], 1)
        cur["mx"] = max(cur["mx"], e["activas"])
    for p in pasos:
        if p["id"] == "FIN":
            continue
        d = ", ".join(str(x) for x in p["dur"][:12]) + (" …" if len(p["dur"]) > 12 else "")
        print(f'{p["id"]} | {p["desc"]} | {p["ab"]} | {p["re"]} | {p["mx"]} | {p["fin"]} | {"" if p["suelta"] is None else p["suelta"]} | {d}')
P
adb logcat -d | grep -E "FitoConexiones|FitoPlayer|ExoPlayerImplInternal.*rror" | tail -120 > "$OUT/fuentes-logcat.txt"
note "Listo."
