// Datos de TMDB y OMDb para lo que el proveedor no trae: la foto horizontal y el póster sin letras, el logo
// del título, la sinopsis en español, la fecha de estreno y el último episodio (TMDB) y la calificación
// de IMDb (OMDb). Las llaves TMDB_TOKEN y OMDB_LLAVE las
// crea y guarda Fito en GitHub y nunca salen de este servidor. Lo encontrado se guarda en D1: cada
// título se busca una sola vez (otra vez a los 30 días si no se encontró; las calificaciones, cada 7).
// Este producto usa la API de TMDB, pero TMDB no lo respalda ni lo certifica.

const DIA = 86_400_000;
const POR_PEDIDO = 24;          // títulos por pedido de la tele
const BUSQUEDAS = 6;            // títulos por pedido: hasta 5 consultas cada uno, más 12 de búsquedas de más (el plan gratis permite 50 por vez)
const BUSQUEDA_MEJORADA = 1796311800000;   // 3 dic 2026, 9:30: los que no se encontraron antes se buscan otra vez
const SERIES_SIN_ANIO = 1796331600000;     // 3 dic 2026, 15:00: las series sin año se buscan otra vez (la versión más reciente)
const IMG = "https://image.tmdb.org/t/p/original";   // la calidad original, sin recortar

/** «ES| Avatar: El camino del agua (2022) 4K» → { t: "avatar el camino del agua", anio: "2022" }. */
export function limpiarTitulo(s) {
  let t = String(s || "").replace(/^\s*[A-Z]{2,4}\s*[|:\-–]\s*/, "").replace(/\[[^\]]*\]/g, " ");
  const anio = (t.match(/\((19\d\d|20\d\d)\)/) || t.match(/\b(19\d\d|20\d\d)\s*$/) || [])[1] || "";
  t = t.replace(/\((19\d\d|20\d\d)\)/g, " ").replace(/\b(19\d\d|20\d\d)\s*$/, " ")
    .replace(/\b(4k|uhd|fhd|hd|sd|hdr|1080p|720p|2160p|latino|castellano|subtitulad[ao]|sub|dual|cam|ts)\b/gi, " ");
  return { t: plano(t), anio };
}
const plano = (s) => String(s || "").normalize("NFD").replace(/[̀-ͯ]/g, "").toLowerCase().replace(/&/g, " y ").replace(/[^a-z0-9ñ]+/g, " ").trim();

/**
 * El título de TMDB tiene que ser el mismo (o contener al otro), o casi igual (una letra de más o de menos,
 * como «Contrareloj» y «Contrarreloj») si además es del mismo año: mejor sin foto que con la de otra película.
 */
function coincide(buscado, r, anio = "") {
  const nombres = [r.title, r.original_title, r.name, r.original_name].filter(Boolean).map(plano);
  if (nombres.some((n) => n === buscado || (buscado.length > 3 && (n.includes(buscado) || buscado.includes(n))))) return true;
  // Las mismas palabras en otro orden: «Georgie y Mandy su primer matrimonio» y «El primer matrimonio de Georgie y Mandy».
  const pb = palabras(buscado).sort().join(" ");
  if (pb.split(" ").length >= 3 && nombres.some((n) => palabras(n).sort().join(" ") === pb)) return true;
  const anioDe = String(r.release_date || r.first_air_date || "").slice(0, 4);
  const minimo = anio && anioDe === anio ? 0.8 : 0.9;
  return buscado.length >= 6 && nombres.some((n) => parecido(n, buscado) >= minimo);
}

const VACIAS = new Set(["y", "e", "su", "sus", "el", "la", "los", "las", "lo", "de", "del", "un", "una", "en", "al", "a", "con", "the", "of", "and", "an"]);
/** Las palabras que importan de un título (sin «el», «de», «y»…). */
const palabras = (s) => s.split(" ").filter((w) => w && !VACIAS.has(w));

/**
 * Otras formas de escribir un título que no se encontró: con «rr» («Contrareloj» → «contrarreloj») y
 * sin las palabras chicas («georgie y mandy su primer matrimonio» → «georgie mandy primer matrimonio»).
 */
function variantes(t) {
  const v = [];
  const rr = t.replace(/([aeiou])r([aeiou])/g, "$1rr$2");
  if (rr !== t) v.push(rr);
  const p = palabras(t);
  if (p.length >= 2 && p.join(" ") !== t) v.push(p.join(" "));
  return v;
}

/** Qué tan parecidos son dos textos (1 = iguales), por cuántas letras hay que cambiar. */
function parecido(a, b) {
  if (a === b) return 1;
  const m = a.length, n = b.length;
  if (!m || !n || Math.abs(m - n) > Math.max(m, n) * 0.3) return 0;
  let prev = Array.from({ length: n + 1 }, (_, j) => j);
  for (let i = 1; i <= m; i++) {
    const cur = [i];
    for (let j = 1; j <= n; j++) cur[j] = Math.min(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + (a[i - 1] === b[j - 1] ? 0 : 1));
    prev = cur;
  }
  return 1 - prev[n] / Math.max(m, n);
}

async function buscar(env, tipo, t, anio, extra = { n: 0 }) {
  const ruta = tipo === "serie" ? "tv" : "movie";
  const q = new URLSearchParams({ query: t, language: "es-MX", include_adult: "false" });
  if (anio) q.set(tipo === "serie" ? "first_air_date_year" : "year", anio);
  const res = await fetch(`https://api.themoviedb.org/3/search/${ruta}?${q}`, {
    headers: { authorization: `Bearer ${env.TMDB_TOKEN}`, accept: "application/json" },
  });
  if (!res.ok) return null;                       // falla de TMDB: no se guarda, se vuelve a intentar
  const j = await res.json().catch(() => ({}));
  // Series con el mismo nombre exacto y sin año (remakes como «Mujeres asesinas» 2005, 2008 y 2022): la más reciente.
  const elegir = (lista) => {
    const ok = (lista || []).filter((x) => coincide(t, x, anio));
    if (tipo === "serie" && !anio) {
      const exactos = ok.filter((x) => [x.name, x.original_name].filter(Boolean).map(plano).includes(t));
      if (exactos.length > 1) return [...exactos].sort((a, b) => String(b.first_air_date || "").localeCompare(String(a.first_air_date || "")))[0];
    }
    return ok[0];
  };
  let r = elegir(j.results);
  // Con el año a veces no sale (el proveedor pone el de su estreno aquí): otra vez sin el año.
  if (!r && anio) {
    q.delete(tipo === "serie" ? "first_air_date_year" : "year");
    const otra = await fetch(`https://api.themoviedb.org/3/search/${ruta}?${q}`, {
      headers: { authorization: `Bearer ${env.TMDB_TOKEN}`, accept: "application/json" },
    }).then((x) => (x.ok ? x.json() : {})).catch(() => ({}));
    r = elegir(otra.results);
  }
  // Tampoco: con el nombre de España («Entre fantasmas» es «Ghost Whisperer» en México) y otras formas de
  // escribirlo (sin año), comparando siempre con el nombre que trae el proveedor. Hay un tope de búsquedas
  // de más por pedido para no pasar las 50 consultas que permite el plan gratis.
  const intentos = [[t, "es-ES"], ...variantes(t).map((v) => [v, "es-MX"])];
  for (const [v, idioma] of r ? [] : intentos) {
    if (extra.n <= 0) break;
    extra.n--;
    const q2 = new URLSearchParams({ query: v, language: idioma, include_adult: "false" });
    const otra = await fetch(`https://api.themoviedb.org/3/search/${ruta}?${q2}`, {
      headers: { authorization: `Bearer ${env.TMDB_TOKEN}`, accept: "application/json" },
    }).then((x) => (x.ok ? x.json() : {})).catch(() => ({}));
    r = elegir(otra.results);
    if (r) break;
  }
  if (!r) return { fondo: "", id: null, sinopsis: "" };
  return datosDe(env, ruta, r);
}

/** El título con el número de TMDB que mandó el proveedor; null si TMDB no lo tiene (entonces se busca por nombre). */
async function porId(env, tipo, id) {
  const ruta = tipo === "serie" ? "tv" : "movie";
  const res = await fetch(`https://api.themoviedb.org/3/${ruta}/${id}?language=es-MX`, {
    headers: { authorization: `Bearer ${env.TMDB_TOKEN}`, accept: "application/json" },
  });
  if (!res.ok) return null;
  const r = await res.json().catch(() => null);
  return r?.id ? datosDe(env, ruta, r) : null;
}

async function datosDe(env, ruta, r) {
  let sinopsis = String(r.overview || "");
  // Muchas no tienen la descripción en español de México: entonces la de España.
  if (!sinopsis) {
    const es = await fetch(`https://api.themoviedb.org/3/${ruta}/${r.id}?language=es-ES`, {
      headers: { authorization: `Bearer ${env.TMDB_TOKEN}`, accept: "application/json" },
    }).then((x) => (x.ok ? x.json() : {})).catch(() => ({}));
    sinopsis = String(es.overview || "");
  }
  return { fondo: r.backdrop_path ? IMG + r.backdrop_path : "", id: r.id, sinopsis: sinopsis.slice(0, 1200) };
}

/**
 * El tráiler de YouTube de un título de TMDB, de preferencia en español latino (México y Latinoamérica,
 * o que diga «latino» o «doblado»), luego cualquier español, España y al final inglés; los «Trailer»
 * oficiales antes que los «Teaser». { key, es } ("" si no tiene); null si TMDB no contestó.
 */
const LATAM = new Set(["MX", "AR", "CO", "CL", "PE", "VE", "EC", "GT", "CU", "BO", "DO", "HN", "PY", "SV", "NI", "CR", "PA", "UY", "PR", "US"]);
function elegirTrailer(lista) {
  const v = (lista || []).filter((x) => x.site === "YouTube" && /^[\w-]{11}$/.test(x.key || "") && (x.type === "Trailer" || x.type === "Teaser"));
  const idioma = (x) => {
    if (x.iso_639_1 !== "es") return 8;
    const n = String(x.name || "");
    if (/latino|latinoam|doblad|m[eé]xico/i.test(n) || LATAM.has(x.iso_3166_1)) return 0;
    if (/castellano|espa[nñ]a/i.test(n) || x.iso_3166_1 === "ES") return 4;
    return 2;
  };
  const nota = (x) => idioma(x) + (x.type === "Trailer" ? 0 : 1) + (x.official ? 0 : 0.5);
  v.sort((a, b) => nota(a) - nota(b));
  return v[0] ? { key: v[0].key, es: v[0].iso_639_1 === "es" } : { key: "", es: false };
}

/** La clasificación como en Disney+ («13+», «18+», «Todos»); "" si no se conoce. */
function edad(c) {
  const k = String(c || "").trim().toUpperCase();
  const tabla = {
    AA: "Todos", A: "Todos", B: "12+", B15: "15+", C: "18+", D: "18+",          // México
    G: "Todos", PG: "7+", "PG-13": "13+", R: "18+", "NC-17": "18+",            // EE. UU., cine
    "TV-Y": "Todos", "TV-Y7": "7+", "TV-G": "Todos", "TV-PG": "7+", "TV-14": "14+", "TV-MA": "18+", // EE. UU., tele
  };
  return tabla[k] || "";
}

/**
 * Todo lo demás de un título en UNA consulta: el logo del título (PNG sin fondo, en español o si no en
 * inglés), la foto horizontal y el póster sin letras (para poner el logo encima), la fecha de estreno,
 * el último episodio que salió (series), el tráiler y su número de IMDb. null si TMDB no contestó.
 */
async function detalles(env, tipo, id) {
  const ruta = tipo === "serie" ? "tv" : "movie";
  const q = new URLSearchParams({
    language: "es-MX", append_to_response: `images,videos,external_ids,${ruta === "tv" ? "content_ratings" : "release_dates"}`,
    include_image_language: "es,en,null", include_video_language: "es,en",
  });
  const res = await fetch(`https://api.themoviedb.org/3/${ruta}/${id}?${q}`, {
    headers: { authorization: `Bearer ${env.TMDB_TOKEN}`, accept: "application/json" },
  });
  if (!res.ok) return null;
  const j = await res.json().catch(() => null);
  if (!j?.id) return null;
  const img = j.images || {};
  const mejor = (l) => [...l].sort((a, b) => (b.vote_average || 0) - (a.vote_average || 0) || (b.width || 0) - (a.width || 0))[0];
  const sinLetras = (l) => (l || []).filter((x) => x.iso_639_1 == null && x.file_path);
  const fondo = mejor(sinLetras(img.backdrops));
  const poster = mejor(sinLetras(img.posters));
  const logos = (img.logos || []).filter((x) => /\.png$/i.test(x.file_path || ""));
  const logo = mejor(logos.filter((x) => x.iso_639_1 === "es")) || mejor(logos.filter((x) => x.iso_639_1 === "en")) || mejor(logos.filter((x) => x.iso_639_1 == null));
  const ult = j.last_episode_to_air;
  const imdb = String(j.external_ids?.imdb_id || j.imdb_id || "");
  // Clasificación de México y, si no tiene, la de Estados Unidos.
  const cert = (pais) => ruta === "tv"
    ? ((j.content_ratings?.results || []).find((x) => x.iso_3166_1 === pais)?.rating || "")
    : ((j.release_dates?.results || []).find((x) => x.iso_3166_1 === pais)?.release_dates || []).map((x) => x.certification).find((x) => x) || "";
  return {
    clasif: edad(cert("MX")) || edad(cert("US")),
    generos: (j.genres || []).map((g) => g.name).filter(Boolean).slice(0, 2).join(", "),
    fondo: fondo ? IMG + fondo.file_path : "",
    poster: poster ? IMG + poster.file_path : "",
    logo: logo ? IMG + logo.file_path : "",
    estreno: String((ruta === "tv" ? j.first_air_date : j.release_date) || "").slice(0, 10),
    ultimo: ult && ult.season_number != null ? `${ult.season_number}|${ult.episode_number || 0}|${String(ult.air_date || "").slice(0, 10)}` : "",
    sinopsis: String(j.overview || "").slice(0, 1200),
    trailer: elegirTrailer(j.videos?.results),
    imdb: /^tt\d{5,10}$/.test(imdb) ? imdb : "",
  };
}

/** Rotten Tomatoes e IMDb (OMDb) con el número de IMDb del título; null si OMDb no contestó. */
async function calificar(env, imdb) {
  if (!env.OMDB_LLAVE) return null;
  if (!/^tt\d{5,10}$/.test(imdb || "")) return { rt: "", nota: "" };
  const res = await fetch(`https://www.omdbapi.com/?i=${imdb}&apikey=${encodeURIComponent(env.OMDB_LLAVE)}`);
  if (!res.ok) return null;
  const o = await res.json().catch(() => ({}));
  if (o.Response === "False") return { rt: "", nota: "" };
  const rt = ((o.Ratings || []).find((x) => x.Source === "Rotten Tomatoes") || {}).Value || "";
  const nota = /^\d+(\.\d)?$/.test(o.imdbRating || "") ? o.imdbRating : "";
  return { rt: /^\d{1,3}%$/.test(rt) ? rt : "", nota };
}

/**
 * [titulos]: [{ id, nombre, tipo: "peli" | "serie", anio }] → { fondos: { id: url }, datos: { id: { sinopsis, rt, imdb } } }
 * (solo lo que se encontró).
 */
export async function fondosTmdb(env, titulos, now = Date.now()) {
  const vacio = { fondos: {}, datos: {} };
  if (!env.TMDB_TOKEN || !Array.isArray(titulos)) return vacio;
  const pedidos = titulos.slice(0, POR_PEDIDO).map((x) => {
    const tipo = x?.tipo === "serie" ? "serie" : "peli";
    const { t, anio } = limpiarTitulo(x?.nombre);
    const a = /^(19|20)\d\d$/.test(String(x?.anio || "")) ? String(x.anio) : anio;
    const tmdb = /^\d{1,9}$/.test(String(x?.tmdb || "")) && Number(x.tmdb) > 0 ? String(Number(x.tmdb)) : "";
    return { id: String(x?.id || "").slice(0, 80), tipo, t, anio: a, tmdb, clave: `${tipo}:${t}:${a}` };
  }).filter((x) => x.id && x.t.length >= 2);
  if (!pedidos.length) return vacio;
  const claves = [...new Set(pedidos.map((x) => x.clave))];
  const guardados = new Map((await env.DB.prepare("SELECT * FROM tmdb_fondos WHERE clave IN (SELECT value FROM json_each(?))")
    .bind(JSON.stringify(claves)).all()).results.map((r) => [r.clave, r]));
  // El número de TMDB que mandó el proveedor para algún título (así no hay que adivinar por el nombre).
  const tmdbDe = new Map(pedidos.filter((x) => x.tmdb).map((x) => [x.clave, x.tmdb]));
  // Lo que hay que buscar o completar (hasta BUSQUEDAS por pedido), y todo a la vez: así la tele recibe
  // los datos en un segundo en lugar de uno tras otro.
  const trabajo = [];
  for (const c of claves) {
    const g = guardados.get(c);
    const serie = c.startsWith("serie:");
    // Se busca si no está, si no se encontró hace 30 días, o si se encontró antes de que se guardara la
    // sinopsis (esos nunca se calificaron): así las de antes también reciben su descripción.
    const buscar_ = !g || (!g.tmdb_id && g.buscado <= now - 30 * DIA) || (g.tmdb_id && !g.sinopsis && !g.calificado) ||
      (!g.tmdb_id && g.buscado < BUSQUEDA_MEJORADA) || (!g.tmdb_id && tmdbDe.has(c)) ||
      (serie && c.endsWith(":") && g.tmdb_id && (g.buscado || 0) < SERIES_SIN_ANIO);
    // Logo, fotos sin letras y fechas: una vez; las series, una vez al día (para saber del último episodio).
    const detalle_ = g?.tmdb_id && (!g.detalle || g.trailer == null || g.clasif == null || (serie && g.detalle <= now - DIA));
    const calificar_ = env.OMDB_LLAVE && g?.tmdb_id && (!g.calificado || g.calificado <= now - 7 * DIA);
    if (!buscar_ && !detalle_ && !calificar_) continue;
    const prioridad = buscar_ ? 0 : !g.detalle ? 1 : detalle_ ? 2 : 3;
    trabajo.push({ c, g, buscar_, prioridad });
  }
  trabajo.sort((a, b) => a.prioridad - b.prioridad);
  trabajo.splice(BUSQUEDAS);
  const busquedas = trabajo.length;
  const extra = { n: 12 };   // búsquedas de más (otras formas de escribir) para todo el pedido
  const listos = await Promise.all(trabajo.map(async ({ c, g, buscar_ }) => {
    const [tipo, t, anio] = c.split(":");
    const r = { ...(g || { clave: c, fondo: "", tmdb_id: null, sinopsis: "", imdb_id: "", rt: "", imdb_nota: "", calificado: null, trailer: null, trailer_es: null, logo: null, poster_limpio: null, estreno: null, ultimo: null, detalle: null, clasif: null, generos: null }) };
    if (buscar_) {
      const porNumero = tmdbDe.has(c) ? await porId(env, tipo, tmdbDe.get(c)).catch(() => null) : null;
      const b = porNumero || await buscar(env, tipo, t, anio, extra).catch(() => null);
      if (!b) return null;                           // falla de TMDB: se vuelve a intentar la próxima vez
      if (b.id !== r.tmdb_id) r.detalle = null;      // otro título: sus detalles se piden otra vez
      Object.assign(r, { fondo: b.fondo, tmdb_id: b.id, sinopsis: b.sinopsis, buscado: now });
    }
    const serie = tipo === "serie";
    if (r.tmdb_id && (!r.detalle || r.trailer == null || r.clasif == null || (serie && r.detalle <= now - DIA))) {
      const d = await detalles(env, tipo, r.tmdb_id).catch(() => null);
      if (d) {
        Object.assign(r, { logo: d.logo, poster_limpio: d.poster, estreno: d.estreno, ultimo: d.ultimo, clasif: d.clasif, generos: d.generos, detalle: now });
        if (d.fondo) r.fondo = d.fondo;              // la foto horizontal sin letras (para el logo encima)
        if (!r.sinopsis && d.sinopsis) r.sinopsis = d.sinopsis;
        if (r.trailer == null) { r.trailer = d.trailer.key; r.trailer_es = d.trailer.es ? 1 : 0; }
        if (d.imdb) r.imdb_id = d.imdb;
      }
    }
    if (env.OMDB_LLAVE && r.tmdb_id && r.detalle && (!r.calificado || r.calificado <= now - 7 * DIA)) {
      const q = await calificar(env, r.imdb_id).catch(() => null);
      if (q) Object.assign(r, { rt: q.rt, imdb_nota: q.nota, calificado: now });
    }
    return [c, r];
  }));
  const nuevos = [];
  for (const x of listos) {
    if (!x) continue;
    const [c, r] = x;
    guardados.set(c, r);
    nuevos.push(env.DB.prepare(`INSERT OR REPLACE INTO tmdb_fondos (clave, fondo, tmdb_id, buscado, sinopsis, imdb_id, rt, imdb_nota, calificado, trailer, trailer_es, logo, poster_limpio, estreno, ultimo, detalle, clasif, generos)
      VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`).bind(c, r.fondo || "", r.tmdb_id, r.buscado || now, r.sinopsis || "", r.imdb_id || "", r.rt || "", r.imdb_nota || "", r.calificado ?? null, r.trailer ?? null, r.trailer_es ?? null,
      r.logo ?? null, r.poster_limpio ?? null, r.estreno ?? null, r.ultimo ?? null, r.detalle ?? null, r.clasif ?? null, r.generos ?? null));
  }
  if (nuevos.length) await env.DB.batch(nuevos);
  const out = { fondos: {}, datos: {} };
  for (const x of pedidos) {
    const g = guardados.get(x.clave);
    if (!g) continue;
    if (g.fondo) out.fondos[x.id] = g.fondo;
    const [temporada, episodio, epFecha] = String(g.ultimo || "").split("|");
    if (g.sinopsis || g.rt || g.imdb_nota || g.trailer || g.logo || g.poster_limpio || g.estreno) out.datos[x.id] = {
      sinopsis: g.sinopsis || "", rt: g.rt || "", imdb: g.imdb_nota || "", trailer: g.trailer || "", trailer_es: !!g.trailer_es,
      logo: g.logo || "", poster: g.poster_limpio || "", estreno: g.estreno || "",
      temporada: Number(temporada) || 0, episodio: Number(episodio) || 0, ep_fecha: epFecha || "",
      clasif: g.clasif || "", generos: g.generos || "",
    };
  }
  // Solo conteos, para el diagnóstico en vivo: pedidos, buscados ahora, con datos, con foto.
  console.log(`fondos pedidos=${pedidos.length} buscados=${busquedas} datos=${Object.keys(out.datos).length} fotos=${Object.keys(out.fondos).length}`);
  return out;
}
