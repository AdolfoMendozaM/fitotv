// Pedirle a GitHub que vuelva a armar las guías (flujo guias-listas.yml), sin esperar a su reloj,
// que a veces se salta horas. Solo funciona si Fito guardó el secreto GUIAS_GITHUB en el portal
// (un token de GitHub con permiso de Actions en el repo fitotv). Sin él, todo sigue como antes.

const FLUJO = "https://api.github.com/repos/AdolfoMendozaM/fitotv/actions/workflows/guias-listas.yml/dispatches";

async function leer(env, clave) {
  const r = await env.DB.prepare("SELECT valor FROM ajustes WHERE clave = ?").bind(clave).first();
  return r ? Number(r.valor) || 0 : 0;
}

async function poner(env, clave, valor) {
  await env.DB.prepare("INSERT INTO ajustes (clave, valor) VALUES (?, ?) ON CONFLICT(clave) DO UPDATE SET valor = excluded.valor")
    .bind(clave, String(valor)).run();
}

/** Arma las guías ya, si la última vez fue hace más de [cada] ms. Si no toca todavía, queda pendiente. */
export async function dispararGuias(env, now = Date.now(), cada = 2 * 60_000, fetchFn = fetch) {
  if (!env.GUIAS_GITHUB) return "sin-secreto";
  const ultima = await leer(env, "guias_disparo");
  if (now - ultima < cada) {
    await poner(env, "guias_pendiente", now);
    return "pendiente";
  }
  await poner(env, "guias_disparo", now);
  await poner(env, "guias_pendiente", 0);
  try {
    const r = await fetchFn(FLUJO, {
      method: "POST",
      headers: {
        authorization: `Bearer ${env.GUIAS_GITHUB}`,
        accept: "application/vnd.github+json",
        "content-type": "application/json",
        "user-agent": "fitotv-portal",
        "x-github-api-version": "2022-11-28",
      },
      body: JSON.stringify({ ref: "main" }),
    });
    if (r.status !== 204) {
      console.warn(`guías: GitHub contestó ${r.status}`);
      return `error-${r.status}`;
    }
    return "ok";
  } catch (e) {
    console.warn("guías: no se pudo avisar a GitHub", e && e.message);
    return "error";
  }
}

/** En la tarea de cada 15 min: si quedó algo pendiente, o cada 30 min para tener la guía al día. */
export async function guiasEnTareas(env, now = Date.now(), fetchFn = fetch) {
  if (!env.GUIAS_GITHUB) return "sin-secreto";
  const pendiente = await leer(env, "guias_pendiente");
  const ultima = await leer(env, "guias_disparo");
  if (pendiente > ultima || now - ultima >= 29 * 60_000) return dispararGuias(env, now, 0, fetchFn);
  return "al-dia";
}
