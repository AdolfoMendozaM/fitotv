package com.fitotv.player

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import android.view.SurfaceView
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

/**
 * La tele a la velocidad del canal (6 dic 2026): los canales de Europa van a 50 cuadros por segundo y la tele, a
 * 60; para llenar la diferencia repite un cuadro de cada cinco y en las tomas que se mueven (un paneo en el
 * fútbol) se ven micro tirones parejos, como «lag». Con la tele a 50 Hz se ven lisos.
 *
 * Solo si en la tele está «Coincidir con la velocidad de fotogramas del contenido: Siempre» (Android 12 o más):
 * cambiar la velocidad deja la pantalla en negro uno o dos segundos, y eso lo decide quien tiene la tele.
 * Se cambia solo cuando hace falta (50 o 25 en una tele a 60, o 24 de las películas); 59.94 en 60 no se toca.
 */
@UnstableApi
object AjusteCuadros {
    fun activo(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) return false
        val dm = context.getSystemService(DisplayManager::class.java) ?: return false
        return dm.matchContentFrameRateUserPreference == DisplayManager.MATCH_CONTENT_FRAMERATE_ALWAYS
    }

    /** Mide a cuántos cuadros va el video y, si la tele no va a esa velocidad, se la pide. Corre mientras se ve. */
    suspend fun seguir(context: Context, player: FitoPlayer, vista: PlayerView) {
        if (Build.VERSION.SDK_INT < 31 || !activo(context)) return
        val sv = vista.videoSurfaceView as? SurfaceView ?: return
        player.exo.setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF)
        var pedido = 0f
        try {
            delay(2_500)
            while (true) {
                val a = cuadros(player)
                val t0 = SystemClock.elapsedRealtime()
                delay(2_000)
                val b = cuadros(player)
                val seg = (SystemClock.elapsedRealtime() - t0) / 1000f
                if (a != null && b != null && b > a && player.exo.isPlaying) {
                    val fps = estandar((b - a) / seg)
                    val tele = vista.display?.refreshRate ?: 0f
                    if (fps != null && fps != pedido && (pedido > 0f || !compatible(tele, fps))) {
                        Log.i("FitoVideo", "velocidad: el video va a $fps cuadros y la tele a $tele Hz: se le pide $fps")
                        sv.holder.surface.takeIf { it.isValid }?.setFrameRate(fps, Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE, Surface.CHANGE_FRAME_RATE_ALWAYS)
                        pedido = fps
                    }
                }
                delay(15_000)
            }
        } finally {
            // Al salir del reproductor, la tele regresa a su velocidad de siempre.
            if (pedido > 0f) runCatching {
                sv.holder.surface.takeIf { it.isValid }?.setFrameRate(0f, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT, Surface.CHANGE_FRAME_RATE_ALWAYS)
            }
        }
    }

    private fun cuadros(player: FitoPlayer): Long? {
        val c = player.exo.videoDecoderCounters?.also { it.ensureUpdated() } ?: return null
        return (c.renderedOutputBufferCount + c.droppedBufferCount + c.skippedOutputBufferCount).toLong()
    }

    private val ESTANDAR = floatArrayOf(23.976f, 24f, 25f, 29.97f, 30f, 50f, 59.94f, 60f)

    /** La velocidad estándar más cercana a la medida (si está a menos de 1.5 cuadros); null si ninguna. */
    internal fun estandar(medida: Float): Float? = ESTANDAR.minByOrNull { kotlin.math.abs(it - medida) }?.takeIf { kotlin.math.abs(it - medida) < 1.5f }

    /** ¿La tele ya va a un múltiplo de esa velocidad (casi exacto)? 60 con 59.94 o 30 sí; 60 con 50, 25 o 24 no. */
    internal fun compatible(tele: Float, fps: Float): Boolean {
        if (tele <= 0f || fps <= 0f) return true
        val veces = kotlin.math.round(tele / fps)
        return veces >= 1f && kotlin.math.abs(tele - veces * fps) < 0.6f
    }
}
