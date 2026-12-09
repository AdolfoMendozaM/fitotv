#!/usr/bin/env python3
"""
La hora de los partidos de los canales de evento sin guía («Deportes por Evento» y los de la Fuente):
el nombre trae el partido («UEFA Champions League: Real Betis vs Como») pero no la hora. Se busca ese
partido en las guías de los canales que sí traen (ESPN, FOX Sports, TUDN…): si alguno lo pasa, el canal de
evento se queda con ese horario (el título es el partido; la descripción, la de esa guía).

En el registro solo se cuentan canales: el repositorio es público.
"""
import re
import unicodedata

VS = re.compile(r"(?<![a-z])(?:vs\.?|contra|at)(?![a-z])|\s@\s", re.I)
INDICE = re.compile(r"^\s*(?:#\s*)?\d{1,3}\s*[.):|\-–]\s*")
SEP_LIGA = re.compile(r"\s*(?::|\||\s[\-–—]\s)\s*")
HORA = re.compile(r"(?<![\d:/.])([01]?\d|2[0-3])[h:]([0-5]\d)(?![\d:])|(?<![\d:/.])(1[0-2]|0?[1-9])\s?(a\.?\s?m\.?|p\.?\s?m\.?)(?![a-z])", re.I)

# Palabras que no distinguen a un equipo («Real» Betis, «Club» América…).
COMUNES = {"real", "club", "fc", "cf", "cd", "sc", "ac", "as", "de", "del", "la", "el", "los", "las", "united", "city",
           "atletico", "deportivo", "sporting", "the", "y", "and", "vs", "v", "calcio", "sad", "ud", "rc", "rcd",
           "sv", "vfb", "vfl", "tsg", "afc", "cfc", "fk", "nk", "sk", "if", "bk", "town", "county", "athletic"}
# Que la guía hable de deporte (para no confundir «Como» con la palabra «como»).
DEPORTE = {"futbol", "soccer", "liga", "copa", "champions", "uefa", "premier", "serie", "bundesliga", "ligue", "laliga",
           "mls", "nba", "nfl", "mlb", "nhl", "wnba", "ncaa", "box", "boxeo", "ufc", "wwe", "tenis", "atp", "wta", "f1",
           "formula", "premio", "nascar", "indycar", "motogp", "golf", "pga", "rugby", "beisbol", "basquetbol",
           "baloncesto", "hockey", "jornada", "partido", "final", "semifinal", "cuartos", "octavos", "concacaf",
           "conmebol", "libertadores", "sudamericana", "mundial", "fifa", "europa", "conference", "eredivisie",
           "primeira", "superliga", "playoffs", "temporada", "torneo", "clausura", "apertura", "vivo"}


def plano(s):
    s = unicodedata.normalize("NFD", s.lower())
    s = "".join(c for c in s if unicodedata.category(c) != "Mn")
    return re.sub(r"[^a-z0-9]+", " ", s).strip()


def fichas(s):
    """Las palabras que distinguen («Real Betis» → {betis}); si todas son comunes, todas."""
    ws = [w for w in plano(s).split() if len(w) >= 3 or w.isdigit()]
    d = {w for w in ws if w not in COMUNES}
    return d or set(ws)


def leer_evento(nombre):
    """(lado A, lado B, liga) de «Liga: A vs B»; (evento, None, liga) de «Liga: evento»; None si no es evento
    o si el nombre ya trae la hora (de esos se encarga la tele)."""
    n = INDICE.sub("", nombre.replace("\u00a0", " ")).strip()
    if HORA.search(n):
        return None
    m = VS.search(n)
    if m:
        antes, despues = n[:m.start()], n[m.end():]
        seps = list(SEP_LIGA.finditer(antes))
        liga = antes[:seps[-1].start()].strip() if seps else ""
        a = (antes[seps[-1].end():] if seps else antes).strip(" |:-–—·•")
        b = despues.strip(" |:-–—·•")
        if sum(ch.isalpha() for ch in a) < 2 or sum(ch.isalpha() for ch in b) < 2:
            return None
        return a, b, liga
    i = n.find(":")
    if i > 0:
        liga, ev = n[:i].strip(), n[i + 1:].strip(" |:-–—·•")
        palabras = lambda s: sum(1 for w in s.split() if sum(ch.isalpha() for ch in w) >= 2)
        if palabras(ev) >= 2 and (palabras(liga) >= 2 or sum(ch.isalpha() for ch in liga) >= 6):
            return ev, None, liga
    return None


def preparar(programas, desde, hasta):
    """Solo los programas de deporte en la ventana, con sus palabras (una vez: son muchos)."""
    out = []
    for st, sp, t, d in programas:
        if sp <= desde or st >= hasta:
            continue
        texto = set(plano(t + " " + (d or "")).split())
        if not (texto & DEPORTE) and not VS.search(t):
            continue
        out.append((st, sp, t, d, texto, set(plano(t).split())))
    return out


def buscar(evento, preparados, ahora):
    """El programa de las guías que es ese partido: los dos lados en el título o la descripción, y que hable de
    deporte (o de la liga). Primero el que va ahora; si no, el próximo (o el más reciente)."""
    a, b, liga = evento
    fa, fb = fichas(a), (fichas(b) if b else None)
    mejores = []
    for st, sp, t, d, texto, en_t in preparados:
        if fb is None:
            # «Liga: evento» (Fórmula 1: Gran Premio de Abu Dhabi): todas sus palabras
            if not fa <= texto:
                continue
        elif not (fa & texto and fb & texto):
            continue
        mejores.append((-int(bool(fa & en_t)), st, (st, sp, t, d)))
    if not mejores:
        return None
    vivo = [x for x in mejores if x[2][0] <= ahora < x[2][1]]
    luego = [x for x in mejores if x[2][0] > ahora]
    return min(vivo or luego or mejores, key=lambda x: (x[0], x[1] if (vivo or luego) else -x[1]))[2]


def con_hora(canales, programas, ahora):
    """canales: [(want, nombre)] sin guía. A cada want que sea evento y se encuentre le pone su horario
    (want.best = candidato con un solo programa; want.evento = True). Regresa (eventos, hallados)."""
    preparados = preparar(programas, ahora - 4 * 3600, ahora + 30 * 3600)
    eventos = hallados = 0
    vistos = {}
    for w, nombre in canales:
        if w.best is not None:
            continue
        ev = leer_evento(nombre)
        if ev is None:
            continue
        eventos += 1
        clave = (plano(ev[0]), plano(ev[1] or ""), plano(ev[2]))
        if clave not in vistos:
            vistos[clave] = buscar(ev, preparados, ahora)
        p = vistos[clave]
        if p is None:
            continue
        titulo = (ev[0] + " vs " + ev[1]) if ev[1] else ev[0]
        w.best = (0, 0, "evento", "", titulo, "", [(p[0], p[1], titulo, p[3] or "")])
        w.alts = []
        w.evento = True
        hallados += 1
    return eventos, hallados
