/* SAGA+ en la web (familia). Mismo portal y mismas reglas que las apps de tele:
 * - Entrar con el usuario de SAGA+ (la web cuenta como una tele de la cuenta).
 * - TV en vivo de la Fuente, directo del proveedor al navegador (el video no pasa por Cloudflare).
 * - Una sola señal a la vez: al cambiar de canal se corta la anterior antes de abrir la nueva, los clics
 *   rápidos no abren nada hasta que te quedas en un canal, y el portal cuenta el lugar (iniciar, latido, terminar).
 */
"use strict";

// ------------------------------------------------------------------ utilidades
const app = document.getElementById("app");
const PESTANA = Math.random().toString(36).slice(2);
const ESPERA_UNO = 700; // ms antes de abrir un canal que elegiste solo (el proveedor tarda hasta ~0.6 s en notar que se colgó el anterior)
const ESPERA_BRINCANDO = 900; // ms si vienes cambiando rápido (así no se abre nada mientras brincas)
const SOLTAR_MS = 60_000; // en pausa o con otra pestaña al frente: suelta el lugar al minuto
const LATIDO_MS = 30_000;
const RELLENO_SEG = 3; // si se traba viendo, junta estos segundos antes de seguir (un solo alto en vez de muchos)
const CORTES_MAX = 12; // veces que el proveedor terminó la señal (en 2 minutos) antes de avisar que el canal se corta mucho
const RECONECTAR_MAX_MS = 60_000; // tiempo intentando volver a conectar (sin lograrlo) antes de avisar
/** Espera entre intentos de volver a conectar: 1, 2, 4 y luego 8 s (el proveedor tarda en aceptar otra conexión). */
const esperaIntento = (n) => Math.min(8000, 1000 * 2 ** Math.max(0, n - 1));
// Colchón: si lo guardado por delante baja de COLCHON_MIN, el video va un pelito más lento (no se nota) hasta juntar
// COLCHON_OK; así, cuando el proveedor corta la señal, alcanza para conectar otra vez sin que se trabe.
const COLCHON_MIN = 8, COLCHON_OK = 14, COLCHON_LENTO = 0.95;
// La barra propia del reproductor (sin línea de tiempo, con EN VIVO como botón). En false, la del navegador.
const BARRA_PROPIA = true;
// Tu proveedor manda el video por pedazos de 10 s (a veces varios de golpe y luego nada un rato): eso es normal.
// Pero si deja la conexión abierta y ya no manda (SIN_DATOS_MS sin nada nuevo) y lo guardado ya bajó a
// RELEVO_SI_QUEDA s, se cuelga esa conexión y entra el relevo, mientras todavía alcanza para conectar otra.
const SIN_DATOS_MS = 12000, RELEVO_SI_QUEDA = 14;
// Vigilante: si en este tiempo la imagen avanza menos del 40 % (atorada o a tirones) sin que nadie la pausara,
// la web hace sola lo que arreglaría recargar la página.
const ATORON_MS = 6000, ATORON_QUIETO_MS = 2500;
const GUIAS = [
  "https://raw.githubusercontent.com/AdolfoMendozaM/fitotv/guias-listas/",
  "https://cdn.jsdelivr.net/gh/AdolfoMendozaM/fitotv@guias-listas/",
];
// El portal se pregunta con candado (https) aunque la página no lo tenga: usuario, contraseña y sesión van cifrados.
const API = /^(localhost|127\.0\.0\.1)$/.test(location.hostname) ? "/api" : `https://${location.hostname.replace(/^web\.tv\./, "")}/api`;
const ICONO = (n) => `/img/iconos/${n}.png`;
/** «Igual», «+20 min», «−1 h 15 min» (Corregir guía). */
function corrimientoTxt(min) {
  if (!min) return "Igual";
  const a = Math.abs(min);
  return (min > 0 ? "+" : "−") + [a >= 60 ? `${Math.floor(a / 60)} h` : "", a % 60 ? `${a % 60} min` : ""].filter(Boolean).join(" ");
}
/** Ícono de trazo (o relleno) para los botones del reproductor. */
function icoSvg(d, w = 2.2, relleno = false) {
  const s = document.createElement("span");
  s.className = "g-ico";
  s.innerHTML = `<svg width="20" height="20" viewBox="0 0 24 24" fill="${relleno ? "currentColor" : "none"}" stroke="${relleno ? "none" : "currentColor"}" stroke-width="${w}" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="${d}"></path></svg>`;
  return s;
}
const TRAZO = {
  play: "M7 4.5v15l12.5-7.5z", pausa: "M6.5 4.5h4v15h-4zM13.5 4.5h4v15h-4z",
  sonidoSi: "M4 9v6h4l5 4V5L8 9H4zM16 9a4 4 0 0 1 0 6M18.5 6.5a7.5 7.5 0 0 1 0 11", sonidoNo: "M4 9v6h4l5 4V5L8 9H4zM17 9l5 6M22 9l-5 6",
  completa: "M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5", salir: "M9 4v5H4M15 4v5h5M9 20v-5H4M15 20v-5h5",
  airplay: "M6 17H4.5A1.5 1.5 0 0 1 3 15.5v-10A1.5 1.5 0 0 1 4.5 4h15A1.5 1.5 0 0 1 21 5.5v10a1.5 1.5 0 0 1-1.5 1.5H18M12 14.5l5 6H7z",
};
const AVATARES = ["abuela", "abuelo", "ajolote", "chava", "chavo", "gatito", "jaguar", "mama", "nina", "nino", "papa", "perrito", "xolo"];
const avatarDe = (a) => `/img/avatares/${AVATARES.includes(a) ? a : "perrito"}.png`;

function el(tag, props = {}, ...hijos) {
  const e = document.createElement(tag);
  for (const [k, v] of Object.entries(props || {})) {
    if (v == null || v === false) continue;
    if (k === "class") e.className = v;
    else if (k === "style") e.style.cssText = v;
    else if (k.startsWith("on")) e.addEventListener(k.slice(2), v);
    else if (k === "text") e.textContent = v;
    else e.setAttribute(k, v === true ? "" : v);
  }
  for (const h of hijos.flat()) if (h != null && h !== false) e.append(h.nodeType ? h : document.createTextNode(String(h)));
  return e;
}
const pantalla = (...hijos) => { app.replaceChildren(...hijos); };
const hhmm = (seg) => { const d = new Date(seg * 1000); return `${String(d.getHours()).padStart(2, "0")}:${String(d.getMinutes()).padStart(2, "0")}`; };
const ahoraSeg = () => Date.now() / 1000;
const leer = (k, def) => { try { const v = localStorage.getItem(k); return v == null ? def : JSON.parse(v); } catch { return def; } };
const guardar = (k, v) => { try { localStorage.setItem(k, JSON.stringify(v)); } catch {} };

let toastT = null;
function toast(texto) {
  document.querySelector(".toast")?.remove();
  const t = el("div", { class: "toast", role: "status" }, texto);
  document.body.append(t);
  clearTimeout(toastT);
  toastT = setTimeout(() => t.remove(), 3200);
}

// ------------------------------------------------------------------ sesión
const Sesion = {
  // La sesión siempre se guarda en este navegador. Sin «Recordarme» queda marcada como temporal: al volver a abrir
  // el navegador se cierra sola en el portal, para que esta compu no ocupe otra tele de la cuenta cada vez.
  get token() { try { return localStorage.getItem("saga.token") || ""; } catch { return ""; } },
  poner(token, recordar) {
    try {
      localStorage.setItem("saga.token", token);
      localStorage.setItem("saga.temporal", recordar ? "0" : "1");
      sessionStorage.setItem("saga.viva", "1");
    } catch {}
  },
  vencida() {
    try { return localStorage.getItem("saga.temporal") === "1" && !sessionStorage.getItem("saga.viva"); } catch { return false; }
  },
  quitar() {
    try { localStorage.removeItem("saga.token"); localStorage.removeItem("saga.temporal"); sessionStorage.removeItem("saga.perfil"); } catch {}
    Fuente.listo = false;
  },
  cuenta: null,
  perfil: null,
};

async function api(ruta, { method = "GET", body, keepalive = false } = {}) {
  const headers = { "content-type": "application/json" };
  if (Sesion.token) headers.authorization = `Bearer ${Sesion.token}`;
  let res;
  try {
    res = await fetch(`${API}${ruta}`, { method, headers, body: body ? JSON.stringify(body) : undefined, keepalive, cache: "no-store" });
  } catch {
    return { ok: false, status: 0, data: { error: "No hay conexión a internet. Revisa tu WiFi y vuelve a intentar." } };
  }
  let data = null;
  try { data = await res.json(); } catch {}
  if (res.status === 401 && ruta !== "/entrar") {
    // La sesión de esta compu se cerró (en el portal o desde otra parte).
    Player.apagar(false);
    Sesion.quitar();
    pantallaEntrar("La sesión de esta compu se cerró. Vuelve a entrar.");
  }
  return { ok: res.ok, status: res.status, data: data || {} };
}

function navegador() {
  const ua = navigator.userAgent;
  const n = /Edg\//.test(ua) ? "Edge" : /Chrome\//.test(ua) ? "Chrome" : /Safari\//.test(ua) ? "Safari" : /Firefox\//.test(ua) ? "Firefox" : "Navegador";
  const s = /iPhone|iPad/.test(ua) ? "iPhone" : /Android/.test(ua) ? "Android" : /Mac/.test(ua) ? "Mac" : /Windows/.test(ua) ? "Windows" : "";
  return `Web · ${n}${s ? " · " + s : ""}`;
}

// ------------------------------------------------------------------ arranque
async function arrancar() {
  pantalla(el("div", { class: "cargando" }, el("div", { class: "orbita", "aria-label": "Cargando" })));
  if (!Sesion.token) return pantallaEntrar();
  if (Sesion.vencida()) {
    // Entró sin «Recordarme» en otra visita: esa sesión se cierra y se libera su lugar de tele.
    await api("/salir", { method: "POST" });
    Sesion.quitar();
    return pantallaEntrar();
  }
  const r = await api("/cuenta");
  if (!r.ok) {
    if (r.status === 401) return;
    return pantallaEntrar(r.data.error || "No se pudo abrir tu cuenta. Vuelve a intentar.");
  }
  seguirConCuenta(r.data);
}

function seguirConCuenta(cuenta) {
  Sesion.cuenta = cuenta;
  if (cuenta.usuario?.cambiarClave) return pantallaClave();
  const guardado = (() => { try { return sessionStorage.getItem("saga.perfil"); } catch { return null; } })();
  const p = (cuenta.perfiles || []).find((x) => x.id === guardado && !x.borrado);
  if (p) return elegirPerfil(p, true);
  pantallaPerfiles();
}

// ------------------------------------------------------------------ Entrar
function ojo(input) {
  const svg = '<svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12z"></path><circle cx="12" cy="12" r="3"></circle></svg>';
  const b = el("button", { type: "button", class: "ojo", "aria-label": "Mostrar contraseña" });
  b.innerHTML = svg;
  b.addEventListener("click", () => {
    const ver = input.type === "password";
    input.type = ver ? "text" : "password";
    b.setAttribute("aria-label", ver ? "Ocultar contraseña" : "Mostrar contraseña");
  });
  return b;
}

function pantallaEntrar(mensaje = "") {
  const usuario = el("input", { id: "usuario", type: "text", autocomplete: "username", autocapitalize: "none", spellcheck: "false", placeholder: "Tu usuario", required: true });
  const clave = el("input", { id: "clave", type: "password", autocomplete: "current-password", placeholder: "Tu contraseña", required: true });
  const recordar = el("input", { type: "checkbox", checked: true });
  const error = el("p", { class: "error", role: "alert" }, mensaje);
  const boton = el("button", { type: "submit", class: "boton" }, "Entrar");
  const form = el("form", {
    onsubmit: async (e) => {
      e.preventDefault();
      error.textContent = "";
      boton.disabled = true;
      boton.textContent = "Entrando…";
      const r = await api("/entrar", { method: "POST", body: { usuario: usuario.value.trim(), clave: clave.value, tele: { nombre: "Compu (web)", modelo: navegador() } } });
      boton.disabled = false;
      boton.textContent = "Entrar";
      if (!r.ok || !r.data.token) {
        error.textContent = r.data.error || "No se pudo entrar. Vuelve a intentar.";
        return;
      }
      Sesion.poner(r.data.token, recordar.checked);
      seguirConCuenta(r.data.cuenta);
    },
  },
  el("div", { class: "campo" }, el("label", { for: "usuario" }, "Usuario"), usuario),
  el("div", { class: "campo" }, el("label", { for: "clave" }, "Contraseña"), el("div", { class: "con-ojo" }, clave, ojo(clave))),
  el("label", { class: "recordar" }, recordar, "Recordarme en esta compu"),
  boton, error);
  pantalla(el("div", { class: "entrar" },
    el("div", { class: "muro", "aria-hidden": "true" }), el("div", { class: "velo", "aria-hidden": "true" }),
    el("main", {},
      el("img", { class: "logo", src: "/img/logo_nombre.png", alt: "SAGA+" }),
      el("h1", {}, "Entra con tu cuenta"),
      el("p", { class: "sub" }, "Escribe tu usuario y tu contraseña."),
      form,
      el("p", { class: "nota" }, "Es la misma cuenta de SAGA+ que usas en tu tele."))));
  setTimeout(() => usuario.focus(), 50);
}

// Cuentas nuevas: el portal pide crear una contraseña propia la primera vez (como en la tele).
function pantallaClave() {
  const nueva = el("input", { id: "nueva", type: "password", autocomplete: "new-password", placeholder: "Al menos 6 letras o números", required: true });
  const otra = el("input", { id: "otra", type: "password", autocomplete: "new-password", placeholder: "Escríbela otra vez", required: true });
  const error = el("p", { class: "error", role: "alert" });
  const boton = el("button", { type: "submit", class: "boton" }, "Guardar contraseña");
  pantalla(el("div", { class: "clave" }, el("main", {},
    el("h1", {}, "Crea tu contraseña"),
    el("p", { class: "sub" }, "Es la primera vez que entras. Elige una contraseña que solo tú sepas."),
    el("form", {
      onsubmit: async (e) => {
        e.preventDefault();
        error.textContent = "";
        if (nueva.value.length < 6) return (error.textContent = "La contraseña necesita al menos 6 letras o números.");
        if (nueva.value !== otra.value) return (error.textContent = "Las dos contraseñas no son iguales.");
        boton.disabled = true;
        const r = await api("/clave", { method: "POST", body: { nueva: nueva.value } });
        boton.disabled = false;
        if (!r.ok) return (error.textContent = r.data.error || "No se pudo guardar. Vuelve a intentar.");
        Sesion.cuenta.usuario.cambiarClave = false;
        toast("Listo, ya quedó tu contraseña nueva.");
        seguirConCuenta(Sesion.cuenta);
      },
    },
    el("div", { class: "campo" }, el("label", { for: "nueva" }, "Contraseña nueva"), el("div", { class: "con-ojo" }, nueva, ojo(nueva))),
    el("div", { class: "campo" }, el("label", { for: "otra" }, "Repite la contraseña"), otra),
    boton, error))));
  setTimeout(() => nueva.focus(), 50);
}

// ------------------------------------------------------------------ ¿Quién va a ver?
function pantallaPerfiles(administrar = false) {
  Player.apagar(true);
  // Mientras eliges quién va a ver, los canales ya se van cargando.
  if (Sesion.cuenta?.acceso?.ok && Sesion.cuenta?.fuente && !Fuente.listo && !Fuente.cargando) {
    Fuente.cargando = Fuente.cargar(Sesion.cuenta.fuente).finally(() => { Fuente.cargando = null; });
    Fuente.cargando.catch(() => {});
  }
  if (location.hash.includes("candado") && Sesion.cuenta?.fuente && !document.querySelector(".prueba-candado")) {
    const caja = el("pre", { class: "prueba-candado", style: "position:fixed;left:12px;right:12px;bottom:12px;z-index:99;margin:0;padding:12px 14px;border-radius:12px;background:#0F1A30;border:1px solid #6FE3D0;color:#fff;font:13px/1.5 ui-monospace,monospace;white-space:pre-wrap" }, "Probando si el proveedor tiene candado…");
    document.body.append(caja);
    (Fuente.listo ? Promise.resolve() : Fuente.cargando || Fuente.cargar(Sesion.cuenta.fuente))
      .then(() => Fuente.probarCandado())
      .then((t) => { caja.textContent = "Prueba de candado (para Fito):\n" + t; })
      .catch((e) => { caja.textContent = "Prueba de candado: " + (e?.message || e); });
  }
  const perfiles = (Sesion.cuenta?.perfiles || []).filter((p) => !p.borrado);
  // «Administrar perfiles» (como en la tele): cada perfil con su lápiz para editarlo, y «Agregar» para crear otro.
  const editar = administrar === true && perfiles.length > 0;
  const svg = (d, ancho, t) => { const s = document.createElement("span"); s.className = "v-ico"; s.innerHTML = `<svg width="${t}" height="${t}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="${ancho}" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="${d}"></path></svg>`; return s; };
  const LAPIZ = "M4 20h4L19 9a2.8 2.8 0 0 0-4-4L4 16v4z";
  const caras = perfiles.map((p) => el("button", { type: "button", class: "cara" + (editar ? " editar" : ""), "aria-label": editar ? `Editar a ${p.nombre}` : null,
    onclick: () => (editar ? window.pantallaEditarPerfil?.(p) : elegirPerfil(p)) },
    el("span", { class: "foto" }, el("img", { src: avatarDe(p.avatar), alt: "" }), editar ? el("span", { class: "lapiz" }, svg(LAPIZ, 1.8, 54)) : null),
    el("span", { class: "nombre" }, p.nombre),
    p.infantil ? el("span", { class: "chica" }, "Solo infantil") : null));
  if (perfiles.length < 4) caras.push(el("button", { type: "button", class: "cara agregar", onclick: () => window.pantallaEditarPerfil?.(null) },
    el("span", { class: "foto" }, svg("M12 5v14M5 12h14", 1.6, 56)), el("span", { class: "nombre" }, "Agregar")));
  pantalla(el("div", { class: "perfiles" },
    el("img", { class: "logo", src: "/img/logo_nombre.png", alt: "SAGA+" }),
    el("h1", {}, editar ? "Administrar perfiles" : perfiles.length ? "¿Quién va a ver?" : "Crea tu primer perfil"),
    el("div", { class: "caras" }, caras),
    perfiles.length ? el("button", { type: "button", class: "p-admin" + (editar ? " on" : ""), onclick: () => pantallaPerfiles(!editar) },
      svg(editar ? "M5 12.5l4.5 4.5L19 7.5" : LAPIZ, editar ? 2.6 : 1.8, 22), editar ? "Listo" : "Administrar perfiles") : null,
    el("p", { class: "nota p-nota" }, editar ? "Pícale a un perfil para cambiarle el nombre, la foto o el modo niños. Hasta 4 perfiles por cuenta."
      : perfiles.length ? "" : "Con tu perfil, tus favoritos y lo que dejaste a medias quedan a tu nombre.")));
  setTimeout(() => app.querySelector(".cara")?.focus(), 50);
}

/** En el cel: la pestaña con tu foto, con «Cambiar de perfil» y «Ajustes». */
function tabYo(activo = false) {
  const p = Sesion.perfil || {};
  const b = el("button", { type: "button", class: "t-yo" + (activo ? " on" : ""), "aria-haspopup": "menu", "aria-expanded": "false", "aria-label": `Tu perfil: ${p.nombre || ""}` },
    el("img", { src: avatarDe(p.avatar), alt: "" }), el("span", {}, p.nombre || "Perfil"));
  b.addEventListener("click", (e) => {
    e.stopPropagation();
    const abierto = document.querySelector(".menu-yo");
    if (abierto) { abierto.remove(); b.setAttribute("aria-expanded", "false"); return; }
    const cerrar = () => { menu.remove(); b.setAttribute("aria-expanded", "false"); document.removeEventListener("click", fuera, true); };
    const fuera = (ev) => { if (!menu.contains(ev.target) && ev.target !== b && !b.contains(ev.target)) cerrar(); };
    const menu = el("div", { class: "menu-yo", role: "menu" },
      el("div", { class: "m-quien" }, el("img", { src: avatarDe(p.avatar), alt: "" }), el("span", {}, el("b", {}, p.nombre || ""), el("small", {}, `Viendo como ${p.nombre || ""}`))),
      el("button", { type: "button", role: "menuitem", onclick: () => { cerrar(); pantallaPerfiles(); } }, "Cambiar de perfil"),
      el("button", { type: "button", role: "menuitem", onclick: () => { cerrar(); if (window.pantallaAjustes) pantallaAjustes(); } }, "Ajustes"));
    document.body.append(menu);
    b.setAttribute("aria-expanded", "true");
    setTimeout(() => document.addEventListener("click", fuera, true), 0);
    // Si cambias de pantalla, el menú se va.
    const vigila = new MutationObserver(() => { if (!document.body.contains(b)) { vigila.disconnect(); cerrar(); } });
    vigila.observe(app, { childList: true });
  });
  return b;
}

function elegirPerfil(p, alAbrir = false) {
  // Películas y Series se arman según el perfil (niños o no): si cambia, se vuelven a armar.
  if (typeof Vod !== "undefined" && Vod.armadoNinos !== undefined && Vod.armadoNinos !== !!p.infantil) { Vod.peli = null; Vod.serie = null; }
  Sesion.perfil = p;
  try { sessionStorage.setItem("saga.perfil", p.id); } catch {}
  // Como en la tele: se empieza en Inicio. Si recargas la página mientras ves TV, sigues en TV.
  const enTv = alAbrir && (() => { try { return sessionStorage.getItem("saga.pantalla") === "tv"; } catch { return false; } })();
  if (!enTv && window.pantallaInicio) return pantallaInicio();
  pantallaTV();
}

// ------------------------------------------------------------------ la Fuente (el proveedor)
const esperar = (ms) => new Promise((r) => setTimeout(r, ms));
const HORAS6 = 6 * 3600_000;
function leerCache(k, maxMs) {
  try { const d = JSON.parse(localStorage.getItem(k) || "null"); return d && Date.now() - d.t < maxMs ? d.v : null; } catch { return null; }
}
/** Lo guardado (aunque sea viejo, hasta 7 días) y si ya toca renovarlo (más de 6 horas). */
function leerCacheViejo(k) {
  try {
    const d = JSON.parse(localStorage.getItem(k) || "null");
    if (!d || Date.now() - d.t > 7 * 86_400_000) return { v: null, viejo: true };
    return { v: d.v, viejo: Date.now() - d.t > HORAS6 };
  } catch { return { v: null, viejo: true }; }
}
function guardarCache(k, v) {
  try { localStorage.setItem(k, JSON.stringify({ t: Date.now(), v })); } catch { /* sin espacio: no pasa nada */ }
}

// Como el Roku: primero los grupos (con paciencia), luego solo los canales del grupo que ves, y la lista completa
// después, sin prisa. Todo se guarda 6 horas en este navegador (sin la contraseña) para abrir al instante.
const Fuente = {
  base: "", u: "", p: "", ext: "ts", m3u8: true, codigo: "",
  grupos: [], porGrupo: new Map(), porId: new Map(), todos: null, pidiendoTodos: null, listo: false,
  url(accion, extra = "") {
    return `${this.base}/player_api.php?username=${encodeURIComponent(this.u)}&password=${encodeURIComponent(this.p)}${accion ? "&action=" + accion : ""}${extra}`;
  },
  senal(canal, ext = this.ext) {
    return `${this.base}/live/${encodeURIComponent(this.u)}/${encodeURIComponent(this.p)}/${canal.sid}.${ext}`;
  },
  clave(k) { return `saga.f.${this.codigo || "x"}.${this.u.length}.${k}`; },
  async pedir(url, ms = 20000, paso = "") {
    const ctl = new AbortController();
    const t = setTimeout(() => ctl.abort(), ms);
    try {
      const r = await fetch(url, { signal: ctl.signal, cache: "no-store" });
      if (!r.ok) throw new Error(`HTTP ${r.status}`);
      try { return await r.json(); } catch { throw new Error("respuesta que no se entiende"); }
    } catch (e) {
      const que = e?.name === "AbortError" ? "no contestó a tiempo" : String(e?.message || e || "falla");
      throw new Error(`${paso || "proveedor"}: ${que}`);
    } finally {
      clearTimeout(t);
    }
  },
  async conReintento(fn) {
    try { return await fn(); } catch (e) { await esperar(1500); return await fn(); }
  },
  /**
   * Como la tele: le cuenta al portal hasta cuándo dura la cuenta del proveedor y cómo está (el portal no siempre
   * puede preguntarle: Cloudflare no abre direcciones con IP o puerto propio). Como mucho cada 6 horas por compu.
   */
  async contarAlPortal(ui) {
    const k = this.clave("contada");
    try { if (Date.now() - Number(localStorage.getItem(k) || 0) < 6 * 3600e3) return; } catch {}
    if (!ui) ui = (await this.pedir(this.url(""), 30000, "cuenta"))?.user_info;
    if (!ui || String(ui.auth) === "0") return;
    const exp = Number(ui.exp_date) || 0;
    const r = await api("/fuente/estado", { method: "POST", body: { estado: String(ui.status || ""), vence: exp > 0 ? exp * 1000 : 0, max: Number(ui.max_connections) || 0 } });
    if (r.ok) try { localStorage.setItem(k, String(Date.now())); } catch {}
  },
  mapear(lista) {
    const a = (Array.isArray(lista) ? lista : []).map((x, i) => ({
      sid: String(x.stream_id), num: Number(x.num) || i + 1, nombre: String(x.name || "").trim() || "Canal",
      logo: String(x.stream_icon || ""), cat: String(x.category_id ?? ""), tvg: String(x.epg_channel_id || "").trim(),
    })).filter((c) => c.sid && c.sid !== "undefined");
    a.sort((x, y) => x.num - y.num);
    return a;
  },
  async cargar(f) {
    this.base = String(f.servidor || "").replace(/\/+$/, "");
    this.u = f.usuario; this.p = f.clave; this.codigo = f.guia || "";
    this.porGrupo = new Map(); this.porId = new Map(); this.todos = null; this.pidiendoTodos = null;
    const fo = leerCacheViejo(this.clave("formatos"));
    const pedirFormatos = async () => {
      const info = await this.conReintento(() => this.pedir(this.url(""), 30000, "cuenta"));
      const ui = info?.user_info || {};
      if (String(ui.auth) === "0") throw new Error("El proveedor no aceptó la cuenta.");
      this.contarAlPortal(ui).catch(() => {});
      const f2 = Array.isArray(ui.allowed_output_formats) ? ui.allowed_output_formats.map(String) : [];
      guardarCache(this.clave("formatos"), f2);
      return f2;
    };
    const formatos = fo.v || await pedirFormatos();
    if (fo.v && fo.viejo) pedirFormatos().catch(() => {});
    if (fo.v && !fo.viejo) setTimeout(() => this.contarAlPortal().catch(() => {}), 4000);
    this.ext = !formatos.length || formatos.includes("ts") ? "ts" : "m3u8";
    this.m3u8 = !formatos.length || formatos.includes("m3u8");
    const gr = leerCacheViejo(this.clave("grupos"));
    const pedirGrupos = async () => {
      const r = await this.conReintento(() => this.pedir(this.url("get_live_categories"), 45000, "grupos"));
      const c2 = (Array.isArray(r) ? r : []).map((c) => ({ id: String(c.category_id), nombre: String(c.category_name || "").trim() })).filter((g) => g.id);
      if (c2.length) guardarCache(this.clave("grupos"), c2);
      return c2;
    };
    this.grupos = gr.v || await pedirGrupos();
    if (gr.v && gr.viejo) pedirGrupos().then((c2) => { if (c2.length) this.grupos = c2; }).catch(() => {});
    const todos = leerCacheViejo(this.clave("todos"));
    if (todos.v) this.ponerTodos(todos.v);
    this.todosViejo = !todos.v || todos.viejo;
    this.listo = true;
  },
  // Solo para Fito (dirección con #candado): ¿el proveedor también contesta con candado (https)? Si sí, la web
  // podría ir con candado y Chrome no pediría «Ir al sitio». No enseña direcciones; abre una sola señal un
  // instante (en «¿Quién va a ver?», cuando nada se está viendo) y la cierra.
  async probarCandado() {
    const linea = [];
    let host = "";
    try { host = new URL(this.base).hostname; } catch { return "No pude leer la dirección del proveedor."; }
    let si = {};
    try { si = (await this.pedir(this.url(""), 20000, "cuenta"))?.server_info || {}; } catch (e) { linea.push("cuenta: " + e.message); }
    linea.push(`El proveedor dice: protocolo ${si.server_protocol || "?"}, puerto con candado ${si.https_port || "ninguno"}`);
    const puertos = [...new Set([String(si.https_port || ""), "443"].filter(Boolean))];
    for (const puerto of puertos) {
      const base = `https://${host}${puerto === "443" ? "" : ":" + puerto}`;
      const ctl = new AbortController();
      const t = setTimeout(() => ctl.abort(), 10000);
      try {
        const r = await fetch(`${base}/player_api.php?username=${encodeURIComponent(this.u)}&password=${encodeURIComponent(this.p)}`, { signal: ctl.signal, cache: "no-store", redirect: "manual" });
        if (r.type === "opaqueredirect") { linea.push(`Puerto ${puerto}: contesta, pero manda a otra dirección`); continue; }
        const j = await r.json().catch(() => null);
        if (!j?.user_info) { linea.push(`Puerto ${puerto}: contesta (${r.status}) pero no con la cuenta`); continue; }
        linea.push(`Puerto ${puerto}: la cuenta SÍ contesta con candado`);
        const g = this.grupos[0];
        const lista = g ? await this.grupo(g.id).catch(() => []) : [];
        const canal = lista[0];
        if (!canal) { linea.push("No encontré un canal para probar el video."); continue; }
        for (const ext of ["ts", "m3u8"]) {
          const c2 = new AbortController();
          const t2 = setTimeout(() => c2.abort(), 10000);
          try {
            const v = await fetch(`${base}/live/${encodeURIComponent(this.u)}/${encodeURIComponent(this.p)}/${canal.sid}.${ext}`, { signal: c2.signal, cache: "no-store", redirect: "manual" });
            if (v.type === "opaqueredirect") linea.push(`  video .${ext}: manda a otra dirección (posiblemente sin candado)`);
            else if (!v.ok) linea.push(`  video .${ext}: HTTP ${v.status}`);
            else { const rd = v.body?.getReader(); const pz = rd ? await rd.read() : null; linea.push(`  video .${ext}: SÍ llega con candado (${pz?.value?.length || 0} bytes)`); }
          } catch (e) { linea.push(`  video .${ext}: no (${e?.name === "AbortError" ? "no contestó a tiempo" : "bloqueado o sin candado válido"})`); }
          finally { clearTimeout(t2); c2.abort(); }
          await esperar(1500);
        }
      } catch (e) {
        linea.push(`Puerto ${puerto}: no (${e?.name === "AbortError" ? "no contestó a tiempo" : "sin candado válido o no deja"})`);
      } finally { clearTimeout(t); }
    }
    return linea.join("\n");
  },
  async grupo(cat) {
    if (this.porGrupo.has(cat)) return this.porGrupo.get(cat);
    const g = leerCacheViejo(this.clave("g" + cat));
    const pedirGrupo = async () => {
      const r = await this.conReintento(() => this.pedir(this.url("get_live_streams", `&category_id=${encodeURIComponent(cat)}`), 45000, "canales"));
      const a2 = this.mapear(r);
      guardarCache(this.clave("g" + cat), a2);
      return a2;
    };
    let a = g.v;
    if (!a) a = await pedirGrupo();
    else if (g.viejo) pedirGrupo().then((a2) => { if (!this.todos) { this.porGrupo.set(cat, a2); for (const c of a2) this.porId.set(c.sid, c); } }).catch(() => {});
    this.porGrupo.set(cat, a);
    for (const c of a) this.porId.set(c.sid, c);
    return a;
  },
  ponerTodos(a) {
    this.todos = a;
    this.porGrupo = new Map();
    for (const c of a) {
      this.porId.set(c.sid, c);
      if (!this.porGrupo.has(c.cat)) this.porGrupo.set(c.cat, []);
      this.porGrupo.get(c.cat).push(c);
    }
  },
  completa() {
    if (this.todos && !this.todosViejo) return Promise.resolve(this.todos);
    if (!this.pidiendoTodos) {
      this.pidiendoTodos = this.pedir(this.url("get_live_streams"), 120000, "lista completa").then((r) => {
        const a = this.mapear(r);
        this.ponerTodos(a);
        this.todosViejo = false;
        guardarCache(this.clave("todos"), a);
        return a;
      }).finally(() => { this.pidiendoTodos = null; });
    }
    return this.pidiendoTodos;
  },
  cargados() {
    if (this.todos) return this.todos;
    const a = [];
    for (const l of this.porGrupo.values()) a.push(...l);
    return a.sort((x, y) => x.num - y.num);
  },
};

// Una lista M3U de tu cuenta (como «Canales»): la web la lee por /api/lista (su servidor no deja leerla directo).
// Tiene la misma forma que Fuente para que la pantalla de TV la use igual.
const Listas = new Map();
/**
 * Las listas M3U de tu cuenta que la web sí puede abrir. Las que están en una dirección de puros números (IP) no:
 * su servidor no deja que la página la lea y Cloudflare no deja leer direcciones así. Esas se quedan solo en las teles.
 */
function listasDeLaWeb() {
  return (Sesion.cuenta?.listas || []).filter((l) => {
    if (!l || !l.id) return false;
    try { const h = new URL(l.url).hostname; return !(/^\d{1,3}(\.\d{1,3}){3}$/.test(h) || h.includes(":") || h.startsWith("[")); } catch { return true; }
  });
}
function listaDe(l) {
  if (Listas.has(l.id)) return Listas.get(l.id);
  const o = {
    id: String(l.id), nombre: l.nombre, esLista: true, codigo: "", grupos: [], porGrupo: new Map(), porId: new Map(), todos: null, listo: false, cargando: null,
    cargar() {
      if (this.cargando) return this.cargando;
      this.cargando = (async () => {
        const r = await api(`/lista/${encodeURIComponent(this.id)}`);
        if (!r.ok) throw new Error(r.data?.error || "La lista no respondió.");
        const d = r.data || {};
        this.codigo = String(d.codigo || "");
        this.grupos = (d.grupos || []).map((g) => ({ id: String(g.id), nombre: String(g.nombre || "") }));
        const pre = this.id.slice(0, 8) + ":";
        const a = (d.canales || []).map((c, i) => ({ sid: pre + c.sid, num: Number(c.num) || i + 1, nombre: String(c.nombre || "Canal"), logo: String(c.logo || ""),
          cat: String(c.cat || ""), url: String(c.url || ""), gk: String(c.gk || ""), lc: this.codigo })).filter((c) => c.url);
        this.todos = a;
        this.porId = new Map(a.map((c) => [c.sid, c]));
        this.porGrupo = new Map();
        for (const c of a) { if (!this.porGrupo.has(c.cat)) this.porGrupo.set(c.cat, []); this.porGrupo.get(c.cat).push(c); }
        this.listo = true;
      })().finally(() => { this.cargando = null; });
      return this.cargando;
    },
    cargados() { return this.todos || []; },
    completa() { return this.listo ? Promise.resolve(this.todos) : this.cargar().then(() => this.todos); },
    grupo(cat) { return this.listo ? Promise.resolve(this.porGrupo.get(cat) || []) : this.cargar().then(() => this.porGrupo.get(cat) || []); },
  };
  Listas.set(l.id, o);
  return o;
}

// ---------------------------------------------------------------- orden de los canales, como en la tele
// Cada grupo de la Fuente se acomoda igual que en la onn: primero los que traen guía y al final los que no. En
// cada parte: los canales de evento que van en vivo, luego los que siguen (por hora), luego los normales (hasta
// arriba los de más demanda en México, luego los conocidos y luego el resto, por nombre y número) y al final los
// eventos que ya pasaron. Solo cambia el orden en que se ven: cada canal conserva el número del proveedor.
const Orden = {
  nombres: ["las estrellas", "canal 2", "canal 5", "azteca uno", "azteca 1", "azteca 7", "imagen tv", "imagen television",
    "adn 40", "adn40", "a+", "milenio", "foro tv", "forotv", "n+", "nmas", "canal 22", "canal 11", "once",
    "canal 14", "multimedios", "telediario", "teleformula", "excelsior", "el financiero", "heraldo",
    "tv unam", "ingenio tv", "capital 21", "canal 6", "televisa", "tv azteca", "azteca",
    "tudn", "espn", "fox sports", "claro sports", "azteca deportes", "sky sports", "bein", "dazn",
    "nfl", "nba", "mlb", "f1", "gol", "afizzionados", "univision", "telemundo",
    "hbo", "max", "warner", "tnt", "space", "sony", "universal", "studio universal", "fx", "fxm", "amc",
    "cinemax", "golden", "cinecanal", "tcm", "star", "paramount", "axn", "a&e", "lifetime", "comedy central",
    "de pelicula", "cine latino", "cinema dinamita", "distrito comedia", "tlnovelas", "unicable", "bandamax",
    "telehit", "mtv", "e!", "tlc", "food network", "hgtv", "dhe", "history", "h2", "discovery", "nat geo",
    "national geographic", "animal planet", "investigation discovery", "id ", "cnn", "bbc", "dw",
    "disney", "cartoon", "nick", "nickelodeon", "discovery kids", "baby tv", "boomerang", "cartoonito",
    "tooncast", "dreamworks", "canal once ninos"],
  demanda: ["las estrellas", "canal 5", "azteca uno", "azteca 1", "azteca 7", "imagen tv", "imagen television",
    "tudn", "espn", "fox sports", "disney", "discovery kids", "cartoon network", "cartoon",
    "golden", "tnt", "warner", "space", "universal", "sony", "axn", "history", "discovery",
    "nat geo", "national geographic", "distrito comedia", "unicable", "tlnovelas", "telehit", "bandamax",
    "de pelicula", "hbo", "star channel", "fx", "cinecanal", "foro tv", "forotv", "n+", "milenio", "adn 40", "adn40",
    "telemundo", "univision", "nickelodeon", "nick", "a&e", "investigation discovery", "lifetime", "paramount",
    "cinemax", "amc", "comedy central", "mtv", "claro sports", "azteca deportes", "sky sports", "canal 2"],
  limpiar(t) { return String(t).toLowerCase().normalize("NFD").replace(/\p{M}+/gu, "").replace(/[^a-z0-9+&! ]/g, " ").replace(/\s+/g, " ").trim(); },
  _conocidos: null, _demanda: null, _claves: new Map(), _eventos: new Map(),
  /** El nombre limpio, su lugar por demanda y si es conocido (una vez por nombre). */
  clave(nombre) {
    let k = this._claves.get(nombre);
    if (k) return k;
    this._conocidos ||= this.nombres.map((x) => ` ${this.limpiar(x)} `);
    this._demanda ||= this.demanda.map((x) => ` ${this.limpiar(x)} `);
    const limpio = this.limpiar(nombre), n = ` ${limpio} `;
    const d = this._demanda.findIndex((x) => n.includes(x));
    k = { limpio, demanda: d < 0 ? Number.MAX_SAFE_INTEGER : d, conocido: this._conocidos.some((x) => n.includes(x)) ? 0 : 1 };
    this._claves.set(nombre, k);
    return k;
  },
  /** Por nombre con los números como números («Canal 2» antes que «Canal 11»). */
  natural(a, b) {
    let i = 0, j = 0;
    const dig = (ch) => ch >= "0" && ch <= "9";
    while (i < a.length && j < b.length) {
      if (dig(a[i]) && dig(b[j])) {
        let fi = i, fj = j;
        while (fi < a.length && dig(a[fi])) fi++;
        while (fj < b.length && dig(b[fj])) fj++;
        const na = a.slice(i, fi).replace(/^0+/, ""), nb = b.slice(j, fj).replace(/^0+/, "");
        if (na.length !== nb.length) return na.length - nb.length;
        if (na !== nb) return na < nb ? -1 : 1;
        i = fi; j = fj;
      } else {
        if (a[i] !== b[j]) return a.charCodeAt(i) - b.charCodeAt(j);
        i++; j++;
      }
    }
    return (a.length - i) - (b.length - j);
  },
  marca247: /(?<!\d)24\s*[/\-x×]\s*7(?!\d)/i,
  es247(c, grupo) { return this.marca247.test(c.nombre) || this.marca247.test(grupo || ""); },
  // Canales de evento (Agenda Sports…): el partido y su hora van en el nombre, como «6: 06:30 | Chelsea vs Liverpool».
  horaMin: /(?<![\d:/.])([01]?\d|2[0-3])[h:]([0-5]\d)(?![\d:])(?:\s*(a\.?\s?m\.?|p\.?\s?m\.?)(?![a-z]))?/i,
  horaSola: /(?<![\d:/.])(1[0-2]|0?[1-9])\s?(a\.?\s?m\.?|p\.?\s?m\.?)(?![a-z])/i,
  zonaTexto: /^\s*\(?\s*(ET|EST|EDT|CT|CST|CDT|MT|MST|PT|PST|PDT|UK|GMT|BST|CET|CEST|ESP|CDMX|MEX|MX|ARG|COL)\b\s*\)?/i,
  zonas: { ET: "America/New_York", EST: "America/New_York", EDT: "America/New_York", CT: "America/Chicago", CST: "America/Chicago", CDT: "America/Chicago",
    MT: "America/Denver", MST: "America/Denver", PT: "America/Los_Angeles", PST: "America/Los_Angeles", PDT: "America/Los_Angeles",
    UK: "Europe/London", GMT: "Europe/London", BST: "Europe/London", CET: "Europe/Madrid", CEST: "Europe/Madrid", ESP: "Europe/Madrid",
    CDMX: "America/Mexico_City", MEX: "America/Mexico_City", MX: "America/Mexico_City", ARG: "America/Argentina/Buenos_Aires", COL: "America/Bogota" },
  /** Minutos del día (en la hora de la compu) de una hora escrita en otra zona. */
  aqui(h, min, zona) {
    try {
      const ahora = new Date();
      const p = Object.fromEntries(new Intl.DateTimeFormat("en-US", { timeZone: zona, hour12: false, hour: "2-digit", minute: "2-digit" }).formatToParts(ahora).map((x) => [x.type, x.value]));
      let dif = (ahora.getHours() * 60 + ahora.getMinutes()) - ((Number(p.hour) % 24) * 60 + Number(p.minute));
      if (dif > 720) dif -= 1440; else if (dif < -720) dif += 1440;
      return (((h * 60 + min + dif) % 1440) + 1440) % 1440;
    } catch { return h * 60 + min; }
  },
  /** La hora del evento del nombre (minutos del día) o null si es un canal normal (o un evento sin hora). */
  minutoEvento(nombre) {
    if (this._eventos.has(nombre)) return this._eventos.get(nombre);
    const n = String(nombre).replace(/\u00A0/g, " ").trim();
    let r = null;
    const m1 = n.match(this.horaMin), m2 = m1 ? null : n.match(this.horaSola), m = m1 || m2;
    if (m) {
      let h = Number(m[1]);
      const min = m1 ? Number(m[2]) : 0;
      const ampm = String((m1 ? m[3] : m[2]) || "").toLowerCase().replace(/[\s.]/g, "");
      if (ampm === "pm" && h < 12) h += 12;
      if (ampm === "am" && h === 12) h = 0;
      let fin = m.index + m[0].length;
      const z = n.slice(fin).match(this.zonaTexto);
      const zona = z ? this.zonas[z[1].toUpperCase()] : null;
      if (z && zona) fin += z.index + z[0].length;
      const minuto = zona ? this.aqui(h, min, zona) : h * 60 + min;
      const antes = n.slice(0, m.index);
      const indice = /^\s*(?:#\s*)?\d{1,3}\s*[.):|\-–]?\s*$/;
      const alInicio = !antes.trim() || indice.test(antes);
      const junto = /[|\-–—@(:\[]\s*$/.test(antes) || /^\s*[|\-–—@)\]:]/.test(n.slice(fin));
      if (alInicio || junto || /\b(vs\.?|v|x|contra)\b/i.test(n)) {
        let resto = (indice.test(antes) ? "" : antes) + " | " + n.slice(fin);
        resto = resto.replace(/(?<![\d:])\d{1,2}[/-]\d{1,2}(?:[/-]\d{2,4})?(?![\d:])/g, " ").replace(/[(\[][\s|•·:\-–—]*[)\]]/g, " ")
          .replace(/\s*[\-–—:]?\s*\|\s*[\-–—:]?\s*/g, " | ").replace(/(\s*[|•·]\s*){2,}/g, " | ").replace(/\s{2,}/g, " ");
        let previo;
        do { previo = resto; resto = resto.replace(/^[\s|:\-–—·•@,/]+|[\s|:\-–—·•@,/(\[]+$/g, "").replace(/[(\[][\s|•·:\-–—]*[)\]]/g, "").trim(); } while (resto !== previo);
        if ((resto.match(/\p{L}/gu) || []).length >= 3) r = minuto;
      }
    }
    this._eventos.set(nombre, r);
    return r;
  },
  /** [lugar, minutos que faltan]: 0 en vivo, 1 todavía no empieza, 2 canal normal, 3 ya pasó. */
  lugar(nombre, ahoraMin) {
    const m = this.minutoEvento(nombre);
    if (m == null) return [2, 0];
    let d = m - ahoraMin;
    if (d < 0 && d + 1440 <= 360) d += 1440; else if (d > 1080) d -= 1440;
    return [d > 0 ? 1 : d > -240 ? 0 : 3, d];
  },
  /**
   * ¿Trae guía (algo de ahora o de más tarde)? Como en la tele: la armada por GitHub, la del proveedor o un 24/7.
   * La tele baja la guía completa del proveedor; la web no (pesa mucho), así que un canal sin guía armada cuenta
   * con guía si el proveedor dice a qué guía pertenece. Los marcados «sin guía» en «Corregir guía», no.
   */
  conGuia(c, grupo, t = Date.now() / 1000) {
    const p = Guia.progs(c);
    if (p) return p.some((x) => x[1] > t);
    if (this.es247(c, grupo)) return true;
    const e = Guia.entrada(c);
    if (Array.isArray(e) || (e && e.n)) return false;
    return !!c.tvg;
  },
  /** Acomoda una lista de canales de la Fuente como la tele. [nombreGrupo] da el grupo de cada canal (para 24/7). */
  acomodar(a, nombreGrupo) {
    const t = Date.now() / 1000, f = new Date(), ahoraMin = f.getHours() * 60 + f.getMinutes();
    const conGuia = (c) => this.conGuia(c, nombreGrupo(c), t);
    return a.map((c) => {
      const k = this.clave(c.nombre);
      const [lugar, faltan] = this.lugar(c.nombre, ahoraMin);
      return { c, g: conGuia(c) ? 0 : 1, lugar, faltan, d: k.demanda, k: k.conocido, n: k.limpio };
    }).sort((x, y) => x.g - y.g || x.lugar - y.lugar || x.faltan - y.faltan || x.d - y.d || x.k - y.k || this.natural(x.n, y.n) || (x.c.num - y.c.num))
      .map((x) => x.c);
  },
};

/** 19 dic 2026, 18:00 (Ciudad de México): lo que se corrió a mano desde aquí ya no se acomoda solo. */
const AUTO_INICIO = 1797724800;

// Guía: la misma que arma GitHub para las teles (por grupo); si un canal no trae, la corta del proveedor.
const Guia = {
  grupos: new Map(), // cat -> {c, t} | {falta, t} | {pidiendo}
  cortas: new Map(), // sid -> {progs, t}
  listas: new Map(), // código de lista -> {c, t} | {pidiendo}
  ver: 0, // sube cada vez que llega guía nueva (el orden de los grupos se rehace con ella)
  alts: new Map(), // sid -> {d, t}: las señales del canal para «Corregir guía» (fuente-<código>/a/<sid>.json)
  familia: { lista: [], t: 0 }, // lo que corrigieron en las teles de la familia (/api/guias)
  corregidos: { c: null, t: 0 }, // fuente-<código>/corregidos.json: los canales corregidos (su hora se acomoda sola)
  ajustes: new Map(), // sid -> {progs, t}: la guía corta del proveedor, para acomodar la hora de los corregidos
  /** Carga lo que hace falta para la guía de ese canal (su grupo de la Fuente o su lista). */
  de(canal) { return canal.url ? this.lista(canal.lc) : this.grupo(canal.cat); },
  async lista(codigo) {
    const ya = this.listas.get(codigo);
    if (ya && (ya.pidiendo || Date.now() - ya.t < 30 * 60_000)) return ya.c || null;
    if (!codigo) return null;
    this.listas.set(codigo, { pidiendo: true });
    for (const origen of GUIAS) {
      try {
        const r = await fetch(`${origen}lista-${codigo}.json`, { cache: "no-store" });
        if (r.status === 404) break;
        if (!r.ok) continue;
        const d = await r.json();
        if (d && typeof d.c === "object") { this.listas.set(codigo, { c: d.c, t: Date.now() }); this.ver++; return d.c; }
      } catch {}
    }
    this.listas.set(codigo, { c: null, t: Date.now() });
    return null;
  },
  /** Las señales del canal en las guías (para «Corregir guía»), o null si GitHub no las tiene. */
  async alt(canal) {
    if (canal.url || !Fuente.codigo) return null;
    const ya = this.alts.get(canal.sid);
    if (ya && (ya.pidiendo || Date.now() - ya.t < 30 * 60_000)) return ya.d || null;
    this.alts.set(canal.sid, { pidiendo: true });
    for (const origen of GUIAS) {
      try {
        const r = await fetch(`${origen}fuente-${Fuente.codigo}/a/${encodeURIComponent(canal.sid)}.json`, { cache: "no-store" });
        if (r.status === 404) break;
        if (!r.ok) continue;
        const d = await r.json();
        if (d && Array.isArray(d.a)) { this.alts.set(canal.sid, { d, t: Date.now() }); return d; }
      } catch {}
    }
    this.alts.set(canal.sid, { d: null, t: Date.now() });
    return null;
  },
  /** Lo que corrigió la familia en sus teles (se revisa cada 10 minutos). */
  async bajarFamilia(forzar = false) {
    if (!forzar && Date.now() - this.familia.t < 10 * 60_000) return this.familia.lista;
    const r = await api("/guias?desde=0");
    if (r.ok && Array.isArray(r.data?.guias)) this.familia = { lista: r.data.guias, t: Date.now() };
    return this.familia.lista;
  },
  /** Lo elegido en esta compu en «Corregir guía» (se recuerda 24 h, hasta que GitHub la vuelve a armar). */
  fixLocal() { const f = leer("saga.guiaFix", {}); return f && typeof f === "object" ? f : {}; },
  guardarFixLocal(sid, alt, m) {
    const f = this.fixLocal();
    const ahora = Date.now();
    for (const k of Object.keys(f)) if (!f[k] || ahora - (f[k].t || 0) > 86_400_000) delete f[k];
    f[sid] = { alt, m, t: ahora };
    guardar("saga.guiaFix", f);
  },
  /** La corrección que manda para este canal: la de esta compu, o la de la familia más nueva que la guía armada. */
  fixDe(canal) {
    if (canal.url) return null;
    const l = this.fixLocal()[canal.sid];
    if (l && Date.now() - (l.t || 0) < 86_400_000) return { alt: String(l.alt || ""), m: Number(l.m) || 0 };
    const d = this.alts.get(canal.sid)?.d;
    if (!d?.k) return null;
    const fam = this.familia.lista.find((x) => x.clave === d.k);
    if (fam && fam.cambiada > (d.at || 0)) return { alt: String(fam.alt || ""), m: Number(fam.correr) || 0 };
    return null;
  },
  /** Los programas según una corrección: «proveedor», una lista, o null (se queda la armada). */
  progsDeFix(canal, fx) {
    if (fx.alt.startsWith("proveedor|")) return "proveedor";
    const d = this.alts.get(canal.sid)?.d;
    if (!d) return null;
    const a = fx.alt ? d.a.find((x) => x[0] === fx.alt) : d.a.find((x) => x[0] !== (d.f || ""));
    if (!a || !Array.isArray(a[2])) return null;
    const s = (fx.m || 0) * 60;
    return a[2].map((p) => [p[0] + s, p[1] + s, p[2], ""]);
  },
  async grupo(cat) {
    const ya = this.grupos.get(cat);
    if (ya && (ya.pidiendo || Date.now() - ya.t < 30 * 60_000)) return ya.c || null;
    if (!Fuente.codigo || !cat) return null;
    this.grupos.set(cat, { pidiendo: true });
    for (const origen of GUIAS) {
      try {
        const r = await fetch(`${origen}fuente-${Fuente.codigo}/g${cat}.json`, { cache: "no-store" });
        if (r.status === 404) break;
        if (!r.ok) continue;
        const d = await r.json();
        if (d && typeof d.c === "object") {
          this.grupos.set(cat, { c: d.c, t: Date.now() });
          this.ver++;
          return d.c;
        }
      } catch {}
    }
    this.grupos.set(cat, { falta: true, t: Date.now() });
    return null;
  },
  /** Lo que dice la guía armada de ese canal: una lista de programas, {p:1,m} (usar la del proveedor, corrida m
   *  minutos: así lo eligieron en «Corregir guía») o {n:1} (sin guía a propósito: la que trae el proveedor es de otro canal). */
  entrada(canal) {
    if (canal.url) { const l = this.listas.get(canal.lc)?.c; return l && canal.gk ? l[canal.gk] : undefined; }
    const g = this.grupos.get(canal.cat)?.c;
    return g ? g[canal.sid] : undefined;
  },
  // --- La hora que se acomoda sola (como en la onn y en Roku): en los canales corregidos, la guía se compara con la
  // del proveedor (la de SU señal) y se mueve sola. Si alguien movió «Correr la hora» después de que existe esto
  // (19 dic 2026, 18:00), manda lo que eligió.
  async bajarCorregidos() {
    if (!Fuente.codigo || (this.corregidos.pidiendo || Date.now() - this.corregidos.t < 30 * 60_000)) return this.corregidos.c;
    this.corregidos.pidiendo = true;
    try {
      for (const origen of GUIAS) {
        try {
          const r = await fetch(`${origen}fuente-${Fuente.codigo}/corregidos.json`, { cache: "no-store" });
          if (r.status === 404) { this.corregidos = { c: {}, t: Date.now() }; break; }
          if (!r.ok) continue;
          const d = await r.json();
          if (d && typeof d.c === "object") { this.corregidos = { c: d.c, t: Date.now() }; break; }
        } catch {}
      }
    } finally { this.corregidos.pidiendo = false; }
    return this.corregidos.c;
  },
  seAcomodaSola(canal) {
    if (canal.url) return false;
    const l = this.fixLocal()[canal.sid];
    if (l && Date.now() - (l.t || 0) < 86_400_000) {
      if (String(l.alt || "").startsWith("proveedor|")) return false;
      return !((l.t || 0) > AUTO_INICIO * 1000 && Number(l.m));
    }
    const e = this.corregidos.c?.[canal.sid];
    if (!e) return false;
    return !(Number(e.c) > AUTO_INICIO && Number(e.m));
  },
  /** La guía corta del proveedor de un canal corregido (se guarda 2 h). */
  async ajuste(canal) {
    if (!this.seAcomodaSola(canal)) return;
    const ya = this.ajustes.get(canal.sid);
    if (ya && (ya.pidiendo || Date.now() - ya.t < 2 * 3600_000)) return;
    this.ajustes.set(canal.sid, { progs: ya?.progs || null, t: Date.now(), pidiendo: true });
    let progs = ya?.progs || null;
    try {
      const d = await Fuente.pedir(Fuente.url("get_short_epg", `&stream_id=${encodeURIComponent(canal.sid)}&limit=12`), 12000);
      const b64 = (s) => { try { return new TextDecoder().decode(Uint8Array.from(atob(String(s || "")), (c) => c.charCodeAt(0))); } catch { return String(s || ""); } };
      progs = (d?.epg_listings || []).map((x) => [Number(x.start_timestamp), Number(x.stop_timestamp), b64(x.title).trim()])
        .filter((x) => x[0] && x[1] && x[2]);
      this.ver++;
    } catch {}
    this.ajustes.set(canal.sid, { progs, t: Date.now() });
  },
  /** Cuántos segundos mover [progs] para que quede como [prov]; null si no se puede saber. Solo cuentan los títulos
   *  que salen una vez en cada una (una serie con capítulos seguidos confundiría la cuenta) y al menos 2 programas. */
  alinear(progs, prov) {
    const clave = (t) => String(t || "").toLowerCase().normalize("NFD").replace(/\p{Mn}+/gu, "").replace(/[^a-z0-9]+/g, " ").trim();
    const t0 = ahoraSeg();
    const cuenta = new Map(), inicio = new Map(), vistos = new Map();
    for (const x of progs) {
      if (!Array.isArray(x) || x[1] <= t0 - 8 * 3600 || x[0] >= t0 + 14 * 3600) continue;
      const t = clave(x[2]);
      if (t.length < 3) continue;
      cuenta.set(t, (cuenta.get(t) || 0) + 1);
      inicio.set(t, x[0]);
    }
    for (const p of prov) { const t = clave(p[2]); if (t.length >= 3) vistos.set(t, (vistos.get(t) || 0) + 1); }
    const difs = [];
    for (const p of prov) {
      const t = clave(p[2]);
      if (t.length < 3 || vistos.get(t) !== 1 || cuenta.get(t) !== 1) continue;
      const d = inicio.get(t) - p[0];
      if (Math.abs(d) <= 4 * 3600) difs.push(d);
    }
    if (difs.length < 2) return null;
    difs.sort((a, b) => a - b);
    const med = difs[Math.floor(difs.length / 2)];
    if (difs.filter((d) => Math.abs(d - med) <= 180).length < 2) return null;
    const r = Math.round(-med / 60) * 60;
    return Math.abs(r) < 60 ? 0 : r;
  },
  progs(canal) {
    const r = this.progsSinAjuste(canal);
    if (!Array.isArray(r) || !this.seAcomodaSola(canal)) return r;
    if (this.fixDe(canal)?.alt.startsWith("proveedor|")) return r;
    const prov = this.ajustes.get(canal.sid)?.progs;
    if (!prov || !prov.length) return r;
    const s = this.alinear(r, prov);
    return s ? r.map((x) => [x[0] + s, x[1] + s, x[2], x[3]]) : r;
  },
  progsSinAjuste(canal) {
    const fx = this.fixDe(canal);
    if (fx) {
      const r = this.progsDeFix(canal, fx);
      if (r === "proveedor") {
        const c = this.cortas.get(canal.sid)?.progs;
        return c ? c.map((x) => [x[0] + fx.m * 60, x[1] + fx.m * 60, x[2], x[3]]) : null;
      }
      if (r) return r;
    }
    const e = this.entrada(canal);
    if (Array.isArray(e)) return e;
    if (e && e.n) return null;
    const corta = this.cortas.get(canal.sid)?.progs || null;
    const m = e && e.p ? Number(e.m) || 0 : 0;
    return corta && m ? corta.map((x) => [x[0] + m * 60, x[1] + m * 60, x[2], x[3]]) : corta;
  },
  /** ¿Hay que pedirle la guía al proveedor? (no trae la armada, o en «Corregir guía» eligieron la del proveedor). */
  pideCorta(canal) {
    if (canal.url) return false;
    if (this.fixDe(canal)?.alt.startsWith("proveedor|")) return true;
    const e = this.entrada(canal);
    return !Array.isArray(e) && !(e && e.n);
  },
  ahora(canal) {
    const a = this.progs(canal);
    if (!a) return { ahora: null, sigue: null };
    const t = ahoraSeg();
    let i = a.findIndex((x) => Array.isArray(x) && x[0] <= t && t < x[1]);
    const ahora = i >= 0 ? a[i] : null;
    const sigue = i >= 0 ? a[i + 1] || null : a.find((x) => x[0] > t) || null;
    return { ahora, sigue };
  },
  async corta(canal, forzar = false) {
    if (canal.url || (!forzar && !this.pideCorta(canal))) return;
    const ya = this.cortas.get(canal.sid);
    if (ya && Date.now() - ya.t < 10 * 60_000) return;
    this.cortas.set(canal.sid, { progs: ya?.progs || null, t: Date.now() });
    try {
      const d = await Fuente.pedir(Fuente.url("get_short_epg", `&stream_id=${encodeURIComponent(canal.sid)}&limit=4`), 12000);
      const b64 = (s) => { try { return new TextDecoder().decode(Uint8Array.from(atob(String(s || "")), (c) => c.charCodeAt(0))); } catch { return String(s || ""); } };
      const progs = (d?.epg_listings || []).map((x) => [Number(x.start_timestamp), Number(x.stop_timestamp), b64(x.title).trim(), b64(x.description).trim()])
        .filter((x) => x[0] && x[1] && x[2]).sort((a, b) => a[0] - b[0]);
      if (progs.length) { this.cortas.set(canal.sid, { progs, t: Date.now() }); this.ver++; }
    } catch {}
  },
};

// ------------------------------------------------------------------ el reproductor (una sola señal)
const IOS = /iPhone|iPad|iPod/.test(navigator.userAgent) || (navigator.platform === "MacIntel" && navigator.maxTouchPoints > 1);
// El iPad hace lo mismo que la compu (reconectar por detrás, juntar colchón, destrabarse solo); el iPhone se queda como estaba.
const IPAD = IOS && !/iPhone|iPod/.test(navigator.userAgent);
const IPHONE = IOS && !IPAD;
// Tableta (iPad o una tableta Android): pantalla de toque sin ratón.
const TABLETA = IPAD || (!IOS && matchMedia("(hover: none) and (pointer: coarse)").matches && !/Mobi/.test(navigator.userAgent));
/** Cel o tableta (táctil, sin ratón): ahí no va el botón «Activar sonido». */
const ES_CEL = IOS || /Android/.test(navigator.userAgent) || matchMedia("(hover: none) and (pointer: coarse)").matches;
// En el iPhone el video llega por «ManagedMediaSource», que le avisa al reproductor «ya tengo suficiente» y el
// reproductor deja de recibir la señal: en TV en vivo eso hace que se pare a los ~30 s. Aquí sigue recibiendo siempre
// (con poca memoria hacia atrás para no llenarse).
if (window.ManagedMediaSource && !window.MediaSource) {
  const agregar = window.ManagedMediaSource.prototype.addEventListener;
  window.ManagedMediaSource.prototype.addEventListener = function (tipo, fn, opciones) {
    if (tipo === "endstreaming" || tipo === "startstreaming") return;
    return agregar.call(this, tipo, fn, opciones);
  };
}
// El reproductor de TS, en Chrome, no cuelga la conexión hasta que llega el siguiente pedazo de video. Para colgarla
// en el acto, cada pedido de señal lleva un corte nuestro que se usa al cambiar de canal o al parar.
const pedidosSenal = new Set();
const fetchOriginal = window.fetch.bind(window);
window.fetch = (entrada, opciones = {}) => {
  const url = typeof entrada === "string" ? entrada : entrada?.url || "";
  if (!url.includes("/live/")) return fetchOriginal(entrada, opciones);
  const corte = new AbortController();
  const suyo = opciones.signal;
  if (suyo) {
    if (suyo.aborted) corte.abort();
    else suyo.addEventListener("abort", () => corte.abort(), { once: true });
  }
  pedidosSenal.add(corte);
  return fetchOriginal(entrada, { ...opciones, signal: corte.signal });
};
function colgarSenales() {
  for (const c of pedidosSenal) { try { c.abort(); } catch {} }
  pedidosSenal.clear();
}

const canalPestanas = "BroadcastChannel" in window ? new BroadcastChannel("saga-tv") : null;

const Player = {
  video: null, motor: null, hls: null, canal: null, gen: 0, espera: null, latidoT: null, soltarT: null,
  lugar: false, // el portal ya nos cuenta un lugar
  reintentos: 0, alSoltar: null, ui: null,

  montar(video, ui) {
    this.video = video; this.ui = ui;
    // iPad: un segundo video de reserva para reconectar por detrás. Safari deja sonar solo a los videos que recibieron
    // un toque, así que se prepara con cada toque tuyo (vacío, sin sonar) y al cambiar ya arranca con sonido.
    if (IPAD && !this.reserva) {
      this.reserva = el("video", { playsinline: true, "webkit-playsinline": true, preload: "auto", class: "relevo" });
      this.reserva.muted = true;
      if (!this.oyeToques) {
        this.oyeToques = true;
        for (const t of ["pointerup", "touchend", "click", "keydown"]) document.addEventListener(t, () => this.prepararReserva(), true);
      }
    }
    // Si llegaste a TV con un toque, este video ya queda listo para sonar (el iPhone lo pide por cada video).
    this.sonidoPermitido = this.conToque();
    if (this.sonidoPermitido) { this.desbloquear(video); this.prepararReserva(); }
    this.escuchar(video);
    clearInterval(this.colchonT);
    this.colchonT = setInterval(() => this.cuidarColchon(), 1000);
  },
  cuidarColchon() {
    this.vigilarAtoron();
    const v = this.video;
    if (!v || IPHONE || !this.motor || v.paused || this.rellenando || this.relevando) { if (v && v.playbackRate !== 1 && !this.relevando) v.playbackRate = 1; this.vigia = null; return; }
    const b = v.buffered;
    const fin = b.length ? b.end(b.length - 1) : 0;
    const hay = fin - v.currentTime;
    // ¿Sigue llegando video? (cada conexión se vigila aparte)
    const w = this.vigia;
    if (!w || w.motor !== this.motor || fin > w.fin + 0.05) this.vigia = { motor: this.motor, fin, t: Date.now(), colgada: false };
    else if (!w.colgada && Date.now() - w.t > SIN_DATOS_MS && hay > 2 && hay <= RELEVO_SI_QUEDA && !this.canal?.url) {
      w.colgada = true;
      console.warn(`señal: el proveedor dejó de mandar video (quedan ${hay.toFixed(1)} s guardados); se vuelve a conectar sin cortar la imagen`);
      colgarSenales();
    }
    if (hay < COLCHON_MIN && v.playbackRate === 1) { v.preservesPitch = true; v.playbackRate = COLCHON_LENTO; if (window.SAGA_DEBUG) console.debug("colchón: juntando", hay.toFixed(1)); }
    else if (hay >= COLCHON_OK && v.playbackRate !== 1) v.playbackRate = 1;
  },
  /** Vigilante de atorones: la imagen dejó de avanzar (o avanza a tirones) varios segundos aunque no está en pausa
   *  ni juntando colchón. En vez de quedarse así hasta que recargues la página, la web lo arregla sola:
   *  brinca el hueco si hay video guardado más adelante, cambia al relevo si ya está listo o vuelve a abrir el canal. */
  vigilarAtoron() {
    const v = this.video;
    if (!v || IPHONE || !this.canal || !this.yaSono || v.paused || v.ended || this.rellenando || document.hidden || (!this.motor && !this.hls)) { this.atoron = null; return; }
    const t = v.currentTime, ahora = Date.now(), a = this.atoron;
    if (!a || a.v !== v || a.gen !== this.gen) { this.atoron = { v, t, desde: ahora, gen: this.gen, ultimo: t, quieto: ahora }; return; }
    // Totalmente parada ATORON_QUIETO_MS, o a tirones (menos del 40 % en ATORON_MS).
    if (Math.abs(t - a.ultimo) > 0.02) { a.ultimo = t; a.quieto = ahora; }
    const pasaron = (ahora - a.desde) / 1000;
    const parada = ahora - a.quieto >= ATORON_QUIETO_MS;
    const tirones = pasaron * 1000 >= ATORON_MS && t - a.t < pasaron * 0.4;
    if (!parada && !tirones) {
      if (pasaron * 1000 >= ATORON_MS) { a.t = t; a.desde = ahora; }
      return;
    }
    const r = this.relevo;
    const relevoListo = r && r.v.buffered.length > 0 && r.v.buffered.end(r.v.buffered.length - 1) - r.v.buffered.start(0) >= 1;
    // (si la reconexión por detrás todavía no trae imagen se le deja terminar, ella misma se rinde a los 15 s;
    //  y si ya se está cambiando a ella, también)
    if (this.relevando && (!relevoListo || r.colocado)) return;
    this.atoron = null;
    const yo = this.gen;
    // 1) Un hueco en lo guardado (el video se para en la orilla y no lo cruza solo): se brinca al siguiente pedazo.
    const b = v.buffered;
    for (let i = 0; i < b.length; i++) {
      const ini = b.start(i);
      if (ini > t + 0.1 && ini - t < 15) {
        console.warn(`señal: la imagen se atoró en un hueco; se brinca ${(ini - t).toFixed(1)} s`);
        v.currentTime = ini + 0.05;
        if (v.paused) this.reproducir(v, yo);
        return;
      }
    }
    // 2) Esperando la reconexión por detrás y la nueva ya trae imagen: se cambia ya, sin esperar.
    if (this.relevando && r && !r.colocado && relevoListo) {
      console.warn("señal: la imagen se atoró esperando el relevo; se cambia ya");
      const bv = v.buffered;
      this.prepararCambio(yo, bv.length ? Math.max(0, bv.end(bv.length - 1) - t) : 0);
      return;
    }
    // 3) Lo demás: se vuelve a abrir el canal, como recargar la página pero sola.
    console.warn("señal: la imagen se atoró; se vuelve a abrir el canal sola");
    this.cortar();
    this.otraVez("la imagen se atoró");
  },
  /** Lo más actual que hay de la señal (segundos del video). */
  posVivo() {
    const v = this.video;
    if (!v) return null;
    if (this.hls && Number.isFinite(this.hls.liveSyncPosition)) return this.hls.liveSyncPosition + 3;
    const r = this.motor || this.hls ? v.buffered : v.seekable.length ? v.seekable : v.buffered;
    return r.length ? r.end(r.length - 1) : null;
  },
  /** Segundos que vas atrás de lo más actual (0 si no se sabe). */
  atraso() {
    const fin = this.posVivo();
    return fin == null ? 0 : Math.max(0, fin - this.video.currentTime);
  },
  /** El botón EN VIVO: te lleva a lo más actual (unos segundos antes, para que no se trabe). */
  irAlVivo() {
    const v = this.video, fin = this.posVivo();
    if (!v || fin == null || this.relevando) return;
    const b = v.buffered;
    const ini = b.length ? b.start(b.length - 1) : 0;
    v.currentTime = Math.max(ini, fin - 3);
    if (v.paused) this.reproducir(v, this.gen);
  },
  /** El reloj del proveedor (ms) donde arranca lo que trae ese motor: con él se empalma exacto (null si no se sabe). */
  relojDe(m) {
    try { const r = m?._player_engine?._transmuxer?._controller?._remuxer; return r && r._dtsBaseInited && Number.isFinite(r._dtsBase) ? r._dtsBase : null; } catch { return null; }
  },
  /** Dónde va en el video del relevo lo que ahora se ve en el de pantalla (más [adelanto] s), por el reloj del
   *  propio video. null si no se puede saber o si cae fuera de lo que ya llegó (entonces se usa la cuenta por tiempo). */
  empalme(r, adelanto = 0) {
    const a = this.relojDe(this.motor), b = this.relojDe(r.m), b2 = r.v.buffered;
    if (a == null || b == null || !b2.length) return null;
    const donde = this.video.currentTime + adelanto + (a - b) / 1000;
    const ini = b2.start(0), fin = b2.end(b2.length - 1);
    // Los relojes no cuadran (el proveedor empezó otra transmisión): se usa la cuenta por tiempo.
    if (donde < ini - 90 || donde > fin + 90) return null;
    // Si la conexión nueva empieza un poco después, se brinca ese pedacito (nunca se regresa a repetir).
    return Math.max(ini + 0.02, Math.min(donde, fin - 0.2));
  },
  escuchar(video) {
    // (una sola vez por video: en el iPad los mismos dos videos se van turnando)
    if (video._escuchado) return;
    video._escuchado = true;
    const ui = this.ui;
    // iPhone: su pantalla completa es la del propio video y al salir (con «Listo» o deslizando hacia abajo) lo pausa.
    // Si lo estabas viendo, sigue solo.
    // Para que no se note: se sigue en el mismo instante en que el iPhone avisa que sale (o que pausó al salir).
    const seguir = () => { if (video === this.video && video.paused && this.canal) video.play().catch(() => {}); };
    video.addEventListener("webkitbeginfullscreen", () => { if (video === this.video) { this.veniaViendo = !video.paused || this.rellenando; this.salioCompleta = 0; } });
    video.addEventListener("webkitpresentationmodechanged", () => {
      if (video !== this.video) return;
      if (video.webkitPresentationMode === "fullscreen") { this.veniaViendo = !video.paused || this.rellenando; this.salioCompleta = 0; return; }
      if (video.webkitPresentationMode === "inline" && this.veniaViendo) { this.salioCompleta = Date.now(); seguir(); }
    });
    video.addEventListener("pause", () => {
      if (video === this.video && this.veniaViendo && (video.webkitDisplayingFullscreen || Date.now() - (this.salioCompleta || 0) < 1500)) {
        // La pausa que mete el iPhone al salir de su pantalla completa: se sigue en el acto.
        if (!video.webkitDisplayingFullscreen) seguir();
      }
    });
    video.addEventListener("webkitendfullscreen", () => {
      if (video !== this.video || !this.veniaViendo) return;
      this.salioCompleta = Date.now();
      seguir();
      setTimeout(seguir, 60);
      setTimeout(() => { seguir(); this.veniaViendo = false; }, 500);
    });
    // AirPlay: al conectar o desconectar la tele. Al dejar de mandarlo, el cel vuelve a su señal de siempre.
    video.addEventListener("webkitcurrentplaybacktargetiswirelesschanged", () => {
      if (video !== this.video) return;
      const enTele = this.enTele();
      ui.enTele?.(enTele);
      if (enTele) { clearTimeout(this.airplayT); this.cancelarSoltar(); }
      else if (this.porAirplay) this.dejarAirplay();
    });
    // (solo cuenta lo que hace el video que está en pantalla, no el de relevo ni el que se va)
    video.addEventListener("playing", () => { if (video !== this.video) return; this.reintentos = 0; this.reintentoLleno = false; this.yaSono = true; this.fallosSeguidos = 0; this.primerFallo = 0; ui.cargando(false); this.cancelarSoltar(); this.cuidarOculta(); });
    video.addEventListener("waiting", () => { if (video !== this.video || this.relevando) return; ui.cargando(true); this.rellenar(); });
    // (una pausa de la web para juntar colchón, o el fin de la señal, no es «pausa» tuya)
    video.addEventListener("pause", () => { if (video !== this.video || this.rellenando || this.relevando || video.ended) return; if (this.motor || this.hls || video.src) this.programarSoltar("pausa"); });
    video.addEventListener("play", () => { if (video === this.video) this.cancelarSoltar(); });
    video.addEventListener("volumechange", () => {
      if (video !== this.video) return;
      this.cuidarOculta();
      if (!video.muted) { this.mudoTuyo = false; this.mudoNavegador = false; }
      else if (!this.mudoNavegador) this.mudoTuyo = true;
    });
  },

  /** Elegir canal: corta la señal de ahora en el acto y abre la nueva cuando te quedas quieto. */
  elegir(canal) {
    this.canal = canal;
    this.motivo = null;
    this.reintentos = 0;
    this.reintentoLleno = false;
    this.yaSono = false;
    this.cortes = [];
    this.fallosSeguidos = 0;
    this.primerFallo = 0;
    this.cortar();
    // Elegiste el canal con un toque: el video queda listo para sonar desde ya (el iPhone lo pide en ese mismo toque).
    if (this.conToque()) { this.sonidoPermitido = true; this.desbloquear(this.video); }
    clearTimeout(this.espera);
    this.ui?.ocultarAviso();
    this.ui?.cargando(true);
    const brincando = Date.now() - (this.ultimoClic || 0) < 1500;
    this.ultimoClic = Date.now();
    this.espera = setTimeout(() => this.abrir(), brincando ? ESPERA_BRINCANDO : ESPERA_UNO);
  },

  /** Cierra la conexión con el proveedor ya (sin avisar al portal). */
  cortar() {
    if (window.SAGA_DEBUG) console.debug("saga corta", performance.now().toFixed(0));
    this.gen++;
    clearTimeout(this.espera);
    this.rellenando = false;
    this.relevando = false;
    colgarSenales();
    if (this.relevo) {
      const r = this.relevo;
      this.relevo = null;
      try { r.m.pause(); } catch {}
      try { r.m.unload(); } catch {}
      try { r.m.detachMediaElement(); } catch {}
      try { r.m.destroy(); } catch {}
      this.guardarReserva(r.v);
    }
    if (this.motor) {
      const m = this.motor;
      this.motor = null;
      try { m.pause(); } catch {}
      try { m.unload(); } catch {}
      try { m.detachMediaElement(); } catch {}
      try { m.destroy(); } catch {}
    }
    if (this.hls) {
      const h = this.hls;
      this.hls = null;
      try { h.destroy(); } catch {}
    }
    if (this.video) {
      this.video.removeAttribute("src");
      try { this.video.load(); } catch {}
    }
  },

  async abrir() {
    const yo = ++this.gen;
    const c = this.canal;
    if (!c) return;
    const esDeLista = !!c.url;
    // 1) Lugar en el portal (como las teles). Si la cuenta ya está llena, no se abre nada.
    // (Los canales de una lista M3U no son de la Fuente: no ocupan lugar; si tenías uno, se suelta.)
    if (esDeLista) {
      if (this.lugar) this.soltar();
    } else if (this.lugar) {
      // Ya tienes tu lugar: el portal se entera del canal nuevo sin hacerte esperar.
      api("/reproduccion", { method: "POST", body: { accion: "latido", contenido: c.nombre, perfil: Sesion.perfil?.id } }).then((r) => {
        if (r.status === 409 && yo === this.gen) { this.cortar(); this.lugar = false; this.pararLatido(); this.ui.limite(r.data); }
      });
    } else {
      const r = await api("/reproduccion", { method: "POST", body: { accion: "iniciar", contenido: c.nombre, perfil: Sesion.perfil?.id } });
      if (yo !== this.gen) return;
      if (r.status === 409) { this.lugar = false; this.pararLatido(); this.ui.limite(r.data); return; }
      if (!r.ok) { this.ui.falla(r.data.error || "No se pudo revisar tu cuenta. Vuelve a intentar."); return; }
    }
    if (!esDeLista) { this.lugar = true; this.empezarLatido(); }
    canalPestanas?.postMessage({ tipo: "tomo", pestana: PESTANA });
    recordarReciente(c);
    // 2) La señal, directo del proveedor.
    const v = this.video;
    const esHls = esDeLista ? /\.m3u8(\?|$)/i.test(c.url) : Fuente.m3u8;
    const senalHls = esDeLista ? c.url : Fuente.senal(c, "m3u8");
    const quiereTs = (esDeLista ? !esHls : Fuente.ext === "ts") && window.mpegts && mpegts.getFeatureList().mseLivePlayback;
    if (window.SAGA_DEBUG) console.debug("saga abre", c.sid, performance.now().toFixed(0));
    if (this.porAirplay && this.hlsDe(c)) {
      // Lo estás mandando a una tele por AirPlay: sigue en HLS (es lo que la tele recibe).
      this.ponerNativo(v, this.hlsDe(c), yo);
    } else if (quiereTs) {
      // Fluidez antes que estar al segundo: sin brincos para «alcanzar» el en vivo (los proveedores mandan video
      // de golpe y eso hacía brincar la imagen), en el proceso de la página para poder colgar la señal en el acto, y poca memoria hacia
      // atrás (el iPhone corta si se llena).
      this.motor = this.crearMotor(v, c, yo);
      // Si el propio video marca «Error» (pasa en el iPhone), se reconecta solo una vez.
      // (solo si sigue siendo el video de la pantalla: en el iPad los videos se reciclan)
      v.addEventListener("error", () => { if (this.video === v) this.error(yo, 0, "video"); }, { once: true });
      v.addEventListener("ended", () => { if (this.video === v) this.reconectar(yo, "terminó"); }, { once: true });
    } else if (esHls && (IOS || !(window.Hls && Hls.isSupported())) && v.canPlayType("application/vnd.apple.mpegurl")) {
      // (el iPhone, o un navegador sin hls.js: el reproductor del propio navegador)
      v.src = senalHls;
      v.addEventListener("error", () => this.error(yo, 0, "nativo"), { once: true });
      v.addEventListener("ended", () => this.reconectar(yo, "terminó"), { once: true });
    } else if (esHls && window.Hls && Hls.isSupported()) {
      const h = new Hls({ liveSyncDurationCount: 3, maxBufferLength: 20, backBufferLength: 10, manifestLoadingMaxRetry: 0, levelLoadingMaxRetry: 1, fragLoadingMaxRetry: 2 });
      this.hls = h;
      h.on(Hls.Events.ERROR, (_e, d) => { if (d.fatal) this.error(yo, d.response?.code || 0, d.details); });
      h.loadSource(senalHls);
      h.attachMedia(v);
      v.addEventListener("ended", () => this.reconectar(yo, "terminó"), { once: true });
    } else {
      this.ui.falla("Este navegador no puede reproducir TV en vivo. Prueba con Chrome, Edge o Safari actualizados.");
      this.soltar();
      return;
    }
    if (IOS && !this.sonidoPermitido) {
      // El iPhone no deja arrancar con sonido sin tocar: arranca en silencio ya, y tu primer toque lo prende.
      this.mudoNavegador = true;
      v.muted = true;
      v.setAttribute("muted", "");
      this.ui.sinSonido(true);
      v.play().catch(() => {});
      const otraVez = () => { if (yo === this.gen && v.paused) v.play().catch(() => {}); };
      v.addEventListener("canplay", otraVez, { once: true });
      v.addEventListener("loadeddata", otraVez, { once: true });
      return;
    }
    await this.colchon(yo, 1.2, 2500);
    if (yo !== this.gen) return;
    // Con sonido, salvo que tú lo hayas silenciado con el botón del video (eso se respeta al reconectar).
    if (!this.mudoTuyo) v.muted = false;
    this.reproducir(v, yo);
  },

  /**
   * El navegador no dejó arrancar con sonido (pasa si no has tocado la página, y en el iPhone la primera vez): se ve en
   * silencio y el sonido se prende solo con tu primer toque, clic o tecla en cualquier parte (sin botón encima del video).
   */
  /** ¿Esto pasa justo después de que tocaste o hiciste clic? (los navegadores dejan sonar solo así). Si el navegador
   *  no sabe decirlo (iPhone viejo), se supone que sí: si no deja sonar, igual arranca en silencio. */
  conToque() { return navigator.userActivation ? !!navigator.userActivation.isActive : IOS; },
  /** En el iPhone, un video puede sonar solo si se le dio «play» en el mismo toque: se le da (vacío) y se pausa. Así,
   *  cuando llega la señal un segundo después, ya arranca con sonido. */
  desbloquear(v) {
    if (!v) return;
    try { const p = v.play(); if (p) p.catch(() => {}); } catch {}
    try { v.pause(); } catch {}
  },
  /** iPad: el video de reserva queda listo para sonar (solo si está libre: sin señal y fuera de la pantalla). */
  prepararReserva() {
    const r = this.reserva;
    if (!IPAD || !r || r.isConnected || r.src || r.currentSrc) return;
    if (navigator.userActivation && !navigator.userActivation.isActive) return;
    this.desbloquear(r);
  },
  /** iPad: un video que ya no se usa (el de antes del cambio, o un relevo que no sirvió) vuelve a ser la reserva. */
  guardarReserva(v) {
    v.remove();
    if (!IPAD) return;
    try { v.pause(); } catch {}
    v.removeAttribute("src");
    try { v.load(); } catch {}
    v.className = "relevo";
    v.muted = true;
    v.controls = false;
    this.reserva = v;
  },
  esperarToque() {
    if (this.toqueEspera) return;
    const tipos = ["pointerup", "touchend", "click", "keydown"];
    const quitar = () => { tipos.forEach((t) => document.removeEventListener(t, alTocar, true)); this.toqueEspera = null; };
    const alTocar = (e) => {
      // El botón de sonido hace lo suyo (prender o apagar); deslizar la lista no cuenta como toque.
      if (e.target?.closest?.("[data-sonido]")) { quitar(); return; }
      if (navigator.userActivation && !navigator.userActivation.isActive) return;
      quitar();
      const v = this.video;
      if (!v || this.mudoTuyo || !v.muted) return;
      v.muted = false;
      v.removeAttribute("muted");
      this.sonidoPermitido = true;
      this.mudoNavegador = false;
      if (v.paused && this.canal) v.play().catch(() => {});
      this.ui?.sinSonido?.(false);
    };
    tipos.forEach((t) => document.addEventListener(t, alTocar, true));
    this.toqueEspera = quitar;
  },

  /** play() con sonido. Solo si el navegador de verdad no deja sonar solo (NotAllowedError) arranca en silencio
   *  (el sonido se prende con tu primer toque); si el play solo se interrumpió (pasa al reconectar), se vuelve a intentar con sonido. */
  reproducir(v, yo) {
    v.play().catch((e) => {
      if (yo !== this.gen) return;
      if (e?.name !== "NotAllowedError") {
        v.addEventListener("canplay", () => { if (yo === this.gen && v.paused) v.play().catch(() => {}); }, { once: true });
        setTimeout(() => { if (yo === this.gen && v.paused && !this.rellenando) v.play().catch(() => {}); }, 800);
        return;
      }
      this.mudoNavegador = true;
      v.muted = true;
      v.play().catch(() => {});
      this.ui.sinSonido(true);
      v.addEventListener("canplay", () => { if (yo === this.gen && v.paused) v.play().catch(() => {}); }, { once: true });
    });
  },

  /** El motor de la señal en TS para un video (el de pantalla o el de relevo). */
  crearMotor(v, c, yo) {
    const m = mpegts.createPlayer({ type: "mpegts", isLive: true, url: c.url || Fuente.senal(c, "ts") }, {
      enableWorker: false, lazyLoad: false, enableStashBuffer: true, stashInitialSize: 128 * 1024,
      autoCleanupSourceBuffer: true, autoCleanupMaxBackwardDuration: 30, autoCleanupMinBackwardDuration: 15,
      // Sin brincos ni acelerar para alcanzar el en vivo: el proveedor manda hasta un minuto de golpe y ese
      // colchón es lo que esconde sus cortes (con el relevo). Se va como un minuto atrás del en vivo, a propósito.
      liveBufferLatencyChasing: false, liveSync: false,
    });
    const esRelevo = () => this.relevo && this.relevo.m === m;
    m.on(mpegts.Events.ERROR, (tipo, detalle, info) => {
      if (esRelevo()) { this.otroRelevo(yo, `relevo ${detalle}`); return; }
      if (m === this.motor) this.error(yo, info?.code || 0, `${tipo}/${detalle}`);
    });
    // El proveedor terminó la señal (pasa sin avisar, a los segundos o a los minutos): se sigue viendo lo guardado
    // mientras se conecta otra vez por detrás; si no hay suficiente guardado, se vuelve a conectar sola.
    m.on(mpegts.Events.LOADING_COMPLETE, () => {
      if (esRelevo()) { this.otroRelevo(yo, "el relevo también se cortó"); return; }
      if (m === this.motor && !this.relevar(yo)) this.reconectar(yo, "fin de la señal");
    });
    m.attachMediaElement(v);
    m.load();
    return m;
  },

  /** Relevo: el proveedor terminó la señal, pero todavía hay video guardado. Se sigue viendo eso mientras otra
   *  conexión (la única abierta: la anterior ya la cerró el proveedor) llena un segundo video escondido; cuando
   *  lo guardado se acaba y el nuevo ya trae imagen, se cambia solo, sin pantalla negra. */
  relevar(yo) {
    const v = this.video;
    if (yo !== this.gen || !this.canal || this.relevando || IPHONE || !this.motor) return false;
    const b = v.buffered;
    const queda = b.length ? b.end(b.length - 1) - v.currentTime : 0;
    if (queda < 1.5) return false;
    const ahora = Date.now();
    this.cortes = (this.cortes || []).filter((t) => ahora - t < 120_000);
    if (this.cortes.length >= CORTES_MAX) return false;
    this.cortes.push(ahora);
    this.relevando = true;
    this.tCorte = ahora;
    console.warn("señal: se vuelve a conectar sin cortar la imagen", `(quedan ${queda.toFixed(1)} s guardados)`);
    this.espera = setTimeout(() => this.abrirRelevo(yo), ESPERA_UNO);
    return true;
  },

  /** El video escondido del relevo: una conexión nueva que se llena mientras se ve lo guardado. */
  abrirRelevo(yo) {
      const v = this.video, c = this.canal;
      if (yo !== this.gen || !this.relevando || !c) return;
      // (en el iPad se usa la reserva, que ya tiene permiso de sonar)
      let v2 = IPAD ? this.reserva : null;
      if (v2) this.reserva = null;
      else v2 = el("video", { playsinline: true, "webkit-playsinline": true, preload: "auto", class: "relevo" });
      v2.className = "relevo";
      v2.muted = true;
      v.after(v2);
      const r = { v: v2, m: null };
      this.relevo = r;
      r.m = this.crearMotor(v2, c, yo);
      const t0 = Date.now();
      const revisar = () => {
        if (yo !== this.gen || !this.relevando || this.relevo !== r || r.colocado) return;
        const b2 = v2.buffered;
        const listo = b2.length > 0 && b2.end(b2.length - 1) - b2.start(0) >= 1;
        const bv = v.buffered;
        const quedaViejo = bv.length ? bv.end(bv.length - 1) - v.currentTime : 0;
        if (listo) { this.fallosSeguidos = 0; this.primerFallo = 0; }
        if (listo && (quedaViejo < 2.5 || v.ended)) { this.prepararCambio(yo, quedaViejo); return; }
        if (!listo && Date.now() - t0 > 15_000) { this.relevando = false; this.reconectar(yo, "el relevo no llegó"); return; }
        if (!listo && (v.ended || quedaViejo < 0.3)) this.ui.cargando(true);
        setTimeout(revisar, 150);
      };
      revisar();
  },

  /** La conexión del relevo también se cortó antes de cambiar: se tira ese video escondido y se abre otro,
   *  mientras lo que se ve siga teniendo guardado (nunca dos conexiones: la que se cortó ya está cerrada). */
  otroRelevo(yo, por) {
    if (yo !== this.gen || !this.relevando) return;
    const r = this.relevo;
    this.relevo = null;
    if (r) {
      try { r.m.pause(); } catch {}
      try { r.m.unload(); } catch {}
      try { r.m.detachMediaElement(); } catch {}
      try { r.m.destroy(); } catch {}
      this.guardarReserva(r.v);
    }
    const v = this.video, b = v.buffered;
    const queda = b.length ? b.end(b.length - 1) - v.currentTime : 0;
    if (queda < 1.5) { this.relevando = false; this.reconectar(yo, por); return; }
    // El proveedor no dio la conexión (contesta «no existe» o la rechaza un rato): se espera cada vez más entre
    // intentos (1, 2, 4, 8 s), sin pasarse de lo que queda guardado, en vez de insistir cada segundo.
    this.fallosSeguidos = (this.fallosSeguidos || 0) + 1;
    const espera = Math.max(300, Math.min(esperaIntento(this.fallosSeguidos), (queda - 2.5) * 1000));
    console.warn("señal: el relevo no conectó, se intenta otra vez", `(en ${(espera / 1000).toFixed(1)} s; quedan ${queda.toFixed(1)} s guardados)`);
    this.espera = setTimeout(() => this.abrirRelevo(yo), espera);
  },

  /** Coloca el video nuevo en el mismo momento que va el que se ve (lo guardado de los dos llega hasta el en
   *  vivo de su momento) y, cuando ya está ahí, cambia. Mientras, el anterior sigue con lo que le queda. */
  prepararCambio(yo, quedaViejo) {
    const r = this.relevo;
    if (!r || yo !== this.gen) return;
    const v2 = r.v, b2 = v2.buffered;
    // Lo exacto: el reloj del propio video (el mismo en las dos conexiones). Si no se sabe, la cuenta por tiempo.
    const exacto = this.empalme(r, 0.35);
    if (exacto != null) { v2.currentTime = exacto; r.exacto = true; }
    else if (b2.length) {
      const ini = b2.start(0), fin = b2.end(b2.length - 1);
      const donde = fin - (Date.now() - (this.tCorte || Date.now())) / 1000 - quedaViejo + 0.3;
      v2.currentTime = Math.max(ini + 0.05, Math.min(donde, fin - 1));
    }
    if (window.SAGA_DEBUG) console.debug("saga empalme:", exacto != null ? "por el reloj del video" : "por tiempo");
    r.colocado = true;
    let hecho = false;
    const ya = () => { if (hecho || this.relevo !== r) return; hecho = true; this.cambiarAlRelevo(yo); };
    v2.addEventListener("seeked", () => setTimeout(ya, 60), { once: true });
    setTimeout(ya, Math.max(300, Math.min(1500, (quedaViejo - 0.2) * 1000)));
  },

  cambiarAlRelevo(yo) {
    const r = this.relevo, viejo = this.video, mViejo = this.motor;
    if (!r || yo !== this.gen) return;
    // Justo al cambiar, se afina con el reloj del video (lo que pasó mientras se colocaba).
    const fino = r.exacto ? this.empalme(r, 0.04) : null;
    if (fino != null && Math.abs(r.v.currentTime - fino) > 0.12) r.v.currentTime = fino;
    this.relevo = null;
    this.relevando = false;
    const v2 = r.v;
    v2.volume = viejo.volume;
    v2.muted = this.mudoTuyo || (this.mudoNavegador && !this.sonidoPermitido) ? viejo.muted : false;
    v2.controls = !BARRA_PROPIA && !v2.closest(".completa-guia");
    // El proveedor manda de golpe hasta un minuto de lo ya pasado al conectar: para no repetir lo que ya viste,
    // el nuevo arranca donde se quedó el anterior (lo guardado de los dos llega hasta el en vivo de su momento).
    const b2 = v2.buffered;
    if (b2.length && !r.colocado) {
      const ini = b2.start(0), fin = b2.end(b2.length - 1);
      const donde = fin - (Date.now() - (this.tCorte || Date.now())) / 1000;
      v2.currentTime = Math.max(ini + 0.05, Math.min(donde, fin - 1));
    }
    this.video = v2;
    this.motor = r.m;
    this.escuchar(v2);
    v2.addEventListener("error", () => { if (this.video === v2) this.error(yo, 0, "video"); }, { once: true });
    v2.addEventListener("ended", () => { if (this.video === v2) this.reconectar(yo, "terminó"); }, { once: true });
    let listo = false;
    const quitarViejo = () => {
      if (listo) return;
      listo = true;
      v2.classList.remove("relevo");
      try { mViejo.pause(); } catch {}
      try { mViejo.unload(); } catch {}
      try { mViejo.detachMediaElement(); } catch {}
      try { mViejo.destroy(); } catch {}
      this.guardarReserva(viejo);
    };
    v2.addEventListener("playing", quitarViejo, { once: true });
    setTimeout(quitarViejo, 4000);
    this.reproducir(v2, yo);
  },

  /** Espera a tener [seg] segundos de video guardados (o [maxMs]) antes de arrancar: menos trabones al inicio. */
  colchon(yo, seg, maxMs) {
    const v = this.video;
    return new Promise((listo) => {
      const t0 = Date.now();
      const revisar = () => {
        if (yo !== this.gen) return listo();
        const b = v.buffered;
        const hay = b.length ? b.end(b.length - 1) - (b.start(0) > v.currentTime ? b.start(0) : v.currentTime) : 0;
        if (hay >= seg || Date.now() - t0 > maxMs) return listo();
        setTimeout(revisar, 200);
      };
      revisar();
    });
  },

  /** La señal se terminó o se cayó mientras la veías: la misma, otra vez, sola (la anterior ya está cerrada). */
  reconectar(yo, por) {
    if (yo !== this.gen || !this.canal || this.relevando) return;
    if (window.SAGA_DEBUG) console.debug("saga reconecta:", por);
    this.cortar();
    this.otraVez(por);
  },
  otraVez(por) {
    const ahora = Date.now();
    this.fallosSeguidos = (this.fallosSeguidos || 0) + 1;
    if (!this.primerFallo) this.primerFallo = ahora;
    this.cortes = (this.cortes || []).filter((t) => ahora - t < 120_000);
    // Se avisa solo si lleva un minuto sin poder volver a conectar, o si el proveedor corta la señal a cada rato.
    if (ahora - this.primerFallo > RECONECTAR_MAX_MS || this.cortes.length >= CORTES_MAX) {
      this.soltar();
      this.ui.falla([403, 429, 509].includes(this.ultimoCodigo) && ahora - this.primerFallo > RECONECTAR_MAX_MS
        ? "Tu proveedor dice que ya están ocupadas todas las conexiones. Cierra otra pantalla y vuelve a intentar."
        : "La señal de este canal se corta a cada rato. Prueba otro o vuelve a intentar en un momento.", true);
      return;
    }
    const espera = this.fallosSeguidos <= 1 ? ESPERA_UNO : esperaIntento(this.fallosSeguidos);
    console.warn("señal: se vuelve a conectar", `(${por}; en ${(espera / 1000).toFixed(1)} s)`);
    this.ui.cargando(true);
    this.espera = setTimeout(() => this.abrir(), espera);
  },

  /** Se trabó viendo: en vez de muchos mini-trabones, junta [RELLENO_SEG] segundos y sigue. */
  rellenar() {
    const v = this.video;
    if (IPHONE || !this.yaSono || this.rellenando || this.relevando || v.paused || !this.motor) return;
    const yo = this.gen;
    // ¿Se paró en la orilla de un hueco (falta un pedazo y lo que sigue ya está guardado)? El video no lo cruza
    // solo: se brinca de una vez al siguiente pedazo, en vez de quedarse parado.
    const t = v.currentTime, bb = v.buffered;
    let dentro = false, sigue = null;
    for (let i = 0; i < bb.length; i++) {
      if (bb.start(i) <= t + 0.05 && bb.end(i) > t + 0.3) dentro = true;
      else if (bb.start(i) > t + 0.05 && bb.start(i) - t < 15 && sigue == null) sigue = bb.start(i);
    }
    if (!dentro && sigue != null) {
      console.warn(`señal: hueco en lo guardado; se brinca ${(sigue - t).toFixed(1)} s`);
      v.currentTime = sigue + 0.05;
      return;
    }
    this.rellenando = true;
    v.pause();
    const t0 = Date.now();
    const revisar = () => {
      if (yo !== this.gen) return;
      const b = v.buffered;
      const hay = b.length ? b.end(b.length - 1) - v.currentTime : 0;
      if (hay >= RELLENO_SEG || (Date.now() - t0 > 6000 && hay > 0.5)) {
        this.rellenando = false;
        v.play().catch(() => {});
        return;
      }
      // 12 s sin que llegue nada: la conexión se quedó muda; se vuelve a conectar.
      if (Date.now() - t0 > 12_000) { this.rellenando = false; this.reconectar(yo, "sin datos"); return; }
      setTimeout(revisar, 200);
    };
    revisar();
  },

  error(yo, codigo, detalle) {
    if (yo !== this.gen || this.relevando) return;
    console.warn("señal:", codigo || "-", detalle);
    this.ultimoCodigo = codigo;
    // Se cayó la conexión a media función y hay video guardado: relevo sin cortar la imagen.
    if (this.yaSono && detalle !== "video" && this.relevar(yo)) return;
    this.cortar();
    if (this.yaSono) {
      // Se cayó a media función (no es que el canal no abra): se vuelve a conectar sola, con calma. Aunque el
      // proveedor diga «no existe» o «ocupadas», a media función es pasajero (tarda en soltar la conexión anterior).
      this.otraVez(detalle);
      return;
    }
    if ((codigo === 403 || codigo === 509) && !this.reintentoLleno && Date.now() - (this.ultimoClic || 0) < 4000) {
      // Justo después de un cambio, el proveedor a veces todavía cuenta el canal anterior: un solo reintento.
      this.reintentoLleno = true;
      this.ui.cargando(true);
      this.espera = setTimeout(() => this.abrir(), 1500);
      return;
    }
    if (codigo === 403 || codigo === 509 || codigo === 429) {
      this.soltar();
      this.ui.falla("Tu proveedor dice que ya están ocupadas todas las conexiones. Cierra otra pantalla y vuelve a intentar.", true);
      return;
    }
    if (this.reintentos < 3) {
      // El proveedor a veces contesta «no existe» o corta la conexión al abrir un canal mientras lo prende en su
      // servidor, y a los segundos sí lo da: hasta 3 reintentos (a los 2, 3 y 4 s), siempre con la anterior ya
      // cerrada (nunca dos a la vez), antes de avisar.
      this.reintentos++;
      this.ui.cargando(true);
      this.espera = setTimeout(() => this.abrir(), 1000 + 1000 * this.reintentos);
      return;
    }
    if (codigo === 401 || codigo === 404) {
      this.soltar();
      this.ui.falla(codigo === 404 ? "Este canal ya no está en tu proveedor. Prueba otro." : "El proveedor no dio permiso para este canal. Prueba otro.", true);
      return;
    }
    this.soltar();
    this.ui.falla("Este canal no abrió. Prueba otro o vuelve a intentar.", true);
  },

  empezarLatido() {
    if (this.latidoT) return;
    this.latidoT = setInterval(async () => {
      if (!this.lugar || !this.canal) return;
      const r = await api("/reproduccion", { method: "POST", body: { accion: "latido", contenido: this.canal.nombre, perfil: Sesion.perfil?.id } });
      if (r.status === 409) { this.cortar(); this.lugar = false; this.pararLatido(); this.ui.limite(r.data); }
    }, LATIDO_MS);
  },
  pararLatido() { clearInterval(this.latidoT); this.latidoT = null; },

  /** Deja libre el lugar en el portal. */
  soltar(salida = false) {
    this.pararLatido();
    if (!this.lugar) return;
    this.lugar = false;
    api("/reproduccion", { method: "POST", body: { accion: "terminar" }, keepalive: salida });
  },

  programarSoltar(por) {
    if (this.soltarT || !this.lugar) return;
    this.soltarT = setTimeout(() => {
      this.soltarT = null;
      this.cortar();
      this.soltar();
      this.motivo = por;
      this.ui?.pausado(por);
    }, SOLTAR_MS);
  },
  cancelarSoltar() { clearTimeout(this.soltarT); this.soltarT = null; },
  /** ¿Se está oyendo? (corriendo y con sonido) */
  seOye() { const v = this.video; return !!v && !v.paused && (this.enTele() || (!v.muted && v.volume > 0)); },
  /**
   * Con la página atrás de otra ventana: si sigue sonando no se suelta (la estás oyendo); en pausa o sin sonido,
   * se suelta al minuto para no ocupar un lugar de la cuenta.
   */
  cuidarOculta() {
    if (!document.hidden) return;
    if (this.seOye()) this.cancelarSoltar(); else this.programarSoltar("oculta");
  },

  /**
   * AirPlay (iPhone, iPad y Safari en Mac). La señal en TS no se puede mandar por AirPlay: se cambia a la de HLS
   * (sigue siendo una sola conexión) y se abre el menú para escoger la tele, que la recibe directo del proveedor.
   */
  hlsDe(c) { return c?.url ? (/\.m3u8(\?|$)/i.test(c.url) ? c.url : "") : Fuente.m3u8 && c ? Fuente.senal(c, "m3u8") : ""; },
  puedeAirplay() { return !!this.video && typeof this.video.webkitShowPlaybackTargetPicker === "function"; },
  enTele() { return !!this.video?.webkitCurrentPlaybackTargetIsWireless; },
  airplay() {
    const v = this.video, c = this.canal;
    if (!this.puedeAirplay() || !c) return;
    const hls = this.hlsDe(c);
    if (!hls) { toast("Este canal no se puede mandar por AirPlay: tu proveedor no lo da en el formato que usa AirPlay."); return; }
    if (!this.porAirplay) {
      this.porAirplay = true;
      if (v.srcObject || this.motor || this.hls) {
        this.cortar();
        this.ponerNativo(v, hls, this.gen);
      }
    }
    try { v.webkitShowPlaybackTargetPicker(); } catch {}
    // Si no escogiste ninguna tele, a los 12 s deja de mandar a la tele (se sigue viendo en el cel).
    clearTimeout(this.airplayT);
    this.airplayT = setTimeout(() => { if (this.porAirplay && !this.enTele()) this.dejarAirplay(); }, 12000);
  },
  ponerNativo(v, url, yo) {
    v.disableRemotePlayback = false;
    v.srcObject = null;
    v.src = url;
    v.addEventListener("error", () => this.error(yo, 0, "nativo"), { once: true });
    v.addEventListener("ended", () => this.reconectar(yo, "terminó"), { once: true });
    v.play().catch(() => {});
  },
  dejarAirplay() {
    clearTimeout(this.airplayT);
    // Se sigue viendo en el cel con la misma conexión (no se abre otra: el proveedor tarda en soltar la anterior y
    // podría decir que ya están ocupadas). Al cambiar de canal vuelve a la señal de siempre.
    this.porAirplay = false;
  },

  /** Todo apagado (al salir de TV, cambiar de perfil o cerrar la página). */
  apagar(avisar = true, salida = false) {
    this.cancelarSoltar();
    this.cortar();
    if (avisar) this.soltar(salida); else { this.pararLatido(); this.lugar = false; }
    this.canal = null;
  },
};

canalPestanas?.addEventListener("message", (e) => {
  if (e.data?.tipo !== "tomo" || e.data.pestana === PESTANA || !Player.canal) return;
  // Otra pestaña de esta compu empezó a ver: esta suelta su señal (la cuenta del portal es la misma).
  Player.cortar();
  Player.pararLatido();
  Player.lugar = false;
  Player.ui?.otraPestana();
});

document.addEventListener("visibilitychange", () => {
  if (document.hidden) { Player.cuidarOculta(); return; }
  if (!Player.video?.paused) Player.cancelarSoltar();
  // Si se soltó por estar en otra pestaña, al regresar vuelve solo al mismo canal.
  if (Player.motivo === "oculta" && Player.canal && !Player.lugar) { Player.motivo = null; Player.elegir(Player.canal); }
});
window.addEventListener("pagehide", () => Player.apagar(true, true));

// ------------------------------------------------------------------ favoritos y recientes (por perfil)
const claveP = (k) => `saga.${k}.${Sesion.perfil?.id || "x"}`;
// La lista que estás viendo («fuente» o «l<id>»): favoritos, recientes y el último canal van por lista.
let origenActual = "fuente";
const claveO = (k) => (origenActual === "fuente" ? claveP(k) : claveP(`${k}.${origenActual}`));
const mini = (c) => ({ sid: c.sid, num: c.num, nombre: c.nombre, logo: c.logo, cat: c.cat, ...(c.url ? { url: c.url, gk: c.gk, lc: c.lc } : {}) });
const deLista = (k) => leer(claveO(k), []).filter((x) => x && typeof x === "object" && x.sid);
const favoritos = () => new Set(deLista("favs").map((x) => x.sid));
function alternarFavorito(c) {
  const f = deLista("favs");
  const ya = f.some((x) => x.sid === c.sid);
  // (lo más nuevo primero, como en la tele)
  guardar(claveO("favs"), ya ? f.filter((x) => x.sid !== c.sid) : [mini(c), ...f]);
  SyncFavs.anotar(c, !ya);
  return !ya;
}

// ---------------------------------------------------------------- favoritos con la cuenta (como la onn y el Roku)
// Los favoritos de cada perfil viven en el portal con el formato de la onn: «favorites» (ids de canal, lo más nuevo
// primero), «favAt» (cuándo se agregó cada uno) y «quitados» («f:id» y cuándo, para que otra tele no lo regrese).
// Se mezclan igual que en la onn (gana lo más nuevo) y lo demás del perfil (Seguir viendo, Mi lista…) no se toca.
function hashJava(t) {
  let h = 0;
  for (let i = 0; i < t.length; i++) h = (Math.imul(h, 31) + t.charCodeAt(i)) | 0;
  return (h >>> 0).toString(36);
}
/** El id del canal en la onn: «xl» + número de la Fuente, o el de su lista M3U (por dirección y nombre). */
const oidDe = (c) => (c.url ? hashJava(c.url) + hashJava(c.nombre) : "xl" + c.sid);
const RECUERDA_QUITADOS = 90 * 86_400_000;
const SyncFavs = {
  estado() { const e = leer(claveP("favSync"), {}) || {}; return { favAt: e.favAt || {}, quitados: e.quitados || {} }; },
  anotar(c, agregado) {
    const e = this.estado(), oid = oidDe(c), t = Date.now();
    if (agregado) { e.favAt[oid] = t; delete e.quitados["f:" + oid]; } else { e.quitados["f:" + oid] = t; delete e.favAt[oid]; }
    guardar(claveP("favSync"), e);
    clearTimeout(this.pronto);
    this.pronto = setTimeout(() => this.sincronizar(), 1500);
  },
  /** Los favoritos que hay en esta compu (de la Fuente y de cada lista): id de la onn → {c, clave}. */
  locales() {
    const m = new Map();
    const claves = [claveP("favs"), ...[...Listas.values()].map((L) => claveP(`favs.l${L.id}`))];
    for (const k of claves) for (const c of (leer(k, []) || [])) if (c && c.sid) m.set(oidDe(c), { c, clave: k });
    return m;
  },
  async sincronizar() {
    const pid = Sesion.perfil?.id;
    if (!pid || !Sesion.token) return false;
    if (this.corriendo) { this.otra = true; return false; }
    this.corriendo = true;
    try {
      const r = await api(`/perfiles/${encodeURIComponent(pid)}/datos`);
      if (!r.ok || Sesion.perfil?.id !== pid) return false;
      let remoto = {};
      if (r.data?.datos) { try { remoto = JSON.parse(r.data.datos); } catch { return false; } }
      // Si la cuenta trae algo que no se entiende, no se pisa.
      if (!remoto || typeof remoto !== "object" || Array.isArray(remoto)) return false;
      const at = Number(r.data?.cambiado) || 0, ahora = Date.now(), e = this.estado(), loc = this.locales();
      const mezclar = (conLocal) => {
        const quit = {};
        for (const q of conLocal ? [remoto.quitados || {}, e.quitados] : [remoto.quitados || {}])
          for (const [k, t] of Object.entries(q)) if (ahora - t < RECUERDA_QUITADOS && (quit[k] ?? -Infinity) < t) quit[k] = t;
        const favAt = { ...(remoto.favAt || {}) };
        if (conLocal) for (const id of loc.keys()) { const t = e.favAt[id] || 1; if ((favAt[id] ?? -Infinity) < t) favAt[id] = t; }
        const ids = [...new Set([...(remoto.favorites || []), ...(conLocal ? loc.keys() : [])])];
        const favs = ids.filter((id) => (quit["f:" + id] ?? -Infinity) < (favAt[id] ?? 0)).sort((a, b) => (favAt[b] ?? 0) - (favAt[a] ?? 0));
        return { quit, favs, favAt: Object.fromEntries(favs.map((id) => [id, favAt[id] ?? 0])) };
      };
      const firma = (x) => JSON.stringify([x.favs, Object.entries(x.favAt).sort(), Object.entries(x.quit).filter(([k]) => k.startsWith("f:")).sort()]);
      const con = mezclar(true), solo = mezclar(false);
      if (firma(con) !== firma(solo)) {
        const cambiado = Math.max(ahora, at + 1);
        const nuevo = { ...remoto, favorites: con.favs, favAt: con.favAt, quitados: con.quit, updatedAt: cambiado };
        const u = await api(`/perfiles/${encodeURIComponent(pid)}/datos`, { method: "PUT", body: { datos: JSON.stringify(nuevo), cambiado } });
        if (!u.ok) return false;
      }
      // Aquí: los favoritos de cada lista en el orden de la cuenta (lo que no se encuentra todavía se queda en la cuenta).
      const porClave = new Map();
      const fuenteK = claveP("favs");
      for (const id of con.favs) {
        let x = loc.get(id) ? { ...loc.get(id) } : null;
        if (id.startsWith("xl") && Sesion.cuenta?.fuente) {
          const sid = id.slice(2);
          x = { c: Fuente.porId.get(sid) || x?.c || { sid, num: "", nombre: "Canal", logo: "", cat: "" }, clave: fuenteK };
        } else if (!x) {
          for (const L of Listas.values()) {
            if (!L.listo) continue;
            L._oids ||= new Map(L.todos.map((c) => [oidDe(c), c]));
            const c = L._oids.get(id);
            if (c) { x = { c, clave: claveP(`favs.l${L.id}`) }; break; }
          }
        }
        if (!x) continue;
        if (!porClave.has(x.clave)) porClave.set(x.clave, []);
        porClave.get(x.clave).push(mini(x.c));
      }
      for (const k of new Set([fuenteK, ...[...Listas.values()].filter((L) => L.listo).map((L) => claveP(`favs.l${L.id}`)), ...porClave.keys()])) guardar(k, porClave.get(k) || []);
      // Lo de aquí ya quedó en la cuenta.
      guardar(claveP("favSync"), { favAt: con.favAt, quitados: Object.fromEntries(Object.entries(con.quit).filter(([k]) => k.startsWith("f:"))) });
      return true;
    } finally {
      this.corriendo = false;
      if (this.otra) { this.otra = false; setTimeout(() => this.sincronizar(), 500); }
    }
  },
};
function recordarReciente(c) {
  const ahora = Date.now();
  const r = deLista("recientes").filter((x) => x.sid !== c.sid);
  r.unshift({ ...mini(c), at: ahora });
  guardar(claveO("recientes"), r.slice(0, 30));
  guardar(claveO("ultimo"), mini(c));
  RecientesCuenta.anotar(c, origenActual, ahora);
}

// ---------------------------------------------------------------- canales recientes con la cuenta (como la onn)
// Los canales que ves también se anotan en tu perfil de la cuenta, con el mismo formato que la onn («recents» de tipo
// LIVE): así «Viste hace poco» y «Recientes» salen iguales en la compu, el iPad, el cel y la tele.
/** El id que usa la onn para cada lista: la Fuente es «a» + su id; las listas de Fito, «s» + su id. */
const listaOnnDe = (origen) => (origen === "fuente" ? (Sesion.cuenta?.fuente ? "a" + Sesion.cuenta.fuente.id : null) : /^l./.test(origen) ? "s" + origen.slice(1) : null);
const RecientesCuenta = {
  anotar(c, origen, at) {
    const listId = listaOnnDe(origen);
    if (!listId || typeof DatosPerfil === "undefined") return;
    const channelId = oidDe(c), k = `${listId}|${channelId}`;
    DatosPerfil.cambiar((d) => {
      const resto = (Array.isArray(d.recents) ? d.recents : []).filter((x) => `${x?.listId}|${x?.channelId}` !== k);
      d.recents = [{ channelId, listId, kind: "LIVE", at, positionMs: 0, durationMs: 0, nombre: String(c.nombre || "").slice(0, 120), imagen: "" }, ...resto].slice(0, 60);
    }).catch(() => {});
  },
  /** Trae a este aparato los canales que viste en los demás (se mezclan por hora: gana lo más nuevo).
   *  Regresa true si cambió algo de lo que se ve aquí. */
  async traer(forzar = false) {
    if (typeof DatosPerfil === "undefined" || !Sesion.perfil?.id) return false;
    const d = await DatosPerfil.leer(forzar).catch(() => null);
    if (!d || !Array.isArray(d.recents)) return false;
    const quit = d.quitados || {};
    const origenes = [...(Sesion.cuenta?.fuente ? ["fuente"] : []), ...[...Listas.values()].filter((L) => L.listo).map((L) => "l" + L.id)];
    const deCadaUno = new Map();
    for (const o of origenes) {
      const listId = listaOnnDe(o);
      const r = d.recents.filter((x) => x && x.kind === "LIVE" && x.listId === listId && x.channelId && (quit[`r:${listId}|${x.channelId}`] ?? -Infinity) < x.at);
      if (r.length) deCadaUno.set(o, r);
    }
    if (!deCadaUno.size) return false;
    // Los canales de la Fuente se buscan en su lista completa (si todavía no está, se pide una vez).
    if (deCadaUno.has("fuente") && !Fuente.todos && Fuente.listo) await Fuente.completa().catch(() => null);
    const antes = origenActual;
    let cambio = false;
    try {
      for (const [o, remotos] of deCadaUno) {
        origenActual = o;
        const L = o === "fuente" ? null : Listas.get(o.slice(1));
        if (L) L._oids ||= new Map(L.todos.map((c) => [oidDe(c), c]));
        const local = deLista("recientes");
        const porSid = new Map(local.map((x) => [x.sid, x]));
        for (const x of remotos) {
          let c = null;
          if (!L && x.channelId.startsWith("xl")) {
            const sid = x.channelId.slice(2);
            c = Fuente.porId.get(sid) || { sid, num: "", nombre: x.nombre || "Canal", logo: "", cat: "" };
          } else if (L) c = L._oids.get(x.channelId) || null;
          if (!c) continue;
          const y = porSid.get(c.sid);
          if (!y || (y.at || 0) < x.at) porSid.set(c.sid, { ...mini(c), at: x.at });
        }
        const nuevo = [...porSid.values()].sort((a, b) => (b.at || 0) - (a.at || 0)).slice(0, 30);
        const firma = (a) => a.map((x) => `${x.sid}:${x.at || 0}`).join(",");
        if (firma(nuevo) !== firma(local)) { guardar(claveO("recientes"), nuevo); cambio = true; }
      }
    } finally {
      origenActual = antes;
    }
    return cambio;
  },
};

// ------------------------------------------------------------------ TV en vivo
const ADULTO = /adult|xxx|\+ ?18|18 ?\+|para adultos/i;

function pantallaTV() {
  try { sessionStorage.setItem("saga.pantalla", "tv"); } catch {}
  const cuenta = Sesion.cuenta;
  const perfil = Sesion.perfil;
  // Tus listas, como en la tele: la Fuente Autorizada y las listas M3U de tu cuenta (como «Canales»).
  const origenes = [];
  if (cuenta.fuente) origenes.push({ id: "fuente", nombre: cuenta.fuente.nombre || "Fuente Autorizada", tipo: "Tu proveedor", src: Fuente });
  for (const l of listasDeLaWeb()) origenes.push({ id: "l" + l.id, nombre: l.nombre || "Lista", tipo: "Lista M3U", src: listaDe(l) });
  const origen = origenes.find((o) => o.id === leer(claveP("origen"), "")) || origenes[0] || null;
  origenActual = origen?.id || "fuente";
  const O = origen?.src || Fuente;
  let filtro = leer(claveO("filtro"), "") || "";
  let busqueda = "";
  let mostrados = 0;
  let canalesVista = [];

  // --- riel (compu) y pestañas (cel)
  const irA = (que) => {
    if (que === "tv") return;
    if (que === "buscar") { if (window.pantallaBuscar) return pantallaBuscar(); buscarInput.focus(); return; }
    if (que === "recientes") { ponerFiltro("recientes"); return; }
    if (que === "ajustes") { if (window.pantallaAjustes) return pantallaAjustes(); panelAjustes(); return; }
    if (que === "peliculas" && window.pantallaVod) return pantallaVod("peli");
    if (que === "series" && window.pantallaVod) return pantallaVod("serie");
    if (que === "inicio" && window.pantallaInicio) return pantallaInicio();
    toast(que === "inicio" ? "Inicio llega pronto a la web. Por ahora: TV en vivo." : "Películas y Series llegan pronto a la web.");
  };
  const itemsRiel = [["inicio", "home", "Inicio"], ["tv", "remote", "TV"], ["recientes", "clock", "Recientes"], ["peliculas", "clap", "Películas"], ["series", "seasons", "Series"], ["buscar", "search", "Buscar"]];
  const riel = el("aside", { class: "riel" },
    el("button", { class: "yo", type: "button", "aria-label": `Cambiar perfil (ahora: ${perfil.nombre})`, onclick: () => pantallaPerfiles() }, el("img", { src: avatarDe(perfil.avatar), alt: "" })),
    el("nav", { "aria-label": "Menú" }, itemsRiel.map(([k, ic, txt]) => el("button", { type: "button", class: "ir" + (k === "tv" ? " on" : ""), "aria-current": k === "tv" ? "page" : null, onclick: () => irA(k) }, el("img", { src: ICONO(ic), alt: "" }), txt))),
    el("button", { type: "button", class: "ir", onclick: () => irA("ajustes") }, el("img", { src: ICONO("settings"), alt: "" }), "Ajustes"),
    el("img", { class: "marca", src: "/img/logo_play.png", alt: "SAGA+" }));
  const tabs = el("nav", { class: "tabs", "aria-label": "Menú" },
    [["inicio", "home", "Inicio"], ["tv", "remote", "TV"], ["peliculas", "clap", "Películas"], ["series", "seasons", "Series"], ["buscar", "search", "Buscar"]]
      .map(([k, ic, txt]) => el("button", { type: "button", class: k === "tv" ? "on" : "", onclick: () => irA(k) }, el("img", { src: ICONO(ic), alt: "" }), txt)), tabYo());

  // --- pantalla del video
  const video = el("video", { playsinline: true, "webkit-playsinline": true, controls: !BARRA_PROPIA, preload: "auto" });
  const hora = el("span", { class: "hora" });
  const donde = el("span", { class: "donde" });
  const cargador = el("div", { class: "cargador oculto" }, el("div", { class: "orbita" }));
  const aviso = el("div", { class: "aviso oculto", role: "alert" });
  // «Activar sonido»: por si el navegador no dejó arrancar con sonido (al recargar). Con un solo toque: no se mueve
  // cuando salen los controles, y el primer toque (en él o en cualquier parte) ya prende el sonido.
  const bSonido = el("button", { type: "button", class: "sonido oculto", onclick: () => {
    const v = Player.video;
    v.muted = false;
    v.removeAttribute("muted");
    Player.sonidoPermitido = true;
    Player.mudoNavegador = false;
    if (v.paused) v.play().catch(() => {});
    ui.sinSonido(false);
  } }, el("img", { src: ICONO("sound"), alt: "" }), "Activar sonido");
  // Sin línea de tiempo: es TV en vivo. Arriba, el letrero rojo de siempre; abajo, como en YouTube, «EN VIVO»
  // te lleva a lo más actual (el puntito va rojo cuando estás al día y gris cuando te atrasaste).
  const bVivo = el("button", { type: "button", class: "c-vivo", title: "Ir a lo más actual", "aria-label": "En vivo: ir a lo más actual", onclick: () => { Player.irAlVivo(); pintarVivo(); } }, el("i"), "EN VIVO");
  const cPlay = el("button", { type: "button", class: "c-btn", "aria-label": "Pausar", onclick: () => alternarPausa() }, icoSvg(TRAZO.pausa, 0, true));
  const cSonido = el("button", { type: "button", class: "c-btn", "data-sonido": "1", "aria-label": "Silenciar", onclick: () => alternarSonido() }, icoSvg(TRAZO.sonidoSi));
  const cVol = el("input", { type: "range", class: "c-vol", min: "0", max: "1", step: "0.05", value: "1", "aria-label": "Volumen",
    oninput: () => { const v = Player.video; v.volume = Number(cVol.value); if (v.muted && v.volume > 0) alternarSonido(); pintarControles(); } });
  const cCompleta = el("button", { type: "button", class: "c-btn", "aria-label": "Pantalla completa", onclick: () => alternarCompleta() }, icoSvg(TRAZO.completa));
  const cAirplay = el("button", { type: "button", class: "c-btn c-airplay", "aria-label": "Ver en la tele con AirPlay", title: "AirPlay", hidden: !window.WebKitPlaybackTargetAvailabilityEvent,
    onclick: () => Player.airplay() }, icoSvg(TRAZO.airplay, 2));
  const controles = el("div", { class: "controles" }, cPlay, cSonido, cVol, bVivo, el("span", { class: "c-espacio" }), cAirplay, cCompleta);
  const pantallaVideo = el("section", { class: "pantalla" + (BARRA_PROPIA ? " barra-propia" : ""), "aria-label": "Reproductor" }, video,
    el("div", { class: "arriba" }, el("span", { class: "envivo" }, el("i"), "EN VIVO"), donde, hora), cargador, bSonido, aviso, controles);

  // --- ficha del canal (debajo del video)
  const fNum = el("span", { class: "numero" });
  const fLogo = el("span", { class: "logo-canal" });
  const fNombre = el("span", { class: "nombre" });
  const fTitulo = el("h1", {});
  const fBarra = el("i");
  const fHoras = el("div", { class: "horas" });
  const fDespues = el("p", { class: "despues" });
  const fDesc = el("p", { class: "desc" });
  const bFav = el("button", { type: "button", class: "pildora redonda", "aria-label": "Agregar a favoritos" }, el("img", { src: ICONO("star"), alt: "" }));
  const bCompleta = el("button", { type: "button", class: "pildora fuerte", onclick: () => pantallaCompleta() }, el("img", { src: ICONO("play"), alt: "" }), "Pantalla completa");
  const bCorregir = el("button", { type: "button", class: "pildora b-corregir", hidden: true, "aria-label": "Corregir guía", onclick: () => (corrigiendo ? cerrarCorregir() : abrirCorregir()) },
    icoSvg("M4 6h10M4 12h7M4 18h6M15.5 19.5l5-5-2.5-2.5-5 5-.5 3z", 2), el("span", { class: "txt-corregir" }, "Corregir guía"));
  const ficha = el("section", { class: "ficha" },
    el("div", { class: "info" }, el("div", { class: "fila1" }, fNum, fLogo, fNombre), fTitulo, fHoras, fDespues, fDesc),
    el("div", { class: "botones" }, bCompleta, bFav, bCorregir));

  // --- canales (lado derecho)
  const buscarInput = el("input", { type: "search", placeholder: "Buscar canal", "aria-label": "Buscar canal", oninput: () => { busqueda = buscarInput.value.trim().toLowerCase(); pintarLista(true); } });
  const chips = el("div", { class: "chips", role: "toolbar", "aria-label": "Grupos" });
  const flecha = (lado) => {
    const b = el("button", { type: "button", class: "flecha", "aria-label": lado < 0 ? "Grupos anteriores" : "Más grupos",
      onclick: () => chips.scrollBy({ left: lado * Math.max(160, chips.clientWidth * 0.7), behavior: "smooth" }) });
    b.innerHTML = `<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="${lado < 0 ? "M15 6l-6 6 6 6" : "M9 6l6 6-6 6"}"></path></svg>`;
    return b;
  };
  const bAtras = flecha(-1), bAdelante = flecha(1);
  const chipsCaja = el("div", { class: "chips-caja" }, bAtras, chips, bAdelante);
  // Las flechas se apagan en los extremos; la rueda del mouse y arrastrar también los mueven.
  const revisarFlechas = () => {
    const ini = chips.scrollLeft <= 2, fin = chips.scrollLeft + chips.clientWidth >= chips.scrollWidth - 2;
    bAtras.disabled = ini; bAdelante.disabled = fin;
    chips.classList.toggle("al-inicio", ini); chips.classList.toggle("al-final", fin);
  };
  chips.addEventListener("scroll", revisarFlechas, { passive: true });
  chips.addEventListener("wheel", (e) => {
    if (Math.abs(e.deltaY) <= Math.abs(e.deltaX) || chips.scrollWidth <= chips.clientWidth) return;
    e.preventDefault();
    chips.scrollLeft += e.deltaY;
  }, { passive: false });
  let arrastre = null;
  chips.addEventListener("pointerdown", (e) => { if (e.pointerType === "mouse" && e.button === 0) arrastre = { x: e.clientX, sl: chips.scrollLeft, movio: false }; });
  chips.addEventListener("pointermove", (e) => {
    if (!arrastre) return;
    const dx = e.clientX - arrastre.x;
    if (Math.abs(dx) > 5) arrastre.movio = true;
    if (arrastre.movio) chips.scrollLeft = arrastre.sl - dx;
  });
  const soltarArrastre = () => { if (arrastre?.movio) chips.addEventListener("click", (e) => { e.stopPropagation(); e.preventDefault(); }, { capture: true, once: true }); arrastre = null; };
  chips.addEventListener("pointerup", soltarArrastre);
  chips.addEventListener("pointerleave", () => { arrastre = null; });
  if ("ResizeObserver" in window) new ResizeObserver(revisarFlechas).observe(chips);
  const ahoraCol = el("div", { class: "ahora-col" }, el("i"), el("span", {}, ""));
  const lista = el("div", { class: "lista", role: "list" });
  const centinela = el("div", { style: "height:1px;flex:none" });
  // Con más de una lista (Fuente Autorizada y tus listas M3U), el título de Canales es un menú para cambiar.
  const menuOrigen = el("div", { class: "origen-menu", role: "menu", hidden: true });
  const bOrigen = el("button", { type: "button", class: "origen-btn", "aria-haspopup": "menu", "aria-expanded": "false", onclick: (e) => { e.stopPropagation(); alternarMenuOrigen(); } },
    el("span", { class: "origen-txt" }, el("small", {}, "Viendo la lista"), el("span", { class: "origen-nombre" }, origen?.nombre || "Canales")),
    el("span", { class: "origen-chev" }, icoSvg("M6 9l6 6 6-6", 2.4)));
  const tituloLado = origenes.length > 1 ? el("div", { class: "origen" }, bOrigen, menuOrigen) : el("h2", {}, "Canales");
  const lado = el("aside", { class: "lado", "aria-label": "Canales" },
    el("div", { class: "cabeza" }, tituloLado, el("label", { class: "buscar" }, el("img", { src: ICONO("search"), alt: "", style: "width:16px;height:16px;opacity:.7" }), buscarInput)),
    chipsCaja, ahoraCol, lista);
  const corregir = el("section", { class: "corregir", "aria-label": "Corregir guía", hidden: true });
  lado.append(corregir);

  // «Más tarde en este canal»: solo en tableta (iPad), para llenar el espacio que queda abajo de la info.
  // Salen los programas que siguen que quepan (hasta 4); en la compu no sale.
  const masTarde = el("section", { class: "mas-tarde", hidden: true, "aria-label": "Más tarde en este canal" });
  const centro = el("main", { class: "centro" + (TABLETA ? " tableta" : "") }, pantallaVideo, ficha, masTarde);
  pantalla(el("div", { class: "tv" }, riel, centro, lado, tabs));
  function pintarMasTarde(c) {
    if (!TABLETA || innerWidth <= 860 || !c) { masTarde.hidden = true; return; }
    const t = ahoraSeg();
    const sig = (Guia.progs(c) || []).filter((x) => Array.isArray(x) && x[0] > t).slice(0, 4);
    if (!sig.length) { masTarde.hidden = true; return; }
    // Cuántos renglones caben abajo de la info (cada uno mide 48 px; el título, 30).
    const libre = centro.getBoundingClientRect().bottom - ficha.getBoundingClientRect().bottom - 20 - 30 - 16;
    const n = Math.min(sig.length, Math.floor(libre / 48));
    if (n < 1) { masTarde.hidden = true; return; }
    masTarde.replaceChildren(el("h3", {}, `Más tarde en ${c.nombre}`), el("ol", {}, ...sig.slice(0, n).map((x) =>
      el("li", {}, el("b", {}, hhmm(x[0])), el("span", {}, x[2] || "Programa"), el("small", {}, `${Math.max(1, Math.round((x[1] - x[0]) / 60))} min`)))));
    masTarde.hidden = false;
  }
  if (TABLETA) addEventListener("resize", () => { if (app.contains(yo) && Player.canal) pintarMasTarde(Player.canal); });

  // --- interfaz que usa el reproductor
  const ui = {
    cargando(si) { cargador.classList.toggle("oculto", !si); },
    ocultarAviso() { aviso.classList.add("oculto"); aviso.replaceChildren(); },
    avisar(titulo, texto, boton, accion, extra) {
      cargador.classList.add("oculto");
      aviso.replaceChildren(...[el("h2", {}, titulo), texto ? el("p", {}, texto) : null, extra || null,
        boton ? el("button", { type: "button", class: "boton", onclick: accion }, boton) : null].filter(Boolean));
      aviso.classList.remove("oculto");
    },
    falla(texto, reintentar = false) {
      this.avisar("No se pudo ver este canal", texto, reintentar ? "Volver a intentar" : null, () => Player.canal && Player.elegir(Player.canal));
    },
    limite(d) {
      const viendo = Array.isArray(d.viendo) ? d.viendo : [];
      this.avisar(`Ya hay ${d.max || viendo.length || 3} pantallas viendo`, "Cierra una para ver aquí. Así nunca se pasa del límite de tu cuenta.", "Volver a intentar", () => Player.canal && Player.elegir(Player.canal),
        viendo.length ? el("ul", {}, viendo.map((x) => el("li", {}, `${x.tele}${x.contenido ? " · " + x.contenido : ""}`))) : null);
    },
    pausado() {
      this.avisar("Se pausó para no ocupar un lugar", "Pasó un minuto en pausa o en otra pestaña, así que la señal se soltó para que la use otra tele.", "Seguir viendo", () => Player.canal && Player.elegir(Player.canal));
    },
    otraPestana() {
      this.avisar("Se está viendo en otra pestaña", "Para no ocupar dos lugares, aquí se detuvo.", "Ver aquí", () => Player.canal && Player.elegir(Player.canal));
    },
    // Sin botón «Activar sonido»: si el navegador no dejó sonar, el sonido se prende solo al primer toque o tecla.
    sinSonido(si) { bSonido.classList.toggle("oculto", !si); if (si) Player.esperarToque(); pintarControles(); },
    enTele(si) {
      cAirplay.classList.toggle("on", si);
      cAirplay.setAttribute("aria-label", si ? "Se está viendo en la tele (AirPlay)" : "Ver en la tele con AirPlay");
      if (si) toast("Listo: se está viendo en la tele.");
    },
  };
  Player.montar(video, ui);

  function pantallaCompleta() {
    const pide = pantallaVideo.requestFullscreen || pantallaVideo.webkitRequestFullscreen;
    if (pide) pide.call(pantallaVideo); else Player.video.webkitEnterFullscreen?.();
  }
  function alternarCompleta() {
    if (document.fullscreenElement || document.webkitFullscreenElement) (document.exitFullscreen || document.webkitExitFullscreen).call(document);
    else pantallaCompleta();
  }
  function alternarPausa() {
    const v = Player.video;
    if (v.paused) { if (Player.canal) Player.reproducir(v, Player.gen); }
    else v.pause();
  }
  function alternarSonido() {
    const v = Player.video;
    v.muted = !v.muted;
    if (!v.muted) { v.removeAttribute("muted"); Player.sonidoPermitido = true; ui.sinSonido(false); if (v.paused && Player.canal) v.play().catch(() => {}); }
    pintarControles();
  }
  function pintarControles() {
    const v = Player.video;
    if (!v) return;
    // (mientras junta video para seguir, no es que tú lo pausaras: se ve como reproduciendo)
    const pausa = v.paused && !Player.rellenando;
    cPlay.setAttribute("aria-label", pausa ? "Reproducir" : "Pausar");
    cPlay.replaceChildren(icoSvg(pausa ? TRAZO.play : TRAZO.pausa, 0, true));
    const mudo = v.muted || v.volume === 0;
    cSonido.setAttribute("aria-label", mudo ? "Activar sonido" : "Silenciar");
    cSonido.replaceChildren(icoSvg(mudo ? TRAZO.sonidoNo : TRAZO.sonidoSi));
    cVol.value = String(v.muted ? 0 : v.volume);
    const completa = !!(document.fullscreenElement || document.webkitFullscreenElement);
    cCompleta.setAttribute("aria-label", completa ? "Salir de pantalla completa" : "Pantalla completa");
    cCompleta.replaceChildren(icoSvg(completa ? TRAZO.salir : TRAZO.completa));
    pantallaVideo.classList.toggle("en-pausa", pausa && !!Player.canal);
  }
  /** El EN VIVO de abajo: puntito rojo cuando vas al día; gris cuando te atrasaste (dale y regresas a lo más actual). */
  function pintarVivo() {
    const atras = Player.canal && Player.atraso() > 25;
    bVivo.classList.toggle("atrasado", !!atras);
    gVivo?.classList.toggle("atrasado", !!atras);
    bVivo.title = atras ? `Vas ${Math.round(Player.atraso())} s atrás: dale para ir a lo más actual` : "Estás en lo más actual";
  }
  const vivoT = setInterval(pintarVivo, 2000);
  // La barra sale al mover el mouse o tocar el video, y se esconde a los 3 segundos (en pausa se queda).
  let barraT = 0;
  const verBarra = () => {
    pantallaVideo.classList.add("ver-controles");
    clearTimeout(barraT);
    barraT = setTimeout(() => { if (!controles.matches(":hover")) pantallaVideo.classList.remove("ver-controles"); }, 3000);
  };
  pantallaVideo.addEventListener("mousemove", verBarra);
  pantallaVideo.addEventListener("touchstart", verBarra, { passive: true });
  for (const ev of ["play", "pause", "playing", "volumechange"]) pantallaVideo.addEventListener(ev, (e) => { if (e.target === Player.video) { pintarControles(); pintarVivo(); } }, true);
  document.addEventListener("fullscreenchange", pintarControles);
  document.addEventListener("webkitfullscreenchange", pintarControles);
  // Barra espaciadora: pausa o sigue (si no estás escribiendo ni sobre un botón).
  const teclaPausa = (e) => {
    if (e.code !== "Space" || !Player.canal) return;
    const a = document.activeElement;
    if (a && a !== document.body && a !== video && /^(INPUT|TEXTAREA|BUTTON|SELECT)$/.test(a.tagName)) return;
    e.preventDefault();
    alternarPausa();
    verBarra();
  };
  document.addEventListener("keydown", teclaPausa);

  // --- pantalla completa con la guía abajo (compu): el video sigue casi completo y abajo pasas los canales.
  // Sale al entrar y cada vez que mueves el mouse o una tecla; se esconde sola a los 5 segundos.
  const svg = (d, w = 2.2) => icoSvg(d, w);
  const SONIDO_SI = TRAZO.sonidoSi, SONIDO_NO = TRAZO.sonidoNo;
  const gNum = el("span", { class: "g-num" }), gNombre = el("span", { class: "g-nombre" });
  const gTitulo = el("h2", { class: "g-titulo" }), gHoras = el("div", { class: "g-horas" });
  const gChips = el("div", { class: "g-chips", role: "toolbar", "aria-label": "Grupos" });
  const gFav = el("button", { type: "button", class: "g-redondo", "aria-label": "Agregar a favoritos", onclick: () => bFav.click() }, el("img", { src: ICONO("star"), alt: "" }));
  const gSonido = el("button", { type: "button", class: "g-redondo", "data-sonido": "1", "aria-label": "Silenciar", onclick: () => {
    const v = Player.video;
    v.muted = !v.muted;
    if (!v.muted) { v.removeAttribute("muted"); Player.sonidoPermitido = true; ui.sinSonido(false); if (v.paused) v.play().catch(() => {}); }
    pintarSonido();
  } }, svg(SONIDO_SI));
  let cerradaHasta = 0;
  const gCerrar = el("button", { type: "button", class: "g-cerrar", onclick: () => { cerradaHasta = Date.now() + 1500; ocultarGuia(true); } }, svg("M6 6l12 12M18 6L6 18"), "Cerrar guía");
  const gTira = el("div", { class: "g-tira", role: "list", "aria-label": "Canales" });
  const gVivo = el("button", { type: "button", class: "g-cerrar c-vivo g-vivo", title: "Ir a lo más actual", "aria-label": "En vivo: ir a lo más actual", onclick: () => { Player.irAlVivo(); pintarVivo(); mostrarGuia(); } }, el("i"), "EN VIVO");
  const flechaTira = (lado) => el("button", { type: "button", class: "g-flecha", "aria-label": lado < 0 ? "Canales anteriores" : "Más canales",
    onclick: () => gTira.scrollBy({ left: lado * gTira.clientWidth, behavior: "smooth" }) }, svg(lado < 0 ? "M15 6l-6 6 6 6" : "M9 6l6 6-6 6", 2.4));
  const gAtras = flechaTira(-1), gAdelante = flechaTira(1);
  const guiaCompleta = el("div", { class: "g-capa" },
    el("section", { class: "g-info", "aria-live": "polite" }, el("div", { class: "g-fila1" }, gNum, gNombre), gTitulo, gHoras),
    el("div", { class: "g-barra" }, gChips, el("span", { class: "g-acciones" }, gVivo, gFav, gSonido, gCerrar)),
    el("div", { class: "g-canales" }, gAtras, gTira, gAdelante));
  pantallaVideo.append(guiaCompleta);

  let enCompleta = false, ocultarT = 0, tiraLista = [], tiraMostrados = 0;
  const conGuia = () => matchMedia("(min-width: 861px) and (min-height: 560px)").matches;
  const guiaVisible = () => enCompleta && pantallaVideo.classList.contains("con-guia");
  function mostrarGuia() {
    if (!enCompleta || !conGuia() || Date.now() < cerradaHasta) return;
    if (!pantallaVideo.classList.contains("con-guia")) { pantallaVideo.classList.add("con-guia"); pintarTira(false); }
    clearTimeout(ocultarT);
    ocultarT = setTimeout(() => ocultarGuia(false), 5000);
  }
  function ocultarGuia(forzar) {
    clearTimeout(ocultarT);
    // Mientras te mueves con el teclado por la guía, se queda (mover el mouse ya la mantiene).
    if (!forzar && guiaCompleta.querySelector(":focus-visible")) { ocultarT = setTimeout(() => ocultarGuia(false), 3000); return; }
    if (guiaCompleta.contains(document.activeElement)) document.activeElement.blur();
    pantallaVideo.classList.remove("con-guia");
  }
  function pintarSonido() {
    const mudo = Player.video?.muted;
    gSonido.setAttribute("aria-label", mudo ? "Activar sonido" : "Silenciar");
    gSonido.replaceChildren(svg(mudo ? SONIDO_NO : SONIDO_SI));
  }
  const cambioCompleta = () => {
    enCompleta = (document.fullscreenElement || document.webkitFullscreenElement) === pantallaVideo;
    pantallaVideo.classList.toggle("completa", enCompleta);
    // En la compu, en pantalla completa, la guía reemplaza a la barra (si no, se encimarían).
    const guia = enCompleta && conGuia();
    pantallaVideo.classList.toggle("completa-guia", guia);
    if (!BARRA_PROPIA) Player.video.controls = !guia;
    if (guia) { pintarSonido(); if (Player.canal) pintarGuiaInfo(Player.canal); pintarTira(true); cerradaHasta = 0; mostrarGuia(); }
    else { clearTimeout(ocultarT); pantallaVideo.classList.remove("con-guia"); }
  };
  document.addEventListener("fullscreenchange", cambioCompleta);
  document.addEventListener("webkitfullscreenchange", cambioCompleta);
  pantallaVideo.addEventListener("mousemove", mostrarGuia);
  pantallaVideo.addEventListener("click", (e) => { if (enCompleta && !guiaCompleta.contains(e.target)) mostrarGuia(); });
  pantallaVideo.addEventListener("dblclick", (e) => { if (!guiaCompleta.contains(e.target) && !controles.contains(e.target)) alternarCompleta(); });
  Player.video.addEventListener("volumechange", () => { if (enCompleta) pintarSonido(); });
  const teclaCompleta = (e) => {
    if (!enCompleta || !conGuia()) return;
    const antes = guiaVisible();
    mostrarGuia();
    if (e.key !== "ArrowRight" && e.key !== "ArrowLeft") return;
    // ← → pasan de canal en la tira (Enter lo pone).
    const tarjetas = [...gTira.children];
    if (!tarjetas.length) return;
    e.preventDefault();
    let i = tarjetas.indexOf(document.activeElement);
    if (i < 0) i = Math.max(0, tarjetas.findIndex((t) => t.classList.contains("on")));
    else if (antes) i = Math.max(0, Math.min(tarjetas.length - 1, i + (e.key === "ArrowRight" ? 1 : -1)));
    tarjetas[i].focus();
    tarjetas[i].scrollIntoView({ inline: "nearest", block: "nearest", behavior: "smooth" });
  };
  document.addEventListener("keydown", teclaCompleta);

  function pintarGuiaInfo(c) {
    gNum.textContent = c.num;
    gNombre.textContent = c.nombre;
    const { ahora, sigue } = Guia.ahora(c);
    gTitulo.textContent = ahora ? ahora[2] || c.nombre : c.nombre;
    const partes = [];
    if (ahora) {
      const pct = Math.max(0, Math.min(100, ((ahoraSeg() - ahora[0]) / (ahora[1] - ahora[0])) * 100));
      partes.push(el("span", {}, `Ahora, ${hhmm(ahora[0])} a ${hhmm(ahora[1])}`), el("span", { class: "g-av" }, el("i", { style: `width:${pct.toFixed(0)}%` })),
        el("span", { class: "g-tenue" }, `quedan ${Math.max(1, Math.round((ahora[1] - ahoraSeg()) / 60))} min`));
    } else partes.push(el("span", {}, "Sin guía por ahora · En vivo"));
    if (sigue) partes.push(el("span", { class: "g-punto" }, "·"), el("span", { class: "g-tenue" }, `Después, ${hhmm(sigue[0])} ${sigue[2]}`));
    gHoras.replaceChildren(...partes);
    const esFav = favoritos().has(c.sid);
    gFav.setAttribute("aria-label", esFav ? "Quitar de favoritos" : "Agregar a favoritos");
    gFav.firstChild.src = ICONO(esFav ? "star_fill" : "star");
  }
  function tarjetaDe(c) {
    const logo = el("span", { class: "logo-canal" });
    const t = el("button", { type: "button", class: "g-card", role: "listitem", onclick: () => { elegirCanal(c); mostrarGuia(); } },
      el("span", { class: "g-cab" }, logo, el("span", { class: "g-n" }, c.num), el("span", { class: "g-nom" }, c.nombre), el("span", { class: "tag" }, el("i"), "En pantalla")),
      el("span", { class: "g-cuerpo" }, el("span", { class: "g-prog" }), el("span", { class: "g-av" }, el("i")), el("span", { class: "g-sig" })));
    t._canal = c;
    pintarLogo(logo, c);
    pintarTarjeta(t);
    return t;
  }
  function pintarTarjeta(t) {
    const c = t._canal;
    const { ahora, sigue } = Guia.ahora(c);
    t.querySelector(".g-prog").textContent = ahora ? ahora[2] || c.nombre : "Sin guía por ahora · En vivo";
    const av = t.querySelector(".g-av");
    av.style.visibility = ahora ? "" : "hidden";
    if (ahora) av.firstChild.style.width = Math.max(0, Math.min(100, ((ahoraSeg() - ahora[0]) / (ahora[1] - ahora[0])) * 100)).toFixed(0) + "%";
    t.querySelector(".g-sig").textContent = sigue ? `Después, ${hhmm(sigue[0])} ${sigue[2]}` : "";
    t.classList.toggle("on", Player.canal?.sid === c.sid);
  }
  const TIRA_POR_VEZ = 40;
  function pintarTira(desdeCero) {
    if (!enCompleta || !conGuia()) return;
    if (desdeCero || !gTira.children.length) {
      const a = canalesDelFiltro();
      gTira.replaceChildren();
      gTira.scrollLeft = 0;
      tiraMostrados = 0;
      tiraLista = a || [];
      if (!a) { gTira.append(el("p", { class: "g-vacio" }, "Cargando canales…")); return; }
      if (!a.length) { gTira.append(el("p", { class: "g-vacio" }, filtro === "favoritos" ? "Todavía no tienes favoritos." : "No hay canales aquí.")); revisarFlechasTira(); return; }
      // Empieza en el canal que estás viendo.
      const i = Player.canal ? a.findIndex((c) => c.sid === Player.canal.sid) : -1;
      masTira(Math.max(TIRA_POR_VEZ, i + 8));
      const on = gTira.querySelector(".g-card.on");
      if (on) gTira.scrollLeft = Math.max(0, on.offsetLeft - gTira.offsetLeft - 8);
      (O.esLista ? Guia.lista(O.codigo) : Promise.all([...new Set(tiraLista.slice(0, tiraMostrados).map((c) => c.cat))].slice(0, 8).map((cat) => Guia.grupo(cat))))
        .then(() => { for (const t of gTira.children) if (t._canal) pintarTarjeta(t); });
    } else for (const t of gTira.children) if (t._canal) pintarTarjeta(t);
    revisarFlechasTira();
  }
  function masTira(n = TIRA_POR_VEZ) {
    const mas = tiraLista.slice(tiraMostrados, tiraMostrados + n);
    tiraMostrados += mas.length;
    gTira.append(...mas.map(tarjetaDe));
  }
  function revisarFlechasTira() {
    gAtras.disabled = gTira.scrollLeft <= 2;
    gAdelante.disabled = gTira.scrollLeft + gTira.clientWidth >= gTira.scrollWidth - 2 && tiraMostrados >= tiraLista.length;
  }
  gTira.addEventListener("scroll", () => {
    if (gTira.scrollLeft + gTira.clientWidth > gTira.scrollWidth - gTira.clientWidth && tiraMostrados < tiraLista.length) masTira();
    revisarFlechasTira();
    mostrarGuia();
  }, { passive: true });
  gTira.addEventListener("wheel", (e) => {
    if (Math.abs(e.deltaY) <= Math.abs(e.deltaX)) return;
    e.preventDefault();
    gTira.scrollLeft += e.deltaY;
  }, { passive: false });
  gChips.addEventListener("wheel", (e) => {
    if (Math.abs(e.deltaY) <= Math.abs(e.deltaX) || gChips.scrollWidth <= gChips.clientWidth) return;
    e.preventDefault();
    gChips.scrollLeft += e.deltaY;
  }, { passive: false });

  // --- cambiar de lista (Fuente Autorizada o una lista M3U)
  function alternarMenuOrigen(abrir) {
    const ab = abrir ?? menuOrigen.hidden;
    if (ab) pintarMenuOrigen();
    menuOrigen.hidden = !ab;
    bOrigen.setAttribute("aria-expanded", String(ab));
  }
  function pintarMenuOrigen() {
    menuOrigen.replaceChildren(...origenes.map((o) => {
      const n = o.src.todos?.length;
      return el("button", { type: "button", class: "origen-op" + (o === origen ? " on" : ""), role: "menuitemradio", "aria-checked": String(o === origen), onclick: () => cambiarOrigen(o) },
        el("span", { class: "origen-op-txt" }, el("b", {}, o.nombre), el("small", {}, `${o.tipo}${n ? ` · ${n.toLocaleString("es-MX")} canales` : ""}`)),
        o === origen ? icoSvg("M5 12.5l4.5 4.5L19 7.5", 2.6) : null);
    }));
  }
  function cambiarOrigen(o) {
    alternarMenuOrigen(false);
    if (o === origen) return;
    guardar(claveP("origen"), o.id);
    Player.cortar();
    Player.soltar();
    Player.canal = null;
    pantallaTV();
  }
  const cerrarMenuFuera = (e) => { if (!menuOrigen.hidden && !menuOrigen.contains(e.target) && !bOrigen.contains(e.target)) alternarMenuOrigen(false); };
  document.addEventListener("click", cerrarMenuFuera);
  const teclaEsc = (e) => {
    if (e.key !== "Escape") return;
    if (!menuOrigen.hidden) alternarMenuOrigen(false);
    else if (corrigiendo) cerrarCorregir();
  };
  document.addEventListener("keydown", teclaEsc);

  // --- Corregir guía (como en la tele): las señales del canal en las guías, la del proveedor y «Correr la hora».
  // Lo que eliges se ve al momento en esta compu y, al cerrar, se guarda en el portal para toda la familia.
  let corrigiendo = null; // { c, fix: {alt, m}, cambio, cargado }
  async function revisarCorregir(c) {
    bCorregir.hidden = true;
    if (corrigiendo && corrigiendo.c.sid !== c.sid) cerrarCorregir();
    if (c.url || !Fuente.codigo) return;
    const [d] = await Promise.all([Guia.alt(c), Guia.bajarFamilia().catch(() => [])]);
    if (Player.canal?.sid !== c.sid) return;
    bCorregir.hidden = !(d || c.tvg);
    pintarFicha(c);
    for (const fila of lista.children) if (fila._canal?.sid === c.sid) pintarFila(fila);
  }
  const fixInicial = (c) => { const d = Guia.alts.get(c.sid)?.d; return Guia.fixDe(c) || { alt: String(d?.f || ""), m: Number(d?.m) || 0 }; };
  async function abrirCorregir() {
    const c = Player.canal;
    if (!c || c.url) return;
    corrigiendo = { c, fix: fixInicial(c), cambio: false, cargado: false };
    corregir.hidden = false;
    bCorregir.classList.add("fuerte");
    pintarCorregir();
    await Promise.all([Guia.alt(c), Guia.bajarFamilia(true).catch(() => []), c.tvg ? Guia.corta(c, true) : null]);
    if (corrigiendo?.c !== c) return;
    if (!corrigiendo.cambio) corrigiendo.fix = fixInicial(c);
    corrigiendo.cargado = true;
    pintarCorregir();
  }
  function cerrarCorregir() {
    const k = corrigiendo;
    corrigiendo = null;
    corregir.hidden = true;
    bCorregir.classList.remove("fuerte");
    if (!k || !k.cambio) return;
    const d = Guia.alts.get(k.c.sid)?.d;
    const clave = d?.k || (k.c.tvg ? k.c.tvg.toLowerCase() : "");
    if (!clave) return;
    const nombreGuia = !k.fix.alt ? "Automática" : k.fix.alt.startsWith("proveedor|") ? "Del proveedor" : (d?.a.find((a) => a[0] === k.fix.alt)?.[1] || "");
    api("/guias", { method: "POST", body: { clave, alt: k.fix.alt, guia: nombreGuia, correr: k.fix.m, canal: k.c.nombre, num: k.c.num } })
      .then((r) => toast(r.ok ? "Listo: la guía quedó corregida para toda la familia." : (r.data?.error || "No se pudo guardar la corrección.")));
  }
  function elegirFix(alt, m) {
    const k = corrigiendo;
    if (!k) return;
    k.fix = { alt, m };
    k.cambio = true;
    Guia.guardarFixLocal(k.c.sid, alt, m);
    pintarCorregir();
    pintarFicha(k.c);
    for (const fila of lista.children) if (fila._canal?.sid === k.c.sid) pintarFila(fila);
  }
  function pintarCorregir() {
    const k = corrigiendo;
    if (!k) return;
    const c = k.c, d = Guia.alts.get(c.sid)?.d;
    const alts = d ? d.a.filter((a) => Array.isArray(a) && a.length >= 3).map((a) => ({ key: String(a[0]), n: String(a[1]), progs: a[2] })) : [];
    const corta = Guia.cortas.get(c.sid)?.progs;
    const prov = c.tvg && corta?.length ? { key: "proveedor|" + c.tvg, n: "Del proveedor", progs: corta } : null;
    const todas = prov ? [...alts, prov] : alts;
    const fam = d?.k ? Guia.familia.lista.find((x) => x.clave === d.k) : null;
    const quien = fam?.quien ? String(fam.quien).split(" · ")[0] : "";
    const usada = Number.isInteger(d?.u) && d.u >= 0 && Array.isArray(d.a[d.u]) ? String(d.a[d.u][0]) : "";
    const sh = k.fix.m * 60;
    const ahoraDe = (progs) => {
      const t = ahoraSeg();
      const x = progs.find((p) => p[0] + sh <= t && t < p[1] + sh);
      return x ? `Ahora: ${x[2]} · ${hhmm(x[0] + sh)} a ${hhmm(x[1] + sh)}` : "Ahora: sin información";
    };
    const opcion = (key, titulo, linea) => {
      const on = k.fix.alt === key;
      const reco = !!quien && String(fam.alt || "") === key;
      const tag = on ? (reco ? "Recomendada" : "Elegida") : k.fix.alt === "" && key && key === usada ? "La que usas" : reco ? "Recomendada" : "";
      return el("button", { type: "button", role: "radio", "aria-checked": String(on), class: "cg-op" + (on ? " on" : ""), onclick: () => elegirFix(key, k.fix.m) },
        el("span", { class: "cg-radio" }, el("i")),
        el("span", { class: "cg-txt" },
          el("span", { class: "cg-t" }, el("b", {}, titulo), tag ? el("span", { class: "cg-tag" + (tag === "Recomendada" ? " reco" : "") }, tag) : null),
          el("span", { class: "cg-l" }, linea + (reco ? ` · la eligió ${quien}` : ""))));
    };
    const autoLinea = usada ? `Ahora usa: ${alts.find((a) => a.key === usada)?.n || ""}` : "SAGA+ elige la que mejor coincide";
    corregir.replaceChildren(
      el("div", { class: "cg-cab" },
        el("div", {}, el("h2", {}, `Guía de ${c.nombre}`), el("p", {}, "Elige la que coincida con lo que ves en el video de la izquierda")),
        el("button", { type: "button", class: "cg-cerrar", "aria-label": "Cerrar", onclick: cerrarCorregir }, icoSvg("M6 6l12 12M18 6L6 18", 2.4))),
      el("div", { class: "cg-ops", role: "radiogroup", "aria-label": "Guías del canal" },
        opcion("", "Automático", autoLinea),
        ...todas.map((a) => opcion(a.key, a.n, ahoraDe(a.progs))),
        !todas.length ? el("p", { class: "cg-nada" }, k.cargado ? "Este canal no trae otras señales en las guías." : "Buscando las señales de este canal…") : null),
      el("div", { class: "cg-correr" },
        el("span", {}, el("b", {}, "Correr la hora"), el("small", {}, "Si la guía va adelantada o atrasada")),
        el("button", { type: "button", "aria-label": "Menos 5 minutos", onclick: () => elegirFix(k.fix.alt, Math.max(-180, k.fix.m - 5)) }, "−"),
        el("b", { class: "cg-min" }, corrimientoTxt(k.fix.m)),
        el("button", { type: "button", "aria-label": "Más 5 minutos", onclick: () => elegirFix(k.fix.alt, Math.min(180, k.fix.m + 5)) }, "+")),
      el("p", { class: "cg-pie" }, "Lo que elijas se arregla para toda la familia: en la web, la onn y el Roku."));
  }

  // --- favoritos con la cuenta: al entrar y cada minuto
  async function traerFavoritos() {
    // (y los canales que viste en tus otros aparatos)
    RecientesCuenta.traer().then((r) => { if (r && app.contains(yo) && filtro === "recientes") pintarLista(true); }).catch(() => {});
    if (!(await SyncFavs.sincronizar().catch(() => false))) return;
    if (!app.contains(yo)) return;
    if (filtro === "favoritos") pintarLista(true); else marcarFilas();
    if (Player.canal) pintarFicha(Player.canal);
  }
  const favsT = setInterval(traerFavoritos, 60_000);

  // --- reloj
  const relojT = setInterval(pintarTiempos, 30_000);
  function pintarTiempos() {
    const t = hhmm(ahoraSeg());
    hora.textContent = t;
    ahoraCol.lastChild.textContent = `${filtro === "recientes" ? "RECIENTES  ·  " : ""}AHORA · ${t}`;
    if (Player.canal) pintarFicha(Player.canal);
    for (const fila of lista.children) if (fila._canal) pintarFila(fila);
    if (guiaVisible()) pintarTira(false);
  }

  // --- ficha
  function pintarLogo(caja, c) {
    caja.replaceChildren();
    if (c.logo) {
      const img = el("img", { src: c.logo, alt: "", loading: "lazy", referrerpolicy: "no-referrer" });
      img.addEventListener("error", () => { caja.replaceChildren(c.nombre); }, { once: true });
      caja.append(img);
    } else caja.append(c.nombre);
  }
  function pintarFicha(c) {
    fNum.textContent = c.num;
    if (fLogo._sid !== c.sid) { pintarLogo(fLogo, c); fLogo._sid = c.sid; }
    fNombre.textContent = c.nombre;
    const grupoC = O.grupos.find((g) => g.id === c.cat);
    donde.textContent = `${origen?.nombre || "TV"}${grupoC ? " · " + grupoC.nombre : ""}`;
    const { ahora, sigue } = Guia.ahora(c);
    if (ahora) {
      const pct = Math.max(0, Math.min(100, ((ahoraSeg() - ahora[0]) / (ahora[1] - ahora[0])) * 100));
      fTitulo.textContent = ahora[2] || c.nombre;
      fBarra.style.width = pct.toFixed(0) + "%";
      fHoras.replaceChildren(el("span", {}, `Ahora, ${hhmm(ahora[0])} a ${hhmm(ahora[1])}`), el("span", { class: "barra" }, fBarra), el("span", { class: "quedan" }, `quedan ${Math.max(1, Math.round((ahora[1] - ahoraSeg()) / 60))} min`));
      fDesc.textContent = ahora[3] || "";
    } else {
      fTitulo.textContent = c.nombre;
      fHoras.replaceChildren(el("span", {}, "Sin guía por ahora · En vivo"));
      fDesc.textContent = "";
    }
    fDespues.textContent = sigue ? `Después · ${hhmm(sigue[0])} ${sigue[2]}` : "";
    const esFav = favoritos().has(c.sid);
    bFav.setAttribute("aria-label", esFav ? "Quitar de favoritos" : "Agregar a favoritos");
    bFav.firstChild.src = ICONO(esFav ? "star_fill" : "star");
    if (enCompleta) pintarGuiaInfo(c);
    pintarMasTarde(c);
  }
  bFav.addEventListener("click", () => {
    if (!Player.canal) return;
    const si = alternarFavorito(Player.canal);
    toast(si ? "Agregado a tus favoritos." : "Quitado de tus favoritos.");
    pintarFicha(Player.canal);
    if (filtro === "favoritos") pintarLista(true); else marcarFilas();
  });

  // --- chips y lista
  function ponerFiltro(f) {
    filtro = f;
    guardar(claveO("filtro"), f);
    for (const b of chips.children) b.classList.toggle("on", b.dataset.f === f);
    for (const b of gChips.children) b.classList.toggle("on", b.dataset.f === f);
    chips.querySelector(".chip.on")?.scrollIntoView({ inline: "nearest", block: "nearest", behavior: "smooth" });
    pintarLista(true);
    pintarTira(true);
    pintarTiempos();
  }
  function pintarChips() {
    const visibles = O.grupos.filter((g) => !(perfil.infantil && ADULTO.test(g.nombre)));
    const items = [["favoritos", "★ Favoritos"], ["todos", "Todos"], ["recientes", "Recientes"], ...visibles.map((g) => ["g" + g.id, g.nombre])];
    chips.replaceChildren(...items.map(([f, t]) => el("button", { type: "button", class: "chip" + (f === filtro ? " on" : ""), "data-f": f, onclick: () => ponerFiltro(f) }, t)));
    gChips.replaceChildren(...items.map(([f, t]) => el("button", { type: "button", class: "chip" + (f === filtro ? " on" : ""), "data-f": f, onclick: () => { ponerFiltro(f); mostrarGuia(); } }, t)));
    requestAnimationFrame(() => { chips.querySelector(".chip.on")?.scrollIntoView({ inline: "nearest", block: "nearest" }); revisarFlechas(); });
  }
  const malosInfantil = () => new Set(perfil.infantil ? O.grupos.filter((g) => ADULTO.test(g.nombre)).map((g) => g.id) : []);
  /** Los canales del filtro, o null si todavía no llegan del proveedor. */
  function canalesDelFiltro() {
    const malos = malosInfantil();
    let a;
    if (filtro === "favoritos") a = deLista("favs").map((x) => O.porId.get(x.sid) || x);
    else if (filtro === "recientes") a = deLista("recientes").map((x) => O.porId.get(x.sid) || x);
    else if (filtro.startsWith("g")) {
      a = O.porGrupo.get(filtro.slice(1));
      if (!a) return null;
    } else {
      // Todos (y la búsqueda): con la lista completa; mientras llega, lo que ya se tiene.
      a = O.cargados();
    }
    if (busqueda) a = (O.todos || a).filter((c) => c.nombre.toLowerCase().includes(busqueda) || String(c.num) === busqueda);
    a = a.filter((c) => !malos.has(c.cat));
    if (!O.esLista && !busqueda) a = acomodado(a);
    return a;
  }
  // El orden de cada grupo se guarda mientras lo recorres; se rehace si llegó guía nueva o cada 10 minutos
  // (los partidos van pasando de «más tarde» a «en vivo» y a «ya pasó»).
  const ordenes = new Map();
  const nombresGrupo = new Map();
  function acomodado(a) {
    if (filtro === "recientes") return a;
    if (filtro === "favoritos") {
      // Como en la tele: primero los que traen guía (en el orden en que los guardaste) y al final los que no.
      const t = Date.now() / 1000;
      const con = (c) => Orden.conGuia(c, nombresGrupo.get(c.cat), t);
      return [...a.filter(con), ...a.filter((c) => !con(c))];
    }
    const clave = `${filtro}|${Guia.ver}|${Math.floor(Date.now() / 600_000)}|${a.length}`;
    const ya = ordenes.get(filtro);
    if (ya && ya.clave === clave) return ya.a;
    if (!nombresGrupo.size) for (const g of O.grupos) nombresGrupo.set(g.id, g.nombre);
    const r = Orden.acomodar(a, (c) => nombresGrupo.get(c.cat));
    ordenes.set(filtro, { clave, a: r });
    return r;
  }
  function filaDe(c) {
    const fila = el("button", { type: "button", class: "fila", role: "listitem", onclick: () => elegirCanal(c) },
      el("span", { class: "logo-canal" }),
      el("span", { class: "tarjeta" },
        el("span", { class: "l1" }, el("span", { class: "n" }, c.num), el("span", { class: "t" }), el("img", { class: "fav", src: ICONO("star_fill"), alt: "Favorito" }), el("span", { class: "tag" }, el("i"), "En pantalla")),
        el("span", { class: "q" }),
        el("span", { class: "l3" }, el("span", { class: "hr" }), el("span", { class: "dp" }, "DESPUÉS"), el("span", { class: "sg" })),
        el("span", { class: "av" }, el("i"))));
    fila._canal = c;
    pintarLogo(fila.firstChild, c);
    pintarFila(fila);
    return fila;
  }
  function pintarFila(fila) {
    const c = fila._canal;
    const { ahora, sigue } = Guia.ahora(c);
    const t = fila.querySelector(".t"), q = fila.querySelector(".q"), l3 = fila.querySelector(".l3"), av = fila.querySelector(".av i");
    if (ahora) {
      t.textContent = ahora[2] || c.nombre;
      q.textContent = `${c.nombre} · quedan ${Math.max(1, Math.round((ahora[1] - ahoraSeg()) / 60))} min`;
      av.parentElement.style.display = "";
      av.style.width = Math.max(0, Math.min(100, ((ahoraSeg() - ahora[0]) / (ahora[1] - ahora[0])) * 100)).toFixed(0) + "%";
    } else {
      t.textContent = c.nombre;
      q.textContent = "Sin guía por ahora · En vivo";
      av.parentElement.style.display = "none";
    }
    if (sigue) {
      l3.style.display = "";
      l3.querySelector(".hr").textContent = hhmm(sigue[0]);
      l3.querySelector(".sg").textContent = sigue[2];
    } else l3.style.display = "none";
  }
  function marcarFilas() {
    const f = favoritos();
    for (const fila of lista.children) {
      if (!fila._canal) continue;
      fila.classList.toggle("on", Player.canal?.sid === fila._canal.sid);
      fila.classList.toggle("es-fav", f.has(fila._canal.sid));
    }
    for (const t of gTira.children) if (t._canal) t.classList.toggle("on", Player.canal?.sid === t._canal.sid);
  }
  const POR_VEZ = 60;
  function pintarLista(desdeCero) {
    if (desdeCero) {
      const a = canalesDelFiltro();
      lista.replaceChildren();
      lista.scrollTop = 0;
      mostrados = 0;
      if (!a) {
        // El grupo todavía no llega: se pide y se pinta cuando llegue (si sigues en ese grupo).
        const pedido = filtro;
        lista.append(el("p", { class: "vacio" }, "Cargando canales…"));
        O.grupo(pedido.slice(1)).then(() => { if (filtro === pedido) pintarLista(true); }).catch((e) => {
          if (filtro !== pedido) return;
          lista.replaceChildren(el("p", { class: "vacio" }, "Tu proveedor tardó en mandar este grupo. ",
            el("button", { type: "button", class: "chip", onclick: () => pintarLista(true) }, "Volver a intentar"),
            el("br"), el("small", { style: "color:#8A9BB8" }, `Detalle para Fito: ${String(e?.message || "").slice(0, 80)}`)));
        });
        return;
      }
      canalesVista = a;
    }
    const mas = canalesVista.slice(mostrados, mostrados + POR_VEZ);
    mostrados += mas.length;
    centinela.remove();
    lista.append(...mas.map(filaDe));
    if (mostrados < canalesVista.length) lista.append(centinela);
    const faltaCompleta = !O.todos && (filtro === "todos" || busqueda);
    if (faltaCompleta && mostrados >= canalesVista.length) lista.append(el("p", { class: "vacio" }, "Cargando el resto de los canales…"));
    if (!canalesVista.length && !faltaCompleta) {
      lista.replaceChildren(el("p", { class: "vacio" },
        filtro === "favoritos" ? "Todavía no tienes favoritos. Elige un canal y dale a la estrella." :
        filtro === "recientes" ? "Aquí van a aparecer los canales que veas." :
        busqueda ? "No hay canales con ese nombre." : "No hay canales en este grupo."));
    }
    marcarFilas();
    pedirGuias(mas);
  }
  const observador = "IntersectionObserver" in window ? new IntersectionObserver((e) => { if (e.some((x) => x.isIntersecting)) pintarLista(false); }, { root: null, rootMargin: "400px" }) : null;
  observador?.observe(centinela);

  async function pedirGuias(canales) {
    if (O.esLista) {
      await Guia.lista(O.codigo);
      for (const fila of lista.children) if (fila._canal) pintarFila(fila);
      if (Player.canal) pintarFicha(Player.canal);
      if (guiaVisible()) pintarTira(false);
      return;
    }
    const cats = [...new Set(canales.map((c) => c.cat))].slice(0, 8);
    const verAntes = Guia.ver, filtroAntes = filtro;
    await Promise.all(cats.map((cat) => Guia.grupo(cat)));
    // Llegó la guía del grupo: si sigues arriba (no has bajado), se acomoda con ella, como en la tele al entrar.
    if (Guia.ver !== verAntes && filtro === filtroAntes && !busqueda && filtro !== "recientes" && lista.scrollTop < 8 && document.activeElement?.closest?.(".lista") == null) {
      const antes = canalesVista.slice(0, 12).map((c) => c.sid).join();
      const nuevo = canalesDelFiltro();
      if (nuevo && nuevo.slice(0, 12).map((c) => c.sid).join() !== antes) { pintarLista(true); return; }
    }
    // Los que en «Corregir guía» quedaron con la del proveedor: se le pide a él (de 3 en 3, los primeros 24).
    const delProveedor = canales.filter((c) => Guia.entrada(c)?.p).slice(0, 24);
    // Los corregidos: su hora se acomoda sola con la guía del proveedor (de 3 en 3, los primeros 24).
    (async () => {
      await Guia.bajarCorregidos();
      const corregidos = canales.filter((c) => Guia.seAcomodaSola(c)).slice(0, 24);
      for (let i = 0; i < corregidos.length; i += 3) {
        await Promise.all(corregidos.slice(i, i + 3).map((c) => Guia.ajuste(c)));
        for (const fila of lista.children) if (fila._canal && corregidos.includes(fila._canal)) pintarFila(fila);
        if (Player.canal && corregidos.some((c) => c.sid === Player.canal.sid)) pintarFicha(Player.canal);
        if (guiaVisible()) for (const t of gTira.children) if (t._canal && corregidos.includes(t._canal)) pintarTarjeta(t);
      }
    })();
    (async () => {
      for (let i = 0; i < delProveedor.length; i += 3) {
        await Promise.all(delProveedor.slice(i, i + 3).map((c) => Guia.corta(c)));
        for (const fila of lista.children) if (fila._canal && delProveedor.includes(fila._canal)) pintarFila(fila);
        if (Player.canal && delProveedor.some((c) => c.sid === Player.canal.sid)) pintarFicha(Player.canal);
      }
    })();
    for (const fila of lista.children) if (fila._canal && cats.includes(fila._canal.cat)) pintarFila(fila);
    if (Player.canal && cats.includes(Player.canal.cat)) pintarFicha(Player.canal);
    if (guiaVisible()) for (const t of gTira.children) if (t._canal && cats.includes(t._canal.cat)) pintarTarjeta(t);
  }

  function elegirCanal(c) {
    if (Player.canal?.sid === c.sid && (Player.motor || Player.hls || Player.video.src) && !Player.video.paused) return;
    Player.elegir(c);
    pintarFicha(c);
    marcarFilas();
    Guia.de(c).then(() => {
      pintarFicha(c);
      if (!Guia.progs(c)) Guia.corta(c).then(() => { if (Player.canal?.sid === c.sid) pintarFicha(c); });
      Guia.bajarCorregidos().then(() => Guia.ajuste(c)).then(() => { if (Player.canal?.sid === c.sid) pintarFicha(c); });
    });
    // «Corregir guía»: sus señales y lo que corrigió la familia (para que salga como en la tele).
    revisarCorregir(c);
  }

  // --- ajustes
  function panelAjustes() {
    const cerrar = () => panel.remove();
    const panel = el("div", { class: "panel", onclick: (e) => { if (e.target === panel) cerrar(); } },
      el("div", { class: "caja", role: "dialog", "aria-modal": "true", "aria-label": "Ajustes" },
        el("h2", {}, "Ajustes"),
        el("p", { class: "quien" }, `${cuenta.usuario?.nombre || ""} · viendo como ${perfil.nombre}`),
        el("button", { type: "button", class: "pildora", onclick: () => { cerrar(); pantallaPerfiles(); } }, "Cambiar de perfil"),
        el("button", { type: "button", class: "pildora", onclick: async () => {
          cerrar();
          Player.apagar(true);
          await api("/salir", { method: "POST" });
          Sesion.quitar();
          pantallaEntrar("Se cerró la sesión en esta compu.");
        } }, "Cerrar sesión en esta compu"),
        el("button", { type: "button", class: "pildora", onclick: cerrar }, "Listo")));
    document.body.append(panel);
    panel.querySelector("button").focus();
  }

  // --- arranque de la TV
  hora.textContent = hhmm(ahoraSeg());
  pintarTiempos();
  if (!cuenta.acceso?.ok) {
    ui.avisar("Tu cuenta no tiene acceso en este momento", "Habla con Fito para renovarla.");
    return;
  }
  if (!origen) {
    ui.avisar("Tu cuenta todavía no tiene TV en vivo", "Habla con Fito para que te agregue la Fuente o una lista.");
    return;
  }
  ui.cargando(true);
  lista.replaceChildren(el("p", { class: "vacio" }, "Cargando tus canales… la primera vez puede tardar hasta un minuto."));
  const fallaCarga = (e) => {
    console.warn(e);
    const msg = String(e?.message || "");
    const detalle = el("p", { style: "font-size:12px;color:#8A9BB8" }, `Detalle para Fito: ${msg.slice(0, 80)} · ${navegador()}`);
    // Si una lista M3U no se puede leer aquí, con un botón regresas a la Fuente Autorizada.
    if (O.esLista && cuenta.fuente) {
      ui.avisar("No se pudieron cargar los canales", `La lista «${origen.nombre}» no se puede abrir en la web por ahora. En tu tele sí funciona.`, "Ver Fuente Autorizada",
        () => { guardar(claveP("origen"), "fuente"); pantallaTV(); },
        el("div", {}, detalle, el("button", { type: "button", class: "pildora", style: "margin:0 auto 14px", onclick: () => pantallaTV() }, "Volver a intentar")));
      return;
    }
    ui.avisar("No se pudieron cargar los canales", O.esLista ? `La lista «${origen.nombre}» no respondió. Vuelve a intentar en un momento.` : msg.startsWith("El proveedor") ? msg : "Tu proveedor está tardando en contestar. Vuelve a intentar en un momento.", "Volver a intentar", () => pantallaTV(), detalle);
  };
  (O.listo ? Promise.resolve() : O.esLista ? O.cargar() : Fuente.cargando || Fuente.cargar(cuenta.fuente)).then(async () => {
    const malos = malosInfantil();
    const visibles = O.grupos.filter((g) => !malos.has(g.id));
    const u0 = leer(claveO("ultimo"), null);
    const ultimo = u0 && typeof u0 === "object" && u0.sid ? u0 : null;
    const valido = (f) => f === "favoritos" || f === "recientes" || f === "todos" || (f.startsWith("g") && visibles.some((g) => "g" + g.id === f));
    if (!valido(filtro)) filtro = ultimo?.cat && visibles.some((g) => g.id === ultimo.cat) ? "g" + ultimo.cat : visibles[0] ? "g" + visibles[0].id : "todos";
    pintarChips();
    if (!visibles.length && !O.todos) {
      ui.cargando(false);
      ui.avisar("No hay canales para enseñar", O.esLista ? "Esta lista no trae canales en vivo." : "Tu proveedor no mandó grupos de canales en vivo.");
      return;
    }
    // El canal con el que se abre: el último que viste (ya se sabe todo de él) o el primero del grupo.
    if (ultimo && ultimo.sid && !malos.has(ultimo.cat) && (O.porId.get(ultimo.sid) || !O.esLista)) elegirCanal(O.porId.get(ultimo.sid) || ultimo);
    const grupoInicial = filtro.startsWith("g") ? filtro.slice(1) : ultimo?.cat || visibles[0]?.id;
    if (grupoInicial && !O.porGrupo.has(grupoInicial)) await O.grupo(grupoInicial);
    ui.cargando(false);
    pintarLista(true);
    traerFavoritos();
    if (!Player.canal) {
      const primero = (canalesDelFiltro() || O.porGrupo.get(grupoInicial) || [])[0];
      if (primero) elegirCanal(primero);
    }
    // La lista completa, sin prisa (para Todos y el buscador).
    O.completa().then(() => {
      if (filtro === "todos" || busqueda || filtro === "favoritos" || filtro === "recientes") pintarLista(true);
      traerFavoritos(); // (ya con todos los canales, los favoritos de la tele traen su nombre y logo)
    }).catch((e) => console.warn(e));
  }).catch(fallaCarga);

  // Al salir de esta pantalla se para el reloj.
  const yo = app.firstChild;
  const vigila = new MutationObserver(() => { if (!app.contains(yo)) {
    clearInterval(relojT); clearInterval(vivoT); clearInterval(favsT); clearTimeout(ocultarT); clearTimeout(barraT); vigila.disconnect(); observador?.disconnect();
    document.removeEventListener("fullscreenchange", cambioCompleta); document.removeEventListener("webkitfullscreenchange", cambioCompleta);
    document.removeEventListener("keydown", teclaCompleta); document.removeEventListener("keydown", teclaPausa);
    document.removeEventListener("keydown", teclaEsc); document.removeEventListener("click", cerrarMenuFuera);
    document.removeEventListener("fullscreenchange", pintarControles); document.removeEventListener("webkitfullscreenchange", pintarControles);
  } });
  vigila.observe(app, { childList: true });
}

arrancar();
