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
    // (prueba temporal: ¿Chrome recuerda «Ir al sitio» en la dirección normal? Con candado contesta error para que
    // Chrome regrese a la versión sin candado; sin candado, una página mínima sin mandar a otro lado)
    if (url.pathname === "/prueba-recuerda") {
      if (url.protocol === "https:") return new Response("sin candado", { status: 503, headers: { "Cache-Control": "no-store" } });
      return new Response("<!doctype html><title>PRUEBA-RECUERDA</title><p>Prueba de SAGA+: abrió sin aviso.</p>", { headers: { "content-type": "text/html; charset=utf-8", "Cache-Control": "no-store" } });
    }
    if (!LOCAL.test(url.hostname)) {
      const enPuerto = url.port === PUERTO || (request.headers.get("host") || "").endsWith(":" + PUERTO);
      const destino = CHROMIUM.test(request.headers.get("user-agent") || "") ? PUERTO : "";
      if (url.protocol === "https:" || (enPuerto ? PUERTO : "") !== destino) {
        url.protocol = "http:";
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
  const r = await env.PORTAL.fetch(request);
  if (!propio) return r;
  const out = new Response(r.body, r);
  for (const [k, v] of Object.entries(permiso)) out.headers.set(k, v);
  return out;
}
