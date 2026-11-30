#!/usr/bin/env python3
"""
¿Qué tanto cambia la lista? La baja cada 5 minutos durante media hora y cuenta, por nombre de canal,
cuántas direcciones cambiaron. Al final prueba las direcciones viejas contra las nuevas para saber
si una copia de hace media hora todavía sirve. No escribe direcciones, solo conteos y nombres.
"""
import hashlib, os, re, sys, time, urllib.parse
from collections import Counter
sys.path.insert(0, os.path.dirname(__file__))
import requests
import revisar_canales as rc

ROUNDS = int(os.environ.get("RONDAS", "7"))
EVERY = int(os.environ.get("CADA", "300"))

def snapshot(u):
    r = requests.get(u, headers={"User-Agent": rc.APP_UA}, timeout=120)
    chans = [c for c in rc.parse(r.text) if not c["vod"]]
    meta = {k: r.headers.get(k, "") for k in ("last-modified", "etag", "cache-control", "age", "expires")}
    return chans, meta

def tokens(chans):
    now = time.time()
    kinds = Counter()
    ttl = []
    for c in chans:
        q = urllib.parse.parse_qs(urllib.parse.urlparse(c["line"].split("|")[0]).query)
        for k, vs in q.items():
            kl = k.lower()
            if any(t in kl for t in ("token", "auth", "sign", "hash", "key", "md5", "hdnts", "st", "e", "exp")):
                kinds[kl] += 1
            for v in vs:
                if v.isdigit() and len(v) in (10, 13):
                    t = int(v) / (1000 if len(v) == 13 else 1)
                    if now - 86400 * 3 < t < now + 86400 * 3:
                        ttl.append((t - now) / 3600)
        for m in re.finditer(r"(?<!\d)(1[6-9]\d{8})(?!\d)", c["line"]):
            t = int(m.group(1))
            if now - 86400 * 3 < t < now + 86400 * 3:
                ttl.append((t - now) / 3600)
    return kinds, ttl

def main():
    urls = [u.strip() for u in os.environ.get("GUIA_LISTAS", "").splitlines() if u.strip().startswith("http")]
    for u in urls:
        print(f"## Lista {hashlib.sha256(u.encode()).hexdigest()[:8]}")
        first, meta = snapshot(u)
        print(f"Encabezados de la lista: {meta}")
        kinds, ttl = tokens(first)
        print(f"Parámetros tipo llave en las direcciones: {dict(kinds.most_common(10))}")
        if ttl:
            ttl.sort()
            print(f"Fechas dentro de las direcciones (horas desde ahora): mín {ttl[0]:.1f}, mediana {ttl[len(ttl)//2]:.1f}, máx {ttl[-1]:.1f} ({len(ttl)} valores)")
        base = {rc.fold(c["name"]): c for c in first}
        print(f"Ronda 0: {len(first)} canales")
        last = first
        for i in range(1, ROUNDS):
            time.sleep(EVERY)
            cur, meta = snapshot(u)
            by = {rc.fold(c["name"]): c for c in cur}
            same_name = [n for n in by if n in base]
            changed = [n for n in same_name if by[n]["line"] != base[n]["line"]]
            gone = [n for n in base if n not in by]
            new = [n for n in by if n not in base]
            print(f"Ronda {i} (+{i*EVERY//60} min): {len(cur)} canales; contra la ronda 0: {len(changed)} cambiaron de dirección, "
                  f"{len(gone)} ya no están, {len(new)} nuevos. last-modified={meta.get('last-modified','')}")
            if changed:
                print("   Cambiaron: " + "; ".join(sorted(changed)[:40]))
            last = cur
        # ¿Sirve la copia vieja?
        by = {rc.fold(c["name"]): c for c in last}
        pairs = [(base[n], by[n]) for n in base if n in by and base[n]["line"] != by[n]["line"]]
        print(f"Canales con dirección distinta a la de hace {(ROUNDS-1)*EVERY//60} min: {len(pairs)}")
        res = Counter()
        for old, new in pairs[:60]:
            o = rc.probe(*rc.app_request(old))
            n = rc.probe(*rc.app_request(new))
            res[("vieja " + ("sirve" if o[0] else "falla"), "nueva " + ("sirve" if n[0] else "falla"))] += 1
            print(f"   {old['name']}: vieja {o[1]} · nueva {n[1]}")
        print("Resumen copia vieja vs nueva: " + ", ".join(f"{a}/{b}: {k}" for (a, b), k in res.items()))

if __name__ == "__main__":
    main()
