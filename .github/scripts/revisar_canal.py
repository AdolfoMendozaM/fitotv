"""Revisa por qué un canal contesta 403. Solo imprime nombres y códigos: nunca links."""
import json, sys, time, urllib.request, urllib.error, urllib.parse, re, ssl, datetime

filas = json.load(open(sys.argv[1]))[0]["results"]
UAS = [
    ("app FitoTV", "FitoTV/1.0 (Linux; Android TV)", False),
    ("Chrome", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36", False),
    ("VLC", "VLC/3.0.21 LibVLC/3.0.21", False),
    ("Chrome + referer", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0 Safari/537.36", True),
]
ctx = ssl.create_default_context()

def firma(u):
    q = urllib.parse.parse_qs(urllib.parse.urlsplit(u).query)
    txt = urllib.parse.unquote(u)
    for m in re.finditer(r"(?:exp|expires|e|validto|end)=(\d{10})", txt):
        t = int(m.group(1))
        return "vence " + datetime.datetime.fromtimestamp(t, datetime.UTC).strftime("%Y-%m-%d %H:%M UTC") + (" (YA VENCIÓ)" if t < time.time() else " (vigente)")
    claves = [k for k in q if k.lower() in ("token", "hdnts", "hdnea", "auth", "sig", "signature", "st", "wmsauthsign", "key")]
    return ("trae firma: " + ", ".join(claves)) if claves else "sin firma en el link"

def probar(u, ua, ref):
    h = {"User-Agent": ua}
    if ref:
        p = urllib.parse.urlsplit(u)
        h["Referer"] = f"{p.scheme}://{p.netloc}/"
        h["Origin"] = f"{p.scheme}://{p.netloc}"
    try:
        r = urllib.request.urlopen(urllib.request.Request(u, headers=h), timeout=12, context=ctx)
        cuerpo = r.read(2048)
        return r.status, r.headers.get("content-type", ""), r.headers.get("server", ""), cuerpo
    except urllib.error.HTTPError as e:
        cuerpo = e.read(2048) if e.fp else b""
        return e.code, e.headers.get("content-type", ""), e.headers.get("server", ""), cuerpo
    except Exception as e:
        return "sin respuesta", type(e).__name__, "", b""

for f in filas:
    u = f["url"] or ""
    print(f"\n== {f['nombre']} · señal en el portal: {f['senal']} · {f['senal_detalle'] or ''}")
    p = urllib.parse.urlsplit(u)
    print(f"   link: {p.scheme}, {'con puerto propio' if p.port else 'puerto normal'}, {'IP' if re.fullmatch(r'[\d.]+', p.hostname or '') else 'dominio'}, termina en {p.path.rsplit('.', 1)[-1][:6] if '.' in p.path else '(sin extensión)'}, {firma(u)}")
    for nombre, ua, ref in UAS:
        st, tipo, server, cuerpo = probar(u, ua, ref)
        extra = ""
        t = cuerpo[:2048].decode("utf-8", "replace")
        m = re.search(r"<title>(.{0,60})</title>", t, re.I)
        if m: extra = f" · página: «{m.group(1).strip()}»"
        elif t.lstrip().startswith("#EXTM3U"): extra = " · lista HLS"
        print(f"   {nombre:17} → {st} · {tipo[:40]} · servidor: {server[:30]}{extra}")
