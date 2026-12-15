/* SAGA+ en la web: Películas y Series, como en la tele (Fito, 14 dic 2026).
 * - Las películas y series vienen de la Fuente (el proveedor), directo al navegador, igual que los canales.
 * - Arriba, lo que tienes enfrente en grande; abajo «Lo más nuevo», el Top 10, «Sigue viendo» y una fila por categoría.
 * - «Sigue viendo» y «Mi lista» se guardan en la cuenta: se ven igual en la onn y el Roku.
 * - Ver una película ocupa un lugar de la cuenta, como un canal (iniciar, latido, terminar).
 */
"use strict";

const VOD_PALABRAS_NINOS = ["infantil", "kids", "nino", "ninos", "children", "cartoon", "caricatura", "animad", "familia"];
const plegar = (s) => String(s || "").toLowerCase().normalize("NFD").replace(/[\u0300-\u036f]/g, "");
const vodLista = () => "a" + (Sesion.cuenta?.fuente?.id || "");
// «inicio» si a la ficha se llegó desde Inicio (su botón de regresar vuelve ahí).
let vodRegreso = null;
const anioDe = (...v) => v.map((x) => String(x || "").trim().slice(0, 4)).find((x) => /^(19|20)\d\d$/.test(x)) || "";
const tmdbTam = (url, w) => String(url || "").replace(/\/t\/p\/(original|w\d+)\//, `/t/p/w${w}/`);
const minTxt = (min) => (min >= 60 ? `${Math.floor(min / 60)} h ${String(min % 60).padStart(2, "0")} min` : `${min} min`);
const mmss = (s) => {
  s = Math.max(0, Math.floor(s || 0));
  const h = Math.floor(s / 3600), m = Math.floor((s % 3600) / 60), x = s % 60;
  return h ? `${h}:${String(m).padStart(2, "0")}:${String(x).padStart(2, "0")}` : `${m}:${String(x).padStart(2, "0")}`;
};
const quedanTxt = (posMs, durMs) => {
  const m = Math.max(1, Math.round((durMs - posMs) / 60000));
  return `Quedan ${minTxt(m)}`;
};
const ICO_VOD = {
  der: "M9 5l7 7-7 7", izq: "M15 5l-7 7 7 7", abajo: "M6 9l6 6 6-6", cerrar: "M6 6l12 12M18 6L6 18", atras: "M15 5l-7 7 7 7",
  reinicio: "M4 12a8 8 0 1 0 2.4-5.7M4 4v4.5h4.5", mas: "M12 5v14M5 12h14", check: "M5 12.5l4.5 4.5L19 7.5",
  menos10: "M4 12a8 8 0 1 0 2.4-5.7M4 4v4.5h4.5", mas10: "M20 12a8 8 0 1 1-2.4-5.7M20 4v4.5h-4.5",
};

// ------------------------------------------------------------------ catálogo de la Fuente
/** El catálogo guardado en este navegador (IndexedDB: cabe completo y funciona también sin https). */
const CacheVod = {
  db: null,
  abrir() {
    if (this.db) return this.db;
    this.db = new Promise((ok) => {
      try {
        const r = indexedDB.open("saga", 1);
        r.onupgradeneeded = () => r.result.createObjectStore("cache");
        r.onsuccess = () => ok(r.result);
        r.onerror = () => ok(null);
        r.onblocked = () => ok(null);
      } catch { ok(null); }
    });
    return this.db;
  },
  async leer(k) {
    const db = await this.abrir();
    if (!db) return null;
    return new Promise((ok) => {
      try { const q = db.transaction("cache").objectStore("cache").get(k); q.onsuccess = () => ok(q.result || null); q.onerror = () => ok(null); } catch { ok(null); }
    });
  },
  async guardar(k, v) {
    const db = await this.abrir();
    if (!db) return;
    try { db.transaction("cache", "readwrite").objectStore("cache").put(v, k); } catch { /* sin espacio: no pasa nada */ }
  },
  async borrar(prefijo) {
    const db = await this.abrir();
    if (!db) return;
    await new Promise((ok) => {
      try {
        const st = db.transaction("cache", "readwrite").objectStore("cache");
        const q = st.openCursor();
        q.onsuccess = () => { const c = q.result; if (!c) return ok(); if (String(c.key).startsWith(prefijo)) c.delete(); c.continue(); };
        q.onerror = () => ok();
      } catch { ok(); }
    });
  },
};
const Vod = {
  peli: null, serie: null, pidiendo: {},
  /** Películas o series de la Fuente: { items, cats, porCat, porId } (de lo más nuevo a lo más viejo, como la tele).
   *  El catálogo se guarda en este navegador: abre al instante y, si ya tiene más de 6 horas, se renueva solo
   *  en segundo plano. [fresco] = pedirlo otra vez al proveedor (Ajustes › Actualizar catálogo). */
  cargar(tipo, fresco = false) {
    if (this[tipo] && !fresco) return Promise.resolve(this[tipo]);
    if (this.pidiendo[tipo]) return this.pidiendo[tipo];
    const clave = "vod." + Fuente.clave(tipo);
    this.pidiendo[tipo] = (async () => {
      const ninos = !!Sesion.perfil?.infantil;
      if (!fresco) {
        const g = await CacheVod.leer(clave);
        if (g && Array.isArray(g.items) && g.items.length && Date.now() - g.t < 7 * 86_400_000) {
          if (Date.now() - g.t > HORAS6) this.renovar(tipo, clave);
          this.armadoNinos = ninos;
          this[tipo] = this.armar(g.items, ninos);
          return this[tipo];
        }
      }
      const base = await this.pedirBase(tipo);
      CacheVod.guardar(clave, { t: Date.now(), items: base });
      this.armadoNinos = ninos;
      this[tipo] = this.armar(base, ninos);
      return this[tipo];
    })().finally(() => { this.pidiendo[tipo] = null; });
    return this.pidiendo[tipo];
  },
  /** Lo renueva sin que lo notes (para la próxima vez). */
  renovar(tipo, clave) {
    if (this.renovando?.[tipo]) return;
    (this.renovando ||= {})[tipo] = true;
    this.pedirBase(tipo).then((base) => {
      CacheVod.guardar(clave, { t: Date.now(), items: base });
      if (this[tipo]) this[tipo] = this.armar(base, !!this.armadoNinos);
    }).catch(() => {}).finally(() => { this.renovando[tipo] = false; });
  },
  /** El catálogo como lo da el proveedor, una vez cada título (con todas sus categorías). */
  async pedirBase(tipo) {
    const peli = tipo === "peli";
    const [cats, lista] = await Promise.all([
      Fuente.conReintento(() => Fuente.pedir(Fuente.url(peli ? "get_vod_categories" : "get_series_categories"), 45000, "categorías")),
      Fuente.conReintento(() => Fuente.pedir(Fuente.url(peli ? "get_vod_streams" : "get_series"), 150000, peli ? "películas" : "series")),
    ]);
    const nombreCat = new Map((Array.isArray(cats) ? cats : []).map((c) => [String(c.category_id), String(c.category_name || "").trim()]));
    const items = [];
    // El proveedor repite la misma película en cada categoría donde está: va una sola vez (en todas sus categorías).
    const vistos = new Map();
    for (const x of Array.isArray(lista) ? lista : []) {
      const sid = String(peli ? x.stream_id : x.series_id ?? "");
      if (!sid || sid === "undefined") continue;
      const cat = nombreCat.get(String(x.category_id)) || "Otras";
      const ya = vistos.get(sid);
      if (ya) { if (!ya.cats.includes(cat)) ya.cats.push(cat); continue; }
      const fondo = Array.isArray(x.backdrop_path) ? String(x.backdrop_path[0] || "") : "";
      const it = {
        id: (peli ? "xm" : "xs") + sid, sid, tipo, cat, cats: [cat],
        nombre: String(x.name || x.title || "").trim() || (peli ? `Película ${sid}` : `Serie ${sid}`),
        portada: String((peli ? x.stream_icon : x.cover) || ""),
        fondoProv: fondo,
        ext: String(x.container_extension || "mp4"),
        anio: anioDe(x.year, x.release_date, x.releaseDate, x.releasedate),
        tmdb: /^\d{1,9}$/.test(String(x.tmdb || x.tmdb_id || "")) ? String(x.tmdb || x.tmdb_id) : "",
        trama: String(x.plot || "").trim(), genero: String(x.genre || "").trim(), rating: String(x.rating || ""),
        reparto: String(x.cast || "").trim(), direccion: String(x.director || "").trim(),
        reciente: Number(peli ? x.added : (x.last_modified || x.added)) || Number(sid) || 0,
      };
      vistos.set(sid, it);
      items.push(it);
    }
    items.sort((a, b) => b.reciente - a.reciente);
    return items;
  },
  /** Las filas por categoría. En un perfil infantil, solo las categorías para niños. */
  armar(base, ninos) {
    const items = [];
    for (const b of base) {
      if (!ninos) { items.push({ ...b, cats: [...b.cats] }); continue; }
      const cats = b.cats.filter((c) => VOD_PALABRAS_NINOS.some((w) => plegar(c).includes(w)));
      if (cats.length) items.push({ ...b, cat: cats[0], cats });
    }
    const porCat = new Map(), porId = new Map();
    for (const it of items) {
      porId.set(it.id, it);
      for (const c of it.cats) {
        if (!porCat.has(c)) porCat.set(c, []);
        porCat.get(c).push(it);
      }
    }
    return { items, cats: [...porCat.keys()], porCat, porId };
  },
  info: new Map(),
  /** Lo que el proveedor sabe de una película (o las temporadas y capítulos de una serie). */
  async detalle(it) {
    if (this.info.has(it.id)) return this.info.get(it.id);
    const peli = it.tipo === "peli";
    const r = await Fuente.conReintento(() => Fuente.pedir(Fuente.url(peli ? "get_vod_info" : "get_series_info", peli ? `&vod_id=${it.sid}` : `&series_id=${it.sid}`), 30000, "detalle"));
    const i = r?.info || {};
    const fondo = Array.isArray(i.backdrop_path) ? String(i.backdrop_path[0] || "") : String(i.backdrop_path || "");
    const segs = Number(i.duration_secs) || (() => { const p = String(i.duration || "").split(":").map(Number); return p.length === 3 ? p[0] * 3600 + p[1] * 60 + p[2] : 0; })();
    const d = {
      fondo, trama: String(i.plot || i.description || "").trim(), anio: anioDe(i.releasedate, i.release_date, i.releaseDate, i.year),
      genero: String(i.genre || "").trim(), rating: String(i.rating || ""), minutos: Math.round(segs / 60) || Number(i.episode_run_time) || 0,
      reparto: String(i.cast || i.actors || "").trim(), direccion: String(i.director || "").trim(),
      tmdb: /^\d{1,9}$/.test(String(i.tmdb_id || i.tmdb || "")) ? String(i.tmdb_id || i.tmdb) : "",
      temporadas: [],
    };
    if (!peli) {
      const nombres = new Map((Array.isArray(r?.seasons) ? r.seasons : []).map((s) => [Number(s.season_number), String(s.name || "")]));
      const porTemp = new Map();
      const agregar = (clave, e) => {
        const id = String(e?.id || "");
        if (!id) return;
        const t = Number(e.season) || Number(clave) || 1;
        const n = Number(e.episode_num) || 0;
        const ei = e.info || {};
        const s2 = Number(ei.duration_secs) || (() => { const p = String(ei.duration || "").split(":").map(Number); return p.length === 3 ? p[0] * 3600 + p[1] * 60 + p[2] : 0; })();
        if (!porTemp.has(t)) porTemp.set(t, []);
        porTemp.get(t).push({
          id: "xe" + id, eid: id, temporada: t, episodio: n, ext: String(e.container_extension || "mp4"),
          titulo: String(e.title || "").trim() || `${it.nombre} T${t} E${n}`,
          img: String(ei.movie_image || "") || d.fondo || it.portada, minutos: Math.round(s2 / 60), trama: String(ei.plot || "").trim(),
        });
      };
      const eps = r?.episodes;
      if (eps && !Array.isArray(eps)) for (const [k, v] of Object.entries(eps)) for (const e of v || []) agregar(k, e);
      else if (Array.isArray(eps)) for (const g of eps) (Array.isArray(g) ? g : [g]).forEach((e) => agregar(null, e));
      d.temporadas = [...porTemp.keys()].sort((a, b) => a - b).map((t) => {
        const nm = nombres.get(t);
        return { n: t, nombre: nm && !/^season \d+$/i.test(nm) ? nm : `Temporada ${t}`, caps: porTemp.get(t).sort((a, b) => a.episodio - b.episodio) };
      });
    }
    this.info.set(it.id, d);
    return d;
  },
  /** La dirección para ver una película o un capítulo (con el usuario y la contraseña de la Fuente). */
  senal(it, cap) {
    const u = encodeURIComponent(Fuente.u), p = encodeURIComponent(Fuente.p);
    return cap ? `${Fuente.base}/series/${u}/${p}/${cap.eid}.${cap.ext}` : `${Fuente.base}/movie/${u}/${p}/${it.sid}.${it.ext}`;
  },
};

// ------------------------------------------------------------------ fotos y datos de TMDB (los pide el portal)
const Extras = {
  datos: new Map(), fondos: new Map(), cola: new Map(), pedidos: new Set(), corriendo: false, oyentes: new Set(),
  quiere(it, urgente = false) {
    if (!it || this.pedidos.has(it.id)) return;
    this.pedidos.add(it.id);
    if (urgente) this.cola = new Map([[it.id, it], ...this.cola]);
    else this.cola.set(it.id, it);
    if (!this.corriendo) this.correr();
  },
  async correr() {
    this.corriendo = true;
    await esperar(250);
    try {
      while (this.cola.size) {
        const lote = [...this.cola.values()].slice(0, 6);
        lote.forEach((x) => this.cola.delete(x.id));
        const r = await api("/fondos", { method: "POST", body: { titulos: lote.map((x) => ({ id: x.id, nombre: x.nombre, tipo: x.tipo, anio: x.anio, ...(x.tmdb ? { tmdb: x.tmdb } : {}) })) } });
        if (!r.ok) { await esperar(3000); continue; }
        for (const [id, u] of Object.entries(r.data.fondos || {})) if (u) this.fondos.set(id, u);
        for (const [id, d] of Object.entries(r.data.datos || {})) if (d) this.datos.set(id, d);
        for (const f of this.oyentes) try { f(lote.map((x) => x.id)); } catch {}
      }
    } finally { this.corriendo = false; }
  },
  fondo(it) { return this.fondos.get(it.id) || it.fondoProv || ""; },
};

// ------------------------------------------------------------------ Top 10 (lo calcula el portal cada mañana)
const Top10 = {
  lista: null, pidiendo: null,
  async cargar() {
    if (this.lista) return this.lista;
    if (!this.pidiendo) this.pidiendo = api("/top10").then((r) => (this.lista = r.ok ? r.data : { peliculas: [], series: [] })).finally(() => { this.pidiendo = null; });
    return this.pidiendo;
  },
  // Igual que limpiarTitulo() del portal y TopDiez.limpio() de la tele: así un título se llama igual en todos lados.
  limpio(nombre) {
    let t = String(nombre || "").replace(/^\s*(?:[A-Z]{2,4}\s*\|\s*|(?:ES|EN|LAT|LATAM|LA|MX|US|UK|SUB|SUBS|CAST|ESP|ENG|SPA|DUAL|VOSE|VO|4K|HD|FHD|UHD)\s*[:\-–]\s*)/, "").replace(/\[[^\]]*]/g, " ");
    const anio = (t.match(/\((19\d\d|20\d\d)\)/) || t.match(/\b(19\d\d|20\d\d)\s*$/) || [])[1] || "";
    t = t.replace(/\((19\d\d|20\d\d)\)/g, " ").replace(/\b(19\d\d|20\d\d)\s*$/, " ").replace(/\b(4k|uhd|fhd|hd|sd|hdr|1080p|720p|2160p|latino|castellano|subtitulad[ao]|sub|dual|cam|ts)\b/gi, " ");
    const plano = t.normalize("NFD").replace(/[\u0300-\u036f]/g, "").toLowerCase().replace(/&/g, " y ").replace(/[^a-z0-9ñ]+/g, " ").trim();
    return [plano, anio];
  },
  /** Los primeros 10 del Top que hay en el catálogo de la Fuente, en el orden del portal. */
  enCatalogo(top, cat) {
    if (!top?.length || !cat?.items.length) return [];
    const porNombre = new Map();
    for (const it of cat.items) {
      const [t, a] = this.limpio(it.nombre);
      if (t.length >= 2) { if (!porNombre.has(t)) porNombre.set(t, []); porNombre.get(t).push([it, it.anio || a]); }
    }
    const elegir = (c, anio) => {
      if (!c?.length) return null;
      const y = Number(anio);
      if (!y) return c[0][0];
      return (c.find((x) => x[1] === anio) || c.find(([, a]) => !a || Math.abs(Number(a) - y) <= 1) || [])[0] || null;
    };
    const usados = new Set(), out = [];
    for (const x of top) {
      if (out.length >= 10) break;
      const it = elegir(porNombre.get(x.t), x.anio) || (x.o && x.o.length >= 2 ? elegir(porNombre.get(x.o), x.anio) : null);
      if (!it || usados.has(it.id)) continue;
      usados.add(it.id);
      out.push({ n: out.length + 1, it, x });
    }
    return out;
  },
  porque(x, serie) {
    if (x.origen === "familia") return serie ? `La ven ${x.perfiles} de tu familia esta semana` : `La vieron ${x.perfiles} de tu familia esta semana`;
    return "Tendencia esta semana";
  },
};

// ------------------------------------------------------------------ «Sigue viendo» y «Mi lista» (en la cuenta, como la tele)
const DatosPerfil = {
  remoto: null, cuando: 0, pid: null,
  async leer(forzar = false) {
    const pid = Sesion.perfil?.id;
    if (!pid) return {};
    // Si se está guardando algo (dónde ibas, Mi lista), primero eso.
    if (this.cadena) await this.cadena.catch(() => {});
    if (!forzar && this.pid === pid && this.remoto && Date.now() - this.cuando < 20000) return this.remoto;
    const r = await api(`/perfiles/${encodeURIComponent(pid)}/datos`);
    if (!r.ok) return this.pid === pid && this.remoto ? this.remoto : {};
    let d = {};
    if (r.data?.datos) { try { d = JSON.parse(r.data.datos); } catch { d = {}; } }
    if (!d || typeof d !== "object" || Array.isArray(d)) d = {};
    this.remoto = d; this.cuando = Date.now(); this.pid = pid; this.at = Number(r.data?.cambiado) || 0;
    return d;
  },
  async leerSinEsperar(pid) {
    const r = await api(`/perfiles/${encodeURIComponent(pid)}/datos`);
    if (!r.ok) throw new Error("sin datos");
    let d = {};
    if (r.data?.datos) { try { d = JSON.parse(r.data.datos); } catch { throw new Error("datos raros"); } }
    if (!d || typeof d !== "object" || Array.isArray(d)) throw new Error("datos raros");
    this.at = Number(r.data?.cambiado) || 0;
    return d;
  },
  /** Cambia los datos del perfil en la cuenta: se leen los más nuevos, se cambia lo tuyo y se guardan (gana lo más nuevo). */
  async cambiar(fn) {
    const pid = Sesion.perfil?.id;
    if (!pid || !Sesion.token) return false;
    const prev = this.cadena || Promise.resolve();
    const tarea = prev.then(async () => {
      const d = JSON.parse(JSON.stringify(await this.leerSinEsperar(pid)));
      if (Sesion.perfil?.id !== pid) return false;
      const antes = JSON.stringify(d);
      fn(d);
      if (JSON.stringify(d) === antes) return true;
      const cambiado = Math.max(Date.now(), (this.at || 0) + 1);
      d.updatedAt = cambiado;
      const u = await api(`/perfiles/${encodeURIComponent(pid)}/datos`, { method: "PUT", body: { datos: JSON.stringify(d), cambiado } });
      if (u.ok) { this.remoto = d; this.cuando = Date.now(); this.at = cambiado; }
      return u.ok;
    }).catch(() => false);
    this.cadena = tarea;
    return tarea;
  },
  clave: (canal) => `${vodLista()}|${canal}`,
  /** Dónde vas de una película o un capítulo (y la copia del capítulo, para que la onn lo pueda seguir). */
  anotarAvance(it, cap, posMs, durMs) {
    const ahora = Date.now();
    const canal = cap ? cap.id : it.id;
    const item = {
      channelId: canal, listId: vodLista(), kind: it.tipo === "peli" ? "MOVIE" : "SERIES", at: ahora,
      positionMs: Math.round(posMs), durationMs: Math.round(durMs), nombre: it.nombre, imagen: it.portada,
    };
    if (cap) item.snapshot = {
      id: cap.id, num: 0, name: cap.titulo, url: `${Fuente.base}/series/~fitou~/~fitop~/${cap.eid}.${cap.ext}`, logo: cap.img,
      group: it.nombre, kind: "SERIES", seriesId: "x:" + it.sid, season: cap.temporada, episode: cap.episodio,
    };
    const termino = durMs > 0 && posMs >= durMs * 0.95;
    return this.cambiar((d) => {
      const k = this.clave(canal);
      d.recents = (Array.isArray(d.recents) ? d.recents : []).filter((r) => `${r.listId}|${r.channelId}` !== k);
      if (termino) {
        d.vistos = { ...(d.vistos || {}), [k]: ahora };
      } else {
        d.recents.unshift(item);
        d.recents = d.recents.slice(0, 60);
      }
    });
  },
  enMiLista(d, it) { return (d.miLista || []).some((m) => m.listId === vodLista() && m.channelId === it.id); },
  alternarMiLista(it, agregar) {
    const ahora = Date.now(), k = this.clave(it.id);
    return this.cambiar((d) => {
      d.miLista = (Array.isArray(d.miLista) ? d.miLista : []).filter((m) => `${m.listId}|${m.channelId}` !== k);
      d.quitados = { ...(d.quitados || {}) };
      if (agregar) {
        d.miLista.unshift({ channelId: it.id, listId: vodLista(), kind: it.tipo === "peli" ? "MOVIE" : "SERIES", at: ahora, nombre: it.nombre, imagen: it.portada });
        delete d.quitados["m:" + k];
      } else d.quitados["m:" + k] = ahora;
    });
  },
  /** Lo que dejaste a medias de películas (o capítulos de series), lo más nuevo primero. */
  sigueViendo(d, tipo) {
    const vistos = d.vistos || {}, quit = d.quitados || {};
    return (Array.isArray(d.recents) ? d.recents : []).filter((r) => {
      if (r.listId !== vodLista()) return false;
      if ((tipo === "peli" ? "MOVIE" : "SERIES") !== r.kind) return false;
      if (!(r.positionMs > 0)) return false;
      const k = `${r.listId}|${r.channelId}`;
      return (vistos[k] ?? -Infinity) < r.at && (quit["r:" + k] ?? -Infinity) < r.at;
    }).sort((a, b) => b.at - a.at);
  },
};

// ------------------------------------------------------------------ el riel (igual que en TV)
function rielVod(activo) {
  const perfil = Sesion.perfil;
  const ir = (k) => {
    if (k === activo) return;
    if (k === "buscar" && window.pantallaBuscar) return pantallaBuscar();
    if (k === "tv" || k === "recientes" || k === "buscar") return pantallaTV();
    if (k === "peliculas") return pantallaVod("peli");
    if (k === "series") return pantallaVod("serie");
    if (k === "inicio" && window.pantallaInicio) return pantallaInicio();
    if (k === "ajustes" && window.pantallaAjustes) return pantallaAjustes();
    toast(k === "inicio" ? "Inicio llega pronto a la web." : "Ajustes está en TV, abajo del menú.");
  };
  const items = [["inicio", "home", "Inicio"], ["tv", "remote", "TV"], ["recientes", "clock", "Recientes"], ["peliculas", "clap", "Películas"], ["series", "seasons", "Series"], ["buscar", "search", "Buscar"]];
  const riel = el("aside", { class: "riel" },
    el("button", { class: "yo", type: "button", "aria-label": `Cambiar perfil (ahora: ${perfil.nombre})`, onclick: () => pantallaPerfiles() }, el("img", { src: avatarDe(perfil.avatar), alt: "" })),
    el("nav", { "aria-label": "Menú" }, items.map(([k, ic, txt]) => el("button", { type: "button", class: "ir" + (k === activo ? " on" : ""), "aria-current": k === activo ? "page" : null, onclick: () => ir(k) }, el("img", { src: ICONO(ic), alt: "" }), txt))),
    el("button", { type: "button", class: "ir" + (activo === "ajustes" ? " on" : ""), "aria-current": activo === "ajustes" ? "page" : null, onclick: () => ir("ajustes") }, el("img", { src: ICONO("settings"), alt: "" }), "Ajustes"),
    el("img", { class: "marca", src: "/img/logo_play.png", alt: "SAGA+" }));
  // En el cel: abajo las secciones y tu foto (con Cambiar de perfil y Ajustes).
  const tabs = el("nav", { class: "tabs", "aria-label": "Menú" },
    [["inicio", "home", "Inicio"], ["tv", "remote", "TV"], ["peliculas", "clap", "Películas"], ["series", "seasons", "Series"], ["buscar", "search", "Buscar"]]
      .map(([k, ic, txt]) => el("button", { type: "button", class: k === activo ? "on" : "", onclick: () => ir(k) }, el("img", { src: ICONO(ic), alt: "" }), txt)), tabYo(activo === "ajustes"));
  return { riel, tabs };
}
const svgVod = (d, w = 2.4, tam = 20) => {
  const s = document.createElement("span");
  s.className = "v-ico";
  s.innerHTML = `<svg width="${tam}" height="${tam}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="${w}" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="${d}"></path></svg>`;
  return s;
};
const icoHtml = (html, tam = 20) => { const s = document.createElement("span"); s.className = "v-ico"; s.innerHTML = `<svg width="${tam}" height="${tam}" viewBox="0 0 24 24" aria-hidden="true">${html}</svg>`; return s; };
const ICO_EPIS = '<rect x="3" y="4" width="18" height="12" rx="2" fill="none" stroke="currentColor" stroke-width="2"></rect><path d="M7 20h10" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"></path>';
const ICO_SIG = '<path d="M5.5 5.5L15 12l-9.5 6.5z" fill="currentColor"></path><rect x="17" y="5" width="2.4" height="14" rx="1" fill="currentColor"></rect>';
const playSvg = (tam = 22) => { const s = document.createElement("span"); s.className = "v-ico"; s.innerHTML = `<svg width="${tam}" height="${tam}" viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><path d="M7 4.5v15l13-7.5z"></path></svg>`; return s; };
/** Una foto que, si no carga, deja el recuadro con el nombre (sin icono roto). */
function foto(src, alt = "", respaldo = "") {
  const i = el("img", { src: src || respaldo || "", alt, loading: "lazy", decoding: "async" });
  if (!src && !respaldo) i.classList.add("sin");
  // Si la foto no abre (a veces el proveedor la tiene rota), la de respaldo; si tampoco, nada.
  const fallo = () => {
    if (respaldo && i.getAttribute("src") !== respaldo) { i.src = respaldo; return; }
    i.removeEventListener("error", fallo);
    i.removeAttribute("src");
    i.classList.add("sin");
  };
  i.addEventListener("error", fallo);
  return i;
}
/** La foto de la serie, para los capítulos que no traen la suya o la tienen rota. */
const fotoDeSerie = (it) => { const f = Extras.fondo(it); return f ? tmdbTam(f, 780) : Vod.info.get(it.id)?.fondo || it.portada || ""; };
/**
 * Una tarjeta de «Sigue viendo» como en la tele (estilo Disney+): la foto sin letras del título con su logo a la
 * izquierda (de un capítulo, la foto y el logo de su serie). Sin logo, el nombre abajo; si solo hay portada vertical,
 * la portada nítida a la izquierda sobre su versión difuminada. Abajo: «T1 E3 · Quedan 24 min».
 * [s] = { r (lo guardado en la cuenta), it (la película o la serie) }.
 */
function tarjetaSigue(s, onclick) {
  const ep = !!s.r.snapshot, ref = s.it;
  Extras.quiere(ref);
  const quedan = quedanTxt(s.r.positionMs, s.r.durationMs);
  const caja = el("span", { class: "s-foto" });
  const pct = Math.max(2, Math.round((s.r.positionMs / Math.max(1, s.r.durationMs)) * 100));
  const pintar = () => {
    const x = Extras.datos.get(ref.id) || {};
    const fondo = Extras.fondo(ref), logo = x.logo || "";
    let src = "", vertical = false;
    if (fondo && (logo || !ep)) src = tmdbTam(fondo, 780);
    else if (ep && s.r.snapshot.logo) src = s.r.snapshot.logo;
    else if (fondo) src = tmdbTam(fondo, 780);
    else { src = ref.portada || ""; vertical = true; }
    const img = foto(src, "");
    img.classList.add("s-img");
    caja.classList.toggle("vertical", vertical);
    const conLogo = () => !!logo && !caja.classList.contains("vertical");
    const nombre = () => (conLogo() ? el("img", { class: "s-logo", src: tmdbTam(logo, 500), alt: ref.nombre }) : el("b", { class: "s-titulo" }, ref.nombre));
    const armar = () => caja.replaceChildren(img, el("img", { class: "s-portada", src: ref.portada || "", alt: "", loading: "lazy" }), el("span", { class: "s-abajo" }),
      ...(conLogo() ? [el("span", { class: "s-lado" })] : []), nombre(), el("span", { class: "s-avance" }, el("i", { style: `width:${pct}%` })));
    // Si la «horizontal» salió vertical: como portada.
    img.addEventListener("load", () => { if (img.naturalHeight > img.naturalWidth && !caja.classList.contains("vertical")) { caja.classList.add("vertical"); armar(); } }, { once: true });
    armar();
  };
  pintar();
  const b = el("button", { type: "button", class: "s-tarjeta", "data-sigue": ref.id, "aria-label": `${ep ? `${ref.nombre}, T${s.r.snapshot.season} E${s.r.snapshot.episode}` : ref.nombre}, ${quedan}`, onclick },
    caja, el("small", {}, ep && s.r.snapshot.season ? `T${s.r.snapshot.season} E${s.r.snapshot.episode} · ${quedan}` : quedan));
  b._pintar = pintar;
  return b;
}
/**
 * «Sigue viendo»: de cada serie, solo su capítulo más adelantado (temporada y capítulo), en el lugar de lo último
 * que se vio de ella. Igual que la onn y el Roku. [lista] = [{ r, it }], lo más nuevo primero.
 */
function unoPorSerie(lista) {
  const valor = (x) => (Number(x.r.snapshot?.season) || 0) * 10000 + (Number(x.r.snapshot?.episode) || 0);
  const mejor = new Map();
  for (const s of lista) if (s.r.snapshot) { const o = mejor.get(s.it.id); if (!o || valor(s) > valor(o)) mejor.set(s.it.id, s); }
  const usadas = new Set();
  return lista.map((s) => {
    if (!s.r.snapshot) return usadas.has(s.it.id) ? null : (usadas.add(s.it.id), s);
    if (usadas.has(s.it.id)) return null;
    usadas.add(s.it.id);
    return mejor.get(s.it.id);
  }).filter(Boolean);
}
/** Seguir donde ibas (película o capítulo), directo, sin pasar por la ficha. */
function seguirViendo(s) {
  if (s.r.snapshot) {
    const sn = s.r.snapshot;
    const cap = { id: sn.id, eid: String(sn.id).slice(2), ext: String(sn.url || "").split(".").pop() || "mp4", titulo: sn.name, temporada: sn.season, episodio: sn.episode, img: sn.logo };
    pantallaVer(s.it, cap, s.r.positionMs / 1000);
  } else pantallaVer(s.it, null, s.r.positionMs / 1000);
}
/** Cuando llegan fotos o logos del portal: se vuelven a pintar las tarjetas de «Sigue viendo» de esos títulos. */
function repintarSigue(raiz, ids) {
  for (const n of raiz.querySelectorAll("[data-sigue]")) if (ids.includes(n.dataset.sigue)) n._pintar?.();
}

/** Una fila que se mueve con las flechas (o deslizando). */
function filaConFlechas(contenido, nombre) {
  const pista = el("div", { class: "v-pista" }, contenido);
  const mover = (dir) => pista.scrollBy({ left: dir * Math.max(300, pista.clientWidth * 0.8), behavior: "smooth" });
  const izq = el("button", { type: "button", class: "v-flecha izq", "aria-label": `Atrás en ${nombre}`, onclick: () => mover(-1) }, svgVod(ICO_VOD.izq));
  const der = el("button", { type: "button", class: "v-flecha der", "aria-label": `Más de ${nombre}`, onclick: () => mover(1) }, svgVod(ICO_VOD.der));
  const ver = () => {
    izq.hidden = pista.scrollLeft < 24;
    der.hidden = pista.scrollLeft + pista.clientWidth >= pista.scrollWidth - 8;
  };
  pista.addEventListener("scroll", ver, { passive: true });
  requestAnimationFrame(ver);
  setTimeout(ver, 400);
  return el("div", { class: "v-fila-mover" }, izq, pista, der);
}

// ------------------------------------------------------------------ Películas / Series
async function pantallaVod(tipo, catInicial = null) {
  Player.apagar(true);
  vodRegreso = null;
  try { sessionStorage.setItem("saga.pantalla", "vod"); } catch {}
  const serie = tipo === "serie";
  const titulo = serie ? "Series" : "Películas";
  const { riel, tabs } = rielVod(serie ? "series" : "peliculas");
  const contenido = el("main", { class: "v-main" });
  const raiz = el("div", { class: "vod" }, riel, contenido, tabs);
  pantalla(raiz);
  contenido.append(el("div", { class: "v-cargando" }, el("div", { class: "orbita", "aria-label": "Cargando" }), el("p", {}, `Cargando ${titulo.toLowerCase()} de tu proveedor…`)));
  if (!Sesion.cuenta?.fuente) {
    contenido.replaceChildren(el("div", { class: "v-vacio" }, el("h2", {}, `Tu cuenta no trae ${titulo.toLowerCase()}`), el("p", {}, "Las películas y series vienen de la Fuente Autorizada de tu cuenta.")));
    return;
  }
  let cat;
  try {
    if (!Fuente.base) await Fuente.cargar(Sesion.cuenta.fuente);
    cat = await Vod.cargar(tipo);
  } catch (e) {
    if (!app.contains(raiz)) return;
    contenido.replaceChildren(el("div", { class: "v-vacio" }, el("h2", {}, `No se pudieron cargar las ${titulo.toLowerCase()}`), el("p", {}, String(e.message || e)),
      el("button", { type: "button", class: "pildora", onclick: () => pantallaVod(tipo) }, "Intentar otra vez")));
    return;
  }
  if (!app.contains(raiz)) return;
  if (!cat.items.length) {
    contenido.replaceChildren(el("div", { class: "v-vacio" }, el("h2", {}, `Tu proveedor no trae ${titulo.toLowerCase()}`)));
    return;
  }

  // --- arriba: lo que tienes enfrente, en grande (cambia cuando te detienes un instante en una portada)
  const fondoImg = el("img", { alt: "", class: "v-fondo-img" });
  const fondoPortada = el("img", { alt: "", class: "v-fondo-portada" });
  const fondo = el("div", { class: "v-fondo", "aria-hidden": "true" }, fondoImg, fondoPortada);
  const aTitulo = el("h2", { class: "v-a-titulo" });
  const aLogo = el("img", { class: "v-a-logo", alt: "" });
  const aTags = el("div", { class: "v-a-tags" });
  const aMeta = el("p", { class: "v-a-meta" });
  const aTrama = el("p", { class: "v-a-trama" });
  const arriba = el("section", { class: "v-arriba", "aria-live": "polite" }, el("div", { class: "v-a-nombre" }, aLogo, aTitulo), aTags, aMeta, aTrama);
  let enfrente = null, enfrenteT = null;
  const pintarArriba = (it, puesto) => {
    enfrente = it;
    const x = Extras.datos.get(it.id) || {};
    const f = Extras.fondo(it);
    if (f) { fondoImg.src = tmdbTam(f, 1280); fondo.classList.remove("borroso"); }
    else { fondoImg.src = it.portada || ""; fondoPortada.src = it.portada || ""; fondo.classList.add("borroso"); }
    aTitulo.textContent = it.nombre;
    if (x.logo) { aLogo.src = tmdbTam(x.logo, 500); aLogo.alt = it.nombre; aLogo.hidden = false; aTitulo.hidden = true; }
    else { aLogo.hidden = true; aTitulo.hidden = false; }
    aTags.replaceChildren(
      ...(Date.now() / 1000 - it.reciente < 21 * 86400 && it.reciente > 1e9 ? [el("span", { class: "v-cinta" }, "Nuevo")] : []),
      ...(puesto ? [el("span", { class: "v-top" + (puesto.x.origen === "familia" ? " familia" : "") }, el("i"), Top10.porque(puesto.x, serie))] : []),
    );
    const partes = [it.anio || x.estreno?.slice(0, 4), x.generos || it.genero, x.clasif].filter(Boolean);
    aMeta.replaceChildren(...partes.flatMap((p, i) => (i ? [el("span", { class: "sep" }, "|"), el("span", {}, p)] : [el("span", {}, p)])),
      ...(x.imdb ? [el("span", { class: "sep" }, "|"), el("span", { class: "imdb" }, `IMDb ${x.imdb}`)] : []));
    aTrama.textContent = it.trama || x.sinopsis || "";
    Extras.quiere(it, true);
  };
  const quiereArriba = (it, puesto) => {
    clearTimeout(enfrenteT);
    enfrenteT = setTimeout(() => pintarArriba(it, puesto), enfrente ? 220 : 0);
  };
  const oyente = (ids) => {
    if (!app.contains(raiz)) { Extras.oyentes.delete(oyente); return; }
    if (enfrente && ids.includes(enfrente.id)) pintarArriba(enfrente, puestos.find((p) => p.it.id === enfrente.id));
    repintarSigue(raiz, ids);
    for (const id of ids) for (const img of raiz.querySelectorAll(`img[data-ancha="${CSS.escape(id)}"]`)) {
      const it = cat.porId.get(id);
      const f = it && Extras.fondo(it);
      if (f) { img.src = tmdbTam(f, 780); img.parentElement?.classList.remove("sin-ancha"); }
    }
  };
  Extras.oyentes.add(oyente);

  const abrir = (it) => (it.tipo === "peli" ? pantallaFicha(it) : pantallaFicha(it));
  const tarjetaAncha = (it, puesto) => {
    const f = Extras.fondo(it);
    const img = foto(f ? tmdbTam(f, 780) : it.portada, "");
    img.dataset.ancha = it.id;
    const a = el("button", { type: "button", class: "v-ancha" + (f ? "" : " sin-ancha"), "aria-label": it.nombre, onclick: () => abrir(it),
      onmouseenter: () => quiereArriba(it, puesto), onfocus: () => quiereArriba(it, puesto) },
      img, el("img", { class: "v-ancha-portada", src: it.portada || "", alt: "", loading: "lazy" }), el("span", { class: "v-sombra" }),
      ...(Date.now() / 1000 - it.reciente < 21 * 86400 && it.reciente > 1e9 ? [el("span", { class: "v-cinta chica" }, "Nuevo")] : []),
      el("span", { class: "v-ancha-nombre" }, it.nombre));
    Extras.quiere(it);
    return a;
  };
  const portada = (it, avance = 0) => el("button", { type: "button", class: "v-portada", "aria-label": it.nombre, onclick: () => abrir(it) },
    foto(it.portada, ""), el("span", { class: "v-portada-nombre" }, it.nombre),
    ...(avance > 0 ? [el("span", { class: "v-avance" }, el("i", { style: `width:${Math.round(avance * 100)}%` }))] : []));

  // --- datos de la cuenta (Sigue viendo) y Top 10
  const [d, top] = await Promise.all([DatosPerfil.leer().catch(() => ({})), Top10.cargar().catch(() => null)]);
  if (!app.contains(raiz)) return;
  const puestos = Top10.enCatalogo(serie ? top?.series : top?.peliculas, cat);
  const avancePor = new Map();
  for (const r of DatosPerfil.sigueViendo(d, tipo)) if (r.durationMs > 0) avancePor.set(r.snapshot?.seriesId ? "xs" + r.snapshot.seriesId.slice(2) : r.channelId, r.positionMs / r.durationMs);

  // --- encabezado: título y Categorías
  let catSel = catInicial;
  const bCats = el("button", { type: "button", class: "v-bcats", "aria-haspopup": "dialog", onclick: () => abrirCats() }, el("span"), svgVod(ICO_VOD.abajo, 2.6, 16));
  const cabeza = el("header", { class: "v-cabeza" }, el("h1", {}, titulo), bCats);
  const cuerpo = el("div", { class: "v-cuerpo" });
  contenido.replaceChildren(fondo, cabeza, cuerpo);

  const filas = () => {
    const nuevos = cat.items.slice(0, 24);
    const bloques = [arriba];
    bloques.push(el("section", { class: "v-fila", "aria-label": "Lo más nuevo" }, el("h3", {}, "Lo más nuevo"), filaConFlechas(nuevos.map((it) => tarjetaAncha(it)), "Lo más nuevo")));
    if (puestos.length) {
      bloques.push(el("section", { class: "v-fila v-top10", "aria-label": "Top 10 en SAGA+" }, el("h3", {}, "Top 10 en SAGA+", el("small", {}, "Lo más visto por tu familia y tendencias")),
        filaConFlechas(puestos.map((p) => el("button", { type: "button", class: "v-puesto", "aria-label": `Número ${p.n}: ${p.it.nombre}`, onclick: () => abrir(p.it),
          onmouseenter: () => quiereArriba(p.it, p), onfocus: () => quiereArriba(p.it, p) },
          el("span", { class: "v-num", "aria-hidden": "true" }, String(p.n)), el("span", { class: "v-puesto-foto" }, foto(p.it.portada, ""), el("span", { class: "v-portada-nombre" }, p.it.nombre)))), "Top 10")));
    }
    const sigue = DatosPerfil.sigueViendo(d, tipo).map((r) => {
      if (r.snapshot) {
        const show = cat.porId.get("xs" + String(r.snapshot.seriesId || "").replace(/^x:/, ""));
        return show ? { r, it: show } : null;
      }
      const it = cat.porId.get(r.channelId);
      return it ? { r, it } : null;
    }).filter(Boolean);
    const sigueUno = unoPorSerie(sigue).slice(0, 20);
    if (sigueUno.length) {
      bloques.push(el("section", { class: "v-fila", "aria-label": "Sigue viendo" }, el("h3", {}, "Sigue viendo"),
        filaConFlechas(sigueUno.map((s) => tarjetaSigue(s, () => seguirViendo(s))), "Sigue viendo")));
    }
    // Una fila por categoría (se llenan cuando llegan a la vista).
    const vista = new IntersectionObserver((ents) => {
      for (const e of ents) {
        if (!e.isIntersecting) continue;
        vista.unobserve(e.target);
        const c = e.target.dataset.cat;
        const lista = cat.porCat.get(c) || [];
        const pista = lista.slice(0, 20).map((it) => portada(it, avancePor.get(it.id) || 0));
        if (lista.length > 20) pista.push(el("button", { type: "button", class: "v-vertodo", onclick: () => elegirCat(c) }, svgVod(ICO_VOD.der, 2.4, 28), "Ver todo", el("small", {}, `${lista.length} títulos`)));
        e.target.querySelector(".v-espera")?.replaceWith(filaConFlechas(pista, c));
      }
    }, { rootMargin: "600px 0px" });
    for (const c of cat.cats) {
      const n = cat.porCat.get(c).length;
      const s = el("section", { class: "v-fila v-cat", "aria-label": c, "data-cat": c },
        el("h3", {}, el("button", { type: "button", class: "v-cat-titulo", onclick: () => elegirCat(c) }, c), el("small", {}, n === 1 ? "1 título" : `${n} títulos`)),
        el("div", { class: "v-espera" }));
      vista.observe(s);
      bloques.push(s);
    }
    cuerpo.replaceChildren(...bloques);
    pintarArriba(nuevos[0] || cat.items[0], puestos.find((p) => p.it.id === (nuevos[0] || cat.items[0]).id));
    fondo.hidden = false;
  };
  const rejilla = (c) => {
    const lista = cat.porCat.get(c) || [];
    fondo.hidden = true;
    const caja = el("div", { class: "v-rejilla" });
    let puestas = 0;
    const mas = () => {
      const tanda = lista.slice(puestas, puestas + 60);
      puestas += tanda.length;
      caja.append(...tanda.map((it) => portada(it, avancePor.get(it.id) || 0)));
      if (puestas >= lista.length) obs.disconnect();
    };
    const centinela = el("div", { class: "v-centinela" });
    const obs = new IntersectionObserver((e) => { if (e.some((x) => x.isIntersecting)) mas(); }, { rootMargin: "800px 0px" });
    cuerpo.replaceChildren(el("section", { class: "v-cat-sola" }, el("h2", {}, c, el("small", {}, lista.length === 1 ? "1 título" : `${lista.length} títulos`)), caja, centinela));
    mas();
    obs.observe(centinela);
    contenido.scrollTop = 0;
  };
  const elegirCat = (c) => {
    catSel = c;
    bCats.firstChild.textContent = c || "Todo";
    if (c) rejilla(c); else filas();
  };

  // --- panel de Categorías (a la derecha, como en la tele)
  const abrirCats = () => {
    const cerrar = () => { velo.remove(); panel.remove(); document.removeEventListener("keydown", esc); bCats.focus(); };
    const esc = (e) => { if (e.key === "Escape") cerrar(); };
    const opcion = (c, n) => el("button", { type: "button", role: "option", "aria-selected": String((catSel || null) === c), class: "v-cat-op" + ((catSel || null) === c ? " on" : ""),
      onclick: () => { cerrar(); elegirCat(c); } }, el("span", {}, c || "Todo"), el("small", {}, n.toLocaleString("es-MX")));
    const velo = el("button", { type: "button", class: "v-velo", "aria-label": "Cerrar categorías", onclick: cerrar });
    const panel = el("section", { class: "v-panel", role: "dialog", "aria-label": "Categorías" },
      el("div", { class: "v-panel-cabeza" }, el("h2", {}, "Categorías"), el("button", { type: "button", class: "v-cerrar", "aria-label": "Cerrar", onclick: cerrar }, svgVod(ICO_VOD.cerrar))),
      el("div", { class: "v-panel-lista", role: "listbox", "aria-label": `Categorías de ${titulo.toLowerCase()}` }, opcion(null, cat.items.length), ...cat.cats.map((c) => opcion(c, cat.porCat.get(c).length))));
    raiz.append(velo, panel);
    document.addEventListener("keydown", esc);
    panel.querySelector(".v-cat-op.on")?.focus();
  };
  elegirCat(catSel && cat.porCat.has(catSel) ? catSel : null);
}

// ------------------------------------------------------------------ ficha de una película o una serie
async function pantallaFicha(it) {
  const serie = it.tipo === "serie";
  const { riel, tabs } = rielVod(serie ? "series" : "peliculas");
  const fondoImg = el("img", { alt: "", class: "f-fondo-img" });
  const fondoPortada = el("img", { alt: "", class: "f-fondo-portada" });
  const fondo = el("div", { class: "f-fondo", "aria-hidden": "true" }, fondoImg, fondoPortada);
  const ruta = vodRegreso === "inicio" && window.pantallaInicio
    ? el("button", { type: "button", class: "f-ruta", onclick: () => pantallaInicio() }, svgVod(ICO_VOD.atras, 2.4, 18), "Inicio")
    : vodRegreso === "buscar" && window.pantallaBuscar
    ? el("button", { type: "button", class: "f-ruta", onclick: () => pantallaBuscar() }, svgVod(ICO_VOD.atras, 2.4, 18), "Buscar")
    : el("button", { type: "button", class: "f-ruta", onclick: () => pantallaVod(it.tipo) }, svgVod(ICO_VOD.atras, 2.4, 18), `${serie ? "Series" : "Películas"} · ${it.cat}`);
  const nombre = el("h1", { class: "f-titulo" }, it.nombre);
  const logo = el("img", { class: "f-logo", alt: it.nombre, hidden: true });
  const meta = el("div", { class: "f-meta" });
  const trama = el("p", { class: "f-trama" }, it.trama || "");
  const creditos = el("div", { class: "f-creditos" });
  const botones = el("div", { class: "f-botones" });
  const aviso = el("div", { class: "f-aviso", role: "status", hidden: true });
  const abajo = el("section", { class: "f-abajo" });
  const contenido = el("main", { class: "f-main" }, fondo, el("section", { class: "f-info" }, ruta, el("div", { class: "f-nombre" }, logo, nombre), meta, trama, creditos, botones), aviso, abajo);
  const raiz = el("div", { class: "vod ficha" }, riel, contenido, tabs);
  pantalla(raiz);
  Extras.quiere(it, true);

  const pintarFondo = (det) => {
    const f = Extras.fondo(it) || det?.fondo;
    if (f) { fondoImg.src = tmdbTam(f, 1280); fondo.classList.remove("borroso"); }
    else { fondoImg.src = it.portada || ""; fondoPortada.src = it.portada || ""; fondo.classList.add("borroso"); }
  };
  pintarFondo(null);
  let det = null, d = {};
  const pintarMeta = () => {
    const x = Extras.datos.get(it.id) || {};
    if (x.logo) { logo.src = tmdbTam(x.logo, 500); logo.hidden = false; nombre.hidden = true; }
    const temporadas = det?.temporadas?.length;
    const partes = [det?.anio || it.anio, det?.genero || it.genero || x.generos, serie ? (temporadas ? (temporadas === 1 ? "1 temporada" : `${temporadas} temporadas`) : "") : (det?.minutos ? minTxt(det.minutos) : ""), x.clasif].filter(Boolean);
    meta.replaceChildren(...partes.flatMap((p, i) => (i ? [el("span", { class: "sep" }, "|"), el("span", {}, p)] : [el("span", {}, p)])),
      ...(x.imdb || det?.rating ? [el("span", { class: "sep" }, "|"), el("span", { class: "imdb" }, x.imdb ? `IMDb ${x.imdb}` : `★ ${det.rating}`)] : []));
    trama.textContent = det?.trama || it.trama || x.sinopsis || "";
    const rep = det?.reparto || it.reparto || x.reparto, dir = det?.direccion || it.direccion || x.direccion;
    creditos.replaceChildren(...(rep ? [el("span", {}, `Reparto: ${rep}`)] : []), ...(dir ? [el("span", {}, `Dirección: ${dir}`)] : []));
  };
  const oyente = (ids) => {
    if (!app.contains(raiz)) { Extras.oyentes.delete(oyente); return; }
    if (ids.includes(it.id)) { pintarFondo(det); pintarMeta(); }
  };
  Extras.oyentes.add(oyente);
  pintarMeta();

  const avisar = (txt) => {
    aviso.replaceChildren(el("span", { class: "f-aviso-check" }, svgVod(ICO_VOD.check, 2.8, 16)), txt);
    aviso.hidden = false;
    clearTimeout(avisar.t);
    avisar.t = setTimeout(() => { aviso.hidden = true; }, 2600);
  };
  const boton = (texto, icono, opciones = {}) => {
    const b = el("button", { type: "button", class: "f-boton" + (opciones.principal ? " principal" : ""), onclick: opciones.onclick }, icono);
    const t = el("span", { class: "f-boton-txt" }, el("b", {}, texto), ...(opciones.sub ? [el("small", {}, opciones.sub)] : []));
    if (opciones.avance != null) b.append(el("span", { class: "f-boton-col" }, t, el("span", { class: "f-boton-barra" }, el("i", { style: `width:${Math.max(2, Math.round(opciones.avance * 100))}%` }))));
    else b.append(t);
    return b;
  };
  const pintarBotones = () => {
    const sigue = DatosPerfil.sigueViendo(d, it.tipo);
    const guardada = DatosPerfil.enMiLista(d, it);
    const bLista = boton(guardada ? "En Mi lista" : "Mi lista", svgVod(guardada ? ICO_VOD.check : ICO_VOD.mas, guardada ? 2.8 : 2.4, 22), { onclick: async () => {
      const ahora = !DatosPerfil.enMiLista(d, it);
      const quien = Sesion.perfil?.nombre;
      avisar(ahora ? (quien ? `Agregada a la lista de ${quien}` : "Agregada a Mi lista") : (quien ? `Se quitó de la lista de ${quien}` : "Se quitó de Mi lista"));
      await DatosPerfil.alternarMiLista(it, ahora);
      d = await DatosPerfil.leer();
      if (app.contains(raiz)) pintarBotones();
    } });
    if (!serie) {
      const r = sigue.find((x) => x.channelId === it.id);
      const empezada = r && r.durationMs > 0;
      botones.replaceChildren(
        empezada ? boton("Continuar viendo", playSvg(), { principal: true, sub: quedanTxt(r.positionMs, r.durationMs), avance: r.positionMs / r.durationMs, onclick: () => pantallaVer(it, null, r.positionMs / 1000) })
          : boton("Reproducir", playSvg(), { principal: true, onclick: () => pantallaVer(it, null, 0) }),
        ...(empezada ? [boton("Desde el inicio", svgVod(ICO_VOD.reinicio, 2.2, 22), { onclick: () => pantallaVer(it, null, 0) })] : []),
        bLista);
      return;
    }
    const caps = (det?.temporadas || []).flatMap((t) => t.caps);
    if (!caps.length) { botones.replaceChildren(boton(det ? "Sin capítulos" : "Cargando capítulos…", svgVod(ICO_VOD.reinicio, 2.2, 22), { principal: true }), bLista); return; }
    // Lo que se ve: el capítulo que dejaste a medias; si terminaste uno, el que sigue; si no, el primero.
    const deEsta = (d.recents || []).filter((r) => r.listId === vodLista() && r.snapshot?.seriesId === "x:" + it.sid).sort((a, b) => b.at - a.at)[0];
    const vistos = d.vistos || {};
    let cap = caps[0], pos = 0, r = null;
    if (deEsta && (vistos[`${deEsta.listId}|${deEsta.channelId}`] ?? -Infinity) < deEsta.at) {
      cap = caps.find((c) => c.id === deEsta.channelId) || cap; pos = deEsta.positionMs / 1000; r = deEsta;
    } else {
      const ultimoVisto = caps.map((c, i) => [i, vistos[`${vodLista()}|${c.id}`] || 0]).filter((x) => x[1]).sort((a, b) => b[1] - a[1])[0];
      if (ultimoVisto && caps[ultimoVisto[0] + 1]) cap = caps[ultimoVisto[0] + 1];
    }
    const etiqueta = `T${cap.temporada} E${cap.episodio || 1}`;
    botones.replaceChildren(
      r && r.durationMs > 0 ? boton(`Continuar ${etiqueta}`, playSvg(), { principal: true, sub: quedanTxt(r.positionMs, r.durationMs), avance: r.positionMs / r.durationMs, onclick: () => pantallaVer(it, cap, pos, caps) })
        : boton(`Ver ${etiqueta}`, playSvg(), { principal: true, onclick: () => pantallaVer(it, cap, 0, caps) }),
      ...(r || cap !== caps[0] ? [boton("Desde el capítulo 1", svgVod(ICO_VOD.reinicio, 2.2, 22), { onclick: () => pantallaVer(it, caps[0], 0, caps) })] : []),
      bLista);
    pintarCapitulos(caps);
  };
  let tempSel = null;
  const pintarCapitulos = () => {
    const temps = det?.temporadas || [];
    if (!temps.length) return;
    const vistos = d.vistos || {};
    const avance = new Map((d.recents || []).filter((r) => r.listId === vodLista() && r.durationMs > 0).map((r) => [r.channelId, r.positionMs / r.durationMs]));
    if (tempSel == null) {
      const deEsta = (d.recents || []).filter((r) => r.listId === vodLista() && r.snapshot?.seriesId === "x:" + it.sid).sort((a, b) => b.at - a.at)[0];
      tempSel = deEsta?.snapshot?.season && temps.some((t) => t.n === deEsta.snapshot.season) ? deEsta.snapshot.season : temps[0].n;
    }
    const t = temps.find((x) => x.n === tempSel) || temps[0];
    const todos = temps.flatMap((x) => x.caps);
    abajo.replaceChildren(
      ...(temps.length > 1 ? [el("div", { class: "f-temporadas", role: "tablist", "aria-label": "Temporadas" }, temps.map((x) => el("button", { type: "button", role: "tab", "aria-selected": String(x.n === t.n), class: "f-temp" + (x.n === t.n ? " on" : ""),
        onclick: () => { tempSel = x.n; pintarCapitulos(); } }, x.nombre)))] : [el("h3", {}, t.nombre)]),
      filaConFlechas(t.caps.map((c) => {
        const a = avance.get(c.id) || 0;
        const visto = (vistos[`${vodLista()}|${c.id}`] || 0) > 0 && !(a > 0);
        return el("button", { type: "button", class: "f-cap", "aria-label": `${c.episodio}. ${c.titulo}`, onclick: () => pantallaVer(it, c, a > 0 ? ((d.recents || []).find((r) => r.channelId === c.id)?.positionMs || 0) / 1000 : 0, todos) },
          el("span", { class: "f-cap-foto" }, foto(c.img, "", fotoDeSerie(it)), ...(a > 0 ? [el("span", { class: "v-avance" }, el("i", { style: `width:${Math.round(a * 100)}%` }))] : [])),
          el("b", {}, `${c.episodio ? c.episodio + ". " : ""}${c.titulo.replace(new RegExp("^" + it.nombre.replace(/[.*+?^${}()|[\]\\]/g, "\\$&") + "\\s*[-–:]?\\s*", "i"), "")}`),
          el("small", {}, visto ? "Visto" : a > 0 ? quedanTxt(((d.recents || []).find((r) => r.channelId === c.id)?.positionMs || 0), ((d.recents || []).find((r) => r.channelId === c.id)?.durationMs || 0)) : c.minutos ? minTxt(c.minutos) : ""));
      }), t.nombre));
  };
  const masDe = () => {
    const c = it.tipo === "peli" ? Vod.peli : Vod.serie;
    const otras = (c?.porCat.get(it.cat) || []).filter((x) => x.id !== it.id).slice(0, 20);
    if (!otras.length) return;
    abajo.replaceChildren(el("h3", {}, `Más de ${it.cat}`), filaConFlechas(otras.map((x) => el("button", { type: "button", class: "v-portada", "aria-label": x.nombre, onclick: () => pantallaFicha(x) },
      foto(x.portada, ""), el("span", { class: "v-portada-nombre" }, x.nombre))), `Más de ${it.cat}`));
  };
  [d, det] = await Promise.all([DatosPerfil.leer().catch(() => ({})), Vod.detalle(it).catch(() => null)]);
  if (!app.contains(raiz)) return;
  pintarFondo(det);
  pintarMeta();
  pintarBotones();
  if (!serie) masDe();
  contenido.querySelector(".f-boton.principal")?.focus({ preventScroll: true });
}

// ------------------------------------------------------------------ ver una película o un capítulo
/**
 * En iPhone y iPad: Safari no abre las películas que manda el proveedor (vienen en MKV y no hay otro formato).
 * Se abren en VLC (gratis), directo del proveedor; ahí también se cambia el idioma y los subtítulos.
 */
function pantallaVlc(it, cap) {
  const url = Vod.senal(it, cap);
  const nombre = cap ? `${it.nombre} · T${cap.temporada} E${cap.episodio || 1}` : it.nombre;
  const fondo = Extras.fondo(it);
  const raiz = el("div", { class: "ver vlc" },
    el("img", { class: "vlc-fondo", src: fondo ? tmdbTam(fondo, 780) : it.portada || "", alt: "" }),
    el("div", { class: "vlc-caja" },
      el("button", { type: "button", class: "r-atras", "aria-label": "Regresar", onclick: () => pantallaFicha(it) }, svgVod(ICO_VOD.atras, 2.4, 20)),
      el("h2", {}, "En iPhone, las películas se ven en VLC"),
      el("p", {}, `«${nombre}» viene en un formato que Safari no abre. VLC es gratis y sí la abre, directo de tu proveedor. Ahí también puedes cambiar el idioma y los subtítulos.`),
      el("a", { class: "f-boton principal vlc-abrir", href: `vlc-x-callback://x-callback-url/stream?url=${encodeURIComponent(url)}` }, playSvg(), el("span", { class: "f-boton-txt" }, el("b", {}, "Abrir en VLC"))),
      el("a", { class: "vlc-instalar", href: "https://apps.apple.com/app/vlc-media-player/id650377962", target: "_blank", rel: "noopener" }, "¿No tienes VLC? Instálalo gratis desde la App Store"),
      el("p", { class: "vlc-nota" }, "Al terminar, regresa a SAGA+ con el botón de arriba a la izquierda de tu iPhone.")));
  pantalla(raiz);
}

async function pantallaVer(it, cap, desde = 0, caps = null) {
  Player.apagar(true);
  const extension = String((cap ? cap.ext : it.ext) || "").toLowerCase();
  if (IOS && ["mkv", "avi", "wmv", "flv"].includes(extension)) return pantallaVlc(it, cap);
  const titulo = cap ? it.nombre : it.nombre;
  const quitaSerie = new RegExp("^" + it.nombre.replace(/[.*+?^${}()|[\]\\]/g, "\\$&") + "\\s*[-–:]?\\s*", "i");
  const nomCap = (c) => c.titulo.replace(quitaSerie, "") || `Episodio ${c.episodio || 1}`;
  const sub = cap ? `T${cap.temporada} E${cap.episodio || 1} · ${nomCap(cap)}` : [it.anio, it.genero.split(",")[0]].filter(Boolean).join(" · ");
  const video = el("video", { playsinline: true, preload: "auto" });
  const cargador = el("div", { class: "cargador" }, el("div", { class: "orbita" }));
  const aviso = el("div", { class: "aviso oculto", role: "alert" });
  const bAtras = el("button", { type: "button", class: "r-atras", "aria-label": "Regresar", onclick: () => salir() }, svgVod(ICO_VOD.atras, 2.4, 20));
  const cabeza = el("header", { class: "r-cabeza" }, bAtras, el("div", {}, el("b", {}, titulo), el("small", {}, sub)));
  const va = el("span", { class: "r-tiempo" }, "0:00");
  const total = el("span", { class: "r-tiempo fin" }, "0:00");
  const guardado = el("i", { class: "r-guardado" });
  const avance = el("i", { class: "r-avance" });
  const bolita = el("i", { class: "r-bolita" });
  const linea = el("div", { class: "r-linea", role: "slider", tabindex: "0", "aria-label": "Línea del tiempo", "aria-valuemin": "0" }, el("i", { class: "r-pista" }), guardado, avance, bolita);
  const cPlay = el("button", { type: "button", class: "c-btn", "aria-label": "Pausa", onclick: () => alternar() }, icoSvg(TRAZO.pausa, 0, true));
  const cMenos = el("button", { type: "button", class: "c-btn", "aria-label": "Regresar 10 segundos", onclick: () => brincar(-10) }, svgVod(ICO_VOD.menos10, 2, 24));
  const cMas = el("button", { type: "button", class: "c-btn", "aria-label": "Adelantar 10 segundos", onclick: () => brincar(10) }, svgVod(ICO_VOD.mas10, 2, 24));
  const cSonido = el("button", { type: "button", class: "c-btn r-sonido", "aria-label": "Silenciar", onclick: () => { video.muted = !video.muted; pintar(); } }, icoSvg(TRAZO.sonidoSi));
  const cVol = el("input", { type: "range", class: "c-vol", min: "0", max: "1", step: "0.05", value: String(leer("saga.vol", 1)), "aria-label": "Volumen", oninput: () => { video.volume = Number(cVol.value); video.muted = false; guardar("saga.vol", video.volume); pintar(); } });
  const cEpis = el("button", { type: "button", class: "r-pildora", hidden: true, "aria-expanded": "false", "aria-label": "Episodios", onclick: () => (episAbierto ? cerrarEpisodios() : abrirEpisodios()) }, icoHtml(ICO_EPIS), el("span", { class: "r-pildora-txt" }, "Episodios"));
  const cSig = el("button", { type: "button", class: "r-pildora", hidden: true, "aria-label": "Siguiente episodio", onclick: () => siguiente() }, icoHtml(ICO_SIG), el("span", { class: "r-pildora-txt" }, "Siguiente episodio"));
  const cCompleta = el("button", { type: "button", class: "c-btn", "aria-label": "Pantalla completa", onclick: () => completa() }, icoSvg(TRAZO.completa));
  const controles = el("div", { class: "r-controles" }, el("div", { class: "r-tiempos" }, va, linea, total),
    el("div", { class: "r-botones" }, cPlay, cMenos, cMas, cSonido, cVol, el("span", { class: "c-espacio" }), cEpis, cSig, cCompleta));
  // La fila de capítulos (botón Episodios) y, al terminar un capítulo, el siguiente con su cuenta regresiva.
  const sombraEp = el("div", { class: "r-sombra-ep", "aria-hidden": "true" });
  const panelEp = el("section", { class: "r-episodios", "aria-label": "Episodios", hidden: true });
  const finalEp = el("section", { class: "r-final", "aria-label": "Siguiente episodio", hidden: true });
  const finalNota = el("p", { class: "r-final-nota", hidden: true });
  const raiz = el("div", { class: "ver ver-controles" }, video, cargador, sombraEp, finalNota, aviso, cabeza, controles, panelEp, finalEp);
  pantalla(raiz);
  video.volume = Number(cVol.value);
  // Un capítulo que llegó solo (desde Sigue viendo, Inicio o Buscar): se traen los de su serie para tener el siguiente.
  if (it.tipo === "serie" && cap && !caps) Vod.detalle(it).then((det) => {
    const l = (det?.temporadas || []).flatMap((t) => t.caps);
    if (app.contains(raiz) && l.some((c) => c.id === cap.id)) { caps = l; pintar(); }
  }).catch(() => {});

  let lugar = false, latidoT = null, guardaT = null, ocultarT = null, contoTop = false, vistoSeg = 0, ultimoT = 0, termino = false;
  let episAbierto = false, tempVer = cap?.temporada ?? null, datosEp = null;
  let finalCuenta = -1, finalT = null, creditosDe = null, encimaCreditos = false;
  const durMs = () => (isFinite(video.duration) ? video.duration * 1000 : 0);
  const anotar = () => { if (video.currentTime > 5 && durMs() > 0) DatosPerfil.anotarAvance(it, cap, video.currentTime * 1000, durMs()); };
  const soltar = (salida = false) => {
    clearInterval(latidoT); latidoT = null;
    if (!lugar) return;
    lugar = false;
    api("/reproduccion", { method: "POST", body: { accion: "terminar" }, keepalive: salida });
  };
  const cortar = () => { try { video.pause(); } catch {} video.removeAttribute("src"); try { video.load(); } catch {} };
  const salir = (a = null) => {
    anotar();
    cortar();
    soltar();
    if (a) return a();
    if (document.fullscreenElement) document.exitFullscreen?.().catch(() => {});
    pantallaFicha(it);
  };
  const pintar = () => {
    const d = video.duration, t = video.currentTime;
    va.textContent = mmss(t);
    total.textContent = isFinite(d) ? mmss(d) : "—";
    const p = isFinite(d) && d > 0 ? Math.min(1, t / d) : 0;
    avance.style.width = `${p * 100}%`;
    bolita.style.left = `${p * 100}%`;
    const b = video.buffered;
    let fin = t;
    for (let i = 0; i < b.length; i++) if (b.start(i) <= t + 1 && b.end(i) > fin) fin = b.end(i);
    guardado.style.width = `${isFinite(d) && d > 0 ? Math.min(1, fin / d) * 100 : 0}%`;
    linea.setAttribute("aria-valuemax", String(Math.round(d || 0)));
    linea.setAttribute("aria-valuenow", String(Math.round(t)));
    linea.setAttribute("aria-valuetext", `${mmss(t)} de ${isFinite(d) ? mmss(d) : "—"}`);
    cPlay.replaceChildren(icoSvg(video.paused ? TRAZO.play : TRAZO.pausa, 0, true));
    cPlay.setAttribute("aria-label", video.paused ? "Reproducir" : "Pausa");
    cSonido.replaceChildren(icoSvg(video.muted || video.volume === 0 ? TRAZO.sonidoNo : TRAZO.sonidoSi));
    raiz.classList.toggle("en-pausa", video.paused);
    // Episodios y Siguiente episodio, siempre que sea un capítulo de serie (como en la tele).
    const sig = siguienteCap();
    cSig.hidden = !sig;
    cEpis.hidden = !caps;
    // Antes de los créditos: el siguiente con su cuenta regresiva.
    const quedan = isFinite(d) && d > 0 ? d - t : Infinity;
    const debeFinal = !!sig && isFinite(d) && d > 60 && quedan > 0 && quedan <= antesDelFinal() && creditosDe !== cap.id && !video.ended && aviso.classList.contains("oculto");
    if (debeFinal && finalCuenta < 0) entrarFinal(sig);
    else if (finalCuenta >= 0 && (!sig || quedan > antesDelFinal() + 2)) salirFinal();
  };
  // Cuándo empiezan los créditos: lo aprendido de esta serie en esta compu, o una estimación por la duración (como la tele).
  const credAprendidos = () => { const m = leer("saga.creditos", {}); return m && typeof m === "object" ? m : {}; };
  const antesDelFinal = () => {
    const a = Number(credAprendidos()[it.id]);
    if (a >= 15 && a <= 900) return a;
    return Math.min(45, Math.max(25, (video.duration || 0) * 0.02));
  };
  const finalBarra = el("i");
  const finalYaTxt = el("span", {}, "");
  const finalYa = el("button", { type: "button", class: "r-final-ya", onclick: () => siguiente() }, icoHtml(ICO_SIG), finalYaTxt);
  const finalCred = el("button", { type: "button", class: "r-final-cred", onclick: () => verCreditos(),
    onpointerenter: () => { encimaCreditos = true; }, onpointerleave: () => { encimaCreditos = false; }, onfocus: () => { encimaCreditos = true; }, onblur: () => { encimaCreditos = false; } }, "Ver los créditos");
  const pintarCuenta = () => { finalYaTxt.textContent = `Empieza en ${finalCuenta} s`; finalBarra.style.width = `${(10 - finalCuenta) * 10}%`; };
  const entrarFinal = (sig) => {
    if (episAbierto) cerrarEpisodios();
    finalCuenta = 10;
    encimaCreditos = false;
    raiz.classList.add("en-final");
    finalEp.replaceChildren(
      el("small", { class: "r-final-eti" }, "Siguiente episodio"),
      el("button", { type: "button", class: "r-final-foto", "aria-label": `Ver ya el episodio ${sig.episodio || ""}: ${nomCap(sig)}`, onclick: () => siguiente() }, foto(sig.img, "", fotoDeSerie(it)), el("span", { class: "r-final-barra" }, finalBarra)),
      el("b", { class: "r-final-titulo" }, `E${sig.episodio || "?"} · ${nomCap(sig)}`),
      sig.trama ? el("p", { class: "r-final-trama" }, sig.trama) : null,
      el("div", { class: "r-final-botones" }, finalYa, finalCred));
    finalNota.textContent = `Terminó · Temporada ${cap.temporada} · Episodio ${cap.episodio || 1} · ${nomCap(cap)}`;
    finalEp.hidden = false;
    finalNota.hidden = false;
    pintarCuenta();
    clearInterval(finalT);
    finalT = setInterval(() => {
      if (!app.contains(raiz)) { clearInterval(finalT); return; }
      // Mientras esté en pausa o estés sobre «Ver los créditos», la cuenta se detiene.
      if (video.paused || encimaCreditos || document.hidden) return;
      finalCuenta--;
      pintarCuenta();
      if (finalCuenta <= 0) { clearInterval(finalT); siguiente(); }
    }, 1000);
    setTimeout(reacomodar, 420);
    finalYa.focus({ preventScroll: true });
  };
  const salirFinal = () => {
    clearInterval(finalT); finalT = null;
    finalCuenta = -1; encimaCreditos = false;
    raiz.classList.remove("en-final");
    finalEp.hidden = true;
    finalNota.hidden = true;
    setTimeout(reacomodar, 420);
    mostrar();
  };
  const verCreditos = () => {
    // Lo quitaste: la próxima vez de esta serie sale un poco más tarde (como en la tele).
    const quedan = isFinite(video.duration) ? video.duration - video.currentTime : 0;
    if (quedan > 0 && quedan <= 600) { const m = credAprendidos(); m[it.id] = Math.max(15, Math.round(quedan - 10)); guardar("saga.creditos", m); }
    creditosDe = cap.id;
    salirFinal();
  };
  // La fila de capítulos de la temporada (como en la tele): el que ves dice «Viendo», los que ya viste «Visto».
  const nombreTemp = (n) => Vod.info.get(it.id)?.temporadas?.find((x) => x.n === n)?.nombre || `Temporada ${n}`;
  const pintarEpisodios = () => {
    if (!caps || !cap) return;
    const temps = [...new Set(caps.map((c) => c.temporada))].sort((a, b) => a - b);
    if (!temps.includes(tempVer)) tempVer = temps.includes(cap.temporada) ? cap.temporada : temps[0];
    const d = datosEp || {};
    const vistos = d.vistos || {};
    const deCap = new Map((d.recents || []).filter((r) => r.listId === vodLista() && r.durationMs > 0).map((r) => [r.channelId, r]));
    const tarjetas = caps.filter((c) => c.temporada === tempVer).map((c) => {
      const viendo = c.id === cap.id;
      const r = viendo ? null : deCap.get(c.id);
      const visto = !viendo && !r && (vistos[`${vodLista()}|${c.id}`] || 0) > 0;
      const a = viendo ? (isFinite(video.duration) && video.duration > 0 ? video.currentTime / video.duration : 0) : r ? r.positionMs / r.durationMs : 0;
      return el("button", { type: "button", class: "r-ep" + (viendo ? " viendo" : ""), "aria-label": `Episodio ${c.episodio || ""}: ${nomCap(c)}${viendo ? ", viendo" : visto ? ", visto" : ""}`,
        onclick: () => (viendo ? cerrarEpisodios() : irACap(c, r ? r.positionMs / 1000 : 0)) },
        el("span", { class: "r-ep-foto" }, foto(c.img, "", fotoDeSerie(it)),
          viendo ? el("span", { class: "r-ep-marca viendo" }, "Viendo") : visto ? el("span", { class: "r-ep-marca" }, "Visto") : null,
          c.episodio ? el("span", { class: "r-ep-num" }, String(c.episodio)) : null,
          a > 0.01 ? el("span", { class: "r-ep-avance" }, el("i", { style: `width:${Math.round(Math.min(1, a) * 100)}%` })) : null),
        el("span", { class: "r-ep-txt" }, el("b", {}, `E${c.episodio || "?"} · ${nomCap(c)}`),
          el("small", {}, viendo ? "Viendo ahora" : r ? quedanTxt(r.positionMs, r.durationMs) : c.minutos ? minTxt(c.minutos) : "")));
    });
    panelEp.replaceChildren(
      el("div", { class: "r-ep-cabeza" }, el("b", {}, "Episodios"),
        temps.length > 1
          ? el("div", { class: "r-ep-temps", role: "tablist", "aria-label": "Temporadas" }, temps.map((n) => el("button", { type: "button", role: "tab", "aria-selected": String(n === tempVer), class: "r-ep-temp" + (n === tempVer ? " on" : ""), onclick: () => { tempVer = n; pintarEpisodios(); } }, nombreTemp(n))))
          : el("span", { class: "r-ep-temp on sola" }, nombreTemp(tempVer)),
        el("span", { class: "c-espacio" }),
        el("button", { type: "button", class: "r-ep-cerrar", onclick: () => cerrarEpisodios() }, "Cerrar")),
      filaConFlechas(tarjetas, "Episodios"));
    const actual = panelEp.querySelector(".r-ep.viendo");
    if (actual) requestAnimationFrame(() => { const pista = actual.parentElement; pista.scrollLeft = Math.max(0, actual.offsetLeft - pista.clientWidth / 2 + actual.offsetWidth / 2); });
  };
  const abrirEpisodios = () => {
    if (!caps || !cap) return;
    episAbierto = true;
    tempVer = cap.temporada;
    datosEp = DatosPerfil.pid === Sesion.perfil?.id ? DatosPerfil.remoto : null;
    raiz.classList.add("con-episodios");
    panelEp.hidden = false;
    cEpis.setAttribute("aria-expanded", "true");
    cEpis.classList.add("on");
    pintarEpisodios();
    mostrar();
    (panelEp.querySelector(".r-ep.viendo") || panelEp.querySelector(".r-ep"))?.focus({ preventScroll: true });
    DatosPerfil.leer().then((dd) => { if (dd === datosEp) return; datosEp = dd; if (episAbierto && app.contains(raiz)) pintarEpisodios(); }).catch(() => {});
  };
  const cerrarEpisodios = () => {
    episAbierto = false;
    raiz.classList.remove("con-episodios");
    panelEp.hidden = true;
    cEpis.setAttribute("aria-expanded", "false");
    cEpis.classList.remove("on");
    mostrar();
  };
  const irACap = (c, desde = 0) => {
    anotar();
    cortar();
    soltar();
    pantallaVer(it, c, desde, caps);
  };
  const siguienteCap = () => {
    if (!cap || !caps) return null;
    const i = caps.findIndex((c) => c.id === cap.id);
    return i >= 0 ? caps[i + 1] || null : null;
  };
  const siguiente = () => {
    const sig = siguienteCap();
    if (!sig) return;
    DatosPerfil.anotarAvance(it, cap, durMs(), durMs());
    cortar();
    soltar();
    pantallaVer(it, sig, 0, caps);
  };
  const brincar = (s) => {
    if (!isFinite(video.duration)) return;
    video.currentTime = Math.max(0, Math.min(video.duration - 1, video.currentTime + s));
    mostrar();
    pintar();
  };
  const alternar = () => { if (video.paused) video.play().catch(() => {}); else video.pause(); mostrar(); };
  const completa = () => {
    if (document.fullscreenElement) document.exitFullscreen?.().catch(() => {});
    else app.requestFullscreen?.().catch(() => {});
  };
  const mostrar = () => {
    raiz.classList.add("ver-controles");
    clearTimeout(ocultarT);
    ocultarT = setTimeout(() => { if (!video.paused && !episAbierto) raiz.classList.remove("ver-controles"); }, 3000);
  };
  const desdeX = (x) => {
    const r = linea.getBoundingClientRect();
    return Math.max(0, Math.min(1, (x - r.left) / r.width)) * (video.duration || 0);
  };
  let arrastrando = false;
  linea.addEventListener("pointerdown", (e) => { if (!isFinite(video.duration)) return; arrastrando = true; linea.setPointerCapture(e.pointerId); video.currentTime = desdeX(e.clientX); pintar(); });
  linea.addEventListener("pointermove", (e) => { if (arrastrando) { video.currentTime = desdeX(e.clientX); pintar(); } });
  linea.addEventListener("pointerup", () => { arrastrando = false; });
  linea.addEventListener("keydown", (e) => { if (e.key === "ArrowLeft") { brincar(-10); e.preventDefault(); } if (e.key === "ArrowRight") { brincar(10); e.preventDefault(); } });
  raiz.addEventListener("pointermove", mostrar);
  video.addEventListener("click", () => {
    if (finalCuenta >= 0) verCreditos();
    else if (episAbierto) cerrarEpisodios();
    else alternar();
  });
  video.addEventListener("dblclick", completa);
  const teclas = (e) => {
    if (!app.contains(raiz)) return;
    if (e.target.closest?.("input")) return;
    if (e.key === " " || e.key === "k") { alternar(); e.preventDefault(); }
    else if (e.key === "ArrowLeft" && e.target !== linea) brincar(-10);
    else if (e.key === "ArrowRight" && e.target !== linea) brincar(10);
    else if (e.key === "f") completa();
    else if (e.key === "Escape") { if (finalCuenta >= 0) verCreditos(); else if (episAbierto) cerrarEpisodios(); }
  };
  document.addEventListener("keydown", teclas);
  // Al entrar o salir de pantalla completa: Chrome a veces deja la imagen estirada (a lo ancho) hasta que algo
  // la vuelve a acomodar. Se le pide que la vuelva a dibujar a su medida, y la película sigue igual.
  const reacomodar = () => {
    if (!app.contains(raiz)) return;
    video.style.display = "none";
    void video.offsetWidth;
    video.style.display = "";
    video.style.objectFit = "fill";
    requestAnimationFrame(() => { video.style.objectFit = ""; });
  };
  const alCambiarCompleta = () => {
    reacomodar();
    setTimeout(() => {
      if (!app.contains(raiz)) return;
      reacomodar();
      if (!video.paused) video.play().catch(() => {});
      mostrar(); pintar();
    }, 300);
  };
  let tamT = null;
  const alCambiarTam = () => { clearTimeout(tamT); tamT = setTimeout(reacomodar, 150); };
  window.addEventListener("resize", alCambiarTam);
  document.addEventListener("fullscreenchange", alCambiarCompleta);
  document.addEventListener("webkitfullscreenchange", alCambiarCompleta);
  // Vigilante: si la imagen se queda parada 4 s sin estar en pausa (y sin estar cargando), se empuja un poquito.
  let relojVisto = -1, quieto = 0;
  const vigilaT = setInterval(() => {
    if (video.paused || video.seeking || video.readyState < 2 || video.ended) { quieto = 0; relojVisto = video.currentTime; return; }
    if (Math.abs(video.currentTime - relojVisto) < 0.01) quieto++;
    else { quieto = 0; relojVisto = video.currentTime; }
    if (quieto >= 4) {
      quieto = 0;
      console.warn("película: la imagen se quedó parada; se empuja");
      try { video.currentTime = video.currentTime + 0.1; } catch {}
      video.play().catch(() => {});
    }
  }, 1000);
  for (const ev of ["timeupdate", "progress", "play", "pause", "durationchange", "volumechange"]) video.addEventListener(ev, pintar);
  video.addEventListener("waiting", () => cargador.classList.remove("oculto"));
  video.addEventListener("playing", () => { cargador.classList.add("oculto"); aviso.classList.add("oculto"); });
  video.addEventListener("pause", () => { anotar(); raiz.classList.add("ver-controles"); });
  video.addEventListener("timeupdate", () => {
    // Cuenta para el Top 10 cuando ya la viste un rato (como la tele).
    const t = video.currentTime;
    if (!video.paused && t > ultimoT && t - ultimoT < 2) vistoSeg += t - ultimoT;
    ultimoT = t;
    if (!contoTop && vistoSeg > 600 && Sesion.perfil?.id) {
      contoTop = true;
      api("/top/visto", { method: "POST", body: { perfil: Sesion.perfil.id, tipo: it.tipo, nombre: it.nombre, anio: it.anio, ...(it.tmdb ? { tmdb: it.tmdb } : {}) } });
    }
  });
  video.addEventListener("ended", () => {
    termino = true;
    DatosPerfil.anotarAvance(it, cap, durMs(), durMs());
    if (siguienteCap()) siguiente();
    else { soltar(); pantallaFicha(it); }
  });
  video.addEventListener("error", () => {
    cargador.classList.add("oculto");
    aviso.replaceChildren(el("h2", {}, "Este video no abrió en el navegador"),
      el("p", {}, IOS ? "En iPhone y iPad, el navegador no abre el formato en que vienen estas películas (MKV). Míralas en la tele o en una compu con Chrome o Edge." : "Puede ser el formato en que lo manda tu proveedor. Prueba otra vez o míralo en la tele."),
      el("button", { type: "button", class: "pildora", onclick: () => salir() }, "Regresar"));
    aviso.classList.remove("oculto");
    soltar();
  });
  const vigila = new MutationObserver(() => {
    if (app.contains(raiz)) return;
    vigila.disconnect();
    clearInterval(guardaT); clearTimeout(ocultarT); clearInterval(vigilaT); clearInterval(finalT);
    document.removeEventListener("keydown", teclas);
    window.removeEventListener("resize", alCambiarTam);
    document.removeEventListener("fullscreenchange", alCambiarCompleta);
    document.removeEventListener("webkitfullscreenchange", alCambiarCompleta);
    // Si sigue otro capítulo, se queda en pantalla completa.
    if (document.fullscreenElement && !app.querySelector(".ver:not(.vlc)")) document.exitFullscreen?.().catch(() => {});
    if (!termino) anotar();
    cortar();
    soltar();
  });
  vigila.observe(app, { childList: true });
  const alSalirDePagina = () => { anotar(); soltar(true); };
  window.addEventListener("pagehide", alSalirDePagina, { once: true });

  // 1) Lugar en la cuenta (como un canal).
  const r = await api("/reproduccion", { method: "POST", body: { accion: "iniciar", contenido: cap ? `${it.nombre} T${cap.temporada} E${cap.episodio}` : it.nombre, perfil: Sesion.perfil?.id } });
  if (!app.contains(raiz)) { if (r.ok) api("/reproduccion", { method: "POST", body: { accion: "terminar" } }); return; }
  if (r.status === 409) {
    cargador.classList.add("oculto");
    const quienes = (r.data?.viendo || []).map((v) => `${v.tele}: ${v.contenido || "viendo"}`);
    aviso.replaceChildren(el("h2", {}, "Ya se está viendo en todas las pantallas de tu cuenta"), el("p", {}, quienes.join(" · ") || "Cuando alguien deje de ver, vuelve a intentar."),
      el("button", { type: "button", class: "pildora", onclick: () => salir() }, "Regresar"));
    aviso.classList.remove("oculto");
    return;
  }
  if (!r.ok) {
    cargador.classList.add("oculto");
    aviso.replaceChildren(el("h2", {}, "No se pudo revisar tu cuenta"), el("p", {}, r.data?.error || "Vuelve a intentar."), el("button", { type: "button", class: "pildora", onclick: () => salir() }, "Regresar"));
    aviso.classList.remove("oculto");
    return;
  }
  lugar = true;
  latidoT = setInterval(async () => {
    if (!lugar) return;
    const l = await api("/reproduccion", { method: "POST", body: { accion: "latido", contenido: it.nombre, perfil: Sesion.perfil?.id } });
    if (l.status === 409) { cortar(); lugar = false; clearInterval(latidoT); aviso.replaceChildren(el("h2", {}, "Otra pantalla de tu cuenta tomó el lugar"), el("button", { type: "button", class: "pildora", onclick: () => salir() }, "Regresar")); aviso.classList.remove("oculto"); }
  }, LATIDO_MS);
  guardaT = setInterval(() => { if (!video.paused) anotar(); }, 30000);

  // 2) El video, directo del proveedor.
  video.src = Vod.senal(it, cap);
  if (desde > 5) video.addEventListener("loadedmetadata", () => { if (!isFinite(video.duration) || desde < video.duration - 10) video.currentTime = desde; }, { once: true });
  video.play().catch(() => { raiz.classList.add("ver-controles"); pintar(); });
  // Si a los 6 s de verla no ha sonado nada, el sonido viene en un formato que el navegador no reproduce.
  setTimeout(() => {
    if (!app.contains(raiz) || video.paused || video.muted || video.currentTime < 3) return;
    if (typeof video.webkitAudioDecodedByteCount === "number" && video.webkitAudioDecodedByteCount === 0) toast("Esta película trae un sonido que el navegador no puede reproducir. Mírala en la tele para oírla.");
  }, 6000);
  mostrar();
}
