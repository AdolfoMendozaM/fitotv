package com.fitotv.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp

/** Los colores de la aurora del logo de SAGA+: aqua, lila y azul claro (para degradados de la marca). */
val ColoresLogo = listOf(Color(0xFF6FE3D0), Color(0xFF8E9CFF), Color(0xFFB9C8FF))

/** (De la marca anterior; se queda para no romper llamadas viejas. La marca de SAGA+ no la usa.) */
data class PlayLogo(val dx: Float = 0f, val escala: Float = 1f, val alfa: Float = 1f)

/** La marca cuadrada de SAGA+: la Λ con su + en aurora. ([plays] ya no se usa.) */
@Composable
fun LogoMarca(size: Dp, modifier: Modifier = Modifier, plays: List<PlayLogo>? = null) {
    MarcaSaga(size, modifier)
}

/** El logo con el nombre: la palabra SAGA+. [height] es el alto de la marca de antes; la palabra sale un poco más baja. */
@Composable
fun LogoCompleto(height: Dp, modifier: Modifier = Modifier) {
    LogoSaga(height * 0.9f, modifier)
}
