// Prueba sin servidor del aviso a GitHub para rearmar las guías.
import { dispararGuias, guiasEnTareas } from "./src/guias.js";

const tabla = new Map();
const DB = {
  prepare(sql) {
    return {
      args: [],
      bind(...a) { this.args = a; return this; },
      async first() { return tabla.has(this.args[0]) ? { valor: tabla.get(this.args[0]) } : null; },
      async run() { tabla.set(this.args[0], this.args[1]); },
    };
  },
};
let llamadas = [];
const fakeFetch = async (url, init) => { llamadas.push({ url, init }); return { status: 204 }; };
let ok = 0;
function igual(a, b, txt) {
  if (a !== b) { console.error(`MAL ${txt}: ${a} != ${b}`); process.exit(1); }
  ok++;
}
const t0 = 1_800_000_000_000;
igual(await dispararGuias({ DB }, t0, 120000, fakeFetch), "sin-secreto", "sin secreto no hace nada");
igual(llamadas.length, 0, "sin secreto no llama");
const env = { DB, GUIAS_GITHUB: "token-de-prueba" };
igual(await dispararGuias(env, t0, 120000, fakeFetch), "ok", "primer cambio dispara");
igual(llamadas.length, 1, "una llamada");
igual(llamadas[0].url.endsWith("/workflows/guias-listas.yml/dispatches"), true, "flujo correcto");
igual(JSON.parse(llamadas[0].init.body).ref, "main", "rama main");
igual(llamadas[0].init.headers.authorization, "Bearer token-de-prueba", "lleva el token");
igual(await dispararGuias(env, t0 + 30_000, 120000, fakeFetch), "pendiente", "otro cambio al ratito queda pendiente");
igual(llamadas.length, 1, "no llama dos veces seguidas");
igual(await guiasEnTareas(env, t0 + 15 * 60_000, fakeFetch), "ok", "la tarea manda lo pendiente");
igual(llamadas.length, 2, "segunda llamada");
igual(await guiasEnTareas(env, t0 + 30 * 60_000, fakeFetch), "al-dia", "sin pendientes y hace 15 min: nada");
igual(await guiasEnTareas(env, t0 + 45 * 60_000, fakeFetch), "ok", "a los 30 min vuelve a armar");
const malFetch = async () => ({ status: 401 });
igual(await guiasEnTareas(env, t0 + 80 * 60_000, malFetch), "error-401", "token malo no truena");
console.log(`${ok} OK`);
