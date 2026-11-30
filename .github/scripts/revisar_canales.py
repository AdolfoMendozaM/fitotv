#!/usr/bin/env python3
"""
Revisa, canal por canal, si las listas de Fito (secreto GUIA_LISTAS) se pueden ver: baja la lista,
pide cada canal como lo pide la app y, si falla, lo vuelve a pedir con los encabezados que trae la
lista y con un navegador común, para saber si el problema es del canal o de FitoTV.

Nunca escribe direcciones (de listas ni de canales): solo nombres, grupos y qué pasó.
Si la lista vive en GitHub, compara con la versión de hace unos días y dice qué canales cambiaron.
"""
import calendar
import concurrent.futures as cf
import hashlib
import json
import os
import re
import sys
import time
import urllib.parse
from collections import Counter, defaultdict

import requests

APP_UA = "FitoTV/1.0 (Linux; Android TV)"
BROWSER_UA = ("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
              "(KHTML, like Gecko) Chrome/130.0 Safari/537.36")
VLC_UA = "VLC/3.0.20 LibVLC/3.0.20"
ATTR = re.compile(r'([A-Za-z0-9_-]+)\s*=\s*"([^"]*)"')
MOVIE_EXT = (".mp4", ".mkv", ".avi", ".mov", ".m4v", ".wmv", ".webm")
TIMEOUT = (8, 12)
requests.packages.urllib3.disable_warnings()


def short(s):
    return hashlib.sha256(s.encode()).hexdigest()[:6]


def display_name(line):
    q = False
    for i, ch in enumerate(line):
        if ch == '"':
            q = not q
        elif ch == "," and not q:
            return line[i + 1:].strip() or None
    return None


def is_vod(url, ttype):
    t = ttype.strip().lower()
    if t in ("movie", "movies", "vod", "film", "series", "serie", "tvshow", "show"):
        return True
    path = url.split("?", 1)[0].split("|", 1)[0].lower()
    return "/series/" in path or "/movie/" in path or path.endswith(MOVIE_EXT)


def parse(text):
    """Como M3uParser.kt, pero guardando además todo lo que la app hoy no lee."""
    out = []
    cur = {}
    for raw in text.splitlines():
        line = raw.strip().lstrip("﻿")
        if not line:
            continue
        low = line.lower()
        if low.startswith("#extinf"):
            a = {k.lower(): v for k, v in ATTR.findall(line)}
            cur = {"attrs": a, "name": display_name(line), "vlc": {}, "kodi": [], "exthttp": None, "grp": ""}
        elif low.startswith("#extgrp:"):
            cur.setdefault("grp", line.split(":", 1)[1].strip())
        elif low.startswith("#extvlcopt:"):
            k, _, v = line.split(":", 1)[1].partition("=")
            cur.setdefault("vlc", {})[k.strip().lower()] = v.strip()
        elif low.startswith("#kodiprop:"):
            cur.setdefault("kodi", []).append(line.split(":", 1)[1].strip())
        elif low.startswith("#exthttp:"):
            try:
                cur["exthttp"] = json.loads(line.split(":", 1)[1])
            except Exception:
                cur["exthttp"] = {}
        elif line.startswith("#"):
            continue
        elif "://" in line[:10]:
            a = cur.get("attrs", {})
            name = (cur.get("name") or a.get("tvg-name") or line.rsplit("/", 1)[-1]).strip() or "Canal"
            group = (a.get("group-title") or cur.get("grp") or "").strip() or "Sin grupo"
            out.append({
                "name": name, "group": group, "line": line, "attrs": a,
                "vlc": cur.get("vlc", {}), "kodi": cur.get("kodi", []), "exthttp": cur.get("exthttp"),
                "vod": is_vod(line, a.get("tvg-type") or a.get("type") or ""),
            })
            cur = {}
    return out


def app_request(ch):
    """Lo que hace hoy la app: la línea tal cual, su user-agent y referer de #EXTVLCOPT."""
    ua = ch["attrs"].get("user-agent") or ch["vlc"].get("http-user-agent") or APP_UA
    h = {"User-Agent": ua}
    if ch["vlc"].get("http-referrer"):
        h["Referer"] = ch["vlc"]["http-referrer"]
    return ch["line"], h


def full_request(ch, ua=None):
    """Lo que trae la lista completa: encabezados después de "|", #EXTVLCOPT y #EXTHTTP."""
    url, _, extra = ch["line"].partition("|")
    h = {}
    for k, v in ch["vlc"].items():
        if k == "http-user-agent":
            h["User-Agent"] = v
        elif k == "http-referrer":
            h["Referer"] = v
        elif k == "http-origin":
            h["Origin"] = v
    if isinstance(ch.get("exthttp"), dict):
        for k, v in ch["exthttp"].items():
            h[str(k)] = str(v)
    if extra:
        for part in extra.split("&"):
            k, _, v = part.partition("=")
            if k.strip():
                h[k.strip()] = urllib.parse.unquote(v.strip())
    norm = {}
    for k, v in h.items():
        kl = k.lower()
        norm[{"user-agent": "User-Agent", "referer": "Referer", "referrer": "Referer", "origin": "Origin",
              "cookie": "Cookie"}.get(kl, k)] = v
    if ua:
        norm["User-Agent"] = ua
    norm.setdefault("User-Agent", APP_UA)
    return url, norm


import threading
GAP = float(os.environ.get("GAP", "1.0"))
_host_lock = defaultdict(threading.Lock)
_host_next = defaultdict(float)
LIMITED = defaultdict(list)  # servidor -> encabezados de las respuestas 429


def wait_turn(url):
    host = urllib.parse.urlparse(url).netloc
    with _host_lock[host]:
        now = time.time()
        t = max(now, _host_next[host])
        _host_next[host] = t + GAP
    if t > now:
        time.sleep(t - now)


def get(url, headers, limit=200_000, polite=True):
    if polite:
        wait_turn(url)
    r = requests.get(url, headers=headers, timeout=TIMEOUT, stream=True, allow_redirects=True, verify=False)
    body = b""
    t0 = time.time()
    try:
        for chunk in r.iter_content(16384):
            body += chunk
            if len(body) >= limit or time.time() - t0 > 10:
                break
    finally:
        r.close()
    return r, body


def kind_of(body, ctype):
    head = body[:600].lstrip()
    if head.startswith(b"#EXTM3U"):
        return "hls"
    if b"<MPD" in body[:2000]:
        return "dash"
    if body[:1] == b"\x47" and (len(body) < 189 or body[188:189] == b"\x47"):
        return "ts"
    if b"ftyp" in body[:16] or b"moof" in body[:64]:
        return "mp4"
    if body[:4] == b"\x89PNG" or body[:3] == b"\xff\xd8\xff" or body[:4] == b"GIF8":
        return "imagen"
    if head[:15].lower().startswith((b"<!doctype", b"<html")):
        return "html"
    if "mpegurl" in ctype:
        return "hls"
    return "otro"


def segment_kind(body):
    if body[:1] == b"\x47":
        return "ts"
    i = body.find(b"\x47", 0, 4096)
    if i > 0 and body[i + 188:i + 189] == b"\x47":
        return "ts-disfrazado"  # trae basura al inicio (p. ej. una imagen) antes del video
    if b"ftyp" in body[:16] or b"moof" in body[:64] or b"styp" in body[:16]:
        return "fmp4"
    if body[:3] == b"ID3":
        return "aac"
    if body[:4] == b"\x89PNG" or body[:3] == b"\xff\xd8\xff":
        return "imagen"
    return "otro"


def probe(url, headers):
    """Devuelve (ok, detalle)."""
    if not url.lower().startswith(("http://", "https://")):
        return False, "protocolo " + url.split(":", 1)[0]
    try:
        r, body = get(url, headers)
    except requests.exceptions.ConnectTimeout:
        return False, "no contesta (tiempo)"
    except requests.exceptions.ReadTimeout:
        return False, "contesta pero no manda nada"
    except requests.exceptions.SSLError:
        return False, "certificado"
    except requests.exceptions.ConnectionError as e:
        s = str(e)
        if "Name or service not known" in s or "NameResolution" in s or "nodename" in s:
            return False, "el servidor ya no existe (DNS)"
        if "refused" in s.lower():
            return False, "conexión rechazada"
        return False, "conexión cortada"
    except requests.exceptions.InvalidURL:
        return False, "dirección inválida"
    except Exception as e:
        return False, type(e).__name__
    if r.status_code == 429:
        keep = {k: v[:80] for k, v in r.headers.items() if k.lower() in (
            "retry-after", "server", "x-ratelimit-limit", "x-ratelimit-remaining", "x-ratelimit-reset",
            "ratelimit-limit", "ratelimit-remaining", "ratelimit-reset", "ratelimit-policy", "cf-ray", "via", "x-cache")}
        keep["cuerpo"] = re.sub(r"https?://\S+", "<dir>", body[:120].decode("utf-8", "replace"))
        LIMITED[short(urllib.parse.urlparse(url).netloc)].append(keep)
    if r.status_code >= 400:
        return False, f"HTTP {r.status_code}"
    if not body:
        return False, "respuesta vacía"
    k = kind_of(body, r.headers.get("content-type", "").lower())
    if k == "hls":
        return probe_hls(r.url, body.decode("utf-8", "replace"), headers, 0)
    if k == "dash":
        txt = body.decode("utf-8", "replace")
        if "ContentProtection" in txt:
            return False, "DASH con DRM"
        return True, "DASH"
    if k in ("ts", "mp4"):
        return True, k
    if k == "html":
        return False, "página web, no video"
    if k == "imagen":
        return False, "manda una imagen"
    return True, f"otro ({r.headers.get('content-type','?')[:30]})"


def probe_hls(base, text, headers, depth):
    lines = [l.strip() for l in text.splitlines() if l.strip()]
    if "#EXT-X-STREAM-INF" in text:
        variants = []
        for i, l in enumerate(lines):
            if l.startswith("#EXT-X-STREAM-INF") and i + 1 < len(lines) and not lines[i + 1].startswith("#"):
                variants.append(urllib.parse.urljoin(base, lines[i + 1]))
        if not variants or depth > 2:
            return False, "HLS sin calidades"
        try:
            r, body = get(variants[0], headers)
        except Exception:
            return False, "HLS: la calidad no contesta"
        if r.status_code >= 400:
            return False, f"HLS: calidad HTTP {r.status_code}"
        return probe_hls(r.url, body.decode("utf-8", "replace"), headers, depth + 1)
    if "METHOD=SAMPLE-AES" in text:
        return False, "HLS con DRM"
    segs = [urllib.parse.urljoin(base, l) for l in lines if not l.startswith("#")]
    if not segs:
        return False, "HLS sin pedazos (canal apagado)"
    seg = segs[max(0, len(segs) - 3)] if "#EXT-X-ENDLIST" not in text else segs[0]
    try:
        r, body = get(seg, headers, 70_000)
    except Exception:
        return False, "HLS: el video no contesta"
    if r.status_code >= 400:
        return False, f"HLS: video HTTP {r.status_code}"
    sk = segment_kind(body)
    if sk in ("imagen", "ts-disfrazado"):
        return True, f"HLS ({sk})"
    return True, "HLS " + sk


def check(ch):
    url, h = app_request(ch)
    ok, det = probe(url, h)
    res = {"app_ok": ok, "app": det}
    if ok:
        return res
    furl, fh = full_request(ch)
    if (furl, fh) != (url, h):
        res["full_ok"], res["full"] = probe(furl, fh)
    for tag, ua in (("browser", BROWSER_UA), ("vlc", VLC_UA)):
        u2, h2 = full_request(ch, ua)
        res[tag + "_ok"], res[tag] = probe(u2, h2)
    return res


def rate_test(url, headers, say):
    """Pide la misma lista del canal cada 0.25 s hasta que el servidor diga 429 (máximo 40)."""
    host = short(urllib.parse.urlparse(url).netloc)
    t0 = time.time()
    for i in range(1, 41):
        try:
            r, body = get(url, headers, 4000, polite=False)
            code = r.status_code
        except Exception as e:
            code = type(e).__name__
        if code == 429:
            ra = r.headers.get("retry-after", "?")
            say(f"  Servidor {host}: en ráfaga (4 por segundo) aguantó {i-1} pedidos en {time.time()-t0:.1f} s; luego 429 (Retry-After: {ra})")
            return ra
        time.sleep(0.25)
    say(f"  Servidor {host}: aguantó 40 pedidos seguidos a 4 por segundo sin 429")
    return None


def steady_test(url, headers, say, every, n=24):
    host = short(urllib.parse.urlparse(url).netloc)
    for i in range(1, n + 1):
        try:
            r, _ = get(url, headers, 4000, polite=False)
            code = r.status_code
        except Exception as e:
            code = type(e).__name__
        if code == 429:
            say(f"  Servidor {host}: a 1 pedido cada {every} s, 429 en el pedido {i}")
            return
        time.sleep(every)
    say(f"  Servidor {host}: a 1 pedido cada {every} s, {n} pedidos sin 429")


# ------------------------------------------------------------- historia en GitHub

def github_source(u):
    p = urllib.parse.urlparse(u)
    parts = [x for x in p.path.split("/") if x]
    if p.netloc == "raw.githubusercontent.com" and len(parts) >= 4:
        o, r = parts[0], parts[1]
        rest = parts[2:]
        if rest[0] == "refs" and len(rest) > 3 and rest[1] == "heads":
            return ("repo", o, r, rest[2], "/".join(rest[3:]))
        return ("repo", o, r, rest[0], "/".join(rest[1:]))
    if p.netloc == "github.com" and len(parts) >= 5 and parts[2] in ("raw", "blob"):
        return ("repo", parts[0], parts[1], parts[3], "/".join(parts[4:]))
    if p.netloc == "gist.githubusercontent.com" and len(parts) >= 2:
        return ("gist", parts[1], None, None, parts[-1])
    return None


def gh(path):
    h = {"Accept": "application/vnd.github+json"}
    if os.environ.get("GITHUB_TOKEN"):
        h["Authorization"] = "Bearer " + os.environ["GITHUB_TOKEN"]
    r = requests.get("https://api.github.com" + path, headers=h, timeout=30)
    r.raise_for_status()
    return r.json()


def history(u, days=(2, 5, 10)):
    """Versiones anteriores de la lista si vive en GitHub: [(fecha, texto)]."""
    src = github_source(u)
    if not src:
        return None, []
    out = []
    if src[0] == "repo":
        _, o, r, ref, path = src
        commits = gh(f"/repos/{o}/{r}/commits?sha={urllib.parse.quote(ref)}&path={urllib.parse.quote(path)}&per_page=100")
        dates = [c["commit"]["committer"]["date"] for c in commits]
        now = time.time()
        for d in days:
            limit = now - d * 86400
            old = next((c for c in commits if calendar.timegm(time.strptime(c["commit"]["committer"]["date"], "%Y-%m-%dT%H:%M:%SZ")) <= limit), None)
            if old:
                txt = requests.get(f"https://raw.githubusercontent.com/{o}/{r}/{old['sha']}/{path}", timeout=60).text
                out.append((old["commit"]["committer"]["date"], d, txt))
        return dates, out
    _, gid, _, _, fname = src
    commits = gh(f"/gists/{gid}/commits?per_page=100")
    dates = [c["committed_at"] for c in commits]
    now = time.time()
    for d in days:
        limit = now - d * 86400
        old = next((c for c in commits if calendar.timegm(time.strptime(c["committed_at"], "%Y-%m-%dT%H:%M:%SZ")) <= limit), None)
        if old:
            g = gh(f"/gists/{gid}/{old['version']}")
            f = next(iter(g["files"].values()))
            out.append((old["committed_at"], d, f.get("content", "")))
    return dates, out


def fold(s):
    import unicodedata
    s = unicodedata.normalize("NFKD", s.lower())
    return re.sub(r"[^a-z0-9]+", " ", "".join(c for c in s if not unicodedata.combining(c))).strip()


# ------------------------------------------------------------- principal

def main():
    urls = list(dict.fromkeys(u.strip() for u in os.environ.get("GUIA_LISTAS", "").splitlines() if u.strip().startswith("http")))
    rep = []

    def say(s=""):
        print(s)
        rep.append(s)

    say(f"# Revisión de canales ({time.strftime('%Y-%m-%d %H:%M UTC', time.gmtime())})")
    say("Desde un servidor de GitHub en EE. UU.: un canal que solo se ve en México puede salir mal aquí.")
    say(f"Cada servidor recibe un pedido cada {GAP} s como máximo (sin ráfagas).")
    for u in urls:
        code = hashlib.sha256(u.encode()).hexdigest()[:24]
        src = github_source(u)
        say()
        say(f"## Lista {code[:8]} ({'en GitHub' if src else 'fuera de GitHub'})")
        try:
            text = requests.get(u, headers={"User-Agent": APP_UA}, timeout=120).text
        except Exception as e:
            say(f"No se pudo bajar la lista: {type(e).__name__}")
            continue
        chans = parse(text)
        live = [c for c in chans if not c["vod"]]
        feats = Counter()
        for c in live:
            if "|" in c["line"]:
                feats["encabezados después de |"] += 1
            if c["kodi"]:
                feats["#KODIPROP (DRM / inputstream)"] += 1
            if c["exthttp"] is not None:
                feats["#EXTHTTP"] += 1
            for k in c["vlc"]:
                feats["#EXTVLCOPT " + k] += 1
            path = c["line"].split("|")[0].split("?")[0].lower()
            if path.endswith(".mpd"):
                feats[".mpd (DASH)"] += 1
            if not c["line"].lower().startswith(("http://", "https://")):
                feats["no http"] += 1
        say(f"Canales en vivo: {len(live)} (de {len(chans)} entradas)")
        if feats:
            say("Cosas especiales en la lista: " + ", ".join(f"{k}: {v}" for k, v in feats.most_common()))

        # Cambios recientes (si la lista vive en GitHub).
        try:
            dates, olds = history(u)
        except Exception as e:
            dates, olds = None, []
            say(f"(No se pudo ver la historia: {type(e).__name__})")
        if dates is not None:
            say(f"Cambios de la lista en GitHub (más nuevos primero): {', '.join(d[:16] for d in dates[:12])}")
        now_by = defaultdict(list)
        for c in live:
            now_by[fold(c["name"])].append(c["line"])
        for when, days, txt in olds:
            old = [c for c in parse(txt) if not c["vod"]]
            old_by = defaultdict(list)
            for c in old:
                old_by[fold(c["name"])].append(c["line"])
            gone = sorted(n for n in old_by if n not in now_by)
            changed = sorted(n for n in old_by if n in now_by and set(old_by[n]) != set(now_by[n]))
            new = sorted(n for n in now_by if n not in old_by)
            say(f"Contra la versión de hace {days} días ({when[:16]}): {len(old)} canales entonces; "
                f"{len(gone)} ya no están, {len(changed)} cambiaron de dirección, {len(new)} nuevos")
            if gone:
                say("  Ya no están: " + "; ".join(gone[:80]))
            if changed:
                say("  Cambiaron de dirección: " + "; ".join(changed[:80]))

        t0 = time.time()
        with cf.ThreadPoolExecutor(48) as ex:
            results = list(ex.map(check, live))
        say(f"Revisados en {time.time()-t0:.0f} s")
        okc = sum(1 for r in results if r["app_ok"])
        say(f"**Se ven como los pide FitoTV: {okc} de {len(live)}**")
        fixable = [(c, r) for c, r in zip(live, results) if not r["app_ok"] and (r.get("full_ok") or r.get("browser_ok") or r.get("vlc_ok"))]
        dead = [(c, r) for c, r in zip(live, results) if not r["app_ok"] and not (r.get("full_ok") or r.get("browser_ok") or r.get("vlc_ok"))]
        say(f"Fallan en FitoTV pero el canal SÍ funciona de otra forma: {len(fixable)}")
        for c, r in fixable:
            how = [k for k in ("full", "browser", "vlc") if r.get(k + "_ok")]
            say(f"  - {c['name']} [{c['group']}] · FitoTV: {r['app']} · funciona con: {', '.join(how)} ({r.get(how[0])})")
        say(f"Caídos para todos (el canal no responde): {len(dead)}")
        why = Counter(r["app"] for _, r in dead)
        say("  Por qué: " + ", ".join(f"{k}: {v}" for k, v in why.most_common()))
        hosts = Counter(short(urllib.parse.urlparse(c["line"]).netloc) for c, _ in dead)
        say("  Servidores con más caídos: " + ", ".join(f"{h}: {n}" for h, n in hosts.most_common(6)))
        for c, r in dead:
            say(f"  - {c['name']} [{c['group']}] · {r['app']} · servidor {short(urllib.parse.urlparse(c['line']).netloc)}")
        odd = Counter(r["app"] for r in results if r["app_ok"])
        say("Formatos de los que sí se ven: " + ", ".join(f"{k}: {v}" for k, v in odd.most_common()))
        if LIMITED:
            say("Respuestas 429 (qué dijo el servidor):")
            for h, lst in LIMITED.items():
                say(f"  {h}: {len(lst)} veces; ejemplo: {json.dumps(lst[0], ensure_ascii=False)}")
        busy = Counter(urllib.parse.urlparse(c["line"]).netloc for c in live).most_common(3)
        say("Ritmo que aguanta cada servidor (con un canal que sí abrió):")
        for host, n in busy:
            sample = next((c for c, r in zip(live, results) if r["app_ok"] and urllib.parse.urlparse(c["line"]).netloc == host), None)
            if not sample:
                sample = next(c for c in live if urllib.parse.urlparse(c["line"]).netloc == host)
            url, h = app_request(sample)
            say(f"  Servidor {short(host)} ({n} canales), canal de prueba: {sample['name']}")
            ra = rate_test(url, h, say)
            pause = min(int(ra), 120) if ra and str(ra).isdigit() else 60
            time.sleep(pause + 2)
            steady_test(url, h, say, 2.0)
            time.sleep(pause + 2)
            steady_test(url, h, say, 1.0)
        disguised = [c["name"] for c, r in zip(live, results) if r["app_ok"] and ("imagen" in r["app"] or "disfrazado" in r["app"])]
        if disguised:
            say("  Con video disfrazado (imagen al inicio de cada pedazo): " + "; ".join(disguised[:60]))

    out = os.environ.get("GITHUB_STEP_SUMMARY")
    if out:
        with open(out, "a", encoding="utf-8") as f:
            f.write("\n".join(rep) + "\n")


if __name__ == "__main__":
    main()
