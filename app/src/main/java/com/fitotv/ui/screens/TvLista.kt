package com.fitotv.ui.screens

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitotv.data.Channel
import com.fitotv.data.Programme
import com.fitotv.ui.AppViewModel
import com.fitotv.ui.components.FocusBox
import com.fitotv.ui.components.LocalMotion
import com.fitotv.ui.theme.Fc
import com.fitotv.ui.theme.T

// ---------------------------------------------------------------------------
// La guía de TV como «Ahora y después» (la B que se aprobó en el lienzo): una tarjeta por canal con lo que
// pasa ahora, a qué hora, cuánto le queda y lo que sigue, con su barrita de avance abajo. La enfocada se
// abre (de qué trata y la barra más grande). Sin horas que cuadrar entre canales: no quedan huecos.
// ---------------------------------------------------------------------------

private val TARJETA = Brush.horizontalGradient(listOf(Color(0xFF1F1B58), Color(0xFF17143F)))
private val TARJETA_FOCO = Brush.horizontalGradient(0f to Color(0xFF6A4BF0), 0.58f to Color(0xFF4C35B5), 1f to Color(0xFF2A1F70))
private val ROJO_VIVO = Color(0xFFFF3D5A)

/** «quedan 4 min», «quedan 1 h 05 min». */
private fun queda(stop: Long, now: Long): String {
    val min = ((stop - now) / 60_000L).coerceAtLeast(1)
    return if (min >= 60) "quedan ${min / 60} h ${"%02d".format(min % 60)} min" else "quedan $min min"
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun ListaGuia(
    vm: AppViewModel,
    canales: List<Channel>,
    now: Long,
    estado: LazyListState,
    gruposFr: FocusRequester,
    focoDe: (Channel, Boolean) -> FocusRequester?,
    /** El canal que está en el cuadro de arriba (dice «En pantalla»). */
    enPantalla: String?,
    onFoco: (Channel) -> Unit,
    onVer: (Channel) -> Unit,
) {
    // Al regresar a la lista desde arriba (Grupos, «Ver ahora», «Corregir guía»), el foco vuelve al canal donde estabas.
    var ultimo by remember(canales) { mutableStateOf<String?>(null) }
    val propios = remember { HashMap<String, FocusRequester>() }
    fun propio(c: Channel) = propios.getOrPut(c.id) { FocusRequester() }
    Column(Modifier.fillMaxSize()) {
        // Arriba: qué es cada columna, para que se lea como guía de un vistazo.
        Row(Modifier.height(24.dp).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(118.dp), contentAlignment = Alignment.Center) { Rotulo("CANAL") }
            Row(Modifier.padding(start = 32.dp).weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(ROJO_VIVO))
                Rotulo("AHORA · ${hhmm(now)}")
            }
            Box(Modifier.width(290.dp)) { Rotulo("LO QUE SIGUE") }
        }
        Box(Modifier.height(8.dp))
        LazyColumn(
            state = estado,
            modifier = Modifier
                .focusProperties {
                    enter = {
                        val id = ultimo
                        val i = canales.indexOfFirst { it.id == id }
                        if (i >= 0 && estado.layoutInfo.visibleItemsInfo.any { it.index == i }) propios[id] ?: FocusRequester.Default
                        else FocusRequester.Default
                    }
                }
                .focusGroup(),
            verticalArrangement = Arrangement.spacedBy(9.dp),
            contentPadding = PaddingValues(top = 6.dp, bottom = 40.dp),
        ) {
            itemsIndexed(canales, key = { _, c -> c.id }) { i, ch ->
                LaunchedEffect(ch.id) { vm.wantEpg(ch) }
                // Cada fila vigila solo su guía (cuando llega la de otro canal, esta no se vuelve a armar).
                val ahoraDespues by remember(ch.id, now) {
                    androidx.compose.runtime.derivedStateOf { com.fitotv.data.EpgRepository.nowNext(com.fitotv.data.EpgRepository.programmesOf(vm.epg, ch), now) }
                }
                FilaLista(
                    ch, ahoraDespues.first, ahoraDespues.second, now,
                    enPantalla = ch.id == enPantalla,
                    fr = focoDe(ch, i == 0),
                    propio = propio(ch),
                    arriba = if (i == 0) gruposFr else null,
                    onFoco = { ultimo = ch.id; onFoco(ch) },
                    onVer = { onVer(ch) },
                )
            }
        }
    }
}

@Composable
private fun Rotulo(t: String) = T(t, size = 11.5.sp, weight = FontWeight.ExtraBold, letterSpacing = 1.4.sp, color = Fc.Muted)

@Composable
private fun FilaLista(
    ch: Channel,
    ahora: Programme?,
    despues: Programme?,
    now: Long,
    enPantalla: Boolean,
    fr: FocusRequester?,
    propio: FocusRequester,
    arriba: FocusRequester?,
    onFoco: () -> Unit,
    onVer: () -> Unit,
) {
    var foco by remember { mutableStateOf(false) }
    val motion = LocalMotion.current
    val conDesc = foco && !ahora?.desc.isNullOrBlank()
    val alto by animateDpAsState(if (!foco) 68.dp else if (conDesc) 116.dp else 92.dp, tween(if (motion) 220 else 0), label = "alto")
    Row(Modifier.height(alto).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        // El logo del canal en blanco; enfocado, con su número abajo.
        Column(
            Modifier
                .width(118.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(14.dp))
                .background(if (foco) Brush.verticalGradient(listOf(Color(0xFF2A2470), Color(0xFF17143F))) else Brush.verticalGradient(listOf(Fc.S1, Fc.S1)))
                .then(if (foco) Modifier.border(1.dp, Fc.Line3, RoundedCornerShape(14.dp)) else Modifier)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
        ) {
            com.fitotv.ui.components.LogoBlancoCanal(ch.name, ch.logo, Modifier.fillMaxWidth().height(if (foco) 38.dp else 40.dp))
            if (foco) T("${ch.num}", size = 13.sp, display = true, color = Fc.Num)
        }
        FocusBox(
            onClick = onVer,
            onFocus = onFoco,
            onFocusChange = { foco = it },
            focusRequester = fr,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .focusProperties { if (arriba != null) up = arriba }
                .focusRequester(propio),
            radius = 14.dp,
            shape = RoundedCornerShape(14.dp),
            bg = Color.Transparent,
            focusedBg = Color.Transparent,
        ) { f ->
            Box(
                Modifier
                    .fillMaxSize()
                    .background(if (f) TARJETA_FOCO else TARJETA)
                    .then(if (!f) Modifier.border(1.dp, Fc.Line2, RoundedCornerShape(14.dp)) else Modifier)
            ) {
                Row(
                    Modifier.fillMaxSize().padding(start = 22.dp, end = 22.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    if (!f) T("${ch.num}", size = 17.sp, display = true, color = Fc.Num, modifier = Modifier.width(44.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(if (f) 5.dp else 3.dp)) {
                        if (ahora == null) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    Modifier.height(22.dp).clip(RoundedCornerShape(11.dp)).background(ROJO_VIVO.copy(alpha = 0.18f)).padding(horizontal = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Box(Modifier.size(6.dp).clip(CircleShape).background(ROJO_VIVO))
                                    T("EN VIVO", size = 11.sp, weight = FontWeight.ExtraBold, color = Color(0xFFFF8FA0))
                                }
                                T("Este canal no trae guía · ábrelo para ver qué pasa", size = 15.sp, weight = FontWeight.SemiBold, color = if (f) Color.White else Fc.Muted2, maxLines = 1)
                            }
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                T(ahora.title, size = if (f) 21.sp else 17.sp, weight = FontWeight.ExtraBold, display = f, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                                if (enPantalla) EnPantalla(f)
                            }
                            T(
                                "${hhmm(ahora.start)} a ${hhmm(ahora.stop)} · ${queda(ahora.stop, now)}",
                                size = 13.sp, weight = FontWeight.SemiBold, color = if (f) Color(0xFFECE8FF) else Fc.Muted2, maxLines = 1,
                            )
                            if (conDesc && f) T(ahora.desc, size = 13.5.sp, color = Color(0xFFE4DEFF), maxLines = 2, lineHeight = 18.sp)
                        }
                    }
                    if (ahora != null) {
                        // Lo que sigue, con su hora.
                        Row(Modifier.width(if (f) 300.dp else 270.dp).fillMaxHeight().padding(vertical = 12.dp)) {
                            Box(Modifier.width(1.dp).fillMaxHeight().background(if (f) Color(0x38FFFFFF) else Fc.Line2))
                            Column(Modifier.padding(start = 20.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)) {
                                if (despues != null) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Box(Modifier.height(20.dp).clip(RoundedCornerShape(6.dp)).background(if (f) Color(0x2EFFFFFF) else Fc.S3).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                                            T(hhmm(despues.start), size = 11.5.sp, weight = FontWeight.ExtraBold, color = if (f) Color.White else Fc.Muted2)
                                        }
                                        T("DESPUÉS", size = 11.sp, weight = FontWeight.ExtraBold, letterSpacing = 1.2.sp, color = if (f) Color(0xFFECE8FF) else Fc.Dim)
                                    }
                                    T(despues.title, size = if (f) 16.sp else 14.5.sp, weight = FontWeight.Bold, color = if (f) Color.White else Fc.Muted2, maxLines = 1)
                                } else {
                                    T("DESPUÉS", size = 11.sp, weight = FontWeight.ExtraBold, letterSpacing = 1.2.sp, color = if (f) Color(0xFFECE8FF) else Fc.Dim)
                                    T("Sin guía a esa hora", size = 14.sp, color = if (f) Color(0xFFECE8FF) else Fc.Muted)
                                }
                            }
                        }
                    }
                }
                // La barrita de avance de lo de ahora, abajo de la tarjeta.
                if (ahora != null && ahora.stop > ahora.start) {
                    val av = ((now - ahora.start).toFloat() / (ahora.stop - ahora.start)).coerceIn(0f, 1f)
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(if (f) 5.dp else 3.dp).background(if (f) Color(0x2EFFFFFF) else Color(0x2E7C5CFF))) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(av).background(if (f) Color.White else Fc.Menta))
                    }
                }
            }
        }
    }
}

@Composable
private fun EnPantalla(foco: Boolean) {
    Row(
        Modifier.height(20.dp).clip(RoundedCornerShape(10.dp)).background(if (foco) Color(0x38FFFFFF) else Fc.MentaSoft).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(if (foco) Color.White else Fc.Menta))
        T("En pantalla", size = 11.sp, weight = FontWeight.ExtraBold, color = if (foco) Color.White else Fc.Menta)
    }
}
