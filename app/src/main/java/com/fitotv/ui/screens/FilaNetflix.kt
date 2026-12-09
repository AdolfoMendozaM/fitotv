package com.fitotv.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitotv.data.Channel
import com.fitotv.player.TrailerPreview
import com.fitotv.player.VodPreview
import com.fitotv.sound.Sfx
import com.fitotv.ui.AppViewModel
import com.fitotv.ui.Medidor
import com.fitotv.ui.components.Ico
import com.fitotv.ui.components.Icons
import com.fitotv.ui.components.LocalMotion
import com.fitotv.ui.components.LocalSounds
import com.fitotv.ui.theme.Fc
import com.fitotv.ui.theme.T
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Una fila de películas o series como en Netflix (Fito, 8 dic 2026): la primera portada de la fila se ve a lo ancho
 * (foto, logo, datos y sinopsis) y las demás, verticales, a su derecha. Con ◀ ▶ la ancha se queda en su lugar: su foto se
 * funde con la del siguiente título y las verticales se recorren un lugar. Al bajar a la fila, la vertical se «destapa»
 * a lo ancho en 0.22 s y al salir se vuelve a tapar. La fila se acomoda una sola vez y lo que se mueve solo se pinta (un
 * recorte y un deslizado): antes la portada se estiraba cuadro por cuadro y la tele tenía que acomodar toda la fila en
 * cada cuadro, que era lo que trababa el Fire TV Stick (Medidor, 8 dic 2026).
 *
 * Toda la fila es una sola cosa con el foco (la ancha). Se acuerda en qué título te quedaste ([AppViewModel.posFila]).
 */
@Composable
fun FilaNetflix(
    vm: AppViewModel,
    clave: String,
    items: List<Channel>,
    ancho: Dp,
    alto: Dp,
    focusRequester: FocusRequester?,
    modifier: Modifier = Modifier,
    inicio: Dp = 4.dp,
    separacion: Dp = 16.dp,
    corner: Dp = 12.dp,
    tituloTam: Float = 23f,
    /** Lo que va abajo de cada portada, debajo de su nombre («Añadida hoy»); null: solo el nombre. */
    abajo: (Channel) -> String? = { null },
    /** Lo que llevas visto (0 a 1) para la barrita. */
    avance: (Channel) -> Float = { 0f },
    /** Cuántos hay en total (si son más de los que trae la fila, al final va «Ver todo»). */
    total: Int = items.size,
    onVerTodo: (() -> Unit)? = null,
    onClick: (Channel) -> Unit,
) {
    if (items.isEmpty()) return
    val motion = LocalMotion.current
    val sounds = LocalSounds.current
    val context = LocalContext.current
    val dens = LocalDensity.current
    val alcance = rememberCoroutineScope()
    val conTodo = onVerTodo != null && total > items.size
    val ultimo = if (conTodo) items.size else items.lastIndex
    var k by remember(clave) { mutableIntStateOf((vm.posFila[clave] ?: 0).coerceIn(0, ultimo)) }
    // (si la fila se achicó, por ejemplo al llegar el catálogo al día)
    LaunchedEffect(ultimo) { if (k > ultimo) k = ultimo }
    var focused by remember { mutableStateOf(false) }
    val openW = alto * (16f / 9f)
    val openWPx = with(dens) { openW.toPx() }
    val cwPx = with(dens) { ancho.toPx() }
    val pasoPx = with(dens) { (ancho + separacion).toPx() }
    val radioPx = with(dens) { corner.toPx() }
    // e: qué tan destapada está la ancha (0 vertical, 1 a lo ancho)
    val e = remember { Animatable(if (focused) 1f else 0f) }
    // al cambiar de título: el deslizado de las verticales y el fundido de la ancha
    val desliza = remember { Animatable(0f) }
    val mezcla = remember { Animatable(1f) }
    var anterior by remember { mutableStateOf(-1) }
    var trabajo by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(focused) {
        if (motion) Medidor.portadaSeMueve(240)
        e.animateTo(if (focused) 1f else 0f, tween(if (motion) 220 else 0, easing = FastOutSlowInEasing))
    }
    fun mover(d: Int) {
        val nk = (k + d).coerceIn(0, ultimo)
        if (nk == k) return
        sounds?.play(Sfx.TICK)
        if (motion) Medidor.portadaSeMueve(280)
        trabajo?.cancel()
        anterior = k
        k = nk
        vm.posFila[clave] = nk
        trabajo = alcance.launch {
            if (!motion) {
                desliza.snapTo(0f); mezcla.snapTo(1f); anterior = -1
                return@launch
            }
            desliza.snapTo(d * pasoPx)
            mezcla.snapTo(0f)
            launch { desliza.animateTo(0f, tween(250, easing = FastOutSlowInEasing)) }
            mezcla.animateTo(1f, tween(250))
            anterior = -1
        }
    }

    // La vista previa (tráiler de YouTube o fragmento) de la que está a lo ancho: si te detienes 2 s, como en Inicio.
    val actual = items.getOrNull(k)
    var playing by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(false) }
    var trailerFallas by remember { mutableIntStateOf(0) }
    LaunchedEffect(focused, k) {
        playing = false
        shown = false
        trailerFallas = 0
        val ch = actual ?: return@LaunchedEffect
        if (!focused) return@LaunchedEffect
        vm.wantDetails(ch)
        if (!ch.isEpisodio()) vm.quiereExtras(ch, urgente = true)
        // las que siguen: sus datos y su foto, con la tele quieta
        delay(350)
        for (i in k + 1..minOf(k + 2, items.lastIndex)) {
            vm.wantDetails(items[i])
            if (!items[i].isEpisodio()) vm.quiereExtras(items[i])
        }
        delay(1_650)
        if (Medidor.sinVistasPrevias) return@LaunchedEffect
        com.fitotv.player.TrailerHost.warm(context)
        playing = true
    }
    val det by remember(actual?.id) { derivedStateOf { actual?.let { vm.vodDetails[it.id] } } }
    val extra by remember(actual?.id) { derivedStateOf { actual?.let { vm.extras[it.id] } } }
    val trailers = remember(extra, det?.trailer) {
        listOfNotNull(
            extra?.trailer?.takeIf { it.isNotEmpty() && extra?.trailerEs == true },
            det?.trailer?.takeIf { it.isNotEmpty() },
            extra?.trailer?.takeIf { it.isNotEmpty() },
        ).plus(extra?.trailers.orEmpty()).distinct()
    }
    val trailer = trailers.getOrNull(trailerFallas).orEmpty()
    val useTrailer = playing && focused && trailer.isNotEmpty()
    val photoOut by animateFloatAsState(if (shown) 0f else 1f, tween(if (motion) 600 else 0), label = "foto")
    val letras by animateFloatAsState(if (shown) 0f else 1f, tween(if (motion) 400 else 0), label = "letras")

    // cuántas verticales caben a la derecha (más una que entra y la que se va debajo de la ancha)
    val pantalla = LocalConfiguration.current.screenWidthDp.dp
    // (cerrada, la fila se recorre hacia la izquierda: se cuentan las que caben en toda la pantalla; antes se contaban
    // solo a la derecha de la ancha y, sin el foco, quedaba un hueco a la derecha. Fito, 8 dic 2026)
    val caben = (pantalla / (ancho + separacion)).toInt() + 2

    Column(modifier) {
        Box(Modifier.fillMaxWidth().height(alto + 46.dp)) {
            // Las verticales: la primera (la que está a lo ancho) va escondida debajo de la ancha; así, al cambiar de
            // título, la que llega o la que se va se desliza por debajo.
            Row(
                Modifier
                    .offset(x = inicio + openW + separacion - (ancho + separacion))
                    .graphicsLayer { translationX = desliza.value - (openWPx - cwPx) * (1f - e.value) },
                horizontalArrangement = Arrangement.spacedBy(separacion),
            ) {
                for (i in k until minOf(k + caben, items.size)) {
                    val ch = items[i]
                    key(ch.id) {
                        // (el nombre de la escondida no se ve; si se está yendo, se desvanece)
                        val nombreAlfa: () -> Float = { if (i == k) (if (anterior in 0 until k) 1f - mezcla.value else 0f) else 1f }
                        Angosta(ch, ancho, alto, corner, avance(ch), abajo(ch), nombreAlfa)
                    }
                }
                if (conTodo && k + caben > items.size && k < items.size) key("todo") { VerTodoAngosta(ancho, alto, total) }
            }
            // La vista previa va debajo de la ancha y sin recortes (el visor de páginas de Android no se dibuja dentro
            // de un cuadro con esquinas redondas: las esquinas las redondea la misma página).
            if (useTrailer) {
                TrailerPreview(
                    trailer, Modifier.offset(x = inicio).size(openW, alto), cornerDp = corner.value.toInt(),
                    onShown = { shown = it },
                    onFail = { code -> trailerFallas = if (code == "tardó") trailers.size else trailerFallas + 1 },
                )
            }
            // La ancha (con el foco): se destapa con un recorte, sin cambiar de tamaño.
            Box(
                Modifier
                    .offset(x = inicio)
                    .size(openW, alto)
                    .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
                    .onFocusChanged {
                        if (it.isFocused && !focused) sounds?.play(Sfx.TICK)
                        focused = it.isFocused
                    }
                    .onPreviewKeyEvent { ev ->
                        if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (ev.key) {
                            Key.DirectionRight -> { mover(1); true }
                            Key.DirectionLeft -> if (k > 0) { mover(-1); true } else false
                            else -> false
                        }
                    }
                    .clickable(remember { MutableInteractionSource() }, indication = null) {
                        sounds?.play(Sfx.OK)
                        if (k >= items.size) onVerTodo?.invoke() else onClick(items[k])
                    }
                    .drawWithContent {
                        val w = cwPx + (openWPx - cwPx) * e.value
                        val camino = Path().apply { addRoundRect(RoundRect(0f, 0f, w, size.height, CornerRadius(radioPx, radioPx))) }
                        clipPath(camino) { this@drawWithContent.drawContent() }
                        if (focused) {
                            val gap = 3.dp.toPx()
                            val g = 3.dp.toPx()
                            val o = gap + g / 2f
                            val r = radioPx + o
                            drawRoundRect(Color.White, Offset(-o, -o), Size(w + o * 2, size.height + o * 2), CornerRadius(r, r), style = Stroke(g))
                        }
                    },
            ) {
                val see = useTrailer && shown
                if (!see) Box(Modifier.fillMaxSize().background(Fc.S2))
                val ant = anterior
                if (ant >= 0 && ant != k) {
                    Box(Modifier.fillMaxSize()) { ContenidoAncho(vm, items.getOrNull(ant), total, openW, alto, tituloTam, { 1f }, { 1f }) }
                }
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = if (anterior >= 0) mezcla.value else 1f }) {
                    if (actual != null && playing && focused && !useTrailer) {
                        // sin tráiler: un fragmento de la película (con una cuenta con límite de pantallas, no)
                        val url = det?.previewUrl.orEmpty()
                        if (url.isNotEmpty() && !com.fitotv.player.Conexiones.limitada(url)) {
                            DisposableEffect(Unit) {
                                vm.providerPreview = true
                                onDispose { vm.providerPreview = false }
                            }
                            VodPreview(url, actual.name, highlightStart(det, actual.isShow), Modifier.fillMaxSize(), muted = false) { shown = it }
                        }
                    }
                    ContenidoAncho(vm, actual, total, openW, alto, tituloTam, { photoOut }, { letras })
                }
                // tapada: la portada vertical encima (se desvanece al destaparse)
                Box(Modifier.size(ancho, alto).clip(RoundedCornerShape(corner)).graphicsLayer { alpha = 1f - e.value }) {
                    if (actual != null) PosterArt(actual, Modifier.fillMaxSize(), fontSize = ancho.value * 0.2f)
                    else VerTodoAngosta(ancho, alto, total)
                }
                val fr = actual?.let { avance(it) } ?: 0f
                if (fr > 0f) {
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(5.dp).background(Color(0xB30B0A24))) {
                        Box(Modifier.fillMaxWidth(fr).height(5.dp).background(Fc.Menta))
                    }
                }
            }
            // abajo de la ancha: su nombre (y lo de la fila)
            Column(Modifier.offset(x = inicio, y = alto + 8.dp).width(if (focused) openW else ancho)) {
                T(actual?.name ?: "Ver todo", size = 14.sp, weight = FontWeight.SemiBold, maxLines = 1, color = if (focused) Fc.Text else Fc.Muted2)
                val a = actual?.let { abajo(it) }
                if (a != null) T(a, size = 13.sp, color = if (focused) Fc.Muted2 else Fc.Dim, maxLines = 1)
            }
        }
    }
}

/** Lo que se ve a lo ancho: la foto horizontal, la sombra, la etiqueta, el logo (o el nombre), los datos y la sinopsis. */
@Composable
private fun ContenidoAncho(vm: AppViewModel, ch: Channel?, total: Int, openW: Dp, alto: Dp, tituloTam: Float, foto: () -> Float, letras: () -> Float) {
    if (ch == null) {
        Box(Modifier.fillMaxSize().background(Fc.S2).border(2.dp, Fc.Line3, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Ico(Icons.GRID, 32.dp, Fc.Num)
                T("Ver todo", size = 20.sp, weight = FontWeight.SemiBold)
                T("$total títulos", size = 15.sp, color = Fc.Muted)
            }
        }
        return
    }
    val openWPx = with(LocalDensity.current) { openW.roundToPx() }
    val det by remember(ch.id) { derivedStateOf { vm.vodDetails[ch.id] } }
    val extra by remember(ch.id) { derivedStateOf { vm.extras[ch.id] } }
    var portrait by remember(ch.id) { mutableStateOf(false) }
    WideArt(
        vm.fondoAncho(ch, anchoPx = openWPx),
        ch.name,
        Modifier.fillMaxSize().graphicsLayer { alpha = foto() },
        onPortrait = {
            portrait = it
            if (it) vm.fondoDe(ch)?.let { u -> vm.imagenesMalas.add(u) }
        },
    )
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = letras() }.background(ladoAncho))
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = if (portrait) (alto - 28.dp) * (2f / 3f) + 32.dp else 18.dp, end = 18.dp, bottom = 18.dp)
                .width(if (portrait) openW * 0.5f else openW * 0.68f)
                .graphicsLayer { alpha = letras() },
            verticalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            LocalEtiquetas.current(ch)?.cinta?.let { EtiquetaBlanca(it) }
            val logo = extra?.logo
            if (!logo.isNullOrBlank()) {
                LogoOTitulo(ch, logo, Modifier.height((tituloTam * 2.3f).dp).fillMaxWidth(0.82f), tituloTam, Alignment.CenterStart)
            } else {
                T(ch.name, size = tituloTam.sp, display = true, maxLines = 2, lineHeight = (tituloTam * 1.04f).sp, letterSpacing = (-0.3).sp)
            }
            MetaLine(ch, det, extra?.imdb.orEmpty())
            val plot = vm.sinopsisDe(ch, det)
            if (plot.isNotEmpty() && !portrait) T(plot, size = 12.5.sp, color = Fc.Muted2, maxLines = 2, lineHeight = 17.5.sp)
        }
    }
}

/** Una portada vertical de la fila con su nombre (y lo de la fila) abajo. */
@Composable
private fun Angosta(ch: Channel, ancho: Dp, alto: Dp, corner: Dp, avance: Float, abajo: String?, nombreAlfa: () -> Float) {
    Column(Modifier.width(ancho)) {
        Box(Modifier.size(ancho, alto).clip(RoundedCornerShape(corner))) {
            PosterArt(ch, Modifier.fillMaxSize(), fontSize = ancho.value * 0.2f)
            if (avance > 0f) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(5.dp).background(Color(0xB30B0A24))) {
                    Box(Modifier.fillMaxWidth(avance).height(5.dp).background(Fc.Menta))
                }
            }
        }
        Column(Modifier.padding(top = 8.dp).graphicsLayer { alpha = nombreAlfa() }) {
            T(ch.name, size = 14.sp, weight = FontWeight.SemiBold, maxLines = 1, color = Fc.Muted2)
            if (abajo != null) T(abajo, size = 13.sp, color = Fc.Dim, maxLines = 1)
        }
    }
}

@Composable
private fun VerTodoAngosta(ancho: Dp, alto: Dp, total: Int) {
    Box(Modifier.size(ancho, alto).border(2.dp, Fc.Line3, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Ico(Icons.GRID, 26.dp, Fc.Num)
            T("Ver todo", size = 15.sp, weight = FontWeight.SemiBold)
            T("$total títulos", size = 13.sp, color = Fc.Muted)
        }
    }
}

private val ladoAncho = Brush.horizontalGradient(
    0f to Color(0xE6060516),
    0.5f to Color(0x8C060516),
    0.8f to Color(0x00060516),
)
