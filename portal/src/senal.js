// Lo que avisan las teles al reproducir: «se vio bien» o «el servidor contestó con error».
// Sirve cuando el portal no puede revisar una señal desde fuera (el servidor rechaza a Cloudflare),
// porque las teles sí la ven. Solo se guarda cuándo pasó, nunca qué tele ni qué usuario.
import { linea } from "./canales.js";

const TABLAS = { canal: ["canales", "url"], pelicula: ["peliculas", "video"], episodio: ["episodios", "video"] };

// Cada aviso igual se guarda como mucho cada 10 minutos (si muchas teles ven lo mismo, no escribe de más).
const CADA = 10 * 60e3;

const MOTIVO = { 401: "no lo dejó entrar", 403: "no lo dejó entrar", 404: "no lo encontró", 410: "ya no existe", 451: "no lo deja ver en esa zona" };

/** «el servidor contestó 404 (no lo encontró)». */
export function fallaDe(codigo) {
  const m = MOTIVO[codigo] || (codigo >= 500 ? "tuvo un error" : "");
  return `el servidor contestó ${codigo}${m ? ` (${m})` : ""}`;
}

/**
 * {tipo: canal|pelicula|episodio, id?, url, ok: true} o {…, ok: false, codigo: 4xx/5xx}.
 * Los canales se reconocen por su dirección (así salen en la lista); películas y episodios por su id
 * y su dirección (si Fito ya cambió el video, el aviso del viejo no cuenta).
 */
export async function senalTele(env, b, now) {
  const t = TABLAS[b?.tipo];
  if (!t) return { ok: false, motivo: "tipo" };
  const [tabla, col] = t;
  const url = linea(b.url, 4000);
  if (!/^https?:\/\//i.test(url)) return { ok: false, motivo: "url" };
  const id = b.id == null ? "" : linea(b.id, 64);
  if (tabla !== "canales" && !id) return { ok: false, motivo: "id" };
  // En la lista, la dirección del canal sale sin espacios a los lados.
  const donde = tabla === "canales" ? "TRIM(url) = ?" : `id = ? AND ${col} = ?`;
  const args = tabla === "canales" ? [url] : [id, url];

  if (b.ok === true) {
    const r = await env.DB.prepare(`UPDATE ${tabla} SET tele_ok = ? WHERE ${donde} AND (tele_ok IS NULL OR tele_ok < ?)`)
      .bind(now, ...args, now - CADA).run();
    return { ok: true, guardado: r.meta?.changes || 0 };
  }
  const codigo = Number(b.codigo) | 0;
  // Solo cuenta lo que dice el servidor del video; «demasiados pedidos» (429) no es falla del link.
  if (codigo < 400 || codigo > 599 || codigo === 429) return { ok: false, motivo: "codigo" };
  const r = await env.DB.prepare(`UPDATE ${tabla} SET tele_falla = ?, tele_falla_detalle = ? WHERE ${donde} AND (tele_falla IS NULL OR tele_falla < ?)`)
    .bind(now, fallaDe(codigo), ...args, now - CADA).run();
  return { ok: true, guardado: r.meta?.changes || 0 };
}
