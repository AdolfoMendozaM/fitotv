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

private val pasos = listOf(
    Paso("El menú", "Con ◀ desde la orilla se abre: Inicio, TV, Recientes, Películas, Series y Buscar. Tu avatar, hasta arriba, cambia de perfil. ▶ te regresa a donde estabas.", P_INICIO, listOf(12, 20, 64, 524, 20), listOf(108, 250, 500)),
    Paso("Tus listas", "Arriba cambias entre las listas que te dejó Fito. Se quedan fijas aunque bajes.", P_INICIO, listOf(452, 12, 464, 56, 28), listOf(500, 96, 500)),
    Paso("Novedades", "◀ ▶ pasa de una a otra; en la primera, ◀ abre el menú. En un evento que no empieza, OK te avisa cuando empiece (otro OK lo quita).", P_INICIO, listOf(92, 76, 1120, 204, 28), listOf(600, 316, 580)),
    Paso("Las portadas", "Detente sobre una: se abre a lo ancho y a los 2 segundos empieza su avance. OK abre su ficha.", P_INICIO, listOf(92, 452, 776, 232, 20), listOf(660, 140, 540)),
    Paso("La ficha", "Reproducir (o Continuar), Desde el inicio y Mi lista: lo que guardes sale en Inicio para verlo después.", P_FICHA, listOf(92, 424, 660, 72, 28), listOf(660, 500, 560)),
    Paso("Grupos y Favoritos", "Desde la guía, ▲ sube a Grupos y Favoritos. Con la ★ de arriba guardas el canal en Favoritos.", P_TV, listOf(92, 272, 480, 60, 16), listOf(600, 400, 560)),
    Paso("La guía", "▲ ▼ cambia de canal y ◀ ▶ de programa. En la Fuente: el primer OK lo ve en el cuadro de arriba y el segundo en grande. «Corregir guía» si no coincide.", P_TV, listOf(92, 336, 1120, 252, 20), listOf(108, 52, 600)),
    Paso("Viendo un canal", "▲ ▼ consulta el canal de arriba o de abajo sin cambiar: OK cambia y Atrás regresa. CH+ / CH− y los números cambian directo. ◀ abre la guía de lado (con Recientes), ▶ idioma.", P_CANAL, listOf(36, 528, 1208, 164, 28), listOf(620, 48, 600)),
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
                    P_FICHA -> DibujoFicha()
                    P_TV -> DibujoTv()
                    P_CANAL -> DibujoCanal()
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

@Composable
private fun DibujoInicio() {
    Box(Modifier.fillMaxSize()) {
        Riel()
        Listas()
        Box(Modifier.offset(104.dp, 88.dp).size(1096.dp, 180.dp).clip(RoundedCornerShape(24.dp)).background(Brush.horizontalGradient(listOf(Color(0xFF3B2A86), Color(0xFF8A3FA0)))))
        Column(Modifier.offset(104.dp, 300.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            T("Viste hace poco", size = 22.sp, display = true)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { repeat(4) { Box(Modifier.size(240.dp, 88.dp).clip(RoundedCornerShape(16.dp)).background(colores[it])) } }
        }
        Column(Modifier.offset(104.dp, 462.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            T("Películas recién añadidas", size = 22.sp, display = true)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) { repeat(6) { Box(Modifier.size(112.dp, 168.dp).clip(RoundedCornerShape(14.dp)).background(colores[(it + 2) % 6])) } }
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

@Composable
private fun DibujoTv() {
    Box(Modifier.fillMaxSize()) {
        Riel()
        Listas()
        Column(Modifier.offset(104.dp, 84.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            T("128 · Cine Norte", size = 16.sp, weight = FontWeight.Bold, color = Fc.Num)
            T("La última función", size = 34.sp, display = true)
            T("Ahora, 23:00 a 23:35", size = 16.sp, color = Fc.Muted2)
        }
        Box(Modifier.offset(912.dp, 84.dp).size(320.dp, 172.dp).clip(RoundedCornerShape(18.dp)).background(Fc.S3))
        Row(Modifier.offset(104.dp, 282.dp).height(40.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Fijo("Grupos", Icons.GRID)
            Fijo("Favoritos", Icons.STAR)
            Box(Modifier.padding(horizontal = 4.dp).size(1.dp, 26.dp).background(Fc.Line3))
            listOf("TV abierta", "Deportes", "Cinema", "Infantil").forEach { g ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    T(g, size = 16.sp, weight = if (g == "Cinema") FontWeight.Bold else FontWeight.SemiBold, color = if (g == "Cinema") Fc.Text else Fc.Muted)
                    if (g == "Cinema") Box(Modifier.padding(top = 3.dp).size(56.dp, 3.dp).clip(RoundedCornerShape(2.dp)).background(Fc.Menta))
                }
            }
        }
        Column(Modifier.offset(104.dp, 346.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(listOf(330, 650), listOf(180, 800), listOf(480, 500), listOf(260, 720)).forEach { (a, b) ->
                Row(Modifier.height(52.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(104.dp, 52.dp).clip(RoundedCornerShape(12.dp)).background(Fc.S1))
                    Box(Modifier.size(a.dp, 52.dp).clip(RoundedCornerShape(12.dp)).background(Fc.S2))
                    Box(Modifier.size(b.dp, 52.dp).clip(RoundedCornerShape(12.dp)).background(Fc.S2))
                }
            }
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
        Row(
            Modifier.offset(48.dp, 540.dp).size(1184.dp, 140.dp).clip(RoundedCornerShape(24.dp)).background(Color(0xD60B0A24)).padding(horizontal = 32.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { Flecha(true); Flecha(false) }
            T("7", size = 44.sp, display = true, color = Fc.Num)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                T("Gol a gol", size = 26.sp, display = true)
                T("Ola 7 · quedan 18 min", size = 16.sp, color = Fc.Muted2)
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
