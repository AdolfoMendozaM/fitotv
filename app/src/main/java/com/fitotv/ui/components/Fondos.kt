package com.fitotv.ui.components

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.draw.drawWithCache
import kotlin.math.PI
import kotlin.math.sin

/** Reloj de los fondos animados, en segundos. Da la vuelta cada 2 minutos sin brincos. */
@Composable
private fun relojFondo(activo: Boolean): Float {
    if (!activo) return 0f
    val t by rememberInfiniteTransition(label = "fondo").animateFloat(
        0f, 120f, infiniteRepeatable(tween(120_000, easing = LinearEasing), RepeatMode.Restart), label = "t",
    )
    return t
}

private class Estrella(val x: Float, val y: Float, val r: Float, val color: Color, val periodo: Float, val fase: Float)
private class Onda(val path: Path, val color: Color, val avance: Float, val periodo: Float)

/**
 * Fondo de «¿Quién va a ver?»: estrellas que titilan y ondas moradas que avanzan despacio abajo.
 * Todo se pinta en un solo lienzo. [subida] (0 a 1) hace entrar las ondas desde abajo.
 */
@Composable
fun FondoPerfiles(subida: Float = 1f, modifier: Modifier = Modifier) {
    val motion = LocalMotion.current
    val t = relojFondo(motion)
    val estrellas = remember {
        val r = java.util.Random(11)
        val colores = listOf(Color(0xFFFFE3A3), Color(0xFFFFE3A3), Color(0xFFB9A8FF), Color(0xFFF5F7FF), Color(0xFF2EE6D6))
        val periodos = floatArrayOf(2.4f, 3f, 4f, 5f, 6f)
        buildList {
            repeat(90) {
                val x = 20f + r.nextFloat() * 1240f
                val y = 14f + r.nextFloat() * 456f
                // Nada encima del título ni de los perfiles.
                if (x in 380f..900f && y in 20f..210f) return@repeat
                if (x in 180f..1100f && y in 210f..470f) return@repeat
                add(Estrella(x, y, floatArrayOf(1.2f, 1.6f, 2.1f, 2.6f)[r.nextInt(4)], colores[r.nextInt(colores.size)], periodos[r.nextInt(5)], r.nextFloat()))
            }
        }
    }
    val ondas = remember {
        fun onda(y0: Float, amp: Float, per: Float, color: Color, dur: Float): Onda {
            val p = Path()
            p.moveTo(0f, 720f)
            var x = 0f
            while (x <= 1280f + 2 * per) {
                p.lineTo(x, y0 + amp * sin(x / per * 2 * PI).toFloat())
                x += 16f
            }
            p.lineTo(1280f + 2 * per, 720f)
            p.close()
            return Onda(p, color, 2 * per / dur, 2 * per)
        }
        listOf(
            onda(560f, 16f, 520f, Color(0xFF1A1448), 24f),
            onda(598f, 20f, 430f, Color(0xFF2A1F70), 20f),
            onda(640f, 14f, 360f, Color(0xFF4C35B5), 15f),
            onda(684f, 10f, 300f, Color(0xFF7C5CFF), 10f),
        )
    }
    Canvas(modifier.fillMaxSize()) {
        val k = size.width / 1280f
        drawRect(
            Brush.radialGradient(
                0f to Color(0xFF7C5CFF).copy(alpha = 0.22f),
                1f to Color.Transparent,
                center = Offset(size.width * 0.5f, size.height * 0.26f),
                radius = 620f * k,
            )
        )
        for (e in estrellas) {
            val a = 0.25f + 0.75f * (0.5f + 0.5f * sin(((t / e.periodo) + e.fase) * 2 * PI).toFloat())
            drawCircle(e.color, e.r * k, Offset(e.x * k, e.y * k), alpha = a * subida)
        }
        val baja = (1f - subida) * 160f * k
        for (o in ondas) {
            val corre = (t * o.avance) % o.periodo
            translate(left = -corre * k, top = baja) {
                scaleFor(k) { drawPath(o.path, o.color) }
            }
        }
    }
}

private inline fun androidx.compose.ui.graphics.drawscope.DrawScope.scaleFor(k: Float, block: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit) {
    drawContext.transform.scale(k, k, Offset.Zero)
    block()
    drawContext.transform.scale(1f / k, 1f / k, Offset.Zero)
}

/** La nieve sale del 1 de diciembre al Día de Reyes (6 de enero). */
fun esTemporadaDeNieve(hoy: java.util.Calendar = java.util.Calendar.getInstance()): Boolean {
    val mes = hoy.get(java.util.Calendar.MONTH)
    val dia = hoy.get(java.util.Calendar.DAY_OF_MONTH)
    return mes == java.util.Calendar.DECEMBER || (mes == java.util.Calendar.JANUARY && dia <= 6)
}

private class Copo(val x: Float, val y: Float, val r: Float, val alfa: Float)
private class Capa(val copos: List<Copo>, val vuelta: Float, val meneo: Float, val suave: Boolean, val color: Color)

/**
 * Nieve de temporada, muy ligera: tres capas de copos (chicos y lentos, medianos, y unos pocos
 * grandes y difuminados) que caen y se mecen. Va detrás de todo; solo se ve en los huecos.
 * Si en Ajustes están apagadas las animaciones, no sale.
 */
@Composable
fun Nieve(modifier: Modifier = Modifier, quieta: Boolean = false) {
    val motion = LocalMotion.current
    if (!motion) return
    // Cae parejo todo el tiempo, también mientras te mueves: el reloj solo se lee al dibujar (no
    // redibuja la pantalla, solo esta capa) y la posición sale de la hora, así que un cuadro que la
    // tele tarde en dibujar no la detiene ni la hace brincar.
    // Mientras te mueves con el control ([quieta]) no hay reloj: la nieve no pide cuadros y se queda donde iba.
    val reloj = if (quieta) null else rememberInfiniteTransition(label = "nieve").animateFloat(
        0f, 120f, infiniteRepeatable(tween(120_000, easing = LinearEasing), RepeatMode.Restart), label = "t",
    )
    // [0] cuánto tiempo ha estado quieta en total y [1] desde cuándo lo está: al soltar el control sigue
    // cayendo desde donde se quedó (no brinca a donde iría).
    val pausa = remember { longArrayOf(0L, 0L) }
    LaunchedEffect(quieta) {
        val ahora = android.os.SystemClock.uptimeMillis()
        if (quieta) pausa[1] = ahora
        else if (pausa[1] > 0L) { pausa[0] += ahora - pausa[1]; pausa[1] = 0L }
    }
    val capas = remember {
        fun capa(seed: Long, n: Int, rmin: Float, rmax: Float, op: Float, vuelta: Float, meneo: Float, suave: Boolean = false, color: Color = Color.White): Capa {
            val r = java.util.Random(seed)
            return Capa(List(n) { Copo(r.nextFloat() * 1280f, r.nextFloat() * 720f, rmin + r.nextFloat() * (rmax - rmin), op * (0.6f + 0.4f * r.nextFloat())) }, vuelta, meneo, suave, color)
        }
        listOf(
            capa(1, 90, 0.8f, 1.5f, 0.45f, 24f, 6f),
            capa(2, 45, 1.8f, 2.6f, 0.6f, 15f, 5f),
            capa(3, 9, 4f, 6.5f, 0.22f, 12f, 4f, suave = true, color = Color(0xFFE8E4FF)),
        )
    }
    // Los degradados de los copos grandes se arman una vez (no en cada cuadro): menos basura que
    // recoger y la tele no se detiene a limpiar mientras te mueves.
    androidx.compose.foundation.layout.Spacer(
        modifier.fillMaxSize().graphicsLayer().drawWithCache {
            val k = size.width / 1280f
            val brochas = capas.map { c ->
                if (!c.suave) emptyList()
                else c.copos.map { p ->
                    Brush.radialGradient(0f to c.color.copy(alpha = p.alfa), 1f to Color.Transparent, center = Offset.Zero, radius = p.r * 1.8f * k)
                }
            }
            onDrawBehind {
                // El reloj de la animación solo pide el siguiente cuadro; la posición sale de la hora del
                // aparato, así que al volver de una película la nieve sigue donde iba (no vuelve a empezar).
                reloj?.value
                val hora = if (pausa[1] > 0L) pausa[1] else android.os.SystemClock.uptimeMillis()
                val t = ((hora - pausa[0]).coerceAtLeast(0L) % 120_000L) / 1000f
                capas.forEachIndexed { ci, c ->
                    val baja = (t / c.vuelta % 1f) * 720f
                    val mece = 10f * sin(t / c.meneo * 2 * PI).toFloat()
                    c.copos.forEachIndexed { pi, p ->
                        val y = (p.y + baja) % 720f
                        val cx = (p.x + mece) * k
                        val cy = y * k
                        if (c.suave) translate(cx, cy) { drawCircle(brochas[ci][pi], p.r * 1.8f * k, Offset.Zero) }
                        else drawCircle(c.color, p.r * k, Offset(cx, cy), alpha = p.alfa)
                    }
                }
            }
        }
    )
}
