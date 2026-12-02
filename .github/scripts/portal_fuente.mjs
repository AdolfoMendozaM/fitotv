// Lo que hace Fito en el portal para la fase 4 (solo pruebas, contra el portal local):
//   node portal_fuente.mjs <base> preparar <servidor> <clave>   → fuente de prueba asignada a Ana e interruptor prendido
//   node portal_fuente.mjs <base> clave <usuarioId> <nueva>     → Fito renueva la contraseña de reproducción
//   node portal_fuente.mjs <base> ficha <usuarioId>             → cuántas reproducciones ve el portal y en qué teles
// Nunca imprime la contraseña.
import { readFileSync, writeFileSync } from "node:fs";
const [, , BASE, cmd, ...args] = process.argv;
// La sesión del portal se guarda entre llamadas: el portal limita los intentos de entrar (8 por rato).
const SESION = "/tmp/fitotv-portal-sesion";
let cookie = "";
try { cookie = readFileSync(SESION, "utf8").trim(); } catch {}
async function req(path, method = "GET", body, otraVez = true) {
  const res = await fetch(BASE + path, { method, headers: { "content-type": "application/json", "x-fitotv": "1", cookie }, body: body ? JSON.stringify(body) : undefined });
  const sc = res.headers.get("set-cookie");
  if (sc) cookie = sc.split(";")[0];
  const data = await res.json().catch(() => null);
  if (res.status === 401 && otraVez && path !== "/admin/api/entrar") {
    await req("/admin/api/entrar", "POST", { clave: process.env.ADMIN_CLAVE || "prueba-emulador" }, false);
    writeFileSync(SESION, cookie);
    return req(path, method, body, false);
  }
  if (!res.ok) throw new Error(`${path}: ${res.status} ${JSON.stringify(data)}`);
  return data;
}
const ana = async () => (await req("/admin/api/inicio")).usuarios.find((u) => u.usuario === "ana.robles");

if (cmd === "preparar") {
  const [servidor, clave] = args;
  const f = await req("/admin/api/fuentes", "POST", { nombre: "Servidor de prueba FitoTV", servidor, autorizacion: "prueba", nota: "Servidor de pruebas del emulador", max_conexiones: 3 });
  const u = await ana();
  // Esta tele, las simuladas y las de los ayudantes: que quepan todas.
  await req(`/admin/api/usuarios/${u.id}`, "PATCH", { teles: 6 });
  await req(`/admin/api/usuarios/${u.id}/contenido`, "PUT", { fuente_id: f.id, usuario: process.env.FUENTE_USUARIO || "ana.prueba", clave, max_conexiones: 3, vence: "" });
  await req("/admin/api/fuentes/ajustes", "POST", { activas: true });
  console.log(JSON.stringify({ fuente: f.id, usuario: u.id }));
} else if (cmd === "clave") {
  const [id, nueva] = args;
  const c = (await req(`/admin/api/usuarios/${id}`)).contenido;
  await req(`/admin/api/usuarios/${id}/contenido`, "PUT", { fuente_id: c.fuente.id, usuario: c.usuario, clave: nueva, max_conexiones: c.max_conexiones, vence: "" });
  console.log("contraseña de reproducción renovada en el portal");
} else if (cmd === "ficha") {
  const d = await req(`/admin/api/usuarios/${args[0]}`);
  const c = d.contenido;
  console.log(c ? `reproduciendo=${c.reproduciendo.length} de ${c.max_conexiones} [${c.reproduciendo.map((r) => `${r.tele}: ${r.contenido}`).join("; ")}] estado=${c.estado} vence_por=${c.vence_por || "-"}` : "sin fuente");
} else {
  console.error("uso: node portal_fuente.mjs <base> preparar|clave|ficha …");
  process.exit(2);
}
