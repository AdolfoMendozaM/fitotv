package com.fitotv.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitotv.data.Channel
import com.fitotv.data.nombreVisible
import com.fitotv.data.RecentItem
import com.fitotv.player.LivePreview
import com.fitotv.ui.AppViewModel
import com.fitotv.ui.Screen
import com.fitotv.ui.components.ChannelLogo
import com.fitotv.ui.components.EmptyState
import com.fitotv.ui.components.FocusBox
import com.fitotv.ui.components.Gap
import com.fitotv.ui.components.Icons
import com.fitotv.ui.components.MainScaffold
import com.fitotv.ui.components.PrimaryButton
import com.fitotv.ui.components.ProgressBar
import com.fitotv.ui.components.SecondaryButton
import com.fitotv.ui.components.Tab
import com.fitotv.ui.components.motionMs
import com.fitotv.ui.rememberEntryFocus
import com.fitotv.ui.theme.Fc
import com.fitotv.ui.theme.T
import kotlinx.coroutines.launch

/** Un renglón de la línea de tiempo: el título del día o un canal visto. */
private sealed interface Line {
    data class Day(val label: String) : Line
    data class Seen(val ch: Channel, val r: RecentItem, val first: Boolean, val last: Boolean) : Line
}

private fun dayLabel(at: Long, now: Long): String {
    val days = ((startOfDay(now) - startOfDay(at)) / 86_400_000L).toInt()
    return when {
        days <= 0 -> "Hoy"
        days == 1 -> "Ayer"
        days < 7 -> "Hace $days días"
        else -> "Antes"
    }
}

/**
 * Recientes: los canales que viste, como línea de tiempo por día (Hoy, Ayer…), con la hora en
 * que los viste. A la derecha el canal enfocado en vivo, para verlo o quitarlo de aquí.
 */
@Composable
fun RecentsScreen(vm: AppViewModel) {
    val d by vm.data.collectAsState()
    val history = remember(d, vm.byId) { vm.liveHistory() }
    val now = rememberNow()
    val ef = rememberEntryFocus(vm, "recents", history.size)
    var focused by remember { mutableStateOf<Pair<Channel, RecentItem>?>(null) }
    val shown = focused?.takeIf { f -> history.any { it.first.id == f.first.id } } ?: history.firstOrNull()
    /** El canal cuya vista previa encendiste con OK (Fuente Autorizada): como en TV, el primer OK lo pone aquí y el segundo, en grande. */
    var previaDe by remember { mutableStateOf<String?>(null) }
    // Mientras la vista previa está encendida ocupa una pantalla de la cuenta; al apagarla (o salir) se suelta.
    androidx.compose.runtime.DisposableEffect(previaDe) {
        val habia = previaDe
        onDispose { if (habia != null) vm.terminarReproduccion() }
    }
    val cierre = androidx.compose.runtime.rememberCoroutineScope()

    val lines = remember(history, now / 3_600_000L) {
        val out = ArrayList<Line>()
        var lastDay = ""
        history.forEachIndexed { i, (ch, r) ->
            val day = dayLabel(r.at, now)
            val newDay = day != lastDay
            if (newDay) out.add(Line.Day(day))
            val nextDay = history.getOrNull(i + 1)?.let { dayLabel(it.second.at, now) }
            out.add(Line.Seen(ch, r, first = newDay, last = nextDay != day))
            lastDay = day
        }
        out
    }

    MainScaffold(vm, Tab.RECENTS) {
        if (history.isEmpty()) {
            EmptyState(
                "Todavía no ves canales",
                "Aquí van a aparecer los canales que veas, de hoy, de ayer y de antes.",
                "Ver canales",
                { vm.openTab(Screen.Tv) },
                Icons.CLOCK,
            )
            return@MainScaffold
        }
        val zap = history.map { it.first }
        Row(
            Modifier
                .fillMaxSize()
                .padding(start = 56.dp, end = 56.dp, top = 36.dp),
            horizontalArrangement = Arrangement.spacedBy(40.dp),
        ) {
            Column(Modifier.weight(1f).fillMaxHeight()) {
                T("Viste hace poco", size = 36.sp, display = true, letterSpacing = (-0.5).sp)
                Gap(h = 4.dp)
                T("Tus canales de hoy y de los días anteriores", size = 15.sp, color = Fc.Muted)
                Gap(h = 10.dp)
                LazyColumn(
                    Modifier.weight(1f),
                    contentPadding = PaddingValues(top = 6.dp, bottom = 48.dp, end = 6.dp),
                ) {
                    items(lines, key = { l -> if (l is Line.Seen) "c" + l.ch.id else "d" + (l as Line.Day).label }) { l ->
                        when (l) {
                            is Line.Day -> T(l.label, size = 14.sp, weight = FontWeight.ExtraBold, color = Fc.Menta, modifier = Modifier.padding(start = 64.dp, top = 12.dp, bottom = 4.dp))
                            is Line.Seen -> {
                                val isFirst = l.ch.id == history.first().first.id
                                TimelineEntry(
                                    vm, l, now,
                                    fr = ef.of("c:" + l.ch.id, isFirst),
                                    onFocus = {
                                        // Te moviste a otro canal: la vista previa encendida se suelta.
                                        if (l.ch.id != previaDe) previaDe = null
                                        focused = l.ch to l.r
                                    },
                                    onClick = {
                                        if (com.fitotv.player.Conexiones.limitada(l.ch.url) && previaDe != l.ch.id) {
                                            focused = l.ch to l.r
                                            cierre.launch { if (vm.ocuparParaPrevia(l.ch)) previaDe = l.ch.id }
                                        } else {
                                            vm.markReturn("recents", "c:" + l.ch.id)
                                            vm.play(l.ch, zap)
                                        }
                                    },
                                    selected = shown?.first?.id == l.ch.id,
                                )
                            }
                        }
                    }
                }
            }
            Side(vm, shown, now, onPlay = { ch -> vm.play(ch, zap) }, previaEncendida = previaDe != null && previaDe == shown?.first?.id)
        }
    }
}

@Composable
private fun TimelineEntry(
    vm: AppViewModel,
    l: Line.Seen,
    now: Long,
    fr: androidx.compose.ui.focus.FocusRequester?,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    selected: Boolean,
) {
    val (cur, _) = vm.epgFor(l.ch)
    Row(Modifier.height(68.dp), verticalAlignment = Alignment.CenterVertically) {
        T(hhmm(l.r.at), size = 14.sp, weight = FontWeight.SemiBold, color = if (selected) Fc.Text else Fc.Dim, align = TextAlign.End, modifier = Modifier.width(50.dp))
        Gap(w = 14.dp)
        // La línea de tiempo: un punto por canal unido con los del mismo día.
        Column(Modifier.width(14.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.weight(1f).width(2.dp).background(if (l.first) Color.Transparent else Fc.Line2))
            Box(Modifier.size(12.dp).clip(CircleShape).background(if (selected) Fc.Menta else Fc.Line2))
            Box(Modifier.weight(1f).width(2.dp).background(if (l.last) Color.Transparent else Fc.Line2))
        }
        Gap(w = 14.dp)
        FocusBox(
            onClick = onClick,
            onFocus = onFocus,
            focusRequester = fr,
            modifier = Modifier
                .weight(1f)
                .height(60.dp),
            shape = RoundedCornerShape(14.dp),
            radius = 14.dp,
            bg = Fc.S1,
            focusedBg = Fc.Azul,
        ) { f ->
            Row(
                Modifier
                    .fillMaxSize()
                    .padding(start = 12.dp, end = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                ChannelLogo(l.ch.nombreVisible, l.ch.logo, width = 54.dp, height = 36.dp, corner = 9.dp, fontSize = 12f)
                T(l.ch.nombreVisible, size = 16.sp, weight = FontWeight.Bold, modifier = Modifier.width(170.dp))
                if (cur != null) {
                    ProgressBar(progressOf(cur, now), 60.dp, 4.dp, track = if (f) Color(0xFF8CEBDC) else Fc.Track)
                    T("Ahora: ${cur.title}", size = 14.sp, color = if (f) Color(0xFFEAF0FA) else Fc.Muted, modifier = Modifier.weight(1f))
                } else {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(Fc.Menta))
                    T("En vivo", size = 14.sp, color = if (f) Color(0xFFEAF0FA) else Fc.Muted, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

/** A la derecha: el canal enfocado en vivo, lo que pasa y los botones. */
@Composable
private fun Side(vm: AppViewModel, shown: Pair<Channel, RecentItem>?, now: Long, onPlay: (Channel) -> Unit, previaEncendida: Boolean = false) {
    Column(Modifier.width(400.dp).padding(top = 6.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(225.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(Fc.S3)
                .border(1.dp, Fc.Line2, RoundedCornerShape(20.dp))
        ) {
            LivePreview(shown?.first, Modifier.fillMaxSize(), encendida = previaEncendida)
        }
        Gap(h = 16.dp)
        val ch = shown?.first ?: return@Column
        val inMs = motionMs(220)
        val outMs = motionMs(120)
        AnimatedContent(
            targetState = ch.id,
            transitionSpec = { fadeIn(tween(inMs)).togetherWith(fadeOut(tween(outMs))) },
            label = "lateral",
        ) { _ ->
            val (cur, _) = vm.epgFor(ch)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (ch.num > 0) T(ch.num.toString(), size = 24.sp, display = true, color = Fc.Num)
                    ChannelLogo(ch.nombreVisible, ch.logo, width = 52.dp, height = 32.dp, corner = 8.dp, fontSize = 11f)
                    T(com.fitotv.data.EventosEnNombre.de(ch)?.takeIf { cur == null }?.cuando() ?: ch.nombreVisible, size = 17.sp, weight = FontWeight.SemiBold, color = Fc.Muted2)
                }
                T(cur?.title ?: com.fitotv.data.EventosEnNombre.de(ch)?.titulo ?: "En vivo", size = 30.sp, display = true, maxLines = 2, lineHeight = 33.sp)
                if (cur != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        T("${hhmm(cur.start)} a ${hhmm(cur.stop)}", size = 14.sp, color = Fc.Muted2)
                        ProgressBar(progressOf(cur, now), 90.dp, 5.dp)
                        T(minutesLeft(cur, now), size = 14.sp, color = Fc.Muted)
                    }
                }
            }
        }
        Gap(h = 18.dp)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            PrimaryButton("Ver ahora", onClick = { onPlay(ch) }, icon = Icons.PLAY, height = 46.dp)
            SecondaryButton("Quitar de aquí", onClick = { vm.removeRecent(ch.id) }, height = 46.dp)
        }
    }
}
