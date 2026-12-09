package com.fitotv.ui.screens

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.fitotv.data.Channel
import com.fitotv.data.TopDiez
import com.fitotv.player.TrailerPreview
import com.fitotv.player.VodPreview
import com.fitotv.ui.AppViewModel
import com.fitotv.ui.Medidor
import com.fitotv.ui.components.FocusBox
import com.fitotv.ui.components.LocalMotion
import com.fitotv.ui.theme.Fc
import com.fitotv.ui.theme.T
import kotlinx.coroutines.delay

/**
 * Arriba en Películas y Series, como Prime Video (Fito, 8 dic 2026): el título que tienes enfrente en «Lo más nuevo» o en
 * el Top 10, en grande. La foto (arriba a la derecha, la misma del Top 10 de antes) y, si te quedas 2 s, su tráiler.
 * [Arriba] es quién está enfrente: cambia hasta que te detienes un instante (si vas pasando, no se carga nada de más).
 */
class Arriba(val ch: Channel, val puesto: TopDiez.Puesto?)

/** Alto de lo de arriba (logo, etiquetas, datos y sinopsis), abajo del título de la sección. */
val ALTO_ARRIBA = 178.dp

/** Aire entre la sinopsis y la primera fila (Fito, 8 dic 2026: «dale más aire», como el ejemplo). */
val AIRE_ARRIBA = 34.dp

/** Aire de más entre «Lo más nuevo» y el Top 10. */
val AIRE_TOP10 = 14.dp

/** El logo (o el nombre), la etiqueta y el sello, por qué está en el Top 10, sus datos y la sinopsis. */
@Composable
fun TextoArriba(vm: AppViewModel, a: Arriba?, serie: Boolean, modifier: Modifier = Modifier) {
    Crossfade(a, animationSpec = tween(if (LocalMotion.current) 300 else 0), label = "arriba", modifier = modifier) { x ->
        if (x == null) return@Crossfade
        val ch = x.ch
        val extra by remember(ch.id) { derivedStateOf { vm.extras[ch.id] } }
        val det by remember(ch.id) { derivedStateOf { vm.vodDetails[ch.id] } }
        LaunchedEffect(ch.id) {
            vm.quiereExtras(ch, urgente = true)
            vm.wantDetails(ch)
        }
        Column(Modifier.height(ALTO_ARRIBA).width(560.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val logo = extra?.logo
            Box(Modifier.height(56.dp).width(400.dp), contentAlignment = Alignment.CenterStart) {
                if (!logo.isNullOrBlank()) LogoOTitulo(ch, logo, Modifier.fillMaxSize(), 34f, Alignment.CenterStart)
                else T(ch.name, size = 38.sp, display = true, maxLines = 1, letterSpacing = (-0.6).sp)
            }
            Row(Modifier.height(26.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                val et = LocalEtiquetas.current(ch)
                et?.cinta?.let { EtiquetaBlanca(it) }
                x.puesto?.let { p ->
                    val familia = p.titulo.deLaFamilia
                    val color = if (familia) Fc.Menta else Color(0xFFFFD27A)
                    Row(
                        Modifier.height(26.dp).background(color.copy(alpha = 0.16f), RoundedCornerShape(13.dp)).padding(horizontal = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Box(Modifier.size(7.dp).background(color, CircleShape))
                        T(TopDiez.porque(p.titulo, serie), size = 12.5.sp, weight = FontWeight.ExtraBold, color = color)
                    }
                }
                et?.calidad?.let { q ->
                    Box(
                        Modifier.height(22.dp).background(Color(0xC70B0A24), RoundedCornerShape(6.dp)).padding(horizontal = 7.dp),
                        contentAlignment = Alignment.Center,
                    ) { T(q, size = 11.5.sp, weight = FontWeight.ExtraBold) }
                }
            }
            Box(Modifier.height(20.dp), contentAlignment = Alignment.CenterStart) { MetaLine(ch, det, extra?.imdb.orEmpty()) }
            val plot = vm.sinopsisDe(ch, det)
            if (plot.isNotEmpty()) T(plot, size = 14.sp, color = Color(0xFFECE8FF), maxLines = 2, lineHeight = 20.sp)
        }
    }
}

/**
 * La foto de arriba a la derecha (se desvanece hacia la izquierda y hacia abajo) y, si te quedas [quieto] en el mismo
 * título 2 s, su tráiler (o un fragmento, si no hay tráiler) en su lugar, como Prime.
 */
@Composable
fun FondoArriba(vm: AppViewModel, a: Arriba?, quieto: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val motion = LocalMotion.current
    val ch = a?.ch
    var playing by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(false) }
    var fallas by remember { mutableIntStateOf(0) }
    LaunchedEffect(ch?.id, quieto) {
        playing = false
        shown = false
        fallas = 0
        // Arriba ya no corre nada (Fito, 8 dic 2026): el tráiler de YouTube no llenaba el cuadro en la onn y tardaba;
        // se queda la foto. (Las filas estilo Netflix sí siguen con su vista previa.)

    }
    val det by remember(ch?.id) { derivedStateOf { ch?.let { vm.vodDetails[it.id] } } }
    val extra by remember(ch?.id) { derivedStateOf { ch?.let { vm.extras[it.id] } } }
    val trailers = remember(extra, det?.trailer) {
        listOfNotNull(
            extra?.trailer?.takeIf { it.isNotEmpty() && extra?.trailerEs == true },
            det?.trailer?.takeIf { it.isNotEmpty() },
            extra?.trailer?.takeIf { it.isNotEmpty() },
        ).plus(extra?.trailers.orEmpty()).distinct()
    }
    val trailer = trailers.getOrNull(fallas).orEmpty()
    val useTrailer = playing && trailer.isNotEmpty()
    val foto by animateFloatAsState(if (shown) 0f else 1f, tween(if (motion) 600 else 0), label = "fotoArriba")
    val anchoPx = with(LocalDensity.current) { 900.dp.roundToPx() }
    Box(modifier.width(900.dp).height(520.dp)) {
        if (useTrailer) {
            TrailerPreview(trailer, Modifier.matchParentSize(), cornerDp = 0, onShown = { shown = it }, onFail = { code ->
                fallas = if (code == "tardó") trailers.size else fallas + 1
            })
        } else if (playing && ch != null) {
            val url = det?.previewUrl.orEmpty()
            if (url.isNotEmpty() && !com.fitotv.player.Conexiones.limitada(url)) {
                DisposableEffect(Unit) {
                    vm.providerPreview = true
                    onDispose { vm.providerPreview = false }
                }
                VodPreview(url, ch.name, highlightStart(det, ch.isShow), Modifier.matchParentSize(), muted = false) { shown = it }
            }
        }
        Crossfade(ch, animationSpec = tween(if (motion) 400 else 0), label = "fondoArriba", modifier = Modifier.graphicsLayer { alpha = foto }) { c ->
            if (c != null) AsyncImage(
                model = vm.fondoAncho(c, anchoPx = anchoPx),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onSuccess = { r ->
                    // vertical: no sirve de foto de arriba; se usa la de TMDB en cuanto llegue
                    val d = r.result.drawable
                    if (d.intrinsicHeight > d.intrinsicWidth) vm.fondoDe(c)?.let { u -> vm.imagenesMalas.add(u) }
                },
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.horizontalGradient(0f to Fc.Noche, 0.28f to Fc.Noche.copy(alpha = 0.82f), 0.62f to Fc.Noche.copy(alpha = 0.15f), 1f to Color.Transparent)
            )
        )
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.4f to Color.Transparent, 0.62f to Fc.Noche.copy(alpha = 0.7f), 0.82f to Fc.Noche)))
    }
}

/**
 * «Lo más nuevo» arriba: portada horizontal (foto, logo, etiqueta y sello), como Prime. No se abre: al enfocarla solo se
 * marca con el aro; lo grande se ve arriba. Sin foto horizontal: la vertical difuminada con la vertical a la izquierda.
 */
@Composable
fun TarjetaHorizontal(vm: AppViewModel, ch: Channel, ancho: Dp, fr: FocusRequester?, modifier: Modifier = Modifier, onFoco: () -> Unit, onClick: () -> Unit) {
    val alto = ancho * (9f / 16f)
    val anchoPx = with(LocalDensity.current) { ancho.roundToPx() }
    LaunchedEffect(ch.id) {
        delay(800)
        if (!ch.isEpisodio()) vm.quiereExtras(ch)
    }
    val extra by remember(ch.id) { derivedStateOf { vm.extras[ch.id] } }
    var vertical by remember(ch.id) { mutableStateOf(false) }
    FocusBox(
        onClick = onClick,
        focusRequester = fr,
        onFocus = onFoco,
        modifier = modifier.size(ancho, alto),
        radius = 12.dp,
        shape = RoundedCornerShape(12.dp),
        zoom = 1.04f,
    ) {
        WideArt(vm.fondoAncho(ch, anchoPx = anchoPx), ch.name, Modifier.fillMaxSize(), inset = true, onPortrait = {
            vertical = it
            // La «horizontal» del proveedor salió vertical: se usa la de TMDB en cuanto llegue (como la portada abierta).
            if (it) vm.fondoDe(ch)?.let { u -> vm.imagenesMalas.add(u) }
        })
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.4f to Color.Transparent, 1f to Color(0xD90B0A24))))
        val et = LocalEtiquetas.current(ch)
        et?.cinta?.let { EtiquetaBlanca(it, Modifier.align(Alignment.TopStart).padding(start = if (vertical) alto * (2f / 3f) else 9.dp, top = 9.dp)) }
        if (et != null) EtiquetaSobre(et)
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = if (vertical) (alto - 28.dp) * (2f / 3f) + 26.dp else 12.dp, end = 10.dp, bottom = 10.dp)
                .height(34.dp)
                .fillMaxWidth(if (vertical) 0.5f else 0.78f),
            contentAlignment = Alignment.BottomStart,
        ) {
            val logo = extra?.logo
            if (!logo.isNullOrBlank()) LogoOTitulo(ch, logo, Modifier.fillMaxSize(), 18f, Alignment.BottomStart)
            else T(ch.name, size = 17.sp, display = true, maxLines = 2, lineHeight = 18.sp)
        }
    }
}
