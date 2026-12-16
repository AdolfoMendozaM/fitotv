// SAGA+ en la web: Inicio, con las mismas filas que la tele (Novedades, En vivo y más tarde, Viste hace poco,
// Sigue viendo, Mi lista, Top 10 y lo recién añadido). Nada se reproduce solo: así no se ocupa un lugar de la cuenta.

const NUEVO_SEG = 21 * 86400;
const capitalizar = (s) => (s ? s[0].toUpperCase() + s.slice(1) : s);

/** «Hoy», «Ayer», «Hace 3 días»… (como «añadida» en la tele). */
function cuandoLlego(seg) {
  if (!(seg > 1e9)) return "";
  const d0 = new Date(); d0.setHours(0, 0, 0, 0);
  const d1 = new Date(seg * 1000); d1.setHours(0, 0, 0, 0);
  const dias = Math.round((d0 - d1) / 86_400_000);
  if (dias <= 0) return "Hoy";
  if (dias === 1) return "Ayer";
  if (dias < 7) return `Hace ${dias} días`;
  if (dias < 14) return "Hace una semana";
  if (dias < 60) return `Hace ${Math.floor(dias / 7)} semanas`;
  return new Intl.DateTimeFormat("es-MX", { day: "numeric", month: "short", year: "numeric" }).format(d1).replace(".", "");
}

/** «En vivo», «Hoy 20:00», «Mañana 18:30», «Sáb 21:00». */
function cuandoEvento(e, ahora = Date.now()) {
  if (e.inicio <= ahora && ahora < e.fin) return "En vivo";
  const d0 = new Date(ahora); d0.setHours(0, 0, 0, 0);
  const d1 = new Date(e.inicio); d1.setHours(0, 0, 0, 0);
  const dias = Math.round((d1 - d0) / 86_400_000);
  const dia = dias === 0 ? "Hoy" : dias === 1 ? "Mañana" : capitalizar(new Intl.DateTimeFormat("es-MX", { weekday: "short" }).format(e.inicio).replace(".", ""));
  return `${dia} ${hhmm(e.inicio / 1000)}`;
}

// «Canal 5» encuentra «MX| CANAL 5 HD»: primero el nombre igual, luego el que lo contiene completo (el más corto). Igual que la tele.
const baseCanal = (s) => ` ${plegar(s).replace(/&/g, " y ").replace(/[^a-z0-9ñ+]+/g, " ").replace(/\b(hd|fhd|uhd|4k|sd|hevc|h265|\d{3,4}p|mx|mex|mexico|latino|lat)\b/g, " ").replace(/\s+/g, " ").trim()} `;
function canalPorNombre(nombre, canales) {
  const q = baseCanal(nombre);
  if (q.trim().length < 2) return null;
  let mejor = null, largo = Infinity;
  for (const c of canales) {
    const b = baseCanal(c.nombre);
    if (b === q) return c;
    if (b.includes(q) && b.length < largo) { mejor = c; largo = b.length; }
  }
  return mejor;
}

/** Ir a un canal en TV: se abre ahí mismo (como el último que viste). */
function verCanalDesdeInicio(c, origenId) {
  guardar(claveP("origen"), origenId);
  origenActual = origenId;
  guardar(claveO("ultimo"), mini(c));
  pantallaTV();
}

/** Lo que Fito agregó en el portal (partidos y eventos), con su canal de la Fuente si está. */
const EventosPortal = {
  lista: null, t: 0,
  async cargar() {
    if (this.lista && Date.now() - this.t < 10 * 60_000) return this.lista;
    const r = await api("/eventos");
    const crudos = r.ok && Array.isArray(r.data?.eventos) ? r.data.eventos : [];
    const ahora = Date.now();
    const vivos = crudos.filter((p) => Number(p.fin) > ahora && Number(p.fin) > Number(p.inicio));
    let canales = [];
    if (vivos.length && Sesion.cuenta?.fuente) {
      try { if (!Fuente.base) await Fuente.cargar(Sesion.cuenta.fuente); canales = await Fuente.completa(); } catch { canales = Fuente.cargados(); }
    }
    this.lista = vivos.map((p) => {
      const canal = canalPorNombre(String(p.canal || ""), canales);
      return {
        id: String(p.id), titulo: String(p.titulo || ""), nombreCanal: String(p.canal || ""), canal,
        inicio: Number(p.inicio), fin: Number(p.fin), enFila: p.en_fila !== false, enNovedades: !!p.en_novedades,
        imagenFila: String(p.imagen_fila || ""), imagenNovedades: String(p.imagen_novedades || ""),
      };
    }).sort((a, b) => {
      const va = a.inicio <= ahora, vb = b.inicio <= ahora;
      if (va !== vb) return va ? -1 : 1;
      return va ? a.fin - b.fin : a.inicio - b.inicio;
    });
    this.t = Date.now();
    return this.lista;
  },
};

// ------------------------------------------------------------------ filas que se abren a lo ancho (compu, como la tele)
// Al pasar el ratón (o con el foco), la portada se abre a lo ancho con su foto, nombre, datos y de qué trata; al salir
// de la fila se vuelve a cerrar. En cel y tableta (sin ratón) se quedan verticales.
const SE_ABRE = typeof matchMedia === "function" ? matchMedia("(hover: hover) and (pointer: fine)") : { matches: false };

function portadaQueSeAbre(it, { avance = 0, abajo = "" } = {}) {
  const ancha = el("span", { class: "e-ancha", "aria-hidden": "true" });
  const pintar = () => {
    const x = Extras.datos.get(it.id) || {};
    const f = Extras.fondo(it);
    const serie = it.tipo === "serie";
    const nuevo = Date.now() / 1000 - it.reciente < NUEVO_SEG && it.reciente > 1e9;
    const partes = [it.anio || x.estreno?.slice(0, 4), x.generos || it.genero, x.clasif].filter(Boolean);
    const fondo = foto(f ? tmdbTam(f, 780) : it.portada || "", "");
    fondo.classList.add("e-fondo");
    const mini = foto(it.portada || "", "");
    mini.classList.add("e-mini");
    ancha.classList.toggle("sin-fondo", !f);
    // Si la «horizontal» salió vertical: como portada a la izquierda.
    fondo.addEventListener("load", () => { if (fondo.naturalHeight > fondo.naturalWidth) ancha.classList.add("sin-fondo"); }, { once: true });
    ancha.replaceChildren(fondo, mini, el("span", { class: "e-sombra" }),
      el("span", { class: "e-info" },
        ...(nuevo ? [el("span", { class: "v-cinta chica e-chip" }, serie ? "Serie nueva" : "Nuevo")] : []),
        x.logo ? el("img", { class: "e-logo", src: tmdbTam(x.logo, 500), alt: "" }) : el("b", { class: "e-nombre" }, it.nombre),
        ...(partes.length ? [el("small", { class: "e-meta" }, partes.join(" · "))] : []),
        ...((it.trama || x.sinopsis) ? [el("small", { class: "e-sin" }, it.trama || x.sinopsis)] : [])));
  };
  const b = el("button", { type: "button", class: "e-portada", "data-id": it.id, "aria-label": it.nombre, onclick: () => pantallaFicha(it) },
    el("span", { class: "e-foto" }, foto(it.portada, ""), el("span", { class: "v-portada-nombre" }, it.nombre), ancha,
      ...(avance > 0 ? [el("span", { class: "v-avance" }, el("i", { style: `width:${Math.round(avance * 100)}%` }))] : [])),
    ...(abajo ? [el("small", { class: "e-abajo" }, abajo)] : []));
  b.firstChild.firstChild.classList.add("e-vert");
  b._pintar = pintar;
  return b;
}

/** Una fila de portadas que se abren a lo ancho al pasar el ratón (si no hay ratón, portadas normales). */
function filaQueSeAbre(items, nombre, opciones) {
  const tarjetas = items.map((it) => portadaQueSeAbre(it, opciones(it)));
  const fila = filaConFlechas(tarjetas, nombre);
  if (!SE_ABRE.matches) return fila;
  const pista = fila.querySelector(".v-pista");
  let abierta = null, t = null;
  const abrir = (c, ya = false) => {
    clearTimeout(t);
    Extras.quiere(items[tarjetas.indexOf(c)], true);
    t = setTimeout(() => {
      if (abierta === c) return;
      abierta?.classList.remove("abierta");
      abierta = c;
      c._pintar();
      c.classList.add("abierta");
      // Que se vea completa (si quedó a la orilla, la fila se recorre).
      setTimeout(() => {
        if (abierta !== c) return;
        const r = c.getBoundingClientRect(), p = pista.getBoundingClientRect();
        if (r.right > p.right - 60) pista.scrollBy({ left: r.right - p.right + 76, behavior: "smooth" });
      }, 240);
    }, ya ? 0 : 260);
  };
  const cerrar = () => { clearTimeout(t); t = setTimeout(() => { abierta?.classList.remove("abierta"); abierta = null; }, 350); };
  for (const c of tarjetas) {
    c.addEventListener("mouseenter", () => abrir(c));
    c.addEventListener("focus", () => abrir(c, true));
    c.addEventListener("blur", () => { if (!pista.contains(document.activeElement)) cerrar(); });
  }
  pista.addEventListener("mouseleave", cerrar);
  // Sus fotos y logos se piden al portal sin prisa (las primeras de la fila).
  items.slice(0, 10).forEach((it) => Extras.quiere(it));
  fila.classList.add("se-abre");
  return fila;
}

/** Una tira de canal (como «Viste hace poco» de la tele): logo, lo que pasa ahora con su avance, cuánto falta y qué sigue. */
function tiraCanal(c, onclick, conNumero = false) {
  const { ahora, sigue } = Guia.ahora(c);
  const t = ahoraSeg();
  const logo = el("span", { class: "i-tira-logo" });
  if (c.logo) {
    const i = el("img", { src: c.logo, alt: "", loading: "lazy" });
    i.addEventListener("error", () => logo.replaceChildren(el("span", {}, c.nombre)), { once: true });
    logo.append(i);
  } else logo.append(el("span", {}, c.nombre));
  const txt = el("span", { class: "i-tira-txt" }, el("small", {}, conNumero && c.num ? `${c.num} · ${c.nombre}` : c.nombre), el("b", {}, ahora ? ahora[2] : "En vivo"));
  if (ahora) {
    const p = Math.min(1, Math.max(0, (t - ahora[0]) / Math.max(1, ahora[1] - ahora[0])));
    const falta = Math.max(1, Math.round((ahora[1] - t) / 60));
    txt.append(el("span", { class: "i-barrita" }, el("span", {}, el("i", { style: `width:${Math.round(p * 100)}%` })), el("small", {}, falta >= 60 ? `Faltan ${Math.floor(falta / 60)} h ${falta % 60} min` : `Faltan ${falta} min`)));
  }
  if (sigue) txt.append(el("small", { class: "i-sigue-prog" }, `Sigue: ${sigue[2]}`));
  return el("button", { type: "button", class: "i-tira", "aria-label": `${c.nombre}${ahora ? ", ahora: " + ahora[2] : ""}`, onclick }, logo, txt);
}

async function pantallaInicio() {
  Player.apagar(true);
  try { sessionStorage.setItem("saga.pantalla", "inicio"); } catch {}
  vodRegreso = "inicio";
  const cuenta = Sesion.cuenta;
  const { riel, tabs } = rielVod("inicio");
  const contenido = el("main", { class: "v-main i-main" });
  const raiz = el("div", { class: "vod inicio" }, riel, contenido, tabs);
  pantalla(raiz);
  const sigueAqui = () => app.contains(raiz);

  // --- arriba: tus listas y la hora (como en la tele)
  const origenes = [];
  if (cuenta.fuente) origenes.push({ id: "fuente", nombre: cuenta.fuente.nombre || "Fuente Autorizada", src: Fuente });
  for (const l of listasDeLaWeb()) origenes.push({ id: "l" + l.id, nombre: l.nombre || "Lista", src: listaDe(l) });
  let origen = origenes.find((o) => o.id === leer(claveP("origen"), "")) || origenes[0] || null;
  const reloj = el("span", { class: "i-reloj" });
  const pintarReloj = () => {
    const d = new Date();
    const parte = (o) => new Intl.DateTimeFormat("es-MX", o).format(d).replace(/\./g, "");
    const dia = `${capitalizar(parte({ weekday: "short" }))} ${d.getDate()} ${parte({ month: "short" })}`;
    reloj.replaceChildren(`${dia} · `, el("b", {}, hhmm(d / 1000)));
  };
  pintarReloj();
  const listas = origenes.length > 1 ? el("div", { class: "i-listas", role: "tablist", "aria-label": "Tus listas" }) : null;
  const pintarListas = () => listas?.replaceChildren(...origenes.map((o) => el("button", { type: "button", role: "tab", "aria-selected": String(o === origen), class: o === origen ? "on" : "",
    onclick: () => { if (o === origen) return; origen = o; guardar(claveP("origen"), o.id); pintarListas(); pintarRecientes(); } }, o.nombre)));
  pintarListas();
  const barra = el("div", { class: "i-barra" }, ...(listas ? [listas] : []), reloj);

  // Novedades: el cuadro grande, a su derecha asomándose la que sigue (como en la tele) y abajo los puntitos.
  const banner = el("div", { class: "i-nov cargando" });
  const asoma = el("button", { type: "button", class: "i-asoma", "aria-label": "Siguiente novedad", hidden: true, onclick: () => irNov(novI + 1) });
  const puntosCaja = el("div", { class: "i-puntos" });
  const secNov = el("section", { class: "i-novedades", "aria-roledescription": "carrusel", "aria-label": "Novedades" }, el("div", { class: "i-nov-fila" }, banner, asoma), puntosCaja);
  const secEventos = el("section", { class: "v-fila", "aria-label": "En vivo y más tarde", hidden: true });
  const secRecientes = el("section", { class: "v-fila", "aria-label": "Viste hace poco" });
  const secSigue = el("section", { class: "v-fila", "aria-label": "Sigue viendo", hidden: true });
  const secMiLista = el("section", { class: "v-fila", "aria-label": "Mi lista", hidden: true });
  const secTopPelis = el("section", { class: "v-fila v-top10", "aria-label": "Top 10 películas en SAGA+", hidden: true });
  const secPelis = el("section", { class: "v-fila", "aria-label": "Películas recién añadidas", hidden: true });
  const secTopSeries = el("section", { class: "v-fila v-top10", "aria-label": "Top 10 series en SAGA+", hidden: true });
  const secSeries = el("section", { class: "v-fila", "aria-label": "Series recién añadidas", hidden: true });
  const avisoVod = el("p", { class: "i-nota", hidden: true });
  contenido.append(barra, secNov, secEventos, secRecientes, secSigue, secMiLista, secTopPelis, secPelis, secTopSeries, secSeries, avisoVod);

  // --- Viste hace poco: tus últimos canales con lo que pasan ahora (de la lista elegida arriba)
  const tira = (c) => tiraCanal(c, () => verCanalDesdeInicio(c, origen.id));
  let recientesGen = 0, yaTrajo = false;
  const pintarRecientes = async () => {
    const gen = ++recientesGen;
    if (!origen) { secRecientes.hidden = true; return; }
    origenActual = origen.id;
    // Una vez al entrar: los canales que viste en tus otros aparatos (con la lista ya cargada para reconocerlos).
    if (!yaTrajo) {
      yaTrajo = true;
      (async () => {
        try {
          const O = origen.src;
          if (!O.listo) await (O.esLista ? O.cargar() : Fuente.cargando || Fuente.cargar(cuenta.fuente));
          if ((await RecientesCuenta.traer()) && sigueAqui()) pintarRecientes();
        } catch (e) { console.warn(e); }
      })();
    }
    const rec = deLista("recientes").slice(0, 10);
    const titulo = el("h3", {}, "Viste hace poco");
    if (!rec.length) {
      secRecientes.replaceChildren(titulo, el("div", { class: "i-empieza" },
        el("span", { class: "i-empieza-ico" }, el("img", { src: ICONO("remote"), alt: "" })),
        el("span", { class: "i-empieza-txt" }, el("b", {}, "Aquí van a aparecer los canales que veas"), el("small", {}, "Con lo que están pasando ahora, para regresar con un clic.")),
        el("button", { type: "button", class: "i-boton principal", onclick: () => pantallaTV() }, playSvg(20), "Ver canales")));
      return;
    }
    const pintar = () => { if (gen === recientesGen && sigueAqui()) secRecientes.replaceChildren(titulo, filaConFlechas(rec.map(tira), "Viste hace poco")); };
    pintar();
    // La guía de esos canales (la armada y, si hace falta, la del proveedor) y se vuelven a pintar.
    try {
      if (!origen.src.esLista && !Fuente.base) await Fuente.cargar(cuenta.fuente);
      await Promise.all(rec.map((c) => Guia.de(c).catch(() => null)));
      pintar();
      const delProveedor = rec.filter((c) => Guia.pideCorta(c));
      for (let i = 0; i < delProveedor.length; i += 3) {
        await Promise.all(delProveedor.slice(i, i + 3).map((c) => Guia.corta(c).catch(() => null)));
        if (gen !== recientesGen || !sigueAqui()) return;
      }
      pintar();
    } catch (e) { console.warn(e); }
  };
  pintarRecientes();

  // Cada minuto: la hora, el avance de lo que pasa y lo que sigue.
  const cadaMinuto = setInterval(() => {
    if (!sigueAqui()) { clearInterval(cadaMinuto); return; }
    pintarReloj();
    if (!secRecientes.contains(document.activeElement)) pintarRecientes();
  }, 60_000);

  // --- Novedades: lo más nuevo en grande (solo con foto horizontal) y hasta 2 eventos del portal
  let novs = [], novI = 0, novT = null, novPausa = false;
  const malas = new Set();
  let eventos = [];
  const fotoNov = (it) => {
    const f = Extras.fondos.get(it.id) || it.fondoProv;
    return f && !malas.has(f) ? f : "";
  };
  let novTurno = 0;
  const pintarNov = () => {
    const turno = ++novTurno;
    if (!novs.length) { banner.classList.add("cargando"); banner.replaceChildren(); puntosCaja.replaceChildren(); asoma.hidden = true; return; }
    banner.classList.remove("cargando");
    novI = ((novI % novs.length) + novs.length) % novs.length;
    const n = novs[novI];
    const capas = [];
    const info = el("div", { class: "i-nov-info" });
    if (n.evento) {
      const e = n.evento, vivo = e.inicio <= Date.now() && Date.now() < e.fin;
      const img = e.imagenNovedades || e.imagenFila;
      if (img) capas.push(el("img", { class: "i-nov-fondo", src: img, alt: "", "aria-hidden": "true" }), el("img", { class: "i-nov-foto ancha", src: img, alt: "" }));
      else {
        const caja = el("span", { class: "i-nov-canal", "aria-hidden": "true" });
        if (e.canal?.logo) caja.append(el("img", { src: e.canal.logo, alt: "" })); else caja.append(el("span", {}, e.nombreCanal));
        capas.push(caja);
      }
      info.append(
        el("span", { class: "i-chip" + (vivo ? " vivo" : "") }, ...(vivo ? [el("i")] : []), vivo ? "EN VIVO" : cuandoEvento(e)),
        el("h2", { class: "i-nov-titulo" }, e.titulo),
        el("p", { class: "v-a-meta" }, el("span", {}, e.canal?.nombre || e.nombreCanal), el("span", { class: "sep" }, "|"), el("span", {}, `${hhmm(e.inicio / 1000)} a ${hhmm(e.fin / 1000)}`)),
        el("div", { class: "i-botones" }, e.canal
          ? el("button", { type: "button", class: "i-boton principal", onclick: () => verCanalDesdeInicio(e.canal, "fuente") }, playSvg(20), vivo ? "Ir al canal" : "Ver el canal")
          : el("span", { class: "i-nota" }, "Ese canal no está en tu lista")));
    } else {
      const it = n.it, x = Extras.datos.get(it.id) || {};
      const f = fotoNov(it);
      const foto = el("img", { class: "i-nov-foto", src: tmdbTam(f, 1280), alt: "" });
      // Si la «horizontal» resultó vertical o no carga, ese título no va en Novedades.
      foto.addEventListener("load", () => { if (foto.naturalHeight > foto.naturalWidth) { malas.add(f); armarNov(); } }, { once: true });
      foto.addEventListener("error", () => { malas.add(f); armarNov(); }, { once: true });
      capas.push(el("img", { class: "i-nov-fondo", src: tmdbTam(f, 780), alt: "", "aria-hidden": "true" }), foto);
      const nombre = x.logo ? el("img", { class: "i-nov-logo", src: tmdbTam(x.logo, 500), alt: it.nombre }) : el("h2", { class: "i-nov-titulo" }, it.nombre);
      const serie = it.tipo === "serie";
      const partes = [it.anio || x.estreno?.slice(0, 4), x.generos || it.genero, x.clasif].filter(Boolean);
      info.append(
        el("span", { class: "i-chip" }, Date.now() / 1000 - it.reciente < NUEVO_SEG && it.reciente > 1e9 ? (serie ? "Serie nueva" : "Nuevo") : "Recién agregada"),
        nombre,
        el("p", { class: "v-a-meta" }, ...partes.flatMap((p, i) => (i ? [el("span", { class: "sep" }, "|"), el("span", {}, p)] : [el("span", {}, p)])),
          ...(x.imdb ? [el("span", { class: "sep" }, "|"), el("span", { class: "imdb" }, `IMDb ${x.imdb}`)] : [])),
        el("p", { class: "i-nov-trama" }, it.trama || x.sinopsis || ""),
        el("div", { class: "i-botones" },
          serie ? el("button", { type: "button", class: "i-boton principal", onclick: () => pantallaFicha(it) }, playSvg(20), "Ver capítulos")
            : el("button", { type: "button", class: "i-boton principal", onclick: () => pantallaVer(it, null, 0) }, playSvg(20), "Reproducir"),
          el("button", { type: "button", class: "i-boton", onclick: () => pantallaFicha(it) }, "Más información")));
    }
    puntosCaja.replaceChildren(...(novs.length > 1 ? novs.map((_, k) => el("button", { type: "button", class: k === novI ? "on" : "", "aria-label": `Novedad ${k + 1} de ${novs.length}`, "aria-current": k === novI ? "true" : null, onclick: () => irNov(k) })) : []));
    const flechas = novs.length > 1 ? [el("div", { class: "i-nov-flechas" },
      el("button", { type: "button", class: "v-flecha", "aria-label": "Novedad anterior", onclick: () => irNov(novI - 1) }, svgVod(ICO_VOD.izq)),
      el("button", { type: "button", class: "v-flecha", "aria-label": "Siguiente novedad", onclick: () => irNov(novI + 1) }, svgVod(ICO_VOD.der)))] : [];
    // Fundido suave: la foto nueva se carga primero; luego se va el texto de la anterior, la nueva aparece
    // despacito encima y su texto sube. (La primera vez, o sin animaciones, se pone directo.)
    const capa = el("div", { class: "i-nov-capa" }, ...capas, el("div", { class: "i-nov-sombra", "aria-hidden": "true" }), info);
    const vieja = banner.querySelector(".i-nov-capa:not(.sale)");
    if (!vieja || matchMedia("(prefers-reduced-motion: reduce)").matches) {
      banner.replaceChildren(capa, ...flechas);
    } else {
      const fotos = [...capa.querySelectorAll("img")];
      Promise.race([Promise.all(fotos.map((i) => i.decode().catch(() => {}))), new Promise((ok) => setTimeout(ok, 2500))]).then(() => {
        if (turno !== novTurno || !banner.contains(vieja)) return;
        banner.querySelectorAll(".i-nov-capa.sale").forEach((x) => x.remove());
        vieja.classList.add("sale");
        capa.classList.add("entra");
        banner.querySelector(".i-nov-flechas")?.remove();
        banner.append(capa, ...flechas);
        setTimeout(() => { vieja.remove(); capa.classList.remove("entra"); }, 900);
      });
    }
    // La que sigue, asomándose.
    const sig = novs[(novI + 1) % novs.length];
    const sigFoto = novs.length > 1 ? (sig.evento ? sig.evento.imagenNovedades || sig.evento.imagenFila : tmdbTam(fotoNov(sig.it), 300)) : "";
    asoma.hidden = novs.length < 2;
    asoma.replaceChildren(...(sigFoto ? [el("img", { src: sigFoto, alt: "" })] : []));
  };
  const irNov = (k) => { novI = k; pintarNov(); programarNov(); };
  // Pasa sola cada 8 segundos (no mientras tienes el ratón o el foco encima).
  const programarNov = () => {
    clearTimeout(novT);
    novT = setTimeout(() => {
      if (!sigueAqui()) return;
      if (!novPausa && !document.hidden && novs.length > 1) { novI++; pintarNov(); }
      programarNov();
    }, 8000);
  };
  secNov.addEventListener("mouseenter", () => { novPausa = true; });
  secNov.addEventListener("mouseleave", () => { novPausa = false; });
  secNov.addEventListener("focusin", () => { novPausa = true; });
  secNov.addEventListener("focusout", () => { novPausa = false; });
  // En el cel y la tableta: se desliza con el dedo a la siguiente o a la anterior.
  let dedoX = null, dedoY = 0;
  banner.addEventListener("touchstart", (e) => { if (e.touches.length !== 1) return; dedoX = e.touches[0].clientX; dedoY = e.touches[0].clientY; novPausa = true; }, { passive: true });
  banner.addEventListener("touchend", (e) => {
    novPausa = false;
    if (dedoX == null || novs.length < 2) { dedoX = null; return; }
    const t = e.changedTouches[0], dx = t.clientX - dedoX, dy = t.clientY - dedoY;
    dedoX = null;
    if (Math.abs(dx) < 40 || Math.abs(dx) < Math.abs(dy) * 1.2) return;
    irNov(novI + (dx < 0 ? 1 : -1));
  }, { passive: true });
  banner.addEventListener("touchcancel", () => { dedoX = null; novPausa = false; }, { passive: true });

  let candidatas = [];
  const armarNov = () => {
    if (!sigueAqui()) return;
    const actual = novs[novI];
    const evs = eventos.filter((e) => e.enNovedades).slice(0, 2).map((e) => ({ clave: "e:" + e.id, evento: e }));
    const tits = candidatas.filter((it) => fotoNov(it)).slice(0, 8 - evs.length).map((it) => ({ clave: it.id, it }));
    const nuevos = [...evs, ...tits];
    const firma = (a) => a.map((x) => x.clave).join("|");
    if (firma(nuevos) === firma(novs) && novs.length) return;
    novs = nuevos;
    if (novs.length) secNov.hidden = false;
    const k = actual ? novs.findIndex((x) => x.clave === actual.clave) : -1;
    novI = k >= 0 ? k : 0;
    if (!actual || k < 0 || !secNov.contains(document.activeElement)) pintarNov();
    programarNov();
  };

  // --- En vivo y más tarde (los eventos del portal)
  const pintarEventos = () => {
    const fila = eventos.filter((e) => e.enFila);
    secEventos.hidden = !fila.length;
    if (!fila.length) return;
    const ahora = Date.now();
    secEventos.replaceChildren(el("h3", {}, "En vivo y más tarde"), filaConFlechas(fila.map((e) => {
      const vivo = e.inicio <= ahora && ahora < e.fin;
      const fotoCaja = el("span", { class: "i-evento-foto" });
      if (e.imagenFila) fotoCaja.append(foto(e.imagenFila, ""));
      else fotoCaja.append(el("span", { class: "i-evento-logo" }, e.canal?.logo ? el("img", { src: e.canal.logo, alt: "" }) : el("span", {}, e.nombreCanal)));
      fotoCaja.append(el("span", { class: "i-evento-chip" + (vivo ? " vivo" : "") }, cuandoEvento(e, ahora).toUpperCase()));
      if (vivo) fotoCaja.append(el("span", { class: "i-evento-avance" }, el("i", { style: `width:${Math.round(((ahora - e.inicio) / Math.max(1, e.fin - e.inicio)) * 100)}%` })));
      return el("button", { type: "button", class: "i-evento", "aria-label": `${e.titulo}, ${cuandoEvento(e, ahora)}`,
        onclick: () => (e.canal ? verCanalDesdeInicio(e.canal, "fuente") : toast("Ese canal no está en tu lista")) },
        fotoCaja, el("b", {}, e.titulo), el("small", {}, `${e.canal?.nombre || e.nombreCanal} · ${hhmm(e.inicio / 1000)} a ${hhmm(e.fin / 1000)}`));
    }), "En vivo y más tarde"));
  };
  EventosPortal.cargar().then((l) => { if (!sigueAqui()) return; eventos = l; pintarEventos(); armarNov(); }).catch(() => {});

  // --- lo de Películas y Series (de la Fuente Autorizada)
  if (!cuenta.fuente) { secNov.hidden = true; return; }
  let pelis, series;
  try {
    if (!Fuente.base) await Fuente.cargar(cuenta.fuente);
    [pelis, series] = await Promise.all([Vod.cargar("peli").catch(() => null), Vod.cargar("serie").catch(() => null)]);
  } catch {}
  if (!sigueAqui()) return;
  if (!pelis && !series) {
    secNov.hidden = !eventos.some((e) => e.enNovedades);
    avisoVod.hidden = false;
    avisoVod.textContent = "No se pudieron cargar las películas y series de tu proveedor. Vuelve a abrir Inicio en un momento.";
    return;
  }
  const porId = (id) => pelis?.porId.get(id) || series?.porId.get(id) || null;
  const [d, top] = await Promise.all([DatosPerfil.leer().catch(() => ({})), Top10.cargar().catch(() => null)]);
  if (!sigueAqui()) return;

  // Novedades: las más nuevas de las dos (se le piden sus fotos al portal).
  candidatas = [...(pelis?.items.slice(0, 24) || []), ...(series?.items.slice(0, 14) || [])].sort((a, b) => b.reciente - a.reciente).slice(0, 30);
  candidatas.forEach((it, i) => Extras.quiere(it, i < 10));
  armarNov();
  if (!novs.length) setTimeout(() => { if (sigueAqui() && !novs.length) secNov.hidden = true; }, 15000);


  const avancePor = new Map();
  for (const tipo of ["peli", "serie"]) for (const r of DatosPerfil.sigueViendo(d, tipo)) if (r.durationMs > 0) {
    const k = r.snapshot?.seriesId ? "xs" + String(r.snapshot.seriesId).replace(/^x:/, "") : r.channelId;
    if (!avancePor.has(k)) avancePor.set(k, r.positionMs / r.durationMs);
  }

  // Sigue viendo: películas y capítulos, lo más nuevo primero; sigue directo, sin pasar por la ficha.
  const sigue = [...DatosPerfil.sigueViendo(d, "peli"), ...DatosPerfil.sigueViendo(d, "serie")].sort((a, b) => b.at - a.at).map((r) => {
    if (r.snapshot) {
      const show = series?.porId.get("xs" + String(r.snapshot.seriesId || "").replace(/^x:/, ""));
      return show ? { r, it: show } : null;
    }
    const it = pelis?.porId.get(r.channelId);
    return it ? { r, it } : null;
  }).filter(Boolean);
  const sigueUno = unoPorSerie(sigue).slice(0, 20);
  if (sigueUno.length) {
    secSigue.hidden = false;
    secSigue.replaceChildren(el("h3", {}, "Sigue viendo"), filaConFlechas(sigueUno.map((s) => tarjetaSigue(s, () => seguirViendo(s))), "Sigue viendo"));
  }

  // Mi lista
  const quit = d.quitados || {};
  const miLista = (Array.isArray(d.miLista) ? d.miLista : []).filter((m) => m.listId === vodLista() && (quit["m:" + `${m.listId}|${m.channelId}`] ?? -Infinity) < (m.at || 0))
    .sort((a, b) => (b.at || 0) - (a.at || 0)).map((m) => porId(m.channelId)).filter(Boolean);
  if (miLista.length) {
    secMiLista.hidden = false;
    secMiLista.replaceChildren(el("h3", {}, "Mi lista", el("small", {}, miLista.length === 1 ? "1 título guardado" : `${miLista.length} títulos guardados`)),
      filaQueSeAbre(miLista, "Mi lista", (it) => ({ avance: avancePor.get(it.id) || 0 })));
  }

  // Top 10 y lo recién añadido (películas, luego series, como en la tele)
  const filaTop = (sec, titulo, puestos) => {
    if (!puestos.length) return;
    sec.hidden = false;
    sec.replaceChildren(el("h3", {}, titulo, el("small", {}, "Lo más visto por tu familia y tendencias")),
      filaConFlechas(puestos.map((p) => el("button", { type: "button", class: "v-puesto", "aria-label": `Número ${p.n}: ${p.it.nombre}`, onclick: () => pantallaFicha(p.it) },
        el("span", { class: "v-num", "aria-hidden": "true" }, String(p.n)), el("span", { class: "v-puesto-foto" }, foto(p.it.portada, ""), el("span", { class: "v-portada-nombre" }, p.it.nombre)))), titulo));
  };
  const filaNuevas = (sec, titulo, cat) => {
    const lista = cat?.items.slice(0, 20) || [];
    if (!lista.length) return;
    sec.hidden = false;
    sec.replaceChildren(el("h3", {}, titulo), filaQueSeAbre(lista, titulo, (it) => ({ avance: avancePor.get(it.id) || 0, abajo: cuandoLlego(it.reciente) || it.cat })));
  };
  filaTop(secTopPelis, "Top 10 películas en SAGA+", Top10.enCatalogo(top?.peliculas, pelis));
  filaNuevas(secPelis, "Películas recién añadidas", pelis);
  filaTop(secTopSeries, "Top 10 series en SAGA+", Top10.enCatalogo(top?.series, series));
  filaNuevas(secSeries, "Series recién añadidas", series);

  // Cuando llegan fotos del portal: Novedades y las fotos horizontales de Sigue viendo.
  const oyente = (ids) => {
    if (!sigueAqui()) { Extras.oyentes.delete(oyente); return; }
    if (ids.some((id) => candidatas.some((it) => it.id === id))) armarNov();
    repintarSigue(raiz, ids);
    for (const n of raiz.querySelectorAll(".e-portada.abierta")) if (ids.includes(n.dataset.id)) n._pintar?.();
    if (novs[novI] && !novs[novI].evento && ids.includes(novs[novI].it.id) && !secNov.contains(document.activeElement)) pintarNov();
  };
  Extras.oyentes.add(oyente);
}
