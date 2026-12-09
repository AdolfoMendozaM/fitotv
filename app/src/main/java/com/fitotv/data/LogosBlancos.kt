package com.fitotv.data

import android.util.Log
import androidx.compose.runtime.mutableStateOf
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.text.Normalizer

/**
 * Logos en blanco para los canales que el proveedor manda sin logo (o con uno que no abre): los arma GitHub
 * (.github/scripts/logos_blancos.py) y los deja en la rama «guias-listas»: logos/indice.json y logos/<id>.png.
 * El índice va por un código del nombre del canal (nunca el nombre: el archivo es público); aquí se saca
 * igual que allá, y el Roku igual. Se baja al abrir la app y se vuelve a revisar cada 6 horas.
 */
object LogosBlancos {
    private const val BASE = "https://raw.githubusercontent.com/AdolfoMendozaM/fitotv/guias-listas/logos/"
    private const val CDN = "https://cdn.jsdelivr.net/gh/AdolfoMendozaM/fitotv@guias-listas/logos/"
    private const val CADA = 6 * 3600_000L

    /** código del nombre → id del archivo. Es estado de Compose: al llegar el índice, los logos se vuelven a pintar. */
    private val indice = mutableStateOf<Map<String, String>>(emptyMap())
    private val porNombre = HashMap<String, String>()
    @Volatile private var archivo: File? = null
    @Volatile private var revisado = 0L

    // Las mismas palabras que se quitan en GitHub (logos_blancos.py: RUIDO y CALIDAD).
    private val RUIDO = setOf(
        "hd", "fhd", "uhd", "sd", "4k", "8k", "hevc", "h265", "h264", "fullhd", "1080p", "720p", "1080", "720", "480p",
        "channel", "canal", "latino", "latin", "latinoamerica", "latam", "lat", "la", "mexico", "mx", "en",
        "east", "west", "este", "oeste", "feed", "central", "panregional", "tv", "network", "senal",
    )
    private val CALIDAD = setOf("hd", "fhd", "uhd", "sd", "4k", "8k", "hevc", "fullhd")
    private val PARTIR = Regex("[^a-z0-9+]+")
    private val MARCAS = Regex("\\p{Mn}+")

    private fun conLetra(ws: List<String>) = ws.any { w -> w.any { it in 'a'..'z' } }

    /** La clave del nombre: minúsculas sin acentos, sin calidad, país ni relleno (como clave_logo en GitHub). */
    fun clave(nombre: String): String {
        val folded = MARCAS.replace(Normalizer.normalize(nombre.lowercase(), Normalizer.Form.NFD), "").replace("&", "")
        val ws = folded.split(PARTIR).filter { it.isNotEmpty() }
        var q = ws.filter { it !in RUIDO }
        if (!conLetra(q)) q = ws.filter { it !in CALIDAD }
        return if (conLetra(q)) q.joinToString(" ") else ""
    }

    fun codigo(nombre: String): String {
        val k = clave(nombre)
        if (k.isEmpty()) return ""
        val d = MessageDigest.getInstance("SHA-256").digest(k.toByteArray(Charsets.UTF_8))
        return d.joinToString("") { "%02x".format(it) }.take(16)
    }

    /** El logo en blanco de un canal (por su nombre), o null si GitHub no le encontró. */
    fun url(nombre: String): String? {
        val idx = indice.value
        if (idx.isEmpty() || nombre.isBlank()) return null
        val id = synchronized(porNombre) { porNombre.getOrPut(nombre) { idx[codigo(nombre)] ?: "" } }
        return if (id.isEmpty()) null else "$BASE$id.png"
    }

    /** Al abrir la app y al regresar a ella: lee lo guardado y, si ya toca, baja el índice otra vez (sin esperar). */
    fun revisar(dir: File) {
        val f = archivo ?: File(dir, "logos_blancos.json").also { archivo = it }
        if (indice.value.isEmpty() && f.exists()) leer(f.readText())
        val ahora = System.currentTimeMillis()
        if (ahora - revisado < CADA && indice.value.isNotEmpty()) return
        if (ahora - f.lastModified() < CADA && indice.value.isNotEmpty()) { revisado = ahora; return }
        revisado = ahora
        Thread {
            for (base in listOf(BASE, CDN)) {
                try {
                    val texto = Http.open(base + "indice.json") { it.readBytes().toString(Charsets.UTF_8) }
                    if (leer(texto)) {
                        f.writeText(texto)
                        return@Thread
                    }
                } catch (e: Exception) {
                    Log.i("FitoLogos", "no se pudo bajar el índice de logos: ${e.javaClass.simpleName}")
                }
            }
        }.apply { isDaemon = true; name = "logos-blancos" }.start()
    }

    private fun leer(texto: String): Boolean = try {
        val k = JSONObject(texto).getJSONObject("k")
        val m = HashMap<String, String>(k.length() * 2)
        for (c in k.keys()) m[c] = k.getString(c)
        synchronized(porNombre) { porNombre.clear() }
        indice.value = m
        Log.i("FitoLogos", "logos en blanco: ${m.size} nombres")
        true
    } catch (e: Exception) {
        false
    }
}
