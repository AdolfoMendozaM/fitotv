package com.fitotv.ui.screens

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.animateScrollBy
import kotlinx.coroutines.launch
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.zIndex
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitotv.data.Channel
import com.fitotv.data.Programme
import com.fitotv.ui.AppViewModel
import com.fitotv.ui.components.FocusBox
import com.fitotv.ui.components.Ico
import com.fitotv.ui.components.Icons
import com.fitotv.ui.theme.Fc
import com.fitotv.ui.theme.T

private val ROJO = Color(0xFFFF3D5A)
private const val SPAN_TV = 90          // minutos que se ven en la rejilla
private val COL_CANAL = 112.dp
private val ALTO_FILA = 70.dp

/**
 * Los grupos (opción B del lienzo): «Grupos» (abre el panel con todos) y «Favoritos» fijos a la izquierda,
 * con su contorno; luego una rayita y los grupos como pestañas, con una rayita turquesa en el que ves.
 * Así no se confunden con los bloques de la guía. OK en una pestaña cambia de grupo.
 */
@Composable
fun FilaGrupos(vm: AppViewModel, actual: String?, gruposFr: FocusRequester, nota: String?, onTodos: () -> Unit) {
    val nombres = vm.groups.map { it.name }
    val sel = actual ?: nombres.firstOrNull()
    val estado = rememberLazyListState()
    LaunchedEffect(sel) {
        val i = nombres.indexOf(sel)
        if (i > 2) estado.animateScrollToItem((i - 2).coerceAtLeast(0))
    }
    Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
        // «Grupos» y «Favoritos» van fijos (fuera de la fila que se desliza): así el foco siempre puede
        // regresar a «Grupos» al cerrar el panel, aunque la fila se haya movido al grupo elegido.
        Row(Modifier.padding(start = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BotonFijo("Grupos", Icons.GRID, on = false, fr = gruposFr, onClick = onTodos)
            BotonFijo("Favoritos", Icons.STAR, on = sel == AppViewModel.FAVORITES) { vm.selectGroup(AppViewModel.FAVORITES) }
        }
        Box(Modifier.padding(horizontal = 14.dp).width(1.dp).height(26.dp).background(Fc.Line3))
        LazyRow(
            state = estado,
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            contentPadding = PaddingValues(horizontal = 4.dp),
        ) {
            itemsIndexed(nombres, key = { _, n -> n }) { _, n ->
                Pestana(n, on = n == sel) { vm.selectGroup(n) }
            }
        }
        if (nota != null) T(nota, size = 13.sp, color = Fc.Dim, modifier = Modifier.padding(start = 16.dp))
    }
}

/** «Grupos» o «Favoritos»: con contorno; el que ves va en blanco. */
@Composable
private fun BotonFijo(texto: String, icono: String, on: Boolean, fr: FocusRequester? = null, onClick: () -> Unit) {
    FocusBox(
        onClick = onClick,
        focusRequester = fr,
        modifier = Modifier.height(40.dp).border(1.5.dp, if (on) Color.Transparent else Fc.Line3, RoundedCornerShape(12.dp)),
        shape = RoundedCornerShape(12.dp),
        radius = 12.dp,
        bg = if (on) Fc.Text else Color.Transparent,
        focusedBg = if (on) Fc.Text else Fc.Azul,
        zoom = 1.04f,
    ) { f ->
        Row(
            Modifier.height(40.dp).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val color = if (on) Fc.Noche else Color.White
            if (icono == Icons.STAR) Ico(icono, 15.dp, if (on) Fc.Noche else Fc.Menta, fill = true)
            else Ico(icono, 15.dp, color, stroke = 2f)
            T(texto, size = 15.sp, weight = FontWeight.Bold, color = color, maxLines = 1)
        }
    }
}

/** Un grupo como pestaña: el que ves va en blanco con su rayita turquesa; con el foco, el fondo morado. */
@Composable
private fun Pestana(texto: String, on: Boolean, onClick: () -> Unit) {
    FocusBox(
        onClick = onClick,
        modifier = Modifier.height(40.dp),
        shape = RoundedCornerShape(10.dp),
        radius = 10.dp,
        bg = Color.Transparent,
        focusedBg = Fc.Azul,
        ring = false,
        zoom = 1.04f,
    ) { f ->
        Box(Modifier.height(40.dp).padding(horizontal = 11.dp), contentAlignment = Alignment.Center) {
            T(
                texto, size = 16.sp, weight = if (on) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1,
                color = if (on || f) Color.White else Fc.Muted,
            )
            if (on) Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 3.dp).fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(Fc.Menta))
        }
    }
}

/**
 * Los canales del grupo en una rejilla de hora y media: la columna del canal en blanco, lo que pasa
 * ahora con «X MIN RESTANTES» y lo ya transcurrido aclarado hasta la línea roja de «ahora».
 * Arriba de la primera fila, ▲ va a «Grupos».
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun RejillaCanales(
    vm: AppViewModel,
    canales: List<Channel>,
    now: Long,
    estado: LazyListState,
    gruposFr: FocusRequester,
    focoDe: (Channel, Boolean) -> FocusRequester?,
    onFoco: (Channel) -> Unit,
    onVer: (Channel) -> Unit,
) {
    val inicio = remember(now / (30 * 60_000L)) { now - now % (30 * 60_000L) }
    // ▲ ▼ siempre caen en lo que pasa ahora en el canal de arriba o de abajo (no en el programa de
    // dentro de una hora, que es el que queda más cerca en pantalla). ◀ ▶ sí recorren lo que viene.
    val ahoras = remember { HashMap<String, FocusRequester>() }
    fun ahoraDe(c: Channel) = ahoras.getOrPut(c.id) { FocusRequester() }
    val mover = rememberMoverEntreFilas(estado, canales.size) { j -> ahoraDe(canales[j]) }
    // Al regresar a la rejilla desde arriba (Grupos, «Ver ahora», «Corregir guía»), el foco vuelve al
    // canal donde estabas y no al que quede más cerca en pantalla.
    var ultimo by remember(canales) { mutableStateOf<String?>(null) }
    val fin = inicio + SPAN_TV * 60_000L
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val gap = 8.dp
        val linea: Dp = maxWidth - COL_CANAL - gap
        fun x(t: Long): Dp = linea * ((t - inicio).toFloat() / (fin - inicio)).coerceIn(0f, 1f)
        Column(Modifier.fillMaxSize()) {
            // Encabezado: HOY y las horas
            Row(Modifier.height(36.dp)) {
                Box(
                    Modifier.width(COL_CANAL).fillMaxHeight().clip(RoundedCornerShape(10.dp)).background(Fc.S2),
                    contentAlignment = Alignment.Center,
                ) { T("HOY", size = 13.sp, weight = FontWeight.Bold, letterSpacing = 1.2.sp, color = Fc.Muted2) }
                Box(
                    Modifier.padding(start = gap).width(linea).fillMaxHeight().clip(RoundedCornerShape(10.dp)).background(Fc.S2)
                ) {
                    for (m in 0 until SPAN_TV step 30) {
                        val t = inicio + m * 60_000L
                        Row(Modifier.offset(x = x(t)).fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
                            if (m > 0) Box(Modifier.width(1.dp).height(14.dp).background(Fc.Muted))
                            T(horaCorta(t), size = 13.sp, weight = FontWeight.SemiBold, modifier = Modifier.padding(start = 10.dp))
                        }
                    }
                    Box(Modifier.offset(x = x(now) - 1.dp).width(2.dp).fillMaxHeight().background(ROJO))
                }
            }
            Box(Modifier.height(8.dp))
            // Al llegar el foco a una fila que no se ve completa, la lista se mueve por filas completas (la de
            // arriba siempre entera): la tele, por su cuenta, la acomodaba a un tercio y dejaba filas cortadas.
            val espacio = with(androidx.compose.ui.platform.LocalDensity.current) { 8.dp.toPx() }
            val porFilas = remember(espacio) { porFilasCompletas(espacio) }
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides porFilas) {
            LazyColumn(
                state = estado,
                modifier = Modifier
                    .focusProperties {
                        enter = {
                            val id = ultimo
                            val i = canales.indexOfFirst { it.id == id }
                            if (i >= 0 && estado.layoutInfo.visibleItemsInfo.any { it.index == i }) ahoras[id] ?: FocusRequester.Default
                            else FocusRequester.Default
                        }
                    }
                    .focusGroup(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 40.dp),
            ) {
                itemsIndexed(canales, key = { _, c -> c.id }) { i, ch ->
                    LaunchedEffect(ch.id) { vm.wantEpg(ch) }
                    // Cada fila vigila solo su guía: cuando llega la de otro canal, esta fila no se vuelve a armar
                    // (antes cada pedazo de guía rearmaba toda la rejilla y se trababa al entrar a TV).
                    val progsEstado = remember(ch.id, inicio) {
                        androidx.compose.runtime.derivedStateOf {
                            com.fitotv.data.EpgRepository.programmesOf(vm.epg, ch).orEmpty().filter { it.stop > inicio && it.start < fin }
                        }
                    }
                    val progs = progsEstado.value
                    FilaCanal(
                        ch, progs, linea, gap, inicio, fin, now, ::x,
                        primerFoco = focoDe(ch, i == 0),
                        propio = ahoraDe(ch),
                        modifier = Modifier.filaConFlechas(i, mover),
                        arriba = if (i == 0) gruposFr else null,
                        onFoco = { ultimo = ch.id; onFoco(ch) },
                        onVer = { onVer(ch) },
                    )
                }
            }
            }
        }
    }
}

/** Mueve la rejilla lo justo para que la fila con el foco se vea completa, sin dejar cortada la de arriba. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun porFilasCompletas(espacio: Float) = object : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val fin = offset + size
        return when {
            offset >= -0.5f && fin <= containerSize + 0.5f -> 0f
            offset < 0f -> offset
            else -> {
                val paso = size + espacio
                val caben = kotlin.math.floor((containerSize + espacio) / paso).coerceAtLeast(1f)
                offset - (caben - 1f) * paso
            }
        }
    }
}

private fun horaCorta(t: Long): String {
    val c = java.util.Calendar.getInstance().apply { timeInMillis = t }
    val h = c.get(java.util.Calendar.HOUR_OF_DAY)
    return "${if (h % 12 == 0) 12 else h % 12}:${"%02d".format(c.get(java.util.Calendar.MINUTE))} ${if (h < 12) "a.m." else "p.m."}"
}

@Composable
private fun FilaCanal(
    ch: Channel,
    progs: List<Programme>,
    linea: Dp,
    gap: Dp,
    inicio: Long,
    fin: Long,
    now: Long,
    x: (Long) -> Dp,
    primerFoco: FocusRequester?,
    propio: FocusRequester,
    modifier: Modifier,
    arriba: FocusRequester?,
    onFoco: () -> Unit,
    onVer: () -> Unit,
) {
    // Si la guía llega mientras el foco está en esta fila, el bloque enfocado se cambia por los programas:
    // el foco pasa al de ahora en vez de perderse (y que el menú se quede abierto).
    var tenia by remember { mutableStateOf(false) }
    // Al quitar el bloque enfocado, Compose avisa «perdió el foco»: se cuenta como suyo un momento más.
    var perdio by remember { mutableStateOf(0L) }
    // Lo que trae la guía y, donde la guía no dice nada (antes de su primer programa, entre programas o
    // después del último), un bloque «Sin guía a esta hora»: así la fila no queda con huecos vacíos.
    val bloques = remember(progs, inicio, fin) { conHuecos(progs, inicio, fin) }
    val conFoco = bloques.indexOfFirst { it.start <= now && it.stop > now }.takeIf { it >= 0 } ?: 0
    LaunchedEffect(bloques.size, conFoco) {
        if (tenia || System.currentTimeMillis() - perdio < 1_500) runCatching { propio.requestFocus() }
    }
    Row(modifier.height(ALTO_FILA)) {
        Box(
            Modifier.width(COL_CANAL).fillMaxHeight().clip(RoundedCornerShape(12.dp)).background(Fc.S1).padding(horizontal = 12.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            // El logo del canal en blanco; si no trae logo, su nombre.
            com.fitotv.ui.components.LogoBlancoCanal(ch.name, ch.logo, Modifier.fillMaxSize())
        }
        Box(Modifier.padding(start = gap).width(linea).fillMaxHeight()) {
            val subir = Modifier.focusProperties { if (arriba != null) up = arriba }
            if (progs.isEmpty()) {
                Bloque(
                    titulo = "Sin guía por ahora · En vivo", arriba = null, izq = 0.dp, ancho = linea, pasado = false,
                    transcurrido = 0f, fr = primerFoco, extra = subir.focusRequester(propio), onFoco = onFoco, onVer = onVer,
                    alFoco = { tenia = it; if (!it) perdio = System.currentTimeMillis() },
                    total = linea,
                )
            } else {
                // El foco de entrada va a lo que pasa ahora (programa o hueco); si no, al primero.
                bloques.forEachIndexed { k, b ->
                    val l = x(b.start.coerceAtLeast(inicio))
                    val r = x(b.stop.coerceAtMost(fin))
                    val w = (r - l - 6.dp).coerceAtLeast(24.dp)
                    val vivo = b.start <= now && b.stop > now
                    // Lo ya transcurrido del programa que va en la rejilla (para aclararlo hasta la línea roja).
                    val trans = if (vivo) ((x(now) - l) / (r - l)).coerceIn(0f, 1f) else 0f
                    Bloque(
                        titulo = b.titulo,
                        arriba = if (vivo && b.programa) "${((b.stop - now) / 60_000L).coerceAtLeast(1)} MIN RESTANTES" else null,
                        izq = l, ancho = w, pasado = b.stop <= now, transcurrido = trans,
                        fr = if (k == conFoco) primerFoco else null,
                        extra = if (k == conFoco) subir.focusRequester(propio) else subir, onFoco = onFoco, onVer = onVer,
                        alFoco = { tenia = it; if (!it) perdio = System.currentTimeMillis() },
                        hueco = !b.programa,
                        total = linea,
                    )
                }
            }
            Box(Modifier.zIndex(2f).offset(x = x(now) - 1.dp).width(2.dp).fillMaxHeight().background(ROJO))
        }
    }
}

/** Un bloque de la rejilla: un programa de la guía o un hueco donde la guía no dice nada. */
private class BloqueGuia(val start: Long, val stop: Long, val titulo: String, val programa: Boolean)

/** Los programas de la ventana con sus huecos (de más de 4 minutos) rellenos. */
private fun conHuecos(progs: List<Programme>, inicio: Long, fin: Long): List<BloqueGuia> {
    if (progs.isEmpty()) return emptyList()
    val minimo = 4 * 60_000L
    val out = ArrayList<BloqueGuia>(progs.size + 4)
    var desde = inicio
    for (p in progs.sortedBy { it.start }) {
        if (p.stop <= desde) continue
        if (p.start - desde > minimo) out.add(BloqueGuia(desde, p.start, "Sin guía a esta hora", false))
        out.add(BloqueGuia(maxOf(p.start, desde), p.stop, p.title, true))
        desde = p.stop
        if (desde >= fin) break
    }
    if (fin - desde > minimo) out.add(BloqueGuia(desde, fin, "Sin guía a esta hora", false))
    return out
}

@Composable
private fun Bloque(
    titulo: String,
    arriba: String?,
    izq: Dp,
    ancho: Dp,
    pasado: Boolean,
    transcurrido: Float,
    fr: FocusRequester?,
    extra: Modifier,
    onFoco: () -> Unit,
    onVer: () -> Unit,
    alFoco: (Boolean) -> Unit = {},
    /** Un hueco donde la guía no dice nada (letras más tenues). */
    hueco: Boolean = false,
    /** Ancho de toda la fila: el bloque enfocado no se sale de ella. */
    total: Dp = ancho,
) {
    // Un programa que dura poco en la ventana (le quedan 4 minutos) era un cuadrito con «4 M… C…»: al
    // enfocarlo se abre encima de los de junto hasta que se lee completo, y al soltarlo regresa.
    var enfocado by remember { mutableStateOf(false) }
    val anchoVisto = if (enfocado && ancho < ANCHO_LEIBLE) minOf(ANCHO_LEIBLE, total) else ancho
    val izqVisto = if (izq + anchoVisto > total) (total - anchoVisto).coerceAtLeast(0.dp) else izq
    // Sin enfocar, en un bloque angosto solo cabe el nombre (y en uno muy angosto, nada).
    val angosto = anchoVisto < 130.dp
    val muyAngosto = anchoVisto < 64.dp
    FocusBox(
        onClick = onVer,
        onFocus = onFoco,
        onFocusChange = { enfocado = it; alFoco(it) },
        focusRequester = fr,
        modifier = Modifier.zIndex(if (enfocado) 1f else 0f).offset(x = izqVisto).width(anchoVisto).fillMaxHeight().then(extra),
        radius = 12.dp,
        shape = RoundedCornerShape(12.dp),
        // Cada programa con su cuadro visible (también los que ya pasaron y lo que le falta al de ahora):
        // en la tele, el fondo de antes casi no se distinguía de la pantalla y parecían huecos en la guía.
        bg = if (pasado || hueco) BLOQUE_PASADO else BLOQUE,
        focusedBg = Fc.Azul,
        zoom = 1.0f,
    ) { f ->
        Box(Modifier.fillMaxSize()) {
            if (!f) Box(Modifier.fillMaxSize().border(1.dp, if (pasado || hueco) Fc.Line else Fc.Line2, RoundedCornerShape(12.dp)))
            if (transcurrido > 0f && !f) Box(Modifier.fillMaxHeight().fillMaxWidth(transcurrido).background(Color(0x17FFFFFF)))
            if (!muyAngosto) {
                Column(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)) {
                    if (arriba != null && !angosto) T(arriba, size = 11.sp, weight = FontWeight.Bold, letterSpacing = 1.sp, color = if (f) Color(0xFFEAF0FA) else Fc.Muted2, maxLines = 1)
                    T(
                        titulo, size = 15.sp, weight = FontWeight.SemiBold, maxLines = 1,
                        color = when {
                            f -> Color.White
                            hueco -> Fc.Muted
                            pasado -> Color(0xFF9AA6C8)
                            else -> Color.White
                        },
                    )
                }
            }
        }
    }
}

/** El cuadro de un programa en la guía y el de uno que ya pasó (o donde la guía no dice nada). */
private val BLOQUE = Color(0xFF18264A)
private val BLOQUE_PASADO = Color(0xFF0F1A30)

/** Lo mínimo para que un bloque enfocado se lea («18 MIN RESTANTES» y un nombre corto). */
private val ANCHO_LEIBLE = 230.dp

/**
 * ▲ ▼ en una rejilla de canales: lleva el foco a lo que pasa ahora en la fila de arriba o de abajo
 * (desliza la lista si esa fila no se ve completa). Devuelve si atendió la tecla.
 */
@Composable
fun rememberMoverEntreFilas(estado: LazyListState, total: Int, ahora: (Int) -> FocusRequester): (Int, Int) -> Boolean {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val totalActual by androidx.compose.runtime.rememberUpdatedState(total)
    val ahoraActual by androidx.compose.runtime.rememberUpdatedState(ahora)
    return remember(estado) {
        { i: Int, d: Int ->
            val j = i + d
            when {
                j < 0 -> false                      // arriba de la primera: lo que diga su ▲ (Grupos)
                j >= totalActual -> true            // abajo de la última: nada
                else -> {
                    scope.launch {
                        val info = estado.layoutInfo
                        val fila = info.visibleItemsInfo.firstOrNull { it.index == j }
                        val completa = fila != null && fila.offset >= 0 && fila.offset + fila.size <= info.viewportEndOffset
                        // La lista se mueve por filas completas y siempre con una fila pegada arriba: así la de
                        // hasta arriba nunca queda cortada debajo de las horas.
                        val paso = (info.visibleItemsInfo.firstOrNull()?.size ?: 1) + info.mainAxisItemSpacing
                        val caben = ((info.viewportEndOffset + info.mainAxisItemSpacing) / paso.coerceAtLeast(1)).coerceAtLeast(1)
                        val actual = estado.firstVisibleItemIndex + if (estado.firstVisibleItemScrollOffset > paso / 2) 1 else 0
                        val primera = actual.coerceIn((j - caben + 1).coerceAtLeast(0), j)
                        if (!(completa && estado.firstVisibleItemScrollOffset == 0 && primera == estado.firstVisibleItemIndex)) {
                            if (fila == null) estado.scrollToItem(primera) else estado.animateScrollToItem(primera)
                        }
                        androidx.compose.runtime.withFrameNanos { }
                        runCatching { ahoraActual(j).requestFocus() }
                    }
                    true
                }
            }
        }
    }
}

/** Atiende ▲ ▼ de la fila [i] con [mover] (antes que la búsqueda de foco normal). */
fun Modifier.filaConFlechas(i: Int, mover: (Int, Int) -> Boolean): Modifier = onPreviewKeyEvent { e ->
    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
    when (e.key) {
        Key.DirectionDown -> mover(i, 1)
        Key.DirectionUp -> mover(i, -1)
        else -> false
    }
}
