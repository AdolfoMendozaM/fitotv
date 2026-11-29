"""
¿Coinciden las guías entre sí? Para cada canal que aparece en varias guías (o en varias señales
de distintos países), compara la programación: misma hora, corrida una hora, u otra cosa.
"""
import gzip, io, os, re, time, unicodedata, urllib.request
import xml.etree.ElementTree as ET
from collections import defaultdict
from statistics import median

OUT = "guias"; os.makedirs(OUT, exist_ok=True)
LOG = open(f"{OUT}/reporte.txt", "w", encoding="utf-8")
def say(*a):
    s = " ".join(str(x) for x in a); print(s); LOG.write(s + "\n"); LOG.flush()

def get(url):
    req = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0 FitoTV"})
    d = urllib.request.urlopen(req, timeout=240).read()
    return gzip.decompress(d) if d[:2] == b"\x1f\x8b" else d

def fold(s):
    return "".join(c for c in unicodedata.normalize("NFD", s.lower()) if unicodedata.category(c) != "Mn")

NOISE = {"hd","fhd","sd","channel","canal","tv","latin","latino","latinoamerica","america","latam","panregional","mexico","mx","hd2"}
def key(n):
    n = fold(re.sub(r"[\(\[][^\)\]]*[\)\]]", " ", n))
    w = [x for x in re.split(r"[^a-z0-9+]+", n) if x and x not in NOISE]
    return " ".join(w)

def tkey(t):
    return re.sub(r"[^a-z0-9]", "", fold(t))[:28]

def ts(s):
    s = s.strip()
    t = time.strptime(s[:14], "%Y%m%d%H%M%S")
    base = time.mktime(t) - time.timezone
    m = re.search(r"([+-])(\d\d)(\d\d)$", s)
    if m:
        off = (int(m.group(2)) * 60 + int(m.group(3))) * 60
        base -= off if m.group(1) == "+" else -off
    return base

def load(label, url):
    data = get(url)
    now = time.time(); lo, hi = now - 6 * 3600, now + 30 * 3600
    names, progs = {}, defaultdict(list)
    for ev, el in ET.iterparse(io.BytesIO(data), events=("end",)):
        if el.tag == "channel":
            dn = el.find("display-name")
            if dn is not None and dn.text: names[el.get("id")] = dn.text.strip()
            el.clear()
        elif el.tag == "programme":
            try:
                a, b = ts(el.get("start")), ts(el.get("stop"))
                if b > lo and a < hi:
                    t = el.find("title")
                    progs[el.get("channel")].append((a, b, (t.text or "") if t is not None else ""))
            except Exception:
                pass
            el.clear()
    say(f"{label}: {len(names)} canales")
    return {cid: (n, sorted(progs[cid])) for cid, n in names.items() if len(progs[cid]) >= 4}

def country(cid, name):
    m = re.search(r"\.([a-z]{2})(?:@|$)", cid.lower())
    if m: return m.group(1)
    m = re.search(r"\(([^)]*)\)", name)
    return fold(m.group(1))[:12] if m else "?"

def offset(a, b):
    """Cuánto va corrida la señal b respecto a la a, por títulos iguales (minutos)."""
    idx = defaultdict(list)
    for s, _, t in b: idx[tkey(t)].append(s)
    diffs = []
    for s, _, t in a:
        k = tkey(t)
        if len(k) < 4 or k not in idx: continue
        d = min(idx[k], key=lambda x: abs(x - s)) - s
        if abs(d) <= 4 * 3600: diffs.append(d / 60)
    if len(diffs) < 3: return None, len(diffs)
    return median(diffs), len(diffs)

def main():
    say("Sincronía entre guías —", time.strftime("%Y-%m-%d %H:%M UTC", time.gmtime()))
    g = {"EPGTalk": load("EPGTalk Latino", "https://raw.githubusercontent.com/acidjesuz/EPGTalk/master/Latino_guide.xml.gz"),
         "FitoTV": load("Guía FitoTV", "https://raw.githubusercontent.com/AdolfoMendozaM/fitotv/guia/fitotv.xml.gz")}
    feeds = defaultdict(list)
    for src, chans in g.items():
        for cid, (n, p) in chans.items():
            k = key(n)
            if k: feeds[k].append((src, cid, n, p))
    buckets = defaultdict(list)
    pairs = 0
    for k, fs in feeds.items():
        if len(fs) < 2: continue
        ref = next((f for f in fs if f[0] == "EPGTalk"), None)
        if ref is None: continue
        for f in fs:
            if f is ref: continue
            off, n = offset(ref[3], f[3])
            pairs += 1
            if off is None: cls = "otra programación"
            elif abs(off) <= 5: cls = "igual"
            elif abs(abs(off) - 60) <= 5: cls = "corrida 1 hora"
            elif abs(abs(off) - 120) <= 5 or abs(abs(off) - 180) <= 5: cls = "corrida 2 o 3 horas"
            else: cls = f"corrida {round(off)} min"
            buckets[cls].append(f"{k} [{country(f[1], f[2])}] vs EPGTalk ({f[2]})")
    say(f"\nComparaciones (misma señal por nombre, EPGTalk contra cada señal de la guía FitoTV): {pairs}")
    for cls, items in sorted(buckets.items(), key=lambda x: -len(x[1])):
        say(f"- {cls}: {len(items)} ({100 * len(items) // max(pairs,1)}%)")
    for cls in ["corrida 1 hora", "corrida 2 o 3 horas", "otra programación"]:
        say(f"\nEjemplos — {cls}:")
        for x in buckets.get(cls, [])[:40]: say("   " + x)
    # Solo señales de México contra EPGTalk
    mx = [x for xs in buckets.values() for x in xs if "[mx]" in x]
    same_mx = [x for x in buckets.get("igual", []) if "[mx]" in x]
    say(f"\nSeñales de México en la guía FitoTV contra EPGTalk: {len(same_mx)} iguales de {len(mx)}")

main()
