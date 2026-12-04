// Prueba de «Corregir guía» para todas las teles contra el servidor local: node prueba_correcciones.mjs [base]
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
const u = (await req("/admin/api/usuarios", "POST", { nombre: "Bety Prueba", telefono: "", acceso: "1m", clave: "bety-clave-123", listas: "todas" })).data;
const t = (await req("/api/entrar", "POST", { usuario: u.usuario, clave: "bety-clave-123", tele: { nombre: "Sala", modelo: "Google TV" } })).data.token;
ok(!!t, "la tele entra");

const PUB = "https://raw.githubusercontent.com/AdolfoMendozaM/fitotv/guia/fitotv.xml.gz|WarnerTvMexico@gatotv";
let r = await req("/api/guias", "POST", { clave: "warner", alt: PUB, guia: "Señal de México · gatotv", correr: 21, canal: "Warner", num: 329 }, tele(t));
ok(r.status === 200, "sube una corrección con guía pública");
r = await req("/api/guias", "POST", { clave: "axn", alt: "http://proveedor.test/xmltv.php?username=a&password=b|axn.mx", guia: "x", correr: 0, canal: "AXN" }, tele(t));
ok(r.status === 400, "no acepta una guía con usuario y contraseña");
r = await req("/api/guias", "POST", { clave: "axn", alt: "proveedor|axn.mx", guia: "La del proveedor", correr: -60, canal: "AXN" }, tele(t));
ok(r.status === 200, "acepta la del proveedor sin dirección («proveedor|id»)");
r = await req("/api/guias", "GET", null, tele(t));
const w = r.data.guias.find((x) => x.clave === "warner");
ok(w && w.correr === 20 && w.quien === "Bety · Sala", `la baja cualquier tele (redondeada a 5 min: ${w?.correr}, ${w?.quien})`);
const desde = r.data.ahora;
r = await req(`/api/guias?desde=${desde}`, "GET", null, tele(t));
ok(r.data.guias.length === 0, "con «desde» solo trae lo nuevo");
r = await req("/admin/api/guias");
ok(r.data.guias.length === 2 && r.data.guias.some((x) => x.canal === "Warner" && x.guia === "Señal de México · gatotv"), "el portal las lista");
r = await req("/admin/api/push/recientes");
ok(r.data.notas.some((n) => n.titulo === "Se corrigió la guía de Warner" && n.texto.includes("+20 min")), "le llega la notificación a Fito (en la campanita)");
r = await req("/admin/api/guias/warner", "DELETE");
ok(r.status === 200, "Quitar desde el portal");
r = await req(`/api/guias?desde=${desde}`, "GET", null, tele(t));
ok(r.data.guias.length === 1 && r.data.guias[0].alt === "" && r.data.guias[0].correr === 0, "las teles se enteran de que volvió a automática");
r = await req("/admin/api/guias");
ok(r.data.guias.length === 1, "el portal ya no la lista");
r = await req("/api/guias", "GET");
ok(r.status === 401, "sin sesión de tele no se puede");
console.log(fallas ? `${fallas} fallas` : "todo bien");
process.exit(fallas ? 1 : 0);
