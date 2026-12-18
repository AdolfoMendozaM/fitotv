package com.fitotv.data

/**
 * «Correr la hora» sin sumarlo dos veces (Fito, 18 dic 2026: en Warner salía «Las dos Torres» hasta las 15:00 cuando
 * ya iba el Retorno del Rey desde las 14:10).
 *
 * La guía que arma GitHub de un canal corregido ya viene con la hora corrida (GitHub también aplica «Correr la hora»),
 * y la tele le volvía a sumar el corrimiento: con +50 min quedaba +100. Aquí se ve cuánto ya trae corrido esa guía,
 * comparándola con la misma señal sin correr (la de «Corregir guía»): los mismos programas por título, cerca de
 * ahora. Así la tele suma solo lo que falte (y si GitHub todavía no se entera de un cambio, también queda bien).
 */
object GuiaCorrida {
    private const val HORA = 3_600_000L

    private fun titulo(t: String): String = t.trim().lowercase().replace(Regex("\\s+"), " ")

    /**
     * Cuánto (ms, redondeado al minuto) va corrida [base] respecto a [cruda], la misma señal sin correr; null si no
     * se puede saber (no comparten programas cerca de [ahora]).
     */
    fun yaCorrido(base: List<Programme>, cruda: List<Programme>?, ahora: Long): Long? {
        if (cruda.isNullOrEmpty() || base.isEmpty()) return null
        val porTitulo = HashMap<String, MutableList<Programme>>()
        for (p in base) {
            if (p.stop < ahora - 8 * HORA || p.start > ahora + 12 * HORA) continue
            porTitulo.getOrPut(titulo(p.title)) { ArrayList() }.add(p)
        }
        val difs = ArrayList<Long>()
        for (c in cruda) {
            if (c.stop < ahora - 3 * HORA || c.start > ahora + 6 * HORA) continue
            val t = titulo(c.title)
            if (t.isEmpty()) continue
            val g = porTitulo[t]?.minByOrNull { kotlin.math.abs(it.start - c.start) } ?: continue
            val d = g.start - c.start
            // (más de 4 h de diferencia: es otra vez el mismo programa, no el corrimiento)
            if (kotlin.math.abs(d) <= 4 * HORA) difs += d
        }
        if (difs.isEmpty()) return null
        difs.sort()
        val mediana = difs[difs.size / 2]
        return Math.round(mediana / 60_000.0) * 60_000L
    }
}
