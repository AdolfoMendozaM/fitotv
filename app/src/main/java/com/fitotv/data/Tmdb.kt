package com.fitotv.data

/** Ayudas para las imágenes y fechas que llegan de TMDB (por el portal). */
object Tmdb {
    /**
     * Las imágenes de TMDB al tamaño que se ve en la tele: la «original» pesa varias veces más y la tele
     * tarda en bajarla y achicarla. Fotos: 1280 (grande) o 300 (chica); pósters: 500; logos: 300 o 500.
     */
    fun tam(url: String, ancho: Int = 1280): String =
        url.replace("image.tmdb.org/t/p/original/", "image.tmdb.org/t/p/w$ancho/")

    /** Días desde una fecha «2025-10-31» hasta hoy (negativo si es en el futuro); null si no hay fecha. */
    fun diasDesde(fecha: String?, ahoraSegundos: Long = System.currentTimeMillis() / 1000): Long? {
        if (fecha == null || fecha.length < 10 || fecha[4] != '-' || fecha[7] != '-') return null
        val y = fecha.substring(0, 4).toIntOrNull() ?: return null
        val m = fecha.substring(5, 7).toIntOrNull() ?: return null
        val d = fecha.substring(8, 10).toIntOrNull() ?: return null
        if (m !in 1..12 || d !in 1..31) return null
        return ahoraSegundos / 86_400L - diasCiviles(y, m, d)
    }

    /** Días desde el 1 de enero de 1970 (sin zonas horarias; basta para contar días). */
    private fun diasCiviles(y0: Int, m: Int, d: Int): Long {
        val y = (if (m <= 2) y0 - 1 else y0).toLong()
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val doy = (153 * (if (m > 2) m - 3 else m + 9) + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097 + doe - 719_468
    }
}
