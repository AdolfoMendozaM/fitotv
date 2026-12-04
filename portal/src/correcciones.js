// «Corregir guía» para todas las teles de la familia.
//
// Cuando alguien corrige la guía de un canal en su tele (elige otra señal o corre la hora), la tele lo
// sube aquí y las demás teles lo bajan: el canal se arregla una sola vez para todos. En «Corregir guía»
// de las otras teles sale como «Recomendada», con quién la eligió. Fito ve la lista en el portal
// (Guías) y le llega una notificación. Nunca se guardan direcciones con usuario o contraseña: las del
// proveedor viajan como «proveedor|id» y cada tele les pone la suya.

import { notificar } from "./push.js";

// Guías públicas que usan las teles (las únicas direcciones que se aceptan, además de «proveedor|»).
const PUBLICAS = [
  "https://raw.githubusercontent.com/",
  "https://cdn.jsdelivr.net/gh/",
  "https://epgshare01.online/",
];

const linea = (v, max) => String(v ?? "").replace(/[\u0000-\u001f]/g, " ").trim().slice(0, max);

/** «+20 min», «−1 h 15 min» o «la misma hora». */
export function corrimiento(min) {
  if (!min) return "";
  const a = Math.abs(min);
  const t = [a >= 60 ? `${Math.floor(a / 60)} h` : "", a % 60 ? `${a % 60} min` : ""].filter(Boolean).join(" ");
  return (min > 0 ? "+" : "−") + t;
}

/** La señal tal como se puede guardar, o null si no se acepta (por ejemplo, con usuario y contraseña). */
export function altValida(alt) {
  const a = linea(alt, 400);
  if (!a) return "";
  if (!a.includes("|")) return null;
  if (/^proveedor\|[^|]+$/.test(a)) return a;
  const url = a.slice(0, a.lastIndexOf("|"));
  if (!PUBLICAS.some((p) => url.startsWith(p))) return null;
  if (/[?&](user(name)?|pass(word)?|token|key|auth)=/i.test(url)) return null;
  return a;
}

/** /api/guias…: con la sesión de la tele. */
export async function guiasTele(req, env, url, u, now, { json, err, body }) {
  const p = url.pathname;
  const m = req.method;
  if (p === "/api/guias" && m === "GET") {
    const desde = Number(url.searchParams.get("desde")) || 0;
    const r = await env.DB.prepare("SELECT clave, alt, guia, correr, quien, cambiada FROM guias_corregidas WHERE cambiada > ? ORDER BY cambiada").bind(desde).all();
    return json({ guias: r.results, ahora: now });
  }
  if (p === "/api/guias" && m === "POST") {
    const b = await body(req);
    const clave = linea(b.clave, 120);
    if (!clave) return err("Falta el canal.");
    const alt = altValida(b.alt);
    if (alt === null) return err("Esa guía no se puede compartir.");
    let correr = Math.round(Number(b.correr) || 0);
    correr = Math.max(-180, Math.min(180, Math.round(correr / 5) * 5));
    const canal = linea(b.canal, 60) || clave;
    const guia = alt ? linea(b.guia, 80) : "Automática";
    const num = Math.max(0, Math.min(99999, Number(b.num) | 0));
    const tele = await env.DB.prepare("SELECT nombre FROM teles WHERE id = ?").bind(u.tele_id).first();
    const quien = [String(u.nombre || "").split(" ")[0], tele?.nombre].filter(Boolean).join(" · ").slice(0, 60);
    const antes = await env.DB.prepare("SELECT alt, correr FROM guias_corregidas WHERE clave = ?").bind(clave).first();
    if (antes && antes.alt === alt && antes.correr === correr) return json({ ok: true, igual: true });
    if (!antes && !alt && !correr) return json({ ok: true, igual: true });
    await env.DB.prepare(
      "INSERT INTO guias_corregidas (clave, alt, guia, correr, canal, num, quien, cambiada) VALUES (?, ?, ?, ?, ?, ?, ?, ?) " +
        "ON CONFLICT(clave) DO UPDATE SET alt = excluded.alt, guia = excluded.guia, correr = excluded.correr, canal = excluded.canal, num = excluded.num, quien = excluded.quien, cambiada = excluded.cambiada",
    ).bind(clave, alt, guia, correr, canal, num, quien, now).run();
    const quienCorto = quien.split(" · ")[0] || "Alguien";
    await notificar(env, alt || correr
      ? { titulo: `Se corrigió la guía de ${canal}`, texto: `${quienCorto} eligió «${guia || "Automática"}»${correr ? `, ${corrimiento(correr)}` : ""}. Ya se ve así en todas las teles.`, ruta: "#/guias", tipo: `guias:${clave}` }
      : { titulo: `La guía de ${canal} volvió a automática`, texto: `${quienCorto} la regresó a automática en todas las teles.`, ruta: "#/guias", tipo: `guias:${clave}` });
    return json({ ok: true });
  }
  return null;
}

/** /admin/api/guias…: la lista del portal y «Quitar» (la deja automática en todas las teles). */
export async function guiasAdmin(req, env, url, now, { json, err }) {
  const p = url.pathname;
  const m = req.method;
  if (p === "/admin/api/guias" && m === "GET") {
    const r = await env.DB.prepare("SELECT clave, guia, correr, canal, num, quien, cambiada FROM guias_corregidas WHERE alt <> '' OR correr <> 0 ORDER BY cambiada DESC").all();
    return json({ guias: r.results });
  }
  const mm = p.match(/^\/admin\/api\/guias\/(.+)$/);
  if (mm && m === "DELETE") {
    const clave = decodeURIComponent(mm[1]).slice(0, 120);
    const r = await env.DB.prepare("UPDATE guias_corregidas SET alt = '', guia = 'Automática', correr = 0, quien = 'Fito · portal', cambiada = ? WHERE clave = ?").bind(now, clave).run();
    if (!r.meta?.changes) return err("Esa guía ya no está.", 404);
    return json({ ok: true });
  }
  return null;
}
