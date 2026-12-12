package com.fitotv.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.fitotv.R

/**
 * El logo de SAGA+: «S Λ G Λ» con la letra Jost (las Λ son la A sin la rayita) y el + en degradado de
 * aurora (aqua a lila) con su brillo detrás. Se dibuja con los trazos exactos, así se ve nítido a cualquier
 * tamaño. Las medidas van en las unidades de la letra (alto 754, la línea de base en 739).
 */
data class SagaEstado(
    /** La S y la G (opacidad). */
    val letras: Float = 1f,
    /** La primera Λ: se levanta desde abajo (0 a 1). */
    val lambda1: Float = 1f,
    /** La segunda Λ. */
    val lambda2: Float = 1f,
    /** El + (opacidad; al aparecer crece de 0.92 a 1). */
    val mas: Float = 1f,
    /** El brillo de aurora detrás del +. */
    val brillo: Float = 0.8f,
    val brilloEscala: Float = 1f,
)

object SagaTrazos {
    const val ANCHO = 3340f
    const val ALTO = 754f
    const val BASE = 739f
    /** Dónde va el + (esquina de abajo a la izquierda), su lado y su grosor. */
    const val MAS_X = 3040f
    const val MAS_Y = 400f
    const val MAS_LADO = 300f
    val s: Path by lazy { PathParser().parsePathString("M124 226 36 164Q59 116 98.5 75.0Q138 34 190.5 9.5Q243 -15 304 -15Q349 -15 390.5 -0.5Q432 14 465.0 40.5Q498 67 517.5 106.0Q537 145 537 194Q537 240 521.0 274.5Q505 309 479.5 334.0Q454 359 422.5 376.0Q391 393 359 404Q303 424 268.0 443.0Q233 462 216.5 483.5Q200 505 200 532Q200 562 223.0 584.5Q246 607 295 607Q330 607 356.5 593.5Q383 580 403.0 557.5Q423 535 437 509L532 563Q515 600 483.0 634.0Q451 668 405.0 690.5Q359 713 297 713Q234 713 184.5 689.0Q135 665 106.0 622.5Q77 580 77 524Q77 475 96.0 440.5Q115 406 144.0 382.5Q173 359 205.0 343.5Q237 328 263 319Q307 303 341.0 286.5Q375 270 393.5 246.5Q412 223 412 185Q412 143 382.0 117.0Q352 91 304 91Q265 91 232.5 108.0Q200 125 173.5 155.0Q147 185 124 226Z").toPath() }
    val g: Path by lazy { PathParser().parsePathString("M411 266H626Q617 231 599.0 200.0Q581 169 554.0 145.0Q527 121 490.0 108.0Q453 95 406 95Q337 95 282.0 127.0Q227 159 195.0 216.5Q163 274 163 350Q163 427 195.5 483.5Q228 540 283.5 571.5Q339 603 406 603Q479 603 530.5 573.0Q582 543 611 493L707 557Q676 606 632.0 640.5Q588 675 531.5 694.0Q475 713 406 713Q327 713 260.0 686.5Q193 660 143.0 611.5Q93 563 65.5 496.5Q38 430 38 350Q38 270 65.0 203.0Q92 136 141.5 87.0Q191 38 258.0 11.5Q325 -15 404 -15Q488 -15 553.0 15.5Q618 46 662.0 99.0Q706 152 728.0 220.5Q750 289 748 366H411Z").toPath() }
    val lambda: Path by lazy { PathParser().parsePathString("M3 0L345 739L688 0L554 0L345 470L136 0Z").toPath() }
    val mas: Path by lazy { PathParser().parsePathString("M3040 510.0H3150.0V400H3230.0V510.0H3340V590.0H3230.0V700H3150.0V590.0H3040Z").toPath() }
    /** El + solo, con su esquina en el origen (para la marca chica). */
    val masSolo: Path by lazy { PathParser().parsePathString("M0 110.0H110.0V0H190.0V110.0H300V190.0H190.0V300H110.0V190.0H0Z").toPath() }
    val blanco = Color(0xFFEAF0FA)
    val aurora = listOf(Color(0xFFA8F5E8), Color(0xFF6FE3D0), Color(0xFF8E9CFF))
}

private fun brochaMas(x: Float, y: Float): Brush = Brush.linearGradient(
    0f to SagaTrazos.aurora[0], 0.45f to SagaTrazos.aurora[1], 1f to SagaTrazos.aurora[2],
    start = Offset(x, y + SagaTrazos.MAS_LADO), end = Offset(x + SagaTrazos.MAS_LADO, y),
)

/** El brillo del + (una imagen ya difuminada): [cx], [cy] es el centro del + en la pantalla y [lado], el lado del + en pantalla. */
private fun DrawScope.brilloMas(img: ImageBitmap, cx: Float, cy: Float, lado: Float, alfa: Float, escala: Float) {
    if (alfa <= 0.01f) return
    val d = (lado * 1.8f * escala).toInt().coerceAtLeast(2)
    drawImage(img, dstOffset = IntOffset((cx - d / 2f).toInt(), (cy - d / 2f).toInt()), dstSize = IntSize(d, d), alpha = alfa.coerceIn(0f, 1f))
}

/** Dibuja la palabra completa con su esquina de arriba a la izquierda en [ox], [oy] y [k] puntos por unidad de la letra. */
fun DrawScope.dibujarSaga(e: SagaEstado, brillo: ImageBitmap?, k: Float, ox: Float = 0f, oy: Float = 0f) {
    val T = SagaTrazos
    val cx = ox + (T.MAS_X + T.MAS_LADO / 2f) * k
    val cy = oy + (T.BASE - (T.MAS_Y + T.MAS_LADO / 2f)) * k
    if (brillo != null) brilloMas(brillo, cx, cy, T.MAS_LADO * k, e.brillo, e.brilloEscala)
    withTransform({
        translate(ox, oy + T.BASE * k)
        scale(k, -k, pivot = Offset.Zero)
    }) {
        val letras = e.letras.coerceIn(0f, 1f)
        if (letras > 0f) {
            withTransform({ translate(-36f, 0f) }) { drawPath(T.s, T.blanco, alpha = letras) }
            withTransform({ translate(1518f, 0f) }) { drawPath(T.g, T.blanco, alpha = letras) }
        }
        lambdaQueSube(683f, e.lambda1)
        lambdaQueSube(2448f, e.lambda2)
        val m = e.mas.coerceIn(0f, 1f)
        if (m > 0f) {
            val esc = 0.92f + 0.08f * m
            val pc = Offset(T.MAS_X + T.MAS_LADO / 2f, T.MAS_Y + T.MAS_LADO / 2f)
            withTransform({ scale(esc, esc, pivot = pc) }) { drawPath(T.mas, brochaMas(T.MAS_X, T.MAS_Y), alpha = m) }
        }
    }
}

private fun DrawScope.lambdaQueSube(x: Float, p: Float) {
    val v = p.coerceIn(0f, 1f)
    if (v <= 0f) return
    withTransform({
        translate(x, 0f)
        scale(1f, 0.15f + 0.85f * v, pivot = Offset.Zero)
    }) { drawPath(SagaTrazos.lambda, SagaTrazos.blanco, alpha = (v * 1.6f).coerceAtMost(1f)) }
}

/** La palabra SAGA+; [alto] es el alto total del logo (la letra mide 0.93 de eso). */
@Composable
fun LogoSaga(alto: Dp, modifier: Modifier = Modifier, estado: SagaEstado = SagaEstado()) {
    val brillo = ImageBitmap.imageResource(R.drawable.saga_brillo)
    Canvas(modifier.size(alto * (SagaTrazos.ANCHO / SagaTrazos.ALTO), alto)) {
        dibujarSaga(estado, brillo, size.height / SagaTrazos.ALTO)
    }
}

/** La marca chica: la Λ con su + (para el riel, la ventana de actualizar y lugares cuadrados). */
@Composable
fun MarcaSaga(lado: Dp, modifier: Modifier = Modifier, mas: Float = 1f, brilloAlfa: Float = 0.8f) {
    val brillo = ImageBitmap.imageResource(R.drawable.saga_brillo)
    Canvas(modifier.size(lado)) {
        val T = SagaTrazos
        val mx = 589f
        val ancho = mx + T.MAS_LADO
        val k = size.width * 0.7f / ancho
        val ox = (size.width - ancho * k) / 2f
        val oy = (size.height - T.BASE * k) / 2f + size.height * 0.02f
        val cx = ox + (mx + T.MAS_LADO / 2f) * k
        val cy = oy + (T.BASE - (T.MAS_Y + T.MAS_LADO / 2f)) * k
        brilloMas(brillo, cx, cy, T.MAS_LADO * k, brilloAlfa, 1f)
        withTransform({
            translate(ox, oy + T.BASE * k)
            scale(k, -k, pivot = Offset.Zero)
        }) {
            withTransform({ translate(-3f, 0f) }) { drawPath(T.lambda, T.blanco) }
            withTransform({ translate(mx, T.MAS_Y) }) { drawPath(T.masSolo, brochaMas(0f, 0f), alpha = mas.coerceIn(0f, 1f)) }
        }
    }
}
