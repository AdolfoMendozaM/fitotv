package com.fitotv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.fitotv.data.Channel
import com.fitotv.data.ContentKind
import com.fitotv.data.EpgRepository
import com.fitotv.data.Programme
import com.fitotv.data.RecentItem
import com.fitotv.ui.components.ChannelArt
import com.fitotv.ui.components.ChannelLogo
import com.fitotv.ui.components.FocusBox
import com.fitotv.ui.components.Gap
import com.fitotv.ui.components.initials
import com.fitotv.ui.theme.Fc
import com.fitotv.ui.theme.T
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ----- Textos de tiempo -----

private val hm = SimpleDateFormat("HH:mm", Locale.US)

fun hhmm(t: Long): String = hm.format(Date(t))

fun minutesLeft(p: Programme, now: Long = System.currentTimeMillis()): String {
    val m = ((p.stop - now) / 60000L).coerceAtLeast(0)
    return if (m >= 60) "quedan ${m / 60} h ${m % 60} min" else "quedan $m min"
}

fun progressOf(p: Programme?, now: Long = System.currentTimeMillis()): Float {
    if (p == null || p.stop <= p.start) return 0f
    return ((now - p.start).toFloat() / (p.stop - p.start)).coerceIn(0f, 1f)
}

fun visitedAgo(at: Long, now: Long = System.currentTimeMillis()): String {
    val min = (now - at) / 60000L
    return when {
        min < 2 -> "Visitado hace un momento"
        min < 60 -> "Visitado hace $min min"
        min < 24 * 60 -> "Visitado hace ${min / 60} h"
        min < 48 * 60 -> "Visitado ayer"
        else -> "Visitado hace ${min / (24 * 60)} días"
    }
}

fun remaining(r: RecentItem?): String {
    if (r == null || r.durationMs <= 0) return "Sin empezar"
    val left = ((r.durationMs - r.positionMs) / 60000L).coerceAtLeast(1)
    return if (left >= 60) "Quedan ${left / 60} h ${"%02d".format(left % 60)} min" else "Quedan $left min"
}

fun vodFraction(r: RecentItem?): Float =
    if (r == null || r.durationMs <= 0) 0f else (r.positionMs.toFloat() / r.durationMs).coerceIn(0f, 1f)

fun typeLabel(kind: ContentKind) = when (kind) {
    ContentKind.MOVIE -> "Película"
    ContentKind.SERIES -> "Serie"
    ContentKind.LIVE -> "Canal"
}

fun epgFor(epg: Map<String, List<Programme>>, ch: Channel): Pair<Programme?, Programme?> =
    if (ch.kind != ContentKind.LIVE) null to null else EpgRepository.nowNext(EpgRepository.programmesOf(epg, ch))

// ----- Tarjetas -----

/** De dónde sacan las portadas su etiqueta (la app la da con lo que puso Fito en el portal). */
val LocalEtiquetas = androidx.compose.runtime.compositionLocalOf<(Channel) -> com.fitotv.data.EtiquetaPortada?> { { null } }

/** Imagen de una película o serie; si no trae, sus iniciales sobre un color. Con su cinta y su sello, si los tiene. */
@Composable
fun PosterArt(ch: Channel, modifier: Modifier = Modifier, fontSize: Float = 28f, etiqueta: Boolean = true) {
    Box(modifier.background(Fc.tileFor(ch.name)), contentAlignment = Alignment.Center) {
        T(initials(ch.name), size = fontSize.sp, display = true, color = Color.White.copy(alpha = 0.9f))
        if (ch.logo.isNotBlank()) {
            AsyncImage(model = ch.logo, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        if (etiqueta) LocalEtiquetas.current(ch)?.let { EtiquetaSobre(it) }
    }
}

/** «Recién agregado» (menta) o «Nuevo episodio» (azul) abajo, y el sello HD/4K arriba a la derecha. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.EtiquetaSobre(e: com.fitotv.data.EtiquetaPortada) {
    e.calidad?.let { q ->
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .height(22.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0xC70A1747))
                .padding(horizontal = 7.dp),
            contentAlignment = Alignment.Center,
        ) { T(q, size = 11.5.sp, weight = FontWeight.ExtraBold) }
    }
    e.cinta?.let { t ->
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(8.dp)
                .fillMaxWidth()
                .height(28.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (e.episodio) Fc.Azul else Fc.Menta),
            contentAlignment = Alignment.Center,
        ) { T(t, size = 13.sp, weight = FontWeight.ExtraBold, color = if (e.episodio) Fc.Text else Fc.Noche, maxLines = 1) }
    }
}

@Composable
fun VodCard(
    ch: Channel,
    recent: RecentItem?,
    onClick: () -> Unit,
    onFocus: () -> Unit,
    width: Dp = 205.dp,
    focusRequester: FocusRequester? = null,
) {
    FocusBox(onClick = onClick, onFocus = onFocus, focusRequester = focusRequester, modifier = Modifier.size(width, 150.dp)) {
        Column(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(84.dp)
            ) {
                PosterArt(ch, Modifier.fillMaxSize(), etiqueta = false)
                Box(
                    Modifier
                        .padding(8.dp)
                        .height(22.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(Color(0xD10A1747))
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) { T(typeLabel(ch.kind), size = 12.sp, weight = FontWeight.SemiBold) }
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(Color(0xB30A1747))
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(vodFraction(recent))
                            .height(4.dp)
                            .background(Fc.Menta)
                    )
                }
            }
            Column(Modifier.padding(start = 12.dp, top = 10.dp, end = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                T(ch.name, size = 15.sp, weight = FontWeight.SemiBold)
                T(remaining(recent), size = 13.sp, color = Fc.Muted)
            }
        }
    }
}

/**
 * Un canal que viste hace poco: igual que las tarjetas de canal (logo grande y nombre), con
 * cuándo lo viste arriba y, si hay guía, lo que están pasando ahora.
 */
@Composable
fun RecentChannelCard(
    ch: Channel,
    now: Programme?,
    visited: Long,
    onClick: () -> Unit,
    onFocus: () -> Unit,
    width: Dp = 224.dp,
    focusRequester: FocusRequester? = null,
) {
    FocusBox(onClick = onClick, onFocus = onFocus, focusRequester = focusRequester, modifier = Modifier.size(width, 132.dp)) { f ->
        Box(Modifier.fillMaxSize()) {
            T(
                visitedShort(visited),
                size = 13.sp,
                color = if (f) Color(0xFFDCE4FF) else Fc.Dim,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 12.dp, top = 8.dp),
            )
            ChannelArt(
                ch.name,
                ch.logo,
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 30.dp, start = 30.dp, end = 30.dp)
                    .fillMaxWidth()
                    .height(52.dp),
            )
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 10.dp, bottom = 9.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                T(ch.name, size = 15.sp, weight = FontWeight.SemiBold, align = TextAlign.Center)
                if (now != null) T(now.title, size = 12.sp, color = Fc.Muted, align = TextAlign.Center)
            }
        }
    }
}

/** "Hace un momento", "Hace 3 min", "Ayer"… */
fun visitedShort(at: Long, now: Long = System.currentTimeMillis()): String {
    val min = (now - at) / 60000L
    return when {
        min < 2 -> "Hace un momento"
        min < 60 -> "Hace $min min"
        min < 24 * 60 -> "Hace ${min / 60} h"
        min < 48 * 60 -> "Ayer"
        else -> "Hace ${min / (24 * 60)} días"
    }
}

/**
 * Tarjeta de canal: número arriba a la izquierda, el logo grande al centro en su propio espacio
 * (nunca encima del número ni del nombre) y el nombre abajo. Si hay guía, una barrita de avance al pie.
 */
@Composable
fun ChannelCard(
    ch: Channel,
    now: Programme?,
    onClick: () -> Unit,
    onFocus: () -> Unit,
    modifier: Modifier = Modifier,
    favorite: Boolean = false,
    showGroup: Boolean = true,
    focusRequester: FocusRequester? = null,
) {
    FocusBox(onClick = onClick, onFocus = onFocus, focusRequester = focusRequester, modifier = modifier.height(128.dp)) { f ->
        Box(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .padding(start = 12.dp, top = 7.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                T(
                    if (ch.num > 0) ch.num.toString() else "",
                    size = 18.sp,
                    display = true,
                    color = if (f) Color.White else Fc.Num,
                    modifier = Modifier.weight(1f),
                )
                if (favorite) T("★", size = 14.sp, color = Fc.Menta)
            }
            ChannelArt(
                ch.name,
                ch.logo,
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 30.dp, start = 28.dp, end = 28.dp)
                    .fillMaxWidth()
                    .height(56.dp),
            )
            T(
                if (showGroup && ch.kind != ContentKind.LIVE) "${ch.name} · ${typeLabel(ch.kind)}" else ch.name,
                size = 15.sp,
                weight = FontWeight.SemiBold,
                align = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 10.dp, bottom = if (now != null) 13.dp else 10.dp),
            )
            if (now != null) {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 14.dp, end = 14.dp, bottom = 6.dp)
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Fc.Track)
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(progressOf(now))
                            .height(3.dp)
                            .background(Fc.Menta)
                    )
                }
            }
        }
    }
}

/** Fondo con degradado para leer texto sobre video o imagen. */
fun bottomShade() = Brush.verticalGradient(listOf(Color(0x000A1747), Color(0xE00A1747), Color(0xF70A1747)))
