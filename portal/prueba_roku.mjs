// Las teles Roku solo reciben las listas marcadas «En Roku»; la fuente solo con el switch prendido.
// Contra el portal local (npx wrangler dev) y un servidor de listas en el puerto 8790 que tenga a.m3u y b.m3u:  node prueba_roku.mjs
const BASE = "http://localhost:8787";
let cookie = ""; let fallas = 0;
const ok = (c, t) => { console.log(`${c ? "OK " : "MAL"} ${t}`); if (!c) fallas++; };
async function req(path, method = "GET", body, headers = {}) {
  const res = await fetch(BASE + path, { method, headers: { "content-type": "application/json", "x-fitotv": "1", cookie, ...headers }, body: body ? JSON.stringify(body) : undefined });
  const sc = res.headers.get("set-cookie"); if (sc) cookie = sc.split(";")[0];
  let data = null; try { data = await res.json(); } catch {}
  return { status: res.status, data };
}
let r = await req("/admin/api/entrar", "POST", { clave: "prueba-local-123" });
ok(r.status === 200, "portal: entra");
r = await req("/admin/api/listas", "POST", { nombre: "TV abierta", url: "http://localhost:8790/a.m3u", roku: true });
const abierta = r.data.id; ok(r.status === 200, "lista «TV abierta» marcada En Roku");
r = await req("/admin/api/listas", "POST", { nombre: "Otra lista", url: "http://localhost:8790/b.m3u" });
const otra = r.data.id; ok(r.status === 200, "lista «Otra lista» sin marcar");
r = await req("/admin/api/inicio");
const l1 = r.data.listas.find((l) => l.id === abierta), l2 = r.data.listas.find((l) => l.id === otra);
ok(l1?.roku === 1 && l2?.roku === 0, "el portal guarda la marca (1 y 0)");
r = await req("/admin/api/usuarios", "POST", { nombre: "Prueba Roku", telefono: "", acceso: "1m", clave: "mora-tigre-421", listas: "todas" });
const usuario = r.data.usuario; ok(r.status === 200, `usuario ${usuario}`);
// una tele Roku y una onn
r = await req("/api/entrar", "POST", { usuario, clave: "mora-tigre-421", tele: { nombre: "Sala", modelo: "Roku Express 3930X" } });
ok(r.status === 200, "el Roku entra con usuario y contraseña");
const tokRoku = r.data.token;
ok(r.data.cuenta.listas.length === 1 && r.data.cuenta.listas[0].id === abierta, "al entrar, el Roku solo recibe «TV abierta»");
ok(r.data.cuenta.catalogo === null, "al Roku no le llega el catálogo del portal");
r = await req("/api/entrar", "POST", { usuario, clave: "mora-tigre-421", tele: { nombre: "Cuarto", modelo: "onn 4K Pro" } });
const tokOnn = r.data.token;
ok(r.data.cuenta.listas.length === 2, "la onn recibe las dos listas");
r = await req("/api/cuenta", "GET", null, { authorization: `Bearer ${tokRoku}` });
ok(r.status === 200 && r.data.listas.map((l) => l.id).join() === abierta, "/api/cuenta del Roku: solo «TV abierta»");
r = await req("/api/cuenta", "GET", null, { authorization: `Bearer ${tokOnn}` });
ok(r.data.listas.length === 2 && r.data.catalogo, "/api/cuenta de la onn: las dos listas y el catálogo");
r = await req("/api/catalogo", "GET", null, { authorization: `Bearer ${tokRoku}` });
ok(r.data.peliculas.length === 0 && r.data.series.length === 0, "/api/catalogo del Roku: vacío");
// la marca se quita y se pone desde Editar
await req(`/admin/api/listas/${otra}`, "PATCH", { roku: true });
r = await req("/api/cuenta", "GET", null, { authorization: `Bearer ${tokRoku}` });
ok(r.data.listas.length === 2, "al marcar «Otra lista», el Roku ya la recibe");
await req(`/admin/api/listas/${otra}`, "PATCH", { nombre: "Otra lista" });
r = await req("/api/cuenta", "GET", null, { authorization: `Bearer ${tokRoku}` });
ok(r.data.listas.length === 2, "editar el nombre no le quita la marca");
await req(`/admin/api/listas/${otra}`, "PATCH", { roku: false });
r = await req("/api/cuenta", "GET", null, { authorization: `Bearer ${tokRoku}` });
ok(r.data.listas.length === 1, "al desmarcarla, el Roku deja de recibirla");
// el switch
r = await req("/admin/api/fuentes");
ok(r.data.roku === false, "el switch «Fuentes autenticadas en Roku» empieza apagado");
r = await req("/admin/api/fuentes/ajustes", "POST", { roku: true });
ok(r.data.roku === true, "se prende");
r = await req("/admin/api/fuentes/ajustes", "POST", { roku: false });
ok(r.data.roku === false, "se apaga");
r = await req("/api/reproduccion", "POST", { accion: "iniciar", contenido: "x" }, { authorization: `Bearer ${tokRoku}` });
ok(r.status === 403, "con el switch apagado, el Roku no puede iniciar reproducciones de la fuente");
// el switch «Listas M3U en Roku»: prendido, todas las listas M3U; apagado, solo las marcadas
r = await req("/admin/api/fuentes");
ok(r.data.listasRoku === false, "el switch «Listas M3U en Roku» empieza apagado");
r = await req("/admin/api/fuentes/ajustes", "POST", { listasRoku: true });
ok(r.data.listasRoku === true && r.data.roku === false, "se prende (y no mueve el de fuentes)");
r = await req("/api/cuenta", "GET", null, { authorization: `Bearer ${tokRoku}` });
ok(r.data.listas.length === 2 && r.data.catalogo === null, "prendido: el Roku recibe las dos listas (sin catálogo)");
// lo que cada usuario tiene asignado se respeta igual
r = await req("/admin/api/usuarios", "POST", { nombre: "Solo otra", telefono: "", acceso: "1m", clave: "pino-rojo-532", listas: [otra] });
const usuario2 = r.data.usuario;
r = await req("/api/entrar", "POST", { usuario: usuario2, clave: "pino-rojo-532", tele: { nombre: "Sala", modelo: "Roku Ultra 4800X" } });
const tokRoku2 = r.data.token;
ok(r.data.cuenta.listas.map((l) => l.id).join() === otra, "prendido: un usuario con solo «Otra lista» recibe solo esa en su Roku");
r = await req("/admin/api/fuentes/ajustes", "POST", { listasRoku: false });
ok(r.data.listasRoku === false, "se apaga");
r = await req("/api/cuenta", "GET", null, { authorization: `Bearer ${tokRoku}` });
ok(r.data.listas.length === 1 && r.data.listas[0].id === abierta, "apagado: el Roku vuelve a recibir solo «TV abierta»");
r = await req("/api/cuenta", "GET", null, { authorization: `Bearer ${tokRoku2}` });
ok(r.data.listas.length === 0, "apagado: el usuario con solo «Otra lista» (sin marcar) no recibe nada en el Roku");
r = await req("/api/cuenta", "GET", null, { authorization: `Bearer ${tokOnn}` });
ok(r.data.listas.length === 2, "la onn sigue con las dos listas");
// limpieza
await req(`/admin/api/listas/${abierta}`, "DELETE"); await req(`/admin/api/listas/${otra}`, "DELETE");
console.log(fallas ? `${fallas} MAL` : "todo bien");
process.exit(fallas ? 1 : 0);
