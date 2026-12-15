// ------------------------------------------------------------------ Ajustes (como los de la tele, con lo que sirve en la compu)
const ICO_COMPU = '<rect x="3" y="4" width="18" height="12" rx="2" fill="none" stroke="currentColor" stroke-width="2"></rect><path d="M8 20h8M12 16v4" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"></path>';
const ICO_TELE = '<rect x="2.5" y="5" width="19" height="12.5" rx="2" fill="none" stroke="currentColor" stroke-width="2"></rect><path d="M9 21h6" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"></path>';

/** «12 de enero de 2027». */
const fechaLarga = (ms) => new Date(ms).toLocaleDateString("es-MX", { day: "numeric", month: "long", year: "numeric" });

/** Tu acceso a SAGA+ (lo que dice el portal), igual que en la tele. */
function accesoTexto(a) {
  if (!a) return "";
  if (!a.ok) return ({ pausado: "Tu acceso está en pausa", baja: "Tu cuenta está dada de baja", prueba_terminada: "Tu prueba terminó" })[a.motivo] || "Tu acceso terminó";
  if (a.ilimitado) return "Acceso ilimitado";
  if (!a.hasta) return a.prueba ? "Prueba de 3 horas" : "";
  if (a.prueba) {
    const min = Math.max(1, Math.round((a.hasta - Date.now()) / 60000)), h = Math.floor(min / 60), m = min % 60;
    return `Prueba: quedan ${h ? `${h} h${m ? ` ${m} min` : ""}` : `${m} min`}`;
  }
  return `Acceso hasta el ${fechaLarga(a.hasta)}`;
}

/** Lo que dice tu proveedor de tu cuenta (vencimiento y pantallas), igual que en la tele. [texto, avisar] */
function vigenciaTexto(ui) {
  const max = Number(ui.max_connections) || 0;
  const pantallas = max === 1 ? " · 1 pantalla a la vez" : max > 1 ? ` · ${max} pantallas a la vez` : "";
  const prueba = String(ui.is_trial) === "1" ? " · Cuenta de prueba" : "";
  const estado = String(ui.status || "").toLowerCase();
  if (estado === "banned" || estado === "disabled") return ["Tu proveedor desactivó la cuenta", true];
  const exp = Number(ui.exp_date) || 0;
  if (!exp) return [`Sin fecha de vencimiento${pantallas}${prueba}`, false];
  const ms = exp * 1000, fecha = fechaLarga(ms);
  const dias = Math.floor((ms - Date.now()) / 86_400_000);
  if (ms <= Date.now() || estado === "expired") return [`Venció el ${fecha}. Renuévala con tu proveedor${pantallas}`, true];
  if (dias === 0) return [`Vence hoy, ${fecha}${pantallas}${prueba}`, true];
  if (dias === 1) return [`Vence mañana, ${fecha}${pantallas}${prueba}`, true];
  return [`Vence el ${fecha} · faltan ${dias} días${pantallas}${prueba}`, dias <= 7];
}

function pantallaAjustes() {
  Player.apagar(true);
  vodRegreso = null;
  try { sessionStorage.setItem("saga.pantalla", "ajustes"); } catch {}
  const cuenta = Sesion.cuenta || {}, perfil = Sesion.perfil || {};
  const { riel, tabs } = rielVod("ajustes");
  const fila = (titulo, sub, derecha = null, icono = null, clase = "") =>
    el("div", { class: "a-fila" + (clase ? " " + clase : "") }, icono, el("span", { class: "a-txt" }, el("b", {}, titulo), sub == null ? null : sub.nodeType ? sub : el("small", {}, sub)), derecha);
  // En el cel dice «este celular» en vez de «esta compu».
  const ua = navigator.userAgent;
  const cel = /iPhone|Android.+Mobile/.test(ua), ipad = /iPad|Android/.test(ua) && !cel;
  const aqui = cel ? "este celular" : ipad ? "esta tableta" : "esta compu";
  const Aqui = aqui[0].toUpperCase() + aqui.slice(1);
  const icono = (html, on = false) => el("span", { class: "a-ico" + (on ? " on" : "") }, icoHtml(html, 22));

  // --- Tu cuenta
  const cerrarSesion = async () => {
    Player.apagar(true);
    await api("/salir", { method: "POST" });
    Sesion.quitar();
    pantallaEntrar(`Se cerró la sesión en ${aqui}.`);
  };
  const secCuenta = el("section", { class: "a-tarjeta a-cuenta", "aria-label": "Tu cuenta" },
    el("div", { class: "a-quien" }, el("img", { src: avatarDe(perfil.avatar), alt: "" }),
      el("div", {}, el("small", {}, "Viendo como"), el("b", {}, perfil.nombre || ""), el("small", { class: "a-usuario" }, `Usuario: ${cuenta.usuario?.usuario || ""}`))),
    accesoTexto(cuenta.acceso) ? el("p", { class: "a-acceso" + (cuenta.acceso?.ok ? "" : " mal") }, el("i"), accesoTexto(cuenta.acceso)) : null,
    el("div", { class: "a-botones" },
      el("button", { type: "button", class: "a-boton principal", onclick: () => pantallaPerfiles() }, "Cambiar de perfil"),
      el("button", { type: "button", class: "a-boton", onclick: cerrarSesion }, `Cerrar sesión en ${aqui}`)));

  // --- Pantallas de tu cuenta: esta compu y las teles que están viendo algo ahora
  const subPant = el("small", {}, "");
  const listaPant = el("div", {}, fila(Aqui, navegador().replace(/^Web · /, ""), el("span", { class: "a-marca aqui" }, "Aquí"), icono(ICO_COMPU)));
  const secPant = el("section", { class: "a-tarjeta a-pant", "aria-label": "Pantallas de tu cuenta" },
    el("div", { class: "a-titulo" }, el("h2", {}, "Pantallas de tu cuenta"), subPant),
    listaPant,
    el("p", { class: "a-nota" }, `Aquí salen ${aqui} y las teles que están viendo algo ahora. Si una tele ya no la usas, pídele a Fito que la quite de tu cuenta.`));

  // --- Acerca de SAGA+
  const secAcerca = el("section", { class: "a-tarjeta a-acerca-t", "aria-label": "Acerca de SAGA+" },
    el("div", { class: "a-acerca" }, el("img", { src: "/img/logo_play.png", alt: "" }),
      el("span", { class: "a-txt" }, el("b", {}, "Acerca de SAGA+"), el("small", {}, "Versión web · se actualiza sola, no tienes que hacer nada"))),
    el("p", { class: "a-nota" }, "SAGA+ es solo un reproductor: no incluye canales. Reproduce las listas que Fito agrega a tu cuenta, de proveedores con permiso de usar. Algunas fotos y logos de Películas y Novedades vienen de TMDB (themoviedb.org). Este producto usa la API de TMDB, pero TMDB no lo respalda ni lo certifica."));

  // --- Tus listas
  const origenes = [];
  if (cuenta.fuente) origenes.push({ id: "fuente", nombre: cuenta.fuente.nombre || "Fuente Autorizada", fuente: true });
  for (const l of listasDeLaWeb()) origenes.push({ id: "l" + l.id, nombre: l.nombre || "Lista", l });
  let activo = (origenes.find((o) => o.id === leer(claveP("origen"), "")) || origenes[0])?.id;
  const vigencia = el("small", {}, "Preguntando a tu proveedor…");
  const filasListas = el("div");
  const pintarListas = () => filasListas.replaceChildren(...(origenes.length ? origenes.map((o) => {
    const on = o.id === activo;
    return fila(o.nombre, o.fuente ? vigencia : "Lista M3U · se actualiza sola",
      on ? el("span", { class: "a-la-que" }, "La que ves")
        : el("button", { type: "button", class: "a-boton", onclick: () => { activo = o.id; guardar(claveP("origen"), o.id); origenActual = o.id; pintarListas(); toast(`Listo: en TV verás ${o.nombre}.`); } }, "Ver esta"),
      on ? el("span", { class: "a-ico on" }, svgVod(ICO_VOD.check, 3, 16)) : icono(ICO_TELE));
  }) : [el("p", { class: "a-nota" }, "Todavía no tienes listas. Fito te las agrega desde su portal.")]));
  pintarListas();
  const bAct = el("button", { type: "button", class: "a-boton", onclick: () => actualizar() }, "Actualizar");
  const secListas = el("section", { class: "a-tarjeta a-listas", "aria-label": "Tus listas" },
    el("div", { class: "a-titulo" }, el("h2", {}, "Tus listas")),
    filasListas,
    cuenta.fuente ? fila("Actualizar catálogo", "Canales, películas y series. Se actualiza solo: los canales cada hora y lo demás una vez al día.", bAct) : null,
    el("p", { class: "a-nota" }, "Aquí no se agregan ni se quitan listas: Fito te las agrega desde su portal."));
  const actualizar = async () => {
    if (bAct.disabled) return;
    bAct.disabled = true;
    bAct.textContent = "Actualizando…";
    try {
      if (Fuente.cargando) await Fuente.cargando.catch(() => {});
      // Se borra lo guardado en este navegador y se vuelve a pedir todo al proveedor.
      const pre = Fuente.clave("");
      try { for (const k of Object.keys(localStorage)) if (k.startsWith(pre)) localStorage.removeItem(k); } catch {}
      Fuente.listo = false;
      Fuente.cargando = Fuente.cargar(cuenta.fuente).finally(() => { Fuente.cargando = null; });
      await Fuente.cargando;
      Vod.peli = null; Vod.serie = null; Vod.info.clear();
      await Promise.all([Vod.cargar("peli", true), Vod.cargar("serie", true)]);
      for (const o of origenes) if (o.l) { const s = listaDe(o.l); s.listo = false; s.todos = null; }
      bAct.textContent = "Listo";
      toast("Listo: el catálogo ya está al día.");
    } catch (e) {
      bAct.textContent = "Volver a intentar";
      toast(`No se pudo actualizar: ${String(e?.message || "tu proveedor no contestó").slice(0, 80)}`);
    } finally {
      bAct.disabled = false;
    }
  };

  // --- En esta compu
  const recordada = () => { try { return localStorage.getItem("saga.temporal") !== "1"; } catch { return true; } };
  const subSesion = el("small", {});
  const sw = el("button", { type: "button", role: "switch", class: "a-switch", "aria-label": "Mantener la sesión abierta", onclick: () => {
    const nuevo = !recordada();
    try { localStorage.setItem("saga.temporal", nuevo ? "0" : "1"); sessionStorage.setItem("saga.viva", "1"); } catch {}
    pintarSw();
  } }, el("i"));
  const pintarSw = () => {
    const on = recordada();
    sw.setAttribute("aria-checked", String(on));
    sw.classList.toggle("on", on);
    subSesion.textContent = on
      ? `Al cerrar el navegador sigues adentro. Apágalo si ${cel ? "el celular no es tuyo" : ipad ? "la tableta no es tuya" : "la compu no es tuya"}: al cerrarlo se sale solo y deja libre la pantalla.`
      : "Al cerrar el navegador se sale solo y deja libre la pantalla. La próxima vez vuelves a poner tu usuario.";
  };
  pintarSw();
  const tecla = (...k) => el("span", {}, k.map((x) => el("kbd", {}, x)));
  const atajo = (k, que) => el("li", {}, k, que);
  const atajos = el("div", { class: "a-atajos", hidden: true },
    el("div", {}, el("small", {}, "TV en vivo"), el("ul", {},
      atajo(tecla("Espacio"), "Pausa o sigue"), atajo(tecla("Doble clic"), "Pantalla completa"),
      atajo(tecla("←", "→"), "Otro canal (en pantalla completa)"), atajo(tecla("Esc"), "Cerrar la guía"))),
    el("div", {}, el("small", {}, "Películas y series"), el("ul", {},
      atajo(tecla("Espacio"), "Pausa o sigue"), atajo(tecla("F"), "Pantalla completa"),
      atajo(tecla("←", "→"), "Atrás o adelante 10 s"), atajo(tecla("Esc"), "Cerrar Episodios"))));
  const giro = svgVod(ICO_VOD.abajo, 2.6, 18);
  giro.classList.add("a-giro");
  const txtAtajos = el("span", {}, "Ver");
  const bAtajos = el("button", { type: "button", class: "a-boton a-con-ico", "aria-expanded": "false", onclick: () => {
    atajos.hidden = !atajos.hidden;
    bAtajos.setAttribute("aria-expanded", String(!atajos.hidden));
    txtAtajos.textContent = atajos.hidden ? "Ver" : "Ocultar";
    giro.classList.toggle("abierto", !atajos.hidden);
  } }, txtAtajos, giro);
  const secCompu = el("section", { class: "a-tarjeta a-compu", "aria-label": `En ${aqui}` },
    el("div", { class: "a-titulo" }, el("h2", {}, `En ${aqui}`)),
    fila("Mantener la sesión abierta", subSesion, sw),
    fila("Atajos del teclado", "Lo que hace cada tecla en la TV y al ver películas", bAtajos, null, "a-fila-atajos"),
    atajos);

  const main = el("main", { class: "a-main" }, el("h1", {}, "Ajustes"),
    el("div", { class: "a-columnas" },
      el("div", { class: "a-col" }, secCuenta, secPant, secAcerca),
      el("div", { class: "a-col" }, secListas, secCompu)));
  const raiz = el("div", { class: "vod ajustes" }, riel, main, tabs);
  pantalla(raiz);

  // Las teles de la cuenta que están viendo algo ahora (las que no avisan en 3 minutos ya no cuentan).
  api("/viendo").then((r) => {
    if (!r.ok || !app.contains(raiz)) return;
    for (const t of r.data?.teles || []) listaPant.append(fila(t.nombre || "Otra tele", t.viendo ? `Viendo ${t.viendo}` : "Viendo algo", el("span", { class: "a-marca" }, "Viendo"), icono(ICO_TELE)));
  }).catch(() => {});

  // Lo que dice tu proveedor: hasta cuándo te dura y cuántas pantallas a la vez.
  if (cuenta.fuente) (async () => {
    if (Fuente.cargando) await Fuente.cargando.catch(() => {});
    if (!Fuente.base) { Fuente.cargando = Fuente.cargar(cuenta.fuente).finally(() => { Fuente.cargando = null; }); await Fuente.cargando; }
    const info = await Fuente.conReintento(() => Fuente.pedir(Fuente.url(""), 30000, "cuenta"));
    const ui = info?.user_info || {};
    Fuente.contarAlPortal(ui).catch(() => {});
    const [txt, avisar] = vigenciaTexto(ui);
    vigencia.textContent = txt;
    vigencia.classList.toggle("ambar", avisar);
    const max = Number(ui.max_connections) || 0;
    if (max) subPant.textContent = max === 1 ? "Se puede ver en 1 a la vez" : `Se puede ver en ${max} a la vez`;
  })().catch(() => { vigencia.textContent = "Tu proveedor no contestó. Vuelve a abrir Ajustes en un rato."; });
}
