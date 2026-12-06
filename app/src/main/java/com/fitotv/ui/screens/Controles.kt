package com.fitotv.ui.screens

import androidx.compose.foundation.layout.Spacer
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.sp
import com.fitotv.data.Channel
import com.fitotv.data.nombreVisible
import com.fitotv.data.ContentKind
import com.fitotv.ui.AppViewModel
import com.fitotv.ui.components.ChannelLogo
import com.fitotv.ui.components.Ico
import com.fitotv.ui.components.Icons
import com.fitotv.ui.theme.Fc
import com.fitotv.ui.theme.T

/** Un botón de los controles del reproductor (se elige con ◀ ▶ y se usa con OK). */
enum class BotonOsd(val etiqueta: String, val icono: String) {
    /** En un canal: abre la guía de lado (con la pestaña Recientes). */
    GUIA("Guía", "M3 4h18v16H3zM3 9h18M9 9v11"),
    IDIOMA("Idioma y subtítulos", "M3 5h18v14H3zM7 13h4M13 13h4M7 16h10"),
    FAVORITO("Favorito", "M12 4l2.4 5 5.4.6-4 3.7 1.1 5.4L12 16l-4.9 2.7 1.1-5.4-4-3.7 5.4-.6z"),
    CORREGIR("Corregir guía", Icons.GUIDE_FIX),
    EPISODIOS("Episodios", "M3 4h18v12H3zM7 20h10"),
    SIGUIENTE("Siguiente episodio", "M5.5 5.5L15 12l-9.5 6.5zM18.5 5v14"),
    INICIO("Desde el inicio", "M6 5v14M18.5 5.5L9.5 12l9 6.5z"),
}

private val Claro = Color(0xFFF5F7FF)
private val Vidrio = Color(0x24FFFFFF)
private val Rojo = Color(0xFFFF3D5A)

/** Sombras arriba y abajo para que se lean los controles sobre cualquier imagen. */
@Composable
private fun Sombras(abajo: Int = 330) {
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().height(170.dp).background(Brush.verticalGradient(listOf(Color(0xE0060516), Color(0x00060516)))))
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(abajo.dp)
                .background(Brush.verticalGradient(0f to Color(0x00060516), 0.5f to Color(0xBF060516), 1f to Color(0xF5060516)))
        )
    }
}

@Composable
fun BotonPill(b: BotonOsd, elegido: Boolean, texto: String = b.etiqueta, iconoLleno: Boolean = false, colorIcono: Color? = null) {
    val escala by animateFloatAsState(if (elegido) 1.06f else 1f, tween(180), label = "boton")
    Row(
        Modifier
            .graphicsLayer { scaleX = escala; scaleY = escala }
            .height(46.dp)
            .clip(RoundedCornerShape(23.dp))
            .background(if (elegido) Claro else Vidrio)
            .padding(start = 14.dp, end = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Ico(b.icono, 20.dp, colorIcono ?: if (elegido) Fc.Noche else Claro, fill = iconoLleno)
        T(texto, size = 15.sp, weight = FontWeight.Bold, color = if (elegido) Fc.Noche else Claro)
    }
}

@Composable
private fun Circulo(icono: String, elegido: Boolean, grande: Boolean = false, lleno: Boolean = false, texto: String? = null) {
    val s = if (grande) 64.dp else 54.dp
    val escala by animateFloatAsState(if (elegido) 1.08f else 1f, tween(180), label = "circulo")
    Box(
        Modifier
            .graphicsLayer { scaleX = escala; scaleY = escala }
            .size(s)
            .clip(CircleShape)
            .background(if (elegido) Claro else Vidrio),
        contentAlignment = Alignment.Center,
    ) {
        Ico(icono, if (grande) 28.dp else 24.dp, if (elegido) Fc.Noche else Claro, fill = lleno)
        if (texto != null) T(texto, size = 9.sp, weight = FontWeight.Bold, color = if (elegido) Fc.Noche else Claro, modifier = Modifier.offset(y = 1.dp))
    }
}

/** La barra de avance (turquesa) con su bolita. */
@Composable
private fun Barra(fraccion: Float, modifier: Modifier = Modifier, elegida: Boolean = false) {
    // Elegida (▲ desde los botones): más gruesa y con la bolita grande con aro, para que se note
    // que ◀ ▶ ahora adelantan o atrasan.
    val grueso = if (elegida) 10.dp else 6.dp
    Box(modifier.height(24.dp), contentAlignment = Alignment.CenterStart) {
        Box(Modifier.fillMaxWidth().height(grueso).clip(RoundedCornerShape(grueso / 2)).background(Color(0x38FFFFFF)))
        Box(Modifier.fillMaxWidth(fraccion.coerceIn(0f, 1f)).height(grueso).clip(RoundedCornerShape(grueso / 2)).background(Fc.Menta))
        Canvas(Modifier.fillMaxWidth().height(24.dp)) {
            val x = size.width * fraccion.coerceIn(0f, 1f)
            if (elegida) drawCircle(Color(0x66FFFFFF), 13.dp.toPx(), Offset(x, size.height / 2))
            drawCircle(Claro, (if (elegida) 10.dp else 8.dp).toPx(), Offset(x, size.height / 2))
        }
    }
}

// ---------------------------------------------------------------------------
// En vivo
// ---------------------------------------------------------------------------

/**
 * Controles de un canal (E2): arriba «EN VIVO», la lista y la hora; abajo una tarjeta de dos pisos.
 * Arriba lo que ves (logo, número, programa, su avance y lo que sigue); abajo a dónde llevan ▲ ▼ y los
 * botones (◀ ▶ mueven la pastilla blanca, OK usa). Al consultar con ▲ ▼ el programa gira como rueda, el
 * borde se pinta de menta y los botones cambian por «OK · Cambiar a …».
 */
@OptIn(androidx.compose.animation.ExperimentalAnimationApi::class)
@Composable
fun OsdVivo(
    vm: AppViewModel,
    ch: Channel,
    lista: String,
    botones: List<BotonOsd>,
    sel: Int,
    favorito: Boolean,
    ahora: Long,
    /** Con ▲ ▼: el canal que se consulta (la señal sigue en [ch] hasta OK). */
    consulta: Channel? = null,
    /** Hacia dónde fue la última ▲ ▼: la tarjeta gira para ese lado (no según el número del canal). */
    haciaAbajo: Boolean = true,
    /** Los canales a los que llevan ▲ y ▼ desde el que se ve en la tarjeta. */
    arriba: Channel? = null,
    abajo: Channel? = null,
) {
    val visto = consulta ?: ch
    Box(Modifier.fillMaxSize()) {
        Sombras()
        Row(Modifier.fillMaxWidth().padding(start = 56.dp, end = 56.dp, top = 34.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(
                Modifier.height(30.dp).clip(RoundedCornerShape(15.dp)).background(Rojo).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(Color.White))
                T("EN VIVO", size = 13.sp, weight = FontWeight.Bold)
            }
            T(listOf(lista, visto.group).filter { it.isNotBlank() }.joinToString(" · "), size = 15.sp, color = Fc.Muted2)
            Box(Modifier.weight(1f))
            T(hhmm(ahora), size = 18.sp, weight = FontWeight.Bold)
        }
        val bordeColor by androidx.compose.animation.animateColorAsState(if (consulta != null) Fc.Menta else Color(0x40B9A8FF), tween(260), label = "borde")
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(start = 96.dp, end = 96.dp, bottom = 34.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(Color(0xF20E0C28))
                .border(2.dp, bordeColor, RoundedCornerShape(28.dp))
                .padding(start = 26.dp, end = 26.dp, top = 18.dp),
        ) {
            // Piso de arriba: gira como rueda al consultar otro canal.
            androidx.compose.animation.AnimatedContent(
                targetState = visto,
                transitionSpec = {
                    val baja = haciaAbajo
                    (androidx.compose.animation.slideInVertically(tween(300)) { if (baja) it else -it } + androidx.compose.animation.fadeIn(tween(240)))
                        .togetherWith(androidx.compose.animation.slideOutVertically(tween(300)) { if (baja) -it else it } + androidx.compose.animation.fadeOut(tween(200)))
                },
                contentKey = { it.id },
                label = "rueda",
            ) { c -> PisoArriba(vm, c, ahora, consultando = consulta != null && c.id == consulta.id) }
            Box(Modifier.padding(top = 16.dp).fillMaxWidth().height(1.dp).background(Color(0x2EB9A8FF)))
            Row(Modifier.fillMaxWidth().height(66.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                if (arriba != null) Vecino(true, arriba, arriba.id == ch.id && consulta != null)
                if (abajo != null) Vecino(false, abajo, abajo.id == ch.id && consulta != null)
                Box(Modifier.weight(1f))
                if (consulta != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(
                            Modifier.height(44.dp).clip(RoundedCornerShape(22.dp)).background(Claro).padding(start = 8.dp, end = 18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(Modifier.height(28.dp).clip(RoundedCornerShape(14.dp)).background(Fc.Noche).padding(horizontal = 9.dp), contentAlignment = Alignment.Center) {
                                T("OK", size = 12.sp, weight = FontWeight.ExtraBold, color = Claro)
                            }
                            T("Cambiar a ${consulta.nombreVisible}", size = 15.sp, weight = FontWeight.ExtraBold, color = Fc.Noche, maxLines = 1)
                        }
                        T("Atrás: seguir en ${ch.nombreVisible}", size = 13.sp, color = Fc.Muted, maxLines = 1)
                    }
                } else BotonesE2(botones, sel, favorito)
            }
        }
    }
}

/** Logo, número, programa (con «Consultando») y su horario con lo que sigue. */
@Composable
private fun PisoArriba(vm: AppViewModel, c: Channel, ahora: Long, consultando: Boolean) {
    val (now, next) = vm.epgFor(c)
    Row(Modifier.fillMaxWidth().height(62.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        ChannelLogo(c.nombreVisible, c.logo, width = 92.dp, height = 60.dp, corner = 12.dp, fontSize = 15f)
        if (c.num > 0) T(c.num.toString(), size = 30.sp, display = true, color = Fc.Num)
        // Canal de evento sin guía (Agenda Sports…): el partido y su hora vienen en el nombre.
        val evento = if (now == null) com.fitotv.data.EventosEnNombre.de(c) else null
        val cuandoEvento = evento?.cuando(ahora)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                T(now?.title ?: c.nombreVisible, size = 26.sp, display = true, letterSpacing = (-0.3).sp, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                androidx.compose.animation.AnimatedVisibility(
                    visible = consultando,
                    enter = androidx.compose.animation.scaleIn(tween(260, easing = androidx.compose.animation.core.FastOutSlowInEasing), initialScale = 0.6f) + androidx.compose.animation.fadeIn(tween(200)),
                    exit = androidx.compose.animation.fadeOut(tween(150)),
                ) {
                    Box(Modifier.height(24.dp).clip(RoundedCornerShape(12.dp)).background(Fc.MentaSoft).padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
                        T("Consultando", size = 12.5.sp, weight = FontWeight.ExtraBold, color = Fc.Menta)
                    }
                }
            }
            T(
                when {
                    now != null -> "${c.nombreVisible} · ${minutesLeft(now, ahora).replaceFirstChar { it.uppercase() }}"
                    cuandoEvento != null -> cuandoEvento + if (evento?.fase(ahora) == com.fitotv.data.EventoEnNombre.Fase.AHORA) " · En vivo" else ""
                    else -> "${c.nombreVisible} · En vivo"
                },
                size = 14.sp, color = Fc.Muted2, maxLines = 1,
            )
        }
        if (now != null) {
            // La barra se llena al aparecer.
            val avance = remember(c.id) { androidx.compose.animation.core.Animatable(0f) }
            LaunchedEffect(c.id, now.start) { avance.animateTo(progressOf(now, ahora), tween(700, easing = androidx.compose.animation.core.FastOutSlowInEasing)) }
            Column(Modifier.width(280.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    T(hhmm(now.start), size = 13.sp, weight = FontWeight.Bold, color = Fc.Muted2)
                    Box(Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x24FFFFFF))) {
                        Box(Modifier.fillMaxWidth(avance.value.coerceIn(0f, 1f)).height(5.dp).clip(RoundedCornerShape(3.dp)).background(Fc.Menta))
                    }
                    T(hhmm(now.stop), size = 13.sp, weight = FontWeight.Bold, color = Fc.Muted2)
                }
                if (next != null) T("Después · ${hhmm(next.start)} ${next.title}", size = 13.5.sp, color = Fc.Muted, maxLines = 1)
            }
        } else if (next != null) {
            T("Después · ${hhmm(next.start)} ${next.title}", size = 13.5.sp, color = Fc.Muted, maxLines = 1, modifier = Modifier.width(280.dp))
        }
    }
}

/** «▲ 38 Ola 7»: a dónde lleva la flecha (y si es el que está en pantalla). */
@Composable
private fun Vecino(arriba: Boolean, c: Channel, enPantalla: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FlechaCanal(arriba)
        if (c.num > 0) T(c.num.toString(), size = 14.sp, weight = FontWeight.ExtraBold)
        T(c.nombreVisible, size = 14.sp, color = Fc.Muted2, maxLines = 1, modifier = Modifier.widthIn(max = 180.dp))
        if (enPantalla) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(Rojo))
            T("en pantalla", size = 13.sp, color = Fc.Muted)
        }
    }
}

/** Los botones de la tarjeta: la pastilla blanca se desliza al que tiene el foco. */
@Composable
private fun BotonesE2(botones: List<BotonOsd>, sel: Int, favorito: Boolean) {
    val densidad = androidx.compose.ui.platform.LocalDensity.current
    val pos = remember(botones) { androidx.compose.runtime.mutableStateMapOf<Int, Pair<Int, Int>>() }
    val elegido = pos[sel.coerceIn(0, (botones.size - 1).coerceAtLeast(0))]
    val x by androidx.compose.animation.core.animateIntAsState(elegido?.first ?: 0, tween(260, easing = androidx.compose.animation.core.FastOutSlowInEasing), label = "pastillaX")
    val w by androidx.compose.animation.core.animateIntAsState(elegido?.second ?: 0, tween(260, easing = androidx.compose.animation.core.FastOutSlowInEasing), label = "pastillaW")
    Box(contentAlignment = Alignment.CenterStart) {
        if (elegido != null) {
            Box(
                Modifier
                    .offset { androidx.compose.ui.unit.IntOffset(x, 0) }
                    .width(with(densidad) { w.toDp() })
                    .height(40.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Claro)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            botones.forEachIndexed { i, b ->
                val on = i == sel
                val color by androidx.compose.animation.animateColorAsState(if (on) Fc.Noche else Claro, tween(200), label = "texto")
                val texto = if (b == BotonOsd.FAVORITO && favorito) "En favoritos" else b.etiqueta
                Row(
                    Modifier
                        .onGloballyPositioned { pos[i] = it.positionInParent().x.toInt() to it.size.width }
                        .height(40.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (on && elegido != null) Color.Transparent else Vidrio)
                        .padding(start = 14.dp, end = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val rosa = b == BotonOsd.FAVORITO && favorito
                    Ico(b.icono, 17.dp, if (rosa) Color(0xFFFF4FA3) else color, fill = rosa)
                    T(texto, size = 14.sp, weight = FontWeight.Bold, color = color)
                }
            }
        }
    }
}

/** ▲ o ▼ en un círculo: dice que con esas flechas se consultan otros canales. */
@Composable
private fun FlechaCanal(arriba: Boolean) {
    Box(Modifier.size(28.dp).clip(CircleShape).background(Vidrio), contentAlignment = Alignment.Center) {
        Ico(if (arriba) "M6 15l6-6 6 6" else "M6 9l6 6 6-6", 16.dp, Claro, stroke = 2.6f)
    }
}

// ---------------------------------------------------------------------------
// Películas y series
// ---------------------------------------------------------------------------

private fun reloj(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val ss = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, ss) else "%d:%02d".format(m, ss)
}

/**
 * Controles de película o serie: arriba el título y sus datos; abajo la barra con lo que llevas y
 * lo que falta, ⏪ ⏸ ⏩ (◀ ▶ adelantan o regresan 10 s; OK pausa), y con ▼ los botones.
 * [fila] 0 es la barra; 1, los botones. [salto] es lo que acabas de adelantar (para la burbuja).
 */
@Composable
fun OsdVod(
    vm: AppViewModel,
    ch: Channel,
    position: Long,
    duration: Long,
    playing: Boolean,
    botones: List<BotonOsd>,
    /** 0 = la línea del tiempo (◀ ▶ adelantan o atrasan), 1 = los botones. */
    fila: Int,
    /** En los botones: 0 = ⏪, 1 = ⏯, 2 = ⏩ y luego los demás. */
    sel: Int,
    salto: Int,
    ahora: Long,
    /** La viñeta del idioma que suena («Español latino», «Inglés»); null si no se sabe. */
    idioma: String? = null,
    /** La de los subtítulos («Subtítulos en español», «Subtitulada»); null si no tiene. */
    subtitulos: String? = null,
) {
    val det = vm.vodDetails[ch.id]
    Box(Modifier.fillMaxSize()) {
        Sombras(300)
        Row(Modifier.fillMaxWidth().padding(start = 56.dp, end = 56.dp, top = 36.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                T(ch.name, size = 32.sp, display = true, maxLines = 1)
                val meta = if (ch.kind == ContentKind.SERIES && (ch.season > 0 || ch.episode > 0)) {
                    listOfNotNull(
                        ch.season.takeIf { it > 0 }?.let { "Temporada $it" },
                        ch.episode.takeIf { it > 0 }?.let { "Episodio $it" },
                    ).joinToString(" · ")
                } else listOfNotNull(
                    det?.year?.takeIf { it.isNotBlank() },
                    det?.genre?.split(",", "/")?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() },
                    det?.durationMin?.takeIf { it > 0 }?.let { if (it >= 60) "${it / 60} h ${it % 60} min" else "$it min" },
                    det?.rating?.takeIf { it.isNotBlank() && it != "0" }?.let { "★ $it" },
                ).joinToString(" · ")
                if (meta.isNotBlank()) T(meta, size = 15.sp, color = Fc.Muted2)
                // En qué idioma está y si trae subtítulos (como la viñeta del tráiler).
                if (idioma != null || subtitulos != null) {
                    Row(Modifier.padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOfNotNull(idioma, subtitulos).forEach { v ->
                            Box(Modifier.clip(RoundedCornerShape(7.dp)).background(Fc.Menta).padding(horizontal = 9.dp, vertical = 3.dp)) {
                                T(v, size = 13.sp, weight = FontWeight.Bold, color = Fc.Noche)
                            }
                        }
                    }
                }
            }
            T(hhmm(ahora), size = 18.sp, weight = FontWeight.Bold)
        }
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 56.dp, end = 56.dp, bottom = 44.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                T(reloj(position), size = 15.sp, weight = FontWeight.SemiBold, color = if (fila == 0) Color.White else Fc.Muted2)
                Barra(if (duration > 0) position.toFloat() / duration else 0f, Modifier.weight(1f), elegida = fila == 0)
                T(if (duration > 0) "−" + reloj(duration - position) else "--:--", size = 15.sp, weight = FontWeight.SemiBold, color = Fc.Muted2)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box {
                    Circulo("M4.5 12a7.5 7.5 0 1 0 2.2-5.3M4.5 4v3.5H8", fila == 1 && sel == 0, texto = "10")
                    if (salto < 0) Burbuja("−${-salto} s")
                }
                Circulo(if (playing) Icons.PAUSE else Icons.PLAY, fila == 1 && sel == 1, grande = true, lleno = true)
                Box {
                    Circulo("M19.5 12a7.5 7.5 0 1 1-2.2-5.3M19.5 4v3.5H16", fila == 1 && sel == 2, texto = "10")
                    if (salto > 0) Burbuja("+$salto s")
                }
                if (botones.isNotEmpty()) Box(Modifier.width(1.dp).height(30.dp).background(Color(0x40FFFFFF)))
                botones.forEachIndexed { i, b -> BotonPill(b, fila == 1 && sel == i + 3) }
                Box(Modifier.weight(1f))
                if (duration > 0 && ch.kind == ContentKind.MOVIE) {
                    T("Termina a las ${hhmm(ahora + (duration - position))}", size = 15.sp, color = Fc.Muted2)
                }
            }
        }
    }
}

@Composable
private fun Burbuja(texto: String) {
    Box(
        Modifier
            .offset(x = (-13).dp, y = (-46).dp)
            .height(34.dp)
            .clip(RoundedCornerShape(17.dp))
            .background(Fc.Menta)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) { T(texto, size = 15.sp, weight = FontWeight.Bold, color = Fc.Noche) }
}

/** Los episodios de la temporada, en fila abajo (◀ ▶ para elegir, OK para verlo, Atrás para cerrar). */
@Composable
fun PanelEpisodios(vm: AppViewModel, episodios: List<Channel>, actual: String?, sel: Int) {
    val estado = rememberLazyListState()
    LaunchedEffect(sel) { if (sel >= 0) estado.animateScrollToItem((sel - 1).coerceAtLeast(0)) }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(420.dp).background(Brush.verticalGradient(0f to Color(0x00060516), 0.45f to Color(0xD9060516), 1f to Color(0xFA060516))))
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(Modifier.padding(horizontal = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                T("Episodios", size = 24.sp, display = true)
                Box(Modifier.weight(1f))
                T("Atrás para cerrar", size = 14.sp, color = Fc.Muted)
            }
            LazyRow(state = estado, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 56.dp), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                itemsIndexed(episodios, key = { _, e -> e.id }) { i, e ->
                    val elegido = i == sel
                    val escala by animateFloatAsState(if (elegido) 1.06f else 1f, tween(200), label = "ep")
                    Column(Modifier.width(212.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            Modifier
                                .graphicsLayer { scaleX = escala; scaleY = escala }
                                .size(212.dp, 119.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Brush.linearGradient(listOf(Fc.tileFor(e.name), Fc.S2)))
                                .then(if (elegido) Modifier.border(4.dp, Color.White, RoundedCornerShape(14.dp)) else Modifier),
                        ) {
                            if (e.logo.isNotBlank()) coil.compose.AsyncImage(model = e.logo, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            if (e.id == actual) {
                                Box(Modifier.padding(10.dp).clip(RoundedCornerShape(11.dp)).background(Fc.Menta).padding(horizontal = 9.dp, vertical = 3.dp)) {
                                    T("Viendo", size = 12.sp, weight = FontWeight.Bold, color = Fc.Noche)
                                }
                            }
                            if (e.episode > 0) T(
                                e.episode.toString(), size = 40.sp, display = true, color = Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 4.dp),
                            )
                        }
                        T(listOfNotNull(e.episode.takeIf { it > 0 }?.let { "E$it" }, e.name).joinToString(" · "), size = 15.sp, weight = FontWeight.Bold, color = if (elegido) Color.White else Fc.Muted2)
                    }
                }
            }
        }
    }
}

/**
 * Al acabarse un episodio: a la derecha el siguiente con su cuenta regresiva; arranca solo al
 * llegar a cero. OK lo pone ya; Atrás deja ver los créditos.
 */
@Composable
fun FinalEpisodio(
    actual: Channel?,
    siguiente: Channel,
    info: com.fitotv.data.XtreamApi.EpisodioInfo?,
    segundos: Int,
    fraccion: Float,
    elegido: Int = 0,
    /** 0 a 1 mientras el video se hace chico (todo entra con él). */
    aparece: Float = 1f,
) {
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer { alpha = aparece }) {
        // Medidas del diseño (pantalla de 960 × 540) a escala de esta tele: hay teles que miden más.
        val e = maxWidth.value / 960f
        fun d(v: Float) = (v * e).dp
        fun t(v: Float) = (v * e).sp
        // Abajo del video chico: el episodio que terminó.
        if (actual != null) {
            val termino = listOfNotNull(
                "Terminó",
                actual.season.takeIf { it > 0 }?.let { "Temporada $it" },
                actual.episode.takeIf { it > 0 }?.let { "Episodio $it" },
                actual.name.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            T(termino, size = t(14f), color = Fc.Muted, modifier = Modifier.padding(start = d(42f), top = d(397f)).width(d(528f)))
        }
        // A la derecha: el siguiente episodio.
        Column(
            Modifier
                .padding(start = d(600f), top = d(88f))
                .width(d(318f))
                .graphicsLayer { translationX = (1f - aparece) * d(40f).toPx() },
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(d(179f))
                    .clip(RoundedCornerShape(d(16f)))
                    .background(Brush.linearGradient(listOf(Fc.Menta, Color(0xFF2A6FB0), Color(0xFF2A1F70))))
            ) {
                if (siguiente.logo.isNotBlank()) coil.compose.AsyncImage(model = siguiente.logo, contentDescription = null, contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            Spacer(Modifier.height(d(18f)))
            T("Siguiente episodio", size = t(13f), weight = FontWeight.Bold, color = Fc.Menta)
            Spacer(Modifier.height(d(6f)))
            T(siguiente.name, size = t(28f), display = true, maxLines = 2, lineHeight = t(30f))
            val meta = listOfNotNull(
                siguiente.season.takeIf { it > 0 }?.let { "Temporada $it" },
                siguiente.episode.takeIf { it > 0 }?.let { "Episodio $it" },
                info?.minutos?.takeIf { it > 0 }?.let { "$it min" },
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Spacer(Modifier.height(d(6f)))
                T(meta, size = t(14f), color = Fc.Muted2)
            }
            info?.trama?.takeIf { it.isNotBlank() }?.let {
                Spacer(Modifier.height(d(10f)))
                T(it, size = t(14f), color = Fc.Text, maxLines = 2, lineHeight = t(19f))
            }
            Spacer(Modifier.height(d(18f)))
            // ◀ ▶ eligen y OK usa. «Ver ahora» lleva la cuenta (se detiene sobre «Ver créditos»).
            Row(horizontalArrangement = Arrangement.spacedBy(d(10f))) {
                val ya = elegido == 0
                Row(
                    Modifier
                        .height(d(44f))
                        .then(if (ya) Modifier.border(d(2.5f), Color.White, RoundedCornerShape(d(22f))) else Modifier)
                        .clip(RoundedCornerShape(d(22f)))
                        .background(if (ya) Claro else Vidrio)
                        .padding(start = d(9f), end = d(18f)),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(d(9f)),
                ) {
                    Box(Modifier.size(d(26f)), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            val w = d(2.5f).toPx()
                            drawCircle(if (ya) Color(0x2E0B0A24) else Color(0x40FFFFFF), size.minDimension / 2 - w / 2, style = Stroke(w))
                            drawArc(if (ya) Fc.Azul else Fc.Menta, -90f, 360f * fraccion, false, topLeft = Offset(w / 2, w / 2), size = Size(size.width - w, size.height - w), style = Stroke(w, cap = StrokeCap.Round))
                        }
                        T(segundos.toString(), size = t(11f), weight = FontWeight.Bold, color = if (ya) Fc.Noche else Fc.Text)
                    }
                    T("Ver ahora", size = t(16f), weight = FontWeight.Bold, color = if (ya) Fc.Noche else Fc.Text)
                }
                Row(
                    Modifier
                        .height(d(44f))
                        .then(if (!ya) Modifier.border(d(2.5f), Color.White, RoundedCornerShape(d(22f))) else Modifier)
                        .clip(RoundedCornerShape(d(22f)))
                        .background(if (!ya) Claro else Vidrio)
                        .padding(horizontal = d(18f)),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    T("Ver créditos", size = t(16f), weight = FontWeight.SemiBold, color = if (!ya) Fc.Noche else Fc.Text)
                }
            }
        }
    }
}
