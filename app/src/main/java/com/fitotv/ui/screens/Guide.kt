package com.fitotv.ui.screens

import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import kotlinx.coroutines.launch
import androidx.compose.ui.focus.focusRequester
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitotv.data.Channel
import com.fitotv.data.nombreVisible
import com.fitotv.data.Programme
import com.fitotv.player.LivePreview
import com.fitotv.ui.AppViewModel
import com.fitotv.ui.Screen
import com.fitotv.ui.components.ChannelLogo
import com.fitotv.ui.components.EmptyState
import com.fitotv.ui.components.FocusBox
import com.fitotv.ui.components.Gap
import com.fitotv.ui.components.Ico
import com.fitotv.ui.components.Icons
import com.fitotv.ui.components.MainScaffold
import com.fitotv.ui.components.ProgressBar
import com.fitotv.ui.components.Tab
import com.fitotv.ui.rememberAutoFocus
import com.fitotv.ui.rememberEntryFocus
import com.fitotv.ui.theme.Fc
import com.fitotv.ui.theme.T

private const val SPAN_MIN = 120

@Composable
fun GuideScreen(vm: AppViewModel) {
    val d by vm.data.collectAsState()
    MainScaffold(vm, Tab.GUIDE) {
        val list = vm.activeList(d)
        val group = vm.selectedGroup
        val channels = remember(vm.channels, group, d) { vm.channelsOf(group) }
        if (list == null || channels.isEmpty()) {
            if (vm.lanzamiento) EmptyState("La guía está vacía", "Cuando Fito te agregue una lista, aquí ves qué están pasando.", null, null, Icons.GUIDE) else EmptyState("La guía está vacía", "Agrega una lista para ver qué están pasando.", "Agregar una lista", { vm.go(Screen.AddList(false)) }, Icons.GUIDE)
        } else {
            GuideContent(vm, channels, if (group == AppViewModel.FAVORITES) "Favoritos" else group ?: "Canales")
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun GuideContent(vm: AppViewModel, channels: List<Channel>, groupName: String) {
    val now = remember { System.currentTimeMillis() }
    val winStart = remember(now) { now - now % (30 * 60_000L) }
    val winEnd = winStart + SPAN_MIN * 60_000L
    var focusedCh by remember { mutableStateOf(channels.first()) }
    var focusedProg by remember { mutableStateOf<Programme?>(null) }
    /** El canal cuya vista previa encendiste con OK (Fuente Autorizada). */
    var previaDe by remember { mutableStateOf<String?>(null) }
    val previaScope = androidx.compose.runtime.rememberCoroutineScope()
    // Mientras la vista previa está encendida ocupa una pantalla de la cuenta; al apagarla (o salir) se suelta.
    androidx.compose.runtime.DisposableEffect(previaDe) {
        val habia = previaDe
        onDispose { if (habia != null) vm.terminarReproduccion() }
    }
    val ef = rememberEntryFocus(vm, "guide")
    // ▲ ▼ caen en lo que pasa ahora en cada canal; ◀ ▶ recorren lo que viene.
    val estadoGuia = androidx.compose.foundation.lazy.rememberLazyListState()
    val ahoras = remember { HashMap<String, androidx.compose.ui.focus.FocusRequester>() }
    fun ahoraDe(c: Channel) = ahoras.getOrPut(c.id) { androidx.compose.ui.focus.FocusRequester() }
    val mover = rememberMoverEntreFilas(estadoGuia, channels.size) { j -> ahoraDe(channels[j]) }

    Column(
        Modifier
            .fillMaxSize()
            .padding(start = 32.dp, end = 32.dp, top = 24.dp)
    ) {
        // Lo enfocado
        Row(Modifier.height(180.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (focusedCh.num > 0) T(focusedCh.num.toString(), size = 30.sp, display = true, color = Fc.Num)
                    ChannelLogo(focusedCh.nombreVisible, focusedCh.logo, width = 64.dp, height = 38.dp, corner = 9.dp, fontSize = 12f)
                    T(focusedCh.nombreVisible, size = 18.sp, weight = FontWeight.SemiBold)
                }
                Gap(h = 12.dp)
                val p = focusedProg
                T(p?.title ?: "Sin información de la guía", size = 32.sp, display = true, letterSpacing = (-0.5).sp)
                Gap(h = 8.dp)
                if (p != null) {
                    val t = System.currentTimeMillis()
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        T("${hhmm(p.start)} a ${hhmm(p.stop)}", size = 15.sp)
                        if (p.start <= t && p.stop > t) {
                            ProgressBar(progressOf(p), 120.dp)
                            T("empezó hace ${(t - p.start) / 60000} min", size = 15.sp, color = Fc.Muted)
                        } else if (p.start > t) {
                            T("empieza en ${(p.start - t) / 60000} min", size = 15.sp, color = Fc.Muted)
                        }
                    }
                    if (p.desc.isNotBlank()) {
                        Gap(h = 10.dp)
                        T(p.desc, size = 15.sp, color = Fc.Muted2, maxLines = 2, lineHeight = 22.sp, modifier = Modifier.width(600.dp))
                    }
                } else {
                    T("Este canal no trae guía en tu lista. Presiona OK para verlo.", size = 15.sp, color = Fc.Muted)
                }
            }
            Box(
                Modifier
                    .size(320.dp, 180.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Fc.S3)
            ) {
                LivePreview(focusedCh, Modifier.fillMaxSize(), encendida = previaDe == focusedCh.id)
                Row(
                    Modifier
                        .padding(12.dp)
                        .height(28.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xD90B0A24))
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) { T("Vista previa", size = 13.sp, weight = FontWeight.SemiBold) }
            }
        }
        Gap(h = 20.dp)

        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val chCol = 290.dp
            val gap = 8.dp
            val timeline: Dp = maxWidth - chCol - gap
            fun x(t: Long): Dp = timeline * ((t - winStart).toFloat() / (winEnd - winStart)).coerceIn(0f, 1f)

            Column {
                // Encabezado: grupo y horas
                Row(Modifier.height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                    FocusBox(
                        onClick = { vm.go(Screen.Groups) },
                        modifier = Modifier.size(chCol, 40.dp),
                        shape = RoundedCornerShape(20.dp),
                        radius = 20.dp,
                    ) {
                        Row(
                            Modifier
                                .fillMaxSize()
                                .padding(start = 16.dp, end = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            T("Grupo", size = 15.sp, color = Fc.Muted)
                            T(groupName, size = 15.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Ico(Icons.CHEVRON_DOWN, 18.dp, Fc.Muted, stroke = 2.2f)
                        }
                    }
                    Box(
                        Modifier
                            .padding(start = gap)
                            .width(timeline)
                            .fillMaxHeight()
                    ) {
                        for (m in 0 until SPAN_MIN step 30) {
                            val t = winStart + m * 60_000L
                            T((if (m == 0) "Hoy " else "") + hhmm(t), size = 15.sp, color = Fc.Muted, modifier = Modifier.offset(x = x(t)).align(Alignment.CenterStart))
                        }
                    }
                }
                Gap(h = 8.dp)
                LazyColumn(
                    state = estadoGuia,
                    // Al regresar a la lista (desde la vista previa o el menú), al canal donde estabas.
                    modifier = Modifier
                        .focusProperties {
                            enter = {
                                val i = channels.indexOfFirst { it.id == focusedCh.id }
                                if (i >= 0 && estadoGuia.layoutInfo.visibleItemsInfo.any { it.index == i }) ahoraDe(focusedCh)
                                else androidx.compose.ui.focus.FocusRequester.Default
                            }
                        }
                        .focusGroup(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp),
                ) {
                    itemsIndexed(channels, key = { _, c -> c.id }) { i, ch ->
                        LaunchedEffect(ch.id) { vm.wantEpg(ch) }
                        val progs = remember(vm.epg, ch.id) {
                            com.fitotv.data.EpgRepository.programmesOf(vm.epg, ch).orEmpty().filter { it.stop > winStart && it.start < winEnd }
                        }
                        GuideRow(
                            ch = ch,
                            progs = progs,
                            chCol = chCol,
                            gap = gap,
                            timeline = timeline,
                            winStart = winStart,
                            winEnd = winEnd,
                            now = now,
                            x = ::x,
                            highlighted = ch.id == focusedCh.id,
                            firstFr = ef.of(ch.id, i == 0),
                            ahora = ahoraDe(ch),
                            modifier = Modifier.filaConFlechas(i, mover),
                            onFocus = { p ->
                                if (ch.id != previaDe) previaDe = null
                                focusedCh = ch; focusedProg = p
                            },
                            onPlay = {
                                // Fuente Autorizada: el primer OK lo pone en el cuadro; el segundo, en grande.
                                if (com.fitotv.player.Conexiones.limitada(ch.url) && previaDe != ch.id) {
                                    focusedCh = ch
                                    previaScope.launch { if (vm.ocuparParaPrevia(ch)) previaDe = ch.id }
                                } else {
                                    vm.markReturn("guide", ch.id)
                                    vm.play(ch, channels)
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GuideRow(
    ch: Channel,
    progs: List<Programme>,
    chCol: Dp,
    gap: Dp,
    timeline: Dp,
    winStart: Long,
    winEnd: Long,
    now: Long,
    x: (Long) -> Dp,
    highlighted: Boolean,
    firstFr: androidx.compose.ui.focus.FocusRequester?,
    ahora: androidx.compose.ui.focus.FocusRequester,
    modifier: Modifier,
    onFocus: (Programme?) -> Unit,
    onPlay: () -> Unit,
) {
    Row(modifier.height(64.dp)) {
        Row(
            Modifier
                .width(chCol)
                .fillMaxHeight()
                .clip(RoundedCornerShape(14.dp))
                .background(if (highlighted) Fc.S3 else Fc.S1)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            T(if (ch.num > 0) ch.num.toString() else "", size = 22.sp, display = true, color = Fc.Num, modifier = Modifier.width(40.dp))
            ChannelLogo(ch.nombreVisible, ch.logo, width = 60.dp, height = 36.dp, corner = 8.dp, fontSize = 11f)
            T(ch.nombreVisible, size = 14.sp, weight = FontWeight.SemiBold, maxLines = 2, lineHeight = 17.sp, modifier = Modifier.weight(1f))
        }
        Box(
            Modifier
                .padding(start = gap)
                .width(timeline)
                .fillMaxHeight()
        ) {
            Box(
                Modifier
                    .offset(x = x(now))
                    .width(2.dp)
                    .fillMaxHeight()
                    .background(Fc.Menta)
            )
            if (progs.isEmpty()) {
                GuideBlock(
                    title = "Sin información de la guía",
                    time = "Presiona OK para ver el canal",
                    left = 0.dp,
                    width = timeline,
                    past = false,
                    live = true,
                    focusRequester = firstFr,
                    extra = Modifier.focusRequester(ahora),
                    onFocus = { onFocus(null) },
                    onClick = onPlay,
                )
            } else {
                var first = true
                val conAhora = progs.indexOfFirst { it.start <= now && it.stop > now }.takeIf { it >= 0 } ?: 0
                progs.forEachIndexed { k, p ->
                    val l = x(p.start.coerceAtLeast(winStart))
                    val r = x(p.stop.coerceAtMost(winEnd))
                    val w = (r - l - 6.dp).coerceAtLeast(24.dp)
                    val live = p.start <= now && p.stop > now
                    GuideBlock(
                        title = p.title,
                        time = "${hhmm(p.start)} a ${hhmm(p.stop)}",
                        left = l,
                        width = w,
                        past = p.stop <= now,
                        live = live,
                        focusRequester = if (live && first) firstFr else null,
                        extra = if (k == conAhora) Modifier.focusRequester(ahora) else Modifier,
                        onFocus = { onFocus(p) },
                        onClick = onPlay,
                    )
                    if (live) first = false
                }
            }
        }
    }
}

@Composable
private fun GuideBlock(
    title: String,
    time: String,
    left: Dp,
    width: Dp,
    past: Boolean,
    live: Boolean,
    focusRequester: androidx.compose.ui.focus.FocusRequester?,
    extra: Modifier = Modifier,
    onFocus: () -> Unit,
    onClick: () -> Unit,
) {
    FocusBox(
        onClick = onClick,
        onFocus = onFocus,
        focusRequester = focusRequester,
        modifier = Modifier
            .offset(x = left)
            .width(width)
            .fillMaxHeight()
            .then(extra),
        radius = 14.dp,
        shape = RoundedCornerShape(14.dp),
        bg = when {
            past -> Fc.Noche
            live -> Fc.S3
            else -> Fc.S2
        },
        focusedBg = Fc.Azul,
    ) { f ->
        Column(
            Modifier
                .fillMaxSize()
                .then(if (past && !f) Modifier.border(1.dp, Fc.Track, RoundedCornerShape(14.dp)) else Modifier)
                .padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            T(title, size = 15.sp, weight = FontWeight.SemiBold, color = if (past && !f) Color(0xFFA49FDC) else Color.White)
            T(time, size = 13.sp, color = if (f) Color(0xFFECE8FF) else if (past) Fc.Dim else Fc.Muted)
        }
    }
}
