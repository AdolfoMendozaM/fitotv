// FitoTV · servidor de prueba para el piloto (fase 5).
// Contesta como una fuente con usuario y contraseña (player_api.php y xmltv.php) con un catálogo de
// prueba. Los videos son nuestros (barras de color y tonos hechos con ffmpeg) y viven en la versión
// «fuente-prueba» del repositorio en GitHub: este Worker solo redirige, el video no pasa por Cloudflare.
//
// Usuarios: «prueba», «prueba1», «prueba2»… (cada uno es una cuenta aparte); la contraseña es el secreto
// PRUEBA_CLAVE del Worker (la crea Fito en GitHub). No se anota nada: el registro del Worker va apagado
// porque las direcciones de los videos llevan la contraseña.

const VIDEOS = "https://github.com/AdolfoMendozaM/fitotv/releases/download/fuente-prueba";
const DIA = 86_400;

const CANALES = [1, 2, 3, 4, 5, 6].map((n) => ({
  id: n,
  nombre: `Canal de prueba ${n}`,
  categoria: n <= 4 ? "1" : "2",
  archivo: `canal-${n}.ts`,
  logo: `logo-${n}.png`,
}));
const CATEGORIAS_VIVO = [{ id: "1", nombre: "Canales de prueba" }, { id: "2", nombre: "Más canales de prueba" }];

const GENEROS = ["Aventura", "Comedia", "Drama"];
const PELICULAS = Array.from({ length: 12 }, (_, i) => {
  const k = (i % 3) + 1;
  return {
    id: 101 + i,
    nombre: `Película de prueba ${i + 1} (${2014 + i})`,
    anio: String(2014 + i),
    genero: GENEROS[i % 3],
    categoria: String(10 + (i % 3)),
    archivo: `pelicula-${k}.mkv`,
    portada: `portada-pelicula-${k}.jpg`,
    fondo: `fondo-${k}.jpg`,
    agregada: 1_760_000_000 + i * 86_400,
  };
});
const CATEGORIAS_PELI = GENEROS.map((g, i) => ({ id: String(10 + i), nombre: `Películas de prueba · ${g}` }));

const SERIES = [1, 2, 3].map((n) => ({
  id: 200 + n,
  nombre: `Serie de prueba ${n}`,
  anio: String(2020 + n),
  categoria: "20",
  portada: `portada-serie-${n}.jpg`,
  fondo: `fondo-${n}.jpg`,
  temporadas: [1, 2].map((t) => ({
    numero: t,
    episodios: [1, 2, 3].map((e) => ({
      id: 2000 + n * 100 + t * 10 + e,
      numero: e,
      titulo: `Serie de prueba ${n} · T${t} E${e}`,
      archivo: `episodio-${((n + t + e) % 2) + 1}.mp4`,
    })),
  })),
}));

const json = (d, status = 200) =>
  new Response(JSON.stringify(d), { status, headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" } });

/** Programas de prueba cada 30 minutos (la guía de los canales). */
function programas(canal, desde, horas) {
  const inicio = Math.floor(desde / 1800) * 1800;
  return Array.from({ length: horas * 2 }, (_, i) => ({
    inicio: inicio + i * 1800,
    fin: inicio + (i + 1) * 1800,
    titulo: `Programa de prueba ${((inicio / 1800 + i + canal.id) % 9) + 1}`,
    desc: `Video de prueba de FitoTV en el ${canal.nombre}.`,
  }));
}

const b64 = (s) => btoa(String.fromCharCode(...new TextEncoder().encode(s)));
const xml = (s) => String(s).replace(/[<>&"]/g, (c) => ({ "<": "&lt;", ">": "&gt;", "&": "&amp;", '"': "&quot;" }[c]));
const fechaXml = (t) => new Date(t * 1000).toISOString().replace(/[-:T]/g, "").slice(0, 14) + " +0000";

export default {
  async fetch(req, env) {
    const url = new URL(req.url);
    const p = url.pathname;
    const q = url.searchParams;
    const base = url.origin;
    const img = (a) => `${VIDEOS}/${a}`;
    const valida = (u, c) => /^prueba\d{0,2}$/.test(u || "") && !!env.PRUEBA_CLAVE && c === env.PRUEBA_CLAVE;
    const ahora = Math.floor(Date.now() / 1000);

    if (p.endsWith("/player_api.php")) {
      const usuario = q.get("username") || "";
      // Contraseña equivocada: como las fuentes de verdad, auth 0 y nada más.
      if (!valida(usuario, q.get("password"))) return json({ user_info: { auth: 0 } });
      switch (q.get("action")) {
        case null:
        case "":
          return json({
            user_info: {
              username: usuario, auth: 1, status: "Active", exp_date: String(ahora + 365 * DIA), is_trial: "0",
              active_cons: "0", created_at: "1764547200", max_connections: "3", allowed_output_formats: ["ts"],
            },
            server_info: { url: url.hostname, port: "443", https_port: "443", server_protocol: "https", timezone: "America/Mexico_City", timestamp_now: ahora },
          });
        case "get_live_categories":
          return json(CATEGORIAS_VIVO.map((c) => ({ category_id: c.id, category_name: c.nombre, parent_id: 0 })));
        case "get_live_streams":
          return json(CANALES.map((c) => ({
            num: c.id, name: c.nombre, stream_type: "live", stream_id: c.id, stream_icon: img(c.logo),
            epg_channel_id: `prueba.${c.id}`, added: "1764547200", category_id: c.categoria, tv_archive: 0,
          })));
        case "get_vod_categories":
          return json(CATEGORIAS_PELI.map((c) => ({ category_id: c.id, category_name: c.nombre, parent_id: 0 })));
        case "get_vod_streams":
          return json(PELICULAS.map((m, i) => ({
            num: i + 1, name: m.nombre, stream_type: "movie", stream_id: m.id, stream_icon: img(m.portada), rating: "7.5",
            added: String(m.agregada), category_id: m.categoria, container_extension: "mkv",
          })));
        case "get_vod_info": {
          const m = PELICULAS.find((x) => String(x.id) === q.get("vod_id"));
          if (!m) return json({ info: [] });
          return json({
            info: {
              name: m.nombre, plot: "Una película de prueba de FitoTV: barras de color, un tono y dos idiomas con subtítulos.",
              releasedate: `${m.anio}-01-01`, duration: "00:05:00", duration_secs: 300, genre: m.genero, rating: "7.5",
              backdrop_path: [img(m.fondo)], cover_big: img(m.portada), movie_image: img(m.portada),
              cast: "Equipo de prueba", director: "FitoTV", youtube_trailer: "",
            },
            movie_data: { stream_id: m.id, name: m.nombre, container_extension: "mkv" },
          });
        }
        case "get_series_categories":
          return json([{ category_id: "20", category_name: "Series de prueba", parent_id: 0 }]);
        case "get_series":
          return json(SERIES.map((s, i) => ({
            num: i + 1, name: s.nombre, series_id: s.id, cover: img(s.portada), plot: "Una serie de prueba de FitoTV.",
            cast: "Equipo de prueba", director: "FitoTV", genre: "Prueba", releaseDate: `${s.anio}-01-01`,
            last_modified: String(1_764_000_000 + i * 86_400), rating: "8", category_id: s.categoria,
          })));
        case "get_series_info": {
          const s = SERIES.find((x) => String(x.id) === q.get("series_id"));
          if (!s) return json({ seasons: [], info: {}, episodes: {} });
          return json({
            seasons: s.temporadas.map((t) => ({ season_number: t.numero, name: `Temporada ${t.numero}`, episode_count: t.episodios.length, cover: img(s.portada) })),
            info: {
              name: s.nombre, cover: img(s.portada), plot: "Una serie de prueba de FitoTV.", genre: "Prueba", releaseDate: `${s.anio}-01-01`,
              rating: "8", backdrop_path: [img(s.fondo)], cast: "Equipo de prueba", director: "FitoTV", youtube_trailer: "",
            },
            episodes: Object.fromEntries(s.temporadas.map((t) => [String(t.numero), t.episodios.map((e) => ({
              id: String(e.id), episode_num: e.numero, title: e.titulo, container_extension: "mp4", season: t.numero,
              info: { duration_secs: 180, plot: "Episodio de prueba.", movie_image: img(s.fondo) },
            }))])),
          });
        }
        case "get_short_epg": {
          const c = CANALES.find((x) => String(x.id) === q.get("stream_id"));
          if (!c) return json({ epg_listings: [] });
          return json({
            epg_listings: programas(c, ahora, 3).map((x, i) => ({
              id: String(i), epg_id: `prueba.${c.id}`, title: b64(x.titulo), description: b64(x.desc),
              start_timestamp: String(x.inicio), stop_timestamp: String(x.fin), channel_id: `prueba.${c.id}`,
            })),
          });
        }
        default:
          return json([]);
      }
    }

    if (p.endsWith("/xmltv.php")) {
      if (!valida(q.get("username"), q.get("password"))) return new Response("", { status: 401 });
      let out = '<?xml version="1.0" encoding="UTF-8"?>\n<tv generator-info-name="FitoTV prueba">\n';
      for (const c of CANALES) out += `<channel id="prueba.${c.id}"><display-name>${xml(c.nombre)}</display-name></channel>\n`;
      for (const c of CANALES) {
        for (const x of programas(c, ahora - 6 * 3600, 30)) {
          out += `<programme start="${fechaXml(x.inicio)}" stop="${fechaXml(x.fin)}" channel="prueba.${c.id}"><title>${xml(x.titulo)}</title><desc>${xml(x.desc)}</desc></programme>\n`;
        }
      }
      out += "</tv>\n";
      return new Response(out, { headers: { "content-type": "application/xml; charset=utf-8", "cache-control": "no-store" } });
    }

    // Videos: /live|movie|series/usuario/contraseña/id.ext (y la forma corta /usuario/contraseña/id).
    const m = p.match(/^\/(live|movie|series)\/([^/]+)\/([^/]+)\/(\d+)(?:\.\w+)?$/) || p.match(/^\/()([^/]+)\/([^/]+)\/(\d+)$/);
    if (m) {
      const [, tipo, usuario, clave, id] = m;
      if (!valida(decodeURIComponent(usuario), decodeURIComponent(clave))) return new Response("", { status: 401 });
      let archivo = null;
      if (tipo === "live" || tipo === "") archivo = CANALES.find((c) => String(c.id) === id)?.archivo;
      else if (tipo === "movie") archivo = PELICULAS.find((x) => String(x.id) === id)?.archivo;
      else archivo = SERIES.flatMap((s) => s.temporadas.flatMap((t) => t.episodios)).find((e) => String(e.id) === id)?.archivo;
      if (!archivo) return new Response("", { status: 404 });
      return Response.redirect(`${VIDEOS}/${archivo}`, 302);
    }

    if (p === "/" || p === "") {
      return new Response("FitoTV · servidor de prueba para el piloto. Solo videos de prueba hechos por FitoTV.\n", {
        headers: { "content-type": "text/plain; charset=utf-8" },
      });
    }
    return new Response("No encontrado", { status: 404 });
  },
};
