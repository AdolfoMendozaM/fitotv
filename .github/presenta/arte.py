#!/usr/bin/env python3
"""Arte inventado para enseñar FitoTV (rama prueba-lanzamiento-presenta): logos de los canales,
portadas y fondos de películas y series, e imágenes de eventos. Sin marcas ni fotos de verdad.

Uso: python3 arte.py <carpeta>
"""
import math
import os
import random
import sys

from PIL import Image, ImageDraw, ImageFilter, ImageFont

OUT = sys.argv[1]
ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
F_DISP = os.path.join(ROOT, "app/src/main/res/font/bricolage_extrabold.ttf")
os.makedirs(OUT, exist_ok=True)

# Los mismos canales (y en el mismo orden) que FALSO_MODO=presenta en xtream_falso.py.
CANALES = [
    ("Noticias 24", "#1E5BFF", "#FFFFFF"), ("Al Momento", "#FF5A36", "#FFFFFF"), ("Canal Ciudad", "#475467", "#FFFFFF"),
    ("Arena Deportes", "#F5B400", "#0B1B3F"), ("Cancha Abierta", "#16A34A", "#FFFFFF"), ("Pista Motor", "#DC2626", "#FFFFFF"),
    ("Ring Total", "#101828", "#FFC53D"),
    ("Peques TV", "#EE46BC", "#FFFFFF"), ("Mundo Ajolote", "#F48FB1", "#3A0C2A"), ("Cuentos Animados", "#F97316", "#FFFFFF"),
    ("Cine Clásico", "#B42318", "#FFE8A3"), ("Butaca", "#7A5AF8", "#FFFFFF"), ("Cine Estreno", "#0B0A24", "#2EE6D6"),
    ("Ritmo", "#101828", "#3DE0BE"), ("Vinilo TV", "#FFD000", "#0B1B3F"),
    ("Novelas de Siempre", "#9D174D", "#FFFFFF"), ("Amor y Drama", "#BE185D", "#FFE4F1"),
    ("Planeta Vivo", "#3B7A57", "#FFFFFF"), ("Ruta Viajera", "#0E7490", "#FFFFFF"), ("Cocina Viva", "#FF7A00", "#FFFFFF"),
]


def hexrgb(h):
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


def logo(nombre, bg, fg, path):
    W, H = 400, 225
    im = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    d.rounded_rectangle([10, 30, W - 10, H - 30], radius=36, fill=bg)
    pal = nombre.split()
    texto = nombre
    if len(pal) >= 2 and len(nombre) > 9:
        m = (len(pal) + 1) // 2
        texto = " ".join(pal[:m]) + "\n" + " ".join(pal[m:])
    t = 76
    while True:
        f = ImageFont.truetype(F_DISP, t)
        bb = d.multiline_textbbox((0, 0), texto, font=f, align="center", spacing=0)
        if (bb[2] - bb[0] <= W - 70 and bb[3] - bb[1] <= H - 90) or t <= 30:
            break
        t -= 2
    d.multiline_text(((W - (bb[2] - bb[0])) / 2 - bb[0], (H - (bb[3] - bb[1])) / 2 - bb[1]), texto, font=f, fill=fg, align="center", spacing=0)
    im.save(path)


def lienzo(W, H, c0, c1, semilla, formas=14, desenfoque=0):
    """Fondo abstracto: degradado diagonal con círculos de luz (como un cartel sin foto)."""
    rnd = random.Random(semilla)
    a, b = hexrgb(c0), hexrgb(c1)
    im = Image.new("RGB", (W, H))
    px = im.load()
    for y in range(H):
        for x in range(0, W):
            t = min(1, max(0, (x / W) * 0.55 + (y / H) * 0.45))
            px[x, y] = tuple(int(a[i] * (1 - t) + b[i] * t) for i in range(3))
    capa = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(capa)
    for _ in range(formas):
        r = rnd.randint(int(min(W, H) * 0.08), int(min(W, H) * 0.45))
        x, y = rnd.randint(-r, W), rnd.randint(-r, H)
        tono = a if rnd.random() < 0.5 else b
        luz = tuple(min(255, int(c * rnd.uniform(0.9, 1.7))) for c in tono)
        d.ellipse([x - r, y - r, x + r, y + r], fill=luz + (rnd.randint(60, 150),))
    if desenfoque:
        capa = capa.filter(ImageFilter.GaussianBlur(desenfoque))
    im = Image.alpha_composite(im.convert("RGBA"), capa).convert("RGB")
    return im


def portada(titulo, c0, c1, path):
    W, H = 400, 600
    im = lienzo(W, H, c0, c1, titulo, 16, 2)
    sombra = Image.new("L", (1, H))
    for y in range(H):
        sombra.putpixel((0, y), int(235 * max(0, (y - H * 0.45) / (H * 0.55))))
    im = Image.composite(Image.new("RGB", (W, H), (11, 10, 36)), im, sombra.resize((W, H)))
    d = ImageDraw.Draw(im)
    f = ImageFont.truetype(F_DISP, 50)
    lineas, cur = [], ""
    for w in titulo.split():
        p = (cur + " " + w).strip()
        if d.textlength(p, font=f) <= W - 56:
            cur = p
        else:
            lineas.append(cur)
            cur = w
    lineas.append(cur)
    y = H - 40 - 56 * len(lineas)
    for ln in lineas:
        d.text((28, y), ln, font=f, fill="white")
        y += 56
    im.save(path, quality=90)


def fondo(titulo, c0, c1, path, W=1280, H=720):
    im = lienzo(W, H, c0, c1, titulo + "-fondo", 18, 30)
    im.save(path, quality=90)


# ---------------------------------------------------------------- eventos (sin letras: el título lo pone la app)
def estadio(W, H, path):
    im = Image.new("RGB", (W, H))
    d = ImageDraw.Draw(im)
    for y in range(H):
        t = y / H
        d.line([(0, y), (W, y)], fill=(int(8 + 10 * t), int(30 + 90 * t), int(40 + 30 * t)))
    # franjas de pasto
    for i in range(12):
        x0 = i * W / 12
        if i % 2 == 0:
            d.polygon([(x0, H * 0.55), (x0 + W / 12, H * 0.55), (x0 + W / 12 * 1.6, H), (x0 + W / 12 * 0.6, H)], fill=(24, 120, 70))
        else:
            d.polygon([(x0, H * 0.55), (x0 + W / 12, H * 0.55), (x0 + W / 12 * 1.6, H), (x0 + W / 12 * 0.6, H)], fill=(30, 140, 80))
    luz = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    dl = ImageDraw.Draw(luz)
    for cx in (0.18, 0.82):
        dl.ellipse([W * cx - 140, H * 0.05 - 60, W * cx + 140, H * 0.05 + 60], fill=(255, 250, 220, 230))
        dl.polygon([(W * cx - 60, H * 0.08), (W * cx + 60, H * 0.08), (W * (0.5 + (cx - 0.5) * 0.2) + 260, H), (W * (0.5 + (cx - 0.5) * 0.2) - 260, H)], fill=(255, 255, 230, 40))
    luz = luz.filter(ImageFilter.GaussianBlur(18))
    im = Image.alpha_composite(im.convert("RGBA"), luz).convert("RGB")
    d = ImageDraw.Draw(im)
    d.line([(W * 0.5, H * 0.55), (W * 0.5, H)], fill=(230, 255, 240), width=4)
    d.ellipse([W * 0.5 - 120, H * 0.75 - 50, W * 0.5 + 120, H * 0.75 + 50], outline=(230, 255, 240), width=4)
    im.save(path, quality=90)


def escenario(W, H, path):
    im = Image.new("RGB", (W, H), (14, 8, 40))
    luz = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(luz)
    colores = [(255, 79, 163), (124, 92, 255), (46, 230, 214), (255, 197, 61), (255, 79, 163)]
    for i, c in enumerate(colores):
        x = W * (0.1 + i * 0.2)
        d.polygon([(x - 30, 0), (x + 30, 0), (x + 260 - i * 60, H), (x - 260 + i * 60, H)], fill=c + (90,))
    luz = luz.filter(ImageFilter.GaussianBlur(24))
    im = Image.alpha_composite(im.convert("RGBA"), luz).convert("RGB")
    d = ImageDraw.Draw(im)
    rnd = random.Random(3)
    for _ in range(140):  # el público
        x, y = rnd.randint(0, W), rnd.randint(int(H * 0.8), H + 40)
        r = rnd.randint(18, 34)
        d.ellipse([x - r, y - r, x + r, y + r], fill=(6, 4, 20))
    im.save(path, quality=90)


def pista(W, H, path):
    im = lienzo(W, H, "#3a0f2e", "#ff7a00", "pista", 6, 40)
    d = ImageDraw.Draw(im)
    for i in range(9):
        y = H * 0.55 + i * 40
        d.line([(0, y + i * 12), (W, y - 120 + i * 30)], fill=(255, 255, 255) if i % 2 else (30, 20, 30), width=6)
    im = im.filter(ImageFilter.GaussianBlur(1))
    im.save(path, quality=90)


def ring(W, H, path):
    im = Image.new("RGB", (W, H), (10, 6, 16))
    luz = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(luz)
    d.ellipse([W * 0.2, -H * 0.4, W * 0.8, H * 0.9], fill=(255, 220, 160, 120))
    luz = luz.filter(ImageFilter.GaussianBlur(60))
    im = Image.alpha_composite(im.convert("RGBA"), luz).convert("RGB")
    d = ImageDraw.Draw(im)
    for k, c in enumerate([(220, 40, 60), (245, 245, 245), (40, 80, 220)]):
        y = H * 0.55 + k * 28
        d.line([(W * 0.08, y), (W * 0.92, y + 10)], fill=c, width=8)
    d.polygon([(W * 0.05, H), (W * 0.95, H), (W * 0.88, H * 0.66), (W * 0.12, H * 0.66)], fill=(28, 50, 110))
    im.save(path, quality=90)


if __name__ == "__main__":
    for i, (n, bg, fg) in enumerate(CANALES, start=1):
        logo(n, bg, fg, os.path.join(OUT, f"canal{i}.png"))
    # películas 0-7 y series 8-11 (los mismos números que usa presenta.sh)
    TITULOS = [
        ("Marea Alta", "#0d2d5e", "#3de0be"), ("Vuelo Nocturno", "#1b2a6b", "#9db2ff"), ("La Última Función", "#1a0a14", "#ff4a4a"),
        ("Noches de Puerto", "#3d2a0a", "#ffc53d"), ("Tres Veranos", "#5b1e6e", "#ff9a3d"), ("Casa del Lago", "#10301a", "#aed581"),
        ("El Faro del Norte", "#12355b", "#7fb3d5"), ("Luces de Neón", "#2b0d1e", "#f48fb1"),
        ("Ruta al Sur", "#3a1d0a", "#ff9a3d"), ("Cuentos de la Nube", "#1d0f3a", "#b39ddb"), ("Mesa de Análisis", "#0b2a28", "#80cbc4"),
        ("Barrio Bravo", "#2b0d1e", "#ff4fa3"),
    ]
    for k, (t, c0, c1) in enumerate(TITULOS):
        portada(t, c0, c1, os.path.join(OUT, f"portada{k}.jpg"))
        fondo(t, c0, c1, os.path.join(OUT, f"fondo{k}.jpg"))
    estadio(1280, 720, os.path.join(OUT, "ev_partido_fila.jpg"))
    estadio(1920, 640, os.path.join(OUT, "ev_partido_novedades.jpg"))
    escenario(1280, 720, os.path.join(OUT, "ev_concierto_fila.jpg"))
    escenario(1920, 640, os.path.join(OUT, "ev_concierto_novedades.jpg"))
    pista(1280, 720, os.path.join(OUT, "ev_carrera_fila.jpg"))
    ring(1280, 720, os.path.join(OUT, "ev_pelea_fila.jpg"))
    print("arte listo")
