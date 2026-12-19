package com.fitotv.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitotv.data.Channel
import com.fitotv.data.EventoEnNombre
import com.fitotv.data.EventosEnNombre
import com.fitotv.data.nombreVisible
import com.fitotv.data.Programme
import com.fitotv.ui.AppViewModel
import com.fitotv.ui.components.FocusBox
import com.fitotv.ui.components.LocalMotion
import com.fitotv.ui.theme.Fc
import com.fitotv.ui.theme.T

// ---------------------------------------------------------------------------
// La guía de TV como «Ahora y después» (la B que se aprobó en el lienzo): una tarjeta por canal con lo que
// pasa ahora, a qué hora, cuánto le queda y lo que sigue, con su barrita de avance abajo. La enfocada se
// abre (de qué trata y la barra más grande). Sin horas que cuadrar entre canales: no quedan huecos.
// ---------------------------------------------------------------------------

private val TARJETA = Brush.horizontalGradient(listOf(Color(0xFF1A2A4F), Color(0xFF111C33)))
private val TARJETA_FOCO = Brush.horizontalGradient(0f to Color(0xFF223A6B), 0.58f to Color(0xFF1B2F58), 1f to Color(0xFF111E3A))
private val ROJO_VIVO = Color(0xFFFF3D5A)
private val SUAVE = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)
/** Cuántas filas entran en cascada al abrir la guía (las demás ya están cuando llegas a ellas). */
private const val EN_CASCADA = 10

/** «quedan 4 min», «quedan 1 h 05 min». */
private fun queda(stop: Long, now: Long): String {
    val min = ((stop - now) / 60_000L).coerceAtLeast(1)
    return if (min >= 60) "quedan ${min / 60} h ${"%02d".format(min % 60)} min" else "quedan $min min"
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun ListaGuia(
    vm: AppViewModel,
    canales: List<Channel>,
    now: Long,
    estado: LazyListState,
    gruposFr: FocusRequester,
    focoDe: (Channel, Boolean) -> FocusRequester?,
    /** El canal que está en el cuadro de arriba (dice «En pantalla»). */
    enPantalla: String?,
    onFoco: (Channel) -> Unit,
    onVer: (Channel) -> Unit,
) {
    // Al regresar a la lista desde arriba (Grupos, «Ver ahora», «Corregir guía»), el foco vuelve al canal donde estabas.
    var ultimo by remember(canales) { mutableStateOf<String?>(null) }
    val propios = remember { HashMap<String, FocusRequester>() }
    fun propio(c: Channel) = propios.getOrPut(c.id) { FocusRequester() }
    val motion = LocalMotion.current
    // Al abrir la guía (o cambiar de grupo) los primeros canales entran uno tras otro y su barrita se llena.
    val cascada = remember(canales) { mutableStateOf(motion) }
    LaunchedEffect(canales) { kotlinx.coroutines.delay(1800); cascada.value = false }
    // Mientras te mueves rápido, lo que late o brilla se queda quieto (como la nieve): la tele solo dibuja lo que cambia.
    val quieto = remember(vm) { { vm.navegando } }
    Column(Modifier.fillMaxSize()) {
        // Arriba: qué es cada columna, para que se lea como guía de un vistazo.
        Row(Modifier.height(24.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(118.dp), contentAlignment = Alignment.Center) { Rotulo("CANAL") }
            Row(Modifier.padding(start = 32.dp).weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                PuntoVivo(7.dp, motion, quieto)
                Rotulo("AHORA · ${hhmm(now)}")
            }
            Box(Modifier.width(290.dp)) { Rotulo("LO QUE SIGUE") }
        }
        Box(Modifier.height(8.dp))
        LazyColumn(
            state = estado,
            modifier = Modifier
                .focusProperties {
                    enter = {
                        val id = ultimo
                        val i = canales.indexOfFirst { it.id == id }
                        if (i >= 0 && estado.layoutInfo.visibleItemsInfo.any { it.index == i }) propios[id] ?: FocusRequester.Default
                        else FocusRequester.Default
                    }
                }
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(9.dp),
            contentPadding = PaddingValues(top = 6.dp, bottom = 40.dp),
        ) {
            itemsIndexed(canales, key = { _, c -> c.id }) { i, ch ->
                LaunchedEffect(ch.id) { vm.wantEpg(ch) }
                // Cada fila vigila solo su guía (cuando llega la de otro canal, esta no se vuelve a armar).
                val ahoraDespues by remember(ch.id, now) {
                    androidx.compose.runtime.derivedStateOf { com.fitotv.data.EpgRepository.nowNext(com.fitotv.data.EpgRepository.programmesOf(vm.epg, ch), now) }
                }
                val entra = remember(ch.id) { Animatable(if (cascada.value && i < EN_CASCADA) 0f else 1f) }
                LaunchedEffect(ch.id) {
                    if (entra.value < 1f) { kotlinx.coroutines.delay(70L * i); entra.animateTo(1f, tween(900, easing = SUAVE)) }
                }
                FilaLista(
                    ch, ahoraDespues.first, ahoraDespues.second, now, entra, quieto,
                    enPantalla = ch.id == enPantalla,
                    fr = focoDe(ch, i == 0),
                    propio = propio(ch),
                    arriba = if (i == 0) gruposFr else null,
                    grupos = gruposFr,
                    onFoco = { ultimo = ch.id; onFoco(ch) },
                    onVer = { onVer(ch) },
                )
            }
        }
    }
}

@Composable
private fun Rotulo(t: String) = T(t, size = 11.5.sp, weight = FontWeight.ExtraBold, letterSpacing = 1.4.sp, color = Fc.Muted)

@Composable
private fun FilaLista(
    ch: Channel,
    ahora: Programme?,
    despues: Programme?,
    now: Long,
    /** De 0 a 1 mientras entra la fila al abrir la guía (se lee al dibujar). */
    entra: Animatable<Float, *>,
    /** true mientras te mueves rápido (entonces no late ni brilla nada). */
    quieto: () -> Boolean,
    enPantalla: Boolean,
    fr: FocusRequester?,
    propio: FocusRequester,
    arriba: FocusRequester?,
    /** ◀ desde cualquier canal sube a «Grupos» (antes solo se llegaba desde el primero). */
    grupos: FocusRequester,
    onFoco: () -> Unit,
    onVer: () -> Unit,
) {
    var foco by remember { mutableStateOf(false) }
    val motion = LocalMotion.current
    val conDesc = foco && !ahora?.desc.isNullOrBlank()
    // La tarjeta enfocada se abre de golpe (animar el alto obligaba a reacomodar toda la lista en cada cuadro y la
    // guía se sentía más pesada en la medición); lo que se ve suave es el morado y lo que aparece adentro.
    val alto = if (!foco) 68.dp else if (conDesc) 116.dp else 92.dp
    // El morado del enfocado entra y sale suave (se lee al dibujar).
    val luz = animateFloatAsState(if (foco) 1f else 0f, tween(if (motion) 300 else 0, easing = SUAVE), label = "luz")
    Row(
        Modifier
            .height(alto)
            .fillMaxWidth()
            .graphicsLayer {
                val t = entra.value
                if (t < 1f) {
                    alpha = (t * 2.2f).coerceAtMost(1f)
                    translationX = (1f - (t * 1.6f).coerceAtMost(1f)) * 28.dp.toPx()
                }
            },
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // El logo del canal en blanco; enfocado, con su número abajo.
        Column(
            Modifier
                .width(118.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(14.dp))
                .background(if (foco) Brush.verticalGradient(listOf(Color(0xFF1A2A4F), Color(0xFF111C33))) else Brush.verticalGradient(listOf(Fc.S1, Fc.S1)))
                .then(if (foco) Modifier.border(1.dp, Fc.Line3, RoundedCornerShape(14.dp)) else Modifier)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        ) {
            // Siempre del mismo tamaño: si cambiara al enfocar, el logo se volvería a pedir y a pintar de blanco en cada movimiento.
            com.fitotv.ui.components.LogoBlancoCanal(ch.nombreVisible, ch.logo, Modifier.fillMaxWidth().height(40.dp))
            if (foco) T("${ch.num}", size = 13.sp, display = true, color = Fc.Num)
        }
        FocusBox(
            onClick = onVer,
            onFocus = onFoco,
            onFocusChange = { foco = it },
            focusRequester = fr,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .focusProperties { if (arriba != null) up = arriba; left = grupos }
                .focusRequester(propio),
            radius = 14.dp,
            shape = RoundedCornerShape(14.dp),
            bg = Color.Transparent,
            focusedBg = Color.Transparent,
        ) { f ->
            Box(
                Modifier
                    .fillMaxSize()
                    .drawBehind {
                        drawRect(TARJETA)
                        val l = luz.value
                        if (l > 0f) drawRect(TARJETA_FOCO, alpha = l)
                    }
                    .then(if (!f) Modifier.border(1.dp, Fc.Line2, RoundedCornerShape(14.dp)) else Modifier)
            ) {
                Row(
                    Modifier.fillMaxSize().padding(start = 22.dp, end = 22.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    if (!f) T("${ch.num}", size = 17.sp, display = true, color = Fc.Num, modifier = Modifier.width(44.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (f) 5.dp else 3.dp)) {
                        if (ahora == null) {
                            // Canales de evento (Agenda Sports…): sin guía, pero el partido y su hora vienen en el nombre.
                            val evento = EventosEnNombre.de(ch)
                            // Si todavía no empieza o ya pasó, la pastilla dice la hora en lugar de «EN VIVO».
                            val fase = evento?.fase(now)
                            val antes = fase == EventoEnNombre.Fase.ANTES || fase == EventoEnNombre.Fase.DESPUES
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    Modifier.height(22.dp).clip(RoundedCornerShape(11.dp))
                                        .background(if (f) Color(0x33FFFFFF) else if (antes) Fc.S3 else ROJO_VIVO.copy(alpha = 0.18f)).padding(horizontal = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (antes) T(evento!!.hora().orEmpty(), size = 11.sp, weight = FontWeight.ExtraBold, color = if (f) Color.White else Fc.Muted2)
                                    else {
                                        PuntoVivo(6.dp, f && motion, quieto)
                                        T("EN VIVO", size = 11.sp, weight = FontWeight.ExtraBold, color = if (f) Color.White else Color(0xFFFF8FA0))
                                    }
                                }
                                if (evento != null) {
                                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        T(evento.titulo, size = if (f) 19.sp else 16.sp, weight = FontWeight.ExtraBold, display = f, maxLines = 1)
                                        evento.cuando(now)?.let { T(it, size = 13.sp, weight = FontWeight.SemiBold, color = if (f) Color(0xFFEAF0FA) else Fc.Muted2, maxLines = 1) }
                                    }
                                } else {
                                    T("Este canal no trae guía · ábrelo para ver qué pasa", size = 15.sp, weight = FontWeight.SemiBold, color = if (f) Color.White else Fc.Muted2, maxLines = 1)
                                }
                            }
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                T(ahora.title, size = if (f) 21.sp else 17.sp, weight = FontWeight.ExtraBold, display = f, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                                if (enPantalla) Aparece(motion, 0, crece = true) { EnPantalla(f) }
                            }
                            T(
                                "${hhmm(ahora.start)} a ${hhmm(ahora.stop)} · ${queda(ahora.stop, now)}",
                                size = 13.sp, weight = FontWeight.SemiBold, color = if (f) Color(0xFFEAF0FA) else Fc.Muted2, maxLines = 1,
                            )
                            if (conDesc && f) Aparece(motion, 120) {
                                T(ahora.desc, size = 13.5.sp, color = Color(0xFFE2E9F5), maxLines = 2, lineHeight = 18.sp)
                            }
                        }
                    }
                    if (ahora != null) {
                        // Lo que sigue, con su hora.
                        Row(Modifier.width(if (f) 300.dp else 270.dp).fillMaxHeight().padding(vertical = 12.dp)) {
                            Box(Modifier.width(1.dp).fillMaxHeight().background(if (f) Color(0x38FFFFFF) else Fc.Line2))
                            Column(Modifier.padding(start = 20.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)) {
                                if (despues != null) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Box(Modifier.height(20.dp).clip(RoundedCornerShape(6.dp)).background(if (f) Color(0x2EFFFFFF) else Fc.S3).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                                            T(hhmm(despues.start), size = 11.5.sp, weight = FontWeight.ExtraBold, color = if (f) Color.White else Fc.Muted2)
                                        }
                                        T("DESPUÉS", size = 11.sp, weight = FontWeight.ExtraBold, letterSpacing = 1.2.sp, color = if (f) Color(0xFFEAF0FA) else Fc.Dim)
                                    }
                                    T(despues.title, size = if (f) 16.sp else 14.5.sp, weight = FontWeight.Bold, color = if (f) Color.White else Fc.Muted2, maxLines = 1)
                                } else {
                                    T("DESPUÉS", size = 11.sp, weight = FontWeight.ExtraBold, letterSpacing = 1.2.sp, color = if (f) Color(0xFFEAF0FA) else Fc.Dim)
                                    T("Sin guía a esa hora", size = 14.sp, color = if (f) Color(0xFFEAF0FA) else Fc.Muted)
                                }
                            }
                        }
                    }
                }
                // La barrita de avance de lo de ahora, abajo de la tarjeta: se llena al abrir la guía y, en el
                // enfocado, un brillo la recorre. Todo se lee al dibujar (la fila no se vuelve a armar).
                if (ahora != null && ahora.stop > ahora.start) {
                    val av = ((now - ahora.start).toFloat() / (ahora.stop - ahora.start)).coerceIn(0f, 1f)
                    val brillo = if (f && motion && !quieto()) rememberInfiniteTransition(label = "brillo").animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "b") else null
                    Box(
                        Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .height(if (f) 5.dp else 3.dp)
                            .drawBehind {
                                drawRect(if (f) Color(0x2EFFFFFF) else Color(0x2E6FE3D0))
                                val w = size.width * av * entra.value
                                if (w <= 0f) return@drawBehind
                                drawRoundRect(if (f) Color.White else Fc.Menta, size = Size(w, size.height), cornerRadius = CornerRadius(size.height / 2))
                                brillo?.let {
                                    val banda = 90.dp.toPx()
                                    val x = -banda + (w + 2 * banda) * it.value
                                    clipRect(right = w) {
                                        drawRect(
                                            Brush.horizontalGradient(listOf(Color.Transparent, Color(0xFFB9C8FF), Color.Transparent), startX = x - banda, endX = x + banda),
                                            topLeft = Offset(x - banda, 0f), size = Size(2 * banda, size.height),
                                        )
                                    }
                                }
                            }
                    )
                }
            }
        }
    }
}

@Composable
private fun EnPantalla(foco: Boolean) {
    Row(
        Modifier.height(20.dp).clip(RoundedCornerShape(10.dp)).background(if (foco) Color(0x38FFFFFF) else Fc.MentaSoft).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(if (foco) Color.White else Fc.Menta))
        T("En pantalla", size = 11.sp, weight = FontWeight.ExtraBold, color = if (foco) Color.White else Fc.Menta)
    }
}

/** El puntito rojo de «en vivo»: late suave (solo se vuelve a dibujar); quieto mientras navegas o sin animaciones. */
@Composable
private fun PuntoVivo(tam: androidx.compose.ui.unit.Dp, animar: Boolean, quieto: () -> Boolean) {
    val late = if (animar && !quieto()) rememberInfiniteTransition(label = "vivo").animateFloat(1f, 0.35f, infiniteRepeatable(tween(750), RepeatMode.Reverse), label = "v") else null
    Box(Modifier.size(tam).graphicsLayer { late?.let { alpha = it.value; scaleX = 0.7f + 0.3f * it.value; scaleY = scaleX } }.clip(CircleShape).background(ROJO_VIVO))
}

/** Lo que aparece al abrirse la tarjeta enfocada: entra suave (y, si [crece], desde más chico). Solo existe en la enfocada. */
@Composable
private fun Aparece(motion: Boolean, espera: Int, crece: Boolean = false, contenido: @Composable () -> Unit) {
    val a = remember { Animatable(if (motion) 0f else 1f) }
    LaunchedEffect(Unit) { if (a.value < 1f) a.animateTo(1f, tween(280, delayMillis = espera, easing = SUAVE)) }
    Box(Modifier.graphicsLayer { alpha = a.value; if (crece) { scaleX = 0.6f + 0.4f * a.value; scaleY = scaleX } }) { contenido() }
}
