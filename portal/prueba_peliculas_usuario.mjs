// «Películas del portal» por usuario: solo quien lo tenga prendido ve en sus teles lo que se sube al portal.
// Contra el portal local (npx wrangler dev):  node prueba_peliculas_usuario.mjs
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
const tele = (tok) => ({ authorization: `Bearer ${tok}` });
const sufijo = Date.now().toString(36).slice(-5);

let r = await req("/admin/api/entrar", "POST", { clave: "prueba-local-123" });
ok(r.status === 200, "portal: entra");
const video = "https://videos.ejemplo.mx/a.mp4";
r = await req("/admin/api/peliculas", "POST", { titulo: `Película ${sufijo}`, video, plataformas: ["android", "roku"] });
ok(r.status === 200, "sube una película para Android y Roku");

r = await req("/admin/api/usuarios", "POST", { nombre: `Pelis ${sufijo}`, telefono: "", acceso: "1m", clave: "pelis-clave-123", listas: "todas" });
const id = r.data?.id, usuario = r.data?.usuario;
ok(r.status === 200, `usuario nuevo ${usuario}`);
r = await req(`/admin/api/usuarios/${id}`);
ok(r.data?.usuario?.peliculas === false, "una cuenta nueva empieza sin «Películas del portal»");

r = await req("/api/entrar", "POST", { usuario, clave: "pelis-clave-123", tele: { nombre: "Sala", modelo: "onn 4K Pro" } });
const onn = r.data?.token;
ok(r.data?.cuenta?.catalogo?.version === -1, "apagado: a la onn le llega la versión vacía (para que borre la que tenía)");
r = await req("/api/entrar", "POST", { usuario, clave: "pelis-clave-123", tele: { nombre: "Cuarto", modelo: "Roku Express 3930X" } });
const roku = r.data?.token;
ok(r.status === 200 && r.data.cuenta.catalogo === null, "apagado: al Roku no le llega catálogo");
for (const [n, tok] of [["onn", onn], ["Roku", roku]]) {
  r = await req("/api/catalogo", "GET", null, tele(tok));
  ok(r.status === 200 && r.data.version === -1 && !r.data.peliculas.length && !r.data.series.length, `apagado: el catálogo de la ${n} va vacío`);
}

r = await req(`/admin/api/usuarios/${id}/peliculas`, "POST", { on: true });
ok(r.status === 200 && r.data.peliculas === true, "Fito lo prende");
r = await req(`/admin/api/usuarios/${id}`);
ok(r.data?.usuario?.peliculas === true, "el portal lo guarda prendido");
r = await req("/api/cuenta", "GET", null, tele(onn));
ok(r.data?.catalogo?.version > 0, "prendido: la onn recibe la versión de verdad");
r = await req("/api/catalogo", "GET", null, tele(onn));
ok((r.data?.peliculas || []).some((p) => p.titulo === `Película ${sufijo}`), "prendido: la onn ve la película");
r = await req("/api/cuenta", "GET", null, tele(roku));
ok(r.data?.catalogo?.soloPeliculas === true, "prendido: el Roku recibe su catálogo (solo películas)");
r = await req("/api/catalogo", "GET", null, tele(roku));
ok((r.data?.peliculas || []).some((p) => p.titulo === `Película ${sufijo}`), "prendido: el Roku ve la película");

r = await req(`/admin/api/usuarios/${id}/peliculas`, "POST", { on: false });
ok(r.status === 200 && r.data.peliculas === false, "Fito lo apaga otra vez");
r = await req("/api/cuenta", "GET", null, tele(onn));
ok(r.data?.catalogo?.version === -1, "apagado otra vez: la onn vuelve a la versión vacía");
r = await req("/api/catalogo", "GET", null, tele(onn));
ok(!(r.data?.peliculas || []).length, "apagado otra vez: la onn ya no la ve");

console.log(fallas ? `\n${fallas} fallas` : "\nTodo bien");
process.exit(fallas ? 1 : 0);
