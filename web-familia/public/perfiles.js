// ------------------------------------------------------------------ Crear y editar perfiles (como en la tele)
const NOMBRE_AVATAR = {
  nina: "Niña con trenzas y moños", nino: "Niño con sudadera roja", chava: "Chava con audífonos", chavo: "Chavo con gorra",
  mama: "Mamá con trenzas y aretes", papa: "Papá con barba y guayabera", abuela: "Abuelita con lentes y rebozo", abuelo: "Abuelito con sombrero",
  perrito: "Perrito con paliacate", gatito: "Gatito con cascabel", ajolote: "Ajolote", xolo: "Xoloitzcuintle", jaguar: "Jaguarcito",
};
const MAX_PERFILES = 4;
/** Las fotos en el orden de la tele. */
const ORDEN_AVATARES = () => [...Object.keys(NOMBRE_AVATAR).filter((a) => AVATARES.includes(a)), ...AVATARES.filter((a) => !NOMBRE_AVATAR[a])];

/** Un id como los de la tele (12 letras y números). Sirve también en http, donde no hay randomUUID. */
function idPerfilNuevo() {
  const b = new Uint8Array(6);
  crypto.getRandomValues(b);
  return [...b].map((x) => x.toString(16).padStart(2, "0")).join("");
}

/** Vuelve a pedir la cuenta (para ver los perfiles como quedaron). */
async function recargarCuenta() {
  const r = await api("/cuenta");
  if (r.ok && r.data) Sesion.cuenta = r.data;
  return r.ok;
}

/** [p] = el perfil a editar, o null para crear uno nuevo. */
function pantallaEditarPerfil(p) {
  Player.apagar(true);
  const nuevo = !p;
  const otros = (Sesion.cuenta?.perfiles || []).filter((x) => !x.borrado && x.id !== p?.id);
  const lista = ORDEN_AVATARES();
  let avatar = lista.includes(p?.avatar) ? p.avatar : lista.find((a) => !otros.some((x) => x.avatar === a)) || lista[0];
  let ninos = !!p?.infantil, confirmar = false, confirmarT = null;

  const entrada = el("input", { type: "text", class: "pe-nombre", maxlength: "20", autocomplete: "off", placeholder: "Escribe el nombre", value: p?.nombre || "", "aria-label": "Tu nombre" });
  const foto = el("img", { class: "pe-foto", src: avatarDe(avatar), alt: "" });
  const nombreVista = el("b", { class: "pe-vista-nombre" });
  const pildora = el("span", { class: "pe-pildora" }, "Solo infantil");
  const error = el("p", { class: "pe-error", role: "alert" });
  const pintarVista = () => {
    const n = entrada.value.trim();
    nombreVista.textContent = n || "Tu nombre";
    nombreVista.classList.toggle("vacio", !n);
    pildora.hidden = !ninos;
    foto.src = avatarDe(avatar);
  };
  entrada.addEventListener("input", () => { error.textContent = ""; pintarVista(); });

  const fotos = lista.map((a) => el("button", { type: "button", role: "radio", class: "pe-av", "aria-label": NOMBRE_AVATAR[a] || a, "aria-checked": String(a === avatar), onclick: () => {
    avatar = a;
    for (const b of rejilla.children) b.setAttribute("aria-checked", String(b === fotos[lista.indexOf(a)]));
    pintarVista();
  } }, el("img", { src: avatarDe(a), alt: "" })));
  const rejilla = el("div", { class: "pe-rejilla", role: "radiogroup", "aria-label": "Foto del perfil" }, fotos);

  const sw = el("button", { type: "button", role: "switch", class: "a-switch", "aria-label": "Perfil infantil", onclick: () => { ninos = !ninos; pintarSw(); pintarVista(); } }, el("i"));
  const pintarSw = () => { sw.setAttribute("aria-checked", String(ninos)); sw.classList.toggle("on", ninos); };
  pintarSw();

  const bGuardar = el("button", { type: "button", class: "pe-boton principal", onclick: () => guardarlo() }, nuevo ? "Crear perfil" : "Guardar");
  const bCancelar = el("button", { type: "button", class: "pe-boton", onclick: () => pantallaPerfiles(true) }, "Cancelar");
  const bBorrar = nuevo ? null : el("button", { type: "button", class: "pe-boton borrar", onclick: () => borrarlo() }, "Borrar perfil");

  const guardarlo = async () => {
    const n = entrada.value.trim();
    if (!n) { error.textContent = "Escribe el nombre del perfil."; entrada.focus(); return; }
    bGuardar.disabled = true;
    bGuardar.textContent = "Guardando…";
    const ahora = Date.now();
    const id = p?.id || idPerfilNuevo();
    const r = await api(`/perfiles/${encodeURIComponent(id)}`, { method: "PUT", body: {
      nombre: n.slice(0, 20), avatar, infantil: ninos, ...(p?.lista_id ? { lista_id: p.lista_id } : {}), creado: p?.creado || ahora, cambiado: ahora,
    } });
    if (!r.ok) {
      error.textContent = r.data?.error || "No se pudo guardar. Vuelve a intentar.";
      bGuardar.disabled = false;
      bGuardar.textContent = nuevo ? "Crear perfil" : "Guardar";
      return;
    }
    await recargarCuenta();
    // Si cambiaste el perfil con el que estás viendo, se usa ya como quedó.
    if (Sesion.perfil?.id === id) Sesion.perfil = (Sesion.cuenta?.perfiles || []).find((x) => x.id === id) || Sesion.perfil;
    toast(nuevo ? `Listo: se creó el perfil de ${n}.` : `Listo: se guardó el perfil de ${n}.`);
    pantallaPerfiles(true);
  };

  const borrarlo = async () => {
    if (!confirmar) {
      confirmar = true;
      bBorrar.textContent = "Pícale otra vez para borrar";
      bBorrar.classList.add("seguro");
      clearTimeout(confirmarT);
      confirmarT = setTimeout(() => { confirmar = false; bBorrar.textContent = "Borrar perfil"; bBorrar.classList.remove("seguro"); }, 5000);
      return;
    }
    clearTimeout(confirmarT);
    bBorrar.disabled = true;
    bBorrar.textContent = "Borrando…";
    const r = await api(`/perfiles/${encodeURIComponent(p.id)}`, { method: "DELETE" });
    if (!r.ok) {
      error.textContent = r.data?.error || "No se pudo borrar. Vuelve a intentar.";
      bBorrar.disabled = false;
      confirmar = false;
      bBorrar.textContent = "Borrar perfil";
      bBorrar.classList.remove("seguro");
      return;
    }
    if (Sesion.perfil?.id === p.id) {
      Sesion.perfil = null;
      try { sessionStorage.removeItem("saga.perfil"); } catch {}
    }
    await recargarCuenta();
    toast(`Se borró el perfil de ${p.nombre}.`);
    pantallaPerfiles(true);
  };

  const raiz = el("div", { class: "perfil-edita" },
    el("section", { class: "pe-form", "aria-label": nuevo ? "Crea un perfil" : "Edita el perfil" },
      el("h1", {}, nuevo ? "Crea un perfil" : "Edita el perfil"),
      el("p", { class: "pe-sub" }, "Así tus listas, favoritos y lo que dejaste a medias quedan a tu nombre."),
      el("label", { class: "pe-eti" }, "Tu nombre"),
      entrada,
      el("span", { class: "pe-eti" }, "Elige tu foto"),
      rejilla,
      el("div", { class: "pe-ninos" },
        el("span", { class: "a-txt" }, el("b", {}, "Perfil infantil"), el("small", {}, "Solo muestra canales, películas y series para niños")),
        sw),
      error,
      el("div", { class: "pe-botones" }, bGuardar, bCancelar, bBorrar)),
    el("aside", { class: "pe-vista", "aria-label": "Así se ve" }, foto, nombreVista, pildora,
      el("small", {}, "Así se ve en la compu y en tus teles")));
  pantalla(raiz);
  pintarVista();
  const tecla = (e) => {
    if (!app.contains(raiz)) { document.removeEventListener("keydown", tecla); return; }
    if (e.key === "Escape") pantallaPerfiles(true);
    else if (e.key === "Enter" && e.target === entrada) guardarlo();
  };
  document.addEventListener("keydown", tecla);
  setTimeout(() => entrada.focus(), 50);
}
