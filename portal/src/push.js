// Notificaciones del portal en tu compu o tu celular (Web Push): llegan aunque el portal esté cerrado.
//
// - Las llaves para firmar (VAPID) las crea el propio portal la primera vez y se quedan en su base de datos;
//   nadie tiene que crear ni copiar ninguna llave. La pública se le da al navegador al prender las notificaciones.
// - El aviso que le llega al navegador va vacío: el navegador (sw.js) pide al portal qué decir, con tu sesión
//   del portal. Así no viaja ningún dato de tus amigos por los servidores de avisos de Google, Mozilla o Apple.

import ICONO_192 from "./iconos/icono-192.png";
import ICONO_512 from "./iconos/icono-512.png";
import ICONO_MASCARA from "./iconos/icono-mascara.png";
import FAVICON from "./iconos/favicon.png";
import INSIGNIA from "./iconos/insignia.png";

const DIA = 86_400_000;
const enc = new TextEncoder();

const b64u = (buf) => {
  let s = "";
  for (const b of new Uint8Array(buf)) s += String.fromCharCode(b);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
};

async function leer(env, clave) {
  const r = await env.DB.prepare("SELECT valor FROM ajustes WHERE clave = ?").bind(clave).first();
  return r ? r.valor : null;
}
async function guardar(env, clave, valor) {
  await env.DB.prepare("INSERT INTO ajustes (clave, valor) VALUES (?, ?) ON CONFLICT(clave) DO UPDATE SET valor = excluded.valor")
    .bind(clave, String(valor)).run();
}

/** Las llaves del portal para firmar los avisos (se crean una sola vez). */
async function llaves(env) {
  let v = await leer(env, "push_vapid");
  if (!v) {
    const kp = await crypto.subtle.generateKey({ name: "ECDSA", namedCurve: "P-256" }, true, ["sign", "verify"]);
    const nuevo = JSON.stringify({ pub: b64u(await crypto.subtle.exportKey("raw", kp.publicKey)), jwk: await crypto.subtle.exportKey("jwk", kp.privateKey) });
    // Si dos pedidos llegan juntos, se queda la primera y las dos usan esa.
    await env.DB.prepare("INSERT INTO ajustes (clave, valor) VALUES ('push_vapid', ?) ON CONFLICT(clave) DO NOTHING").bind(nuevo).run();
    v = await leer(env, "push_vapid");
  }
  return JSON.parse(v);
}

async function firma(env, v, endpoint) {
  const origen = (await leer(env, "push_origen")) || "mailto:fitotv@users.noreply.github.com";
  const h = b64u(enc.encode(JSON.stringify({ typ: "JWT", alg: "ES256" })));
  const c = b64u(enc.encode(JSON.stringify({ aud: new URL(endpoint).origin, exp: Math.floor(Date.now() / 1000) + 12 * 3600, sub: origen })));
  const llave = await crypto.subtle.importKey("jwk", v.jwk, { name: "ECDSA", namedCurve: "P-256" }, false, ["sign"]);
  const s = await crypto.subtle.sign({ name: "ECDSA", hash: "SHA-256" }, llave, enc.encode(`${h}.${c}`));
  return `${h}.${c}.${b64u(s)}`;
}

/** Le avisa a un navegador que hay algo nuevo. Devuelve false si ese navegador ya no existe (se borra). */
async function tocar(env, v, s) {
  try {
    const r = await fetch(s.endpoint, {
      method: "POST",
      headers: { TTL: "86400", Urgency: "high", Authorization: `vapid t=${await firma(env, v, s.endpoint)}, k=${v.pub}`, "Content-Length": "0" },
    });
    if (r.status === 404 || r.status === 410) {
      await env.DB.prepare("DELETE FROM push_subs WHERE endpoint = ?").bind(s.endpoint).run();
      return false;
    }
    await env.DB.prepare("UPDATE push_subs SET error = ? WHERE endpoint = ?").bind(r.ok ? null : `HTTP ${r.status}`, s.endpoint).run();
    return r.ok;
  } catch (e) {
    await env.DB.prepare("UPDATE push_subs SET error = ? WHERE endpoint = ?").bind(String(e.message).slice(0, 200), s.endpoint).run();
    return false;
  }
}

/**
 * Una notificación para Fito en todas sus compus y celulares con las notificaciones prendidas.
 * Se guarda siempre (aunque ninguna compu las tenga prendidas): así sale en «Notificaciones recientes».
 * [ruta]: a dónde lleva al picarla (#/mensajes/…, #/vigencias, #/avisos). Nunca falla hacia afuera.
 */
export async function notificar(env, { titulo, texto, ruta = "", tipo = "aviso" }) {
  try {
    await env.DB.prepare("INSERT INTO push_notas (id, titulo, texto, ruta, tipo, creado) VALUES (?, ?, ?, ?, ?, ?)")
      .bind(crypto.randomUUID(), String(titulo).slice(0, 80), String(texto).slice(0, 240), ruta, tipo, Date.now()).run();
    const subs = (await env.DB.prepare("SELECT * FROM push_subs").all()).results;
    if (!subs.length) return;
    const v = await llaves(env);
    for (const s of subs) await tocar(env, v, s);
  } catch (e) {
    console.error("notificar:", e.message);
  }
}

/** Una vez al día, desde las 9 de la mañana: quién vence en la semana (aunque WhatsApp no esté listo). */
export async function pushEnTareas(env, now = Date.now()) {
  await env.DB.prepare("DELETE FROM push_notas WHERE creado < ?").bind(now - 30 * DIA).run();
  const d = new Date(now - 6 * 3_600_000);
  const dia = `${d.getUTCFullYear()}-${d.getUTCMonth() + 1}-${d.getUTCDate()}`;
  if (d.getUTCHours() < 9 || (await leer(env, "push_resumen")) === dia) return;
  // Aunque ninguna compu tenga las notificaciones prendidas: así sale en la campanita del portal.
  await guardar(env, "push_resumen", dia);
  const us = (await env.DB.prepare("SELECT nombre, vence FROM usuarios WHERE estado = 'activo' AND prueba = 0 AND ilimitado = 0 AND vence > ? AND vence <= ? ORDER BY vence")
    .bind(now, now + 7 * DIA).all()).results;
  if (!us.length) return;
  const cuando = (u) => {
    const dias = Math.ceil((u.vence - now) / DIA);
    return dias <= 1 ? "mañana" : `en ${dias} días`;
  };
  const lista = us.slice(0, 4).map((u) => `${u.nombre.split(" ")[0]} (${cuando(u)})`).join(", ") + (us.length > 4 ? ` y ${us.length - 4} más` : "");
  await notificar(env, { titulo: us.length === 1 ? "1 por renovar esta semana" : `${us.length} por renovar esta semana`, texto: lista, ruta: "#/vigencias", tipo: "vigencias" });
}

const MANIFIESTO = JSON.stringify({
  name: "SAGA+ · Administración",
  short_name: "SAGA+",
  description: "El portal de SAGA+: usuarios, películas, avisos y mensajes.",
  lang: "es-MX",
  start_url: "/#/usuarios",
  scope: "/",
  display: "standalone",
  background_color: "#070F1F",
  theme_color: "#070F1F",
  icons: [
    { src: "/icono-192.png?v=saga", sizes: "192x192", type: "image/png", purpose: "any" },
    { src: "/icono-512.png?v=saga", sizes: "512x512", type: "image/png", purpose: "any" },
    { src: "/icono-mascara.png?v=saga", sizes: "512x512", type: "image/png", purpose: "maskable" },
  ],
});

// El ayudante del navegador: recibe el aviso, pide al portal qué decir y abre el portal donde toca al picarlo.
const SW = `// FitoTV · notificaciones del portal
self.addEventListener("install", () => self.skipWaiting());
self.addEventListener("activate", (e) => e.waitUntil(self.clients.claim()));
self.addEventListener("push", (e) => {
  e.waitUntil((async () => {
    let notas = [];
    let ultima = null;
    try {
      const sub = await self.registration.pushManager.getSubscription();
      const r = await fetch("/admin/api/push/notas?e=" + encodeURIComponent(sub ? sub.endpoint : ""), { credentials: "same-origin", cache: "no-store" });
      if (r.ok) { const j = await r.json(); notas = j.notas || []; ultima = j.ultima || null; }
    } catch (er) {}
    let callada = false;
    if (!notas.length && ultima) { notas = [ultima]; callada = true; }
    if (!notas.length) notas = [{ titulo: "SAGA+", texto: "Tienes algo nuevo en el portal.", ruta: "", tipo: "aviso" }];
    for (const n of notas.slice(-3)) {
      await self.registration.showNotification(n.titulo, {
        body: n.texto, icon: "/icono-192.png", badge: "/insignia.png", lang: "es-MX",
        tag: n.tipo + ":" + (n.ruta || ""), renotify: !callada, silent: callada, data: { ruta: n.ruta || "" },
      });
    }
    // Las pestañas del portal abiertas ponen al día su campanita.
    for (const c of await self.clients.matchAll({ type: "window" })) c.postMessage({ fitotv: "nota" });
  })());
});
self.addEventListener("notificationclick", (e) => {
  e.notification.close();
  const destino = new URL("/" + (e.notification.data && e.notification.data.ruta || ""), self.location.origin).href;
  e.waitUntil((async () => {
    const abiertas = await self.clients.matchAll({ type: "window", includeUncontrolled: true });
    for (const c of abiertas) {
      if (new URL(c.url).origin === self.location.origin) { await c.focus(); return c.navigate(destino).catch(() => {}); }
    }
    return self.clients.openWindow(destino);
  })());
});
`;

/** Lo que el navegador pide sin sesión: el manifiesto, el ayudante y los íconos. */
export function archivosPush(url) {
  const png = (b) => new Response(b, { headers: { "content-type": "image/png", "cache-control": "public, max-age=86400" } });
  switch (url.pathname) {
    case "/manifest.webmanifest": return new Response(MANIFIESTO, { headers: { "content-type": "application/manifest+json; charset=utf-8", "cache-control": "public, max-age=3600" } });
    case "/sw.js": return new Response(SW, { headers: { "content-type": "text/javascript; charset=utf-8", "cache-control": "no-cache", "service-worker-allowed": "/" } });
    case "/icono-192.png": return png(ICONO_192);
    case "/icono-512.png": return png(ICONO_512);
    case "/icono-mascara.png": return png(ICONO_MASCARA);
    case "/favicon.png": return png(FAVICON);
    case "/insignia.png": return png(INSIGNIA);
  }
  return null;
}

/** /admin/api/push…: prender, apagar y probar las notificaciones de esta compu (ya con tu sesión del portal). */
export async function pushApi(req, env, url, now, h) {
  const p = url.pathname;
  const m = req.method;
  if (!p.startsWith("/admin/api/push")) return null;

  if (p === "/admin/api/push" && m === "GET") {
    const e = url.searchParams.get("e") || "";
    const s = e ? await env.DB.prepare("SELECT endpoint FROM push_subs WHERE endpoint = ?").bind(e).first() : null;
    return h.json({ clave: (await llaves(env)).pub, prendidas: !!s });
  }

  if (p === "/admin/api/push" && m === "POST") {
    const b = await h.body(req);
    const endpoint = String(b.endpoint || "");
    const p256dh = String(b.keys?.p256dh || "");
    const auth = String(b.keys?.auth || "");
    if (!/^https:\/\//.test(endpoint) || !p256dh || !auth) return h.err("El navegador no mandó bien sus datos. Vuelve a intentar.");
    await env.DB.prepare(
      "INSERT INTO push_subs (endpoint, p256dh, auth, nombre, creado, visto) VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT(endpoint) DO UPDATE SET p256dh = excluded.p256dh, auth = excluded.auth, nombre = excluded.nombre, error = NULL",
    ).bind(endpoint, p256dh, auth, String(b.nombre || "").slice(0, 60), now, now).run();
    await guardar(env, "push_origen", url.origin);
    return h.json({ ok: true });
  }

  if (p === "/admin/api/push" && m === "DELETE") {
    const b = await h.body(req);
    await env.DB.prepare("DELETE FROM push_subs WHERE endpoint = ?").bind(String(b.endpoint || "")).run();
    return h.json({ ok: true });
  }

  if (p === "/admin/api/push/prueba" && m === "POST") {
    const b = await h.body(req);
    const s = await env.DB.prepare("SELECT * FROM push_subs WHERE endpoint = ?").bind(String(b.endpoint || "")).first();
    if (!s) return h.err("Esta compu no tiene las notificaciones prendidas.");
    await env.DB.prepare("INSERT INTO push_notas (id, titulo, texto, ruta, tipo, creado, para) VALUES (?, ?, ?, ?, ?, ?, ?)")
      .bind(crypto.randomUUID(), "2 de 2 · por internet", "Si ves esta, el portal sí te puede avisar aunque lo tengas cerrado.", "#/avisos", "prueba", now, s.endpoint).run();
    const ok = await tocar(env, await llaves(env), s);
    return ok ? h.json({ ok: true }) : h.err("No se pudo mandar la prueba. Revisa que el navegador deje mostrar notificaciones.");
  }

  // La campanita del portal: lo de los últimos 30 días (lo de todas las compus y lo de esta), y desde cuándo ya se vio.
  if (p === "/admin/api/push/recientes" && m === "GET") {
    const e = url.searchParams.get("e") || "";
    const notas = (await env.DB.prepare("SELECT id, titulo, texto, ruta, tipo, creado FROM push_notas WHERE creado > ? AND (para IS NULL OR para = ?) ORDER BY creado DESC LIMIT 40").bind(now - 30 * DIA, e).all()).results;
    return h.json({ notas, vistas: Number(await leer(env, "notas_vistas")) || 0 });
  }
  if (p === "/admin/api/push/recientes" && m === "POST") {
    await guardar(env, "notas_vistas", now);
    return h.json({ ok: true });
  }

  // El ayudante del navegador pregunta qué decir: lo nuevo desde la última vez que preguntó (de hasta hace 1 día).
  if (p === "/admin/api/push/notas" && m === "GET") {
    const e = url.searchParams.get("e") || "";
    const s = e ? await env.DB.prepare("SELECT visto FROM push_subs WHERE endpoint = ?").bind(e).first() : null;
    const desde = Math.max(s?.visto || 0, now - DIA);
    const notas = (await env.DB.prepare("SELECT titulo, texto, ruta, tipo FROM push_notas WHERE creado > ? AND (para IS NULL OR para = ?) ORDER BY creado LIMIT 10").bind(desde, e).all()).results;
    if (s) await env.DB.prepare("UPDATE push_subs SET visto = ? WHERE endpoint = ?").bind(now, e).run();
    // Si ya se mostró todo (llegaron dos avisos juntos), se repite la última sin sonar: el navegador pide mostrar algo.
    const ultima = notas.length ? null : await env.DB.prepare("SELECT titulo, texto, ruta, tipo FROM push_notas WHERE creado > ? AND (para IS NULL OR para = ?) ORDER BY creado DESC LIMIT 1").bind(now - DIA, e).first();
    return h.json({ notas, ultima });
  }

  return null;
}
