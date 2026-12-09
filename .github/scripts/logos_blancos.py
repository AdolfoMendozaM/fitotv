#!/usr/bin/env python3
"""
Logos en blanco para los canales que el proveedor manda sin logo (o con uno que no abre).

Para cada canal de las Fuentes (los nombres que mandan los Roku al portal) y de las listas, se busca su
logo en la biblioteca pública tv-logo/tv-logos (México, Latinoamérica, Argentina, EE. UU.…), se pasa a
blanco bien recortado y se deja en la rama «guias-listas»:

  logos/<id>.png      el logo en blanco (id: código del archivo de la biblioteca, nunca el nombre del canal)
  logos/indice.json   {"v": 1, "at": ms, "k": {código del nombre: id}}

El código del nombre es sha-256 (16 letras) de clave_logo(nombre): las teles (onn y Roku) lo sacan igual y
solo usan el logo blanco cuando el canal no trae logo o el suyo no abre. En el archivo nunca va un nombre:
el repositorio es público. En el registro solo se cuentan canales.

Para probarlo aquí: logos_blancos.py <carpeta con tv-logos> <carpeta de salida> <archivo con un nombre por renglón>
"""
import hashlib
import json
import os
import re
import subprocess
import sys
import time
import unicodedata

import numpy as np
from PIL import Image, ImageFilter
from scipy import ndimage

BIBLIOTECA = "https://github.com/tv-logo/tv-logos.git"
# En este orden se prefiere el logo (español latino primero).
PAISES = ["mexico", "world-latin-america", "argentina", "chile", "costa-rica", "caribbean",
          "united-states", "international", "spain", "brazil"]
CAJA = (560, 280)   # el logo cabe en este tamaño (sin deformarse): nítido también en la vista previa grande

# ---------------------------------------------------------------- la clave del nombre (igual en la onn y el Roku)
# Minúsculas sin acentos; se parte en todo lo que no sea a-z, 0-9 o «+»; se quitan las palabras de calidad,
# país y relleno. Si no queda ninguna con letra, solo se quitan las de calidad.
RUIDO = {"hd", "fhd", "uhd", "sd", "4k", "8k", "hevc", "h265", "h264", "fullhd", "1080p", "720p", "1080", "720", "480p",
         "channel", "canal", "latino", "latin", "latinoamerica", "latam", "lat", "la", "mexico", "mx", "en",
         "east", "west", "este", "oeste", "feed", "central", "panregional", "tv", "network", "senal"}
CALIDAD = {"hd", "fhd", "uhd", "sd", "4k", "8k", "hevc", "fullhd"}
PARTIR = re.compile(r"[^a-z0-9+]+")


def sin_acentos(s):
    return "".join(c for c in unicodedata.normalize("NFD", s) if unicodedata.category(c) != "Mn")


def con_letra(ws):
    return any(any("a" <= ch <= "z" for ch in w) for w in ws)


def clave_logo(nombre):
    ws = [w for w in PARTIR.split(sin_acentos(nombre.lower()).replace("&", "")) if w]
    q = [w for w in ws if w not in RUIDO]
    if not con_letra(q):
        q = [w for w in ws if w not in CALIDAD]
    return " ".join(q) if con_letra(q) else ""


def junto(nombre):
    """El nombre todo junto, sin quitarle nada más que la calidad («Cinecanal» = «Cine Canal»)."""
    ws = [w for w in PARTIR.split(sin_acentos(nombre.lower()).replace("&", "")) if w and w not in CALIDAD]
    return "".join(ws)


# Nombres que la biblioteca escribe de otra forma.
OTRO_NOMBRE = {"wb": "warner", "wbtv": "warner", "warner tv": "warner", "warner bros": "warner",
               "adn 40": "adn noticias", "adn40": "adn noticias", "azteca 13": "azteca uno", "foro": "n plus foro",
               "forotv": "n plus foro", "foro tv": "n plus foro", "nu9ve": "nueve", "canal 9": "nueve",
               "natgeo": "national geographic", "nat geo": "national geographic", "e entertainment": "e",
               "fox": "fox channel", "tlnovelas": "tl novelas", "unicable": "unicable"}


def a_buscar(nombre):
    """Las claves con que se busca un nombre en la biblioteca, de la más exacta a la más suelta."""
    k = clave_logo(nombre)
    out = [k, k.replace(" ", ""), junto(nombre)]
    if k in OTRO_NOMBRE:
        out.append(OTRO_NOMBRE[k])
    return [x for i, x in enumerate(out) if x and x not in out[:i]]


def codigo_nombre(nombre):
    k = clave_logo(nombre)
    return hashlib.sha256(k.encode("utf-8")).hexdigest()[:16] if k else ""


# ---------------------------------------------------------------- la biblioteca
SUFIJOS = {"mx", "lam", "lat", "ar", "br", "cl", "cr", "us", "int", "es", "car", "pr", "do", "co", "pe"}


def bajar_biblioteca(dest):
    if os.path.isdir(os.path.join(dest, "countries")):
        return dest
    subprocess.run(["git", "clone", "-q", "--depth", "1", "--filter=blob:none", "--sparse", BIBLIOTECA, dest], check=True)
    subprocess.run(["git", "-C", dest, "sparse-checkout", "set"] + ["countries/" + p for p in PAISES], check=True)
    return dest


def indice_biblioteca(raiz, claves_extra=None):
    """clave → [(preferencia, ruta)], con cada logo de los países de PAISES."""
    out = {}
    for rango, pais in enumerate(PAISES):
        base = os.path.join(raiz, "countries", pais)
        if not os.path.isdir(base):
            continue
        for dirpath, _, files in os.walk(base):
            for f in files:
                if not f.endswith(".png"):
                    continue
                partes = f[:-4].split("-")
                if len(partes) > 1 and partes[-1] in SUFIJOS:
                    partes = partes[:-1]
                variante = 0
                if partes and partes[-1] in ("hz", "icon"):
                    variante = 1 if partes[-1] == "hz" else 2
                    partes = partes[:-1]
                if "hz" in partes or "icon" in partes:
                    continue
                nombre = " ".join(p for p in partes if p != "and")
                pref = (rango, variante, dirpath.count(os.sep), len(f))
                ruta = os.path.join(dirpath, f)
                claves = {clave_logo(nombre), clave_logo(nombre).replace(" ", ""), junto(nombre)}
                if claves_extra:
                    claves |= {c for c in claves_extra(nombre) if c}
                for k in claves:
                    if k:
                        out.setdefault(k, []).append((pref, ruta))
    for k in out:
        out[k].sort()
    return out


# ---------------------------------------------------------------- en blanco
def _difuminar(v, r):
    return ndimage.gaussian_filter(v, r, mode="constant")


def en_blanco(ruta):
    """El logo en blanco: lo que es figura sola queda como silueta blanca; una insignia (un bloque de color
    con letras o dibujo adentro) queda con su orilla delgada y lo de adentro en blanco, sin el relleno."""
    im = Image.open(ruta).convert("RGBA")
    if max(im.size) > 1000:
        im.thumbnail((1000, 1000), Image.LANCZOS)
    a = np.asarray(im).astype(np.float32) / 255.0
    rgb, al = a[..., :3], a[..., 3]
    # el color sobre transparente viene sin multiplicar: luz del color tal cual
    lum = 0.2126 * rgb[..., 0] + 0.7152 * rgb[..., 1] + 0.0722 * rgb[..., 2]
    if (al > 0.1).sum() < 50:
        return None
    opaco = al > 0.5
    lab, n = ndimage.label(opaco)
    if n == 0:
        return None
    areas = ndimage.sum(opaco, lab, range(1, n + 1))
    total = float(areas.sum())
    alfa = al.copy()
    lado = min(al.shape)
    for i in range(n):
        if areas[i] < 0.08 * total or areas[i] < 0.02 * al.size:
            continue
        comp = lab == (i + 1)
        # ¿Tiene algo adentro? Lo que contrasta con el relleno de alrededor (el relleno puede ser degradado).
        r = max(4.0, lado * 0.06)
        peso = _difuminar(comp.astype(np.float32), r)
        fondo = _difuminar(lum * comp, r) / np.maximum(peso, 1e-4)
        med = float(np.median(lum[comp]))
        claro = med < 0.5           # relleno oscuro: lo de adentro es más claro (y al revés)
        dif = (lum - fondo) if claro else (fondo - lum)
        pre = comp & (dif > 0.18)
        if pre.sum() < 0.01 * areas[i] or med > 0.75:
            continue                # figura sola, o letras claras con un detalle de color: silueta
        # segunda vuelta: el relleno sin lo de adentro (para letras gruesas)
        relleno = comp & ~ndimage.binary_dilation(pre, iterations=2)
        peso2 = _difuminar(relleno.astype(np.float32), r)
        fondo2 = np.where(peso2 > 0.02, _difuminar(lum * relleno, r) / np.maximum(peso2, 1e-4), med)
        dif2 = (lum - fondo2) if claro else (fondo2 - lum)
        dentro = np.clip((dif2 - 0.16) / 0.14, 0, 1) * comp
        # su orilla, delgada, para que conserve su forma
        g = max(3, round(np.sqrt(areas[i]) * 0.028))
        relleno_c = np.pad(comp, g + 2)
        chico = ndimage.binary_erosion(relleno_c, iterations=g)[g + 2:-(g + 2), g + 2:-(g + 2)]
        orilla = (comp & ~chico).astype(np.float32)
        orilla = np.maximum(orilla * al, 0)
        alfa = np.where(comp, np.maximum(dentro * al, orilla), alfa)
        # el borde de afuera suave (como venía)
        borde = (al < 0.5) & ndimage.binary_dilation(comp, iterations=2)
        alfa = np.where(borde, al, alfa)
    out = np.zeros(al.shape + (4,), np.uint8)
    out[..., :3] = 255
    out[..., 3] = np.clip(alfa * 255, 0, 255).astype(np.uint8)
    o = Image.fromarray(out)
    bb = o.getchannel("A").point(lambda v: 255 if v > 24 else 0).getbbox()
    if not bb:
        return None
    o = o.crop(bb)
    o.thumbnail(CAJA, Image.LANCZOS)
    return o


# ---------------------------------------------------------------- todo junto
def armar(canales, salida, raiz=None, claves_extra=None):
    """canales: [(nombres que ven las teles, nombres para buscar en la biblioteca)].
    Deja logos/ en [salida] y regresa (cuántos canales con logo, cuántos sin, archivos)."""
    t = time.time()
    raiz = bajar_biblioteca(raiz or "/tmp/tv-logos")
    lib = indice_biblioteca(raiz, claves_extra)
    carpeta = os.path.join(salida, "logos")
    os.makedirs(carpeta, exist_ok=True)
    hechos, malos, k = {}, set(), {}
    con = sin = 0
    for ven, buscar in canales:
        codigos = [c for c in (codigo_nombre(v) for v in ven) if c]
        if not codigos:
            continue
        ruta = None
        for b in buscar:
            for cand in lib.get(b, ()):
                if cand[1] not in malos:
                    ruta = cand[1]
                    break
            if ruta:
                break
        if ruta and ruta not in hechos:
            ident = hashlib.sha1(os.path.relpath(ruta, raiz).encode()).hexdigest()[:12]
            try:
                img = en_blanco(ruta)
            except Exception:
                img = None
            if img is None:
                malos.add(ruta)
                ruta = None
            else:
                img.save(os.path.join(carpeta, ident + ".png"), optimize=True)
                hechos[ruta] = ident
        if ruta:
            con += 1
            for c in codigos:
                k.setdefault(c, hechos[ruta])
        else:
            sin += 1
    json.dump({"v": 1, "at": int(time.time() * 1000), "k": k}, open(os.path.join(carpeta, "indice.json"), "w"),
              separators=(",", ":"))
    print(f"logos en blanco: {con} canales con logo, {sin} sin encontrar; {len(hechos)} archivos en {time.time() - t:.0f} s",
          flush=True)
    return con, sin, len(hechos)


if __name__ == "__main__":
    raiz, salida, nombres = sys.argv[1], sys.argv[2], sys.argv[3]
    lista = [l.strip() for l in open(nombres) if l.strip()]
    can = [([n], a_buscar(n)) for n in lista]
    armar(can, salida, raiz)
