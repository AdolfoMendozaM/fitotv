"""¿La Fuente contesta también con candado (https)? Solo lectura, con una cuenta que no existe (como
revisar_fuente.py) y sin escribir direcciones en el registro: solo puertos y resultados."""
import json, ssl, sys, urllib.error, urllib.request
from urllib.parse import urlparse

def filas(path):
    try:
        d = json.load(open(path))
        return d[0]["results"] if isinstance(d, list) else d.get("results", [])
    except Exception as e:
        print("no se pudo leer", path, type(e).__name__); return []

PUERTOS = ["443", "8443", "25463", "2053", "2083", "2087", "2096", "8080", "80"]
UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.0.0 Safari/537.36"
fuentes = filas(sys.argv[1])
if not fuentes: print("No hay fuentes activas."); sys.exit()
vistos = set()
for i, f in enumerate(fuentes, 1):
    u = urlparse(f["servidor"])
    host = u.hostname
    print(f"::add-mask::{host}")
    if host in vistos: continue
    vistos.add(host)
    puertos = PUERTOS + ([str(u.port)] if u.port and str(u.port) not in PUERTOS else [])
    print(f"Fuente {i}: la dirección que usan las teles va {'sin' if u.scheme == 'http' else 'con'} candado, puerto {'propio' if u.port else 'normal'}")
    for p in puertos:
        url = f"https://{host}{'' if p == '443' else ':' + p}/player_api.php?username=fitotvnoexiste&password=fitotvnoexiste"
        req = urllib.request.Request(url, headers={"User-Agent": UA, "Origin": "https://ejemplo.invalid"})
        try:
            with urllib.request.urlopen(req, timeout=10, context=ssl.create_default_context()) as r:
                cuerpo = r.read(400).decode("utf-8", "ignore")
                cors = r.headers.get("access-control-allow-origin") or "sin permiso"
                es = "cuenta de proveedor" if "user_info" in cuerpo else "otra cosa"
                print(f"  puerto {p}: CANDADO VÁLIDO · {r.status} · contesta {es} · permiso para webs: {cors}")
        except urllib.error.HTTPError as e:
            cors = e.headers.get("access-control-allow-origin") or "sin permiso"
            print(f"  puerto {p}: candado válido · HTTP {e.code} · permiso para webs: {cors}")
        except ssl.SSLCertVerificationError as e:
            print(f"  puerto {p}: tiene candado pero NO válido ({e.verify_message})")
        except ssl.SSLError as e:
            print(f"  puerto {p}: no habla con candado ({e.reason})")
        except Exception as e:
            print(f"  puerto {p}: no ({type(e).__name__}: {str(getattr(e, 'reason', e))[:60].replace(host, '(proveedor)')})")
