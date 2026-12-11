package com.fitotv.player

import android.graphics.Color
import android.text.SpannableStringBuilder
import androidx.annotation.OptIn
import androidx.media3.common.text.Cue
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import com.fitotv.data.TrackPrefs

/**
 * Cómo se ven los subtítulos: lo elige cada perfil en «Idioma y subtítulos › Estilo de los subtítulos»
 * y se guarda con su idioma (también en sus otras teles). Sin elegir: borde negro, tamaño normal.
 */
@OptIn(UnstableApi::class)
object EstiloSubs {
    data class Opcion(val id: String, val nombre: String, val detalle: String)

    val ESTILOS = listOf(
        Opcion("borde", "Borde negro", "Letra blanca con borde, sin fondo"),
        Opcion("sombra", "Sombra", "Letra blanca con sombra suave"),
        Opcion("negro", "Fondo negro", "Un fondo por renglón"),
        Opcion("recuadro", "Recuadro", "Un solo fondo oscuro, parejo"),
        Opcion("amarillo", "Amarillo", "Letra amarilla con borde"),
    )

    /** Tamaños, con la parte de la altura de la pantalla que mide la letra (Normal es el de siempre). */
    val TAMANOS = listOf("chico" to "Chico", "normal" to "Normal", "grande" to "Grande", "muygrande" to "Muy grande")

    const val AMARILLO = 0xFFFFE14D.toInt()

    fun estiloDe(p: TrackPrefs): String = p.subEstilo.takeIf { e -> ESTILOS.any { it.id == e } } ?: "borde"
    fun tamDe(p: TrackPrefs): String = p.subTam.takeIf { t -> TAMANOS.any { it.first == t } } ?: "normal"

    /** «Borde negro · Normal», para el renglón del panel. */
    fun resumen(p: TrackPrefs): String {
        val e = ESTILOS.first { it.id == estiloDe(p) }.nombre
        val t = TAMANOS.first { it.first == tamDe(p) }.second
        return "$e · $t"
    }

    fun estilo(id: String): CaptionStyleCompat {
        val nada = Color.TRANSPARENT
        return when (id) {
            "sombra" -> CaptionStyleCompat(Color.WHITE, nada, nada, CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW, Color.BLACK, null)
            "negro" -> CaptionStyleCompat(Color.WHITE, Color.BLACK, nada, CaptionStyleCompat.EDGE_TYPE_NONE, Color.BLACK, null)
            // Un solo recuadro para todos los renglones (la «ventana» del subtítulo), no uno por renglón.
            "recuadro" -> CaptionStyleCompat(Color.WHITE, nada, 0x99000000.toInt(), CaptionStyleCompat.EDGE_TYPE_NONE, Color.BLACK, null)
            "amarillo" -> CaptionStyleCompat(AMARILLO, nada, nada, CaptionStyleCompat.EDGE_TYPE_OUTLINE, Color.BLACK, null)
            else -> CaptionStyleCompat(Color.WHITE, nada, nada, CaptionStyleCompat.EDGE_TYPE_OUTLINE, Color.BLACK, null)
        }
    }

    fun fraccion(tam: String): Float = when (tam) {
        "chico" -> 0.045f
        "grande" -> 0.065f
        "muygrande" -> 0.078f
        else -> SubtitleView.DEFAULT_TEXT_SIZE_FRACTION
    }

    /** Le pone a [sv] el estilo y el tamaño del perfil (en vez de los de la tele). */
    fun aplicar(sv: SubtitleView, p: TrackPrefs) {
        sv.setStyle(estilo(estiloDe(p)))
        sv.setFractionalTextSize(fraccion(tamDe(p)))
    }

    /** Cuántas letras caben en un renglón en cada tamaño (con margen; si no cabe, se queda en dos). */
    private fun cabe(tam: String) = when (tam) {
        "chico" -> 52
        "grande" -> 38
        "muygrande" -> 32
        else -> 44
    }

    /** ¿Este renglón es de un diálogo («-Hola», «—Buenos días»)? Cada guion es una persona distinta. */
    private fun esDialogo(r: CharSequence): Boolean {
        val t = r.trimStart()
        return t.isNotEmpty() && (t[0] == '-' || t[0] == '–' || t[0] == '—')
    }

    /**
     * «Un renglón cuando quepa»: junta en uno los renglones de un subtítulo si habla una sola persona y
     * cabe. Los diálogos (renglones que empiezan con guion) se quedan como vienen, para saber quién dice qué.
     */
    fun juntar(cues: List<Cue>, tam: String): List<Cue> {
        val max = cabe(tam)
        return cues.map { c ->
            val t = c.text ?: return@map c
            if (t.indexOf('\n') < 0) return@map c
            val renglones = t.split('\n')
            if (renglones.any { esDialogo(it) }) return@map c
            val largo = renglones.sumOf { it.trim().length } + renglones.size - 1
            if (largo > max) return@map c
            // Mismo largo: los estilos del archivo (cursivas, colores) se quedan donde estaban.
            val sb = SpannableStringBuilder(t)
            for (i in 0 until sb.length) if (sb[i] == '\n') sb.replace(i, i + 1, " ")
            c.buildUpon().setText(sb).build()
        }
    }
}
