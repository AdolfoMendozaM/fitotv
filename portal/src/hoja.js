// Hoja de Google: una hoja de cálculo de Fito que se llena sola cada hora con sus usuarios y un resumen.
// Solo va del portal a la hoja, nunca al revés. La hoja entra con una llave propia (no con la contraseña del
// portal); la llave se guarda cifrada y se puede cambiar cuando quieras (la hoja vieja deja de recibir datos).
//
//   GET  /hoja/datos                  (la hoja, con «Authorization: Bearer <llave>»)
//   GET  /admin/api/hoja              estado: si ya se conectó, cuándo leyó por última vez, el nombre del proveedor
//   POST /admin/api/hoja/codigo       el código para pegar en la hoja (crea la llave si no hay)
//   POST /admin/api/hoja/llave        cambia la llave y devuelve el código nuevo
//   POST /admin/api/proveedor         { nombre, panel }: cómo se llama tu proveedor (las columnas «Usuario …»,
//                                     «Contraseña …» y el botón «Ir al portal …») y la liga de su portal. Se guardan en el portal,
//                                     no en el código (el código es público).

import CODIGO from "./hoja.gs";
import PINTOR from "./hoja_pintor.gs";
import { cifrar, descifrar } from "./fuentes.js";

const MIN = 60_000;
const HORA = 60 * MIN;
const DIA = 24 * HORA;
const MX = 6 * HORA; // México no cambia de horario
const PRUEBA = 3 * HORA;

const MES = ["ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic"];
const MESES = ["enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre"];
const DIAS = ["domingo", "lunes", "martes", "miércoles", "jueves", "viernes", "sábado"];
const DIA_C = ["dom", "lun", "mar", "mié", "jue", "vie", "sáb"];

const enc = new TextEncoder();
const hex = (buf) => [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, "0")).join("");
const sha256 = async (s) => hex(await crypto.subtle.digest("SHA-256", enc.encode(s)));
const b64url = (bytes) => btoa(String.fromCharCode(...bytes)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");

// ---------------------------------------------------------------- fechas en hora de México

const mx = (ms) => new Date(ms - MX);
export const diaMx = (ms) => Math.floor((ms - MX) / DIA);
const inicioDia = (ms) => diaMx(ms) * DIA + MX;
const dos = (n) => String(n).padStart(2, "0");
/** "09:05" */
const hhmm = (ms) => { const d = mx(ms); return `${dos(d.getUTCHours())}:${dos(d.getUTCMinutes())}`; };
/** "12 dic 2026", o «hoy», «mañana», «ayer» */
function fechaCorta(ms, now, conAnio = true) {
  const dd = diaMx(ms) - diaMx(now);
  if (dd === 0) return "hoy";
  if (dd === 1) return "mañana";
  if (dd === -1) return "ayer";
  const d = mx(ms);
  return `${d.getUTCDate()} ${MES[d.getUTCMonth()]}${conAnio ? " " + d.getUTCFullYear() : ""}`;
}
/** "12 dic · 21:10" (o «hoy · 12:53») */
const fechaHora = (ms, now) => `${fechaCorta(ms, now, false)} · ${hhmm(ms)}`;
/** «el jueves 17» (o «hoy», «mañana») */
function cuandoDia(ms, now) {
  const dd = diaMx(ms) - diaMx(now);
  if (dd === 0) return "hoy";
  if (dd === 1) return "mañana";
  const d = mx(ms);
  return dd > 1 && dd < 7 ? `el ${DIAS[d.getUTCDay()]} ${d.getUTCDate()}` : `el ${d.getUTCDate()} de ${MESES[d.getUTCMonth()]}`;
}
/** "hace 3 días", "hoy 10:47", "ayer 22:15" */
function hace(ms, now) {
  if (!ms) return "nunca";
  const dd = diaMx(now) - diaMx(ms);
  if (dd <= 0) return `hoy ${hhmm(ms)}`;
  if (dd === 1) return `ayer ${hhmm(ms)}`;
  return `hace ${dd} días`;
}
/** Cuánto falta: "2 días", "5 h", "2 h 15 min", "45 min". */
function falta(ms, now) {
  const r = ms - now;
  if (r <= 0) return "venció";
  if (r >= DIA) { const d = Math.floor(r / DIA); return d === 1 ? "1 día" : `${d} días`; }
  const h = Math.floor(r / HORA), m = Math.floor((r % HORA) / MIN);
  if (!h) return `${m} min`;
  return m ? `${h} h ${m} min` : `${h} h`;
}
function vencioHace(ms, now) {
  const dd = diaMx(now) - diaMx(ms);
  if (dd <= 0) return `venció hoy a las ${hhmm(ms)}`;
  if (dd === 1) return "venció ayer";
  return `venció hace ${dd} días`;
}

/** "55 2314 7781" */
function whatsapp(t) {
  let d = String(t || "").replace(/\D/g, "");
  if (d.length === 13 && d.startsWith("521")) d = d.slice(3);
  else if (d.length === 12 && d.startsWith("52")) d = d.slice(2);
  if (d.length === 10) return `${d.slice(0, 2)} ${d.slice(2, 6)} ${d.slice(6)}`;
  return d ? "+" + d : "";
}

const primerNombre = (n) => String(n || "").trim().split(/\s+/)[0] || "";
function nombres(lista) {
  const ns = lista.map((u) => primerNombre(u.nombre));
  if (!ns.length) return "nadie";
  if (ns.length === 1) return ns[0];
  if (ns.length === 2) return `${ns[0]} y ${ns[1]}`;
  return `${ns.slice(0, 2).join(", ")} y ${ns.length - 2} más`;
}

/** De dónde se conecta cada tele, por el modelo que manda la app al entrar. */
function lugar(modelo) {
  const m = String(modelo || "");
  if (/^web\b/i.test(m)) return /iPhone|iPad|Android/i.test(m) ? "Celular" : "Compu";
  if (/roku/i.test(m)) return "Roku";
  if (/^AFT|fire ?tv|amazon/i.test(m)) return "Fire TV";
  return "onn · Google TV";
}
const LUGARES = [["onn · Google TV", "#6FE3D0"], ["Fire TV", "#8E9CFF"], ["Roku", "#FFC53D"], ["Compu", "#FF9DB0"], ["Celular", "#A8F5E8"]];

/** "La casa de papel (2017) [ES]" → "La casa de papel" */
const limpio = (t) => String(t || "").replace(/\s*[[(][^\])]*[\])]\s*/g, " ").replace(/\s+/g, " ").trim();

// ---------------------------------------------------------------- ajustes

async function ajuste(env, clave) {
  return (await env.DB.prepare("SELECT valor FROM ajustes WHERE clave = ?").bind(clave).first())?.valor ?? null;
}
async function ponerAjuste(env, clave, valor) {
  await env.DB.prepare("INSERT INTO ajustes (clave, valor) VALUES (?, ?) ON CONFLICT(clave) DO UPDATE SET valor = excluded.valor").bind(clave, String(valor)).run();
}
const proveedorDe = async (env) => (await ajuste(env, "proveedor_nombre")) || "";

/** El nombre y la liga del portal de tu proveedor (para los botones «Ir al portal …»). */
export async function proveedor(env) {
  return { nombre: (await ajuste(env, "proveedor_nombre")) || "", panel: (await ajuste(env, "proveedor_panel")) || "" };
}

/** El código para pegar en la hoja, con la dirección del portal y la llave. */
async function codigo(env, origen, nueva = false) {
  let llave = nueva ? null : await descifrar(env, await ajuste(env, "hoja_llave"), "hoja");
  if (!llave) {
    llave = b64url(crypto.getRandomValues(new Uint8Array(32)));
    await ponerAjuste(env, "hoja_llave", await cifrar(env, llave, "hoja"));
    await ponerAjuste(env, "hoja_llave_hash", await sha256(llave));
    await env.DB.prepare("DELETE FROM ajustes WHERE clave = 'hoja_leida'").run();
  }
  return CODIGO.replace("__PORTAL__", origen).replace("__LLAVE__", llave);
}

/** Para el botón de Usuarios: si ya se conectó y cuándo leyó la hoja por última vez. */
export async function estadoHoja(env) {
  return { llave: !!(await ajuste(env, "hoja_llave_hash")), leida: Number(await ajuste(env, "hoja_leida")) || null };
}

export async function hojaAdmin(req, env, url, now, { json, err, body }) {
  const p = url.pathname;
  const m = req.method;
  if (p === "/admin/api/hoja" && m === "GET") {
    const leida = Number(await ajuste(env, "hoja_leida")) || null;
    return json({ llave: !!(await ajuste(env, "hoja_llave_hash")), leida, proveedor: await proveedorDe(env), ahora: now });
  }
  if ((p === "/admin/api/hoja/codigo" || p === "/admin/api/hoja/llave") && m === "POST") {
    if (!env.FUENTES_LLAVE) return err("Falta el secreto FUENTES_LLAVE: sin él no se puede guardar la llave de la hoja.", 500);
    return json({ codigo: await codigo(env, url.origin, p.endsWith("/llave")) });
  }
  if (p === "/admin/api/proveedor" && m === "POST") {
    const b = await body(req);
    const out = {};
    if (b.nombre != null) {
      out.nombre = String(b.nombre).replace(/[\r\n\t"«»<>]/g, " ").replace(/\s+/g, " ").trim().slice(0, 24);
      await ponerAjuste(env, "proveedor_nombre", out.nombre);
    }
    if (b.panel != null) {
      let panel = String(b.panel).trim();
      if (panel && !/^https?:\/\//i.test(panel)) panel = "https://" + panel;
      let ok = !panel;
      try { ok = ok || ["http:", "https:"].includes(new URL(panel).protocol); } catch { ok = false; }
      if (!ok || panel.length > 300) return err("Esa liga no se ve bien. Cópiala completa desde tu navegador.");
      out.panel = panel;
      await ponerAjuste(env, "proveedor_panel", panel);
    }
    return json({ ok: true, ...(await proveedor(env)) });
  }
  return null;
}

/** GET /hoja/datos: lo que pinta la hoja. */
export async function hojaDatos(req, env, url, ip, { json, err, igual, demasiados, acceso }) {
  if (req.method !== "GET") return err("Usa GET.", 405);
  const auth = req.headers.get("authorization") || "";
  const token = auth.startsWith("Bearer ") ? auth.slice(7).trim() : "";
  const guardada = await ajuste(env, "hoja_llave_hash");
  if (!guardada || !token || !igual(await sha256(token), guardada)) {
    if (await demasiados(env, "hoja:" + ip, 10)) return err("Demasiados intentos. Espera unos minutos.", 429);
    return err("Esta hoja ya no tiene permiso. Copia el código otra vez desde el portal (Usuarios › Hoja de Google).", 401);
  }
  const now = Date.now();
  const d = await armar(env, url.origin, now, acceso);
  await ponerAjuste(env, "hoja_leida", now);
  return json(d);
}

// ---------------------------------------------------------------- los datos

function estadoDe(u, a, now) {
  if (u.estado === "baja") return "baja";
  if (!a.ok) return a.motivo === "prueba_terminada" ? "prueba_terminada" : a.motivo; // vencido | pausado
  if (a.prueba) return "prueba";
  if (a.hasta && a.hasta - now < 7 * DIA) return "vence_pronto";
  return "activo";
}
const ESTADO = {
  activo: ["Activo", "verde"], vence_pronto: ["Vence pronto", "amarillo"], prueba: ["En prueba", "azul"],
  prueba_terminada: ["Prueba terminada", "rojo"], vencido: ["Vencido", "rojo"], pausado: ["En pausa", "gris"], baja: ["Baja", "baja"],
};

async function armar(env, origen, now, acceso) {
  const q = async (sql, ...b) => (await env.DB.prepare(sql).bind(...b).all()).results;
  const [usuarios, teles, cuentas, prov] = await Promise.all([
    q("SELECT * FROM usuarios ORDER BY nombre"),
    q("SELECT usuario_id, modelo, vista, viendo FROM teles"),
    q("SELECT c.*, f.nombre AS fuente_nombre FROM cuentas_externas c LEFT JOIN fuentes f ON f.id = c.fuente_id"),
    proveedorDe(env),
  ]);
  const hoy = diaMx(now);
  const deUsuario = {};
  for (const t of teles) (deUsuario[t.usuario_id] ||= []).push(t);
  const cuentaDe = {};
  for (const c of cuentas) cuentaDe[c.id] = c;

  // Cada usuario, ya con todo lo que la hoja muestra.
  const us = [];
  for (const u of usuarios) {
    const a = acceso(u, now);
    const estado = estadoDe(u, a, now);
    const ts = deUsuario[u.id] || [];
    const ultimo = ts.reduce((x, t) => Math.max(x, t.vista || 0), 0) || null;
    const c = u.cuenta_externa_id ? cuentaDe[u.cuenta_externa_id] : null;
    const hasta = u.ilimitado ? null : a.hasta || u.vence || null;
    let linea = null;
    if (c) {
      const clave = await descifrar(env, c.clave_cifrada, c.id).catch(() => null);
      const lv = c.vence || null;
      linea = {
        fuente: c.fuente_nombre || "", usuario: c.usuario, clave: clave || "", vence: lv,
        fecha: lv ? fechaCorta(lv, now) : "—", hora: lv ? hhmm(lv) : "—",
        tono: !lv ? "" : lv <= now || c.estado === "vencida" ? "rojo" : lv - now < 7 * DIA ? "amarillo" : "",
      };
    }
    const [estadoTxt, tono] = ESTADO[estado];
    us.push({
      id: u.id, nombre: u.nombre, usuario: u.usuario, estado, estado_txt: estadoTxt, tono,
      hasta, ilimitado: !!u.ilimitado, prueba: !!u.prueba, sigue: !!u.sigue_linea && !!linea,
      vence: u.ilimitado ? "Ilimitado" : hasta ? fechaCorta(hasta, now) : "—",
      hora: hasta ? hhmm(hasta) : "—",
      faltan: estado === "baja" || estado === "pausado" && !hasta ? "—" : u.ilimitado ? "—" : hasta ? falta(hasta, now) : "—",
      teles: `${ts.length} de ${u.teles}`, conectadas: ts.length, max_teles: u.teles,
      ultimo, ultimo_txt: hace(ultimo, now),
      whatsapp: whatsapp(u.telefono),
      linea,
      alta: fechaCorta(u.creado, now),
      creado: u.creado,
      portal: `${origen}/#/usuarios/${u.id}`,
    });
  }

  // Usuarios: del que vence primero al que vence al final; ilimitados después y las bajas al final.
  const orden = (x) => (x.estado === "baja" ? 3e15 : x.ilimitado ? 2e15 : x.hasta || 1e15);
  us.sort((x, y) => orden(x) - orden(y) || x.nombre.localeCompare(y.nombre, "es"));
  const vivos = us.filter((x) => x.estado !== "baja");

  const proveedor = prov || "línea";
  return {
    v: 2,
    // Cómo se pintan las pestañas: va con los datos, así un cambio de diseño no obliga a pegar otra vez el código.
    pintor: PINTOR,
    generado: now,
    proveedor,
    fecha_txt: (() => { const d = mx(now); return `${DIAS[d.getUTCDay()][0].toUpperCase()}${DIAS[d.getUTCDay()].slice(1)} ${d.getUTCDate()} de ${MESES[d.getUTCMonth()]}`; })(),
    hora_txt: hhmm(now),
    portal: origen,
    usuarios: us.map(({ hasta, ultimo, creado, ...x }) => x),
    resumen: await resumen(env, q, us, vivos, teles, cuentas, now, hoy, proveedor),
    calendario: calendario(us, now, proveedor),
    familia: familia(vivos, now, proveedor),
  };
}

async function resumen(env, q, us, vivos, teles, cuentas, now, hoy, proveedor) {
  const d = mx(now);
  const anio = d.getUTCFullYear(), mes = d.getUTCMonth();
  const inicioMes = (a, m) => Date.UTC(a, m, 1) + MX;
  const esteMes = inicioMes(anio, mes);
  const mesAnt = inicioMes(mes ? anio : anio - 1, mes ? mes - 1 : 11);
  const sigMes = inicioMes(mes === 11 ? anio + 1 : anio, (mes + 1) % 12);

  const activos = vivos.filter((u) => ["activo", "vence_pronto"].includes(u.estado));
  const prueba = vivos.filter((u) => u.estado === "prueba").sort((a, b) => (a.hasta || 0) - (b.hasta || 0));
  const semana = vivos.filter((u) => u.estado === "vence_pronto").sort((a, b) => a.hasta - b.hasta);
  const fuera = vivos.filter((u) => ["vencido", "prueba_terminada", "pausado"].includes(u.estado));
  const vieronHoy = vivos.filter((u) => u.ultimo && u.ultimo >= inicioDia(now));
  const vieron7 = vivos.filter((u) => u.ultimo && u.ultimo >= now - 7 * DIA);
  const sinVer = vivos.filter((u) => (u.ultimo ? u.ultimo < now - 14 * DIA : u.creado < now - 14 * DIA))
    .sort((a, b) => (a.ultimo || 0) - (b.ultimo || 0));
  const viendo = teles.filter((t) => t.viendo && t.vista > now - 3 * MIN).length;
  const lugares = vivos.reduce((s, u) => s + (u.max_teles || 0), 0);
  const conTeles = teles.filter((t) => vivos.some((u) => u.id === t.usuario_id));
  const lineasMes = cuentas.filter((c) => c.vence && c.vence > now && c.vence < sigMes).length;

  const [renov, altasMeses] = await Promise.all([
    q("SELECT cuando FROM renovados WHERE cuando >= ?", inicioMes(mes >= 3 ? anio : anio - 1, (mes + 9) % 12)).catch(() => []),
    Promise.resolve(us.map((u) => u.creado)),
  ]);
  const enRango = (xs, a, b) => xs.filter((x) => x >= a && x < b).length;
  const renMes = enRango(renov.map((r) => r.cuando), esteMes, sigMes);
  const renAnt = enRango(renov.map((r) => r.cuando), mesAnt, esteMes);
  const altasMes = enRango(altasMeses, esteMes, sigMes);

  const cards = [
    { num: activos.length, label: activos.length === 1 ? "activo" : "activos", sub: `de ${vivos.length} usuarios`, tono: "verde" },
    { num: prueba.length, label: "en prueba", sub: prueba.length ? `termina ${fechaCorta(prueba[0].hasta, now, false)} ${hhmm(prueba[0].hasta)}` : "nadie", tono: "verde" },
    { num: semana.length, label: "vencen esta semana", sub: nombres(semana), tono: "amarillo" },
    { num: fuera.length, label: "vencidos o en pausa", sub: "no pueden entrar", tono: "rojo" },
    { num: vieronHoy.length, label: "vieron hoy", sub: `de ${vivos.length} cuentas`, tono: "lila" },
    { num: renMes, label: renMes === 1 ? "renovación" : "renovaciones", sub: `este mes · ${renAnt} en ${MES[(mes + 11) % 12]}`, tono: "morado" },
    { num: viendo, label: "viendo ahora", sub: viendo === 1 ? "en 1 tele" : `en ${viendo} teles`, tono: "blanco" },
    { num: vieron7.length, label: "vieron en 7 días", sub: `de ${vivos.length} cuentas`, tono: "blanco" },
    { num: sinVer.length, label: "sin ver en 14 días", sub: nombres(sinVer), tono: "blanco_amarillo" },
    { num: conTeles.length, label: conTeles.length === 1 ? "tele conectada" : "teles conectadas", sub: `de ${lugares} lugares`, tono: "blanco" },
    { num: cuentas.length, label: cuentas.length === 1 ? `línea ${proveedor}` : `líneas ${proveedor}`, sub: lineasMes === 1 ? "1 vence este mes" : `${lineasMes} vencen este mes`, tono: "blanco_verde" },
    { num: altasMes, label: altasMes === 1 ? "alta" : "altas", sub: `en ${MESES[mes]}`, tono: "blanco_morado" },
  ];

  // Pendientes de hoy: lo que conviene hacer.
  const pend = [];
  for (const u of vivos) {
    const l = u.linea;
    if (u.estado === "vencido" && u.hasta && u.hasta > now - 7 * DIA) {
      pend.push({ tono: "rojo", orden: u.hasta, usuario: u.usuario, titulo: `${u.nombre} ${vencioHace(u.hasta, now)}`,
        detalle: u.sigue ? `Renueva su ${proveedor}: SAGA+ se renueva solo` : u.whatsapp ? `Escríbele: ${u.whatsapp}` : "Renuévalo en el portal" });
    } else if (u.estado === "vence_pronto") {
      pend.push({ tono: "amarillo", orden: u.hasta, usuario: u.usuario,
        titulo: u.sigue ? `La cuenta de ${u.nombre} vence ${cuandoDia(u.hasta, now)} a las ${hhmm(u.hasta)}` : `${u.nombre} vence ${cuandoDia(u.hasta, now)} a las ${hhmm(u.hasta)}`,
        detalle: u.sigue ? `Renuévala en ${proveedor}: SAGA+ se renueva solo` : "Recuérdale que renueve" });
    } else if (u.estado === "prueba" && u.hasta && u.hasta < now + DIA) {
      pend.push({ tono: "verde", orden: u.hasta, usuario: u.usuario, titulo: `${u.nombre} termina su prueba ${cuandoDia(u.hasta, now)} a las ${hhmm(u.hasta)}`, detalle: "Pregúntale si le gustó" });
    } else if (u.estado === "prueba_terminada" && u.hasta && u.hasta > now - DIA) {
      pend.push({ tono: "verde", orden: u.hasta, usuario: u.usuario, titulo: `A ${u.nombre} se le acabó su prueba a las ${hhmm(u.hasta)}`, detalle: "Pregúntale si le gustó" });
    }
    // Su línea, si no la sigue su acceso (si la sigue, ya salió arriba con su acceso).
    if (l?.vence && !u.sigue && l.vence < now + 7 * DIA && l.vence > now - 7 * DIA) {
      pend.push({ tono: l.vence <= now ? "rojo" : "amarillo", orden: l.vence, usuario: u.usuario,
        titulo: l.vence <= now ? `La ${proveedor} de ${u.nombre} ${vencioHace(l.vence, now)}` : `La ${proveedor} de ${u.nombre} vence ${cuandoDia(l.vence, now)} a las ${hhmm(l.vence)}`,
        detalle: "Renuévala en tu proveedor" });
    }
  }
  for (const u of sinVer) {
    const dd = u.ultimo ? diaMx(now) - diaMx(u.ultimo) : null;
    const pausa = u.estado === "pausado";
    pend.push({ tono: "gris", orden: pausa ? 1 : 0, usuario: u.usuario, pausa,
      titulo: dd ? `${u.nombre} lleva ${dd} días sin ver` : `${u.nombre} no ha entrado desde que lo diste de alta`,
      detalle: pausa ? "Está en pausa" : "Pregúntale si todo bien" });
  }
  const rango = { rojo: 0, amarillo: 1, verde: 2, gris: 3 };
  pend.sort((a, b) => rango[a.tono] - rango[b.tono] || a.orden - b.orden);
  const pendientes = pend.map(({ orden, ...x }) => x);

  // Cómo va la semana: usuarios que vieron algo cada día (los últimos 7).
  const act = await q("SELECT dia, COUNT(*) AS n FROM actividad_dia WHERE dia >= ? GROUP BY dia", hoy - 6).catch(() => []);
  const porDia = Object.fromEntries(act.map((r) => [r.dia, r.n]));
  porDia[hoy] = Math.max(porDia[hoy] || 0, vieronHoy.length);
  const semanaGraf = [];
  for (let i = 6; i >= 0; i--) {
    const dia = hoy - i;
    semanaGraf.push({ dia: i === 0 ? "hoy" : DIA_C[new Date(dia * DIA).getUTCDay()], n: porDia[dia] || 0 });
  }

  const porRenovar = vivos.filter((u) => !u.ilimitado && u.hasta && !["prueba", "prueba_terminada", "pausado"].includes(u.estado) && u.hasta > now - 15 * DIA && u.hasta < now + 30 * DIA)
    .sort((a, b) => a.hasta - b.hasta)
    .map((u) => ({ nombre: u.nombre, usuario: u.usuario, vence: fechaHora(u.hasta, now), faltan: falta(u.hasta, now), tono: u.hasta <= now ? "rojo" : u.hasta - now < 7 * DIA ? "amarillo" : "", whatsapp: u.whatsapp || "—" }));

  const lineas = vivos.filter((u) => u.linea?.vence && u.linea.vence > now - 7 * DIA && u.linea.vence < now + 7 * DIA)
    .sort((a, b) => a.linea.vence - b.linea.vence)
    .map((u) => ({ usuario: u.linea.usuario, vence: fechaHora(u.linea.vence, now), faltan: falta(u.linea.vence, now), tono: u.linea.vence <= now ? "rojo" : "amarillo", de: u.nombre }));

  // Lo más visto: un mismo título puede venir con dos claves (peli y serie, o con y sin año): se juntan por nombre.
  const vistas = await q("SELECT clave, nombre, perfil, dia FROM top_vistas WHERE dia >= ? LIMIT 5000", hoy - 6).catch(() => []);
  const porTitulo = new Map();
  for (const v of vistas) {
    const titulo = limpio(v.nombre) || limpio(String(v.clave).split(":")[1]) || "Sin nombre";
    const k = titulo.toLowerCase();
    const x = porTitulo.get(k) || { titulo, perfiles: new Set(), ultimo: 0 };
    x.perfiles.add(v.perfil);
    x.ultimo = Math.max(x.ultimo, v.dia);
    porTitulo.set(k, x);
  }
  const top = [...porTitulo.values()].sort((a, b) => b.perfiles.size - a.perfiles.size || b.ultimo - a.ultimo).slice(0, 5)
    .map((x) => ({ titulo: x.titulo, n: x.perfiles.size }));

  const cuenta = {};
  for (const t of conTeles) cuenta[lugar(t.modelo)] = (cuenta[lugar(t.modelo)] || 0) + 1;
  const donde = LUGARES.map(([nombre, color]) => ({ nombre, color, n: cuenta[nombre] || 0 }));

  const meses = [];
  for (let i = 3; i >= 0; i--) {
    const m = (mes - i + 12) % 12, a = mes - i < 0 ? anio - 1 : anio;
    const ini = inicioMes(a, m), fin = inicioMes(m === 11 ? a + 1 : a, (m + 1) % 12);
    meses.push({ mes: MES[m], altas: enRango(altasMeses, ini, fin), renov: enRango(renov.map((r) => r.cuando), ini, fin) });
  }

  const sinVerT = sinVer.map((u) => ({ nombre: u.nombre, usuario: u.usuario, ultimo: u.ultimo ? `hace ${diaMx(now) - diaMx(u.ultimo)} días` : "nunca", vence: u.ilimitado ? "ilimitado" : u.hasta ? fechaCorta(u.hasta, now, false) : "—", whatsapp: u.whatsapp || "—" }));

  // La frase de abajo: cómo va el mes (y si ya hay datos del mes pasado, si están viendo más o menos).
  let nota = `En ${MESES[mes]} llevas ${altasMes} ${altasMes === 1 ? "alta" : "altas"} y ${renMes} ${renMes === 1 ? "renovación" : "renovaciones"}.`;
  const diasMes = diaMx(now) - diaMx(esteMes) + 1;
  const [esteA, antA] = await Promise.all([
    q("SELECT COUNT(*) AS n, COUNT(DISTINCT dia) AS d FROM actividad_dia WHERE dia >= ? AND dia <= ?", diaMx(esteMes), hoy).catch(() => [{}]),
    q("SELECT COUNT(*) AS n, COUNT(DISTINCT dia) AS d FROM actividad_dia WHERE dia >= ? AND dia < ?", diaMx(mesAnt), diaMx(esteMes)).catch(() => [{}]),
  ]);
  if ((antA[0]?.d || 0) >= 20 && diasMes >= 5) {
    const a = (esteA[0].n || 0) / diasMes, b = antA[0].n / antA[0].d;
    if (a > b * 1.1) nota += ` ¡Tus usuarios están viendo más que en ${MESES[(mes + 11) % 12]}!`;
    else if (a < b * 0.9) nota += ` Están viendo un poco menos que en ${MESES[(mes + 11) % 12]}.`;
    else nota += ` Están viendo igual que en ${MESES[(mes + 11) % 12]}.`;
  }

  return { cards, pendientes, semana: semanaGraf, por_renovar: porRenovar, lineas, top, donde, teles_total: conTeles.length, meses, sin_ver: sinVerT, nota };
}

function calendario(us, now, proveedor) {
  const d = mx(now);
  const anio = d.getUTCFullYear(), mes = d.getUTCMonth();
  const primero = new Date(Date.UTC(anio, mes, 1));
  const diasMes = new Date(Date.UTC(anio, mes + 1, 0)).getUTCDate();
  const offset = (primero.getUTCDay() + 6) % 7; // lunes = 0
  const enMes = (ms) => { const x = mx(ms); return x.getUTCFullYear() === anio && x.getUTCMonth() === mes; };
  const tonoDe = (ms) => (ms <= now ? "vencio" : ms < now + 7 * DIA ? "semana" : "despues");
  const eventos = [];
  const semana = [];
  const finSemana = now + 7 * DIA;
  const nm = (mes + 1) % 12, na = mes === 11 ? anio + 1 : anio;
  const siguiente = [];
  for (const u of us) {
    if (u.estado === "baja") continue;
    const corto = primerNombre(u.nombre);
    if (u.hasta && !u.ilimitado) {
      const esPrueba = ["prueba", "prueba_terminada"].includes(u.estado);
      if (enMes(u.hasta)) {
        eventos.push({ dia: mx(u.hasta).getUTCDate(), orden: u.hasta,
          texto: esPrueba ? (u.hasta <= now ? `${corto} (prueba)` : `${corto} ${hhmm(u.hasta)}`) : `${corto} ${hhmm(u.hasta)}`,
          tono: esPrueba && u.hasta > now ? "prueba" : tonoDe(u.hasta) });
      }
      if (u.hasta >= inicioDia(now) && u.hasta < finSemana) {
        semana.push({ orden: u.hasta, chip: `${DIA_C[mx(u.hasta).getUTCDay()]} ${mx(u.hasta).getUTCDate()}`, tono: esPrueba ? "prueba" : tonoDe(u.hasta),
          titulo: esPrueba ? `${u.nombre} termina su prueba` : u.sigue ? `Vence ${u.nombre} (y su ${proveedor})` : `Vence ${u.nombre}`,
          sub: u.hasta <= now ? `venció a las ${hhmm(u.hasta)}` : `a las ${hhmm(u.hasta)}` });
      }
      const x = mx(u.hasta);
      if (!esPrueba && x.getUTCFullYear() === na && x.getUTCMonth() === nm) siguiente.push({ orden: u.hasta, nombre: u.nombre, fecha: `${x.getUTCDate()} ${MES[nm]}` });
    }
    // Su línea (si su acceso no la sigue: si la sigue, es la misma fecha).
    const l = u.linea;
    if (l?.vence && !(u.sigue && u.hasta === l.vence)) {
      if (enMes(l.vence)) eventos.push({ dia: mx(l.vence).getUTCDate(), orden: l.vence, texto: l.usuario, tono: "linea" });
      if (l.vence >= inicioDia(now) && l.vence < finSemana) {
        semana.push({ orden: l.vence, chip: `${DIA_C[mx(l.vence).getUTCDay()]} ${mx(l.vence).getUTCDate()}`, tono: "linea",
          titulo: `Vence la ${proveedor} de ${corto} (${l.usuario})`, sub: l.vence <= now ? `venció a las ${hhmm(l.vence)}` : `a las ${hhmm(l.vence)}` });
      }
    }
  }
  eventos.sort((a, b) => a.orden - b.orden);
  semana.sort((a, b) => a.orden - b.orden);
  siguiente.sort((a, b) => a.orden - b.orden);
  const limpia = ({ orden, ...x }) => x;
  return {
    titulo: `${MESES[mes][0].toUpperCase()}${MESES[mes].slice(1)} ${anio}`,
    offset, dias: diasMes, hoy: d.getUTCDate(),
    eventos: eventos.map(limpia), semana: semana.map(limpia),
    siguiente: { titulo: `En ${MESES[nm]}`, filas: siguiente.map(limpia) },
  };
}

function familia(vivos, now, proveedor) {
  const rango = { vencido: 0, prueba_terminada: 0, vence_pronto: 1, prueba: 2, activo: 3, pausado: 4 };
  const lista = [...vivos].sort((a, b) => rango[a.estado] - rango[b.estado] || (a.ilimitado - b.ilimitado) || (a.hasta || 0) - (b.hasta || 0));
  const tarjetas = lista.map((u) => {
    let sub, barra;
    const h = u.hasta;
    if (u.estado === "pausado") { sub = "en pausa"; barra = 0; }
    else if (u.ilimitado) { sub = "ilimitado"; barra = 1; }
    else if (u.estado === "vencido") { sub = vencioHace(h, now); barra = 0; }
    else if (u.estado === "prueba_terminada") { sub = `su prueba terminó a las ${hhmm(h)}`; barra = 0; }
    else if (u.estado === "prueba") { sub = `prueba hasta ${fechaCorta(h, now, false)} ${hhmm(h)}`; barra = Math.max(0, Math.min(1, (h - now) / PRUEBA)); }
    else {
      const x = mx(h);
      const dd = diaMx(h) - diaMx(now);
      sub = `vence ${dd === 0 ? "hoy" : dd === 1 ? "mañana" : dd < 7 ? `${DIA_C[x.getUTCDay()]} ${x.getUTCDate()}` : `${x.getUTCDate()} ${MES[x.getUTCMonth()]}`} · ${hhmm(h)}`;
      barra = Math.max(0, Math.min(1, (h - now) / (30 * DIA)));
    }
    const l = u.linea;
    return {
      nombre: u.nombre, usuario: u.usuario, inicial: (u.nombre.trim()[0] || "?").toUpperCase(), tono: u.tono, sub, barra: Math.round(barra * 100) / 100,
      pie: l ? (l.vence ? `${proveedor} ${fechaCorta(l.vence, now, false)}${l.vence - now < 7 * DIA ? " · " + hhmm(l.vence) : ""}` : `${proveedor} sin fecha`) : "solo listas",
      teles: `${u.conectadas} de ${u.max_teles} teles`,
      pausa: u.estado === "pausado",
    };
  });
  const c = (f) => vivos.filter(f).length;
  const partes = [
    [c((u) => u.estado === "activo"), "al día", "al día"],
    [c((u) => u.estado === "vence_pronto"), "vence esta semana", "vencen esta semana"],
    [c((u) => ["vencido", "prueba_terminada"].includes(u.estado)), "venció", "vencieron"],
    [c((u) => u.estado === "prueba"), "en prueba", "en prueba"],
    [c((u) => u.estado === "pausado"), "en pausa", "en pausa"],
  ].filter(([n]) => n).map(([n, uno, varios]) => `${n} ${n === 1 ? uno : varios}`);
  return { tarjetas, resumen: partes.join(" · ") || "Todavía no hay usuarios" };
}

/** Cada 15 minutos: quién vio algo hoy (para «Cómo va la semana»). */
export async function actividadEnTareas(env, now = Date.now()) {
  await env.DB.prepare("INSERT OR IGNORE INTO actividad_dia (dia, usuario_id) SELECT DISTINCT ?, usuario_id FROM teles WHERE vista >= ?")
    .bind(diaMx(now), Math.max(inicioDia(now), now - 20 * MIN)).run();
}

/** Cuando se renueva a alguien (para «Renovaciones» y «Altas y renovaciones»). */
export async function anotarRenovacion(env, usuarioId, vence, now = Date.now()) {
  await env.DB.prepare("INSERT OR IGNORE INTO renovados (usuario_id, cuando, vence) VALUES (?, ?, ?)").bind(usuarioId, now, vence).run().catch(() => {});
}
