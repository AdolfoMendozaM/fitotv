// La guía de la Fuente para el Roku (ver migrations/0027_fuente_canales.sql).
//
// El Roku no puede con las guías públicas completas (son archivos enormes) y la del proveedor viene
// mal o vacía en muchos canales. Por eso: el Roku manda aquí, una vez al día y desde la casa de quien
// la usa, la lista de canales de su Fuente (solo números, grupos, ids de guía y nombres); GitHub la
// pide cada hora, la empareja con las mismas guías públicas que usa la tele Android, le aplica lo de
// «Corregir guía» y deja la guía en la rama «guias-listas», partida en pedacitos. GitHub nunca entra
// al proveedor y en la lista nunca van direcciones ni contraseñas.

const CABEZA = "FITOTV-FUENTE 1\n";
// Las listas grandes (decenas de miles de canales) pasan de 1 MB; se guardan comprimidas
// (D1 no deja filas de más de 2 MB).
const MAX = 8_000_000;
const MAX_GUARDADO = 1_900_000;

async function comprimir(texto) {
  const s = new Blob([texto]).stream().pipeThrough(new CompressionStream("gzip"));
  const b = new Uint8Array(await new Response(s).arrayBuffer());
  let bin = "";
  for (let i = 0; i < b.length; i += 0x8000) bin += String.fromCharCode.apply(null, b.subarray(i, i + 0x8000));
  return "gz:" + btoa(bin);
}

async function descomprimir(guardado) {
  if (!guardado.startsWith("gz:")) return guardado;
  const bin = atob(guardado.slice(3));
  const b = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) b[i] = bin.charCodeAt(i);
  const s = new Blob([b]).stream().pipeThrough(new DecompressionStream("gzip"));
  return await new Response(s).text();
}

/** El nombre público de la guía de una fuente (no dice cuál es). */
export async function codigoFuente(fuenteId) {
  const d = await crypto.subtle.digest("SHA-256", new TextEncoder().encode("fitotv-fuente|" + fuenteId));
  return [...new Uint8Array(d)].map((b) => b.toString(16).padStart(2, "0")).join("").slice(0, 16);
}

/**
 * POST /api/fuente/canales (con la sesión de la tele): el texto de la lista en el cuerpo y su firma en
 * «x-firma». Si la firma es la misma que ya está, no se vuelve a guardar. Contesta el código de su guía.
 */
export async function canalesDeFuente(req, env, u, now, { json, err, alGuardar }) {
  if (!u.cuenta_externa_id) return err("Tu cuenta no tiene Fuente.", 404);
  const c = await env.DB.prepare("SELECT fuente_id FROM cuentas_externas WHERE id = ?").bind(u.cuenta_externa_id).first();
  if (!c) return err("Tu cuenta no tiene Fuente.", 404);
  const codigo = await codigoFuente(c.fuente_id);
  const firma = String(req.headers.get("x-firma") || "").replace(/[^a-f0-9]/gi, "").slice(0, 64);
  if (Number(req.headers.get("content-length") || 0) > MAX) return err("La lista es demasiado grande.", 413);
  const antes = await env.DB.prepare("SELECT firma FROM fuente_canales WHERE fuente_id = ?").bind(c.fuente_id).first();
  if (firma && antes && antes.firma === firma) return json({ ok: true, codigo, igual: true });
  const texto = await req.text();
  if (texto.length > MAX || !texto.startsWith(CABEZA)) return err("Esa lista no se puede guardar.");
  // Nunca direcciones: si algo trae «://», no se guarda nada.
  if (texto.includes("://")) return err("Esa lista no se puede guardar.");
  let cuantos = 0;
  for (let i = texto.indexOf("\n"); i >= 0 && i < texto.length - 1; i = texto.indexOf("\n", i + 1)) {
    if (texto[i + 1] !== "#") cuantos++;
  }
  const guardado = await comprimir(texto);
  if (guardado.length > MAX_GUARDADO) return err("La lista es demasiado grande.", 413);
  await env.DB.prepare(
    "INSERT INTO fuente_canales (fuente_id, texto, firma, cuantos, subida) VALUES (?, ?, ?, ?, ?) " +
      "ON CONFLICT(fuente_id) DO UPDATE SET texto = excluded.texto, firma = excluded.firma, cuantos = excluded.cuantos, subida = excluded.subida",
  ).bind(c.fuente_id, guardado, firma, cuantos, now).run();
  // Lista nueva o cambiada: que GitHub arme su guía ya (sin esperar la vuelta de cada hora).
  if (alGuardar) {
    try {
      await alGuardar();
    } catch (e) {
      console.warn("guía de la fuente: no se pudo avisar a GitHub");
    }
  }
  return json({ ok: true, codigo, canales: cuantos });
}

/** GET /guias/fuentes.json (con el token de las guías): las listas de las fuentes y lo de «Corregir guía». */
export async function fuentesParaGuias(req, env, { json, err, igual }) {
  const auth = req.headers.get("authorization") || "";
  if (!env.GUIA_TOKEN || !igual(auth, `Bearer ${env.GUIA_TOKEN}`)) return err("No autorizado", 401);
  const rows = (await env.DB.prepare("SELECT fuente_id, texto, subida FROM fuente_canales").all()).results;
  const fuentes = [];
  for (const r of rows) fuentes.push({ codigo: await codigoFuente(r.fuente_id), subida: r.subida, texto: await descomprimir(r.texto) });
  const correcciones = (await env.DB.prepare("SELECT clave, alt, correr, cambiada FROM guias_corregidas WHERE alt != '' OR correr != 0").all()).results;
  return json({ fuentes, correcciones });
}
