// FitoTV · fuentes autenticadas (fase 3).
// - Fuentes: cada servidor con su autorización (sin ella se puede revisar, pero no asignar a nadie).
// - Cuenta externa de cada usuario: usuario y contraseña de reproducción, máximo de conexiones y vencimiento.
//   La contraseña se guarda cifrada (AES-GCM con el secreto FUENTES_LLAVE del Worker) y ligada a su fila.
// - Reproducciones: cuántas teles reproducen de cada cuenta, con latido cada 30 s y caducidad a los 90 s.
// - El interruptor general (ajuste fuentes_activas): mientras esté apagado, ninguna tele recibe fuentes
//   ni se cuentan reproducciones; todo lo de antes sigue igual.
// Nada de aquí escribe en los registros servidores, usuarios, contraseñas ni direcciones de video.

import { porFuera, urlPublica } from "./canales.js";
import { codigoFuente } from "./fuente_guia.js";
import { getPorSocket } from "./socket_http.js";

export const LATIDO_MS = 30_000;
export const CADUCA_MS = 90_000;
export const MENSAJE_LIMITE = "Has alcanzado el máximo de reproducciones simultáneas de tu cuenta. Finaliza la reproducción en otro dispositivo e inténtalo nuevamente.";
const AUTORIZACIONES = ["prueba", "propia", "contrato"];
const MAX_FUENTE = 10;
const LEER_MS = 8_000;
const HORA_MS = 3_600_000;

// ---------------------------------------------------------------- ajustes

async function ajuste(env, clave, porOmision) {
  const r = await env.DB.prepare("SELECT valor FROM ajustes WHERE clave = ?").bind(clave).first();
  return r ? r.valor : porOmision;
}

async function ponerAjuste(env, clave, valor) {
  await env.DB.prepare("INSERT INTO ajustes (clave, valor) VALUES (?, ?) ON CONFLICT(clave) DO UPDATE SET valor = excluded.valor").bind(clave, valor).run();
}

/** El interruptor general: si está apagado, las teles no reciben fuentes. */
export async function fuentesActivas(env) {
  return (await ajuste(env, "fuentes_activas", "0")) === "1";
}

/** Las fuentes autenticadas también en las teles Roku (la app de la tienda). Apagado si nunca se prendió. */
export async function fuentesRoku(env) {
  return (await ajuste(env, "fuentes_roku", "0")) === "1";
}

/** Todas las listas M3U también en las teles Roku; apagado (si nunca se prendió), solo las marcadas «En Roku». */
export async function listasRoku(env) {
  return (await ajuste(env, "listas_roku", "0")) === "1";
}

/** Películas y Series en el menú del portal (Canales vive en «Listas y Canales»). */
export async function menuPropio(env) {
  return (await ajuste(env, "contenido_propio_visible", "1")) !== "0";
}

// ---------------------------------------------------------------- cifrado

const enc = new TextEncoder();
const dec = new TextDecoder();
const b64 = (u8) => btoa(String.fromCharCode(...u8));
const deB64 = (s) => Uint8Array.from(atob(s), (c) => c.charCodeAt(0));

async function llave(env) {
  if (!env.FUENTES_LLAVE) return null;
  // El secreto puede ser cualquier texto largo: de él sale una llave AES de 256 bits.
  const raw = await crypto.subtle.digest("SHA-256", enc.encode("fitotv-fuentes|" + env.FUENTES_LLAVE));
  return crypto.subtle.importKey("raw", raw, { name: "AES-GCM" }, false, ["encrypt", "decrypt"]);
}

/** Cifra [texto] ligado a [id] (la fila): copiado a otra fila ya no se puede leer. */
export async function cifrar(env, texto, id) {
  const k = await llave(env);
  if (!k) throw new Error("sin llave");
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const ct = new Uint8Array(await crypto.subtle.encrypt({ name: "AES-GCM", iv, additionalData: enc.encode(id) }, k, enc.encode(texto)));
  return `v1.${b64(iv)}.${b64(ct)}`;
}

export async function descifrar(env, s, id) {
  const k = await llave(env);
  if (!k || !s) return null;
  const [v, iv, ct] = String(s).split(".");
  if (v !== "v1" || !iv || !ct) return null;
  try {
    return dec.decode(await crypto.subtle.decrypt({ name: "AES-GCM", iv: deB64(iv), additionalData: enc.encode(id) }, k, deB64(ct)));
  } catch {
    return null;
  }
}

// ---------------------------------------------------------------- utilidades

/** "http://host:puerto/ruta" sin la diagonal del final; null si no es una dirección http(s). */
function servidorDe(s) {
  try {
    const x = new URL(String(s || "").trim());
    if (x.protocol !== "http:" && x.protocol !== "https:") return null;
    if (x.username || x.password || x.search) return null;
    return (x.origin + x.pathname).replace(/\/+$/, "");
  } catch {
    return null;
  }
}

const textoCorto = (s, n) => String(s ?? "").trim().slice(0, n);
const entero = (v, min, max, porOmision) => {
  const n = Math.round(Number(v));
  return Number.isFinite(n) ? Math.max(min, Math.min(max, n)) : porOmision;
};

/** "2026-12-31" (fin de ese día en México), "2026-12-31T20:09" (esa hora en México) o un número en ms; null si viene vacío. */
function venceDe(v) {
  if (v == null || v === "") return null;
  if (typeof v === "number") return v > 0 ? v : null;
  const m = String(v).match(/^(\d{4})-(\d{2})-(\d{2})(?:T(\d{1,2}):(\d{2}))?$/);
  if (!m || (m[4] != null && (+m[4] > 23 || +m[5] > 59))) return undefined;
  // Sin hora: 23:59 en Ciudad de México (UTC-6).
  return m[4] == null ? Date.UTC(+m[1], +m[2] - 1, +m[3], 23 + 6, 59) : Date.UTC(+m[1], +m[2] - 1, +m[3], +m[4] + 6, +m[5]);
}

/** Lo que contesta el proveedor (player_api) a nuestro estado. */
function estadoDe(status) {
  const s = String(status || "").toLowerCase();
  if (s === "active") return "funciona";
  if (s === "expired") return "vencida";
  if (s === "banned" || s === "disabled") return "suspendida";
  return s ? "funciona" : "sin revisar";
}

async function fuente(env, id) {
  return id ? env.DB.prepare("SELECT * FROM fuentes WHERE id = ?").bind(String(id)).first() : null;
}

async function cuentaDe(env, u) {
  return u.cuenta_externa_id ? env.DB.prepare("SELECT * FROM cuentas_externas WHERE id = ?").bind(u.cuenta_externa_id).first() : null;
}

/** Las de una tele cerrada ya no cuentan (JOIN con teles). */
/** Todas las filas que son la misma cuenta del proveedor (por si la fuente deja compartirla). */
async function mismaCuenta(env, c) {
  const r = await env.DB.prepare("SELECT id FROM cuentas_externas WHERE fuente_id = ? AND lower(usuario) = lower(?)").bind(c.fuente_id, c.usuario).all();
  return r.results.map((x) => x.id);
}

async function enUso(env, ids, now, sinTele = null) {
  if (!ids.length) return [];
  const marcas = ids.map(() => "?").join(",");
  const r = await env.DB.prepare(
    `SELECT r.id, r.tele_id, r.contenido, r.inicio, r.latido, t.nombre AS tele, t.modelo AS modelo, p.nombre AS perfil
     FROM reproducciones r JOIN teles t ON t.id = r.tele_id LEFT JOIN perfiles p ON p.id = r.perfil_id AND p.usuario_id = r.usuario_id
     WHERE r.cuenta_externa_id IN (${marcas}) AND r.latido > ? ORDER BY r.inicio`,
  ).bind(...ids, now - CADUCA_MS).all();
  return r.results.filter((x) => x.tele_id !== sinTele);
}

/**
 * ¿El portal le puede preguntar directo? Cloudflare no abre direcciones con IP o puerto propio, y no
 * se pregunta a la red de la casa. localhost solo existe en las pruebas en la compu.
 */
function alcanzable(servidor) {
  try {
    if (new URL(servidor).hostname === "localhost") return true;
  } catch {
    return false;
  }
  return !!urlPublica(servidor) && !porFuera(servidor);
}

/** ¿Se le puede preguntar por socket? Los públicos con IP o puerto propio (fetch no los abre). */
const porSocket = (servidor) => !alcanzable(servidor) && !!urlPublica(servidor);

/**
 * El JSON de player_api (solo la cuenta: nunca video). Con fetch si Cloudflare lo deja; con IP o puerto propio,
 * por socket. Contesta { status, d } o lanza un Error si no contesta.
 */
async function pedirJson(servidor, url) {
  if (porSocket(servidor)) {
    const r = await getPorSocket(url, LEER_MS);
    let d = null;
    try { d = JSON.parse(r.texto); } catch {}
    return { status: r.status, d };
  }
  const ctl = new AbortController();
  const t = setTimeout(() => ctl.abort(), LEER_MS);
  try {
    const res = await fetch(url, { signal: ctl.signal, redirect: "manual", headers: { "user-agent": "FitoTV" } });
    return { status: res.status, d: await res.json().catch(() => null) };
  } finally {
    clearTimeout(t);
  }
}

/** Lee el vencimiento, las conexiones y el estado directo del servidor (si el portal lo alcanza). */
async function leerDeFuente(servidor, usuario, clave) {
  if (!alcanzable(servidor) && !porSocket(servidor)) return { porFuera: true };
  const u = `${servidor}/player_api.php?username=${encodeURIComponent(usuario)}&password=${encodeURIComponent(clave)}`;
  try {
    const { status, d } = await pedirJson(servidor, u);
    if ([401, 403, 404].includes(status)) return { error: "Tu proveedor ya no reconoce esta cuenta: puede que ya haya vencido o que se haya borrado. Revísala en tu panel." };
    if (status < 200 || status >= 300) return { error: `El servidor contestó ${status}.` };
    const ui = d?.user_info;
    if (!ui) return { error: "El servidor no contestó como una fuente con usuario y contraseña." };
    if (String(ui.auth) === "0") return { error: "El servidor no aceptó ese usuario y contraseña." };
    const exp = Number(ui.exp_date);
    return {
      vence: exp > 0 ? exp * 1000 : null,
      max: Number(ui.max_connections) || null,
      activas: Number(ui.active_cons) || 0,
      estado: estadoDe(ui.status),
    };
  } catch {
    return { error: "El servidor no respondió." };
  }
}

// ---------------------------------------------------------------- lo que ve el portal

function resumenFuente(f, asignada) {
  return {
    id: f.id, nombre: f.nombre, servidor: f.servidor, autorizacion: f.autorizacion, nota: f.nota,
    max_conexiones: f.max_conexiones, comparte: !!f.comparte, activa: !!f.activa,
    estado: f.estado, revisada: f.revisada, asignada,
  };
}

/** Lo que muestra la ficha del usuario (nunca la contraseña). */
export async function resumenContenido(env, u, now = Date.now()) {
  const c = await cuentaDe(env, u);
  if (!c) return null;
  const f = await fuente(env, c.fuente_id);
  const uso = await enUso(env, await mismaCuenta(env, c), now);
  return {
    fuente: f ? { id: f.id, nombre: f.nombre, servidor: f.servidor, autorizacion: f.autorizacion, max_conexiones: f.max_conexiones } : null,
    usuario: c.usuario, max_conexiones: c.max_conexiones, vence: c.vence, vence_por: c.vence_por, vence_confirmado: c.vence_confirmado,
    estado: c.estado, revisada: c.revisada, cambiada: c.cambiada,
    reproduciendo: uso.map((r) => ({ tele_id: r.tele_id, tele: r.tele || "Tele", modelo: r.modelo || "", contenido: r.contenido, perfil: r.perfil || "", desde: r.inicio })),
  };
}

/** Para la lista de Usuarios y Vigencias: reproducciones (2 de 3) y vencimiento externo. */
export async function resumenesContenido(env, now = Date.now()) {
  const cs = (await env.DB.prepare("SELECT c.id, c.usuario_id, c.fuente_id, c.usuario, c.max_conexiones, c.vence, c.estado, f.nombre AS fuente_nombre FROM cuentas_externas c LEFT JOIN fuentes f ON f.id = c.fuente_id").all()).results;
  if (!cs.length) return {};
  const usos = (await env.DB.prepare("SELECT r.cuenta_externa_id FROM reproducciones r JOIN teles t ON t.id = r.tele_id WHERE r.latido > ?").bind(now - CADUCA_MS).all()).results;
  const porCuenta = {};
  for (const r of usos) porCuenta[r.cuenta_externa_id] = (porCuenta[r.cuenta_externa_id] || 0) + 1;
  const out = {};
  for (const c of cs) {
    // Si la cuenta se comparte, cuenta lo de todas las filas de esa misma cuenta.
    const usadas = cs.filter((o) => o.fuente_id === c.fuente_id && o.usuario.toLowerCase() === c.usuario.toLowerCase()).reduce((a, o) => a + (porCuenta[o.id] || 0), 0);
    out[c.usuario_id] = { usadas, max: c.max_conexiones, vence: c.vence, estado: c.estado, usuario: c.usuario, fuente: c.fuente_nombre || "Fuente borrada" };
  }
  return out;
}

/**
 * Revisa los datos de acceso que manda el portal. Devuelve { error } o lo listo para guardar.
 * [actual] es la cuenta que ya tiene el usuario (al editar, una contraseña vacía deja la que estaba).
 */
export async function validarContenido(env, b, usuarioId, actual = null) {
  if (!env.FUENTES_LLAVE) return { error: "Falta el secreto FUENTES_LLAVE: sin él no se pueden guardar contraseñas de reproducción." };
  const f = await fuente(env, b?.fuente_id);
  if (!f) return { error: "Elige una fuente." };
  if (!f.autorizacion) return { error: "Esa fuente no tiene autorización registrada: se puede revisar, pero no asignar." };
  if (!f.activa) return { error: "Esa fuente está apagada." };
  const usuario = textoCorto(b.usuario, 120);
  if (!usuario) return { error: "Escribe el usuario de reproducción." };
  const clave = String(b.clave ?? "");
  if (!clave && !(actual && actual.fuente_id === f.id)) return { error: "Escribe la contraseña de reproducción." };
  if (clave.length > 200) return { error: "La contraseña de reproducción es demasiado larga." };
  const max = entero(b.max_conexiones ?? 3, 1, MAX_FUENTE, 3);
  if (max > f.max_conexiones) return { error: `La fuente permite hasta ${f.max_conexiones} por cuenta.` };
  const vence = venceDe(b.vence);
  if (vence === undefined) return { error: "La fecha de vencimiento no se entiende." };
  if (!f.comparte) {
    const otra = await env.DB.prepare("SELECT c.id, u.nombre FROM cuentas_externas c JOIN usuarios u ON u.id = c.usuario_id WHERE c.fuente_id = ? AND lower(c.usuario) = lower(?) AND c.usuario_id != ?")
      .bind(f.id, usuario, usuarioId || "").first();
    if (otra) return { error: `Esa cuenta ya la usa ${otra.nombre} y la fuente no permite compartirla.` };
  }
  // Lo que leyó el botón «Leer» (solo se acepta un estado conocido).
  const leido = b.leido && ["funciona", "vencida", "suspendida"].includes(b.leido.estado) ? { estado: b.leido.estado } : null;
  return { f, usuario, clave, max, vence, leido };
}

/** Guarda (o cambia) la cuenta externa del usuario. Cambiarla no toca perfiles, favoritos ni progreso. */
export async function guardarContenido(env, u, v, now = Date.now()) {
  const actual = await cuentaDe(env, u);
  const id = actual?.id || crypto.randomUUID();
  const clave = v.clave ? await cifrar(env, v.clave, id) : actual.clave_cifrada;
  const mismaFuente = actual && actual.fuente_id === v.f.id && actual.usuario.toLowerCase() === v.usuario.toLowerCase();
  const venceSinCambio = mismaFuente && (v.vence === actual.vence || (!!v.vence && !!actual.vence && Math.floor(v.vence / 60_000) === Math.floor(actual.vence / 60_000)));
  if (venceSinCambio) v.vence = actual.vence;
  const vencePor = venceSinCambio ? actual.vence_por : v.leido ? "portal" : v.vence ? "a mano" : null;
  const estado = mismaFuente && !v.clave ? actual.estado : v.leido?.estado || "sin revisar";
  if (actual) {
    await env.DB.prepare(
      "UPDATE cuentas_externas SET fuente_id = ?, usuario = ?, clave_cifrada = ?, max_conexiones = ?, vence = ?, vence_por = ?, vence_confirmado = ?, estado = ?, cambiada = ? WHERE id = ?",
    ).bind(v.f.id, v.usuario, clave, v.max, v.vence, vencePor, venceSinCambio ? actual.vence_confirmado : v.vence ? now : null, estado, now, id).run();
  } else {
    await env.DB.batch([
      env.DB.prepare(
        "INSERT INTO cuentas_externas (id, usuario_id, fuente_id, usuario, clave_cifrada, max_conexiones, vence, vence_por, vence_confirmado, estado, creada, cambiada) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
      ).bind(id, u.id, v.f.id, v.usuario, clave, v.max, v.vence, vencePor, v.vence ? now : null, estado, now, now),
      env.DB.prepare("UPDATE usuarios SET cuenta_externa_id = ? WHERE id = ?").bind(id, u.id),
    ]);
  }
  return id;
}

/** Quitar el acceso a la fuente: se borra su cuenta externa (las listas M3U y sus perfiles se quedan). */
export async function quitarContenido(env, u) {
  const c = await cuentaDe(env, u);
  await env.DB.batch([
    env.DB.prepare("DELETE FROM reproducciones WHERE usuario_id = ?").bind(u.id),
    env.DB.prepare("DELETE FROM cuentas_externas WHERE usuario_id = ?").bind(u.id),
    env.DB.prepare("UPDATE usuarios SET cuenta_externa_id = NULL WHERE id = ?").bind(u.id),
  ]);
  return !!c;
}

/**
 * Rutas del portal de Fito:
 *   GET/POST /admin/api/fuentes, PATCH/DELETE /admin/api/fuentes/:id, POST /admin/api/fuentes/:id/revisar,
 *   POST /admin/api/fuentes/ajustes, POST /admin/api/fuentes/leer,
 *   PUT/DELETE /admin/api/usuarios/:id/contenido, POST /admin/api/usuarios/:id/contenido/ver.
 * Devuelve null si la ruta no es de aquí.
 */
export async function fuentesApi(req, env, url, now, { json, err, body }) {
  const p = url.pathname;
  const m = req.method;

  if (p === "/admin/api/fuentes" && m === "GET") {
    const fs = (await env.DB.prepare("SELECT * FROM fuentes ORDER BY creada").all()).results;
    const asign = (await env.DB.prepare("SELECT c.fuente_id, COUNT(*) AS n FROM usuarios u JOIN cuentas_externas c ON c.id = u.cuenta_externa_id GROUP BY c.fuente_id").all()).results;
    return json({
      fuentes: fs.map((f) => resumenFuente(f, asign.find((a) => a.fuente_id === f.id)?.n || 0)),
      activas: await fuentesActivas(env),
      menu: await menuPropio(env),
      roku: await fuentesRoku(env),
      listasRoku: await listasRoku(env),
      canales: (await env.DB.prepare("SELECT COUNT(*) AS n FROM canales").first())?.n ?? 0,
      llave: !!env.FUENTES_LLAVE,
    });
  }

  if (p === "/admin/api/fuentes/ajustes" && m === "POST") {
    const b = await body(req);
    if (b.menu != null) await ponerAjuste(env, "contenido_propio_visible", b.menu ? "1" : "0");
    if (b.activas != null) await ponerAjuste(env, "fuentes_activas", b.activas ? "1" : "0");
    if (b.roku != null) await ponerAjuste(env, "fuentes_roku", b.roku ? "1" : "0");
    if (b.listasRoku != null) await ponerAjuste(env, "listas_roku", b.listasRoku ? "1" : "0");
    return json({ ok: true, menu: await menuPropio(env), activas: await fuentesActivas(env), roku: await fuentesRoku(env), listasRoku: await listasRoku(env) });
  }

  if (p === "/admin/api/fuentes/leer" && m === "POST") {
    // Para el botón «Leer»: con los datos escritos en el formulario o con los guardados del usuario.
    const b = await body(req);
    let f = await fuente(env, b.fuente_id);
    let usuario = textoCorto(b.usuario, 120);
    let clave = String(b.clave ?? "");
    if (b.usuario_id && (!clave || !usuario)) {
      const u = await env.DB.prepare("SELECT * FROM usuarios WHERE id = ?").bind(String(b.usuario_id)).first();
      const c = u && (await cuentaDe(env, u));
      if (c) {
        f = f || (await fuente(env, c.fuente_id));
        usuario = usuario || c.usuario;
        clave = clave || (await descifrar(env, c.clave_cifrada, c.id)) || "";
      }
    }
    if (!f) return err("Elige una fuente.");
    if (!usuario || !clave) return err("Escribe el usuario y la contraseña de reproducción.");
    const r = await leerDeFuente(f.servidor, usuario, clave);
    if (r.porFuera) return json({ porFuera: true });
    if (r.error) return err(r.error, 502);
    return json(r);
  }

  if (p === "/admin/api/fuentes" && m === "POST") {
    const b = await body(req);
    const nombre = textoCorto(b.nombre, 60);
    if (!nombre) return err("Escribe el nombre de la fuente.");
    const servidor = servidorDe(b.servidor);
    if (!servidor) return err("El servidor debe ser una dirección http:// o https://, sin usuario ni contraseña.");
    const autorizacion = AUTORIZACIONES.includes(b.autorizacion) ? b.autorizacion : "";
    const id = crypto.randomUUID();
    await env.DB.prepare(
      "INSERT INTO fuentes (id, nombre, servidor, autorizacion, nota, max_conexiones, comparte, activa, estado, creada) VALUES (?, ?, ?, ?, ?, ?, ?, 1, ?, ?)",
    ).bind(id, nombre, servidor, autorizacion, textoCorto(b.nota, 300), entero(b.max_conexiones ?? 3, 1, MAX_FUENTE, 3), b.comparte ? 1 : 0,
      alcanzable(servidor) ? "sin revisar" : "por fuera", now).run();
    return json({ id });
  }

  let mm = p.match(/^\/admin\/api\/fuentes\/([\w-]+)$/);
  if (mm && m === "PATCH") {
    const f = await fuente(env, mm[1]);
    if (!f) return err("No existe esa fuente.", 404);
    const b = await body(req);
    const servidor = b.servidor != null ? servidorDe(b.servidor) : f.servidor;
    if (!servidor) return err("El servidor debe ser una dirección http:// o https://, sin usuario ni contraseña.");
    const autorizacion = b.autorizacion != null ? (AUTORIZACIONES.includes(b.autorizacion) ? b.autorizacion : "") : f.autorizacion;
    const max = b.max_conexiones != null ? entero(b.max_conexiones, 1, MAX_FUENTE, f.max_conexiones) : f.max_conexiones;
    await env.DB.batch([
      env.DB.prepare("UPDATE fuentes SET nombre = ?, servidor = ?, autorizacion = ?, nota = ?, max_conexiones = ?, comparte = ?, activa = ?, estado = ? WHERE id = ?")
        .bind(b.nombre != null ? textoCorto(b.nombre, 60) || f.nombre : f.nombre, servidor, autorizacion, b.nota != null ? textoCorto(b.nota, 300) : f.nota, max,
          b.comparte != null ? (b.comparte ? 1 : 0) : f.comparte, b.activa != null ? (b.activa ? 1 : 0) : f.activa,
          servidor !== f.servidor ? (alcanzable(servidor) ? "sin revisar" : "por fuera") : f.estado, f.id),
      // Nadie queda con más conexiones de las que ahora permite la fuente.
      env.DB.prepare("UPDATE cuentas_externas SET max_conexiones = ? WHERE fuente_id = ? AND max_conexiones > ?").bind(max, f.id, max),
    ]);
    return json({ ok: true });
  }

  if (mm && m === "DELETE") {
    const f = await fuente(env, mm[1]);
    if (!f) return err("No existe esa fuente.", 404);
    const n = (await env.DB.prepare("SELECT COUNT(*) AS n FROM cuentas_externas WHERE fuente_id = ?").bind(f.id).first()).n;
    if (n) return err(`Primero quita esta fuente a ${n === 1 ? "su usuario" : `sus ${n} usuarios`}.`, 409);
    await env.DB.prepare("DELETE FROM fuentes WHERE id = ?").bind(f.id).run();
    return json({ ok: true });
  }

  mm = p.match(/^\/admin\/api\/fuentes\/([\w-]+)\/revisar$/);
  if (mm && m === "POST") {
    const f = await fuente(env, mm[1]);
    if (!f) return err("No existe esa fuente.", 404);
    let estado;
    if (!alcanzable(f.servidor) && !porSocket(f.servidor)) estado = "por fuera";
    else {
      // Sin usuario: basta con ver que contesta como una fuente con usuario y contraseña.
      try {
        const { d } = await pedirJson(f.servidor, `${f.servidor}/player_api.php`);
        estado = d && typeof d === "object" && "user_info" in d ? "funciona" : "no responde";
      } catch {
        estado = "no responde";
      }
    }
    await env.DB.prepare("UPDATE fuentes SET estado = ?, revisada = ? WHERE id = ?").bind(estado, now, f.id).run();
    return json({ estado, porFuera: estado === "por fuera" });
  }

  mm = p.match(/^\/admin\/api\/usuarios\/([\w-]+)\/contenido(\/ver)?$/);
  if (mm) {
    const u = await env.DB.prepare("SELECT * FROM usuarios WHERE id = ?").bind(mm[1]).first();
    if (!u) return err("No existe ese usuario.", 404);
    if (mm[2] && m === "POST") {
      // Mostrar la contraseña una vez, a pedido. No queda en ningún registro.
      const c = await cuentaDe(env, u);
      if (!c) return err("No tiene acceso a una fuente.", 404);
      const clave = await descifrar(env, c.clave_cifrada, c.id);
      if (clave == null) return err("No se pudo leer: falta FUENTES_LLAVE o cambió. Vuelve a escribir la contraseña.", 409);
      return json({ clave });
    }
    if (!mm[2] && m === "PUT") {
      const v = await validarContenido(env, await body(req), u.id, await cuentaDe(env, u));
      if (v.error) return err(v.error);
      await guardarContenido(env, u, v, now);
      return json({ ok: true, contenido: await resumenContenido(env, await env.DB.prepare("SELECT * FROM usuarios WHERE id = ?").bind(u.id).first(), now) });
    }
    if (!mm[2] && m === "DELETE") {
      await quitarContenido(env, u);
      return json({ ok: true });
    }
  }

  return null;
}

// ---------------------------------------------------------------- lo que usa la tele

/**
 * El bloque «fuente» de /api/cuenta: solo con el interruptor general prendido, una fuente autorizada y
 * activa, y la contraseña legible. Lo reciben solo las teles con sesión de ese usuario.
 */
export async function bloqueFuente(env, u) {
  if (!u.cuenta_externa_id || !(await fuentesActivas(env))) return null;
  // (a un Roku solo con el switch «Fuentes autenticadas en Roku» prendido; la app manda su modelo como «Roku …»)
  if (/^roku\b/i.test(String(u.tele_modelo || "")) && !(await fuentesRoku(env))) return null;
  const c = await cuentaDe(env, u);
  if (!c) return null;
  const f = await fuente(env, c.fuente_id);
  if (!f || !f.autorizacion || !f.activa) return null;
  const clave = await descifrar(env, c.clave_cifrada, c.id);
  if (clave == null) return null;
  // guia: el código de la guía de la Fuente que arma GitHub (la misma para el Roku y la onn)
  return { id: c.id, nombre: f.nombre, servidor: f.servidor, usuario: c.usuario, clave, max: c.max_conexiones, vence: c.vence, guia: await codigoFuente(c.fuente_id) };
}

/**
 * POST /api/reproduccion { accion: iniciar | latido | terminar, contenido, perfil }.
 * Cada tele tiene a lo más una reproducción. Si ya hay tantas como el máximo de la cuenta, contesta 409
 * con el aviso y en qué teles se está viendo. La fuente sigue siendo la autoridad final.
 */
export async function reproduccion(req, env, u, now, { json, err, body }) {
  const b = await body(req);
  const accion = String(b.accion || "");
  const contenido = textoCorto(b.contenido, 80);
  const c = (await fuentesActivas(env)) ? await cuentaDe(env, u) : null;

  if (accion === "terminar") {
    await env.DB.batch([
      env.DB.prepare("DELETE FROM reproducciones WHERE tele_id = ?").bind(u.tele_id),
      env.DB.prepare("UPDATE teles SET vista = ?, viendo = '', viendo_desde = NULL WHERE id = ?").bind(now, u.tele_id),
    ]);
    return json({ ok: true });
  }
  if (accion !== "iniciar" && accion !== "latido") return err("Acción no válida.");

  // Lo de «Viendo ahora» en el portal (como /api/viendo).
  const viendo = env.DB.prepare("UPDATE teles SET vista = ?, viendo = ?, viendo_desde = CASE WHEN viendo = ? THEN viendo_desde ELSE ? END WHERE id = ?")
    .bind(now, contenido, contenido, contenido ? now : null, u.tele_id);
  // Sin fuente (o con el interruptor apagado) no hay límite que contar.
  if (!c) {
    await viendo.run();
    return json({ ok: true, max: 0 });
  }

  const mia = await env.DB.prepare("SELECT * FROM reproducciones WHERE tele_id = ?").bind(u.tele_id).first();
  if (accion === "latido" && mia && mia.latido > now - CADUCA_MS) {
    await env.DB.batch([
      env.DB.prepare("UPDATE reproducciones SET latido = ?, contenido = ? WHERE id = ?").bind(now, contenido || mia.contenido, mia.id),
      viendo,
    ]);
    return json({ ok: true, id: mia.id });
  }

  // Empezar (o seguir después de que caducó): ¿hay lugar en la cuenta?
  const otras = await enUso(env, await mismaCuenta(env, c), now, u.tele_id);
  if (otras.length >= c.max_conexiones) {
    return json({
      error: MENSAJE_LIMITE,
      max: c.max_conexiones,
      viendo: otras.map((r) => ({ tele: r.tele || "Otra tele", contenido: r.contenido, desde: r.inicio })),
    }, 409);
  }
  const id = crypto.randomUUID();
  const perfil = b.perfil ? textoCorto(b.perfil, 64) : null;
  await env.DB.batch([
    env.DB.prepare("DELETE FROM reproducciones WHERE tele_id = ? OR latido <= ?").bind(u.tele_id, now - CADUCA_MS),
    env.DB.prepare("INSERT INTO reproducciones (id, cuenta_externa_id, usuario_id, tele_id, perfil_id, contenido, inicio, latido) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")
      .bind(id, c.id, u.id, u.tele_id, perfil, contenido, now, now),
    viendo,
  ]);
  return json({ ok: true, id, usadas: otras.length + 1, max: c.max_conexiones });
}

/**
 * POST /api/fuente/estado { estado, vence, max }: la tele cuenta lo que dice la fuente (el portal no
 * siempre puede preguntarle directo: Cloudflare no abre direcciones con IP o puerto propio).
 */
export async function estadoDesdeTele(req, env, u, now, { json, body }) {
  const c = await cuentaDe(env, u);
  if (!c) return json({ ok: true });
  const b = await body(req);
  const vence = b.vence == null ? c.vence : Number(b.vence) > 0 ? Number(b.vence) : null;
  const tele = (await env.DB.prepare("SELECT nombre FROM teles WHERE id = ?").bind(u.tele_id).first())?.nombre || "Tele";
  await env.DB.prepare("UPDATE cuentas_externas SET estado = ?, vence = ?, vence_por = ?, vence_confirmado = ?, revisada = ? WHERE id = ?")
    .bind(b.estado != null ? estadoDe(b.estado) : c.estado, vence, `tele:${tele}`.slice(0, 60), now, now, c.id).run();
  return json({ ok: true });
}

/**
 * Cada 15 minutos: el portal le pregunta a la fuente cómo está cada cuenta (vencimiento con hora, estado),
 * sin esperar a que una tele o la web la usen. Cada una cada 6 horas; las que vencen en menos de un día
 * (o acaban de vencer), cada 15 minutos. Unas cuantas por vuelta. Solo el JSON de la cuenta: nunca video.
 */
export async function revisarCuentas(env, now = Date.now(), usuarioId = null) {
  if (!env.FUENTES_LLAVE) return;
  // Con [usuarioId]: solo la de ese usuario, ya (al darlo de alta).
  const cs = usuarioId ? (await env.DB.prepare(
    "SELECT c.*, f.servidor FROM cuentas_externas c JOIN fuentes f ON f.id = c.fuente_id JOIN usuarios u ON u.cuenta_externa_id = c.id WHERE u.id = ?",
  ).bind(usuarioId).all()).results : (await env.DB.prepare(
    `SELECT c.*, f.servidor FROM cuentas_externas c JOIN fuentes f ON f.id = c.fuente_id
     WHERE f.activa = 1 AND (c.revisada IS NULL OR c.revisada < ? OR (c.vence BETWEEN ? AND ? AND c.revisada < ?))
     ORDER BY c.revisada LIMIT 5`,
  ).bind(now - 6 * HORA_MS, now - 2 * HORA_MS, now + 24 * HORA_MS, now - 14 * 60_000).all()).results;
  for (const c of cs) {
    const clave = await descifrar(env, c.clave_cifrada, c.id).catch(() => null);
    if (!clave) continue;
    const r = await leerDeFuente(c.servidor, c.usuario, clave);
    if (r.porFuera) continue;
    if (r.error) {
      await env.DB.prepare("UPDATE cuentas_externas SET revisada = ? WHERE id = ?").bind(now, c.id).run();
      continue;
    }
    await env.DB.prepare("UPDATE cuentas_externas SET estado = ?, vence = ?, vence_por = 'portal', vence_confirmado = ?, revisada = ? WHERE id = ?")
      .bind(r.estado, r.vence, now, now, c.id).run();
  }
}

/** Cada 15 minutos: se borran las reproducciones que ya no mandan latido. */
export async function limpiarReproducciones(env, now = Date.now()) {
  await env.DB.prepare("DELETE FROM reproducciones WHERE latido <= ?").bind(now - CADUCA_MS).run();
}
