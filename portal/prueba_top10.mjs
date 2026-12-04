// Prueba del Top 10 contra el servidor local (sin TMDB_TOKEN: solo lo de la familia): node prueba_top10.mjs [base]
const BASE = process.argv[2] || "http://localhost:8787";
let cookie = "";
let fallas = 0;
const ok = (c, t) => { console.log(`${c ? "OK " : "MAL"} ${t}`); if (!c) fallas++; };
async function req(path, method = "GET", body, headers = {}) {
  const res = await fetch(BASE + path, { method, headers: { "content-type": "application/json", "x-fitotv": "1", cookie, ...headers }, body: body ? JSON.stringify(body) : undefined });
  const sc = res.headers.get("set-cookie");
  if (sc) cookie = sc.split(";")[0];
  let data = null;
  try { data = await res.json(); } catch {}
  return { status: res.status, data };
}
const tele = (t) => ({ authorization: `Bearer ${t}` });
await req("/admin/api/entrar", "POST", { clave: "prueba-local-123" });
const u1 = (await req("/admin/api/usuarios", "POST", { nombre: "Ceci Top", telefono: "", acceso: "1m", clave: "ceci-clave-123", listas: "todas" })).data;
const u2 = (await req("/admin/api/usuarios", "POST", { nombre: "Dani Top", telefono: "", acceso: "1m", clave: "dani-clave-123", listas: "todas" })).data;
const t1 = (await req("/api/entrar", "POST", { usuario: u1.usuario, clave: "ceci-clave-123", tele: { nombre: "Sala" } })).data.token;
const t2 = (await req("/api/entrar", "POST", { usuario: u2.usuario, clave: "dani-clave-123", tele: { nombre: "Cuarto" } })).data.token;
ok(t1 && t2, "dos cuentas con su tele");

let r = await req("/api/top/visto", "POST", { perfil: "p1ceci", tipo: "peli", nombre: "ES| Marea alta (2026) 4K" }, tele(t1));
ok(r.data?.ok && r.data.nuevo, "un perfil vio «Marea alta»");
r = await req("/api/top/visto", "POST", { perfil: "p1ceci", tipo: "peli", nombre: "Marea Alta", anio: "2026" }, tele(t1));
ok(r.data?.ok && !r.data.nuevo, "el mismo perfil el mismo día no cuenta dos veces (aunque venga escrita distinto)");
r = await req("/api/top/visto", "POST", { perfil: "p2dani", tipo: "peli", nombre: "Marea alta", anio: "2026", tmdb: "4242" }, tele(t2));
ok(r.data?.ok && r.data.nuevo, "otro perfil, de otra cuenta, también");
await req("/api/top/visto", "POST", { perfil: "p3dani", tipo: "peli", nombre: "Marea alta (2026)" }, tele(t2));
await req("/api/top/visto", "POST", { perfil: "p1ceci", tipo: "peli", nombre: "Tres veranos" }, tele(t1));
await req("/api/top/visto", "POST", { perfil: "p1ceci", tipo: "serie", nombre: "Ruta al sur" }, tele(t1));
await req("/api/top/visto", "POST", { perfil: "p2dani", tipo: "serie", nombre: "LAT: Ruta al Sur" }, tele(t2));
r = await req("/api/top/visto", "POST", { perfil: "p1ceci", tipo: "canal", nombre: "Warner" }, tele(t1));
ok(r.data?.ok === false, "los canales no cuentan");
r = await req("/api/top/visto", "POST", { perfil: "x", tipo: "peli", nombre: "Algo" }, tele(t1));
ok(r.data?.ok === false, "sin perfil válido, no");
r = await req("/api/top/visto", "POST", { perfil: "p1ceci", tipo: "peli", nombre: "Algo" });
ok(r.status === 401, "sin sesión de tele, no");

r = await req("/api/top10", "GET", null, tele(t1));
const p = r.data?.peliculas || [];
const s = r.data?.series || [];
ok(r.status === 200 && p.length === 1 && p[0].t === "marea alta" && p[0].anio === "2026" && p[0].perfiles === 3 && p[0].origen === "familia" && p[0].tmdb === 4242,
  `películas: «Marea alta» la vieron 3 perfiles (${JSON.stringify(p[0])})`);
ok(!p.some((x) => x.t === "tres veranos"), "«Tres veranos» (1 perfil) no entra");
ok(s.length === 1 && s[0].t === "ruta al sur" && s[0].perfiles === 2, "series: «Ruta al sur» (2 perfiles, escrita distinto)");
ok(!JSON.stringify(r.data).includes("p1ceci") && !JSON.stringify(r.data).includes("Ceci"), "no dice quién la vio");
r = await req("/admin/api/top10");
ok(r.status === 200 && r.data.peliculas[0].nombre && r.data.peliculas[0].perfiles === 3, "el portal también lo ve");
r = await req("/api/top10", "GET");
ok(r.status === 401, "sin sesión de tele, no se baja");
console.log(fallas ? `${fallas} fallas` : "todo bien");
process.exit(fallas ? 1 : 0);
