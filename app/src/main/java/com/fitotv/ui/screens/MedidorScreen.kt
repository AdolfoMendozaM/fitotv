package com.fitotv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitotv.BuildConfig
import com.fitotv.ui.AppViewModel
import com.fitotv.ui.Medidor
import com.fitotv.ui.components.PrimaryButton
import com.fitotv.ui.theme.Fc
import com.fitotv.ui.theme.T
import kotlinx.coroutines.delay

/**
 * Ajustes → Acerca de FitoTV → Medidor de fluidez: lo que anotó [Medidor] desde que se abrió la app (o desde que se
 * borró). Para tomarle foto y mandársela a Fito.
 */
@Composable
fun MedidorScreen(vm: AppViewModel) {
    val fr = remember { FocusRequester() }
    var tic by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        runCatching { fr.requestFocus() }
        while (true) {
            delay(1_000)
            tic++
        }
    }
    // (los números se vuelven a pintar cada segundo; el botón con el foco se queda quieto)
    Column(
        Modifier.fillMaxSize().background(Fc.Noche).padding(horizontal = 56.dp, vertical = 36.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        MedidorDatos(tic, Modifier.weight(1f))
        // Las pruebas: cada una solo en esta tele y empieza a medir de cero al cambiarla.
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            PrimaryButton("Empezar a medir de cero", onClick = { Medidor.borrar(); tic++ }, height = 46.dp, focusRequester = fr)
            PrimaryButton(
                if (Medidor.sinVistasPrevias) "Prueba: sin vistas previas (prendida)" else "Prueba: sin vistas previas",
                onClick = { Medidor.cambiarSinVistas(); tic++ }, height = 46.dp, bg = if (Medidor.sinVistasPrevias) Fc.Azul else Fc.S2,
            )
            PrimaryButton(
                if (Medidor.portadasSinAbrir) "Prueba: portadas sin abrirse (prendida)" else "Prueba: portadas sin abrirse",
                onClick = { Medidor.cambiarSinAbrir(); tic++ }, height = 46.dp, bg = if (Medidor.portadasSinAbrir) Fc.Azul else Fc.S2,
            )
        }
    }
}

@Composable
private fun MedidorDatos(@Suppress("UNUSED_PARAMETER") tic: Int, modifier: Modifier) {
    val conf = androidx.compose.ui.platform.LocalConfiguration.current
    val dens = androidx.compose.ui.platform.LocalDensity.current.density
    val minutos = ((System.currentTimeMillis() - Medidor.desde) / 60_000).coerceAtLeast(0)
    val pct = if (Medidor.cuadros > 0) Medidor.trabones * 1000 / Medidor.cuadros / 10.0 else 0.0
    Column(modifier, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            T("Medidor de fluidez", size = 34.sp, display = true)
            T("Atrás para salir · tómale foto y mándasela a Fito", size = 15.sp, color = Fc.Muted, modifier = Modifier.padding(bottom = 5.dp))
        }
        T(
            "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE} (${android.os.Build.VERSION.SDK_INT}) · " +
                "${conf.screenWidthDp}×${conf.screenHeightDp} dp ×${"%.2f".format(dens)} · FitoTV ${BuildConfig.VERSION_NAME}",
            size = 15.sp, color = Fc.Muted2,
        )
        val pruebas = listOfNotNull(
            "sin vistas previas".takeIf { Medidor.sinVistasPrevias },
            "portadas sin abrirse".takeIf { Medidor.portadasSinAbrir },
        )
        if (pruebas.isNotEmpty()) T("Prueba prendida: " + pruebas.joinToString(" y "), size = 16.sp, weight = FontWeight.Bold, color = Fc.Ambar)
        T(
            "Últimos $minutos min: ${Medidor.cuadros} cuadros · ${Medidor.trabones} trabones (50 ms o más, $pct %) · ${Medidor.tirones} tirones (34–49 ms)",
            size = 18.sp, weight = FontWeight.Bold,
        )
        // Dónde: de lo que más tiempo hizo perder a lo que menos
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Fc.S1).padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row {
                T("Dónde (pantalla · fila)", size = 13.sp, color = Fc.Muted, modifier = Modifier.width(360.dp))
                T("Trabones", size = 13.sp, color = Fc.Muted, modifier = Modifier.width(80.dp))
                T("Tirones", size = 13.sp, color = Fc.Muted, modifier = Modifier.width(70.dp))
                T("Peor", size = 13.sp, color = Fc.Muted, modifier = Modifier.width(70.dp))
                T("Al cambiar de fila · fila nueva · portada · YouTube · tecla", size = 13.sp, color = Fc.Muted)
            }
            Medidor.resumen().take(9).forEach { l ->
                Row {
                    T(l.nombre, size = 15.sp, modifier = Modifier.width(360.dp))
                    T("${l.trabones}", size = 15.sp, weight = FontWeight.Bold, color = if (l.trabones > 0) Fc.Ambar else Fc.Text, modifier = Modifier.width(80.dp))
                    T("${l.tirones}", size = 15.sp, modifier = Modifier.width(70.dp))
                    T("${l.peor} ms", size = 15.sp, modifier = Modifier.width(70.dp))
                    T("${l.conCambioFila} · ${l.conFilaNueva} · ${l.conPortada} · ${l.conYoutube} · ${l.conTecla}", size = 15.sp, color = Fc.Muted2)
                }
            }
            if (Medidor.resumen().isEmpty()) T("Todavía nada: muévete un rato por Inicio, Películas y Series y vuelve aquí.", size = 15.sp, color = Fc.Muted)
        }
        // Los últimos trabones, uno por uno
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            T("Últimos trabones", size = 13.sp, color = Fc.Muted)
            val hora = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
            Medidor.recientes().take(8).forEach { e ->
                T("${hora.format(java.util.Date(e.cuando))}  ${e.ms} ms  ${e.lugar}  —  ${e.causas}", size = 14.sp, color = Fc.Muted2)
            }
        }
        Medidor.ultimoCierre().takeIf { it.isNotBlank() }?.let { c ->
            T("Último cierre inesperado: $c", size = 13.sp, color = Fc.Ambar, maxLines = 3, lineHeight = 17.sp)
        }
    }
}
