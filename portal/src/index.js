// FitoTV · servidor de la versión de lanzamiento (Cloudflare Workers + D1).
// - La app: entrar (usuario y contraseña, o con el celular), su cuenta, sus listas y sus perfiles.
// - El portal de Fito: usuarios, listas, vigencias y avisos por WhatsApp.
// - Cada 15 minutos: recordatorios de vigencia, fin de las pruebas, avisos pendientes y revisar listas.

import { canalesApi, porFuera, asegurarListaCanales } from "./canales.js";
import { vodApi, vodImagen, catalogo, catalogoSerie, versionCatalogo, hayPeliculasEn } from "./vod.js";
import { senalTele } from "./senal.js";
import { fuentesApi, bloqueFuente, reproduccion, estadoDesdeTele, resumenContenido, resumenesContenido, validarContenido, guardarContenido, limpiarReproducciones, revisarCuentas, fuentesActivas, menuPropio, fuentesRoku, listasRoku } from "./fuentes.js";
import { dispararGuias, guiasEnTareas } from "./guias.js";
import { eventosApi, eventosParaTele, eventosAutomaticos, limpiarEventos } from "./eventos.js";
import { fondosTmdb, repartoTmdb } from "./tmdb.js";
import { waListo, claveTel, plantillaDe, webhook as webhookWhatsApp, whatsappApi, whatsappEnTareas, mandarPlantilla, mandarBienvenida, formasBienvenida, aprobada, todas as plantillas, nuevosMensajes, ejemplo as EJEMPLO_AVISO } from "./whatsapp.js";
import PORTAL from "./portal.html";
import TELE from "./tele.html";
import { archivosPush, pushApi, pushEnTareas, notificar } from "./push.js";
import { guiasTele, guiasAdmin } from "./correcciones.js";
import PRIVACIDAD from "./privacidad.html";
import { cuentaPortal } from "./cuenta.js";
import { AVATARES } from "./avatares.js";
import { topVisto, top10Tele, top10EnTareas, top10Admin } from "./top10.js";
import { canalesDeFuente, fuentesParaGuias } from "./fuente_guia.js";
import { hojaAdmin, hojaDatos, actividadEnTareas, anotarRenovacion, proveedor, estadoHoja } from "./hoja.js";

const HORA = 3600_000;
const DIA = 24 * HORA;
const PRUEBA = 3 * HORA; // la prueba dura 3 horas desde que se crea
// Como en la página de FitoTV: hasta 4 perfiles y 3 teles por cuenta.
const MAX_PERFILES = 4;
const TELES_NUEVA = 3;

// ---------------------------------------------------------------- avisos por WhatsApp

// Cada aviso tiene su plantilla en WhatsApp (el texto se aprueba allá una vez, con los mismos huecos).
export const AVISOS = {
  bienvenida: {
    titulo: "Bienvenida", cuando: "Al darlo de alta",
    texto: (d) => `Hola ${d.nombre}, ya tienes FitoTV. Entra en tu tele con tu usuario ${d.usuario} y la contraseña ${d.clave}. ${d.acceso}. Guarda este número como FitoTV para recibir tus avisos.`,
    campos: ["nombre", "usuario", "clave", "acceso"],
  },
  recordatorio: {
    titulo: "Recordatorio", cuando: "7 días y 1 día antes de vencer",
    texto: (d) => `Hola ${d.nombre}, tu acceso a FitoTV vence el ${d.fecha}. Si quieres seguir, avísale a Fito.`,
    campos: ["nombre", "fecha"],
  },
  renovacion: {
    titulo: "Renovación", cuando: "Al extender su acceso",
    texto: (d) => `Hola ${d.nombre}, tu acceso a FitoTV se extendió hasta el ${d.fecha}. ¡Que lo disfrutes!`,
    campos: ["nombre", "fecha"],
  },
  pausa: {
    titulo: "Pausa", cuando: "Al pausarlo",
    texto: (d) => `Hola ${d.nombre}, tu acceso a FitoTV quedó en pausa. Cualquier duda, con Fito.`,
    campos: ["nombre"],
  },
  reactivacion: {
    titulo: "Reactivación", cuando: "Al quitarle la pausa",
    texto: (d) => `Hola ${d.nombre}, tu acceso a FitoTV ya está activo otra vez.`,
    campos: ["nombre"],
  },
  baja: {
    titulo: "Baja", cuando: "Al darlo de baja",
    texto: (d) => `Hola ${d.nombre}, tu cuenta de FitoTV se dio de baja. Gracias por ver con nosotros.`,
    campos: ["nombre"],
  },
  ilimitado: {
    titulo: "Acceso ilimitado", cuando: "Al darle acceso ilimitado",
    texto: (d) => `Hola ${d.nombre}, tu acceso a FitoTV ya no tiene fecha de vencimiento. ¡Que lo disfrutes!`,
    campos: ["nombre"],
  },
  avisos_activos: {
    titulo: "Avisos activados", cuando: "Al ponerle WhatsApp a alguien que ya tenía cuenta",
    texto: (d) => `Hola ${d.nombre}, desde hoy tus avisos de FitoTV te llegan por este número. Guárdalo como FitoTV para tenerlos a la mano.`,
    campos: ["nombre"],
  },
  fin_prueba: {
    titulo: "Fin de la prueba", cuando: "Cuando se acaban sus 3 horas de prueba",
    texto: (d) => `Hola ${d.nombre}, terminó tu hora de prueba de FitoTV y tu acceso ya no está activo.`,
    campos: ["nombre"],
  },
};

const MESES = ["enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre"];

/** "15:58", en hora de México. */
export function horaMx(ms) {
  const d = new Date(ms - 6 * HORA);
  return `${d.getUTCHours()}:${String(d.getUTCMinutes()).padStart(2, "0")}`;
}

/** "29 de diciembre de 2026", en hora de México. */
export function fecha(ms) {
  const d = new Date(ms - 6 * HORA);
  return `${d.getUTCDate()} de ${MESES[d.getUTCMonth()]} de ${d.getUTCFullYear()}`;
}

// ---------------------------------------------------------------- utilidades

const json = (data, status = 200, headers = {}) =>
  new Response(JSON.stringify(data), { status, headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store", ...headers } });
const err = (msg, status = 400) => json({ error: msg }, status);
const html = (body) => new Response(body, {
  headers: {
    "content-type": "text/html; charset=utf-8",
    "cache-control": "no-store",
    "x-frame-options": "DENY",
    "referrer-policy": "no-referrer",
  },
});

const enc = new TextEncoder();
const b64url = (bytes) => btoa(String.fromCharCode(...bytes)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
const hex = (buf) => [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, "0")).join("");
const randomToken = () => b64url(crypto.getRandomValues(new Uint8Array(32)));
const sha256 = async (s) => hex(await crypto.subtle.digest("SHA-256", enc.encode(s)));
/** Huella del HTML del portal (para que el navegador no lo vuelva a bajar si no cambió). */
let etagPortal = null;

async function hashClave(clave, sal) {
  const key = await crypto.subtle.importKey("raw", enc.encode(clave), "PBKDF2", false, ["deriveBits"]);
  const bits = await crypto.subtle.deriveBits({ name: "PBKDF2", hash: "SHA-256", salt: enc.encode(sal), iterations: 20000 }, key, 256);
  return hex(bits);
}

/** Compara sin dar pistas por el tiempo que tarda. */
function igual(a, b) {
  if (typeof a !== "string" || typeof b !== "string" || a.length !== b.length) return false;
  let r = 0;
  for (let i = 0; i < a.length; i++) r |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return r === 0;
}

/** Contraseña temporal: 6 números (cabe en el mensaje de código de WhatsApp; al entrar la cambia por una suya). */
function claveNueva() {
  const r = crypto.getRandomValues(new Uint32Array(1));
  return String(r[0] % 1_000_000).padStart(6, "0");
}

/** "Ana Robles" → "ana.robles". */
function usuarioDe(nombre) {
  const base = nombre.normalize("NFD").replace(/[̀-ͯ]/g, "").toLowerCase()
    .replace(/[^a-z0-9]+/g, ".").replace(/^\.+|\.+$/g, "").split(".").slice(0, 2).join(".");
  return base || "usuario";
}

/** Teléfono para WhatsApp: solo números y con lada de país (México si son 10). */
function telefono(t) {
  const d = String(t || "").replace(/\D/g, "");
  if (d.length === 10) return "52" + d;
  return d;
}

const CODIGO = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
function codigoTele() {
  const r = crypto.getRandomValues(new Uint8Array(6));
  return [...r].map((b) => CODIGO[b % CODIGO.length]).join("");
}

/** Suma meses o las 3 horas de prueba a una fecha. */
function sumar(desde, cuanto) {
  if (cuanto === "prueba") return desde + PRUEBA;
  const m = { "1m": 1, "3m": 3, "6m": 6, "9m": 9, "1a": 12 }[cuanto];
  if (!m) throw new Error("Tiempo no válido");
  const d = new Date(desde);
  const dia = d.getUTCDate();
  d.setUTCMonth(d.getUTCMonth() + m);
  if (d.getUTCDate() < dia) d.setUTCDate(0); // 31 de enero + 1 mes = 28 de febrero
  return d.getTime();
}

/** Si puede ver y, si no, por qué. */
export function acceso(u, now = Date.now()) {
  if (u.estado === "baja") return { ok: false, motivo: "baja" };
  if (u.estado === "pausado") return { ok: false, motivo: "pausado" };
  if (u.ilimitado) return { ok: true, ilimitado: true, hasta: null };
  if (u.prueba) {
    if (!u.prueba_inicio) return { ok: true, prueba: true, hasta: null };
    const fin = u.prueba_inicio + PRUEBA;
    return fin > now ? { ok: true, prueba: true, hasta: fin } : { ok: false, motivo: "prueba_terminada", hasta: fin };
  }
  if (!u.vence || u.vence <= now) return { ok: false, motivo: "vencido", hasta: u.vence || null };
  return { ok: true, hasta: u.vence };
}

async function body(req) {
  try {
    return await req.json();
  } catch {
    return {};
  }
}

/** Máximo [n] intentos en 15 minutos por [clave]. */
async function demasiados(env, clave, n = 10) {
  const now = Date.now();
  const row = await env.DB.prepare("SELECT cuantos, desde FROM intentos WHERE clave = ?").bind(clave).first();
  if (!row || row.desde < now - 15 * 60_000) {
    await env.DB.prepare("INSERT OR REPLACE INTO intentos (clave, cuantos, desde) VALUES (?, 1, ?)").bind(clave, now).run();
    return false;
  }
  if (row.cuantos >= n) return true;
  await env.DB.prepare("UPDATE intentos SET cuantos = cuantos + 1 WHERE clave = ?").bind(clave).run();
  return false;
}

/** «Demasiados intentos» con cuánto falta y a qué hora se puede otra vez (el bloqueo dura 15 minutos desde el primer intento). */
async function avisoIntentos(env, clave) {
  const row = await env.DB.prepare("SELECT desde FROM intentos WHERE clave = ?").bind(clave).first();
  const libre = (row?.desde || Date.now()) + 15 * 60_000;
  const min = Math.max(1, Math.ceil((libre - Date.now()) / 60_000));
  return `Demasiados intentos. Espera ${min} ${min === 1 ? "minuto" : "minutos"} (hasta las ${horaMx(Date.now() + min * 60_000)}) y vuelve a probar.`;
}

/** Quita la cuenta de intentos: ya entró bien o ya tiene contraseña nueva (si no, la nueva también saldría bloqueada). */
async function olvidarIntentos(env, ...claves) {
  for (const c of claves) await env.DB.prepare("DELETE FROM intentos WHERE clave = ?").bind(c).run();
}

// ---------------------------------------------------------------- avisos

async function avisosActivos(env) {
  const rows = (await env.DB.prepare("SELECT tipo, activo FROM avisos_config").all()).results;
  const out = {};
  for (const t of Object.keys(AVISOS)) out[t] = true;
  for (const r of rows) out[r.tipo] = !!r.activo;
  return out;
}

/** Deja un aviso en la cola (una sola vez por [clave]). */
async function avisar(env, u, tipo, datos, clave, cuando = Date.now()) {
  if (!u.telefono || !u.avisos) return;
  await env.DB.prepare("INSERT OR IGNORE INTO avisos (id, usuario_id, tipo, clave, datos, programado) VALUES (?, ?, ?, ?, ?, ?)")
    .bind(crypto.randomUUID(), u.id, tipo, clave, JSON.stringify(datos), cuando).run();
}

/** Ya mandada la bienvenida, no se guarda la contraseña en el aviso. */
/** La contraseña todavía está guardada (no la ha cambiado ni se olvidó tras mandarla). */
const claveVigente = (d) => !!d.clave && d.clave !== "••••••";

/** Ya le llegó su contraseña: FitoTV («fitotv») o tú desde tu WhatsApp («tu»). Ya no se guarda. */
async function marcarClaveEnviada(env, avisoId, por, now = Date.now()) {
  const a = await env.DB.prepare("SELECT datos FROM avisos WHERE id = ? AND tipo IN ('bienvenida', 'clave')").bind(avisoId).first();
  if (!a) return;
  const d = JSON.parse(a.datos);
  if (claveVigente(d)) d.clave = "••••••";
  d.claveEnviada = now;
  d.claveEnviadaPor = por;
  await env.DB.prepare("UPDATE avisos SET datos = ? WHERE id = ?").bind(JSON.stringify(d), avisoId).run();
}

async function olvidarClave(env, avisoId) {
  const a = await env.DB.prepare("SELECT datos FROM avisos WHERE id = ? AND tipo IN ('bienvenida', 'clave')").bind(avisoId).first();
  if (!a) return;
  const d = JSON.parse(a.datos);
  if (!d.clave) return;
  d.clave = "••••••";
  await env.DB.prepare("UPDATE avisos SET datos = ? WHERE id = ?").bind(JSON.stringify(d), avisoId).run();
}

/** Los avisos que ya tocan. Los que se quedaron esperando más de 3 días ya no salen solos: el portal los deja para mandarlos a mano. */
async function mandarPendientes(env) {
  const now = Date.now();
  const activos = await avisosActivos(env);
  const rows = (await env.DB.prepare(
    "SELECT a.*, u.telefono, u.avisos, u.nombre FROM avisos a JOIN usuarios u ON u.id = a.usuario_id WHERE a.estado = 'pendiente' AND a.programado <= ? AND a.programado >= ? ORDER BY a.programado LIMIT 40",
  ).bind(now, now - 3 * DIA).all()).results;
  for (const a of rows) {
    if (!activos[a.tipo]) {
      await env.DB.prepare("UPDATE avisos SET estado = 'apagado' WHERE id = ?").bind(a.id).run();
      continue;
    }
    if (!waListo(env)) continue; // se quedan pendientes; el portal ofrece mandarlos a mano
    // La bienvenida: con su código, o «responde para recibir tu contraseña» (o espera a que WhatsApp apruebe alguna).
    if (a.tipo === "bienvenida") {
      try {
        const datos = JSON.parse(a.datos);
        const r = await mandarBienvenida(env, plantillas(AVISOS), telefono(a.telefono), datos);
        if (!r) continue;
        if (!r.olvidar) await env.DB.prepare("UPDATE avisos SET datos = ? WHERE id = ?").bind(JSON.stringify({ ...datos, porRespuesta: true }), a.id).run();
        await env.DB.prepare("UPDATE avisos SET estado = 'enviado', enviado = ?, wa_id = ?, error = NULL WHERE id = ?").bind(Date.now(), r.id, a.id).run();
        if (r.olvidar) await marcarClaveEnviada(env, a.id, "fitotv");
      } catch (e) {
        await env.DB.prepare("UPDATE avisos SET estado = 'error', error = ? WHERE id = ?").bind(String(e.message).slice(0, 300), a.id).run();
        await notificar(env, { titulo: "No salió un aviso", texto: `La bienvenida de ${a.nombre} no se pudo mandar. Mándala tú desde Avisos.`, ruta: "#/avisos", tipo: "avisos" });
      }
      continue;
    }
    // Hasta que WhatsApp apruebe la plantilla, el aviso espera.
    if (!(await aprobada(env, a.tipo))) continue;
    try {
      const id = await mandarPlantilla(env, plantillas(AVISOS), telefono(a.telefono), a.tipo, JSON.parse(a.datos));
      await env.DB.prepare("UPDATE avisos SET estado = 'enviado', enviado = ?, wa_id = ?, error = NULL WHERE id = ?").bind(Date.now(), id, a.id).run();
      await olvidarClave(env, a.id);
    } catch (e) {
      await env.DB.prepare("UPDATE avisos SET estado = 'error', error = ? WHERE id = ?").bind(String(e.message).slice(0, 300), a.id).run();
      await notificar(env, { titulo: "No salió un aviso", texto: `El aviso de ${a.nombre} no se pudo mandar. Mándalo tú desde Avisos.`, ruta: "#/avisos", tipo: "avisos" });
    }
  }
}

// ---------------------------------------------------------------- listas

/** Baja la lista y cuenta sus canales en vivo (sin guardarla). */
/**
 * Pide una lista. Las de nuestro Worker fitotv-playlist van por el Service Binding PLAYLIST:
 * un Worker no puede pedirle a otro de la misma cuenta por su dirección workers.dev.
 * Las demás listas, como siempre.
 */
function pedirLista(env, url) {
  const headers = { "user-agent": "FitoTV/1.0 (Linux; Android TV)" };
  try {
    const h = new URL(url).hostname;
    if (env.PLAYLIST && h.startsWith("fitotv-playlist.") && h.endsWith(".workers.dev")) return env.PLAYLIST.fetch(new Request(url, { headers }));
  } catch {}
  return fetch(url, { headers, cf: { cacheTtl: 0 } });
}

/**
 * Revisa una lista. Las de IP o puerto propio no se pueden abrir desde Cloudflare: esas las revisa GitHub
 * cada 3 horas (POST /guias/estado) y aquí solo se marca "por fuera" mientras tanto. [nueva]: link nuevo o cambiado.
 */
async function revisarLista(env, l, nueva = false) {
  if (porFuera(l.url)) {
    if (!nueva && l.revisada_por === "github" && ["funciona", "no responde"].includes(l.estado)) {
      return { estado: l.estado, canales: l.canales || 0, porFuera: true, revisada: l.revisada };
    }
    await env.DB.prepare("UPDATE listas SET estado = 'por fuera', revisada = NULL, revisada_por = 'portal' WHERE id = ?").bind(l.id).run();
    return { estado: "por fuera", canales: l.canales || 0, porFuera: true };
  }
  let estado = "no responde";
  let canales = 0;
  try {
    const res = await pedirLista(env, l.url);
    if (res.ok) {
      const reader = res.body.getReader();
      const dec = new TextDecoder();
      let tail = "";
      let total = 0;
      for (;;) {
        const { done, value } = await reader.read();
        if (done) break;
        total += value.length;
        const text = tail + dec.decode(value, { stream: true });
        canales += (text.match(/#EXTINF/gi) || []).length;
        tail = text.slice(-8);
        canales -= (tail.match(/#EXTINF/gi) || []).length;
        if (total > 40_000_000) break;
      }
      canales += (tail.match(/#EXTINF/gi) || []).length;
      estado = canales > 0 ? "funciona" : "no responde";
    }
  } catch {
    estado = "no responde";
  }
  await env.DB.prepare("UPDATE listas SET estado = ?, canales = ?, revisada = ?, revisada_por = 'portal' WHERE id = ?")
    .bind(estado, canales || l.canales, Date.now(), l.id).run();
  return { estado, canales };
}

// ---------------------------------------------------------------- la app

async function teleDe(env, req) {
  const auth = req.headers.get("authorization") || "";
  const token = auth.startsWith("Bearer ") ? auth.slice(7).trim() : "";
  if (!token) return null;
  const row = await env.DB.prepare(
    "SELECT t.id AS tele_id, t.modelo AS tele_modelo, u.* FROM teles t JOIN usuarios u ON u.id = t.usuario_id WHERE t.token_hash = ?",
  ).bind(await sha256(token)).first();
  return row || null;
}

/** La tele es un Roku (la app manda su modelo como «Roku …» al entrar). */
export const esRoku = (u) => /^roku\b/i.test(String(u?.tele_modelo || ""));
/** La plataforma de la tele, para «Dónde se ve» de las películas. */
const plataformaDe = (u) => (esRoku(u) ? "roku" : "android");
/**
 * «Películas del portal» apagado para ese usuario: su catálogo va vacío con esta versión. La onn guarda el último
 * catálogo que bajó, así que con una versión distinta lo vuelve a bajar (vacío) y deja de enseñar las del portal.
 */
const SIN_PELICULAS = -1;
const catalogoVacio = () => ({ version: SIN_PELICULAS, categorias: [], peliculas: [], series: [] });

async function listasDe(env, u) {
  // A un Roku solo le llegan las listas marcadas «En Roku» (la app de la tienda), salvo con «Listas M3U en Roku»
  // prendido; a las demás teles, todas. (Lo que cada usuario tiene asignado se respeta igual.)
  const soloRoku = esRoku(u) && !(await listasRoku(env)) ? " AND l.roku = 1" : "";
  const sql = u.todas_listas
    ? `SELECT l.id, l.nombre, l.url FROM listas l WHERE l.publicada = 1${soloRoku} ORDER BY l.orden, l.creada`
    : `SELECT l.id, l.nombre, l.url FROM listas l JOIN usuario_listas ul ON ul.lista_id = l.id WHERE ul.usuario_id = ? AND l.publicada = 1${soloRoku} ORDER BY l.orden, l.creada`;
  const st = env.DB.prepare(sql);
  return (await (u.todas_listas ? st : st.bind(u.id)).all()).results;
}

async function cuenta(env, u) {
  const now = Date.now();
  const a = acceso(u, now);
  const perfiles = (await env.DB.prepare(
    "SELECT id, nombre, avatar, infantil, lista_id, creado, cambiado, borrado FROM perfiles WHERE usuario_id = ? ORDER BY creado",
  ).bind(u.id).all()).results.map((p) => ({ ...p, infantil: !!p.infantil, borrado: !!p.borrado }));
  return {
    ahora: now,
    usuario: { nombre: u.nombre, usuario: u.usuario, cambiarClave: !!u.cambiar_clave },
    acceso: a,
    listas: a.ok ? await listasDe(env, u) : [],
    // Películas y Series: la tele vuelve a bajar /api/catalogo solo cuando cambia esta versión.
    // Cada tele recibe solo lo prendido para su plataforma (en la película, «Dónde se ve»). Al Roku, la app de la
    // tienda, solo si hay películas para Roku, y sin series.
    // Solo a quien Fito le prendió «Películas del portal»; apagado, a la onn le llega la versión vacía y al Roku nada.
    catalogo: !a.ok ? null
      : !u.peliculas ? (esRoku(u) ? null : { version: SIN_PELICULAS })
      : !esRoku(u) || (await hayPeliculasEn(env, "roku")) ? { version: await versionCatalogo(env), ...(esRoku(u) ? { soloPeliculas: true } : {}) } : null,
    perfiles,
    // La fuente autenticada del usuario: solo con el interruptor general prendido (si no, ni aparece).
    ...(a.ok ? await bloqueFuente(env, u).then((f) => (f ? { fuente: f } : {})) : {}),
  };
}

/** Abre la sesión de una tele (revisa cuántas tiene ya). */
async function abrirTele(env, u, tele) {
  const n = (await env.DB.prepare("SELECT COUNT(*) AS n FROM teles WHERE usuario_id = ?").bind(u.id).first()).n;
  if (n >= u.teles) {
    // Si alguna lleva más de 60 días sin abrirse, se cierra sola para dejar lugar.
    const vieja = await env.DB.prepare("SELECT id FROM teles WHERE usuario_id = ? AND vista < ? ORDER BY vista LIMIT 1")
      .bind(u.id, Date.now() - 60 * DIA).first();
    if (!vieja) return { error: `Tu cuenta ya está abierta en ${n} ${n === 1 ? "tele" : "teles"}. Pídele a Fito que cierre la de una que ya no uses.` };
    await env.DB.prepare("DELETE FROM teles WHERE id = ?").bind(vieja.id).run();
  }
  const token = randomToken();
  const now = Date.now();
  await env.DB.prepare("INSERT INTO teles (id, usuario_id, token_hash, nombre, modelo, creada, vista) VALUES (?, ?, ?, ?, ?, ?, ?)")
    .bind(crypto.randomUUID(), u.id, await sha256(token), String(tele?.nombre || "Tele").slice(0, 40), String(tele?.modelo || "").slice(0, 60), now, now).run();
  // La prueba corre desde que se crea (15 dic 2026); las de antes, sin hora de inicio, empiezan al entrar por primera vez.
  if (u.prueba && !u.prueba_inicio) {
    await env.DB.prepare("UPDATE usuarios SET prueba_inicio = ? WHERE id = ?").bind(now, u.id).run();
    u.prueba_inicio = now;
  }
  return { token };
}

async function revisarClave(env, usuario, clave, ip) {
  const nombre = String(usuario || "").trim().toLowerCase();
  if (!nombre || !clave) return { error: "Escribe tu usuario y tu contraseña." };
  if (await demasiados(env, "u:" + nombre)) return { error: await avisoIntentos(env, "u:" + nombre) };
  if (await demasiados(env, "ip:" + ip, 30)) return { error: await avisoIntentos(env, "ip:" + ip) };
  const u = await env.DB.prepare("SELECT * FROM usuarios WHERE usuario = ?").bind(nombre).first();
  if (!u || !igual(await hashClave(String(clave), u.clave_sal), u.clave_hash)) return { error: "El usuario o la contraseña no coinciden." };
  if (u.estado === "baja") return { error: "Esta cuenta se dio de baja. Habla con Fito." };
  await olvidarIntentos(env, "u:" + nombre);
  return { u };
}

async function api(req, env, url, ip) {
  const p = url.pathname;
  const m = req.method;

  if (p === "/api/entrar" && m === "POST") {
    const b = await body(req);
    const r = await revisarClave(env, b.usuario, b.clave, ip);
    if (r.error) return err(r.error, 401);
    const t = await abrirTele(env, r.u, b.tele);
    if (t.error) return err(t.error, 409);
    // (con el modelo de esta tele: a un Roku solo le llega lo marcado «En Roku»)
    return json({ token: t.token, cuenta: await cuenta(env, { ...r.u, tele_modelo: String(b.tele?.modelo || "") }) });
  }

  if (p === "/api/codigo" && m === "POST") {
    const b = await body(req);
    if (await demasiados(env, "codigo:" + ip, 20)) return err("Demasiados intentos.", 429);
    await env.DB.prepare("DELETE FROM codigos_tele WHERE creado < ?").bind(Date.now() - 15 * 60_000).run();
    const codigo = codigoTele();
    await env.DB.prepare("INSERT INTO codigos_tele (codigo, creado, nombre, modelo) VALUES (?, ?, ?, ?)")
      .bind(codigo, Date.now(), String(b.tele?.nombre || "Tele").slice(0, 40), String(b.tele?.modelo || "").slice(0, 60)).run();
    return json({ codigo: codigo.slice(0, 3) + "-" + codigo.slice(3), url: `${url.origin}/tele?c=${codigo}`, expira: Date.now() + 10 * 60_000 });
  }

  let mm = p.match(/^\/api\/codigo\/([A-Z0-9-]{6,7})$/i);
  if (mm && m === "GET") {
    const c = mm[1].replace("-", "").toUpperCase();
    const row = await env.DB.prepare("SELECT * FROM codigos_tele WHERE codigo = ?").bind(c).first();
    if (!row || row.creado < Date.now() - 10 * 60_000) return err("El código ya venció. Pide otro en la tele.", 410);
    if (!row.token) return json({ listo: false });
    await env.DB.prepare("DELETE FROM codigos_tele WHERE codigo = ?").bind(c).run();
    const u = await env.DB.prepare("SELECT * FROM usuarios WHERE id = ?").bind(row.usuario_id).first();
    return json({ listo: true, token: row.token, cuenta: await cuenta(env, { ...u, tele_modelo: row.modelo || "" }) });
  }

  mm = p.match(/^\/api\/codigo\/([A-Z0-9-]{6,7})\/aprobar$/i);
  if (mm && m === "POST") {
    const c = mm[1].replace("-", "").toUpperCase();
    const row = await env.DB.prepare("SELECT * FROM codigos_tele WHERE codigo = ?").bind(c).first();
    if (!row || row.creado < Date.now() - 10 * 60_000) return err("Ese código ya no sirve. En la tele aparece uno nuevo: escanéalo otra vez.", 410);
    const b = await body(req);
    const r = await revisarClave(env, b.usuario, b.clave, ip);
    if (r.error) return err(r.error, 401);
    const t = await abrirTele(env, r.u, { nombre: row.nombre, modelo: row.modelo });
    if (t.error) return err(t.error, 409);
    await env.DB.prepare("UPDATE codigos_tele SET token = ?, usuario_id = ? WHERE codigo = ?").bind(t.token, r.u.id, c).run();
    return json({ ok: true, nombre: r.u.nombre });
  }

  // Desde aquí, con la sesión de la tele.
  const u = await teleDe(env, req);
  if (!u) return err("La sesión de esta tele se cerró. Vuelve a entrar.", 401);
  const now = Date.now();

  if (p === "/api/cuenta" && m === "GET") {
    await env.DB.prepare("UPDATE teles SET vista = ? WHERE id = ?").bind(now, u.tele_id).run();
    if (u.prueba && !u.prueba_inicio) {
      await env.DB.prepare("UPDATE usuarios SET prueba_inicio = ? WHERE id = ?").bind(now, u.id).run();
      u.prueba_inicio = now;
    }
    return json(await cuenta(env, u));
  }

  if (p === "/api/catalogo" && m === "GET") {
    if (!acceso(u, now).ok) return err("Tu cuenta no tiene acceso en este momento.", 403);
    if (!u.peliculas) return json(catalogoVacio(), 200, { "cache-control": "no-store" });
    return json(await catalogo(env, plataformaDe(u)), 200, { "cache-control": "no-store" });
  }
  // Fotos horizontales de TMDB para Novedades (cuando el proveedor no trae la suya).
  if (p === "/api/fondos" && m === "POST") {
    if (!acceso(u, now).ok) return err("Tu cuenta no tiene acceso en este momento.", 403);
    const b = await body(req);
    console.log(`fondos llegan=${Array.isArray(b.titulos) ? b.titulos.length : 0}`);
    return json(await fondosTmdb(env, b.titulos, now), 200, { "cache-control": "no-store" });
  }
  // Reparto y dirección de TMDB para la ficha (cuando el proveedor no los trae).
  if (p === "/api/reparto" && m === "POST") {
    if (!acceso(u, now).ok) return err("Tu cuenta no tiene acceso en este momento.", 403);
    const b = await body(req);
    return json(await repartoTmdb(env, b.tipo, b.id), 200, { "cache-control": "no-store" });
  }
  // Eventos que agregó Fito (los de la guía los busca cada tele sola).
  if (p === "/api/eventos" && m === "GET") {
    if (!acceso(u, now).ok) return err("Tu cuenta no tiene acceso en este momento.", 403);
    return json({ eventos: await eventosParaTele(env, now), automaticos: await eventosAutomaticos(env), ahora: now }, 200, { "cache-control": "no-store" });
  }
  const ms = p.match(/^\/api\/catalogo\/serie\/([\w-]{8,64})$/);
  if (ms && m === "GET") {
    if (!acceso(u, now).ok) return err("Tu cuenta no tiene acceso en este momento.", 403);
    if (esRoku(u) || !u.peliculas) return err("Esa serie ya no está.", 404);
    const s = await catalogoSerie(env, ms[1]);
    return s ? json(s, 200, { "cache-control": "no-store" }) : err("Esa serie ya no está.", 404);
  }

  if (p === "/api/viendo" && m === "POST") {
    const b = await body(req);
    const canal = String(b.canal || "").slice(0, 80);
    await env.DB.prepare("UPDATE teles SET vista = ?, viendo = ?, viendo_desde = CASE WHEN viendo = ? THEN viendo_desde ELSE ? END WHERE id = ?")
      .bind(now, canal, canal, canal ? now : null, u.tele_id).run();
    return json({ ok: true, acceso: acceso(u, now) });
  }

  // Las otras teles de la misma cuenta que están viendo algo ahora (el aviso de reproducciones las muestra).
  // Solo lectura: el nombre de la tele y lo que ve; las que no avisan en 3 minutos ya no cuentan.
  if (p === "/api/viendo" && m === "GET") {
    const rows = (await env.DB.prepare(
      "SELECT nombre, viendo, viendo_desde FROM teles WHERE usuario_id = ? AND id != ? AND viendo IS NOT NULL AND viendo != '' AND vista > ? ORDER BY viendo_desde DESC LIMIT 6",
    ).bind(u.id, u.tele_id, now - 3 * 60_000).all()).results;
    return json({ teles: rows.map((r) => ({ nombre: r.nombre, viendo: r.viendo, desde: r.viendo_desde || 0 })) });
  }

  // Cuántas teles reproducen de la cuenta externa: iniciar, latido cada 30 s, terminar.
  if (p === "/api/reproduccion" && m === "POST") {
    if (esRoku(u) && !(await fuentesRoku(env))) return err("Tu acceso no está activo.", 403);
    if (!acceso(u, now).ok) return err("Tu acceso no está activo.", 403);
    return reproduccion(req, env, u, now, { json, err, body });
  }
  // Lo que la fuente le contestó a la tele (vencimiento y estado).
  if (p === "/api/fuente/estado" && m === "POST") {
    if (!(await fuentesActivas(env))) return json({ ok: true });
    const r = await estadoDesdeTele(req, env, u, now, { json, body });
    await alinearConLinea(env, u.id, now).catch(() => {});
    return r;
  }
  // La lista de canales de la Fuente (solo nombres e ids de guía), para armar su guía del Roku en GitHub.
  if (p === "/api/fuente/canales" && m === "POST") {
    if (!acceso(u, now).ok) return err("Tu acceso no está activo.", 403);
    return canalesDeFuente(req, env, u, now, { json, err, alGuardar: () => dispararGuias(env, now) });
  }

  // «Corregir guía» para todas las teles: lo que corrigieron los demás y lo que corrige esta.
  if (p === "/api/guias") {
    if (m === "POST" && !acceso(u, now).ok) return err("Tu acceso no está activo.", 403);
    const r = await guiasTele(req, env, url, u, now, { json, err, body });
    if (r) return r;
  }

  // Top 10 en FitoTV: lo que más vio la familia esta semana y tendencias (se calcula cada mañana).
  if (p === "/api/top10" && m === "GET") {
    if (!acceso(u, now).ok) return err("Tu cuenta no tiene acceso en este momento.", 403);
    return json(await top10Tele(env, now), 200, { "cache-control": "no-store" });
  }
  // La tele avisa que un perfil vio un rato una película o una serie (cuenta para el Top 10).
  if (p === "/api/top/visto" && m === "POST") {
    if (!acceso(u, now).ok) return err("Tu acceso no está activo.", 403);
    return json(await topVisto(env, u, await body(req), now));
  }

  // La tele avisa si un canal, una película o un episodio se vio bien (o si el servidor contestó con error).
  if (p === "/api/senal" && m === "POST") {
    if (!acceso(u, now).ok) return err("Tu acceso no está activo.", 403);
    return json(await senalTele(env, await body(req), now));
  }

  if (p === "/api/clave" && m === "POST") {
    const b = await body(req);
    const nueva = String(b.nueva || "");
    if (nueva.length < 6) return err("La contraseña nueva necesita al menos 6 letras o números.");
    if (!u.cambiar_clave && !igual(await hashClave(String(b.actual || ""), u.clave_sal), u.clave_hash)) return err("La contraseña de ahora no coincide.", 401);
    const sal = randomToken();
    await env.DB.prepare("UPDATE usuarios SET clave_hash = ?, clave_sal = ?, cambiar_clave = 0 WHERE id = ?").bind(await hashClave(nueva, sal), sal, u.id).run();
    for (const a of (await env.DB.prepare("SELECT id FROM avisos WHERE usuario_id = ? AND tipo IN ('bienvenida', 'clave')").bind(u.id).all()).results) await olvidarClave(env, a.id);
    return json({ ok: true });
  }

  if (p === "/api/salir" && m === "POST") {
    await env.DB.prepare("DELETE FROM teles WHERE id = ?").bind(u.tele_id).run();
    return json({ ok: true });
  }

  mm = p.match(/^\/api\/perfiles\/([\w-]{1,64})$/);
  if (mm && m === "PUT") {
    const b = await body(req);
    const id = mm[1];
    const prev = await env.DB.prepare("SELECT usuario_id, cambiado FROM perfiles WHERE id = ?").bind(id).first();
    if (prev && prev.usuario_id !== u.id) return err("Ese perfil no es de esta cuenta.", 403);
    if (!prev) {
      const n = (await env.DB.prepare("SELECT COUNT(*) AS n FROM perfiles WHERE usuario_id = ? AND borrado = 0").bind(u.id).first()).n;
      if (n >= MAX_PERFILES) return err(`Cada cuenta puede tener hasta ${MAX_PERFILES} perfiles.`, 409);
    }
    const cambiado = Number(b.cambiado) || now;
    if (prev && prev.cambiado > cambiado) return json({ ok: true, viejo: true });
    await env.DB.prepare(
      "INSERT INTO perfiles (id, usuario_id, nombre, avatar, infantil, lista_id, creado, cambiado, borrado) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0) " +
      "ON CONFLICT(id) DO UPDATE SET nombre = excluded.nombre, avatar = excluded.avatar, infantil = excluded.infantil, lista_id = excluded.lista_id, cambiado = excluded.cambiado, borrado = 0",
    ).bind(id, u.id, String(b.nombre || "Perfil").slice(0, 30), String(b.avatar || "").slice(0, 40), b.infantil ? 1 : 0, b.lista_id || null, Number(b.creado) || now, cambiado).run();
    return json({ ok: true });
  }
  if (mm && m === "DELETE") {
    await env.DB.prepare("UPDATE perfiles SET borrado = 1, cambiado = ? WHERE id = ? AND usuario_id = ?").bind(now, mm[1], u.id).run();
    await env.DB.prepare("DELETE FROM perfil_datos WHERE perfil_id = ?").bind(mm[1]).run();
    return json({ ok: true });
  }

  mm = p.match(/^\/api\/perfiles\/([\w-]{1,64})\/datos$/);
  if (mm) {
    const own = await env.DB.prepare("SELECT 1 FROM perfiles WHERE id = ? AND usuario_id = ?").bind(mm[1], u.id).first();
    if (!own) return err("Ese perfil no es de esta cuenta.", 404);
    if (m === "GET") {
      const row = await env.DB.prepare("SELECT datos, cambiado FROM perfil_datos WHERE perfil_id = ?").bind(mm[1]).first();
      return json(row ? { datos: row.datos, cambiado: row.cambiado } : { datos: null, cambiado: 0 });
    }
    if (m === "PUT") {
      const b = await body(req);
      const datos = typeof b.datos === "string" ? b.datos : JSON.stringify(b.datos ?? {});
      if (datos.length > 400_000) return err("Demasiados datos para un perfil.", 413);
      const cambiado = Number(b.cambiado) || now;
      await env.DB.prepare(
        "INSERT INTO perfil_datos (perfil_id, datos, cambiado) VALUES (?, ?, ?) ON CONFLICT(perfil_id) DO UPDATE SET datos = excluded.datos, cambiado = excluded.cambiado WHERE excluded.cambiado >= perfil_datos.cambiado",
      ).bind(mm[1], datos, cambiado).run();
      return json({ ok: true });
    }
  }

  return err("No encontrado", 404);
}

// ---------------------------------------------------------------- el portal de Fito

const COOKIE = "fitotv_admin";

async function esAdmin(env, req) {
  const c = req.headers.get("cookie") || "";
  const m = c.match(new RegExp(`(?:^|;\\s*)${COOKIE}=([^;]+)`));
  if (!m) return false;
  const row = await env.DB.prepare("SELECT creada FROM sesiones_admin WHERE token_hash = ?").bind(await sha256(m[1])).first();
  return !!row && row.creada > Date.now() - 30 * DIA;
}

function resumenUsuario(u, extra = {}) {
  const a = acceso(u);
  let estado = a.ok ? "activo" : a.motivo;
  if (a.ok && a.prueba) estado = "prueba";
  else if (a.ok && a.hasta && a.hasta - Date.now() < 7 * DIA) estado = "vence_pronto";
  return {
    id: u.id, nombre: u.nombre, usuario: u.usuario, telefono: u.telefono, avisos: !!u.avisos,
    estado, acceso: a, vence: u.vence, prueba: !!u.prueba, prueba_inicio: u.prueba_inicio, ilimitado: !!u.ilimitado, sigue_linea: !!u.sigue_linea,
    teles: u.teles, todas_listas: !!u.todas_listas, peliculas: !!u.peliculas, creado: u.creado, ...extra,
  };
}

async function datosAviso(env, u, tipo, extra = {}) {
  const a = acceso(u);
  const d = { nombre: u.nombre.split(" ")[0], usuario: u.usuario, ...extra };
  if (tipo === "bienvenida") {
    d.acceso = u.ilimitado ? "Tu acceso no tiene fecha de vencimiento"
      : u.prueba ? (a.hasta ? `Tu prueba de 3 horas es hasta las ${horaMx(a.hasta)}` : "Tienes 3 horas de prueba desde que entres") : `Tu acceso es hasta el ${fecha(u.vence)}`;
  }
  if (tipo === "renovacion" || tipo === "recordatorio") d.fecha = fecha(a.hasta || u.vence);
  return d;
}

async function admin(req, env, url, ip) {
  const p = url.pathname;
  const m = req.method;

  if (p === "/admin/api/entrar" && m === "POST") {
    if (!env.ADMIN_CLAVE) return err("Falta guardar la contraseña del portal (ADMIN_CLAVE).", 500);
    if (await demasiados(env, "admin:" + ip, 8)) return err("Demasiados intentos. Espera unos minutos.", 429);
    const b = await body(req);
    if (!igual(await sha256(String(b.clave || "")), await sha256(env.ADMIN_CLAVE))) return err("Esa no es la contraseña.", 401);
    const token = randomToken();
    await env.DB.prepare("INSERT INTO sesiones_admin (token_hash, creada) VALUES (?, ?)").bind(await sha256(token), Date.now()).run();
    return json({ ok: true }, 200, { "set-cookie": `${COOKIE}=${token}; Path=/; HttpOnly; Secure; SameSite=Strict; Max-Age=${30 * 86400}` });
  }

  if (!(await esAdmin(env, req))) return err("Entra otra vez al portal.", 401);
  // Contra páginas ajenas que intenten mandar cosas al portal.
  if (m !== "GET" && req.headers.get("x-fitotv") !== "1") return err("Petición no válida.", 403);
  const now = Date.now();

  if (p.startsWith("/admin/api/canales") || p.startsWith("/admin/api/categorias")) {
    const r = await canalesApi(req, env, url, now, { json, err, body, demasiados, pedirLista });
    // Cambió algún canal: que GitHub vuelva a buscar sus guías y logos ya (no en 3 horas).
    if (r && m !== "GET" && r.status < 300 && !p.endsWith("/probar")) await dispararGuias(env, now);
    if (r) return r;
  }
  if (/^\/admin\/api\/(peliculas|series|temporadas|episodios|vod)(\/|$)/.test(p)) {
    const r = await vodApi(req, env, url, now, { json, err, body, demasiados });
    if (r) return r;
  }
  if (p.startsWith("/admin/api/push")) {
    const r = await pushApi(req, env, url, now, { json, err, body });
    if (r) return r;
  }
  if (p.startsWith("/admin/api/guias")) {
    const r = await guiasAdmin(req, env, url, now, { json, err, body });
    if (r) return r;
  }
  // El Top 10 como lo ven las teles (con cuántos perfiles vieron cada título).
  if (p === "/admin/api/top10" && m === "GET") return json(await top10Admin(env, now));
  if (p.startsWith("/admin/api/eventos")) {
    const r = await eventosApi(req, env, url, now, { json, err, body });
    if (r) return r;
  }
  // Hoja de Google y tu proveedor (nombre y liga de su portal).
  if (p.startsWith("/admin/api/hoja") || p === "/admin/api/proveedor") {
    const r = await hojaAdmin(req, env, url, now, { json, err, body });
    if (r) return r;
  }
  if (p.startsWith("/admin/api/fuentes") || /^\/admin\/api\/usuarios\/[\w-]+\/contenido(\/ver)?$/.test(p)) {
    const r = await fuentesApi(req, env, url, now, { json, err, body });
    // Si cambiaste los datos de su línea, su acceso sigue a la línea nueva (si tiene «Igual que su línea»).
    const deUsuario = p.match(/^\/admin\/api\/usuarios\/([\w-]+)\/contenido$/);
    if (r && deUsuario && m !== "GET" && r.ok) await alinearConLinea(env, deUsuario[1], now).catch(() => {});
    if (r) return r;
  }

  if (p === "/admin/api/salir" && m === "POST") {
    const c = (req.headers.get("cookie") || "").match(new RegExp(`(?:^|;\\s*)${COOKIE}=([^;]+)`));
    if (c) await env.DB.prepare("DELETE FROM sesiones_admin WHERE token_hash = ?").bind(await sha256(c[1])).run();
    return json({ ok: true }, 200, { "set-cookie": `${COOKIE}=; Path=/; HttpOnly; Secure; SameSite=Strict; Max-Age=0` });
  }

  // Tu foto del portal (arriba a la derecha): uno de los perfiles de la tele o una foto tuya, achicada en el navegador.
  if (p === "/admin/api/foto" && m === "GET") {
    const img = (await env.DB.prepare("SELECT valor FROM ajustes WHERE clave = 'admin_foto_img'").first())?.valor;
    const f = String(img || "").match(/^data:(image\/(?:webp|jpeg|png));base64,([A-Za-z0-9+/=]+)$/);
    if (!f) return err("Todavía no subes una foto.", 404);
    return new Response(Uint8Array.from(atob(f[2]), (c) => c.charCodeAt(0)), { headers: { "content-type": f[1], "cache-control": "private, max-age=31536000, immutable" } });
  }
  if (p === "/admin/api/foto" && m === "POST") {
    const tipo = (req.headers.get("content-type") || "").split(";")[0].trim();
    const poner = (k, v) => env.DB.prepare("INSERT INTO ajustes (clave, valor) VALUES (?, ?) ON CONFLICT(clave) DO UPDATE SET valor = excluded.valor").bind(k, v);
    if (/^image\/(webp|jpeg|png)$/.test(tipo)) {
      const b = new Uint8Array(await req.arrayBuffer());
      if (!b.length) return err("No llegó la foto. Vuelve a intentar.");
      if (b.length > 300e3) return err("La foto sigue muy pesada; prueba con otra.");
      let bin = "";
      for (let i = 0; i < b.length; i += 0x8000) bin += String.fromCharCode(...b.subarray(i, i + 0x8000));
      const v = String(now);
      await env.DB.batch([poner("admin_foto_img", `data:${tipo};base64,${btoa(bin)}`), poner("admin_foto_v", v), env.DB.prepare("DELETE FROM ajustes WHERE clave = 'admin_foto_avatar'")]);
      return json({ foto: { subida: v } });
    }
    const b = await body(req);
    if (!AVATARES.includes(b.avatar)) return err("Elige uno de los perfiles de la tele.");
    await env.DB.batch([poner("admin_foto_avatar", b.avatar), env.DB.prepare("DELETE FROM ajustes WHERE clave IN ('admin_foto_img', 'admin_foto_v')")]);
    return json({ foto: { avatar: b.avatar } });
  }

  if (p === "/admin/api/inicio" && m === "GET") {
    // Todo se pregunta al mismo tiempo (antes era una pregunta tras otra): mismas respuestas, más rápido.
    // La lista «Canales» se asegura antes de leer las listas, como siempre.
    const todas = (q) => env.DB.prepare(q).all().then((r) => r.results);
    const [usuarios, teles, sel, listas, externas, bienvenida, mensajes, menu, fuentes, prov, hoja, foto] = await Promise.all([
      todas("SELECT * FROM usuarios ORDER BY creado DESC"),
      todas("SELECT usuario_id, nombre, viendo, vista FROM teles"),
      todas("SELECT usuario_id, lista_id FROM usuario_listas"),
      asegurarListaCanales(env, url, now).then(() => todas("SELECT * FROM listas ORDER BY orden, creada")),
      resumenesContenido(env, now),
      formasBienvenida(env),
      nuevosMensajes(env),
      menuPropio(env),
      fuentesActivas(env),
      proveedor(env),
      estadoHoja(env),
      todas("SELECT clave, valor FROM ajustes WHERE clave IN ('admin_foto_avatar', 'admin_foto_v')"),
    ]);
    const out = usuarios.map((u) => {
      const ts = teles.filter((t) => t.usuario_id === u.id);
      const viendo = ts.filter((t) => t.viendo && t.vista > now - 3 * 60_000);
      return resumenUsuario(u, {
        conectadas: ts.length,
        viendo: viendo.map((t) => t.nombre),
        // Qué está viendo cada tele (para la tarjetita de Usuarios).
        viendoQue: viendo.map((t) => ({ tele: t.nombre, que: t.viendo })),
        listas: u.todas_listas ? null : sel.filter((s) => s.usuario_id === u.id).map((s) => s.lista_id),
        contenido: externas[u.id] || null,
      });
    });
    const fa = Object.fromEntries(foto.map((x) => [x.clave, x.valor]));
    return json({ usuarios: out, listas, whatsapp: waListo(env), bienvenida, mensajes, ahora: now, menu, fuentes, proveedor: prov, hoja, foto: fa.admin_foto_avatar ? { avatar: fa.admin_foto_avatar } : fa.admin_foto_v ? { subida: fa.admin_foto_v } : null });
  }

  if (p === "/admin/api/usuarios" && m === "POST") {
    const b = await body(req);
    const nombre = String(b.nombre || "").trim().slice(0, 60);
    if (!nombre) return err("Escribe el nombre.");
    let usuario = String(b.usuario || "").trim().toLowerCase().replace(/[^a-z0-9._-]/g, "") || usuarioDe(nombre);
    if (await env.DB.prepare("SELECT 1 FROM usuarios WHERE usuario = ?").bind(usuario).first()) {
      if (b.usuario) return err("Ese usuario ya existe. Escoge otro.", 409);
      for (let i = 2; ; i++) {
        if (!(await env.DB.prepare("SELECT 1 FROM usuarios WHERE usuario = ?").bind(usuario + i).first())) { usuario += i; break; }
      }
    }
    const clave = String(b.clave || "").trim() || claveNueva();
    // Acceso a una fuente autenticada (opcional): se revisa antes de crear al usuario.
    const externa = b.contenido ? await validarContenido(env, b.contenido, "") : null;
    if (externa?.error) return err(externa.error);
    const sal = randomToken();
    const id = crypto.randomUUID();
    const prueba = b.acceso === "prueba" ? 1 : 0;
    const ilimitado = b.acceso === "ilimitado" ? 1 : 0;
    const vence = prueba || ilimitado ? null : sumar(now, b.acceso || "1m");
    const todas = b.listas === "todas" || !Array.isArray(b.listas) ? 1 : 0;
    await env.DB.prepare(
      "INSERT INTO usuarios (id, nombre, usuario, telefono, avisos, clave_hash, clave_sal, cambiar_clave, estado, prueba, prueba_inicio, vence, ilimitado, teles, todas_listas, peliculas, creado) VALUES (?, ?, ?, ?, ?, ?, ?, 1, 'activo', ?, ?, ?, ?, ?, ?, 0, ?)",
    ).bind(id, nombre, usuario, telefono(b.telefono), b.avisos === false ? 0 : 1, await hashClave(clave, sal), sal, prueba, prueba ? now : null, vence, ilimitado, Number(b.teles) || TELES_NUEVA, todas, now).run();
    if (!todas) for (const l of b.listas) await env.DB.prepare("INSERT OR IGNORE INTO usuario_listas (usuario_id, lista_id) VALUES (?, ?)").bind(id, String(l)).run();
    let u = await env.DB.prepare("SELECT * FROM usuarios WHERE id = ?").bind(id).first();
    if (externa) {
      await guardarContenido(env, u, externa, now);
      // «Igual que su línea»: prendido en las cuentas nuevas con línea (menos si elegiste Ilimitado). Si ya se sabe
      // la fecha de su línea (escrita, leída o preguntada ahorita a la fuente), su acceso es esa desde el principio.
      if (!ilimitado) {
        if (!externa.vence) await revisarCuentas(env, now, id).catch(() => {});
        const lv = (await env.DB.prepare("SELECT c.vence FROM cuentas_externas c JOIN usuarios x ON x.cuenta_externa_id = c.id WHERE x.id = ?").bind(id).first())?.vence;
        if (lv) await env.DB.prepare("UPDATE usuarios SET sigue_linea = 1, vence = ?, prueba = 0, prueba_inicio = NULL WHERE id = ?").bind(lv, id).run();
        else await env.DB.prepare("UPDATE usuarios SET sigue_linea = 1 WHERE id = ?").bind(id).run();
      }
      u = await env.DB.prepare("SELECT * FROM usuarios WHERE id = ?").bind(id).first();
    }
    await avisar(env, u, "bienvenida", await datosAviso(env, u, "bienvenida", { clave }), `bienvenida-${id}`);
    await mandarPendientes(env).catch(() => {});
    return json({ id, usuario, clave });
  }

  let mm = p.match(/^\/admin\/api\/usuarios\/([\w-]+)$/);
  if (mm && m === "GET") {
    const u = await env.DB.prepare("SELECT * FROM usuarios WHERE id = ?").bind(mm[1]).first();
    if (!u) return err("No existe ese usuario.", 404);
    const teles = (await env.DB.prepare("SELECT id, nombre, modelo, creada, vista, viendo FROM teles WHERE usuario_id = ? ORDER BY vista DESC").bind(u.id).all()).results
      .map((t) => ({ ...t, viendo: t.viendo && t.vista > now - 3 * 60_000 ? t.viendo : "" }));
    const perfiles = (await env.DB.prepare("SELECT id, nombre, avatar, infantil FROM perfiles WHERE usuario_id = ? AND borrado = 0 ORDER BY creado").bind(u.id).all()).results;
    const todos = (await env.DB.prepare("SELECT id, tipo, datos, programado, estado, enviado, error FROM avisos WHERE usuario_id = ? ORDER BY programado DESC LIMIT 30").bind(u.id).all()).results;
    const avisos = todos.filter((a) => a.tipo !== "clave")
      .map((a) => {
        const d = JSON.parse(a.datos);
        const texto = AVISOS[a.tipo]?.texto(d) || "";
        return { ...a, datos: undefined, titulo: AVISOS[a.tipo]?.titulo || a.tipo, texto, manual: `https://wa.me/${telefono(u.telefono)}?text=${encodeURIComponent(texto)}` };
      });
    // Su contraseña: si ya le llegó, quién se la mandó, o si ya entró y puso la suya.
    let contrasena = null;
    const reg = todos.find((a) => a.tipo === "bienvenida" || a.tipo === "clave");
    if (!u.cambiar_clave) contrasena = { estado: "lista" };
    else if (reg) {
      const d = JSON.parse(reg.datos);
      if (d.claveEnviada) contrasena = { estado: "enviada", por: d.claveEnviadaPor || "tu", cuando: d.claveEnviada };
      else if (claveVigente(d) && (reg.tipo === "clave" || ["enviado", "leido"].includes(reg.estado))) {
        const msj = `Hola ${u.nombre.split(" ")[0]}, tu contraseña de FitoTV es ${d.clave}. Entra con tu usuario ${u.usuario}; la primera vez, tu tele te pide poner una tuya.`;
        contrasena = { estado: "pendiente", id: reg.id, manual: u.telefono ? `https://wa.me/${telefono(u.telefono)}?text=${encodeURIComponent(msj)}` : "", porRespuesta: !!d.porRespuesta && !!u.telefono && !!u.avisos && waListo(env) };
      } else if (claveVigente(d)) contrasena = { estado: "con_bienvenida" };
    }
    const listas = u.todas_listas ? null : (await env.DB.prepare("SELECT lista_id FROM usuario_listas WHERE usuario_id = ?").bind(u.id).all()).results.map((r) => r.lista_id);
    // Los recordatorios que vienen.
    const a = acceso(u);
    const proximos = [];
    if (a.ok && !a.prueba && a.hasta) for (const dias of [7, 1]) if (a.hasta - dias * DIA > now) proximos.push({ tipo: "recordatorio", titulo: "Recordatorio", programado: a.hasta - dias * DIA, estado: "programado", dias });
    return json({ usuario: resumenUsuario(u, { listas }), teles, perfiles, maxPerfiles: MAX_PERFILES, avisos, proximos, contrasena, whatsapp: waListo(env), contenido: await resumenContenido(env, u, now) });
  }

  if (mm && m === "DELETE") {
    // Borrar para siempre: hay que escribir su usuario para confirmar.
    const b = await body(req);
    const u = await env.DB.prepare("SELECT * FROM usuarios WHERE id = ?").bind(mm[1]).first();
    if (!u) return err("No existe ese usuario.", 404);
    if (String(b.confirmar || "").trim().toLowerCase() !== u.usuario) return err(`Escribe ${u.usuario} para confirmar.`);
    await env.DB.batch([
      env.DB.prepare("DELETE FROM perfil_datos WHERE perfil_id IN (SELECT id FROM perfiles WHERE usuario_id = ?)").bind(u.id),
      env.DB.prepare("DELETE FROM perfiles WHERE usuario_id = ?").bind(u.id),
      env.DB.prepare("DELETE FROM teles WHERE usuario_id = ?").bind(u.id),
      env.DB.prepare("DELETE FROM codigos_tele WHERE usuario_id = ?").bind(u.id),
      env.DB.prepare("DELETE FROM usuario_listas WHERE usuario_id = ?").bind(u.id),
      env.DB.prepare("DELETE FROM avisos WHERE usuario_id = ?").bind(u.id),
      // Sus mensajes de WhatsApp también se van.
      env.DB.prepare("DELETE FROM mensajes WHERE usuario_id = ? OR (telefono != '' AND telefono = ?)").bind(u.id, claveTel(u.telefono)),
      env.DB.prepare("DELETE FROM reproducciones WHERE usuario_id = ?").bind(u.id),
      env.DB.prepare("DELETE FROM cuentas_externas WHERE usuario_id = ?").bind(u.id),
      env.DB.prepare("DELETE FROM usuarios WHERE id = ?").bind(u.id),
    ]);
    return json({ ok: true });
  }

  if (mm && m === "PATCH") {
    const b = await body(req);
    const u = await env.DB.prepare("SELECT * FROM usuarios WHERE id = ?").bind(mm[1]).first();
    if (!u) return err("No existe ese usuario.", 404);
    const nombre = b.nombre != null ? String(b.nombre).trim().slice(0, 60) || u.nombre : u.nombre;
    const nu = { ...u, nombre, telefono: b.telefono != null ? telefono(b.telefono) : u.telefono, avisos: b.avisos != null ? (b.avisos ? 1 : 0) : u.avisos };
    await env.DB.prepare("UPDATE usuarios SET nombre = ?, telefono = ?, avisos = ?, teles = ? WHERE id = ?")
      .bind(nombre, nu.telefono, nu.avisos,
        b.teles != null ? Math.max(1, Math.min(6, Number(b.teles) || u.teles)) : u.teles, u.id).run();
    // Le acabas de poner WhatsApp (o lo cambiaste): le llega «desde hoy tus avisos te llegan por este número».
    const antes = u.telefono && u.avisos ? telefono(u.telefono) : "";
    if (nu.telefono && nu.avisos && telefono(nu.telefono) !== antes && u.estado !== "baja") {
      await avisar(env, nu, "avisos_activos", { nombre: nombre.split(" ")[0] }, `avisos_activos-${u.id}-${now}`);
    }
    return json({ ok: true });
  }

  mm = p.match(/^\/admin\/api\/usuarios\/([\w-]+)\/(acceso|estado|listas|peliculas|clave)$/);
  if (mm && m === "POST") {
    const u = await env.DB.prepare("SELECT * FROM usuarios WHERE id = ?").bind(mm[1]).first();
    if (!u) return err("No existe ese usuario.", 404);
    const b = await body(req);
    const que = mm[2];

    if (que === "acceso") {
      const a = acceso(u, now);
      if (b.suma === "ilimitado") {
        if (u.ilimitado) return json({ ok: true });
        await env.DB.prepare("UPDATE usuarios SET ilimitado = 1, prueba = 0, prueba_inicio = NULL, vence = NULL WHERE id = ?").bind(u.id).run();
        await avisar(env, u, "ilimitado", await datosAviso(env, u, "ilimitado"), `ilimitado-${u.id}-${now}`);
        await mandarPendientes(env).catch(() => {});
      } else if (b.suma === "prueba") {
        if (a.ok && !a.prueba && a.hasta) {
          await env.DB.prepare("UPDATE usuarios SET vence = ? WHERE id = ?").bind(a.hasta + PRUEBA, u.id).run();
        } else {
          await env.DB.prepare("UPDATE usuarios SET prueba = 1, prueba_inicio = ?, vence = NULL, ilimitado = 0, estado = 'activo' WHERE id = ?").bind(now, u.id).run();
        }
      } else if (b.sigue != null) {
        await env.DB.prepare("UPDATE usuarios SET sigue_linea = ? WHERE id = ?").bind(b.sigue ? 1 : 0, u.id).run();
        if (b.sigue) await alinearConLinea(env, u.id, now);
      } else if (b.fecha != null) {
        // La fecha exacta, escrita a mano (para corregir o quitar días): hasta esa hora de ese día en México (sin hora, 23:59).
        // No manda WhatsApp; los recordatorios se acomodan solos a la fecha nueva.
        const f = String(b.fecha).match(/^(\d{4})-(\d{2})-(\d{2})$/);
        if (!f) return err("Escribe una fecha válida.");
        const h = String(b.hora || "23:59").match(/^(\d{1,2}):(\d{2})$/);
        if (!h || +h[1] > 23 || +h[2] > 59) return err("Escribe una hora válida.");
        const vence = Date.UTC(+f[1], +f[2] - 1, +f[3], +h[1] + 6, +h[2]);
        if (u.prueba) {
          // Si está a prueba sigue a prueba: solo cambia la hora en que termina.
          await env.DB.prepare("UPDATE usuarios SET prueba_inicio = ?, estado = 'activo' WHERE id = ?").bind(vence - PRUEBA, u.id).run();
        } else {
          await env.DB.prepare("UPDATE usuarios SET vence = ?, prueba = 0, prueba_inicio = NULL, ilimitado = 0 WHERE id = ?").bind(vence, u.id).run();
        }
      } else {
        // Se suma a lo que ya tiene; si ya venció (o estaba a prueba o era ilimitado), desde hoy.
        const desde = a.ok && !a.prueba && a.hasta ? a.hasta : now;
        const vence = sumar(desde, b.suma);
        await env.DB.prepare("UPDATE usuarios SET vence = ?, prueba = 0, prueba_inicio = NULL, ilimitado = 0 WHERE id = ?").bind(vence, u.id).run();
        const nu = { ...u, vence, prueba: 0, ilimitado: 0 };
        await anotarRenovacion(env, u.id, vence, now);
        await avisar(env, nu, "renovacion", await datosAviso(env, nu, "renovacion"), `renovacion-${u.id}-${vence}`);
        await mandarPendientes(env).catch(() => {});
      }
      return json({ ok: true });
    }

    if (que === "estado") {
      const estado = String(b.estado);
      if (!["activo", "pausado", "baja"].includes(estado)) return err("Estado no válido.");
      if (estado === u.estado) return json({ ok: true });
      await env.DB.prepare("UPDATE usuarios SET estado = ? WHERE id = ?").bind(estado, u.id).run();
      const tipo = estado === "pausado" ? "pausa" : estado === "baja" ? "baja" : "reactivacion";
      await avisar(env, u, tipo, await datosAviso(env, u, tipo), `${tipo}-${u.id}-${now}`);
      if (estado === "baja") await env.DB.prepare("DELETE FROM teles WHERE usuario_id = ?").bind(u.id).run();
      await mandarPendientes(env).catch(() => {});
      return json({ ok: true });
    }

    if (que === "listas") {
      const todas = b.todas ? 1 : 0;
      await env.DB.prepare("UPDATE usuarios SET todas_listas = ? WHERE id = ?").bind(todas, u.id).run();
      await env.DB.prepare("DELETE FROM usuario_listas WHERE usuario_id = ?").bind(u.id).run();
      if (!todas) for (const l of b.listas || []) await env.DB.prepare("INSERT OR IGNORE INTO usuario_listas (usuario_id, lista_id) VALUES (?, ?)").bind(u.id, String(l)).run();
      return json({ ok: true });
    }

    // «Películas del portal»: prendido, ve en sus teles lo que subes al portal; apagado, no.
    if (que === "peliculas") {
      await env.DB.prepare("UPDATE usuarios SET peliculas = ? WHERE id = ?").bind(b.on ? 1 : 0, u.id).run();
      return json({ ok: true, peliculas: !!b.on });
    }

    if (que === "clave") {
      const clave = claveNueva();
      const sal = randomToken();
      await env.DB.prepare("UPDATE usuarios SET clave_hash = ?, clave_sal = ?, cambiar_clave = 1 WHERE id = ?").bind(await hashClave(clave, sal), sal, u.id).run();
      await olvidarIntentos(env, "u:" + u.usuario, "olvide:" + u.usuario, "cuenta-clave:" + u.id);
      await env.DB.prepare("DELETE FROM teles WHERE usuario_id = ?").bind(u.id).run();
      // Se guarda como «contraseña por mandar»: le llega sola si escribe a FitoTV, o se la mandas tú (no sale como aviso).
      await env.DB.prepare("INSERT INTO avisos (id, usuario_id, tipo, clave, datos, programado, estado) VALUES (?, ?, 'clave', ?, ?, ?, 'nota')")
        .bind(crypto.randomUUID(), u.id, `clave-${u.id}-${now}`, JSON.stringify({ nombre: u.nombre.split(" ")[0], usuario: u.usuario, clave, porRespuesta: true }), now).run();
      return json({ clave, mensaje: `Hola ${u.nombre.split(" ")[0]}, tu nueva contraseña de FitoTV es ${clave}. Tu usuario sigue siendo ${u.usuario}.`, telefono: telefono(u.telefono) });
    }
  }

  mm = p.match(/^\/admin\/api\/teles\/([\w-]+)$/);
  if (mm && m === "DELETE") {
    await env.DB.prepare("DELETE FROM teles WHERE id = ?").bind(mm[1]).run();
    return json({ ok: true });
  }

  if (p === "/admin/api/listas" && m === "POST") {
    const b = await body(req);
    const nombre = String(b.nombre || "").trim().slice(0, 60);
    const link = String(b.url || "").trim();
    if (!nombre || !/^https?:\/\//i.test(link)) return err("Pon un nombre y un link que empiece con http.");
    const id = crypto.randomUUID();
    const orden = (await env.DB.prepare("SELECT COALESCE(MAX(orden), 0) + 1 AS o FROM listas").first()).o;
    await env.DB.prepare("INSERT INTO listas (id, nombre, url, publicada, orden, creada, roku) VALUES (?, ?, ?, ?, ?, ?, ?)")
      .bind(id, nombre, link, b.publicada === false ? 0 : 1, orden, now, b.roku === true ? 1 : 0).run();
    const r = await revisarLista(env, { id, url: link, canales: 0 }, true);
    return json({ id, ...r });
  }

  mm = p.match(/^\/admin\/api\/listas\/([\w-]+)$/);
  if (mm && m === "PATCH") {
    const b = await body(req);
    const l = await env.DB.prepare("SELECT * FROM listas WHERE id = ?").bind(mm[1]).first();
    if (!l) return err("No existe esa lista.", 404);
    const link = b.url != null ? String(b.url).trim() : l.url;
    if (!/^https?:\/\//i.test(link)) return err("El link debe empezar con http.");
    await env.DB.prepare("UPDATE listas SET nombre = ?, url = ?, publicada = ?, roku = ? WHERE id = ?")
      .bind(b.nombre != null ? String(b.nombre).trim().slice(0, 60) || l.nombre : l.nombre, link, b.publicada != null ? (b.publicada ? 1 : 0) : l.publicada,
        b.roku != null ? (b.roku ? 1 : 0) : l.roku, l.id).run();
    if (link !== l.url) await revisarLista(env, { ...l, url: link }, true);
    return json({ ok: true });
  }
  if (mm && m === "DELETE") {
    await env.DB.prepare("DELETE FROM listas WHERE id = ?").bind(mm[1]).run();
    await env.DB.prepare("DELETE FROM usuario_listas WHERE lista_id = ?").bind(mm[1]).run();
    return json({ ok: true });
  }
  mm = p.match(/^\/admin\/api\/listas\/([\w-]+)\/revisar$/);
  if (mm && m === "POST") {
    const l = await env.DB.prepare("SELECT * FROM listas WHERE id = ?").bind(mm[1]).first();
    if (!l) return err("No existe esa lista.", 404);
    return json(await revisarLista(env, l));
  }

  if (p.startsWith("/admin/api/mensajes") || p.startsWith("/admin/api/whatsapp")) {
    const r = await whatsappApi(req, env, url, now, { json, err, body, demasiados, AVISOS });
    if (r) return r;
  }

  if (p === "/admin/api/avisos" && m === "GET") {
    const activos = await avisosActivos(env);
    const desde = now - 30 * DIA;
    const mes = (await env.DB.prepare("SELECT COUNT(*) AS n FROM avisos WHERE estado IN ('enviado', 'leido') AND enviado > ?").bind(desde).first()).n;
    const pendientes = (await env.DB.prepare("SELECT COUNT(*) AS n FROM avisos WHERE estado = 'pendiente'").first()).n;
    const ejemplo = EJEMPLO_AVISO;
    return json({
      whatsapp: waListo(env),
      numero: env.WA_NUMERO || "",
      mes, pendientes,
      tipos: Object.entries(AVISOS).map(([tipo, a]) => ({ tipo, titulo: a.titulo, cuando: a.cuando, activo: activos[tipo], ejemplo: a.texto(ejemplo), plantilla: plantillaDe(tipo) })),
    });
  }
  mm = p.match(/^\/admin\/api\/avisos\/(\w+)$/);
  if (mm && m === "PATCH" && AVISOS[mm[1]]) {
    const b = await body(req);
    await env.DB.prepare("INSERT INTO avisos_config (tipo, activo) VALUES (?, ?) ON CONFLICT(tipo) DO UPDATE SET activo = excluded.activo")
      .bind(mm[1], b.activo ? 1 : 0).run();
    return json({ ok: true });
  }
  mm = p.match(/^\/admin\/api\/avisos\/([\w-]+)\/hecho$/);
  if (mm && m === "POST") {
    // Lo mandaste tú desde tu WhatsApp (la bienvenida a mano lleva su contraseña).
    await env.DB.prepare("UPDATE avisos SET estado = 'enviado', enviado = ?, error = NULL WHERE id = ?").bind(now, mm[1]).run();
    await marcarClaveEnviada(env, mm[1], "tu", now);
    return json({ ok: true });
  }
  mm = p.match(/^\/admin\/api\/avisos\/([\w-]+)\/clave-enviada$/);
  if (mm && m === "POST") {
    await marcarClaveEnviada(env, mm[1], "tu", now);
    return json({ ok: true });
  }

  return err("No encontrado", 404);
}

// GitHub prepara las guías de estas listas (ver .github/scripts/guias_listas.py).
/** GitHub cuenta lo que pudo bajar de cada lista (por el código de su dirección, nunca la dirección). */
async function estadoDesdeGuias(req, env) {
  const auth = req.headers.get("authorization") || "";
  if (!env.GUIA_TOKEN || !igual(auth, `Bearer ${env.GUIA_TOKEN}`)) return err("No autorizado", 401);
  const b = await body(req);
  const reportes = new Map((Array.isArray(b.listas) ? b.listas.slice(0, 300) : []).map((x) => [String(x.codigo), x]));
  const listas = (await env.DB.prepare("SELECT id, url FROM listas").all()).results.filter((l) => porFuera(l.url));
  const t = Date.now();
  const st = [];
  for (const l of listas) {
    const r = reportes.get((await sha256(l.url)).slice(0, 24));
    if (!r) continue;
    const n = Math.max(0, Math.floor(Number(r.canales) || 0));
    st.push(env.DB.prepare("UPDATE listas SET estado = ?, canales = CASE WHEN ? > 0 THEN ? ELSE canales END, revisada = ?, revisada_por = 'github' WHERE id = ?")
      .bind(n > 0 && !r.error ? "funciona" : "no responde", n, n, t, l.id));
  }
  if (st.length) await env.DB.batch(st);
  return json({ ok: true, actualizadas: st.length });
}

/**
 * GitHub (cada 3 horas) cuenta lo que encontró para cada canal de la lista de FitoTV: su guía (por el
 * nombre o por su TVG-ID) y su logo real. Llega por un código de la dirección de cada canal, nunca la dirección.
 */
async function canalesDesdeGuias(req, env) {
  const auth = req.headers.get("authorization") || "";
  if (!env.GUIA_TOKEN || !igual(auth, `Bearer ${env.GUIA_TOKEN}`)) return err("No autorizado", 401);
  const b = await body(req);
  const res = new Map((Array.isArray(b.canales) ? b.canales.slice(0, 5000) : []).map((x) => [String(x?.h || ""), x]));
  const t = Date.now();
  const st = [];
  for (const c of (await env.DB.prepare("SELECT id, url FROM canales").all()).results) {
    const x = res.get((await sha256(String(c.url || "").trim())).slice(0, 24));
    if (!x) continue;
    const logo = typeof x.logo === "string" && /^https?:\/\/\S+$/i.test(x.logo.trim()) && x.logo.length <= 2000 ? x.logo.trim() : null;
    const txt = (v, n) => (typeof v === "string" && v.trim() ? v.replace(/[\u0000-\u001f\u007f]+/g, " ").trim().slice(0, n) : null);
    st.push(env.DB.prepare("UPDATE canales SET logo_auto = ?, guia_auto = ?, guia_fuente = ?, guia_como = ?, auto_revisado = ? WHERE id = ?")
      .bind(logo, txt(x.guia, 160), txt(x.fuente, 60), x.como === "tvg" || x.como === "nombre" ? x.como : null, t, c.id));
  }
  if (st.length) await env.DB.batch(st);
  return json({ ok: true, actualizados: st.length });
}

async function listasParaGuias(req, env) {
  const auth = req.headers.get("authorization") || "";
  if (!env.GUIA_TOKEN || !igual(auth, `Bearer ${env.GUIA_TOKEN}`)) return err("No autorizado", 401);
  const rows = (await env.DB.prepare("SELECT url FROM listas WHERE publicada = 1").all()).results;
  return new Response(rows.map((r) => r.url).join("\n"), { headers: { "content-type": "text/plain; charset=utf-8", "cache-control": "no-store" } });
}

// ---------------------------------------------------------------- igual que su línea

/**
 * «Igual que su línea»: el acceso a SAGA+ copia la fecha y hora de la línea de su proveedor. Si la línea se
 * alarga más de un día (renovaste en tu proveedor), le llega su WhatsApp de renovación. [usuarioId] null: todos.
 */
export async function alinearConLinea(env, usuarioId = null, now = Date.now()) {
  const filas = (await env.DB.prepare(
    `SELECT u.*, c.vence AS linea_vence FROM usuarios u JOIN cuentas_externas c ON c.id = u.cuenta_externa_id
     WHERE u.sigue_linea = 1 AND u.estado != 'baja' AND c.vence IS NOT NULL
       AND (u.vence IS NULL OR u.vence != c.vence OR u.prueba = 1 OR u.ilimitado = 1)${usuarioId ? " AND u.id = ?" : ""}`,
  ).bind(...(usuarioId ? [usuarioId] : [])).all()).results;
  for (const u of filas) {
    const antes = u.prueba || u.ilimitado ? null : u.vence;
    await env.DB.prepare("UPDATE usuarios SET vence = ?, prueba = 0, prueba_inicio = NULL, ilimitado = 0 WHERE id = ?").bind(u.linea_vence, u.id).run();
    if (antes && u.linea_vence > antes + DIA && u.linea_vence > now) {
      const nu = { ...u, vence: u.linea_vence, prueba: 0, ilimitado: 0 };
      await anotarRenovacion(env, u.id, u.linea_vence, now);
      await avisar(env, nu, "renovacion", await datosAviso(env, nu, "renovacion"), `renovacion-${u.id}-${u.linea_vence}`);
    }
  }
  if (filas.length) await mandarPendientes(env).catch(() => {});
}

// ---------------------------------------------------------------- cada 15 minutos

export async function tareas(env, now = Date.now()) {
  // Recordatorios 7 días y 1 día antes de vencer.
  const porVencer = (await env.DB.prepare("SELECT * FROM usuarios WHERE estado = 'activo' AND prueba = 0 AND vence > ? AND vence <= ?")
    .bind(now, now + 7 * DIA).all()).results;
  for (const u of porVencer) {
    for (const dias of [7, 1]) {
      if (u.vence - now <= dias * DIA && u.vence - now > (dias === 7 ? 1 : 0) * DIA) {
        await avisar(env, u, "recordatorio", await datosAviso(env, u, "recordatorio"), `recordatorio-${dias}-${u.id}-${u.vence}`);
      }
    }
  }
  // Pruebas que ya terminaron.
  const pruebas = (await env.DB.prepare("SELECT * FROM usuarios WHERE estado = 'activo' AND prueba = 1 AND prueba_inicio IS NOT NULL AND prueba_inicio <= ?")
    .bind(now - PRUEBA).all()).results;
  for (const u of pruebas) await avisar(env, u, "fin_prueba", await datosAviso(env, u, "fin_prueba"), `fin_prueba-${u.id}-${u.prueba_inicio}`);

  await mandarPendientes(env);
  // WhatsApp: lo que te escribieron y tu resumen de los que vencen.
  await whatsappEnTareas(env, AVISOS, now);

  // Revisar las listas cada 4 horas (unas cuantas por vuelta).
  // Las de IP o puerto propio no: esas las revisa GitHub.
  const listas = (await env.DB.prepare("SELECT * FROM listas WHERE revisada IS NULL OR revisada < ? ORDER BY revisada LIMIT 30").bind(now - 4 * HORA).all()).results
    .filter((l) => !porFuera(l.url)).slice(0, 3);
  for (const l of listas) await revisarLista(env, l);

  await env.DB.prepare("DELETE FROM intentos WHERE desde < ?").bind(now - DIA).run();
  await env.DB.prepare("DELETE FROM codigos_tele WHERE creado < ?").bind(now - HORA).run();
  // Las teles que dejaron de mandar su latido ya no cuentan como reproduciendo.
  await limpiarReproducciones(env, now);
  // Las cuentas de las fuentes: vencimiento con hora y estado, sin esperar a la tele.
  await revisarCuentas(env, now).catch(() => {});
  await alinearConLinea(env, null, now).catch(() => {});
  // Hoja de Google: quién vio algo hoy (para «Cómo va la semana»).
  await actividadEnTareas(env, now).catch(() => {});

  // Guías al día: cada 30 min, o ya si cambiaste canales hace poco.
  await guiasEnTareas(env, now);

  // Los eventos que ya pasaron se borran solos.
  await limpiarEventos(env, now);

  // Top 10: una vez al día, desde las 6 de la mañana.
  try {
    await top10EnTareas(env, now);
  } catch (e) {
    console.error("top10:", e.message);
  }

  // Tus notificaciones: quién vence en la semana, una vez al día.
  try {
    await pushEnTareas(env, now);
  } catch (e) {
    console.error("notificaciones:", e.message);
  }
}

export default {
  async fetch(req, env, ctx) {
    const url = new URL(req.url);
    const ip = req.headers.get("cf-connecting-ip") || "local";
    try {
      if (url.pathname.startsWith("/api/")) return await api(req, env, url, ip);
      if (url.pathname.startsWith("/admin/api/")) return await admin(req, env, url, ip);
      if (url.pathname === "/guias/listas.txt") return await listasParaGuias(req, env);
      if (url.pathname === "/guias/fuentes.json") return await fuentesParaGuias(req, env, { json, err, igual });
      if (url.pathname === "/guias/estado" && req.method === "POST") return await estadoDesdeGuias(req, env);
      if (url.pathname === "/guias/canales" && req.method === "POST") return await canalesDesdeGuias(req, env);
      // Hoja de Google: entra con su propia llave, solo lee.
      if (url.pathname === "/hoja/datos") return await hojaDatos(req, env, url, ip, { json, err, igual, demasiados, acceso });
      if (url.pathname === "/whatsapp") return await webhookWhatsApp(req, env, url, { json, igual, AVISOS });
      // Mi cuenta: el portal de tus amigos (su vigencia, contraseña, perfiles y teles).
      if (url.pathname === "/cuenta" || url.pathname.startsWith("/cuenta/")) {
        return await cuentaPortal(req, env, url, ip, { json, err, html, body, sha256, randomToken, hashClave, igual, demasiados, avisoIntentos, olvidarIntentos, acceso, revisarClave, abrirTele, olvidarClave, fecha, sumar, AVISOS, MAX_PERFILES });
      }
      if (url.pathname === "/tele") return html(TELE);
      if (url.pathname === "/privacidad") return html(PRIVACIDAD);
      if (url.pathname.startsWith("/img/") && req.method === "GET") return (await vodImagen(env, url)) || new Response("No encontrado", { status: 404 });
      if (req.method === "GET") {
        const a = archivosPush(url);
        if (a) return a;
      }
      if (url.pathname === "/" || url.pathname === "/index.html") {
        // El navegador guarda el portal y solo pregunta si cambió: si no cambió, ya no lo vuelve a bajar.
        etagPortal ||= `"${(await sha256(PORTAL)).slice(0, 32)}"`;
        if ((req.headers.get("if-none-match") || "").replace(/^W\//, "") === etagPortal) return new Response(null, { status: 304, headers: { etag: etagPortal, "cache-control": "no-cache" } });
        const r = html(PORTAL);
        r.headers.set("cache-control", "no-cache");
        r.headers.set("etag", etagPortal);
        return r;
      }
      return new Response("No encontrado", { status: 404 });
    } catch (e) {
      console.error(e);
      return err("Algo falló en el servidor. Vuelve a intentar.", 500);
    }
  },
  async scheduled(event, env, ctx) {
    ctx.waitUntil(tareas(env));
  },
};
