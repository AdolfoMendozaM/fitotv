package com.fitotv.data

import java.text.Normalizer

/**
 * La hora que se acomoda sola (Fito, 19 dic 2026: Warner iba un día 50 min después que la guía y al otro 50 min antes).
 *
 * En los canales que alguien corrigió en «Corregir guía», la guía se compara con la del proveedor (la de SU señal):
 * con los mismos programas por título se sabe cuánto va corrida y se mueve sola. Si alguien movió «Correr la hora»
 * después de que existe esto, manda lo que eligió. Lo mismo en el Roku y en la web.
 */
object AjusteHora {
    /** 19 dic 2026, 18:00 (Ciudad de México): lo que se corrió a mano desde aquí ya no se acomoda solo. */
    const val INICIO = 1_797_724_800_000L

    private const val HORA = 3_600_000L
    private val signos = Regex("[^a-z0-9]+")
    private val acentos = Regex("\\p{Mn}+")

    /** ¿Se acomoda sola? Sí, salvo que se haya movido la hora a mano después de que existe esto. */
    fun seAcomodaSola(fix: GuideFix): Boolean = !(fix.at > INICIO && fix.shiftMin != 0)

    /** El título para comparar: sin acentos, signos ni mayúsculas. */
    fun clave(t: String): String =
        acentos.replace(Normalizer.normalize(t.lowercase(), Normalizer.Form.NFD), "").replace(signos, " ").trim()

    /**
     * Cuánto (ms, redondeado al minuto) hay que mover [guia] para que quede como [proveedor]; 0 si ya está; null si no
     * se puede saber. Solo cuentan los títulos que salen una vez en cada una (una serie con varios capítulos seguidos
     * confundiría la cuenta) y tienen que coincidir al menos 2 programas.
     */
    fun alinear(guia: List<Programme>, proveedor: List<Programme>, ahora: Long): Long? {
        val cuenta = HashMap<String, Int>()
        val inicio = HashMap<String, Long>()
        for (p in guia) {
            if (p.stop <= ahora - 8 * HORA || p.start >= ahora + 14 * HORA) continue
            val t = clave(p.title)
            if (t.length < 3) continue
            cuenta[t] = (cuenta[t] ?: 0) + 1
            inicio[t] = p.start
        }
        val vistos = HashMap<String, Int>()
        for (p in proveedor) {
            val t = clave(p.title)
            if (t.length >= 3) vistos[t] = (vistos[t] ?: 0) + 1
        }
        val difs = ArrayList<Long>()
        for (p in proveedor) {
            val t = clave(p.title)
            if (t.length < 3 || vistos[t] != 1 || cuenta[t] != 1) continue
            val d = inicio.getValue(t) - p.start
            if (kotlin.math.abs(d) <= 4 * HORA) difs += d
        }
        if (difs.size < 2) return null
        difs.sort()
        val med = difs[difs.size / 2]
        if (difs.count { kotlin.math.abs(it - med) <= 180_000L } < 2) return null
        val r = Math.round(-med / 60_000.0) * 60_000L
        return if (kotlin.math.abs(r) < 60_000L) 0L else r
    }

    fun mover(progs: List<Programme>, ms: Long): List<Programme> =
        if (ms == 0L) progs else progs.map { it.copy(start = it.start + ms, stop = it.stop + ms) }
}
