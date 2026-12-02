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

/** Colores de FitoTV (versión 3, «medianoche eléctrica»: morado, turquesa y rosa). */
object Fc {
    val Noche = Color(0xFF0B0A24)
    val Panel = Color(0xFF110F30)
    val S1 = Color(0xFF14123A)
    val S2 = Color(0xFF16143F)
    val S3 = Color(0xFF241E60)
    val Line = Color(0xFF241F5C)
    val Line2 = Color(0xFF2E2872)
    val Line3 = Color(0xFF3B3585)
    val Text = Color(0xFFF5F7FF)
    val Muted = Color(0xFFAEB0E6)
    val Muted2 = Color(0xFFCFCBF5)
    val Dim = Color(0xFF9A94D6)
    val Num = Color(0xFFB9A8FF)
    val Track = Color(0xFF2A2470)
    val Azul = Color(0xFF7C5CFF)
    val Menta = Color(0xFF2EE6D6)
    val Ambar = Color(0xFFFFC53D)
    val MentaSoft = Color(0x292EE6D6)
    val Glow = Color(0xFF2A1F70)

    /** Colores para las iniciales de los canales que no traen logo. */
    val tiles = listOf(
        Color(0xFF5B3FD6), Color(0xFF3B2A86), Color(0xFF8A3FA0), Color(0xFF1F8F86),
        Color(0xFF2E6A8F), Color(0xFF6A4FC2), Color(0xFFC23C82), Color(0xFF4C35B5),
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

/** Texto con la tipografía de FitoTV. Los tamaños son los mismos números del diseño. */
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
