// Películas y Series: el catálogo VOD. El portal lo administra y las teles lo leen en /api/catalogo.
// El video nunca pasa por aquí: solo se guarda el link autorizado y la tele lo abre directo.
import { linea, direccion, tipoImagen, probarSenal, senalDe } from "./canales.js";

const ORIGENES = ["propia", "permiso", "dominio", "licencia", "otro", ""];
const POR_PRUEBA = 6;          // videos por pedido de "Probar" (el plan gratis permite 50 pedidos por vez)
const LOTE = 40;               // títulos o episodios por pedido al importar
const IMG_MAX = 1_000_000;     // tamaño máximo de una imagen subida (el portal la achica antes)
const ROLES = ["portada", "fondo", "imagen"];

// ---------------------------------------------------------------- ayudas

const nuevoId = () => crypto.randomUUID();
const entero = (v, min, max) => {
  if (v === "" || v === null || v === undefined) return null;
  const n = Math.round(Number(v));
  return Number.isFinite(n) && n >= min && n <= max ? n : undefined;
};
const imgBase = (url) => `${url.origin}/img/`;
const esImagenNuestra = (u, url) => String(u || "").startsWith(imgBase(url));

/** La versión del catálogo cambia con cada cambio: así las teles saben cuándo volver a bajarlo. */
const tocar = (env, now) =>
  env.DB.prepare("INSERT INTO ajustes (clave, valor) VALUES ('catalogo_version', ?) ON CONFLICT(clave) DO UPDATE SET valor = excluded.valor").bind(String(now));

export async function versionCatalogo(env) {
  const r = await env.DB.prepare("SELECT valor FROM ajustes WHERE clave = 'catalogo_version'").first();
  return r ? Number(r.valor) || 0 : 0;
}

const borrarImagenes = (env, ...duenos) =>
  env.DB.prepare("DELETE FROM imagenes WHERE dueno IN (SELECT value FROM json_each(?))").bind(JSON.stringify(duenos));

/** Géneros por nombre o id: los que no existen se crean (al importar llegan por nombre). */
async function generosIds(env, lista, now) {
  const pedidos = [...new Set((Array.isArray(lista) ? lista : []).map((g) => linea(g, 40)).filter(Boolean))].slice(0, 8);
  if (!pedidos.length) return [];
  const todos = (await env.DB.prepare("SELECT id, nombre FROM generos").all()).results;
  const plano = (s) => s.normalize("NFD").replace(/\p{M}/gu, "").toLowerCase();
  const out = [];
  const nuevos = [];
  for (const g of pedidos) {
    const ya = todos.find((x) => x.id === g || plano(x.nombre) === plano(g));
    if (ya) { out.push(ya.id); continue; }
    const id = nuevoId();
    nuevos.push(env.DB.prepare("INSERT INTO generos (id, nombre, creado) VALUES (?, ?, ?)").bind(id, g, now));
    todos.push({ id, nombre: g });
    out.push(id);
  }
  if (nuevos.length) await env.DB.batch(nuevos);
  return [...new Set(out)];
}

const ponerGeneros = (env, tituloId, ids) => [
  env.DB.prepare("DELETE FROM titulo_generos WHERE titulo_id = ?").bind(tituloId),
  ...ids.map((g) => env.DB.prepare("INSERT OR IGNORE INTO titulo_generos (titulo_id, genero_id) VALUES (?, ?)").bind(tituloId, g)),
];

// ---------------------------------------------------------------- validar

// Etiqueta en la portada («Recién agregada» o «Estreno»; en series también «Nueva serie», «Nueva temporada» y
// «Nuevo episodio») y su calidad. La etiqueta se
// quita sola a las 2 semanas de ponerse; las teles reciben hasta cuándo dura (no depende de que cambie el catálogo).
const ETIQUETA_MS = 14 * 86400e3;
const ETIQUETAS = { pelicula: ["nuevo", "estreno"], serie: ["nuevo", "serie", "temporada", "episodio"] };
const CALIDADES = ["HD", "4K"];
/** La etiqueta si todavía no se vence (o null). */
const etiquetaVigente = (x, now = Date.now()) => (x.etiqueta && x.etiqueta_desde && x.etiqueta_desde > now - ETIQUETA_MS ? x.etiqueta : null);
/** Para el portal: la etiqueta vencida ya no se muestra; y hasta cuándo dura la que sigue. */
function conEtiqueta(r, now = Date.now()) {
  r.etiqueta = etiquetaVigente(r, now);
  r.etiqueta_hasta = r.etiqueta ? r.etiqueta_desde + ETIQUETA_MS : null;
  return r;
}
/** Al editar: si la etiqueta es la misma que sigue puesta, se queda con su fecha (no vuelve a contar 2 semanas). */
function etiquetaSinCambio(c, antes, now) {
  if (c.etiqueta !== undefined && c.etiqueta === etiquetaVigente(antes, now)) { delete c.etiqueta; delete c.etiqueta_desde; }
}

/** Lo común de películas y series. [parcial]: solo los campos que vienen. */
async function validarTitulo(env, b, parcial, cual) {
  const c = {};
  const tiene = (k) => !parcial || b[k] !== undefined;
  if (tiene("titulo")) {
    c.titulo = linea(b.titulo, 150);
    if (!c.titulo) return { error: `Escribe el título de la ${cual}.` };
  }
  if (tiene("anio")) {
    c.anio = entero(b.anio, 1888, 2100);
    if (c.anio === undefined) return { error: "El año va con cuatro números, como 2019." };
  }
  if (tiene("sinopsis")) c.sinopsis = String(b.sinopsis ?? "").replace(/[\u0000-\u0008\u000b-\u001f\u007f]+/g, " ").trim().slice(0, 1200);
  if (tiene("categoria_id")) {
    c.categoria_id = b.categoria_id ? String(b.categoria_id) : null;
    if (c.categoria_id && !(await env.DB.prepare("SELECT 1 FROM vod_categorias WHERE id = ?").bind(c.categoria_id).first())) return { error: "Esa categoría ya no existe." };
  }
  for (const k of ["portada", "fondo"]) {
    if (!tiene(k)) continue;
    c[k] = b[k] ? direccion(b[k]) : "";
    if (c[k] === null) return { error: `La ${k} debe ser una dirección que empiece con http:// o https://.` };
  }
  if (tiene("activo")) c.activo = b.activo === false || b.activo === 0 ? 0 : 1;
  if (tiene("origen")) {
    c.origen = String(b.origen ?? "");
    if (!ORIGENES.includes(c.origen)) return { error: "Origen no válido." };
  }
  if (tiene("origen_nota")) c.origen_nota = linea(b.origen_nota, 500);
  if (tiene("etiqueta")) {
    c.etiqueta = b.etiqueta ? String(b.etiqueta) : null;
    if (c.etiqueta && !ETIQUETAS[cual === "serie" ? "serie" : "pelicula"].includes(c.etiqueta)) return { error: "Esa etiqueta no existe." };
    c.etiqueta_desde = c.etiqueta ? Date.now() : null;
  }
  if (tiene("calidad")) {
    c.calidad = b.calidad ? String(b.calidad).toUpperCase() : null;
    if (c.calidad && !CALIDADES.includes(c.calidad)) return { error: "La calidad puede ser HD o 4K." };
  }
  return { c };
}

async function validarPelicula(env, b, parcial = false) {
  const v = await validarTitulo(env, b, parcial, "película");
  if (v.error) return v;
  const c = v.c;
  const tiene = (k) => !parcial || b[k] !== undefined;
  if (tiene("duracion")) {
    c.duracion = entero(b.duracion, 1, 1000);
    if (c.duracion === undefined) return { error: "La duración va en minutos, como 112." };
  }
  if (tiene("video")) {
    c.video = direccion(b.video);
    if (!c.video) return { error: "El video debe ser un link que empiece con http:// o https://." };
  }
  // Dónde se ve: si no se dice (al agregar o importar), solo en Android, como siempre.
  if (b.plataformas !== undefined) {
    if (!Array.isArray(b.plataformas)) return { error: "Elige en qué teles se ve." };
    c.plataformas = PLATAFORMAS.filter((x) => b.plataformas.includes(x)).join(",");
  } else if (!parcial) c.plataformas = "android";
  return { c };
}

/** Dónde se puede ver una película. Cuando exista la app de celular, Windows o Mac, se agrega aquí. */
export const PLATAFORMAS = ["android", "roku"];
const plataformasDe = (t) => String(t ?? "android").split(",").filter((x) => PLATAFORMAS.includes(x));
const enPlataforma = "instr(',' || x.plataformas || ',', ?) > 0";

async function validarSerie(env, b, parcial = false) {
  const v = await validarTitulo(env, b, parcial, "serie");
  if (v.error) return v;
  if (!parcial || b.anio_fin !== undefined) {
    v.c.anio_fin = entero(b.anio_fin, 1888, 2100);
    if (v.c.anio_fin === undefined) return { error: "El año en que terminó va con cuatro números." };
  }
  return v;
}

function validarEpisodio(b, parcial = false) {
  const c = {};
  const tiene = (k) => !parcial || b[k] !== undefined;
  if (tiene("numero")) {
    c.numero = entero(b.numero, 0, 9999);
    if (c.numero === undefined || c.numero === null) return { error: "El número del episodio va con números, como 13." };
  }
  if (tiene("titulo")) c.titulo = linea(b.titulo, 150);
  if (tiene("descripcion")) c.descripcion = String(b.descripcion ?? "").replace(/[\u0000-\u0008\u000b-\u001f\u007f]+/g, " ").trim().slice(0, 1000);
  if (tiene("duracion")) {
    c.duracion = entero(b.duracion, 1, 1000);
    if (c.duracion === undefined) return { error: "La duración va en minutos, como 46." };
  }
  if (tiene("imagen")) {
    c.imagen = b.imagen ? direccion(b.imagen) : "";
    if (c.imagen === null) return { error: "La imagen debe ser una dirección que empiece con http:// o https://." };
  }
  if (tiene("video")) {
    c.video = direccion(b.video);
    if (!c.video) return { error: "El video debe ser un link que empiece con http:// o https://." };
  }
  if (tiene("activo")) c.activo = b.activo === false || b.activo === 0 ? 0 : 1;
  return { c };
}

// ---------------------------------------------------------------- consultas

const GENEROS_DE = "(SELECT json_group_array(genero_id) FROM titulo_generos tg WHERE tg.titulo_id = x.id)";
const IMG_DE = (rol) => `(SELECT json_object('nombre', nombre, 'ancho', ancho, 'alto', alto, 'peso', length(datos)) FROM imagenes i WHERE i.id = x.id || ':${rol}')`;
const ORDEN = "ORDER BY CASE WHEN cat.orden IS NULL THEN 1 ELSE 0 END, cat.orden, x.orden, x.creado";

async function categorias(env) {
  return (await env.DB.prepare(`SELECT cat.*, (SELECT COUNT(*) FROM peliculas p WHERE p.categoria_id = cat.id) AS peliculas,
      (SELECT COUNT(*) FROM series s WHERE s.categoria_id = cat.id) AS series
    FROM vod_categorias cat ORDER BY cat.orden, cat.nombre`).all()).results.map((c) => ({ ...c, infantil: !!c.infantil }));
}
async function generos(env) {
  return (await env.DB.prepare(`SELECT g.*, (SELECT COUNT(*) FROM titulo_generos tg WHERE tg.genero_id = g.id) AS titulos FROM generos g ORDER BY g.nombre`).all()).results;
}
const conJson = (r, ...ks) => { for (const k of ks) r[k] = r[k] ? JSON.parse(r[k]) : null; r.activo = !!r.activo; return r; };

async function peliculas(env) {
  return (await env.DB.prepare(`SELECT x.*, cat.nombre AS categoria, ${GENEROS_DE} AS generos, ${IMG_DE("portada")} AS portada_img, ${IMG_DE("fondo")} AS fondo_img
    FROM peliculas x LEFT JOIN vod_categorias cat ON cat.id = x.categoria_id ${ORDEN}`).all()).results.map((r) => conEtiqueta({ ...conJson(r, "generos", "portada_img", "fondo_img"), plataformas: plataformasDe(r.plataformas) }));
}

// El estado de un episodio es lo más reciente entre la prueba del portal y lo que avisaron las teles.
const ULTIMO = "MAX(CASE WHEN e.senal IN ('ok', 'falla') THEN COALESCE(e.revisado, 0) ELSE 0 END, COALESCE(e.tele_ok, 0), COALESCE(e.tele_falla, 0))";
const ULTIMO_OK = `(${ULTIMO} > 0 AND (${ULTIMO} = COALESCE(e.tele_ok, 0) OR (e.senal = 'ok' AND ${ULTIMO} = COALESCE(e.revisado, 0))))`;
const ULTIMO_MAL = `(${ULTIMO} > 0 AND NOT ${ULTIMO_OK})`;

async function series(env) {
  return (await env.DB.prepare(`SELECT x.*, cat.nombre AS categoria, ${GENEROS_DE} AS generos, ${IMG_DE("portada")} AS portada_img, ${IMG_DE("fondo")} AS fondo_img,
      (SELECT COUNT(*) FROM temporadas t WHERE t.serie_id = x.id) AS temporadas,
      (SELECT COUNT(*) FROM episodios e WHERE e.serie_id = x.id) AS episodios,
      (SELECT COUNT(*) FROM episodios e WHERE e.serie_id = x.id AND ${ULTIMO_OK}) AS videos_ok,
      (SELECT COUNT(*) FROM episodios e WHERE e.serie_id = x.id AND ${ULTIMO_MAL}) AS videos_mal,
      (SELECT MAX(creado) FROM episodios e WHERE e.serie_id = x.id) AS ultimo_episodio
    FROM series x LEFT JOIN vod_categorias cat ON cat.id = x.categoria_id ${ORDEN}`).all()).results.map((r) => conEtiqueta(conJson(r, "generos", "portada_img", "fondo_img")));
}

async function serieCompleta(env, id) {
  const s = (await series(env)).find((x) => x.id === id);
  if (!s) return null;
  const temps = (await env.DB.prepare(`SELECT x.*, ${IMG_DE("portada")} AS portada_img FROM temporadas x WHERE serie_id = ? ORDER BY orden, numero`).bind(id).all()).results;
  const eps = (await env.DB.prepare(`SELECT x.*, ${IMG_DE("imagen")} AS imagen_img FROM episodios x WHERE serie_id = ? ORDER BY numero, creado`).bind(id).all()).results;
  s.lista = temps.map((t) => ({ ...conJson(t, "portada_img"), episodios: eps.filter((e) => e.temporada_id === t.id).map((e) => conJson(e, "imagen_img")) }));
  return s;
}

/** Pone el orden 1, 2, 3… según [ids] dentro de la tabla [tabla]. */
const ordenar = (env, tabla, ids) =>
  env.DB.prepare(`UPDATE ${tabla} SET orden = (SELECT key + 1 FROM json_each(?1) WHERE value = ${tabla}.id) WHERE id IN (SELECT value FROM json_each(?1))`).bind(JSON.stringify(ids));

const ultimoLugar = async (env, tabla, cat) =>
  (await env.DB.prepare(`SELECT COALESCE(MAX(orden), 0) + 1 AS o FROM ${tabla} WHERE categoria_id IS ?`).bind(cat ?? null).first()).o;

function sqlInsert(tabla, fila) {
  const ks = Object.keys(fila);
  return [`INSERT INTO ${tabla} (${ks.join(", ")}) VALUES (${ks.map(() => "?").join(", ")})`, ks.map((k) => fila[k])];
}
function sqlUpdate(tabla, c, now, id) {
  const ks = Object.keys(c);
  return [`UPDATE ${tabla} SET ${ks.map((k) => `${k} = ?`).join(", ")}${ks.length ? ", " : ""}cambiado = ? WHERE id = ?`, [...ks.map((k) => c[k]), now, id]];
}
const st = (env, [sql, args]) => env.DB.prepare(sql).bind(...args);
/** La serie cambió; si le llegaron episodios nuevos (y ya tenía), se pone sola «Nuevo episodio». */
const cambioSerie = (env, id, nuevos, now) => nuevos
  ? env.DB.prepare("UPDATE series SET cambiado = ?1, etiqueta = 'episodio', etiqueta_desde = ?1 WHERE id = ?2").bind(now, id)
  : env.DB.prepare("UPDATE series SET cambiado = ? WHERE id = ?").bind(now, id);

/** Prueba videos de [tabla] de 3 en 3 y guarda el resultado. */
async function probar(env, tabla, ids) {
  const filas = (await env.DB.prepare(`SELECT id, video FROM ${tabla} WHERE id IN (SELECT value FROM json_each(?))`).bind(JSON.stringify(ids.slice(0, POR_PRUEBA))).all()).results;
  const out = [];
  for (let i = 0; i < filas.length; i += 3) {
    out.push(...(await Promise.all(filas.slice(i, i + 3).map(async (f) => ({ id: f.id, ...(await probarSenal(f.video)) })))));
  }
  const t = Date.now();
  if (out.length) await env.DB.batch(out.map((r) => env.DB.prepare(`UPDATE ${tabla} SET senal = ?, senal_detalle = ?, revisado = ? WHERE id = ?`).bind(senalDe(r), r.detalle, r.ok === null ? null : t, r.id)));
  return out.map((r) => ({ ...r, senal: senalDe(r), revisado: r.ok === null ? null : t }));
}

// ---------------------------------------------------------------- portal (con la sesión de Fito)

export async function vodApi(req, env, url, now, h) {
  const { json, err, body, demasiados } = h;
  const p = url.pathname;
  const m = req.method;
  let mm;

  // ---- categorías y géneros (los comparten películas y series)
  if (p === "/admin/api/vod" && m === "GET") {
    const espacio = (await env.DB.prepare("SELECT COALESCE(SUM(length(datos)), 0) AS b, COUNT(*) AS n FROM imagenes").first());
    return json({ categorias: await categorias(env), generos: await generos(env), imagenes: { bytes: espacio.b, n: espacio.n } });
  }
  if (p === "/admin/api/vod/categorias" && m === "POST") {
    const b = await body(req);
    const nombre = linea(b.nombre, 60);
    if (!nombre) return err("Escribe el nombre de la categoría.");
    if (await env.DB.prepare("SELECT 1 FROM vod_categorias WHERE nombre = ? COLLATE NOCASE").bind(nombre).first()) return err("Ya hay una categoría con ese nombre.", 409);
    const id = nuevoId();
    const orden = (await env.DB.prepare("SELECT COALESCE(MAX(orden), 0) + 1 AS o FROM vod_categorias").first()).o;
    await env.DB.batch([env.DB.prepare("INSERT INTO vod_categorias (id, nombre, orden, infantil, creada) VALUES (?, ?, ?, ?, ?)").bind(id, nombre, orden, b.infantil ? 1 : 0, now), tocar(env, now)]);
    return json({ id });
  }
  if (p === "/admin/api/vod/categorias/orden" && m === "POST") {
    const b = await body(req);
    const ids = Array.isArray(b.ids) ? b.ids.map(String).slice(0, 500) : [];
    if (!ids.length) return err("Falta el orden.");
    await env.DB.batch([ordenar(env, "vod_categorias", ids), tocar(env, now)]);
    return json({ ok: true });
  }
  mm = p.match(/^\/admin\/api\/vod\/categorias\/([\w-]+)$/);
  if (mm && m === "PATCH") {
    const b = await body(req);
    const sets = [];
    const args = [];
    if (b.nombre !== undefined) {
      const nombre = linea(b.nombre, 60);
      if (!nombre) return err("Escribe el nombre de la categoría.");
      if (await env.DB.prepare("SELECT 1 FROM vod_categorias WHERE nombre = ? COLLATE NOCASE AND id != ?").bind(nombre, mm[1]).first()) return err("Ya hay una categoría con ese nombre.", 409);
      sets.push("nombre = ?"); args.push(nombre);
    }
    if (b.infantil !== undefined) { sets.push("infantil = ?"); args.push(b.infantil ? 1 : 0); }
    if (!sets.length) return err("No hay nada que cambiar.");
    await env.DB.batch([env.DB.prepare(`UPDATE vod_categorias SET ${sets.join(", ")} WHERE id = ?`).bind(...args, mm[1]), tocar(env, now)]);
    return json({ ok: true });
  }
  if (mm && m === "DELETE") {
    const n = (await env.DB.prepare("SELECT (SELECT COUNT(*) FROM peliculas WHERE categoria_id = ?1) + (SELECT COUNT(*) FROM series WHERE categoria_id = ?1) AS n").bind(mm[1]).first()).n;
    if (n) return err(`Tiene ${n} ${n === 1 ? "título" : "títulos"}: muévelos a otra categoría primero.`, 409);
    await env.DB.batch([env.DB.prepare("DELETE FROM vod_categorias WHERE id = ?").bind(mm[1]), tocar(env, now)]);
    return json({ ok: true });
  }
  if (p === "/admin/api/vod/generos" && m === "POST") {
    const b = await body(req);
    const nombre = linea(b.nombre, 40);
    if (!nombre) return err("Escribe el nombre del género.");
    if (await env.DB.prepare("SELECT 1 FROM generos WHERE nombre = ? COLLATE NOCASE").bind(nombre).first()) return err("Ya hay un género con ese nombre.", 409);
    const id = nuevoId();
    await env.DB.prepare("INSERT INTO generos (id, nombre, creado) VALUES (?, ?, ?)").bind(id, nombre, now).run();
    return json({ id });
  }
  mm = p.match(/^\/admin\/api\/vod\/generos\/([\w-]+)$/);
  if (mm && m === "PATCH") {
    const b = await body(req);
    const nombre = linea(b.nombre, 40);
    if (!nombre) return err("Escribe el nombre del género.");
    if (await env.DB.prepare("SELECT 1 FROM generos WHERE nombre = ? COLLATE NOCASE AND id != ?").bind(nombre, mm[1]).first()) return err("Ya hay un género con ese nombre.", 409);
    await env.DB.batch([env.DB.prepare("UPDATE generos SET nombre = ? WHERE id = ?").bind(nombre, mm[1]), tocar(env, now)]);
    return json({ ok: true });
  }
  if (mm && m === "DELETE") {
    await env.DB.batch([env.DB.prepare("DELETE FROM titulo_generos WHERE genero_id = ?").bind(mm[1]), env.DB.prepare("DELETE FROM generos WHERE id = ?").bind(mm[1]), tocar(env, now)]);
    return json({ ok: true });
  }

  // ---- probar un link antes o después de guardar (si viene el id y el link es el guardado, se anota)
  if (p === "/admin/api/vod/probar-url" && m === "POST") {
    const b = await body(req);
    const u = direccion(b.url);
    if (!u) return err("Pon un link que empiece con http:// o https://.");
    if (await demasiados(env, "probar-senal", 300)) return err("Ya probaste muchos videos seguidos. Espera unos minutos.", 429);
    const r = await probarSenal(u);
    const t = Date.now();
    const tabla = { pelicula: "peliculas", episodio: "episodios" }[b.tipo];
    if (tabla && b.id) await env.DB.prepare(`UPDATE ${tabla} SET senal = ?, senal_detalle = ?, revisado = ? WHERE id = ? AND video = ?`).bind(senalDe(r), r.detalle, r.ok === null ? null : t, String(b.id), u).run();
    return json({ ...r, senal: senalDe(r), revisado: r.ok === null ? null : t });
  }

  // ---- imágenes subidas (portada, fondo o imagen de episodio)
  mm = p.match(/^\/admin\/api\/vod\/imagen\/(pelicula|serie|temporada|episodio)\/([\w-]+)\/(portada|fondo|imagen)$/);
  if (mm) {
    const [, tipoDueno, id, rol] = mm;
    const tabla = { pelicula: "peliculas", serie: "series", temporada: "temporadas", episodio: "episodios" }[tipoDueno];
    const columna = tipoDueno === "episodio" ? "imagen" : rol;
    if ((tipoDueno === "episodio") !== (rol === "imagen") || (tipoDueno === "temporada" && rol !== "portada")) return err("Esa imagen no existe.", 404);
    if (!(await env.DB.prepare(`SELECT 1 FROM ${tabla} WHERE id = ?`).bind(id).first())) return err("Ya no existe.", 404);
    const tocaCambiado = tabla === "temporadas" ? "" : ", cambiado = ?";
    if (m === "POST") {
      if (Number(req.headers.get("content-length") || 0) > IMG_MAX) return err("La imagen es muy pesada (máximo 1 MB).", 413);
      const bytes = new Uint8Array(await req.arrayBuffer());
      if (bytes.length > IMG_MAX) return err("La imagen es muy pesada (máximo 1 MB).", 413);
      const tipo = tipoImagen(bytes);
      if (!tipo) return err("Eso no es una imagen PNG, JPG, WebP o GIF.");
      const ancho = Math.max(0, Math.min(8000, Math.round(Number(req.headers.get("x-ancho")) || 0))) || null;
      const alto = Math.max(0, Math.min(8000, Math.round(Number(req.headers.get("x-alto")) || 0))) || null;
      let nombre = "";
      try { nombre = linea(decodeURIComponent(req.headers.get("x-nombre") || ""), 120); } catch {}
      const dir = `${imgBase(url)}${id}/${rol}?v=${now}`;
      await env.DB.batch([
        env.DB.prepare("INSERT OR REPLACE INTO imagenes (id, dueno, rol, tipo, datos, ancho, alto, nombre, cambiado) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)").bind(`${id}:${rol}`, id, rol, tipo, bytes, ancho, alto, nombre, now),
        env.DB.prepare(`UPDATE ${tabla} SET ${columna} = ?${tocaCambiado} WHERE id = ?`).bind(dir, ...(tocaCambiado ? [now] : []), id),
        tocar(env, now),
      ]);
      return json({ url: dir, tipo, peso: bytes.length });
    }
    if (m === "DELETE") {
      await env.DB.batch([
        env.DB.prepare("DELETE FROM imagenes WHERE id = ?").bind(`${id}:${rol}`),
        env.DB.prepare(`UPDATE ${tabla} SET ${columna} = ''${tocaCambiado} WHERE id = ? AND ${columna} LIKE ?`).bind(...(tocaCambiado ? [now] : []), id, imgBase(url) + "%"),
        tocar(env, now),
      ]);
      return json({ ok: true });
    }
  }

  // ---- películas
  if (p === "/admin/api/peliculas" && m === "GET") {
    return json({ peliculas: await peliculas(env), categorias: await categorias(env), generos: await generos(env) });
  }
  if (p === "/admin/api/peliculas" && m === "POST") {
    const b = await body(req);
    const v = await validarPelicula(env, b);
    if (v.error) return err(v.error);
    const id = nuevoId();
    const gens = await generosIds(env, b.generos, now);
    const fila = { id, ...v.c, orden: await ultimoLugar(env, "peliculas", v.c.categoria_id), creado: now, cambiado: now };
    await env.DB.batch([st(env, sqlInsert("peliculas", fila)), ...ponerGeneros(env, id, gens), tocar(env, now)]);
    return json({ id });
  }
  if (p === "/admin/api/peliculas/orden" && m === "POST") {
    const b = await body(req);
    const ids = Array.isArray(b.ids) ? b.ids.map(String).slice(0, 5000) : [];
    if (!ids.length) return err("Falta el orden.");
    await env.DB.batch([ordenar(env, "peliculas", ids), tocar(env, now)]);
    return json({ ok: true });
  }
  if (p === "/admin/api/peliculas/probar" && m === "POST") {
    const b = await body(req);
    const ids = Array.isArray(b.ids) ? b.ids.map(String) : [];
    if (!ids.length) return err("¿Qué películas pruebo?");
    if (await demasiados(env, "probar-senal", 300)) return err("Ya probaste muchos videos seguidos. Espera unos minutos.", 429);
    return json({ resultados: await probar(env, "peliculas", ids) });
  }
  if (p === "/admin/api/peliculas/lote" && m === "POST") {
    // Importar: hasta 40 por pedido. Las categorías llegan por id; los géneros por nombre (se crean si faltan).
    const b = await body(req);
    const items = Array.isArray(b.peliculas) ? b.peliculas.slice(0, LOTE) : [];
    if (!items.length) return err("No hay películas que importar.");
    const out = [];
    const sts = [];
    let orden = null;
    for (const it of items) {
      const v = await validarPelicula(env, { ...it, origen: b.origen ?? it.origen, origen_nota: b.origen_nota ?? it.origen_nota });
      if (v.error) { out.push({ error: v.error }); continue; }
      const id = nuevoId();
      if (orden === null) orden = await ultimoLugar(env, "peliculas", null);
      sts.push(st(env, sqlInsert("peliculas", { id, ...v.c, orden: orden++, creado: now, cambiado: now })));
      sts.push(...ponerGeneros(env, id, await generosIds(env, it.generos, now)));
      out.push({ id });
    }
    if (sts.length) await env.DB.batch([...sts, tocar(env, now)]);
    return json({ resultados: out });
  }
  if (p === "/admin/api/peliculas/exportar" && m === "GET") {
    const gens = Object.fromEntries((await generos(env)).map((g) => [g.id, g.nombre]));
    const nombrePl = { android: "Android TV", roku: "Roku" };
    const filas = (await peliculas(env)).map((x) => [x.titulo, x.anio ?? "", x.duracion ?? "", x.categoria ?? "", (x.generos || []).map((g) => gens[g]).filter(Boolean).join(", "), x.sinopsis, x.portada, x.fondo, x.video, x.activo ? "si" : "no", x.plataformas.map((k) => nombrePl[k]).join(", ")]);
    return csv("peliculas-fitotv.csv", [["titulo", "anio", "duracion", "categoria", "generos", "sinopsis", "portada", "fondo", "video", "activa", "se_ve_en"], ...filas]);
  }
  mm = p.match(/^\/admin\/api\/peliculas\/([\w-]+)$/);
  if (mm && m === "PATCH") {
    const b = await body(req);
    const antes = await env.DB.prepare("SELECT * FROM peliculas WHERE id = ?").bind(mm[1]).first();
    if (!antes) return err("Esa película ya no existe.", 404);
    const v = await validarPelicula(env, b, true);
    if (v.error) return err(v.error);
    const c = v.c;
    etiquetaSinCambio(c, antes, now);
    if (c.video && c.video !== antes.video) Object.assign(c, { senal: "sin_revisar", senal_detalle: "", revisado: null, tele_ok: null, tele_falla: null, tele_falla_detalle: null });
    const sts = [];
    for (const rol of ["portada", "fondo"]) if (c[rol] !== undefined && !esImagenNuestra(c[rol], url)) sts.push(env.DB.prepare("DELETE FROM imagenes WHERE id = ?").bind(`${antes.id}:${rol}`));
    if (c.categoria_id !== undefined && c.categoria_id !== antes.categoria_id) c.orden = await ultimoLugar(env, "peliculas", c.categoria_id);
    sts.push(st(env, sqlUpdate("peliculas", c, now, antes.id)));
    if (b.generos !== undefined) sts.push(...ponerGeneros(env, antes.id, await generosIds(env, b.generos, now)));
    await env.DB.batch([...sts, tocar(env, now)]);
    return json({ ok: true });
  }
  if (mm && m === "DELETE") {
    await env.DB.batch([
      env.DB.prepare("DELETE FROM peliculas WHERE id = ?").bind(mm[1]),
      env.DB.prepare("DELETE FROM titulo_generos WHERE titulo_id = ?").bind(mm[1]),
      borrarImagenes(env, mm[1]),
      tocar(env, now),
    ]);
    return json({ ok: true });
  }

  // ---- series
  if (p === "/admin/api/series" && m === "GET") {
    return json({ series: await series(env), categorias: await categorias(env), generos: await generos(env) });
  }
  if (p === "/admin/api/series" && m === "POST") {
    const b = await body(req);
    const v = await validarSerie(env, b);
    if (v.error) return err(v.error);
    const id = nuevoId();
    const gens = await generosIds(env, b.generos, now);
    await env.DB.batch([st(env, sqlInsert("series", { id, ...v.c, orden: await ultimoLugar(env, "series", v.c.categoria_id), creado: now, cambiado: now })), ...ponerGeneros(env, id, gens), tocar(env, now)]);
    return json({ id });
  }
  if (p === "/admin/api/series/orden" && m === "POST") {
    const b = await body(req);
    const ids = Array.isArray(b.ids) ? b.ids.map(String).slice(0, 5000) : [];
    if (!ids.length) return err("Falta el orden.");
    await env.DB.batch([ordenar(env, "series", ids), tocar(env, now)]);
    return json({ ok: true });
  }
  if (p === "/admin/api/series/lote" && m === "POST") {
    // Importar episodios de UNA serie (hasta 40 por pedido): la busca o la crea, crea las temporadas que falten
    // y se salta los episodios que ya tiene (mismo número en la temporada o el mismo video).
    const b = await body(req);
    const eps = Array.isArray(b.episodios) ? b.episodios.slice(0, LOTE) : [];
    let serieId = b.serie_id ? String(b.serie_id) : null;
    const sts = [];
    if (serieId) {
      if (!(await env.DB.prepare("SELECT 1 FROM series WHERE id = ?").bind(serieId).first())) return err("Esa serie ya no existe.", 404);
    } else {
      const v = await validarSerie(env, { ...(b.serie || {}), origen: b.origen, origen_nota: b.origen_nota });
      if (v.error) return err(v.error);
      serieId = nuevoId();
      sts.push(st(env, sqlInsert("series", { id: serieId, ...v.c, orden: await ultimoLugar(env, "series", v.c.categoria_id), creado: now, cambiado: now })));
      sts.push(...ponerGeneros(env, serieId, await generosIds(env, b.serie?.generos, now)));
    }
    const temps = (await env.DB.prepare("SELECT id, numero FROM temporadas WHERE serie_id = ?").bind(serieId).all()).results;
    const ya = (await env.DB.prepare("SELECT e.numero, e.video, t.numero AS temporada FROM episodios e JOIN temporadas t ON t.id = e.temporada_id WHERE e.serie_id = ?").bind(serieId).all()).results;
    const habia = ya.length;
    const tempDe = new Map(temps.map((t) => [t.numero, t.id]));
    let ordenT = temps.length;
    const out = [];
    for (const it of eps) {
      const nt = entero(it.temporada, 0, 999);
      const v = validarEpisodio(it);
      if (v.error || nt === undefined || nt === null) { out.push({ error: v.error || "Falta el número de temporada." }); continue; }
      if (ya.some((e) => (e.temporada === nt && e.numero === v.c.numero) || e.video === v.c.video)) { out.push({ omitido: true }); continue; }
      if (!tempDe.has(nt)) {
        const tid = nuevoId();
        tempDe.set(nt, tid);
        sts.push(env.DB.prepare("INSERT INTO temporadas (id, serie_id, numero, nombre, anio, portada, orden, creada) VALUES (?, ?, ?, '', NULL, '', ?, ?)").bind(tid, serieId, nt, ++ordenT, now));
      }
      const id = nuevoId();
      sts.push(st(env, sqlInsert("episodios", { id, serie_id: serieId, temporada_id: tempDe.get(nt), ...v.c, creado: now, cambiado: now })));
      ya.push({ temporada: nt, numero: v.c.numero, video: v.c.video });
      out.push({ id });
    }
    if (sts.length) await env.DB.batch([...sts, cambioSerie(env, serieId, habia && out.some((x) => x.id), now), tocar(env, now)]);
    return json({ serie_id: serieId, resultados: out });
  }
  if (p === "/admin/api/series/exportar" && m === "GET") {
    const gens = Object.fromEntries((await generos(env)).map((g) => [g.id, g.nombre]));
    const filas = [];
    for (const s of await series(env)) {
      const eps = (await env.DB.prepare("SELECT e.*, t.numero AS temporada FROM episodios e JOIN temporadas t ON t.id = e.temporada_id WHERE e.serie_id = ? ORDER BY t.numero, e.numero").bind(s.id).all()).results;
      for (const e of eps) filas.push([s.titulo, s.anio ?? "", s.categoria ?? "", (s.generos || []).map((g) => gens[g]).filter(Boolean).join(", "), s.sinopsis, s.portada, s.fondo, e.temporada, e.numero, e.titulo, e.descripcion, e.duracion ?? "", e.imagen, e.video]);
      if (filas.length > 20_000) break;
    }
    return csv("series-fitotv.csv", [["serie", "anio", "categoria", "generos", "sinopsis", "portada", "fondo", "temporada", "episodio", "titulo", "descripcion", "duracion", "imagen", "video"], ...filas]);
  }
  if (p === "/admin/api/episodios/probar" && m === "POST") {
    const b = await body(req);
    const ids = Array.isArray(b.ids) ? b.ids.map(String) : [];
    if (!ids.length) return err("¿Qué episodios pruebo?");
    if (await demasiados(env, "probar-senal", 300)) return err("Ya probaste muchos videos seguidos. Espera unos minutos.", 429);
    return json({ resultados: await probar(env, "episodios", ids) });
  }
  mm = p.match(/^\/admin\/api\/series\/([\w-]+)$/);
  if (mm && m === "GET") {
    const s = await serieCompleta(env, mm[1]);
    if (!s) return err("Esa serie ya no existe.", 404);
    return json({ serie: s, categorias: await categorias(env), generos: await generos(env) });
  }
  if (mm && m === "PATCH") {
    const b = await body(req);
    const antes = await env.DB.prepare("SELECT * FROM series WHERE id = ?").bind(mm[1]).first();
    if (!antes) return err("Esa serie ya no existe.", 404);
    const v = await validarSerie(env, b, true);
    if (v.error) return err(v.error);
    const c = v.c;
    etiquetaSinCambio(c, antes, now);
    const sts = [];
    for (const rol of ["portada", "fondo"]) if (c[rol] !== undefined && !esImagenNuestra(c[rol], url)) sts.push(env.DB.prepare("DELETE FROM imagenes WHERE id = ?").bind(`${antes.id}:${rol}`));
    if (c.categoria_id !== undefined && c.categoria_id !== antes.categoria_id) c.orden = await ultimoLugar(env, "series", c.categoria_id);
    sts.push(st(env, sqlUpdate("series", c, now, antes.id)));
    if (b.generos !== undefined) sts.push(...ponerGeneros(env, antes.id, await generosIds(env, b.generos, now)));
    await env.DB.batch([...sts, tocar(env, now)]);
    return json({ ok: true });
  }
  if (mm && m === "DELETE") {
    const ids = [mm[1], ...(await env.DB.prepare("SELECT id FROM temporadas WHERE serie_id = ?1 UNION ALL SELECT id FROM episodios WHERE serie_id = ?1").bind(mm[1]).all()).results.map((r) => r.id)];
    await env.DB.batch([
      env.DB.prepare("DELETE FROM episodios WHERE serie_id = ?").bind(mm[1]),
      env.DB.prepare("DELETE FROM temporadas WHERE serie_id = ?").bind(mm[1]),
      env.DB.prepare("DELETE FROM series WHERE id = ?").bind(mm[1]),
      env.DB.prepare("DELETE FROM titulo_generos WHERE titulo_id = ?").bind(mm[1]),
      borrarImagenes(env, ...ids),
      tocar(env, now),
    ]);
    return json({ ok: true });
  }

  // ---- temporadas
  mm = p.match(/^\/admin\/api\/series\/([\w-]+)\/temporadas$/);
  if (mm && m === "POST") {
    const b = await body(req);
    if (!(await env.DB.prepare("SELECT 1 FROM series WHERE id = ?").bind(mm[1]).first())) return err("Esa serie ya no existe.", 404);
    const numero = entero(b.numero, 0, 999);
    if (numero === undefined || numero === null) return err("El número de la temporada va con números, como 4.");
    if (await env.DB.prepare("SELECT 1 FROM temporadas WHERE serie_id = ? AND numero = ?").bind(mm[1], numero).first()) return err(`Ya existe la temporada ${numero}.`, 409);
    const anio = entero(b.anio, 1888, 2100);
    if (anio === undefined) return err("El año va con cuatro números.");
    const id = nuevoId();
    const orden = (await env.DB.prepare("SELECT COALESCE(MAX(orden), 0) + 1 AS o FROM temporadas WHERE serie_id = ?").bind(mm[1]).first()).o;
    await env.DB.batch([env.DB.prepare("INSERT INTO temporadas (id, serie_id, numero, nombre, anio, portada, orden, creada) VALUES (?, ?, ?, ?, ?, '', ?, ?)").bind(id, mm[1], numero, linea(b.nombre, 80), anio, orden, now), tocar(env, now)]);
    return json({ id });
  }
  mm = p.match(/^\/admin\/api\/series\/([\w-]+)\/temporadas\/orden$/);
  if (mm && m === "POST") {
    const b = await body(req);
    const ids = Array.isArray(b.ids) ? b.ids.map(String).slice(0, 500) : [];
    if (!ids.length) return err("Falta el orden.");
    await env.DB.batch([ordenar(env, "temporadas", ids), tocar(env, now)]);
    return json({ ok: true });
  }
  mm = p.match(/^\/admin\/api\/temporadas\/([\w-]+)$/);
  if (mm && m === "PATCH") {
    const b = await body(req);
    const t = await env.DB.prepare("SELECT * FROM temporadas WHERE id = ?").bind(mm[1]).first();
    if (!t) return err("Esa temporada ya no existe.", 404);
    const numero = b.numero === undefined ? t.numero : entero(b.numero, 0, 999);
    if (numero === undefined || numero === null) return err("El número de la temporada va con números.");
    if (numero !== t.numero && (await env.DB.prepare("SELECT 1 FROM temporadas WHERE serie_id = ? AND numero = ?").bind(t.serie_id, numero).first())) return err(`Ya existe la temporada ${numero}.`, 409);
    const anio = b.anio === undefined ? t.anio : entero(b.anio, 1888, 2100);
    if (anio === undefined) return err("El año va con cuatro números.");
    const nombre = b.nombre === undefined ? t.nombre : linea(b.nombre, 80);
    await env.DB.batch([env.DB.prepare("UPDATE temporadas SET numero = ?, nombre = ?, anio = ? WHERE id = ?").bind(numero, nombre, anio, t.id), tocar(env, now)]);
    return json({ ok: true });
  }
  if (mm && m === "DELETE") {
    const ids = [mm[1], ...(await env.DB.prepare("SELECT id FROM episodios WHERE temporada_id = ?").bind(mm[1]).all()).results.map((r) => r.id)];
    await env.DB.batch([
      env.DB.prepare("DELETE FROM episodios WHERE temporada_id = ?").bind(mm[1]),
      env.DB.prepare("DELETE FROM temporadas WHERE id = ?").bind(mm[1]),
      borrarImagenes(env, ...ids),
      tocar(env, now),
    ]);
    return json({ ok: true });
  }

  // ---- episodios
  mm = p.match(/^\/admin\/api\/temporadas\/([\w-]+)\/episodios$/);
  if (mm && m === "POST") {
    const t = await env.DB.prepare("SELECT * FROM temporadas WHERE id = ?").bind(mm[1]).first();
    if (!t) return err("Esa temporada ya no existe.", 404);
    const b = await body(req);
    const items = (Array.isArray(b.episodios) ? b.episodios : [b]).slice(0, LOTE);
    const ya = (await env.DB.prepare("SELECT numero, video FROM episodios WHERE temporada_id = ?").bind(t.id).all()).results;
    const habia = (await env.DB.prepare("SELECT COUNT(*) AS n FROM episodios WHERE serie_id = ?").bind(t.serie_id).first()).n;
    const sts = [];
    const out = [];
    for (const it of items) {
      const v = validarEpisodio(it);
      if (v.error) { if (items.length === 1) return err(v.error); out.push({ error: v.error }); continue; }
      if (ya.some((e) => e.numero === v.c.numero)) {
        if (items.length === 1) return err(`Ya hay un episodio ${v.c.numero} en esta temporada.`, 409);
        out.push({ omitido: true }); continue;
      }
      const id = nuevoId();
      sts.push(st(env, sqlInsert("episodios", { id, serie_id: t.serie_id, temporada_id: t.id, ...v.c, creado: now, cambiado: now })));
      ya.push({ numero: v.c.numero, video: v.c.video });
      out.push({ id });
    }
    if (sts.length) await env.DB.batch([...sts, cambioSerie(env, t.serie_id, habia > 0, now), tocar(env, now)]);
    return json(items.length === 1 && !Array.isArray(b.episodios) ? out[0] : { resultados: out });
  }
  mm = p.match(/^\/admin\/api\/temporadas\/([\w-]+)\/episodios\/orden$/);
  if (mm && m === "POST") {
    // Arrastrar cambia el orden y, con él, el número de cada episodio (1, 2, 3…).
    const b = await body(req);
    const ids = Array.isArray(b.ids) ? b.ids.map(String).slice(0, 2000) : [];
    if (!ids.length) return err("Falta el orden.");
    await env.DB.batch([
      env.DB.prepare(`UPDATE episodios SET numero = (SELECT key + 1 FROM json_each(?1) WHERE value = episodios.id), cambiado = ?2
        WHERE temporada_id = ?3 AND id IN (SELECT value FROM json_each(?1))`).bind(JSON.stringify(ids), now, mm[1]),
      tocar(env, now),
    ]);
    return json({ ok: true });
  }
  mm = p.match(/^\/admin\/api\/episodios\/([\w-]+)$/);
  if (mm && m === "PATCH") {
    const b = await body(req);
    const antes = await env.DB.prepare("SELECT * FROM episodios WHERE id = ?").bind(mm[1]).first();
    if (!antes) return err("Ese episodio ya no existe.", 404);
    const v = validarEpisodio(b, true);
    if (v.error) return err(v.error);
    const c = v.c;
    if (b.temporada_id !== undefined && b.temporada_id !== antes.temporada_id) {
      if (!(await env.DB.prepare("SELECT 1 FROM temporadas WHERE id = ? AND serie_id = ?").bind(String(b.temporada_id), antes.serie_id).first())) return err("Esa temporada no es de esta serie.");
      c.temporada_id = String(b.temporada_id);
    }
    const tid = c.temporada_id || antes.temporada_id;
    const num = c.numero ?? antes.numero;
    if ((c.numero !== undefined || c.temporada_id) && (await env.DB.prepare("SELECT 1 FROM episodios WHERE temporada_id = ? AND numero = ? AND id != ?").bind(tid, num, antes.id).first())) return err(`Ya hay un episodio ${num} en esa temporada.`, 409);
    if (c.video && c.video !== antes.video) Object.assign(c, { senal: "sin_revisar", senal_detalle: "", revisado: null, tele_ok: null, tele_falla: null, tele_falla_detalle: null });
    const sts = [st(env, sqlUpdate("episodios", c, now, antes.id))];
    if (c.imagen !== undefined && !esImagenNuestra(c.imagen, url)) sts.push(env.DB.prepare("DELETE FROM imagenes WHERE id = ?").bind(`${antes.id}:imagen`));
    await env.DB.batch([...sts, tocar(env, now)]);
    return json({ ok: true });
  }
  if (mm && m === "DELETE") {
    await env.DB.batch([env.DB.prepare("DELETE FROM episodios WHERE id = ?").bind(mm[1]), borrarImagenes(env, mm[1]), tocar(env, now)]);
    return json({ ok: true });
  }

  return null;
}

function csv(nombre, filas) {
  const celda = (v) => {
    const t = String(v ?? "");
    return /[",\n\r]/.test(t) ? `"${t.replace(/"/g, '""')}"` : t;
  };
  return new Response("﻿" + filas.map((f) => f.map(celda).join(",")).join("\r\n"), {
    headers: { "content-type": "text/csv; charset=utf-8", "content-disposition": `attachment; filename="${nombre}"`, "cache-control": "no-store" },
  });
}

// ---------------------------------------------------------------- imágenes públicas (las piden las teles)

export async function vodImagen(env, url) {
  const mm = url.pathname.match(/^\/img\/([\w-]{8,64})\/(portada|fondo|imagen|fila|novedades)$/);
  if (!mm) return null;
  const r = await env.DB.prepare("SELECT tipo, datos FROM imagenes WHERE id = ?").bind(`${mm[1]}:${mm[2]}`).first();
  if (!r) return new Response("No encontrado", { status: 404 });
  const d = r.datos instanceof ArrayBuffer ? new Uint8Array(r.datos) : ArrayBuffer.isView(r.datos) ? r.datos : new Uint8Array(r.datos);
  return new Response(d, {
    headers: {
      "content-type": r.tipo,
      // La dirección cambia (?v=) cada vez que se sube otra: se puede guardar para siempre.
      "cache-control": "public, max-age=31536000, immutable",
      "x-content-type-options": "nosniff",
      "content-security-policy": "default-src 'none'",
    },
  });
}

// ---------------------------------------------------------------- catálogo para las teles (con su sesión)

const segundos = (ms) => (ms ? Math.floor(ms / 1000) : 0);

/** Lo que la tele muestra en Películas, Series, Inicio y Buscar (sin episodios: esos se piden al abrir la serie). */
/** ¿Hay películas activas para esa plataforma? (sin ellas, al Roku no le llega el catálogo). */
export async function hayPeliculasEn(env, plataforma) {
  return !!(await env.DB.prepare(`SELECT 1 FROM peliculas x WHERE x.activo = 1 AND ${enPlataforma} LIMIT 1`).bind(`,${plataforma},`).first());
}

/**
 * El catálogo de las teles de una plataforma: solo las películas prendidas para ella.
 * Las series, por ahora, solo en Android (al Roku, la app de la tienda, solo le llegan películas).
 */
export async function catalogo(env, plataforma = "android") {
  const conSeries = plataforma === "android";
  const version = await versionCatalogo(env);
  const cats = (await env.DB.prepare("SELECT id, nombre, orden, infantil FROM vod_categorias ORDER BY orden, nombre").all()).results.map((c) => ({ ...c, infantil: !!c.infantil }));
  const gens = Object.fromEntries((await env.DB.prepare("SELECT id, nombre FROM generos").all()).results.map((g) => [g.id, g.nombre]));
  const nombres = (j) => (j ? JSON.parse(j) : []).map((g) => gens[g]).filter(Boolean);
  const now = Date.now();
  const hasta = (x) => (etiquetaVigente(x, now) ? segundos(x.etiqueta_desde + ETIQUETA_MS) : null);
  const pelis = (await env.DB.prepare(`SELECT x.id, x.titulo, x.anio, x.duracion, x.sinopsis, x.categoria_id, x.portada, x.fondo, x.video, x.creado, x.etiqueta, x.etiqueta_desde, x.calidad, ${GENEROS_DE} AS generos
    FROM peliculas x LEFT JOIN vod_categorias cat ON cat.id = x.categoria_id WHERE x.activo = 1 AND ${enPlataforma} ${ORDEN}`).bind(`,${plataforma},`).all()).results;
  const sers = (await env.DB.prepare(`SELECT x.id, x.titulo, x.anio, x.anio_fin, x.sinopsis, x.categoria_id, x.portada, x.fondo, x.etiqueta, x.etiqueta_desde, x.calidad, ${GENEROS_DE} AS generos,
      (SELECT COUNT(DISTINCT e.temporada_id) FROM episodios e WHERE e.serie_id = x.id AND e.activo = 1) AS temporadas,
      (SELECT MAX(e.creado) FROM episodios e WHERE e.serie_id = x.id AND e.activo = 1) AS ultimo
    FROM series x LEFT JOIN vod_categorias cat ON cat.id = x.categoria_id WHERE x.activo = 1 ${ORDEN}`).all()).results.filter((s) => s.ultimo && conSeries);
  return {
    version,
    categorias: cats,
    peliculas: pelis.map((x) => ({ id: x.id, titulo: x.titulo, anio: x.anio, duracion: x.duracion, sinopsis: x.sinopsis, categoria: x.categoria_id, generos: nombres(x.generos), portada: x.portada, fondo: x.fondo, video: x.video, agregado: segundos(x.creado), etiqueta: etiquetaVigente(x, now), etiqueta_hasta: hasta(x), calidad: x.calidad || null })),
    series: sers.map((x) => ({ id: x.id, titulo: x.titulo, anio: x.anio, anio_fin: x.anio_fin, sinopsis: x.sinopsis, categoria: x.categoria_id, generos: nombres(x.generos), portada: x.portada, fondo: x.fondo, temporadas: x.temporadas, agregado: segundos(x.ultimo), etiqueta: etiquetaVigente(x, now), etiqueta_hasta: hasta(x), calidad: x.calidad || null })),
  };
}

/** Temporadas y episodios activos de una serie activa, en orden. */
export async function catalogoSerie(env, id) {
  const s = await env.DB.prepare("SELECT id, portada, fondo FROM series WHERE id = ? AND activo = 1").bind(id).first();
  if (!s) return null;
  const temps = (await env.DB.prepare("SELECT id, numero, nombre, anio, portada FROM temporadas WHERE serie_id = ? ORDER BY orden, numero").bind(id).all()).results;
  const eps = (await env.DB.prepare("SELECT id, temporada_id, numero, titulo, descripcion, duracion, imagen, video FROM episodios WHERE serie_id = ? AND activo = 1 ORDER BY numero, creado").bind(id).all()).results;
  return {
    id: s.id,
    temporadas: temps.map((t) => ({
      numero: t.numero, nombre: t.nombre, anio: t.anio, portada: t.portada,
      episodios: eps.filter((e) => e.temporada_id === t.id).map(({ temporada_id, ...e }) => e),
    })).filter((t) => t.episodios.length),
  };
}
