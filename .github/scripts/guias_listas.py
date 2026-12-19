#!/usr/bin/env python3
"""
Guías listas, lista por lista.

Cada tele bajaba todas las guías completas (unos 150 MB de texto) y las revisaba canal por canal:
en un Fire Stick se quedaba a medias. Aquí, en GitHub, se revisan TODAS las guías de TODOS los
países para cada lista de Fito (las del secreto GUIA_LISTAS, una dirección por renglón) y se deja un
archivo chiquito por lista con:
  - la programación de cada canal (de una hora atrás a 36 horas adelante), y
  - sus otras señales en las demás guías (para "Corregir guía"), de todos los países.

La tele busca su archivo por el código de su lista (sha256 de la dirección) y, si no lo hay,
arma la guía ella misma como antes.

Además, la guía de la Fuente para el Roku: el Roku le manda al portal la lista de canales de su Fuente
(solo números, grupos, ids de guía y nombres) y aquí se le pide al portal (/guias/fuentes.json). Se
empareja con las mismas guías públicas, se le aplica lo de «Corregir guía» y se deja en
fuente-<código>/g<grupo>.json, un archivo por grupo: el Roku baja solo el del grupo que estás viendo.
Aquí nunca se entra al proveedor.

Las reglas para reconocer cada canal son las mismas de la app (EpgNames.kt / Epg.kt).

Uso: guias_listas.py <carpeta de salida>
"""
import calendar
import gzip
import hashlib
import io
import json
import os
import re
import sys
import time
import unicodedata
import urllib.parse
import urllib.request
from collections import defaultdict

from lxml import etree

OUT = sys.argv[1] if len(sys.argv) > 1 else "salida"
CACHE = os.environ.get("GUIA_CACHE", "/tmp/guias-cache")
HOME = "mx"
NOW = time.time()
FROM = NOW - 3600
TO = NOW + 36 * 3600
UA = "FitoTV/1.0 (Linux; Android TV)"

SHARE = "https://epgshare01.online/epgshare01"
FITO_GUIDE = "https://raw.githubusercontent.com/AdolfoMendozaM/fitotv/guia/fitotv.xml.gz"
PUBLIC_GUIDE = "https://raw.githubusercontent.com/acidjesuz/EPGTalk/master/Latino_guide.xml.gz"
US_GUIDE = "https://raw.githubusercontent.com/acidjesuz/EPGTalk/master/US_guide.xml.gz"
COUNTRY_GUIDES = [
    ("mx", "MX1"), ("ar", "AR1"), ("cl", "CL1"), ("co", "CO1"), ("pe", "PE1"), ("ec", "EC1"),
    ("es", "ES1"), ("uy", "UY1"), ("cr", "CR1"), ("pa", "PA1"), ("do", "DO1"), ("sv", "SV1"),
    # Venezuela (Fito, 14 dic 2026: para «Señal de Venezuela» en «Corregir guía»).
    ("ve", "VE1"),
    # Aquí (no en la tele) también se revisan Brasil y Países Bajos: las listas traen Premiere, Sportv y ESPN NL.
    ("br", "BR1"), ("nl", "NL1"),
]

# ---------------------------------------------------------------- nombres (como en EpgNames.kt)

def fold(s):
    low = s.lower()
    if all(ord(c) < 128 for c in low):
        return low
    return "".join(c for c in unicodedata.normalize("NFD", low) if unicodedata.category(c) != "Mn")

DECOR = re.compile("[*★☆✦✧✪✯✰⭐🌟✨⚡🔥❤♥•●◆◇■□▪▫►▶◀◄➤➜→⇒✓✔✅🔴🟢🟡🔵⚽🏀🎬🎥📺🍿🎞🎦]+")
SPACES2 = re.compile(r"\s{2,}")
ODD = {"Ö": "O", "Ő": "O", "ö": "o", "ő": "o", "Ə": "E", "Ǝ": "E", "ə": "e", "ǝ": "e",
       "Ä": "A", "ä": "a", "Ë": "E", "ë": "e", "Ï": "I", "ï": "i"}

def deobfuscate(s):
    src = DECOR.sub(" ", s)
    out = []
    for i, c in enumerate(src):
        prev = src[i - 1] if i > 0 else " "
        nxt = src[i + 1] if i + 1 < len(src) else " "
        between = prev.isalpha() and nxt.isalpha()
        lower = prev.islower() and nxt.islower()
        if between and c == "@":
            c = "a" if lower else "A"
        elif between and c == "$":
            c = "s" if lower else "S"
        elif between and c == "0":
            c = "o" if lower else "O"
        elif between and c == "1":
            c = "i" if lower else "I"
        else:
            c = ODD.get(c, c)
        out.append(c)
    return SPACES2.sub(" ", "".join(out)).strip()

NOISE = {"hd", "fhd", "uhd", "sd", "4k", "8k", "hevc", "h265", "h264", "fullhd", "1080p", "720p", "1080", "720", "480p",
         "channel", "canal", "latino", "latin", "latinoamerica", "latam", "lat", "la", "mexico", "mx", "en",
         "east", "west", "este", "oeste", "feed", "central", "panregional", "tv", "network", "senal"}
QUALITY = {"hd", "fhd", "uhd", "sd", "4k", "8k", "hevc", "fullhd"}
SPLIT = re.compile(r"[^a-z0-9+]+")

def has_letter(words):
    return any(any(ch.isalpha() for ch in w) for w in words)

_key = {}
def key(name):
    if name in _key:
        return _key[name]
    words = [w for w in SPLIT.split(fold(deobfuscate(name)).replace("&", "")) if w]
    kept = [w for w in words if w not in NOISE]
    if not has_letter(kept):
        kept = [w for w in words if w not in QUALITY]
    r = " ".join(kept) if has_letter(kept) else ""
    _key[name] = r
    return r

COUNTRIES = {
    "mx": "mx", "mex": "mx", "mexico": "mx", "pe": "pe", "peru": "pe", "cl": "cl", "chile": "cl",
    "ar": "ar", "arg": "ar", "argentina": "ar", "co": "co", "col": "co", "colombia": "co",
    "ec": "ec", "ecuador": "ec", "ve": "ve", "venezuela": "ve", "us": "us", "usa": "us", "eeuu": "us",
    "es": "es", "esp": "es", "espana": "es", "uy": "uy", "uruguay": "uy", "py": "py", "paraguay": "py",
    "bo": "bo", "bolivia": "bo", "cr": "cr", "gt": "gt", "guatemala": "gt", "hn": "hn", "honduras": "hn",
    "sv": "sv", "pa": "pa", "panama": "pa", "do": "do", "rd": "do", "dominicana": "do", "pr": "pr",
    "ni": "ni", "nicaragua": "ni",
}
COUNTRY_CODES = set(COUNTRIES.values())
CNAMES = "mexico|peru|chile|argentina|colombia|ecuador|venezuela|espana|bolivia|uruguay|paraguay|guatemala|honduras|el salvador|nicaragua|costa rica|panama|puerto rico|republica dominicana|cuba|estados unidos"
PHRASES = [
    re.compile(r"\b(latin america|america latina|latinoamerica|latam)( (north|south|pacific|andes|atlantic|central|mexico|panregional|norte|sur|pacifico))*\b"),
    re.compile(r"\bpan ?regional\b"),
    re.compile(r"\bde (" + CNAMES + r")\b"),
    re.compile(r"\b(" + CNAMES + r")$"),
]
BRACKETS = re.compile(r"[(\[][^)\]]*[)\]]")
SYMBOLS = re.compile(r"[^a-z0-9+ ]+")
SPACES = re.compile(r"\s+")
TIMESHIFT = re.compile(r"\s*\+\s*\d\b")
NOISE2 = NOISE | set(COUNTRIES) | {"backup", "alt", "op", "opcion", "opc", "vip", "lq", "hq", "fhd50", "50fps", "60fps",
                                  "uhd4k", "hdr", "dolby", "live", "envivo", "vivo", "nacional"}
ARTICLES = {"el", "la", "los", "las", "de", "del", "the"}
ALIASES = {
    "warner": "warner tv", "warner tv": "warner", "warner bros": "warner", "warnerbros": "warner",
    "wb": "warner", "wbtv": "warner", "fox": "star", "fox premium": "star premium",
    "telemundo 51": "telemundo miami", "wscv": "telemundo miami", "telemundo51": "telemundo miami",
    "telemundo 51 miami": "telemundo miami",
    "universal": "universal tv", "universal tv": "universal", "national geographic": "nat geo",
    "nat geo": "national geographic", "natgeo": "nat geo", "history 2": "h2", "h2": "history 2",
    "azteca 13": "azteca uno", "azteca uno": "azteca 13", "forotv": "foro", "foro": "forotv",
    "chilevision": "chv", "chv": "chilevision", "discovery": "discovery channel", "discovery channel": "discovery",
    "cnn espanol": "cnn en espanol", "cnn en espanol": "cnn espanol", "investigation discovery": "id",
    "nu9ve": "canal 9", "e": "e entertainment",
    # (nombres de la Fuente que las guías escriben de otra forma)
    "telehit plus": "telehit musica plus", "bein sports espanol": "bein sport espanol",
    "bein sports n": "bein sport espanol", "bein espanol": "bein sport espanol",
    "discovery h h": "discovery home health", "discovery velocity": "discovery turbo",
    "az clic": "clic", "azteca clic": "clic", "starz action": "starz encore action",
    "m+ originales": "originales por m+",
}

_key2 = {}
def key2(name):
    if name in _key2:
        return _key2[name]
    n = fold(deobfuscate(name)).replace("&", " ")
    n = SPACES.sub(" ", SYMBOLS.sub(" ", BRACKETS.sub(" ", n))).strip()
    for rx in PHRASES:
        n = rx.sub(" ", n).strip()
    n = SPACES.sub(" ", TIMESHIFT.sub(" ", n)).strip()
    words = [w for w in SPLIT.split(n) if w]
    kept = [w for w in words if w not in NOISE2]
    if not has_letter(kept):
        kept = [w for w in words if w not in QUALITY and w not in COUNTRIES]
    if not has_letter(kept):
        kept = [w for w in words if w not in QUALITY]
    r = " ".join(kept) if has_letter(kept) else ""
    _key2[name] = r
    return r

def no_article(k):
    w = k.split(" ")
    while len(w) > 1 and w[0] in ARTICLES:
        w = w[1:]
    return " ".join(w)

_var = {}
def variants(name):
    if name in _var:
        return _var[name]
    out = []
    k1 = key(name)
    if k1:
        out.append((k1, 0))
    k2 = key2(name)
    if k2:
        if k2 != k1:
            out.append((k2, 0))
        out.append((k2.replace(" ", ""), 1))
        na = no_article(k2)
        if na != k2:
            out.append((na, 2))
        # sin «de», «la»… en medio («Canal 4 Guadalajara» = «Canal 4 de Guadalajara»)
        sa = " ".join(w for w in k2.split(" ") if w not in ARTICLES)
        if sa and sa != k2 and sa != na and has_letter(sa.split(" ")):
            out.append((sa, 2))
        if k2 in ALIASES:
            out.append((ALIASES[k2], 3))
    seen, res = set(), []
    for k, l in out:
        if k not in seen:
            seen.add(k)
            res.append((k, l))
    _var[name] = res
    return res

def norm_id(i):
    return "".join(c for c in fold(i.split("@", 1)[0]) if c.isalnum())

ID_COUNTRY = re.compile(r"\.([a-z]{2})(?:@|$)")
COUNTRY_WORDS = [
    ("republicadominicana", "do"), ("costarica", "cr"), ("elsalvador", "sv"), ("puertorico", "pr"),
    ("estadosunidos", "us"), ("mexico", "mx"), ("peru", "pe"), ("chile", "cl"), ("argentina", "ar"),
    ("colombia", "co"), ("ecuador", "ec"), ("venezuela", "ve"), ("espana", "es"), ("uruguay", "uy"),
    ("paraguay", "py"), ("bolivia", "bo"), ("guatemala", "gt"), ("honduras", "hn"), ("nicaragua", "ni"),
    ("panama", "pa"), ("brasil", "br"),
    ("panregional", "latam"), ("latam", "latam"), ("latinoamerica", "latam"), ("sur", "latam"), ("south", "latam"),
]

_cid = {}
def country_of_id(i):
    if i in _cid:
        return _cid[i]
    low = fold(i)
    after = "".join(c for c in (low.split("@", 1)[1] if "@" in low else "") if c.isalpha())
    r = None
    for w, c in COUNTRY_WORDS:
        if w == after:
            r = c
            break
    if r is None:
        m = ID_COUNTRY.search(i.lower())
        if m:
            r = m.group(1)
    if r is None:
        head = "".join(c for c in low.split("@", 1)[0] if c.isalpha())
        for w, c in COUNTRY_WORDS:
            if c != "latam" and len(head) > len(w) + 2 and head.endswith(w):
                r = c
                break
    _cid[i] = r
    return r

LEAD_TAG = re.compile(r"^\s*([A-Za-z]{2,6})\s*[|:│┃»\-]+")
LETTERS = re.compile(r"[^\W\d_]+")

def pais_en_nombre(name):
    """El país que el nombre dice en cualquier lugar («TUDN USA HD» → us): las palabras largas como vienen y
    las de 2–3 letras solo en mayúsculas («USA», «MX»)."""
    for w in LETTERS.findall(name or ""):
        f = fold(w)
        c = COUNTRIES.get(f)
        if c and (len(f) > 3 or (w == w.upper() and len(w) >= 2) or f == "usa"):
            return c
    return None

def country_of(tvg_id, name, group):
    # (lo que dice el nombre le gana al id del proveedor: a TUDN USA le ponía el id de TUDN México)
    c = pais_en_nombre(name)
    if c:
        return c
    c = country_of_id(tvg_id)
    if c in COUNTRY_CODES:
        return c
    m = LEAD_TAG.search(name)
    if m and fold(m.group(1)) in COUNTRIES:
        return COUNTRIES[fold(m.group(1))]
    for w in LETTERS.findall(group):
        f = fold(w)
        c = COUNTRIES.get(f)
        if c and (len(f) > 2 or w == w.upper()):
            return c
    return None

# ---------------------------------------------------------------- listas M3U (como M3uParser.kt)

ATTR = re.compile(r'([A-Za-z0-9_-]+)\s*=\s*"([^"]*)"')
MOVIE_EXT = (".mp4", ".mkv", ".avi", ".mov", ".m4v", ".wmv", ".webm")

def display_name(line):
    q = False
    for i, ch in enumerate(line):
        if ch == '"':
            q = not q
        elif ch == "," and not q:
            return line[i + 1:].strip() or None
    return None

def is_live(url, group, ttype):
    t = ttype.strip().lower()
    if t in ("movie", "movies", "vod", "film", "series", "serie", "tvshow", "show"):
        return False
    if t in ("live", "tv"):
        return True
    path = url.split("?", 1)[0].lower()
    if "/series/" in path or "/movie/" in path or "/movies/" in path or path.endswith(MOVIE_EXT):
        return False
    if "/live/" in path or path.endswith(".ts"):
        return True
    g = fold(group)
    vod = any(x in g for x in ("movie", "pelicula", "vod", "serie", "tv show", "tvshow", "temporada", "season"))
    return not (vod and re.search(r"(?<!\d)(19|20)\d{2}(?!\d)", g + " " + fold(url)))

def parse_m3u(text):
    epg = ""
    out = []
    attrs, name, group = {}, None, ""
    for raw in text.splitlines():
        line = raw.strip().lstrip("﻿")
        if not line:
            continue
        low = line.lower()
        if low.startswith("#extm3u"):
            a = {k.lower(): v for k, v in ATTR.findall(line)}
            t = a.get("x-tvg-url") or a.get("url-tvg") or a.get("tvg-url") or ""
            if t.strip():
                epg = t.split(",")[0].strip()
        elif low.startswith("#extinf"):
            attrs = {k.lower(): v for k, v in ATTR.findall(line)}
            name = display_name(line)
        elif low.startswith("#extgrp:"):
            group = line.split(":", 1)[1].strip()
        elif line.startswith("#"):
            continue
        elif low.startswith(("http://", "https://", "rtmp://", "rtsp://", "udp://", "rtp://")):
            nm = (name or attrs.get("tvg-name") or line.rsplit("/", 1)[-1]).strip() or "Canal"
            grp = (attrs.get("group-title") or group).strip() or "Sin grupo"
            if is_live(line, grp, attrs.get("tvg-type") or attrs.get("type") or ""):
                out.append({"name": nm, "tvg": (attrs.get("tvg-id") or "").strip(), "group": grp, "url": line,
                            "logo": (attrs.get("tvg-logo") or "").strip()})
            attrs, name, group = {}, None, ""
    return out, epg

def url_key(u):
    """Cómo se reconoce un canal sin id de guía: un código (sha-256) de su dirección sin .ts ni .m3u8,
    igual que en la app (Epg.readyKey). La dirección nunca va en el archivo: la rama es pública."""
    base, sep, q = u.partition("?")
    for ext in (".m3u8", ".ts"):
        if base.lower().endswith(ext):
            base = base[: -len(ext)]
            break
    return "h:" + hashlib.sha256((base + sep + q).encode("utf-8")).hexdigest()[:20]

def sid_xtream(u):
    """El número de canal de una dirección de Xtream («…/123.ts» → «123»), como xtreamStreamId en el Roku."""
    last = u.split("?", 1)[0].split("/")[-1].split(".", 1)[0]
    return last if re.fullmatch(r"[0-9]+", last) else ""

def clave_nombre(limpio):
    """La clave de un canal sin id de guía en <código>.json.gz (Epg.nameReadyKey en la onn): su nombre limpio,
    sin acentos ni mayúsculas, solo letras y números."""
    plano = re.sub(r"[^a-z0-9]+", " ", fold(limpio)).strip()
    return "n:" + hashlib.sha256(plano.encode("utf-8")).hexdigest()[:20]

def clave_roku(c):
    """La clave de un canal de lista en lista-<código>.json (igual que catsM3u en el Roku)."""
    sid = sid_xtream(c["url"])
    if sid:
        return "s:" + sid
    if c["tvg"]:
        return "i:" + c["tvg"].lower()
    return "n:" + hashlib.sha256(c["name"].encode("utf-8")).hexdigest()[:20]

CATEGORY = re.compile(r"^\s*([^|│┃»]{2,24}?)\s*[|│┃»]+\s*(?=\S)")
CODE_TAG = re.compile(r"^\s*[\[(]?([A-Za-z0-9+]{1,6})[\])]?\s*[:\-–]\s*(?=\S)")

# País de los canales «de fuera» de la Fuente, por su etiqueta («FR:», «CA:», «US:») o su grupo («Por Pais: Francia»).
# (EE. UU. y Canadá no: comparten casi todos sus canales con las guías de EE. UU.)
PAIS_ESTRICTO = {"fr": "fr", "francia": "fr", "france": "fr", "br": "br", "brasil": "br", "brazil": "br",
                 "uk": "uk", "it": "it", "italia": "it", "pt": "pt", "portugal": "pt", "de": "de",
                 "alemania": "de", "af": "fr"}
COMPATIBLES = {}

def pais_estricto(nombre, grupo):
    for w in re.findall(r"[A-Za-z]+", grupo):
        f = fold(w)
        if f in PAIS_ESTRICTO and (len(f) > 2 or w == w.upper()):
            return PAIS_ESTRICTO[f]
    for _ in range(3):
        m = CODE_TAG.match(nombre)
        if not m:
            break
        for t in re.split(r"[+]", m.group(1)):
            if fold(t) in PAIS_ESTRICTO and t == t.upper():
                return PAIS_ESTRICTO[fold(t)]
        nombre = nombre[m.end():]
    return None

def solo_pais(s):
    """«AR», «| PE», «MX»: lo que queda no es un nombre de canal."""
    k = SPLIT.sub(" ", fold(s)).strip()
    return not k or k in COUNTRIES or (len(k) <= 2 and k.isalpha())

def clean_names(chans):
    """Lo principal de ChannelNames.kt: sin letras disfrazadas ni la categoría o etiqueta repetida al inicio."""
    plain = [deobfuscate(c["name"]) for c in chans]
    counts = defaultdict(int)
    for n in plain:
        for rx in (CATEGORY, CODE_TAG):
            m = rx.match(n)
            if m:
                counts[(rx.pattern, fold(m.group(1)).strip())] += 1
    out = []
    for n in plain:
        # (varias etiquetas seguidas: «SP: CA: Sportsnet 360», «US: US: News 12»)
        for vuelta in range(3):
            antes = n
            for rx in (CATEGORY, CODE_TAG):
                m = rx.match(n)
                resto = n[m.end():].strip() if m else ""
                if not m or not resto or solo_pais(resto):
                    continue
                tag = fold(m.group(1)).strip()
                if vuelta == 0 and counts[(rx.pattern, tag)] >= 3:
                    n = resto
                elif vuelta > 0 and rx is CODE_TAG and all(t in COUNTRIES or t in PAIS_ESTRICTO or t in ("sp", "ca") for t in tag.split("+")):
                    # después de la primera etiqueta, solo se quitan las de país («SP: CA:», «US: US:»), no «CBS:»
                    n = resto
            if n == antes:
                break
        out.append(n)
    return out

# ---------------------------------------------------------------- bajar

# Solo para pruebas: "10.0.2.2=127.0.0.1" baja desde otra dirección lo que la tele pide a la primera.
REPLACE = [r.split("=", 1) for r in os.environ.get("GUIA_REEMPLAZO", "").split(",") if "=" in r]

def fetch(url, timeout=240):
    for a, b in REPLACE:
        url = url.replace(a, b)
    os.makedirs(CACHE, exist_ok=True)
    path = os.path.join(CACHE, hashlib.sha1(url.encode()).hexdigest())
    if os.path.exists(path) and time.time() - os.path.getmtime(path) < 1800:
        return path
    req = urllib.request.Request(url, headers={"User-Agent": UA})
    with urllib.request.urlopen(req, timeout=timeout) as r, open(path + ".part", "wb") as f:
        while True:
            b = r.read(1 << 20)
            if not b:
                break
            f.write(b)
    os.replace(path + ".part", path)
    return path

def open_maybe_gz(path):
    f = open(path, "rb")
    head = f.read(2)
    f.seek(0)
    return gzip.GzipFile(fileobj=f) if head == b"\x1f\x8b" else f

# Las marcas de la guía en el título («[NEW]», «(CC)», «[HD]», «ᴺᵉʷ»…), como tituloLimpio en la onn y el Roku.
ETIQUETA = re.compile(r"\s*[\[(](?:NEW|NUEVO|NUEVA|ESTRENO|EST|N|R|REP|REPETICI[OÓ]N|HD|SD|UHD|4K|CC|AD|LIVE|EN VIVO|VIVO|DIRECTO|EN DIRECTO|STEREO|SUB|SUBT|SUBTITULADO|DOB|DOBLADO)[\])]", re.I)


def titulo_limpio(t):
    if "[" not in t and "(" not in t and "ᴺ" not in t:
        return t
    limpio = re.sub(r"\s{2,}", " ", ETIQUETA.sub("", t).replace("ᴺᵉʷ", "")).strip()
    return limpio or t


def parse_time(s):
    if not s:
        return 0
    s = s.strip()
    d = s[:14]
    if len(d) < 14 or not d.isdigit():
        return 0
    t = calendar.timegm((int(d[0:4]), int(d[4:6]), int(d[6:8]), int(d[8:10]), int(d[10:12]), int(d[12:14]), 0, 0, 0))
    tz = s[14:].strip()
    if len(tz) >= 5 and tz[0] in "+-" and tz[1:5].isdigit():
        off = int(tz[1:3]) * 3600 + int(tz[3:5]) * 60
        t -= off if tz[0] == "+" else -off
    return t

# ---------------------------------------------------------------- buscar los canales en una guía (como match() en Epg.kt)

# El ícono de cada canal en cada guía (su logo real): (dirección de la guía, id) → imagen.
ICONOS = {}

class Want:
    def __init__(self, k, name, tvg, country, estricto=None):
        self.k, self.name, self.tvg, self.country = k, name, tvg, country
        # Canales de otro país (Francia, Canadá, EE. UU.…) en la Fuente: por nombre solo valen las guías
        # de ese país; un «Golf Channel» de Francia no es el de Latinoamérica.
        self.estricto = estricto
        self.forzar = None  # («Corregir guía») la guía y el id que se eligieron en la tele: siempre se buscan
        self.cands = []  # (score, order, src_url, id, name, country, progs)

DISTINTIVAS = {"xtra", "extra"}

def puntos_id(w, puntos, country, display):
    """Lo que vale que el id de guía del proveedor coincida. Menos si el nombre del canal dice otro país
    («TUDN USA» con el id de TUDN México); nada (y «sin guía» a propósito) si el canal es otra señal de la
    cadena («TUDN Xtra 3» con el id de TUDN): esa guía no es la suya."""
    if w.forzar:
        return puntos
    nw = set(fold(w.name).split())
    dist = nw & DISTINTIVAS
    if dist and not any(d in set(fold(x).split()) for x in display for d in dist):
        w.ajena = True
        return -1
    pn = pais_en_nombre(w.name)
    if pn and country and country != "latam" and pn != country:
        return 450
    return puntos

def match_source(path, wants, src_url, guide_country, order):
    by_id = defaultdict(list)
    by_name = defaultdict(list)
    for w in wants:
        if w.tvg:
            by_id[w.tvg.lower()].append(w)
            by_id["~" + norm_id(w.tvg)].append(w)
        if w.forzar and w.forzar[0] == src_url:
            by_id[w.forzar[1].lower()].append(w)
        for k, loose in variants(w.name):
            by_name[k].append((w, loose))
    offers = defaultdict(dict)  # want -> id -> score
    names = {}
    guide_keys = {}
    keep = set()
    lead = re.compile(r"^\d+\s+")

    def offer(w, gid, score):
        prev = offers[w].get(gid)
        if prev is None or score > prev:
            offers[w][gid] = score
        keep.add(gid)

    def on_channel(gid, display):
        for d in display:
            if d.strip():
                names[gid] = d
                break
        country = country_of_id(gid) or guide_country
        for w in by_id.get(gid.lower(), ()):
            offer(w, gid, puntos_id(w, 1000, country, display))
        for w in by_id.get("~" + norm_id(gid), ()):
            offer(w, gid, puntos_id(w, 900, country, display))
        for raw in display:
            if all(c.isdigit() or c.isspace() for c in raw):
                continue
            for n in {raw, lead.sub("", raw)}:
                for k, loose_g in variants(n):
                    guide_keys.setdefault(k, gid)
                    for w, loose_c in by_name.get(k, ()):
                        if w.estricto and country not in COMPATIBLES.get(w.estricto, {w.estricto}):
                            continue
                        score = 500 - 40 * max(loose_g, loose_c)
                        if w.country and country and country != "latam":
                            score += 60 if w.country == country else -80
                        elif not w.country and country == HOME:
                            score += 25
                        offer(w, gid, score)

    def containment():
        by_word = defaultdict(list)
        for k in guide_keys:
            for word in k.split(" "):
                by_word[word].append(k)
        for w in wants:
            if offers.get(w) or (w.estricto and guide_country not in COMPATIBLES.get(w.estricto, {w.estricto})):
                continue
            k = key2(w.name)
            if len(k.replace(" ", "")) < 4:
                continue
            longest = max(k.split(" "), key=len)
            pool = by_word.get(longest)
            if not pool or len(pool) > 40:
                continue
            target = " " + k + " "
            hits = {guide_keys[g] for g in pool if target in " " + g + " "}
            if len(hits) == 1:
                offer(w, hits.pop(), 200)

    progs = defaultdict(list)
    started = False
    with open_maybe_gz(path) as f:
        for _, el in etree.iterparse(f, events=("end",), tag=("channel", "programme"), recover=True, huge_tree=True):
            if el.tag == "channel":
                gid = el.get("id") or ""
                if gid:
                    on_channel(gid, [(d.text or "").strip() for d in el.findall("display-name")])
                    ic = el.find("icon")
                    src = (ic.get("src") or "").strip() if ic is not None else ""
                    if src.startswith(("http://", "https://")):
                        ICONOS[(src_url, gid)] = src
            else:
                if not started:
                    started = True
                    containment()
                gid = el.get("channel")
                if gid in keep:
                    st, sp = parse_time(el.get("start")), parse_time(el.get("stop"))
                    if st > 0 and sp > FROM and st < TO:
                        t = el.find("title")
                        d = el.find("desc")
                        progs[gid].append((st, sp, titulo_limpio(((t.text if t is not None else "") or "").strip()) or "Sin título",
                                           ((d.text if d is not None else "") or "").strip()[:400]))
            el.clear()
            while el.getprevious() is not None:
                del el.getparent()[0]
    if not started:
        containment()
    if not names and not guide_keys:
        raise IOError("no llegó una guía")
    for gid, lst in progs.items():
        seen, out = set(), []
        for p in sorted(lst):
            if p[0] not in seen:
                seen.add(p[0])
                out.append(p)
        progs[gid] = out
    n = 0
    for w, ids in offers.items():
        for gid, score in ids.items():
            if score >= 0 and progs.get(gid):
                w.cands.append((score, order, src_url, gid, names.get(gid, gid), country_of_id(gid) or guide_country, progs[gid]))
                n += 1
    return len(names), n

def covers(progs):
    return any(p[0] <= NOW + 1800 and p[1] > NOW for p in progs)

# ---------------------------------------------------------------- limpiar guías revueltas

NOALNUM = re.compile(r"[^a-z0-9]+")


def tkey(title):
    """El título reducido, para comparar el mismo programa entre guías ("Ed Stafford: Rituales…" = "ed staffor")."""
    return NOALNUM.sub("", fold(title or ""))[:9]


def chains(progs):
    """Algunas guías traen dos horarios del mismo canal revueltos (dos señales con el mismo id): los separa
    en tiras sin programas encimados. Cada programa va a la tira que termina más cerca de donde él empieza."""
    out = []
    for p in sorted(progs):
        best, gap = None, None
        for ch in out:
            d = p[0] - ch[-1][1]
            if d >= -120 and (gap is None or abs(d) < gap):
                best, gap = ch, abs(d)
        if best is None:
            out.append([p])
        else:
            best.append(p)
    return out


def agreement(progs, index, lo=None, hi=None):
    """Cuántos programas coinciden (mismo título, ±5 min) con lo que dicen las otras guías."""
    lo = NOW - 3 * 3600 if lo is None else lo
    hi = NOW + 18 * 3600 if hi is None else hi
    n = 0
    for p in progs:
        if p[1] < lo or p[0] > hi:
            continue
        k = tkey(p[2])
        if k and any((k, (p[0] + d) // 300) in index for d in (-300, 0, 300)):
            n += 1
    return n


def make_index(cands, skip):
    idx = set()
    for c in cands:
        if (c[2], c[3]) == skip:
            continue
        for p in c[6]:
            k = tkey(p[2])
            if k:
                idx.add((k, p[0] // 300))
    return idx


def clean_cands(w):
    """Deja cada señal con un solo horario: si venía revuelta, se queda la tira que más coincide con las
    otras guías (y si ninguna coincide, la más larga que traiga lo de ahora)."""
    fixed = []
    for c in w.cands:
        tiras = chains(c[6])
        tiras = [t for t in tiras if sum(p[1] - p[0] for p in t) >= 1800] or tiras
        if len(tiras) > 1:
            idx = make_index(w.cands, (c[2], c[3]))
            tiras.sort(key=lambda t: (-agreement(t, idx), -int(covers(t)), -sum(p[1] - p[0] for p in t)))
            c = c[:6] + (tiras[0],)
            REVUELTAS[0] += 1
        fixed.append(c)
    w.cands = fixed


REVUELTAS = [0]


def support(cands):
    """En cuántas otras guías (otra fuente) sale el mismo horario que en cada señal."""
    sets = []
    for c in cands:
        sets.append({(tkey(p[2]), p[0] // 300) for p in c[6] if NOW - 3 * 3600 < p[0] < NOW + 18 * 3600 and tkey(p[2])})
    out = {}
    for i, c in enumerate(cands):
        mine = sets[i]
        n = 0
        if len(mine) >= 3:
            seen = set()
            for j, o in enumerate(cands):
                if j == i or o[2] == c[2] or (o[2], o[3]) in seen:
                    continue
                idx = sets[j]
                hit = sum(1 for (k, b) in mine if (k, b) in idx or (k, b - 1) in idx or (k, b + 1) in idx)
                if hit >= max(3, len(mine) // 3):
                    n += 1
                    seen.add((o[2], o[3]))
        out[id(c)] = n
    return out


def fingerprint(progs):
    """Lo que pasa de una hora antes a 6 horas después, para comparar señales."""
    return [(p[0] // 60, tkey(p[2])) for p in progs if p[1] > NOW - 3600 and p[0] < NOW + 6 * 3600 and tkey(p[2])]


def same_schedule(a, b):
    """Dos señales con casi el mismo horario (mismos programas ±3 min): varios países comparten la misma
    guía y no tiene caso ofrecerla dos veces en «Corregir guía»."""
    if not a or not b:
        return False
    idx = {}
    for m, k in b:
        idx.setdefault(k, []).append(m)
    hits = sum(1 for m, k in a if any(abs(m - x) <= 3 for x in idx.get(k, ())))
    return hits >= 0.85 * max(len(a), len(b))


# ---------------------------------------------------------------- principal

def main():
    urls = list(dict.fromkeys(u.strip() for u in os.environ.get("GUIA_LISTAS", "").splitlines() if u.strip().startswith("http")))
    os.makedirs(OUT, exist_ok=True)
    estado = {"at": int(NOW * 1000), "listas": [], "fuentes": []}
    del_portal_fuentes, correcciones = fuentes_del_portal()
    if not urls and not del_portal_fuentes:
        print("No hay listas en GUIA_LISTAS")
        json.dump(estado, open(os.path.join(OUT, "estado.json"), "w"), ensure_ascii=False, indent=1)
        return

    lists = []
    wants = {}
    provider = []
    del_portal = set()  # la lista de FitoTV (fitotv-playlist): a sus canales se les busca logo y se le cuenta al portal
    for u in urls:
        code = hashlib.sha256(u.encode()).hexdigest()[:24]
        if (urllib.parse.urlsplit(u).hostname or "").startswith("fitotv-playlist."):
            del_portal.add(code)
        try:
            with open(fetch(u, 120), "rb") as f:
                raw = f.read()
            if raw[:2] == b"\x1f\x8b":
                raw = gzip.decompress(raw)
            text = raw.decode("utf-8", "replace")
            for a_, b_ in REPLACE:
                text = text.replace(b_, a_)
            chans, epg = parse_m3u(text)
        except Exception as e:
            print(f"lista {code}: no se pudo bajar ({e})")
            estado["listas"].append({"codigo": code, "error": str(e)[:200]})
            continue
        keys = []
        for c, clean in zip(chans, clean_names(chans)):
            k = ("i:" + c["tvg"].lower()) if c["tvg"] else url_key(c["url"])
            country = country_of(c["tvg"], c["name"], c["group"])
            wk = ("i:" + c["tvg"].lower() if c["tvg"] else "n:" + clean) + "|" + (country or "")
            if wk not in wants:
                wants[wk] = Want(k, clean, c["tvg"], country)
            keys.append((k, wk))
        lists.append((code, keys, chans))
        # Listas de usuario y contraseña (get.php): su guía es xmltv.php, igual que en la app.
        if not epg and "/get.php" in u:
            q = urllib.parse.parse_qs(urllib.parse.urlsplit(u).query)
            user, pw = (q.get("username") or [""])[0], (q.get("password") or [""])[0]
            if user:
                epg = u.split("/get.php", 1)[0] + "/xmltv.php?username=" + urllib.parse.quote_plus(user) + "&password=" + urllib.parse.quote_plus(pw)
        if epg and epg not in provider:
            provider.append(epg)
        # (Nunca se escriben las direcciones: el registro de GitHub es público.)
        print(f"lista {code}: {len(chans)} canales en vivo" + (", con guía propia" if epg else ""))

    # Las Fuentes de los Roku: sus canales se buscan junto con los de las listas.
    fuentes_roku = []
    for fu in del_portal_fuentes:
        chans = canales_de_fuente(fu.get("texto", ""))
        limpios = clean_names(chans)
        # Por cada id: qué nombres lo traen. Vale para el nombre que más lo trae (y los que se escriben igual);
        # los demás canales con ese id se buscan por su nombre.
        nombres_del_id = defaultdict(lambda: defaultdict(int))
        def nombre_corto(clean):
            return (key2(clean) or key(clean)).replace(" ", "")
        for c, clean in zip(chans, limpios):
            if c["tvg"]:
                nombres_del_id[c["tvg"].lower()][nombre_corto(clean)] += 1
        def id_que_vale(c, clean):
            if not c["tvg"]:
                return ""
            cuenta = nombres_del_id[c["tvg"].lower()]
            # Un id en 3 o más canales distintos es de relleno del proveedor (le pone el mismo a Telemundo, Univision y
            # TUDN Xtra): no vale para ninguno; cada uno se busca por su nombre y se corrige por separado
            # (Ids.kt en la onn hace lo mismo).
            if len(cuenta) >= 3:
                return ""
            mayor = max(cuenta.values())
            if cuenta[nombre_corto(clean)] == mayor and list(cuenta.values()).count(mayor) == 1:
                return c["tvg"]
            return ""
        keys = []
        for c, clean in zip(chans, limpios):
            k = "s:" + c["sid"]
            country = country_of(c["tvg"], c["name"], c["group"])
            tvg = id_que_vale(c, clean)
            est = pais_estricto(c["name"], c["group"])
            # (la clave de «Corregir guía»: su id solo si vale para él; si no, su nombre, como la onn)
            clave = tvg.lower() if tvg else ("n:" + key(clean) if key(clean) else "")
            c["clave"] = clave
            fx = correcciones.get(clave) if clave else None
            alt = fx["alt"] if fx and "|" in fx["alt"] and not fx["alt"].startswith("proveedor|") else ""
            wk = ("i:" + tvg.lower() if tvg else "n:" + clean) + "|" + (country or "") + ("|" + est if est else "") + ("|fx:" + alt if alt else "")
            if wk not in wants:
                wants[wk] = Want(k, clean, tvg, country, est)
                if alt:
                    wants[wk].forzar = tuple(alt.rsplit("|", 1))
            keys.append((k, wk))
        fuentes_roku.append((fu["codigo"], keys, chans))
        print(f"fuente {fu['codigo']}: {len(chans)} canales en vivo (del Roku)")

    sources = [("guía del proveedor", p, None) for p in provider]
    sources += [("guía FitoTV", FITO_GUIDE, None), ("guía pública", PUBLIC_GUIDE, None)]
    sources += [(f"guía {c}", f"{SHARE}/epg_ripper_{f}.xml.gz", c) for c, f in COUNTRY_GUIDES]
    sources += [("guía us", US_GUIDE, "us")]
    wl = list(wants.values())
    for order, (label, url, country) in enumerate(sources):
        t = time.time()
        try:
            path = fetch(url)
            n, c = match_source(path, wl, url, country, order)
            msg = f"{n} canales, {c} coincidencias"
            estado["fuentes"].append({"guia": label, "canales": n, "coincidencias": c, "segundos": round(time.time() - t)})
        except Exception as e:
            msg = f"no disponible ({str(e)[:120]})"
            estado["fuentes"].append({"guia": label, "error": str(e)[:200]})
        print(f"{label}: {msg} en {time.time() - t:.0f} s", flush=True)

    # La mejor señal de cada canal, entre todas las guías: puntaje, que traiga lo de ahora, el orden de la guía.
    # Primero se limpian las guías revueltas (dos horarios en el mismo canal). Luego, con el mismo
    # puntaje, gana la señal cuyo horario confirman más guías distintas.
    for w in wl:
        clean_cands(w)
        sup = support(w.cands) if len(w.cands) > 1 else {}
        w.cands.sort(key=lambda c: (-c[0], -int(covers(c[6])), -sup.get(id(c), 0), c[1], -len(c[6])))
        live = [c for c in w.cands if covers(c[6])]
        w.best = (live or w.cands or [None])[0]
        # Otras señales: sin repetir el mismo horario (varios países lo comparten); primero una por guía
        # y país, luego las que sigan; hasta 10.
        picked, groups, prints = [], set(), []
        if w.best is not None:
            picked.append(w.best)
            groups.add((w.best[2], w.best[5]))
            prints.append(fingerprint(w.best[6]))
        for pase in (0, 1):
            for c in w.cands:
                if len(picked) >= 10:
                    break
                if c in picked:
                    continue
                fp = fingerprint(c[6])
                if fp and any(same_schedule(fp, o) for o in prints):
                    continue
                g = (c[2], c[5])
                if pase == 0 and g in groups:
                    continue
                groups.add(g)
                prints.append(fp)
                picked.append(c)
        w.alts = picked[:10]
    if REVUELTAS[0]:
        print(f"guías revueltas limpiadas: {REVUELTAS[0]} señales", flush=True)

    guias_ajenas(lists, fuentes_roku, wants, estado)
    eventos_con_hora(lists, fuentes_roku, wants, estado)

    logos = logos_por_nombre(lists)
    del_portal_canales = []

    for code, keys, chans in lists:
        canales = {}
        por_k = {}
        lines = []
        done = set()
        limpios = clean_names(chans)
        if code in del_portal:
            del_portal_canales += para_el_portal(code, keys, chans, wants, sources, logos)
        for (k, wk), c, limpio in zip(keys, chans, limpios):
            if k in done:
                continue
            done.add(k)
            w = wants[wk]
            b = w.best
            if b is None:
                lines.append(f"SIN GUÍA  | {c['name']} | {c['group']} | {w.country or '-'}")
                continue
            ent = {"g": [[p[0], p[1], p[2], p[3]] for p in b[6]]}
            # La guía del proveedor puede llevar usuario y contraseña: en el archivo va como "proveedor|id"
            # y la tele le pone su propia dirección.
            ent["a"] = [{"k": ("proveedor" if a[2] in provider else a[2]) + "|" + a[3], "n": a[4], "c": a[5], "s": a[0], "u": 1 if a is b else 0,
                         "p": [[p[0], p[1], p[2]] for p in a[6]]} for a in w.alts]
            # La onn busca cada canal por su id de guía o, sin él, por su nombre (clave_nombre): no por su dirección,
            # porque hay listas que la cambian cada vez que se bajan.
            canales[k if c["tvg"] else clave_nombre(limpio)] = ent
            por_k[k] = ent
            src = next((s[0] for s in sources if s[1] == b[2]), "otra guía")
            lines.append(f"{'OK' if covers(b[6]) else 'SIN AHORA'}  | {c['name']} | {c['group']} | {w.country or '-'} → {src} · {b[3]} ({b[0]}) · {len(w.alts)} señales")
        doc = {"v": 1, "at": int(NOW * 1000), "canales": canales}
        data = json.dumps(doc, ensure_ascii=False, separators=(",", ":")).encode()
        with gzip.open(os.path.join(OUT, code + ".json.gz"), "wb", compresslevel=9) as f:
            f.write(data)
        # Para el Roku (no puede abrir .gz): solo la programación, de media hora atrás a 14 horas adelante
        # (GitHub la vuelve a armar cada hora), por la misma clave de canal que la onn.
        # Cada canal va por su número de Xtream («s:123», si su dirección lo trae: así también lo halla el Roku
        # cuando abre la lista como Xtream), por su id de guía («i:…») o por su nombre («n:» + sha256 del nombre
        # como viene en la lista). No por su dirección: hay listas que la cambian cada vez que se bajan.
        roku = {}
        for (k, wk), c in zip(keys, chans):
            ent = por_k.get(k)
            if ent is None:
                continue
            rk = clave_roku(c)
            if rk in roku:
                continue
            ps = [[int(x[0]), int(x[1]), x[2], (x[3] or "")[:160]] for x in ent["g"] if x[1] > NOW - 1800 and x[0] < NOW + 14 * 3600]
            if ps:
                roku[rk] = ps
        with open(os.path.join(OUT, "lista-" + code + ".json"), "w") as f:
            json.dump({"v": 1, "at": int(NOW * 1000), "c": roku}, f, ensure_ascii=False, separators=(",", ":"))
        print(f"lista {code} para el Roku: {len(roku)} canales con guía ({sum(1 for k in roku if k.startswith('s:'))} por número de Xtream, "
              f"{sum(1 for k in roku if k.startswith('n:'))} por nombre); "
              f"{os.path.getsize(os.path.join(OUT, 'lista-' + code + '.json')) // 1024} KB", flush=True)
        # El reporte lleva los nombres de los canales: se queda en GitHub (no va en la rama pública).
        lines.sort(key=lambda l: (not l.startswith("SIN GUÍA"), not l.startswith("SIN AHORA"), l))
        os.makedirs(OUT + "-reportes", exist_ok=True)
        with open(os.path.join(OUT + "-reportes", f"reporte-{code}.txt"), "w") as f:
            f.write("\n".join(lines) + "\n")
        ok = sum(1 for l in lines if l.startswith("OK"))
        estado["listas"].append({"codigo": code, "canales": len(lines), "en_vivo": len(chans), "con_guia_ahora": ok,
                                 "sin_guia": sum(1 for l in lines if l.startswith("SIN GUÍA")),
                                 "kb": round(os.path.getsize(os.path.join(OUT, code + ".json.gz")) / 1024)})
        print(f"lista {code}: {ok} de {len(lines)} con guía ahora; {len(data) // 1024} KB → {os.path.getsize(os.path.join(OUT, code + '.json.gz')) // 1024} KB")
    estado["fuentes_roku"] = [guia_para_roku(codigo, keys, chans, wants, correcciones) for codigo, keys, chans in fuentes_roku]
    estado["logos"] = logos_en_blanco(lists + fuentes_roku, wants)
    json.dump(estado, open(os.path.join(OUT, "estado.json"), "w"), ensure_ascii=False, indent=1)
    avisar_portal(estado)
    avisar_canales(del_portal_canales)


def fuentes_del_portal():
    """Las listas de canales que mandaron los Roku (y lo de «Corregir guía»), con el token de las guías."""
    dest, tok = os.environ.get("PORTAL_ESTADO", ""), os.environ.get("PORTAL_TOKEN", "")
    if not dest or not tok:
        return [], {}
    try:
        req = urllib.request.Request(dest.rsplit("/", 1)[0] + "/fuentes.json",
                                     headers={"Authorization": "Bearer " + tok, "User-Agent": "FitoTV-guias"})
        with urllib.request.urlopen(req, timeout=60) as r:
            d = json.loads(r.read().decode())
    except Exception as e:
        print("no se pudieron pedir las fuentes al portal:", type(e).__name__)
        return [], {}
    corr = {}
    for c in d.get("correcciones") or []:
        if c.get("clave"):
            corr[str(c["clave"])] = {"alt": str(c.get("alt") or ""), "correr": int(c.get("correr") or 0),
                                     "cambiada": int(c.get("cambiada") or 0)}
    fuentes = [f for f in (d.get("fuentes") or []) if re.fullmatch(r"[0-9a-f]{16}", str(f.get("codigo", "")))]
    return fuentes, corr


def canales_de_fuente(texto):
    """«FITOTV-FUENTE 1», «#g<TAB>id<TAB>grupo» y «stream<TAB>grupo<TAB>id de guía<TAB>nombre»."""
    lineas = texto.split("\n")
    if not lineas or lineas[0].strip() != "FITOTV-FUENTE 1":
        return []
    grupos, out, vistos = {}, [], set()
    for l in lineas[1:]:
        if not l.strip():
            continue
        p = l.split("\t")
        if p[0] == "#g" and len(p) >= 3:
            grupos[p[1]] = p[2].strip()
            continue
        if len(p) < 4 or not p[0].isdigit() or not p[1].isdigit() or p[0] in vistos:
            continue
        vistos.add(p[0])
        out.append({"sid": p[0], "cat": p[1], "group": grupos.get(p[1], ""), "tvg": p[2].strip()[:120],
                    "name": "\t".join(p[3:]).strip()[:160] or "Canal", "url": "", "logo": ""})
    return out


ROKU_HASTA = 30 * 3600   # el Roku se queda con 30 horas por si GitHub se tarda en volver a armar
ROKU_DESC = 4 * 3600     # descripción solo de lo que empieza en las próximas 4 horas (para que pese poco)


PAISES = {"mx": "México", "pe": "Perú", "cl": "Chile", "ar": "Argentina", "co": "Colombia", "ec": "Ecuador",
          "ve": "Venezuela", "us": "Estados Unidos", "es": "España", "uy": "Uruguay", "py": "Paraguay",
          "bo": "Bolivia", "cr": "Costa Rica", "gt": "Guatemala", "hn": "Honduras", "sv": "El Salvador",
          "pa": "Panamá", "do": "República Dominicana", "pr": "Puerto Rico", "ni": "Nicaragua", "br": "Brasil",
          "ca": "Canadá", "uk": "Reino Unido", "gb": "Reino Unido", "nl": "Países Bajos", "latam": "Latinoamérica"}
ROKU_ALT_HASTA = 14 * 3600   # lo que se ve de cada señal en «Corregir guía» (para compararla y usarla al momento)
ROKU_ALT_MAX = 10


# Señales con la hora corrida que la guía no trae: «Las Estrellas -2», «Antena 3 +1» (salen 2 h o 1 h después)
# y las «West» de EE. UU. (3 h después que las del Este). Si la guía elegida ya es esa señal, no se corre.
CORRIDA = re.compile(r"(?<![\w.])[+-]\s?([1-3])(?:\s?h(?:rs?|oras?)?)?(?![\w.])", re.I)
OESTE = re.compile(r"\b(west|pacific|pac[ií]fico|oeste)\b", re.I)


def corrimiento_por_nombre(nombre, guia):
    m = CORRIDA.search(nombre)
    if m and not CORRIDA.search(guia) and not re.search(r"\bhoras?\b", guia, re.I):
        return 60 * int(m.group(1))
    if re.search(r"\bwest\b", nombre, re.I) and not OESTE.search(guia):
        return 180
    return 0


def alternativas(w, usada):
    """Las señales del canal en las guías, como en «Corregir guía» de la tele: «Señal de Colombia»
    (o el nombre en la guía si no se sabe el país) y lo que pasa en cada una. Las que traen exactamente la
    misma programación se muestran una vez. Regresa (lista, índice de la que se usa o -1)."""
    vistas, elegidas = set(), []
    for c in w.cands:
        progs = sorted((p for p in c[6] if p[1] > NOW - 2 * 3600 and p[0] < NOW + ROKU_ALT_HASTA), key=lambda p: p[0])
        firma = tuple((p[0], p[2]) for p in progs[:8])
        if not progs or firma in vistas:
            continue
        vistas.add(firma)
        elegidas.append((c, progs))
        if len(elegidas) >= ROKU_ALT_MAX:
            break
    if usada is not None and all(not (c[2] == usada[2] and c[3] == usada[3]) for c, _ in elegidas):
        progs = sorted((p for p in usada[6] if p[1] > NOW - 2 * 3600 and p[0] < NOW + ROKU_ALT_HASTA), key=lambda p: p[0])
        if progs:
            elegidas.insert(0, (usada, progs))
    base = [("Señal de " + PAISES[c[5]]) if c[5] in PAISES else c[4] for c, _ in elegidas]
    etiquetas = [f"{l} · {c[4]}" if base.count(l) > 1 and l != c[4] else l for l, (c, _) in zip(base, elegidas)]
    lista, idx = [], -1
    for i, ((c, progs), et) in enumerate(zip(elegidas, etiquetas)):
        if usada is not None and c[2] == usada[2] and c[3] == usada[3]:
            idx = i
        lista.append([c[2] + "|" + c[3], et[:60], [[p[0], p[1], p[2]] for p in progs]])
    return lista, idx


def guia_para_roku(codigo, keys, chans, wants, corr):
    """Un archivo por grupo: {"v":1,"at":ms,"c":{stream:[[inicio,fin,título,descripción],...]}}.
    Con «Corregir guía» en «del proveedor» va {"p":1,"m":minutos}: el Roku usa la del proveedor.
    {"n":1}: sin guía a propósito (su guía era de otro canal); no se le busca otra."""
    carpeta = os.path.join(OUT, "fuente-" + codigo)
    os.makedirs(carpeta, exist_ok=True)
    por_grupo = defaultdict(dict)
    alts_grupo = defaultdict(dict)
    con, sin, corregidos = 0, 0, 0
    # Los canales corregidos con guía de aquí: el Roku los compara con la del proveedor y les acomoda la hora solo
    # (fuente-<código>/corregidos.json: {stream: {"m": minutos corridos, "c": cuándo se cambió, en segundos}}).
    auto = {}
    for (k, wk), c, clean in zip(keys, chans, clean_names(chans)):
        w = wants[wk]
        # la misma clave que «Corregir guía» en la tele (Epg.storeKey: id de guía o "n:" + nombre normalizado)
        clave = c["clave"] if "clave" in c else (c["tvg"].lower() if c["tvg"] else ("n:" + key(clean) if key(clean) else ""))
        fx = corr.get(clave) if clave else None
        correr = fx["correr"] if fx else 0
        # «Corregir guía» en el Roku: la clave, lo elegido y las señales con lo que pasa en cada una
        def anotar_alternativas(usada):
            lista, idx = alternativas(w, usada)
            if clave and (lista or fx):
                alts_grupo[c["cat"]][c["sid"]] = {"k": clave, "f": (fx or {}).get("alt", ""), "m": correr, "u": idx, "a": lista}
        if fx and fx["alt"].startswith("proveedor|"):
            por_grupo[c["cat"]][c["sid"]] = {"p": 1, "m": correr}
            anotar_alternativas(None)
            corregidos += 1
            continue
        progs = None
        usada = None
        if fx and fx["alt"] and "|" in fx["alt"]:
            url, gid = fx["alt"].rsplit("|", 1)
            elegida = next((x for x in w.cands if x[2] == url and x[3] == gid), None)
            if elegida is not None:
                progs = elegida[6]
                usada = elegida
                corregidos += 1
        if progs is None and w.best is not None:
            progs = w.best[6]
            usada = w.best
            correr = corrimiento_por_nombre(c["name"], w.best[4])
        if getattr(w, "evento", False):
            # (la hora de un partido salió de la guía de otro canal: no hay «otras señales» que corregir)
            usada, correr = None, 0
        anotar_alternativas(usada)
        if not progs:
            sin += 1
            if correr:
                por_grupo[c["cat"]][c["sid"]] = {"p": 1, "m": correr}
            elif getattr(w, "ajena", False):
                # Canal de deportes cuya guía era de otro canal (películas en TUDN Xtra): «sin guía» a propósito,
                # para que el Roku no le pida otra al proveedor (que trae la misma equivocada).
                por_grupo[c["cat"]][c["sid"]] = {"n": 1}
            continue
        d = correr * 60
        ent = []
        for p in sorted(progs, key=lambda x: x[0]):
            ini, fin = p[0] + d, p[1] + d
            if fin <= NOW - 3600 or ini >= NOW + ROKU_HASTA:
                continue
            ent.append([ini, fin, p[2], (p[3] or "")[:160] if ini < NOW + ROKU_DESC else ""])
        if ent:
            por_grupo[c["cat"]][c["sid"]] = ent
            con += 1
            if fx:
                auto[c["sid"]] = {"m": fx["correr"], "c": fx.get("cambiada", 0) // 1000}
        else:
            sin += 1
    with open(os.path.join(carpeta, "corregidos.json"), "w", encoding="utf-8") as f:
        json.dump({"v": 1, "at": int(NOW * 1000), "c": auto}, f, separators=(",", ":"))
    total = 0
    for cat, canales in por_grupo.items():
        data = json.dumps({"v": 1, "at": int(NOW * 1000), "c": canales}, ensure_ascii=False, separators=(",", ":")).encode()
        with open(os.path.join(carpeta, "g" + cat + ".json"), "wb") as f:
            f.write(data)
        total += len(data)
    # Todos juntos y comprimidos para la onn (fuente-<código>/todo.json.gz): la misma guía que el Roku.
    todo = {}
    for canales in por_grupo.values():
        todo.update(canales)
    with gzip.open(os.path.join(carpeta, "todo.json.gz"), "wb", compresslevel=9) as f:
        f.write(json.dumps({"v": 1, "at": int(NOW * 1000), "c": todo}, ensure_ascii=False, separators=(",", ":")).encode())
    # Uno por canal (el Roku solo baja el del canal que vas a corregir): fuente-<código>/a/<stream>.json
    alt_kb = 0
    os.makedirs(os.path.join(carpeta, "a"), exist_ok=True)
    for cat, canales in alts_grupo.items():
        for sid, d in canales.items():
            d = dict(d, v=1, at=int(NOW * 1000))
            data = json.dumps(d, ensure_ascii=False, separators=(",", ":")).encode()
            with open(os.path.join(carpeta, "a", sid + ".json"), "wb") as f:
                f.write(data)
            alt_kb += len(data)
    alt_kb //= 1024
    # (Sin nombres de canales: el registro de GitHub es público.)
    print(f"fuente {codigo}: {con} de {con + sin} canales con guía; {len(por_grupo)} grupos; {total // 1024} KB; {corregidos} con «Corregir guía»; señales para corregir: {alt_kb} KB")
    return {"codigo": codigo, "canales": con + sin, "con_guia": con, "grupos": len(por_grupo), "kb": total // 1024}


def guias_ajenas(lists, fuentes_roku, wants, estado):
    """Canales de deportes con la guía de otro canal (ver eventos_hora.descartar_ajenas)."""
    try:
        import eventos_hora
        canales = []
        for _, keys, chans in lists + fuentes_roku:
            for (k, wk), c in zip(keys, chans):
                canales.append((wants[wk], c["name"], c.get("group", "")))
        cambiadas, quitadas = eventos_hora.descartar_ajenas(canales, NOW)
        print(f"canales de deportes con la guía de otro canal: {cambiadas} cambiados a otra señal, {quitadas} sin guía", flush=True)
        estado["ajenas"] = {"cambiadas": cambiadas, "quitadas": quitadas}
    except Exception as e:
        print("guías ajenas: no se pudo", type(e).__name__, str(e)[:120])


def eventos_con_hora(lists, fuentes_roku, wants, estado):
    """La hora de los partidos de los canales de evento sin guía (ver eventos_hora.py): se busca el partido en las
    guías de los canales que sí traen y, si alguno lo pasa, el canal de evento se queda con ese horario."""
    try:
        import eventos_hora
        pool, vistos = [], set()
        for w in wants.values():
            for c in w.cands:
                for p in c[6]:
                    k = (p[0], p[2])
                    if k not in vistos:
                        vistos.add(k)
                        pool.append(p)
        canales = []
        for _, keys, chans in lists + fuentes_roku:
            for (k, wk), c in zip(keys, chans):
                canales.append((wants[wk], c["name"]))
        t = time.time()
        ev, hallados = eventos_hora.con_hora(canales, pool, NOW)
        print(f"partidos sin hora: {ev} canales; {hallados} con la hora de otra guía ({len(pool)} programas, {time.time() - t:.0f} s)", flush=True)
        estado["eventos"] = {"canales": ev, "con_hora": hallados}
    except Exception as e:
        print("partidos sin hora: no se pudo", type(e).__name__, str(e)[:120])


def logos_en_blanco(todas, wants):
    """Logos en blanco (logos/) para los canales que el proveedor manda sin logo: ver logos_blancos.py.
    Se busca por el nombre del canal, sus otras formas y el nombre con que lo trae su guía."""
    try:
        import logos_blancos as lb
        canales = []
        for _, keys, chans in todas:
            for (k, wk), c, clean in zip(keys, chans, clean_names(chans)):
                buscar = lb.a_buscar(c["name"]) + lb.a_buscar(clean)
                for v, _ in variants(clean):
                    buscar += [v, v.replace(" ", "")]
                b = wants[wk].best
                if b is not None and b[4]:
                    buscar += lb.a_buscar(b[4])
                canales.append(([c["name"], clean], list(dict.fromkeys(x for x in buscar if x))))
        con, sin, archivos = lb.armar(canales, OUT)
        return {"con_logo": con, "sin_logo": sin, "archivos": archivos}
    except Exception as e:
        print("logos en blanco: no se pudieron armar", type(e).__name__, str(e)[:120])
        return {"error": type(e).__name__}


def logos_por_nombre(lists):
    """El logo de cada canal en tus listas, por su nombre limpio (el primero que aparezca). Así un canal
    de la lista de FitoTV sin logo toma el del mismo canal en otra lista (los blancos de «TV gratis»)."""
    out = defaultdict(list)  # variante del nombre → [(qué tan suelta, logo, lista)]
    for code, keys, chans in lists:
        for c, clean in zip(chans, clean_names(chans)):
            if c.get("logo", "").startswith(("http://", "https://")):
                for k, loose in variants(clean):
                    out[k].append((loose, c["logo"], code))
    return out


def para_el_portal(code, keys, chans, wants, sources, logos):
    """Por cada canal de la lista de FitoTV: su guía (y si la encontró por el nombre o por su id) y el logo
    real que le toca si no trae uno propio. Va por un código de su dirección, nunca la dirección."""
    out = []
    for (k, wk), c, clean in zip(keys, chans, clean_names(chans)):
        w = wants[wk]
        b = w.best
        ent = {"h": hashlib.sha256(c["url"].strip().encode("utf-8")).hexdigest()[:24]}
        if b is not None:
            ent["guia"] = b[3]
            ent["fuente"] = next((s[0] for s in sources if s[1] == b[2]), "otra guía")
            ent["como"] = "tvg" if c["tvg"] and b[0] >= 900 else "nombre"
        # Logo: el del mismo canal en otra de tus listas; si no hay, el ícono de su guía.
        otros = [(loose + l2, lg) for k, loose in variants(clean) for l2, lg, de in logos.get(k, ()) if de != code]
        if otros:
            ent["logo"], ent["logo_de"] = min(otros, key=lambda x: x[0])[1], "lista"
        elif b is not None and ICONOS.get((b[2], b[3])):
            ent["logo"], ent["logo_de"] = ICONOS[(b[2], b[3])], "guia"
        out.append(ent)
    return out


def avisar_canales(canales):
    """Le cuenta al portal la guía y el logo de cada canal de la lista de FitoTV (por el código de su dirección)."""
    dest, tok = os.environ.get("PORTAL_ESTADO", ""), os.environ.get("PORTAL_TOKEN", "")
    if not dest or not tok or not canales:
        return
    try:
        req = urllib.request.Request(dest.rsplit("/", 1)[0] + "/canales", data=json.dumps({"canales": canales}).encode(), method="POST",
                                     headers={"Authorization": "Bearer " + tok, "Content-Type": "application/json", "User-Agent": "FitoTV-guias"})
        with urllib.request.urlopen(req, timeout=30) as r:
            res = json.loads(r.read().decode())
        con_logo = sum(1 for x in canales if x.get("logo"))
        con_guia = sum(1 for x in canales if x.get("guia"))
        print(f"portal: {res.get('actualizados', 0)} canales de FitoTV al día ({con_guia} con guía, {con_logo} con logo encontrado)")
    except Exception as e:
        print("no se pudo avisar al portal de los canales:", type(e).__name__)


def avisar_portal(estado):
    """Le dice al portal cuántos canales trae cada lista (por su código, nunca su dirección).
    Le sirve para las listas con IP o puerto propio, que Cloudflare no deja abrir desde el portal."""
    dest, tok = os.environ.get("PORTAL_ESTADO", ""), os.environ.get("PORTAL_TOKEN", "")
    if not dest or not tok:
        return
    rep = [{"codigo": x["codigo"], "canales": x.get("en_vivo", x.get("canales", 0)), "error": bool(x.get("error"))} for x in estado["listas"]]
    try:
        req = urllib.request.Request(dest, data=json.dumps({"listas": rep}).encode(), method="POST",
                                     headers={"Authorization": "Bearer " + tok, "Content-Type": "application/json", "User-Agent": "FitoTV-guias"})
        with urllib.request.urlopen(req, timeout=30) as r:
            print("portal avisado:", json.loads(r.read().decode()).get("actualizadas", 0), "listas por fuera actualizadas")
    except Exception as e:
        print("no se pudo avisar al portal:", type(e).__name__)


if __name__ == "__main__":
    main()
