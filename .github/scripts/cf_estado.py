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
