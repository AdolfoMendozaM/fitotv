package com.fitotv.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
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
 * Novedades: lo más nuevo en grande, con su imagen horizontal. Pasa sola cada 8 segundos;
 * con ◀ ▶ se recorre (◀ en la primera regresa al menú) y con OK se abre.
 */
@Composable
fun NovedadesHero(vm: AppViewModel, items: List<Channel>, fr: FocusRequester?, onOpen: (Channel) -> Unit) {
    if (items.isEmpty()) return
    var idx by remember { mutableIntStateOf(0) }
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
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(Modifier.fillMaxWidth().height(300.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            FocusBox(
                onClick = { onOpen(actual) },
                focusRequester = fr,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown || items.size < 2) return@onPreviewKeyEvent false
                        when (e.key) {
                            Key.DirectionRight -> { idx = (idx + 1) % items.size; toque++; sounds?.play(Sfx.TICK); true }
                            Key.DirectionLeft -> if (idx > 0) { idx -= 1; toque++; sounds?.play(Sfx.TICK); true } else false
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
                    contentKey = { it.id },
                    label = "novedad",
                ) { ch -> Diapositiva(vm, ch) }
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
                    model = vm.vodDetails[siguiente.id]?.backdrop,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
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
    Box(Modifier.fillMaxSize()) {
        AsyncImage(
            model = det?.backdrop,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
            onSuccess = { r ->
                // Si la «horizontal» resultó vertical, no va en Novedades.
                val d = r.result.drawable
                if (d.intrinsicHeight > d.intrinsicWidth) vm.novedadesVerticales.add(ch.id)
            },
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
            val etiqueta = vm.etiquetaDe(ch)?.cinta ?: if (ch.kind == ContentKind.SERIES) "Nuevo episodio" else "Recién agregada"
            Box(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Fc.Text)
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) { T(etiqueta, size = 13.sp, weight = FontWeight.Bold, color = Fc.Noche) }
            T(ch.name, size = 46.sp, display = true, maxLines = 2, lineHeight = 48.sp, letterSpacing = (-0.5).sp)
            val meta = listOfNotNull(
                if (ch.kind == ContentKind.SERIES) "Serie" else "Película",
                det?.year?.takeIf { it.isNotBlank() },
                det?.genre?.split(",", "/")?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() },
                det?.durationMin?.takeIf { it > 0 }?.let { if (it >= 60) "${it / 60} h ${it % 60} min" else "$it min" },
            ).joinToString(" · ")
            T(meta, size = 16.sp, color = Fc.Muted2)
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
