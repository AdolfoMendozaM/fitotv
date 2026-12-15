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
    if (r.getResponseCode() !== 200 || !d || !d.usuarios || !d.pintor) {
      const msg = (d && d.error) || "El portal no contestó (" + r.getResponseCode() + "). Se vuelve a intentar en una hora.";
      SpreadsheetApp.getActive().toast(msg, "SAGA+", 20);
      throw new Error(msg);
    }
    // El diseño de las pestañas viene del portal: así se puede mejorar sin que vuelvas a pegar este código.
    const pintarTodo = new Function(d.pintor + "\nreturn pintarTodo;")();
    pintarTodo(SpreadsheetApp.getActive(), d, PropertiesService.getDocumentProperties());
  } finally {
    lock.releaseLock();
  }
}
