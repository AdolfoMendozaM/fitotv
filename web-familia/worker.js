// La web de la familia:
// - Las páginas van SIN candado (http) para que el navegador deje ver los canales del proveedor, que son http.
//   Viven en el puerto 8080: desde Chrome 154 el navegador le pone candado a toda dirección http normal y, si
//   la web lo regresa a http, ya no lo deja pasar (ERR_TOO_MANY_REDIRECTS o «¿continuar sin candado?»).
//   A un puerto que no es el normal no le pone candado. Por eso, a Chrome (y Edge, Opera…), con candado o sin
//   él, se le manda ahí. Safari (iPhone, iPad, Mac) y los demás se quedan en la dirección normal, como antes:
//   ahí sí abren y el 8080 en el iPhone se quedaba cargando.
// - /api/ va CON candado (https) al portal por dentro de Cloudflare (enlace PORTAL, sin escribir su dirección):
//   así el usuario, la contraseña y la sesión siempre viajan cifrados. Solo pasan preguntas del portal; el video
//   nunca pasa por aquí (va directo del proveedor al navegador).
const LOCAL = /^(localhost|127\.0\.0\.1)$/;
const PUERTO = "8080";
// web.tv.<dominio>: la misma web en una dirección SIN candado de ningún tipo. Chrome (en su modo estricto) se
// olvida de «Ir al sitio» cuando la dirección sí tiene candado; aquí no lo tiene, así que lo recuerda.
const TV = "web.tv.";
const CHROMIUM = /\b(Chrome|Chromium|CriOS|EdgiOS|Edg|EdgA|OPR|SamsungBrowser|YaBrowser)\//;

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.pathname.startsWith("/api/")) return portal(request, env, url);
    if (!LOCAL.test(url.hostname)) {
      // Chrome y compañía: web.tv.<dominio> en el 8080 (sin candado posible: Chrome recuerda «Ir al sitio»).
      // Safari y los demás: la dirección normal, sin candado, como siempre.
      const puerto = url.port || ((request.headers.get("host") || "").match(/:(\d+)$/) || [])[1] || "";
      const base = url.hostname.replace(/^web\.tv\./, "").replace(/^www\./, "");
      const chromium = CHROMIUM.test(request.headers.get("user-agent") || "");
      const host = chromium ? TV + base : base;
      const destino = chromium ? PUERTO : "";
      if (url.protocol === "https:" || url.hostname !== host || puerto !== destino) {
        url.protocol = "http:";
        url.hostname = host;
        url.port = destino;
        return new Response(null, { status: 302, headers: { Location: url.toString(), "Cache-Control": "no-store", Vary: "User-Agent" } });
      }
    }
    const r = await env.ASSETS.fetch(request);
    const out = new Response(r.body, r);
    out.headers.set("x-frame-options", "DENY");
    out.headers.set("referrer-policy", "no-referrer");
    out.headers.set("x-content-type-options", "nosniff");
    return out;
  },
};

async function portal(request, env, url) {
  const origen = request.headers.get("origin") || "";
  // Solo la propia web (la misma dirección, en su puerto) puede leer lo que contesta el portal.
  const propio = [`http://${url.hostname}:${PUERTO}`, `http://${url.hostname}`, `https://${url.hostname}`, `http://${TV}${url.hostname}:${PUERTO}`].includes(origen);
  const permiso = propio ? {
    "access-control-allow-origin": origen,
    "access-control-allow-methods": "GET, POST, PUT, DELETE",
    "access-control-allow-headers": "authorization, content-type",
    "access-control-max-age": "600",
    vary: "Origin",
  } : {};
  if (request.method === "OPTIONS") return new Response(null, { status: propio ? 204 : 403, headers: permiso });
  if (url.protocol !== "https:" && !LOCAL.test(url.hostname)) {
    return new Response(JSON.stringify({ error: "Esta parte solo funciona con conexión segura." }), { status: 403, headers: { "content-type": "application/json; charset=utf-8", ...permiso } });
  }
  if (!env.PORTAL) return new Response(JSON.stringify({ error: "El portal no está conectado." }), { status: 503, headers: { "content-type": "application/json; charset=utf-8", ...permiso } });
  // Una lista M3U de tu cuenta (como «Canales»): se lee aquí porque su servidor no deja que la web la lea directo.
  const ml = url.pathname.match(/^\/api\/lista\/([\w-]{1,64})$/);
  if (ml && request.method === "GET") {
    const r = await lista(request, env, url, ml[1]);
    for (const [k, v] of Object.entries(permiso)) r.headers.set(k, v);
    return r;
  }
  const r = await env.PORTAL.fetch(request);
  if (!propio) return r;
  const out = new Response(r.body, r);
  for (const [k, v] of Object.entries(permiso)) out.headers.set(k, v);
  return out;
}

// ---------------------------------------------------------------- listas M3U

const jsonResp = (d, status = 200) => new Response(JSON.stringify(d), { status, headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" } });

async function sha256(t) {
  const b = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(t));
  return [...new Uint8Array(b)].map((x) => x.toString(16).padStart(2, "0")).join("");
}

/** Los canales en vivo de una lista de la cuenta (solo de las listas que el portal le dio a esa sesión). */
async function lista(request, env, url, id) {
  const auth = request.headers.get("authorization") || "";
  const c = await env.PORTAL.fetch(new Request(new URL("/api/cuenta", url).toString(), { headers: { authorization: auth, "content-type": "application/json" } }));
  if (!c.ok) return new Response(await c.text(), { status: c.status, headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" } });
  const cuenta = await c.json().catch(() => ({}));
  const l = (cuenta.listas || []).find((x) => String(x.id) === id);
  if (!l || !l.url) return jsonResp({ error: "Esa lista ya no está en tu cuenta." }, 404);
  let texto;
  try {
    const host = new URL(l.url).hostname;
    // Cloudflare no deja que este servidor lea direcciones de puros números (IP): se dice claro.
    if (/^\d{1,3}(\.\d{1,3}){3}$/.test(host) || host.includes(":")) return jsonResp({ error: "La lista está en una dirección de puros números (IP) y la web no la puede leer." }, 502);
    const pedido = new Request(l.url, { headers: { "user-agent": "SAGA+ web" } });
    const r = host.startsWith("fitotv-playlist.") && env.PLAYLIST ? await env.PLAYLIST.fetch(pedido) : await fetch(pedido);
    if (!r.ok) return jsonResp({ error: `La lista no respondió (${r.status}).` }, 502);
    let datos = new Uint8Array(await r.arrayBuffer());
    if (datos[0] === 0x1f && datos[1] === 0x8b) datos = new Uint8Array(await new Response(new Blob([datos]).stream().pipeThrough(new DecompressionStream("gzip"))).arrayBuffer());
    texto = new TextDecoder().decode(datos);
  } catch {
    return jsonResp({ error: "La lista no respondió." }, 502);
  }
  const canales = await leerM3u(texto);
  const grupos = [];
  const idGrupo = new Map();
  for (const ch of canales) {
    if (!idGrupo.has(ch.grupo)) { idGrupo.set(ch.grupo, String(grupos.length + 1)); grupos.push({ id: String(grupos.length + 1), nombre: ch.grupo }); }
    ch.cat = idGrupo.get(ch.grupo);
  }
  // El código de su guía: el mismo que usa GitHub para armarla (sha-256 de la dirección).
  return jsonResp({ id: l.id, nombre: l.nombre, codigo: (await sha256(l.url)).slice(0, 24), grupos, canales });
}

const ATRIB = /([\w-]+)="([^"]*)"/g;
const NO_VIVO = /\/(series|movie|movies)\//i;
const PELI_EXT = /\.(mp4|mkv|avi|mov|wmv|flv|webm|m4v)$/i;

/** Lo mismo que hacen las teles con una lista M3U: solo los canales en vivo, con su grupo, logo e id de guía. */
async function leerM3u(texto) {
  const out = [];
  let attrs = {}, nombre = null, grupo = "";
  for (const crudo of texto.split(/\r?\n/)) {
    const linea = crudo.trim().replace(/^\uFEFF/, "");
    if (!linea) continue;
    const baja = linea.toLowerCase();
    if (baja.startsWith("#extinf")) {
      attrs = {};
      for (const [, k, v] of linea.matchAll(ATRIB)) attrs[k.toLowerCase()] = v;
      let q = false; nombre = null;
      for (let i = 0; i < linea.length; i++) { if (linea[i] === '"') q = !q; else if (linea[i] === "," && !q) { nombre = linea.slice(i + 1).trim() || null; break; } }
    } else if (baja.startsWith("#extgrp:")) grupo = linea.slice(8).trim();
    else if (linea.startsWith("#")) continue;
    else if (/^(https?|rtmp|rtsp):\/\//i.test(linea)) {
      const tipo = String(attrs["tvg-type"] || attrs.type || "").toLowerCase();
      const ruta = linea.split("?")[0];
      const vivo = !["movie", "movies", "vod", "film", "series", "serie", "tvshow", "show"].includes(tipo) && !NO_VIVO.test(ruta) && !PELI_EXT.test(ruta);
      if (vivo && /^https?:/i.test(linea)) {
        const n = (nombre || attrs["tvg-name"] || ruta.split("/").pop() || "Canal").trim() || "Canal";
        const tvg = String(attrs["tvg-id"] || "").trim();
        // La clave de su guía en lista-<código>.json (igual que el Roku: número de Xtream, id de guía o nombre).
        const ultimo = ruta.split("/").pop().split(".")[0];
        const clave = /^[0-9]+$/.test(ultimo) ? "s:" + ultimo : tvg ? "i:" + tvg.toLowerCase() : "n:" + (await sha256(n)).slice(0, 20);
        out.push({ sid: "m" + (out.length + 1), num: Number(attrs["tvg-chno"]) || out.length + 1, nombre: n, logo: String(attrs["tvg-logo"] || "").trim(),
          grupo: (attrs["group-title"] || grupo || "").trim() || "Sin grupo", url: linea, gk: clave });
      }
      attrs = {}; nombre = null; grupo = "";
    }
  }
  return out;
}
