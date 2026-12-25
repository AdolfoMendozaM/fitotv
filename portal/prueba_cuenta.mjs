// Mi cuenta (/cuenta), contra el portal local y el Meta falso de prueba_whatsapp.mjs (no sale nada a internet).
// 1) node prueba_whatsapp.mjs --meta
// 2) npx wrangler dev --var WA_TOKEN:prueba --var WA_PHONE_ID:111 --var WA_CUENTA:222 \
//      --var WA_SECRETO:secreto-de-prueba --var WA_VERIFICAR:verifica-prueba --var WA_API:http://localhost:8792
// 3) node prueba_cuenta.mjs            (con la base local recién creada: npx wrangler d1 migrations apply fitotv --local)
import crypto from "node:crypto";

const BASE = process.argv[2] || "http://localhost:8787";
const META = 8792;
let fallas = 0;
const ok = (cond, txt) => { console.log(`${cond ? "OK " : "MAL"} ${txt}`); if (!cond) fallas++; };

// Cada quien con sus galletas: tú (portal), Ana en su celular (Mi cuenta) y otra persona.
const jarra = () => ({ cookie: "" });
const fito = jarra(), ana = jarra(), luis = jarra(), extrano = jarra();
async function req(j, path, method = "GET", body, headers = {}) {
  const res = await fetch(BASE + path, { method, headers: { "content-type": "application/json", "x-fitotv": "1", cookie: j?.cookie || "", ...headers }, body: body ? JSON.stringify(body) : undefined });
  const sc = res.headers.get("set-cookie");
  if (sc && j) j.cookie = sc.split(";")[0];
  let data = null;
  try { data = await res.json(); } catch {}
  return { status: res.status, data, setCookie: sc };
}
const tele = (token) => ({ authorization: `Bearer ${token}` });
const mandados = async () => (await fetch(`http://localhost:${META}/__mandados`)).json();
const plantillas = (b) => fetch(`http://localhost:${META}/__plantillas`, { method: "POST", body: JSON.stringify(b) });
const espera = (ms) => new Promise((r) => setTimeout(r, ms));
async function meta(cuerpo) {
  const raw = JSON.stringify({ object: "whatsapp_business_account", entry: [{ id: "222", changes: [{ field: "messages", value: { messaging_product: "whatsapp", metadata: { phone_number_id: "111" }, ...cuerpo } }] }] });
  const sig = "sha256=" + crypto.createHmac("sha256", "secreto-de-prueba").update(raw).digest("hex");
  return (await fetch(BASE + "/whatsapp", { method: "POST", headers: { "content-type": "application/json", "x-hub-signature-256": sig }, body: raw })).status;
}
let sec = 0;
const msg = (de, texto, ctx) => ({
  contacts: [{ wa_id: de, profile: { name: "" } }],
  messages: [{ from: de, id: `wamid.cuenta${Date.now()}${++sec}`, timestamp: String(Math.floor(Date.now() / 1000)), type: "text", text: { body: texto }, ...(ctx ? { context: { id: ctx } } : {}) }],
});

// ---- preparar: tu portal, tu WhatsApp y dos usuarios
let r = await req(fito, "/admin/api/entrar", "POST", { clave: "prueba-local-123" });
ok(r.status === 200, "portal: entras");
await req(fito, "/admin/api/whatsapp", "PATCH", { fito: "55 9999 0000" });
const sufijo = Date.now().toString(36).slice(-4);
r = await req(fito, "/admin/api/usuarios", "POST", { nombre: `Ana ${sufijo}`, telefono: "55 1234 5678", acceso: "1m", clave: "mora-tigre-421", listas: "todas" });
const anaId = r.data.id, anaUsuario = r.data.usuario;
r = await req(fito, "/admin/api/usuarios", "POST", { nombre: `Luis ${sufijo}`, telefono: "", acceso: "1m", clave: "luis-clave-99", listas: "todas" });
const luisUsuario = r.data.usuario;
ok(!!anaId && !!luisUsuario, `usuarios de prueba: ${anaUsuario} y ${luisUsuario}`);

// ---- la página y la sesión
let h = await fetch(BASE + "/cuenta");
let pagina = await h.text();
ok(h.status === 200 && pagina.includes("Mi cuenta") && h.headers.get("x-frame-options") === "DENY", "/cuenta: la página, sin dejarse meter en otra");
h = await fetch(BASE + "/cuenta/avatar/ajolote.webp");
ok(h.status === 200 && h.headers.get("content-type") === "image/webp" && (await h.arrayBuffer()).byteLength > 1000, "avatares de la app servidos por el portal");
ok((await fetch(BASE + "/cuenta/avatar/nada.webp")).status === 404, "avatar que no existe: 404");
r = await req(ana, "/cuenta/api/yo");
ok(r.status === 401, "sin sesión: no");
r = await req(ana, "/cuenta/api/entrar", "POST", { usuario: anaUsuario, clave: "mala" });
ok(r.status === 401 && !ana.cookie, "contraseña mala: no entra");
r = await req(ana, "/cuenta/api/entrar", "POST", { usuario: anaUsuario.toUpperCase(), clave: "mora-tigre-421" }, { "x-fitotv": "" });
ok(r.status === 403, "sin la cabecera de la página: no (contra páginas ajenas)");
r = await req(ana, "/cuenta/api/entrar", "POST", { usuario: anaUsuario.toUpperCase(), clave: "mora-tigre-421" });
ok(r.status === 200 && ana.cookie.startsWith("fitotv_cuenta=") && /Path=\/cuenta; HttpOnly; Secure; SameSite=Strict/.test(r.setCookie), "entra (galleta solo para /cuenta, HttpOnly, Secure, Strict)");
r = await req(ana, "/cuenta/api/yo");
const y = r.data;
ok(r.status === 200 && y.usuario.usuario === anaUsuario && y.usuario.whatsapp === "55 •••• 5678", "su cuenta, con el WhatsApp tapado");
ok(y.acceso.ok && y.acceso.hasta > Date.now() + 25 * 86400e3 && y.planes.length === 5 && y.planes[1].id === "3m" && y.planes[1].hasta > y.acceso.hasta, "vigencia y los 5 planes, sumados a lo que le queda");
ok(y.maxTeles === 3 && y.maxPerfiles === 4 && y.teles.length === 0 && y.perfiles.length === 0, "sus lugares y perfiles");
ok(y.fitotv === "525500001111", `el número FitoTV para escribirle (${y.fitotv})`);
ok(y.avatares.length === 13, "los 13 avatares de la app");
r = await req(extrano, "/cuenta/api/yo", "GET", null, { cookie: "fitotv_cuenta=inventada" });
ok(r.status === 401, "galleta inventada: no");

// ---- perfiles (los mismos que ve la tele)
r = await req(ana, "/cuenta/api/perfiles", "POST", { nombre: "  Ana  ", avatar: "chava" });
ok(r.status === 200 && r.data.perfiles.length === 1 && r.data.perfiles[0].nombre === "Ana", "crea su perfil");
const pAna = r.data.id;
r = await req(ana, "/cuenta/api/perfiles", "POST", { nombre: "Niños", avatar: "no-existe", infantil: true });
const pNinos = r.data.id;
ok(r.data.perfiles[1].avatar === "nina" && r.data.perfiles[1].infantil, "avatar desconocido: la niña (como la tele); infantil");
r = await req(ana, "/cuenta/api/perfiles", "POST", { nombre: "   " });
ok(r.status === 400, "sin nombre: no");
r = await req(ana, `/cuenta/api/perfiles/${pNinos}`, "PATCH", { nombre: "Peques", avatar: "ajolote" });
ok(r.data.perfiles[1].nombre === "Peques" && r.data.perfiles[1].avatar === "ajolote" && r.data.perfiles[1].infantil, "le cambia nombre y avatar (sigue infantil)");
// La tele ve lo mismo
r = await req(null, "/api/entrar", "POST", { usuario: anaUsuario, clave: "mora-tigre-421", tele: { nombre: "Tele", modelo: "Google TV" } });
const t1 = r.data.token;
ok(r.data.cuenta.perfiles.filter((p) => !p.borrado).map((p) => p.nombre).join() === "Ana,Peques", "la tele ve los perfiles que hizo en Mi cuenta");
r = await req(null, `/api/perfiles/${pNinos}`, "PUT", { nombre: "Viejo", avatar: "oso", infantil: false, creado: 1, cambiado: 1000 }, tele(t1));
r = await req(null, "/api/cuenta", "GET", null, tele(t1));
ok(r.data.perfiles.find((p) => p.id === pNinos).nombre === "Peques", "un cambio viejo de la tele no pisa lo de Mi cuenta");
r = await req(extrano, "/cuenta/api/entrar", "POST", { usuario: luisUsuario, clave: "luis-clave-99" });
r = await req(extrano, `/cuenta/api/perfiles/${pAna}`, "PATCH", { nombre: "Hack" });
ok(r.status === 404, "otra cuenta no puede tocar sus perfiles");

// ---- Mi lista y Seguir viendo
r = await req(fito, "/admin/api/peliculas", "POST", { titulo: "La Casa del Lago", anio: 2019, duracion: 112, portada: "https://img.ejemplo/p.jpg", video: "https://videos.ejemplo/casa.mp4", origen: "permiso", origen_nota: "prueba" });
const peli = r.data?.id;
ok(!!peli, "una película en el catálogo");
const ahora = Date.now();
const datos = {
  recents: [
    { channelId: "fp" + peli, listId: "fitotv-catalogo", kind: "MOVIE", at: ahora - 5000, positionMs: 1800000, durationMs: 6720000 },
    { channelId: "c1", listId: "lista1", kind: "LIVE", at: ahora - 4000 },
    { channelId: "fpterminada", listId: "fitotv-catalogo", kind: "MOVIE", at: ahora - 3000, positionMs: 6700000, durationMs: 6720000 },
  ],
  miLista: [{ channelId: "fp" + peli, listId: "fitotv-catalogo", kind: "MOVIE", at: ahora - 2000 }, { channelId: "fpnoexiste", listId: "fitotv-catalogo", kind: "MOVIE", at: ahora - 1000 }],
  favorites: ["c1"], updatedAt: ahora - 1000,
};
await req(null, `/api/perfiles/${pAna}/datos`, "PUT", { datos: JSON.stringify(datos), cambiado: ahora - 1000 }, tele(t1));
r = await req(ana, `/cuenta/api/perfiles/${pAna}/lista`);
ok(r.data.seguir.length === 1 && r.data.seguir[0].titulo === "La Casa del Lago" && r.data.seguir[0].progreso === 27 && r.data.seguir[0].quedan === "1 h 22 min", "Seguir viendo: la película a medias (sin canales en vivo ni lo terminado)");
ok(r.data.miLista.length === 1 && r.data.miLista[0].imagen === "https://img.ejemplo/p.jpg", "Mi lista: con su portada (lo que ya no está en el catálogo no sale)");
r = await req(ana, `/cuenta/api/perfiles/${pAna}/quitar`, "POST", { clave: r.data.seguir[0].clave });
ok(r.status === 200, "quita de Seguir viendo");
r = await req(null, `/api/perfiles/${pAna}/datos`, "GET", null, tele(t1));
const d2 = JSON.parse(r.data.datos);
const k = `r:fitotv-catalogo|fp${peli}`;
ok(!d2.recents.some((x) => x.channelId === "fp" + peli) && d2.quitados[k] > ahora - 5000 && d2.favorites[0] === "c1" && r.data.cambiado >= d2.updatedAt, "la tele recibe la marca de quitado (para que otra tele no lo regrese) y lo demás queda igual");
r = await req(ana, `/cuenta/api/perfiles/${pAna}/quitar`, "POST", { clave: "x:cosa" });
ok(r.status === 409, "clave rara: no");
// Lo de la Fuente Autorizada: el episodio trae el nombre de la serie; lo que mande la tele como «nombre» e «imagen», también.
const ahora2 = Date.now();
await req(null, `/api/perfiles/${pNinos}/datos`, "PUT", { datos: JSON.stringify({
  recents: [{ channelId: "xe9", listId: "fuente-1", kind: "SERIES", at: ahora2 - 1000, positionMs: 600000, durationMs: 3600000,
    snapshot: { id: "xe9", num: 0, name: "S01E02 - Episodio 2", url: "", logo: "http://proveedor.ejemplo/e.jpg", group: "La casa de papel", kind: "SERIES", seriesId: "x:7", season: 1, episode: 2 } },
    { channelId: "xm5", listId: "fuente-1", kind: "MOVIE", at: ahora2 - 900, positionMs: 600000, durationMs: 3600000 }],
  miLista: [{ channelId: "xs7", listId: "fuente-1", kind: "SERIES", at: ahora2 - 500, nombre: "La casa de papel", imagen: "https://img.ejemplo/casa.jpg" }],
  updatedAt: ahora2 }), cambiado: ahora2 }, tele(t1));
r = await req(ana, `/cuenta/api/perfiles/${pNinos}/lista`);
const ep = r.data.seguir[0];
ok(r.data.seguir.length === 1 && ep.titulo === "La casa de papel" && ep.tipo === "T1 · E2" && !ep.imagen && !ep.horizontal, "episodio de la Fuente: con el nombre de la serie, temporada y episodio (sin la imagen http que no se vería)");
ok(r.data.miLista.length === 1 && r.data.miLista[0].titulo === "La casa de papel" && r.data.miLista[0].imagen === "https://img.ejemplo/casa.jpg", "con «nombre» e «imagen» de la tele: sale en Mi lista");

// ---- teles: nombre, conectar con código, lugares y cerrar sesión
r = await req(ana, "/cuenta/api/yo");
const teleId = r.data.teles[0].id;
ok(r.data.teles.length === 1 && r.data.teles[0].modelo === "Google TV", "ve la tele donde entró");
r = await req(ana, `/cuenta/api/teles/${teleId}`, "PATCH", { nombre: "Sala" });
ok(r.data.teles[0].nombre === "Sala", "le pone nombre");
await req(null, "/api/viendo", "POST", { canal: "Noticias 24" }, tele(t1));
r = await req(ana, "/cuenta/api/yo");
ok(r.data.teles[0].viendo === "Noticias 24", "«viendo ahora»");
r = await req(null, "/api/codigo", "POST", { tele: { nombre: "Recámara", modelo: "Fire TV" } });
const cod = r.data.codigo;
r = await req(ana, "/cuenta/api/conectar", "POST", { codigo: "AAA" });
ok(r.status === 400, "código incompleto: no");
r = await req(ana, "/cuenta/api/conectar", "POST", { codigo: cod.toLowerCase() });
ok(r.status === 200 && r.data.teles.length === 2 && r.data.nueva, "conecta la tele con el código (sin mayúsculas ni guion)");
r = await req(null, `/api/codigo/${cod}`);
const t2 = r.data.token;
ok(r.data.listo && t2, "la tele recibe su sesión sola");
r = await req(ana, "/cuenta/api/conectar", "POST", { codigo: cod });
ok(r.status === 410, "el mismo código ya no sirve");
r = await req(null, "/api/codigo", "POST", { tele: { nombre: "Cocina" } });
const codCocina = r.data.codigo;
r = await req(ana, "/cuenta/api/conectar", "POST", { codigo: codCocina });
ok(r.status === 200 && r.data.teles.length === 3, "la tercera tele también (cada cuenta trae 3)");
const t3 = (await req(null, `/api/codigo/${codCocina}`)).data.token;
r = await req(null, "/api/codigo", "POST", { tele: { nombre: "Cuarto" } });
r = await req(ana, "/cuenta/api/conectar", "POST", { codigo: r.data.codigo });
ok(r.status === 409 && /3 lugares/.test(r.data.error), "sin lugar: le dice que cierre una");
await req(null, "/api/salir", "POST", null, tele(t3));
r = await req(extrano, `/cuenta/api/teles/${teleId}`, "DELETE");
ok(r.status === 404, "otra cuenta no puede cerrar sus teles");
r = await req(ana, `/cuenta/api/teles/${teleId}`, "DELETE");
ok(r.status === 200 && r.data.teles.length === 1, "cierra la sesión de la sala");
r = await req(null, "/api/cuenta", "GET", null, tele(t1));
ok(r.status === 401, "la sala ya no entra");

// ---- contraseña
r = await req(ana, "/cuenta/api/clave", "POST", { actual: "mala", nueva: "nueva-clave-1" });
ok(r.status === 200, "con la temporal no pide la de ahora (como la tele)");
r = await req(ana, "/cuenta/api/clave", "POST", { actual: "mala", nueva: "otra-clave-2" });
ok(r.status === 401, "ya con la suya: la de ahora tiene que coincidir");
r = await req(ana, "/cuenta/api/clave", "POST", { actual: "nueva-clave-1", nueva: "123" });
ok(r.status === 400, "muy corta: no");
r = await req(null, "/api/entrar", "POST", { usuario: anaUsuario, clave: "nueva-clave-1", tele: { nombre: "Otra" } });
ok(r.status === 200 || r.status === 409, "la tele ya entra con la nueva");
r = await req(ana, "/cuenta/api/yo");
ok(!r.data.usuario.cambiarClave, "ya no le pide cambiar la contraseña");

// ---- renovar: te llega a tu WhatsApp como mensaje suyo
await plantillas({ fitotv_para_fito: "APPROVED", fitotv_respuesta: "PENDING" });
await req(fito, "/admin/api/whatsapp?revisar");
const antes = (await mandados()).length;
r = await req(ana, "/cuenta/api/renovar", "POST", { plan: "2m" });
ok(r.status === 400, "plan que no existe: no");
r = await req(ana, "/cuenta/api/renovar", "POST", { plan: "3m" });
ok(r.status === 200 && r.data.renovacion.plan === "3m" && r.data.whatsapp, "pide 3 meses");
await espera(300);
let m = (await mandados()).slice(antes);
const aviso = m.find((x) => x.type === "template" && x.template.name === "fitotv_para_fito");
ok(aviso && aviso.to === "525599990000" && /Pidió renovar desde Mi cuenta: Plus de 3 meses/.test(aviso.template.components[0].parameters[1].text), "te llega a tu WhatsApp (tu ventana estaba cerrada: con el aviso «Mensaje para ti»)");
r = await req(fito, `/admin/api/mensajes/525512345678`);
ok(r.data.mensajes.some((x) => x.via === "cuenta" && x.texto.includes("3 meses")) && r.data.gratisHasta === null, "queda en «Mensajes» y no cuenta como ventana de 24 h");
// Tú lo deslizas y contestas: como Ana no ha escrito por WhatsApp, le llega como aviso (y hasta que se apruebe, te avisa que no se pudo).
await meta(msg("5215599990000", "Te paso los datos del pago", aviso?.id));
await espera(300);
m = (await mandados()).slice(antes);
ok(m.some((x) => x.type === "text" && x.to === "525599990000" && /No se pudo mandar/.test(x.text.body)) && !m.some((x) => x.type === "text" && x.to === "525512345678"), "tu respuesta no sale como texto libre (Meta la rechazaría): te avisa");
await plantillas({ fitotv_respuesta: "APPROVED" });
await req(fito, "/admin/api/whatsapp?revisar");
const idAviso = (await mandados()).find((x) => x.template?.name === "fitotv_para_fito").id;
await meta(msg("5215599990000", "Te paso los datos del pago", idAviso));
await espera(300);
m = (await mandados()).slice(antes);
ok(m.some((x) => x.type === "template" && x.template.name === "fitotv_respuesta" && x.to === "525512345678"), "ya aprobado: le llega como «Tu respuesta después de 24 h»");
r = await req(ana, "/cuenta/api/renovar", "POST", { plan: "3m" });
ok(r.status === 200 && (await mandados()).length === m.length + antes, "pedir lo mismo otra vez no te vuelve a escribir");
r = await req(ana, "/cuenta/api/yo");
ok(r.data.renovacion && r.data.renovacion.nombre === "Plus de 3 meses", "en Mi cuenta se ve lo que pidió");
await req(fito, `/admin/api/usuarios/${anaId}/acceso`, "POST", { suma: "3m" });
r = await req(ana, "/cuenta/api/yo");
ok(r.data.renovacion === null && r.data.acceso.hasta > Date.now() + 110 * 86400e3, "cuando le renuevas, ya no sale pendiente y ve su nueva fecha");
r = await req(extrano, "/cuenta/api/renovar", "POST", { plan: "1m" });
ok(r.status === 200 && r.data.whatsapp === false, "sin WhatsApp registrado: se guarda y te llega a tu compu");

// ---- olvidé mi contraseña
r = await req(null, "/cuenta/api/olvide", "POST", { usuario: "nadie.nunca" });
ok(r.status === 404, "usuario que no existe");
r = await req(null, "/cuenta/api/olvide", "POST", { usuario: luisUsuario });
ok(r.data.sinWhatsApp, "sin WhatsApp: le dice que le escriba a Fito");
// Ana no ha escrito por WhatsApp y el código de WhatsApp no está aprobado: primero que escriba.
r = await req(null, "/cuenta/api/olvide", "POST", { usuario: anaUsuario });
ok(r.data.ventana && r.data.fitotv === "525500001111", "sin código aprobado ni mensaje suyo: le pide mandar un WhatsApp primero");
await meta(msg("5215512345678", "Olvidé mi contraseña"));
await espera(300);
const antes2 = (await mandados()).length;
r = await req(null, "/cuenta/api/olvide", "POST", { usuario: anaUsuario });
ok(r.data.ok && r.data.whatsapp === "55 •••• 5678", "ya escribió: el código le llega como texto (gratis)");
m = (await mandados()).slice(antes2);
const texto = m.find((x) => x.type === "text" && x.to === "525512345678");
const codigo = texto?.text.body.match(/\*(\d{6})\*/)?.[1];
ok(!!codigo, "el código de 6 números en su WhatsApp");
r = await req(null, "/cuenta/api/olvide", "POST", { usuario: anaUsuario });
ok(r.status === 429, "otro código en menos de un minuto: no");
r = await req(null, "/cuenta/api/olvide/revisar", "POST", { usuario: anaUsuario, codigo: "000000" === codigo ? "111111" : "000000" });
ok(r.status === 401, "código equivocado: no");
r = await req(null, "/cuenta/api/olvide/revisar", "POST", { usuario: anaUsuario, codigo });
ok(r.status === 200, "código bueno");
const ana2 = jarra();
r = await req(ana2, "/cuenta/api/olvide/cambiar", "POST", { usuario: anaUsuario, codigo, nueva: "12" });
ok(r.status === 400, "nueva muy corta: no");
r = await req(ana2, "/cuenta/api/olvide/cambiar", "POST", { usuario: anaUsuario, codigo, nueva: "recuperada-7" });
ok(r.status === 200 && ana2.cookie.startsWith("fitotv_cuenta="), "cambia la contraseña y queda adentro");
r = await req(ana2, "/cuenta/api/olvide/cambiar", "POST", { usuario: anaUsuario, codigo, nueva: "otra-vez-8" });
ok(r.status === 410, "el código ya se usó");
r = await req(jarra(), "/cuenta/api/entrar", "POST", { usuario: anaUsuario, clave: "recuperada-7" });
ok(r.status === 200, "entra con la nueva");
// Con el mensaje de código de WhatsApp aprobado, sale como código (aunque no haya escrito).
r = await req(fito, "/admin/api/usuarios", "POST", { nombre: `Beto ${sufijo}`, telefono: "55 7777 1234", acceso: "1m", listas: "todas" });
const betoUsuario = r.data.usuario;
await plantillas({ fitotv_codigo: { status: "APPROVED", category: "AUTHENTICATION" } });
await req(fito, "/admin/api/whatsapp?revisar");
const antes3 = (await mandados()).length;
r = await req(null, "/cuenta/api/olvide", "POST", { usuario: betoUsuario });
m = (await mandados()).slice(antes3);
ok(r.data.ok && m.some((x) => x.type === "template" && x.template.name === "fitotv_codigo" && x.to === "525577771234" && /^\d{6}$/.test(x.template.components[0].parameters[0].text)), "con el código aprobado: sale como mensaje de código de WhatsApp");

// ---- salir
r = await req(ana, "/cuenta/api/salir", "POST");
ok(r.status === 200 && /Max-Age=0/.test(r.setCookie), "sale");
r = await req(ana, "/cuenta/api/yo");
ok(r.status === 401, "ya no entra con esa sesión");
// ---- «Demasiados intentos»: al poner contraseña nueva se quita el bloqueo (dic 2026: la nueva también salía bloqueada)
r = await req(fito, "/admin/api/usuarios", "POST", { nombre: `Papá ${sufijo}`, telefono: "55 7777 4321", acceso: "1m", clave: "sol-luna-11", listas: "todas" });
const papa = r.data.usuario, papaId = r.data.id;
for (let i = 0; i < 11; i++) r = await req(null, "/cuenta/api/entrar", "POST", { usuario: papa, clave: `mala-${i}` });
ok(r.status === 401 && /^Demasiados intentos\. Espera \d+ minutos \(hasta las \d+:\d\d\)/.test(r.data.error), `bloqueado y dice hasta qué hora: ${r.data.error}`);
const antes4 = (await mandados()).length;
r = await req(null, "/cuenta/api/olvide", "POST", { usuario: papa });
const cod4 = (await mandados()).slice(antes4).find((x) => x.type === "template" && x.to === "525577774321")?.template.components[0].parameters[0].text;
r = await req(jarra(), "/cuenta/api/olvide/cambiar", "POST", { usuario: papa, codigo: cod4, nueva: "girasol24" });
ok(r.status === 200, "restablece con su código aunque estaba bloqueado");
r = await req(null, "/api/entrar", "POST", { usuario: papa, clave: "girasol24", tele: { nombre: "Roku", modelo: "Roku" } });
ok(r.status === 200, "y la nueva entra en la tele de inmediato");
for (let i = 0; i < 11; i++) r = await req(null, "/cuenta/api/entrar", "POST", { usuario: papa, clave: `mala-${i}` });
r = await req(fito, `/admin/api/usuarios/${papaId}/clave`, "POST", {});
r = await req(jarra(), "/cuenta/api/entrar", "POST", { usuario: papa, clave: r.data.clave });
ok(r.status === 200, "si Fito la restablece desde el portal, también se quita el bloqueo");
let sinCodigo = 0;
for (let i = 0; i < 7; i++) if ((await req(null, "/cuenta/api/olvide", "POST", { usuario: luisUsuario })).data.sinWhatsApp) sinCodigo++;
ok(sinCodigo === 7, "pedir código sin que salga ninguno no cuenta como intento");

// Si le das de baja, su sesión se cierra.
await req(fito, `/admin/api/usuarios/${anaId}/estado`, "POST", { estado: "baja" });
r = await req(ana2, "/cuenta/api/yo");
ok(r.status === 401, "dado de baja: se le cierra Mi cuenta");

console.log(fallas ? `\n${fallas} fallas` : "\nTodo bien");
process.exit(fallas ? 1 : 0);
