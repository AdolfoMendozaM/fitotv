// FitoTV · la landing pública: una sola página (index.html). Cualquier otra dirección regresa al inicio.
import LANDING from "./index.html";

export default {
  async fetch(req) {
    const url = new URL(req.url);
    if (req.method !== "GET" && req.method !== "HEAD") return new Response("No", { status: 405 });
    if (url.pathname === "/" || url.pathname === "/index.html") {
      return new Response(LANDING, {
        headers: {
          "content-type": "text/html; charset=utf-8",
          "cache-control": "public, max-age=300",
          "x-content-type-options": "nosniff",
          "referrer-policy": "strict-origin-when-cross-origin",
        },
      });
    }
    return Response.redirect(`${url.origin}/`, 302);
  },
};
