// Canales: el catálogo que arma la lista de FitoTV (Worker fitotv-playlist).
// Todo pasa por la sesión del portal (index.js revisa la sesión y la cabecera x-fitotv antes de llegar aquí).
import { SQL_TODOS, SQL_ACTIVOS, armarM3U } from "../../playlist/src/m3u.js";

const ORIGENES = ["publica", "permiso", "licencia", "otro", ""];
const SENAL_MS = 8_000;          // espera máxima por pedido al probar una señal
const POR_PRUEBA = 6;            // canales por pedido de "Probar" (el plan gratis permite 50 pedidos por vez)
const LOTE = 100;                // canales por pedido al importar
const LISTA_MAX = 3_000_000;     // tamaño máximo de un M3U para importar
const LOGO_MAX = 600_000;        // tamaño máximo de un logo subido (el portal lo achica antes a 512 px)

// ---------------------------------------------------------------- validar

export const linea = (s, max) => String(s ?? "").replace(/[\u0000-\u001f\u007f]+/g, " ").trim().slice(0, max);

/** Solo direcciones http(s) normales, sin espacios. */
export function direccion(s) {
  const t = String(s ?? "").trim();
  if (!t || t.length > 2000 || /\s/.test(t) || !/^https?:\/\/[^/]/i.test(t)) return null;
  try { new URL(t); return t; } catch { return null; }
}

/** Revisa y limpia lo que llega del portal. [parcial]: solo los campos que vienen. */
async function validar(env, b, parcial = false) {
  const c = {};
  const tiene = (k) => !parcial || b[k] !== undefined;
  if (tiene("nombre")) {
    c.nombre = linea(b.nombre, 120);
    if (!c.nombre) return { error: "Escribe el nombre del canal." };
  }
  if (tiene("url")) {
    c.url = direccion(b.url);
    if (!c.url) return { error: "La señal debe ser una dirección que empiece con http:// o https://." };
  }
  if (tiene("logo")) {
    c.logo = b.logo ? direccion(b.logo) : "";
    if (c.logo === null) return { error: "El logo debe ser una dirección que empiece con http:// o https://." };
  }
  if (tiene("tvg_id")) c.tvg_id = linea(b.tvg_id, 120).replace(/["\s]/g, "");
  if (tiene("pais")) {
    c.pais = linea(b.pais, 10).toUpperCase();
    if (c.pais && !/^[A-Z]{2}$/.test(c.pais)) return { error: "El país va con dos letras, como MX." };
  }
  if (tiene("categoria_id")) {
    c.categoria_id = b.categoria_id ? String(b.categoria_id) : null;
    if (c.categoria_id && !(await env.DB.prepare("SELECT 1 FROM categorias WHERE id = ?").bind(c.categoria_id).first())) return { error: "Esa categoría ya no existe." };
  }
  if (tiene("activo")) c.activo = b.activo === false || b.activo === 0 ? 0 : 1;
  if (tiene("origen")) {
    c.origen = String(b.origen ?? "");
    if (!ORIGENES.includes(c.origen)) return { error: "Origen no válido." };
  }
  if (tiene("origen_nota")) c.origen_nota = linea(b.origen_nota, 500);
  return { c };
}

// ---------------------------------------------------------------- probar una señal (sin SSRF)

const PRIVADAS = [
  /^localhost$/i, /\.localhost$/i, /\.local$/i, /\.internal$/i, /\.lan$/i, /^metadata/i,
  /^0\./, /^10\./, /^127\./, /^169\.254\./, /^192\.168\./, /^172\.(1[6-9]|2\d|3[01])\./, /^100\.(6[4-9]|[7-9]\d|1[01]\d|12[0-7])\./,
  /^\[/, // direcciones IPv6 escritas a mano
];

/**
 * Cloudflare no deja que un Worker abra direcciones IP (http://1.2.3.4/…) y no respeta puertos propios
 * (http://ejemplo.com:8080/…). Esas no se pueden revisar desde aquí: las teles sí las abren directo.
 */
export function porFuera(u) {
  try {
    const x = new URL(u);
    if (x.hostname === "localhost") return false; // solo pruebas en la compu
    return /^\d{1,3}(\.\d{1,3}){3}$/.test(x.hostname) || x.hostname.startsWith("[") || x.port !== "";
  } catch { return false; }
}
const POR_FUERA = "Cloudflare no deja probar señales con IP o con puerto propio; las teles la abren directo.";

/** Solo servidores públicos: nada de la red de la casa ni de Cloudflare por dentro. */
export function urlPublica(u) {
  let x;
  try { x = new URL(u); } catch { return null; }
  if (x.protocol !== "http:" && x.protocol !== "https:") return null;
  const h = x.hostname;
  if (!h || PRIVADAS.some((r) => r.test(h)) || /^\d+$/.test(h) || /^0x/i.test(h)) return null;
  return x;
}

/**
 * Un pedido con tiempo límite, siguiendo hasta 2 redirecciones (cada una revisada). Lee máximo [max] bytes.
 * [cupo] cuenta los pedidos de un canal: el plan gratis de Cloudflare permite 50 por vez.
 */
async function pedir(u, max, extra = {}, cupo = { n: 5 }) {
  let actual = u;
  for (let salto = 0; salto < 3; salto++) {
    if (cupo.n-- <= 0) return { error: "Demasiados pasos para llegar al video" };
    const x = urlPublica(actual);
    if (!x) return { error: "Dirección no permitida" };
    const ctl = new AbortController();
    const t = setTimeout(() => ctl.abort(), SENAL_MS);
    try {
      const res = await fetch(x.toString(), {
        redirect: "manual", signal: ctl.signal,
        headers: { "user-agent": "FitoTV/1.0 (Linux; Android TV)", ...extra },
      });
      if ([301, 302, 303, 307, 308].includes(res.status)) {
        const loc = res.headers.get("location");
        res.body?.cancel();
        if (!loc) return { error: "Redirección sin destino" };
        actual = new URL(loc, x).toString();
        continue;
      }
      let bytes = new Uint8Array(0);
      if (res.body) {
        const r = res.body.getReader();
        const partes = [];
        let n = 0;
        while (n < max) {
          const { done, value } = await r.read();
          if (done) break;
          partes.push(value);
          n += value.length;
        }
        r.cancel().catch(() => {});
        bytes = new Uint8Array(n);
        let o = 0;
        for (const p of partes) { bytes.set(p.subarray(0, Math.min(p.length, n - o)), o); o += p.length; if (o >= n) break; }
      }
      return { res, bytes, url: actual };
    } catch (e) {
      return { error: e.name === "AbortError" ? `No respondió en ${SENAL_MS / 1000} s` : "No se pudo conectar" };
    } finally {
      clearTimeout(t);
    }
  }
  return { error: "Demasiadas redirecciones" };
}

const texto = (b) => new TextDecoder().decode(b);
export const senalDe = (r) => (r.ok === null ? "sin_revisar" : r.ok ? "ok" : "falla");

/**
 * 401/403: el servidor de la señal no deja entrar a Cloudflare. Muchos solo aceptan ciertas conexiones
 * (la casa donde se sacó el link, o solo México), así que desde aquí no se sabe si sirve: no es una falla.
 */
const NEGADO = (status) => `El portal no pudo revisarlo porque este servidor no lo deja entrar (${status}), aunque en las teles sí puede verse. Si se ve en tu tele o en VLC, está bien; si no se ve en ningún lado, el link ya no sirve.`;

/** Qué pasó cuando el servidor contestó con un error. */
function contesto(quien, status) {
  if (status === 401 || status === 403) return { ok: null, detalle: NEGADO(status) };
  return { ok: false, detalle: `${quien} contestó ${status}` };
}

/** ¿Se ve? Pide la señal y, si es HLS, también un pedazo de video. Máximo 4 pedidos por canal. */
export async function probarSenal(url) {
  if (!urlPublica(url)) return { ok: false, detalle: "Dirección no permitida" };
  if (porFuera(url)) return { ok: null, detalle: POR_FUERA };
  const t0 = Date.now();
  const cupo = { n: 5 };
  const seg = () => ((Date.now() - t0) / 1000).toFixed(1);
  let r = await pedir(url, 256 * 1024, {}, cupo);
  if (r.error) return { ok: false, detalle: r.error };
  if (r.res.status >= 400) return contesto("El servidor", r.res.status);
  let cuerpo = texto(r.bytes.subarray(0, 4096)).trimStart();
  const tipo = (r.res.headers.get("content-type") || "").toLowerCase();
  if (cuerpo.startsWith("#EXTM3U")) {
    let lista = texto(r.bytes);
    let base = r.url;
    // Lista maestra: se baja la primera calidad.
    if (lista.includes("#EXT-X-STREAM-INF")) {
      const ls = lista.split(/\r?\n/);
      const i = ls.findIndex((l) => l.startsWith("#EXT-X-STREAM-INF"));
      const v = ls.slice(i + 1).find((l) => l.trim() && !l.startsWith("#"));
      if (!v) return { ok: false, detalle: "La lista HLS no trae calidades" };
      r = await pedir(new URL(v.trim(), base).toString(), 256 * 1024, {}, cupo);
      if (r.error) return { ok: false, detalle: "La calidad del video: " + r.error.toLowerCase() };
      if (r.res.status >= 400) return contesto("La calidad del video", r.res.status);
      lista = texto(r.bytes);
      base = r.url;
    }
    if (lista.includes("METHOD=SAMPLE-AES")) return { ok: false, detalle: "Tiene protección (DRM): no se puede ver aquí" };
    const pedazos = lista.split(/\r?\n/).filter((l) => l.trim() && !l.startsWith("#"));
    if (!pedazos.length) return { ok: false, detalle: "La señal está apagada (HLS sin video)" };
    const p = lista.includes("#EXT-X-ENDLIST") ? pedazos[0] : pedazos[Math.max(0, pedazos.length - 3)];
    r = await pedir(new URL(p.trim(), base).toString(), 32 * 1024, { range: "bytes=0-32767" }, cupo);
    if (r.error) return { ok: false, detalle: "El video: " + r.error.toLowerCase() };
    if (r.res.status >= 400) return contesto("El video", r.res.status);
    if (!r.bytes.length) return { ok: false, detalle: "El video llegó vacío" };
    return { ok: true, detalle: `Respondió en ${seg()} s con video HLS` };
  }
  if (cuerpo.startsWith("<MPD") || cuerpo.includes("<MPD")) {
    if (cuerpo.includes("ContentProtection")) return { ok: false, detalle: "Tiene protección (DRM): no se puede ver aquí" };
    return { ok: true, detalle: `Respondió en ${seg()} s con video DASH` };
  }
  if (/^<!doctype|^<html/i.test(cuerpo)) return { ok: false, detalle: "Es una página web, no una señal de video" };
  if (r.bytes[0] === 0x47 || tipo.startsWith("video/") || tipo.includes("mp2t") || tipo.includes("octet-stream")) return { ok: true, detalle: `Respondió en ${seg()} s con video` };
  if (!r.bytes.length) return { ok: false, detalle: "Respondió vacío" };
  return { ok: true, detalle: `Respondió en ${seg()} s (${tipo || "sin tipo"})` };
}

// ---------------------------------------------------------------- la lista y su llave

/** Dirección de la lista: la del Worker fitotv-playlist en la misma cuenta. */
function listaBase(env, url) {
  if (env.PLAYLIST_URL) return env.PLAYLIST_URL;
  const h = url.hostname;
  if (h.startsWith("fitotv-portal.")) return `https://${h.replace(/^fitotv-portal\./, "fitotv-playlist.")}/playlist.m3u`;
  return `${url.protocol}//${url.hostname}:8788/playlist.m3u`;
}

/** Dónde sirve los logos subidos el Worker de la lista. */
const logosBase = (env, url) => listaBase(env, url).replace(/\/playlist\.m3u$/, "") + "/logos/";
const esLogoNuestro = (u, env, url) => String(u || "").startsWith(logosBase(env, url));

/** El tipo de imagen por sus primeros bytes (no por lo que diga el navegador). */
export function tipoImagen(b) {
  if (b.length > 8 && b[0] === 0x89 && b[1] === 0x50 && b[2] === 0x4e && b[3] === 0x47) return "image/png";
  if (b.length > 3 && b[0] === 0xff && b[1] === 0xd8 && b[2] === 0xff) return "image/jpeg";
  if (b.length > 12 && String.fromCharCode(...b.subarray(0, 4)) === "RIFF" && String.fromCharCode(...b.subarray(8, 12)) === "WEBP") return "image/webp";
  if (b.length > 6 && String.fromCharCode(...b.subarray(0, 4)) === "GIF8") return "image/gif";
  return null;
}

/** Links de Drive o Dropbox que abren una página: la dirección que da el archivo mismo. */
export function enlaceDirecto(u) {
  let x;
  try { x = new URL(u); } catch { return null; }
  const h = x.hostname;
  if (/(^|\.)(drive|docs)\.google\.com$/.test(h)) {
    const id = x.pathname.match(/\/d\/([\w-]{10,})/)?.[1] || x.searchParams.get("id");
    if (id && /^[\w-]{10,}$/.test(id)) return { url: `https://drive.google.com/uc?export=download&id=${id}`, servicio: "Google Drive" };
    return { url: null, servicio: "Google Drive" };
  }
  if (/(^|\.)dropbox\.com$/.test(h)) {
    x.searchParams.delete("dl");
    x.searchParams.set("raw", "1");
    return { url: x.toString(), servicio: "Dropbox" };
  }
  return null;
}

const esNuestra = (u) => {
  try { const h = new URL(u).hostname; return h.startsWith("fitotv-playlist.") || h === "localhost" && u.includes("/playlist.m3u"); } catch { return false; }
};

/**
 * La lista «Canales» que reciben las teles: una fila de listas con propia = 1 que apunta a la lista de estos canales.
 * Si ya habías dado de alta ese link a mano, se usa esa misma fila (pasa a llamarse «Canales»: no se duplica y se
 * quedan sus usuarios y su marca de Roku); si no, se crea apagada para que nadie la vea de golpe.
 */
export async function asegurarListaCanales(env, url, now) {
  if (await env.DB.prepare("SELECT id FROM listas WHERE propia = 1").first()) return;
  const aj = await leerAjustes(env);
  const base = listaBase(env, url);
  const protegida = !!(aj.playlist_llave && aj.playlist_protegida_desde);
  const sinQuery = (u) => String(u || "").split("?")[0].replace(/\/+$/, "");
  const nuestras = (await env.DB.prepare("SELECT id, url FROM listas ORDER BY orden, creada").all()).results
    .filter((l) => esNuestra(l.url) || sinQuery(l.url) === sinQuery(base));
  if (nuestras.length) {
    await env.DB.prepare("UPDATE listas SET propia = 1, nombre = 'Canales' WHERE id = ?").bind(nuestras[0].id).run();
    return;
  }
  const orden = (await env.DB.prepare("SELECT COALESCE(MIN(orden), 0) - 1 AS o FROM listas").first()).o;
  await env.DB.prepare("INSERT INTO listas (id, nombre, url, publicada, orden, creada, roku, propia) VALUES (?, 'Canales', ?, 0, ?, ?, 0, 1)")
    .bind(crypto.randomUUID(), protegida ? conLlave(base, aj.playlist_llave) : base, orden, now).run();
}

function conLlave(u, llave) {
  const x = new URL(u);
  x.searchParams.delete("k");
  if (llave) x.searchParams.set("k", llave);
  return x.toString();
}

async function leerAjustes(env) {
  const r = await env.DB.prepare("SELECT clave, valor FROM ajustes").all();
  return Object.fromEntries(r.results.map((x) => [x.clave, x.valor]));
}

function llaveNueva() {
  const a = crypto.getRandomValues(new Uint8Array(18));
  return btoa(String.fromCharCode(...a)).replace(/[+/=]/g, (c) => ({ "+": "x", "/": "y", "=": "" }[c]));
}

// ---------------------------------------------------------------- consultas

async function categoriasCon(env) {
  return (await env.DB.prepare(`SELECT cat.id, cat.nombre, cat.orden, COUNT(c.id) AS canales
    FROM categorias cat LEFT JOIN canales c ON c.categoria_id = cat.id GROUP BY cat.id ORDER BY cat.orden, cat.nombre`).all()).results;
}

/** Todos los canales en el orden en que salen en la lista (los inactivos en su lugar). */
async function todos(env) {
  return (await env.DB.prepare(`SELECT c.*, cat.nombre AS categoria,
      lg.nombre AS logo_nombre, lg.ancho AS logo_ancho, lg.alto AS logo_alto, length(lg.datos) AS logo_peso
    FROM canales c LEFT JOIN categorias cat ON cat.id = c.categoria_id LEFT JOIN logos lg ON lg.canal_id = c.id
    ORDER BY CASE WHEN cat.orden IS NULL THEN 1 ELSE 0 END, cat.orden, c.orden, c.creado`).all()).results;
}

/** Pone el orden 1, 2, 3… según [ids] (los que no vienen van después, en su orden de antes). */
async function reordenar(env, ids) {
  const lista = await todos(env);
  const pos = new Map(ids.map((id, i) => [id, i]));
  const nuevos = lista.map((c, i) => ({ id: c.id, k: pos.has(c.id) ? pos.get(c.id) : ids.length + i }));
  nuevos.sort((a, b) => a.k - b.k);
  const pares = JSON.stringify(nuevos.map((c, i) => [c.id, i + 1]));
  await env.DB.prepare(`UPDATE canales SET orden = (SELECT json_extract(value, '$[1]') FROM json_each(?1) WHERE json_extract(value, '$[0]') = canales.id)
    WHERE id IN (SELECT json_extract(value, '$[0]') FROM json_each(?1))`).bind(pares).run();
}

// ---------------------------------------------------------------- rutas

export async function canalesApi(req, env, url, now, h) {
  const { json, err, body, demasiados, pedirLista } = h;
  const p = url.pathname;
  const m = req.method;
  let mm;

  if (p === "/admin/api/canales" && m === "GET") {
    await asegurarListaCanales(env, url, now);
    const canales = await todos(env);
    const categorias = await categoriasCon(env);
    const aj = await leerAjustes(env);
    const base = listaBase(env, url);
    const protegida = !!(aj.playlist_llave && aj.playlist_protegida_desde);
    return json({
      canales: canales.map((c, i) => ({ ...c, lugar: i + 1, activo: !!c.activo })),
      categorias,
      lista: { url: protegida ? conLlave(base, aj.playlist_llave) : base, base, protegida, desde: Number(aj.playlist_protegida_desde) || null },
    });
  }

  if (p === "/admin/api/canales" && m === "POST") {
    const v = await validar(env, await body(req));
    if (v.error) return err(v.error);
    const c = v.c;
    const id = crypto.randomUUID();
    const orden = (await env.DB.prepare("SELECT COALESCE(MAX(orden), 0) + 1 AS o FROM canales").first()).o;
    await env.DB.prepare(`INSERT INTO canales (id, nombre, url, logo, categoria_id, tvg_id, pais, orden, activo, origen, origen_nota, creado, cambiado)
      VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`)
      .bind(id, c.nombre, c.url, c.logo, c.categoria_id, c.tvg_id, c.pais, orden, c.activo, c.origen, c.origen_nota, now, now).run();
    return json({ id });
  }

  if (p === "/admin/api/canales/orden" && m === "POST") {
    const b = await body(req);
    const ids = Array.isArray(b.ids) ? b.ids.map(String).slice(0, 5000) : [];
    if (!ids.length) return err("Falta el orden.");
    await reordenar(env, ids);
    return json({ ok: true });
  }

  if (p === "/admin/api/canales/probar" && m === "POST") {
    const b = await body(req);
    const ids = Array.isArray(b.ids) ? b.ids.map(String).slice(0, POR_PRUEBA) : [];
    if (!ids.length) return err("¿Qué canales pruebo?");
    if (await demasiados(env, "probar-senal", 300)) return err("Ya probaste muchas señales seguidas. Espera unos minutos.", 429);
    const filas = (await env.DB.prepare("SELECT id, url FROM canales WHERE id IN (SELECT value FROM json_each(?))").bind(JSON.stringify(ids)).all()).results;
    const out = [];
    // De 3 en 3: los Workers gratis abren pocas conexiones a la vez.
    for (let i = 0; i < filas.length; i += 3) {
      const res = await Promise.all(filas.slice(i, i + 3).map(async (f) => ({ id: f.id, ...(await probarSenal(f.url)) })));
      out.push(...res);
    }
    const t = Date.now();
    await env.DB.batch(out.map((r) => env.DB.prepare("UPDATE canales SET senal = ?, senal_detalle = ?, revisado = ? WHERE id = ?").bind(senalDe(r), r.detalle, r.ok === null ? null : t, r.id)));
    return json({ resultados: out.map((r) => ({ ...r, revisado: t })) });
  }

  if (p === "/admin/api/canales/probar-url" && m === "POST") {
    // Probar una dirección desde la pantalla de editar (aunque todavía no se guarde).
    const b = await body(req);
    const u = direccion(b.url);
    if (!u) return err("La señal debe ser una dirección que empiece con http:// o https://.");
    if (await demasiados(env, "probar-senal", 300)) return err("Ya probaste muchas señales seguidas. Espera unos minutos.", 429);
    const r = await probarSenal(u);
    const t = Date.now();
    if (b.id) await env.DB.prepare("UPDATE canales SET senal = ?, senal_detalle = ?, revisado = ? WHERE id = ? AND url = ?").bind(senalDe(r), r.detalle, r.ok === null ? null : t, String(b.id), u).run();
    return json({ ...r, revisado: t });
  }

  if (p === "/admin/api/canales/leer" && m === "POST") {
    // Baja un M3U para la vista previa de "Importar". El navegador lo lee y muestra qué trae.
    const b = await body(req);
    const u = direccion(b.url);
    if (!u) return err("Pon un link que empiece con http:// o https://.");
    let res;
    if (esNuestra(u)) res = await pedirLista(env, u);
    else if (porFuera(u)) return err("Cloudflare no deja abrir links con IP o con puerto propio. Descarga la lista y usa «Subir archivo .m3u».");
    else {
      const x = urlPublica(u);
      if (!x) return err("Ese link no está permitido.");
      const ctl = new AbortController();
      const t = setTimeout(() => ctl.abort(), 20_000);
      try { res = await fetch(x.toString(), { signal: ctl.signal, headers: { "user-agent": "FitoTV/1.0 (Linux; Android TV)" } }); }
      catch { return err("La lista no respondió."); }
      finally { clearTimeout(t); }
    }
    if (!res.ok) return err(`La lista contestó ${res.status}.`);
    const largo = Number(res.headers.get("content-length") || 0);
    if (largo > LISTA_MAX) return err("La lista es demasiado grande para importarla aquí.");
    const txt = await res.text();
    if (txt.length > LISTA_MAX) return err("La lista es demasiado grande para importarla aquí.");
    if (!txt.includes("#EXTINF")) return err("Eso no parece una lista M3U.");
    return json({ texto: txt });
  }

  if (p === "/admin/api/canales/lote" && m === "POST") {
    const b = await body(req);
    const lote = Array.isArray(b.canales) ? b.canales.slice(0, LOTE) : [];
    if (!lote.length) return err("No hay canales para importar.");
    let orden = (await env.DB.prepare("SELECT COALESCE(MAX(orden), 0) AS o FROM canales").first()).o;
    const cats = new Set((await env.DB.prepare("SELECT id FROM categorias").all()).results.map((r) => r.id));
    const st = [];
    let saltados = 0;
    for (const x of lote) {
      const v = await validar(env, { ...x, categoria_id: null, origen: b.origen ?? "", origen_nota: b.origen_nota ?? "" });
      if (v.error) { saltados++; continue; }
      const c = v.c;
      c.categoria_id = x.categoria_id && cats.has(String(x.categoria_id)) ? String(x.categoria_id) : null;
      st.push(env.DB.prepare(`INSERT INTO canales (id, nombre, url, logo, categoria_id, tvg_id, pais, orden, activo, origen, origen_nota, creado, cambiado)
        VALUES (?, ?, ?, ?, ?, ?, ?, ?, 1, ?, ?, ?, ?)`)
        .bind(crypto.randomUUID(), c.nombre, c.url, c.logo, c.categoria_id, c.tvg_id, c.pais, ++orden, c.origen, c.origen_nota, now, now));
    }
    if (st.length) await env.DB.batch(st);
    return json({ creados: st.length, saltados });
  }

  if (p === "/admin/api/canales/exportar" && m === "GET") {
    const filas = (await env.DB.prepare(url.searchParams.get("todos") ? SQL_TODOS : SQL_ACTIVOS).all()).results;
    return new Response(armarM3U(filas), {
      headers: { "content-type": "audio/x-mpegurl; charset=utf-8", "content-disposition": 'attachment; filename="fitotv-canales.m3u"', "cache-control": "no-store" },
    });
  }

  if (p === "/admin/api/canales/llave" && m === "POST") {
    // Proteger la lista: solo se puede bajar con la llave. Las listas del portal que apuntan a ella se actualizan solas
    // y las teles reciben la dirección nueva en su siguiente revisión de la cuenta.
    const b = await body(req);
    const accion = String(b.accion || "");
    if (!["proteger", "cambiar", "quitar"].includes(accion)) return err("Acción no válida.");
    let llave = "";
    if (accion === "quitar") {
      await env.DB.batch([
        env.DB.prepare("DELETE FROM ajustes WHERE clave IN ('playlist_llave', 'playlist_protegida_desde')"),
      ]);
    } else {
      llave = llaveNueva();
      // Al proteger o cambiar la llave, la dirección anterior sigue sirviendo una hora mientras las teles se ponen al día.
      const desde = String(now);
      await env.DB.batch([
        env.DB.prepare("INSERT OR REPLACE INTO ajustes (clave, valor) VALUES ('playlist_llave', ?)").bind(llave),
        env.DB.prepare("INSERT OR REPLACE INTO ajustes (clave, valor) VALUES ('playlist_protegida_desde', ?)").bind(desde),
      ]);
    }
    const listas = (await env.DB.prepare("SELECT id, url FROM listas").all()).results.filter((l) => esNuestra(l.url));
    if (listas.length) await env.DB.batch(listas.map((l) => env.DB.prepare("UPDATE listas SET url = ? WHERE id = ?").bind(conLlave(l.url, llave), l.id)));
    const base = listaBase(env, url);
    return json({ ok: true, url: llave ? conLlave(base, llave) : base, listas: listas.length });
  }

  mm = p.match(/^\/admin\/api\/canales\/([\w-]+)$/);
  if (mm && m === "PATCH") {
    const b = await body(req);
    const antes = await env.DB.prepare("SELECT * FROM canales WHERE id = ?").bind(mm[1]).first();
    if (!antes) return err("Ese canal ya no existe.", 404);
    const v = await validar(env, b, true);
    if (v.error) return err(v.error);
    const c = v.c;
    const campos = Object.keys(c);
    if (campos.length) {
      // Si cambia la señal, su prueba anterior ya no vale.
      if (c.url && c.url !== antes.url) Object.assign(c, { senal: "sin_revisar", senal_detalle: "", revisado: null, tele_ok: null, tele_falla: null, tele_falla_detalle: null, logo_auto: null, guia_auto: null, guia_fuente: null, guia_como: null, auto_revisado: null });
      // Si ahora usa un link (o ninguno), la imagen que se había subido ya no hace falta.
      if (c.logo !== undefined && !esLogoNuestro(c.logo, env, url)) await env.DB.prepare("DELETE FROM logos WHERE canal_id = ?").bind(antes.id).run();
      const ks = Object.keys(c);
      await env.DB.prepare(`UPDATE canales SET ${ks.map((k) => `${k} = ?`).join(", ")}, cambiado = ? WHERE id = ?`)
        .bind(...ks.map((k) => c[k]), now, antes.id).run();
    }
    if (b.lugar != null) {
      const lista = (await todos(env)).map((x) => x.id).filter((id) => id !== antes.id);
      const n = Math.max(1, Math.min(lista.length + 1, Math.round(Number(b.lugar)) || 1));
      lista.splice(n - 1, 0, antes.id);
      await reordenar(env, lista);
      if (!campos.length) await env.DB.prepare("UPDATE canales SET cambiado = ? WHERE id = ?").bind(now, antes.id).run();
    }
    return json({ ok: true });
  }
  if (mm && m === "DELETE") {
    await env.DB.batch([
      env.DB.prepare("DELETE FROM canales WHERE id = ?").bind(mm[1]),
      env.DB.prepare("DELETE FROM logos WHERE canal_id = ?").bind(mm[1]),
    ]);
    return json({ ok: true });
  }

  // ---- traer una imagen de un link de Drive o Dropbox (el navegador no puede: lo hace el portal)
  if (p === "/admin/api/canales/traer-imagen" && m === "POST") {
    const b = await body(req);
    const d = enlaceDirecto(String(b.url || ""));
    if (!d) return err("Ese link no es de Google Drive ni de Dropbox.");
    if (!d.url) return err("Ese link de Google Drive no es de una imagen (¿es una carpeta?). Abre la imagen en Drive y copia su link con «Compartir».");
    if (await demasiados(env, "traer-imagen", 60)) return err("Demasiados intentos. Espera unos minutos.", 429);
    const r = await pedir(d.url, 10_000_000, {}, { n: 5 });
    const noPublico = `No pude traer la imagen de ese link de ${d.servicio}: revisa que esté compartido como «Cualquier persona con el enlace», o súbela aquí con «Subir imagen».`;
    if (r.error || r.res.status >= 400) return err(noPublico);
    const tipo = tipoImagen(r.bytes);
    if (!tipo) return err(noPublico);
    if (r.bytes.length >= 10_000_000) return err("Esa imagen es demasiado grande (máximo 10 MB).");
    return new Response(r.bytes, { headers: { "content-type": tipo, "cache-control": "no-store", "x-servicio": d.servicio } });
  }

  // ---- logo subido
  mm = p.match(/^\/admin\/api\/canales\/([\w-]+)\/logo$/);
  if (mm && m === "POST") {
    const c = await env.DB.prepare("SELECT id FROM canales WHERE id = ?").bind(mm[1]).first();
    if (!c) return err("Ese canal ya no existe.", 404);
    if (Number(req.headers.get("content-length") || 0) > LOGO_MAX) return err("La imagen es muy pesada (máximo 600 KB).", 413);
    const bytes = new Uint8Array(await req.arrayBuffer());
    if (bytes.length > LOGO_MAX) return err("La imagen es muy pesada (máximo 600 KB).", 413);
    const tipo = tipoImagen(bytes);
    if (!tipo) return err("Eso no es una imagen PNG, JPG, WebP o GIF.");
    const ancho = Math.max(0, Math.min(8000, Math.round(Number(req.headers.get("x-ancho")) || 0))) || null;
    const alto = Math.max(0, Math.min(8000, Math.round(Number(req.headers.get("x-alto")) || 0))) || null;
    let nombre = "";
    try { nombre = linea(decodeURIComponent(req.headers.get("x-nombre") || ""), 120); } catch {}
    const logo = `${logosBase(env, url)}${c.id}?v=${now}`;
    await env.DB.batch([
      env.DB.prepare("INSERT OR REPLACE INTO logos (canal_id, tipo, datos, ancho, alto, nombre, cambiado) VALUES (?, ?, ?, ?, ?, ?, ?)").bind(c.id, tipo, bytes, ancho, alto, nombre, now),
      env.DB.prepare("UPDATE canales SET logo = ?, cambiado = ? WHERE id = ?").bind(logo, now, c.id),
    ]);
    return json({ logo, tipo, peso: bytes.length });
  }
  if (mm && m === "DELETE") {
    await env.DB.batch([
      env.DB.prepare("DELETE FROM logos WHERE canal_id = ?").bind(mm[1]),
      env.DB.prepare("UPDATE canales SET logo = '', cambiado = ? WHERE id = ? AND logo LIKE ?").bind(now, mm[1], logosBase(env, url) + "%"),
    ]);
    return json({ ok: true });
  }

  // ---- categorías
  if (p === "/admin/api/categorias" && m === "POST") {
    const b = await body(req);
    const nombre = linea(b.nombre, 60);
    if (!nombre) return err("Escribe el nombre de la categoría.");
    if (await env.DB.prepare("SELECT 1 FROM categorias WHERE nombre = ? COLLATE NOCASE").bind(nombre).first()) return err("Ya hay una categoría con ese nombre.", 409);
    const id = crypto.randomUUID();
    const orden = (await env.DB.prepare("SELECT COALESCE(MAX(orden), 0) + 1 AS o FROM categorias").first()).o;
    await env.DB.prepare("INSERT INTO categorias (id, nombre, orden, creada) VALUES (?, ?, ?, ?)").bind(id, nombre, orden, now).run();
    return json({ id });
  }
  if (p === "/admin/api/categorias/orden" && m === "POST") {
    const b = await body(req);
    const ids = Array.isArray(b.ids) ? b.ids.map(String).slice(0, 500) : [];
    if (!ids.length) return err("Falta el orden.");
    await env.DB.prepare(`UPDATE categorias SET orden = (SELECT key + 1 FROM json_each(?1) WHERE value = categorias.id)
      WHERE id IN (SELECT value FROM json_each(?1))`).bind(JSON.stringify(ids)).run();
    return json({ ok: true });
  }
  mm = p.match(/^\/admin\/api\/categorias\/([\w-]+)$/);
  if (mm && m === "PATCH") {
    const b = await body(req);
    const nombre = linea(b.nombre, 60);
    if (!nombre) return err("Escribe el nombre de la categoría.");
    if (await env.DB.prepare("SELECT 1 FROM categorias WHERE nombre = ? COLLATE NOCASE AND id != ?").bind(nombre, mm[1]).first()) return err("Ya hay una categoría con ese nombre.", 409);
    await env.DB.prepare("UPDATE categorias SET nombre = ? WHERE id = ?").bind(nombre, mm[1]).run();
    return json({ ok: true });
  }
  if (mm && m === "DELETE") {
    const n = (await env.DB.prepare("SELECT COUNT(*) AS n FROM canales WHERE categoria_id = ?").bind(mm[1]).first()).n;
    if (n) return err(`Tiene ${n} ${n === 1 ? "canal" : "canales"}: muévelos a otra categoría primero.`, 409);
    await env.DB.prepare("DELETE FROM categorias WHERE id = ?").bind(mm[1]).run();
    return json({ ok: true });
  }

  return null;
}
