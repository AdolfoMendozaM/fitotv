package com.fitotv.ui.theme

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.fitotv.R

/** Colores de SAGA+: azul noche, aqua y aurora (lila). [Azul] es el relleno del renglón enfocado; [Aqua], el de los botones principales (con letra oscura). */
object Fc {
    val Noche = Color(0xFF070F1F)
    val Panel = Color(0xFF0C1628)
    val S1 = Color(0xFF0F1A30)
    val S2 = Color(0xFF111C33)
    val S3 = Color(0xFF1C2B4D)
    val Line = Color(0xFF1E2C4A)
    val Line2 = Color(0xFF2A3B60)
    val Line3 = Color(0xFF2A3B66)
    val Text = Color(0xFFF5F7FF)
    val Muted = Color(0xFFAEBBD6)
    val Muted2 = Color(0xFFC9D3E6)
    val Dim = Color(0xFF8A9BB8)
    val Num = Color(0xFFB9C8FF)
    val Track = Color(0xFF1A2A4F)
    val Azul = Color(0xFF1B3361)
    val Aqua = Color(0xFF6FE3D0)
    val Menta = Color(0xFF6FE3D0)
    val Ambar = Color(0xFFFFC53D)
    val MentaSoft = Color(0x296FE3D0)
    val Glow = Color(0xFF162650)

    /** Colores para las iniciales de los canales que no traen logo. */
    val tiles = listOf(
        Color(0xFF3A5BA8), Color(0xFF2B3F7A), Color(0xFF5B6FD0), Color(0xFF1F8F86),
        Color(0xFF2E6A8F), Color(0xFF3F6FB0), Color(0xFF2E8FA8), Color(0xFF3A5BA8),
    )

    fun tileFor(key: String): Color = tiles[(key.hashCode() and 0x7fffffff) % tiles.size]
}

val Jakarta = FontFamily(
    Font(R.font.jakarta_regular, FontWeight.Normal),
    Font(R.font.jakarta_medium, FontWeight.Medium),
    Font(R.font.jakarta_semibold, FontWeight.SemiBold),
    Font(R.font.jakarta_bold, FontWeight.Bold),
)

val Bricolage = FontFamily(
    Font(R.font.bricolage_semibold, FontWeight.SemiBold),
    Font(R.font.bricolage_extrabold, FontWeight.ExtraBold),
)

/** Texto con la tipografía de SAGA+. Los tamaños son los mismos números del diseño. */
@Composable
fun T(
    text: String,
    size: TextUnit = 16.sp,
    modifier: Modifier = Modifier,
    color: Color = Fc.Text,
    weight: FontWeight = FontWeight.Normal,
    display: Boolean = false,
    maxLines: Int = 1,
    align: TextAlign? = null,
    lineHeight: TextUnit = TextUnit.Unspecified,
    letterSpacing: TextUnit = TextUnit.Unspecified,
) {
    Text(
        text = text,
        modifier = modifier,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        softWrap = maxLines > 1,
        style = TextStyle(
            color = color,
            fontSize = size,
            fontWeight = if (display && weight == FontWeight.Normal) FontWeight.ExtraBold else weight,
            fontFamily = if (display) Bricolage else Jakarta,
            textAlign = align ?: TextAlign.Unspecified,
            lineHeight = lineHeight,
            letterSpacing = letterSpacing,
        ),
    )
}
