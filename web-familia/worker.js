// La web de la familia:
// - Las páginas van SIN candado (http) para que el navegador deje ver los canales del proveedor, que son http.
//   Si alguien entra con candado, lo manda a la misma dirección sin candado.
// - /api/ va CON candado (https) al portal por dentro de Cloudflare (enlace PORTAL, sin escribir su dirección):
//   así el usuario, la contraseña y la sesión siempre viajan cifrados. Solo pasan preguntas del portal; el video
//   nunca pasa por aquí (va directo del proveedor al navegador).
const LOCAL = /^(localhost|127\.0\.0\.1)$/;

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.pathname.startsWith("/api/")) return portal(request, env, url);
    if (url.protocol === "https:") {
      url.protocol = "http:";
      return new Response(null, { status: 302, headers: { Location: url.toString(), "Cache-Control": "no-store" } });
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
  // Solo la propia web (la misma dirección, sin o con candado) puede leer lo que contesta el portal.
  const propio = origen === `http://${url.hostname}` || origen === `https://${url.hostname}`;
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
