// La lista «Canales» la arma el portal: si ya estaba dada de alta a mano se usa esa (y se llama «Canales»);
// si no, se crea apagada. Se prende, se manda al Roku y se elige por usuario como cualquier lista.
// Contra el portal local (npx wrangler dev) con la base nueva:  node prueba_canales_lista.mjs
const BASE = "http://localhost:8787";
let cookie = ""; let fallas = 0;
const ok = (c, t) => { console.log(`${c ? "OK " : "MAL"} ${t}`); if (!c) fallas++; };
async function req(path, method = "GET", body, headers = {}) {
  const res = await fetch(BASE + path, { method, headers: { "content-type": "application/json", "x-fitotv": "1", cookie, ...headers }, body: body ? JSON.stringify(body) : undefined });
  const sc = res.headers.get("set-cookie"); if (sc) cookie = sc.split(";")[0];
  let data = null; try { data = await res.json(); } catch {}
  return { status: res.status, data };
}
const tele = (t) => ({ authorization: `Bearer ${t}` });
let r = await req("/admin/api/entrar", "POST", { clave: "prueba-local-123" });
ok(r.status === 200, "portal: entra");
r = await req("/admin/api/listas", "POST", { nombre: "Mis canales", url: "http://localhost:8788/playlist.m3u" });
const manual = r.data.id; ok(r.status === 200, "el link de los canales ya estaba dado de alta a mano");
r = await req("/admin/api/listas", "POST", { nombre: "TV abierta", url: "http://localhost:8790/a.m3u", roku: true });
const abierta = r.data.id;
r = await req("/admin/api/inicio");
let propias = r.data.listas.filter((l) => l.propia === 1);
ok(propias.length === 1 && propias[0].id === manual && propias[0].nombre === "Canales", "se usa esa misma lista y pasa a llamarse «Canales»");
r = await req("/admin/api/inicio");
ok(r.data.listas.filter((l) => l.propia === 1).length === 1 && r.data.listas.length === 2, "no se duplica");
r = await req("/admin/api/canales");
ok(r.status === 200, "la pestaña Canales abre");
// un usuario que solo ve «Canales»
r = await req("/admin/api/usuarios", "POST", { nombre: "Solo canales", telefono: "", acceso: "1m", clave: "lima-azul-318", listas: [manual] });
const usuario = r.data.usuario;
r = await req("/api/entrar", "POST", { usuario, clave: "lima-azul-318", tele: { nombre: "Sala", modelo: "onn 4K Pro" } });
const onn = r.data.token;
ok(r.data.cuenta.listas.length === 1 && r.data.cuenta.listas[0].nombre === "Canales", "en la onn recibe solo «Canales»");
r = await req("/api/entrar", "POST", { usuario, clave: "lima-azul-318", tele: { nombre: "Cuarto", modelo: "Roku Express 3930X" } });
const roku = r.data.token;
ok(r.data.cuenta.listas.length === 0, "en el Roku, sin «Canales en Roku», no recibe nada");
await req(`/admin/api/listas/${manual}`, "PATCH", { roku: true });
r = await req("/api/cuenta", "GET", null, tele(roku));
ok(r.data.listas.length === 1 && r.data.listas[0].nombre === "Canales", "con «Canales en Roku» prendido, el Roku la recibe");
await req(`/admin/api/listas/${manual}`, "PATCH", { publicada: false });
r = await req("/api/cuenta", "GET", null, tele(onn));
ok(r.data.listas.length === 0, "con «Mandar los canales a las teles» apagado, ninguna tele la recibe");
r = await req("/api/cuenta", "GET", null, tele(roku));
ok(r.data.listas.length === 0, "tampoco el Roku");
// si no existía, se crea apagada
await req(`/admin/api/listas/${manual}`, "DELETE");
r = await req("/admin/api/inicio");
propias = r.data.listas.filter((l) => l.propia === 1);
ok(propias.length === 1 && propias[0].id !== manual && propias[0].nombre === "Canales" && propias[0].publicada === 0 && propias[0].roku === 0
  && propias[0].url === "http://localhost:8788/playlist.m3u", "sin una dada de alta, se crea «Canales» apagada, con el link de los canales");
// limpieza
await req(`/admin/api/listas/${propias[0].id}`, "DELETE"); await req(`/admin/api/listas/${abierta}`, "DELETE");
console.log(fallas ? `${fallas} MAL` : "todo bien");
process.exit(fallas ? 1 : 0);
