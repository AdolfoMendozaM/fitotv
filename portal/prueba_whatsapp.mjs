// WhatsApp con la API de Meta, contra el portal local y un Meta falso (no sale nada a internet).
// 1) node prueba_whatsapp.mjs --meta            (el Meta falso en el puerto 8792)
// 2) npx wrangler dev --test-scheduled --var WA_TOKEN:prueba --var WA_PHONE_ID:111 --var WA_CUENTA:222 \
//      --var WA_SECRETO:secreto-de-prueba --var WA_VERIFICAR:verifica-prueba --var WA_API:http://localhost:8792 --var WA_RESUMEN_HORA:0
// 3) node prueba_whatsapp.mjs
import http from "node:http";
import crypto from "node:crypto";
import { execFileSync } from "node:child_process";

const META = 8792;

if (process.argv.includes("--meta")) {
  // Meta falso: guarda lo que el portal manda y contesta como Meta.
  let n = 0;
  const mandados = [];
  const plantillas = {};
  const idiomas = {};
  const categorias = {};
  const leer = (req) => new Promise((r) => { let s = ""; req.on("data", (d) => (s += d)).on("end", () => r(s)); });
  http.createServer(async (req, res) => {
    const u = new URL(req.url, "http://x");
    const out = (code, data) => { res.writeHead(code, { "content-type": "application/json" }); res.end(JSON.stringify(data)); };
    if (u.pathname === "/__mandados") return out(200, mandados);
    if (u.pathname === "/__plantillas") { // cambiar el estado de una plantilla
      const b = JSON.parse(await leer(req));
      for (const [k, v] of Object.entries(b)) { if (typeof v === "object") { plantillas[k] = v.status; categorias[k] = v.category; } else plantillas[k] = v; }
      return out(200, plantillas);
    }
    if (req.headers.authorization !== "Bearer prueba") return out(401, { error: { message: "Llave mala" } });
    if (u.pathname === "/111/messages" && req.method === "POST") {
      const b = JSON.parse(await leer(req));
      if (b.type === "template" && plantillas[b.template.name] !== "APPROVED") return out(400, { error: { message: `Template ${b.template.name} no aprobada` } });
      if (b.type === "template" && b.template.language.code !== (idiomas[b.template.name] || "es_MX")) return out(400, { error: { message: `Template ${b.template.name} no existe en ${b.template.language.code}` } });
      const id = `wamid.${++n}`;
      mandados.push({ id, ...b });
      return out(200, { messages: [{ id }] });
    }
    if (u.pathname === "/222/message_templates" && req.method === "GET") {
      return out(200, { data: Object.entries(plantillas).map(([name, status]) => ({ name, status, language: idiomas[name] || "es_MX", category: categorias[name] || "UTILITY" })) });
    }
    if (u.pathname === "/222/message_templates" && req.method === "POST") {
      const b = JSON.parse(await leer(req));
      // Como pasa en Meta con algunos idiomas: no hay mensajes de código en español de México.
      if (b.category === "AUTHENTICATION" && b.language === "es_MX") return out(400, { error: { message: "Language not supported for authentication templates" } });
      mandados.push({ id: "plantilla", ...b });
      plantillas[b.name] = "PENDING";
      idiomas[b.name] = b.language;
      return out(200, { id: "t" + n, status: "PENDING" });
    }
    if (u.pathname === "/111" && req.method === "GET") return out(200, { display_phone_number: "+52 1 55 0000 1111" });
    out(404, { error: { message: "No existe" } });
  }).listen(META, () => console.log("Meta falso en", META));
} else {
  const BASE = "http://localhost:8787";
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
  const mandados = async () => (await fetch(`http://localhost:${META}/__mandados`)).json();
  const tareas = () => fetch(BASE + "/__scheduled?cron=*/15+*+*+*+*");
  const espera = (ms) => new Promise((r) => setTimeout(r, ms));
  const sql = (q) => JSON.parse(execFileSync("./node_modules/.bin/wrangler", ["d1", "execute", "fitotv", "--local", ...(process.env.PERSIST ? ["--persist-to", process.env.PERSIST] : []), "--json", "--command", q], { encoding: "utf8", stdio: ["ignore", "pipe", "ignore"] }))[0].results;
  // Lo que Meta le avisaría al portal, firmado como Meta.
  async function meta(cuerpo, { firma = true, mala = false } = {}) {
    const raw = JSON.stringify({ object: "whatsapp_business_account", entry: [{ id: "222", changes: [{ field: "messages", value: { messaging_product: "whatsapp", metadata: { phone_number_id: "111" }, ...cuerpo } }] }] });
    const sig = "sha256=" + crypto.createHmac("sha256", mala ? "otra" : "secreto-de-prueba").update(raw).digest("hex");
    const res = await fetch(BASE + "/whatsapp", { method: "POST", headers: { "content-type": "application/json", ...(firma ? { "x-hub-signature-256": sig } : {}) }, body: raw });
    return res.status;
  }
  let sec = 0;
  const msg = (de, texto, ctx, nombre = "") => ({
    contacts: [{ wa_id: de, profile: { name: nombre } }],
    messages: [{ from: de, id: `wamid.entra${++sec}`, timestamp: String(Math.floor(Date.now() / 1000)), type: "text", text: { body: texto }, ...(ctx ? { context: { id: ctx } } : {}) }],
  });

  await req("/admin/api/entrar", "POST", { clave: "prueba-local-123" });
  let r = await req("/admin/api/whatsapp");
  ok(r.data.conectada && r.data.cuenta && r.data.secreto && r.data.numero === "+52 1 55 0000 1111", "conexión: llave, cuenta, clave secreta y número de Meta");
  ok(r.data.plantillas.length === 14 && r.data.plantillas.every((p) => p.estado === ""), "14 textos, ninguno mandado a revisión");
  ok(r.data.webhook.url.endsWith("/whatsapp") && r.data.webhook.token === "verifica-prueba", "datos para el webhook de Meta");

  // Webhook: verificación
  let v = await fetch(BASE + "/whatsapp?hub.mode=subscribe&hub.verify_token=verifica-prueba&hub.challenge=12345");
  ok(v.status === 200 && (await v.text()) === "12345", "Meta verifica el webhook con el token");
  v = await fetch(BASE + "/whatsapp?hub.mode=subscribe&hub.verify_token=otro&hub.challenge=12345");
  ok(v.status === 403, "token equivocado: no");

  // Plantillas a revisión
  r = await req("/admin/api/whatsapp/plantillas", "POST");
  let m = await mandados();
  const creadas = m.filter((x) => x.id === "plantilla");
  ok(r.data.ok && creadas.length === 14, "manda los 14 textos a revisión");
  const bienv = creadas.find((x) => x.name === "fitotv_bienvenida_codigo");
  ok(bienv.category === "UTILITY" && bienv.language === "es_MX" && bienv.components[0].text.includes("{{3}}") && !/contraseña \{\{/.test(bienv.components[0].text) && bienv.components[0].example.body_text[0].length === 3, "bienvenida sin contraseña, con huecos {{1}}… y ejemplo");
  const cod = creadas.find((x) => x.name === "fitotv_codigo");
  ok(cod.category === "AUTHENTICATION" && cod.components[0].add_security_recommendation && cod.components[1].buttons[0].otp_type === "COPY_CODE", "el código va como mensaje de código de WhatsApp, con botón de copiar");
  ok(cod.language === "es", "sin mensajes de código en español de México: lo manda en español");
  ok(!/contraseña|código|clave/i.test(creadas.find((x) => x.name === "fitotv_bienvenida_simple").components[0].text), "la de respaldo no menciona contraseñas");
  ok(!creadas.some((x) => x.name === "fitotv_bienvenida"), "la bienvenida con contraseña ya no se manda a revisión");
  const fin = creadas.find((x) => x.name === "fitotv_fin_prueba_2");
  ok(fin && fin.components[0].text.endsWith("ya no está activo.") && !creadas.some((x) => x.name === "fitotv_fin_prueba"), "fin de la prueba: texto nuevo, sin «si te gustó, avísale»");
  ok(creadas.filter((x) => x.category === "UTILITY").every((x) => !/^\{\{|\}\}\.?$/.test(x.components[0].text)), "ningún texto empieza ni termina con un hueco");
  r = await req("/admin/api/whatsapp/plantillas", "POST");
  ok((await mandados()).filter((x) => x.id === "plantilla").length === 14, "no vuelve a mandar los que ya están");

  // Tu WhatsApp
  r = await req("/admin/api/whatsapp", "PATCH", { fito: "123" });
  ok(r.status === 400, "tu WhatsApp: número incompleto no");
  r = await req("/admin/api/whatsapp", "PATCH", { fito: "55 9999 0000" });
  ok(r.data.fito === "55 9999 0000", "guarda tu WhatsApp");

  // Un usuario: su bienvenida espera a que WhatsApp apruebe
  r = await req("/admin/api/usuarios", "POST", { nombre: "Ana Robles", telefono: "55 1234 5678", acceso: "1m", listas: "todas" });
  const claveAna = r.data.clave;
  ok(/^\d{6}$/.test(claveAna), "contraseña temporal de 6 números");
  const ana = r.data.id;
  await tareas(); await espera(1500);
  ok(!(await mandados()).some((x) => x.type === "template"), "sin aprobar: no sale ningún aviso");
  await fetch(`http://localhost:${META}/__plantillas`, { method: "POST", body: JSON.stringify(Object.fromEntries(creadas.map((c) => [c.name, "APPROVED"]))) });
  await req("/admin/api/whatsapp?revisar=1");
  await tareas(); await espera(1500);
  m = await mandados();
  let b = m.find((x) => x.template?.name === "fitotv_bienvenida_codigo");
  ok(b && b.to === "525512345678" && /^Ana\|ana\.robles\|Tu acceso es hasta el/.test(b.template.components[0].parameters.map((p) => p.text).join("|")), "aprobada: la bienvenida sale sola, sin contraseña");
  let c = m.find((x) => x.template?.name === "fitotv_codigo");
  ok(c && c.to === "525512345678" && c.template.language.code === "es" && c.template.components[0].parameters[0].text === claveAna && c.template.components[1].parameters[0].text === claveAna && m.indexOf(c) > m.indexOf(b), "y enseguida su código, con el botón de copiarlo");
  r = await req(`/admin/api/usuarios/${ana}`);
  ok(r.data.avisos[0].estado === "enviado" && !r.data.avisos[0].texto.includes(claveAna), "queda como enviada y ya no se guarda la contraseña");
  ok(r.data.contrasena.estado === "enviada" && r.data.contrasena.por === "fitotv", "Contraseña: se la mandó FitoTV");

  // Una contraseña que no cabe en el código (con guiones): «responde para recibirla»
  r = await req("/admin/api/usuarios", "POST", { nombre: "Luis Pérez", telefono: "55 2222 3333", acceso: "3m", clave: "luna-mango-482", listas: "todas" });
  const luis = r.data.id;
  await tareas(); await espera(1500);
  m = await mandados();
  ok(m.some((x) => x.template?.name === "fitotv_bienvenida_simple" && x.to === "525522223333") && !m.some((x) => x.template?.name === "fitotv_codigo" && x.to === "525522223333"), "con otra contraseña: va la de «responde para recibirla»");
  r = await req(`/admin/api/usuarios/${luis}`);
  ok(r.data.avisos[0].estado === "enviado" && r.data.avisos[0].texto.includes("luna-mango-482") && r.data.contrasena.estado === "pendiente" && r.data.contrasena.porRespuesta && r.data.contrasena.manual.includes("luna-mango-482"), "su contraseña: pendiente, le llega al contestar (y botón para mandársela ya)");

  // Mensajes que llegan
  ok((await meta(msg("5215512345678", "Oye, ¿cómo lo pongo en la tele del cuarto?"), { firma: false })) === 401, "sin la firma de Meta: no se toma");
  ok((await meta(msg("5215512345678", "hola"), { mala: true })) === 401, "con otra firma: no se toma");
  const primero = msg("5215512345678", "Oye, ¿cómo lo pongo en la tele del cuarto?", null, "Anita");
  ok((await meta(primero)) === 200, "firmado por Meta: se toma");
  ok((await meta(primero)) === 200, "Meta lo avisa dos veces");
  m = await mandados();
  let alertas = m.filter((x) => x.template?.name === "fitotv_para_fito");
  ok(alertas.length === 1 && alertas[0].to === "525599990000" && alertas[0].template.components[0].parameters[0].text === "Ana Robles", "no habías hablado con FitoTV: te llega un aviso con su nombre (una sola vez)");
  await meta(msg("5215512345678", "ya bajé Downloader"));
  m = await mandados();
  ok(m.filter((x) => x.template?.name === "fitotv_para_fito").length === 1, "el segundo mensaje espera, no cuesta otro aviso");

  // Le escribes a FitoTV: lo que esperaba te llega gratis
  await meta(msg("5215599990000", "hola"));
  m = await mandados();
  const textosATi = m.filter((x) => x.type === "text" && x.to === "525599990000");
  ok(textosATi.some((x) => x.text.body.startsWith("Hola, Fito.")), "sin deslizar: te explica cómo contestar");
  const reenviado = textosATi.find((x) => x.text.body.includes("ya bajé Downloader"));
  ok(reenviado && reenviado.text.body.startsWith("*Ana Robles* te escribió"), "el que esperaba te llega como texto (gratis)");

  // Contestas deslizando
  await meta(msg("5215599990000", "Instala Downloader en esa tele y pon el código de la guía.", reenviado.id));
  m = await mandados();
  const aAna = m.filter((x) => x.type === "text" && x.to === "525512345678");
  ok(aAna.length === 1 && aAna[0].text.body === "*Fito:* Instala Downloader en esa tele y pon el código de la guía.", "tu respuesta le llega a Ana como FitoTV, firmada por ti");
  ok(m.some((x) => x.type === "text" && x.to === "525599990000" && x.text.body.startsWith("Listo, se lo mandé a Ana Robles")), "FitoTV te confirma");
  await meta(msg("5215599990000", "y también al aviso", alertas[0].id));
  m = await mandados();
  ok(m.filter((x) => x.type === "text" && x.to === "525512345678").length === 2, "deslizar el aviso de la plantilla también le contesta a ella");

  // Alguien que no es usuario
  await meta(msg("5215511112222", "Hola, ¿me das una cuenta?", null, "Pedro"));
  m = await mandados();
  ok(m.some((x) => x.type === "text" && x.to === "525599990000" && x.text.body.startsWith("*Pedro* te escribió")), "alguien que no es usuario: con su nombre de WhatsApp");

  // El portal
  r = await req("/admin/api/mensajes");
  const convAna = r.data.conversaciones.find((c) => c.telefono === "525512345678");
  const convPedro = r.data.conversaciones.find((c) => c.telefono === "525511112222");
  ok(r.data.conversaciones.length === 2 && convAna.nuevos === 0 && convAna.ultimo.tuyo && convPedro.nuevos === 1 && convPedro.usuario === null, "Mensajes: 2 conversaciones; la de Ana ya contestada, la de Pedro nueva");
  r = await req("/admin/api/inicio");
  ok(r.data.mensajes === 1, "el menú marca 1 sin leer");
  r = await req("/admin/api/mensajes/525511112222");
  ok(r.data.mensajes.length === 1 && r.data.gratisHasta > Date.now() && r.data.usuario === null, "la conversación de Pedro, gratis para contestar");
  r = await req("/admin/api/inicio");
  ok(r.data.mensajes === 0, "al abrirla ya no cuenta como nueva");
  r = await req("/admin/api/mensajes/525511112222", "POST", { texto: "Claro, te la paso hoy." });
  m = await mandados();
  ok(r.data.gratis && m.some((x) => x.type === "text" && x.to === "525511112222" && x.text.body === "*Fito:* Claro, te la paso hoy."), "contestas desde el portal: texto gratis");
  r = await req("/admin/api/mensajes/525511112222", "POST", { texto: "  " });
  ok(r.status === 400, "vacío no se manda");

  // Después de 24 h sale como aviso
  sql(`UPDATE mensajes SET creado = creado - ${25 * 3600_000} WHERE telefono = '525511112222'`);
  r = await req("/admin/api/mensajes/525511112222", "POST", { texto: "¿Sigues interesado?" });
  m = await mandados();
  const resp = m.filter((x) => x.template?.name === "fitotv_respuesta").at(-1);
  ok(r.data.ok && !r.data.gratis && resp?.to === "525511112222" && resp.template.components[0].parameters[0].text === "Pedro", "pasadas 24 h: sale como aviso con su nombre");

  // Estados
  await meta({ statuses: [{ id: aAna[0].id, status: "read", recipient_id: "5215512345678" }] });
  r = await req("/admin/api/mensajes/525512345678");
  ok(r.data.mensajes.find((x) => x.direccion === "sale").estado === "leido", "Meta avisa que Ana lo leyó");

  // Luis contesta: le llega su contraseña (texto, gratis) y ya no se guarda
  await meta(msg("5215522223333", "Gracias!"));
  m = await mandados();
  ok(m.some((x) => x.type === "text" && x.to === "525522223333" && x.text.body.startsWith("Tu contraseña de FitoTV es *luna-mango-482*")), "Luis contestó: le llega su contraseña");
  r = await req(`/admin/api/usuarios/${luis}`);
  ok(!r.data.avisos[0].texto.includes("luna-mango-482") && r.data.contrasena.estado === "enviada" && r.data.contrasena.por === "fitotv", "y ya no se guarda; Contraseña: se la mandó FitoTV");
  await meta(msg("5215522223333", "otra vez"));
  ok((await mandados()).filter((x) => x.type === "text" && x.to === "525522223333").length === 1, "una sola vez");

  // WhatsApp rechaza el código: te avisa y la bienvenida usa la de respaldo
  r = await req("/admin/api/inicio");
  ok(r.data.bienvenida.codigo === true, "con el código aprobado, la bienvenida sale con código");
  await fetch(`http://localhost:${META}/__plantillas`, { method: "POST", body: JSON.stringify({ fitotv_codigo: "REJECTED" }) });
  r = await req("/admin/api/whatsapp?revisar=1");
  ok(r.data.plantillas.find((p) => p.tipo === "codigo").estado === "REJECTED", "Avisos lo marca como rechazado");
  m = await mandados();
  ok(m.some((x) => x.type === "text" && x.to === "525599990000" && x.text.body.startsWith("WhatsApp no aprobó el texto de FitoTV: «codigo»")), "te llega a tu WhatsApp que lo rechazó");
  await req("/admin/api/whatsapp?revisar=1");
  ok((await mandados()).filter((x) => x.type === "text" && x.text?.body.startsWith("WhatsApp no aprobó")).length === 1, "solo una vez");
  r = await req("/admin/api/inicio");
  ok(r.data.bienvenida.codigo === false && r.data.bienvenida.codigoMal && r.data.bienvenida.responde, "el portal sabe que ahora va la de respaldo");
  r = await req("/admin/api/usuarios", "POST", { nombre: "Marta Gil", telefono: "55 4444 5555", acceso: "1m", listas: "todas" });
  await tareas(); await espera(1500);
  m = await mandados();
  ok(m.some((x) => x.template?.name === "fitotv_bienvenida_simple" && x.to === "525544445555") && !m.some((x) => x.to === "525544445555" && x.template?.name === "fitotv_codigo"), "nueva usuaria: le llega «responde para recibirla»");

  // WhatsApp no deja crear el código (negocio sin verificar): la bienvenida sale con el respaldo
  sql(`UPDATE ajustes SET valor = '{"fitotv_codigo":"WhatsApp solo deja mandar códigos a negocios verificados"}' WHERE clave = 'wa_plantillas_errores'`);
  const sinCodigo = JSON.parse(sql(`SELECT valor FROM ajustes WHERE clave = 'wa_plantillas'`)[0].valor);
  delete sinCodigo.fitotv_codigo;
  sinCodigo.fitotv_bienvenida_codigo = { estado: "PENDING", motivo: "" };
  sql(`UPDATE ajustes SET valor = '${JSON.stringify(sinCodigo)}' WHERE clave = 'wa_plantillas'`);
  sql(`UPDATE ajustes SET valor = '${Date.now()}' WHERE clave = 'wa_plantillas_hora'`);
  r = await req("/admin/api/inicio");
  ok(r.data.bienvenida.codigo === false && r.data.bienvenida.codigoMal === true, "sin permiso para el código: cuenta como no disponible");
  r = await req("/admin/api/usuarios", "POST", { nombre: "Nora Ruiz", telefono: "55 6666 7777", acceso: "1m", listas: "todas" });
  await tareas(); await espera(1500);
  m = await mandados();
  ok(m.some((x) => x.template?.name === "fitotv_bienvenida_simple" && x.to === "525566667777"), "con contraseña de 6 números: le llega la de respaldo");

  // Contraseña: «Ya se la mandé», ya entró y puso la suya, y restablecerla
  r = await req("/admin/api/inicio");
  const marta = r.data.usuarios.find((u) => u.nombre === "Marta Gil").id;
  const nora = r.data.usuarios.find((u) => u.nombre === "Nora Ruiz").id;
  r = await req(`/admin/api/usuarios/${marta}`);
  ok(r.data.contrasena.estado === "pendiente", "Marta: su contraseña pendiente");
  await req(`/admin/api/avisos/${r.data.contrasena.id}/clave-enviada`, "POST");
  r = await req(`/admin/api/usuarios/${marta}`);
  ok(r.data.contrasena.estado === "enviada" && r.data.contrasena.por === "tu", "«Ya se la mandé»: se la mandaste tú");
  await meta(msg("5215544445555", "hola"));
  ok(!(await mandados()).some((x) => x.type === "text" && x.to === "525544445555" && x.text.body.startsWith("Tu contraseña")), "ya se la mandaste: FitoTV no se la vuelve a mandar");
  r = await req(`/admin/api/usuarios/${nora}`);
  const claveNora = decodeURIComponent(r.data.contrasena.manual).match(/es (\d{6})/)[1];
  let t = await req("/api/entrar", "POST", { usuario: "nora.ruiz", clave: claveNora, tele: { nombre: "Sala" } });
  await req("/api/clave", "POST", { nueva: "mi-clave-de-nora" }, { authorization: `Bearer ${t.data.token}` });
  r = await req(`/admin/api/usuarios/${nora}`);
  ok(r.data.contrasena.estado === "lista", "Nora entró y puso la suya: Lista");
  await meta(msg("5215566667777", "ya entré"));
  ok(!(await mandados()).some((x) => x.type === "text" && x.to === "525566667777" && x.text.body.startsWith("Tu contraseña")), "ya puso la suya: nada de mandar la vieja");
  const antesLuis = (await mandados()).filter((x) => x.to === "525522223333").length;
  r = await req(`/admin/api/usuarios/${luis}/clave`, "POST");
  const nuevaLuis = r.data.clave;
  r = await req(`/admin/api/usuarios/${luis}`);
  ok(r.data.contrasena.estado === "pendiente" && r.data.contrasena.porRespuesta && !r.data.avisos.some((a) => a.tipo === "clave"), "restablecida: pendiente otra vez (sin aviso nuevo en la lista)");
  await tareas(); await espera(1000);
  ok((await mandados()).filter((x) => x.to === "525522223333").length === antesLuis, "restablecer no le manda nada solo (espera a que escriba)");
  await meta(msg("5215522223333", "se me olvidó mi contraseña"));
  ok((await mandados()).some((x) => x.type === "text" && x.to === "525522223333" && x.text.body.startsWith(`Tu contraseña de FitoTV es *${nuevaLuis}*`)), "Luis escribe: le llega la nueva");

  // Alguien que ya tenía cuenta: le pones WhatsApp y le llega «desde hoy tus avisos te llegan por este número»
  r = await req("/admin/api/usuarios", "POST", { nombre: "Beto Sánchez", telefono: "", acceso: "1m", listas: "todas" });
  const beto = r.data.id;
  await req(`/admin/api/usuarios/${beto}`, "PATCH", { telefono: "55 8888 9999", avisos: true });
  await tareas(); await espera(1500);
  m = await mandados();
  let act = m.filter((x) => x.template?.name === "fitotv_avisos_activos" && x.to === "525588889999");
  ok(act.length === 1 && act[0].template.components[0].parameters[0].text === "Beto", "le pones WhatsApp: le llega que desde hoy sus avisos llegan ahí");
  ok(!m.some((x) => x.to === "525588889999" && x.template?.name?.startsWith("fitotv_bienvenida")), "sin bienvenida ni contraseña");
  await req(`/admin/api/usuarios/${beto}`, "PATCH", { nombre: "Beto Sánchez R." });
  await tareas(); await espera(1000);
  ok((await mandados()).filter((x) => x.template?.name === "fitotv_avisos_activos").length === 1, "editar otra cosa no lo vuelve a mandar");

  // WhatsApp pasa un texto a marketing: ya no sale solo
  await fetch(`http://localhost:${META}/__plantillas`, { method: "POST", body: JSON.stringify({ fitotv_renovacion: { status: "APPROVED", category: "MARKETING" } }) });
  r = await req("/admin/api/whatsapp?revisar=1");
  ok(r.data.plantillas.find((p) => p.tipo === "renovacion").marketing, "Avisos marca el que pasó a marketing");
  const antesRen = (await mandados()).filter((x) => x.template?.name === "fitotv_renovacion").length;
  r = await req("/admin/api/inicio");
  const deNora = r.data.usuarios.find((u) => u.nombre === "Nora Ruiz").id;
  await req(`/admin/api/usuarios/${deNora}/acceso`, "POST", { suma: "1m" });
  await tareas(); await espera(1500);
  ok((await mandados()).filter((x) => x.template?.name === "fitotv_renovacion").length === antesRen, "una renovación ya no sale como marketing (espera)");

  // Tu resumen de los que vencen
  sql(`UPDATE usuarios SET vence = ${Date.now() + 7 * 864e5 - 3600_000} WHERE id = '${ana}'`);
  sql(`UPDATE ajustes SET valor = '0' WHERE clave = 'wa_fito_ultimo'`);
  sql(`DELETE FROM ajustes WHERE clave = 'wa_resumen'`); // las vueltas de arriba ya revisaron hoy (sin nadie por vencer)
  await tareas(); await espera(1500);
  m = await mandados();
  const res = m.filter((x) => x.template?.name === "fitotv_por_vencer");
  ok(res.length === 1 && res[0].to === "525599990000" && /^Ana Robles \(el \d+ de \w+, en \d días\)$/.test(res[0].template.components[0].parameters[0].text), "te llega tu resumen de los que vencen");
  await tareas(); await espera(1500);
  ok((await mandados()).filter((x) => x.template?.name === "fitotv_por_vencer").length === 1, "una sola vez al día");

  // Aviso de privacidad (para Meta) y borrar a alguien borra sus mensajes
  v = await fetch(BASE + "/privacidad");
  ok(v.status === 200 && (await v.text()).includes("hasta 6 meses"), "el portal sirve su aviso de privacidad");
  r = await req(`/admin/api/usuarios/${ana}`, "DELETE", { confirmar: "ana.robles" });
  ok(r.status === 200, "borrar a Ana");
  ok(sql("SELECT COUNT(*) AS n FROM mensajes WHERE telefono = '525512345678'")[0].n === 0, "sus mensajes de WhatsApp también se borran");

  console.log(fallas ? `\n${fallas} cosas fallaron` : "\nTodo bien");
  process.exit(fallas ? 1 : 0);
}
