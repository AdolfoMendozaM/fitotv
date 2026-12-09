package com.fitotv.data

import java.util.Calendar
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap

/**
 * Canales de evento (Agenda Sports, Deportes por Evento…): el proveedor no manda guía y pone el partido en el
 * nombre del canal, por ejemplo «6: 06:30 | Chelsea vs Liverpool» (6 es el número de evento y 06:30 la hora).
 * [titulo] es el partido limpio («Chelsea vs Liverpool») y [minuto] la hora en minutos desde la medianoche,
 * en la hora de la tele (si el nombre dice ET, UK… se convierte; si no dice, es la hora del proveedor, que es la de México).
 */
data class EventoEnNombre(val titulo: String, val minuto: Int?, val liga: String? = null) {

    enum class Fase { ANTES, AHORA, DESPUES }

    /**
     * Minutos que faltan para su hora (negativo si ya pasó). La agenda es la del día: lo de hoy más temprano
     * ya pasó (a las 18:37, el de las 6:30 fue en la mañana, no mañana temprano). Solo lo de pasada la
     * medianoche cuenta como de esta noche si faltan 6 h o menos (a las 22:00, el de la 1:00 todavía no
     * empieza); y pasada la medianoche, lo de anoche (más de 18 h «adelante») ya fue.
     */
    fun faltan(ahoraMs: Long = System.currentTimeMillis(), zona: TimeZone = TimeZone.getDefault()): Int? {
        val m = minuto ?: return null
        val t = Calendar.getInstance(zona).apply { timeInMillis = ahoraMs }
        var d = m - (t.get(Calendar.HOUR_OF_DAY) * 60 + t.get(Calendar.MINUTE))
        if (d < 0 && d + 1440 <= 360) d += 1440 else if (d > 1080) d -= 1440
        return d
    }

    /** Si ya empezó (hasta 4 h después de su hora, para no cortar los largos), si todavía no o si ya pasó. */
    fun fase(ahoraMs: Long = System.currentTimeMillis(), zona: TimeZone = TimeZone.getDefault()): Fase? {
        val d = faltan(ahoraMs, zona) ?: return null
        return when {
            d > 0 -> Fase.ANTES
            d > -240 -> Fase.AHORA
            else -> Fase.DESPUES
        }
    }

    /** «6:30» (sin cero adelante, como se dice). */
    fun hora(): String? = minuto?.let { "${it / 60}:${(it % 60).toString().padStart(2, '0')}" }

    /**
     * «Desde las 6:30», «Empieza a las 8:00», «Fue a la 1:00»… Si el nombre no trae hora, la liga
     * («UEFA Champions League») o null.
     */
    fun cuando(ahoraMs: Long = System.currentTimeMillis(), zona: TimeZone = TimeZone.getDefault()): String? {
        val h = hora() ?: return liga
        val las = if (minuto!! / 60 == 1) "la" else "las"
        return when (fase(ahoraMs, zona)) {
            Fase.ANTES -> "Empieza a $las $h"
            Fase.AHORA -> "Desde $las $h"
            else -> "Fue a $las $h"
        }
    }
}

object EventosEnNombre {

    private val NADA = EventoEnNombre("", null)
    private val vistos = ConcurrentHashMap<String, EventoEnNombre>()

    /**
     * Para acomodar un grupo: primero los que van en vivo, luego los que siguen (por hora), luego los canales
     * normales y al final los que ya pasaron. Devuelve (lugar, minutos que faltan) para ordenar.
     */
    fun lugar(ch: Channel, ahoraMs: Long = System.currentTimeMillis(), zona: TimeZone = TimeZone.getDefault()): Pair<Int, Int> {
        val e = de(ch) ?: return 2 to 0
        val d = e.faltan(ahoraMs, zona) ?: return 2 to 0
        return when (e.fase(ahoraMs, zona)) {
            EventoEnNombre.Fase.AHORA -> 0 to d
            EventoEnNombre.Fase.ANTES -> 1 to d
            else -> 3 to d
        }
    }

    /** El evento del nombre de un canal en vivo, o null si es un canal normal. Se recuerda por nombre. */
    fun de(ch: Channel): EventoEnNombre? {
        if (ch.kind != ContentKind.LIVE) return null
        vistos.getOrPut(ch.name) { leer(ch.name) ?: NADA }.takeIf { it !== NADA }?.let { return it }
        // Canales 24/7 (un solo programa todo el día: «1000 Maneras de Morir», «Avengers»): sin guía, lo que pasan
        // es el nombre del canal.
        return if (es247(ch)) vistos247.getOrPut(ch.name) { EventoEnNombre(sin247(ch.name), null, "Todo el día · 24/7") } else null
    }

    private val vistos247 = ConcurrentHashMap<String, EventoEnNombre>()
    private val marca247 = Regex("""(?<!\d)24\s*[/\-x×]\s*7(?!\d)""", RegexOption.IGNORE_CASE)

    /** De un grupo 24/7 («24/7», «Canales 24-7») o con «24/7» en el nombre. */
    fun es247(ch: Channel): Boolean = ch.kind == ContentKind.LIVE && (marca247.containsMatchIn(ch.group) || marca247.containsMatchIn(ch.name))

    private fun sin247(n: String): String =
        n.replace(marca247, " ").replace(Regex("""[\s|:\-–—·•]{2,}"""), " ").trim(' ', '|', ':', '-', '–', '—', '·', '•').ifBlank { n }

    // 06:30, 6:30, 20h30, 8:00 PM, 8:00 p. m.  (sin espacios entre hora y minutos: «6: 06:30» no es «6:06»).
    private val horaMin = Regex(
        """(?<![\d:/.])([01]?\d|2[0-3])[h:]([0-5]\d)(?![\d:])(?:\s*(a\.?\s?m\.?|p\.?\s?m\.?)(?![a-z]))?""",
        RegexOption.IGNORE_CASE,
    )
    // 8PM, 8 pm, 11 a. m.
    private val horaSola = Regex("""(?<![\d:/.])(1[0-2]|0?[1-9])\s?(a\.?\s?m\.?|p\.?\s?m\.?)(?![a-z])""", RegexOption.IGNORE_CASE)
    private val zonaTexto = Regex(
        """^\s*\(?\s*(ET|EST|EDT|CT|CST|CDT|MT|MST|PT|PST|PDT|UK|GMT|BST|CET|CEST|ESP|CDMX|MEX|MX|ARG|COL)\b\s*\)?""",
        RegexOption.IGNORE_CASE,
    )
    // Ojo: en Android una clase de caracteres que empieza con dos puntos se lee como clase POSIX y truena; por eso «:» nunca va primero.
    private val indice = Regex("""\s*(?:#\s*)?\d{1,3}\s*[.):|\-–]?\s*""")
    private val separadorJunto = Regex("""\s*[\-–—:]?\s*\|\s*[\-–—:]?\s*""")
    private val fecha = Regex("""(?<![\d:])\d{1,2}[/-]\d{1,2}(?:[/-]\d{2,4})?(?![\d:])""")
    private val separadoresRepetidos = Regex("""(\s*[|•·]\s*){2,}""")
    private val parentesisVacios = Regex("""[(\[][\s|•·:\-–—]*[)\]]""")
    private val versus = Regex("""\b(vs\.?|v|x|contra)\b""", RegexOption.IGNORE_CASE)
    private val sepAntes = Regex("""[|\-–—@(:\[]\s*$""")
    private val sepDespues = Regex("""^\s*[|\-–—@)\]:]""")
    private val orillas = Regex("""^[\s|:\-–—·•@,/]+|[\s|:\-–—·•@,/(\[]+$""")

    private fun zonaDe(t: String): TimeZone? = when (t.uppercase()) {
        "ET", "EST", "EDT" -> "America/New_York"
        "CT", "CST", "CDT" -> "America/Chicago"
        "MT", "MST" -> "America/Denver"
        "PT", "PST", "PDT" -> "America/Los_Angeles"
        "UK", "GMT", "BST" -> "Europe/London"
        "CET", "CEST", "ESP" -> "Europe/Madrid"
        "CDMX", "MEX", "MX" -> "America/Mexico_City"
        "ARG" -> "America/Argentina/Buenos_Aires"
        "COL" -> "America/Bogota"
        else -> null
    }?.let { TimeZone.getTimeZone(it) }

    /** Lee el nombre (sin recordar); [zona] y [hoyMs] son para las pruebas. */
    fun leer(nombre: String, zona: TimeZone = TimeZone.getDefault(), hoyMs: Long = System.currentTimeMillis()): EventoEnNombre? {
        val n = nombre.replace('\u00A0', ' ').trim()
        val m1 = horaMin.find(n)
        val m2 = if (m1 == null) horaSola.find(n) else null
        val m = m1 ?: m2 ?: return sinHora(n)
        var h = m.groupValues[1].toInt()
        val min = if (m1 != null) m.groupValues[2].toInt() else 0
        val ampm = (if (m1 != null) m.groupValues[3] else m.groupValues[2]).lowercase().replace(Regex("""[\s.]"""), "")
        if (ampm == "pm" && h < 12) h += 12
        if (ampm == "am" && h == 12) h = 0
        // La zona escrita justo después de la hora («8:00 PM ET»).
        var fin = m.range.last + 1
        val z = zonaTexto.find(n.substring(fin))
        val desde = z?.let { zonaDe(it.groupValues[1]) }
        if (z != null && desde != null) fin += z.range.last + 1
        val minuto = if (desde == null) h * 60 + min else {
            val alla = Calendar.getInstance(desde).apply {
                timeInMillis = hoyMs; set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, min); set(Calendar.SECOND, 0)
            }
            val aqui = Calendar.getInstance(zona).apply { timeInMillis = alla.timeInMillis }
            aqui.get(Calendar.HOUR_OF_DAY) * 60 + aqui.get(Calendar.MINUTE)
        }
        // El número de evento al inicio («6: 06:30 | …») se quita solo si es lo único que va antes de la hora.
        val antesDeLaHora = n.substring(0, m.range.first)
        // Solo es evento si la hora va al inicio, pegada a un separador o el nombre dice «vs»
        // (así «Disney XD 1:30» sigue siendo un canal normal).
        val alInicio = antesDeLaHora.isBlank() || indice.matches(antesDeLaHora)
        val junto = sepAntes.containsMatchIn(antesDeLaHora) || sepDespues.containsMatchIn(n.substring(fin))
        if (!alInicio && !junto && !versus.containsMatchIn(n)) return null
        var resto = (if (indice.matches(antesDeLaHora)) "" else antesDeLaHora) + " | " + n.substring(fin)
        resto = resto.replace(fecha, " ")
            .replace(parentesisVacios, " ")
            .replace(separadorJunto, " | ")
            .replace(separadoresRepetidos, " | ")
            .replace(Regex("""\s{2,}"""), " ")
        var antes: String
        do { antes = resto; resto = resto.replace(orillas, "").replace(parentesisVacios, "").trim() } while (resto != antes)
        if (resto.count { it.isLetter() } < 3) return null
        return EventoEnNombre(resto, minuto)
    }
}

/**
 * Canal de evento sin hora en el nombre («Deportes por Evento» y cualquier canal sin guía que traiga el evento):
 * «UEFA Champions League: Real Betis vs Como» → el partido («Real Betis vs Como») y la liga («UEFA Champions League»);
 * «NBA: Lakers @ Celtics» o «Lakers at Celtics»; y «Fórmula 1: Gran Premio de Abu Dhabi» (la liga antes de los dos
 * puntos y el evento después). Con «vs», «contra», «@» o «at» (no con «x» ni «v» sueltas: «Canal X» es un canal
 * normal) y con letras de los dos lados; con dos puntos, solo si la liga es de dos palabras (o de 6 letras o más)
 * y el evento de dos palabras o más («MX: Canal 5» o «VIP: ESPN 2» siguen siendo canales normales).
 */
private val versusFuerte = Regex("""(?<![a-z])(vs\.?|contra|at)(?![a-z])|\s@\s""", RegexOption.IGNORE_CASE)
private val indiceAlInicio = Regex("""^\s*(?:#\s*)?\d{1,3}\s*[.):|\-–]\s*""")
private val separadorLiga = Regex("""\s*(?::|\||\s[\-–—]\s)\s*""")
private val orillasSinHora = Regex("""^[\s|:\-–—·•@,/]+|[\s|:\-–—·•@,/]+$""")
private val espaciosSinHora = Regex("""\s+""")

private fun palabras(s: String) = s.split(espaciosSinHora).count { w -> w.count { it.isLetter() } >= 2 }

internal fun sinHora(n: String): EventoEnNombre? {
    val limpio = n.replaceFirst(indiceAlInicio, "").trim()
    val vs = versusFuerte.find(limpio)
    if (vs == null) {
        val i = limpio.indexOf(':')
        if (i <= 0) return null
        val liga = limpio.substring(0, i).replace(orillasSinHora, "").trim()
        val evento = limpio.substring(i + 1).replace(orillasSinHora, "").trim()
        if (palabras(evento) < 2 || (palabras(liga) < 2 && liga.count { it.isLetter() } < 6)) return null
        return EventoEnNombre(evento, null, liga)
    }
    val antes = limpio.substring(0, vs.range.first)
    val despues = limpio.substring(vs.range.last + 1)
    // la liga: lo que va antes del último separador antes del «vs»
    val sep = separadorLiga.findAll(antes).lastOrNull()
    val liga = sep?.let { antes.substring(0, it.range.first).replace(orillasSinHora, "").trim() }.orEmpty()
    val local = (if (sep != null) antes.substring(sep.range.last + 1) else antes).replace(orillasSinHora, "").trim()
    val visita = despues.replace(orillasSinHora, "").trim()
    if (local.count { it.isLetter() } < 2 || visita.count { it.isLetter() } < 2) return null
    return EventoEnNombre("$local ${vs.value.trim()} $visita", null, liga.takeIf { it.count { c -> c.isLetter() } >= 2 })
}

/** El nombre que se enseña: en los canales de evento, el partido («Chelsea vs Liverpool»); en los demás, el de siempre. */
val Channel.nombreVisible: String get() = EventosEnNombre.de(this)?.titulo ?: name
