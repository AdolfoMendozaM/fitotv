"""Prueba el servidor de cada Fuente con varios nombres de app y un usuario que no existe.
Solo imprime códigos (nunca direcciones)."""
import json, sys, urllib.request, urllib.error, ssl

AGENTES = {
    "FitoTV (el de la app)": "FitoTV/1.0 (Linux; Android TV)",
    "VLC": "VLC/3.0.20 LibVLC/3.0.20",
    "okhttp": "okhttp/4.12.0",
    "navegador": "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Safari/537.36",
}

def pedir(url, ua):
    req = urllib.request.Request(url, headers={"User-Agent": ua})
    try:
        with urllib.request.urlopen(req, timeout=12, context=ssl.create_default_context()) as r:
            cuerpo = r.read(4000)
            return r.status, cuerpo
    except urllib.error.HTTPError as e:
        return e.code, b""
    except Exception as e:
        return type(e).__name__, b""

def resumen(cuerpo):
    try:
        d = json.loads(cuerpo or b"null")
    except Exception:
        return "no es JSON" if cuerpo else "vacío"
    if isinstance(d, dict) and isinstance(d.get("user_info"), dict):
        return f"contestó como fuente (auth={d['user_info'].get('auth')})"
    return "JSON sin user_info"

data = json.load(open(sys.argv[1]))
filas = data[0]["results"] if isinstance(data, list) else data.get("results", [])
if not filas:
    print("No hay fuentes activas en la base."); sys.exit()
for i, f in enumerate(filas, 1):
    base = (f.get("servidor") or "").rstrip("/")
    print(f"::add-mask::{base}")
    print(f"Fuente {i}:")
    for nombre, ua in AGENTES.items():
        c1, b1 = pedir(f"{base}/player_api.php?username=fitotvnoexiste&password=fitotvnoexiste", ua)
        c2, _ = pedir(f"{base}/live/fitotvnoexiste/fitotvnoexiste/1.ts", ua)
        print(f"  {nombre:24} · api: {c1} {resumen(b1) if c1 == 200 else ''} · canal: {c2}")

# ----- Lo que dice la base (sin direcciones, usuarios ni contraseñas) -----
import datetime
def filas_de(path):
    try:
        d = json.load(open(path))
        return d[0]["results"] if isinstance(d, list) else d.get("results", [])
    except Exception as e:
        print("no se pudo leer", path, type(e).__name__); return []
def cuando(ms):
    if not ms: return "-"
    return datetime.datetime.fromtimestamp(int(ms) / 1000, datetime.timezone(datetime.timedelta(hours=-6))).strftime("%d/%m %H:%M")
if len(sys.argv) > 5:
    fs, cs, rs, us = (filas_de(p) for p in sys.argv[2:6])
    num = {}
    hosts = {}
    from urllib.parse import urlsplit
    for i, f in enumerate(fs, 1):
        num[f["id"]] = i
        u = urlsplit(f.get("servidor") or "")
        h = u.hostname or ""
        print(f"::add-mask::{h}")
        hosts.setdefault(h, i)
        tipo = "IP" if h.replace(".", "").isdigit() else "nombre"
        print(f"Fuente {i} (base): activa={f['activa']} estado={f['estado']} revisada={cuando(f['revisada'])} autorizacion={f['autorizacion'] or 'falta'} max={f['max_conexiones']} creada={cuando(f['creada'])} · {u.scheme} · servidor con {tipo} · puerto {'propio' if u.port else 'normal'} · mismo servidor que fuente {hosts[h]}")
    usadas = {}
    for x in us: usadas[x["cuenta_externa_id"]] = usadas.get(x["cuenta_externa_id"], 0) + 1
    for j, c in enumerate(cs, 1):
        print(f"Cuenta {j}: de la fuente {num.get(c['fuente_id'], '?')} · usuarios FitoTV con ella: {usadas.get(c['id'], 0)} · estado={c['estado']} · revisada={cuando(c['revisada'])} · cambiada={cuando(c['cambiada'])} · creada={cuando(c['creada'])} · vence={cuando(c['vence'])} · max={c['max_conexiones']}")
    ids = {c["id"]: j for j, c in enumerate(cs, 1)}
    for r in rs:
        print(f"Reproducción: cuenta {ids.get(r['cuenta_externa_id'], '?')} · {r['contenido'][:40]} · inicio {cuando(r['inicio'])} · último latido {cuando(r['latido'])}")
