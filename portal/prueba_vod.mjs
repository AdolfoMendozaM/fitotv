// Prueba de Películas y Series contra el servidor local (npx wrangler dev): node prueba_vod.mjs [base]
const BASE = process.argv[2] || "http://localhost:8787";
let cookie = "";
let fallas = 0;
const ok = (cond, txt) => { console.log(`${cond ? "OK " : "MAL"} ${txt}`); if (!cond) fallas++; };
async function req(path, method = "GET", body, headers = {}) {
  const res = await fetch(BASE + path, { method, headers: { "content-type": "application/json", "x-fitotv": "1", cookie, ...headers }, body: body ? JSON.stringify(body) : undefined });
  const sc = res.headers.get("set-cookie");
  if (sc) cookie = sc.split(";")[0];
  let data = null;
  try { data = await res.json(); } catch {}
  return { status: res.status, data };
}
const tele = (token) => ({ authorization: `Bearer ${token}` });
const PNG = Uint8Array.from(atob("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg=="), (c) => c.charCodeAt(0));
const subir = (ruta, cuerpo = PNG) => fetch(BASE + ruta, { method: "POST", headers: { "content-type": "image/png", "x-fitotv": "1", cookie, "x-nombre": encodeURIComponent("portada.png"), "x-ancho": "400", "x-alto": "600" }, body: cuerpo });

await req("/admin/api/entrar", "POST", { clave: "prueba-local-123" });
let r = await req("/admin/api/vod");
ok(r.status === 200 && r.data.categorias.length >= 7 && r.data.generos.length >= 12, "vod: categorías y géneros de inicio");
ok(r.data.categorias.find((c) => c.id === "infantiles-vod")?.infantil === true, "«Infantiles» viene marcada para niños");

// ---- películas
r = await req("/admin/api/peliculas", "POST", { titulo: "Sin video" });
ok(r.status === 400, "película sin video: no");
r = await req("/admin/api/peliculas", "POST", { titulo: "X", video: "https://v.ejemplo/x.mp4", anio: 1500 });
ok(r.status === 400, "año fuera de rango: no");
r = await req("/admin/api/peliculas", "POST", { titulo: "  La Casa del Lago ", anio: 2019, duracion: 112, sinopsis: "Elena vuelve…", categoria_id: "estrenos", generos: ["drama", "Western"], portada: "https://img.ejemplo/p.jpg", video: "https://videos.ejemplo/casa.mp4", origen: "permiso", origen_nota: "correo" });
ok(r.status === 200 && r.data.id, "película creada");
const p1 = r.data.id;
r = await req("/admin/api/peliculas", "POST", { titulo: "Ruta 57", anio: 2021, categoria_id: "accion", video: "https://videos.ejemplo/ruta.mp4" });
const p2 = r.data.id;
r = await req("/admin/api/peliculas", "POST", { titulo: "Escondida", categoria_id: "accion", video: "https://videos.ejemplo/esc.mp4", activo: false });
const p3 = r.data.id;
r = await req("/admin/api/peliculas");
let pe = r.data.peliculas.find((x) => x.id === p1);
ok(pe.titulo === "La Casa del Lago" && pe.generos.length === 2 && pe.categoria === "Estrenos", "guarda título limpio, categoría y dos géneros");
ok(r.data.generos.some((g) => g.nombre === "Western"), "un género nuevo se crea solo");
ok(r.data.peliculas.map((x) => x.id).join() === [p1, p2, p3].join(), "salen en el orden de las categorías");

await req(`/admin/api/peliculas/${p1}`, "PATCH", { titulo: "La Casa del Lago (2019)", generos: ["drama"] });
r = await req("/admin/api/peliculas");
pe = r.data.peliculas.find((x) => x.id === p1);
ok(pe.titulo === "La Casa del Lago (2019)" && pe.generos.length === 1, "editar título y géneros");
await req("/admin/api/peliculas/orden", "POST", { ids: [p3, p2] });
r = await req("/admin/api/peliculas");
ok(r.data.peliculas.map((x) => x.id).join() === [p1, p3, p2].join(), "arrastrar cambia el orden dentro de su categoría");

r = await req("/admin/api/peliculas/probar", "POST", { ids: [p1] });
ok(r.status === 200 && r.data.resultados[0].senal, `probar el video responde (${r.data.resultados[0]?.detalle})`);

// imágenes subidas
r = await subir(`/admin/api/vod/imagen/pelicula/${p1}/portada`, new TextEncoder().encode("<html>"));
ok(r.status === 400, "imagen: algo que no es imagen, no");
r = await subir(`/admin/api/vod/imagen/pelicula/${p1}/imagen`);
ok(r.status === 404, "imagen: una película no lleva «imagen» de episodio");
r = await subir(`/admin/api/vod/imagen/pelicula/${p1}/portada`);
const port = (await r.json()).url;
ok(r.status === 200 && port.includes(`/img/${p1}/portada?v=`), "portada subida: la película apunta a su imagen");
let img = await fetch(port);
let bytes = new Uint8Array(await img.arrayBuffer());
ok(img.status === 200 && img.headers.get("content-type") === "image/png" && bytes.length === PNG.length && (img.headers.get("cache-control") || "").includes("immutable"), "el portal sirve la imagen tal cual, con caché larga");
r = await req("/admin/api/peliculas");
pe = r.data.peliculas.find((x) => x.id === p1);
ok(pe.portada === port && pe.portada_img?.peso === PNG.length && pe.portada_img?.nombre === "portada.png", "el portal sabe que la portada es subida");
await req(`/admin/api/peliculas/${p1}`, "PATCH", { portada: "https://img.ejemplo/otra.jpg" });
ok((await fetch(port)).status === 404, "cambiar a un link borra la imagen subida");
r = await subir(`/admin/api/vod/imagen/pelicula/${p1}/fondo`);
const fondo = (await r.json()).url;
await req(`/admin/api/vod/imagen/pelicula/${p1}/fondo`, "DELETE");
r = await req("/admin/api/peliculas");
ok(r.data.peliculas.find((x) => x.id === p1).fondo === "" && (await fetch(fondo)).status === 404, "quitar el fondo subido");

// importar
r = await req("/admin/api/peliculas/lote", "POST", { origen: "licencia", peliculas: [
  { titulo: "Faro del Norte", anio: 2016, categoria_id: "drama", generos: ["Drama"], video: "https://videos.ejemplo/faro.mp4" },
  { titulo: "Sin link" },
  { titulo: "Pan de Muerto", generos: ["Comedia", "Familia"], video: "https://videos.ejemplo/pan.m3u8" },
] });
ok(r.status === 200 && r.data.resultados.filter((x) => x.id).length === 2 && r.data.resultados[1].error, "importar: 2 entran y la que no trae video avisa");
r = await req("/admin/api/peliculas");
ok(r.data.peliculas.length === 5 && r.data.peliculas.find((x) => x.titulo === "Pan de Muerto").origen === "licencia", "las importadas guardan el origen elegido");
const exp = await fetch(BASE + "/admin/api/peliculas/exportar", { headers: { cookie } });
const txt = await exp.text();
ok(exp.status === 200 && txt.includes("titulo,anio,duracion,categoria,generos") && txt.includes("Faro del Norte"), "exportar en CSV (sirve de plantilla)");

// ---- categorías y géneros
r = await req("/admin/api/vod/categorias", "POST", { nombre: "Navidad" });
const cNav = r.data.id;
ok(r.status === 200, "categoría nueva");
r = await req("/admin/api/vod/categorias", "POST", { nombre: "navidad" });
ok(r.status === 409, "no se repite el nombre de una categoría");
await req(`/admin/api/vod/categorias/${cNav}`, "PATCH", { infantil: true });
r = await req("/admin/api/vod");
ok(r.data.categorias.find((c) => c.id === cNav).infantil, "marcar una categoría «Para niños»");
r = await req("/admin/api/vod/categorias/accion", "DELETE");
ok(r.status === 409, "no se borra una categoría con títulos");
r = await req(`/admin/api/vod/categorias/${cNav}`, "DELETE");
ok(r.status === 200, "se borra una vacía");
r = await req("/admin/api/vod");
const western = r.data.generos.find((g) => g.nombre === "Western").id;
await req(`/admin/api/vod/generos/${western}`, "PATCH", { nombre: "Vaqueros" });
r = await req("/admin/api/vod/generos/drama", "DELETE");
r = await req("/admin/api/peliculas");
ok(r.data.peliculas.find((x) => x.id === p1).generos.length === 0 && r.data.generos.some((g) => g.nombre === "Vaqueros"), "borrar un género lo quita de sus títulos; renombrar otro");

// ---- series
r = await req("/admin/api/series", "POST", { titulo: "Barrio Norte", anio: 2023, anio_fin: 2025, categoria_id: "estrenos", generos: ["Comedia"] });
const s1 = r.data.id;
ok(r.status === 200 && s1, "serie creada");
r = await req(`/admin/api/series/${s1}/temporadas`, "POST", { numero: 1, anio: 2023 });
const t1 = r.data.id;
r = await req(`/admin/api/series/${s1}/temporadas`, "POST", { numero: 1 });
ok(r.status === 409, "no se repite el número de temporada");
r = await req(`/admin/api/temporadas/${t1}/episodios`, "POST", { numero: 1, titulo: "El regreso", duracion: 48, video: "https://videos.ejemplo/bn/s1e1.mp4" });
const e1 = r.data.id;
ok(r.status === 200 && e1, "episodio agregado");
r = await req(`/admin/api/temporadas/${t1}/episodios`, "POST", { numero: 1, video: "https://videos.ejemplo/bn/otro.mp4" });
ok(r.status === 409, "no se repite el número de episodio en la temporada");
r = await req(`/admin/api/temporadas/${t1}/episodios`, "POST", { episodios: [
  { numero: 2, titulo: "La tienda", video: "https://videos.ejemplo/bn/s1e2.mp4" },
  { numero: 3, titulo: "Fiesta", video: "https://videos.ejemplo/bn/s1e3.mp4" },
  { numero: 2, titulo: "Repetido", video: "https://videos.ejemplo/bn/s1e2b.mp4" },
] });
ok(r.data.resultados.filter((x) => x.id).length === 2 && r.data.resultados[2].omitido, "agregar varios: el número repetido se omite");
r = await req(`/admin/api/series/${s1}`);
let ser = r.data.serie;
ok(ser.lista.length === 1 && ser.lista[0].episodios.map((e) => e.numero).join() === "1,2,3", "la serie trae su temporada con 3 episodios en orden");
const [ea, eb, ec] = ser.lista[0].episodios.map((e) => e.id);
await req(`/admin/api/temporadas/${t1}/episodios/orden`, "POST", { ids: [ec, ea, eb] });
r = await req(`/admin/api/series/${s1}`);
ok(r.data.serie.lista[0].episodios.map((e) => `${e.numero}:${e.titulo}`).join() === "1:Fiesta,2:El regreso,3:La tienda", "arrastrar renumera los episodios");
r = await subir(`/admin/api/vod/imagen/episodio/${e1}/imagen`);
const epImg = (await r.json()).url;
ok(r.status === 200 && epImg.includes(`/img/${e1}/imagen`), "imagen de episodio subida");
await req(`/admin/api/episodios/${e1}`, "PATCH", { titulo: "El regreso de Mateo", activo: false });
r = await req(`/admin/api/series/${s1}`);
ok(r.data.serie.lista[0].episodios.find((e) => e.id === e1).titulo === "El regreso de Mateo", "editar un episodio");

// importar series: una nueva y una que ya existe (se saltan los episodios que ya tiene)
r = await req("/admin/api/series/lote", "POST", { origen: "propia", serie: { titulo: "Expedición Sierra", anio: 2022, categoria_id: "documentales-vod", generos: ["Documental"] }, episodios: [
  { temporada: 1, numero: 1, titulo: "Uno", video: "https://videos.ejemplo/es/1.mp4" },
  { temporada: 1, numero: 2, titulo: "Dos", video: "https://videos.ejemplo/es/2.mp4" },
  { temporada: 2, numero: 1, titulo: "Tres", video: "https://videos.ejemplo/es/3.mp4" },
] });
const s2 = r.data.serie_id;
ok(r.status === 200 && s2 && r.data.resultados.every((x) => x.id), "importar: serie nueva con 2 temporadas");
r = await req("/admin/api/series/lote", "POST", { serie_id: s1, episodios: [
  { temporada: 1, numero: 2, titulo: "Ya está", video: "https://videos.ejemplo/bn/s1e2.mp4" },
  { temporada: 2, numero: 1, titulo: "Nuevo", video: "https://videos.ejemplo/bn/s2e1.mp4" },
] });
ok(r.data.resultados[0].omitido && r.data.resultados[1].id, "importar a una serie existente: el que ya tiene se omite, el nuevo entra con su temporada");
r = await req("/admin/api/series");
const bn = r.data.series.find((x) => x.id === s1);
ok(bn.temporadas === 2 && bn.episodios === 4 && bn.ultimo_episodio, "la lista de series cuenta temporadas y episodios");

// ---- catálogo para las teles
r = await req("/admin/api/usuarios", "POST", { nombre: "Tele Vod", telefono: "", acceso: "1m", clave: "vod-prueba-123", listas: "todas" });
// Las cuentas nuevas empiezan sin «Películas del portal»: se prende para probar el catálogo.
await req(`/admin/api/usuarios/${r.data.id}/peliculas`, "POST", { on: true });
r = await req("/api/entrar", "POST", { usuario: r.data.usuario, clave: "vod-prueba-123", tele: { nombre: "Sala" } });
const tk = r.data.token;
ok(r.data.cuenta.catalogo?.version > 0, "la cuenta de la tele trae la versión del catálogo");
const v1 = r.data.cuenta.catalogo.version;
r = await req("/api/catalogo");
ok(r.status === 401, "catálogo sin sesión de tele: no");
r = await req("/api/catalogo", "GET", null, tele(tk));
ok(r.status === 200 && r.data.peliculas.length === 4 && !r.data.peliculas.some((x) => x.id === p3), "catálogo: solo las películas activas");
const cp = r.data.peliculas.find((x) => x.id === p1);
ok(cp.video === "https://videos.ejemplo/casa.mp4" && cp.duracion === 112 && cp.anio === 2019 && cp.agregado > 1e9 && cp.categoria === "estrenos", "cada película trae video, datos, categoría y fecha");
ok(r.data.series.length === 2 && r.data.series.every((s) => s.temporadas >= 1 && s.agregado), "series con sus temporadas y la fecha del último episodio");
ok(r.data.categorias.some((c) => c.id === "infantiles-vod" && c.infantil), "categorías con la marca para niños");
r = await req(`/api/catalogo/serie/${s1}`, "GET", null, tele(tk));
ok(r.status === 200 && r.data.temporadas.length === 2 && r.data.temporadas[0].episodios.length === 2 && !r.data.temporadas[0].episodios.some((e) => e.id === e1), "temporadas y episodios activos de la serie, en orden");
await req(`/admin/api/peliculas/${p2}`, "PATCH", { activo: false });
r = await req("/api/cuenta", "GET", null, tele(tk));
ok(r.data.catalogo.version > v1, "cada cambio sube la versión (las teles lo vuelven a bajar)");

// ---- etiqueta en la portada y calidad
r = await req(`/admin/api/peliculas/${p1}`, "PATCH", { etiqueta: "cam" });
ok(r.status === 400, "una etiqueta que no existe: no");
r = await req(`/admin/api/peliculas/${p1}`, "PATCH", { calidad: "CAM" });
ok(r.status === 400, "solo HD o 4K de calidad");
r = await req(`/admin/api/peliculas/${p1}`, "PATCH", { etiqueta: "episodio" });
ok(r.status === 400, "«Nuevo episodio» es solo para series");
await req(`/admin/api/peliculas/${p1}`, "PATCH", { etiqueta: "nuevo", calidad: "hd" });
r = await req("/admin/api/peliculas");
pe = r.data.peliculas.find((x) => x.id === p1);
const hasta1 = pe.etiqueta_hasta;
ok(pe.etiqueta === "nuevo" && pe.calidad === "HD" && hasta1 > Date.now() + 13 * 86400e3 && hasta1 < Date.now() + 15 * 86400e3, "«Recién agregado» y HD; se quita sola en 2 semanas");
await new Promise((ok) => setTimeout(ok, 30));
await req(`/admin/api/peliculas/${p1}`, "PATCH", { titulo: "La Casa del Lago (2019)", etiqueta: "nuevo", calidad: "HD" });
r = await req("/admin/api/peliculas");
ok(r.data.peliculas.find((x) => x.id === p1).etiqueta_hasta === hasta1, "guardar otra vez la misma etiqueta no vuelve a contar las 2 semanas");
r = await req("/api/catalogo", "GET", null, tele(tk));
let cpe = r.data.peliculas.find((x) => x.id === p1);
ok(cpe.etiqueta === "nuevo" && cpe.calidad === "HD" && cpe.etiqueta_hasta === Math.floor(hasta1 / 1000), "la tele recibe la etiqueta, hasta cuándo dura y la calidad");
await req(`/admin/api/peliculas/${p1}`, "PATCH", { etiqueta: null, calidad: null });
r = await req("/api/catalogo", "GET", null, tele(tk));
cpe = r.data.peliculas.find((x) => x.id === p1);
ok(cpe.etiqueta === null && cpe.calidad === null, "quitar la etiqueta y la calidad");
r = await req(`/admin/api/series/${s1}`, "PATCH", { etiqueta: null, calidad: "4K" });
r = await req(`/admin/api/series/${s1}`);
ok(!r.data.serie.etiqueta && r.data.serie.calidad === "4K", "serie con 4K y sin etiqueta");
r = await req(`/admin/api/temporadas/${t1}/episodios`, "POST", { numero: 9, titulo: "Estreno", video: "https://videos.ejemplo/bn/s1e9.mp4" });
r = await req(`/admin/api/series/${s1}`);
ok(r.data.serie.etiqueta === "episodio" && r.data.serie.etiqueta_hasta > Date.now(), "al agregarle un episodio, la serie se pone sola «Nuevo episodio»");
r = await req("/api/catalogo", "GET", null, tele(tk));
ok(r.data.series.find((x) => x.id === s1)?.etiqueta === "episodio", "y la tele lo recibe");
r = await req("/admin/api/series/lote", "POST", { serie: { titulo: "Serie Estreno", categoria_id: "drama" }, episodios: [{ temporada: 1, numero: 1, video: "https://videos.ejemplo/se/1.mp4" }] });
const sNueva = r.data.serie_id;
r = await req(`/admin/api/series/${sNueva}`);
ok(!r.data.serie.etiqueta, "una serie nueva con sus primeros episodios no se marca «Nuevo episodio»");
await req(`/admin/api/series/${sNueva}`, "DELETE");

// ---- las teles avisan si se ve (o si el servidor falla)
r = await req("/api/senal", "POST", { tipo: "pelicula", id: p1, url: "https://videos.ejemplo/casa.mp4", ok: true });
ok(r.status === 401, "aviso sin sesión de tele: no");
r = await req("/api/senal", "POST", { tipo: "pelicula", id: p1, url: "https://videos.ejemplo/casa.mp4", ok: true }, tele(tk));
ok(r.status === 200 && r.data.guardado === 1, "la tele avisa que la película se vio bien");
r = await req("/api/senal", "POST", { tipo: "pelicula", id: p1, url: "https://videos.ejemplo/casa.mp4", ok: true }, tele(tk));
ok(r.data.guardado === 0, "el mismo aviso seguido no vuelve a escribir");
r = await req("/api/senal", "POST", { tipo: "pelicula", id: p1, url: "https://videos.ejemplo/otro.mp4", ok: true }, tele(tk));
ok(r.data.guardado === 0, "si el video ya es otro, el aviso no cuenta");
r = await req("/admin/api/peliculas");
pe = r.data.peliculas.find((x) => x.id === p1);
ok(pe.tele_ok > 0 && !pe.tele_falla, "el portal guarda cuándo se vio bien en una tele");
r = await req("/api/senal", "POST", { tipo: "pelicula", id: p1, url: "https://videos.ejemplo/casa.mp4", ok: false, codigo: 429 }, tele(tk));
ok(r.data.ok === false, "«demasiados pedidos» (429) no cuenta como falla");
r = await req("/api/senal", "POST", { tipo: "episodio", id: e1, url: "https://videos.ejemplo/bn/s1e1.mp4", ok: false, codigo: 404 }, tele(tk));
ok(r.data.guardado === 1, "la tele avisa que el episodio falló (404)");
r = await req(`/admin/api/series/${s1}`);
const ep1 = r.data.serie.lista.flatMap((t) => t.episodios).find((x) => x.id === e1);
ok(ep1.tele_falla > 0 && ep1.tele_falla_detalle === "el servidor contestó 404 (no lo encontró)", "el episodio guarda la falla con su motivo");
r = await req("/admin/api/series");
ok(r.data.series.find((x) => x.id === s1).videos_mal >= 1, "la serie cuenta el episodio que falló en una tele");
r = await req("/admin/api/canales", "POST", { nombre: "Deportes 4", url: "https://senal.ejemplo/dep4/index.m3u8" });
const dep = r.data.id;
r = await req("/api/senal", "POST", { tipo: "canal", url: "https://senal.ejemplo/dep4/index.m3u8", ok: true }, tele(tk));
ok(r.data.guardado === 1, "el canal se reconoce por su dirección");
r = await req("/admin/api/canales");
ok(r.data.canales.find((x) => x.id === dep).tele_ok > 0, "el portal guarda que el canal se vio bien");
await req(`/admin/api/canales/${dep}`, "PATCH", { url: "https://senal.ejemplo/dep4/nuevo.m3u8" });
r = await req("/admin/api/canales");
ok(!r.data.canales.find((x) => x.id === dep).tele_ok, "al cambiar el link se olvida lo que dijeron las teles del viejo");
r = await req("/api/senal", "POST", { tipo: "canal", url: "https://otra-lista.ejemplo/x.m3u8", ok: true }, tele(tk));
ok(r.data.guardado === 0, "un canal que no es de tu lista no cambia nada");
r = await req("/api/senal", "POST", { tipo: "usuarios", url: "https://x.ejemplo/a", ok: true }, tele(tk));
ok(r.data.ok === false, "solo canales, películas y episodios");
await req(`/admin/api/canales/${dep}`, "DELETE");

// ---- borrar
await req(`/admin/api/series/${s1}`, "DELETE");
r = await req(`/admin/api/series/${s1}`);
ok(r.status === 404 && (await fetch(epImg)).status === 404, "borrar una serie borra temporadas, episodios e imágenes");
r = await req(`/api/catalogo/serie/${s1}`, "GET", null, tele(tk));
ok(r.status === 404, "la tele ya no la encuentra");
await req(`/admin/api/peliculas/${p1}`, "DELETE");
r = await req("/admin/api/peliculas");
ok(!r.data.peliculas.some((x) => x.id === p1), "borrar una película");
r = await req("/admin/api/canales");
ok(r.status === 200 && Array.isArray(r.data.canales), "Canales sigue igual");

console.log(fallas ? `\n${fallas} cosas fallaron` : "\nTodo bien");
process.exit(fallas ? 1 : 0);
