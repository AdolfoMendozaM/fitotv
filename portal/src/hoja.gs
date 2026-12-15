/** @OnlyCurrentDoc */
// SAGA+ · Mis usuarios
// Este código llena esta hoja con tus usuarios de SAGA+ y se vuelve a llenar solo cada hora.
// Solo lee del portal: lo que cambies en la hoja no cambia el portal (tus «Notas» sí se quedan).
// Para conectarla: guarda (Ctrl+S o ⌘S) y dale ▶ Ejecutar con «conectar» elegido arriba.
// No compartas este código ni la hoja: traen la llave de tu portal y las contraseñas de las líneas.

const PORTAL = "__PORTAL__";
const LLAVE = "__LLAVE__";

/** Conecta la hoja: la llena ya y deja que se vuelva a llenar sola cada hora. */
function conectar() {
  ScriptApp.getProjectTriggers().forEach(function (t) {
    if (t.getHandlerFunction() === "actualizar") ScriptApp.deleteTrigger(t);
  });
  ScriptApp.newTrigger("actualizar").timeBased().everyHours(1).create();
  actualizar();
  SpreadsheetApp.getActive().toast("Listo: tu hoja se llena sola cada hora.", "SAGA+", 10);
}

/** El menú «SAGA+» de la hoja. */
function onOpen() {
  SpreadsheetApp.getUi().createMenu("SAGA+")
    .addItem("Actualizar ahora", "actualizar")
    .addItem("Abrir el portal", "abrirPortal")
    .addToUi();
}

function abrirPortal() {
  const html = HtmlService.createHtmlOutput('<p style="font:15px Arial;margin:8px 0"><a href="' + PORTAL + '" target="_blank" rel="noopener">Abrir el portal de SAGA+</a></p>')
    .setWidth(320).setHeight(70);
  SpreadsheetApp.getUi().showModalDialog(html, "SAGA+");
}

/** Pide los datos al portal y vuelve a pintar las 4 pestañas (tus notas se quedan). */
function actualizar() {
  const lock = LockService.getScriptLock();
  if (!lock.tryLock(60000)) return;
  try {
    const r = UrlFetchApp.fetch(PORTAL + "/hoja/datos", { headers: { Authorization: "Bearer " + LLAVE }, muteHttpExceptions: true });
    let d = null;
    try { d = JSON.parse(r.getContentText()); } catch (e) { d = null; }
    if (r.getResponseCode() !== 200 || !d || !d.usuarios) {
      const msg = (d && d.error) || "El portal no contestó (" + r.getResponseCode() + "). Se vuelve a intentar en una hora.";
      SpreadsheetApp.getActive().toast(msg, "SAGA+", 20);
      throw new Error(msg);
    }
    const ss = SpreadsheetApp.getActive();
    const notas = leerNotas(ss);
    const fallas = [];
    const pestanas = [["Resumen", pintarResumen, "#12707E"], ["Calendario", pintarCalendario, "#FFC53D"], ["Familia", pintarFamilia, "#8E9CFF"], ["Usuarios", pintarUsuarios, "#0A1747"]];
    pestanas.forEach(function (p, i) {
      try {
        const sh = pestana(ss, p[0], i);
        sh.setTabColor(p[2]);
        p[1](sh, d, notas, ss);
      } catch (e) {
        fallas.push(p[0] + ": " + e.message);
      }
    });
    quitarHojaVacia(ss);
    PropertiesService.getDocumentProperties().setProperty("notas", JSON.stringify(notas));
    if (fallas.length) throw new Error("No se pudo pintar " + fallas.join(" · "));
  } finally {
    lock.releaseLock();
  }
}

// ---------------------------------------------------------------- colores y letra

const LETRA = "Plus Jakarta Sans";
const C = {
  fondo: "#F6F8FC", blanco: "#FFFFFF", tinta: "#0A1747", suave: "#5B6890", tenue: "#8A95BC", borde: "#E3E7F0", linea: "#EEF1F8",
  aqua: "#6FE3D0", aquaO: "#12A592", azul: "#12707E", lila: "#8E9CFF", nota: "#E6F7F3",
};
const TONO = {
  rojo: { t: "#B42318", f: "#FDE5E3", b: "#F05252" },
  amarillo: { t: "#9A6500", f: "#FFF3D6", b: "#FFC53D" },
  verde: { t: "#0B7A5F", f: "#E3F7F1", b: "#3ECFB2" },
  azul: { t: "#4F5BD5", f: "#ECEEFD", b: "#8E9CFF" },
  gris: { t: "#5B6890", f: "#ECEEF6", b: "#9AA3C0" },
  baja: { t: "#8A93B0", f: "#F1F2F6", b: "#C3C8D8" },
};
const KPI = {
  verde: ["#E3F7F1", "#0B7A5F"], amarillo: ["#FFF3D6", "#9A6500"], rojo: ["#FDE5E3", "#B42318"], lila: ["#ECEEFD", "#4F5BD5"], morado: ["#F0EBFD", "#6E4BD8"],
  blanco: ["#FFFFFF", "#0A1747"], blanco_amarillo: ["#FFFFFF", "#9A6500"], blanco_verde: ["#FFFFFF", "#0B7A5F"], blanco_morado: ["#FFFFFF", "#6E4BD8"],
};
const CHIP = {
  vencio: ["#FDD8D5", "#B42318"], semana: ["#FFE7A3", "#7A5200"], despues: ["#C9F2E8", "#0B6B57"], prueba: ["#D7F5EF", "#0B6B57"], linea: ["#DDE2FF", "#3B47B0"],
};
const MEDALLA = ["#FFC53D", "#C9D3E6", "#E8A87C", "#EEF0F6", "#EEF0F6"];

// ---------------------------------------------------------------- ayudantes

/** Texto con partes de distinto estilo: [["texto", {b, s, c, f, x, link}], …] */
function rt(partes) {
  const texto = partes.map(function (p) { return p[0]; }).join("");
  const v = SpreadsheetApp.newRichTextValue().setText(texto);
  let i = 0;
  partes.forEach(function (p) {
    const t = p[0], e = p[1];
    if (t.length && e) {
      const st = SpreadsheetApp.newTextStyle();
      if (e.b != null) st.setBold(!!e.b);
      if (e.s) st.setFontSize(e.s);
      if (e.c) st.setForegroundColor(e.c);
      if (e.f) st.setFontFamily(e.f);
      if (e.x) st.setStrikethrough(true);
      v.setTextStyle(i, i + t.length, st.build());
      if (e.link) v.setLinkUrl(i, i + t.length, e.link);
    }
    i += t.length;
  });
  return v.build();
}

/** Una caja: junta las celdas, le pone fondo, borde y su texto. */
function caja(sh, fila, col, filas, cols, o) {
  o = o || {};
  const g = sh.getRange(fila, col, filas, cols);
  if (filas > 1 || cols > 1) g.merge();
  if (o.bg) g.setBackground(o.bg);
  if (o.borde) g.setBorder(true, true, true, true, null, null, o.borde, SpreadsheetApp.BorderStyle.SOLID);
  const c = g.getCell(1, 1);
  if (o.rt) c.setRichTextValue(o.rt);
  else if (o.texto != null) c.setValue(String(o.texto));
  if (o.s) g.setFontSize(o.s);
  if (o.b) g.setFontWeight("bold");
  if (o.c) g.setFontColor(o.c);
  g.setHorizontalAlignment(o.h || "left");
  g.setVerticalAlignment(o.v || "middle");
  g.setWrapStrategy(o.wrap ? SpreadsheetApp.WrapStrategy.WRAP : SpreadsheetApp.WrapStrategy.CLIP);
  return g;
}

/** Barrita (de 0 a 1) dibujada en la celda. */
function barrita(sh, fila, col, cols, valor, color, fondo) {
  const g = sh.getRange(fila, col, 1, cols);
  if (cols > 1) g.merge();
  g.setBackground(fondo || C.linea);
  const c = g.getCell(1, 1);
  c.setNumberFormat("0.00");
  const v = Math.max(0, Math.min(1, Number(valor) || 0));
  if (v > 0) c.setFormula('=SPARKLINE(' + v + ',{"charttype","bar";"max",1;"color1","' + color + '"})');
}

/** La pestaña [nombre] en su lugar, ya en blanco (sin celdas juntas, gráficas ni formato). */
function pestana(ss, nombre, pos) {
  let sh = ss.getSheetByName(nombre);
  if (!sh) sh = ss.insertSheet(nombre, pos);
  if (sh.getIndex() !== pos + 1) {
    ss.setActiveSheet(sh);
    ss.moveActiveSheet(pos + 1);
  }
  sh.getCharts().forEach(function (c) { sh.removeChart(c); });
  sh.setFrozenRows(0);
  sh.setFrozenColumns(0);
  sh.getRange(1, 1, sh.getMaxRows(), sh.getMaxColumns()).breakApart();
  sh.clear();
  return sh;
}

/** Deja la pestaña con [filas] × [cols] celdas, con el fondo y la letra de base. */
function tamano(sh, filas, cols, fondo) {
  if (sh.getMaxColumns() < cols) sh.insertColumnsAfter(sh.getMaxColumns(), cols - sh.getMaxColumns());
  if (sh.getMaxColumns() > cols) sh.deleteColumns(cols + 1, sh.getMaxColumns() - cols);
  if (sh.getMaxRows() < filas) sh.insertRowsAfter(sh.getMaxRows(), filas - sh.getMaxRows());
  if (sh.getMaxRows() > filas) sh.deleteRows(filas + 1, sh.getMaxRows() - filas);
  const g = sh.getRange(1, 1, filas, cols);
  g.setNumberFormat("@").setFontFamily(LETRA).setFontSize(10).setFontColor(C.tinta).setVerticalAlignment("middle");
  if (fondo) g.setBackground(fondo);
}

/** El encabezado con el logo, el título y cuándo se actualizó. */
function encabezado(sh, colLogo, colTitulo, colFin, titulo, sub) {
  sh.setRowHeight(1, 18);
  sh.setRowHeight(2, 30);
  sh.setRowHeight(3, 24);
  sh.setRowHeight(4, 22);
  sh.setRowHeight(5, 22);
  caja(sh, 2, colLogo, 3, colTitulo - colLogo, {
    rt: rt([["S Λ G Λ", { s: 26, c: C.tinta, f: "Roboto" }], ["+", { s: 18, c: C.aquaO, b: true, f: "Roboto" }]]),
  });
  caja(sh, 2, colTitulo, 2, colFin - colTitulo + 1, { texto: titulo, s: 20, b: true, v: "bottom" });
  caja(sh, 4, colTitulo, 1, colFin - colTitulo + 1, { texto: sub, s: 10, c: C.suave, v: "top" });
}

/** Título de una sección: «Pendientes de hoy  lo que conviene hacer». */
function seccion(sh, fila, col, cols, titulo, sub) {
  caja(sh, fila, col, 1, cols, { rt: rt([[titulo, { b: true, s: 13, c: C.tinta }], [sub ? "   " + sub : "", { s: 9, c: C.suave }]]), v: "bottom" });
}

function marco(sh, fila, col, filas, cols) {
  sh.getRange(fila, col, filas, cols).setBackground(C.blanco)
    .setBorder(true, true, true, true, null, null, C.borde, SpreadsheetApp.BorderStyle.SOLID);
}
function rayaAbajo(sh, fila, col, cols) {
  sh.getRange(fila, col, 1, cols).setBorder(null, null, true, null, null, null, C.linea, SpreadsheetApp.BorderStyle.SOLID);
}

/** Una tabla chiquita: encabezado y filas, cada columna con su rango de celdas. */
function tabla(sh, fila, cols, cabeza, filas, total) {
  const anchoTotal = cols[cols.length - 1][1] - cols[0][0] + 1;
  marco(sh, fila, cols[0][0], total + 1, anchoTotal);
  cabeza.forEach(function (t, i) {
    caja(sh, fila, cols[i][0], 1, cols[i][1] - cols[i][0] + 1, { texto: t, s: 9, b: true, c: C.suave });
  });
  rayaAbajo(sh, fila, cols[0][0], anchoTotal);
  if (typeof filas === "string") {
    caja(sh, fila + 1, cols[0][0], 1, anchoTotal, { texto: filas, s: 10, c: C.suave });
    return;
  }
  filas.forEach(function (f, j) {
    f.forEach(function (celda, i) {
      const o = typeof celda === "object" && celda !== null && !celda.getText ? celda : { texto: celda };
      caja(sh, fila + 1 + j, cols[i][0], 1, cols[i][1] - cols[i][0] + 1, Object.assign({ s: 10 }, o));
    });
    if (j < filas.length - 1) rayaAbajo(sh, fila + 1 + j, cols[0][0], anchoTotal);
  });
}

/** Una gráfica con sus datos en la pestaña escondida «SAGA+ datos». */
function datosGrafica(ss, nombre, filas) {
  let sh = ss.getSheetByName("SAGA+ datos");
  if (!sh) {
    sh = ss.insertSheet("SAGA+ datos");
    sh.hideSheet();
  }
  const fila = { semana: 1, donde: 12, meses: 23 }[nombre];
  sh.getRange(fila, 1, 10, 4).clear();
  sh.getRange(fila, 1, filas.length, filas[0].length).setValues(filas);
  return sh.getRange(fila, 1, filas.length, filas[0].length);
}

function quitarHojaVacia(ss) {
  ss.getSheets().forEach(function (sh) {
    if (/^(Hoja|Sheet)\s?1$/.test(sh.getName()) && sh.getLastRow() === 0 && sh.getLastColumn() === 0 && ss.getSheets().length > 2) ss.deleteSheet(sh);
  });
}

/** Tus notas de la pestaña Usuarios (por usuario de SAGA+), para volver a ponerlas. */
function leerNotas(ss) {
  const sh = ss.getSheetByName("Usuarios");
  const out = {};
  if (!sh || sh.getLastRow() < 3) {
    try { return JSON.parse(PropertiesService.getDocumentProperties().getProperty("notas") || "{}"); } catch (e) { return out; }
  }
  const v = sh.getRange(2, 1, sh.getLastRow() - 1, sh.getLastColumn()).getDisplayValues();
  const cu = v[0].indexOf("Usuario SAGA+"), cn = v[0].indexOf("Notas");
  if (cu < 0 || cn < 0) return out;
  for (let i = 1; i < v.length; i++) {
    if (v[i][cu] && String(v[i][cn]).trim()) out[v[i][cu]] = String(v[i][cn]).trim();
  }
  return out;
}

const corto = function (t, n) { t = String(t || ""); return t.length > n ? t.slice(0, n - 1) + "…" : t; };

// ---------------------------------------------------------------- Resumen

// Columnas: margen, 3 tarjetas a la izquierda (4 columnas cada una, con un huequito entre ellas),
// un hueco en medio y otras 3 a la derecha.
const R = { izq: [2, 15], der: [17, 30], cols: 31 };
const TARJ = [[2, 5], [7, 10], [12, 15], [17, 20], [22, 25], [27, 30]];

function pintarResumen(sh, d, notas, ss) {
  const r = d.resumen;
  const pend = r.pendientes.length;
  const nPend = Math.max(pend, 6);
  const nTabla = Math.max(r.por_renovar.length, r.lineas.length, 1);
  const nSin = Math.max(r.sin_ver.length + 1, 6);
  // Las filas de cada parte.
  const f = {};
  f.kpi1 = 6; f.kpi2 = 10; f.tit1 = 14; f.pend = 15;
  f.tit2 = f.pend + nPend + 1; f.tabla = f.tit2 + 1;
  f.tit3 = f.tabla + nTabla + 2; f.top = f.tit3 + 1;
  f.tit4 = f.top + 5 + 1; f.abajo = f.tit4 + 1;
  f.nota = f.abajo + nSin + 1;
  const total = f.nota + 2;
  tamano(sh, total, R.cols, C.fondo);
  sh.setHiddenGridlines(true);
  sh.setColumnWidth(1, 24);
  for (let c = 2; c <= 30; c++) sh.setColumnWidth(c, 54);
  [6, 11, 21, 26].forEach(function (c) { sh.setColumnWidth(c, 10); });
  sh.setColumnWidth(16, 16);
  sh.setColumnWidth(31, 24);
  sh.setRowHeights(6, total - 5, 26);

  encabezado(sh, 2, 6, 30, "¡Hola, Fito! Así van tus usuarios", d.fecha_txt + " · se actualizó a las " + d.hora_txt + " y se vuelve a llenar cada hora");

  // Las 12 tarjetas.
  [f.kpi1, f.kpi2].forEach(function (fila, k) {
    sh.setRowHeights(fila, 3, 24);
    sh.setRowHeight(fila + 3, 10);
    for (let i = 0; i < 6; i++) {
      const t = r.cards[k * 6 + i];
      if (!t) continue;
      const tono = KPI[t.tono] || KPI.blanco;
      caja(sh, fila, TARJ[i][0], 3, TARJ[i][1] - TARJ[i][0] + 1, {
        bg: tono[0], borde: tono[0] === C.blanco ? C.borde : null, wrap: true,
        rt: rt([["  " + t.num, { b: true, s: 22, c: tono[1] }], ["  " + t.label + "\n", { b: true, s: 10, c: C.tinta }], ["   " + t.sub, { s: 9, c: C.suave }]]),
      });
    }
  });
  sh.setRowHeight(f.kpi2 + 3, 24);

  // Pendientes de hoy y Cómo va la semana.
  sh.setRowHeight(f.tit1, 30);
  seccion(sh, f.tit1, 2, 14, "Pendientes de hoy", "lo que conviene hacer");
  seccion(sh, f.tit1, 17, 14, "Cómo va la semana", "usuarios que vieron algo cada día");
  sh.setRowHeights(f.pend, nPend, 46);
  marco(sh, f.pend, 2, nPend, 14);
  marco(sh, f.pend, 17, nPend, 14);
  const colorCuadro = { rojo: "#B42318", amarillo: "#9A6500", verde: "#12707E", gris: "#5B6890" };
  if (!pend) {
    caja(sh, f.pend, 2, 1, 14, { rt: rt([["   Todo al día: hoy no hay pendientes.", { b: true, s: 11, c: TONO.verde.t }]]) });
  }
  r.pendientes.forEach(function (p, i) {
    const nota = notas[p.usuario];
    let det = p.detalle;
    if (nota) det = p.pausa ? "Está en pausa: " + nota : det + " · " + nota;
    caja(sh, f.pend + i, 2, 1, 1, { texto: "☐", s: 16, c: colorCuadro[p.tono] || C.suave, h: "center" });
    caja(sh, f.pend + i, 3, 1, 13, { wrap: true, rt: rt([[corto(p.titulo, 70) + "\n", { b: true, s: 11, c: C.tinta }], [corto(det, 90), { s: 9, c: C.suave }]]) });
    if (i < nPend - 1) rayaAbajo(sh, f.pend + i, 2, 14);
  });
  const sem = datosGrafica(ss, "semana", [["Día", "Usuarios"]].concat(r.semana.map(function (x) { return [x.dia, x.n]; })));
  sh.insertChart(sh.newChart().setChartType(Charts.ChartType.AREA).addRange(sem).setNumHeaders(1)
    .setPosition(f.pend, 17, 10, 8)
    .setOption("width", 648).setOption("height", nPend * 46 - 16)
    .setOption("legend", { position: "none" })
    .setOption("colors", [C.aquaO]).setOption("areaOpacity", 0.18).setOption("lineWidth", 3).setOption("pointSize", 8)
    .setOption("backgroundColor", C.blanco)
    .setOption("chartArea", { left: 36, top: 24, width: "90%", height: "72%" })
    .setOption("vAxis", { minValue: 0, gridlines: { color: C.linea }, textStyle: { color: C.tenue, fontSize: 10 } })
    .setOption("hAxis", { textStyle: { color: C.suave, fontSize: 11 } })
    .setOption("series", { 0: { dataLabel: "value" } })
    .build());

  // Por renovar y Vencimiento de la línea.
  sh.setRowHeight(f.tit2, 34);
  seccion(sh, f.tit2, 2, 14, "Por renovar", "próximos 30 días");
  seccion(sh, f.tit2, 17, 14, "Vencimiento " + d.proveedor, "próximos 7 días");
  sh.setRowHeights(f.tabla, nTabla + 1, 30);
  const chip = function (t, tono) {
    if (!tono) return { texto: t, s: 10, c: C.suave };
    return { texto: t, s: 9, b: true, c: TONO[tono].t, bg: TONO[tono].f, h: "center" };
  };
  tabla(sh, f.tabla, [[2, 5], [6, 9], [10, 12], [13, 15]], ["Nombre", "Vence", "Faltan", "WhatsApp"],
    r.por_renovar.length ? r.por_renovar.map(function (x) { return [{ texto: x.nombre, b: true }, x.vence, chip(x.faltan, x.tono), x.whatsapp]; })
      : "Nadie vence en los próximos 30 días.", nTabla);
  tabla(sh, f.tabla, [[17, 20], [21, 24], [25, 27], [28, 30]], ["Usuario " + d.proveedor, "Vence", "Faltan", "Es de"],
    r.lineas.length ? r.lineas.map(function (x) { return [x.usuario, x.vence, chip(x.faltan, x.tono), x.de]; })
      : "Ninguna vence en los próximos 7 días.", nTabla);

  // Lo más visto y Dónde ven.
  sh.setRowHeight(f.tit3 - 1, 24);
  sh.setRowHeight(f.tit3, 34);
  seccion(sh, f.tit3, 2, 14, "Lo más visto esta semana", "pelis y series");
  seccion(sh, f.tit3, 17, 14, "Dónde ven", r.teles_total + (r.teles_total === 1 ? " tele conectada" : " teles conectadas"));
  sh.setRowHeights(f.top, 5, 40);
  marco(sh, f.top, 2, 5, 14);
  marco(sh, f.top, 17, 5, 14);
  const maxTop = r.top.length ? r.top[0].n : 1;
  if (!r.top.length) caja(sh, f.top, 3, 1, 12, { texto: "Todavía nadie ha visto pelis o series esta semana.", c: C.suave });
  r.top.forEach(function (t, i) {
    const fila = f.top + i;
    caja(sh, fila, 2, 1, 1, { texto: String(i + 1), b: true, s: 10, bg: MEDALLA[i], h: "center" });
    caja(sh, fila, 3, 1, 5, { texto: "  " + corto(t.titulo, 26), b: true, s: 11 });
    barrita(sh, fila, 8, 6, t.n / maxTop, C.aqua, C.linea);
    caja(sh, fila, 14, 1, 2, { texto: t.n + (t.n === 1 ? " perfil" : " perfiles"), s: 9, c: C.suave, h: "right" });
    if (i < 4) rayaAbajo(sh, fila, 2, 14);
  });
  const conTeles = r.donde.filter(function (x) { return x.n > 0; });
  if (conTeles.length) {
    const dd = datosGrafica(ss, "donde", [["Dónde", "Teles"]].concat(conTeles.map(function (x) { return [x.nombre, x.n]; })));
    sh.insertChart(sh.newChart().setChartType(Charts.ChartType.PIE).addRange(dd).setNumHeaders(1)
      .setPosition(f.top, 17, 30, 6)
      .setOption("width", 200).setOption("height", 188)
      .setOption("legend", { position: "none" }).setOption("pieSliceText", "none")
      .setOption("colors", conTeles.map(function (x) { return x.color; }))
      .setOption("pieSliceBorderColor", C.blanco).setOption("backgroundColor", C.blanco)
      .setOption("chartArea", { left: 6, top: 6, width: "94%", height: "94%" })
      .build());
  }
  r.donde.forEach(function (x, i) {
    const fila = f.top + i;
    caja(sh, fila, 23, 1, 1, { texto: "■", s: 14, c: x.color, h: "right" });
    caja(sh, fila, 24, 1, 5, { texto: "  " + x.nombre, s: 11 });
    caja(sh, fila, 29, 1, 2, { texto: String(x.n) + "  ", b: true, s: 11, h: "right" });
  });

  // Altas y renovaciones, y los que llevan más de 14 días sin ver.
  sh.setRowHeight(f.tit4 - 1, 24);
  sh.setRowHeight(f.tit4, 34);
  seccion(sh, f.tit4, 2, 14, "Altas y renovaciones", "por mes");
  seccion(sh, f.tit4, 17, 14, "Llevan más de 14 días sin ver", "");
  sh.setRowHeights(f.abajo, nSin, 34);
  marco(sh, f.abajo, 2, nSin, 14);
  const ms = datosGrafica(ss, "meses", [["Mes", "Altas", "Renovaciones"]].concat(r.meses.map(function (x) { return [x.mes, x.altas, x.renov]; })));
  sh.insertChart(sh.newChart().setChartType(Charts.ChartType.COLUMN).addRange(ms).setNumHeaders(1)
    .setPosition(f.abajo, 2, 10, 8)
    .setOption("width", 648).setOption("height", nSin * 34 - 16)
    .setOption("legend", { position: "top", alignment: "start", textStyle: { color: C.suave, fontSize: 10 } })
    .setOption("colors", [C.aqua, C.lila]).setOption("backgroundColor", C.blanco)
    .setOption("chartArea", { left: 30, top: 34, width: "92%", height: "70%" })
    .setOption("vAxis", { minValue: 0, gridlines: { color: C.linea }, textStyle: { color: C.tenue, fontSize: 10 } })
    .setOption("hAxis", { textStyle: { color: C.suave, fontSize: 11 } })
    .setOption("bar", { groupWidth: "55%" })
    .build());
  tabla(sh, f.abajo, [[17, 20], [21, 24], [25, 27], [28, 30]], ["Nombre", "Último uso", "Vence", "WhatsApp"],
    r.sin_ver.length ? r.sin_ver.map(function (x) { return [{ texto: x.nombre, b: true }, x.ultimo, x.vence, x.whatsapp]; })
      : "Nadie: todos han visto algo en estos 14 días.", nSin - 1);

  // La frase de abajo.
  sh.setRowHeight(f.nota - 1, 24);
  sh.setRowHeight(f.nota, 44);
  caja(sh, f.nota, 2, 1, 29, { bg: C.nota, rt: rt([["   ♥  ", { s: 12, c: C.azul }], [r.nota, { s: 11, c: "#0D5560", b: true }]]) });
}

// ---------------------------------------------------------------- Calendario

function pintarCalendario(sh, d) {
  const k = d.calendario;
  const semanas = Math.ceil((k.offset + k.dias) / 7);
  const filaCal = 8;                 // primera semana
  const porSemana = 4;               // número + 3 renglones
  const finCal = filaCal + semanas * porSemana - 1;
  const nLista = Math.max(k.semana.length, 1);
  const filaSig = 8 + nLista + 2;
  const nSig = Math.max(k.siguiente.filas.length, 1);
  const total = Math.max(finCal, filaSig + 1 + nSig) + 3;
  tamano(sh, total, 13, C.fondo);
  sh.setHiddenGridlines(true);
  sh.setColumnWidth(1, 24);
  for (let c = 2; c <= 8; c++) sh.setColumnWidth(c, 132);
  sh.setColumnWidth(9, 22);
  sh.setColumnWidth(10, 70);
  sh.setColumnWidths(11, 2, 150);
  sh.setColumnWidth(13, 24);
  sh.setRowHeights(6, total - 5, 26);
  encabezado(sh, 2, 4, 12, "Calendario de vencimientos", "Quién vence cada día · se actualizó " + d.fecha_txt.toLowerCase() + " a las " + d.hora_txt);

  sh.setRowHeight(6, 40);
  caja(sh, 6, 2, 1, 3, { texto: k.titulo, s: 17, b: true, v: "bottom" });
  const ley = [["■ ", { c: "#F6B3AC" }], ["Ya venció   ", { c: C.suave }], ["■ ", { c: "#FFD866" }], ["Esta semana   ", { c: C.suave }],
    ["■ ", { c: "#9BE6D5" }], ["Más adelante   ", { c: C.suave }], ["■ ", { c: "#B9C2FF" }], [d.proveedor, { c: C.suave }]];
  caja(sh, 6, 5, 1, 4, { rt: rt(ley), s: 9, h: "right", v: "bottom" });
  caja(sh, 6, 10, 1, 3, { texto: "Esta semana", s: 13, b: true, v: "bottom" });

  // Días de la semana.
  ["lun", "mar", "mié", "jue", "vie", "sáb", "dom"].forEach(function (n, i) {
    caja(sh, 7, 2 + i, 1, 1, { texto: " " + n, s: 9, c: C.suave, v: "bottom" });
  });
  sh.getRange(7, 2, 1, 7).setBorder(null, null, true, null, null, null, C.tinta, SpreadsheetApp.BorderStyle.SOLID_MEDIUM);

  // Los días.
  const porDia = {};
  k.eventos.forEach(function (e) { (porDia[e.dia] = porDia[e.dia] || []).push(e); });
  for (let s = 0; s < semanas; s++) {
    for (let i = 0; i < 7; i++) {
      const dia = s * 7 + i - k.offset + 1;
      const fila = filaCal + s * porSemana, col = 2 + i;
      const bloque = sh.getRange(fila, col, porSemana, 1);
      if (dia < 1 || dia > k.dias) {
        bloque.setBackground("#EEF1F8").setBorder(true, true, true, true, null, null, C.borde, SpreadsheetApp.BorderStyle.SOLID);
        continue;
      }
      const hoy = dia === k.hoy;
      bloque.setBackground(hoy ? "#F0FAF8" : C.blanco);
      caja(sh, fila, col, 1, 1, hoy ? { texto: " " + dia + " ", b: true, s: 11, c: C.blanco, bg: C.azul } : { texto: " " + dia, b: true, s: 11 });
      const evs = porDia[dia] || [];
      const cuantos = evs.length > 3 ? 2 : evs.length;
      for (let j = 0; j < cuantos; j++) {
        const ch = CHIP[evs[j].tono] || CHIP.despues;
        caja(sh, fila + 1 + j, col, 1, 1, { texto: " " + evs[j].texto, s: 9, b: true, c: ch[1], bg: ch[0] });
      }
      if (evs.length > 3) caja(sh, fila + 3, col, 1, 1, { texto: " +" + (evs.length - 2) + " más", s: 9, b: true, c: C.suave });
      bloque.setBorder(true, true, true, true, null, null, hoy ? C.azul : C.borde, hoy ? SpreadsheetApp.BorderStyle.SOLID_THICK : SpreadsheetApp.BorderStyle.SOLID);
    }
  }

  // Esta semana.
  marco(sh, 8, 10, nLista, 3);
  if (!k.semana.length) caja(sh, 8, 10, 1, 3, { texto: "  Nadie vence esta semana.", c: C.suave });
  k.semana.forEach(function (x, i) {
    const ch = CHIP[x.tono] || CHIP.despues;
    caja(sh, 8 + i, 10, 1, 1, { texto: x.chip, s: 9, b: true, c: ch[1], bg: ch[0], h: "center" });
    caja(sh, 8 + i, 11, 1, 2, { rt: rt([["  " + corto(x.titulo, 38), { b: true, s: 10, c: C.tinta }], ["  " + x.sub, { s: 9, c: C.suave }]]) });
    if (i < nLista - 1) rayaAbajo(sh, 8 + i, 10, 3);
  });

  // El mes que sigue.
  caja(sh, filaSig, 10, 1, 3, { texto: k.siguiente.titulo, s: 13, b: true, v: "bottom" });
  marco(sh, filaSig + 1, 10, nSig, 3);
  if (!k.siguiente.filas.length) caja(sh, filaSig + 1, 10, 1, 3, { texto: "  Nadie vence ese mes.", c: C.suave });
  k.siguiente.filas.forEach(function (x, i) {
    caja(sh, filaSig + 1 + i, 10, 1, 2, { texto: "  " + x.nombre, b: true });
    caja(sh, filaSig + 1 + i, 12, 1, 1, { texto: x.fecha + "  ", c: C.suave, h: "right" });
    if (i < nSig - 1) rayaAbajo(sh, filaSig + 1 + i, 10, 3);
  });
}

// ---------------------------------------------------------------- Familia

function pintarFamilia(sh, d, notas) {
  const fam = d.familia;
  const porFila = 4, alto = 9;      // filas de cada tarjeta
  const filas = Math.max(Math.ceil(fam.tarjetas.length / porFila), 1);
  const inicio = 7;
  const filaResumen = inicio + filas * (alto + 1) + 1;
  const total = filaResumen + 2;
  const cols = 2 + porFila * 5;      // margen + 4 tarjetas (4 columnas y un hueco) + margen
  tamano(sh, total, cols, C.fondo);
  sh.setHiddenGridlines(true);
  sh.setColumnWidth(1, 24);
  for (let t = 0; t < porFila; t++) {
    const c = 2 + t * 5;
    sh.setColumnWidth(c, 54);
    sh.setColumnWidth(c + 1, 124);
    sh.setColumnWidth(c + 2, 66);
    sh.setColumnWidth(c + 3, 72);
    sh.setColumnWidth(c + 4, t < porFila - 1 ? 14 : 24);
  }
  encabezado(sh, 2, 4, 12, "Tus usuarios en SAGA+", "Cada tarjeta es un usuario · se actualizó " + d.fecha_txt.toLowerCase() + " a las " + d.hora_txt);
  const ley = [["■ ", { c: TONO.rojo.b }], ["Venció   ", { c: C.suave }], ["■ ", { c: TONO.amarillo.b }], ["Vence pronto   ", { c: C.suave }],
    ["■ ", { c: TONO.verde.b }], ["Al día   ", { c: C.suave }], ["■ ", { c: TONO.azul.b }], ["En prueba   ", { c: C.suave }], ["■ ", { c: TONO.gris.b }], ["En pausa", { c: C.suave }]];
  caja(sh, 3, 13, 1, cols - 13, { rt: rt(ley), s: 9, h: "right", v: "bottom" });
  sh.setRowHeight(6, 8);

  if (!fam.tarjetas.length) caja(sh, inicio, 2, 1, 8, { texto: "Todavía no tienes usuarios.", c: C.suave });
  fam.tarjetas.forEach(function (t, i) {
    const fila = inicio + Math.floor(i / porFila) * (alto + 1);
    const col = 2 + (i % porFila) * 5;
    const tono = TONO[t.tono] || TONO.verde;
    sh.setRowHeight(fila, 5);
    sh.setRowHeight(fila + 1, 12);
    sh.setRowHeight(fila + 2, 22);
    sh.setRowHeight(fila + 3, 20);
    sh.setRowHeight(fila + 4, 12);
    sh.setRowHeight(fila + 5, 9);
    sh.setRowHeight(fila + 6, 14);
    sh.setRowHeight(fila + 7, 22);
    sh.setRowHeight(fila + 8, 10);
    sh.setRowHeight(fila + alto, 16);
    sh.getRange(fila, col, alto, 4).setBackground(C.blanco)
      .setBorder(true, true, true, true, null, null, C.borde, SpreadsheetApp.BorderStyle.SOLID);
    caja(sh, fila, col, 1, 4, { bg: tono.b });
    caja(sh, fila + 2, col, 2, 1, { texto: t.inicial, s: 15, b: true, c: tono.t, bg: tono.f, h: "center" });
    caja(sh, fila + 2, col + 1, 1, 3, { texto: "  " + corto(t.nombre, 24), s: 12, b: true, v: "bottom" });
    let sub = t.sub;
    if (t.pausa && notas[t.usuario]) sub += " · " + corto(notas[t.usuario], 22);
    caja(sh, fila + 3, col + 1, 1, 3, { texto: "  " + sub, s: 9, b: true, c: tono.t, v: "top" });
    barrita(sh, fila + 5, col, 4, t.barra, tono.b, "#EEF1F8");
    caja(sh, fila + 7, col, 1, 2, { texto: " " + t.pie, s: 9, c: C.suave });
    caja(sh, fila + 7, col + 2, 1, 2, { texto: t.teles + " ", s: 9, c: C.suave, h: "right" });
  });

  sh.setRowHeight(filaResumen - 1, 24);
  sh.setRowHeight(filaResumen, 40);
  sh.getRange(filaResumen, 2, 1, cols - 2).setBorder(true, null, null, null, null, null, C.borde, SpreadsheetApp.BorderStyle.SOLID);
  caja(sh, filaResumen, 2, 1, 11, { texto: fam.resumen, s: 11, b: true });
  caja(sh, filaResumen, 13, 1, cols - 13, { texto: "La barrita es cuánto le queda de su mes", s: 9, c: C.suave, h: "right" });
}

// ---------------------------------------------------------------- Usuarios

function pintarUsuarios(sh, d, notas) {
  const P = d.proveedor;
  const cab = ["Nombre", "Usuario SAGA+", "Estado", "Vence", "Hora", "Faltan", "Teles", "Último uso", "WhatsApp", "Fuente",
    "Usuario " + P, "Contraseña " + P, "Vencimiento " + P, "Hora", "Alta", "Portal", "Notas"];
  const anchos = [150, 122, 108, 100, 58, 82, 60, 104, 110, 130, 130, 150, 140, 58, 92, 80, 220];
  const n = d.usuarios.length;
  const total = Math.max(n + 2 + 20, 40);
  tamano(sh, total, cab.length, null);
  sh.setHiddenGridlines(false);
  anchos.forEach(function (a, i) { sh.setColumnWidth(i + 1, a); });
  sh.getRange(1, 1, total, cab.length).setFontFamily("Arial");
  sh.setRowHeight(1, 30);
  sh.setRowHeights(2, total - 1, 26);

  // Renglón 1: qué es y cuándo se actualizó (la columna A va aparte: está fija y no se puede juntar con las demás).
  caja(sh, 1, 1, 1, 1, { rt: rt([["  Mis usuarios de SAGA+", { b: true, s: 10, c: C.tinta }]]) });
  caja(sh, 1, 2, 1, cab.length - 1, {
    rt: rt([["·  se actualizó el " + d.fecha_txt.toLowerCase() + " a las " + d.hora_txt + "  ·  se actualiza sola cada hora  ·  lo que escribas en «Notas» se queda  ·  ", { s: 9, c: C.suave }],
      ["tiene contraseñas: no la compartas", { b: true, s: 9, c: TONO.rojo.t }]]),
  });

  // Encabezado.
  const h = sh.getRange(2, 1, 1, cab.length);
  h.setValues([cab]).setBackground(C.tinta).setFontColor(C.blanco).setFontWeight("bold").setFontSize(10);
  sh.getRange(2, cab.length).setBackground("#FFF3D6").setFontColor("#7A5600");
  sh.getRange(2, 6).setHorizontalAlignment("right");
  sh.getRange(2, 7).setHorizontalAlignment("center");
  sh.getRange(2, 16).setHorizontalAlignment("center");
  sh.setFrozenRows(2);
  sh.setFrozenColumns(1);
  if (!n) {
    caja(sh, 3, 1, 1, 1, { texto: "  Todavía no tienes usuarios.", c: C.suave });
    return;
  }

  // Los datos, todos de un jalón.
  const val = [], bg = [], col = [], peso = [], fam = [], ali = [], raya = [];
  d.usuarios.forEach(function (u, i) {
    const l = u.linea || {};
    const base = i % 2 ? "#F7F9FD" : C.blanco;
    const t = TONO[u.tono] || TONO.verde;
    const lt = l.tono ? TONO[l.tono] : null;
    const faltaColor = u.estado === "prueba" ? "#12707E" : ["vencido", "prueba_terminada"].includes(u.estado) ? TONO.rojo.t : u.estado === "vence_pronto" ? TONO.amarillo.t : C.tinta;
    val.push([u.nombre, u.usuario, u.estado_txt, u.vence, u.hora, u.faltan, u.teles, u.ultimo_txt, u.whatsapp || "—", l.fuente || "—",
      l.usuario || "—", l.clave || "—", l.fecha || "—", l.hora || "—", u.alta, "", notas[u.usuario] || ""]);
    bg.push([base, base, t.f, base, base, base, base, base, base, base, base, base, lt ? lt.f : base, lt ? lt.f : base, base, base, "#FFFCF2"]);
    col.push([u.estado === "baja" ? TONO.baja.t : C.tinta, C.suave, t.t, C.tinta, C.tinta, faltaColor, C.tinta, C.tinta, C.tinta, C.tinta,
      C.tinta, C.tinta, lt ? lt.t : C.tinta, lt ? lt.t : C.tinta, C.suave, C.tinta, C.tinta]);
    peso.push(["bold", "normal", "bold", "normal", "normal", faltaColor !== C.tinta ? "bold" : "normal", "normal", "normal", "normal", "normal",
      "normal", "normal", lt ? "bold" : "normal", lt ? "bold" : "normal", "normal", "normal", "normal"]);
    fam.push(cab.map(function (_, j) { return j === 11 ? "Roboto Mono" : "Arial"; }));
    ali.push(cab.map(function (_, j) { return j === 2 || j === 6 || j === 15 ? "center" : j === 5 ? "right" : "left"; }));
    raya.push(cab.map(function (_, j) { return j === 0 && u.estado === "baja" ? "line-through" : "none"; }));
  });
  const g = sh.getRange(3, 1, n, cab.length);
  g.setValues(val).setBackgrounds(bg).setFontColors(col).setFontWeights(peso).setFontFamilies(fam).setHorizontalAlignments(ali).setFontLines(raya).setFontSize(10);
  sh.getRange(3, 16, n, 1).setRichTextValues(d.usuarios.map(function (u) {
    return [rt([["Abrir ↗", { c: "#1155CC", link: u.portal }]])];
  }));
  sh.getRange(2, 1, n + 1, cab.length).setBorder(null, null, null, null, null, true, C.linea, SpreadsheetApp.BorderStyle.SOLID);
  sh.getRange(2, 1, 1, cab.length).setBorder(null, null, true, null, null, null, "#B7BFD6", SpreadsheetApp.BorderStyle.SOLID_THICK);
  // La columna de notas se puede escribir: el resto se vuelve a llenar cada hora.
  sh.getRange(3, cab.length, total - 2, 1).setBackground("#FFFCF2").setNumberFormat("@").setWrapStrategy(SpreadsheetApp.WrapStrategy.CLIP);
}
