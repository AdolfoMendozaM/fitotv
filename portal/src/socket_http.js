// Un GET corto por socket TCP, para los servidores con IP o puerto propio: Cloudflare no deja usar fetch()
// con esas direcciones, pero sí abrir un socket (connect). Solo para respuestas chicas como el JSON de la cuenta
// del proveedor (vencimiento, conexiones y estado): nunca video ni listas grandes.

import { connect } from "cloudflare:sockets";

const MAXIMO = 256 * 1024; // la cuenta del proveedor son unos cuantos KB
const CRLF2 = [13, 10, 13, 10];

function buscar(bytes, patron, desde = 0) {
  fuera: for (let i = desde; i <= bytes.length - patron.length; i++) {
    for (let j = 0; j < patron.length; j++) if (bytes[i + j] !== patron[j]) continue fuera;
    return i;
  }
  return -1;
}

function juntar(partes, total) {
  const todo = new Uint8Array(total);
  let o = 0;
  for (const p of partes) { todo.set(p, o); o += p.length; }
  return todo;
}

/** Quita los pedazos de «Transfer-Encoding: chunked» (en bytes). null si todavía no llega el final. */
function sinPedazos(bytes) {
  const out = [];
  let i = 0, total = 0;
  while (i < bytes.length) {
    const finLinea = buscar(bytes, [13, 10], i);
    if (finLinea < 0) return null;
    const tam = parseInt(new TextDecoder().decode(bytes.subarray(i, finLinea)).split(";")[0].trim(), 16);
    if (!Number.isFinite(tam)) return null;
    if (tam === 0) return juntar(out, total);
    const desde = finLinea + 2;
    if (desde + tam > bytes.length) return null;
    out.push(bytes.subarray(desde, desde + tam));
    total += tam;
    i = desde + tam + 2;
  }
  return null;
}

/**
 * GET [url] por socket. Contesta { status, ok, texto } o lanza un Error si no contesta a tiempo o no se entiende.
 * Las redirecciones no se siguen (como fetch con redirect: "manual").
 */
export async function getPorSocket(url, ms = 8000) {
  const x = new URL(url);
  const segura = x.protocol === "https:";
  const socket = connect(
    { hostname: x.hostname.replace(/^\[|\]$/g, ""), port: Number(x.port) || (segura ? 443 : 80) },
    { secureTransport: segura ? "on" : "off" },
  );
  let vencido = false;
  const reloj = setTimeout(() => { vencido = true; socket.close().catch(() => {}); }, ms);
  try {
    const w = socket.writable.getWriter();
    await w.write(new TextEncoder().encode(
      `GET ${x.pathname || "/"}${x.search} HTTP/1.1\r\nHost: ${x.host}\r\nUser-Agent: FitoTV\r\nAccept: application/json\r\nConnection: close\r\n\r\n`,
    ));
    w.releaseLock();
    const r = socket.readable.getReader();
    const partes = [];
    let total = 0, cuerpo = null;
    for (;;) {
      const { value, done } = await r.read();
      if (value) { partes.push(value); total += value.length; }
      if (total > MAXIMO) throw new Error("respuesta demasiado grande");
      const todo = juntar(partes, total);
      const fin = buscar(todo, CRLF2);
      if (fin >= 0) {
        const cabeza = new TextDecoder().decode(todo.subarray(0, fin));
        const resto = todo.subarray(fin + 4);
        const largo = Number(cabeza.match(/\r\ncontent-length:\s*(\d+)/i)?.[1]);
        if (/\r\ntransfer-encoding:\s*chunked/i.test(cabeza)) {
          const limpio = sinPedazos(resto);
          if (limpio) cuerpo = { cabeza, bytes: limpio };
        } else if (Number.isFinite(largo) && resto.length >= largo) {
          cuerpo = { cabeza, bytes: resto.subarray(0, largo) };
        } else if (done) {
          cuerpo = { cabeza, bytes: resto };
        }
      }
      if (cuerpo || done) break;
    }
    if (!cuerpo) throw new Error("respuesta incompleta");
    const status = Number(cuerpo.cabeza.match(/^HTTP\/\d(?:\.\d)? (\d{3})/)?.[1] || 0);
    if (!status) throw new Error("no contestó como servidor web");
    return { status, ok: status >= 200 && status < 300, texto: new TextDecoder().decode(cuerpo.bytes) };
  } catch (e) {
    throw new Error(vencido ? "no contestó a tiempo" : String(e?.message || e));
  } finally {
    clearTimeout(reloj);
    socket.close().catch(() => {});
  }
}
