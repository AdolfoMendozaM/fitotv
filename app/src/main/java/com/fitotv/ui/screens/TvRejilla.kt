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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
 * Los grupos como pastillas: primero «Grupos» (abre el panel con todos), luego Favoritos y cada grupo.
 * OK en una pastilla cambia de grupo; el que ves va en blanco.
 */
@Composable
fun FilaGrupos(vm: AppViewModel, actual: String?, gruposFr: FocusRequester, nota: String?, onTodos: () -> Unit) {
    val favs = remember(vm.data.value) { vm.channelsOf(AppViewModel.FAVORITES).size }
    val nombres = (if (favs > 0) listOf(AppViewModel.FAVORITES) else emptyList()) + vm.groups.map { it.name }
    val sel = actual ?: nombres.firstOrNull()
    val estado = rememberLazyListState()
    LaunchedEffect(sel) {
        val i = nombres.indexOf(sel)
        if (i > 2) estado.animateScrollToItem((i - 2).coerceAtLeast(0))
    }
    Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
        // «Grupos» va fijo (fuera de la fila que se desliza): así el foco siempre puede regresar a él
        // al cerrar el panel, aunque la fila se haya movido al grupo elegido.
        Box(Modifier.padding(start = 4.dp, end = 10.dp)) {
            Pastilla("Grupos", on = false, icono = Icons.CHEVRON_DOWN, fr = gruposFr, onClick = onTodos)
        }
        LazyRow(
            state = estado,
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(horizontal = 4.dp),
        ) {
            itemsIndexed(nombres, key = { _, n -> n }) { _, n ->
                val fav = n == AppViewModel.FAVORITES
                Pastilla(if (fav) "Favoritos" else n, on = n == sel, icono = if (fav) Icons.STAR else null) { vm.selectGroup(n) }
            }
        }
        if (nota != null) T(nota, size = 13.sp, color = Fc.Dim, modifier = Modifier.padding(start = 16.dp))
    }
}

@Composable
private fun Pastilla(texto: String, on: Boolean, icono: String? = null, fr: FocusRequester? = null, onClick: () -> Unit) {
    FocusBox(
        onClick = onClick,
        focusRequester = fr,
        modifier = Modifier.height(40.dp),
        shape = RoundedCornerShape(20.dp),
        radius = 20.dp,
        bg = if (on) Fc.Text else Fc.S2,
        focusedBg = if (on) Fc.Text else Fc.Azul,
        zoom = 1.06f,
    ) { f ->
        Row(
            Modifier.height(40.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            val color = if (on) Fc.Noche else Color.White
            if (icono == Icons.STAR) Ico(icono, 15.dp, if (on) Fc.Noche else Fc.Menta, fill = true)
            T(texto, size = 15.sp, weight = if (on) FontWeight.Bold else FontWeight.SemiBold, color = color, maxLines = 1)
            if (icono == Icons.CHEVRON_DOWN) Ico(icono, 15.dp, if (f) Color.White else Fc.Muted, stroke = 2.2f)
        }
    }
}

/**
 * Los canales del grupo en una rejilla de hora y media: la columna del canal en blanco, lo que pasa
 * ahora con «X MIN RESTANTES» y lo ya transcurrido aclarado hasta la línea roja de «ahora».
 * Arriba de la primera fila, ▲ va a «Grupos».
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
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
                    val progs = remember(vm.epg, ch.id, inicio) {
                        com.fitotv.data.EpgRepository.programmesOf(vm.epg, ch).orEmpty().filter { it.stop > inicio && it.start < fin }
                    }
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
    val conFoco = progs.indexOfFirst { it.start <= now && it.stop > now }.takeIf { it >= 0 } ?: 0
    LaunchedEffect(progs.size, conFoco) {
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
                )
            } else {
                // El foco de entrada va a lo que pasa ahora; si en la ventana no hay nada en vivo, al primero.
                progs.forEachIndexed { k, p ->
                    val l = x(p.start.coerceAtLeast(inicio))
                    val r = x(p.stop.coerceAtMost(fin))
                    val w = (r - l - 6.dp).coerceAtLeast(24.dp)
                    val vivo = p.start <= now && p.stop > now
                    // Lo ya transcurrido del programa que va en la rejilla (para aclararlo hasta la línea roja).
                    val trans = if (vivo) ((x(now) - l) / (r - l)).coerceIn(0f, 1f) else 0f
                    Bloque(
                        titulo = p.title,
                        arriba = if (vivo) "${((p.stop - now) / 60_000L).coerceAtLeast(1)} MIN RESTANTES" else null,
                        izq = l, ancho = w, pasado = p.stop <= now, transcurrido = trans,
                        fr = if (k == conFoco) primerFoco else null,
                        extra = if (k == conFoco) subir.focusRequester(propio) else subir, onFoco = onFoco, onVer = onVer,
                        alFoco = { tenia = it; if (!it) perdio = System.currentTimeMillis() },
                    )
                }
            }
            Box(Modifier.offset(x = x(now) - 1.dp).width(2.dp).fillMaxHeight().background(ROJO))
        }
    }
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
) {
    FocusBox(
        onClick = onVer,
        onFocus = onFoco,
        onFocusChange = alFoco,
        focusRequester = fr,
        modifier = Modifier.offset(x = izq).width(ancho).fillMaxHeight().then(extra),
        radius = 12.dp,
        shape = RoundedCornerShape(12.dp),
        bg = if (pasado) Fc.Noche else Fc.S2,
        focusedBg = Fc.Azul,
        zoom = 1.0f,
    ) { f ->
        Box(Modifier.fillMaxSize()) {
            if (transcurrido > 0f && !f) Box(Modifier.fillMaxHeight().fillMaxWidth(transcurrido).background(Color(0x1FFFFFFF)))
            Column(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)) {
                if (arriba != null) T(arriba, size = 11.sp, weight = FontWeight.Bold, letterSpacing = 1.sp, color = if (f) Color(0xFFECE8FF) else Fc.Muted2, maxLines = 1)
                T(titulo, size = 15.sp, weight = FontWeight.SemiBold, color = if (pasado && !f) Color(0xFFA49FDC) else Color.White, maxLines = 1)
            }
        }
    }
}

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
                        val completa = fila != null && fila.offset >= info.viewportStartOffset && fila.offset + fila.size <= info.viewportEndOffset
                        if (!completa) {
                            val paso = (info.visibleItemsInfo.firstOrNull()?.size ?: 0) + info.mainAxisItemSpacing
                            if (fila == null && info.visibleItemsInfo.none { it.index == j }) estado.scrollToItem((j - 1).coerceAtLeast(0))
                            else estado.animateScrollBy((if (d > 0) paso else -paso).toFloat())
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
