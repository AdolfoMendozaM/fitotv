// «Dónde se ve» de las películas: cada tele recibe solo las prendidas para su plataforma (Android TV o Roku).
// Contra el portal local (npx wrangler dev):  node prueba_plataformas.mjs
const BASE = "http://localhost:8787";
let cookie = ""; let fallas = 0;
const ok = (c, t) => { console.log(`${c ? "OK " : "MAL"} ${t}`); if (!c) fallas++; };
async function req(path, method = "GET", body, headers = {}) {
  const res = await fetch(BASE + path, { method, headers: { "content-type": "application/json", "x-fitotv": "1", cookie, ...headers }, body: body ? JSON.stringify(body) : undefined });
  const sc = res.headers.get("set-cookie"); if (sc) cookie = sc.split(";")[0];
  const texto = await res.text();
  let data = null; try { data = JSON.parse(texto); } catch {}
  return { status: res.status, data, texto };
}
const titulos = (r) => (r.data?.peliculas || []).map((p) => p.titulo).sort().join(", ");

let r = await req("/admin/api/entrar", "POST", { clave: "prueba-local-123" });
ok(r.status === 200, "portal: entra");
r = await req("/admin/api/usuarios", "POST", { nombre: "Prueba Plataformas", telefono: "", acceso: "1m", clave: "lima-nube-734", listas: "todas" });
const usuario = r.data?.usuario; ok(r.status === 200, `usuario ${usuario}`);
// Las cuentas nuevas empiezan sin «Películas del portal»: aquí se prende para probar dónde se ve cada una.
ok((await req(`/admin/api/usuarios/${r.data.id}/peliculas`, "POST", { on: true })).status === 200, "prende «Películas del portal»");
r = await req("/api/entrar", "POST", { usuario, clave: "lima-nube-734", tele: { nombre: "Sala", modelo: "Roku Express 3930X" } });
const tokRoku = r.data?.token;
ok(r.status === 200 && r.data.cuenta.catalogo === null, "sin películas para Roku, al Roku no le llega el catálogo");
r = await req("/api/entrar", "POST", { usuario, clave: "lima-nube-734", tele: { nombre: "Cuarto", modelo: "onn 4K Pro" } });
const tokOnn = r.data?.token;
ok(r.status === 200 && r.data.cuenta.catalogo && !r.data.cuenta.catalogo.soloPeliculas, "a la onn sí le llega (sin «soloPeliculas»)");

const video = "https://videos.ejemplo.mx/a.mp4";
r = await req("/admin/api/peliculas", "POST", { titulo: "Solo Android", video });
const pA = r.data?.id; ok(r.status === 200, "película sin decir dónde se ve");
r = await req("/admin/api/peliculas", "POST", { titulo: "Solo Roku", video, plataformas: ["roku"] });
const pR = r.data?.id; ok(r.status === 200, "película solo en Roku");
r = await req("/admin/api/peliculas", "POST", { titulo: "En las dos", video, plataformas: ["roku", "android", "inventada"] });
ok(r.status === 200, "película en las dos (lo que no existe se ignora)");
r = await req("/admin/api/peliculas", "POST", { titulo: "Rara", video, plataformas: "roku" });
ok(r.status === 400, "plataformas que no es lista: error");

r = await req("/admin/api/peliculas");
const pl = Object.fromEntries(r.data.peliculas.map((p) => [p.titulo, (p.plataformas || []).join("+")]));
ok(pl["Solo Android"] === "android" && pl["Solo Roku"] === "roku" && pl["En las dos"] === "android+roku", `el portal guarda dónde se ve (${JSON.stringify(pl)})`);

r = await req("/api/cuenta", "GET", null, { authorization: `Bearer ${tokRoku}` });
ok(r.data.catalogo?.soloPeliculas === true && r.data.catalogo.version, "con películas para Roku, al Roku le llega el catálogo (solo películas)");
r = await req("/api/catalogo", "GET", null, { authorization: `Bearer ${tokRoku}` });
ok(titulos(r) === "En las dos, Solo Roku" && r.data.series.length === 0, `catálogo del Roku: ${titulos(r)}`);
r = await req("/api/catalogo", "GET", null, { authorization: `Bearer ${tokOnn}` });
ok(titulos(r) === "En las dos, Solo Android", `catálogo de la onn: ${titulos(r)}`);

// se apaga Roku en «Solo Roku» y se prende en «Solo Android»
r = await req(`/admin/api/peliculas/${pR}`, "PATCH", { plataformas: [] });
ok(r.status === 200, "«Solo Roku» en ninguna");
r = await req(`/admin/api/peliculas/${pA}`, "PATCH", { titulo: "Solo Android" });
r = await req("/admin/api/peliculas");
ok(r.data.peliculas.find((p) => p.id === pA).plataformas.join() === "android", "cambiar otra cosa no mueve dónde se ve");
r = await req("/api/catalogo", "GET", null, { authorization: `Bearer ${tokRoku}` });
ok(titulos(r) === "En las dos", `catálogo del Roku: ${titulos(r)}`);
r = await req("/api/catalogo", "GET", null, { authorization: `Bearer ${tokOnn}` });
ok(titulos(r) === "En las dos, Solo Android", `catálogo de la onn: ${titulos(r)}`);

r = await req("/admin/api/peliculas/exportar");
ok(/se_ve_en/.test(r.texto) && /Android TV, Roku/.test(r.texto), "el .csv dice dónde se ve");

console.log(fallas ? `\n${fallas} MAL` : "\nTodo bien");
process.exit(fallas ? 1 : 0);
