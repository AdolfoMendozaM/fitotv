package com.fitotv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.getValue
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
import com.fitotv.data.nombreVisible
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

/** Lo que trajo el portal de TMDB para cada título (póster sin letras y logo), para las portadas. */
val LocalArteTmdb = androidx.compose.runtime.compositionLocalOf<(Channel) -> com.fitotv.data.ExtraTitulo?> { { null } }

/** La foto horizontal sin letras de TMDB de un título (para las portadas que no tienen póster sin letras). */
val LocalFondoTmdb = androidx.compose.runtime.compositionLocalOf<(Channel) -> String?> { { null } }

/** La etiqueta de las portadas («Estreno», «Nuevo episodio»…): blanca y chiquita, como en Novedades. */
@Composable
fun EtiquetaBlanca(texto: String, modifier: Modifier = Modifier, tam: Float = 12f) {
    Box(
        modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xF0F5F7FF))
            .padding(horizontal = 8.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) { T(texto, size = tam.sp, weight = FontWeight.ExtraBold, color = Fc.Noche, maxLines = 1) }
}

/** El logo del título (imagen de TMDB) o, si no hay, el nombre escrito. */
@Composable
fun LogoOTitulo(
    ch: Channel,
    logo: String?,
    modifier: Modifier,
    tamTexto: Float,
    alineacion: Alignment = Alignment.Center,
    lineas: Int = 2,
    // En todos lados (Fito, 6 dic 2026: el de Hechizo salía negro en Películas y en el Top 10): un logo oscuro se pone blanco.
    blancoSiOscuro: Boolean = true,
) {
    if (!logo.isNullOrBlank()) {
        val context = androidx.compose.ui.platform.LocalContext.current
        AsyncImage(
            model = androidx.compose.runtime.remember(logo, blancoSiOscuro) {
                if (!blancoSiOscuro) com.fitotv.data.Tmdb.tam(logo, 500)
                else coil.request.ImageRequest.Builder(context).data(com.fitotv.data.Tmdb.tam(logo, 500)).transformations(BlancoSiOscuro).build()
            },
            contentDescription = ch.name,
            contentScale = ContentScale.Fit,
            alignment = alineacion,
            modifier = modifier,
        )
    } else {
        T(
            ch.name, size = tamTexto.sp, display = true, maxLines = lineas, lineHeight = (tamTexto * 1.04f).sp,
            align = if (alineacion == Alignment.Center) androidx.compose.ui.text.style.TextAlign.Center else null,
        )
    }
}

/** Imagen de una película o serie; si no trae, sus iniciales sobre un color. Con su cinta y su sello, si los tiene. */
@Composable
fun PosterArt(ch: Channel, modifier: Modifier = Modifier, fontSize: Float = 28f, etiqueta: Boolean = true) {
    // Con póster sin letras de TMDB: la imagen, abajo la etiqueta y el logo del título (como Disney+). Si
    // TMDB no tiene póster sin letras pero sí logo, su foto horizontal sin letras recortada en vertical (donde
    // están las caras): la portada del proveedor ya trae el título dibujado y la etiqueta lo taparía.
    // Solo se vuelve a armar cuando cambian los datos de ESTA portada (no cada vez que llega algo de otra).
    val arteDe = LocalArteTmdb.current
    val fondoDe = LocalFondoTmdb.current
    val etiquetaDe = LocalEtiquetas.current
    val datos by androidx.compose.runtime.remember(ch.id, arteDe) { androidx.compose.runtime.derivedStateOf { arteDe(ch) } }
    val fondoTmdb by androidx.compose.runtime.remember(ch.id, fondoDe) { androidx.compose.runtime.derivedStateOf { fondoDe(ch) } }
    val etiquetaEstado by androidx.compose.runtime.remember(ch.id, etiquetaDe) { androidx.compose.runtime.derivedStateOf { etiquetaDe(ch) } }
    val fondo = datos?.takeIf { it.poster.isBlank() && it.logo.isNotBlank() }?.let { fondoTmdb?.takeIf { f -> f.isNotBlank() } }
    // Sin logo PNG no: algunos pósters «sin letras» de TMDB sí traen el título y quedaría encima otro en texto.
    val arte = datos?.takeIf { it.logo.isNotBlank() && (it.poster.isNotBlank() || fondo != null) }
    val e = if (etiqueta) etiquetaEstado else null
    val context = androidx.compose.ui.platform.LocalContext.current
    Box(modifier.background(Fc.tileFor(ch.name)), contentAlignment = Alignment.Center) {
        T(initials(ch.name), size = fontSize.sp, display = true, color = Color.White.copy(alpha = 0.9f))
        if (arte != null) {
            val foto: Any = if (arte.poster.isNotBlank()) com.fitotv.data.Tmdb.tam(arte.poster, 500)
            else androidx.compose.runtime.remember(fondo) {
                coil.request.ImageRequest.Builder(context).data(com.fitotv.data.Tmdb.tam(fondo.orEmpty(), 1280))
                    .transformations(com.fitotv.ui.components.RecorteVertical).build()
            }
            AsyncImage(model = foto, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(sombraLogo))
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 8.dp, end = 8.dp, bottom = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                e?.cinta?.let { EtiquetaBlanca(it, tam = 11f) }
                LogoOTitulo(ch, arte.logo, Modifier.fillMaxWidth(0.9f).fillMaxHeight(0.2f), tamTexto = fontSize * 0.62f)
                DatosBajoLogo(arte, fontSize)
            }
        } else if (ch.logo.isNotBlank()) {
            // La portada del proveedor (sin nada de TMDB para armarla) ya trae su título dibujado, casi
            // siempre abajo: la etiqueta va arriba, al centro, para no taparlo.
            AsyncImage(model = ch.logo, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            e?.cinta?.let { EtiquetaBlanca(it, Modifier.align(Alignment.TopCenter).padding(top = 10.dp), tam = 11f) }
        } else {
            e?.cinta?.let { EtiquetaBlanca(it, Modifier.align(Alignment.TopCenter).padding(top = 10.dp), tam = 11f) }
        }
        e?.let { EtiquetaSobre(it) }
    }
}

/** Bajo el logo, como en Disney+: la clasificación en un recuadro, el año y los géneros («13+  2025 · Drama, Misterio»). */
@Composable
private fun DatosBajoLogo(arte: com.fitotv.data.ExtraTitulo, fontSize: Float) {
    val anio = arte.estreno.take(4).takeIf { it.length == 4 }
    val texto = listOfNotNull(anio, arte.generos.takeIf { it.isNotBlank() }).joinToString(" · ")
    if (arte.clasif.isBlank() && texto.isBlank()) return
    val tam = (fontSize * 0.36f).coerceIn(9.5f, 12f)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        if (arte.clasif.isNotBlank()) {
            Box(
                Modifier
                    .border(1.dp, Color(0x99F5F7FF), RoundedCornerShape(3.dp))
                    .padding(horizontal = 4.dp),
            ) { T(arte.clasif, size = tam.sp, weight = FontWeight.Bold, color = Color(0xFFEAF0FA)) }
        }
        if (texto.isNotBlank()) T(texto, size = tam.sp, color = Color(0xFFD9E1F0))
    }
}

/** La sombra de abajo de un póster sin letras, para que se lean la etiqueta y el logo. */
private val sombraLogo = Brush.verticalGradient(
    0f to Color.Transparent, 0.45f to Color.Transparent, 0.78f to Color(0xC7070F1F), 1f to Color(0xF2070F1F),
)

/** El sello HD/4K arriba a la derecha (la etiqueta va con el logo o abajo, en blanco). */
@Composable
internal fun androidx.compose.foundation.layout.BoxScope.EtiquetaSobre(e: com.fitotv.data.EtiquetaPortada) {
    e.calidad?.let { q ->
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .height(22.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0xC7070F1F))
                .padding(horizontal = 7.dp),
            contentAlignment = Alignment.Center,
        ) { T(q, size = 11.5.sp, weight = FontWeight.ExtraBold) }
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
                        .background(Color(0xD1070F1F))
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) { T(typeLabel(ch.kind), size = 12.sp, weight = FontWeight.SemiBold) }
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(Color(0xB3070F1F))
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
                color = if (f) Color(0xFFEAF0FA) else Fc.Dim,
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
                T(ch.nombreVisible, size = 15.sp, weight = FontWeight.SemiBold, align = TextAlign.Center)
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
                if (showGroup && ch.kind != ContentKind.LIVE) "${ch.name} · ${typeLabel(ch.kind)}" else ch.nombreVisible,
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
fun bottomShade() = Brush.verticalGradient(listOf(Color(0x00070F1F), Color(0xE0070F1F), Color(0xF7070F1F)))

/**
 * Un logo negro (o casi negro) no se lee sobre el fondo oscuro: se pone blanco, con la misma forma. Los de color
 * (rojos, azules, dorados…), aunque sean oscuros, se quedan como son (Fito, 8 dic 2026: solo los negros).
 */
internal object BlancoSiOscuro : coil.transform.Transformation {
    override val cacheKey = "blanco-si-oscuro-v2"

    override suspend fun transform(input: android.graphics.Bitmap, size: coil.size.Size): android.graphics.Bitmap {
        val w = input.width
        val h = input.height
        val px = IntArray(w * h)
        input.getPixels(px, 0, w, 0, 0, w, h)
        if (!esOscuro(px)) return input
        for (i in px.indices) px[i] = (px[i] and 0xFF000000.toInt()) or 0x00F5F7FF
        val out = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        out.setPixels(px, 0, w, 0, 0, w, h)
        return out
    }
}

/**
 * ¿Lo que sí se ve del logo es negro o casi negro? Por punto cuenta su color más fuerte (el mayor de rojo, verde y
 * azul): en un rojo, aunque sea oscuro, el rojo es fuerte; en un negro o un gris oscuro, los tres son bajos. Lo
 * casi transparente no cuenta. (El Roku usa esta misma regla.)
 */
internal fun esOscuro(px: IntArray, limite: Float = 0.30f): Boolean {
    var suma = 0.0
    var cuantos = 0
    for (c in px) {
        if ((c ushr 24) < 128) continue
        suma += maxOf((c shr 16) and 255, (c shr 8) and 255, c and 255) / 255.0
        cuantos++
    }
    return cuantos > 0 && suma / cuantos < limite
}
