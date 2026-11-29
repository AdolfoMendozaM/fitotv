"""
¿Cuántos canales encuentran guía y con qué fuente? Corre en GitHub (allá sí hay internet).

Baja listas de prueba (canales gratis de iptv-org por país y una lista "estilo proveedor" con los
nombres que traen las listas de paga), baja varias guías públicas y mide, para cada forma de
buscar (por id, por nombre, por nombre sin espacios, con alias), cuántos canales quedan con
programación de verdad (algo entre ahora y las próximas 30 horas).

Escribe el reporte en guias/reporte.txt y la lista de canales que siguen sin guía.
"""
import gzip
import io
import json
import os
import re
import sys
import time
import unicodedata
import urllib.request
import xml.etree.ElementTree as ET
from collections import defaultdict

OUT = "guias"
os.makedirs(OUT, exist_ok=True)
LOG = open(f"{OUT}/reporte.txt", "w", encoding="utf-8")


def say(*a):
    s = " ".join(str(x) for x in a)
    print(s)
    LOG.write(s + "\n")
    LOG.flush()


def get(url, timeout=120):
    req = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0 FitoTV-guias"})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        data = r.read()
    if data[:2] == b"\x1f\x8b":
        data = gzip.decompress(data)
    return data


# ---------------------------------------------------------------- nombres (igual que la app)
DECOR = re.compile("[*★☆✦✧✪✯✰⭐🌟✨⚡🔥❤♥•●◆◇■□▪▫►▶◀◄➤➜→⇒✓✔✅🔴🟢🟡🔵⚽🏀🎬🎥📺🍿🎞🎦]+")


def deob(s):
    s = DECOR.sub(" ", s)
    out = []
    for i, c in enumerate(s):
        p = s[i - 1] if i else " "
        n = s[i + 1] if i + 1 < len(s) else " "
        between = p.isalpha() and n.isalpha()
        low = p.islower() and n.islower()
        m = {"@": "a", "$": "s", "0": "o", "1": "i"}
        if between and c in m:
            c = m[c] if low else m[c].upper()
        c = {"Ö": "O", "ö": "o", "Ə": "E", "ə": "e", "Ä": "A", "ä": "a", "Ë": "E", "ë": "e", "Ï": "I", "ï": "i"}.get(c, c)
        out.append(c)
    return re.sub(r"\s{2,}", " ", "".join(out)).strip()


def fold(s):
    s = s.lower()
    return "".join(c for c in unicodedata.normalize("NFD", s) if unicodedata.category(c) != "Mn")


QUALITY = {"hd", "fhd", "uhd", "sd", "4k", "8k", "hevc", "fullhd"}
NOISE_NOW = {
    "hd", "fhd", "uhd", "sd", "4k", "8k", "hevc", "h265", "h264", "fullhd", "1080p", "720p", "1080", "720", "480p",
    "channel", "canal", "latino", "latin", "latinoamerica", "latam", "lat", "la", "mexico", "mx", "en",
    "east", "west", "este", "oeste", "feed", "central", "panregional", "tv", "network", "senal",
}
COUNTRY = {
    "pe": "pe", "peru": "pe", "cl": "cl", "chile": "cl", "ar": "ar", "arg": "ar", "argentina": "ar",
    "co": "co", "col": "co", "colombia": "co", "ec": "ec", "ecuador": "ec", "ve": "ve", "venezuela": "ve",
    "us": "us", "usa": "us", "eeuu": "us", "es": "es", "esp": "es", "espana": "es", "spain": "es",
    "uy": "uy", "uruguay": "uy", "py": "py", "paraguay": "py", "bo": "bo", "bolivia": "bo",
    "cr": "cr", "costa": "cr", "gt": "gt", "guatemala": "gt", "hn": "hn", "honduras": "hn",
    "sv": "sv", "salvador": "sv", "pa": "pa", "panama": "pa", "do": "do", "dominicana": "do", "rd": "do",
    "pr": "pr", "mx": "mx", "mexico": "mx", "mex": "mx", "latam": None, "lat": None, "latino": None,
}
NOISE_NEW = NOISE_NOW | set(COUNTRY) | {
    "plus1", "backup", "alt", "op", "opcion", "opc", "vip", "premium_", "lq", "hq", "fhd50", "50fps", "60fps",
    "uhd4k", "hdr", "dolby", "live", "envivo", "vivo", "nacional",
}
# palabras que sí identifican y no se deben quitar aunque parezcan país o ruido
KEEP = {"24 horas", "america", "tv+"}

ALIAS = {
    "warner": "warner tv", "warner tv": "warner", "fox": "star", "fox premium": "star premium",
    "universal": "universal tv", "universal tv": "universal", "sony": "sony", "national geographic": "nat geo",
    "nat geo": "national geographic", "natgeo": "nat geo", "history 2": "h2", "h2": "history 2",
    "azteca 13": "azteca uno", "azteca uno": "azteca 13", "las estrellas": "estrellas", "de las estrellas": "estrellas",
    "canal de las estrellas": "estrellas", "estrellas": "las estrellas", "foro": "forotv", "forotv": "foro",
    "a e": "ae", "ae": "a e", "e": "e entertainment", "tnt sports": "tnt sports", "max": "hbo max",
    "chilevision": "chv", "chv": "chilevision", "el trece": "canal 13 ar", "telefe": "telefe",
    "fox sports": "fox sports", "espn premium": "espn premium", "discovery": "discovery channel",
    "discovery channel": "discovery", "tlnovelas": "tl novelas", "tl novelas": "tlnovelas",
    "nueve": "nu9ve", "nu9ve": "canal 9", "unicable": "unicable", "cnn espanol": "cnn en espanol",
    "cnn en espanol": "cnn espanol", "golden": "golden premier", "space": "space", "investigation discovery": "id",
}

SPLIT = re.compile(r"[^a-z0-9+]+")
LEAD = re.compile(r"^\s*([A-Za-z]{2,6})\s*[|:│┃»\-]+\s*")
TRAIL = re.compile(r"\s*[\(\[][^\)\]]{1,24}[\)\]]\s*$")
TIMESHIFT = re.compile(r"\s*\+\s*\d\b")


def clean_name(n):
    n = deob(n)
    hint = None
    m = LEAD.match(n)
    if m:
        hint = COUNTRY.get(fold(m.group(1)))
        n = n[m.end():]
    for _ in range(3):
        n2 = TRAIL.sub("", n)
        if n2 == n:
            break
        tail = fold(n[len(n2):]).strip(" ()[]")
        if tail in COUNTRY:
            hint = hint or COUNTRY[tail]
        n = n2
    return n.strip(), hint


def key(name, noise):
    words = [w for w in SPLIT.split(fold(deob(name)).replace("&", "")) if w]
    kept = [w for w in words if w not in noise]
    if not any(any(c.isalpha() for c in w) for w in kept):
        kept = [w for w in words if w not in QUALITY]
    if not any(any(c.isalpha() for c in w) for w in kept):
        return ""
    return " ".join(kept)


def key_new(name):
    n = TIMESHIFT.sub("", name)
    words = [w for w in SPLIT.split(fold(deob(n)).replace("&", "")) if w]
    kept = [w for w in words if w not in NOISE_NEW]
    if not any(any(c.isalpha() for c in w) for w in kept):
        kept = [w for w in words if w not in QUALITY and w not in COUNTRY]
    if not any(any(c.isalpha() for c in w) for w in kept):
        kept = [w for w in words if w not in QUALITY]
    if not any(any(c.isalpha() for c in w) for w in kept):
        return ""
    return " ".join(kept)


COUNTRY_NAMES = "mexico|peru|chile|argentina|colombia|ecuador|venezuela|espana|bolivia|uruguay|paraguay|guatemala|honduras|el salvador|nicaragua|costa rica|panama|puerto rico|republica dominicana|cuba|estados unidos"
PHRASES = [
    re.compile(r"\b(latin america|america latina|latinoamerica|latam)( (north|south|pacific|andes|atlantic|central|mexico|panregional|norte|sur|pacifico))*\b"),
    re.compile(r"\bpan ?regional\b"),
    re.compile(r"\bde (" + COUNTRY_NAMES + r")\b"),
    re.compile(r"\b(" + COUNTRY_NAMES + r")$"),
]
ARTICLES = {"el", "la", "los", "las", "de", "del", "the"}


def pre(name):
    n = fold(deob(name)).replace("&", " ")
    n = re.sub(r"[\(\[][^\)\]]*[\)\]]", " ", n)
    n = re.sub(r"[^a-z0-9+ ]+", " ", n)
    n = re.sub(r"\s+", " ", n).strip()
    for rx in PHRASES:
        n = rx.sub(" ", n).strip()
    return re.sub(r"\s+", " ", n)


def key_v2(name):
    return key_new(pre(name))


def no_article(k):
    w = k.split()
    while len(w) > 1 and w[0] in ARTICLES:
        w = w[1:]
    return " ".join(w)


def compact(k):
    return k.replace(" ", "")


def norm_id(i):
    i = fold(i or "").split("@")[0]
    return re.sub(r"[^a-z0-9]", "", i)


# ---------------------------------------------------------------- listas de prueba
def m3u(url):
    try:
        txt = get(url, 60).decode("utf-8", "replace")
    except Exception as e:
        say("  lista no disponible", url, e)
        return []
    out = []
    name = tid = grp = None
    for line in txt.splitlines():
        if line.startswith("#EXTINF"):
            tid = (re.search(r'tvg-id="([^"]*)"', line) or [None, ""])[1]
            grp = (re.search(r'group-title="([^"]*)"', line) or [None, ""])[1]
            name = line.rsplit(",", 1)[-1].strip()
        elif line and not line.startswith("#") and name:
            out.append({"name": name, "id": tid, "group": grp})
            name = None
    return out


PROVIDER = """
MX| AZTECA UNO HD|mx;MX| AZTECA 7 FHD|mx;MX| LAS ESTRELLAS HD|mx;MX| CANAL 5 HD|mx;MX| IMAGEN TV|mx;MX| ADN 40|mx;MX| A+|mx;
MX| MILENIO TV|mx;MX| FOROTV|mx;MX| NU9VE|mx;MX| CANAL 22|mx;MX| CANAL ONCE|mx;MX| TLNOVELAS|mx;MX| DISTRITO COMEDIA|mx;
MX| UNICABLE|mx;MX| TELEHIT|mx;MX| BANDAMAX|mx;MX| GOLDEN|mx;MX| GOLDEN EDGE|mx;MX| GOLDEN PLUS|mx;MX| DE PELICULA|mx;
MX| DE PELICULA CLASICO|mx;MX| CINE LATINO|mx;MX| CINECANAL|mx;MX| HBO|mx;MX| HBO 2|mx;MX| HBO PLUS|mx;MX| HBO FAMILY|mx;
MX| HBO SIGNATURE|mx;MX| HBO MUNDI|mx;MX| HBO POP|mx;MX| HBO XTREME|mx;MX| MAX PRIME|mx;MX| MAX UP|mx;MX| CINEMAX|mx;
MX| WARNER CHANNEL|mx;MX| TNT|mx;MX| TNT SERIES|mx;MX| TNT NOVELAS|mx;MX| SPACE|mx;MX| TCM|mx;MX| STAR CHANNEL|mx;MX| FX|mx;
MX| FXM|mx;MX| UNIVERSAL TV|mx;MX| STUDIO UNIVERSAL|mx;MX| SONY|mx;MX| AXN|mx;MX| AMC|mx;MX| A&E|mx;MX| LIFETIME|mx;
MX| E!|mx;MX| PARAMOUNT NETWORK|mx;MX| COMEDY CENTRAL|mx;MX| MTV|mx;MX| VH1|mx;MX| HISTORY|mx;MX| HISTORY 2|mx;
MX| DISCOVERY CHANNEL|mx;MX| DISCOVERY H&H|mx;MX| DISCOVERY KIDS|mx;MX| DISCOVERY TURBO|mx;MX| DISCOVERY WORLD|mx;
MX| DISCOVERY SCIENCE|mx;MX| DISCOVERY THEATER|mx;MX| ANIMAL PLANET|mx;MX| NAT GEO|mx;MX| NAT GEO WILD|mx;MX| TLC|mx;
MX| FOOD NETWORK|mx;MX| HGTV|mx;MX| INVESTIGATION DISCOVERY|mx;MX| CARTOON NETWORK|mx;MX| CARTOONITO|mx;MX| DISNEY CHANNEL|mx;
MX| DISNEY JUNIOR|mx;MX| NICKELODEON|mx;MX| NICK JR|mx;MX| BABY TV|mx;MX| ESPN|mx;MX| ESPN 2|mx;MX| ESPN 3|mx;MX| ESPN 4|mx;
MX| FOX SPORTS|mx;MX| FOX SPORTS 2|mx;MX| FOX SPORTS 3|mx;MX| TUDN|mx;MX| TVC DEPORTES|mx;MX| CLARO SPORTS|mx;MX| SKY SPORTS 1|mx;
MX| AFIZZIONADOS|mx;MX| CNN EN ESPAÑOL|mx;MX| CNN INTERNATIONAL|mx;MX| TELEMUNDO|mx;MX| UNIVISION|mx;MX| UNIMAS|mx;
MX| GALAVISION|mx;MX| PASIONES|mx;MX| TOONCAST|mx;MX| BOOMERANG|mx;MX| DISNEY XD|mx;MX| EL GOURMET|mx;MX| GOURMET|mx;
MX| SONY MOVIES|mx;MX| PARAMOUNT CHANNEL|mx;MX| UNIVERSAL CHANNEL|mx;MX| FOX CHANNEL|mx;MX| STAR PREMIUM|mx;MX| CINE MEXICANO|mx;
MX| CINELATINO|mx;MX| CANAL 6 MULTIMEDIOS|mx;MX| TELEFORMULA|mx;MX| EL FINANCIERO|mx;MX| CANAL 14|mx;MX| EXCELSIOR TV|mx;
PE| AMERICA TV|pe;PE| LATINA|pe;PE| ATV|pe;PE| PANAMERICANA|pe;PE| TV PERU|pe;PE| WILLAX|pe;PE| GOLPERU|pe;
PE| MOVISTAR DEPORTES|pe;PE| CANAL N|pe;PE| ATV+|pe;PE| GLOBAL TV|pe;PE| EXITOSA|pe;
CL| MEGA|cl;CL| CHILEVISION|cl;CL| CANAL 13|cl;CL| TVN|cl;CL| LA RED|cl;CL| TV+|cl;CL| 24 HORAS|cl;CL| TNT SPORTS|cl;CL| ESPN CHILE|cl;
AR| TELEFE|ar;AR| EL TRECE|ar;AR| AMERICA TV|ar;AR| TV PUBLICA|ar;AR| TN|ar;AR| C5N|ar;AR| TYC SPORTS|ar;AR| ESPN PREMIUM|ar;
AR| TNT SPORTS|ar;AR| NET TV|ar;CO| CARACOL|co;CO| RCN|co;CO| CANAL 1|co;CO| WIN SPORTS|co;
US| ESPN|us;US| CNN|us;US| FOX NEWS|us;US| HBO EAST|us;US| AMC|us;US| TNT|us;US| TBS|us;US| NBC|us;US| CBS|us;US| ABC|us;
US| DISNEY CHANNEL|us;ES| LA 1|es;ES| ANTENA 3|es;ES| TELECINCO|es;ES| LA SEXTA|es;ES| CUATRO|es;ES| MOVISTAR LALIGA|es;
LATAM| HBO F@MILY FHD|mx;LATAM| C1NEMAX HD|mx;★ WARNER TV ★|mx;MX: DISCOVERY H&H HEVC|mx;HBO FAMILY (MX)|mx;TNT +1|mx;
MX| ESPN2 FHD|mx;MX| FOX SPORTS PREMIUM|mx;MX| AZTECA 13|mx;MX| CANAL DE LAS ESTRELLAS|mx;MX| NATIONAL GEOGRAPHIC|mx
"""


def provider_list():
    out = []
    for item in PROVIDER.replace("\n", "").split(";"):
        if "|" not in item:
            continue
        name, c = item.rsplit("|", 1)
        out.append({"name": name.strip(), "id": "", "group": c.strip(), "country": c.strip()})
    return out


# ---------------------------------------------------------------- guías
GUIDES = [
    ("Guía FitoTV", "https://raw.githubusercontent.com/AdolfoMendozaM/fitotv/guia/fitotv.xml.gz", None),
    ("EPGTalk Latino", "https://raw.githubusercontent.com/acidjesuz/EPGTalk/master/Latino_guide.xml.gz", None),
    ("EPGTalk US", "https://raw.githubusercontent.com/acidjesuz/EPGTalk/master/US_guide.xml.gz", "us"),
] + [
    (f"epgshare01 {c}", f"https://epgshare01.online/epgshare01/epg_ripper_{c}.xml.gz", c[:2].lower())
    for c in ["MX1", "PE1", "CL1", "AR1", "CO1", "EC1", "US1", "ES1", "DO1", "CR1", "PA1", "SV1", "UY1",
              "DIRECTVSPORTS1", "RAKUTEN_ES1", "PLEX1", "DISTROTV1"]
]


def globetv():
    try:
        tok = os.environ.get("GITHUB_TOKEN", "")
        req = urllib.request.Request("https://api.github.com/repos/globetvapp/epg/contents", headers={"Authorization": f"Bearer {tok}"} if tok else {})
        items = json.loads(urllib.request.urlopen(req, timeout=60).read())
        want = {"mexico": "mx", "peru": "pe", "chile": "cl", "argentina": "ar", "colombia": "co", "ecuador": "ec",
                "venezuela": "ve", "spain": "es", "usa": "us", "unitedstates": "us", "latinamerica": None}
        out = []
        for it in items:
            if it["type"] != "dir":
                continue
            k = re.sub(r"[^a-z]", "", it["name"].lower())
            if k in want:
                req = urllib.request.Request(it["url"], headers={"Authorization": f"Bearer {tok}"} if tok else {})
                files = json.loads(urllib.request.urlopen(req, timeout=60).read())
                for f in files:
                    if f["name"].endswith((".xml", ".xml.gz")):
                        out.append((f"globetv {it['name']}/{f['name']}", f["download_url"], want[k]))
        say("globetvapp: carpetas útiles ->", len(out), "archivos")
        return out
    except Exception as e:
        say("globetvapp no disponible:", e)
        return []


def parse_guide(data):
    """canales: id -> nombres; con_prog: ids con programas entre ahora y 30 h."""
    now = time.time()
    lo, hi = now - 3600, now + 30 * 3600
    names = defaultdict(list)
    with_prog = defaultdict(int)
    stale = 0
    for ev, el in ET.iterparse(io.BytesIO(data), events=("end",)):
        if el.tag == "channel":
            cid = el.get("id") or ""
            for dn in el.findall("display-name"):
                if dn.text:
                    names[cid].append(dn.text.strip())
            el.clear()
        elif el.tag == "programme":
            st, sp = el.get("start", ""), el.get("stop", "")
            try:
                t0 = time.mktime(time.strptime(st[:14], "%Y%m%d%H%M%S"))
                t1 = time.mktime(time.strptime(sp[:14], "%Y%m%d%H%M%S"))
                if t1 > lo and t0 < hi:
                    with_prog[el.get("channel") or ""] += 1
                else:
                    stale += 1
            except Exception:
                pass
            el.clear()
    return names, with_prog


class Index:
    def __init__(self, label, country, names, with_prog):
        self.label, self.country = label, country
        self.ids = {}
        self.by_old = {}
        self.by_new = {}
        self.by_compact = {}
        self.by_v2 = {}
        self.tokens = []
        for cid, ns in names.items():
            if with_prog.get(cid, 0) == 0:
                continue
            self.ids[norm_id(cid)] = cid
            for n in ns:
                if n.strip().isdigit():
                    continue
                n2 = re.sub(r"^\d+\s+", "", n)
                for nn in {n, n2}:
                    k = key(nn, NOISE_NOW)
                    if k:
                        self.by_old.setdefault(k, cid)
                    k2 = key_new(nn)
                    if k2:
                        self.by_new.setdefault(k2, cid)
                        self.by_compact.setdefault(compact(k2), cid)
                    k3 = key_v2(nn)
                    if k3:
                        self.by_v2.setdefault(k3, cid)
                        self.by_v2.setdefault(compact(k3), cid)
                        self.by_v2.setdefault(no_article(k3), cid)
                        self.tokens.append(k3)


def match(ch, idx, level):
    """level 0: como hoy (nombre); 1: +id; 2: +nombre nuevo; 3: +sin espacios; 4: +alias"""
    name, hint = clean_name(ch["name"])
    if level == 0:
        k = key(name, NOISE_NOW)
        return bool(k) and k in idx.by_old
    if norm_id(ch.get("id", "")) and norm_id(ch["id"]) in idx.ids:
        return True
    k = key(name, NOISE_NOW)
    if k and k in idx.by_old:
        return True
    if level >= 2:
        k2 = key_new(name)
        if k2 and k2 in idx.by_new:
            return True
        if level >= 3 and k2 and compact(k2) in idx.by_compact:
            return True
        if level >= 4 and k2 in ALIAS:
            a = ALIAS[k2]
            if a in idx.by_new or compact(a) in idx.by_compact:
                return True
        if level >= 5:
            k3 = key_v2(ch["name"])
            if k3 and (k3 in idx.by_v2 or compact(k3) in idx.by_v2 or no_article(k3) in idx.by_v2):
                return True
            if level >= 6 and k3 and len(k3.replace(" ", "")) >= 4:
                pat = re.compile(r"(^| )" + re.escape(k3) + r"( |$)")
                hits = [t for t in idx.tokens if pat.search(t)]
                if len(set(hits)) == 1:
                    return True
    return False


def main():
    say("Guías públicas: cobertura con listas de prueba —", time.strftime("%Y-%m-%d %H:%M UTC", time.gmtime()))
    lists = {}
    for c in ["mx", "pe", "cl", "ar", "co", "ec", "ve", "us"]:
        ch = m3u(f"https://iptv-org.github.io/iptv/countries/{c}.m3u")
        for x in ch:
            x["country"] = c
        lists[f"iptv-org {c}"] = ch
    lists["estilo proveedor"] = provider_list()
    for k, v in lists.items():
        say(f"lista {k}: {len(v)} canales")

    guides = []
    for label, url, country in GUIDES + globetv():
        t0 = time.time()
        try:
            data = get(url, 240)
            names, wp = parse_guide(data)
            idx = Index(label, country, names, wp)
            say(f"guía {label}: {len(data) / 1e6:.1f} MB xml, {len(names)} canales, {len(idx.ids)} con programación vigente, {time.time() - t0:.0f} s")
            guides.append(idx)
        except Exception as e:
            say(f"guía {label}: NO DISPONIBLE ({e})")

    say("\n== Cobertura por forma de buscar (todas las guías) ==")
    levels = ["0 como hoy (solo EPGTalk, nombre)", "1 + id del canal", "2 + nombre mejorado", "3 + sin espacios", "4 + alias"]
    for lname, chans in lists.items():
        tot = len(chans) or 1
        today = sum(1 for c in chans if match(c, guides[0], 0)) if guides else 0
        row = [f"{lname}: como hoy {today}/{tot} ({100 * today // tot}%)"]
        for lv in [1, 2, 3, 4, 5, 6]:
            n = sum(1 for c in chans if any(match(c, g, lv) for g in guides))
            row.append(f"nivel {lv}: {n} ({100 * n // tot}%)")
        say(" | ".join(row))

    say("\n== Lo que aporta cada guía (nivel 6, canales que solo esa guía encuentra o que suma en orden) ==")
    for lname, chans in lists.items():
        found = set()
        parts = []
        for g in guides:
            new = {i for i, c in enumerate(chans) if i not in found and match(c, g, 6)}
            if new:
                parts.append(f"{g.label} +{len(new)}")
            found |= new
        say(f"{lname} ({len(found)}/{len(chans)}): " + ", ".join(parts))

    say("\n== Siguen sin guía (nivel 6) ==")
    for lname, chans in lists.items():
        miss = [c["name"] for c in chans if not any(match(c, g, 6) for g in guides)]
        say(f"-- {lname}: {len(miss)}")
        say("   " + " · ".join(miss[:220]))

    # Nombres de la guía parecidos a los que faltan del estilo proveedor, para armar alias.
    say("\n== Pistas: nombres en las guías que contienen palabras de los que faltan (estilo proveedor) ==")
    allnames = set()
    for g in guides:
        allnames |= set(g.by_new.keys())
    for c in lists["estilo proveedor"]:
        if any(match(c, g, 6) for g in guides):
            continue
        k = key_new(clean_name(c["name"])[0])
        words = [w for w in k.split() if len(w) > 2]
        hits = sorted(n for n in allnames if words and all(w in n for w in words))[:8]
        say(f"   {c['name']} [{k}] -> {hits}")


if __name__ == "__main__":
    main()
