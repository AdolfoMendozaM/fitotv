// Top 10 en FitoTV, en Películas, en Series y en Inicio.
// 1) Lo que más vieron los perfiles de la familia en los últimos 7 días (al menos 2 perfiles distintos).
// 2) Para completar, lo que es tendencia esta semana en TMDB.
// Se calcula una vez al día, a partir de las 6 de la mañana (hora de México). Cada tele muestra los
// primeros 10 que tenga en su lista: por eso se mandan hasta 30 de cada uno.
// Del perfil solo se guarda una huella (no su nombre ni de qué cuenta es) y todo se borra a los 8 días.
// Este producto usa la API de TMDB, pero TMDB no lo respalda ni lo certifica.
import { limpiarTitulo, plano } from "./tmdb.js";

const DIA = 86_400_000;
const MX = 6 * 3_600_000;          // México va 6 horas detrás de UTC (sin horario de verano desde 2022)
const VENTANA = 7;                 // días que cuentan
const MINIMO = 2;                  // perfiles distintos para entrar por «lo vio tu familia»
const CANDIDATOS = 30;             // por tipo
const PAGINAS_TENDENCIA = 3;       // 20 por página
const HORA_CALCULO = 6;            // 6 a. m. en México

/** Días desde 1970 en hora de México (el día cambia a la medianoche de aquí). */
export const diaMx = (now) => Math.floor((now - MX) / DIA);
const horaMx = (now) => new Date(now - MX).getUTCHours();

async function huella(texto) {
  const b = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(texto));
  return [...new Uint8Array(b)].slice(0, 12).map((x) => x.toString(16).padStart(2, "0")).join("");
}

/** La clave del título igual que en tmdb_fondos: «peli:marea alta:2026». */
export function claveDe(tipo, nombre, anio) {
  const t = tipo === "serie" ? "serie" : "peli";
  const l = limpiarTitulo(nombre);
  const a = /^(19|20)\d\d$/.test(String(anio || "")) ? String(anio) : l.anio;
  return l.t.length >= 2 ? `${t}:${l.t}:${a}` : "";
}

/**
 * La tele avisa que un perfil vio una película o un episodio de una serie (un rato, no solo lo abrió).
 * {perfil, tipo: peli|serie, nombre, anio?, tmdb?}. Se guarda una vez por perfil, título y día.
 */
export async function topVisto(env, u, b, now) {
  const perfil = String(b?.perfil || "").slice(0, 64);
  if (!/^[\w-]{4,64}$/.test(perfil)) return { ok: false, motivo: "perfil" };
  const tipo = b?.tipo === "serie" ? "serie" : b?.tipo === "peli" ? "peli" : "";
  if (!tipo) return { ok: false, motivo: "tipo" };
  const nombre = String(b?.nombre || "").replace(/\s+/g, " ").trim().slice(0, 160);
  const clave = claveDe(tipo, nombre, b?.anio);
  if (!clave) return { ok: false, motivo: "nombre" };
  const tmdb = /^\d{1,9}$/.test(String(b?.tmdb || "")) && Number(b.tmdb) > 0 ? Number(b.tmdb) : null;
  const h = await huella(`${u.id}:${perfil}`);
  const r = await env.DB.prepare("INSERT OR IGNORE INTO top_vistas (clave, perfil, dia, nombre, tmdb_id) VALUES (?, ?, ?, ?, ?)")
    .bind(clave, h, diaMx(now), nombre, tmdb).run();
  return { ok: true, nuevo: (r.meta?.changes || 0) > 0 };
}

/** Lo que más vio la familia: [{t, anio, tmdb, perfiles, nombre}] de un tipo. */
async function deLaFamilia(env, tipo, now) {
  const desde = diaMx(now) - (VENTANA - 1);
  const rows = (await env.DB.prepare(
    `SELECT v.clave, COUNT(DISTINCT v.perfil) AS n, MAX(v.dia) AS ultimo, MAX(v.nombre) AS nombre,
            COALESCE(MAX(v.tmdb_id), (SELECT f.tmdb_id FROM tmdb_fondos f WHERE f.clave = v.clave)) AS tmdb
       FROM top_vistas v WHERE v.dia >= ? AND v.clave LIKE ?
      GROUP BY v.clave HAVING n >= ? ORDER BY n DESC, ultimo DESC LIMIT ?`,
  ).bind(desde, `${tipo}:%`, MINIMO, CANDIDATOS).all()).results;
  return rows.map((r) => {
    const [, t, anio] = r.clave.split(":");
    return { t, o: "", anio: anio || "", tmdb: r.tmdb || 0, origen: "familia", perfiles: r.n, nombre: r.nombre || "" };
  });
}

/** Tendencias de la semana en TMDB (películas o series), en orden. */
async function tendencias(env, tipo) {
  if (!env.TMDB_TOKEN) return [];
  const ruta = tipo === "serie" ? "tv" : "movie";
  const out = [];
  for (let pagina = 1; pagina <= PAGINAS_TENDENCIA; pagina++) {
    const res = await fetch(`https://api.themoviedb.org/3/trending/${ruta}/week?language=es-MX&page=${pagina}`, {
      headers: { authorization: `Bearer ${env.TMDB_TOKEN}`, accept: "application/json" },
    }).catch(() => null);
    if (!res?.ok) break;
    const j = await res.json().catch(() => ({}));
    for (const r of j.results || []) {
      if (r.adult) continue;
      const t = plano(r.title || r.name);
      const o = plano(r.original_title || r.original_name);
      if (t.length < 2 && o.length < 2) continue;
      out.push({ t, o: o !== t ? o : "", anio: String(r.release_date || r.first_air_date || "").slice(0, 4), tmdb: r.id, origen: "tendencia", perfiles: 0, nombre: r.title || r.name || "" });
    }
  }
  return out;
}

/** Junta lo de la familia y, después, las tendencias que no estén ya (por número de TMDB o por nombre). */
function juntar(familia, tend) {
  const lista = [...familia];
  const ya = new Set(familia.flatMap((x) => [x.tmdb ? `#${x.tmdb}` : "", `${x.t}:${x.anio}`]).filter(Boolean));
  for (const x of tend) {
    if (lista.length >= CANDIDATOS) break;
    if (ya.has(`#${x.tmdb}`) || ya.has(`${x.t}:${x.anio}`)) continue;
    ya.add(`#${x.tmdb}`);
    lista.push(x);
  }
  return lista;
}

export async function calcularTop10(env, now = Date.now()) {
  const [fp, fs, tp, ts] = await Promise.all([
    deLaFamilia(env, "peli", now), deLaFamilia(env, "serie", now), tendencias(env, "peli"), tendencias(env, "serie"),
  ]);
  const top = { dia: diaMx(now), calculado: now, peliculas: juntar(fp, tp), series: juntar(fs, ts), tendencias: tp.length + ts.length > 0 };
  await env.DB.prepare("INSERT INTO ajustes (clave, valor) VALUES ('top10', ?) ON CONFLICT(clave) DO UPDATE SET valor = excluded.valor")
    .bind(JSON.stringify(top)).run();
  console.log(`top10 familia=${fp.length}+${fs.length} tendencias=${tp.length}+${ts.length}`);
  return top;
}

async function guardado(env) {
  const r = await env.DB.prepare("SELECT valor FROM ajustes WHERE clave = 'top10'").first();
  try { return r ? JSON.parse(r.valor) : null; } catch { return null; }
}

/** Para la tele: el último Top calculado (si nunca se ha calculado, se calcula ahora). */
export async function top10Tele(env, now) {
  const g = (await guardado(env)) || (await calcularTop10(env, now));
  const quita = (x) => ({ t: x.t, o: x.o || "", anio: x.anio || "", tmdb: x.tmdb || 0, origen: x.origen, perfiles: x.perfiles || 0 });
  return { dia: g.dia, calculado: g.calculado, peliculas: (g.peliculas || []).map(quita), series: (g.series || []).map(quita) };
}

/** Cada 15 minutos: una vez al día, desde las 6 de la mañana, se calcula otra vez y se borra lo viejo. */
export async function top10EnTareas(env, now = Date.now()) {
  if (horaMx(now) < HORA_CALCULO) return;
  const g = await guardado(env);
  // Ya está el de hoy (si TMDB falló, se vuelve a intentar cada hora para completar con tendencias).
  if (g && g.dia === diaMx(now) && (g.tendencias || !env.TMDB_TOKEN || now - g.calculado < 3_600_000)) return;
  await env.DB.prepare("DELETE FROM top_vistas WHERE dia < ?").bind(diaMx(now) - (VENTANA + 1)).run();
  await calcularTop10(env, now);
}

/** Para el portal: el Top como lo ven las teles, con cuántos perfiles lo vieron. */
export async function top10Admin(env, now) {
  const g = (await guardado(env)) || (await calcularTop10(env, now));
  return g;
}
