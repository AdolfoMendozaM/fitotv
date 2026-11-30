// fitotv-playlist: la lista M3U de FitoTV, armada al momento con los canales que Fito tiene en su portal (D1).
// Misma dirección siempre: /playlist.m3u. El video nunca pasa por aquí: la lista solo trae las direcciones.
import { SQL_ACTIVOS, armarM3U, igual } from "./m3u.js";

const GRACIA = 3600e3; // al proteger la lista, la dirección vieja sigue sirviendo una hora (las teles se ponen al día)

async function ajustes(env) {
  const r = await env.DB.prepare("SELECT clave, valor FROM ajustes WHERE clave IN ('playlist_llave', 'playlist_protegida_desde')").all();
  return Object.fromEntries(r.results.map((x) => [x.clave, x.valor]));
}

export default {
  async fetch(req, env) {
    const url = new URL(req.url);
    if (req.method !== "GET" && req.method !== "HEAD") return new Response("Método no permitido", { status: 405 });
    if (url.pathname !== "/playlist.m3u") return new Response("FitoTV", { status: 404 });

    const aj = await ajustes(env);
    if (aj.playlist_llave && aj.playlist_protegida_desde) {
      const desde = Number(aj.playlist_protegida_desde) || 0;
      const ok = igual(url.searchParams.get("k") || "", aj.playlist_llave);
      const gracia = env.GRACIA_MS != null ? Number(env.GRACIA_MS) : GRACIA;
      if (!ok && Date.now() > desde + gracia) return new Response("Esta lista es privada.", { status: 401, headers: { "cache-control": "no-store" } });
    }

    const canales = (await env.DB.prepare(SQL_ACTIVOS).all()).results;
    // Nunca una lista vacía: con un error, las teles se quedan con la copia que ya tienen.
    if (!canales.length) return new Response("Todavía no hay canales activos.", { status: 503, headers: { "retry-after": "3600", "cache-control": "no-store" } });

    const texto = armarM3U(canales);
    return new Response(req.method === "HEAD" ? null : texto, {
      headers: {
        "content-type": "audio/x-mpegurl; charset=utf-8",
        "cache-control": "no-store",
        "x-canales": String(canales.length),
      },
    });
  },
};
