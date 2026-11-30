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
ok(r.data.usuario === "ana.robles2" && r.data.clave.split("-").length === 3, `otro con el mismo nombre: ${r.data.usuario}, contraseña generada ${r.data.clave}`);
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
ok(r.status === 409, "tercera tele: no (máximo 2): " + r.data?.error);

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

// Acceso: sumar, pausar, baja
r = await req(`/admin/api/usuarios/${ana}`);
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

// Prueba de 1 hora
r = await req(`/admin/api/usuarios/${ana2}`);
ok(r.data.usuario.prueba_inicio > 0 && r.data.usuario.estado === "prueba", "la prueba empezó al entrar por primera vez");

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
const claveBeto = r.data.avisos[0].texto.match(/contraseña ([a-z]+-[a-z]+-\d+)/)[1];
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
ok(r.data.tipos.length === 8 && !r.data.whatsapp && r.data.pendientes > 0, `avisos: 8 tipos, ${r.data.pendientes} pendientes sin WhatsApp`);
await req("/admin/api/avisos/pausa", "PATCH", { activo: false });
r = await req("/admin/api/avisos");
ok(!r.data.tipos.find((t) => t.tipo === "pausa").activo, "se puede apagar un aviso");

console.log(fallas ? `\n${fallas} cosas fallaron` : "\nTodo bien");
process.exit(fallas ? 1 : 0);
