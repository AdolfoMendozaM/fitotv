package com.fitotv.player

import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import java.io.IOException

/**
 * Canal en vivo por .ts sin trabas ni repeticiones cuando el proveedor corta (Fito, 5 dic 2026; 18 dic:
 * reintentos y empate por la hora del video, en LectorVivo).
 *
 * Los proveedores cortan la conexión de vez en cuando (o se cae un momento). En cuanto pasa, se vuelve a
 * pedir el mismo canal por dentro (el video sigue con lo guardado mientras tanto) y se sigue justo después de
 * lo último que se entregó: el reproductor recibe una sola señal continua. Si no se puede, se hace lo de
 * antes: se avisa fin de señal y el reproductor vuelve a abrir el canal. Siempre una sola conexión a la vez.
 */
@OptIn(UnstableApi::class)
internal class VivoSinCortes(
    private val normal: DataSource,
    private val paraVivo: DataSource,
    private val esVivo: (Uri) -> Boolean,
    /** Cuánto video tiene guardado el reproductor ahora (ms). */
    private val reserva: () -> Long,
    private val alCortar: (CorteVivo) -> Unit,
) : DataSource {

    private var upstream: DataSource = normal
    private var spec: DataSpec? = null
    private var lector: LectorVivo? = null

    override fun addTransferListener(transferListener: TransferListener) {
        normal.addTransferListener(transferListener)
        paraVivo.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec
        lector = null
        val quiereVivo = dataSpec.position == 0L && dataSpec.length == C.LENGTH_UNSET.toLong() && esVivo(dataSpec.uri)
        upstream = if (quiereVivo) paraVivo else normal
        val n = upstream.open(dataSpec)
        // Una señal en vivo no dice cuánto mide; si lo dice, es un archivo y se lee como siempre.
        if (quiereVivo && n == C.LENGTH_UNSET.toLong()) {
            val up = upstream
            lector = LectorVivo(
                con = object : ConexionVivo {
                    override fun abrir() {
                        up.open(spec ?: throw IOException("sin señal"))
                    }

                    override fun leer(b: ByteArray, o: Int, n: Int): Int {
                        val r = up.read(b, o, n)
                        return if (r == C.RESULT_END_OF_INPUT) -1 else r
                    }

                    override fun cerrar() = up.close()
                },
                reserva = reserva,
                codigoHttp = { codigo(it) },
                pideEsperar = { retryAfter(it) },
                alCortar = alCortar,
                log = { Log.i(TAG, it) },
            )
        }
        return n
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val l = lector ?: return upstream.read(buffer, offset, length)
        val r = l.leer(buffer, offset, length)
        return if (r < 0) C.RESULT_END_OF_INPUT else r
    }

    override fun getUri(): Uri? = upstream.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    override fun close() {
        lector = null
        upstream.close()
    }

    private companion object {
        /** Mismo nombre que el registro del video (para verlo junto en el registro). */
        const val TAG = "FitoVideo"

        fun respuesta(e: Throwable): HttpDataSource.InvalidResponseCodeException? {
            var c: Throwable? = e
            repeat(6) {
                (c as? HttpDataSource.InvalidResponseCodeException)?.let { return it }
                c = c?.cause?.takeIf { it !== c }
            }
            return null
        }

        fun codigo(e: IOException): Int? = respuesta(e)?.responseCode

        /** Lo que pide esperar el proveedor con «demasiados pedidos» (429), entre 1 y 30 s. */
        fun retryAfter(e: IOException): Long? {
            val r = respuesta(e) ?: return null
            if (r.responseCode != 429) return null
            val v = r.headerFields.entries.firstOrNull { it.key.equals("Retry-After", true) }?.value?.firstOrNull()?.trim()?.toLongOrNull()
            return ((v ?: 5L) * 1000L).coerceIn(1_000L, 30_000L)
        }
    }
}
