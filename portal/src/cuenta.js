// FitoTV · Mi cuenta: el portal donde tus amigos administran su cuenta solos, en /cuenta.
// - Entran con el mismo usuario y contraseña de su tele (sesión propia en el navegador, aparte de las teles).
// - Ven su vigencia y piden renovar: el pedido te llega a tu WhatsApp como un mensaje suyo (y a tu compu).
// - Cambian su contraseña; si la olvidaron, les llega un código desde el número FitoTV.
// - Sus perfiles (nombre, avatar, infantil), sus teles (nombre, cerrar sesión, conectar una con el código de la tele)
//   y lo que guarda y va viendo cada perfil. Todo se ve igual en sus teles: es la misma cuenta.

import CUENTA from "./cuenta.html";
import { AVATARES, avatarImagen } from "./avatares.js";
import { numeroFitoTV, pedidoDeCuenta, mandarCodigoClave } from "./whatsapp.js";
import { notificar } from "./push.js";
import { fondosTmdb, limpiarTitulo } from "./tmdb.js";

const MIN = 60_000;
const HORA = 60 * MIN;
const DIA = 24 * HORA;
const COOKIE = "fitotv_cuenta";
const SESION = 30 * DIA;
const CODIGO_VENCE = 10 * MIN;
const CATALOGO = "fitotv-catalogo";

/** Los planes, con los mismos nombres que la landing. */
const PLANES = [
  { id: "1m", plan: "Esencial", dur: "1 mes" },
  { id: "3m", plan: "Plus", dur: "3 meses" },
  { id: "6m", plan: "Premium", dur: "6 meses" },
  { id: "9m", plan: "Max", dur: "9 meses" },
  { id: "1a", plan: "Elite", dur: "12 meses" },
].map((p) => ({ ...p, nombre: `${p.plan} de ${p.dur}` }));

/** Los avatares de antes pasan al más parecido, como en la tele (y si no se conoce, la niña). */
const ANTES = { audifonos: "chava", pelo_largo: "mama", gorra: "chavo", chongo: "abuela", coletas: "nina" };
const avatarDe = (k) => (AVATARES.includes(k) ? k : ANTES[k] || AVATARES[0]);

/** «55 •••• 5678». */
function telOculto(t) {
  const d = String(t || "").replace(/\D/g, "");
  if (!d) return "";
  const local = d.length === 12 && d.startsWith("52") ? d.slice(2) : d.length === 13 && d.startsWith("521") ? d.slice(3) : d;
  return local.length === 10 ? `${local.slice(0, 2)} •••• ${local.slice(-4)}` : `•••• ${local.slice(-4)}`;
}

const cookie = (token, edad) => `${COOKIE}=${token}; Path=/cuenta; HttpOnly; Secure; SameSite=Strict; Max-Age=${edad}`;

async function sesionDe(env, req, h, now) {
  const c = req.headers.get("cookie") || "";
  const m = c.match(new RegExp(`(?:^|;\\s*)${COOKIE}=([^;]+)`));
  if (!m) return null;
  const hash = await h.sha256(m[1]);
  const row = await env.DB.prepare(
    "SELECT s.token_hash, s.vista AS sesion_vista, u.* FROM sesiones_cuenta s JOIN usuarios u ON u.id = s.usuario_id WHERE s.token_hash = ?",
  ).bind(hash).first();
  if (!row || row.sesion_vista < now - SESION || row.estado === "baja") return null;
  if (now - row.sesion_vista > HORA) await env.DB.prepare("UPDATE sesiones_cuenta SET vista = ? WHERE token_hash = ?").bind(now, hash).run();
  return row;
}

async function abrirSesion(env, u, h, now) {
  const token = h.randomToken();
  await env.DB.prepare("DELETE FROM sesiones_cuenta WHERE vista < ?").bind(now - SESION).run();
  await env.DB.prepare("INSERT INTO sesiones_cuenta (token_hash, usuario_id, creada, vista) VALUES (?, ?, ?, ?)")
    .bind(await h.sha256(token), u.id, now, now).run();
  return cookie(token, SESION / 1000);
}

/** Desde cuándo se sumaría lo que pida: lo que le queda o, si ya venció (o es prueba o ilimitado), desde hoy. Igual que en tu portal. */
function desdeDe(u, h, now) {
  const a = h.acceso(u, now);
  return a.ok && !a.prueba && a.hasta ? a.hasta : now;
}

/** Lo que pidió renovar y sigue esperando (su fecha no ha cambiado desde que lo pidió). */
async function renovacionPendiente(env, u, now) {
  const r = await env.DB.prepare("SELECT plan, pedida, vence_antes FROM renovaciones WHERE usuario_id = ?").bind(u.id).first();
  if (!r || r.pedida < now - 30 * DIA || (r.vence_antes || 0) !== (u.vence || 0)) return null;
  return { plan: r.plan, nombre: PLANES.find((p) => p.id === r.plan)?.nombre || r.plan, pedida: r.pedida };
}

async function teles(env, u, now) {
  const rows = (await env.DB.prepare("SELECT id, nombre, modelo, creada, vista, viendo, viendo_desde FROM teles WHERE usuario_id = ? ORDER BY creada").bind(u.id).all()).results;
  return rows.map((t) => ({
    id: t.id, nombre: t.nombre, modelo: t.modelo || "", creada: t.creada, vista: t.vista,
    viendo: t.viendo && t.vista > now - 3 * MIN ? t.viendo : null,
  }));
}

async function perfiles(env, u) {
  return (await env.DB.prepare("SELECT id, nombre, avatar, infantil FROM perfiles WHERE usuario_id = ? AND borrado = 0 ORDER BY creado").bind(u.id).all()).results
    .map((p) => ({ id: p.id, nombre: p.nombre, avatar: avatarDe(p.avatar), infantil: !!p.infantil }));
}

async function yo(env, u, h, now) {
  const a = h.acceso(u, now);
  const desde = desdeDe(u, h, now);
  return {
    ahora: now,
    usuario: { nombre: u.nombre, usuario: u.usuario, whatsapp: telOculto(u.telefono), cambiarClave: !!u.cambiar_clave },
    acceso: { ok: a.ok, motivo: a.motivo || null, hasta: a.hasta || null, prueba: !!a.prueba, ilimitado: !!a.ilimitado, pausado: u.estado === "pausado" },
    renovacion: await renovacionPendiente(env, u, now),
    planes: PLANES.map((p) => ({ ...p, hasta: h.sumar(desde, p.id) })),
    perfiles: await perfiles(env, u),
    maxPerfiles: h.MAX_PERFILES,
    teles: await teles(env, u, now),
    maxTeles: u.teles,
    fitotv: await numeroFitoTV(env),
    avatares: AVATARES,
  };
}

// ---------------------------------------------------------------- Mi lista y Seguir viendo

/** Busca de un jalón (de 90 en 90: D1 deja 100 datos por consulta). */
async function porIds(env, sql, ids) {
  const out = {};
  const unicos = [...new Set(ids)];
  for (let i = 0; i < unicos.length; i += 90) {
    const parte = unicos.slice(i, i + 90);
    const rows = (await env.DB.prepare(sql.replace("(?)", `(${parte.map(() => "?").join(",")})`)).bind(...parte).all()).results;
    for (const r of rows) out[r.id] = r;
  }
  return out;
}

/** Solo imágenes https: una http (como las de muchos proveedores) no se ve en una página segura. */
const httpsSolo = (u) => (/^https:\/\//i.test(String(u || "")) ? String(u) : "");
/** Las fotos de TMDB a un tamaño de página (se guardan en su calidad original). */
const tam = (u, n) => String(u || "").replace("image.tmdb.org/t/p/original/", `image.tmdb.org/t/p/w${n}/`);
/** Las cintas de las portadas, con los mismos textos que la tele. */
const CINTAS = { nuevo: "Recién agregada", estreno: "Estreno", serie: "Nueva serie", temporada: "Nueva temporada", episodio: "Nuevo episodio" };
const ETIQUETA_MS = 14 * DIA;
/** HD o 4K por el nombre (como la tele con lo de la Fuente). */
const calidadDe = (t) => (/(^|[^a-z0-9])(4k|uhd|2160p?)([^a-z0-9]|$)/i.test(t) ? "4K" : /(^|[^a-z0-9])(fhd|full ?hd|1080p?|hd)([^a-z0-9]|$)/i.test(t) ? "HD" : "");

/**
 * Lo de TMDB por nombre (lo mismo que usa la tele para armar sus portadas): foto horizontal, póster sin letras,
 * logo del título, clasificación, año y géneros. Primero lo que el portal ya guardó y, para lo que nunca se ha
 * buscado, unas cuantas búsquedas. [pedidos]: [{ id, nombre, tipo: "serie" | "peli", anio }].
 */
async function arteTmdb(env, pedidos) {
  const out = {};
  if (!pedidos.length) return out;
  const claveDe = (x) => {
    const { t, anio } = limpiarTitulo(x.nombre);
    return `${x.tipo}:${t}:${/^(19|20)\d\d$/.test(String(x.anio || "")) ? String(x.anio) : anio}`;
  };
  const claves = [...new Set(pedidos.map(claveDe))];
  const guardadas = new Map((await env.DB.prepare(
    "SELECT clave, fondo, poster_limpio, logo, clasif, estreno, generos FROM tmdb_fondos WHERE clave IN (SELECT value FROM json_each(?))",
  ).bind(JSON.stringify(claves)).all()).results.map((r) => [r.clave, r]));
  const faltan = [];
  for (const x of pedidos) {
    const g = guardadas.get(claveDe(x));
    if (g) out[x.id] = { fondo: g.fondo || "", poster: g.poster_limpio || "", logo: g.logo || "", clasif: g.clasif || "", estreno: g.estreno || "", generos: g.generos || "" };
    else faltan.push(x);
  }
  if (faltan.length) {
    try {
      const r = await fondosTmdb(env, faltan.slice(0, 12));
      for (const x of faltan) {
        const d = r.datos[x.id] || {};
        out[x.id] = { fondo: r.fondos[x.id] || "", poster: d.poster || "", logo: d.logo || "", clasif: d.clasif || "", estreno: d.estreno || "", generos: d.generos || "" };
      }
    } catch (e) {
      console.error("arte:", e.message);
    }
  }
  return out;
}

/**
 * Títulos e imágenes de lo que guardó y va viendo un perfil, armados como en la tele: con el póster sin letras,
 * el logo del título, la cinta («Estreno», «Nuevo episodio»…) y el sello HD/4K cuando los hay. Lo del portal sale
 * de su catálogo; lo de otras listas (la Fuente Autorizada), del nombre que guardó la tele: en los episodios, la
 * copia que trae el nombre de la serie (o «nombre» e «imagen», si la tele los manda en cada elemento).
 */
async function listaDe(env, datos, now = Date.now()) {
  const d = datos || {};
  const vistos = d.vistos || {};
  const seguir = (d.recents || [])
    .filter((r) => r.kind && r.kind !== "LIVE" && r.durationMs > 0 && r.positionMs > 0 && r.positionMs < r.durationMs * 0.95 && !((vistos[`${r.listId}|${r.channelId}`] || 0) >= r.at))
    .sort((x, y) => y.at - x.at)
    .slice(0, 30);
  const mis = (d.miLista || []).slice().sort((x, y) => y.at - x.at).slice(0, 120);
  const del = (x, pre) => x.listId === CATALOGO && String(x.channelId).startsWith(pre);
  const quita = (x, pre) => String(x.channelId).slice(pre.length);
  const todos = [...seguir, ...mis];
  const pelis = await porIds(env, "SELECT id, titulo, anio, portada, fondo, etiqueta, etiqueta_desde, calidad FROM peliculas WHERE id IN (?)", todos.filter((x) => del(x, "fp")).map((x) => quita(x, "fp")));
  const series = await porIds(env, "SELECT id, titulo, anio, portada, fondo, etiqueta, etiqueta_desde, calidad FROM series WHERE id IN (?)", mis.filter((x) => del(x, "fs")).map((x) => quita(x, "fs")));
  const eps = await porIds(env,
    "SELECT e.id, e.numero, e.imagen, s.titulo AS serie, s.anio, s.portada, s.fondo, t.numero AS temporada FROM episodios e JOIN series s ON s.id = e.serie_id LEFT JOIN temporadas t ON t.id = e.temporada_id WHERE e.id IN (?)",
    seguir.filter((x) => del(x, "fe")).map((x) => quita(x, "fe")));
  const minutos = (ms) => {
    const m = Math.max(1, Math.round(ms / MIN));
    return m >= 60 ? `${Math.floor(m / 60)} h ${m % 60 ? `${m % 60} min` : ""}`.trim() : `${m} min`;
  };
  const cintaDe = (x) => (x.etiqueta && x.etiqueta_desde && x.etiqueta_desde > now - ETIQUETA_MS ? CINTAS[x.etiqueta] || "" : "");
  const info = (x) => {
    if (del(x, "fp")) {
      const p = pelis[quita(x, "fp")];
      return p && { titulo: p.titulo, tipo: "Película", propia: p.portada, horizontal: p.fondo || "", cinta: cintaDe(p), calidad: p.calidad || "", buscar: { nombre: p.titulo, tipo: "peli", anio: p.anio } };
    }
    if (del(x, "fs")) {
      const s = series[quita(x, "fs")];
      return s && { titulo: s.titulo, tipo: "Serie", propia: s.portada, horizontal: s.fondo || "", cinta: cintaDe(s), calidad: s.calidad || "", buscar: { nombre: s.titulo, tipo: "serie", anio: s.anio } };
    }
    if (del(x, "fe")) {
      const e = eps[quita(x, "fe")];
      return e && { titulo: e.serie, tipo: `T${e.temporada || 1} · E${e.numero}`, propia: e.portada, horizontal: e.imagen || e.fondo || "", cinta: "", calidad: "", buscar: { nombre: e.serie, tipo: "serie", anio: e.anio } };
    }
    if (x.listId === CATALOGO) return null;
    const s = x.snapshot || {};
    const serie = x.kind === "SERIES";
    const titulo = String(x.nombre || (serie ? s.group : "") || s.name || "").trim().slice(0, 120);
    if (!titulo) return null;
    const ep = serie && (s.season || s.episode) ? `T${s.season || 1} · E${s.episode || 0}` : "";
    return {
      titulo, tipo: ep || (serie ? "Serie" : "Película"), propia: httpsSolo(x.imagen || s.logo), horizontal: "", cinta: "",
      calidad: calidadDe(`${titulo} ${s.name || ""} ${s.group || ""}`), buscar: { nombre: titulo, tipo: serie ? "serie" : "peli", anio: s.anio || "" },
    };
  };
  const out = {
    seguir: seguir.map((r) => {
      const i = info(r);
      return i && { clave: `r:${r.listId}|${r.channelId}`, ...i, progreso: Math.round((r.positionMs / r.durationMs) * 100), quedan: minutos(r.durationMs - r.positionMs) };
    }).filter(Boolean),
    miLista: mis.map((x) => {
      const i = info(x);
      return i && { clave: `m:${x.listId}|${x.channelId}`, ...i };
    }).filter(Boolean),
  };
  const items = [...out.seguir, ...out.miLista];
  const arte = await arteTmdb(env, items.map((x) => ({ id: x.clave, ...x.buscar })));
  for (const x of items) {
    const a = arte[x.clave] || {};
    // Como en la tele: el póster sin letras (o la foto horizontal) solo con el logo PNG encima; sin logo, la portada de siempre.
    const conLogo = !!a.logo && !!(a.poster || a.fondo);
    x.logo = conLogo ? tam(a.logo, 500) : "";
    x.imagen = conLogo ? (a.poster ? tam(a.poster, 500) : tam(a.fondo, 780)) : x.propia || tam(a.poster || a.fondo, 500);
    x.posterHorizontal = conLogo && !a.poster;
    x.horizontal = a.fondo ? tam(a.fondo, 780) : x.horizontal || x.propia || "";
    x.logoHorizontal = a.fondo && a.logo ? tam(a.logo, 500) : "";
    x.clasif = conLogo ? a.clasif || "" : "";
    x.linea = conLogo ? [String(a.estreno || "").slice(0, 4), a.generos].filter(Boolean).join(" · ") : "";
    delete x.buscar;
    delete x.propia;
  }
  return out;
}

/** Quita algo de Seguir viendo o de Mi lista con su marca de «quitado», para que ninguna tele lo regrese al mezclar. */
async function quitar(env, perfilId, clave, now) {
  const tipo = clave.slice(0, 2);
  const k = clave.slice(2);
  if (!["r:", "m:"].includes(tipo) || !k.includes("|")) return false;
  for (let intento = 0; intento < 3; intento++) {
    const row = await env.DB.prepare("SELECT datos, cambiado FROM perfil_datos WHERE perfil_id = ?").bind(perfilId).first();
    if (!row) return true;
    let d;
    try { d = JSON.parse(row.datos || "{}"); } catch { return false; }
    const campo = tipo === "r:" ? "recents" : "miLista";
    const lista = d[campo] || [];
    const cuando = Math.max(now, row.cambiado + 1, ...lista.filter((x) => `${x.listId}|${x.channelId}` === k).map((x) => (x.at || 0) + 1));
    d[campo] = lista.filter((x) => `${x.listId}|${x.channelId}` !== k);
    d.quitados = { ...(d.quitados || {}), [clave]: cuando };
    d.updatedAt = cuando;
    const r = await env.DB.prepare("UPDATE perfil_datos SET datos = ?, cambiado = ? WHERE perfil_id = ? AND cambiado = ?")
      .bind(JSON.stringify(d), cuando, perfilId, row.cambiado).run();
    if (r.meta?.changes) return true; // si una tele guardó justo ahora, se vuelve a intentar sobre lo suyo
  }
  return false;
}

// ---------------------------------------------------------------- la API

const nombreLimpio = (s, max) => String(s ?? "").replace(/\s+/g, " ").trim().slice(0, max);

export async function cuentaPortal(req, env, url, ip, h) {
  const p = url.pathname;
  const m = req.method;
  const now = Date.now();

  if (p === "/cuenta" || p === "/cuenta/") return h.html(CUENTA);
  const av = p.match(/^\/cuenta\/avatar\/([a-z_]{2,20})\.webp$/);
  if (av && m === "GET") return avatarImagen(av[1]) || new Response("No encontrado", { status: 404 });
  if (!p.startsWith("/cuenta/api/")) return new Response("No encontrado", { status: 404 });

  // Contra páginas ajenas que intenten mandar cosas a nombre de alguien.
  if (m !== "GET" && req.headers.get("x-fitotv") !== "1") return h.err("Petición no válida.", 403);

  // ---- sin sesión

  if (p === "/cuenta/api/entrar" && m === "POST") {
    const b = await h.body(req);
    const r = await h.revisarClave(env, b.usuario, b.clave, ip);
    if (r.error) return h.err(r.error, 401);
    return h.json({ ok: true }, 200, { "set-cookie": await abrirSesion(env, r.u, h, now) });
  }

  if (p.startsWith("/cuenta/api/olvide") && m === "POST") {
    const b = await h.body(req);
    const usuario = String(b.usuario || "").trim().toLowerCase();
    if (!usuario) return h.err("Escribe tu usuario.");
    const u = await env.DB.prepare("SELECT * FROM usuarios WHERE usuario = ?").bind(usuario).first();

    if (p === "/cuenta/api/olvide") {
      if (await h.demasiados(env, "olvide:" + usuario, 5)) return h.err(await h.avisoIntentos(env, "olvide:" + usuario), 429);
      if (await h.demasiados(env, "olvide-ip:" + ip, 20)) return h.err(await h.avisoIntentos(env, "olvide-ip:" + ip), 429);
      // (solo cuentan los códigos que sí se mandaron: si no salió ninguno, ese intento se perdona)
      const perdonar = () => env.DB.prepare("UPDATE intentos SET cuantos = cuantos - 1 WHERE clave = ? AND cuantos > 0").bind("olvide:" + usuario).run();
      if (!u || u.estado === "baja") return h.err("No encontramos ese usuario. Revisa cómo lo escribiste.", 404);
      if (!u.telefono) return await perdonar(), h.json({ sinWhatsApp: true, fitotv: await numeroFitoTV(env) });
      const antes = await env.DB.prepare("SELECT creado FROM codigos_clave WHERE usuario_id = ?").bind(u.id).first();
      if (antes && antes.creado > now - MIN) return await perdonar(), h.err("Ya te mandamos un código. Espera un minuto para pedir otro.", 429);
      const codigo = String(crypto.getRandomValues(new Uint32Array(1))[0] % 1_000_000).padStart(6, "0");
      let r;
      try {
        r = await mandarCodigoClave(env, h.AVISOS, u.telefono, codigo, now);
      } catch (e) {
        console.error("código:", e.message);
        await perdonar();
        return h.err("No se pudo mandar el código por WhatsApp. Escríbele a Fito y te la restablece.", 502);
      }
      if (r.ventana || !r.ok) await perdonar();
      if (r.ventana) return h.json({ ventana: true, fitotv: await numeroFitoTV(env) });
      if (!r.ok) return h.err("Por ahora no se pueden mandar códigos. Escríbele a Fito y te la restablece.", 503);
      await env.DB.prepare("INSERT OR REPLACE INTO codigos_clave (usuario_id, codigo_hash, creado, intentos) VALUES (?, ?, ?, 0)")
        .bind(u.id, await h.sha256(`${u.id}:${codigo}`), now).run();
      return h.json({ ok: true, whatsapp: telOculto(u.telefono) });
    }

    // Revisar el código (y, con la nueva contraseña, cambiarla).
    if (p === "/cuenta/api/olvide/revisar" || p === "/cuenta/api/olvide/cambiar") {
      const row = u ? await env.DB.prepare("SELECT * FROM codigos_clave WHERE usuario_id = ?").bind(u.id).first() : null;
      if (!row || row.creado < now - CODIGO_VENCE) return h.err("El código ya venció. Pide otro.", 410);
      if (row.intentos >= 5) return h.err("Demasiados intentos con ese código. Pide otro.", 429);
      const codigo = String(b.codigo || "").replace(/\D/g, "");
      if (!h.igual(await h.sha256(`${u.id}:${codigo}`), row.codigo_hash)) {
        await env.DB.prepare("UPDATE codigos_clave SET intentos = intentos + 1 WHERE usuario_id = ?").bind(u.id).run();
        return h.err("Ese código no coincide. Revísalo en tu WhatsApp.", 401);
      }
      if (p === "/cuenta/api/olvide/revisar") return h.json({ ok: true });
      const nueva = String(b.nueva || "");
      if (nueva.length < 6) return h.err("La contraseña nueva necesita al menos 6 letras o números.");
      const sal = h.randomToken();
      await env.DB.prepare("UPDATE usuarios SET clave_hash = ?, clave_sal = ?, cambiar_clave = 0 WHERE id = ?").bind(await h.hashClave(nueva, sal), sal, u.id).run();
      await env.DB.prepare("DELETE FROM codigos_clave WHERE usuario_id = ?").bind(u.id).run();
      await h.olvidarIntentos(env, "u:" + u.usuario, "olvide:" + u.usuario, "cuenta-clave:" + u.id);
      for (const a of (await env.DB.prepare("SELECT id FROM avisos WHERE usuario_id = ? AND tipo IN ('bienvenida', 'clave')").bind(u.id).all()).results) await h.olvidarClave(env, a.id);
      return h.json({ ok: true }, 200, { "set-cookie": await abrirSesion(env, u, h, now) });
    }
    return h.err("No encontrado", 404);
  }

  // ---- con sesión

  const u = await sesionDe(env, req, h, now);
  if (!u) return h.err("Tu sesión se cerró. Vuelve a entrar.", 401);

  if (p === "/cuenta/api/yo" && m === "GET") return h.json(await yo(env, u, h, now));

  if (p === "/cuenta/api/salir" && m === "POST") {
    await env.DB.prepare("DELETE FROM sesiones_cuenta WHERE token_hash = ?").bind(u.token_hash).run();
    return h.json({ ok: true }, 200, { "set-cookie": cookie("", 0) });
  }

  if (p === "/cuenta/api/clave" && m === "POST") {
    const b = await h.body(req);
    const nueva = String(b.nueva || "");
    if (await h.demasiados(env, "cuenta-clave:" + u.id, 8)) return h.err(await h.avisoIntentos(env, "cuenta-clave:" + u.id), 429);
    if (!u.cambiar_clave && !h.igual(await h.hashClave(String(b.actual || ""), u.clave_sal), u.clave_hash)) return h.err("La contraseña de ahora no coincide.", 401);
    if (nueva.length < 6) return h.err("La contraseña nueva necesita al menos 6 letras o números.");
    const sal = h.randomToken();
    await env.DB.prepare("UPDATE usuarios SET clave_hash = ?, clave_sal = ?, cambiar_clave = 0 WHERE id = ?").bind(await h.hashClave(nueva, sal), sal, u.id).run();
    for (const a of (await env.DB.prepare("SELECT id FROM avisos WHERE usuario_id = ? AND tipo IN ('bienvenida', 'clave')").bind(u.id).all()).results) await h.olvidarClave(env, a.id);
    await h.olvidarIntentos(env, "u:" + u.usuario, "cuenta-clave:" + u.id);
    return h.json({ ok: true });
  }

  if (p === "/cuenta/api/renovar" && m === "POST") {
    const b = await h.body(req);
    const plan = PLANES.find((x) => x.id === b.plan);
    if (!plan) return h.err("Elige cuánto tiempo quieres.");
    if (u.ilimitado) return h.err("Tu acceso no tiene fecha de vencimiento: no necesitas renovar.");
    if (await h.demasiados(env, "renovar:" + u.id, 4)) return h.err("Ya le avisamos a Fito. Espera un rato para cambiar lo que pediste.", 429);
    const antes = await renovacionPendiente(env, u, now);
    if (antes && antes.plan === plan.id) return h.json({ ok: true, renovacion: antes, whatsapp: !!u.telefono });
    const hasta = h.fecha(h.sumar(desdeDe(u, h, now), plan.id));
    await env.DB.prepare("INSERT OR REPLACE INTO renovaciones (usuario_id, plan, pedida, vence_antes) VALUES (?, ?, ?, ?)").bind(u.id, plan.id, now, u.vence || null).run();
    const texto = antes
      ? `Cambió lo que pidió en Mi cuenta: ahora quiere renovar ${plan.nombre} (quedaría hasta el ${hasta}).`
      : `Pidió renovar desde Mi cuenta: ${plan.nombre} (quedaría hasta el ${hasta}).`;
    const porWhatsApp = await pedidoDeCuenta(env, h.AVISOS, u, texto, now);
    await notificar(env, {
      titulo: `${String(u.nombre).split(" ")[0]} quiere renovar`,
      texto: `${plan.nombre}, quedaría hasta el ${hasta}. Lo pidió desde Mi cuenta.`,
      ruta: `#/usuarios/${u.id}`, tipo: `renovar:${u.id}`,
    });
    return h.json({ ok: true, renovacion: await renovacionPendiente(env, u, now), whatsapp: porWhatsApp });
  }

  // Perfiles: lo mismo que la tele (la tele los toma de aquí en cuanto vuelve a revisar la cuenta).
  if (p === "/cuenta/api/perfiles" && m === "POST") {
    const b = await h.body(req);
    const n = (await env.DB.prepare("SELECT COUNT(*) AS n FROM perfiles WHERE usuario_id = ? AND borrado = 0").bind(u.id).first()).n;
    if (n >= h.MAX_PERFILES) return h.err(`Tu cuenta puede tener hasta ${h.MAX_PERFILES} perfiles.`, 409);
    const nombre = nombreLimpio(b.nombre, 20);
    if (!nombre) return h.err("Escribe un nombre para el perfil.");
    const id = crypto.randomUUID().replace(/-/g, "").slice(0, 12);
    await env.DB.prepare("INSERT INTO perfiles (id, usuario_id, nombre, avatar, infantil, lista_id, creado, cambiado, borrado) VALUES (?, ?, ?, ?, ?, NULL, ?, ?, 0)")
      .bind(id, u.id, nombre, avatarDe(b.avatar), b.infantil ? 1 : 0, now, now).run();
    return h.json({ ok: true, id, perfiles: await perfiles(env, u) });
  }
  let mm = p.match(/^\/cuenta\/api\/perfiles\/([\w-]{1,64})$/);
  if (mm) {
    const pf = await env.DB.prepare("SELECT * FROM perfiles WHERE id = ? AND usuario_id = ? AND borrado = 0").bind(mm[1], u.id).first();
    if (!pf) return h.err("Ese perfil ya no está.", 404);
    if (m === "PATCH") {
      const b = await h.body(req);
      const nombre = b.nombre !== undefined ? nombreLimpio(b.nombre, 20) : pf.nombre;
      if (!nombre) return h.err("Escribe un nombre para el perfil.");
      const avatar = b.avatar !== undefined ? avatarDe(b.avatar) : pf.avatar;
      const infantil = b.infantil !== undefined ? (b.infantil ? 1 : 0) : pf.infantil;
      await env.DB.prepare("UPDATE perfiles SET nombre = ?, avatar = ?, infantil = ?, cambiado = ? WHERE id = ?")
        .bind(nombre, avatar, infantil, Math.max(now, (pf.cambiado || 0) + 1), pf.id).run();
      return h.json({ ok: true, perfiles: await perfiles(env, u) });
    }
    if (m === "DELETE") {
      const n = (await env.DB.prepare("SELECT COUNT(*) AS n FROM perfiles WHERE usuario_id = ? AND borrado = 0").bind(u.id).first()).n;
      if (n <= 1) return h.err("Tu cuenta necesita al menos un perfil.", 409);
      await env.DB.prepare("UPDATE perfiles SET borrado = 1, cambiado = ? WHERE id = ?").bind(Math.max(now, (pf.cambiado || 0) + 1), pf.id).run();
      await env.DB.prepare("DELETE FROM perfil_datos WHERE perfil_id = ?").bind(pf.id).run();
      return h.json({ ok: true, perfiles: await perfiles(env, u) });
    }
  }
  mm = p.match(/^\/cuenta\/api\/perfiles\/([\w-]{1,64})\/(lista|quitar)$/);
  if (mm) {
    const own = await env.DB.prepare("SELECT 1 FROM perfiles WHERE id = ? AND usuario_id = ? AND borrado = 0").bind(mm[1], u.id).first();
    if (!own) return h.err("Ese perfil ya no está.", 404);
    if (mm[2] === "lista" && m === "GET") {
      const row = await env.DB.prepare("SELECT datos FROM perfil_datos WHERE perfil_id = ?").bind(mm[1]).first();
      let datos = null;
      try { datos = row?.datos ? JSON.parse(row.datos) : null; } catch {}
      return h.json(await listaDe(env, datos));
    }
    if (mm[2] === "quitar" && m === "POST") {
      const b = await h.body(req);
      if (!(await quitar(env, mm[1], String(b.clave || ""), now))) return h.err("No se pudo quitar. Vuelve a intentar.", 409);
      return h.json({ ok: true });
    }
  }

  // Teles: ponerles nombre, cerrarles la sesión y conectar una nueva con el código que muestra.
  mm = p.match(/^\/cuenta\/api\/teles\/([\w-]{8,64})$/);
  if (mm) {
    const t = await env.DB.prepare("SELECT id FROM teles WHERE id = ? AND usuario_id = ?").bind(mm[1], u.id).first();
    if (!t) return h.err("Esa tele ya no está conectada.", 404);
    if (m === "PATCH") {
      const nombre = nombreLimpio((await h.body(req)).nombre, 40);
      if (!nombre) return h.err("Escribe un nombre para la tele.");
      await env.DB.prepare("UPDATE teles SET nombre = ? WHERE id = ?").bind(nombre, t.id).run();
      return h.json({ ok: true, teles: await teles(env, u, now) });
    }
    if (m === "DELETE") {
      await env.DB.prepare("DELETE FROM teles WHERE id = ?").bind(t.id).run();
      return h.json({ ok: true, teles: await teles(env, u, now) });
    }
  }
  if (p === "/cuenta/api/conectar" && m === "POST") {
    if (await h.demasiados(env, "conectar:" + u.id, 10)) return h.err("Demasiados intentos. Espera unos minutos.", 429);
    const c = String((await h.body(req)).codigo || "").replace(/[^a-z0-9]/gi, "").toUpperCase();
    if (c.length !== 6) return h.err("Escribe las 6 letras y números que aparecen en la tele.");
    const row = await env.DB.prepare("SELECT * FROM codigos_tele WHERE codigo = ?").bind(c).first();
    if (!row || row.creado < now - 10 * MIN || row.token) return h.err("Ese código ya no sirve. En la tele aparece uno nuevo: escríbelo otra vez.", 410);
    const t = await h.abrirTele(env, u, { nombre: row.nombre, modelo: row.modelo });
    if (t.error) return h.err(`Ya usas tus ${u.teles} lugares. Cierra la sesión en una tele que ya no uses y vuelve a intentar.`, 409);
    await env.DB.prepare("UPDATE codigos_tele SET token = ?, usuario_id = ? WHERE codigo = ?").bind(t.token, u.id, c).run();
    const lista = await teles(env, u, now);
    return h.json({ ok: true, teles: lista, nueva: lista[lista.length - 1]?.id || null });
  }

  return h.err("No encontrado", 404);
}
