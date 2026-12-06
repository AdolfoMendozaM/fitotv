package com.fitotv.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitotv.ui.AppViewModel
import com.fitotv.sound.Sfx
import com.fitotv.ui.components.Ico
import com.fitotv.ui.components.Icons
import com.fitotv.ui.components.PrimaryButton
import com.fitotv.ui.theme.Fc
import com.fitotv.ui.theme.T

// ---------------------------------------------------------------------------
// Recorrido de la app: 10 pasos sobre cómo se ve cada pantalla, con una luz sobre la parte de la que
// habla y lo demás oscuro. Sale una vez al entrar a Inicio por primera vez; se vuelve a ver en Ajustes.
// Los canales y títulos de los dibujos son inventados.
// ---------------------------------------------------------------------------

private class Paso(
    val titulo: String,
    val texto: String,
    val pantalla: Int,
    /** La parte iluminada: x, y, ancho, alto y redondeo (en la medida de la pantalla, 1280 × 720). */
    val luz: List<Int>?,
    /** Dónde va la tarjeta: x, y y ancho. */
    val tarjeta: List<Int>,
)

private const val P_INICIO = 0
private const val P_FICHA = 1
private const val P_TV = 2
private const val P_CANAL = 3
private const val P_PELI = 4
private const val P_AJUSTES = 5
private const val P_INICIO_ABAJO = 6
private const val P_LATERAL = 7
private const val P_CATALOGO = 8

private val pasos = listOf(
    Paso("El menú", "Con ◀ desde la orilla se abre: Inicio, TV, Recientes, Películas, Series y Buscar. Tu avatar, hasta arriba, cambia de perfil. ▶ te regresa a donde estabas.", P_INICIO, listOf(10, 18, 68, 500, 20), listOf(110, 250, 500)),
    Paso("Tus listas", "Arriba cambias entre las listas que te dejó Fito. Se quedan fijas aunque bajes.", P_INICIO, listOf(450, 12, 384, 58, 29), listOf(500, 96, 500)),
    Paso("Novedades", "◀ ▶ pasa de una a otra; en la primera, ◀ abre el menú. En un evento que no empieza, OK te avisa cuando empiece (otro OK lo quita).", P_INICIO, listOf(92, 74, 1144, 232, 28), listOf(600, 330, 580)),
    Paso("Top 10", "Lo más visto por tu familia esta semana y, para completar, lo que es tendencia. Está en Inicio, Películas y Series; en Películas y Series, arriba te dice por qué está en el Top.", P_INICIO, listOf(92, 434, 1144, 272, 22), listOf(620, 92, 560)),
    Paso("Películas y Series", "Junto al título, el botón «Todo · categorías» abre todas las categorías por la derecha: OK elige una y Atrás cierra. Con ▲ desde el Top 10 llegas a él.", P_CATALOGO, listOf(282, 46, 196, 40, 20), listOf(560, 130, 600)),
    Paso("Las portadas", "Detente sobre una: se abre a lo ancho y a los 2 segundos empieza su avance. OK abre su ficha.", P_INICIO_ABAJO, listOf(92, 330, 440, 300, 20), listOf(640, 120, 540)),
    Paso("La ficha", "Reproducir (o Continuar), Desde el inicio y Mi lista: lo que guardes sale en Inicio para verlo después.", P_FICHA, listOf(92, 424, 660, 72, 28), listOf(660, 500, 560)),
    Paso("Grupos y Favoritos", "Desde la guía, ▲ sube a Grupos y Favoritos. Con la ★ de arriba guardas el canal en Favoritos.", P_TV, listOf(92, 270, 760, 58, 16), listOf(600, 420, 560)),
    Paso("La guía", "Cada canal con lo que pasa ahora, cuánto le queda y lo que sigue. ▲ ▼ recorre los canales. En la Fuente, el primer OK lo ve en el cuadro de arriba y el segundo en grande. «Corregir guía» si no coincide.", P_TV, listOf(92, 330, 1144, 382, 20), listOf(640, 40, 560)),
    Paso("Viendo un canal", "▲ ▼ te enseña el canal de arriba o de abajo sin cambiar (en el orden de tu lista): OK cambia y Atrás regresa. OK abre la tarjeta con Guía, Idioma y subtítulos, Favorito y Corregir guía. CH+ / CH− y los números cambian directo.", P_CANAL, listOf(84, 460, 1112, 244, 30), listOf(620, 48, 600)),
    Paso("La guía de lado", "Viendo un canal, ◀ la abre: lo que pasa en los demás canales y lo que sigue. ▶ pasa a Recientes; OK cambia de canal y Atrás la cierra.", P_LATERAL, listOf(0, 0, 520, 720, 0), listOf(620, 220, 560)),
    Paso("Viendo una película", "OK muestra los controles y otro OK pausa. ▲ sube a la barra: ◀ ▶ mueven 10 s (déjalo presionado para seguir). ▼ baja a Episodios e Idioma. Al acabar, sale el siguiente.", P_PELI, listOf(36, 488, 1208, 208, 28), listOf(620, 48, 600)),
    Paso("Ajustes", "Si tu tele va lenta, apaga Animaciones. Aquí vuelves a ver este recorrido y los atajos del control.", P_AJUSTES, listOf(92, 300, 744, 68, 20), listOf(660, 400, 540)),
)

@Composable
fun RecorridoScreen(vm: AppViewModel) {
    var paso by remember { mutableIntStateOf(0) }
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
    fun terminar() = vm.terminarRecorrido()
    BackHandler { terminar() }
    Box(
        Modifier
            .fillMaxSize()
            .background(Fc.Noche)
            .focusRequester(fr)
            .focusable()
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.DirectionRight -> {
                        if (paso < pasos.lastIndex) { paso += 1; vm.sounds.play(Sfx.STEP) } else terminar()
                        true
                    }
                    Key.DirectionLeft -> {
                        if (paso > 0) { paso -= 1; vm.sounds.play(Sfx.TICK) }
                        true
                    }
                    else -> false
                }
            }
    ) {
        Crossfade(targetState = paso, animationSpec = tween(if (com.fitotv.ui.components.LocalMotion.current) 260 else 0), label = "recorrido") { i ->
            val p = pasos[i]
            Box(Modifier.fillMaxSize()) {
                when (p.pantalla) {
                    P_INICIO -> DibujoInicio()
                    P_INICIO_ABAJO -> DibujoInicioAbajo()
                    P_FICHA -> DibujoFicha()
                    P_TV -> DibujoTv()
                    P_CANAL -> DibujoCanal()
                    P_LATERAL -> DibujoLateral()
                    P_CATALOGO -> DibujoCatalogo()
                    P_PELI -> DibujoPelicula()
                    else -> DibujoAjustes()
                }
                Luz(p.luz)
                Tarjeta(p, i)
            }
        }
    }
}

/** Oscurece todo menos la parte de la que habla el paso (con su orilla turquesa). */
@Composable
private fun Luz(luz: List<Int>?) {
    Canvas(Modifier.fillMaxSize()) {
        val k = size.width / 1280f
        val velo = Color(0xBD050412)
        if (luz == null) {
            drawRect(velo)
            return@Canvas
        }
        val (x, y, w, h, r) = luz.map { it * k }
        val hueco = RoundRect(x, y, x + w, y + h, CornerRadius(r, r))
        val p = Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(androidx.compose.ui.geometry.Rect(0f, 0f, size.width, size.height))
            addRoundRect(hueco)
        }
        drawPath(p, velo)
        drawRoundRect(Fc.Menta, Offset(x, y), Size(w, h), CornerRadius(r, r), style = Stroke(3.dp.toPx()))
    }
}

@Composable
private fun Tarjeta(p: Paso, i: Int) {
    val (x, y, w) = p.tarjeta
    Column(
        Modifier
            .offset(x.dp, y.dp)
            .width(w.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Fc.S3)
            .border(1.dp, Fc.Line3, RoundedCornerShape(20.dp))
            .padding(horizontal = 24.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            pasos.indices.forEach { j ->
                Box(Modifier.size(if (j == i) 24.dp else 9.dp, 9.dp).clip(RoundedCornerShape(5.dp)).background(if (j == i) Fc.Menta else Fc.Line3))
            }
            Box(Modifier.weight(1f))
            T("${i + 1} de ${pasos.size}", size = 14.sp, color = Fc.Muted)
        }
        T(p.titulo, size = 28.sp, display = true)
        T(p.texto, size = 17.sp, color = Fc.Muted2, maxLines = 5, lineHeight = 25.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
            Tecla("OK"); T(if (i < pasos.lastIndex) "sigue" else "terminar", size = 14.sp, color = Fc.Muted)
            if (i > 0) { Tecla("◀"); T("anterior", size = 14.sp, color = Fc.Muted) }
            Tecla("Atrás"); T("salta el recorrido", size = 14.sp, color = Fc.Muted)
        }
    }
}

@Composable
private fun Tecla(t: String) {
    Box(
        Modifier.height(28.dp).clip(RoundedCornerShape(7.dp)).background(Fc.Noche).border(1.dp, Fc.Line3, RoundedCornerShape(7.dp)).padding(horizontal = 9.dp),
        contentAlignment = Alignment.Center,
    ) { T(t, size = 13.sp, weight = FontWeight.Bold) }
}

// ----- Los dibujos de cada pantalla (a la medida real: 1280 × 720) -----

@Composable
private fun BoxScope.Riel() {
    Box(Modifier.offset(24.dp, 36.dp).size(36.dp).clip(CircleShape).background(Fc.Menta))
    listOf(Icons.HOME, Icons.CONTROL, Icons.CLOCK, Icons.CLAP, Icons.SEASONS, Icons.SEARCH, Icons.SETTINGS).forEachIndexed { i, ic ->
        Box(Modifier.offset(28.dp, (120 + i * 56).dp)) { Ico(ic, 28.dp, if (i == 0) Fc.Text else Fc.Dim) }
    }
}

@Composable
private fun BoxScope.Listas() {
    Row(
        Modifier.offset(460.dp, 20.dp).height(48.dp).clip(RoundedCornerShape(24.dp)).background(Fc.S1).border(1.dp, Fc.Line2, RoundedCornerShape(24.dp)).padding(5.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.fillMaxHeight().clip(RoundedCornerShape(19.dp)).background(Fc.Text).padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
            T("Fuente Autorizada", size = 15.sp, weight = FontWeight.Bold, color = Fc.Noche)
        }
        Box(Modifier.fillMaxHeight().padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
            T("Deportes por Evento", size = 15.sp, weight = FontWeight.Bold, color = Fc.Muted2)
        }
    }
}

private val colores = listOf(Color(0xFF5B3FD6), Color(0xFF1F8F86), Color(0xFFC23C82), Color(0xFF2E6A8F), Color(0xFF8A3FA0), Color(0xFF4C35B5))

/** Una tira de «Viste hace poco»: el nombre del canal (en lugar del logo) y lo que pasa. */
@Composable
private fun TiraDibujo(canal: String, ahora: String, color: Color, x: Int, y: Int) {
    Row(
        Modifier.offset(x.dp, y.dp).size(300.dp, 76.dp).clip(RoundedCornerShape(16.dp)).background(Fc.S2).border(1.dp, Fc.Line2, RoundedCornerShape(16.dp)).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(12.dp)).background(color), contentAlignment = Alignment.Center) {
            T(canal.take(2).uppercase(), size = 16.sp, weight = FontWeight.ExtraBold, color = Color.White)
        }
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            T(canal, size = 15.sp, weight = FontWeight.Bold)
            T(ahora, size = 13.sp, color = Fc.Muted2, maxLines = 1)
            Box(Modifier.size(120.dp, 4.dp).clip(RoundedCornerShape(2.dp)).background(Fc.Track)) { Box(Modifier.fillMaxWidth(0.6f).fillMaxHeight().background(Fc.Menta)) }
        }
    }
}

/** Una portada inventada con su título abajo (en la app va el logo del título y sus datos). */
@Composable
private fun PortadaDibujo(titulo: String, color: Color, w: Int, h: Int, etiqueta: String? = null) {
    Box(Modifier.size(w.dp, h.dp).clip(RoundedCornerShape(12.dp)).background(Brush.verticalGradient(listOf(color, Color(0xFF0B0A24))))) {
        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp, start = 8.dp, end = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (etiqueta != null) Box(Modifier.clip(RoundedCornerShape(5.dp)).background(Color(0xF0F5F7FF)).padding(horizontal = 7.dp, vertical = 2.dp)) {
                T(etiqueta, size = 10.sp, weight = FontWeight.ExtraBold, color = Fc.Noche)
            }
            T(titulo, size = (w / 9).sp, display = true, maxLines = 2, align = androidx.compose.ui.text.style.TextAlign.Center, lineHeight = (w / 8.5).sp)
        }
    }
}

private val TOP_DIBUJO = listOf(
    Triple("Vuelo nocturno", Color(0xFF5B4BD6), "Recién agregada"),
    Triple("Marea alta", Color(0xFF2E8FB8), null),
    Triple("La última función", Color(0xFFB83A6B), null),
    Triple("Tres veranos", Color(0xFFD98A2B), null),
    Triple("Casa del lago", Color(0xFF4E9A5B), null),
)

@Composable
private fun DibujoInicio() {
    Box(Modifier.fillMaxSize()) {
        Riel()
        Listas()
        // Novedades
        Box(Modifier.offset(104.dp, 86.dp).size(1120.dp, 208.dp).clip(RoundedCornerShape(24.dp)).background(Brush.horizontalGradient(listOf(Color(0xFF0B0A24), Color(0xFF3B2A86), Color(0xFFC2547A), Color(0xFFF2A65A))))) {
            Column(Modifier.offset(32.dp, 34.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.clip(RoundedCornerShape(12.dp)).background(Fc.Text).padding(horizontal = 12.dp, vertical = 4.dp)) { T("Novedades · Recién agregada", size = 13.sp, weight = FontWeight.ExtraBold, color = Fc.Noche) }
                T("Marea alta", size = 42.sp, display = true)
                T("Película · 2026 · Drama · 1 h 52 min", size = 15.sp, color = Fc.Muted2)
            }
        }
        Row(Modifier.offset(600.dp, 300.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            repeat(6) { Box(Modifier.size(if (it == 0) 22.dp else 7.dp, 7.dp).clip(RoundedCornerShape(4.dp)).background(if (it == 0) Fc.Text else Fc.Line3)) }
        }
        T("Viste hace poco", size = 22.sp, display = true, modifier = Modifier.offset(104.dp, 316.dp))
        TiraDibujo("Canal Faro", "Ahora: Mesa de análisis", colores[0], 104, 352)
        TiraDibujo("Ola 7", "Ahora: Gol a gol", colores[1], 418, 352)
        TiraDibujo("Cine Norte", "Ahora: La última función", colores[2], 732, 352)
        // Top 10 en FitoTV
        Row(Modifier.offset(104.dp, 446.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            T("Top 10 películas en FitoTV", size = 22.sp, display = true)
            T("Lo más visto por tu familia y tendencias", size = 14.sp, color = Fc.Muted, modifier = Modifier.padding(bottom = 2.dp))
        }
        Row(Modifier.offset(104.dp, 490.dp).wrapContentWidth(Alignment.Start, unbounded = true), horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.Bottom) {
            TOP_DIBUJO.forEachIndexed { i, (t, c, e) ->
                Row(verticalAlignment = Alignment.Bottom) {
                    NumeroTop(i + 1, 196.dp)
                    PortadaDibujo(t, c, 130, 196, e)
                }
            }
        }
    }
}

/** Películas: el título con el botón de categorías, la foto del que tienes enfrente y el Top 10. */
@Composable
private fun DibujoCatalogo() {
    Box(Modifier.fillMaxSize()) {
        // La foto (inventada) arriba a la derecha, que se desvanece hacia la izquierda y hacia abajo.
        Box(Modifier.offset(380.dp, 0.dp).size(900.dp, 520.dp).background(Brush.verticalGradient(listOf(Color(0xFF1B2A5C), Color(0xFFC2547A), Color(0xFFF7C27A)))))
        Box(Modifier.offset(380.dp, 0.dp).size(900.dp, 520.dp).background(Brush.horizontalGradient(0f to Fc.Noche, 0.3f to Color(0xD10B0A24), 0.65f to Color(0x260B0A24), 1f to Color(0x000B0A24))))
        Box(Modifier.offset(380.dp, 0.dp).size(900.dp, 520.dp).background(Brush.verticalGradient(0.4f to Color(0x000B0A24), 0.62f to Color(0xB30B0A24), 0.82f to Fc.Noche)))
        Riel()
        Row(Modifier.offset(104.dp, 40.dp).height(52.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            T("Películas", size = 40.sp, display = true)
            Row(
                Modifier.height(32.dp).clip(RoundedCornerShape(16.dp)).background(Color(0x8C0B0A24)).border(1.5.dp, Fc.Line3, RoundedCornerShape(16.dp)).padding(horizontal = 11.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Ico(Icons.GRID, 13.dp, Fc.Text)
                T("Todo", size = 13.5.sp, weight = FontWeight.ExtraBold)
                T("· categorías", size = 13.5.sp, weight = FontWeight.SemiBold, color = Fc.Muted)
                Ico(Icons.CHEVRON_DOWN, 13.dp, Fc.Text)
            }
        }
        Column(Modifier.offset(104.dp, 112.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            T("Marea alta", size = 40.sp, display = true, color = Color(0xFFF2C14E))
            T("2026 · Drama · 1 h 52 min", size = 14.sp, color = Fc.Muted2)
            Box(Modifier.clip(RoundedCornerShape(15.dp)).background(Fc.MentaSoft).padding(horizontal = 12.dp, vertical = 5.dp)) {
                T("La vieron 4 de tu familia esta semana", size = 13.sp, weight = FontWeight.ExtraBold, color = Fc.Menta)
            }
        }
        T("Top 10 en FitoTV", size = 21.sp, display = true, modifier = Modifier.offset(104.dp, 300.dp))
        Row(Modifier.offset(104.dp, 340.dp).wrapContentWidth(Alignment.Start, unbounded = true), horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.Bottom) {
            TOP_DIBUJO.forEachIndexed { i, (t, c, e) ->
                Row(verticalAlignment = Alignment.Bottom) { NumeroTop(i + 1, 196.dp); PortadaDibujo(t, c, 130, 196, e) }
            }
        }
    }
}

/** Inicio más abajo: el Top 10 arriba y «Películas recién añadidas» con la portada abierta. */
@Composable
private fun DibujoInicioAbajo() {
    Box(Modifier.fillMaxSize()) {
        Riel()
        Listas()
        T("Top 10 películas en FitoTV", size = 22.sp, display = true, modifier = Modifier.offset(104.dp, 92.dp))
        Row(Modifier.offset(104.dp, 128.dp).height(150.dp).wrapContentWidth(Alignment.Start, unbounded = true), horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.Bottom) {
            TOP_DIBUJO.forEachIndexed { i, (t, c, _) ->
                Row(verticalAlignment = Alignment.Bottom) { NumeroTop(i + 1, 150.dp); PortadaDibujo(t, c, 100, 150) }
            }
        }
        T("Películas recién añadidas", size = 22.sp, display = true, modifier = Modifier.offset(104.dp, 300.dp))
        Row(Modifier.offset(104.dp, 342.dp).wrapContentWidth(Alignment.Start, unbounded = true), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            // La portada enfocada, abierta a lo ancho con su foto, logo, datos y de qué trata.
            Box(Modifier.size(416.dp, 276.dp).clip(RoundedCornerShape(16.dp)).background(Brush.linearGradient(listOf(Color(0xFF2E8FB8), Color(0xFF0F3B5C)))).border(3.dp, Fc.Text, RoundedCornerShape(16.dp))) {
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xE6060516), 0.8f to Color(0x00060516))))
                Column(Modifier.align(Alignment.BottomStart).padding(18.dp).width(300.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Box(Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xF0F5F7FF)).padding(horizontal = 8.dp, vertical = 3.dp)) { T("Recién agregada", size = 12.sp, weight = FontWeight.ExtraBold, color = Fc.Noche) }
                    T("Marea alta", size = 26.sp, display = true)
                    T("2026  |  1 h 52 min  |  Drama", size = 13.sp, color = Color(0xFFECE8FF))
                    T("Una familia regresa al puerto donde todo empezó.", size = 12.5.sp, color = Fc.Muted2, maxLines = 2)
                }
            }
            listOf(colores[3], colores[4], colores[5], colores[1]).forEachIndexed { i, c ->
                PortadaDibujo(listOf("Noches de puerto", "El faro del norte", "Tres veranos", "Casa del lago")[i], c, 150, 225)
            }
        }
    }
}

@Composable
private fun DibujoFicha() {
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF8A3FA0), Color(0xFF2E6A8F))))) {
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Fc.Noche, 0.45f to Fc.Noche, 0.8f to Color(0x330B0A24))))
        Column(Modifier.offset(104.dp, 150.dp).width(620.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            T("La casa del faro", size = 44.sp, display = true)
            T("2025 · 1 h 48 min · Drama", size = 18.sp, color = Fc.Muted2)
            T("Una familia regresa al pueblo donde todo empezó.", size = 18.sp, color = Fc.Muted, maxLines = 2)
        }
        Row(Modifier.offset(104.dp, 436.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Boton("Reproducir", Icons.PLAY, true)
            Boton("Desde el inicio", Icons.RESTART, false)
            Boton("Mi lista", Icons.PLUS, false)
        }
    }
}

@Composable
private fun Boton(t: String, ic: String, on: Boolean) {
    Row(
        Modifier.height(48.dp).clip(RoundedCornerShape(24.dp)).background(if (on) Fc.Text else Fc.S3).padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Ico(ic, 18.dp, if (on) Fc.Noche else Fc.Text, fill = ic == Icons.PLAY)
        T(t, size = 16.sp, weight = FontWeight.Bold, color = if (on) Fc.Noche else Fc.Text)
    }
}

/** Una tarjeta de la guía de TV («Ahora y después»). */
@Composable
private fun TarjetaGuia(canal: String, num: String, ahora: String, horas: String, despues: String, avance: Float, foco: Boolean, desc: String? = null) {
    Row(Modifier.height(if (foco) 104.dp else 62.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.width(118.dp).fillMaxHeight().clip(RoundedCornerShape(14.dp)).background(Fc.S1), contentAlignment = Alignment.Center) {
            T(canal.uppercase(), size = 13.sp, weight = FontWeight.ExtraBold, letterSpacing = 1.sp)
        }
        Box(
            Modifier.width(1000.dp).fillMaxHeight().clip(RoundedCornerShape(14.dp))
                .background(if (foco) Brush.horizontalGradient(listOf(Color(0xFF6A4BF0), Color(0xFF4C35B5), Color(0xFF2A1F70))) else Brush.horizontalGradient(listOf(Color(0xFF1F1B58), Color(0xFF17143F))))
                .border(if (foco) 3.dp else 1.dp, if (foco) Fc.Text else Fc.Line2, RoundedCornerShape(14.dp))
        ) {
            Row(Modifier.fillMaxSize().padding(horizontal = 22.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                if (!foco) T(num, size = 17.sp, display = true, color = Fc.Num, modifier = Modifier.width(44.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    T(ahora, size = if (foco) 21.sp else 17.sp, weight = FontWeight.ExtraBold, display = foco)
                    T(horas, size = 13.sp, weight = FontWeight.SemiBold, color = if (foco) Color(0xFFECE8FF) else Fc.Muted2)
                    if (desc != null) T(desc, size = 13.sp, color = Color(0xFFE4DEFF), maxLines = 1)
                }
                Row(Modifier.width(270.dp).fillMaxHeight().padding(vertical = 10.dp)) {
                    Box(Modifier.width(1.dp).fillMaxHeight().background(if (foco) Color(0x38FFFFFF) else Fc.Line2))
                    Column(Modifier.padding(start = 18.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
                        T("DESPUÉS", size = 11.sp, weight = FontWeight.ExtraBold, letterSpacing = 1.2.sp, color = if (foco) Color(0xFFECE8FF) else Fc.Dim)
                        T(despues, size = 14.5.sp, weight = FontWeight.Bold, color = if (foco) Color.White else Fc.Muted2)
                    }
                }
            }
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(if (foco) 5.dp else 3.dp).background(Color(0x2E7C5CFF))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(avance).background(if (foco) Color.White else Fc.Menta))
            }
        }
    }
}

@Composable
private fun DibujoTv() {
    Box(Modifier.fillMaxSize()) {
        Riel()
        Listas()
        Column(Modifier.offset(104.dp, 84.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                T("128", size = 26.sp, display = true, color = Fc.Num)
                T("CINE NORTE", size = 14.sp, weight = FontWeight.ExtraBold, letterSpacing = 1.5.sp)
            }
            T("La última función", size = 32.sp, display = true)
            T("Ahora, 23:00 a 23:35 · quedan 4 min", size = 14.sp, color = Fc.Muted2)
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Boton("Ver ahora", Icons.PLAY, false)
                Boton("Corregir guía", Icons.GUIDE_FIX, false)
            }
        }
        Box(Modifier.offset(912.dp, 84.dp).size(320.dp, 172.dp).clip(RoundedCornerShape(18.dp)).background(Fc.S3), contentAlignment = Alignment.Center) {
            T("CINE NORTE", size = 18.sp, weight = FontWeight.ExtraBold, letterSpacing = 2.sp)
        }
        Row(Modifier.offset(104.dp, 278.dp).height(40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Fijo("Grupos", Icons.GRID)
            Fijo("Favoritos", Icons.STAR)
            Box(Modifier.padding(horizontal = 4.dp).size(1.dp, 26.dp).background(Fc.Line3))
            listOf("TV abierta", "Deportes", "Cinema", "Infantil", "Música").forEach { g ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    T(g, size = 16.sp, weight = if (g == "Cinema") FontWeight.Bold else FontWeight.SemiBold, color = if (g == "Cinema") Fc.Text else Fc.Muted)
                    if (g == "Cinema") Box(Modifier.padding(top = 3.dp).size(56.dp, 3.dp).clip(RoundedCornerShape(2.dp)).background(Fc.Menta))
                }
            }
        }
        Column(Modifier.offset(104.dp, 340.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            TarjetaGuia("Faro", "12", "Mesa de análisis", "23:00 a 00:00 · quedan 29 min", "Deporte total", 0.52f, false)
            TarjetaGuia("Cine Norte", "128", "La última función", "23:00 a 23:35 · quedan 4 min", "Noches de puerto", 0.88f, true, "Un proyeccionista se niega a cerrar el último cine del pueblo.")
            TarjetaGuia("Ola 7", "7", "Gol a gol", "23:15 a 23:50 · quedan 19 min", "Resumen de la jornada", 0.46f, false)
            TarjetaGuia("Ritmo", "233", "Ritmo en vivo", "23:28 a 00:20 · quedan 49 min", "Clásicos", 0.06f, false)
        }
    }
}

@Composable
private fun Fijo(t: String, ic: String) {
    Row(
        Modifier.height(40.dp).border(1.5.dp, Fc.Line3, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (ic == Icons.STAR) Ico(ic, 15.dp, Fc.Menta, fill = true) else Ico(ic, 15.dp, Fc.Text)
        T(t, size = 15.sp, weight = FontWeight.Bold)
    }
}

@Composable
private fun DibujoCanal() {
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF1F8F86), Color(0xFF2E6A8F), Fc.Noche)))) {
        // ▲: el canal de arriba asomándose (se consulta sin cambiar).
        Row(
            Modifier.offset(96.dp, 470.dp).height(40.dp).clip(RoundedCornerShape(20.dp)).background(Color(0xB30B0A24)).padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Flecha(true)
            T("6 · Canal Faro · Mesa de análisis", size = 14.sp, weight = FontWeight.SemiBold, color = Fc.Muted2)
        }
        // La tarjeta de dos pisos: arriba qué ves, abajo qué puedes hacer.
        Column(
            Modifier.offset(96.dp, 520.dp).size(1088.dp, 172.dp).clip(RoundedCornerShape(28.dp)).background(Color(0xE60B0A24)).border(1.dp, Fc.Line2, RoundedCornerShape(28.dp)).padding(horizontal = 28.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                Box(Modifier.size(92.dp, 60.dp).clip(RoundedCornerShape(14.dp)).background(Fc.S3), contentAlignment = Alignment.Center) { T("OLA 7", size = 15.sp, weight = FontWeight.ExtraBold) }
                T("7", size = 30.sp, display = true, color = Fc.Num)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    T("Gol a gol", size = 26.sp, display = true)
                    T("Deportes · en vivo", size = 14.sp, color = Fc.Muted2)
                }
                Column(Modifier.width(280.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row { T("23:15", size = 13.sp, color = Fc.Muted2); Box(Modifier.weight(1f)); T("quedan 19 min", size = 13.sp, weight = FontWeight.Bold, color = Fc.Menta) }
                    Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Fc.Track)) { Box(Modifier.fillMaxWidth(0.46f).fillMaxHeight().background(Fc.Menta)) }
                    T("Después · 23:50 Resumen de la jornada", size = 13.sp, color = Fc.Muted)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Boton("Guía", Icons.GUIDE, true)
                Boton("Idioma y subtítulos", Icons.GLOBE, false)
                Boton("Favorito", Icons.STAR, false)
                Boton("Corregir guía", Icons.GUIDE_FIX, false)
            }
        }
    }
}

/** Viendo un canal con ◀: la guía de lado con lo de los demás canales y lo que sigue. */
@Composable
private fun DibujoLateral() {
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF1F8F86), Color(0xFF2E6A8F), Fc.Noche)))) {
        Column(
            Modifier.fillMaxHeight().width(500.dp).background(Color(0xF20B0A24)).padding(start = 32.dp, end = 24.dp, top = 36.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.clip(RoundedCornerShape(18.dp)).background(Fc.Text).padding(horizontal = 16.dp, vertical = 7.dp)) { T("Guía", size = 15.sp, weight = FontWeight.Bold, color = Fc.Noche) }
                Box(Modifier.clip(RoundedCornerShape(18.dp)).background(Fc.S2).padding(horizontal = 16.dp, vertical = 7.dp)) { T("Recientes", size = 15.sp, weight = FontWeight.Bold, color = Fc.Muted2) }
            }
            Box(Modifier.height(6.dp))
            listOf(
                listOf("6", "Canal Faro", "Mesa de análisis", "quedan 29 min", "00:00 · Deporte total"),
                listOf("7", "Ola 7", "Gol a gol", "En pantalla", "23:50 · Resumen de la jornada"),
                listOf("8", "Cine Norte", "La última función", "quedan 4 min", "00:34 · Noches de puerto"),
                listOf("9", "Ritmo", "Ritmo en vivo", "quedan 49 min", "00:20 · Clásicos"),
                listOf("10", "Andes TV", "Rutas del sur", "quedan 47 min", "00:18 · Pueblos con historia"),
            ).forEachIndexed { i, (n, c, a, q, d) ->
                val foco = i == 2
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(if (foco) Fc.Azul else Fc.S1).padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        T("$n  $c", size = 15.sp, weight = FontWeight.Bold)
                        Box(Modifier.weight(1f))
                        T(q, size = 12.sp, weight = FontWeight.Bold, color = if (foco) Color.White else if (q == "En pantalla") Fc.Menta else Fc.Muted)
                    }
                    T("Ahora: $a", size = 13.sp, color = if (foco) Color(0xFFECE8FF) else Fc.Muted2)
                    T("Después, $d", size = 12.sp, color = if (foco) Color(0xFFECE8FF) else Fc.Dim)
                }
            }
        }
    }
}

@Composable
private fun Flecha(arriba: Boolean) {
    Box(Modifier.size(26.dp).clip(CircleShape).background(Color(0x24FFFFFF)), contentAlignment = Alignment.Center) {
        Ico(if (arriba) "M6 15l6-6 6 6" else "M6 9l6 6 6-6", 16.dp, Fc.Text, stroke = 2.6f)
    }
}

@Composable
private fun DibujoPelicula() {
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFFC23C82), Color(0xFF3B2A86), Fc.Noche)))) {
        Column(
            Modifier.offset(48.dp, 500.dp).size(1184.dp, 184.dp).clip(RoundedCornerShape(24.dp)).background(Color(0xD60B0A24)).padding(horizontal = 32.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            T("La casa del faro", size = 22.sp, display = true)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                T("0:42:10", size = 14.sp, color = Fc.Muted2)
                Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x38FFFFFF))) {
                    Box(Modifier.fillMaxWidth(0.39f).fillMaxHeight().background(Fc.Menta))
                }
                T("1:48:00", size = 14.sp, color = Fc.Muted2)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Boton("Episodios", Icons.EPISODES, false)
                Boton("Idioma", Icons.GLOBE, false)
            }
        }
    }
}

@Composable
private fun DibujoAjustes() {
    Box(Modifier.fillMaxSize()) {
        Riel()
        Column(Modifier.offset(104.dp, 96.dp).width(720.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            T("Ajustes", size = 40.sp, display = true)
            listOf("Sonidos" to "Prendido", "Animaciones" to "Prendidas", "Recorrido de la app" to "", "Atajos del control" to "", "Actualizar catálogo" to "").forEachIndexed { i, (t, v) ->
                Row(
                    Modifier.fillMaxWidth().height(if (i == 2) 68.dp else 56.dp).clip(RoundedCornerShape(16.dp)).background(if (i == 2) Fc.S3 else Fc.S1).padding(horizontal = 24.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    T(t, size = 18.sp, weight = FontWeight.Bold)
                    Box(Modifier.weight(1f))
                    T(v, size = 16.sp, color = Fc.Muted)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Atajos del control (Ajustes): todo lo que se hace con el control, de un vistazo.
// ---------------------------------------------------------------------------

private val atajos = listOf(
    "En todas partes" to listOf(
        listOf("◀") to "Desde la orilla abre el menú",
        listOf("▶") to "Cierra el menú sin cambiar nada",
        listOf("Atrás") to "Regresa a la pantalla de antes",
        listOf("OK") to "Elige lo que tienes encima",
    ),
    "TV y canales" to listOf(
        listOf("▲") to "Desde la guía, a Grupos y Favoritos",
        listOf("OK", "OK") to "Fuente: el 1.º en el cuadro, el 2.º en grande",
        listOf("▲", "▼") to "En el canal: consulta otro sin cambiar; OK cambia",
        listOf("CH±", "0–9") to "Cambian de canal directo",
        listOf("◀") to "Dentro del canal: la guía de lado y Recientes",
        listOf("▶") to "Dentro del canal: idioma y subtítulos",
        listOf("OK") to "Presionado un rato en el canal: datos de la señal",
    ),
    "Películas y series" to listOf(
        listOf("OK") to "Muestra los controles; otra vez, pausa",
        listOf("▲") to "Sube a la barra de tiempo",
        listOf("◀", "▶") to "En la barra: 10 s; déjalo presionado",
        listOf("⏪", "⏩") to "30 s atrás o adelante",
        listOf("▼") to "Baja a Episodios e Idioma",
        listOf("Atrás") to "Primero esconde los controles",
    ),
)

@Composable
fun AtajosScreen(vm: AppViewModel) {
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
    Column(
        Modifier.fillMaxSize().background(Fc.Noche).padding(horizontal = 56.dp, vertical = 44.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            T("Atajos del control", size = 40.sp, display = true)
            T("Atrás para salir", size = 15.sp, color = Fc.Muted, modifier = Modifier.padding(bottom = 6.dp))
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            atajos.forEach { (titulo, filas) ->
                Column(
                    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(18.dp)).background(Fc.S1).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(13.dp),
                ) {
                    T(titulo, size = 21.sp, display = true)
                    filas.forEach { (teclas, que) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Row(Modifier.width(112.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) { teclas.forEach { Tecla(it) } }
                            T(que, size = 15.sp, color = Fc.Muted2, maxLines = 2, lineHeight = 20.sp)
                        }
                    }
                }
            }
        }
        PrimaryButton("Ver el recorrido otra vez", onClick = { vm.go(com.fitotv.ui.Screen.Recorrido) }, height = 48.dp, focusRequester = fr)
    }
}
