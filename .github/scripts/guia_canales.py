"""
Arma la lista de canales para la guía propia de FitoTV con los canales que mi.tv publica de
Latinoamérica (los que las guías públicas casi no traen: Perú, Chile, Argentina, Colombia…).
Uso: python3 guia_canales.py <carpeta de iptv-org/epg> <salida.channels.xml>
"""
import re
import sys

root, out = sys.argv[1], sys.argv[2]
countries = ["pe", "cl", "ar", "co", "mx", "sv", "gt", "hn", "py"]
seen = set()
used_ids = set()
lines = []
for c in countries:
    path = f"{root}/sites/mi.tv/mi.tv_{c}.channels.xml"
    try:
        txt = open(path, encoding="utf-8").read()
    except FileNotFoundError:
        print("no está", path)
        continue
    for m in re.finditer(r"<channel [^>]*>[^<]*</channel>", txt):
        ch = m.group(0)
        site_id = re.search(r'site_id="([^"]*)"', ch).group(1)
        xid = re.search(r'xmltv_id="([^"]*)"', ch)
        xid = xid.group(1) if xid else ""
        if not xid:
            # Sin id de iptv-org: uno propio con el país al final para saber de dónde es.
            slug = re.sub(r"[^A-Za-z0-9]", "", site_id.split("#", 1)[-1].title())
            xid = f"{slug}.{c}@mitv"
            ch = re.sub(r'xmltv_id="[^"]*"', f'xmltv_id="{xid}"', ch) if 'xmltv_id=' in ch else ch.replace("<channel ", f'<channel xmltv_id="{xid}" ', 1)
        key = (site_id, xid)
        if key in seen:
            continue
        seen.add(key)
        lines.append("  " + ch)
# gatotv.com: casi 2 mil canales de toda Latinoamérica, España y EE. UU. (muchos sin id).
try:
    txt = open(f"{root}/sites/gatotv.com/gatotv.com.channels.xml", encoding="utf-8").read()
    n0 = len(lines)
    for m in re.finditer(r"<channel [^>]*>[^<]*</channel>", txt):
        ch = m.group(0)
        site_id = re.search(r'site_id="([^"]*)"', ch).group(1)
        xid = re.search(r'xmltv_id="([^"]*)"', ch)
        xid = xid.group(1) if xid else ""
        if not xid:
            slug = re.sub(r"[^A-Za-z0-9]", "", site_id.title())
            xid = f"{slug}@gatotv"
            ch = re.sub(r'xmltv_id="[^"]*"', f'xmltv_id="{xid}"', ch) if 'xmltv_id=' in ch else ch.replace("<channel ", f'<channel xmltv_id="{xid}" ', 1)
        key = (site_id, xid)
        # Si mi.tv ya trae ese canal (mismo id), se queda el de mi.tv: no se duplican programas.
        if key in seen or xid in used_ids:
            continue
        seen.add(key)
        used_ids.add(xid)
        lines.append("  " + ch)
    print("gatotv:", len(lines) - n0)
except FileNotFoundError:
    print("sin gatotv")

# Canales sueltos de otras páginas: los que ni mi.tv ni gatotv traen con programación. El nombre
# es como lo llaman las listas; el id lleva el país.
EXTRA = [
    # Telemundo Miami (WSCV, Telemundo 51): la señal del este de Telemundo, de DirecTV
    # (tvtv.us y gatotv no dan su programación).
    ("directv.com", "81eb963b-d26c-4a45-a525-1bdcd7655dda", "TelemundoMiami.us@directv", "Telemundo Miami"),
]
for site, site_id, xid, name in EXTRA:
    lines.append(f'  <channel site="{site}" site_id="{site_id}" lang="es" xmltv_id="{xid}">{name}</channel>')
print("sueltos:", len(EXTRA))

with open(out, "w", encoding="utf-8") as f:
    f.write('<?xml version="1.0" encoding="UTF-8"?>\n<channels>\n' + "\n".join(lines) + "\n</channels>\n")
print(len(lines), "canales")
