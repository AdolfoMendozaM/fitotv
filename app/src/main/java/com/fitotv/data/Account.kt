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

@Serializable
data class Cuenta(
    val ahora: Long = 0,
    val usuario: CuentaUsuario = CuentaUsuario(),
    val acceso: CuentaAcceso = CuentaAcceso(),
    val listas: List<CuentaLista> = emptyList(),
    val perfiles: List<CuentaPerfil> = emptyList(),
    val catalogo: CuentaCatalogo? = null,
)

@Serializable
data class CodigoTele(val codigo: String, val url: String, val expira: Long)

@Serializable
private data class Entrada(val token: String, val cuenta: Cuenta)

@Serializable
private data class Espera(val listo: Boolean = false, val token: String? = null, val cuenta: Cuenta? = null)

@Serializable
private data class Datos(val datos: String? = null, val cambiado: Long = 0)

@Serializable
private data class Falla(val error: String = "")

@Serializable
private data class Visto(val acceso: CuentaAcceso = CuentaAcceso(ok = true))

/** Un error que dijo el servidor ([code] 401: la sesión de esta tele se cerró). */
class AccountException(message: String, val code: Int) : IOException(message)

/**
 * La cuenta de la versión de lanzamiento: la sesión de esta tele y lo que se habla con el servidor.
 * La sesión (y la última respuesta, para abrir sin internet) se guarda en la tele.
 */
class Account(context: Context) {
    private val prefs = context.getSharedPreferences("cuenta", Context.MODE_PRIVATE)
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

    /** La última cuenta que contestó el servidor (para abrir al instante y sin internet). */
    var cached: Cuenta?
        get() = prefs.getString("cuenta", null)?.let { runCatching { json.decodeFromString(Cuenta.serializer(), it) }.getOrNull() }
        private set(v) {
            prefs.edit().apply { if (v == null) remove("cuenta") else putString("cuenta", json.encodeToString(v)) }.apply()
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
                throw AccountException(msg.ifEmpty { "El servidor de FitoTV respondió con un error (${it.code})." }, it.code)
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
    }
}
