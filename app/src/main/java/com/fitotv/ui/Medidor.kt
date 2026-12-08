package com.fitotv.ui

import android.os.SystemClock
import android.view.Choreographer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * Medidor de fluidez (Ajustes → Acerca de FitoTV → Medidor de fluidez). Mide cada cuadro del hilo de la pantalla
 * y, cuando uno sale tarde, anota dónde estabas: la pantalla, la fila, y qué estaba pasando en ese momento (si la
 * columna se movía a otra fila, si se armó una fila nueva, si una portada se abría o se cerraba, si se acababa de
 * cargar YouTube y cuánto después de la última tecla). Así los trabones se arreglan con datos de la tele de
 * verdad y no a ojo. Solo vive en la memoria: al cerrar la app se empieza de cero. No cambia nada de lo que se ve.
 */
object Medidor : Choreographer.FrameCallback {
    /** Lo que se está viendo (lo pone Root y cada fila). */
    @Volatile var pantalla = ""
    @Volatile var fila = ""

    // Lo que pasó hace poco (en tiempo de SystemClock.uptimeMillis): si un cuadro tarde cae cerca, se le cuelga.
    @Volatile private var cambioFilaEn = 0L
    @Volatile private var filaNuevaEn = 0L
    @Volatile private var abriendoHasta = 0L
    @Volatile private var youtubeEn = 0L
    @Volatile var ultimaTecla = 0L

    fun cambioDeFila(clave: Any) {
        val k = clave.toString()
        if (k != fila) {
            fila = k
            cambioFilaEn = SystemClock.uptimeMillis()
        }
    }

    fun filaNueva() { filaNuevaEn = SystemClock.uptimeMillis() }
    fun portadaSeMueve(ms: Long = 280) { abriendoHasta = SystemClock.uptimeMillis() + ms }
    fun youtube() { youtubeEn = SystemClock.uptimeMillis() }

    class Lugar(val nombre: String) {
        /** Cuadros de 50 ms o más (un trabón que se ve) y de 34 a 49 ms (un tirón chiquito). */
        var trabones = 0
        var tirones = 0
        var peor = 0L
        var total = 0L
        var conCambioFila = 0
        var conFilaNueva = 0
        var conPortada = 0
        var conYoutube = 0
        var conTecla = 0
    }

    class Evento(val cuando: Long, val ms: Long, val lugar: String, val causas: String)

    private var corriendo = false
    private var antes = 0L
    var cuadros = 0L; private set
    var trabones = 0; private set
    var tirones = 0; private set
    var desde = 0L; private set
    private val lugares = LinkedHashMap<String, Lugar>()
    private val ultimos = ArrayDeque<Evento>()

    fun empezar() {
        if (corriendo) return
        corriendo = true
        antes = 0L
        if (desde == 0L) desde = System.currentTimeMillis()
        Choreographer.getInstance().postFrameCallback(this)
    }

    fun parar() {
        corriendo = false
        antes = 0L
    }

    fun borrar() {
        cuadros = 0; trabones = 0; tirones = 0
        desde = System.currentTimeMillis()
        lugares.clear()
        ultimos.clear()
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!corriendo) return
        if (antes != 0L) {
            val ms = (frameTimeNanos - antes) / 1_000_000
            cuadros++
            if (ms >= 34) anotar(ms)
        }
        antes = frameTimeNanos
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun anotar(ms: Long) {
        // (más de 3 s sin cuadros: la app estaba en pausa o la tele dormida, no es un trabón)
        if (ms > 3_000) return
        val ahora = SystemClock.uptimeMillis()
        // ¿Qué pasó durante ese cuadro o justo antes? (el cuadro empezó hace ms milisegundos)
        val ventana = ms + 120
        val cambio = ahora - cambioFilaEn < ventana + 400
        val nueva = ahora - filaNuevaEn < ventana
        val portada = ahora - abriendoHasta < ventana
        val yt = ahora - youtubeEn < ventana + 1_500
        val tecla = ahora - ultimaTecla < ventana + 400
        val nombre = listOf(pantalla.ifEmpty { "?" }, fila.ifEmpty { "-" }).joinToString(" · ")
        val l = lugares.getOrPut(nombre) { Lugar(nombre) }
        if (ms >= 50) { l.trabones++; trabones++ } else { l.tirones++; tirones++ }
        l.total += ms
        if (ms > l.peor) l.peor = ms
        if (cambio) l.conCambioFila++
        if (nueva) l.conFilaNueva++
        if (portada) l.conPortada++
        if (yt) l.conYoutube++
        if (tecla) l.conTecla++
        if (ms >= 50) {
            val causas = listOfNotNull(
                "bajando o subiendo de fila".takeIf { cambio },
                "se armó una fila".takeIf { nueva },
                "portada abriéndose".takeIf { portada },
                "YouTube".takeIf { yt },
                "después de una tecla".takeIf { tecla },
            ).joinToString(", ").ifEmpty { "sin tecla (algo que llegó)" }
            ultimos.addLast(Evento(System.currentTimeMillis(), ms, nombre, causas))
            while (ultimos.size > 12) ultimos.removeFirst()
        }
    }

    // ------------------------------------------------------------------ cierres inesperados
    private var archivoCierre: java.io.File? = null

    /** Si la app se cierra por un error, se anota (fecha, el error y dónde) antes de que Android la cierre. */
    /**
     * Pruebas que Fito prende desde la pantalla del Medidor para comparar con números (solo en esta tele, hasta que
     * las apague; nadie más las ve): sin las vistas previas de las portadas, y con las portadas sin abrirse a lo ancho.
     */
    var sinVistasPrevias by androidx.compose.runtime.mutableStateOf(false)
        private set
    var portadasSinAbrir by androidx.compose.runtime.mutableStateOf(false)
        private set
    private var pruebas: android.content.SharedPreferences? = null

    fun prepararPruebas(ctx: android.content.Context) {
        val p = ctx.getSharedPreferences("medidor", android.content.Context.MODE_PRIVATE)
        pruebas = p
        sinVistasPrevias = p.getBoolean("sinVistas", false)
        portadasSinAbrir = p.getBoolean("sinAbrir", false)
    }

    /** Prende o apaga una prueba y empieza a medir de cero (así cada foto es de una sola cosa). */
    fun cambiarSinVistas() {
        sinVistasPrevias = !sinVistasPrevias
        pruebas?.edit()?.putBoolean("sinVistas", sinVistasPrevias)?.apply()
        borrar()
    }

    fun cambiarSinAbrir() {
        portadasSinAbrir = !portadasSinAbrir
        pruebas?.edit()?.putBoolean("sinAbrir", portadasSinAbrir)?.apply()
        borrar()
    }

    fun prepararCierres(dir: java.io.File) {
        archivoCierre = java.io.File(dir, "ultimo_cierre.txt")
        val previo = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { hilo, e ->
            runCatching {
                val fecha = java.text.SimpleDateFormat("d MMM HH:mm:ss", java.util.Locale("es", "MX")).format(java.util.Date())
                val donde = e.stackTrace.take(6).joinToString(" ← ") { "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" }
                val causa = generateSequence(e.cause) { it.cause }.lastOrNull()?.let { " · causa: ${it.javaClass.simpleName}: ${it.message?.take(120)}" } ?: ""
                archivoCierre?.writeText("$fecha · ${pantalla.ifEmpty { "?" }} · ${e.javaClass.simpleName}: ${e.message?.take(160)}$causa\n$donde")
            }
            previo?.uncaughtException(hilo, e)
        }
    }

    /** El último cierre inesperado anotado ("" si nunca). */
    fun ultimoCierre(): String = runCatching { archivoCierre?.takeIf { it.exists() }?.readText() ?: "" }.getOrDefault("")

    /** Los lugares de más a menos tiempo perdido en trabones. */
    fun resumen(): List<Lugar> = lugares.values.sortedByDescending { it.total }

    fun recientes(): List<Evento> = ultimos.toList().asReversed()
}
