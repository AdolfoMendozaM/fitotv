"""Revisa todos los canales activos de la Fuente Autorizada (solo lectura).

Junta tres cosas por canal: lo que dice el portal de su señal, lo último que avisaron las teles al
reproducirlo y una prueba desde GitHub (lista + primer pedazo de video). Solo imprime nombres, números,
fechas y códigos: nunca links ni servidores. Ojo: GitHub está en EE. UU.; un canal que solo se ve en
México puede fallar aquí y verse bien en las teles.
"""
import json, sys, ssl, datetime, urllib.request, urllib.error, urllib.parse
from concurrent.futures import ThreadPoolExecutor

filas = json.load(open(sys.argv[1]))[0]["results"]
ctx = ssl.create_default_context()
UA = "FitoTV/1.0 (Linux; Android TV)"
MX = datetime.timezone(datetime.timedelta(hours=-6))

def cuando(ms):
    if not ms: return "nunca"
    return datetime.datetime.fromtimestamp(ms / 1000, MX).strftime("%d/%m %H:%M")

def pedir(u, rango=False):
    h = {"User-Agent": UA}
    if rango: h["Range"] = "bytes=0-4095"
    try:
        r = urllib.request.urlopen(urllib.request.Request(u, headers=h), timeout=10, context=ctx)
        return r.status, r.read(65536), r.geturl()
    except urllib.error.HTTPError as e:
        return e.code, b"", u
    except Exception as e:
        return type(e).__name__, b"", u

def primera_linea(texto):
    for l in texto.splitlines():
        l = l.strip()
        if l and not l.startswith("#"): return l
    return None

def probar(u):
    """«ok», o en qué paso se cae: lista, sublista o video."""
    st, cuerpo, final = pedir(u.strip())
    if st not in (200, 206): return f"la lista contestó {st}"
    t = cuerpo.decode("utf-8", "replace")
    if not t.lstrip().startswith("#EXTM3U"):
        return "ok (video directo)" if cuerpo else "contestó vacío"
    sig = primera_linea(t)
    if not sig: return "lista sin video"
    sig = urllib.parse.urljoin(final, sig)
    if "#EXT-X-STREAM-INF" in t:  # lista maestra: entra a la primera calidad
        st, cuerpo, final = pedir(sig)
        if st not in (200, 206): return f"la calidad contestó {st}"
        t2 = cuerpo.decode("utf-8", "replace")
        sig = primera_linea(t2)
        if not sig: return "calidad sin pedazos de video"
        sig = urllib.parse.urljoin(final, sig)
    st, cuerpo, _ = pedir(sig, rango=True)
    if st not in (200, 206): return f"el video contestó {st}"
    return "ok" if cuerpo else "video vacío"

with ThreadPoolExecutor(6) as ex:
    pruebas = list(ex.map(lambda f: probar(f["url"] or ""), filas))

def estado_teles(f):
    ok, falla = f.get("tele_ok") or 0, f.get("tele_falla") or 0
    if not ok and not falla: return "sin avisos", 0
    if falla > ok: return f"FALLÓ {cuando(falla)} ({f.get('tele_falla_detalle') or ''}); se vio bien {cuando(ok)}", 2
    return f"se vio bien {cuando(ok)}", 0

malos, buenos = [], []
for f, p in zip(filas, pruebas):
    teles, grave = estado_teles(f)
    portal = f["senal"] + (f" ({f['senal_detalle']})" if f.get("senal_detalle") else "")
    linea = f"{f.get('cat') or 'Otros'} · {f['nombre']} | portal: {portal}, revisado {cuando(f.get('revisado'))} | teles: {teles} | desde GitHub: {p}"
    (malos if grave or not p.startswith("ok") or f["senal"] == "falla" else buenos).append(linea)

print(f"== Canales activos: {len(filas)} · con algo raro: {len(malos)} · bien: {len(buenos)}")
print("\n== CON ALGO RARO")
for l in malos: print(" - " + l)
print("\n== BIEN")
for l in buenos: print(" - " + l)
