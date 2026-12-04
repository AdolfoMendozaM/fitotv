// FitoTV · WhatsApp con la API de Meta (Cloud API).
// - Los avisos salen como plantillas que WhatsApp aprueba una vez (se mandan a revisión desde el portal).
// - Lo que tus amigos le escriben al número FitoTV te llega a tu WhatsApp de siempre. Tú contestas
//   deslizando ese mensaje y el portal se lo manda a esa persona como FitoTV. Todo queda en «Mensajes».
// - Una vez al día, si alguien está por vencer, te llega la lista a ti.
// - Meta firma cada aviso que manda al portal (X-Hub-Signature-256) con la llave secreta de la app (WA_SECRETO):
//   sin esa firma no se toma ningún mensaje, para que nadie pueda hacerse pasar por ti o por tus amigos.

import { notificar } from "./push.js";

const HORA = 3600_000;
const DIA = 24 * HORA;
/** Las 24 h que Meta deja contestar gratis, con un margen. */
const VENTANA = DIA - 10 * 60_000;
const MESES = ["enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre"];

const enc = new TextEncoder();
const hex = (buf) => [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, "0")).join("");
const API = (env) => String(env.WA_API || "https://graph.facebook.com/v27.0").replace(/\/+$/, "");

export const waListo = (env) => !!(env.WA_TOKEN && env.WA_PHONE_ID);

/** Teléfono para comparar: con lada y sin el «1» que WhatsApp le pone a los celulares de México. */
export function claveTel(t) {
  let d = String(t || "").replace(/\D/g, "");
  if (d.length === 10) d = "52" + d;
  if (d.length === 13 && d.startsWith("521")) d = "52" + d.slice(3);
  return d;
}
/** «55 1234 5678» para mostrar. */
export function mostrarTel(t) {
  const d = claveTel(t);
  if (d.length === 12 && d.startsWith("52")) return `${d.slice(2, 4)} ${d.slice(4, 8)} ${d.slice(8)}`;
  return d ? "+" + d : "";
}

// ---------------------------------------------------------------- plantillas

/** Las plantillas que no son avisos a tus amigos (las de los avisos están en AVISOS, en index.js). */
export const PARA_FITO = {
  para_fito: {
    titulo: "Mensaje para ti", cuando: "Si alguien escribe y no has hablado con FitoTV en 24 h (una vez, hasta que contestes)",
    texto: (d) => `Nuevo mensaje de ${d.quien} en FitoTV: «${d.texto}». Desliza este mensaje para contestarle.`,
    campos: ["quien", "texto"],
  },
  por_vencer: {
    titulo: "Por renovar (para ti)", cuando: "Una vez al día, el día que alguien llega a 7 días o a 1 día de vencer",
    texto: (d) => `Por renovar en FitoTV: ${d.lista}. Renuévalos desde el portal.`,
    campos: ["lista"],
  },
  respuesta: {
    titulo: "Tu respuesta después de 24 h", cuando: "Si contestas cuando ya pasaron 24 h desde su último mensaje",
    texto: (d) => `Hola ${d.nombre}, Fito te contestó sobre FitoTV: «${d.texto}». Si tienes otra duda, responde a este mensaje.`,
    campos: ["nombre", "texto"],
  },
};

/** La bienvenida va en dos mensajes: el aviso (sin contraseña) y el código para entrar, con el formato fijo que
 *  WhatsApp exige para mandar claves. Si WhatsApp no aprueba el código, va la sencilla (sin hablar de contraseñas:
 *  WhatsApp rechaza cualquier aviso que las mencione) y, en cuanto la persona contesta, el portal le manda su
 *  contraseña (gratis, porque ella escribió primero). */
export const BIENVENIDAS = {
  bienvenida_codigo: {
    titulo: "Bienvenida con código", cuando: "Al darlo de alta; enseguida le llega su código",
    texto: (d) => `Hola ${d.nombre}, ya tienes FitoTV. Tu usuario es ${d.usuario}. En un momento te llega tu código: escríbelo como contraseña en tu tele. ${d.acceso}. Guarda este número como FitoTV para recibir tus avisos.`,
    campos: ["nombre", "usuario", "acceso"],
  },
  codigo: {
    titulo: "Código para entrar", cuando: "Justo después de la bienvenida (texto fijo de WhatsApp)",
    texto: (d) => `Tu código de verificación es ${d.clave}. Por tu seguridad, no lo compartas.`,
    campos: ["clave"], autenticacion: true,
  },
  bienvenida_simple: {
    titulo: "Bienvenida de respaldo", cuando: "Solo si WhatsApp no aprueba el código. Su contraseña le llega en cuanto te conteste (o se la mandas tú)",
    texto: (d) => `Hola ${d.nombre}, ya tienes FitoTV. Tu usuario es ${d.usuario}. ${d.acceso}. Guarda este número como FitoTV para recibir tus avisos.`,
    campos: ["nombre", "usuario", "acceso"],
  },
};

/** Una contraseña que cabe en el mensaje de código de WhatsApp (letras y números, hasta 15). */
export const cabeEnCodigo = (clave) => /^[A-Za-z0-9]{1,15}$/.test(String(clave || ""));

const EJEMPLO = {
  nombre: "Ana", usuario: "ana.robles", clave: "482915", acceso: "Tu acceso es hasta el 31 de diciembre de 2026",
  fecha: "31 de diciembre de 2026", quien: "Ana Robles", texto: "Oye, ¿cómo lo pongo en la tele del cuarto?",
  lista: "Ana Robles (el 12 de marzo, en 7 días) y Luis Pérez (mañana)",
};
export const ejemplo = EJEMPLO;

/** El nombre de cada texto en WhatsApp. Si hay que cambiar uno que WhatsApp ya tiene, va con otro nombre
 *  (el viejo se queda allá sin usarse). fin_prueba: WhatsApp lo pasó a marketing por «si te gustó, avísale a Fito». */
const VERSIONES = { fin_prueba: "fitotv_fin_prueba_2" };
export const plantillaDe = (tipo) => VERSIONES[tipo] || `fitotv_${tipo}`;

/** Todas las plantillas: los avisos a tus amigos (la bienvenida, en sus dos formas) y las tuyas. */
export const todas = (AVISOS) => {
  const { bienvenida, ...resto } = AVISOS;
  return { ...BIENVENIDAS, ...resto, ...PARA_FITO };
};

/** El texto con los huecos {{1}}, {{2}}… como lo pide WhatsApp. */
const cuerpo = (t) => t.texto(Object.fromEntries(t.campos.map((c, i) => [c, `{{${i + 1}}}`])));
/** WhatsApp no acepta huecos vacíos, saltos de línea ni muchos espacios seguidos. */
const hueco = (v) => String(v ?? "").replace(/\s+/g, " ").trim().slice(0, 700) || "—";

// ---------------------------------------------------------------- ajustes

async function leer(env, clave) {
  const r = await env.DB.prepare("SELECT valor FROM ajustes WHERE clave = ?").bind(clave).first();
  return r ? r.valor : null;
}
async function guardar(env, clave, valor) {
  await env.DB.prepare("INSERT INTO ajustes (clave, valor) VALUES (?, ?) ON CONFLICT(clave) DO UPDATE SET valor = excluded.valor")
    .bind(clave, String(valor)).run();
}

// ---------------------------------------------------------------- Meta

async function graph(env, ruta, { method = "GET", body } = {}) {
  const res = await fetch(`${API(env)}/${ruta}`, {
    method,
    headers: { authorization: `Bearer ${env.WA_TOKEN}`, ...(body ? { "content-type": "application/json" } : {}) },
    body: body ? JSON.stringify(body) : undefined,
  });
  const out = await res.json().catch(() => ({}));
  if (!res.ok) throw new Error(String(out?.error?.error_user_msg || out?.error?.message || `WhatsApp respondió ${res.status}`).slice(0, 300));
  return out;
}

export async function mandarPlantilla(env, PL, to, tipo, datos) {
  const t = PL[tipo];
  const componentes = [{ type: "body", parameters: t.campos.map((c) => ({ type: "text", text: hueco(datos[c]) })) }];
  // El código lleva además el botón de copiar, con el mismo código.
  if (t.autenticacion) componentes.push({ type: "button", sub_type: "url", index: "0", parameters: [{ type: "text", text: hueco(datos[t.campos[0]]) }] });
  const idioma = t.autenticacion ? JSON.parse((await leer(env, "wa_plantillas")) || "{}")[plantillaDe(tipo)]?.idioma : "";
  const out = await graph(env, `${env.WA_PHONE_ID}/messages`, {
    method: "POST",
    body: {
      messaging_product: "whatsapp",
      to: claveTel(to),
      type: "template",
      template: {
        name: plantillaDe(tipo),
        language: { code: idioma || env.WA_IDIOMA || "es_MX" },
        components: componentes,
      },
    },
  });
  return out?.messages?.[0]?.id || null;
}

async function mandarTexto(env, to, texto, responde) {
  const out = await graph(env, `${env.WA_PHONE_ID}/messages`, {
    method: "POST",
    body: {
      messaging_product: "whatsapp",
      recipient_type: "individual",
      to: claveTel(to),
      type: "text",
      text: { body: String(texto).slice(0, 4000), preview_url: false },
      ...(responde ? { context: { message_id: responde } } : {}),
    },
  });
  return out?.messages?.[0]?.id || null;
}

// ---------------------------------------------------------------- estado de las plantillas

/** Lo que dice Meta de cada plantilla (se guarda un rato para no preguntar a cada rato). */
async function estadoPlantillas(env, { fresco = false } = {}) {
  const guardado = JSON.parse((await leer(env, "wa_plantillas")) || "{}");
  const hora = Number((await leer(env, "wa_plantillas_hora")) || 0);
  if (!waListo(env) || !env.WA_CUENTA) return guardado;
  const pendientes = Object.values(guardado).some((p) => p.estado !== "APPROVED");
  const edad = Date.now() - hora;
  if (!fresco && edad < (pendientes || !hora ? 20 * 60_000 : 6 * HORA)) return guardado;
  try {
    const out = await graph(env, `${env.WA_CUENTA}/message_templates?fields=name,status,language,category,rejected_reason&limit=200`);
    const nuevo = {};
    for (const p of out.data || []) {
      if (!String(p.name).startsWith("fitotv_")) continue;
      // El código puede estar en otro español (WhatsApp no tiene mensajes de código en todos los idiomas).
      if (p.language && p.language !== (env.WA_IDIOMA || "es_MX") && p.name !== "fitotv_codigo") continue;
      if (nuevo[p.name] && p.language !== (env.WA_IDIOMA || "es_MX")) continue;
      nuevo[p.name] = { estado: p.status, motivo: p.rejected_reason && p.rejected_reason !== "NONE" ? p.rejected_reason : "", idioma: p.language || "", categoria: p.category || "" };
    }
    await guardar(env, "wa_plantillas", JSON.stringify(nuevo));
    await guardar(env, "wa_plantillas_hora", Date.now());
    // Si WhatsApp acaba de rechazar alguno, te avisa a tu WhatsApp (y en Avisos queda el motivo).
    const rechazados = Object.keys(nuevo).filter((k) => nuevo[k].estado === "REJECTED" && guardado[k]?.estado !== "REJECTED");
    if (rechazados.length) await avisarRechazo(env, rechazados.map((k) => `«${k.replace(/^fitotv_/, "").replace(/_/g, " ")}»`));
    // En tu compu: lo que WhatsApp aprobó o rechazó desde la última vez.
    const nombre = (k) => `«${k.replace(/^fitotv_/, "").replace(/_\d+$/, "").replace(/_/g, " ")}»`;
    const aprobados = Object.keys(nuevo).filter((k) => nuevo[k].estado === "APPROVED" && guardado[k] && guardado[k].estado !== "APPROVED");
    if (aprobados.length) await notificar(env, { titulo: "WhatsApp aprobó textos", texto: `${aprobados.map(nombre).join(", ")} ya salen solos.`, ruta: "#/avisos", tipo: "plantillas" });
    if (rechazados.length) await notificar(env, { titulo: "WhatsApp rechazó textos", texto: `${rechazados.map(nombre).join(", ")}. El motivo está en Avisos.`, ruta: "#/avisos", tipo: "plantillas" });
    await guardar(env, "wa_plantillas_falla", "");
    return nuevo;
  } catch (e) {
    // Que se vea en Avisos: si no, parecería que WhatsApp no ha revisado nada.
    console.error("plantillas:", e.message);
    await guardar(env, "wa_plantillas_falla", `${Date.now()}|${String(e.message).slice(0, 200)}`);
    return guardado;
  }
}

/** Te avisa a tu WhatsApp que WhatsApp no aprobó un texto. Gratis si le escribiste a FitoTV en las últimas 24 h;
 *  si no, queda en Avisos del portal (y Meta también te avisa en tu cuenta). */
async function avisarRechazo(env, nombres) {
  try {
    const fito = await leer(env, "wa_fito");
    if (!fito || Date.now() - Number((await leer(env, "wa_fito_ultimo")) || 0) >= VENTANA) return;
    const lista = nombres.length > 1 ? `${nombres.slice(0, -1).join(", ")} y ${nombres.at(-1)}` : nombres[0];
    await mandarTexto(env, fito, `WhatsApp no aprobó ${nombres.length > 1 ? "estos textos" : "el texto"} de FitoTV: ${lista}. Mientras, ese aviso te queda en el portal con el botón para mandarlo tú. El motivo está en Avisos.`);
  } catch (e) {
    console.error("rechazo:", e.message);
  }
}

/** ¿Ya se puede mandar esta plantilla? Sin la cuenta (WA_CUENTA) no se puede revisar: no sale nada solo. */
export async function aprobada(env, tipo) {
  if (!env.WA_CUENTA) return false;
  const est = await estadoPlantillas(env);
  // Si WhatsApp lo pasó a marketing ya no sale solo: cuesta casi 5 veces más y no es un aviso.
  return est[plantillaDe(tipo)]?.estado === "APPROVED" && est[plantillaDe(tipo)]?.categoria !== "MARKETING";
}

/** Manda a revisión las que todavía no están en WhatsApp. Lo que no se pudo mandar queda con su motivo. */
async function mandarARevision(env, PL) {
  const antes = await estadoPlantillas(env, { fresco: true });
  const errores = [];
  const motivos = {};
  const idioma = env.WA_IDIOMA || "es_MX";
  for (const [tipo, t] of Object.entries(PL)) {
    const nombre = plantillaDe(tipo);
    if (antes[nombre]) continue;
    // Los mensajes de código no existen en todos los idiomas: si no hay en español de México, otro español.
    const idiomas = t.autenticacion ? [...new Set([idioma, "es", "es_ES"])] : [idioma];
    let ultimo = "";
    for (const lengua of idiomas) {
      try {
        await graph(env, `${env.WA_CUENTA}/message_templates`, {
          method: "POST",
          body: t.autenticacion
            ? {
              // Texto fijo de WhatsApp: «Tu código de verificación es <código>. Por tu seguridad, no lo compartas.»
              name: nombre,
              language: lengua,
              category: "AUTHENTICATION",
              components: [
                { type: "BODY", add_security_recommendation: true },
                { type: "BUTTONS", buttons: [{ type: "OTP", otp_type: "COPY_CODE" }] },
              ],
            }
            : {
              name: nombre,
              language: lengua,
              category: "UTILITY",
              components: [{ type: "BODY", text: cuerpo(t), example: { body_text: [t.campos.map((c) => hueco(EJEMPLO[c]))] } }],
            },
        });
        ultimo = "";
        break;
      } catch (e) {
        ultimo = e.message;
      }
    }
    if (ultimo) {
      // Los mensajes de código solo los deja crear a negocios verificados que ya mandaron muchos mensajes.
      if (t.autenticacion && /permis/i.test(ultimo)) ultimo = "WhatsApp solo deja mandar códigos a negocios verificados que ya mandaron miles de mensajes. Mientras, va la bienvenida de respaldo.";
      motivos[nombre] = ultimo;
      errores.push(`${t.titulo}: ${ultimo}`);
    }
  }
  await guardar(env, "wa_plantillas_errores", JSON.stringify(motivos));
  await guardar(env, "wa_plantillas_hora", 0);
  return { estado: await estadoPlantillas(env, { fresco: true }), errores };
}

// ---------------------------------------------------------------- la bienvenida

/** Qué formas de bienvenida ya aprobó WhatsApp. */
export async function formasBienvenida(env) {
  if (!waListo(env) || !env.WA_CUENTA) return { codigo: false, responde: false, codigoMal: false };
  const est = await estadoPlantillas(env);
  const fallas = JSON.parse((await leer(env, "wa_plantillas_errores")) || "{}");
  const ok = (n) => est[plantillaDe(n)]?.estado === "APPROVED" && est[plantillaDe(n)]?.categoria !== "MARKETING";
  // Rechazada, o que WhatsApp ni siquiera dejó mandarla a revisión (los códigos piden negocio verificado).
  const mal = (n) => ["REJECTED", "DISABLED", "PAUSED"].includes(est[plantillaDe(n)]?.estado) || (!est[plantillaDe(n)] && !!fallas[plantillaDe(n)]);
  return { codigo: ok("bienvenida_codigo") && ok("codigo"), responde: ok("bienvenida_simple"), codigoMal: mal("bienvenida_codigo") || mal("codigo") };
}

/** Cómo sale la bienvenida con esta contraseña: «codigo», «responde» o null (todavía no sale sola). */
export function comoSale(formas, clave) {
  const cabe = cabeEnCodigo(clave);
  if (cabe && formas.codigo) return "codigo";
  if ((!cabe || formas.codigoMal) && formas.responde) return "responde";
  return null;
}

/** Manda la bienvenida como se pueda. { id, olvidar } o null si todavía no se puede (se queda pendiente). */
export async function mandarBienvenida(env, PL, to, datos) {
  const modo = comoSale(await formasBienvenida(env), datos.clave);
  if (modo === "codigo") {
    const id = await mandarPlantilla(env, PL, to, "bienvenida_codigo", datos);
    await mandarPlantilla(env, PL, to, "codigo", datos);
    return { id, olvidar: true };
  }
  if (modo === "responde") return { id: await mandarPlantilla(env, PL, to, "bienvenida_simple", datos), olvidar: false };
  return null;
}

/** Si le mandamos «responde para recibir tu contraseña» y contestó: se la manda (gratis) y ya no se guarda. */
async function contrasenaAlContestar(env, u, tel) {
  if (!u) return;
  // La más reciente: la de su bienvenida o la de cuando le restableciste la contraseña.
  const a = await env.DB.prepare("SELECT id, datos FROM avisos WHERE usuario_id = ? AND tipo IN ('bienvenida', 'clave') AND estado IN ('enviado', 'leido', 'nota') ORDER BY programado DESC LIMIT 1").bind(u.id).first();
  if (!a) return;
  const d = JSON.parse(a.datos || "{}");
  if (!d.clave || d.clave === "••••••" || !d.porRespuesta || d.claveEnviada) return;
  await mandarTexto(env, tel, `Tu contraseña de FitoTV es *${d.clave}*. Entra con tu usuario ${u.usuario}; la primera vez, tu tele te pide poner una tuya.`);
  d.clave = "••••••";
  d.claveEnviada = Date.now();
  d.claveEnviadaPor = "fitotv";
  await env.DB.prepare("UPDATE avisos SET datos = ? WHERE id = ?").bind(JSON.stringify(d), a.id).run();
}

// ---------------------------------------------------------------- personas

/** Usuario del portal con ese WhatsApp (o null). */
async function usuarioPorTel(env, tel) {
  const rows = (await env.DB.prepare("SELECT id, nombre, usuario, vence, ilimitado, prueba, estado, telefono FROM usuarios WHERE telefono != ''").all()).results;
  return rows.find((u) => claveTel(u.telefono) === tel) || null;
}

async function nombreDe(env, tel) {
  const u = await usuarioPorTel(env, tel);
  if (u) return u.nombre;
  const r = await env.DB.prepare("SELECT nombre FROM mensajes WHERE telefono = ? AND direccion = 'entra' AND nombre != '' ORDER BY creado DESC LIMIT 1").bind(tel).first();
  return r?.nombre || mostrarTel(tel);
}

/** Su último mensaje por WhatsApp (lo que pide desde Mi cuenta no abre las 24 h de Meta: no cuenta). */
async function ultimoDeEllos(env, tel) {
  const r = await env.DB.prepare("SELECT MAX(creado) AS t FROM mensajes WHERE telefono = ? AND direccion = 'entra' AND via != 'cuenta'").bind(tel).first();
  return r?.t || 0;
}

const reenvio = (nombre, texto) => `*${nombre}* te escribió:\n«${texto}»\n\n_Desliza este mensaje para contestarle._`;

// ---------------------------------------------------------------- lo que llega

/** Lo que trae cada tipo de mensaje, en texto. */
function textoDe(m) {
  if (m.type === "text") return { texto: m.text?.body || "", escrito: true };
  if (m.type === "button") return { texto: m.button?.text || "", escrito: true };
  if (m.type === "interactive") return { texto: m.interactive?.button_reply?.title || m.interactive?.list_reply?.title || "", escrito: true };
  const que = { image: "Foto", video: "Video", audio: "Audio", document: "Archivo", sticker: "Sticker", location: "Ubicación", contacts: "Contacto" }[m.type];
  if (!que) return { texto: "[Un mensaje que no se puede ver aquí]", escrito: false };
  const pie = m[m.type]?.caption;
  return { texto: `[${que}${pie ? `: ${pie}` : ""}] Ábrelo pidiéndole que te lo mande por escrito; por ahora solo pasan los textos.`, escrito: false };
}

async function firmaValida(env, cabecera, raw, igual) {
  if (!env.WA_SECRETO || !cabecera || !cabecera.startsWith("sha256=")) return false;
  const key = await crypto.subtle.importKey("raw", enc.encode(env.WA_SECRETO), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  const firma = hex(await crypto.subtle.sign("HMAC", key, enc.encode(raw)));
  return igual(firma, cabecera.slice(7).toLowerCase());
}

/** El aviso de Meta: estados de lo que mandamos y los mensajes que llegan. */
export async function webhook(req, env, url, h) {
  if (req.method === "GET") {
    const ok = env.WA_VERIFICAR && url.searchParams.get("hub.mode") === "subscribe" && h.igual(url.searchParams.get("hub.verify_token") || "", env.WA_VERIFICAR);
    return ok ? new Response(url.searchParams.get("hub.challenge") || "") : new Response("no", { status: 403 });
  }
  if (req.method !== "POST") return new Response("no", { status: 405 });
  const raw = await req.text();
  if (!(await firmaValida(env, req.headers.get("x-hub-signature-256"), raw, h.igual))) return new Response("firma", { status: 401 });
  let b;
  try { b = JSON.parse(raw); } catch { return h.json({ ok: true }); }
  const PL = todas(h.AVISOS);
  const now = Date.now();
  for (const e of b.entry || []) for (const c of e.changes || []) {
    const v = c.value || {};
    if (c.field && c.field !== "messages") continue;
    if (v.metadata?.phone_number_id && String(v.metadata.phone_number_id) !== String(env.WA_PHONE_ID)) continue;
    for (const s of v.statuses || []) {
      const estado = s.status === "read" ? "leido" : s.status === "failed" ? "error" : null;
      if (!estado) continue;
      const error = s.errors?.[0]?.title || null;
      await env.DB.prepare("UPDATE avisos SET estado = ?, error = ? WHERE wa_id = ?").bind(estado, error, s.id).run();
      await env.DB.prepare("UPDATE mensajes SET estado = ?, error = ? WHERE wa_id = ? AND direccion = 'sale'").bind(estado, error, s.id).run();
    }
    const perfiles = Object.fromEntries((v.contacts || []).map((k) => [claveTel(k.wa_id), k.profile?.name || ""]));
    for (const m of v.messages || []) {
      if (m.type === "reaction" || m.type === "system") continue;
      // Meta a veces manda el mismo aviso dos veces: cada mensaje se toma una sola vez.
      const nuevo = await env.DB.prepare("INSERT OR IGNORE INTO wa_vistos (wa_id, creado) VALUES (?, ?)").bind(String(m.id), now).run();
      if (!nuevo.meta?.changes) continue;
      try {
        const de = claveTel(m.from);
        const fito = await leer(env, "wa_fito");
        if (fito && de === fito) await deFito(env, PL, m, now);
        else await deAmigo(env, PL, m, de, perfiles[de] || "", now);
      } catch (er) {
        console.error("whatsapp:", er.message);
      }
    }
  }
  return h.json({ ok: true });
}

async function deAmigo(env, PL, m, tel, perfil, now) {
  const { texto } = textoDe(m);
  const u = await usuarioPorTel(env, tel);
  await env.DB.prepare(
    "INSERT INTO mensajes (id, telefono, usuario_id, nombre, direccion, texto, via, wa_id, estado, reenviado, leido, creado) VALUES (?, ?, ?, ?, 'entra', ?, 'whatsapp', ?, '', 0, 0, ?)",
  ).bind(crypto.randomUUID(), tel, u?.id || null, String(u?.nombre || perfil || "").slice(0, 80), texto.slice(0, 4000), String(m.id), now).run();
  try {
    await contrasenaAlContestar(env, u, tel);
  } catch (e) {
    console.error("contraseña:", e.message);
  }
  await reenviarPendientes(env, PL, now);
  // También en tu compu (si prendiste las notificaciones del portal).
  const quien = String(u?.nombre || perfil || mostrarTel(tel)).split(" ")[0];
  await notificar(env, { titulo: `Mensaje de ${quien}`, texto: texto.slice(0, 160) || "Te mandó algo por WhatsApp.", ruta: `#/mensajes/${tel}`, tipo: `msg:${tel}` });
}

/** Te pasa a tu WhatsApp lo que te escribieron. Con tus 24 h abiertas es gratis; si no, un solo aviso hasta que contestes. */
export async function reenviarPendientes(env, PL, now = Date.now()) {
  if (!waListo(env)) return;
  const fito = await leer(env, "wa_fito");
  if (!fito) return;
  const pend = (await env.DB.prepare("SELECT * FROM mensajes WHERE direccion = 'entra' AND reenviado = 0 ORDER BY creado LIMIT 20").all()).results;
  if (!pend.length) return;
  const ultFito = Number((await leer(env, "wa_fito_ultimo")) || 0);
  if (now - ultFito < VENTANA) {
    for (const p of pend) {
      const id = await mandarTexto(env, fito, reenvio(p.nombre || (await nombreDe(env, p.telefono)), p.texto));
      if (id) await env.DB.prepare("INSERT OR REPLACE INTO reenvios (wa_id, telefono, creado) VALUES (?, ?, ?)").bind(id, p.telefono, now).run();
      await env.DB.prepare("UPDATE mensajes SET reenviado = 1 WHERE id = ?").bind(p.id).run();
    }
    return;
  }
  const alerta = Number((await leer(env, "wa_fito_alerta")) || 0);
  if (alerta > ultFito && now - alerta < DIA) return; // ya te avisamos: los demás te llegan en cuanto contestes
  if (!(await aprobada(env, "para_fito"))) return;
  const p = pend[pend.length - 1];
  const quien = p.nombre || (await nombreDe(env, p.telefono));
  const id = await mandarPlantilla(env, PL, fito, "para_fito", { quien, texto: p.texto });
  if (id) await env.DB.prepare("INSERT OR REPLACE INTO reenvios (wa_id, telefono, creado) VALUES (?, ?, ?)").bind(id, p.telefono, now).run();
  await env.DB.prepare("UPDATE mensajes SET reenviado = 1 WHERE id = ?").bind(p.id).run();
  await guardar(env, "wa_fito_alerta", now);
}

async function deFito(env, PL, m, now) {
  const fito = await leer(env, "wa_fito");
  await guardar(env, "wa_fito_ultimo", now);
  const { texto, escrito } = textoDe(m);
  const ctx = m.context?.id ? String(m.context.id) : "";
  const de = ctx ? await env.DB.prepare("SELECT telefono FROM reenvios WHERE wa_id = ?").bind(ctx).first() : null;
  if (de) {
    const nombre = await nombreDe(env, de.telefono);
    if (!escrito || !texto.trim()) {
      await mandarTexto(env, fito, `Por ahora solo puedo pasarle textos a ${nombre}. Escríbele tu respuesta con palabras.`, m.id);
    } else {
      try {
        const r = await responder(env, PL, de.telefono, texto, "whatsapp", now);
        await mandarTexto(env, fito, `Listo, se lo mandé a ${r.nombre}.${r.gratis ? "" : " Como ya habían pasado 24 h, le llegó como aviso."}`, m.id);
      } catch (e) {
        await mandarTexto(env, fito, `No se pudo mandar a ${nombre}: ${e.message}`, m.id);
      }
    }
  } else {
    // Sin deslizar (o a un mensaje que no es de nadie): cómo se contesta, sin repetirlo a cada rato.
    const ayuda = Number((await leer(env, "wa_fito_ayuda")) || 0);
    if (now - ayuda > 10 * 60_000) {
      await guardar(env, "wa_fito_ayuda", now);
      await mandarTexto(env, fito, "Hola, Fito. Aquí te llegan los mensajes de tus amigos y tus avisos de FitoTV. Para contestarle a alguien, desliza el mensaje de esa persona y escribe tu respuesta.", m.id);
    }
  }
  // Ya abriste tus 24 h: lo que estaba esperando te llega gratis.
  await reenviarPendientes(env, PL, now);
}

/** Le manda tu respuesta a esa persona como FitoTV: texto si te escribió hace menos de 24 h; si no, como aviso. */
async function responder(env, PL, tel, texto, via, now) {
  const limpio = String(texto || "").trim().slice(0, 3500);
  if (!limpio) throw new Error("Escribe algo.");
  const u = await usuarioPorTel(env, tel);
  const nombre = await nombreDe(env, tel);
  const gratis = now - (await ultimoDeEllos(env, tel)) < VENTANA;
  let id;
  if (gratis) id = await mandarTexto(env, tel, `*Fito:* ${limpio}`);
  else {
    if (!(await aprobada(env, "respuesta"))) throw new Error("pasaron más de 24 h desde su último mensaje y WhatsApp todavía no aprueba el aviso «Tu respuesta después de 24 h».");
    const primero = /^\d/.test(nombre) || nombre.startsWith("+") ? "de nuevo" : nombre.split(" ")[0];
    id = await mandarPlantilla(env, PL, tel, "respuesta", { nombre: primero, texto: limpio });
  }
  await env.DB.prepare(
    "INSERT INTO mensajes (id, telefono, usuario_id, nombre, direccion, texto, via, wa_id, estado, reenviado, leido, creado) VALUES (?, ?, ?, '', 'sale', ?, ?, ?, 'enviado', 1, 1, ?)",
  ).bind(crypto.randomUUID(), tel, u?.id || null, limpio, via, id, now).run();
  await env.DB.prepare("UPDATE mensajes SET leido = 1 WHERE telefono = ? AND direccion = 'entra'").bind(tel).run();
  return { nombre, gratis };
}

// ---------------------------------------------------------------- cada 15 minutos

/** Fecha en México: [año, mes, día] y la hora. */
function mx(ms) {
  const d = new Date(ms - 6 * HORA);
  return { dia: Date.UTC(d.getUTCFullYear(), d.getUTCMonth(), d.getUTCDate()), hora: d.getUTCHours(), texto: `${d.getUTCDate()} de ${MESES[d.getUTCMonth()]}` };
}

function listaPorVencer(us, now) {
  const hoy = mx(now).dia;
  const partes = us.map((u) => {
    const f = mx(u.vence);
    const dias = Math.round((f.dia - hoy) / DIA);
    return `${u.nombre} (${dias <= 0 ? "hoy" : dias === 1 ? "mañana" : `el ${f.texto}, en ${dias} días`})`;
  });
  return partes.length > 1 ? `${partes.slice(0, -1).join(", ")} y ${partes.at(-1)}` : partes[0];
}

export async function whatsappEnTareas(env, AVISOS, now = Date.now()) {
  // Lo viejo se borra solo: mensajes de hace más de 6 meses y los datos para contestar de hace más de 30 días.
  await env.DB.prepare("DELETE FROM mensajes WHERE creado < ?").bind(now - 180 * DIA).run();
  await env.DB.prepare("DELETE FROM reenvios WHERE creado < ?").bind(now - 30 * DIA).run();
  await env.DB.prepare("DELETE FROM wa_vistos WHERE creado < ?").bind(now - 7 * DIA).run();
  if (!waListo(env)) return;
  const PL = todas(AVISOS);
  try {
    await reenviarPendientes(env, PL, now);
  } catch (e) {
    console.error("reenviar:", e.message);
  }
  // Tu resumen de los que vencen, una vez al día desde las 9 de la mañana.
  const fito = await leer(env, "wa_fito");
  const hoy = mx(now);
  const desde = Number(env.WA_RESUMEN_HORA ?? 9); // (las pruebas locales lo cambian; en el portal siempre son las 9)
  if (!fito || hoy.hora < desde || (await leer(env, "wa_resumen")) === String(hoy.dia)) return;
  const us = (await env.DB.prepare("SELECT nombre, vence FROM usuarios WHERE estado = 'activo' AND prueba = 0 AND ilimitado = 0 AND vence > ? AND vence <= ? ORDER BY vence")
    .bind(now, now + 7 * DIA).all()).results;
  const toca = us.some((u) => u.vence - now > 6 * DIA || u.vence - now <= DIA);
  if (!toca) return guardar(env, "wa_resumen", hoy.dia);
  const lista = listaPorVencer(us, now);
  try {
    if (now - Number((await leer(env, "wa_fito_ultimo")) || 0) < VENTANA) await mandarTexto(env, fito, `*Por renovar en FitoTV:* ${lista}.\nRenuévalos desde el portal.`);
    else if (await aprobada(env, "por_vencer")) await mandarPlantilla(env, PL, fito, "por_vencer", { lista });
    else return; // se intenta otra vez en la siguiente vuelta, cuando ya esté aprobada
    await guardar(env, "wa_resumen", hoy.dia);
  } catch (e) {
    console.error("resumen:", e.message);
  }
}

// ---------------------------------------------------------------- el portal

export async function nuevosMensajes(env) {
  const r = await env.DB.prepare("SELECT COUNT(DISTINCT telefono) AS n FROM mensajes WHERE direccion = 'entra' AND leido = 0").first();
  return r?.n || 0;
}

export async function whatsappApi(req, env, url, now, h) {
  const p = url.pathname;
  const m = req.method;
  const PL = todas(h.AVISOS);

  if (p === "/admin/api/mensajes" && m === "GET") {
    const ultimos = (await env.DB.prepare(
      "SELECT * FROM (SELECT x.*, ROW_NUMBER() OVER (PARTITION BY telefono ORDER BY creado DESC) AS n FROM mensajes x) WHERE n = 1 ORDER BY creado DESC LIMIT 100",
    ).all()).results;
    const cuentas = (await env.DB.prepare(
      "SELECT telefono, SUM(CASE WHEN direccion = 'entra' AND leido = 0 THEN 1 ELSE 0 END) AS nuevos, MAX(CASE WHEN direccion = 'entra' AND via != 'cuenta' THEN creado END) AS ultimo_entra FROM mensajes GROUP BY telefono",
    ).all()).results;
    const porTel = Object.fromEntries(cuentas.map((c) => [c.telefono, c]));
    const usuarios = (await env.DB.prepare("SELECT id, nombre, usuario, telefono FROM usuarios WHERE telefono != ''").all()).results;
    const deUsuario = Object.fromEntries(usuarios.map((u) => [claveTel(u.telefono), u]));
    const conversaciones = [];
    for (const x of ultimos) {
      const u = deUsuario[x.telefono];
      const c = porTel[x.telefono] || {};
      conversaciones.push({
        telefono: x.telefono, numero: mostrarTel(x.telefono),
        nombre: u?.nombre || (await nombreDe(env, x.telefono)), usuario: u ? { id: u.id, usuario: u.usuario } : null,
        ultimo: { texto: x.texto, tuyo: x.direccion === "sale", creado: x.creado },
        nuevos: c.nuevos || 0, gratisHasta: c.ultimo_entra ? c.ultimo_entra + VENTANA : null,
      });
    }
    return h.json({ conversaciones, whatsapp: waListo(env), fito: !!(await leer(env, "wa_fito")), ahora: now });
  }

  let mm = p.match(/^\/admin\/api\/mensajes\/(\d{8,15})$/);
  if (mm && m === "GET") {
    const tel = claveTel(mm[1]);
    const lista = (await env.DB.prepare("SELECT id, direccion, texto, via, estado, error, creado FROM mensajes WHERE telefono = ? ORDER BY creado DESC LIMIT 200").bind(tel).all()).results.reverse();
    await env.DB.prepare("UPDATE mensajes SET leido = 1 WHERE telefono = ? AND direccion = 'entra' AND leido = 0").bind(tel).run();
    const u = await usuarioPorTel(env, tel);
    const ult = await ultimoDeEllos(env, tel);
    return h.json({
      telefono: tel, numero: mostrarTel(tel), nombre: await nombreDe(env, tel),
      usuario: u ? { id: u.id, usuario: u.usuario, vence: u.ilimitado ? null : u.vence, ilimitado: !!u.ilimitado } : null,
      gratisHasta: ult ? ult + VENTANA : null, mensajes: lista, whatsapp: waListo(env), ahora: now,
    });
  }
  if (mm && m === "POST") {
    if (!waListo(env)) return h.err("WhatsApp todavía no está conectado.");
    if (await h.demasiados(env, "wa-portal", 40)) return h.err("Muchos mensajes seguidos. Espera unos minutos.", 429);
    const b = await h.body(req);
    try {
      const r = await responder(env, PL, claveTel(mm[1]), b.texto, "portal", now);
      return h.json({ ok: true, gratis: r.gratis });
    } catch (e) {
      return h.err(`No se pudo mandar: ${e.message}`);
    }
  }

  if (p === "/admin/api/whatsapp" && m === "GET") {
    const est = await estadoPlantillas(env, { fresco: url.searchParams.has("revisar") });
    const fallas = JSON.parse((await leer(env, "wa_plantillas_errores")) || "{}");
    const fito = await leer(env, "wa_fito");
    // El número FitoTV como lo muestra WhatsApp (se pregunta una vez).
    let numero = env.WA_NUMERO || (await leer(env, "wa_numero")) || "";
    if (!numero && waListo(env)) {
      try {
        const n = await graph(env, `${env.WA_PHONE_ID}?fields=display_phone_number`);
        numero = n.display_phone_number || "";
        if (numero) await guardar(env, "wa_numero", numero);
      } catch (e) {
        console.error("número:", e.message);
      }
    }
    return h.json({
      conectada: waListo(env), numero, cuenta: !!env.WA_CUENTA, secreto: !!env.WA_SECRETO, bienvenida: await formasBienvenida(env),
      revisado: Number((await leer(env, "wa_plantillas_hora")) || 0) || null,
      falla: ((await leer(env, "wa_plantillas_falla")) || "").split("|").slice(1).join("|"),
      fito: fito ? mostrarTel(fito) : "", fitoGratisHasta: Number((await leer(env, "wa_fito_ultimo")) || 0) + VENTANA,
      webhook: { url: `${url.origin}/whatsapp`, token: env.WA_VERIFICAR || "" },
      plantillas: Object.entries(PL).map(([tipo, t]) => ({
        tipo, nombre: plantillaDe(tipo), titulo: t.titulo, cuando: t.cuando, ejemplo: t.texto(EJEMPLO),
        estado: est[plantillaDe(tipo)]?.estado || "", marketing: est[plantillaDe(tipo)]?.categoria === "MARKETING", motivo: est[plantillaDe(tipo)]?.motivo || "", error: est[plantillaDe(tipo)] ? "" : fallas[plantillaDe(tipo)] || "", para: PARA_FITO[tipo] ? (tipo === "respuesta" ? "amigos" : "ti") : "amigos", bienvenida: !!BIENVENIDAS[tipo],
      })),
      ahora: now,
    });
  }
  if (p === "/admin/api/whatsapp" && m === "PATCH") {
    const b = await h.body(req);
    const tel = claveTel(b.fito);
    if (!tel) {
      await env.DB.prepare("DELETE FROM ajustes WHERE clave = 'wa_fito'").run();
      return h.json({ ok: true, fito: "" });
    }
    if (tel.length < 11 || tel.length > 15) return h.err("Escribe tu WhatsApp a 10 dígitos (o con lada de otro país).");
    await guardar(env, "wa_fito", tel);
    return h.json({ ok: true, fito: mostrarTel(tel) });
  }
  if (p === "/admin/api/whatsapp/plantillas" && m === "POST") {
    if (!waListo(env) || !env.WA_CUENTA) return h.err("Faltan la llave y los datos de la cuenta de WhatsApp (WA_TOKEN, WA_PHONE_ID y WA_CUENTA).");
    const r = await mandarARevision(env, PL);
    return h.json({ ok: !r.errores.length, errores: r.errores });
  }
  return null;
}

// ---------------------------------------------------------------- Mi cuenta (el portal de tus amigos)

/** El número FitoTV para wa.me (con lada, sin el «1» de celular), para el botón «Escribirle a Fito» de Mi cuenta ("" si todavía no se sabe). */
export async function numeroFitoTV(env) {
  let numero = env.WA_NUMERO || (await leer(env, "wa_numero")) || "";
  if (!numero && waListo(env)) {
    try {
      const n = await graph(env, `${env.WA_PHONE_ID}?fields=display_phone_number`);
      numero = n.display_phone_number || "";
      if (numero) await guardar(env, "wa_numero", numero);
    } catch (e) {
      console.error("número:", e.message);
    }
  }
  return claveTel(numero);
}

/**
 * Lo que alguien pide desde Mi cuenta (renovar) entra como un mensaje suyo: te llega a tu WhatsApp como los demás,
 * lo contestas deslizándolo y queda en «Mensajes». No abre las 24 h de Meta: si no te ha escrito por WhatsApp,
 * tu respuesta le llega como el aviso «Tu respuesta después de 24 h».
 */
export async function pedidoDeCuenta(env, AVISOS, u, texto, now = Date.now()) {
  const tel = claveTel(u.telefono);
  if (!tel) return false;
  await env.DB.prepare(
    "INSERT INTO mensajes (id, telefono, usuario_id, nombre, direccion, texto, via, wa_id, estado, reenviado, leido, creado) VALUES (?, ?, ?, ?, 'entra', ?, 'cuenta', NULL, '', 0, 0, ?)",
  ).bind(crypto.randomUUID(), tel, u.id, String(u.nombre || "").slice(0, 80), String(texto).slice(0, 4000), now).run();
  try {
    await reenviarPendientes(env, todas(AVISOS), now);
  } catch (e) {
    console.error("reenviar:", e.message);
  }
  return true;
}

/**
 * El código para cambiar la contraseña desde Mi cuenta. Sale con el mensaje de código de WhatsApp si ya está aprobado;
 * si no, como texto normal cuando esa persona le escribió a FitoTV en las últimas 24 h (Meta lo deja gratis).
 * Si no se puede de ninguna forma: { ok: false, ventana: true } (Mi cuenta le pide mandar un WhatsApp primero).
 */
export async function mandarCodigoClave(env, AVISOS, telefono, codigo, now = Date.now()) {
  if (!waListo(env)) return { ok: false };
  const tel = claveTel(telefono);
  if (await aprobada(env, "codigo")) {
    await mandarPlantilla(env, todas(AVISOS), tel, "codigo", { clave: codigo });
    return { ok: true };
  }
  if (now - (await ultimoDeEllos(env, tel)) < VENTANA) {
    await mandarTexto(env, tel, `Tu código para cambiar tu contraseña de FitoTV es *${codigo}*. Vence en 10 minutos. Si no lo pediste, ignora este mensaje.`);
    return { ok: true };
  }
  return { ok: false, ventana: true };
}
