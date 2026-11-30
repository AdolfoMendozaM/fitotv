package com.fitotv.player

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.HttpDataSource
import com.fitotv.data.Channel
import com.fitotv.data.ContentKind
import kotlinx.coroutines.delay

/**
 * Solo para pruebas en el emulador: reproduce cada canal en vivo con el mismo reproductor de la
 * app, uno por uno y con calma, y anota en el registro si se vio, si falló y por qué. Escribe solo
 * nombres y grupos (nunca direcciones).
 */
object ChannelCheck {
    private const val TAG = "FitoRevisar"

    suspend fun run(context: Context, all: List<Channel>) {
        val live = all.filter { it.kind == ContentKind.LIVE }
        Log.i(TAG, "REVISAR|inicio|${live.size}")
        live.forEachIndexed { i, ch ->
            val r = check(context, ch)
            Log.i(TAG, "REVISAR|$i|$r|${ch.group.replace('|', '/')}|${ch.name.replace('|', '/')}")
            delay(2_000)
        }
        Log.i(TAG, "REVISAR|fin")
    }

    private suspend fun check(context: Context, ch: Channel): String {
        val p = FitoPlayer(context, muted = true)
        var result: String? = null
        var readyAt = 0L
        var readyPos = 0L
        val t0 = SystemClock.elapsedRealtime()
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                if (p.recoverAudio(error)) return
                val code = httpCode(error)
                val wait = if (code == 429) retryAfter(error) else ""
                result = "error|${error.errorCodeName}|${code ?: ""}${if (wait.isNotEmpty()) " espera $wait s" else ""}"
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY && readyAt == 0L) {
                    readyAt = SystemClock.elapsedRealtime()
                    readyPos = p.exo.currentPosition
                }
            }
        }
        p.exo.addListener(listener)
        try {
            p.play(ch)
            while (result == null) {
                delay(250)
                val now = SystemClock.elapsedRealtime()
                if (readyAt > 0 && p.exo.currentPosition - readyPos > 2_500) {
                    result = "ok|${readyAt - t0}"
                } else if (now - t0 > 20_000) {
                    result = if (readyAt > 0) "atorado|${readyAt - t0}" else "lento|${p.exo.playbackState}"
                }
            }
        } finally {
            p.exo.removeListener(listener)
            p.release()
        }
        return result ?: "?"
    }

    private fun retryAfter(e: PlaybackException): String {
        var c: Throwable? = e.cause
        repeat(5) {
            val ex = c as? HttpDataSource.InvalidResponseCodeException
            if (ex != null) return ex.headerFields.entries.firstOrNull { it.key.equals("Retry-After", true) }?.value?.firstOrNull().orEmpty()
            c = c?.cause
        }
        return ""
    }

    private fun httpCode(e: PlaybackException): Int? {
        var c: Throwable? = e.cause
        repeat(5) {
            if (c is HttpDataSource.InvalidResponseCodeException) return (c as HttpDataSource.InvalidResponseCodeException).responseCode
            c = c?.cause
        }
        return null
    }
}
