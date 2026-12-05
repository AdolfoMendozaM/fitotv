package com.fitotv.ui.screens

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.fitotv.data.TopDiez
import com.fitotv.ui.AppViewModel
import com.fitotv.ui.components.DigitosTop
import com.fitotv.ui.components.FocusBox
import com.fitotv.ui.theme.Fc
import com.fitotv.ui.theme.T

// El Top 10 en FitoTV (como se aprobó en el lienzo): el número grande con contorno gris, del alto de la
// portada, con la portada montada sobre su orilla derecha; en Películas y Series, arriba, la foto, el logo
// y por qué está en el Top del título que tienes enfrente.

/** Cuánto del número queda debajo de la portada. */
private const val TAPA = 0.14f

private class NumeroDibujo(val trazos: List<Pair<Float, androidx.compose.ui.graphics.Path>>, val tinta: Float)

private val numeros = HashMap<Int, NumeroDibujo>()

private fun dibujoDe(n: Int): NumeroDibujo = synchronized(numeros) { numeros.getOrPut(n) {
    var x = 0f
    var derecha = 0f
    val trazos = n.toString().mapIndexed { i, c ->
        val g = DigitosTop.todos[c - '0']
        // El 1 y el 0 del 10 se juntan un poco, como en la letra.
        x = if (i == 0) -g.xMin else x - 40f
        val p = x to PathParser().parsePathString(g.d).toPath()
        derecha = x + g.xMax
        x += g.avance
        p
    }
    NumeroDibujo(trazos, derecha)
} }

/** Los números ya pintados, por número y tamaño en pixeles: cada uno se pinta una sola vez mientras la app está abierta. */
private val pintados = java.util.concurrent.ConcurrentHashMap<Long, androidx.compose.ui.graphics.ImageBitmap>()

private fun pintarNumero(n: Int, w: Int, h: Int, densidad: androidx.compose.ui.unit.Density): androidx.compose.ui.graphics.ImageBitmap =
    pintados.getOrPut((n.toLong() shl 42) or (w.toLong() shl 21) or h.toLong()) {
        val dibujo = dibujoDe(n)
        val img = androidx.compose.ui.graphics.ImageBitmap(w, h)
        androidx.compose.ui.graphics.drawscope.CanvasDrawScope().draw(
            densidad, androidx.compose.ui.unit.LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(img), androidx.compose.ui.geometry.Size(w.toFloat(), h.toFloat()),
        ) {
            val s = size.height / DigitosTop.ALTO
            val grueso = 2.4.dp.toPx() / s
            withTransform({
                translate(0f, size.height)
                scale(s, -s, pivot = Offset.Zero)
            }) {
                synchronized(dibujo) {
                    for ((x, p) in dibujo.trazos) translate(x, 0f) {
                        drawPath(p, Fc.Noche)
                        drawPath(p, contorno, style = Stroke(width = grueso, join = StrokeJoin.Round))
                    }
                }
            }
        }
        img
    }

/**
 * Pinta de antemano, en otro hilo, los números del 1 al 10 al alto [alto]: así, cuando la fila del Top 10 entra
 * a la pantalla, la tele solo los copia (pintarlos ahí mismo era lo que la hacía «brincar» al pasar).
 */
suspend fun prepararNumerosTop(alto: Dp, densidad: androidx.compose.ui.unit.Density) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
    // Del mismo tamaño en pixeles que tendrá en pantalla (redondeado igual), para que sea la misma imagen.
    val h = with(densidad) { alto.roundToPx() }.coerceAtLeast(1)
    for (n in 1..10) {
        val w = with(densidad) { anchoNumero(n, alto).roundToPx() }.coerceAtLeast(1)
        pintarNumero(n, w, h, densidad)
    }
}

private val contorno = Brush.linearGradient(
    0f to Color(0xFF9A9AA3), 0.5f to Color(0xFF62626B), 1f to Color(0xFF2E2E36),
    start = Offset(0f, 700f), end = Offset(260f, -20f),
)

/** Ancho que ocupa el número [n] junto a su portada de [alto] (lo demás queda debajo de la portada). */
fun anchoNumero(n: Int, alto: Dp): Dp = alto * (dibujoDe(n).tinta / DigitosTop.ALTO) * (1f - TAPA)

/**
 * El número del Top: contorno gris que se apaga hacia abajo, relleno del color del fondo. Se pinta una sola vez en
 * una imagen y después solo se copia: al recorrer Inicio, la tele ya no vuelve a trazar las letras con su degradado
 * en cada cuadro (en teles lentas eso trababa el subir y bajar).
 */
@Composable
fun NumeroTop(n: Int, alto: Dp, modifier: Modifier = Modifier) {
    androidx.compose.foundation.layout.Spacer(
        modifier.size(anchoNumero(n, alto), alto).drawWithCache {
            val img = pintarNumero(n, size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1), this)
            onDrawBehind { drawImage(img) }
        }
    )
}

/**
 * Una fila del Top 10: «Top 10 en FitoTV» y los diez, cada uno con su número. [inicio] el margen de la
 * izquierda (en Inicio las filas llegan a la orilla); [onFoco] avisa cuál tienes enfrente.
 */
@Composable
fun FilaTop10(
    vm: AppViewModel,
    titulo: String,
    nota: String?,
    puestos: List<TopDiez.Puesto>,
    ancho: Dp,
    alto: Dp,
    rf: RowFocus,
    inicio: Dp,
    separacion: Dp,
    tituloTam: Float,
    /** El foco de regreso (o el de entrada a la pantalla) de cada lugar: ef.of(…). */
    foco: (Int, TopDiez.Puesto) -> FocusRequester?,
    onFoco: (TopDiez.Puesto) -> Unit = {},
    onClick: (TopDiez.Puesto) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.padding(start = inicio), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            T(titulo, size = tituloTam.sp, display = true)
            if (nota != null) T(nota, size = 14.sp, color = Fc.Muted, modifier = Modifier.padding(bottom = 3.dp))
        }
        @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
        val st = androidx.compose.foundation.lazy.rememberLazyListState(
            prefetchStrategy = remember { androidx.compose.foundation.lazy.LazyListPrefetchStrategy(nestedPrefetchItemCount = 6) },
        )
        PinnedRow(st) {
            LazyRow(
                state = st,
                modifier = Modifier.rowEntry(rf),
                horizontalArrangement = Arrangement.spacedBy(separacion),
                // Arriba, espacio para que la portada enfocada crezca sin cortarse.
                contentPadding = PaddingValues(start = inicio + 6.dp, top = 16.dp, end = 56.dp, bottom = 10.dp),
            ) {
                itemsIndexed(puestos, key = { _, p -> "top" + p.ch.id }) { i, p ->
                    TarjetaTop(p, ancho, alto, foco(i, p), rowItem(rf, i), i, onFoco = { onFoco(p) }) { onClick(p) }
                }
            }
        }
    }
}

/** El número y la portada (la aprobada: foto, etiqueta blanca, logo y datos); al enfocarla crece con su orilla blanca. */
@Composable
private fun TarjetaTop(p: TopDiez.Puesto, ancho: Dp, alto: Dp, fr: FocusRequester?, modifier: Modifier, pin: Int, onFoco: () -> Unit, onClick: () -> Unit) {
    val rowPin = LocalRowPin.current
    Row(verticalAlignment = Alignment.Bottom) {
        NumeroTop(p.n, alto)
        FocusBox(
            onClick = onClick,
            focusRequester = fr,
            onFocusChange = {
                if (it) {
                    rowPin?.focus(pin)
                    onFoco()
                } else rowPin?.solto(pin)
            },
            modifier = modifier.size(ancho, alto),
            radius = 12.dp,
            shape = RoundedCornerShape(12.dp),
            zoom = 1.06f,
        ) {
            PosterArt(p.ch, Modifier.fillMaxSize(), fontSize = ancho.value * 0.2f)
        }
    }
}

/**
 * Arriba en Películas y Series: el logo (o el nombre) del que tienes enfrente, sus datos y por qué está
 * en el Top («La vieron 4 de tu familia esta semana» o «Tendencia esta semana»).
 */
@Composable
fun ArribaTop10(vm: AppViewModel, p: TopDiez.Puesto, serie: Boolean, modifier: Modifier = Modifier) {
    val ch = p.ch
    val extra by remember(ch.id) { derivedStateOf { vm.extras[ch.id] } }
    val det by remember(ch.id) { derivedStateOf { vm.vodDetails[ch.id] } }
    LaunchedEffect(ch.id) {
        vm.quiereExtras(ch, urgente = true)
        vm.wantDetails(ch)
    }
    // Alto fijo: con logo, con el nombre mientras llega el logo o con cualquier línea de datos mide lo mismo,
    // así la fila del Top 10 no brinca al cambiar de título (Fito, 5 dic 2026).
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val logo = extra?.logo
        Box(Modifier.height(70.dp).width(380.dp), contentAlignment = Alignment.CenterStart) {
            if (!logo.isNullOrBlank()) {
                LogoOTitulo(ch, logo, Modifier.fillMaxSize(), 34f, Alignment.CenterStart)
            } else {
                T(ch.name, size = 38.sp, display = true, maxLines = 1, letterSpacing = (-0.6).sp)
            }
        }
        Box(Modifier.height(20.dp), contentAlignment = Alignment.CenterStart) { MetaLine(ch, det, extra?.imdb.orEmpty()) }
        val familia = p.titulo.deLaFamilia
        val color = if (familia) Fc.Menta else Color(0xFFFFD27A)
        Row(
            Modifier
                .height(28.dp)
                .background(color.copy(alpha = 0.16f), RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Box(Modifier.size(7.dp).background(color, CircleShape))
            T(TopDiez.porque(p.titulo, serie), size = 13.sp, weight = FontWeight.ExtraBold, color = color)
        }
    }
}

/** La foto de arriba a la derecha que cambia con el título que tienes enfrente (se desvanece hacia la izquierda y hacia abajo). */
@Composable
fun FondoTop10(vm: AppViewModel, p: TopDiez.Puesto?, modifier: Modifier = Modifier) {
    Box(modifier.width(900.dp).height(520.dp)) {
        Crossfade(p?.ch, animationSpec = tween(500), label = "fondoTop") { ch ->
            if (ch != null) AsyncImage(
                model = vm.fondoAncho(ch),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        0f to Fc.Noche, 0.28f to Fc.Noche.copy(alpha = 0.82f), 0.62f to Fc.Noche.copy(alpha = 0.15f), 1f to Color.Transparent,
                    )
                )
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(0.4f to Color.Transparent, 0.62f to Fc.Noche.copy(alpha = 0.7f), 0.82f to Fc.Noche))
        )
    }
}

/** «Top 10 en FitoTV» y la nota de cómo se arma. */
const val NOTA_TOP10 = "Lo más visto por tu familia esta semana y, para completar, lo que es tendencia"
