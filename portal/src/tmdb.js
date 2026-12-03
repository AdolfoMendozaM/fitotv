// Fotos horizontales de TMDB para Novedades, cuando el proveedor no trae la suya (o la trae vertical).
// Usa la llave TMDB_TOKEN (la crea y la guarda Fito en GitHub; nunca sale de este servidor). Lo encontrado
// se guarda en D1: cada título se busca una sola vez (y otra vez a los 30 días si no se encontró).
// Este producto usa la API de TMDB, pero TMDB no lo respalda ni lo certifica.

const DIA = 86_400_000;
const POR_PEDIDO = 24;          // títulos por pedido de la tele
const BUSQUEDAS = 18;           // búsquedas a TMDB por pedido (el plan gratis permite 50 pedidos por vez)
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

/** El título de TMDB tiene que ser el mismo (o contener al otro): mejor sin foto que con la de otra película. */
function coincide(buscado, r) {
  return [r.title, r.original_title, r.name, r.original_name].filter(Boolean).map(plano).some((n) => n === buscado || (buscado.length > 3 && (n.includes(buscado) || buscado.includes(n))));
}

async function buscar(env, tipo, t, anio) {
  const ruta = tipo === "serie" ? "tv" : "movie";
  const q = new URLSearchParams({ query: t, language: "es-MX", include_adult: "false" });
  if (anio) q.set(tipo === "serie" ? "first_air_date_year" : "year", anio);
  const res = await fetch(`https://api.themoviedb.org/3/search/${ruta}?${q}`, {
    headers: { authorization: `Bearer ${env.TMDB_TOKEN}`, accept: "application/json" },
  });
  if (!res.ok) return null;                       // falla de TMDB: no se guarda, se vuelve a intentar
  const j = await res.json().catch(() => ({}));
  const r = (j.results || []).find((x) => x.backdrop_path && coincide(t, x));
  return r ? { fondo: IMG + r.backdrop_path, id: r.id } : { fondo: "", id: null };
}

/** [titulos]: [{ id, nombre, tipo: "peli" | "serie", anio }] → { id: url } (solo los que tienen foto). */
export async function fondosTmdb(env, titulos, now = Date.now()) {
  if (!env.TMDB_TOKEN || !Array.isArray(titulos)) return {};
  const pedidos = titulos.slice(0, POR_PEDIDO).map((x) => {
    const tipo = x?.tipo === "serie" ? "serie" : "peli";
    const { t, anio } = limpiarTitulo(x?.nombre);
    const a = /^(19|20)\d\d$/.test(String(x?.anio || "")) ? String(x.anio) : anio;
    return { id: String(x?.id || "").slice(0, 80), tipo, t, anio: a, clave: `${tipo}:${t}:${a}` };
  }).filter((x) => x.id && x.t.length >= 2);
  if (!pedidos.length) return {};
  const claves = [...new Set(pedidos.map((x) => x.clave))];
  const guardados = new Map((await env.DB.prepare("SELECT clave, fondo, buscado FROM tmdb_fondos WHERE clave IN (SELECT value FROM json_each(?))")
    .bind(JSON.stringify(claves)).all()).results.map((r) => [r.clave, r]));
  const nuevos = [];
  let busquedas = 0;
  for (const c of claves) {
    const g = guardados.get(c);
    if (g && (g.fondo || g.buscado > now - 30 * DIA)) continue;
    if (busquedas >= BUSQUEDAS) break;
    busquedas++;
    const [tipo, t, anio] = c.split(":");
    const r = await buscar(env, tipo, t, anio).catch(() => null);
    if (!r) continue;
    guardados.set(c, { clave: c, fondo: r.fondo, buscado: now });
    nuevos.push(env.DB.prepare("INSERT OR REPLACE INTO tmdb_fondos (clave, fondo, tmdb_id, buscado) VALUES (?, ?, ?, ?)").bind(c, r.fondo, r.id, now));
  }
  if (nuevos.length) await env.DB.batch(nuevos);
  const out = {};
  for (const x of pedidos) { const f = guardados.get(x.clave)?.fondo; if (f) out[x.id] = f; }
  return out;
}
