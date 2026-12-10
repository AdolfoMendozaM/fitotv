// Fuentes autenticadas (fase 3), contra el portal local (npx wrangler dev) y el servidor falso de
// .github/scripts/xtream_falso.py en el puerto 8766:  node prueba_fuentes.mjs [base] [servidor falso]
import { execFileSync } from "node:child_process";

const BASE = process.argv[2] || "http://localhost:8787";
const FALSO = process.argv[3] || "http://localhost:8766";
const CLAVE_X = "clave-de-reproduccion-7Q"; // la contraseña de reproducción de prueba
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
/** Una consulta directa a la base local (para revisar lo que queda guardado). */
const sql = (q) => JSON.parse(execFileSync("./node_modules/.bin/wrangler", ["d1", "execute", "fitotv", "--local", "--json", "--command", q], { encoding: "utf8", stdio: ["ignore", "pipe", "ignore"] }))[0].results;

let r = await req("/admin/api/fuentes");
ok(r.status === 401, "sin entrar al portal no se ven las fuentes");
await req("/admin/api/entrar", "POST", { clave: "prueba-local-123" });

r = await req("/admin/api/fuentes");
ok(r.status === 200 && Array.isArray(r.data.fuentes) && r.data.activas === false && r.data.menu === true && r.data.llave === true,
  "al empezar: interruptor general apagado y Canales, Películas y Series en el menú");
r = await req("/admin/api/inicio");
ok(r.data.menu === true && r.data.fuentes === false, "el inicio del portal sabe cómo están los dos interruptores");

// ---------------------------------------------------------------- fuentes
for (const [s, por] of [["ftp://servidor.test", "otro protocolo"], ["http://usuario:clave@servidor.test", "con usuario en la dirección"], ["http://servidor.test/?username=a", "con datos en la dirección"], ["", "vacío"]]) {
  r = await req("/admin/api/fuentes", "POST", { nombre: "Mala", servidor: s, autorizacion: "prueba" });
  ok(r.status === 400, `servidor no válido (${por}): no se guarda`);
}
r = await req("/admin/api/fuentes", "POST", { nombre: "Fuente sin permiso", servidor: "http://ejemplo.test", autorizacion: "inventada" });
ok(r.status === 200, "una fuente sin autorización se puede registrar");
const sinPermiso = r.data.id;
r = await req("/admin/api/fuentes", "POST", { nombre: "Servidor de prueba FitoTV", servidor: FALSO + "/", autorizacion: "prueba", nota: "Servidor de pruebas, contenido abierto", max_conexiones: 3 });
const prueba = r.data.id;
r = await req("/admin/api/fuentes");
const fp = r.data.fuentes.find((f) => f.id === prueba), fs = r.data.fuentes.find((f) => f.id === sinPermiso);
ok(fp.autorizacion === "prueba" && fp.max_conexiones === 3 && fp.servidor === FALSO && !fp.comparte, "la fuente de prueba queda autorizada, con 3 conexiones y sin la diagonal final");
ok(fs.autorizacion === "", "la autorización que no existe queda como «falta autorización»");
r = await req(`/admin/api/fuentes/${prueba}/revisar`, "POST");
ok(r.data.estado === "funciona", "revisar: el servidor contesta como fuente con usuario y contraseña");

// ---------------------------------------------------------------- dar acceso
const contenido = { fuente_id: prueba, usuario: "ana.prueba", clave: CLAVE_X, max_conexiones: 3, vence: "2026-12-31" };
r = await req("/admin/api/usuarios", "POST", { nombre: "Fuentes Ana", telefono: "55 2222 3333", acceso: "1m", listas: "todas", contenido: { ...contenido, fuente_id: sinPermiso } });
ok(r.status === 400 && /autorizaci/.test(r.data.error), "sin autorización no se puede asignar: " + r.data?.error);
r = await req("/admin/api/usuarios", "POST", { nombre: "Fuentes Ana", telefono: "55 2222 3333", acceso: "1m", listas: "todas", contenido: { ...contenido, max_conexiones: 5 } });
ok(r.status === 400 && /hasta 3/.test(r.data.error), "no más conexiones que las de la fuente: " + r.data?.error);
r = await req("/admin/api/usuarios", "POST", { nombre: "Fuentes Ana", telefono: "55 2222 3333", acceso: "1m", listas: "todas", contenido: { ...contenido, clave: "" } });
ok(r.status === 400, "un usuario nuevo necesita la contraseña de reproducción");
r = await req("/admin/api/inicio");
ok(!r.data.usuarios.some((u) => u.nombre === "Fuentes Ana"), "si los datos de la fuente están mal, no se crea el usuario a medias");

r = await req("/admin/api/usuarios", "POST", { nombre: "Fuentes Ana", telefono: "55 2222 3333", acceso: "1m", clave: "ana-clave-123", listas: "todas", contenido });
ok(r.status === 200, "usuario creado con su fuente");
const ana = r.data.id;
r = await req(`/admin/api/usuarios/${ana}`);
const c = r.data.contenido;
ok(c && c.fuente.id === prueba && c.usuario === "ana.prueba" && c.max_conexiones === 3 && c.vence_por === "a mano", "la ficha muestra la fuente, el usuario, el máximo y que el vencimiento lo escribiste tú");
ok(!JSON.stringify(r.data).includes(CLAVE_X), "la ficha nunca trae la contraseña de reproducción");
ok(r.data.avisos[0].tipo === "bienvenida" && !r.data.avisos[0].texto.includes(CLAVE_X) && !r.data.avisos[0].texto.includes("ana.prueba"),
  "la bienvenida por WhatsApp es la de siempre: sin los datos de la fuente");
const guardada = sql(`SELECT clave_cifrada FROM cuentas_externas WHERE usuario_id = '${ana}'`)[0].clave_cifrada;
ok(guardada.startsWith("v1.") && !guardada.includes(CLAVE_X), "en la base la contraseña queda cifrada");
r = await req(`/admin/api/usuarios/${ana}/contenido/ver`, "POST");
ok(r.data.clave === CLAVE_X, "«Mostrar» la enseña a pedido");
r = await req(`/admin/api/usuarios/${ana}/contenido/ver`, "POST", null, { cookie: "" });
ok(r.status === 401, "«Mostrar» sin sesión del portal: no");

// La contraseña está ligada a su fila: copiada a otra cuenta ya no se lee.
r = await req("/admin/api/usuarios", "POST", { nombre: "Fuentes Beto", acceso: "1m", clave: "beto-clave-123", listas: "todas" });
const beto = r.data.id;
r = await req(`/admin/api/usuarios/${beto}/contenido`, "PUT", { ...contenido });
ok(r.status === 400 && /ya la usa/.test(r.data.error), "la fuente no deja compartir cuentas: la misma no se le puede dar a otro: " + r.data?.error);
r = await req(`/admin/api/usuarios/${beto}/contenido`, "PUT", { ...contenido, usuario: "beto.prueba", clave: "otra-clave-beto" });
ok(r.status === 200, "Beto con su propia cuenta de reproducción");
sql(`UPDATE cuentas_externas SET clave_cifrada = '${guardada}' WHERE usuario_id = '${beto}'`);
r = await req(`/admin/api/usuarios/${beto}/contenido/ver`, "POST");
ok(r.status === 409, "una contraseña copiada de otra fila no se puede leer");
await req(`/admin/api/usuarios/${beto}/contenido`, "PUT", { ...contenido, usuario: "beto.prueba", clave: "otra-clave-beto" });

// ---------------------------------------------------------------- la tele, con el interruptor apagado
await req(`/admin/api/usuarios/${ana}`, "PATCH", { teles: 6 });
const teles = [];
for (const nombre of ["Sala", "Recámara", "Cuarto", "Cocina"]) {
  r = await req("/api/entrar", "POST", { usuario: "fuentes.ana", clave: "ana-clave-123", tele: { nombre, modelo: "Fire TV" } });
  teles.push(r.data.token);
}
ok(teles.every(Boolean) && !("fuente" in r.data.cuenta), "interruptor apagado: la tele entra como siempre y no recibe ninguna fuente");
r = await req("/api/reproduccion", "POST", { accion: "iniciar", contenido: "Canal 5" }, tele(teles[0]));
ok(r.status === 200 && r.data.max === 0, "interruptor apagado: reproducir no cuenta nada");
await req("/api/reproduccion", "POST", { accion: "terminar" }, tele(teles[0]));

// ---------------------------------------------------------------- prendido
r = await req("/admin/api/fuentes/ajustes", "POST", { activas: true });
ok(r.data.activas === true, "se prende «Mandar las fuentes a las teles»");
r = await req("/api/cuenta", "GET", null, tele(teles[0]));
const f = r.data.fuente;
ok(f && f.servidor === FALSO && f.usuario === "ana.prueba" && f.clave === CLAVE_X && f.max === 3 && f.vence > 0, "la tele de Ana recibe su fuente (servidor, usuario, contraseña, máximo y vencimiento)");
r = await req("/api/entrar", "POST", { usuario: "fuentes.beto", clave: "beto-clave-123", tele: { nombre: "Sala de Beto" } });
const tb = r.data.token;
ok(r.data.cuenta.fuente?.usuario === "beto.prueba" && r.data.cuenta.fuente.clave === "otra-clave-beto", "la tele de Beto recibe la suya, no la de Ana");
// Un Roku (la app de la tienda): la fuente solo con el switch «Fuentes autenticadas en Roku» prendido
r = await req("/api/entrar", "POST", { usuario: "fuentes.beto", clave: "beto-clave-123", tele: { nombre: "Roku de Beto", modelo: "Roku Express 3930X" } });
const tbRoku = r.data.token;
ok(r.status === 200 && !r.data.cuenta.fuente, "un Roku no recibe la fuente con el switch «Fuentes autenticadas en Roku» apagado");
r = await req("/admin/api/fuentes/ajustes", "POST", { roku: true });
r = await req("/api/cuenta", "GET", null, tele(tbRoku));
ok(r.data.fuente?.usuario === "beto.prueba", "con el switch prendido, el Roku sí la recibe");
await req("/admin/api/fuentes/ajustes", "POST", { roku: false });
r = await req("/api/cuenta", "GET", null, tele(tbRoku));
ok(!r.data.fuente, "al apagarlo, el Roku deja de recibirla");
await req("/api/salir", "POST", {}, tele(tbRoku));

// Tres a la vez; la cuarta tele no.
for (const [i, que] of [[0, "Canal 5"], [1, "Película: El viaje"], [2, "Noticias 1"]]) {
  r = await req("/api/reproduccion", "POST", { accion: "iniciar", contenido: que, perfil: "p1" }, tele(teles[i]));
  ok(r.status === 200 && r.data.usadas === i + 1 && r.data.max === 3, `reproducción ${i + 1} de 3`);
}
r = await req("/api/reproduccion", "POST", { accion: "iniciar", contenido: "Canal 2" }, tele(teles[3]));
ok(r.status === 409 && r.data.error.startsWith("Has alcanzado el máximo de reproducciones simultáneas") && r.data.viendo.length === 3,
  "la cuarta tele: el aviso del límite y en qué teles se está viendo");
ok(r.data.viendo.map((v) => v.tele).join(",") === "Sala,Recámara,Cuarto" && r.data.viendo[1].contenido === "Película: El viaje", "dice qué se ve en cada tele, sin direcciones");
ok(!JSON.stringify(r.data).includes("http"), "en el aviso no va ninguna dirección de video");
r = await req("/api/reproduccion", "POST", { accion: "iniciar", contenido: "Otro canal" }, tele(teles[0]));
ok(r.status === 200 && r.data.usadas === 3, "cambiar de canal en la misma tele no gasta otro lugar");
r = await req("/api/reproduccion", "POST", { accion: "iniciar", contenido: "Película" }, tele(tb));
ok(r.status === 200 && r.data.usadas === 1, "lo de Beto no cuenta en la cuenta de Ana");
r = await req("/api/reproduccion", "POST", { accion: "latido", contenido: "Otro canal" }, tele(teles[0]));
ok(r.status === 200 && r.data.id, "latido");

r = await req(`/admin/api/usuarios/${ana}`);
const enFicha = Object.fromEntries(r.data.contenido.reproduciendo.map((x) => [x.tele, x.contenido]));
ok(r.data.contenido.reproduciendo.length === 3 && enFicha["Recámara"] === "Película: El viaje" && enFicha.Sala === "Otro canal" && enFicha.Cuarto === "Noticias 1",
  "la ficha: «Reproduciendo ahora · 3 de 3» con qué y en qué tele");
r = await req("/admin/api/inicio");
ok(JSON.stringify(r.data.usuarios.find((u) => u.id === ana).contenido) === JSON.stringify({ usadas: 3, max: 3, vence: c.vence, estado: "sin revisar" }), "la lista de Usuarios: «3 de 3»");

r = await req("/api/reproduccion", "POST", { accion: "terminar" }, tele(teles[1]));
r = await req("/api/reproduccion", "POST", { accion: "iniciar", contenido: "Canal 2" }, tele(teles[3]));
ok(r.status === 200, "al terminar en una tele, la cuarta ya puede");

// Una tele que se apaga de golpe deja de contar a los 90 s.
const sala = sql(`SELECT r.id FROM reproducciones r JOIN teles t ON t.id = r.tele_id WHERE t.nombre = 'Sala' AND r.usuario_id = '${ana}'`)[0].id;
sql(`UPDATE reproducciones SET latido = latido - 91000 WHERE id = '${sala}'`);
r = await req("/api/reproduccion", "POST", { accion: "iniciar", contenido: "Canal 7" }, tele(teles[1]));
ok(r.status === 200, "una tele sin latido por más de 90 s ya no ocupa lugar");
r = await req("/api/reproduccion", "POST", { accion: "latido", contenido: "Otro canal" }, tele(teles[0]));
ok(r.status === 409, "y si vuelve sin lugar, le toca el aviso del límite");

// Cerrar la sesión de una tele desde el portal libera su lugar al momento.
const cuarto = (await req(`/admin/api/usuarios/${ana}`)).data.teles.find((t) => t.nombre === "Cuarto").id;
await req(`/admin/api/teles/${cuarto}`, "DELETE");
r = await req("/api/reproduccion", "POST", { accion: "iniciar", contenido: "Canal 5" }, tele(teles[0]));
ok(r.status === 200, "cerrar la sesión de una tele en el portal libera su lugar");

// ---------------------------------------------------------------- vencimiento y estado
r = await req("/admin/api/fuentes/leer", "POST", { usuario_id: ana });
ok(r.status === 200 && r.data.estado === "funciona" && r.data.vence > Date.now() + 80 * 864e5 && r.data.max === 2, "«Leer» le pregunta a la fuente el vencimiento y las conexiones");
r = await req("/admin/api/fuentes/leer", "POST", { fuente_id: prueba, usuario: "x", clave: "" });
ok(r.status === 400, "«Leer» sin contraseña: no");
r = await req("/api/fuente/estado", "POST", { estado: "Active", vence: Date.UTC(2027, 0, 15) }, tele(teles[0]));
r = await req(`/admin/api/usuarios/${ana}`);
ok(r.data.contenido.vence === Date.UTC(2027, 0, 15) && r.data.contenido.vence_por === "tele:Sala" && r.data.contenido.estado === "funciona", "la tele confirma el vencimiento y el estado");

// Cambiar los datos con la contraseña vacía deja la que estaba.
r = await req(`/admin/api/usuarios/${ana}/contenido`, "PUT", { fuente_id: prueba, usuario: "ana.prueba", clave: "", max_conexiones: 2, vence: "" });
ok(r.status === 200 && r.data.contenido.max_conexiones === 2, "cambiar el máximo a 2");
r = await req(`/admin/api/usuarios/${ana}/contenido/ver`, "POST");
ok(r.data.clave === CLAVE_X, "con la contraseña vacía se queda la que tenía");
r = await req("/admin/api/usuarios/" + ana);
ok(r.data.perfiles.length === 0 && r.data.teles.length === 3, "cambiar los datos no toca teles ni perfiles");

// La fuente baja su máximo: nadie queda con más.
await req(`/admin/api/usuarios/${beto}/contenido`, "PUT", { fuente_id: prueba, usuario: "beto.prueba", clave: "", max_conexiones: 3 });
await req(`/admin/api/fuentes/${prueba}`, "PATCH", { max_conexiones: 1 });
r = await req(`/admin/api/usuarios/${beto}`);
ok(r.data.contenido.max_conexiones === 1, "si la fuente baja a 1 conexión, sus cuentas bajan también");
await req(`/admin/api/fuentes/${prueba}`, "PATCH", { max_conexiones: 3 });
r = await req(`/admin/api/fuentes/${prueba}`, "DELETE");
ok(r.status === 409, "no se borra una fuente que tiene usuarios: " + r.data?.error);
r = await req(`/admin/api/fuentes/${sinPermiso}`, "DELETE");
ok(r.status === 200, "una sin usuarios sí");

// Una fuente apagada no llega a las teles.
await req(`/admin/api/fuentes/${prueba}`, "PATCH", { activa: false });
r = await req("/api/cuenta", "GET", null, tele(tb));
ok(!("fuente" in r.data), "fuente apagada: sus teles no la reciben");
await req(`/admin/api/fuentes/${prueba}`, "PATCH", { activa: true });

// Pausar al usuario: no recibe la fuente y no puede reproducir.
await req(`/admin/api/usuarios/${beto}/estado`, "POST", { estado: "pausado" });
r = await req("/api/cuenta", "GET", null, tele(tb));
ok(!("fuente" in r.data) && !r.data.acceso.ok, "usuario en pausa: sin fuente");
r = await req("/api/reproduccion", "POST", { accion: "iniciar" }, tele(tb));
ok(r.status === 403, "usuario en pausa: no puede empezar a reproducir");
await req(`/admin/api/usuarios/${beto}/estado`, "POST", { estado: "activo" });

// ---------------------------------------------------------------- quitar y volver atrás
r = await req(`/admin/api/usuarios/${beto}/contenido`, "DELETE");
r = await req("/api/cuenta", "GET", null, tele(tb));
ok(!("fuente" in r.data) && r.data.listas.length >= 0 && r.data.acceso.ok, "«Quitar acceso»: su tele se queda con sus listas M3U");
ok(sql(`SELECT COUNT(*) AS n FROM reproducciones WHERE usuario_id = '${beto}'`)[0].n === 0, "y sus reproducciones se borran");

r = await req("/admin/api/fuentes/ajustes", "POST", { menu: false });
ok(r.data.menu === false && (await req("/admin/api/inicio")).data.menu === false, "Canales, Películas y Series se pueden ocultar del menú");
r = await req("/admin/api/canales");
ok(r.status === 200, "ocultos del menú, siguen funcionando");
await req("/admin/api/fuentes/ajustes", "POST", { menu: true });

r = await req("/admin/api/fuentes/ajustes", "POST", { activas: false });
r = await req("/api/cuenta", "GET", null, tele(teles[0]));
ok(!("fuente" in r.data), "marcha atrás: al apagar el interruptor, ninguna tele recibe fuentes");
r = await req("/api/reproduccion", "POST", { accion: "iniciar", contenido: "Canal 9" }, tele(teles[3]));
ok(r.status === 200 && r.data.max === 0, "y ya no se cuenta nada");

r = await req(`/admin/api/usuarios/${ana}`, "DELETE", { confirmar: "fuentes.ana" });
ok(r.status === 200 && sql(`SELECT COUNT(*) AS n FROM cuentas_externas WHERE usuario_id = '${ana}'`)[0].n === 0 && sql(`SELECT COUNT(*) AS n FROM reproducciones WHERE usuario_id = '${ana}'`)[0].n === 0,
  "borrar al usuario borra su cuenta externa y sus reproducciones");
await req(`/admin/api/usuarios/${beto}`, "DELETE", { confirmar: "fuentes.beto" });
await req(`/admin/api/fuentes/${prueba}`, "DELETE");

console.log(fallas ? `\n${fallas} cosas fallaron` : "\nTodo bien");
process.exit(fallas ? 1 : 0);
