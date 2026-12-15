// SAGA+ en la web: Buscar, como en la tele. Encuentra canales (de la lista que estás viendo), películas y series a la
// vez; primero lo que empieza con lo que escribiste y luego lo que lo contiene. Un canal se abre en TV; una película o
// serie abre su ficha y al regresar vuelves aquí con tu búsqueda.

const BUSCAR_MAX = 60;
const TIPOS_BUSCAR = [["todo", "Todo"], ["canales", "Canales"], ["pelis", "Películas"], ["series", "Series"]];

/** Lo que empieza con lo que escribiste primero, luego lo que lo contiene (como la tele). Con número: ese canal primero. */
function buscarEn(lista, q, nombreDe, numDe = null) {
  const empiezan = [], contienen = [], porNumero = [];
  for (const x of lista) {
    if (numDe && /^\d+$/.test(q) && String(numDe(x)) === q) { porNumero.push(x); continue; }
    const k = plegar(nombreDe(x));
    if (k.startsWith(q) || k.includes(" " + q)) empiezan.push(x);
    else if (k.includes(q)) contienen.push(x);
  }
  return [...porNumero, ...empiezan, ...contienen];
}

async function pantallaBuscar() {
  Player.apagar(true);
  try { sessionStorage.setItem("saga.pantalla", "buscar"); } catch {}
  vodRegreso = "buscar";
  const cuenta = Sesion.cuenta, perfil = Sesion.perfil;
  const guardado = (() => { try { return JSON.parse(sessionStorage.getItem("saga.buscar") || "{}"); } catch { return {}; } })();
  let texto = String(guardado.q || ""), tipo = TIPOS_BUSCAR.some(([k]) => k === guardado.tipo) ? guardado.tipo : "todo";
  const recordar = () => { try { sessionStorage.setItem("saga.buscar", JSON.stringify({ q: texto, tipo })); } catch {} };

  const { riel, tabs } = rielVod("buscar");
  const contenido = el("main", { class: "v-main b-main" });
  const raiz = el("div", { class: "vod busca" }, riel, contenido, tabs);
  pantalla(raiz);
  const sigueAqui = () => app.contains(raiz);

  // La lista que estás viendo (como en la tele: los canales de esa lista).
  const origenes = [];
  if (cuenta.fuente) origenes.push({ id: "fuente", src: Fuente });
  for (const l of listasDeLaWeb()) origenes.push({ id: "l" + l.id, src: listaDe(l) });
  const origen = origenes.find((o) => o.id === leer(claveP("origen"), "")) || origenes[0] || null;

  const entrada = el("input", { type: "search", class: "b-entrada", value: texto, placeholder: cuenta.fuente || origen ? "Canal, película o serie" : "Película o serie",
    "aria-label": "Buscar canal, película o serie", autocomplete: "off", spellcheck: "false" });
  const chips = el("div", { class: "b-chips", role: "tablist", "aria-label": "Qué buscas" });
  const resultados = el("div", { class: "b-resultados", "aria-live": "polite" });
  contenido.append(el("header", { class: "b-cabeza" }, el("h1", {}, "Buscar"),
    el("div", { class: "b-fila" }, el("label", { class: "b-caja" }, svgVod("M20 20l-3.5-3.5M11 18a7 7 0 1 1 0-14 7 7 0 0 1 0 14z", 2.4, 20), entrada, el("small", {}, "Esc para borrar")), chips)), resultados);
  setTimeout(() => entrada.focus({ preventScroll: true }), 30);

  // --- lo que hay para buscar (se carga una vez; mientras, se busca con lo que ya llegó)
  let canales = [], pelis = null, series = null, cargando = true;
  const malos = () => new Set(perfil.infantil && origen ? origen.src.grupos.filter((g) => ADULTO.test(g.nombre)).map((g) => g.id) : []);
  const cargar = async () => {
    const tareas = [];
    if (origen) tareas.push((async () => {
      try {
        if (!origen.src.esLista && !Fuente.base) await Fuente.cargar(cuenta.fuente);
        if (origen.src.esLista && !origen.src.listo) await origen.src.cargar();
        canales = await origen.src.completa();
      } catch { canales = origen.src.cargados?.() || []; }
      const m = malos();
      canales = canales.filter((c) => !m.has(c.cat));
      pintar();
    })());
    if (cuenta.fuente) tareas.push((async () => {
      try { if (!Fuente.base) await Fuente.cargar(cuenta.fuente); } catch {}
      [pelis, series] = await Promise.all([Vod.cargar("peli").catch(() => null), Vod.cargar("serie").catch(() => null)]);
      pintar();
    })());
    await Promise.all(tareas);
    cargando = false;
    pintar();
  };

  // --- pintar
  const portada = (it) => el("button", { type: "button", class: "v-portada", "aria-label": it.nombre, onclick: () => { recordar(); pantallaFicha(it); } },
    foto(it.portada, ""), el("span", { class: "v-portada-nombre" }, it.nombre));
  const seccion = (titulo, n, ...hijos) => el("section", { class: "b-seccion", "aria-label": titulo },
    el("h3", {}, titulo, el("small", {}, n > BUSCAR_MAX ? `${BUSCAR_MAX} de ${n.toLocaleString("es-MX")} resultados` : n === 1 ? "1 resultado" : `${n} resultados`)), ...hijos);
  let guiaPedida = new Set();
  const pedirGuia = (lista) => {
    const nuevos = lista.filter((c) => !guiaPedida.has(c.sid)).slice(0, 16);
    if (!nuevos.length) return;
    nuevos.forEach((c) => guiaPedida.add(c.sid));
    Promise.all(nuevos.map((c) => Guia.de(c).catch(() => null))).then(() => { if (sigueAqui()) pintar(true); });
  };
  let ultimo = "";
  const pintar = (soloGuia = false) => {
    if (!sigueAqui()) return;
    const q = plegar(texto.trim());
    const enc = {
      canales: q.length >= 2 ? buscarEn(canales, q, (c) => c.nombre, (c) => c.num) : [],
      pelis: q.length >= 2 && pelis ? buscarEn(pelis.items, q, (it) => it.nombre) : [],
      series: q.length >= 2 && series ? buscarEn(series.items, q, (it) => it.nombre) : [],
    };
    const hay = { canales: !!origen, pelis: !!cuenta.fuente, series: !!cuenta.fuente };
    const total = enc.canales.length + enc.pelis.length + enc.series.length;
    const n = { todo: total, canales: enc.canales.length, pelis: enc.pelis.length, series: enc.series.length };
    chips.replaceChildren(...TIPOS_BUSCAR.filter(([k]) => k === "todo" || hay[k] || k === tipo).map(([k, t]) => el("button", { type: "button", role: "tab", "aria-selected": String(k === tipo),
      class: "b-chip" + (k === tipo ? " on" : ""), onclick: () => { tipo = k; recordar(); pintar(); } }, t, ...(q.length >= 2 ? [el("small", {}, n[k].toLocaleString("es-MX"))] : []))));
    const firma = `${q}|${tipo}|${canales.length}|${pelis?.items.length || 0}|${series?.items.length || 0}|${cargando}`;
    if (firma === ultimo && !soloGuia) return;
    ultimo = firma;
    if (q.length < 2) {
      resultados.replaceChildren(el("p", { class: "b-nota" }, cuenta.fuente ? "Escribe al menos dos letras para buscar canales, películas y series." : "Escribe al menos dos letras para buscar canales."));
      return;
    }
    if (!total) {
      const que = { todo: "resultados", canales: "canales", pelis: "películas", series: "series" }[tipo];
      resultados.replaceChildren(el("p", { class: "b-nota" }, cargando ? "Buscando en tu proveedor…" : `No encontramos ${que} con «${texto.trim()}».`));
      return;
    }
    const verCanal = (c) => () => { recordar(); verCanalDesdeInicio(c, origen.id); };
    const bloques = [];
    if (tipo === "todo") {
      if (enc.canales.length) {
        const muestra = enc.canales.slice(0, 8);
        pedirGuia(muestra);
        bloques.push(seccion("Canales", enc.canales.length, el("div", { class: "b-canales" }, muestra.map((c) => tiraCanal(c, verCanal(c), true))),
          ...(enc.canales.length > 8 ? [el("button", { type: "button", class: "b-mas", onclick: () => { tipo = "canales"; recordar(); pintar(); } }, `Ver los ${Math.min(enc.canales.length, BUSCAR_MAX)} canales`)] : [])));
      }
      const juntos = [];
      if (enc.pelis.length) juntos.push(seccion("Películas", enc.pelis.length, el("div", { class: "b-portadas" }, enc.pelis.slice(0, 5).map(portada)),
        ...(enc.pelis.length > 5 ? [el("button", { type: "button", class: "b-mas", onclick: () => { tipo = "pelis"; recordar(); pintar(); } }, "Ver todas las películas")] : [])));
      if (enc.series.length) juntos.push(seccion("Series", enc.series.length, el("div", { class: "b-portadas" }, enc.series.slice(0, 3).map(portada)),
        ...(enc.series.length > 3 ? [el("button", { type: "button", class: "b-mas", onclick: () => { tipo = "series"; recordar(); pintar(); } }, "Ver todas las series")] : [])));
      if (juntos.length) bloques.push(el("div", { class: "b-juntos" }, ...juntos));
    } else if (tipo === "canales") {
      const lista = enc.canales.slice(0, BUSCAR_MAX);
      pedirGuia(lista);
      bloques.push(seccion("Canales", enc.canales.length, el("div", { class: "b-canales todos" }, lista.map((c) => tiraCanal(c, verCanal(c), true)))));
    } else {
      const lista = enc[tipo];
      bloques.push(seccion(tipo === "pelis" ? "Películas" : "Series", lista.length, el("div", { class: "b-rejilla" }, lista.slice(0, BUSCAR_MAX).map(portada))));
    }
    if (cargando) bloques.push(el("p", { class: "b-nota chica" }, "Todavía están llegando resultados de tu proveedor…"));
    resultados.replaceChildren(...bloques);
  };

  let t = null;
  entrada.addEventListener("input", () => { clearTimeout(t); t = setTimeout(() => { texto = entrada.value; recordar(); pintar(); }, 180); });
  entrada.addEventListener("keydown", (e) => { if (e.key === "Escape") { entrada.value = ""; texto = ""; recordar(); pintar(); } });
  pintar();
  cargar();
}
