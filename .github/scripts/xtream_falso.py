#!/usr/bin/env python3
"""Proveedor Xtream de mentira con muchísimo contenido, para probar FitoTV con listas enormes.

Uso: python3 xtream_falso.py PUERTO [canales] [peliculas] [series]

Contesta player_api.php (cuenta, categorías, canales, películas, series y temporadas),
get.php (la lista M3U equivalente, con un renglón por episodio) y xmltv.php (guía corta).
Todo se genera al vuelo y se manda por partes para no llenar la memoria de la compu.
"""
import base64
import json
import os
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, parse_qs

PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 8766
LIVE = int(sys.argv[2]) if len(sys.argv) > 2 else 25000
VOD = int(sys.argv[3]) if len(sys.argv) > 3 else 120000
SERIES = int(sys.argv[4]) if len(sys.argv) > 4 else 15000
SEASONS, EPISODES = 3, 8
# Modo "realista": pocos canales con los nombres disfrazados que mandan algunos proveedores
# ("CINE | *HBO* F@MILY SD"), grupos con emojis y videos de verdad para reproducir.
REAL = os.environ.get("FALSO_MODO") == "realista"
MEDIA = os.environ.get("FALSO_MEDIA", "/tmp/sonido")
REAL_LIVE = [
    ("⭐CINE PREMIUM", ["CINE | *HBO* F@MILY SD", "CINE | *HBÖ* 2 HD", "CINE | *C1NEMAX* HD", "CINE | A&E FHD",
                        "CINE | STAR CHANNEL HD", "CINE | TNT SERIES FHD", "CINE | WARNER FHD", "CINE | *HBO* HD"]),
    ("⭐DƏPORTES PE", ["DEPORTES | ESPN 2 HD", "DEPORTES | FOX SPORTS", "DEPORTES | TUDN"]),
    ("✨ COPA LIBERTADORES 2026 ✨", ["COPA | PARTIDO 1", "COPA | PARTIDO 2"]),
]
REAL_VOD = ["🎬 ACCIÓN", "⭐ TERROR ⭐", "ESTRENOS 2026 🔥", "COMEDIA"]
REAL_SER = ["⭐ SERIES NETFLIX", "ANIME 🔥"]
# Modo "presenta" (FALSO_MODO=presenta): canales con nombres y programas inventados, para enseñar
# cómo se ve FitoTV (sin marcas de verdad). Cada canal tiene su logo (img/canalN.png) si existe.
PRESENTA = os.environ.get("FALSO_MODO") == "presenta"
PRES_LIVE = [
    # Nombres revisados contra las guías públicas que usa la app: ninguno coincide con un canal de verdad.
    ("Noticias", ["Altamar Noticias", "Brújula Informa", "Voces del Día"]),
    ("Deportes", ["Arena Deportes", "Cancha Abierta", "Pista Motor", "Ring Total"]),
    ("Infantil", ["Telepeques", "Ajolotitos", "Cuna de Cuentos"]),
    ("Cine", ["Butaca", "Matiné Faro", "Telón"]),
    ("Música", ["Vitrola TV", "Vinilo TV"]),
    ("Novelas", ["Aurora Novelas", "Amorío"]),
    ("Documentales", ["Rumbo Viajero", "Selva Adentro", "Fogón Abierto"]),
]
PRES_PROG = {
    "Noticias": ["Primera Edición", "Noticias al Mediodía", "La Mesa del Día", "Edición Nocturna", "Reporte Especial", "El Clima"],
    "Deportes": ["Previa del Partido", "Futbol en Vivo", "Resumen de la Jornada", "Lucha Estelar", "Motores", "Análisis Deportivo"],
    "Infantil": ["Las Aventuras de Lola", "Ajolotes al Rescate", "Cuentos para Dormir", "Taller de Colores", "Los Exploradores", "Canta Conmigo"],
    "Cine": ["Función de Tarde", "Noche de Estreno", "Clásicos del Cine", "Cine de Aventuras", "Doble Función", "Cine en Familia"],
    "Música": ["Éxitos de Hoy", "En Concierto", "Lo Más Pedido", "Sesión Acústica", "Noche de Baile", "Top Semanal"],
    "Novelas": ["Corazón de Fuego", "La Herencia", "Amores de Barrio", "Destinos Cruzados", "Secretos de Familia", "Volver a Empezar"],
    "Documentales": ["Selvas de México", "Mares Profundos", "Sabores del Sur", "Pueblos Mágicos", "Volcanes", "Grandes Ciudades"],
}
PRES_CANALES = [(g, n) for g, ns in PRES_LIVE for n in ns]
def pres_programa(c, k):
    """Título del programa k (en medias horas o en horas) del canal c (1..N)."""
    g = PRES_CANALES[(c - 1) % len(PRES_CANALES)][0]
    lst = PRES_PROG[g]
    return lst[(k + c) % len(lst)]

if REAL:
    LIVE = sum(len(c[1]) for c in REAL_LIVE)
    VOD = 30 * len(REAL_VOD)
    SERIES = 6 * len(REAL_SER)

LIVE_CATS = ["Noticias", "Deportes", "Infantil", "Cine", "Música", "México", "Documentales", "Novelas"] + [f"Grupo {i}" for i in range(1, 293)]
VOD_CATS = [f"Películas {g}" for g in ["Acción", "Comedia", "Terror", "Drama", "Animadas", "Estrenos 2026"]] + [f"Cine {i}" for i in range(1, 195)]
SER_CATS = [f"Series {g}" for g in ["Paramount", "Acción", "Policiales", "Comedia", "Anime", "Novelas"]] + [f"Series {i}" for i in range(1, 95)]
if PRESENTA:
    LIVE = len(PRES_CANALES)
    LIVE_CATS = [g for g, _ in PRES_LIVE]
if REAL:
    LIVE_CATS = [c[0] for c in REAL_LIVE]
    VOD_CATS = REAL_VOD
    SER_CATS = REAL_SER


# ---------------------------------------------------------------- contar conexiones (FALSO_CONTAR=1)
# Como muchos servidores: cada video abierto ocupa una conexión de la cuenta; al pasar del máximo
# (FALSO_PANTALLAS) contesta 403. Los canales en TS son una conexión que dura todo el video; en HLS
# (FALSO_FORMATOS=m3u8) es una sesión que caduca FALSO_HLS_TTL segundos después del último pedido.
CONTAR = os.environ.get("FALSO_CONTAR") == "1"
FORMATOS = [f for f in os.environ.get("FALSO_FORMATOS", "m3u8,ts").split(",") if f]
HLS_TTL = float(os.environ.get("FALSO_HLS_TTL", "30"))
HLS_SEG = 6.0
REGISTRO = os.environ.get("FALSO_REGISTRO", "")
INICIO = time.time()


def agregada(i, total):
    """Cuándo «subió» el proveedor cada película o serie. Con FALSO_RECIENTES=1 las más nuevas son de esta
    semana (para ver las etiquetas de lo nuevo); si no, todas son de 2023."""
    if os.environ.get("FALSO_RECIENTES") == "1" and i > total - 12:
        return int(INICIO) - (total - i) * 43200
    return 1700000000 + i * 60
LOCK = threading.Lock()
ABIERTAS = {}  # id -> {tipo, stream, desde}
HLS = {}  # stream -> {desde, visto}
SEQ = [0]
# Fase 4: la contraseña que acepta el servidor (vacía: cualquiera). El recorrido la cambia con /_clave
# para probar que la tele usa la nueva cuando Fito la renueva en el portal. Nunca se anota.
CLAVE = [os.environ.get("FALSO_CLAVE", "")]


def clave_ok(path_o_clave, es_ruta=True):
    if not CLAVE[0]:
        return True
    if es_ruta:
        partes = path_o_clave.strip("/").split("/")
        return CLAVE[0] in partes
    return path_o_clave == CLAVE[0]


def maximo():
    return int(os.environ.get("FALSO_PANTALLAS", "2"))


def anotar(evento, tipo, stream, **extra):
    """Una línea por evento (sin usuarios ni contraseñas): para medir cuánto tarda cada conexión en soltarse."""
    if not REGISTRO:
        return
    d = {"t": round(time.time(), 2), "evento": evento, "tipo": tipo, "stream": stream, "activas": len(ABIERTAS) + len(HLS)}
    d.update(extra)
    with open(REGISTRO, "a") as f:
        f.write(json.dumps(d) + "\n")


def limpiar_hls(now=None):
    now = now or time.time()
    for k, v in list(HLS.items()):
        if now - v["visto"] > HLS_TTL:
            del HLS[k]
            anotar("caduca", "hls", k, dur=round(now - v["desde"], 1))


def activas():
    with LOCK:
        limpiar_hls()
        return len(ABIERTAS) + len(HLS)


def cats(names):
    return "[" + ",".join(f'{{"category_id":"{i + 1}","category_name":"{n}","parent_id":0}}' for i, n in enumerate(names)) + "]"


class H(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.0"

    def log_message(self, *a):
        pass

    def start(self, ctype="application/json"):
        self.send_response(200)
        self.send_header("Content-Type", ctype)
        self.end_headers()

    def chunks(self, gen):
        buf = []
        size = 0
        for part in gen:
            buf.append(part)
            size += len(part)
            if size > 256 * 1024:
                self.wfile.write("".join(buf).encode())
                buf, size = [], 0
        if buf:
            self.wfile.write("".join(buf).encode())

    def do_GET(self):
        u = urlparse(self.path)
        q = {k: v[0] for k, v in parse_qs(u.query).items()}
        host = self.headers.get("Host", f"10.0.2.2:{PORT}")
        base = f"http://{host}"
        if u.path.endswith("/player_api.php") and not clave_ok(q.get("password", ""), es_ruta=False):
            # Contraseña vieja o equivocada: como los servidores de verdad, auth 0 y nada más.
            self.start()
            self.wfile.write(b'{"user_info":{"auth":0}}')
        elif u.path.endswith("/player_api.php"):
            a = q.get("action")
            if a is None:
                self.start()
                exp = int(time.time()) + 90 * 86400
                formatos = ",".join(f'"{f}"' for f in FORMATOS)
                self.wfile.write(('{"user_info":{"username":"prueba","auth":1,"status":"Active","exp_date":"%d",'
                                  '"max_connections":"%s","active_cons":"%d","is_trial":"0","allowed_output_formats":[%s]},"server_info":{"url":"falso","port":"%d"}}'
                                  % (exp, os.environ.get("FALSO_PANTALLAS", "2"), activas() if CONTAR else 0, formatos, PORT)).encode())
            elif a == "get_live_categories":
                self.start(); self.wfile.write(cats(LIVE_CATS).encode())
            elif a == "get_vod_categories":
                self.start(); self.wfile.write(cats(VOD_CATS).encode())
            elif a == "get_series_categories":
                self.start(); self.wfile.write(cats(SER_CATS).encode())
            elif a == "get_live_streams":
                self.start()
                self.chunks(self.live_items(base))
            elif a == "get_vod_streams":
                self.start()
                self.chunks(self.vod_items(base))
            elif a == "get_series":
                self.start()
                self.chunks(self.series_items(base))
            elif a == "get_vod_info":
                vid = int(q.get("vod_id", "100001"))
                n = vid % 4
                self.start()
                self.wfile.write(('{"info":{"movie_image":"%s/img/portada%d.jpg","backdrop_path":["%s/img/fondo%d.jpg"],'
                                  '"plot":"Un chef pierde la receta de su vida en plena Guelaguetza y tiene una noche para recuperarla.",'
                                  '"releasedate":"2026-02-14","duration":"00:06:00","duration_secs":360,"genre":"Comedia, Drama","rating":"7.4",'
                                  '"youtube_trailer":"%s"},'
                                  '"movie_data":{"stream_id":%d}}' % (base, n, base, n, "dQw4w9WgXcQ" if vid % 2 == 0 and not os.environ.get("FALSO_SIN_TRAILER") else "", vid)).encode())
            elif a == "get_series_info":
                sid = int(q.get("series_id", "1"))
                self.start()
                eps = []
                for s in range(1, SEASONS + 1):
                    items = ",".join(
                        f'{{"id":"{sid * 100 + s * 10 + e}","episode_num":{e},"title":"Serie {sid} S{s:02d} E{e:02d} - Capítulo {e}",'
                        f'"container_extension":"{"mkv" if REAL else "mp4"}","info":{{"duration":"00:42:00","plot":"Después de la tormenta, Clara encuentra algo bajo el muelle que cambia lo que sabía de la casa."}}}}'
                        for e in range(1, EPISODES + 1))
                    eps.append(f'"{s}":[{items}]')
                seasons = ",".join(f'{{"season_number":{s},"name":"Season {s}"}}' for s in range(1, SEASONS + 1))
                self.wfile.write(('{"info":{"name":"Serie %d","plot":"Una serie de prueba con %d temporadas.","releaseDate":"2021-03-01",'
                                  '"backdrop_path":["%s/img/fondo%d.jpg"],"genre":"Policiaca","rating":"8.1"},'
                                  '"seasons":[%s],"episodes":{%s}}' % (sid, SEASONS, base, sid % 4, seasons, ",".join(eps))).encode())
            elif a == "get_short_epg":
                sid = int(q.get("stream_id", "1"))
                now = int(time.time())
                base_t = now - now % 1800
                items = []
                for k in range(6):
                    t0 = base_t + (k - 1) * 1800
                    nombre_p = pres_programa(sid, (t0 // 1800)) if PRESENTA else f"Programa {k + 1} del canal {sid}"
                    title = base64.b64encode(nombre_p.encode()).decode()
                    desc = base64.b64encode("Guía de prueba".encode()).decode()
                    items.append(f'{{"title":"{title}","description":"{desc}","start_timestamp":"{t0}","stop_timestamp":"{t0 + 1800}"}}')
                self.start()
                self.wfile.write(('{"epg_listings":[' + ",".join(items) + "]}").encode())
            else:
                self.start(); self.wfile.write(b"[]")
        elif u.path.endswith("/get.php") or u.path.endswith(".m3u"):
            self.start("audio/x-mpegurl")
            self.chunks(self.m3u(base, q.get("username", "u"), q.get("password", "p")))
        elif u.path.endswith("/xmltv.php"):
            self.start("application/xml")
            now = time.gmtime()
            day = time.strftime("%Y%m%d", now)
            parts = ['<?xml version="1.0" encoding="UTF-8"?><tv>']
            # Con FALSO_EVENTOS=1 algunos programas son eventos (partido, concierto, pelea) para ver la fila de eventos.
            eventos = {}
            if os.environ.get("FALSO_EVENTOS") == "1":
                for c, dh, t in [(5, 0, "Final Liga MX: Águilas vs Tigres"), (8, 2, "Concierto de Navidad"), (12, 5, "Box: pelea por el campeonato")]:
                    if now.tm_hour + dh < 24:
                        eventos[(c, now.tm_hour + dh)] = t
            for c in range(1, 200):
                for h in range(24):
                    titulo = eventos.get((c, h), pres_programa(c, h) if PRESENTA else f"Programa {h} del canal {c}")
                    parts.append(f'<programme start="{day}{h:02d}0000 +0000" stop="{day}{h:02d}5900 +0000" channel="canal{c}">'
                                 f'<title>{titulo}</title><desc>Descripción</desc></programme>')
            if os.environ.get("FALSO_EVENTOS") == "1":
                manana = time.strftime("%Y%m%d", time.gmtime(time.time() + 86400))
                parts.append(f'<programme start="{manana}180000 +0000" stop="{manana}200000 +0000" channel="canal3">'
                             f'<title>Fórmula 1: Gran Premio de prueba</title><desc>Carrera</desc></programme>')
            parts.append("</tv>")
            self.wfile.write("".join(parts).encode())
        elif u.path.startswith("/img/"):
            # Portadas y fotos horizontales de prueba (las arma el recorrido con ffmpeg).
            f = os.path.join(MEDIA, os.path.basename(u.path))
            if not os.path.exists(f):
                self.send_response(404)
                self.end_headers()
                return
            data = open(f, "rb").read()
            self.send_response(200)
            self.send_header("Content-Type", "image/png" if f.endswith(".png") else "image/jpeg")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)
        elif u.path == "/_marca":
            # El recorrido marca dónde empieza cada paso; así cada conexión queda ligada al paso que la abrió.
            with LOCK:
                limpiar_hls()
                anotar("marca", "-", q.get("paso", ""), desc=q.get("desc", ""))
            self.start()
            self.wfile.write(b"{}")
        elif u.path == "/_clave":
            # Solo el recorrido: desde ahora el servidor acepta otra contraseña.
            CLAVE[0] = q.get("nueva", "")
            anotar("clave", "-", "-")
            self.start()
            self.wfile.write(b"{}")
        elif u.path == "/_estado":
            # Para el recorrido: cuántas conexiones hay abiertas ahora (desde la compu, no desde la tele).
            with LOCK:
                limpiar_hls()
                d = {"activas": len(ABIERTAS) + len(HLS), "max": maximo(),
                     "abiertas": [dict(id=k, **v) for k, v in ABIERTAS.items()], "hls": [dict(stream=k, **v) for k, v in HLS.items()]}
            self.start()
            self.wfile.write(json.dumps(d).encode())
        elif CONTAR and u.path.startswith("/hls/"):
            self.hls_segmento(u.path)
        elif CONTAR and u.path.endswith(".m3u8"):
            self.hls_lista(u.path)
        elif (u.path.startswith(("/live/", "/movie/", "/series/")) or (REAL and u.path.count("/") == 3)) and not clave_ok(u.path):
            anotar("rechaza-clave", "-", os.path.basename(u.path).split(".")[0])
            self.send_response(401)
            self.end_headers()
        elif u.path.startswith(("/live/", "/movie/", "/series/")) or (REAL and u.path.count("/") == 3):
            if CONTAR:
                self.media_contada(u.path)
            else:
                self.media(u.path)
        else:
            self.send_response(404)
            self.end_headers()

    def media(self, path):
        """Videos de prueba: los canales tocan un .ts y las películas y episodios un .mkv con dos idiomas y subtítulos."""
        name = "pista.mkv" if path.startswith(("/movie/", "/series/")) else "aac.ts"
        if PRESENTA and name == "aac.ts":
            # Cada grupo con su propio video (vivo_Deportes.ts, vivo_Música.ts…), para que al cambiar se note.
            try:
                n = int(os.path.basename(path).split(".")[0])
                g = PRES_CANALES[(n - 1) % len(PRES_CANALES)][0]
                if os.path.exists(os.path.join(MEDIA, f"vivo_{g}.ts")):
                    name = f"vivo_{g}.ts"
            except ValueError:
                pass
        f = os.path.join(MEDIA, name)
        # Un recorrido puede «romper» los canales en vivo un rato (para probar qué pasa cuando no abren).
        roto = name == "aac.ts" and os.path.exists(os.path.join(MEDIA, "canales-rotos"))
        if roto or not os.path.exists(f):
            self.send_response(404)
            self.end_headers()
            return
        size = os.path.getsize(f)
        start, end = 0, size - 1
        rng = self.headers.get("Range")
        if rng and rng.startswith("bytes="):
            a, _, b = rng[6:].partition("-")
            start = int(a) if a else 0
            end = int(b) if b else size - 1
            self.send_response(206)
            self.send_header("Content-Range", f"bytes {start}-{end}/{size}")
        else:
            self.send_response(200)
        self.send_header("Content-Type", "video/x-matroska" if name.endswith(".mkv") else "video/mp2t")
        self.send_header("Content-Length", str(end - start + 1))
        self.send_header("Accept-Ranges", "bytes")
        self.end_headers()
        try:
            with open(f, "rb") as fh:
                fh.seek(start)
                left = end - start + 1
                while left > 0:
                    chunk = fh.read(min(65536, left))
                    if not chunk:
                        break
                    self.wfile.write(chunk)
                    left -= len(chunk)
        except (BrokenPipeError, ConnectionResetError):
            pass

    def rechazar(self, tipo, stream):
        anotar("rechaza", tipo, stream)
        body = b"max connections reached"
        self.send_response(403)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def media_contada(self, path):
        """Igual que media(), pero cuenta la conexión mientras está abierta. Los canales en vivo van al ritmo real."""
        vivo = not path.startswith(("/movie/", "/series/"))
        tipo = "vivo-ts" if vivo else "pelicula"
        stream = os.path.basename(path).split(".")[0]
        with LOCK:
            limpiar_hls()
            if len(ABIERTAS) + len(HLS) >= maximo():
                lleno = True
            else:
                lleno = False
                SEQ[0] += 1
                cid = SEQ[0]
                ABIERTAS[cid] = {"tipo": tipo, "stream": stream, "desde": round(time.time(), 2)}
                anotar("abre", tipo, stream, id=cid)
        if lleno:
            self.rechazar(tipo, stream)
            return
        try:
            if vivo:
                self.vivo_al_ritmo()
            else:
                self.media(path)
        finally:
            with LOCK:
                v = ABIERTAS.pop(cid, None)
                anotar("cierra", tipo, stream, id=cid, dur=round(time.time() - v["desde"], 1) if v else None)

    def vivo_al_ritmo(self):
        """Un canal en vivo: el TS largo al ritmo real, sin fin (vuelve a empezar), hasta que la tele corta."""
        f = os.path.join(MEDIA, "aac.ts")
        size = os.path.getsize(f)
        dur = float(os.environ.get("FALSO_TS_DURACION", "900"))
        bps = size / dur
        self.send_response(200)
        self.send_header("Content-Type", "video/mp2t")
        self.end_headers()
        t0 = time.time()
        sent = 0
        rafaga = bps * 3  # como los servidores de verdad: unos segundos de golpe y luego al ritmo
        try:
            with open(f, "rb") as fh:
                while True:
                    chunk = fh.read(65536)
                    if not chunk:
                        fh.seek(0)
                        continue
                    self.wfile.write(chunk)
                    sent += len(chunk)
                    adelanto = (sent - rafaga) / bps - (time.time() - t0)
                    if adelanto > 0:
                        time.sleep(adelanto)
        except (BrokenPipeError, ConnectionResetError, OSError):
            pass

    def hls_lista(self, path):
        """Lista HLS en vivo: una ventana de 5 pedazos que avanza con el reloj. La sesión es por canal."""
        stream = os.path.basename(path).split(".")[0]
        now = time.time()
        with LOCK:
            limpiar_hls(now)
            ses = HLS.get(stream)
            if ses is None:
                if len(ABIERTAS) + len(HLS) >= maximo():
                    lleno = True
                else:
                    lleno = False
                    HLS[stream] = {"desde": round(now, 2), "visto": now}
                    anotar("abre", "hls", stream)
            else:
                lleno = False
                ses["visto"] = now
        if lleno:
            self.rechazar("hls", stream)
            return
        idx = int((now - INICIO) / HLS_SEG)
        primero = max(0, idx - 4)
        lines = ["#EXTM3U", "#EXT-X-VERSION:3", f"#EXT-X-TARGETDURATION:{int(HLS_SEG)}", f"#EXT-X-MEDIA-SEQUENCE:{primero}"]
        for n in range(primero, idx + 1):
            lines += [f"#EXTINF:{HLS_SEG:.1f},", f"/hls/{stream}/{n}.ts"]
        body = ("\n".join(lines) + "\n").encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/vnd.apple.mpegurl")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def hls_segmento(self, path):
        parts = path.strip("/").split("/")
        stream, n = parts[1], int(parts[2].split(".")[0])
        with LOCK:
            if stream in HLS:
                HLS[stream]["visto"] = time.time()
        segs = sorted(x for x in os.listdir(os.path.join(MEDIA, "hls")) if x.endswith(".ts"))
        f = os.path.join(MEDIA, "hls", segs[n % len(segs)])
        data = open(f, "rb").read()
        self.send_response(200)
        self.send_header("Content-Type", "video/mp2t")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        try:
            self.wfile.write(data)
        except (BrokenPipeError, ConnectionResetError):
            pass

    def live_items(self, base=""):
        if REAL:
            yield "["
            i = 0
            for ci, (cat, names) in enumerate(REAL_LIVE):
                for n in names:
                    i += 1
                    sep = "," if i > 1 else ""
                    yield (f'{sep}{{"num":{i},"name":"{n}","stream_type":"live","stream_id":{i},"stream_icon":"",'
                           f'"epg_channel_id":"","added":"1700000000","category_id":"{ci + 1}","tv_archive":0}}')
            yield "]"
            return
        # FALSO_PARTIDOS: los canales 2 a 4 son «de evento» como los de Agenda Sports (sin guía, el partido en el nombre).
        eventos = {}
        if os.environ.get("FALSO_PARTIDOS"):
            from datetime import datetime, timedelta
            ahora = datetime.now()
            eventos = {
                2: f"5: {ahora - timedelta(minutes=40):%H:%M} | Chelsea vs Liverpool",
                3: f"6: {ahora + timedelta(minutes=90):%H:%M} | Racing vs Deportivo",
                4: "Liga MX | 19:00 | América vs Chivas",
            }
        yield "["
        for i in range(1, LIVE + 1):
            cat = (i % len(LIVE_CATS)) + 1
            sep = "," if i > 1 else ""
            logo = f"{base}/img/logo{i % 3}.png" if os.environ.get("FALSO_LOGOS") and i % 4 else ""
            nombre = eventos.get(i, f"Canal {i} HD")
            if PRESENTA:
                g, nombre = PRES_CANALES[i - 1]
                cat = LIVE_CATS.index(g) + 1
                logo = f"{base}/img/canal{i}.png" if os.path.exists(os.path.join(MEDIA, f"canal{i}.png")) else ""
            guia = "" if i in eventos else f"canal{i}"
            yield (f'{sep}{{"num":{i},"name":"{nombre}","stream_type":"live","stream_id":{i},"stream_icon":"{logo}",'
                   f'"epg_channel_id":"{guia}","added":"1700000000","category_id":"{cat}","tv_archive":0}}')
        yield "]"

    def vod_items(self, base=""):
        yield "["
        for i in range(1, VOD + 1):
            cat = (i % len(VOD_CATS)) + 1
            sep = "," if i > 1 else ""
            icon = f"{base}/img/portada{(100000 + i) % 4}.jpg" if REAL else ""
            yield (f'{sep}{{"num":{i},"name":"Película número {i} ({1990 + i % 36})","stream_type":"movie","stream_id":{100000 + i},'
                   f'"stream_icon":"{icon}","rating":"7.1","added":"{agregada(i, VOD)}","category_id":"{cat}","container_extension":"{"mkv" if REAL else "mp4"}"}}')
        yield "]"

    def series_items(self, base=""):
        yield "["
        for i in range(1, SERIES + 1):
            cat = (i % len(SER_CATS)) + 1
            sep = "," if i > 1 else ""
            cover = f"{base}/img/portada{i % 4}.jpg" if REAL else ""
            yield (f'{sep}{{"num":{i},"name":"Serie {i}","series_id":{i},"cover":"{cover}","plot":"Trama","category_id":"{cat}",'
                   f'"last_modified":"{agregada(i, SERIES)}"}}')
        yield "]"

    def m3u(self, base, user="u", pw="p"):
        yield "#EXTM3U\n"
        if REAL:
            # Los mismos canales que en player_api, con la dirección que arma la app (para la guía preparada).
            i = 0
            for cat, names in REAL_LIVE:
                for n in names:
                    i += 1
                    yield f'#EXTINF:-1 tvg-id="" group-title="{cat}",{n}\n{base}/live/{user}/{pw}/{i}.ts\n'
            return
        for i in range(1, LIVE + 1):
            g = LIVE_CATS[i % len(LIVE_CATS)]
            if PRESENTA:
                g, n = PRES_CANALES[i - 1]
                logo = f' tvg-logo="{base}/img/canal{i}.png"' if os.path.exists(os.path.join(MEDIA, f"canal{i}.png")) else ""
                yield f'#EXTINF:-1 tvg-id="canal{i}" tvg-name="{n}"{logo} group-title="{g}",{n}\n{base}/live/{user}/{pw}/{i}.ts\n'
                continue
            yield f'#EXTINF:-1 tvg-id="canal{i}" tvg-name="Canal {i} HD" group-title="{g}",Canal {i} HD\n{base}/u/p/{i}.ts\n'
        for i in range(1, VOD + 1):
            g = VOD_CATS[i % len(VOD_CATS)]
            yield f'#EXTINF:-1 group-title="{g}",Película número {i}\n{base}/movie/u/p/{100000 + i}.mp4\n'
        for i in range(1, SERIES + 1):
            g = SER_CATS[i % len(SER_CATS)]
            for s in range(1, SEASONS + 1):
                for e in range(1, EPISODES + 1):
                    yield f'#EXTINF:-1 group-title="{g}",Serie {i} S{s:02d} E{e:02d}\n{base}/series/u/p/{i * 100 + s * 10 + e}.mp4\n'


if __name__ == "__main__":
    ThreadingHTTPServer(("0.0.0.0", PORT), H).serve_forever()
