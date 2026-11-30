// Datos de prueba para el recorrido en el emulador: node semilla.mjs <base> <link de la lista>
// Imprime JSON con el usuario y su contraseña.
const BASE = process.argv[2] || "http://localhost:8787";
const LISTA = process.argv[3];
let cookie = "";
async function req(path, method = "GET", body, headers = {}) {
  const res = await fetch(BASE + path, { method, headers: { "content-type": "application/json", "x-fitotv": "1", cookie, ...headers }, body: body ? JSON.stringify(body) : undefined });
  const sc = res.headers.get("set-cookie");
  if (sc) cookie = sc.split(";")[0];
  const data = await res.json().catch(() => null);
  if (!res.ok) throw new Error(`${path}: ${res.status} ${JSON.stringify(data)}`);
  return data;
}
await req("/admin/api/entrar", "POST", { clave: process.env.ADMIN_CLAVE || "prueba-emulador" });
const lista = await req("/admin/api/listas", "POST", { nombre: "TV de prueba", url: LISTA });
const u = await req("/admin/api/usuarios", "POST", { nombre: "Ana Robles", telefono: "55 1234 5678", acceso: "1m", clave: "mora-tigre-421", listas: "todas" });
await req(`/admin/api/usuarios/${u.id}`, "PATCH", { teles: 4 });
// Un perfil creado "en otra tele": la del emulador debe verlo al entrar.
const t = await req("/api/entrar", "POST", { usuario: u.usuario, clave: "mora-tigre-421", tele: { nombre: "Otra tele" } });
await req("/api/perfiles/perfilana1", "PUT", { nombre: "Ana", avatar: "mama", infantil: false, creado: 1, cambiado: Date.now() }, { authorization: `Bearer ${t.token}` });
console.log(JSON.stringify({ id: u.id, usuario: u.usuario, clave: "mora-tigre-421", lista: lista.id, cookie }));
