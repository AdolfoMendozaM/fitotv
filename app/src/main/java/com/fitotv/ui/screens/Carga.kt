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
import com.fitotv.ui.components.LogoSaga
import com.fitotv.ui.components.SagaEstado
import com.fitotv.ui.theme.Fc
import com.fitotv.ui.theme.T
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Escala y altura a la que queda el logo arriba de la pantalla de perfiles. */
const val LOGO_ARRIBA_ESCALA = 0.34f
val LOGO_ARRIBA_SUBE = 292.dp

/** Alto del logo grande (la palabra SAGA+) en la pantalla de carga. */
val LOGO_GRANDE_ALTO = 137.dp

/**
 * El logo grande: la palabra SAGA+. Es el mismo en la pantalla de carga y, encogido, arriba de los
 * perfiles: así el logo «sube» sin brincos de una pantalla a la otra.
 */
@Composable
fun LogoGrande(modifier: Modifier = Modifier, estado: SagaEstado = SagaEstado()) {
    LogoSaga(LOGO_GRANDE_ALTO, modifier, estado)
}

/**
 * Pantalla de carga con el logo: aparecen la S y la G, se levantan las dos Λ y el + se enciende (aparece
 * suave y su brillo de aurora se prende detrás). En cuanto la app ya sabe a dónde ir, el logo sube a la
 * pantalla de perfiles (o se desvanece). No hay tiempo fijo: si todo está listo, dura alrededor de un segundo.
 */
@Composable
fun CargaScreen(vm: AppViewModel) {
    val letras = remember { Animatable(0f) }
    val lam1 = remember { Animatable(0f) }
    val lam2 = remember { Animatable(0f) }
    val mas = remember { Animatable(0f) }
    val brilloMas = remember { Animatable(0f) }
    val brilloEsc = remember { Animatable(0.6f) }
    val brillo = remember { Animatable(0f) }
    val sube = remember { Animatable(0f) }
    val desvanece = remember { Animatable(1f) }
    var esperando by remember { mutableStateOf(false) }
    val motion = com.fitotv.ui.components.LocalMotion.current

    LaunchedEffect(Unit) {
        val destino = async { vm.nextAfterSplash() }
        if (motion) {
            val sale = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)
            launch { brillo.animateTo(1f, tween(700)) }
            launch { letras.animateTo(1f, tween(260)) }
            launch { lam1.animateTo(1f, tween(320, easing = sale)) }
            launch { delay(100); lam2.animateTo(1f, tween(320, easing = sale)) }
            launch { delay(330); mas.animateTo(1f, tween(330)) }
            launch {
                delay(360)
                launch { brilloMas.animateTo(1f, tween(240)) }
                brilloEsc.animateTo(1.3f, tween(240))
                launch { brilloMas.animateTo(0.8f, tween(200)) }
                brilloEsc.animateTo(1f, tween(200))
            }
            delay(420)
            vm.sounds.play(Sfx.FITOTV)
            delay(420)
        } else {
            letras.snapTo(1f); lam1.snapTo(1f); lam2.snapTo(1f); mas.snapTo(1f)
            brilloMas.snapTo(0.8f); brilloEsc.snapTo(1f); brillo.snapTo(1f)
        }
        // Mientras la app termina de cargar (aquí nadie se mueve), se arma el navegador escondido de YouTube de los
        // tráilers: armarlo la primera vez tarda más de un segundo en el Fire TV Stick y, si se armaba en Inicio, la
        // pantalla se quedaba trabada justo cuando te movías (Medidor, 8 dic 2026). Si ya terminó, no se espera por él.
        if (!destino.isCompleted) runCatching { com.fitotv.player.TrailerHost.warm(vm.getApplication<android.app.Application>()) }
        // Si la app todavía no termina (sin internet, una cuenta que tarda), el brillo del + late mientras.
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

    // Latido del brillo mientras espera.
    val latido = rememberInfiniteTransition(label = "latido")
    val fase by latido.animateFloat(0f, 1f, infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Restart), label = "fase")
    val barrido by latido.animateFloat(-0.45f, 1.1f, infiniteRepeatable(tween(1100, easing = CubicBezierEasing(0.45f, 0f, 0.55f, 1f)), RepeatMode.Restart), label = "barrido")
    val pulso = if (esperando) 0.45f + 0.55f * (0.5f + 0.5f * kotlin.math.sin(fase * 2.0 * Math.PI).toFloat()) else 1f
    val estado = SagaEstado(
        letras = letras.value,
        lambda1 = lam1.value,
        lambda2 = lam2.value,
        mas = mas.value,
        brillo = brilloMas.value * pulso,
        brilloEscala = brilloEsc.value,
    )

    Box(
        Modifier
            .fillMaxSize()
            .background(Fc.Noche)
            .drawBehind {
                // la banda de aurora detrás del logo: aqua a la izquierda y lila a la derecha
                val a = brillo.value * (1f - sube.value) * desvanece.value
                if (a > 0f) {
                    drawRect(
                        Brush.radialGradient(
                            0f to Color(0xFF6FE3D0).copy(alpha = 0.30f * a),
                            1f to Color.Transparent,
                            center = Offset(size.width * 0.42f, size.height * 0.5f),
                            radius = size.width * 0.30f,
                        )
                    )
                    drawRect(
                        Brush.radialGradient(
                            0f to Color(0xFF7C8CFF).copy(alpha = 0.30f * a),
                            1f to Color.Transparent,
                            center = Offset(size.width * 0.6f, size.height * 0.5f),
                            radius = size.width * 0.30f,
                        )
                    )
                }
            }
    ) {
        LogoGrande(
            Modifier
                .align(Alignment.Center)
                .graphicsLayer {
                    val s = 1f - (1f - LOGO_ARRIBA_ESCALA) * sube.value
                    scaleX = s * (2f - desvanece.value).coerceAtMost(1.08f)
                    scaleY = scaleX
                    translationY = -LOGO_ARRIBA_SUBE.toPx() * sube.value
                    alpha = desvanece.value
                },
            estado = estado,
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
