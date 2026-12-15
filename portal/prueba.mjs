// Prueba de punta a punta contra el servidor local (npx wrangler dev): node prueba.mjs [base]
const BASE = process.argv[2] || "http://localhost:8787";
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

let r = await req("/admin/api/entrar", "POST", { clave: "mala" });
ok(r.status === 401, "portal: contraseña mala no entra");
r = await req("/admin/api/entrar", "POST", { clave: "prueba-local-123" });
ok(r.status === 200 && cookie.startsWith("fitotv_admin="), "portal: entra con la contraseña");
r = await req("/admin/api/usuarios", "POST", { nombre: "X" }, { "x-fitotv": "" });
ok(r.status === 403, "portal: sin la cabecera no deja crear (contra páginas ajenas)");

r = await req("/admin/api/listas", "POST", { nombre: "TV abierta México", url: "http://localhost:8790/sin-id.m3u" });
ok(r.status === 200 && r.data.estado === "funciona" && r.data.canales > 100, `lista agregada y revisada (${r.data?.canales} canales)`);
const lista1 = r.data.id;
r = await req("/admin/api/listas", "POST", { nombre: "Noticias", url: "http://localhost:8790/mx.m3u" });
const lista2 = r.data.id;
r = await req("/admin/api/listas", "POST", { nombre: "Rota", url: "http://localhost:8790/no-existe.m3u" });
ok(r.data.estado === "no responde", "lista rota: 'no responde'");
await req(`/admin/api/listas/${r.data.id}`, "DELETE");

r = await req("/admin/api/usuarios", "POST", { nombre: "Ana Robles", telefono: "55 1234 5678", acceso: "1m", clave: "mora-tigre-421", listas: "todas" });
ok(r.status === 200 && r.data.usuario === "ana.robles", "usuario creado: ana.robles");
const ana = r.data.id;
r = await req("/admin/api/usuarios", "POST", { nombre: "Ana Robles", telefono: "", acceso: "prueba", listas: [lista2] });
ok(r.data.usuario === "ana.robles2" && /^\d{6}$/.test(r.data.clave), `otro con el mismo nombre: ${r.data.usuario}, contraseña generada ${r.data.clave}`);
const ana2 = r.data.id, clave2 = r.data.clave;

r = await req(`/admin/api/usuarios/${ana}`);
ok(r.data.avisos.length === 1 && r.data.avisos[0].tipo === "bienvenida" && r.data.avisos[0].estado === "pendiente", "bienvenida en la cola (WhatsApp sin conectar)");
ok(r.data.avisos[0].texto.includes("mora-tigre-421") && r.data.avisos[0].manual.startsWith("https://wa.me/525512345678"), "con botón para mandarla a mano por WhatsApp");
ok(r.data.proximos.length === 2, "recordatorios 7 y 1 día antes programados");

// La tele
r = await req("/api/entrar", "POST", { usuario: "ana.robles", clave: "otra", tele: { nombre: "Sala" } });
ok(r.status === 401, "tele: contraseña mala no entra");
r = await req("/api/entrar", "POST", { usuario: "ANA.ROBLES", clave: "mora-tigre-421", tele: { nombre: "Sala", modelo: "Google TV" } });
ok(r.status === 200 && r.data.token && r.data.cuenta.acceso.ok, "tele: entra (sin importar mayúsculas del usuario)");
ok(r.data.cuenta.listas.length === 2 && r.data.cuenta.usuario.cambiarClave, "ve todas las listas y le pide cambiar la contraseña");
const t1 = r.data.token;

r = await req("/api/clave", "POST", { nueva: "123" }, tele(t1));
ok(r.status === 400, "contraseña nueva muy corta: no");
r = await req("/api/clave", "POST", { nueva: "mi-clave-nueva" }, tele(t1));
ok(r.status === 200, "cambia su contraseña");
r = await req(`/admin/api/usuarios/${ana}`);
ok(!r.data.avisos[0].texto.includes("mora-tigre-421"), "ya no se guarda la contraseña vieja en el aviso");

// Entrar con el celular (QR)
r = await req("/api/codigo", "POST", { tele: { nombre: "Recámara", modelo: "Fire TV" } });
ok(/^[A-Z0-9]{3}-[A-Z0-9]{3}$/.test(r.data.codigo) && r.data.url.includes("/tele?c="), `código para el celular: ${r.data.codigo}`);
const codigo = r.data.codigo;
r = await req(`/api/codigo/${codigo}`);
ok(r.data.listo === false, "la tele espera");
r = await req(`/api/codigo/${codigo}/aprobar`, "POST", { usuario: "ana.robles", clave: "mi-clave-nueva" });
ok(r.status === 200 && r.data.nombre === "Ana Robles", "el celular aprueba");
r = await req(`/api/codigo/${codigo}`);
ok(r.data.listo && r.data.token, "la tele recibe su sesión");
const t2 = r.data.token;

r = await req("/api/entrar", "POST", { usuario: "ana.robles", clave: "mi-clave-nueva", tele: { nombre: "Cocina" } });
ok(r.status === 200 && r.data.token, "tercera tele: sí (cada cuenta nueva trae 3)");
const t3 = r.data.token;
r = await req("/api/entrar", "POST", { usuario: "ana.robles", clave: "mi-clave-nueva", tele: { nombre: "Cuarto" } });
ok(r.status === 409, "cuarta tele: no (máximo 3): " + r.data?.error);
await req("/api/salir", "POST", null, tele(t3));

// Perfiles y sus datos en la cuenta
r = await req("/api/perfiles/p1", "PUT", { nombre: "Ana", avatar: "zorro", infantil: false, creado: 1, cambiado: 10 }, tele(t1));
ok(r.status === 200, "perfil creado desde la sala");
await req("/api/perfiles/p2", "PUT", { nombre: "Niños", avatar: "oso", infantil: true, creado: 2, cambiado: 10 }, tele(t1));
r = await req("/api/perfiles/p1/datos", "PUT", { datos: JSON.stringify({ favoritos: ["c1"], seguir: { m1: 4210000 } }), cambiado: 20 }, tele(t1));
r = await req("/api/cuenta", "GET", null, tele(t2));
ok(r.data.perfiles.length === 2 && r.data.perfiles[1].infantil, "la recámara ve los mismos perfiles");
r = await req("/api/perfiles/p1/datos", "GET", null, tele(t2));
ok(JSON.parse(r.data.datos).seguir.m1 === 4210000, "y lo que dejó a medias, en el mismo minuto");
await req("/api/perfiles/p1/datos", "PUT", { datos: JSON.stringify({ viejo: true }), cambiado: 5 }, tele(t2));
r = await req("/api/perfiles/p1/datos", "GET", null, tele(t2));
ok(!JSON.parse(r.data.datos).viejo, "un cambio más viejo no pisa uno más nuevo");
r = await req("/api/perfiles/p1", "PUT", { nombre: "Ajeno" }, tele((await req("/api/entrar", "POST", { usuario: "ana.robles2", clave: clave2, tele: { nombre: "Prueba" } })).data.token));
ok(r.status === 403, "otra cuenta no puede tocar sus perfiles");

// Viendo ahora
await req("/api/viendo", "POST", { canal: "Canal 5" }, tele(t1));
r = await req("/admin/api/inicio");
const a1 = r.data.usuarios.find((u) => u.id === ana);
ok(a1.viendo.includes("Sala") && a1.conectadas === 2, "el portal ve 'Viendo en Sala' y 2 teles");
r = await req("/api/viendo", "GET", null, tele(t2));
ok(r.status === 200 && r.data.teles.length === 1 && r.data.teles[0].viendo === "Canal 5" && r.data.teles[0].nombre === "Sala", "la otra tele sabe qué se ve en la Sala");
r = await req("/api/viendo", "GET", null, tele(t1));
ok(r.status === 200 && r.data.teles.length === 0, "una tele no se ve a sí misma");
await req("/api/viendo", "POST", { canal: "" }, tele(t1));
r = await req("/api/viendo", "GET", null, tele(t2));
ok(r.data.teles.length === 0, "al dejar de ver, ya no sale");
await req("/api/viendo", "POST", { canal: "Canal 5" }, tele(t1));
r = await fetch(BASE + "/api/viendo");
ok(r.status === 401, "sin sesión de tele, no");

// Acceso: sumar, pausar, baja
r = await req(`/admin/api/usuarios/${ana}`);
ok(r.data.maxPerfiles === 4 && r.data.usuario.teles === 3, "la ficha dice «de 4» perfiles y trae 3 teles");
const antes = r.data.usuario.vence;
await req(`/admin/api/usuarios/${ana}/acceso`, "POST", { suma: "3m" });
r = await req(`/admin/api/usuarios/${ana}`);
ok(r.data.usuario.vence > antes + 80 * 86400e3, "+3 meses se suma a su fecha");
ok(r.data.avisos.some((a) => a.tipo === "renovacion"), "aviso de renovación");
await req(`/admin/api/usuarios/${ana}/estado`, "POST", { estado: "pausado" });
r = await req("/api/cuenta", "GET", null, tele(t1));
ok(!r.data.acceso.ok && r.data.acceso.motivo === "pausado" && r.data.listas.length === 0, "en pausa: la tele ya no recibe listas");
await req(`/admin/api/usuarios/${ana}/estado`, "POST", { estado: "activo" });
r = await req("/api/cuenta", "GET", null, tele(t1));
ok(r.data.acceso.ok, "quitar la pausa: vuelve a ver");
await req(`/admin/api/usuarios/${ana}/listas`, "POST", { todas: false, listas: [lista1] });
r = await req("/api/cuenta", "GET", null, tele(t1));
ok(r.data.listas.length === 1 && r.data.listas[0].nombre === "TV abierta México", "solo ve la lista que le dejaste");

// Prueba de 3 horas
r = await req(`/admin/api/usuarios/${ana2}`);
ok(r.data.usuario.prueba_inicio > 0 && r.data.usuario.estado === "prueba", "la prueba empezó al entrar por primera vez");
ok(r.data.usuario.acceso.hasta - r.data.usuario.prueba_inicio === 3 * 3600_000, "la prueba dura 3 horas desde que entra");

// Contraseña nueva desde el portal: cierra sus teles
r = await req(`/admin/api/usuarios/${ana}/clave`, "POST");
ok(r.data.clave && r.data.mensaje.includes(r.data.clave), "contraseña nueva con mensaje para mandarle");
r = await req("/api/cuenta", "GET", null, tele(t1));
ok(r.status === 401, "sus teles se cierran");

// Dar de baja
await req(`/admin/api/usuarios/${ana}/estado`, "POST", { estado: "baja" });
r = await req("/api/entrar", "POST", { usuario: "ana.robles", clave: "lo-que-sea", tele: {} });
ok(r.status === 401, "de baja: no entra");

// Acceso ilimitado
r = await req("/admin/api/usuarios", "POST", { nombre: "Beto Sin Fin", telefono: "5511112222", acceso: "ilimitado", listas: "todas" });
const beto = r.data.id;
r = await req(`/admin/api/usuarios/${beto}`);
ok(r.data.usuario.ilimitado && r.data.usuario.acceso.ok && !r.data.usuario.vence && r.data.proximos.length === 0, "ilimitado: no vence y sin recordatorios");
ok(r.data.avisos[0].texto.includes("no tiene fecha de vencimiento"), "la bienvenida dice que no vence");
const claveBeto = r.data.avisos[0].texto.match(/contraseña (\d{6})/)[1];
r = await req("/api/entrar", "POST", { usuario: "beto.sin", clave: claveBeto, tele: { nombre: "Sala" } });
const tb = r.data.token;
ok(r.status === 200 && r.data.cuenta.acceso.ilimitado, "la tele sabe que es ilimitado");
await req(`/admin/api/usuarios/${beto}/acceso`, "POST", { suma: "1m" });
r = await req(`/admin/api/usuarios/${beto}`);
ok(!r.data.usuario.ilimitado && r.data.usuario.vence > Date.now() + 27 * 86400e3 && r.data.usuario.vence < Date.now() + 32 * 86400e3, "de ilimitado a +1 mes: cuenta desde hoy");
await req(`/admin/api/usuarios/${beto}/acceso`, "POST", { suma: "ilimitado" });
r = await req(`/admin/api/usuarios/${beto}`);
ok(r.data.usuario.ilimitado && r.data.avisos.some((a) => a.tipo === "ilimitado"), "otra vez ilimitado, con su aviso");

// Borrar para siempre
r = await req(`/admin/api/usuarios/${beto}`, "DELETE", { confirmar: "otro" });
ok(r.status === 400, "borrar sin escribir su usuario: no");
r = await req(`/admin/api/usuarios/${beto}`, "DELETE", { confirmar: "beto.sin" });
ok(r.status === 200, "borrado para siempre");
r = await req(`/admin/api/usuarios/${beto}`);
ok(r.status === 404, "ya no existe");
r = await req("/api/cuenta", "GET", null, tele(tb));
ok(r.status === 401, "su tele se cierra");
r = await req("/admin/api/inicio");
ok(!r.data.usuarios.some((u) => u.usuario === "beto.sin"), "ya no sale en la lista");

// Las guías preparadas leen las listas del portal
r = await fetch(BASE + "/guias/listas.txt", { headers: { authorization: "Bearer token-local" } });
const txt = await r.text();
ok(r.status === 200 && txt.includes("sin-id.m3u") && txt.includes("mx.m3u"), "GitHub puede leer las listas para preparar las guías");
r = await fetch(BASE + "/guias/listas.txt");
ok(r.status === 401, "sin el token, no");

r = await req("/admin/api/avisos");
ok(r.data.tipos.length === 9 && !r.data.whatsapp && r.data.pendientes > 0, `avisos: 9 tipos (con «Fin de la prueba»), ${r.data.pendientes} pendientes sin WhatsApp`);
await req("/admin/api/avisos/pausa", "PATCH", { activo: false });
r = await req("/admin/api/avisos");
ok(!r.data.tipos.find((t) => t.tipo === "pausa").activo, "se puede apagar un aviso");

// ---------------------------------------------------------------- Canales (lista fitotv-playlist en D1)
const PL = process.argv[3] || "http://localhost:8788/playlist.m3u";
const plTxt = async (u = PL) => { const x = await fetch(u); return { status: x.status, txt: await x.text() }; };
r = await fetch(BASE + "/admin/api/canales");
ok(r.status === 401, "canales: sin sesión, no");
r = await req("/admin/api/canales", "POST", { nombre: "X", url: "https://a.b/c.m3u8" }, { "x-fitotv": "" });
ok(r.status === 403, "canales: sin la cabecera del portal, no");
r = await req("/admin/api/canales");
ok(r.status === 200 && r.data.categorias.length === 8 && r.data.canales.length === 0, "8 categorías iniciales y ningún canal");
let pl = await plTxt();
ok(pl.status === 503, "lista vacía: el Worker no manda una lista vacía (las teles se quedan con su copia)");
r = await req("/admin/api/canales", "POST", { nombre: "Malo", url: "ftp://x/y" });
ok(r.status === 400, "señal que no es http: no");
r = await req("/admin/api/canales", "POST", { nombre: "Malo", url: "https://x/y", pais: "Mexico" });
ok(r.status === 400, "país de más de dos letras: no");
r = await req("/admin/api/canales", "POST", { nombre: "Canal \"Once\"\n#EXTINF:-1,Intruso", url: "https://senal.ejemplo/once/master.m3u8", logo: "https://logos.ejemplo/once.png", categoria_id: "tv-abierta", tvg_id: "canalonce.mx", pais: "mx", origen: "publica", origen_nota: "La publica el canal" });
const once = r.data.id;
ok(r.status === 200 && once, "canal agregado");
r = await req("/admin/api/canales/lote", "POST", { origen: "licencia", canales: [
  { nombre: "Noticias 1", url: "https://senal.ejemplo/n1.m3u8", tvg_id: "n1.mx", pais: "MX", categoria_id: "noticias" },
  { nombre: "Noticias 2", url: "https://senal.ejemplo/n2.m3u8", categoria_id: "noticias" },
  { nombre: "Sin categoría", url: "https://senal.ejemplo/x.m3u8", categoria_id: "no-existe" },
  { nombre: "Roto", url: "javascript:alert(1)" },
] });
ok(r.data.creados === 3 && r.data.saltados === 1, "importar: 3 guardados, el que no es http se salta");
pl = await plTxt();
const renglones = pl.txt.trim().split("\n");
if (renglones.length !== 9) console.log(pl.status, pl.txt);
r = await req("/admin/api/canales/leer", "POST", { url: PL });
ok(r.status === 200 && r.data.texto.includes("#EXTINF"), "importar: lee tu lista actual para la vista previa");
ok(pl.status === 200 && renglones[0] === "#EXTM3U" && renglones.length === 9, "la lista sale con los 4 canales");
ok(!renglones.some((l) => l.startsWith("#EXTINF:-1,Intruso")) && renglones.filter((l) => l.startsWith("#EXTINF")).length === 4, "un salto de línea en el nombre no mete renglones");
ok(pl.txt.includes('tvg-id="canalonce.mx"') && pl.txt.includes('tvg-logo="https://logos.ejemplo/once.png"') && pl.txt.includes('group-title="Televisión abierta mexicana"') && pl.txt.includes('tvg-country="MX"'), "trae tvg-id, tvg-name, logo, país y grupo");
ok(renglones.findIndex((l) => l.includes("Canal 'Once'")) < renglones.findIndex((l) => l.includes("Noticias 1")) && renglones[renglones.length - 2].includes('group-title="Otros"'), "en el orden de las categorías; sin categoría al final");
r = await req("/admin/api/canales");
const ids = Object.fromEntries(r.data.canales.map((c) => [c.nombre.split(" ")[0] + (c.nombre.split(" ")[1] || ""), c.id]));
const n1 = r.data.canales.find((c) => c.nombre === "Noticias 1").id, n2 = r.data.canales.find((c) => c.nombre === "Noticias 2").id;
await req(`/admin/api/canales/${n1}`, "PATCH", { activo: false });
pl = await plTxt();
ok(!pl.txt.includes("Noticias 1") && pl.txt.includes("Noticias 2"), "apagado: ya no sale en la lista");
await req(`/admin/api/canales/${n1}`, "PATCH", { activo: true });
await req("/admin/api/canales/orden", "POST", { ids: [n2, n1] });
pl = await plTxt();
ok(pl.txt.indexOf("Noticias 2") < pl.txt.indexOf("Noticias 1"), "arrastrar: cambia el orden en la lista");
await req(`/admin/api/canales/${n1}`, "PATCH", { lugar: 1 });
r = await req("/admin/api/canales");
ok(r.data.canales.find((c) => c.id === n1).lugar < r.data.canales.find((c) => c.id === n2).lugar, "lugar en la lista desde editar");
await req(`/admin/api/canales/${n2}`, "PATCH", { url: "https://senal.ejemplo/n2-nueva.m3u8", nombre: "Noticias Dos" });
r = await req("/admin/api/canales");
const c2 = r.data.canales.find((c) => c.id === n2);
ok(c2.nombre === "Noticias Dos" && c2.senal === "sin_revisar" && c2.cambiado >= c2.creado, "editar: guarda y la prueba anterior ya no vale");
r = await req("/admin/api/canales/probar-url", "POST", { url: "http://127.0.0.1:8787/" });
ok(r.status === 200 && !r.data.ok && r.data.detalle.includes("no permitida"), "probar una señal en la red local: no (SSRF)");
r = await req("/admin/api/canales/probar-url", "POST", { url: "http://169.254.169.254/latest" });
ok(!r.data.ok && r.data.detalle.includes("no permitida"), "probar la dirección de metadatos: no");
r = await req("/admin/api/canales/leer", "POST", { url: "http://192.168.1.1/lista.m3u" });
ok(r.status === 400, "importar desde la red local: no");
// Categorías
r = await req("/admin/api/categorias", "POST", { nombre: "Cocina" });
const cocina = r.data.id;
ok(r.status === 200, "categoría nueva");
r = await req("/admin/api/categorias", "POST", { nombre: "cocina" });
ok(r.status === 409, "no dos categorías con el mismo nombre");
await req(`/admin/api/categorias/${cocina}`, "PATCH", { nombre: "Cocina y viajes" });
r = await req(`/admin/api/categorias/noticias`, "DELETE");
ok(r.status === 409, "no se borra una categoría con canales");
r = await req(`/admin/api/categorias/${cocina}`, "DELETE");
ok(r.status === 200, "sí se borra una vacía");
await req("/admin/api/categorias/orden", "POST", { ids: ["noticias", "tv-abierta"] });
pl = await plTxt();
ok(pl.txt.indexOf("Noticias") < pl.txt.indexOf("Canal 'Once'"), "el orden de las categorías cambia la lista");
// Exportar
r = await fetch(BASE + "/admin/api/canales/exportar?todos=1", { headers: { cookie } });
const exp = await r.text();
ok(r.status === 200 && exp.startsWith("#EXTM3U") && (r.headers.get("content-disposition") || "").includes("fitotv-canales.m3u"), "exportar el catálogo");
// Llave de la lista
r = await req("/admin/api/listas", "POST", { nombre: "FitoTV", url: PL });
const listaPl = r.data.id;
ok(r.data.estado === "funciona", "el portal revisa la lista de FitoTV");
r = await req("/admin/api/canales/llave", "POST", { accion: "proteger" });
const conK = r.data.url;
ok(r.status === 200 && conK.includes("?k=") && r.data.listas === 1, "hacerla privada: llave nueva y la lista del portal se actualiza");
pl = await plTxt();
ok(pl.status === 401, "sin la llave, no se baja");
pl = await plTxt(conK);
ok(pl.status === 200 && pl.txt.startsWith("#EXTM3U"), "con la llave, sí");
r = await req("/admin/api/inicio");
ok(r.data.listas.find((l) => l.id === listaPl).url === conK, "la lista del portal ya tiene la llave (las teles la reciben solas)");
r = await req("/admin/api/canales/llave", "POST", { accion: "cambiar" });
ok((await plTxt(conK)).status === 401 && (await plTxt(r.data.url)).status === 200, "cambiar la llave: la vieja ya no sirve");
await req("/admin/api/canales/llave", "POST", { accion: "quitar" });
ok((await plTxt()).status === 200, "quitar la llave: otra vez sin llave");
// Listas con IP o puerto propio: Cloudflare no las deja abrir; las revisa GitHub.
r = await req("/admin/api/listas", "POST", { nombre: "Deportes", url: "http://203.0.113.7/lista.m3u" });
const ipLista = r.data.id;
ok(r.data.estado === "por fuera" && r.data.porFuera, "lista con IP: 'se revisa por fuera' (no 'no responde')");
r = await req(`/admin/api/listas/${ipLista}/revisar`, "POST");
ok(r.data.porFuera && r.data.estado === "por fuera", "revisar una lista con IP no la marca como rota");
const codigoIp = [...new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode("http://203.0.113.7/lista.m3u")))].map((b) => b.toString(16).padStart(2, "0")).join("").slice(0, 24);
r = await fetch(BASE + "/guias/estado", { method: "POST", headers: { "content-type": "application/json", authorization: "Bearer token-local" }, body: JSON.stringify({ listas: [{ codigo: codigoIp, canales: 57 }] }) });
ok((await r.json()).actualizadas === 1, "GitHub avisa cuántos canales trae");
r = await fetch(BASE + "/guias/estado", { method: "POST", headers: { "content-type": "application/json" }, body: "{}" });
ok(r.status === 401, "sin el token, GitHub no puede avisar");
// GitHub cuenta la guía y el logo real de cada canal de la lista de FitoTV (por un código de su dirección)
const h24 = async (t) => [...new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(t)))].map((b) => b.toString(16).padStart(2, "0")).join("").slice(0, 24);
r = await req("/admin/api/canales", "POST", { nombre: "Canal Cinco", url: "https://senal.ejemplo/cinco/index.m3u8" });
const cinco = r.data.id;
r = await fetch(BASE + "/guias/canales", { method: "POST", headers: { "content-type": "application/json", authorization: "Bearer token-local" },
  body: JSON.stringify({ canales: [{ h: await h24("https://senal.ejemplo/cinco/index.m3u8"), guia: "Canal5.mx", fuente: "guía FitoTV", como: "nombre", logo: "https://logos.ejemplo/canal5-blanco.png" }, { h: "otro", guia: "X" }] }) });
ok((await r.json()).actualizados === 1, "GitHub cuenta la guía y el logo de cada canal (solo los de la lista)");
r = await fetch(BASE + "/guias/canales", { method: "POST", headers: { "content-type": "application/json" }, body: "{}" });
ok(r.status === 401, "sin el token, GitHub no puede contar guías ni logos");
r = await req("/admin/api/canales");
let c5 = r.data.canales.find((x) => x.id === cinco);
ok(c5.guia_auto === "Canal5.mx" && c5.guia_como === "nombre" && c5.logo_auto === "https://logos.ejemplo/canal5-blanco.png" && c5.auto_revisado > 0, "el canal guarda su guía y su logo automático");
let m3u = await (await fetch(PL)).text();
ok(m3u.includes('tvg-logo="https://logos.ejemplo/canal5-blanco.png"'), "sin logo propio, la lista lleva el logo automático");
await req(`/admin/api/canales/${cinco}`, "PATCH", { logo: "https://logos.ejemplo/el-mio.png" });
m3u = await (await fetch(PL)).text();
ok(m3u.includes('tvg-logo="https://logos.ejemplo/el-mio.png"') && !m3u.includes("canal5-blanco"), "con logo propio, se usa el tuyo");
await req(`/admin/api/canales/${cinco}`, "PATCH", { url: "https://senal.ejemplo/cinco/nueva.m3u8" });
r = await req("/admin/api/canales");
c5 = r.data.canales.find((x) => x.id === cinco);
ok(!c5.guia_auto && !c5.logo_auto, "al cambiar el link se olvida lo que encontró GitHub del viejo");
await req(`/admin/api/canales/${cinco}`, "DELETE");
r = await req("/admin/api/inicio");
let li = r.data.listas.find((l) => l.id === ipLista);
ok(li.estado === "funciona" && li.canales === 57 && li.revisada_por === "github", "la lista con IP ya sale 'Funciona · 57 canales · GitHub'");
r = await req(`/admin/api/listas/${ipLista}/revisar`, "POST");
ok(r.data.estado === "funciona", "revisar desde el portal no borra lo que vio GitHub");
r = await req("/admin/api/canales/probar-url", "POST", { url: "http://203.0.113.7:8080/canal.ts" });
ok(r.data.ok === null && r.data.detalle.includes("Cloudflare"), "señal con IP: lo explica en lugar de decir que falla");
r = await req("/admin/api/canales/leer", "POST", { url: "http://203.0.113.7/lista.m3u" });
ok(r.status === 400 && r.data.error.includes("Subir archivo"), "importar desde un link con IP: sugiere subir el archivo");

await req(`/admin/api/canales/${once}`, "DELETE");
r = await req("/admin/api/canales");
ok(!r.data.canales.some((c) => c.id === once), "eliminar un canal");

// Logo subido desde el portal
const PNG = Uint8Array.from(atob("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg=="), (ch) => ch.charCodeAt(0));
const subir = (id, cuerpo, tipo = "image/png") => fetch(BASE + `/admin/api/canales/${id}/logo`, { method: "POST", headers: { "content-type": tipo, "x-fitotv": "1", cookie, "x-nombre": encodeURIComponent("logo canal.png"), "x-ancho": "1", "x-alto": "1" }, body: cuerpo });
r = await subir(n1, "<html>no</html>", "image/png");
ok(r.status === 400, "logo: un archivo que no es imagen, no");
r = await subir(n1, new Uint8Array(700_000));
ok(r.status === 413, "logo: más de 600 KB, no");
r = await fetch(BASE + `/admin/api/canales/${n1}/logo`, { method: "POST", headers: { "content-type": "image/png", cookie }, body: PNG });
ok(r.status === 403, "logo: sin la cabecera del portal, no");
r = await subir(n1, PNG);
const subido = await r.json();
ok(r.status === 200 && subido.logo.includes("/logos/" + n1 + "?v="), "logo subido: el canal apunta a su imagen con versión");
pl = await plTxt();
ok(pl.txt.includes(`tvg-logo="${subido.logo}"`), "la lista trae el logo subido");
let img = await fetch(subido.logo);
let bytes = new Uint8Array(await img.arrayBuffer());
ok(img.status === 200 && img.headers.get("content-type") === "image/png" && bytes.length === PNG.length && bytes[1] === 0x50, "el Worker de la lista sirve la imagen tal cual");
ok((img.headers.get("cache-control") || "").includes("immutable") && img.headers.get("x-content-type-options") === "nosniff", "con caché larga (cambia la versión al cambiarla) y sin adivinar tipos");
r = await req("/admin/api/canales");
let cn = r.data.canales.find((c) => c.id === n1);
ok(cn.logo_peso === PNG.length && cn.logo_nombre === "logo canal.png", "el portal sabe que es una imagen subida (nombre y peso)");
await req(`/admin/api/canales/${n1}`, "PATCH", { logo: "https://logos.ejemplo/otro.png" });
img = await fetch(subido.logo);
ok(img.status === 404, "si cambias a un link, la imagen subida se borra");
r = await subir(n1, PNG);
const otra = (await r.json()).logo;
await req(`/admin/api/canales/${n1}/logo`, "DELETE");
r = await req("/admin/api/canales");
ok(r.data.canales.find((c) => c.id === n1).logo === "" && (await fetch(otra)).status === 404, "quitar el logo subido");
r = await subir(n2, PNG);
const deN2 = (await r.json()).logo;
await req(`/admin/api/canales/${n2}`, "DELETE");
ok((await fetch(deN2)).status === 404, "eliminar el canal borra su logo");

// Traer logo de un link de Drive/Dropbox
r = await req("/admin/api/canales/traer-imagen", "POST", { url: "https://logos.ejemplo/a.png" });
ok(r.status === 400, "traer imagen: solo links de Drive o Dropbox");
r = await req("/admin/api/canales/traer-imagen", "POST", { url: "https://drive.google.com/drive/folders/1AbCdEfGhIjKlMnOp" });
ok(r.status === 400 && /carpeta/.test(r.data.error), "traer imagen: una carpeta de Drive avisa qué hacer");
r = await fetch(BASE + "/admin/api/canales/traer-imagen", { method: "POST", headers: { "content-type": "application/json", cookie }, body: JSON.stringify({ url: "https://drive.google.com/file/d/1AbCdEfGhIjKlMnOp/view" }) });
ok(r.status === 403, "traer imagen: sin la cabecera del portal, no");

console.log(fallas ? `\n${fallas} cosas fallaron` : "\nTodo bien");
process.exit(fallas ? 1 : 0);
