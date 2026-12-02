package com.fitotv.data

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * La fuente autenticada de la cuenta (fase 4): el portal le da a esta tele el servidor, el usuario y
 * la contraseña de reproducción. La contraseña nunca se guarda en claro:
 *
 * - En la tele va cifrada con una llave del almacén de llaves de Android (AES-GCM), que no sale del
 *   aparato. En Android 5 (sin ese almacén) queda solo en la memoria privada de FitoTV.
 * - Las direcciones de los videos que se guardan (copia de la lista, «Seguir viendo», detalles) llevan
 *   [USUARIO] y [CLAVE] en lugar de los datos; se ponen los de verdad justo al abrir el video. Así, si
 *   Fito renueva la contraseña, lo guardado sigue sirviendo, y el progreso que se sube al portal no
 *   lleva la contraseña.
 */
object FuenteCuenta {
    /** Lo que va en lugar del usuario y la contraseña en las direcciones guardadas. */
    const val USUARIO = "~fitou~"
    const val CLAVE = "~fitop~"

    private const val ALIAS = "fitotv_fuente"
    private const val PREFS = "fuente"

    @Volatile
    private var prefs: android.content.SharedPreferences? = null

    /** Los datos vigentes (en memoria mientras la app está abierta). */
    @Volatile
    private var actual: Datos? = null

    data class Datos(val servidor: String, val usuario: String, val clave: String)

    fun init(context: Context) {
        if (prefs != null) return
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val p = prefs ?: return
        val servidor = p.getString("servidor", null) ?: return
        val usuario = p.getString("usuario", null) ?: return
        val clave = p.getString("clave", null)?.let { descifrar(it) } ?: return
        actual = Datos(servidor, usuario, clave)
    }

    /** Guarda (o cambia) los datos que mandó el portal. */
    fun guardar(servidor: String, usuario: String, clave: String) {
        val nuevo = Datos(servidor, usuario, clave)
        if (nuevo == actual) return
        actual = nuevo
        prefs?.edit()
            ?.putString("servidor", servidor)
            ?.putString("usuario", usuario)
            ?.putString("clave", cifrar(clave))
            ?.apply()
    }

    /** Sin fuente (se la quitaron o se cerró la sesión): se borra todo. */
    fun olvidar() {
        actual = null
        prefs?.edit()?.clear()?.apply()
    }

    fun datos(): Datos? = actual

    /** La contraseña de verdad de una lista: la de la fuente para la lista de la cuenta, la suya para las demás. */
    fun claveDe(p: Playlist): String = if (esFuente(p)) actual?.clave.orEmpty() else p.pass

    /** La lista de la fuente de la cuenta (la compartida de usuario y contraseña). */
    fun esFuente(p: Playlist?): Boolean = p != null && p.profileId == "*" && p.kind == ListKind.XTREAM

    /** Una dirección guardada → la que se abre (con el usuario y la contraseña vigentes). */
    fun mostrar(url: String): String {
        val d = actual ?: return url
        return FuenteUrls.mostrar(url, d.usuario, d.clave)
    }

    /** Una dirección con los datos → la que se guarda (sin la contraseña). */
    fun ocultar(url: String): String {
        val d = actual ?: return url
        return FuenteUrls.ocultar(url, d.usuario, d.clave)
    }

    /** ¿Sale este video de la fuente de la cuenta? (por su servidor, o porque ya va sin contraseña). */
    fun deLaFuente(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        if (FuenteUrls.oculta(url)) return true
        val d = actual ?: return false
        return FuenteUrls.mismoServidor(url, d.servidor)
    }

    // ----- Cifrado con el almacén de llaves de Android -----

    private fun llave(): SecretKey? {
        if (Build.VERSION.SDK_INT < 23) return null
        return runCatching {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (ks.getKey(ALIAS, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
                init(
                    KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build(),
                )
                generateKey()
            }
        }.getOrNull()
    }

    private fun cifrar(texto: String): String {
        val k = llave() ?: return "p:" + texto // Android 5: solo la memoria privada de la app
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, k)
        val ct = c.doFinal(texto.toByteArray(Charsets.UTF_8))
        return "k:" + Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(ct, Base64.NO_WRAP)
    }

    private fun descifrar(s: String): String? = runCatching {
        when {
            s.startsWith("p:") -> s.substring(2)
            s.startsWith("k:") -> {
                val (iv, ct) = s.substring(2).split(":").let { it[0] to it[1] }
                val c = Cipher.getInstance("AES/GCM/NoPadding")
                c.init(Cipher.DECRYPT_MODE, llave(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
                String(c.doFinal(Base64.decode(ct, Base64.NO_WRAP)), Charsets.UTF_8)
            }
            else -> null
        }
    }.getOrNull()
}

/** Lo que no depende de Android (se prueba en la compu). */
object FuenteUrls {
    private val oculto = "/${FuenteCuenta.USUARIO}/${FuenteCuenta.CLAVE}/"

    fun oculta(url: String): Boolean = url.contains(oculto)

    /** ".../live/ana/secreta/12.ts" → ".../live/~fitou~/~fitop~/12.ts" (solo ese tramo exacto). */
    fun ocultar(url: String, usuario: String, clave: String): String {
        if (usuario.isEmpty() || clave.isEmpty()) return url
        val tramo = "/$usuario/$clave/"
        return if (url.contains(tramo)) url.replace(tramo, oculto) else url
    }

    fun mostrar(url: String, usuario: String, clave: String): String =
        if (url.contains(oculto)) url.replace(oculto, "/$usuario/$clave/") else url

    /** Mismo servidor (protocolo, nombre y puerto) que [servidor]. */
    fun mismoServidor(url: String, servidor: String): Boolean {
        val a = origen(url) ?: return false
        return a == origen(servidor)
    }

    /** "http://srv:8080/live/…" → "http://srv:8080" (null si no se entiende). */
    fun origen(u: String): String? = runCatching {
        val x = java.net.URI(u.substringBefore('|').trim())
        val host = x.host?.lowercase() ?: return null
        val port = if (x.port > 0) x.port else if (x.scheme.equals("https", true)) 443 else 80
        "${x.scheme?.lowercase()}://$host:$port"
    }.getOrNull()
}
