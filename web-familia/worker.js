// Si alguien entra con candado (https), lo manda a la misma dirección sin candado (http).
// Así el navegador ve que el sitio pide ir sin candado y se queda ahí.
export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.protocol === "https:") {
      url.protocol = "http:";
      return new Response(null, {
        status: 302,
        headers: { Location: url.toString(), "Cache-Control": "no-store" },
      });
    }
    return env.ASSETS.fetch(request);
  },
};
