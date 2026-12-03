// Eventos que Fito agrega a mano: salen en Inicio de las teles, en la fila «En vivo y más tarde» (casilla ①)
// y/o en grande en Novedades (casilla ②), cada lugar con su propia imagen. Los que la app encuentra sola en
// la guía no pasan por aquí; si Fito agrega uno que la guía ya trae, la tele se queda con el de Fito.
import { linea, tipoImagen, direccion } from "./canales.js";

const IMG_MAX = 1_000_000;           // el portal achica la imagen antes de subirla
const HORA = 3_600_000;
const DIA = 24 * HORA;
export const TIPOS_EVENTO = ["Partido", "Pelea", "Carrera", "Concierto", "Premiación", "Evento especial"];
const LUGARES = { fila: "imagen_fila", novedades: "imagen_novedades" };

/** Canales que se ofrecen al escribir: los de tus listas, los que se han visto en las teles y los más conocidos. */
const CONOCIDOS = ["Las Estrellas", "Canal 5", "Azteca 7", "Azteca Uno", "Imagen TV", "Canal 22", "Canal Once", "ADN 40", "Multimedios",
  "TUDN", "ESPN", "ESPN 2", "ESPN 3", "Fox Sports", "Fox Sports 2", "Fox Sports 3", "TNT Sports", "Sky Sports", "Claro Sports", "Afizzionados", "DAZN"];

const imgBase = (url) => `${url.origin}/img/`;

function datosEvento(b, now, parcial, base) {
  const out = {};
  if (!parcial || b.titulo !== undefined) {
    out.titulo = linea(b.titulo, 80);
    if (!out.titulo) return { error: "Escribe el nombre del evento." };
  }
  if (!parcial || b.canal !== undefined) {
    out.canal = linea(b.canal, 80);
    if (!out.canal) return { error: "Escribe en qué canal pasa." };
  }
  if (!parcial || b.tipo !== undefined) out.tipo = TIPOS_EVENTO.includes(b.tipo) ? b.tipo : "Evento especial";
  for (const k of ["inicio", "fin"]) {
    if (!parcial || b[k] !== undefined) {
      const n = Math.round(Number(b[k]));
      if (!Number.isFinite(n) || n < now - 30 * DIA || n > now + 365 * DIA) return { error: k === "inicio" ? "Revisa a qué hora empieza." : "Revisa a qué hora termina." };
      out[k] = n;
    }
  }
  // Imagen por link (la subida va aparte): vacío la quita; la que ya está subida aquí se queda igual.
  for (const k of ["imagen_fila", "imagen_novedades"]) {
    if (b[k] === undefined) continue;
    const v = String(b[k] ?? "").trim();
    if (v.startsWith(base)) continue;
    if (v && !direccion(v)) return { error: "Ese link de imagen no sirve. Usa uno que empiece con https:// o súbela." };
    out[k] = v;
  }
  if (b.en_fila !== undefined) out.en_fila = b.en_fila ? 1 : 0;
  if (b.en_novedades !== undefined) out.en_novedades = b.en_novedades ? 1 : 0;
  return { out };
}

function revisarHoras(e) {
  if (e.fin <= e.inicio) return "La hora en que termina tiene que ser después de la de inicio.";
  if (e.fin - e.inicio > DIA) return "Un evento puede durar máximo 24 horas.";
  if (!e.en_fila && !e.en_novedades) return "Marca al menos un lugar: la fila de Inicio, Novedades o los dos.";
  return null;
}

const comoSale = (r) => ({
  id: r.id, titulo: r.titulo, canal: r.canal, tipo: r.tipo, inicio: r.inicio, fin: r.fin,
  en_fila: !!r.en_fila, en_novedades: !!r.en_novedades, imagen_fila: r.imagen_fila, imagen_novedades: r.imagen_novedades,
});

/** Los que piden las teles: los que no han terminado y empiezan en los próximos 7 días. */
export async function eventosParaTele(env, now = Date.now()) {
  const rows = (await env.DB.prepare("SELECT * FROM eventos WHERE fin > ? AND inicio < ? ORDER BY inicio LIMIT 60").bind(now, now + 7 * DIA).all()).results;
  return rows.map(comoSale);
}

/** ¿Las teles también muestran los eventos que encuentran solas en la guía (con el logo del canal)? Apagado de entrada. */
export async function eventosAutomaticos(env) {
  const r = await env.DB.prepare("SELECT valor FROM ajustes WHERE clave = 'eventos_auto'").first();
  return r?.valor === "1";
}

/** Los que terminaron hace más de 2 días se borran solos, con sus imágenes. */
export async function limpiarEventos(env, now = Date.now()) {
  const viejos = (await env.DB.prepare("SELECT id FROM eventos WHERE fin < ?").bind(now - 2 * DIA).all()).results.map((r) => r.id);
  if (!viejos.length) return;
  const lista = JSON.stringify(viejos);
  await env.DB.batch([
    env.DB.prepare("DELETE FROM imagenes WHERE dueno IN (SELECT value FROM json_each(?))").bind(lista),
    env.DB.prepare("DELETE FROM eventos WHERE id IN (SELECT value FROM json_each(?))").bind(lista),
  ]);
}

export async function eventosApi(req, env, url, now, h) {
  const { json, err, body } = h;
  const p = url.pathname;
  const m = req.method;

  if (p === "/admin/api/eventos" && m === "GET") {
    const eventos = (await env.DB.prepare("SELECT * FROM eventos WHERE fin > ? ORDER BY inicio").bind(now - 2 * DIA).all()).results;
    const info = (await env.DB.prepare("SELECT id, ancho, alto, nombre, length(datos) AS peso FROM imagenes WHERE dueno IN (SELECT id FROM eventos)").all()).results;
    const imgs = Object.fromEntries(info.map((i) => [i.id, { ancho: i.ancho, alto: i.alto, nombre: i.nombre, peso: i.peso }]));
    const propios = (await env.DB.prepare("SELECT DISTINCT nombre FROM canales WHERE nombre != ''").all()).results.map((r) => r.nombre);
    const vistos = (await env.DB.prepare("SELECT DISTINCT viendo FROM teles WHERE viendo != '' AND vista > ?").bind(now - 60 * DIA).all()).results.map((r) => r.viendo);
    const canales = [...new Set([...propios, ...vistos, ...CONOCIDOS].map((s) => linea(s, 80)).filter(Boolean))].sort((a, b) => a.localeCompare(b, "es"));
    return json({
      eventos: eventos.map((r) => ({ ...comoSale(r), img_fila: imgs[`${r.id}:fila`] || null, img_novedades: imgs[`${r.id}:novedades`] || null })),
      canales, tipos: TIPOS_EVENTO, ahora: now, automaticos: await eventosAutomaticos(env),
    });
  }

  if (p === "/admin/api/eventos/automaticos" && m === "PATCH") {
    const b = await body(req);
    await env.DB.prepare("INSERT INTO ajustes (clave, valor) VALUES ('eventos_auto', ?) ON CONFLICT(clave) DO UPDATE SET valor = excluded.valor").bind(b.activo ? "1" : "0").run();
    return json({ ok: true });
  }

  if (p === "/admin/api/eventos" && m === "POST") {
    const b = await body(req);
    const d = datosEvento(b, now, false, imgBase(url));
    if (d.error) return err(d.error);
    const e = { en_fila: 1, en_novedades: 0, ...d.out };
    const malo = revisarHoras(e);
    if (malo) return err(malo);
    const id = crypto.randomUUID();
    await env.DB.prepare(`INSERT INTO eventos (id, titulo, canal, tipo, inicio, fin, en_fila, en_novedades, imagen_fila, imagen_novedades, creado, cambiado)
      VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`).bind(id, e.titulo, e.canal, e.tipo, e.inicio, e.fin, e.en_fila, e.en_novedades, e.imagen_fila || "", e.imagen_novedades || "", now, now).run();
    return json({ id });
  }

  let mm = p.match(/^\/admin\/api\/eventos\/([\w-]{8,64})$/);
  if (mm) {
    const antes = await env.DB.prepare("SELECT * FROM eventos WHERE id = ?").bind(mm[1]).first();
    if (!antes) return err("Ese evento ya no existe.", 404);
    if (m === "PATCH") {
      const d = datosEvento(await body(req), now, true, imgBase(url));
      if (d.error) return err(d.error);
      const e = { ...antes, ...d.out };
      const malo = revisarHoras(e);
      if (malo) return err(malo);
      const sts = [env.DB.prepare(`UPDATE eventos SET titulo = ?, canal = ?, tipo = ?, inicio = ?, fin = ?, en_fila = ?, en_novedades = ?, imagen_fila = ?, imagen_novedades = ?, cambiado = ? WHERE id = ?`)
        .bind(e.titulo, e.canal, e.tipo, e.inicio, e.fin, e.en_fila, e.en_novedades, e.imagen_fila, e.imagen_novedades, now, antes.id)];
      // Si una imagen subida aquí se cambió por un link (o se quitó), se borra la subida.
      for (const [lugar, k] of Object.entries(LUGARES)) {
        if (d.out[k] !== undefined) sts.push(env.DB.prepare("DELETE FROM imagenes WHERE id = ?").bind(`${antes.id}:${lugar}`));
      }
      await env.DB.batch(sts);
      return json({ ok: true });
    }
    if (m === "DELETE") {
      await env.DB.batch([
        env.DB.prepare("DELETE FROM imagenes WHERE dueno = ?").bind(antes.id),
        env.DB.prepare("DELETE FROM eventos WHERE id = ?").bind(antes.id),
      ]);
      return json({ ok: true });
    }
  }

  // ---- la imagen de cada lugar: fila (16:9) o novedades (alargada)
  mm = p.match(/^\/admin\/api\/eventos\/([\w-]{8,64})\/imagen\/(fila|novedades)$/);
  if (mm) {
    const [, id, lugar] = mm;
    const columna = LUGARES[lugar];
    if (!(await env.DB.prepare("SELECT 1 FROM eventos WHERE id = ?").bind(id).first())) return err("Ese evento ya no existe.", 404);
    if (m === "POST") {
      if (Number(req.headers.get("content-length") || 0) > IMG_MAX) return err("La imagen es muy pesada (máximo 1 MB).", 413);
      const bytes = new Uint8Array(await req.arrayBuffer());
      if (bytes.length > IMG_MAX) return err("La imagen es muy pesada (máximo 1 MB).", 413);
      const tipo = tipoImagen(bytes);
      if (!tipo) return err("Eso no es una imagen PNG, JPG, WebP o GIF.");
      const ancho = Math.max(0, Math.min(8000, Math.round(Number(req.headers.get("x-ancho")) || 0))) || null;
      const alto = Math.max(0, Math.min(8000, Math.round(Number(req.headers.get("x-alto")) || 0))) || null;
      let nombre = "";
      try { nombre = linea(decodeURIComponent(req.headers.get("x-nombre") || ""), 120); } catch {}
      const dir = `${imgBase(url)}${id}/${lugar}?v=${now}`;
      await env.DB.batch([
        env.DB.prepare("INSERT OR REPLACE INTO imagenes (id, dueno, rol, tipo, datos, ancho, alto, nombre, cambiado) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)").bind(`${id}:${lugar}`, id, lugar, tipo, bytes, ancho, alto, nombre, now),
        env.DB.prepare(`UPDATE eventos SET ${columna} = ?, cambiado = ? WHERE id = ?`).bind(dir, now, id),
      ]);
      return json({ url: dir, tipo, peso: bytes.length });
    }
    if (m === "DELETE") {
      await env.DB.batch([
        env.DB.prepare("DELETE FROM imagenes WHERE id = ?").bind(`${id}:${lugar}`),
        env.DB.prepare(`UPDATE eventos SET ${columna} = '', cambiado = ? WHERE id = ?`).bind(now, id),
      ]);
      return json({ ok: true });
    }
  }
  return null;
}
