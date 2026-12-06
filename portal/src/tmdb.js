// Datos de TMDB y OMDb para lo que el proveedor no trae: la foto horizontal y el póster sin letras, el logo
// del título, la sinopsis en español, la fecha de estreno y el último episodio (TMDB) y la calificación
// de IMDb (OMDb). Las llaves TMDB_TOKEN y OMDB_LLAVE las
// crea y guarda Fito en GitHub y nunca salen de este servidor. Lo encontrado se guarda en D1: cada
// título se busca una sola vez (otra vez a los 7 días si no se encontró; las calificaciones, cada 7).
// Este producto usa la API de TMDB, pero TMDB no lo respalda ni lo certifica.

const DIA = 86_400_000;
const POR_PEDIDO = 24;          // títulos por pedido de la tele
const BUSQUEDAS = 6;            // títulos por pedido: hasta 5 consultas cada uno, más 12 de búsquedas de más (el plan gratis permite 50 por vez)
const BUSQUEDA_MEJORADA = 1796337084941;   // 3 dic 2026, 16:31: los que no se encontraron se buscan otra vez (otros nombres, antes de los dos puntos)
const SERIES_SIN_ANIO = 1796331600000;     // 3 dic 2026, 15:00: las series sin año se buscan otra vez (la versión más reciente)
const TRAILERS_TEMPORADAS = 1796335970102; // 3 dic 2026, 16:12: los que no tenían tráiler se revisan otra vez (temporadas, clips)
const IDIOMA_LATINO = 1796520600000;       // 6 dic 2026, 01:30 UTC: tráiler y logo se vuelven a elegir (latino, luego inglés, España al final)
const IDIOMA_TRAILERS = 1796536800000;     // 6 dic 2026, 06:00 UTC: cada tráiler de la lista lleva su idioma (para cambiarlo en la tele)
const IMG = "https://image.tmdb.org/t/p/original";   // la calidad original, sin recortar

/**
 * «ES| Avatar: El camino del agua (2022) 4K» → { t: "avatar el camino del agua", anio: "2022", corto: "avatar" }.
 * El prefijo de idioma solo se quita si es uno («ES|», «LAT:», «EN -»): «CSI: Miami» o «BTS: El regreso» se quedan.
 * [corto]: lo que va antes de los dos puntos, para buscarlo si el nombre completo no sale («Gol 3: El juego final»).
 */
export function limpiarTitulo(s) {
  let t = String(s || "").replace(/^\s*(?:[A-Z]{2,4}\s*\|\s*|(?:ES|EN|LAT|LATAM|LA|MX|US|UK|SUB|SUBS|CAST|ESP|ENG|SPA|DUAL|VOSE|VO|4K|HD|FHD|UHD)\s*[:\-–]\s*)/, "").replace(/\[[^\]]*\]/g, " ");
  const anio = (t.match(/\((19\d\d|20\d\d)\)/) || t.match(/\b(19\d\d|20\d\d)\s*$/) || [])[1] || "";
  t = t.replace(/\((19\d\d|20\d\d)\)/g, " ").replace(/\b(19\d\d|20\d\d)\s*$/, " ")
    .replace(/\b(4k|uhd|fhd|hd|sd|hdr|1080p|720p|2160p|latino|castellano|subtitulad[ao]|sub|dual|cam|ts)\b/gi, " ");
  const partes = t.split(/:|\s[-–]\s/);
  const corto = partes.length > 1 ? plano(partes[0]) : "";
  return { t: plano(t), anio, corto: corto.length >= 3 && corto !== plano(t) ? corto : "" };
}
export const plano = (s) => String(s || "").normalize("NFD").replace(/[̀-ͯ]/g, "").toLowerCase().replace(/&/g, " y ").replace(/[^a-z0-9ñ]+/g, " ").trim();

/**
 * Qué tan bien se parece un resultado de TMDB al título del proveedor (menos es mejor; -1: no es):
 * 0 el mismo nombre, 1 las mismas palabras en otro orden, 2 el del proveedor trae palabras de más que
 * solo dicen la versión («Endgame Encore», «versión extendida»), 3 el de TMDB es más largo («Pecados» →
 * «Pecados capitales»), 4 casi igual (una letra de más o de menos, como «Contrareloj» y «Contrarreloj»).
 * Con palabras de más que cambian la película («Toy Story 4» no es «Toy Story») o con otro año (más de un
 * año en películas; una serie que empezó después del año del proveedor) no es: mejor sin foto que con la
 * de otra película.
 */
export function nivel(buscado, r, anio = "", tipo = "peli") {
  const anioDe = String(r.release_date || r.first_air_date || "").slice(0, 4);
  if (anio && anioDe) {
    const d = Number(anioDe) - Number(anio);
    if (tipo === "serie" ? d > 1 : Math.abs(d) > 1) return -1;
  }
  // Los nombres en otro alfabeto (japonés, coreano…) quedan vacíos: no cuentan.
  const nombres = [r.title, r.original_title, r.name, r.original_name].filter(Boolean).map(plano).filter((n) => n.length >= 2);
  if (nombres.includes(buscado)) return 0;
  const pb = palabras(buscado).sort().join(" ");
  if (pb.split(" ").length >= 3 && nombres.some((n) => palabras(n).sort().join(" ") === pb)) return 1;
  const dentro = (a, b) => ` ${a} `.includes(` ${b} `);
  if (buscado.length > 3) {
    if (nombres.some((n) => n.length > 3 && dentro(buscado, n) && deMas(buscado, n).every((w) => VERSION.has(w)))) return 2;
    if (nombres.some((n) => dentro(n, buscado))) return 3;
  }
  // Casi igual: más estricto si no es del mismo año.
  const minimo = anio && anioDe === anio ? 0.8 : 0.9;
  return buscado.length >= 6 && nombres.some((n) => parecido(n, buscado) >= minimo) ? 4 : -1;
}
/**
 * El número de TMDB que manda el proveedor a veces es de otra película («Toy Story 4» con el de «Toy Story»,
 * «Endgame» de otro año): se usa salvo que el nombre o el año digan claramente que es otra.
 */
function contradice(buscado, r, anio = "", tipo = "peli") {
  const anioDe = String(r.release_date || r.first_air_date || "").slice(0, 4);
  if (anio && anioDe) {
    const d = Number(anioDe) - Number(anio);
    if (tipo === "serie" ? d > 1 : Math.abs(d) > 1) return true;
  }
  const nombres = [r.title, r.original_title, r.name, r.original_name].filter(Boolean).map(plano).filter((n) => n.length >= 2);
  if (nombres.includes(buscado)) return false;
  return nombres.some((n) => n.length > 3 && ` ${buscado} `.includes(` ${n} `) && deMas(buscado, n).some((w) => !VERSION.has(w)));
}
/** Las palabras de [largo] que no están en [corto]. */
const deMas = (largo, corto) => { const c = new Set(palabras(corto)); return palabras(largo).filter((w) => !c.has(w)); };
/** Palabras que dicen la versión de la misma película o serie, no otra. */
const VERSION = new Set(["pelicula", "movie", "film", "serie", "series", "tv", "version", "extendida", "extendido", "extended", "edicion", "edition",
  "especial", "special", "remasterizada", "remasterizado", "remastered", "remaster", "completa", "completo", "cut", "corte", "director", "directors",
  "sin", "censura", "uncut", "imax", "3d", "oficial", "encore", "aniversario", "anniversary", "documental", "documentary"]);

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

async function buscar(env, tipo, t, anio, extra = { n: 0 }, corto = "") {
  const vistos = [];         // todos los resultados de TMDB, por si hay que revisar sus otros nombres
  const ruta = tipo === "serie" ? "tv" : "movie";
  const q = new URLSearchParams({ query: t, language: "es-MX", include_adult: "false" });
  if (anio) q.set(tipo === "serie" ? "first_air_date_year" : "year", anio);
  const res = await fetch(`https://api.themoviedb.org/3/search/${ruta}?${q}`, {
    headers: { authorization: `Bearer ${env.TMDB_TOKEN}`, accept: "application/json" },
  });
  if (!res.ok) return null;                       // falla de TMDB: no se guarda, se vuelve a intentar
  const j = await res.json().catch(() => ({}));
  // Primero los que se llaman igual (o con las mismas palabras) y luego los parecidos; en cada grupo, el
  // primero que pone TMDB (el más visto): «Pecados» es la película «Pecados» aunque «Se7en: Los siete
  // pecados capitales» sea más vista. Series con el mismo nombre exacto y sin año (remakes como «Mujeres
  // asesinas» 2005, 2008 y 2022): la más reciente.
  const elegir = (lista) => {
    vistos.push(...(lista || []));
    const ok = (lista || []).map((x) => ({ x, n: nivel(t, x, anio, tipo) })).filter((o) => o.n >= 0);
    const iguales = ok.filter((o) => o.n <= 1).map((o) => o.x);
    if (tipo === "serie" && !anio) {
      const exactos = ok.filter((o) => o.n === 0).map((o) => o.x);
      if (exactos.length > 1) return [...exactos].sort((a, b) => String(b.first_air_date || "").localeCompare(String(a.first_air_date || "")))[0];
    }
    return iguales[0] || ok[0]?.x;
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
  const intentos = [[t, "es-ES"], ...(corto ? [[corto, "es-MX"]] : []), ...variantes(t).map((v) => [v, "es-MX"])];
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
  // Tampoco: el nombre del proveedor puede ser el de otro país («Somos campeones» es «Campeones» en TMDB).
  if (!r) r = await porOtroNombre(env, ruta, tipo, t, anio, vistos, extra);
  if (!r) return { fondo: "", id: null, sinopsis: "" };
  return datosDe(env, ruta, r);
}

/**
 * De los resultados que salieron pero no se llaman igual, los 2 primeros del mismo año que comparten alguna
 * palabra: si alguno de sus otros nombres (de otros países o traducciones) es el del proveedor, es ese.
 */
async function porOtroNombre(env, ruta, tipo, t, anio, vistos, extra) {
  const ps = new Set(palabras(t).filter((w) => w.length > 2));
  const ids = new Set();
  const candidatos = vistos.filter((x) => {
    if (!x?.id || ids.has(x.id)) return false;
    ids.add(x.id);
    const anioDe = String(x.release_date || x.first_air_date || "").slice(0, 4);
    if (anio && anioDe) {
      const d = Number(anioDe) - Number(anio);
      if (tipo === "serie" ? d > 1 : Math.abs(d) > 1) return false;
    }
    return [x.title, x.original_title, x.name, x.original_name].filter(Boolean).some((n) => palabras(plano(n)).some((w) => ps.has(w)));
  }).slice(0, 2);
  for (const x of candidatos) {
    if (extra.n <= 0) break;
    extra.n--;
    const j = await fetch(`https://api.themoviedb.org/3/${ruta}/${x.id}?language=es-MX&append_to_response=alternative_titles,translations`, {
      headers: { authorization: `Bearer ${env.TMDB_TOKEN}`, accept: "application/json" },
    }).then((r) => (r.ok ? r.json() : null)).catch(() => null);
    if (!j?.id) continue;
    const otros = [...(j.alternative_titles?.titles || j.alternative_titles?.results || []).map((a) => a.title),
      ...(j.translations?.translations || []).flatMap((a) => [a.data?.title, a.data?.name])].filter(Boolean);
    const fecha = { release_date: j.release_date, first_air_date: j.first_air_date };
    if (otros.some((n) => { const v = nivel(t, { title: n, ...fecha }, anio, tipo); return v === 0 || v === 1; })) return j;
  }
  return null;
}

/** El reparto (5 nombres) y la dirección de un título de TMDB; se guarda la primera vez. */
export async function repartoTmdb(env, tipo, id) {
  const n = Number(id);
  const clase = tipo === "serie" ? "serie:%" : "peli:%";
  if (!env.TMDB_TOKEN || !(n > 0)) return { reparto: "", direccion: "" };
  const g = await env.DB.prepare("SELECT reparto, direccion FROM tmdb_fondos WHERE tmdb_id = ? AND clave LIKE ? AND reparto IS NOT NULL LIMIT 1").bind(n, clase).first();
  if (g) return { reparto: g.reparto || "", direccion: g.direccion || "" };
  const ruta = tipo === "serie" ? "tv" : "movie";
  const j = await fetch(`https://api.themoviedb.org/3/${ruta}/${n}/credits?language=es-MX`, {
    headers: { authorization: `Bearer ${env.TMDB_TOKEN}`, accept: "application/json" },
  }).then((r) => (r.ok ? r.json() : null)).catch(() => null);
  if (!j) return { reparto: "", direccion: "" };
  const reparto = (j.cast || []).map((c) => c.name).filter(Boolean).slice(0, 5).join(", ");
  const direccion = (j.crew || []).filter((c) => c.job === "Director").map((c) => c.name).filter(Boolean).slice(0, 2).join(", ");
  await env.DB.prepare("UPDATE tmdb_fondos SET reparto = ?, direccion = ? WHERE tmdb_id = ? AND clave LIKE ?").bind(reparto, direccion, n, clase).run();
  return { reparto, direccion };
}

/** El título con el número de TMDB que mandó el proveedor; null si TMDB no lo tiene (entonces se busca por nombre). */
async function porId(env, tipo, id, t = "", anio = "") {
  const ruta = tipo === "serie" ? "tv" : "movie";
  const res = await fetch(`https://api.themoviedb.org/3/${ruta}/${id}?language=es-MX`, {
    headers: { authorization: `Bearer ${env.TMDB_TOKEN}`, accept: "application/json" },
  });
  if (!res.ok) return null;
  const r = await res.json().catch(() => null);
  return r?.id && !contradice(t, r, anio, tipo) ? datosDe(env, ruta, r) : null;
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
 * o que diga «latino» o «doblado»); si no hay, en inglés; luego el español sin país y al final el de España
 * (Fito, 5 dic 2026). Los «Trailer» oficiales antes que los «Teaser». { key, es } ("" si no tiene).
 */
const LATAM = new Set(["MX", "AR", "CO", "CL", "PE", "VE", "EC", "GT", "CU", "BO", "DO", "HN", "PY", "SV", "NI", "CR", "PA", "UY", "PR", "US"]);
function ordenTrailers(lista) {
  // Tráilers y avances; si no hay, un clip o la entrada de la serie (mejor eso que nada).
  const TIPO = { Trailer: 0, Teaser: 1, "Opening Credits": 3, Clip: 3, Featurette: 4 };
  const v = (lista || []).filter((x) => x.site === "YouTube" && /^[\w-]{11}$/.test(x.key || "") && x.type in TIPO);
  const nota = (x) => idiomaTrailer(x) + TIPO[x.type] * (TIPO[x.type] > 1 ? 4 : 1) + (x.official ? 0 : 0.5);
  return v.sort((a, b) => nota(a) - nota(b));
}
/** 0 latino, 2 inglés, 4 español sin país, 6 España, 8 otro idioma. */
function idiomaTrailer(x) {
  const n = String(x.name || "");
  if (x.iso_639_1 === "en") return 2;
  if (x.iso_639_1 !== "es") return 8;
  if (/castellano|espa[nñ]a/i.test(n) || x.iso_3166_1 === "ES") return 6;
  if (/latino|latinoam|doblad|m[eé]xico/i.test(n) || LATAM.has(x.iso_3166_1)) return 0;
  return 4;
}
function elegirTrailer(lista) {
  const v = ordenTrailers(lista);
  // «es» = en español de aquí (la tele lo prefiere al del proveedor); el de España no.
  return v[0] ? { key: v[0].key, es: idiomaTrailer(v[0]) === 0 || idiomaTrailer(v[0]) === 4 } : { key: "", es: false };
}

/**
 * El logo del título: en español latino; si no, en inglés; luego el español sin país (solo si el título se
 * llama igual en México y en España: si no, puede ser el de España) y al final el de España o sin idioma.
 */
function elegirLogo(logos, titulos = {}) {
  const mejor = (l) => [...l].sort((a, b) => (b.vote_average || 0) - (a.vote_average || 0) || (b.width || 0) - (a.width || 0))[0];
  const es = logos.filter((x) => x.iso_639_1 === "es");
  const latino = es.filter((x) => LATAM.has(x.iso_3166_1));
  const espana = es.filter((x) => x.iso_3166_1 === "ES");
  const sinPais = es.filter((x) => !x.iso_3166_1);
  const mx = String(titulos.mx || "").trim().toLowerCase();
  const esp = String(titulos.es || "").trim().toLowerCase();
  const mismoTitulo = !mx || !esp || mx === esp;
  return mejor(latino) || (mismoTitulo && mejor(sinPais)) || mejor(logos.filter((x) => x.iso_639_1 === "en")) ||
    mejor(sinPais) || mejor(espana) || mejor(logos.filter((x) => x.iso_639_1 == null));
}
/** El idioma de un tráiler como lo lee la tele: lat (latino), en, es (español sin país), esp (España), otro. */
const IDIOMA_CLAVE = { 0: "lat", 2: "en", 4: "es", 6: "esp", 8: "otro" };
/**
 * Hasta 8 tráilers en el mismo orden (sin repetir), cada uno con su idioma («clave:lat»), y máximo 2 por idioma: así
 * en la tele se puede cambiar de idioma, y si YouTube no deja ver uno fuera de su página, pasa al otro del mismo idioma.
 */
function listaTrailers(lista) {
  const vistos = new Set();
  const porIdioma = {};
  const out = [];
  for (const x of ordenTrailers(lista)) {
    const idioma = IDIOMA_CLAVE[idiomaTrailer(x)] || "otro";
    if (vistos.has(x.key) || (porIdioma[idioma] || 0) >= 2) continue;
    vistos.add(x.key);
    porIdioma[idioma] = (porIdioma[idioma] || 0) + 1;
    out.push(`${x.key}:${idioma}`);
    if (out.length >= 8) break;
  }
  return out;
}
/** De lo guardado («clave:idioma,clave2:idioma» o, en filas viejas, «clave,clave2») a las dos listas que lee la tele. */
export function trailersGuardados(texto) {
  // La marca de la búsqueda en YouTube («yt:…») no es un tráiler.
  const partes = String(texto || "").split(",").filter((p) => /^[\w-]{11}(:|$)/.test(p));
  return { trailers: partes.map((p) => p.split(":")[0]), idiomas: partes.map((p) => p.split(":")[1] || "") };
}

/**
 * Tráiler en latino buscado en YouTube (cuando TMDB no tiene): solo con la llave YOUTUBE_LLAVE y solo para el título
 * que alguien abrió en su ficha, una vez cada 30 días (cada búsqueda gasta 100 de las 10,000 unidades diarias gratis).
 * Se guarda junto con los tráilers: «CLAVE:lat,…,yt:cuándo:CLAVE» («yt:cuándo» si no encontró).
 */
const YT_MARCA = /^yt:(\d+)(?::([\w-]{11}))?$/;
export function marcaYoutube(texto) {
  for (const p of String(texto || "").split(",")) {
    const m = YT_MARCA.exec(p);
    if (m) return { cuando: Number(m[1]), key: m[2] || "" };
  }
  return null;
}
export function conLatinoDeYoutube(texto, key, cuando) {
  const partes = String(texto || "").split(",").filter((p) => p && !YT_MARCA.test(p) && !(key && p.startsWith(`${key}:`)));
  return [...(key ? [`${key}:lat`] : []), ...partes, `yt:${cuando}${key ? `:${key}` : ""}`].join(",");
}
const normYt = (s) => String(s || "").replace(/&#39;|&quot;|&amp;/g, " ").normalize("NFD").replace(/[\u0300-\u036f]/g, "")
  .toLowerCase().replace(/[^a-z0-9]+/g, " ").trim();
const VACIAS_YT = new Set(["el", "la", "los", "las", "de", "del", "y", "the", "of", "a", "un", "una", "en"]);
/** De los resultados de YouTube, el primero que sea tráiler en latino de ESE título (ni reacciones, ni España, ni otro año). */
export function elegirLatinoYoutube(items, titulo, anio) {
  const palabras = normYt(titulo).split(" ").filter((w) => w.length >= 2 && !VACIAS_YT.has(w));
  if (!palabras.length) return "";
  for (const it of items || []) {
    const id = it?.id?.videoId;
    if (!/^[\w-]{11}$/.test(id || "")) continue;
    const tt = normYt(it?.snippet?.title);
    const ws = new Set(tt.split(" "));
    if (!palabras.every((w) => ws.has(w))) continue;
    if (!/\b(latino|latinoamerica|latam|doblad[oa]|doblaje)\b/.test(tt)) continue;
    if (!/\b(trailer|trailers|avance|teaser)\b/.test(tt)) continue;
    if (/\b(castellano|espana|subtitulad[oa]|reaccion|reaccionando|review|resena|explicad[oa]|explicacion|fan|fanmade|concept|parodia|resumen|analisis|teoria|teorias)\b/.test(tt)) continue;
    const otroAnio = (tt.match(/\b(19|20)\d\d\b/g) || []).find((a) => anio && a !== String(anio));
    if (otroAnio) continue;
    return id;
  }
  return "";
}
async function buscarLatinoYoutube(env, titulo, anio, tipo) {
  const u = new URL("https://www.googleapis.com/youtube/v3/search");
  const q = `${titulo} ${tipo === "serie" ? "serie " : ""}tráiler español latino`;
  for (const [k, v] of Object.entries({ part: "snippet", type: "video", maxResults: "10", q, regionCode: "MX", relevanceLanguage: "es", videoEmbeddable: "true", key: env.YOUTUBE_LLAVE })) u.searchParams.set(k, v);
  const res = await fetch(u);
  if (!res.ok) return null;                      // cuota o red: se intenta otro día (sin guardar marca)
  const j = await res.json().catch(() => null);
  return j ? elegirLatinoYoutube(j.items, titulo, anio) : null;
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
    language: "es-MX", append_to_response: `images,videos,external_ids,translations,${ruta === "tv" ? "content_ratings" : "release_dates"}`,
    include_image_language: "es,en,null", include_video_language: "es,en,null",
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
  // Cómo se llama en México y en España (para saber si un logo en español sin país sirve).
  const trad = (pais) => (j.translations?.translations || []).find((x) => x.iso_639_1 === "es" && x.iso_3166_1 === pais)?.data || {};
  const logo = elegirLogo(logos, { mx: trad("MX").title || trad("MX").name || j.title || j.name, es: trad("ES").title || trad("ES").name });
  const ult = j.last_episode_to_air;
  // Series sin tráiler propio: muchas lo tienen en su última temporada (o en la primera).
  let videos = j.videos?.results || [];
  if (ruta === "tv" && !ordenTrailers(videos).length) {
    for (const n of [...new Set([ult?.season_number || j.number_of_seasons, 1].filter((x) => x > 0))]) {
      const t = await fetch(`https://api.themoviedb.org/3/tv/${id}/season/${n}/videos?include_video_language=es,en,null&language=es-MX`, {
        headers: { authorization: `Bearer ${env.TMDB_TOKEN}`, accept: "application/json" },
      }).then((x) => (x.ok ? x.json() : {})).catch(() => ({}));
      videos = videos.concat(t.results || []);
      if (ordenTrailers(videos).length) break;
    }
  }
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
    trailer: elegirTrailer(videos),
    trailers: listaTrailers(videos),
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
    return { id: String(x?.id || "").slice(0, 80), tipo, t, anio: a, tmdb, clave: `${tipo}:${t}:${a}`, corto: limpiarTitulo(x?.nombre).corto, ficha: x?.ficha === true };
  }).filter((x) => x.id && x.t.length >= 2);
  if (!pedidos.length) return vacio;
  const claves = [...new Set(pedidos.map((x) => x.clave))];
  const guardados = new Map((await env.DB.prepare("SELECT * FROM tmdb_fondos WHERE clave IN (SELECT value FROM json_each(?))")
    .bind(JSON.stringify(claves)).all()).results.map((r) => [r.clave, r]));
  // El número de TMDB que mandó el proveedor para algún título (así no hay que adivinar por el nombre).
  const tmdbDe = new Map(pedidos.filter((x) => x.tmdb).map((x) => [x.clave, x.tmdb]));
  const cortoDe = new Map(pedidos.filter((x) => x.corto).map((x) => [x.clave, x.corto]));
  // Lo que hay que buscar o completar (hasta BUSQUEDAS por pedido), y todo a la vez: así la tele recibe
  // los datos en un segundo en lugar de uno tras otro.
  const trabajo = [];
  for (const c of claves) {
    const g = guardados.get(c);
    const serie = c.startsWith("serie:");
    // Se busca si no está, si no se encontró hace 7 días, o si se encontró antes de que se guardara la
    // sinopsis (esos nunca se calificaron): así las de antes también reciben su descripción.
    const buscar_ = !g || (!g.tmdb_id && g.buscado <= now - 7 * DIA) || (g.tmdb_id && !g.sinopsis && !g.calificado) ||
      (!g.tmdb_id && g.buscado < BUSQUEDA_MEJORADA) || (!g.tmdb_id && tmdbDe.has(c)) ||
      (serie && c.endsWith(":") && g.tmdb_id && (g.buscado || 0) < SERIES_SIN_ANIO);
    // Logo, fotos sin letras y fechas: una vez; las series, una vez al día (para saber del último episodio).
    // Los recién estrenados a veces reciben su logo o su foto sin letras en TMDB días después: se revisan cada 3 días.
    const faltaArte = g?.tmdb_id && g.detalle && (!g.logo || (!g.poster_limpio && !g.fondo) || !g.trailer) &&
      (g.detalle <= now - 3 * DIA || (!g.trailer && g.detalle < TRAILERS_TEMPORADAS));
    // Los de antes del 6 dic 2026 se piden otra vez una vez: tráiler y logo en latino, luego inglés, España al final.
    const detalle_ = g?.tmdb_id && (!g.detalle || g.detalle < IDIOMA_TRAILERS || g.trailer == null || g.trailers == null || g.clasif == null || (serie && g.detalle <= now - DIA) || faltaArte);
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
    const r = { ...(g || { clave: c, fondo: "", tmdb_id: null, sinopsis: "", imdb_id: "", rt: "", imdb_nota: "", calificado: null, trailer: null, trailer_es: null, trailers: null, logo: null, poster_limpio: null, estreno: null, ultimo: null, detalle: null, clasif: null, generos: null, reparto: null, direccion: null }) };
    if (buscar_) {
      const porNumero = tmdbDe.has(c) ? await porId(env, tipo, tmdbDe.get(c), t, anio).catch(() => null) : null;
      const b = porNumero || await buscar(env, tipo, t, anio, extra, cortoDe.get(c) || "").catch(() => null);
      if (!b) return null;                           // falla de TMDB: se vuelve a intentar la próxima vez
      // Otro título: todo lo del anterior se borra (tráiler y calificaciones incluidos) y se pide otra vez.
      if (b.id !== r.tmdb_id) Object.assign(r, { detalle: null, trailer: null, trailer_es: null, trailers: null, logo: null, poster_limpio: null,
        estreno: null, ultimo: null, clasif: null, generos: null, imdb_id: "", rt: "", imdb_nota: "", calificado: null, reparto: null, direccion: null });
      Object.assign(r, { fondo: b.fondo, tmdb_id: b.id, sinopsis: b.sinopsis, buscado: now });
    }
    const serie = tipo === "serie";
    if (r.tmdb_id && (!r.detalle || r.detalle < IDIOMA_TRAILERS || r.trailer == null || r.trailers == null || r.clasif == null || (serie && r.detalle <= now - DIA) ||
      ((!r.logo || (!r.poster_limpio && !r.fondo) || !r.trailer) && (r.detalle <= now - 3 * DIA || (!r.trailer && r.detalle < TRAILERS_TEMPORADAS))))) {
      const d = await detalles(env, tipo, r.tmdb_id).catch(() => null);
      if (d) {
        Object.assign(r, { logo: d.logo, poster_limpio: d.poster, estreno: d.estreno, ultimo: d.ultimo, clasif: d.clasif, generos: d.generos, detalle: now });
        if (d.fondo) r.fondo = d.fondo;              // la foto horizontal sin letras (para el logo encima)
        if (!r.sinopsis && d.sinopsis) r.sinopsis = d.sinopsis;
        // El tráiler se vuelve a elegir cada vez que se piden los detalles (latino, luego inglés, España al final).
        if (d.trailer.key || !r.trailer) { r.trailer = d.trailer.key; r.trailer_es = d.trailer.es ? 1 : 0; }
        // Los demás, por si uno no se deja ver fuera de YouTube. Lo que se encontró en YouTube se queda (mientras TMDB no tenga latino).
        const yt = marcaYoutube(r.trailers);
        r.trailers = d.trailers.join(",");
        if (yt) {
          const tmdbLatino = d.trailers.some((x) => x.endsWith(":lat"));
          r.trailers = conLatinoDeYoutube(r.trailers, tmdbLatino ? "" : yt.key, yt.cuando);
          if (yt.key && !tmdbLatino) { r.trailer = yt.key; r.trailer_es = 1; }
        }
        if (d.imdb) r.imdb_id = d.imdb;
      }
    }
    // La calificación se revisa cada semana; un estreno de los últimos 90 días que todavía no tiene, cada día
    // (IMDb tarda unos días en darle calificación). Los demás sin calificación siguen cada semana: cuidan la cuota de OMDb.
    const estrenoMs = Date.parse(String(r.estreno || "").slice(0, 10));
    const recienSinNota = !r.imdb_nota && estrenoMs > now - 90 * DIA && estrenoMs <= now;
    if (env.OMDB_LLAVE && r.tmdb_id && r.detalle && (!r.calificado || r.calificado <= now - (recienSinNota ? 1 : 7) * DIA)) {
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
    nuevos.push(env.DB.prepare(`INSERT OR REPLACE INTO tmdb_fondos (clave, fondo, tmdb_id, buscado, sinopsis, imdb_id, rt, imdb_nota, calificado, trailer, trailer_es, logo, poster_limpio, estreno, ultimo, detalle, clasif, generos, trailers, reparto, direccion)
      VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`).bind(c, r.fondo || "", r.tmdb_id, r.buscado || now, r.sinopsis || "", r.imdb_id || "", r.rt || "", r.imdb_nota || "", r.calificado ?? null, r.trailer ?? null, r.trailer_es ?? null,
      r.logo ?? null, r.poster_limpio ?? null, r.estreno ?? null, r.ultimo ?? null, r.detalle ?? null, r.clasif ?? null, r.generos ?? null, r.trailers ?? null, r.reparto ?? null, r.direccion ?? null));
  }
  // El título que alguien abrió en su ficha y no tiene tráiler en latino: se busca en YouTube (uno por pedido).
  if (env.YOUTUBE_LLAVE) {
    const tieneLatino = (g) => String(g?.trailers || "").split(",").some((p) => p.endsWith(":lat"));
    const x = pedidos.find((p) => {
      const g = guardados.get(p.clave);
      if (!p.ficha || !g?.tmdb_id || tieneLatino(g)) return false;
      const m = marcaYoutube(g.trailers);
      return !m || m.cuando <= now - 30 * DIA;
    });
    if (x) {
      const g = guardados.get(x.clave);
      const key = await buscarLatinoYoutube(env, x.t, x.anio, x.tipo).catch(() => null);
      console.log(`youtube latino: ${key ? "encontrado" : key === "" ? "no hay" : "falló"}`);
      if (key !== null) {
        g.trailers = conLatinoDeYoutube(g.trailers, key, now);
        if (key) { g.trailer = key; g.trailer_es = 1; }
        nuevos.push(env.DB.prepare("UPDATE tmdb_fondos SET trailers = ?, trailer = ?, trailer_es = ? WHERE clave = ?")
          .bind(g.trailers, g.trailer ?? null, g.trailer_es ?? null, x.clave));
      }
    }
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
      clasif: g.clasif || "", generos: g.generos || "", trailers: trailersGuardados(g.trailers).trailers,
      trailers_idioma: trailersGuardados(g.trailers).idiomas,
      tmdb: g.tmdb_id || 0, reparto: g.reparto || "", direccion: g.direccion || "",
    };
  }
  // Solo conteos, para el diagnóstico en vivo: pedidos, buscados ahora, con datos, con foto.
  console.log(`fondos pedidos=${pedidos.length} buscados=${busquedas} datos=${Object.keys(out.datos).length} fotos=${Object.keys(out.fondos).length}`);
  return out;
}
