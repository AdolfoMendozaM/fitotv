package com.fitotv.ui.screens

import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.fitotv.data.Channel
import com.fitotv.data.ContentKind
import com.fitotv.sound.Sfx
import com.fitotv.ui.AppViewModel
import com.fitotv.ui.components.FocusBox
import com.fitotv.ui.components.LocalMotion
import com.fitotv.ui.components.LocalSounds
import com.fitotv.ui.theme.Fc
import com.fitotv.ui.theme.T
import kotlinx.coroutines.delay

/**
 * Alto de Novedades: 3.5 a 1 sobre los 1056 de ancho. Las fotos (16:9) no se recortan: van completas a
 * la derecha y la misma foto, difuminada, llena el fondo (opción 1 del lienzo).
 */
val ALTO_NOVEDADES = 300.dp

/** Lo que va en el carrusel: una película o serie nueva, o un evento. */
sealed interface Novedad {
    val clave: String
    data class Titulo(val ch: Channel) : Novedad { override val clave get() = ch.id }
    data class DeEvento(val e: com.fitotv.data.Evento) : Novedad { override val clave get() = "e:" + e.clave }
}

/** «En vivo», «Hoy 7:00 p.m.», «Mañana 1:00 p.m.» o «Sáb 1:00 p.m.». */
fun cuandoEvento(e: com.fitotv.data.Evento, ahora: Long): String {
    if (e.enVivo(ahora)) return "En vivo"
    val dias = ((startOfDay(e.inicio) - startOfDay(ahora)) / 86_400_000L).toInt()
    val dia = when (dias) {
        0 -> "Hoy"
        1 -> "Mañana"
        else -> java.text.SimpleDateFormat("EEE", java.util.Locale("es", "MX")).format(java.util.Date(e.inicio)).replace(".", "").replaceFirstChar { it.uppercase() }
    }
    return "$dia ${hhmm(e.inicio)}"
}

/**
 * Novedades: lo más nuevo en grande, con su imagen horizontal. Pasa sola cada 8 segundos;
 * con ◀ ▶ se recorre (◀ en la primera regresa al menú) y con OK se abre.
 */
@Composable
fun NovedadesHero(
    vm: AppViewModel,
    items: List<Novedad>,
    fr: FocusRequester?,
    ahora: Long,
    onOpen: (Channel) -> Unit,
    onEvento: (com.fitotv.data.Evento) -> Unit,
    /** Al regresar de una película o serie que abriste desde aquí: el foco vuelve a Novedades, en esa misma. */
    regreso: FocusRequester? = null,
    regresoClave: String? = null,
) {
    val menu = com.fitotv.ui.components.LocalMenu.current
    if (items.isEmpty()) return
    var idx by remember { mutableIntStateOf(items.indexOfFirst { it.clave == regresoClave }.coerceAtLeast(0)) }
    var toque by remember { mutableIntStateOf(0) }
    val motion = LocalMotion.current
    val sounds = LocalSounds.current
    if (idx >= items.size) idx = 0
    // Pasa sola; si la mueves tú, el reloj vuelve a empezar.
    LaunchedEffect(items.size, toque) {
        while (items.size > 1) {
            delay(8_000)
            idx = (idx + 1) % items.size
        }
    }
    val actual = items[idx]
    val siguiente = items[(idx + 1) % items.size]
    // Los datos del proveedor (año, género, duración) de la que se ve y de la que sigue, antes de que aparezca.
    LaunchedEffect(actual.clave, siguiente.clave) {
        listOf(actual, siguiente).forEach { n -> (n as? Novedad.Titulo)?.ch?.let { vm.wantDetails(it); vm.quiereExtras(it) } }
    }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth().height(ALTO_NOVEDADES), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            FocusBox(
                onClick = { when (actual) { is Novedad.Titulo -> onOpen(actual.ch); is Novedad.DeEvento -> onEvento(actual.e) } },
                focusRequester = fr,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    // El contorno del cuadro siempre marcado, también sin el foco (si no, se funde con el fondo).
                    .border(2.dp, Color(0x80C9C3FF), RoundedCornerShape(22.dp))
                    .then(if (regreso != null) Modifier.focusRequester(regreso) else Modifier)
                    .onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (e.key) {
                            Key.DirectionRight -> if (items.size > 1) { idx = (idx + 1) % items.size; toque++; sounds?.play(Sfx.TICK); true } else false
                            Key.DirectionLeft -> if (idx > 0) { idx -= 1; toque++; sounds?.play(Sfx.TICK); true }
                                // En la primera, ◀ abre el menú (y no se va a la fila de abajo).
                                else menu?.let { runCatching { it.requestFocus() }; true } ?: false
                            else -> false
                        }
                    },
                shape = RoundedCornerShape(22.dp),
                radius = 22.dp,
                bg = Fc.S1,
                focusedBg = Fc.S1,
            ) {
                AnimatedContent(
                    targetState = actual,
                    transitionSpec = { fadeIn(tween(if (motion) 450 else 0)).togetherWith(fadeOut(tween(if (motion) 300 else 0))) },
                    contentKey = { it.clave },
                    label = "novedad",
                ) { n ->
                    when (n) {
                        is Novedad.Titulo -> Diapositiva(vm, n.ch)
                        is Novedad.DeEvento -> DiapositivaEvento(n.e, ahora)
                    }
                }
            }
            // Asomándose a la derecha: la que sigue.
            Box(
                Modifier
                    .width(44.dp)
                    .fillMaxHeight()
                    .padding(vertical = 18.dp)
                    .clip(RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp))
                    .background(Fc.S2)
            ) {
                AsyncImage(
                    model = (siguiente as? Novedad.Titulo)?.let { vm.fondoDe(it.ch)?.let { u -> vm.tamTmdb(u, 300) } } ?: (siguiente as? Novedad.DeEvento)?.e?.let { it.imagenNovedades.ifBlank { it.imagenFila } },
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                    modifier = Modifier.fillMaxSize().background(Fc.S2),
                    alpha = 0.75f,
                )
            }
        }
        if (items.size > 1) {
            Row(Modifier.fillMaxWidth().padding(end = 60.dp), horizontalArrangement = Arrangement.Center) {
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                    items.indices.forEach { i ->
                        Box(
                            Modifier
                                .size(if (i == idx) 18.dp else 7.dp, 7.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (i == idx) Color.White else Color(0xFF4A4490))
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Diapositiva(vm: AppViewModel, ch: Channel) {
    val det = vm.vodDetails[ch.id]
    // De preferencia la foto de TMDB (grande y nítida); si no hay (o salió vertical o no carga), la del proveedor.
    val fondo = vm.fondosTmdb[ch.id]?.takeIf { it.isNotBlank() && it !in vm.imagenesMalas } ?: vm.fondoDe(ch)
    // La foto de enfrente mide lo alto de Novedades × 16/9: si en esta tele son más de 1280 puntos, la original de TMDB
    // (la de 1280 se veía borrosa estirada); si no, la de 1280. Antes se decidía por el ancho de la pantalla y en el Fire
    // TV Stick (foto de unos 800 puntos) se bajaba la original, de varios MB: trababa Novedades más de un segundo.
    val anchoPx = with(androidx.compose.ui.platform.LocalDensity.current) { (ALTO_NOVEDADES * (16f / 9f)).toPx() }
    val context = androidx.compose.ui.platform.LocalContext.current
    Box(Modifier.fillMaxSize().background(Fc.S2)) {
        // El diseño de antes (Fito, 5 dic 2026: «como estaba pero con imágenes de alta calidad»): atrás la misma foto
        // difuminada y oscurecida, y enfrente la foto completa (sin recortar) a la derecha. El difuminado ya es de verdad
        // (antes era la foto en 48×27 estirada y se veía de cuadritos) y la de enfrente es la grande de TMDB.
        if (fondo != null) {
            AsyncImage(
                model = remember(fondo) {
                    coil.request.ImageRequest.Builder(context).data(vm.tamTmdb(fondo, 300)).size(192, 108)
                        .transformations(Difuminar).build()
                },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                filterQuality = androidx.compose.ui.graphics.FilterQuality.High,
                modifier = Modifier.fillMaxSize(),
            )
            Box(Modifier.fillMaxSize().background(Color(0x8C0B0A24)))
        }
        AsyncImage(
            model = fondo?.let { if (anchoPx > 1280f) it else vm.tamTmdb(it) },
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .aspectRatio(16f / 9f)
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                .drawWithContent {
                    drawContent()
                    drawRect(Brush.horizontalGradient(0f to Color.Transparent, 0.3f to Color.Black), blendMode = BlendMode.DstIn)
                },
            onSuccess = { r ->
                // Si la «horizontal» resultó vertical, esa foto no sirve para Novedades.
                val d = r.result.drawable
                if (d.intrinsicHeight > d.intrinsicWidth && fondo != null) vm.imagenesMalas.add(fondo)
            },
            // Si la imagen no carga, tampoco: Novedades solo lleva títulos con su foto horizontal.
            onError = { if (fondo != null) vm.imagenesMalas.add(fondo) },
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.horizontalGradient(0f to Color(0xF00B0A24), 0.38f to Color(0x990B0A24), 0.62f to Color.Transparent))
        )
        Column(
            Modifier
                .padding(start = 40.dp, end = 40.dp)
                .width(520.dp)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
        ) {
            val etiqueta = vm.etiquetaDe(ch)?.cinta ?: "Recién agregada"
            Box(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Fc.Text)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) { T(etiqueta, size = 13.sp, weight = FontWeight.Bold, color = Fc.Noche) }
            val logo = vm.extras[ch.id]?.logo
            if (!logo.isNullOrBlank()) {
                com.fitotv.ui.screens.LogoOTitulo(ch, logo, Modifier.height(104.dp).fillMaxWidth(0.92f), 46f, Alignment.CenterStart, blancoSiOscuro = true)
            } else {
                T(ch.name, size = 46.sp, display = true, maxLines = 2, lineHeight = 48.sp, letterSpacing = (-0.5).sp)
            }
            // Igual en películas que en series (Fito, 5 dic 2026): calificación, tipo, año y género. Lo del proveedor;
            // mientras no llega (o si no lo trae), el año y el género de TMDB o de la lista: nunca queda solo «Película».
            val ex = vm.extras[ch.id]
            val meta = listOfNotNull(
                if (ch.kind == ContentKind.SERIES) "Serie" else "Película",
                det?.year?.takeIf { it.isNotBlank() }
                    ?: ex?.estreno?.take(4)?.takeIf { Regex("(19|20)\\d\\d").matches(it) }
                    ?: ch.anio.takeIf { Regex("(19|20)\\d\\d").matches(it) },
                (det?.genre?.takeIf { it.isNotBlank() } ?: ex?.generos)?.split(",", "/", "|")?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                vm.extras[ch.id]?.imdb?.takeIf { it.isNotEmpty() }?.let { ImdbNota(it, 16f) }
                T(meta, size = 16.sp, color = Fc.Muted2)
            }
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(7.dp))
                        .background(Fc.Text)
                        .padding(horizontal = 7.dp, vertical = 3.dp)
                ) { T("OK", size = 11.sp, weight = FontWeight.Bold, color = Fc.Noche) }
                T("para verla · ◀ ▶ más novedades", size = 14.sp, color = Fc.Muted)
            }
        }
    }
    Spacer(Modifier.size(0.dp))
}

/** Un evento en grande: su imagen (o un fondo con el logo del canal), cuándo es y en qué canal. */
@Composable
private fun DiapositivaEvento(e: com.fitotv.data.Evento, ahora: Long) {
    val vivo = e.enVivo(ahora)
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Fc.tileFor(e.titulo), Color(0xFF2A1F70), Fc.Noche)))) {
        if (e.imagenNovedades.isNotBlank()) {
            // Su imagen alargada (3200 × 900): llena todo el espacio.
            AsyncImage(model = e.imagenNovedades, contentDescription = null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize())
        } else if (e.imagenFila.isNotBlank()) {
            // Sin imagen alargada: la 16:9 completa a la derecha, sin recortarla, difuminada hacia el texto.
            AsyncImage(
                model = e.imagenFila,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .aspectRatio(16f / 9f)
                    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                    .drawWithContent {
                        drawContent()
                        drawRect(Brush.horizontalGradient(0f to Color.Transparent, 0.38f to Color.Black), blendMode = BlendMode.DstIn)
                    },
            )
        } else {
            Box(Modifier.align(Alignment.CenterEnd).padding(end = 70.dp)) {
                com.fitotv.ui.components.ChannelLogo(e.canal.name, e.canal.logo, width = 300.dp, height = 170.dp, corner = 24.dp, fontSize = 44f)
            }
        }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xF00B0A24), 0.38f to Color(0x990B0A24), 0.62f to Color.Transparent)))
        Column(
            Modifier.padding(start = 40.dp, end = 40.dp).width(560.dp).fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically),
        ) {
            Row(
                Modifier.clip(RoundedCornerShape(8.dp)).background(if (vivo) Color(0xFFFF3D5A) else Fc.Text).padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (vivo) Box(Modifier.size(7.dp).clip(RoundedCornerShape(4.dp)).background(Color.White))
                T(cuandoEvento(e, ahora), size = 13.sp, weight = FontWeight.Bold, color = if (vivo) Color.White else Fc.Noche)
            }
            T(e.titulo, size = 46.sp, display = true, maxLines = 2, lineHeight = 48.sp, letterSpacing = (-0.5).sp)
            T("${e.canal.name} · ${hhmm(e.inicio)} a ${hhmm(e.fin)}", size = 16.sp, color = Fc.Muted2)
            Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.clip(RoundedCornerShape(7.dp)).background(Fc.Text).padding(horizontal = 7.dp, vertical = 3.dp)) { T("OK", size = 11.sp, weight = FontWeight.Bold, color = Fc.Noche) }
                T(if (vivo) "para ir al canal · ◀ ▶ más novedades" else "para que te avise · ◀ ▶ más novedades", size = 14.sp, color = Fc.Muted)
            }
        }
    }
}

/** La fila «En vivo y más tarde»: todos los eventos, con su hora y su canal. */
@Composable
fun TarjetaEvento(e: com.fitotv.data.Evento, ahora: Long, avisando: Boolean, focusRequester: FocusRequester?, modifier: Modifier, onClick: () -> Unit) {
    val vivo = e.enVivo(ahora)
    Column(modifier.width(300.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        // Tarjeta 16:9, igual que la imagen de la casilla ①: entra completa.
        FocusBox(
            onClick = onClick,
            focusRequester = focusRequester,
            modifier = Modifier.size(300.dp, 169.dp),
            shape = RoundedCornerShape(16.dp),
            radius = 16.dp,
            bg = Fc.S2,
            focusedBg = Fc.S2,
            zoom = 1.04f,
        ) {
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Fc.tileFor(e.titulo), Color(0xFF14123A))))) {
                if (e.imagenFila.isNotBlank()) AsyncImage(model = e.imagenFila, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                else Box(Modifier.align(Alignment.Center)) { com.fitotv.ui.components.ChannelLogo(e.canal.name, e.canal.logo, width = 120.dp, height = 68.dp, corner = 14.dp, fontSize = 18f) }
                Row(
                    Modifier.padding(12.dp).height(26.dp).clip(RoundedCornerShape(13.dp)).background(if (vivo) Color(0xFFFF3D5A) else Color(0xD90B0A24)).padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (vivo) Box(Modifier.size(7.dp).clip(RoundedCornerShape(4.dp)).background(Color.White))
                    T(cuandoEvento(e, ahora).uppercase(), size = 12.sp, weight = FontWeight.Bold)
                    if (avisando) T("· TE AVISO", size = 12.sp, weight = FontWeight.Bold, color = Fc.Menta)
                }
                if (vivo && e.fin > e.inicio) {
                    val f = ((ahora - e.inicio).toFloat() / (e.fin - e.inicio)).coerceIn(0f, 1f)
                    Box(Modifier.align(Alignment.BottomStart).padding(12.dp).fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x4DFFFFFF))) {
                        Box(Modifier.fillMaxWidth(f).height(4.dp).background(Color(0xFFFF3D5A)))
                    }
                }
            }
        }
        T(e.titulo, size = 16.sp, weight = FontWeight.Bold)
        val detalle = if (vivo) "termina ${hhmm(e.fin)}" else {
            val m = (e.inicio - ahora) / 60_000L
            if (m < 60) "empieza en $m min" else if (m < 24 * 60) "empieza en ${m / 60} h" else "${hhmm(e.inicio)} a ${hhmm(e.fin)}"
        }
        T("${e.canal.name} · $detalle", size = 13.sp, color = Color(0xFFAEB0E6))
    }
}

/**
 * Difuminado suave de verdad para el fondo de Novedades: la foto en 192×108 con tres pasadas de promedio
 * (casi como un desenfoque gaussiano). Ya difuminada, al estirarla a toda la tele no se ven cuadritos.
 */
private object Difuminar : coil.transform.Transformation {
    override val cacheKey = "difuminar-192x108-r6"

    override suspend fun transform(input: android.graphics.Bitmap, size: coil.size.Size): android.graphics.Bitmap {
        val w = 192
        val h = 108
        val chica = android.graphics.Bitmap.createScaledBitmap(input, w, h, true)
        val px = IntArray(w * h)
        chica.getPixels(px, 0, w, 0, 0, w, h)
        repeat(3) { promediar(px, w, h, 6) }
        val out = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, w, 0, 0, w, h)
        if (chica !== input) chica.recycle()
        return out
    }
}

/** Promedio de cada punto con sus vecinos a [r] puntos, primero a lo ancho y luego a lo alto (las orillas se repiten). */
internal fun promediar(px: IntArray, w: Int, h: Int, r: Int) {
    val tmp = IntArray(px.size)
    fun pasada(src: IntArray, dst: IntArray, largo: Int, lineas: Int, paso: Int, salto: Int) {
        val n = 2 * r + 1
        for (l in 0 until lineas) {
            val base = l * salto
            var sa = 0; var sr = 0; var sg = 0; var sb = 0
            for (k in -r..r) {
                val c = src[base + k.coerceIn(0, largo - 1) * paso]
                sa += c ushr 24; sr += (c shr 16) and 255; sg += (c shr 8) and 255; sb += c and 255
            }
            for (i in 0 until largo) {
                dst[base + i * paso] = ((sa / n) shl 24) or ((sr / n) shl 16) or ((sg / n) shl 8) or (sb / n)
                val sale = src[base + (i - r).coerceIn(0, largo - 1) * paso]
                val entra = src[base + (i + r + 1).coerceIn(0, largo - 1) * paso]
                sa += (entra ushr 24) - (sale ushr 24)
                sr += ((entra shr 16) and 255) - ((sale shr 16) and 255)
                sg += ((entra shr 8) and 255) - ((sale shr 8) and 255)
                sb += (entra and 255) - (sale and 255)
            }
        }
    }
    pasada(px, tmp, w, h, 1, w)
    pasada(tmp, px, h, w, w, 1)
}
