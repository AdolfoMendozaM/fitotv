#!/usr/bin/env python3
"""Qué hay hoy en Cloudflare (solo nombres, tipos y fechas; nunca valores, código ni correos)."""
import json, os, urllib.request
T = os.environ["CLOUDFLARE_API_TOKEN"]; A = os.environ["CLOUDFLARE_ACCOUNT_ID"]
def get(p):
    r = urllib.request.Request(f"https://api.cloudflare.com/client/v4/accounts/{A}{p}", headers={"Authorization": f"Bearer {T}"})
    try:
        return json.load(urllib.request.urlopen(r, timeout=30))
    except urllib.error.HTTPError as e:
        return {"success": False, "status": e.code}
s = get("/workers/scripts")
print("Workers en la cuenta:")
for w in s.get("result") or []:
    print(f"  - {w.get('id')}: creado {w.get('created_on','')[:16]}, modificado {w.get('modified_on','')[:16]}")
for name in ("fitotv-portal", "fitotv-playlist"):
    print(f"\n## {name}")
    st = get(f"/workers/scripts/{name}/settings")
    if not st.get("success"):
        print(f"  (no se pudo leer: {st.get('status') or st.get('errors')})"); continue
    for b in st["result"].get("bindings", []):
        extra = b.get("service") or b.get("database_id", "")[:8] and "D1" or ""
        print(f"  binding {b.get('name')} · {b.get('type')}{' → ' + b['service'] if b.get('service') else ''}")
    dep = get(f"/workers/scripts/{name}/deployments")
    for d in ((dep.get("result") or {}).get("deployments") or [])[:6]:
        ann = d.get("annotations") or {}
        print(f"  despliegue {d.get('created_on','')[:19]} · {d.get('source','?')} · {ann.get('workers/triggered_by','')}")
    ver = get(f"/workers/scripts/{name}/versions?per_page=8")
    items = (ver.get("result") or {}).get("items") or []
    for v in items[:8]:
        md = v.get("metadata") or {}
        print(f"  versión {md.get('created_on','')[:19]} · origen {md.get('source','?')}")

# La lista pública: estado, cuántos canales y grupos (nunca direcciones).
import urllib.request as U
try:
    r = U.urlopen(U.Request("https://fitotv-playlist.adolfomendoza-mkt.workers.dev/playlist.m3u", headers={"User-Agent": "FitoTV/1.0 (Linux; Android TV)"}), timeout=30)
    txt = r.read().decode("utf-8", "replace")
    import re
    print(f"\n## Lista: HTTP {r.status} · tipo {r.headers.get('content-type')} · x-canales {r.headers.get('x-canales')}")
    print("  primera línea:", txt.splitlines()[0] if txt else "(vacía)")
    print("  canales:", txt.count("#EXTINF"), "· grupos:", sorted(set(re.findall(r'group-title="([^"]*)"', txt))))
    print("  nombres:", [l.rsplit(",", 1)[-1] for l in txt.splitlines() if l.startswith("#EXTINF")][:10])
except Exception as e:
    print("\n## Lista: no respondió:", getattr(e, "code", ""), type(e).__name__)
