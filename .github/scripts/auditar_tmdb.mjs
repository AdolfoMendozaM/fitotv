// Revisión de todo lo que el portal emparejó con TMDB (solo lectura): títulos que quedaron con otra
// película o serie, los que no tienen logo y los que no tienen tráiler. Imprime solo nombres, años y
// conteos; nunca llaves ni direcciones.
//   node auditar_tmdb.mjs filas.json [palabras,separadas,por,coma] [reparar.sql]
// Con reparar.sql escribe ahí lo que hay que arreglar (se ejecuta aparte): se borran los que quedaron con otra
// película (se vuelven a buscar con la regla de ahora) y se limpian tráilers y calificaciones de otro título.
import fs from "fs";
const { nivel } = await import(new URL("../../portal/src/tmdb.js", import.meta.url));

const H = { authorization: `Bearer ${process.env.TMDB_TOKEN}`, accept: "application/json" };
const filas = JSON.parse(fs.readFileSync(process.argv[2], "utf8"))[0]?.results || [];
const buscar = (process.argv[3] || "").split(",").map((x) => x.trim().toLowerCase()).filter(Boolean);
const sql = process.argv[4] || "";

const plano = (s) => String(s || "").normalize("NFD").replace(/[̀-ͯ]/g, "").toLowerCase().replace(/&/g, " y ").replace(/[^a-z0-9ñ]+/g, " ").trim();
const VACIAS = new Set(["y", "e", "su", "sus", "el", "la", "los", "las", "lo", "de", "del", "un", "una", "en", "al", "a", "con", "the", "of", "and", "an"]);
const palabras = (s) => s.split(" ").filter((w) => w && !VACIAS.has(w));

async function pedir(url, intentos = 3) {
  for (let i = 0; i < intentos; i++) {
    const r = await fetch(url, { headers: H }).catch(() => null);
    if (r?.ok) return r.json();
    if (r && r.status !== 429 && r.status < 500) return null;
    await new Promise((s) => setTimeout(s, 1500 * (i + 1)));
  }
  return null;
}

async function revisar(f) {
  const [tipo, t, anio] = f.clave.split(":");
  const ruta = tipo === "serie" ? "tv" : "movie";
  const j = await pedir(`https://api.themoviedb.org/3/${ruta}/${f.tmdb_id}?language=es-MX&append_to_response=videos,images,alternative_titles,translations,external_ids&include_video_language=es,en,null&include_image_language=es,en,null`);
  if (!j) return { f, error: true };
  const nombres = [j.title, j.original_title, j.name, j.original_name];
  for (const x of j.alternative_titles?.titles || j.alternative_titles?.results || []) nombres.push(x.title);
  for (const x of j.translations?.translations || []) nombres.push(x.data?.title, x.data?.name);
  const ps = new Set(nombres.filter(Boolean).flatMap((n) => palabras(plano(n))));
  const deMas = palabras(t).filter((w) => !ps.has(w));
  const anioTmdb = String(j.release_date || j.first_air_date || "").slice(0, 4);
  const exacto = nombres.filter(Boolean).map(plano).includes(t);
  const vids = (j.videos?.results || []).filter((x) => x.site === "YouTube");
  const logos = (j.images?.logos || []);
  // ¿Lo aceptaría la regla de ahora con alguno de sus nombres (México, España, otros títulos)?
  const fecha = { release_date: j.release_date, first_air_date: j.first_air_date };
  const pasa = nombres.filter(Boolean).some((n) => nivel(t, { title: n, ...fecha }, anio, tipo) >= 0);
  const llaves = new Set(vids.map((x) => x.key));
  const imdb = String(j.external_ids?.imdb_id || j.imdb_id || "");
  return {
    f, tipo, t, anio, nombre: j.title || j.name, anioTmdb, exacto, deMas, pasa,
    trailerAjeno: !!f.trailer && !llaves.has(f.trailer), imdbAjeno: !!f.imdb_id && !!imdb && f.imdb_id !== imdb,
    vids: vids.length, trailers: vids.filter((x) => x.type === "Trailer" || x.type === "Teaser").map((x) => `${x.iso_639_1}-${x.iso_3166_1}${x.official ? "" : "?"}`),
    logos: logos.length, logosPng: logos.filter((x) => /\.png$/i.test(x.file_path || "")).length,
  };
}

const out = [];
let k = 0;
await Promise.all(Array.from({ length: 10 }, async () => {
  while (k < filas.length) out.push(await revisar(filas[k++]));
}));

const ok = out.filter((x) => !x.error);
const sospechosos = ok.filter((x) => x.deMas.length && !x.exacto);
const anioDistinto = ok.filter((x) => x.anio && x.anioTmdb && Math.abs(+x.anio - +x.anioTmdb) > 1);
const sinTrailer = ok.filter((x) => x.f.trailer === "");
const sinLogo = ok.filter((x) => x.f.logo === "");
const pendientes = ok.filter((x) => x.f.logo == null || x.f.trailer == null);
const otraPelicula = ok.filter((x) => !x.pasa);
const ajenos = ok.filter((x) => x.pasa && (x.trailerAjeno || x.imdbAjeno));
const delProveedor = ok.filter((x) => x.f.logo && x.f.poster_limpio === "");
const linea = (x) => `${x.f.clave}  →  ${x.nombre} (${x.anioTmdb || "?"})`;

console.log(`== Resumen: ${filas.length} con TMDB · ${out.length - ok.length} sin respuesta · ${ok.filter((x) => x.exacto).length} nombre exacto · ${sospechosos.length} con palabras de más · ${anioDistinto.length} con otro año · ${sinLogo.length} sin logo · ${sinTrailer.length} sin tráiler · ${pendientes.length} aún sin detalles · ${otraPelicula.length} con otra película (regla nueva) · ${ajenos.length} con tráiler o calificación de otro título · ${delProveedor.length} con logo y portada del proveedor`);
console.log("\n== Con otra película o serie según la regla de ahora (se vuelven a buscar)");
for (const x of otraPelicula) console.log(linea(x));
console.log("\n== Con tráiler o calificación de otro título (se limpian)");
for (const x of ajenos) console.log(`${linea(x)}   ${x.trailerAjeno ? "tráiler" : ""} ${x.imdbAjeno ? "calificación" : ""}`);
console.log("\n== Con logo pero con la portada del proveedor (la etiqueta va arriba)");
for (const x of delProveedor) console.log(linea(x));
console.log("\n== Palabras que TMDB no tiene (posible otra película o serie)");
for (const x of sospechosos.sort((a, b) => a.f.clave.localeCompare(b.f.clave))) console.log(`${linea(x)}   [de más: ${x.deMas.join(" ")}]`);
console.log("\n== Año distinto (más de 1 año)");
for (const x of anioDistinto) console.log(linea(x));
console.log("\n== Sin tráiler ya revisados (cuántos videos de YouTube tiene TMDB en es/en | tráilers)");
for (const x of sinTrailer) console.log(`${linea(x)}   videos ${x.vids} | ${x.trailers.join(",") || "-"}`);
console.log("\n== Sin logo ya revisados (logos en TMDB es/en/sin idioma | en PNG)");
for (const x of sinLogo) console.log(`${linea(x)}   ${x.logos} | ${x.logosPng}`);
if (buscar.length) {
  console.log("\n== Títulos pedidos (tráiler guardado | en español | tráilers en TMDB)");
  for (const x of ok.filter((x) => buscar.some((w) => x.f.clave.includes(w)))) console.log(`${linea(x)}   ${x.f.trailer ? "sí" : x.f.trailer == null ? "sin pedir" : "no"} | ${x.f.trailer_es ? "sí" : "no"} | ${x.trailers.join(",") || "-"}`);
}

if (sql) {
  const q = (v) => `'${String(v).replace(/'/g, "''")}'`;
  const lineas = [];
  for (const x of otraPelicula) lineas.push(`DELETE FROM tmdb_fondos WHERE clave = ${q(x.f.clave)};`);
  for (const x of ajenos) {
    if (x.trailerAjeno) lineas.push(`UPDATE tmdb_fondos SET trailer = NULL, trailer_es = NULL, trailers = NULL WHERE clave = ${q(x.f.clave)};`);
    if (x.imdbAjeno) lineas.push(`UPDATE tmdb_fondos SET imdb_id = '', rt = '', imdb_nota = '', calificado = NULL, detalle = NULL WHERE clave = ${q(x.f.clave)};`);
  }
  fs.writeFileSync(sql, lineas.join("\n") + "\n");
  console.log(`\n== Para arreglar: ${lineas.length} cambios`);
}
