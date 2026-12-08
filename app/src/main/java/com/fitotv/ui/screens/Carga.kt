package com.fitotv.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitotv.sound.Sfx
import com.fitotv.ui.AppViewModel
import com.fitotv.ui.Screen
import com.fitotv.ui.components.ColoresLogo
import com.fitotv.ui.components.LogoMarca
import com.fitotv.ui.components.PlayLogo
import com.fitotv.ui.theme.Fc
import com.fitotv.ui.theme.T
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Escala y altura a la que queda el logo arriba de la pantalla de perfiles. */
const val LOGO_ARRIBA_ESCALA = 0.34f
val LOGO_ARRIBA_SUBE = 292.dp

/**
 * El logo grande: los tres plays y «FitoTV». Es el mismo en la pantalla de carga y, encogido,
 * arriba de los perfiles: así el logo «sube» sin brincos de una pantalla a la otra.
 */
@Composable
fun LogoGrande(modifier: Modifier = Modifier, plays: List<PlayLogo>? = null, nombre: Float = 1f) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (plays != null) LogoMarca(220.dp, plays = plays) else LogoMarca(220.dp)
        Spacer(Modifier.width(22.dp))
        // El nombre se destapa de izquierda a derecha.
        Box(
            Modifier.graphicsLayer {
                clip = true
                shape = RectangleRecorte(nombre)
                translationY = (1f - nombre) * 10.dp.toPx()
            }
        ) {
            T("FitoTV", size = 112.sp, display = true, letterSpacing = (-3).sp)
        }
    }
}

/** Recorta lo que esté a la derecha de [visible] (0 a 1 del ancho). */
private class RectangleRecorte(val visible: Float) : androidx.compose.ui.graphics.Shape {
    override fun createOutline(size: androidx.compose.ui.geometry.Size, layoutDirection: androidx.compose.ui.unit.LayoutDirection, density: androidx.compose.ui.unit.Density) =
        androidx.compose.ui.graphics.Outline.Rectangle(androidx.compose.ui.geometry.Rect(0f, -size.height, size.width * visible.coerceIn(0f, 1f), size.height * 2f))
}

/**
 * Pantalla de carga con el logo: entran los tres plays uno tras otro, se destapa el nombre y,
 * en cuanto la app ya sabe a dónde ir, el logo sube a la pantalla de perfiles (o se desvanece).
 * No hay tiempo fijo: si todo está listo, dura alrededor de un segundo.
 */
@Composable
fun CargaScreen(vm: AppViewModel) {
    val dx = remember { List(3) { Animatable(-70f) } }
    val alfa = remember { List(3) { Animatable(0f) } }
    val nombre = remember { Animatable(0f) }
    val brillo = remember { Animatable(0f) }
    val sube = remember { Animatable(0f) }
    val desvanece = remember { Animatable(1f) }
    var esperando by remember { mutableStateOf(false) }
    val motion = com.fitotv.ui.components.LocalMotion.current

    LaunchedEffect(Unit) {
        val destino = async { vm.nextAfterSplash() }
        if (motion) {
            launch { brillo.animateTo(1f, tween(700)) }
            for (i in 0 until 3) {
                launch {
                    delay(120L * i)
                    launch { alfa[i].animateTo(1f, tween(260)) }
                    dx[i].animateTo(6f, tween(380, easing = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)))
                    dx[i].animateTo(0f, tween(180))
                }
            }
            delay(420)
            vm.sounds.play(Sfx.FITOTV)
            nombre.animateTo(1f, tween(420, easing = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)))
        } else {
            dx.forEach { it.snapTo(0f) }; alfa.forEach { it.snapTo(1f) }; nombre.snapTo(1f); brillo.snapTo(1f)
        }
        // Mientras la app termina de cargar (aquí nadie se mueve), se arma el navegador escondido de YouTube de los
        // tráilers: armarlo la primera vez tarda más de un segundo en el Fire TV Stick y, si se armaba en Inicio, la
        // pantalla se quedaba trabada justo cuando te movías (Medidor, 8 dic 2026). Si ya terminó, no se espera por él.
        if (!destino.isCompleted) runCatching { com.fitotv.player.TrailerHost.warm(vm.getApplication<android.app.Application>()) }
        // Si la app todavía no termina (sin internet, una cuenta que tarda), los plays laten mientras.
        if (!destino.isCompleted) esperando = true
        val next = destino.await()
        esperando = false
        if (next is Screen.Profiles && motion) {
            vm.logoArriba = true
            sube.animateTo(1f, tween(620, easing = CubicBezierEasing(0.65f, 0f, 0.25f, 1f)))
        } else if (motion) {
            desvanece.animateTo(0f, tween(300))
        }
        vm.replaceAll(next)
    }

    // Latido en cadena mientras espera.
    val latido = rememberInfiniteTransition(label = "latido")
    val fase by latido.animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "fase")
    val barrido by latido.animateFloat(-0.45f, 1.1f, infiniteRepeatable(tween(1100, easing = CubicBezierEasing(0.45f, 0f, 0.55f, 1f)), RepeatMode.Restart), label = "barrido")
    val plays = List(3) { i ->
        val lat = if (esperando) {
            val t = ((fase - i * 0.16f) + 1f) % 1f
            if (t < 0.5f) 1f + 0.12f * kotlin.math.sin(t / 0.5f * Math.PI).toFloat() else 1f
        } else 1f
        PlayLogo(dx = dx[i].value, escala = lat, alfa = alfa[i].value)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Fc.Noche)
            .drawBehind {
                val a = brillo.value * (1f - sube.value) * desvanece.value
                if (a > 0f) drawRect(
                    Brush.radialGradient(
                        0f to Color(0xFF7C5CFF).copy(alpha = 0.28f * a),
                        1f to Color.Transparent,
                        center = Offset(size.width / 2f, size.height * 0.46f),
                        radius = size.width * 0.36f,
                    )
                )
            }
    ) {
        LogoGrande(
            Modifier
                .align(Alignment.Center)
                .offset(x = (-20).dp)
                .graphicsLayer {
                    val s = 1f - (1f - LOGO_ARRIBA_ESCALA) * sube.value
                    scaleX = s * (2f - desvanece.value).coerceAtMost(1.08f)
                    scaleY = scaleX
                    translationY = -LOGO_ARRIBA_SUBE.toPx() * sube.value
                    alpha = desvanece.value
                },
            plays = plays,
            nombre = nombre.value,
        )
        if (esperando) {
            Box(
                Modifier
                    .align(Alignment.Center)
                    .offset(y = 152.dp)
                    .size(260.dp, 5.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color.White.copy(alpha = 0.10f))
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .width(117.dp)
                        .graphicsLayer { translationX = 260.dp.toPx() * barrido }
                        .background(Brush.horizontalGradient(ColoresLogo), RoundedCornerShape(3.dp))
                )
            }
        }
    }
}
