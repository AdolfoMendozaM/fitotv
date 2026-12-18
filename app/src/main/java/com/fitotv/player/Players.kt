package com.fitotv.player

import android.content.Context
import android.graphics.Color
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import android.os.Handler
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.fitotv.data.Channel
import com.fitotv.data.Http
import com.fitotv.ui.components.ChannelLogo
import com.fitotv.ui.theme.Fc
import com.fitotv.ui.theme.T
import kotlinx.coroutines.delay

/**
 * Un reproductor listo para listas IPTV: HLS, MPEG-TS y archivos de video.
 *
 * Calidad: arranca suponiendo buena conexión (10 Mbps) para empezar en HD en vez de la calidad más baja,
 * y recuerda la velocidad medida entre canales. El búfer no cambia, así que no agrega retraso.
 * La vista previa se limita a 720p porque se ve chica y así no le quita internet al canal grande.
 */
@OptIn(UnstableApi::class)
class FitoPlayer(context: Context, muted: Boolean, preview: Boolean = false, small: Boolean = false) {

    companion object {
        @Volatile
        private var meter: DefaultBandwidthMeter? = null

        /**
         * Muchas cuentas permiten una sola pantalla: si la vista previa sigue conectada cuando
         * abres el canal en grande, el proveedor rechaza la segunda conexión. Por eso al abrir un
         * canal en grande se cortan las vistas previas y no vuelven a conectarse mientras se ve.
         */
        private val previews = java.util.Collections.newSetFromMap(java.util.WeakHashMap<FitoPlayer, Boolean>())
        private var mains = 0

        /** Uno para toda la app: lo que aprende de tu internet sirve para el siguiente canal. */
        fun bandwidthMeter(context: Context): DefaultBandwidthMeter = meter ?: synchronized(this) {
            meter ?: DefaultBandwidthMeter.Builder(context.applicationContext)
                .setInitialBitrateEstimate(10_000_000L)
                .build()
                .also { meter = it }
        }
    }

    private val okNormal = OkHttpDataSource.Factory(Http.video).setUserAgent(Http.USER_AGENT)
    // La señal en vivo: si se queda callada 10 s sin cortar, se reconecta (antes se esperaban 20).
    private val okVivo = OkHttpDataSource.Factory(Http.videoVivo).setUserAgent(Http.USER_AGENT)

    /** La dirección del canal en vivo por .ts que se está abriendo (la que se reconecta sin repetir). */
    @Volatile
    private var urlVivo: String? = null

    // Si el proveedor corta un canal en vivo, se vuelve a pedir por dentro y se sigue sin repetir (VivoSinCortes).
    private val dataSource = androidx.media3.datasource.DataSource.Factory {
        VivoSinCortes(okNormal.createDataSource(), okVivo.createDataSource(), { it.toString() == urlVivo }, { reservaMs }) { datos.anotarCorte(it) }
    }

    /** Cuánto video lleva guardado (ms), para saber cuánto se puede esperar a que el proveedor deje volver a entrar. */
    @Volatile
    private var reservaMs = 0L

    val exo: ExoPlayer
    private val selector: DefaultTrackSelector

    // Si el decodificador de sonido de la tele falla con un canal, se usa el de FitoTV (FFmpeg) y,
    // si tampoco se puede, el canal sigue con imagen y sin sonido en vez de dejar la pantalla en negro.
    @Volatile
    private var softAudio = false
    private var noAudio = false
    private var playing = ""

    // Si la imagen se congela con el sonido corriendo, se cambia al decodificador de video de FitoTV
    // (el de software que trae Android) en lugar del de la tele (1.0.48, Fire Stick con fuentes autenticadas).
    @Volatile
    private var softVideo = false

    /** Lo que se sabe del video y el sonido de lo que se está viendo (para el recuadro de datos). */
    private val datos = DatosVideo { saltoDeReloj() }

    // Reconexiones por salto de reloj (para no quedarse en un ciclo si la señal brinca a cada rato).
    private var ultimoSalto = 0L

    private val sourcesAud: DefaultMediaSourceFactory

    // Cómo se abre el video de cada proveedor en esta tele (se recuerda por servidor): 0 normal,
    // 1 cuadros por AUD, 2 con el decodificador de FitoTV. Lo aprende la vigilancia de imagen congelada.
    private val recuerdo = context.getSharedPreferences("video", Context.MODE_PRIVATE)
    @Volatile
    private var audMode = false
    private var servidor = ""
    private var actual: Channel? = null
    private var inicioActual = 0L

    // Si el canal no se pudo leer como venía (.ts que en realidad es HLS o al revés), un intento con el otro.
    private var formatoProbado = false
    private var mimeForzado: String? = null
    // Si el proveedor contesta vacío por una dirección (…/123.m3u8), un intento por la otra del mismo canal (…/123.ts).
    private var otraDireccion = false

    /** La dirección de lo que se está abriendo (como se guardó: en la fuente de la cuenta, sin contraseña). */
    @Volatile
    var playingUrl = ""
        private set

    init {
        val extractors = DefaultExtractorsFactory()
            .setTsExtractorFlags(
                DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                    DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
            )
            .setConstantBitrateSeekingEnabled(true)
        // Cada señal .ts decide al empezar si se corta por sus separadores de cuadro (AUD) o si se detectan (ver TsElegido).
        val sinDetectar = DefaultExtractorsFactory()
            .setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES)
            .setConstantBitrateSeekingEnabled(true)
        fun elegidos(lista: Array<androidx.media3.extractor.Extractor>) = lista.map { e ->
            if (e is androidx.media3.extractor.ts.TsExtractor) {
                TsElegido(
                    detectando = { e },
                    porAud = { sinDetectar.createExtractors().first { it is androidx.media3.extractor.ts.TsExtractor } },
                    alElegir = { aud -> datos.cortes = if (aud) "cuadros por AUD" else "cuadros detectados" },
                )
            } else e
        }.toTypedArray()
        val porSenal = object : androidx.media3.extractor.ExtractorsFactory {
            override fun createExtractors() = elegidos(extractors.createExtractors())
            override fun createExtractors(uri: android.net.Uri, responseHeaders: Map<String, List<String>>) =
                elegidos(extractors.createExtractors(uri, responseHeaders))
        }
        // Si el proveedor dice que la cuenta ya no tiene lugar, no se insiste por dentro: un solo intento.
        val sources = DefaultMediaSourceFactory(dataSource, porSenal)
            .setLoadErrorHandlingPolicy(LimitPolicy { playingUrl })
        // Cuadros cortados solo por los separadores (AUD) que trae la señal: con FLAG_DETECT_ACCESS_UNITS y
        // una señal que trae AUD, Media3 manda al decodificador pedazos sin imagen (solo encabezados) y el
        // decodificador del Fire Stick (MediaTek) se atora a los pocos cuadros (1.0.49).
        sourcesAud = DefaultMediaSourceFactory(
            dataSource,
            DefaultExtractorsFactory()
                .setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES)
                .setConstantBitrateSeekingEnabled(true),
        ).setLoadErrorHandlingPolicy(LimitPolicy { playingUrl })
        // Arranca pronto (medio segundo la vista previa, un segundo en grande), pero si la señal se traba,
        // junta 4 segundos antes de seguir: así no se queda parando y arrancando a cada rato. La vista
        // previa guarda lo mismo que en grande, porque al pasar a pantalla completa sigue con este mismo
        // reproductor (antes se quedaba con el colchón chiquito de la vista previa y se cortaba).
        // Recibe la señal parejo (14 dic 2026): antes, al juntar 50 s dejaba de leer hasta bajar a 12 s (hasta 38 s sin
        // leer) y lo último que tenía quedaba lejos de lo que manda el proveedor al volver a pedir el canal.
        val load = DefaultLoadControl.Builder()
            .setBufferDurationsMs(30_000, 50_000, if (preview) 500 else 1_000, 4_000)
            .build()
        // Sube a mejor calidad tras 5 s estables (por defecto son 10) y usa 75 % del ancho medido.
        val adaptive = AdaptiveTrackSelection.Factory(
            5_000,
            AdaptiveTrackSelection.DEFAULT_MAX_DURATION_FOR_QUALITY_DECREASE_MS,
            AdaptiveTrackSelection.DEFAULT_MIN_DURATION_TO_RETAIN_AFTER_DISCARD_MS,
            0.75f,
        )
        selector = DefaultTrackSelector(context, adaptive)
        // Las vistas previas no necesitan más que 720p; los cuadros chicos, 480p.
        if (preview) selector.setParameters(selector.buildUponParameters().setMaxVideoSize(if (small) 854 else 1280, if (small) 480 else 720))
        exo = ExoPlayer.Builder(context, FitoRenderers(context, { softAudio }, { softVideo }))
            .setMediaSourceFactory(sources)
            .setLoadControl(load)
            .setTrackSelector(selector)
            .setBandwidthMeter(bandwidthMeter(context))
            .build()
        if (muted) exo.volume = 0f
        exo.addAnalyticsListener(AudioLog { playing })
        exo.addAnalyticsListener(datos)
        if (preview) previews.add(this) else mains += 1
        SegundoPlano.register(this)
        // (lo guardado se lee aquí, en el hilo del reproductor, cada medio segundo)
        val vigia = android.os.Handler(exo.applicationLooper)
        vigia.post(object : Runnable {
            override fun run() {
                if (released) return
                reservaMs = exo.totalBufferedDuration
                vigia.postDelayed(this, 500)
            }
        })
    }

    /** Película o episodio (al volver de segundo plano queda en pausa donde iba; un canal se vuelve a abrir). */
    var vod = false
        private set

    var released = false
        private set

    var isPreview = preview
        private set

    /** La vista previa ya pasó a pantalla completa: la vista previa ya no la toca. */
    @Volatile
    var promoted = false
        private set

    /**
     * La vista previa pasa a ser la de pantalla completa: el mismo video sigue, sin volver a conectar
     * (así no se repite ni se corta al abrir el canal). Se quita el límite de calidad y se prende el sonido.
     */
    fun promote() {
        if (!isPreview) return
        isPreview = false
        promoted = true
        previews.remove(this)
        mains += 1
        previews.toList().forEach { it.exo.stop() }
        selector.setParameters(selector.buildUponParameters().clearVideoSizeConstraints())
        exo.volume = 1f
    }

    /** Cuántos cuadros de video se han mostrado (si no sube mientras suena, la imagen está congelada). */
    fun cuadrosMostrados(): Int {
        val c = exo.videoDecoderCounters ?: return 0
        c.ensureUpdated()
        return c.renderedOutputBufferCount
    }

    /** Si lo que se ve trae video (las estaciones de radio no). */
    fun traeVideo(): Boolean = exo.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)

    /** Cómo se está abriendo el video ahora (para el recuadro). */
    val modoVideo: String
        get() = when {
            softVideo -> "decodificador de SAGA+"
            audMode -> "decodificador de la tele, cuadros por AUD"
            else -> "decodificador de la tele"
        }

    /**
     * Imagen congelada: el siguiente arreglo y se vuelve a abrir lo mismo. Primero los cuadros cortados
     * por AUD (sigue el decodificador de la tele, que gasta menos); si no basta, el decodificador de
     * FitoTV. Devuelve qué se probó, o null si ya no queda nada. La pausa entre cortar y volver a
     * conectar es la misma que al cambiar de canal (hay proveedores que rechazan si es al instante).
     */
    suspend fun siguientePaso(): String? {
        val ch = actual ?: return null
        val paso = when {
            !audMode && !softVideo -> { audMode = true; "cuadros por AUD" }
            // El decodificador de FitoTV con el video partido como siempre (así se vio en el Fire Stick de Fito).
            !softVideo -> { audMode = false; softVideo = true; "decodificador de SAGA+" }
            else -> return null
        }
        Log.w(DatosVideo.TAG, "canal=$playing: imagen congelada con ${datos.videoDecoder}; ahora con $paso")
        exo.stop()
        kotlinx.coroutines.delay(400)
        if (released || actual !== ch) return paso
        ponerMedia(ch, if (vod) exo.currentPosition else 0L)
        exo.prepare()
        return paso
    }

    /** Vuelve a abrir lo mismo, con el mismo decodificador y la misma forma de partir el video. */
    suspend fun reabrir() {
        val ch = actual ?: return
        Log.i(DatosVideo.TAG, "canal=$playing: se vuelve a conectar ($modoVideo)")
        exo.stop()
        kotlinx.coroutines.delay(400)
        if (released || actual !== ch) return
        ponerMedia(ch, if (vod) exo.currentPosition else 0L)
        exo.prepare()
    }

    private fun saltoDeReloj() {
        val ch = actual ?: return
        if (vod || released) return
        val ahora = System.currentTimeMillis()
        if (ahora - ultimoSalto < 15_000) return
        ultimoSalto = ahora
        // Muchas señales brincan el reloj del sonido un poquito cada rato y el video sigue bien. Solo se
        // reconecta si la imagen de verdad se quedó parada (antes se reconectaba siempre: el canal se
        // cortaba y «regresaba un poco» cada ~30 s).
        val antes = cuadrosMostrados()
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            if (released || actual !== ch) return@postDelayed
            val avanzo = cuadrosMostrados() - antes
            if (avanzo > 8 || !exo.isPlaying) {
                Log.i(DatosVideo.TAG, "canal=$playing: la señal reinició su reloj pero la imagen siguió ($avanzo cuadros): no se reconecta")
                return@postDelayed
            }
            Log.w(DatosVideo.TAG, "canal=$playing: la señal reinició su reloj y la imagen se quedó parada; se vuelve a conectar")
            exo.stop()
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                if (released || actual !== ch) return@postDelayed
                ponerMedia(ch, 0L)
                exo.prepare()
            }, 400)
        }, 2_500)
    }

    /** La imagen ya se mueve con lo que se probó: en esta tele, ese proveedor se abre así desde el inicio. */
    fun recordarModo() {
        if (servidor.isEmpty()) return
        val modo = if (softVideo) 2 else if (audMode) 1 else 0
        recuerdo.edit().putInt("modo2:$servidor", modo).apply()
        Log.i(DatosVideo.TAG, "canal=$playing: se recuerda abrir ese proveedor con $modoVideo")
    }

    /**
     * El canal no se pudo leer como venía: si se pidió como .ts y no lo era, una vez como HLS; si se pidió
     * como HLS y no lo era, una vez como .ts. Devuelve true cuando ya se está reintentando.
     */
    fun recoverFormato(e: PlaybackException): Boolean {
        val ch = actual ?: return false
        val leer = e.errorCode in listOf(
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED, PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED, PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
        )
        // Primero la otra dirección del mismo canal (en Xtream, .ts ↔ .m3u8): hay proveedores que por una
        // contestan «OK» vacío y por la otra sí mandan el video (AXN, 1.0.68). Misma cuenta, mismo canal.
        if (leer && !otraDireccion && otraExtension(com.fitotv.data.FuenteCuenta.mostrar(ch.url)) != null) {
            otraDireccion = true
            mimeForzado = null
            Log.w(DatosVideo.TAG, "canal=$playing: no se pudo leer (${e.errorCodeName}); otra vez por su otra dirección")
            ponerMedia(ch, inicioActual)
            exo.prepare()
            return true
        }
        if (formatoProbado) return false
        val mime = when (e.errorCode) {
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED -> MimeTypes.APPLICATION_M3U8
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED -> MimeTypes.VIDEO_MP2T
            else -> return false
        }
        formatoProbado = true
        mimeForzado = mime
        Log.w(DatosVideo.TAG, "canal=$playing: no se pudo leer como venía (${e.errorCodeName}); otra vez como $mime")
        ponerMedia(ch, inicioActual)
        exo.prepare()
        return true
    }

    /**
     * Si falló el decodificador de video de la tele (no arranca, o dice que no sabe con el formato),
     * se vuelve a abrir una vez con el de FitoTV. Devuelve true cuando ya se está reintentando.
     */
    fun recoverVideo(e: PlaybackException): Boolean {
        val ex = e as? ExoPlaybackException ?: return false
        if (ex.type != ExoPlaybackException.TYPE_RENDERER || softVideo) return false
        val mime = ex.rendererFormat?.sampleMimeType ?: return false
        if (!MimeTypes.isVideo(mime)) return false
        softVideo = true
        Log.w(DatosVideo.TAG, "canal=$playing: falló el decodificador de video de la tele ($mime, ${e.errorCodeName}); otra vez con el de FitoTV")
        // Por si una vista previa todavía tiene ocupado el decodificador de la tele.
        previews.toList().forEach { it.exo.stop() }
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ if (!released) exo.prepare() }, 600)
        return true
    }

    /**
     * Tras un canal que no se pudo leer: qué contesta el servidor (código, tipo y cómo empieza lo que
     * manda), sin direcciones ni contraseñas. Pide solo unos bytes y cierra.
     */
    suspend fun sondear(): String = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val ch = actual ?: return@withContext ""
        runCatching {
            val req = okhttp3.Request.Builder().url(com.fitotv.data.FuenteCuenta.mostrar(ch.url))
                .header("User-Agent", ch.userAgent.ifBlank { Http.USER_AGENT })
                .apply { if (ch.referrer.isNotBlank()) header("Referer", ch.referrer) }
                .build()
            val cliente = Http.client.newBuilder().callTimeout(8, java.util.concurrent.TimeUnit.SECONDS).build()
            cliente.newCall(req).execute().use { r ->
                val tipo = r.header("Content-Type")?.substringBefore(';')?.trim()?.take(40) ?: "sin tipo"
                val src = r.body?.source()
                src?.request(32)
                val b = src?.buffer?.let { it.readByteArray(minOf(32L, it.size)) } ?: ByteArray(0)
                val inicio = when {
                    b.isEmpty() -> "vacío"
                    b[0] == 0x47.toByte() -> "empieza como .ts"
                    b.take(20).all { it in 9..13 || it in 32..126 } ->
                        "empieza con «" + String(b, Charsets.US_ASCII).take(20)
                            .replace(Regex("[a-zA-Z][a-zA-Z0-9+.-]*://\\S*"), "[dirección]")
                            .replace(Regex("\\s+"), " ") + "»"
                    else -> "empieza con " + b.take(6).joinToString(" ") { "%02x".format(it) }
                }
                val otro = if (r.request.url.host != req.url.host) " · lo mandó a otro servidor" else ""
                "servidor: HTTP ${r.code} · $tipo · $inicio$otro"
            }
        }.getOrElse { "servidor: no contestó (${it.message.orEmpty().replace(Regex("[a-zA-Z][a-zA-Z0-9+.-]*://\\S*"), "[dirección]").take(40)})" }
    }

    /** Una línea con qué falló (código, formato, decodificador), sin direcciones ni contraseñas. */
    fun datosDelError(e: PlaybackException): String {
        val partes = mutableListOf(e.errorCodeName.removePrefix("ERROR_CODE_"))
        var causa: Throwable? = e.cause
        while (causa != null) {
            when (causa) {
                is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException -> partes += "HTTP ${causa.responseCode}"
                is androidx.media3.datasource.HttpDataSource.InvalidContentTypeException -> partes += "contenido ${causa.contentType}"
                is androidx.media3.exoplayer.mediacodec.MediaCodecRenderer.DecoderInitializationException ->
                    partes += "decodificador ${causa.codecInfo?.name ?: "ninguno"}"
                is androidx.media3.exoplayer.mediacodec.MediaCodecDecoderException -> partes += "decodificador ${causa.codecInfo?.name ?: "?"}"
                else -> causa.message?.let { m ->
                    partes += m.replace(Regex("[a-zA-Z][a-zA-Z0-9+.-]*://\\S+"), "[dirección]").take(70)
                }
            }
            causa = causa.cause?.takeIf { it !== causa }
            if (partes.size > 6) break
        }
        (e as? ExoPlaybackException)?.rendererFormat?.let { f ->
            partes += listOfNotNull(f.sampleMimeType, f.codecs, if (f.width > 0) "${f.width}×${f.height}" else null).joinToString(" ")
        }
        partes += "SAGA+ ${com.fitotv.BuildConfig.VERSION_NAME} · ${android.os.Build.MODEL} · $modoVideo"
        return partes.joinToString(" · ")
    }

    /** El texto del recuadro de datos: sin direcciones ni contraseñas, solo cómo viene el video. */
    /** La parte de la red en «Datos del video»: qué tan rápido llega, cuánto pide la señal, el colchón y las paradas. */
    private fun red(): String {
        fun mb(b: Long) = "%.1f".format(java.util.Locale.US, b / 1_000_000.0)
        val pide = exo.videoFormat?.bitrate?.takeIf { it > 0 }?.let { " · la señal pide ${mb(it.toLong())} Mb/s" } ?: ""
        val llega = if (datos.velocidad > 0) "llega a ${mb(datos.velocidad)} Mb/s" else "velocidad sin medir"
        val colchon = "%.1f".format(java.util.Locale.US, exo.totalBufferedDuration / 1000.0)
        return "Red: $llega$pide · colchón $colchon s · se paró a cargar ${datos.trabadas} veces (${datos.msTrabado / 1000} s) · reconexiones ${datos.reconexiones}"
    }

    fun datosDelVideo(): String {
        val c = exo.videoDecoderCounters?.also { it.ensureUpdated() }
        val cuadros = if (c == null) "sin contador" else
            "recibidos ${c.queuedInputBufferCount} · mostrados ${c.renderedOutputBufferCount} · tirados ${c.droppedBufferCount} · saltados ${c.skippedOutputBufferCount} · arranques ${c.decoderInitCount}"
        return listOf(
            "SAGA+ ${com.fitotv.BuildConfig.VERSION_NAME} · ${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})",
            "Video: ${datos.video}${datos.cortes.takeIf { it.isNotEmpty() }?.let { " · $it" }.orEmpty()}",
            "Decodificador de video: ${datos.videoDecoder} ($modoVideo)",
            "Cuadros: $cuadros",
            "Sonido: ${datos.audio} · ${datos.audioDecoder}",
            red(),
            datos.textoCortes(),
            datos.error?.let { "Último aviso: $it" },
        ).filterNotNull().joinToString("\n")
    }

    /**
     * Si el error vino del sonido, lo arregla y vuelve a intentar sin avisar a la pantalla.
     * Devuelve true cuando ya se está reintentando.
     */
    fun recoverAudio(e: PlaybackException): Boolean {
        val ex = e as? ExoPlaybackException ?: return false
        if (ex.type != ExoPlaybackException.TYPE_RENDERER) return false
        val mime = ex.rendererFormat?.sampleMimeType
        val audio = (mime != null && MimeTypes.isAudio(mime)) ||
            e.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED ||
            e.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED
        if (!audio) return false
        when {
            !softAudio && mime != null && ffmpegHandles(mime) -> {
                softAudio = true
                Log.w(AudioLog.TAG, "canal=$playing: falló el sonido de la tele con $mime; ahora con FFmpeg")
            }
            !noAudio -> {
                noAudio = true
                selector.setParameters(selector.buildUponParameters().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true))
                Log.w(AudioLog.TAG, "canal=$playing: no se pudo reproducir el sonido ($mime); sigue sin sonido")
            }
            else -> return false
        }
        exo.prepare()
        return true
    }

    fun play(channel: Channel, startMs: Long = 0) {
        if (isPreview && mains > 0) return
        if (!isPreview) previews.toList().forEach { it.exo.stop() }
        playing = channel.name
        playingUrl = channel.url
        actual = channel
        inicioActual = startMs.coerceAtLeast(0)
        formatoProbado = false
        mimeForzado = null
        otraDireccion = false
        servidor = runCatching { android.net.Uri.parse(channel.url).host.orEmpty() }.getOrDefault("")
        val modo = if (servidor.isEmpty()) 0 else recuerdo.getInt("modo2:$servidor", 0)
        when (modo) {
            1 -> audMode = true
            2 -> softVideo = true
        }
        if (modo > 0) Log.i(DatosVideo.TAG, "canal=${channel.name}: se abre con $modoVideo (aprendido en esta tele)")
        vod = channel.kind != com.fitotv.data.ContentKind.LIVE
        if (noAudio) {
            noAudio = false
            selector.setParameters(selector.buildUponParameters().setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false))
        }
        val headers = HashMap<String, String>()
        if (channel.referrer.isNotBlank()) headers["Referer"] = channel.referrer
        for (f in listOf(okNormal, okVivo)) {
            f.setDefaultRequestProperties(headers)
            f.setUserAgent(channel.userAgent.ifBlank { Http.USER_AGENT })
        }
        exo.stop()
        ponerMedia(channel, startMs.coerceAtLeast(0))
        exo.playWhenReady = true
        // Con FitoTV en segundo plano no se conecta: se abre al volver.
        if (SegundoPlano.hold(this)) return
        exo.prepare()
    }

    fun stop() {
        exo.stop()
        exo.clearMediaItems()
    }

    fun release() {
        if (released) return
        released = true
        if (isPreview) previews.remove(this) else mains = (mains - 1).coerceAtLeast(0)
        SegundoPlano.unregister(this)
        exo.release()
    }

    private fun ponerMedia(ch: Channel, startMs: Long) {
        val it = item(ch)
        if (audMode) exo.setMediaSource(sourcesAud.createMediaSource(it), startMs) else exo.setMediaItem(it, startMs)
    }

    private fun item(ch: Channel): MediaItem {
        // La fuente de la cuenta guarda sus direcciones sin la contraseña: se pone aquí, al abrir.
        val original = com.fitotv.data.FuenteCuenta.mostrar(ch.url)
        val url = if (otraDireccion) otraExtension(original) ?: original else original
        val b = MediaItem.Builder().setUri(url)
        val path = url.substringBefore('?').lowercase()
        val mime = when {
            mimeForzado != null -> mimeForzado
            path.endsWith(".m3u8") || path.endsWith(".m3u") || path.contains("/hls/") -> MimeTypes.APPLICATION_M3U8
            path.endsWith(".ts") -> MimeTypes.VIDEO_MP2T
            // Canales de Xtream sin extensión (".../usuario/clave/12345"): son MPEG-TS. Decirlo ahorra
            // que el reproductor tenga que adivinar el formato antes de empezar.
            ch.kind == com.fitotv.data.ContentKind.LIVE && path.substringAfterLast('/').let { it.isNotEmpty() && it.all { c -> c.isDigit() } } ->
                MimeTypes.VIDEO_MP2T
            else -> null
        }
        if (mime != null) b.setMimeType(mime)
        // Solo la señal en vivo continua (no HLS, no películas) se reconecta por dentro sin repetir.
        urlVivo = if (ch.kind == com.fitotv.data.ContentKind.LIVE && mime != MimeTypes.APPLICATION_M3U8) url else null
        return b.build()
    }
}

/**
 * La otra dirección de un canal de Xtream: «…/live/usuario/clave/123.m3u8» ↔ «…/123.ts». Solo para
 * direcciones de canal en vivo que terminan en un número con .ts o .m3u8; si no, null.
 */
internal fun otraExtension(url: String): String? {
    val base = url.substringBefore('?')
    val resto = url.substring(base.length)
    val m = Regex("""(/live/.+/\d+)\.(ts|m3u8)$""", RegexOption.IGNORE_CASE).find(base) ?: return null
    val otra = if (m.groupValues[2].equals("ts", ignoreCase = true)) "m3u8" else "ts"
    return base.substring(0, m.range.first) + m.groupValues[1] + "." + otra + resto
}

@OptIn(UnstableApi::class)
private fun ffmpegHandles(mime: String): Boolean = runCatching { FfmpegLibrary.supportsFormat(mime) }.getOrDefault(false)

/**
 * Decodificadores de sonido: primero los de la tele (así el Dolby sigue llegando a la barra de sonido)
 * y, para lo que la tele no sabe tocar, el de FitoTV con FFmpeg. Muchos canales de México traen el
 * sonido en Dolby (AC-3/E-AC-3), MP2 o DTS; sin esto se ven pero no suenan en varias teles.
 * Con [soft] en true, todo lo que FFmpeg sabe tocar lo toca FFmpeg (para teles cuyo decodificador falla).
 */
@OptIn(UnstableApi::class)
private class FitoRenderers(
    context: Context,
    private val soft: () -> Boolean,
    private val softVideo: () -> Boolean,
) : DefaultRenderersFactory(context) {
    init {
        setExtensionRendererMode(EXTENSION_RENDERER_MODE_ON)
        setEnableDecoderFallback(true)
        // Con [softVideo], primero el decodificador de video de software que trae Android (el de la tele
        // queda de respaldo). El sonido no cambia.
        setMediaCodecSelector { mime, secure, tunneling ->
            val todos = MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)
            if (softVideo() && MimeTypes.isVideo(mime)) todos.sortedBy { if (it.softwareOnly) 0 else 1 } else todos
        }
    }

    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>,
    ) {
        val adapters = codecAdapterFactory
        val forceSoft = soft
        out.add(object : MediaCodecAudioRenderer(
            context, adapters, mediaCodecSelector, enableDecoderFallback, eventHandler, eventListener, audioSink,
        ) {
            override fun supportsFormat(mediaCodecSelector: MediaCodecSelector, format: Format): Int {
                val mime = format.sampleMimeType
                if (forceSoft() && mime != null && ffmpegHandles(mime)) {
                    return RendererCapabilities.create(C.FORMAT_UNSUPPORTED_SUBTYPE)
                }
                return super.supportsFormat(mediaCodecSelector, format)
            }
        })
        out.add(FfmpegAudioRenderer(eventHandler, eventListener, audioSink))
    }

    /**
     * Fire TV: el Dolby no se manda tal cual a la tele, FitoTV lo convierte a sonido normal (1.0.47).
     * Con el Dolby directo, el Fire Stick mide mal el tiempo del sonido: el video se ve un instante y se
     * congela mientras el sonido sigue (fuentes que mandan Dolby; en Google TV no pasa). En las versiones
     * de prueba (debug) también, para que el recorrido del emulador pase por aquí.
     */
    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink? {
        val sink = super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams) ?: return null
        if (!esFireTv(context) && !com.fitotv.BuildConfig.DEBUG) return sink
        Log.i(AudioLog.TAG, "el Dolby se convierte a sonido normal (sin mandarlo tal cual a la tele)")
        return SoloPcm(sink)
    }
}

private fun esFireTv(context: Context): Boolean =
    context.packageManager.hasSystemFeature("amazon.hardware.fire_tv") ||
        (android.os.Build.MANUFACTURER.equals("Amazon", ignoreCase = true) && android.os.Build.MODEL.startsWith("AFT"))

/** Solo acepta sonido ya convertido (PCM): el Dolby, DTS, etc. se decodifican en la tele (o con FFmpeg). */
@OptIn(UnstableApi::class)
private class SoloPcm(sink: AudioSink) : androidx.media3.exoplayer.audio.ForwardingAudioSink(sink) {
    override fun supportsFormat(format: Format): Boolean = getFormatSupport(format) != AudioSink.SINK_FORMAT_UNSUPPORTED

    override fun getFormatSupport(format: Format): Int =
        if (format.sampleMimeType != MimeTypes.AUDIO_RAW) AudioSink.SINK_FORMAT_UNSUPPORTED else super.getFormatSupport(format)
}

/** Cómo viene el video y el sonido, y quién los decodifica (para el recuadro de datos y el registro). */
@OptIn(UnstableApi::class)
private class DatosVideo(private val alSaltoDeReloj: () -> Unit = {}) : AnalyticsListener {
    companion object {
        const val TAG = "FitoVideo"
    }

    @Volatile var video = "—"
    @Volatile var videoDecoder = "—"
    @Volatile var audio = "—"
    @Volatile var audioDecoder = "—"
    @Volatile var error: String? = null

    // Para «Datos del video»: cuántas veces se paró a cargar este canal y cuánto tiempo, qué tan rápido llega
    // la señal y cuántas veces se cayó la conexión (para saber si el «cargando» viene del proveedor o de la tele).
    @Volatile var trabadas = 0
    @Volatile var msTrabado = 0L
    @Volatile var velocidad = 0L
    @Volatile var reconexiones = 0

    // Los cortes del proveedor en este canal (VivoSinCortes): cuántos, cuántos se empataron sin que se note y el último.
    @Volatile var cortesProveedor = 0
    @Volatile var empalmes = 0
    @Volatile var repetidos = 0
    @Volatile private var ultimoCorte: CorteVivo? = null
    private var uriCanal = ""

    fun anotarCorte(c: CorteVivo) {
        cortesProveedor++
        if (c.empatado) empalmes++
        if (c.repetido) repetidos++
        ultimoCorte = c
    }

    fun textoCortes(): String {
        if (cortesProveedor == 0) return "Cortes del proveedor: ninguno"
        val sin = cortesProveedor - empalmes - repetidos
        val partes = mutableListOf("Cortes del proveedor: $cortesProveedor", "$empalmes sin que se note")
        if (repetidos > 0) partes += "$repetidos siguió con la señal atrasada"
        if (sin > 0) partes += "$sin volvió a abrir el canal"
        val ultimo = ultimoCorte?.let { c ->
            val hora = java.text.SimpleDateFormat("HH:mm", java.util.Locale.US).format(java.util.Date(c.cuando))
            val espera = if (c.intentos > 1) "el proveedor tardó ${(c.esperaMs + 500) / 1000} s en dejar entrar · " else ""
            "\nÚltimo corte ($hora): $espera${c.como}"
        }.orEmpty()
        return partes.joinToString(" · ") + ultimo
    }

    /** Cómo se cortan los cuadros de la señal .ts («cuadros por AUD» o «cuadros detectados»). */
    @Volatile var cortes = ""
    private var yaSeVio = false
    private var trabadoDesde = 0L

    override fun onMediaItemTransition(eventTime: AnalyticsListener.EventTime, mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
        yaSeVio = false; trabadoDesde = 0L
        // Lo de la red se cuenta por canal: si es el mismo canal que se volvió a abrir, se sigue sumando.
        val uri = mediaItem?.localConfiguration?.uri?.toString().orEmpty()
        if (uri != uriCanal) {
            uriCanal = uri
            trabadas = 0; msTrabado = 0L; reconexiones = 0; cortesProveedor = 0; empalmes = 0; repetidos = 0; ultimoCorte = null
        }
    }

    override fun onPlaybackStateChanged(eventTime: AnalyticsListener.EventTime, state: Int) {
        val ahora = android.os.SystemClock.elapsedRealtime()
        if (state == androidx.media3.common.Player.STATE_BUFFERING && yaSeVio && trabadoDesde == 0L) {
            trabadas++
            trabadoDesde = ahora
            Log.i(TAG, "se paró a cargar ($trabadas) · llega a ${velocidad / 1000} kb/s")
        }
        if (state == androidx.media3.common.Player.STATE_READY) {
            if (trabadoDesde > 0L) {
                msTrabado += ahora - trabadoDesde
                Log.i(TAG, "siguió tras ${(ahora - trabadoDesde) / 100 / 10.0} s cargando")
                trabadoDesde = 0L
            }
            yaSeVio = true
        }
    }

    override fun onBandwidthEstimate(eventTime: AnalyticsListener.EventTime, totalLoadTimeMs: Int, totalBytesLoaded: Long, bitrateEstimate: Long) {
        velocidad = bitrateEstimate
    }

    override fun onLoadError(
        eventTime: AnalyticsListener.EventTime,
        loadEventInfo: androidx.media3.exoplayer.source.LoadEventInfo,
        mediaLoadData: androidx.media3.exoplayer.source.MediaLoadData,
        error: java.io.IOException,
        wasCanceled: Boolean,
    ) {
        reconexiones++
        Log.i(TAG, "la conexión de la señal falló (${error.javaClass.simpleName}); se vuelve a pedir ($reconexiones)")
    }

    override fun onVideoInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
        val fps = if (format.frameRate > 0) " · ${"%.2f".format(java.util.Locale.US, format.frameRate)} cps" else ""
        video = "${format.sampleMimeType} ${format.codecs ?: ""} · ${format.width}×${format.height}$fps".replace("  ", " ")
        Log.i(TAG, "video $video")
    }

    override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
        videoDecoder = decoderName
        Log.i(TAG, "decodificador de video $decoderName")
    }

    override fun onAudioInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
        audio = "${format.sampleMimeType} · ${format.channelCount} canales"
    }

    override fun onAudioDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
        audioDecoder = decoderName
    }

    override fun onVideoCodecError(eventTime: AnalyticsListener.EventTime, videoCodecError: Exception) {
        error = "error del decodificador de video: ${videoCodecError.javaClass.simpleName} ${videoCodecError.message.orEmpty().take(80)}"
        Log.w(TAG, error!!)
    }

    override fun onAudioSinkError(eventTime: AnalyticsListener.EventTime, audioSinkError: Exception) {
        // La señal reinició su reloj (el sonido brincó): el sonido se acomoda solo, pero el video queda
        // «atrasado» y se tiran todos sus cuadros. Eso se arregla volviendo a conectar.
        if (audioSinkError is androidx.media3.exoplayer.audio.AudioSink.UnexpectedDiscontinuityException) {
            error = "la señal reinició su reloj"
            Log.w(TAG, "la señal reinició su reloj: ${audioSinkError.message.orEmpty().take(80)}")
            alSaltoDeReloj()
            return
        }
        error = "error del sonido: ${audioSinkError.message.orEmpty().take(80)}"
        Log.w(TAG, error!!)
    }

    override fun onAudioUnderrun(eventTime: AnalyticsListener.EventTime, bufferSize: Int, bufferSizeMs: Long, elapsedSinceLastFeedMs: Long) {
        error = "el sonido se quedó sin datos"
    }
}

/** Deja en el registro de la tele qué sonido trae cada canal y quién lo toca (para revisar "no suena"). */
@OptIn(UnstableApi::class)
private class AudioLog(private val channel: () -> String) : AnalyticsListener {
    companion object {
        const val TAG = "FitoAudio"
    }

    override fun onAudioInputFormatChanged(
        eventTime: AnalyticsListener.EventTime,
        format: Format,
        decoderReuseEvaluation: DecoderReuseEvaluation?,
    ) {
        Log.i(TAG, "canal=${channel()}: sonido ${format.sampleMimeType} ${format.channelCount} canales ${format.sampleRate} Hz")
    }

    override fun onAudioDecoderInitialized(
        eventTime: AnalyticsListener.EventTime,
        decoderName: String,
        initializedTimestampMs: Long,
        initializationDurationMs: Long,
    ) {
        Log.i(TAG, "canal=${channel()}: decodificador $decoderName")
    }

    override fun onAudioPositionAdvancing(eventTime: AnalyticsListener.EventTime, playoutStartSystemTimeMs: Long) {
        Log.i(TAG, "canal=${channel()}: ya suena")
    }

    override fun onTracksChanged(eventTime: AnalyticsListener.EventTime, tracks: Tracks) {
        for (g in tracks.groups) {
            if (g.type == C.TRACK_TYPE_AUDIO && !g.isSupported) {
                Log.w(TAG, "canal=${channel()}: sonido sin decodificador ${g.getTrackFormat(0).sampleMimeType}")
            }
        }
    }
}

/** Superficie de video sin controles (los controles los dibuja FitoTV). */
@OptIn(UnstableApi::class)
@Composable
fun VideoSurface(player: FitoPlayer, modifier: Modifier = Modifier, zoom: Boolean = false, onView: ((PlayerView) -> Unit)? = null) {
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            PlayerView(ctx).also { onView?.invoke(it) }.apply {
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                useController = false
                setShutterBackgroundColor(Color.TRANSPARENT)
                setBackgroundColor(Color.TRANSPARENT)
                setKeepContentOnPlayerReset(false)
                resizeMode = if (zoom) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
                isFocusable = false
                isFocusableInTouchMode = false
                // Subtítulos con borde negro y sin fondo (cada perfil elige el suyo al ver una película).
                subtitleView?.let { EstiloSubs.aplicar(it, com.fitotv.data.TrackPrefs()) }
                this.player = player.exo
            }
        },
    )
}

/**
 * Las reglas de conexiones de la lista abierta. Las cuentas con usuario y contraseña (Xtream) dicen
 * cuántas pantallas permiten; con esas no se abren vistas previas solas (cada una ocupa una pantalla
 * de la cuenta) y, si el proveedor contesta que ya no hay lugar, no se insiste. Las listas sin límite
 * siguen como siempre. Las películas y series del portal de Fito no cuentan: van por otro servidor.
 */
object Conexiones {
    /** Lo que contestan los proveedores cuando la cuenta ya está en su máximo (o no deja entrar). */
    val CODIGOS_LIMITE = setOf(401, 403, 406, 458, 509, 512, 551, 552)

    private var hosts by androidx.compose.runtime.mutableStateOf(emptySet<String>())

    /** Cuántas pantallas permite la cuenta de la lista abierta (0 si no tiene límite o no se sabe). */
    var maximo by androidx.compose.runtime.mutableIntStateOf(0)
        private set

    fun host(url: String): String = runCatching { java.net.URI(url.substringBefore('|').trim()).host?.lowercase() }.getOrNull().orEmpty()

    /** Se llama cuando cambia la lista abierta (o lo que dice su cuenta). */
    fun usar(list: com.fitotv.data.Playlist?) {
        // La fuente de la cuenta siempre tiene límite (lo pone Fito en el portal), diga lo que diga la fuente.
        val limite = if (com.fitotv.data.FuenteCuenta.esFuente(list)) maxOf(list!!.maxScreens, 1) else list?.maxScreens ?: 0
        val nuevos = if (list == null || limite <= 0) emptySet<String>() else setOf(host(list.server), host(list.url)).filter { it.isNotEmpty() }.toSet()
        if (nuevos != hosts) hosts = nuevos
        if (maximo != (if (nuevos.isEmpty()) 0 else limite)) maximo = if (nuevos.isEmpty()) 0 else limite
    }

    /** El video sale de una cuenta con límite de pantallas. */
    fun limitada(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val h = hosts
        return h.isNotEmpty() && host(url) in h
    }
}

/**
 * FitoTV en segundo plano (botón Inicio, la tele en reposo, otra app encima): todos los
 * reproductores se detienen y sueltan su conexión. Al volver, la película queda en pausa donde iba
 * y el canal se vuelve a abrir. Así ninguna tele ocupa una pantalla de la cuenta sin que nadie vea.
 */
object SegundoPlano {
    private val all = java.util.Collections.newSetFromMap(java.util.WeakHashMap<FitoPlayer, Boolean>())
    private val paused = LinkedHashSet<FitoPlayer>()
    private val listeners = LinkedHashSet<Listener>()

    interface Listener {
        fun alIrse()
        fun alVolver()
    }

    @Volatile
    var fuera = false
        private set

    fun register(p: FitoPlayer) {
        all.add(p)
    }

    fun unregister(p: FitoPlayer) {
        all.remove(p)
        paused.remove(p)
    }

    fun listen(l: Listener) {
        listeners.add(l)
    }

    fun unlisten(l: Listener) {
        listeners.remove(l)
    }

    /** Un reproductor que quiere arrancar mientras FitoTV está en segundo plano: espera a que vuelva. */
    fun hold(p: FitoPlayer): Boolean {
        if (!fuera) return false
        paused.add(p)
        return true
    }

    /** La app se fue a segundo plano: primero cada pantalla guarda lo suyo y luego se corta todo. */
    fun irse() {
        if (fuera) return
        fuera = true
        listeners.toList().forEach { runCatching { it.alIrse() } }
        all.toList().forEach { p ->
            if (p.released) return@forEach
            val active = p.exo.mediaItemCount > 0 && (p.exo.playbackState != Player.STATE_IDLE || p.exo.playWhenReady)
            if (active) {
                paused.add(p)
                p.exo.stop()
                Log.i("FitoConexiones", "segundo plano: se suelta " + if (p.vod) "la película en ${p.exo.currentPosition / 1000} s" else "el canal")
            }
        }
        TrailerHost.pausar()
    }

    /**
     * Videos de la fuente de la cuenta que esperan permiso del portal para volver a abrirse (al regresar,
     * la pantalla primero pregunta si hay lugar; si no, sale el aviso y no se abre nada).
     */
    private val esperando = LinkedHashSet<FitoPlayer>()

    /** ¿Este reproductor espera el permiso del portal para volver? */
    fun esperaPermiso(p: FitoPlayer): Boolean = p in esperando

    /** El portal dio lugar: se vuelve a abrir como siempre (la película en pausa, el canal en lo que pasa ahora). */
    fun reanudar(p: FitoPlayer) {
        if (!esperando.remove(p) || p.released || p.exo.mediaItemCount == 0) return
        if (p.vod) p.exo.playWhenReady = false else p.exo.seekToDefaultPosition()
        p.exo.prepare()
        Log.i("FitoConexiones", "al volver con permiso: " + if (p.vod) "la película queda en pausa en ${p.exo.currentPosition / 1000} s" else "el canal se vuelve a abrir")
    }

    /** No hubo lugar: se queda cerrado. */
    fun descartar(p: FitoPlayer) {
        esperando.remove(p)
    }

    fun volver() {
        if (!fuera) return
        fuera = false
        paused.toList().forEach { p ->
            if (p.released || p.exo.mediaItemCount == 0) return@forEach
            if (com.fitotv.data.FuenteCuenta.deLaFuente(p.playingUrl) && !p.isPreview) {
                esperando.add(p)
                Log.i("FitoConexiones", "al volver: espera permiso del portal antes de abrir")
                return@forEach
            }
            // La película sigue en pausa donde iba; el canal en vivo se abre en lo que pasa ahora (no en el
            // punto viejo: pedirlo abriría una segunda conexión de golpe).
            if (p.vod) p.exo.playWhenReady = false else p.exo.seekToDefaultPosition()
            p.exo.prepare()
            Log.i("FitoConexiones", "al volver: " + if (p.vod) "la película queda en pausa en ${p.exo.currentPosition / 1000} s" else "el canal se vuelve a abrir")
        }
        paused.clear()
        listeners.toList().forEach { runCatching { it.alVolver() } }
    }
}

/** Reintentos por dentro del reproductor: con «ya no hay lugar» de una cuenta con límite, ninguno. */
@OptIn(UnstableApi::class)
private class LimitPolicy(private val url: () -> String) : androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(info: androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo): Long {
        val e = info.exception
        if (e is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException &&
            e.responseCode in Conexiones.CODIGOS_LIMITE && Conexiones.limitada(url())
        ) return C.TIME_UNSET
        return super.getRetryDelayMsFor(info)
    }
}

/**
 * Servidores que contestaron "demasiados pedidos" (HTTP 429). Muchas listas gratis bloquean un
 * rato a la casa que abre muchos canales seguidos (al recorrer la lista con vistas previas, por
 * ejemplo). Mientras dura, las vistas previas no le piden nada a ese servidor y el canal en grande
 * espera lo que pidió en lugar de insistir (insistir alarga el bloqueo).
 */
object Cooldown {
    private val until = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun host(url: String): String = runCatching { java.net.URI(url.substringBefore('|').trim()).host }.getOrNull().orEmpty()

    /** Lo que pide esperar el servidor ("Retry-After"), o 30 s si no lo dice; entre 5 s y 2 min. */
    fun waitMs(e: PlaybackException): Long {
        var c: Throwable? = e.cause
        repeat(5) {
            val ex = c as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException
            if (ex != null) {
                val v = ex.headerFields.entries.firstOrNull { it.key.equals("Retry-After", true) }?.value?.firstOrNull()?.trim()?.toLongOrNull()
                return ((v ?: 30L) * 1000L).coerceIn(5_000L, 120_000L)
            }
            c = c?.cause
        }
        return 30_000L
    }

    fun httpCode(e: PlaybackException): Int? {
        var c: Throwable? = e.cause
        repeat(5) {
            if (c is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) {
                return (c as androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException).responseCode
            }
            c = c?.cause
        }
        return null
    }

    fun start(url: String, ms: Long) {
        val h = host(url).ifEmpty { return }
        until[h] = maxOf(until[h] ?: 0L, android.os.SystemClock.elapsedRealtime() + ms)
    }

    /** Milisegundos que faltan para poder pedirle algo a ese servidor (0 si ya se puede). */
    fun left(url: String): Long {
        val h = host(url).ifEmpty { return 0L }
        return ((until[h] ?: 0L) - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L)
    }
}

/**
 * Vista previa (con sonido) del canal enfocado. Espera un momento antes de cargar
 * para no abrir cada canal por el que pasas rápido. Mientras carga (o si el canal
 * no responde) se ve el logo del canal en lugar de un cuadro negro.
 */
@Composable
fun LivePreview(
    channel: Channel?,
    modifier: Modifier = Modifier,
    muted: Boolean = false,
    quietLoading: Boolean = false,
    /** Cuadro chico: pide menos calidad (ahorra internet y trabajo de la tele). */
    small: Boolean = false,
    /** Para que varios cuadros no arranquen todos al mismo tiempo. */
    startDelayMs: Long = 0L,
    /**
     * En cuentas con límite de pantallas (la Fuente Autorizada): la vista previa se conecta solo si se
     * pidió con OK (y arranca ya). Otro OK lo abre en grande con esa misma conexión.
     */
    encendida: Boolean = false,
) {
    // Cuenta con límite de pantallas: sin video (la última imagen que viste de ese canal o su logo)
    // hasta que lo pides con OK.
    if (Conexiones.limitada(channel?.url)) {
        if (encendida) LivePlaying(channel, modifier, muted, quietLoading, small, startDelayMs = -650L)
        else StillPreview(channel, modifier, quietLoading, pista = "OK para verlo aquí · otra vez OK en grande")
        return
    }
    LivePlaying(channel, modifier, muted, quietLoading, small, startDelayMs)
}

/** La vista previa sin conectar: el logo del canal y cómo verlo (no la última imagen, que confunde). */
@Composable
private fun StillPreview(channel: Channel?, modifier: Modifier, quietLoading: Boolean, pista: String = "Presiona OK para verlo") {
    Box(modifier.background(Fc.S3), contentAlignment = Alignment.Center) {
        if (channel == null) return@Box
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            // El logo en blanco, como en la guía.
            com.fitotv.ui.components.LogoBlancoCanal(channel.name, channel.logo, Modifier.size(190.dp, 96.dp), fontSize = 22f)
            if (!quietLoading) {
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Fc.Text)
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    ) { T("OK", size = 11.sp, weight = FontWeight.Bold, color = Fc.Noche) }
                    T(pista.removePrefix("OK ").removePrefix("Presiona OK "), size = 14.sp, color = Fc.Muted2)
                }
            }
        }
    }
}

@Composable
private fun LivePlaying(
    channel: Channel?,
    modifier: Modifier,
    muted: Boolean,
    quietLoading: Boolean,
    small: Boolean,
    startDelayMs: Long,
) {
    val context = LocalContext.current
    val player = remember { FitoPlayer(context, muted = muted, preview = true, small = small) }
    // El sonido se prende y se apaga sin cortar el video.
    LaunchedEffect(muted) { player.exo.volume = if (muted) 0f else 1f }
    var state by remember { mutableIntStateOf(0) } // 0 cargando, 1 se ve, 2 no responde
    var view by remember { androidx.compose.runtime.mutableStateOf<PlayerView?>(null) }
    var retries by remember { mutableIntStateOf(0) }
    var retryKey by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                state = 1
            }

            // El proveedor cortó la transmisión (un canal en vivo no se termina): se vuelve a conectar.
            override fun onPlaybackStateChanged(s: Int) {
                if (s == Player.STATE_ENDED && !player.promoted) retryKey += 1
            }

            override fun onPlayerError(error: PlaybackException) {
                if (player.recoverAudio(error)) return
                // "Demasiados pedidos": la vista previa se rinde y deja descansar al servidor.
                if (Cooldown.httpCode(error) == 429) {
                    channel?.let { Cooldown.start(it.url, Cooldown.waitMs(error)) }
                    state = 2
                    return
                }
                // Un reintento antes de rendirse: a veces el proveedor tarda en soltar la conexión anterior.
                if (retries < 1) {
                    retries += 1
                    retryKey += 1
                } else state = 2
            }
        }
        player.exo.addListener(listener)
        onDispose {
            player.exo.removeListener(listener)
            LiveShowing.forget(player)
            // Si se abrió en grande, ese reproductor ya es de la pantalla completa: no se suelta.
            if (!player.promoted) player.release()
        }
    }
    // Mientras se ve, queda lista para pasar en grande tal cual (sin repetir ni cortar).
    LaunchedEffect(channel?.id, state) {
        if (state == 1 && channel != null && !player.promoted) LiveShowing.offer(channel.id, player)
        else LiveShowing.forget(player)
    }
    LaunchedEffect(channel?.id) {
        state = 0
        retries = 0
        if (player.promoted) return@LaunchedEffect
        player.stop()
        if (channel != null) {
            // Espera a que dejes el foco un momento: al recorrer la lista no se abre cada canal que pasas.
            delay((650 + startDelayMs).coerceAtLeast(0))
            if (Cooldown.left(channel.url) > 0) {
                state = 2
                return@LaunchedEffect
            }
            player.play(channel)
        }
    }
    LaunchedEffect(retryKey) {
        if (retryKey == 0 || channel == null || player.promoted) return@LaunchedEffect
        delay(2_000)
        if (Cooldown.left(channel.url) > 0) state = 2 else player.play(channel)
    }
    // Guarda cómo se ve el canal para los cuadros de "Viste hace poco".
    LaunchedEffect(channel?.id, state) {
        if (state != 1 || channel == null) return@LaunchedEffect
        delay(4_000)
        Frames.capture(view, context, channel.id)
    }
    Box(modifier) {
        VideoSurface(player, Modifier.fillMaxSize(), zoom = true, onView = { view = it })
        if (channel != null && state != 1) {
            // Mientras conecta: el logo del canal (no la última imagen que viste: confunde con lo que pasa ahora).
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Fc.S3),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    com.fitotv.ui.components.LogoBlancoCanal(channel.name, channel.logo, Modifier.size(190.dp, 96.dp), fontSize = 22f)
                    if (!quietLoading) {
                        Spacer(Modifier.height(12.dp))
                        T(if (state == 2) "Sin señal por ahora" else "Conectando…", size = 14.sp, color = Fc.Muted)
                    }
                }
            }
        }
    }
}

/**
 * La última imagen que viste de cada canal, chiquita (384 × 216), para los cuadros de
 * "Viste hace poco": así se ve qué estaban pasando sin abrir varios canales a la vez (muchos
 * proveedores solo dejan 1 o 2 pantallas).
 */
object Frames {
    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor()

    private fun dir(ctx: Context): java.io.File = java.io.File(ctx.cacheDir, "cuadros").apply { mkdirs() }

    fun file(ctx: Context, channelId: String): java.io.File =
        java.io.File(dir(ctx), "%08x.jpg".format(channelId.hashCode()))

    fun forget(ctx: Context, channelId: String) {
        file(ctx, channelId).delete()
    }

    /** Para que la imagen se vuelva a leer cuando cambia (la clave lleva la hora del archivo). */
    fun request(ctx: Context, f: java.io.File): coil.request.ImageRequest =
        coil.request.ImageRequest.Builder(ctx)
            .data(f)
            .memoryCacheKey(f.path + ":" + f.lastModified())
            .diskCachePolicy(coil.request.CachePolicy.DISABLED)
            .crossfade(true)
            .build()

    /**
     * ¿Ya son los créditos? Una foto chiquita de lo que se ve: casi toda oscura y con poquito blanco
     * (letras) = créditos. null si no se pudo tomar.
     */
    suspend fun pareceCreditos(view: PlayerView?): Boolean? {
        val surface = view?.videoSurfaceView ?: return null
        val w = 160
        val h = 90
        val bmp: android.graphics.Bitmap = try {
            when (surface) {
                is android.view.TextureView -> surface.getBitmap(w, h) ?: return null
                is android.view.SurfaceView -> {
                    if (android.os.Build.VERSION.SDK_INT < 24) return null
                    if (surface.width <= 0 || surface.holder.surface?.isValid != true) return null
                    val b = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
                    val ok = kotlinx.coroutines.suspendCancellableCoroutine<Boolean> { cont ->
                        android.view.PixelCopy.request(surface, b, { r -> if (cont.isActive) cont.resumeWith(Result.success(r == android.view.PixelCopy.SUCCESS)) }, Handler(android.os.Looper.getMainLooper()))
                    }
                    if (!ok) return null
                    b
                }
                else -> return null
            }
        } catch (e: Exception) {
            return null
        }
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        var negros = 0
        var medios = 0
        var letras = 0
        var letrasArriba = 0
        for (y in 0 until h) for (x in 0 until w) {
            val p = px[y * w + x]
            val luz = (((p shr 16) and 0xFF) * 299 + ((p shr 8) and 0xFF) * 587 + (p and 0xFF) * 114) / 1000
            when {
                luz < 24 -> negros++
                luz < 90 -> medios++
                else -> { letras++; if (y < h * 0.7f) letrasArriba++ }
            }
        }
        val total = px.size.toFloat()
        // Créditos: fondo negro parejo (no una escena oscura, que tiene muchos grises), algo de letras y
        // no solo abajo (eso serían subtítulos).
        return negros / total >= 0.78f && medios / total <= 0.12f &&
            letras / total in 0.002f..0.20f && letrasArriba >= letras / 2
    }

    fun capture(view: PlayerView?, ctx: Context, channelId: String) {
        val surface = view?.videoSurfaceView ?: return
        val w = 384
        val h = 216
        try {
            when (surface) {
                is android.view.TextureView -> surface.getBitmap(w, h)?.let { save(ctx, channelId, it) }
                is android.view.SurfaceView -> {
                    if (android.os.Build.VERSION.SDK_INT < 24) return
                    if (surface.width <= 0 || surface.holder.surface?.isValid != true) return
                    val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
                    android.view.PixelCopy.request(surface, bmp, { r ->
                        if (r == android.view.PixelCopy.SUCCESS) save(ctx, channelId, bmp)
                    }, Handler(android.os.Looper.getMainLooper()))
                }
            }
        } catch (e: Exception) {
            Log.w("FitoFrames", "no se pudo guardar la imagen: ${e.message}")
        }
    }

    private fun save(ctx: Context, channelId: String, bmp: android.graphics.Bitmap) {
        writer.execute {
            if (isDark(bmp)) return@execute
            try {
                val f = file(ctx, channelId)
                val tmp = java.io.File(f.path + ".tmp")
                tmp.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 78, it) }
                tmp.renameTo(f)
            } catch (e: Exception) {
                Log.w("FitoFrames", "no se pudo escribir: ${e.message}")
            }
        }
    }

    /** Una imagen casi negra (cambio de canal, cortinilla) no sirve: se queda la anterior. */
    private fun isDark(b: android.graphics.Bitmap): Boolean {
        var sum = 0L
        var n = 0
        var y = 8
        while (y < b.height) {
            var x = 8
            while (x < b.width) {
                val c = b.getPixel(x, y)
                sum += ((c shr 16) and 0xff) + ((c shr 8) and 0xff) + (c and 0xff)
                n += 3
                x += 24
            }
            y += 24
        }
        return n == 0 || sum / n < 14
    }
}

/**
 * Fragmento de una película o un episodio en la portada abierta (cuando no hay tráiler). Usa
 * una superficie que respeta las esquinas redondas y recorta el video para llenar el cuadro.
 * [onShown] avisa cuando ya se ve (para desvanecer la foto de encima). Si el proveedor tarda en
 * soltar la pantalla anterior, lo vuelve a intentar una vez. Se apaga sola a los dos minutos.
 */
@Composable
fun VodPreview(url: String, name: String, startMs: Long, modifier: Modifier = Modifier, muted: Boolean = false, onShown: (Boolean) -> Unit) {
    val context = LocalContext.current
    val player = remember { FitoPlayer(context, muted = muted, preview = true) }
    var retry by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var texture by remember { androidx.compose.runtime.mutableStateOf<android.view.TextureView?>(null) }
    var size by remember { androidx.compose.runtime.mutableStateOf(androidx.media3.common.VideoSize.UNKNOWN) }
    DisposableEffect(Unit) {
        val listener = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                onShown(true)
            }

            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                size = videoSize
            }

            override fun onPlayerError(error: PlaybackException) {
                if (player.recoverAudio(error)) return
                onShown(false)
                if (retry < 1) retry += 1
            }
        }
        player.exo.addListener(listener)
        onDispose {
            player.exo.removeListener(listener)
            player.exo.clearVideoSurface()
            player.release()
            onShown(false)
        }
    }
    LaunchedEffect(url, retry) {
        if (retry > 0) delay(2_000)
        player.play(Channel(id = "vista-previa", num = 0, name = name, url = url, kind = com.fitotv.data.ContentKind.MOVIE), startMs)
        delay(120_000)
        onShown(false)
        player.stop()
    }
    // Recorta el video para llenar el cuadro (sin barras ni estirarlo).
    LaunchedEffect(texture, size) {
        val tv = texture ?: return@LaunchedEffect
        val vw = size.width * size.pixelWidthHeightRatio
        val vh = size.height.toFloat()
        fun fit() {
            val w = tv.width.toFloat()
            val h = tv.height.toFloat()
            if (w <= 0f || h <= 0f || vw <= 0f || vh <= 0f) return
            val video = vw / vh
            val view = w / h
            val m = android.graphics.Matrix()
            if (video > view) m.setScale(video / view, 1f, w / 2f, h / 2f) else m.setScale(1f, view / video, w / 2f, h / 2f)
            tv.setTransform(m)
        }
        if (tv.width > 0) fit() else tv.post { fit() }
    }
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            android.view.TextureView(ctx).also {
                it.isFocusable = false
                player.exo.setVideoTextureView(it)
                texture = it
            }
        },
    )
}

/**
 * Un solo reproductor de YouTube para toda la app, cargado desde antes (con [warm]): así, al
 * abrirse una portada, el tráiler empieza en cuanto llega el video y no hay que cargar YouTube
 * cada vez. Se pasa de una portada a otra; la portada que lo usa recibe los avisos.
 */
@android.annotation.SuppressLint("SetJavaScriptEnabled")
object TrailerHost {
    interface Listener {
        fun playing()
        fun ended()
        fun failed(code: String)

        /** Solo a pantalla completa: dónde va (segundos), cuánto dura y si está en pausa. */
        fun tiempo(actual: Float, total: Float, pausado: Boolean) {}

        /** Solo a pantalla completa: el idioma de los subtítulos en español que trae el video ("" si no trae). */
        fun pistas(espanol: String) {}

        /** Solo a pantalla completa: YouTube se paró a cargar (true) o ya sigue (false). */
        fun cargando(si: Boolean) {}

        /** Solo a pantalla completa: YouTube dejó de mandar el tráiler en ese segundo; [siguio] si después siguió solo. */
        fun cortado(seg: Float) {}
        fun siguio() {}
    }

    private const val ORIGIN = "https://adolfomendozam.github.io"
    private var web: android.webkit.WebView? = null
    private var ready = false
    private var pending: String? = null
    private var listener: Listener? = null
    private val main = Handler(android.os.Looper.getMainLooper())

    private val html = """
        <!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
        <style>html,body{margin:0;height:100%;background:transparent;overflow:hidden}
        #w{position:fixed;inset:0;border-radius:16px;overflow:hidden;background:#000}
        #c{position:absolute;left:-18%;top:-18%;width:136%;height:136%;pointer-events:none}
        #c.completo{left:0;top:-13%;width:100%;height:126%}
        #c.completo.subs{top:0;height:100%}

        #c iframe,#p{width:100%!important;height:100%!important;border:0}</style>
        </head><body><div id="w"><div id="c"><div id="p"></div></div></div>
        <script>
        var P=null,R=false;
        var tag=document.createElement('script');tag.src='https://www.youtube.com/iframe_api';document.head.appendChild(tag);
        function onYouTubeIframeAPIReady(){
          P=new YT.Player('p',{width:'100%',height:'100%',
            playerVars:{autoplay:1,controls:0,disablekb:1,fs:0,iv_load_policy:3,playsinline:1,rel:0,modestbranding:1,origin:'$ORIGIN'},
            events:{
              onReady:function(){R=true;Fito.ready();},
              onStateChange:function(e){
                if(C){Fito.estado(e.data,P.getCurrentTime()||0,P.getVideoLoadedFraction()||0);
                  CARGA=e.data==3?Date.now():0;
                  if(e.data==1&&SUBS&&PISTA){try{P.setOption('captions','track',PISTA);}catch(x){}}
                  if(e.data==1&&AVISO){AVISO=false;Fito.siguio();}
                  // «Terminó» mucho antes del final: YouTube lo cortó (no terminó).
                  if(e.data==0&&N&&P.getDuration()>0&&ULT<P.getDuration()-3){corto();return;}}
                if(e.data==0)Fito.ended();},
              onError:function(e){if(C){Fito.estado(-9,P.getCurrentTime()||0,Number(e.data)||0);if(N){corto();return;}}Fito.failed(String(e.data));}
            }});
        }
        var N=false,S=3;
        // Ya empezó el tráiler cuando su tiempo pasa de donde se pidió (S). Mientras, va sin sonido: si YouTube
        // pone antes un anuncio, no se oye ni se ve, y si no arranca a tiempo la portada se queda con su foto.
        setInterval(function(){if(R&&!N&&P.getPlayerState()==1&&P.getCurrentTime()>S+0.3){N=true;P.unMute();P.setVolume(100);Fito.playing();if(C)buscaPistas(8);}},400);
        function corner(px){document.getElementById('w').style.borderRadius=px+'px';}
        // completo: a pantalla completa, el video entero (sin recortar) y desde el principio; si no, la portada.
        // El cuadro de YouTube va más alto que la tele: el video (16:9) queda entero a todo lo ancho y lo que sobra
        // arriba y abajo (el título, «More videos» y el logo de YouTube) queda fuera.
        var C=false,SUBS=false,PISTA=null;
        // Con subtítulos el cuadro va sin recortar: YouTube los pone hasta abajo y con el recorte quedaban fuera.
        // A pantalla completa el cuadro de YouTube va del tamaño de la tele (la calidad que YouTube escoja) y más alto
        // (126 %) para que su título y su logo queden fuera; con subtítulos va exacto (los pone hasta abajo).
        function clase(){document.getElementById('c').className=C?(SUBS?'completo subs':'completo'):'';}
        function modo(c){C=c;if(!c)SUBS=false;clase();}
        // A pantalla completa, si YouTube deja de mandar el tráiler a medias (error, «terminó» antes de tiempo o se
        // queda cargando más de 6 s), se avisa con el segundo donde iba (para seguirlo en la app de YouTube). No se
        // vuelve a pedir: si YouTube sigue solo, el aviso se quita.
        var VID='',ULT=0,CARGA=0,AVISO=false;
        function corto(){if(AVISO)return;AVISO=true;Fito.cortado(ULT);}
        function load(id,s){if(!R)return;N=false;S=s;PISTA=null;VID=id;ULT=s;CARGA=0;AVISO=false;if(!C){try{P.unloadModule('captions');}catch(e){}}P.mute();P.loadVideoById({videoId:id,startSeconds:s});}
        // Subtítulos (solo a pantalla completa): los de español que traiga el video, de preferencia los latinos y los
        // hechos a mano antes que los automáticos. Se carga el módulo para saber cuáles hay y se apagan si no se pidieron.
        function apaga(){try{P.setOption('captions','track',{});}catch(e){}}
        function rango(t){var c=t.languageCode||'';return (t.kind=='asr'?10:0)+(c=='es-419'?0:c=='es-MX'?1:c=='es'?2:c=='es-US'?3:5);}
        function buscaPistas(n){if(!R||!C)return;
          if(n==8){try{P.loadModule('captions');}catch(e){}apaga();}
          var l=null;try{l=P.getOption('captions','tracklist');}catch(e){}
          if(l&&l.length){var es=l.filter(function(t){return /^es/.test(t.languageCode||'');});es.sort(function(a,b){return rango(a)-rango(b);});
            PISTA=es[0]||null;if(SUBS&&PISTA){try{P.setOption('captions','track',PISTA);}catch(e){}}else apaga();
            Fito.pistas(PISTA?PISTA.languageCode:'');return;}
          if(n>0)setTimeout(function(){buscaPistas(n-1);},700);else{apaga();Fito.pistas('');}}
        function subs(on){SUBS=on;clase();if(!R)return;if(on&&PISTA){try{P.loadModule('captions');P.setOption('captions','track',PISTA);}catch(e){}}else apaga();}
        function stopV(){N=true;if(R){P.mute();P.stopVideo();}}
        function pausa(){if(R)P.pauseVideo();}
        function sigue(){if(R)P.playVideo();}
        function salta(d){if(R)P.seekTo(Math.max(0,P.getCurrentTime()+d),true);}
        setInterval(function(){if(C&&R&&N){var t=P.getCurrentTime()||0;if(t>0)ULT=t;Fito.tiempo(t,P.getDuration()||0,P.getPlayerState()==2);
          if(CARGA&&Date.now()-CARGA>6000)corto();}},500);
        </script></body></html>
    """.trimIndent()

    /** ¿YouTube ya terminó de cargar? */
    val listo: Boolean get() = ready

    /** Que YouTube ya esté cargado para cuando se abra la primera portada. */
    fun warm(ctx: Context) {
        obtain(ctx)
    }

    fun obtain(ctx: Context): android.webkit.WebView = web ?: create(ctx.applicationContext).also {
        web = it
        // (para el medidor de fluidez: YouTube se acaba de cargar)
        com.fitotv.ui.Medidor.youtube()
    }

    /**
     * El video se pide ya puesto en pantalla: si se pide mientras pasa de una portada a otra (fuera
     * de la pantalla), YouTube a veces no lo arranca.
     */
    fun play(id: String, cornerDp: Int, l: Listener, completo: Boolean = false) {
        listener = l
        pending = id
        pendienteCompleto = completo
        js("corner($cornerDp)")
        flush()
    }

    private var pendienteCompleto = false

    /** A pantalla completa: OK pausa o sigue, ◀ ▶ brincan 10 s, ▼ subtítulos en español. */
    fun subtitulos(si: Boolean) = js("subs($si)")
    fun pausa() = js("pausa()")
    fun sigue() = js("sigue()")
    fun salta(segundos: Int) = js("salta($segundos)")

    private fun flush() {
        val w = web ?: return
        val id = pending ?: return
        if (!ready || !w.isAttachedToWindow) return
        pending = null
        Log.d("FitoTrailer", "al instante: $id")
        // En la portada empieza a los 3 s (después de los logos); a pantalla completa, desde el principio.
        // El modo va junto con el video: si se pide antes de que cargue la página, igual queda bien.
        js("modo($pendienteCompleto);load('$id',${if (pendienteCompleto) 0 else 3})")
    }

    fun stop(l: Listener) {
        if (listener !== l) return
        listener = null
        pending = null
        js("stopV()")
    }

    /** FitoTV se fue a segundo plano: el tráiler se calla y la portada vuelve a su foto. */
    fun pausar() {
        val l = listener ?: return
        pending = null
        js("stopV()")
        l.ended()
    }

    private fun js(code: String) {
        web?.evaluateJavascript(code, null)
    }

    /** El navegador de YouTube ya no sirve: se suelta (la próxima portada lo vuelve a cargar) y el tráiler de ahora falla. */
    private fun navegadorPerdido(w: android.webkit.WebView) {
        if (web === w) {
            web = null
            ready = false
            pending = null
        }
        (w.parent as? ViewGroup)?.removeView(w)
        runCatching { w.destroy() }
        val l = listener
        listener = null
        l?.failed("navegador")
    }

    private fun create(ctx: Context): android.webkit.WebView = android.webkit.WebView(ctx).apply {
        // Que nunca le quite el control a la portada ni lo lean las herramientas de accesibilidad.
        isFocusable = false
        isFocusableInTouchMode = false
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        setBackgroundColor(Color.TRANSPARENT)
        // Si el navegador se cae o Android lo cierra por falta de memoria (pasa en teles con poca, como el Fire TV
        // Stick), sin esto se cerraba FitoTV completa: ahora solo se pierde el tráiler y la próxima vez se vuelve a
        // cargar (Fito, 8 dic 2026: «se salió de la nada»).
        webViewClient = object : android.webkit.WebViewClient() {
            override fun onRenderProcessGone(view: android.webkit.WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
                Log.w("FitoTrailer", "el navegador de YouTube se cerró (${if (android.os.Build.VERSION.SDK_INT >= 26 && detail.didCrash()) "falló" else "sin memoria"})")
                main.post { navegadorPerdido(view) }
                return true
            }
        }
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        // Como Chrome de escritorio (como siempre): con el navegador de la tele tal cual, YouTube pone su botón de
        // pausa en medio todo el tiempo y en la tele de Fito iba a tirones (6 dic 2026, 1.0.85). El título de arriba
        // y la barra de abajo que pone YouTube quedan fuera porque el video va más grande que el cuadro (recortado).
        settings.userAgentString = "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
        Log.i("FitoTrailer", "navegador de la tele: ${runCatching { android.webkit.WebSettings.getDefaultUserAgent(context) }.getOrDefault("?")}")
        webChromeClient = object : android.webkit.WebChromeClient() {
            // Sin esto, al volver a pedir el video el WebView enseña un botón de «play» gris enorme sobre blanco.
            override fun getDefaultVideoPoster(): android.graphics.Bitmap = android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888)

            override fun onConsoleMessage(m: android.webkit.ConsoleMessage): Boolean {
                if (m.messageLevel() == android.webkit.ConsoleMessage.MessageLevel.ERROR && !m.message().contains("Permissions-Policy")) {
                    Log.w("FitoTrailer", m.message().take(200))
                }
                return true
            }
        }
        addJavascriptInterface(object {
            @android.webkit.JavascriptInterface
            fun ready() = main.post {
                ready = true
                Log.i("FitoTrailer", "YouTube listo")
                flush()
            }

            @android.webkit.JavascriptInterface
            fun playing() = main.post { listener?.playing() }

            @android.webkit.JavascriptInterface
            fun ended() = main.post { listener?.ended() }

            @android.webkit.JavascriptInterface
            fun cortado(seg: Float) = main.post {
                Log.i("FitoTrailer", "YouTube dejó de mandarlo a los ${seg.toInt()} s")
                listener?.cortado(seg)
            }

            @android.webkit.JavascriptInterface
            fun siguio() = main.post { listener?.siguio() }

            /** A pantalla completa: cada cambio de YouTube (1 andando, 2 pausa, 3 cargando, 0 terminó, -9 error) al registro. */
            @android.webkit.JavascriptInterface
            fun estado(e: Int, seg: Float, cargado: Float) {
                Log.i("FitoTrailer", "estado $e a los ${seg.toInt()} s (cargado ${"%.2f".format(java.util.Locale.US, cargado)})")
                if (e in 1..3) main.post { listener?.cargando(e == 3) }
            }

            @android.webkit.JavascriptInterface
            fun failed(code: String) = main.post { listener?.failed(code) }

            @android.webkit.JavascriptInterface
            fun tiempo(actual: Float, total: Float, pausado: Boolean) = main.post { listener?.tiempo(actual, total, pausado) }

            @android.webkit.JavascriptInterface
            fun pistas(espanol: String) = main.post {
                Log.i("FitoTrailer", "subtítulos en español: ${espanol.ifEmpty { "no trae" }}")
                listener?.pistas(espanol)
            }
        }, "Fito")
        addOnAttachStateChangeListener(object : android.view.View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: android.view.View) {
                main.post { flush() }
            }

            override fun onViewDetachedFromWindow(v: android.view.View) = Unit
        })
        Log.d("FitoTrailer", "cargando YouTube")
        loadDataWithBaseURL("$ORIGIN/", html, "text/html", "utf-8", null)
    }
}

/**
 * Tráiler de YouTube en la portada abierta, con sonido y sin controles, con el reproductor que ya
 * está cargado ([TrailerHost]). [onShown] avisa cuando ya se ve; [onFail] si el tráiler no se
 * puede ver fuera de YouTube o no arranca en 8 segundos (entonces se usa un fragmento de la película).
 */
@Composable
fun TrailerPreview(
    videoId: String,
    modifier: Modifier = Modifier,
    cornerDp: Int = 16,
    completo: Boolean = false,
    onTiempo: (Float, Float, Boolean) -> Unit = { _, _, _ -> },
    onPistas: (String) -> Unit = {},
    onCargando: (Boolean) -> Unit = {},
    onCortado: (Float?) -> Unit = {},
    onShown: (Boolean) -> Unit,
    onFail: (String) -> Unit,
) {
    // Si cambia el video (el anterior no se pudo ver), se usa el mismo reproductor en el mismo lugar: moverlo
    // a otro cuadro con un video ya andando lo dejaba sonando pero en negro en algunas teles (Fire TV).
    var isPlaying by remember(videoId) { androidx.compose.runtime.mutableStateOf(false) }
    var isFailed by remember(videoId) { androidx.compose.runtime.mutableStateOf(false) }
    val listener = remember(videoId) {
        object : TrailerHost.Listener {
            override fun playing() {
                if (!isPlaying) Log.i("FitoTrailer", "se ve: $videoId")
                isPlaying = true
            }

            override fun ended() = onShown(false)

            override fun tiempo(actual: Float, total: Float, pausado: Boolean) = onTiempo(actual, total, pausado)

            override fun pistas(espanol: String) = onPistas(espanol)

            override fun cargando(si: Boolean) = onCargando(si)

            override fun cortado(seg: Float) = onCortado(seg)

            override fun siguio() = onCortado(null)

            override fun failed(code: String) {
                Log.w("FitoTrailer", "no se pudo ver $videoId (error $code)")
                if (!isFailed) {
                    isFailed = true
                    onShown(false)
                    onFail(code)
                }
            }
        }
    }
    DisposableEffect(videoId) {
        TrailerHost.play(videoId, cornerDp, listener, completo)
        onDispose {
            TrailerHost.stop(listener)
            onShown(false)
        }
    }
    // (la primera vez YouTube todavía se está cargando: se le da más tiempo antes de pasar al fragmento)
    val primera = remember { !TrailerHost.listo }
    LaunchedEffect(videoId) {
        delay(if (primera) 16_000 else 9_000)
        if (!isPlaying && !isFailed) listener.failed("tardó")
    }
    // YouTube pone sus botones encima al arrancar: el tráiler (que empieza a los 3 s, después de los logos) se deja ver cuando ya
    // se quitaron (mientras, sigue la foto), para que solo se vea el video.
    LaunchedEffect(isPlaying) {
        if (!isPlaying) return@LaunchedEffect
        // A pantalla completa casi al arrancar: menos de 1 s, lo que dura el botón que YouTube pone en medio al empezar.
        // (antes 3.8 s para no enseñar lo que YouTube pone al empezar; el video ya va ampliado y eso queda fuera del
        // cuadro: el tráiler tardaba demasiado en verse. Fito, 8 dic 2026)
        delay(if (completo) 900 else 1_800)
        if (!isFailed) onShown(true)
    }
    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            TrailerHost.obtain(ctx).also { w -> (w.parent as? ViewGroup)?.removeView(w) }
        },
    )
}

/**
 * La película que ya se ve de fondo en su pantalla pasa tal cual al reproductor en grande:
 * así "Continuar" sigue justo donde iba, sin volver a cargar ni empezar de nuevo.
 */
/** Las vistas previas de canales que se están viendo ahora: al abrir ese canal en grande, sigue la misma. */
object LiveShowing {
    private val shown = HashMap<String, FitoPlayer>()

    @Synchronized
    fun offer(id: String, p: FitoPlayer) {
        shown.values.removeAll { it === p }
        shown[id] = p
    }

    @Synchronized
    fun forget(p: FitoPlayer) {
        shown.values.removeAll { it === p }
    }

    @Synchronized
    fun take(id: String): FitoPlayer? {
        val p = shown.remove(id) ?: return null
        shown.values.removeAll { it === p }
        if (p.promoted || p.exo.playbackState == Player.STATE_IDLE || p.exo.playerError != null) return null
        p.promote()
        return p
    }
}

object PlayerHandoff {
    private var player: FitoPlayer? = null
    private var channelId: String? = null

    fun give(p: FitoPlayer, id: String) {
        player?.takeIf { it !== p }?.release()
        player = p
        channelId = id
    }

    fun take(id: String): FitoPlayer? {
        if (channelId != id) return null
        return player.also {
            player = null
            channelId = null
        }
    }
}
