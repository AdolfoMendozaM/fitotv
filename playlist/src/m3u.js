// Arma la lista M3U de FitoTV. La usan el Worker fitotv-playlist y el botón "Exportar" del portal.

/**
 * Canales activos, por el orden de su categoría y luego el suyo. Los que no tienen categoría, al final.
 * Sin logo propio se usa el automático: el real del canal que encontró GitHub en otra lista o en su guía.
 */
export const SQL_ACTIVOS = `SELECT c.nombre, c.url, COALESCE(NULLIF(c.logo, ''), c.logo_auto) AS logo, c.tvg_id, c.pais, cat.nombre AS categoria
  FROM canales c LEFT JOIN categorias cat ON cat.id = c.categoria_id
  WHERE c.activo = 1
  ORDER BY CASE WHEN cat.orden IS NULL THEN 1 ELSE 0 END, cat.orden, c.orden, c.creado`;

/** Todo el catálogo (para exportar), en el mismo orden. */
export const SQL_TODOS = SQL_ACTIVOS.replace("WHERE c.activo = 1\n", "");

// Un salto de línea en un nombre metería renglones nuevos en la lista: se quitan siempre.
const linea = (s) => String(s ?? "").replace(/[\u0000-\u001f\u007f]+/g, " ").trim();
const atributo = (s) => linea(s).replace(/"/g, "'");

export function armarM3U(canales) {
  const out = ["#EXTM3U"];
  for (const c of canales) {
    const url = linea(c.url);
    if (!/^https?:\/\//i.test(url)) continue;
    const a = [`tvg-id="${atributo(c.tvg_id)}"`, `tvg-name="${atributo(c.nombre)}"`];
    if (c.logo) a.push(`tvg-logo="${atributo(c.logo)}"`);
    if (c.pais) a.push(`tvg-country="${atributo(c.pais)}"`);
    a.push(`group-title="${atributo(c.categoria || "Otros")}"`);
    out.push(`#EXTINF:-1 ${a.join(" ")},${linea(c.nombre)}`);
    out.push(url);
  }
  return out.join("\n") + "\n";
}

/** Compara sin dar pistas por el tiempo que tarda. */
export function igual(a, b) {
  a = String(a); b = String(b);
  let d = a.length ^ b.length;
  for (let i = 0; i < Math.max(a.length, b.length); i++) d |= (a.charCodeAt(i) || 0) ^ (b.charCodeAt(i) || 0);
  return d === 0;
}
