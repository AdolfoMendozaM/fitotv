// "Otra tele" con la misma cuenta, para el recorrido de perfiles (solo pruebas, contra el portal local).
//   node otra_tele.mjs <base> entrar                       → imprime el token de esta otra tele
//   node otra_tele.mjs <base> datos <token> <perfil>       → imprime los datos del perfil (JSON)
//   node otra_tele.mjs <base> resumen <token> <perfil>     → recientes, favoritos y vistos, en corto
//   node otra_tele.mjs <base> avanzar <token> <perfil> <id> <ms>  → esa película va en <ms> (como si se viera ahí)
//   node otra_tele.mjs <base> favorito <token> <perfil> <id>      → agrega un favorito desde esta tele
//   node otra_tele.mjs <base> perfil <token> <perfil> <nombre> <idPelicula> <ms> → crea un perfil con algo a medias
//   node otra_tele.mjs <base> entrar-como <nombre>         → otra tele con ese nombre (imprime su token)
//   node otra_tele.mjs <base> iniciar <token> <qué ve>     → pide lugar en la fuente (imprime el código y la respuesta)
//   node otra_tele.mjs <base> latir <token> <qué ve> <s>   → latido cada 30 s durante <s> segundos
//   node otra_tele.mjs <base> terminar <token>             → suelta su lugar
//   node otra_tele.mjs <base> fuente <token>               → servidor y usuario de la fuente (sin la contraseña)
const [, , BASE, cmd, ...args] = process.argv;

async function req(path, method = "GET", body, token) {
  const headers = { "content-type": "application/json" };
  if (token) headers.authorization = `Bearer ${token}`;
  const res = await fetch(BASE + path, { method, headers, body: body ? JSON.stringify(body) : undefined });
  const data = await res.json().catch(() => null);
  if (!res.ok) throw new Error(`${path}: ${res.status} ${JSON.stringify(data)}`);
  return data;
}

async function leer(token, perfil) {
  const r = await req(`/api/perfiles/${perfil}/datos`, "GET", null, token);
  return { datos: r.datos ? JSON.parse(r.datos) : {}, cambiado: r.cambiado || 0 };
}

async function guardar(token, perfil, datos) {
  const cambiado = Date.now();
  datos.updatedAt = cambiado;
  await req(`/api/perfiles/${perfil}/datos`, "PUT", { datos: JSON.stringify(datos), cambiado }, token);
}

const now = Date.now();
/** Como req(), pero sin fallar: devuelve el código y la respuesta. */
async function intento(path, method, body, token) {
  const res = await fetch(BASE + path, { method, headers: { "content-type": "application/json", authorization: `Bearer ${token}` }, body: body ? JSON.stringify(body) : undefined });
  return { status: res.status, data: await res.json().catch(() => null) };
}

if (cmd === "entrar-como") {
  const t = await req("/api/entrar", "POST", { usuario: "ana.robles", clave: "mora-tigre-421", tele: { nombre: args[0] || "Otra tele" } });
  console.log(t.token);
} else if (cmd === "iniciar") {
  const r = await intento("/api/reproduccion", "POST", { accion: "iniciar", contenido: args[1] || "Canal" }, args[0]);
  console.log(`${r.status} ${JSON.stringify(r.data)}`);
} else if (cmd === "latir") {
  const fin = Date.now() + Number(args[2] || 60) * 1000;
  while (Date.now() < fin) {
    await new Promise((ok) => setTimeout(ok, 30_000));
    await intento("/api/reproduccion", "POST", { accion: "latido", contenido: args[1] || "Canal" }, args[0]);
  }
} else if (cmd === "terminar") {
  const r = await intento("/api/reproduccion", "POST", { accion: "terminar" }, args[0]);
  console.log(`${r.status}`);
} else if (cmd === "fuente") {
  const f = (await req("/api/cuenta", "GET", null, args[0])).fuente;
  console.log(f ? `${f.servidor} ${f.usuario} lista=a${f.id}` : "sin fuente");
} else if (cmd === "entrar") {
  const t = await req("/api/entrar", "POST", { usuario: "ana.robles", clave: "mora-tigre-421", tele: { nombre: "Tele de la sala" } });
  console.log(t.token);
} else if (cmd === "datos") {
  console.log(JSON.stringify((await leer(args[0], args[1])).datos));
} else if (cmd === "resumen") {
  const { datos, cambiado } = await leer(args[0], args[1]);
  const rec = (datos.recents || []).map((r) => `${r.channelId}:${r.kind || "LIVE"}:${Math.round((r.positionMs || 0) / 1000)}s`);
  console.log(`recientes=[${rec.join(", ")}] favoritos=[${(datos.favorites || []).join(", ")}] vistos=[${Object.keys(datos.vistos || {}).join(", ")}] idioma=${JSON.stringify(datos.prefs || null)} cambiado=${cambiado}`);
} else if (cmd === "avanzar") {
  const [token, perfil, id, ms] = args;
  const { datos } = await leer(token, perfil);
  const r = (datos.recents || []).find((x) => x.channelId === id);
  if (!r) throw new Error(`no está ${id} en los recientes`);
  r.positionMs = Number(ms);
  r.at = now;
  datos.recents = [r, ...datos.recents.filter((x) => x !== r)];
  await guardar(token, perfil, datos);
  console.log(`${id} va en ${Math.round(Number(ms) / 1000)} s en la otra tele`);
} else if (cmd === "favorito") {
  const [token, perfil, id] = args;
  const { datos } = await leer(token, perfil);
  datos.favorites = [id, ...(datos.favorites || []).filter((x) => x !== id)];
  datos.favAt = { ...(datos.favAt || {}), [id]: now };
  await guardar(token, perfil, datos);
  console.log(`favorito ${id} agregado en la otra tele`);
} else if (cmd === "perfil") {
  const [token, perfil, nombre, peli, ms] = args;
  await req(`/api/perfiles/${perfil}`, "PUT", { nombre, avatar: "papa", infantil: false, creado: now, cambiado: now }, token);
  // En la tele, las listas de la cuenta llevan una «s» antes de su id del portal; la fuente, una «a».
  const c = await req("/api/cuenta", "GET", null, token);
  const lista = c.fuente ? "a" + c.fuente.id : "s" + (c.listas?.[0]?.id || "");
  const datos = {
    recents: [{ channelId: peli, listId: lista, kind: "MOVIE", at: now, positionMs: Number(ms), durationMs: 300000 }],
    favorites: ["xl7"],
    favAt: { xl7: now },
  };
  await guardar(token, perfil, datos);
  console.log(`perfil ${nombre} creado en la otra tele (lista ${lista})`);
} else {
  console.error("uso: node otra_tele.mjs <base> entrar|datos|resumen|avanzar|favorito|perfil …");
  process.exit(2);
}
