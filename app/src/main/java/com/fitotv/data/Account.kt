package com.fitotv.data

import android.content.Context
import android.os.Build
import android.provider.Settings
import com.fitotv.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

// ----- Lo que contesta el servidor de FitoTV (portal/src/index.js) -----

@Serializable
data class CuentaUsuario(val nombre: String = "", val usuario: String = "", val cambiarClave: Boolean = false)

/** Si puede ver; si no, [motivo]: vencido, pausado, baja o prueba_terminada. [hasta] en ms. */
@Serializable
data class CuentaAcceso(val ok: Boolean = false, val motivo: String? = null, val hasta: Long? = null, val prueba: Boolean = false, val ilimitado: Boolean = false)

@Serializable
data class CuentaLista(val id: String, val nombre: String, val url: String)

@Serializable
data class CuentaPerfil(
    val id: String,
    val nombre: String,
    val avatar: String = "",
    val infantil: Boolean = false,
    @SerialName("lista_id") val listaId: String? = null,
    val creado: Long = 0,
    val cambiado: Long = 0,
    val borrado: Boolean = false,
)

/** Películas y Series del portal: la tele vuelve a bajar el catálogo solo cuando cambia [version]. */
@Serializable
data class CuentaCatalogo(val version: Long = 0)

/**
 * La fuente autenticada que Fito le asignó a la cuenta (solo llega con el interruptor general del portal
 * prendido). [id] es el de la cuenta externa: la lista se llama «a» + id y no cambia aunque cambie la
 * contraseña. [vence] en ms (null: no se sabe o no vence).
 */
@Serializable
data class CuentaFuente(
    val id: String,
    val nombre: String = "",
    val servidor: String,
    val usuario: String,
    val clave: String = "",
    val max: Int = 0,
    val vence: Long? = null,
    /** El código de la guía de la Fuente que arma GitHub (la misma del Roku). */
    val guia: String = "",
)

@Serializable
data class Cuenta(
    val ahora: Long = 0,
    val usuario: CuentaUsuario = CuentaUsuario(),
    val acceso: CuentaAcceso = CuentaAcceso(),
    val listas: List<CuentaLista> = emptyList(),
    val perfiles: List<CuentaPerfil> = emptyList(),
    val catalogo: CuentaCatalogo? = null,
    val fuente: CuentaFuente? = null,
)

/** Otra tele que está viendo algo ahora (para el aviso de reproducciones). */
@Serializable
data class TeleViendo(val nombre: String = "", val viendo: String = "", val desde: Long = 0)

@Serializable
private data class TelesViendo(val teles: List<TeleViendo> = emptyList())

@Serializable
private data class ReproViendo(val tele: String = "", val contenido: String = "", val desde: Long = 0)

@Serializable
private data class ReproLleno(val error: String = "", val max: Int = 0, val viendo: List<ReproViendo> = emptyList())

/** Lo que contesta el portal al empezar a reproducir algo de la fuente. */
sealed interface Reproduccion {
    data object Si : Reproduccion
    /** Ya hay tantas reproducciones como el máximo de la cuenta: en qué teles se está viendo. */
    data class Lleno(val mensaje: String, val viendo: List<TeleViendo>) : Reproduccion
}

@Serializable
data class CodigoTele(val codigo: String, val url: String, val expira: Long)

@Serializable
private data class Entrada(val token: String, val cuenta: Cuenta)

@Serializable
private data class Espera(val listo: Boolean = false, val token: String? = null, val cuenta: Cuenta? = null)

@Serializable
private data class Datos(val datos: String? = null, val cambiado: Long = 0)

@Serializable
private data class Reparto(val reparto: String = "", val direccion: String = "")

@Serializable
private data class Falla(val error: String = "")

@Serializable
private data class Visto(val acceso: CuentaAcceso = CuentaAcceso(ok = true))

/** Un error que dijo el servidor ([code] 401: la sesión de esta tele se cerró). [cuerpo]: lo que contestó. */
class AccountException(message: String, val code: Int, val cuerpo: String = "") : IOException(message)

/**
 * La cuenta de la versión de lanzamiento: la sesión de esta tele y lo que se habla con el servidor.
 * La sesión (y la última respuesta, para abrir sin internet) se guarda en la tele.
 */
class Account(context: Context) {
    private val prefs = context.getSharedPreferences("cuenta", Context.MODE_PRIVATE)

    init {
        FuenteCuenta.init(context)
    }
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val appContext = context.applicationContext

    /** Solo para pruebas en el emulador: otra dirección del servidor. */
    @Volatile
    var baseOverride: String? = null

    private val base: String get() = (baseOverride ?: BuildConfig.PORTAL_URL).trimEnd('/')

    val loggedIn: Boolean get() = token != null

    private var token: String?
        get() = prefs.getString("token", null)
        set(v) {
            prefs.edit().apply { if (v == null) remove("token") else putString("token", v) }.apply()
        }

    /**
     * La última cuenta que contestó el servidor (para abrir al instante y sin internet). La contraseña
     * de la fuente no se guarda aquí: va cifrada aparte (FuenteCuenta).
     */
    var cached: Cuenta?
        get() = prefs.getString("cuenta", null)?.let { runCatching { json.decodeFromString(Cuenta.serializer(), it) }.getOrNull() }
        private set(v) {
            if (v != null) {
                val f = v.fuente
                if (f == null) FuenteCuenta.olvidar()
                else if (f.clave.isNotEmpty()) FuenteCuenta.guardar(f.servidor, f.usuario, f.clave)
            }
            val guardar = v?.let { c -> c.fuente?.let { c.copy(fuente = it.copy(clave = "")) } ?: c }
            prefs.edit().apply { if (guardar == null) remove("cuenta") else putString("cuenta", json.encodeToString(guardar)) }.apply()
        }

    /** Cómo se llama esta tele en el portal ("Sala", el nombre que le puso su dueño, o el modelo). */
    private fun tele() = buildJsonObject {
        val name = runCatching { Settings.Global.getString(appContext.contentResolver, "device_name") }.getOrNull()
        put("nombre", (name ?: Build.MODEL ?: "Tele").take(40))
        put("modelo", "${Build.MANUFACTURER} ${Build.MODEL}".trim().take(60))
    }

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private suspend fun call(method: String, path: String, body: String? = null, auth: Boolean = true): String = withContext(Dispatchers.IO) {
        val b = Request.Builder().url(base + path).header("Cache-Control", "no-cache")
        if (auth) token?.let { b.header("Authorization", "Bearer $it") }
        b.method(method, body?.toRequestBody(jsonType) ?: if (method == "GET" || method == "DELETE") null else "{}".toRequestBody(jsonType))
        val res = try {
            Http.client.newCall(b.build()).execute()
        } catch (e: IOException) {
            throw IOException("No hay conexión con FitoTV. Revisa el internet de la tele.", e)
        }
        res.use {
            val text = it.body?.string().orEmpty()
            if (!it.isSuccessful) {
                val msg = runCatching { json.decodeFromString(Falla.serializer(), text).error }.getOrNull().orEmpty()
                throw AccountException(msg.ifEmpty { "El servidor de FitoTV respondió con un error (${it.code})." }, it.code, text)
            }
            text
        }
    }

    private fun saveLogin(e: Entrada): Cuenta {
        token = e.token
        cached = e.cuenta
        return e.cuenta
    }

    suspend fun entrar(usuario: String, clave: String): Cuenta {
        val body = buildJsonObject {
            put("usuario", usuario.trim())
            put("clave", clave)
            put("tele", tele())
        }
        return saveLogin(json.decodeFromString(Entrada.serializer(), call("POST", "/api/entrar", body.toString(), auth = false)))
    }

    /** Código para entrar con el celular (se escanea el QR o se escribe en la página). */
    suspend fun pedirCodigo(): CodigoTele =
        json.decodeFromString(CodigoTele.serializer(), call("POST", "/api/codigo", buildJsonObject { put("tele", tele()) }.toString(), auth = false))

    /** La cuenta, si ya aprobaron el código desde el celular; null si sigue esperando. */
    suspend fun revisarCodigo(codigo: String): Cuenta? {
        val r = json.decodeFromString(Espera.serializer(), call("GET", "/api/codigo/${codigo.replace("-", "")}", auth = false))
        if (!r.listo || r.token == null || r.cuenta == null) return null
        return saveLogin(Entrada(r.token, r.cuenta))
    }

    suspend fun cuenta(): Cuenta {
        val c = json.decodeFromString(Cuenta.serializer(), call("GET", "/api/cuenta"))
        cached = c
        return c
    }

    /** Eventos que Fito agregó en el portal (los de la guía los busca la tele sola). */
    suspend fun eventos(): EventosPortal =
        json.decodeFromString(EventosPortal.serializer(), call("GET", "/api/eventos"))

    /**
     * Lo que el portal busca en TMDB y OMDb con sus llaves (la foto horizontal, la sinopsis en español y
     * Rotten Tomatoes): ((id, nombre, tipo), año) → por id.
     */
    /** Un título que se le pide al portal: [tipo] "peli" o "serie"; [tmdb] su número en TMDB si el proveedor lo manda. */
    data class TituloPedido(val id: String, val nombre: String, val tipo: String, val anio: String, val tmdb: String, val ficha: Boolean = false)

    suspend fun fondos(titulos: List<TituloPedido>): Fondos {
        val cuerpo = buildJsonObject {
            put("titulos", kotlinx.serialization.json.buildJsonArray {
                for (t in titulos) add(buildJsonObject {
                    put("id", t.id); put("nombre", t.nombre); put("tipo", t.tipo); put("anio", t.anio)
                    if (t.tmdb.isNotEmpty()) put("tmdb", t.tmdb)
                    // Abierto en su ficha: si no tiene tráiler en latino, el portal lo busca en YouTube.
                    if (t.ficha) put("ficha", true)
                })
            })
        }
        return json.decodeFromString(Fondos.serializer(), call("POST", "/api/fondos", cuerpo.toString()))
    }

    /** Películas y Series del portal (JSON), con la sesión de esta tele. */
    suspend fun catalogo(): String = call("GET", "/api/catalogo")

    /** Temporadas y episodios de una serie del portal (JSON). */
    suspend fun catalogoSerie(id: String): String = call("GET", "/api/catalogo/serie/$id")

    /**
     * Le avisa al portal que un canal, una película o un episodio se vio bien ([ok]) o con qué error
     * contestó su servidor ([codigo]). El portal solo guarda cuándo, no qué tele ni quién lo vio.
     */
    suspend fun senal(tipo: String, id: String?, url: String, ok: Boolean, codigo: Int?) {
        call("POST", "/api/senal", buildJsonObject {
            put("tipo", tipo)
            if (id != null) put("id", id)
            put("url", url)
            put("ok", ok)
            if (codigo != null) put("codigo", codigo)
        }.toString())
    }

    /** Una guía corregida por alguien de la familia (desde el portal). */
    @kotlinx.serialization.Serializable
    data class GuiaCorregida(val clave: String, val alt: String = "", val guia: String = "", val correr: Int = 0, val quien: String = "", val cambiada: Long = 0)

    @kotlinx.serialization.Serializable
    data class GuiasCorregidas(val guias: List<GuiaCorregida> = emptyList(), val ahora: Long = 0)

    /** El Top 10 de hoy (lo calcula el portal cada mañana). */
    suspend fun top10(): TopDiez.Lista = json.decodeFromString(TopDiez.Lista.serializer(), call("GET", "/api/top10"))

    /**
     * Un perfil vio un rato una película o un episodio de una serie: cuenta para el Top 10. El portal solo
     * guarda una huella del perfil (no quién es) y lo borra a los 8 días. [tipo] "peli" o "serie".
     */
    suspend fun topVisto(perfil: String, tipo: String, nombre: String, anio: String, tmdb: String) {
        call("POST", "/api/top/visto", buildJsonObject {
            put("perfil", perfil); put("tipo", tipo); put("nombre", nombre); put("anio", anio)
            if (tmdb.isNotEmpty()) put("tmdb", tmdb)
        }.toString())
    }

    /** Lo que corrigieron las teles de la familia desde [desde] (hora del portal). */
    suspend fun guias(desde: Long): GuiasCorregidas =
        json.decodeFromString(GuiasCorregidas.serializer(), call("GET", "/api/guias?desde=$desde"))

    /** Sube lo que se corrigió en esta tele, para que se vea así en todas (y le avise a Fito). */
    suspend fun subirGuia(clave: String, alt: String, guia: String, correr: Int, canal: String, num: Int) {
        call("POST", "/api/guias", buildJsonObject {
            put("clave", clave); put("alt", alt); put("guia", guia); put("correr", correr); put("canal", canal); put("num", num)
        }.toString())
    }

    /**
     * Reproducciones de la fuente de la cuenta: [accion] iniciar, latido (cada 30 s) o terminar.
     * Si ya hay tantas como el máximo, el portal contesta 409 con el aviso y dónde se está viendo.
     * Se guarda el nombre de lo que se ve, nunca su dirección.
     */
    suspend fun reproduccion(accion: String, contenido: String = "", perfil: String? = null): Reproduccion {
        return try {
            call("POST", "/api/reproduccion", buildJsonObject {
                put("accion", accion)
                put("contenido", contenido.take(80))
                if (perfil != null) put("perfil", perfil)
            }.toString())
            Reproduccion.Si
        } catch (e: AccountException) {
            if (e.code != 409) throw e
            val r = runCatching { json.decodeFromString(ReproLleno.serializer(), e.cuerpo) }.getOrDefault(ReproLleno())
            Reproduccion.Lleno(r.error.ifEmpty { e.message.orEmpty() }, r.viendo.map { TeleViendo(it.tele, it.contenido, it.desde) })
        }
    }

    /** Lo que dijo la fuente al preguntarle por la cuenta (vencimiento en ms, -1 sin vencimiento). */
    suspend fun fuenteEstado(estado: String, vence: Long, max: Int) {
        call("POST", "/api/fuente/estado", buildJsonObject {
            put("estado", estado)
            put("vence", if (vence > 0) vence else 0)
            put("max", max)
        }.toString())
    }

    /** Las otras teles de esta cuenta que están viendo algo ahora (sin esta). */
    suspend fun otrasViendo(): List<TeleViendo> =
        json.decodeFromString(TelesViendo.serializer(), call("GET", "/api/viendo")).teles

    /** Lo que está viendo esta tele ("" al dejar de ver); contesta si sigue teniendo acceso. */
    suspend fun viendo(canal: String): Boolean {
        val r = call("POST", "/api/viendo", buildJsonObject { put("canal", canal.take(80)) }.toString())
        return runCatching { json.decodeFromString(Visto.serializer(), r).acceso.ok }.getOrDefault(true)
    }

    suspend fun cambiarClave(nueva: String) {
        call("POST", "/api/clave", buildJsonObject { put("nueva", nueva) }.toString())
        cached = cached?.let { it.copy(usuario = it.usuario.copy(cambiarClave = false)) }
    }

    suspend fun guardarPerfil(p: Profile, cambiado: Long) {
        val body = buildJsonObject {
            put("nombre", p.name)
            put("avatar", p.avatar)
            put("infantil", p.kids)
            p.activeListId?.let { put("lista_id", it) }
            put("creado", p.createdAt)
            put("cambiado", cambiado)
        }
        call("PUT", "/api/perfiles/${p.id}", body.toString())
    }

    suspend fun borrarPerfil(id: String) {
        call("DELETE", "/api/perfiles/$id")
    }

    /** El reparto y la dirección de un título de TMDB (para la ficha, si el proveedor no los trae). */
    suspend fun reparto(serie: Boolean, tmdb: Long): Pair<String, String> {
        val body = buildJsonObject {
            put("tipo", if (serie) "serie" else "peli")
            put("id", tmdb)
        }
        val r = json.decodeFromString(Reparto.serializer(), call("POST", "/api/reparto", body.toString()))
        return r.reparto to r.direccion
    }

    /** Favoritos, recientes y lo que dejó a medias un perfil (JSON) y cuándo cambió. */
    suspend fun datos(perfil: String): Pair<String?, Long> {
        val d = json.decodeFromString(Datos.serializer(), call("GET", "/api/perfiles/$perfil/datos"))
        return d.datos to d.cambiado
    }

    suspend fun guardarDatos(perfil: String, datos: String, cambiado: Long) {
        val body = buildJsonObject {
            put("datos", datos)
            put("cambiado", cambiado)
        }
        call("PUT", "/api/perfiles/$perfil/datos", body.toString())
    }

    /** Cierra la sesión de esta tele (también en el servidor, si se puede). */
    suspend fun salir() {
        runCatching { call("POST", "/api/salir") }
        olvidar()
    }

    fun olvidar() {
        token = null
        cached = null
        FuenteCuenta.olvidar()
    }
}

@Serializable
data class EventoPortal(
    val id: String,
    val titulo: String,
    val canal: String,
    val tipo: String = "",
    val inicio: Long,
    val fin: Long,
    @SerialName("en_fila") val enFila: Boolean = true,
    @SerialName("en_novedades") val enNovedades: Boolean = false,
    @SerialName("imagen_fila") val imagenFila: String = "",
    @SerialName("imagen_novedades") val imagenNovedades: String = "",
)

@Serializable
data class EventosPortal(val eventos: List<EventoPortal> = emptyList(), val automaticos: Boolean = false)

@Serializable
data class Fondos(val fondos: Map<String, String> = emptyMap(), val datos: Map<String, ExtraTitulo> = emptyMap())

/** Sinopsis en español (TMDB) y calificaciones: Rotten Tomatoes («92%») e IMDb («7.8»). */
@Serializable
data class ExtraTitulo(
    val sinopsis: String = "",
    val rt: String = "",
    val imdb: String = "",
    val trailer: String = "",
    /** El tráiler del portal está en español (se prefiere al del proveedor, que suele venir en inglés). */
    @SerialName("trailer_es") val trailerEs: Boolean = false,
    /** Otros tráilers del portal, en orden: si YouTube no deja ver uno fuera de su página, se pasa al siguiente. */
    val trailers: List<String> = emptyList(),
    /** El idioma de cada uno de [trailers], en el mismo orden: lat, en, es (sin país), esp (España), otro; "" si no se sabe. */
    @SerialName("trailers_idioma") val trailersIdioma: List<String> = emptyList(),
    /** El número del título en TMDB (para pedir su reparto) y el reparto y la dirección, si ya se pidieron. */
    val tmdb: Long = 0,
    val reparto: String = "",
    val direccion: String = "",
    /** El logo del título (PNG sin fondo) de TMDB. */
    val logo: String = "",
    /** El póster sin letras de TMDB (para poner el logo encima). */
    val poster: String = "",
    /** Fecha de estreno (películas) o de su primer episodio (series): «2025-10-31». */
    val estreno: String = "",
    /** Series: el último episodio que salió (temporada, episodio y fecha). */
    val temporada: Int = 0,
    val episodio: Int = 0,
    @SerialName("ep_fecha") val epFecha: String = "",
    /** Clasificación («13+», «Todos») y géneros («Drama, Misterio») para la línea bajo el logo. */
    val clasif: String = "",
    val generos: String = "",
)
