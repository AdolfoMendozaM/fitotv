package com.fitotv.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.fitotv.data.Channel
import com.fitotv.data.ContentKind
import com.fitotv.data.VodDetails
import com.fitotv.player.TrailerPreview
import com.fitotv.player.VodPreview
import com.fitotv.ui.AppViewModel
import com.fitotv.ui.components.FocusBox
import com.fitotv.ui.components.Gap
import com.fitotv.ui.components.Ico
import com.fitotv.ui.components.Icons
import com.fitotv.ui.components.LocalMotion
import com.fitotv.ui.components.initials
import com.fitotv.ui.theme.Fc
import com.fitotv.ui.theme.T
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Para que al bajar (o subir) a una fila el foco caiga en la primera portada, o en la última
 * donde estuviste en esa fila, y no en la que quedó debajo del cuadro de arriba.
 */
class RowFocus {
    var last = 0
    private val reqs = HashMap<Int, FocusRequester>()
    val shown = HashSet<Int>()
    fun of(i: Int): FocusRequester = reqs.getOrPut(i) { FocusRequester() }
    fun entry(): FocusRequester = if (last in shown) of(last) else if (0 in shown) of(0) else FocusRequester.Default
}

@Composable
fun rememberRowFocus(): RowFocus = remember { RowFocus() }

/**
 * Mueve la fila para que la portada elegida quede al inicio. La fila se mueve tomando como ancla
 * la portada nueva, cuadro por cuadro y al mismo ritmo con que se abre: así no importa que la
 * anterior se esté cerrando a su lado, y hacia adelante se ve igual de suave que hacia atrás.
 */
class RowPin(val state: androidx.compose.foundation.lazy.LazyListState, private val scope: kotlinx.coroutines.CoroutineScope, private val motion: Boolean) {
    private var job: kotlinx.coroutines.Job? = null

    /** La última portada elegida en la fila (por ella se entra al bajar o subir) y si la fila tiene el foco. */
    var ultima by androidx.compose.runtime.mutableIntStateOf(0)
        private set
    var activa by mutableStateOf(false)
        private set

    /** La portada [index] perdió el foco (si era la elegida, la fila ya no lo tiene). */
    fun solto(index: Int) {
        if (index == ultima) activa = false
    }

    fun focus(index: Int) {
        if (index < 0) return
        ultima = index
        activa = true
        job?.cancel()
        job = scope.launch {
            val from = state.layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }?.offset ?: 0
            if (from == 0 && state.firstVisibleItemIndex == index) return@launch
            if (!motion) {
                state.scrollToItem(index)
                return@launch
            }
            // (cada cuadro avanza a lo mucho 45 ms: si uno llega tarde porque la tele está armando lo de arriba, la
            // fila no se salta ese pedazo de un brinco; solo tarda un poquito más en llegar)
            var antes = androidx.compose.runtime.withFrameNanos { it }
            var ms = 0f
            while (true) {
                val t = androidx.compose.runtime.withFrameNanos { it }
                ms += ((t - antes) / 1_000_000f).coerceAtMost(45f)
                antes = t
                val f = (ms / ABRIR_MS).coerceIn(0f, 1f)
                val x = from * (1f - FastOutSlowInEasing.transform(f))
                state.scrollToItem(index, -kotlin.math.round(x).toInt())
                if (f >= 1f) break
            }
        }
    }
}

val LocalRowPin = androidx.compose.runtime.staticCompositionLocalOf<RowPin?> { null }

/**
 * Lo que tarda una portada en abrirse a lo ancho (y la fila en recorrerse con ella). Antes 420 ms: en el Fire TV Stick
 * cada cuadro de la animación tarda 50–80 ms y se sentía trabajada; Fito eligió 250 ms (8 dic 2026).
 */
const val ABRIR_MS = 250f

/** Fila con la portada elegida siempre al inicio (como Netflix); las portadas avisan con [LocalRowPin]. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PinnedRow(state: androidx.compose.foundation.lazy.LazyListState, content: @Composable () -> Unit) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val motion = LocalMotion.current
    val pin = remember(state, motion) { RowPin(state, scope, motion) }
    // La fila no se mueve sola al cambiar de portada: la mueve [RowPin].
    val still = remember {
        object : androidx.compose.foundation.gestures.BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
        }
    }
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides still,
        LocalRowPin provides pin,
    ) {
        content()
    }
}

/**
 * La columna de filas (Inicio, Películas, Series) recuerda en qué fila estabas: al regresar del menú lateral
 * con ▶ (o al pedirle el foco a la columna), vuelves a esa fila y a la portada donde ibas. Sin esto el foco
 * caía en la fila que quedaba enfrente del menú, a veces la de arriba.
 */
class ColumnaFocus {
    var ultima: Any? = null
    private val reqs = HashMap<Any, FocusRequester>()
    val vistas = HashSet<Any>()
    fun of(k: Any): FocusRequester = reqs.getOrPut(k) { FocusRequester() }
    fun entry(): FocusRequester = ultima?.takeIf { it in vistas }?.let { of(it) } ?: FocusRequester.Default
}

@Composable
fun rememberColumnaFocus(): ColumnaFocus = remember { ColumnaFocus() }

/** Va en la columna (el LazyColumn): al entrar desde el menú lateral, a la fila de antes. Desde arriba, como siempre. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun Modifier.columnaEntry(cf: ColumnaFocus): Modifier = this
    .focusProperties {
        enter = { dir ->
            if (dir == androidx.compose.ui.focus.FocusDirection.Right || dir == androidx.compose.ui.focus.FocusDirection.Enter) cf.entry()
            else FocusRequester.Default
        }
    }
    .focusGroup()

@Composable
private fun FilaDeColumna(cf: ColumnaFocus, key: Any, content: @Composable () -> Unit) {
    DisposableEffect(cf, key) {
        cf.vistas.add(key)
        // (para el medidor de fluidez: esta fila se acaba de armar)
        com.fitotv.ui.Medidor.filaNueva()
        onDispose { cf.vistas.remove(key) }
    }
    Box(Modifier.focusRequester(cf.of(key)).onFocusChanged { if (it.hasFocus) { cf.ultima = key; com.fitotv.ui.Medidor.cambioDeFila(key) } }) { content() }
}

/** Una fila de la columna que se recuerda (ver [ColumnaFocus]). */
fun androidx.compose.foundation.lazy.LazyListScope.fila(cf: ColumnaFocus, key: Any, content: @Composable androidx.compose.foundation.lazy.LazyItemScope.() -> Unit) =
    item(key = key) { FilaDeColumna(cf, key) { content(this@item) } }

/** Varias filas de la columna que se recuerdan (ver [ColumnaFocus]). */
fun <T : Any> androidx.compose.foundation.lazy.LazyListScope.filas(
    cf: ColumnaFocus, lista: List<T>, key: (T) -> Any,
    content: @Composable androidx.compose.foundation.lazy.LazyItemScope.(T) -> Unit,
) = items(lista.size, key = { key(lista[it]) }) { i -> FilaDeColumna(cf, key(lista[i])) { content(this@items, lista[i]) } }

/** Va en la fila (el LazyRow): al entrar, a la portada que dice [RowFocus]. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun Modifier.rowEntry(rf: RowFocus): Modifier = this
    .focusProperties { enter = { rf.entry() } }
    .focusGroup()

/** Va en cada portada de la fila. */
@Composable
fun rowItem(rf: RowFocus, i: Int): Modifier {
    DisposableEffect(rf, i) {
        rf.shown.add(i)
        onDispose { rf.shown.remove(i) }
    }
    return Modifier
        .focusRequester(rf.of(i))
        .onFocusChanged { if (it.hasFocus) rf.last = i }
}

private val sideShade = Brush.horizontalGradient(
    0f to Color(0xE6040912),
    0.5f to Color(0x8C040912),
    0.8f to Color(0x00040912),
)
private val bottomShade = Brush.verticalGradient(0.35f to Color(0x00040912), 1f to Color(0xD9040912))

/**
 * El fondo de la portada abierta y de "Sigue viendo": la foto horizontal tal cual; si lo que hay
 * es una portada vertical, esa misma portada a la izquierda sobre ella difuminada (así no se ve
 * recortada a la mitad). [onPortrait] avisa cuál de las dos quedó, para acomodar el texto.
 */
@Composable
fun WideArt(image: String, name: String, modifier: Modifier = Modifier, inset: Boolean = true, onPortrait: (Boolean) -> Unit = {}) {
    var portrait by remember(image) { mutableStateOf(false) }
    Box(modifier.background(Fc.tileFor(name))) {
        if (image.isBlank()) {
            T(initials(name), size = 34.sp, display = true, color = Color.White.copy(alpha = 0.9f), modifier = Modifier.align(Alignment.Center))
            return@Box
        }
        AsyncImage(
            model = image,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .then(if (portrait) Modifier.blur(28.dp) else Modifier),
            onSuccess = { s ->
                val d = s.result.drawable
                val p = d.intrinsicHeight > d.intrinsicWidth
                portrait = p
                onPortrait(p)
            },
        )
        if (portrait) {
            Box(Modifier.fillMaxSize().background(Color(0x99040912)))
            if (inset) {
                AsyncImage(
                    model = image,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .padding(14.dp)
                        .fillMaxHeight()
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(11.dp)),
                )
            }
        }
    }
}

fun durationText(min: Int): String = when {
    min <= 0 -> ""
    min < 60 -> "$min min"
    else -> "${min / 60} h ${"%02d".format(min % 60)} min"
}

/** ★ 7.4 · 2026 | 1 h 52 min | Comedia (solo lo que haya). */
@Composable
internal fun MetaLine(ch: Channel, d: VodDetails?, rt: String = "") {
    val parts = ArrayList<String>()
    if (d != null) {
        if (d.year.isNotEmpty()) parts.add(d.year)
        if (ch.isShow && d.seasons > 0) parts.add(if (d.seasons == 1) "1 temporada" else "${d.seasons} temporadas")
        else durationText(d.durationMin).takeIf { it.isNotEmpty() }?.let { parts.add(it) }
        if (d.genre.isNotEmpty()) parts.add(d.genre)
    }
    if (parts.isEmpty() && d?.rating.isNullOrEmpty() && rt.isEmpty()) {
        // La lista no trae más datos (M3U): qué es y de qué categoría.
        T(listOf(if (ch.kind == ContentKind.MOVIE) "Película" else "Serie", ch.group).filter { it.isNotBlank() }.joinToString(" · "), size = 13.sp, color = Color(0xFFEAF0FA))
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        // La de IMDb si el portal la trae; si no, la del proveedor.
        if (rt.isNotEmpty()) ImdbNota(rt, 13f)
        else if (!d?.rating.isNullOrEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Ico(Icons.STAR, 13.dp, Fc.Ambar, fill = true)
                T(d!!.rating, size = 13.sp, weight = FontWeight.Bold, color = Fc.Ambar)
            }
        }
        parts.forEachIndexed { i, p ->
            if (i > 0) T("|", size = 13.sp, color = Color(0xFF8592B8))
            T(p, size = 13.sp, color = Color(0xFFEAF0FA))
        }
    }
}

/** La calificación de IMDb: su etiqueta amarilla y la nota («8.7»). */
@Composable
fun ImdbNota(nota: String, texto: Float) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(4.dp))
                .background(Color(0xFFF5C518))
                .padding(horizontal = 5.dp, vertical = 1.dp)
        ) { T("IMDb", size = (texto * 0.82f).sp, weight = FontWeight.ExtraBold, color = Color(0xFF000000)) }
        T(nota, size = texto.sp, weight = FontWeight.Bold, color = Color(0xFFEAF0FA))
    }
}

/** Rotten Tomatoes: un tomate y el porcentaje de la crítica («97%»). */
@Composable
fun Tomate(rt: String, tam: Dp, texto: Float) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        androidx.compose.foundation.Canvas(Modifier.size(tam)) {
            val r = size.minDimension / 2f
            drawCircle(Color(0xFFFA320A), r * 0.86f, androidx.compose.ui.geometry.Offset(r, r * 1.1f))
            drawOval(Color(0xFF00912D), topLeft = androidx.compose.ui.geometry.Offset(r * 0.55f, 0f), size = androidx.compose.ui.geometry.Size(r * 0.9f, r * 0.5f))
        }
        T(rt, size = texto.sp, weight = FontWeight.Bold, color = Color(0xFFEAF0FA))
    }
}

/** Desde dónde empieza la vista previa: donde te quedaste o un poco adelante del inicio. */
/**
 * Cuando no hay tráiler: un fragmento ya avanzado (como un adelanto), a un tercio de la película
 * más o menos (lejos del inicio y sin llegar al final). En series, del primer episodio.
 */
internal fun highlightStart(d: VodDetails?, show: Boolean): Long = when {
    d != null && d.durationMin > 0 && !show -> (d.durationMin * 60_000L * 30 / 100).coerceIn(120_000L, 40 * 60_000L)
    show -> 6 * 60_000L
    else -> 12 * 60_000L
}

/**
 * Portada vertical que, al pasarle encima, se abre a lo ancho (como Netflix): la foto horizontal
 * con calificación, año, duración, género y de qué trata; a los 2 segundos empieza la vista
 * previa sin sonido. Las demás portadas de la fila se recorren. Abajo, el nombre y [caption].
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun OpeningPoster(
    vm: AppViewModel,
    ch: Channel,
    width: Dp,
    height: Dp,
    progress: Float,
    fr: FocusRequester?,
    caption: String?,
    onClick: () -> Unit,
    resumeMs: Long = 0L,
    corner: Dp = 16.dp,
    titleSize: Float = 25f,
    nameGap: Dp = 18.dp,
    modifier: Modifier = Modifier,
    /** Las portadas que siguen en la fila: sus datos se piden antes de llegar a ellas. */
    next: List<Channel> = emptyList(),
    /** Las primeras de la fila piden sus datos en cuanto se ven. */
    early: Boolean = false,
    /** Su lugar en la fila (para que la fila la deje al inicio al elegirla). */
    pin: Int = -1,
) {
    val rowPin = LocalRowPin.current
    val motion = LocalMotion.current
    var focused by remember { mutableStateOf(false) }
    // La portada abierta (foto, logo y datos) se arma antes de llegar a ella, con la tele quieta: la de
    // entrada de cada fila y, en la fila donde estás, las de junto. Así al moverte solo corre la animación
    // (armarla en ese momento era lo que la trababa). Ya armada se queda armada mientras se vea la fila.
    val preparadaEstado = remember { mutableStateOf(false) }
    // (con la prueba del Medidor «Portadas sin abrirse», ni se abren ni se preparan)
    val sinAbrir = com.fitotv.ui.Medidor.portadasSinAbrir
    if (rowPin != null && pin >= 0 && !preparadaEstado.value && !sinAbrir) PrepararPortada(rowPin, pin, preparadaEstado)
    val preparada by preparadaEstado
    // Lo que se anima al abrirse (el ancho, las transparencias) se lee al medir y al dibujar, no al
    // armar la portada: así no se vuelve a armar completa en cada cuadro y moverse va más fluido.
    val openState = animateFloatAsState(
        if (focused && !sinAbrir) 1f else 0f,
        tween(if (motion) ABRIR_MS.toInt() else 0, easing = FastOutSlowInEasing),
        label = "abrir",
    )
    val abierta by remember { derivedStateOf { openState.value > 0f } }
    val openW = height * (16f / 9f)
    val openWPx = with(androidx.compose.ui.platform.LocalDensity.current) { openW.roundToPx() }
    val ancho: () -> Dp = { lerp(width, openW, openState.value) }
    // Cada portada solo se vuelve a armar cuando cambian SUS datos (no cada vez que llega algo de otra).
    val det by remember(ch.id) { derivedStateOf { vm.vodDetails[ch.id] } }
    var playing by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(false) }
    // Cuántos tráilers no se pudieron ver (YouTube no deja ver algunos fuera de su página): se pasa al siguiente.
    var trailerFallas by remember { mutableStateOf(0) }
    var portrait by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) {
        // Los datos de las primeras portadas pedidos de una vez.
        delay(1_200)
        if (early) vm.wantDetails(ch)
        // Foto horizontal, descripción, calificación y tráiler del portal: se piden para todas las portadas
        // que aparecen (no solo al pasarles encima), así ya están cuando llegas a ellas.
        if (!ch.isEpisodio()) vm.quiereExtras(ch)
    }
    LaunchedEffect(focused) {
        // (para el medidor de fluidez: esta portada se está abriendo o cerrando, 250 ms)
        if (motion) com.fitotv.ui.Medidor.portadaSeMueve()
        if (!focused) {
            playing = false
            shown = false
            return@LaunchedEffect
        }
        vm.wantDetails(ch)
        if (!ch.isEpisodio()) vm.quiereExtras(ch, urgente = true)
        // Si solo vas pasando, no se carga nada (ni tráiler ni fragmento: es lo que más pesa en la tele);
        // si te detienes 2 s, arranca. Antes era a los 0.7 s: con solo leer una portada ya arrancaba el video, y en el
        // Fire TV Stick eso trababa de medio a dos segundos y medio al seguir moviéndote (Medidor, 8 dic 2026).
        // YouTube (un navegador escondido) se carga hasta la primera vez que te detienes en una portada.
        delay(2_000)
        // (pruebas del Medidor: sin vistas previas, o con las portadas sin abrirse)
        if (com.fitotv.ui.Medidor.sinVistasPrevias || com.fitotv.ui.Medidor.portadasSinAbrir) return@LaunchedEffect
        com.fitotv.player.TrailerHost.warm(context)
        playing = true
        next.forEach { vm.wantDetails(it) }
    }
    val photoOut by animateFloatAsState(if (shown) 0f else 1f, tween(if (motion) 600 else 0), label = "foto")
    // Con el video ya viéndose, las letras se van: solo queda el tráiler o el fragmento.
    val letters by animateFloatAsState(if (shown) 0f else 1f, tween(if (motion) 400 else 0), label = "letras")
    // El del proveedor; si no trae, el de YouTube que encontró el portal en TMDB (no usa la cuenta del proveedor).
    // De preferencia en español: el del portal si es en español; si no, el del proveedor o el del portal.
    val extraEstado by remember(ch.id) { derivedStateOf { vm.extras[ch.id] } }
    val extra = extraEstado
    val trailers = remember(extra, det?.trailer) {
        listOfNotNull(
            extra?.trailer?.takeIf { it.isNotEmpty() && extra.trailerEs },
            det?.trailer?.takeIf { it.isNotEmpty() },
            extra?.trailer?.takeIf { it.isNotEmpty() },
        ).plus(extra?.trailers.orEmpty()).distinct()
    }
    val trailer = trailers.getOrNull(trailerFallas).orEmpty()
    val useTrailer = playing && trailer.isNotEmpty()
    // Con el tráiler ya viéndose, el cuadro se vuelve transparente para dejarlo ver.
    val see = useTrailer && shown
    Column(Modifier.anchoAnimado(ancho)) {
      Box(Modifier.anchoAnimado(ancho).height(height)) {
        // El tráiler (YouTube, con sonido) va debajo del cuadro y sin recortes: el visor de
        // páginas de Android no se dibuja dentro de un cuadro con esquinas redondas, así que las
        // esquinas las redondea la misma página.
        if (useTrailer) {
            TrailerPreview(trailer, Modifier.matchParentSize(), cornerDp = corner.value.toInt(), onShown = { shown = it }, onFail = { code ->
                // Si YouTube no lo deja ver fuera de su página, el siguiente; si no arrancó a tiempo (un anuncio
                // o la red lenta), ya no se intenta otro en esta portada.
                trailerFallas = if (code == "tardó") trailers.size else trailerFallas + 1
            })
        }
        FocusBox(
            onClick = onClick,
            focusRequester = fr,
            onFocusChange = {
                focused = it
                if (it) rowPin?.focus(pin) else rowPin?.solto(pin)
            },
            modifier = modifier.anchoAnimado(ancho).height(height),
            radius = corner,
            shape = RoundedCornerShape(corner),
            bg = if (see) Color.Transparent else Fc.S2,
            focusedBg = if (see) Color.Transparent else Fc.S3,
        ) {
            if (abierta || preparada) {
                Box(Modifier.fillMaxSize().graphicsLayer { val o = openState.value; alpha = 1f - (1f - o) * (1f - o) }) {
                    val url = det?.previewUrl.orEmpty()
                    // Con una cuenta con límite de pantallas el fragmento no se abre solo (los tráilers sí: son de YouTube).
                    if (playing && !useTrailer && url.isNotEmpty() && !com.fitotv.player.Conexiones.limitada(url)) {
                        // Sin tráiler: un fragmento avanzado de la película, con sonido. Mientras
                        // suena, el cuadro grande de Inicio se pausa (es otra pantalla de la cuenta).
                        DisposableEffect(Unit) {
                            vm.providerPreview = true
                            onDispose { vm.providerPreview = false }
                        }
                        VodPreview(url, ch.name, highlightStart(det, ch.isShow), Modifier.fillMaxSize(), muted = false) { shown = it }
                    }
                    WideArt(
                        vm.fondoAncho(ch, anchoPx = openWPx),
                        ch.name,
                        Modifier.fillMaxSize().graphicsLayer { alpha = photoOut },
                        onPortrait = {
                            portrait = it
                            // La «horizontal» del proveedor salió vertical: se usa la de TMDB en cuanto llegue.
                            if (it) vm.fondoDe(ch)?.let { u -> vm.imagenesMalas.add(u) }
                        },
                    )
                    Box(Modifier.fillMaxSize().graphicsLayer { alpha = letters }.background(sideShade))
                    val inset = portrait && !shown
                    Column(
                        Modifier
                            .align(Alignment.BottomStart)
                            .padding(start = if (inset) (height - 28.dp) * (2f / 3f) + 32.dp else 18.dp, end = 18.dp, bottom = 18.dp)
                            .width(if (inset) openW * 0.5f else openW * 0.68f)
                            .graphicsLayer {
                                val textIn = ((openState.value - 0.6f) / 0.4f).coerceIn(0f, 1f)
                                alpha = textIn * letters
                                translationY = (1f - textIn) * 10.dp.toPx()
                            },
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        LocalEtiquetas.current(ch)?.cinta?.let { EtiquetaBlanca(it) }
                        // El logo del título (de TMDB) en lugar del nombre escrito, si lo hay.
                        if (!extra?.logo.isNullOrBlank()) {
                            LogoOTitulo(ch, extra?.logo, Modifier.height((titleSize * 2.3f).dp).fillMaxWidth(0.82f), titleSize, Alignment.CenterStart)
                        } else {
                            T(ch.name, size = titleSize.sp, display = true, maxLines = 2, lineHeight = (titleSize * 1.04f).sp, letterSpacing = (-0.3).sp)
                        }
                        MetaLine(ch, det, extra?.imdb.orEmpty())
                        val plot = vm.sinopsisDe(ch, det)
                        if (plot.isNotEmpty() && !inset) T(plot, size = 12.5.sp, color = Fc.Muted2, maxLines = 2, lineHeight = 17.5.sp)
                    }
                }
            }
            // La portada vertical se desvanece mientras se abre (se queda armada: al cerrarse no se vuelve a armar).
            PosterArt(ch, Modifier.size(width, height).graphicsLayer { alpha = 1f - openState.value }, fontSize = 30f)
            if (progress > 0f) {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(5.dp)
                        .background(Color(0xB3070F1F))
                ) {
                    Box(Modifier.fillMaxWidth(progress).height(5.dp).background(Fc.Menta))
                }
            }
        }
      }
        Gap(h = nameGap)
        T(ch.name, size = 14.sp, weight = FontWeight.SemiBold, color = if (focused) Fc.Text else Fc.Muted2)
        if (caption != null) {
            Gap(h = 3.dp)
            T(caption, size = 13.sp, color = if (focused) Fc.Muted2 else Fc.Dim)
        }
    }
}

/**
 * Decide cuándo armar de antemano la portada [pin] de la fila: la de entrada a los 0.7 s, la de la
 * derecha a los 0.45 s y la de la izquierda al segundo (con la tele quieta). Va aparte para que, al
 * moverte, solo se revise esto y no se vuelva a armar la portada completa.
 */
@Composable
private fun PrepararPortada(rowPin: RowPin, pin: Int, preparada: androidx.compose.runtime.MutableState<Boolean>) {
    val turno by remember(rowPin, pin) {
        derivedStateOf {
            when {
                pin == rowPin.ultima -> 700L
                rowPin.activa && pin == rowPin.ultima + 1 -> 450L
                rowPin.activa && pin == rowPin.ultima - 1 -> 1_000L
                else -> 0L
            }
        }
    }
    LaunchedEffect(turno) {
        if (turno > 0) {
            delay(turno)
            preparada.value = true
        }
    }
}

/** Un ancho que cambia con una animación: se lee al medir, sin volver a armar lo que hay adentro. */
private fun Modifier.anchoAnimado(ancho: () -> Dp): Modifier = layout { medible, limites ->
    val w = ancho().roundToPx().coerceAtLeast(0)
    val p = medible.measure(limites.copy(minWidth = w, maxWidth = w))
    layout(p.width, p.height) { p.place(0, 0) }
}

/** El nombre de la serie de un episodio. */
fun showNameOf(vm: AppViewModel, ep: Channel): String = when {
    ep.seriesId.startsWith("m:") -> ep.seriesId.removePrefix("m:")
    ep.group.isNotBlank() -> vm.lib.shows.items.firstOrNull { it.seriesId == ep.seriesId }?.name ?: ep.group
    else -> ep.name
}

/**
 * "Sigue viendo" a lo ancho (como Netflix): la foto horizontal con el nombre encima y la barrita
 * de avance; abajo cuánto falta (en series, el capítulo: "T2 E5 · Quedan 18 min").
 */
@Composable
fun ContinueCard(
    vm: AppViewModel,
    ch: Channel,
    progress: Float,
    left: String,
    width: Dp,
    fr: FocusRequester?,
    modifier: Modifier = Modifier,
    pin: Int = -1,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val rowPin = LocalRowPin.current
    val episode = ch.kind == ContentKind.SERIES && !ch.isShow
    val title = if (episode) showNameOf(vm, ch) else ch.name
    val caption = if (episode && ch.season > 0 && ch.episode > 0) "T${ch.season} E${ch.episode} · $left" else left
    if (!episode) LaunchedEffect(ch.id) { vm.wantDetails(ch) }
    // Como en Disney+: la foto sin letras con el logo del título (de la serie, si es un episodio).
    val serie = if (episode) remember(ch.seriesId, vm.lib) { vm.lib.shows.items.firstOrNull { it.isShow && it.seriesId == ch.seriesId } } else null
    val ref = serie ?: ch
    LaunchedEffect(ref.id) { if (!ref.isEpisodio()) vm.quiereExtras(ref) }
    val logo by remember(ref.id) { derivedStateOf { vm.extras[ref.id]?.logo?.takeIf { it.isNotBlank() } } }
    val anchoPx = with(androidx.compose.ui.platform.LocalDensity.current) { width.roundToPx() }
    val foto by remember(ref.id, ch.id, anchoPx) { derivedStateOf { if (logo != null) vm.fondoAncho(ref, anchoPx = anchoPx) else vm.fondoAncho(ch, anchoPx = anchoPx) } }
    val det by remember(ch.id) { derivedStateOf { vm.vodDetails[ch.id] } }
    val h = width * (9f / 16f)
    var focused by remember { mutableStateOf(false) }
    Column(Modifier.width(width)) {
        FocusBox(
            onClick = onClick,
            focusRequester = fr,
            onFocusChange = {
                focused = it
                if (it) rowPin?.focus(pin) else rowPin?.solto(pin)
            },
            onLongClick = onLongClick,
            modifier = modifier.size(width, h),
            radius = 14.dp,
            shape = RoundedCornerShape(14.dp),
            zoom = 1.04f,
        ) {
            var portrait by remember { mutableStateOf(false) }
            WideArt(foto, title, Modifier.fillMaxSize(), inset = true, onPortrait = { portrait = it })
            Box(Modifier.fillMaxSize().background(bottomShade))
            if (logo != null && !portrait) {
                Box(Modifier.fillMaxSize().background(sideShade))
                LogoOTitulo(
                    ref, logo,
                    Modifier.align(Alignment.CenterStart).padding(start = 16.dp, top = 4.dp).fillMaxWidth(0.5f).fillMaxHeight(0.42f),
                    19f, Alignment.CenterStart,
                )
            } else T(
                title,
                size = if (width >= 280.dp) 21.sp else 19.sp,
                display = true,
                maxLines = 2,
                lineHeight = 22.sp,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = if (portrait) (h - 28.dp) * (2f / 3f) + 28.dp else 16.dp, end = 16.dp, bottom = 18.dp),
            )
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(5.dp)
                    .background(Color(0xBF070F1F))
            ) {
                Box(Modifier.fillMaxWidth(progress.coerceIn(0.02f, 1f)).height(5.dp).background(Fc.Menta))
            }
        }
        Gap(h = 12.dp)
        T(caption, size = 13.sp, color = if (focused) Fc.Text else Fc.Muted)
    }
}

/** Un episodio suelto (no la película o la serie completa): esos no se buscan en TMDB. */
fun Channel.isEpisodio(): Boolean = kind == ContentKind.SERIES && !isShow
