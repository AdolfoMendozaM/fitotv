package com.fitotv.ui.screens

import androidx.compose.foundation.layout.offset
import android.view.KeyEvent as AndroidKey
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import com.fitotv.data.Channel
import com.fitotv.data.nombreVisible
import com.fitotv.data.ContentKind
import com.fitotv.player.FitoPlayer
import com.fitotv.player.VideoSurface
import com.fitotv.sound.Sfx
import com.fitotv.ui.AppViewModel
import com.fitotv.ui.Screen
import com.fitotv.ui.components.AvatarImage
import com.fitotv.ui.components.ChannelLogo
import com.fitotv.ui.components.Gap
import com.fitotv.ui.components.Ico
import com.fitotv.ui.components.Icons
import com.fitotv.ui.components.Keycap
import com.fitotv.ui.components.Pill
import com.fitotv.ui.components.ProgressBar
import com.fitotv.ui.components.Spinner
import com.fitotv.ui.components.FocusBox
import com.fitotv.ui.theme.Fc
import com.fitotv.ui.theme.T
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun PlayerScreen(vm: AppViewModel, s: Screen.Player) {
    val context = LocalContext.current
    val d by vm.data.collectAsState()
    var zap by remember(s) { mutableStateOf(s.zap.mapNotNull { vm.channel(it) }) }
    // Un episodio que llegó solo (desde «Sigue viendo», la búsqueda o Inicio): se trae su temporada para
    // tener Episodios y Siguiente episodio, igual que si entraras desde la serie.
    LaunchedEffect(s) {
        val ep = vm.channel(s.channelId) ?: return@LaunchedEffect
        if (ep.kind == ContentKind.SERIES && zap.size <= 1) {
            vm.episodiosDe(ep)?.takeIf { l -> l.size > 1 && l.any { it.id == ep.id } }?.let { zap = it }
        }
    }
    var current by remember(s) { mutableStateOf(vm.channel(s.channelId)) }
    // Si venía de la pantalla de la película (ya se veía de fondo), es el mismo reproductor: sigue donde iba.
    // Igual si venía de la vista previa de un canal (Guía, TV, Inicio): sigue sin repetir ni cortarse.
    val handed = remember { com.fitotv.player.PlayerHandoff.take(s.channelId) ?: com.fitotv.player.LiveShowing.take(s.channelId) }
    val player = remember { handed ?: FitoPlayer(context, muted = false) }
    var useHanded by remember { mutableStateOf(handed != null) }
    var showInfo by remember { mutableStateOf(true) }
    // Recuadro con los datos del video cuando la imagen se congela (para tomarle foto y mandársela a Claude).
    var datosVideo by remember { mutableStateOf<String?>(null) }
    var verDatos by remember { mutableStateOf(false) }
    var infoKey by remember { mutableIntStateOf(0) }
    var buffering by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    // Datos técnicos del último error (sin direcciones): van chiquitos bajo el aviso para la foto.
    var errorDatos by remember { mutableStateOf<String?>(null) }
    var retried by remember { mutableStateOf(false) }
    var retryAt by remember { mutableLongStateOf(0L) }
    // Cortes del proveedor en un canal en vivo (la transmisión "se termina"): cuántos seguidos y cuándo.
    var cortes by remember { mutableIntStateOf(0) }
    var ultimoCorte by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var digits by remember { mutableStateOf("") }
    // Controles nuevos: qué botón está elegido (◀ ▶) y, en películas y series, si estás en la barra (0) o en los botones (1).
    // El control elegido: en canales, el botón; en películas y series 0 = ⏪, 1 = ⏯, 2 = ⏩ y luego los botones.
    var sel by remember { mutableIntStateOf(0) }
    var fila by remember { mutableIntStateOf(0) }
    /** Lo que acabas de adelantar o regresar, en segundos (para la burbuja «+10 s»). */
    var salto by remember { mutableIntStateOf(0) }
    var episodiosAbierto by remember { mutableStateOf(false) }
    var selEp by remember { mutableIntStateOf(0) }
    /** Al final de un episodio: segundos para que empiece el siguiente (-1: no se muestra). */
    var cuentaSig by remember { mutableIntStateOf(-1) }
    /** En el aviso del siguiente episodio: 0 «Siguiente episodio», 1 «Ver créditos». */
    var selSig by remember { mutableIntStateOf(0) }
    /** El episodio en el que ya se vio que empezaron los créditos (la imagen pasó a letras sobre negro). */
    var creditosVistos by remember { mutableStateOf<String?>(null) }
    var creditos by remember { mutableStateOf<String?>(null) }
    val fr = remember { FocusRequester() }
    val isVod = current?.kind != null && current?.kind != ContentKind.LIVE
    // En películas y series los controles abren sobre ⏯ (pausa).
    LaunchedEffect(current?.id, isVod) { if (isVod) { fila = 1; sel = 1 } }
    var tracks by remember { mutableStateOf(Tracks.EMPTY) }
    var panel by remember { mutableStateOf(false) }
    /** Dentro del panel de idioma: «Estilo de los subtítulos» abierto. */
    var estiloAbierto by remember { mutableStateOf(false) }
    /** Al regresar del estilo, el foco vuelve a su renglón. */
    var volvioDeEstilo by remember { mutableStateOf(false) }
    /** Estilo, tamaño y «Un renglón cuando quepa» del perfil. */
    var subPrefs by remember { mutableStateOf(vm.trackPrefs()) }
    LaunchedEffect(panel) { if (!panel) { estiloAbierto = false; volvioDeEstilo = false } }
    /** La guía de lado (◀ mientras ves un canal), con sus pestañas Guía (0) y Recientes (1). */
    var prevPanel by remember { mutableStateOf(false) }
    var pestanaLateral by remember { mutableIntStateOf(0) }
    /** «Corregir guía» abierto desde el canal en grande (el video queda a la derecha para comparar). */
    var corrigiendo by remember { mutableStateOf<Channel?>(null) }
    var playerView by remember { mutableStateOf<androidx.media3.ui.PlayerView?>(null) }
    // La tele a la velocidad del canal (50 cuadros en los de Europa), si en la tele está «Siempre» (ver AjusteCuadros).
    LaunchedEffect(current?.id, playerView) {
        playerView?.let { com.fitotv.player.AjusteCuadros.seguir(context, player, it) }
    }
    // Los subtítulos con el estilo del perfil (no el de la tele). Mientras eliges el estilo, solo se ve la muestra.
    LaunchedEffect(playerView, subPrefs, estiloAbierto) {
        playerView?.subtitleView?.let {
            com.fitotv.player.EstiloSubs.aplicar(it, subPrefs)
            it.visibility = if (estiloAbierto) android.view.View.INVISIBLE else android.view.View.VISIBLE
        }
    }
    // «Un renglón cuando quepa»: después de que el video pone el subtítulo, se pone el mismo ya junto.
    DisposableEffect(playerView, subPrefs.subJuntar, subPrefs.subTam) {
        val vista = playerView
        if (vista == null || !subPrefs.subJuntar) return@DisposableEffect onDispose { }
        val tam = com.fitotv.player.EstiloSubs.tamDe(subPrefs)
        val oyente = object : Player.Listener {
            override fun onCues(cueGroup: androidx.media3.common.text.CueGroup) {
                val sv = vista.subtitleView ?: return
                val juntos = com.fitotv.player.EstiloSubs.juntar(cueGroup.cues, tam)
                sv.setCues(juntos)
                sv.post { if (player.exo.currentCues === cueGroup) sv.setCues(juntos) }
            }
        }
        player.exo.addListener(oyente)
        onDispose { player.exo.removeListener(oyente) }
    }
    var attempts by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    /** Canal al que ya se le buscó su dirección nueva (una vez por canal). */
    var healedFor by remember(s) { mutableStateOf<String?>(null) }
    val audioOpts = remember(tracks) { trackOptions(tracks, C.TRACK_TYPE_AUDIO) }
    val textOpts = remember(tracks) { trackOptions(tracks, C.TRACK_TYPE_TEXT) }
    val hasOptions = audioOpts.size > 1 || textOpts.isNotEmpty()
    val maxScreens = vm.activeList(d)?.maxScreens ?: 0
    /** La cuenta con límite contestó que ya no hay lugar: el aviso, sin reintentos solos. */
    var limite by remember { mutableStateOf(false) }
    /** En el aviso: 0 «Volver», 1 «Intentar de nuevo». */
    var limiteBoton by remember { mutableIntStateOf(0) }
    /** Ya se abrió un canal en esta pantalla (los siguientes son cambios de canal). */
    var opened by remember { mutableStateOf(false) }
    /** Cuándo se soltó el canal anterior al cambiar (el proveedor tarda un poco en notarlo). */
    var releasedAt by remember { mutableLongStateOf(0L) }
    var limitRetried by remember { mutableStateOf(false) }
    var limitExtra by remember { mutableIntStateOf(0) }
    /** La fuente no dejó entrar: ya se revisó si Fito cambió los datos de acceso (una vez por video). */
    var credsRetried by remember { mutableStateOf(false) }
    /** La Fuente contestó 404: ya se revisaron sus datos, su lista y las otras teles (una vez por canal). */
    var fuente404 by remember { mutableStateOf(false) }
    /** En el aviso: en qué teles se está viendo (lo dice el portal). */
    var viendoEn by remember { mutableStateOf<List<com.fitotv.data.TeleViendo>>(emptyList()) }

    // El idioma y los subtítulos que eligió este perfil se usan en todas sus películas y series.
    LaunchedEffect(Unit) {
        val st = vm.trackPrefs()
        player.exo.trackSelectionParameters = player.exo.trackSelectionParameters.buildUpon().apply {
            if (st.audioLang.isNotBlank()) setPreferredAudioLanguage(st.audioLang)
            when {
                st.subLang == "off" -> setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                st.subLang.isNotBlank() -> setPreferredTextLanguage(st.subLang)
            }
        }.build()
    }

    fun chooseAudio(o: TrackOption) {
        player.exo.trackSelectionParameters = player.exo.trackSelectionParameters.buildUpon()
            .setOverrideForType(TrackSelectionOverride(o.group.mediaTrackGroup, o.index))
            .setPreferredAudioLanguage(o.format.language)
            .build()
        vm.setTrackPrefs(audioLang = o.format.language ?: "")
    }

    fun chooseText(o: TrackOption?) {
        val b = player.exo.trackSelectionParameters.buildUpon()
        if (o == null) {
            b.clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            vm.setTrackPrefs(subLang = "off")
        } else {
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .setOverrideForType(TrackSelectionOverride(o.group.mediaTrackGroup, o.index))
                .setPreferredTextLanguage(o.format.language)
            vm.setTrackPrefs(subLang = o.format.language ?: "")
        }
        player.exo.trackSelectionParameters = b.build()
    }

    /** El episodio que sigue a [ch] en la serie que se está viendo (si hay). */
    fun siguienteDe(ch: Channel): Channel? {
        if (ch.kind != ContentKind.SERIES) return null
        val i = zap.indexOfFirst { it.id == ch.id }
        return if (i >= 0) zap.getOrNull(i + 1) else null
    }

    /** Se pasa al siguiente episodio: este cuenta como visto y el siguiente queda en «Sigue viendo». */
    fun terminarEpisodio() {
        val ch = current ?: return
        val dur = player.exo.duration
        if (ch.kind != ContentKind.LIVE && dur > 0) vm.recordRecent(ch, dur, dur, siguiente = siguienteDe(ch))
    }

    fun saveProgress() {
        val ch = current ?: return
        if (ch.kind == ContentKind.LIVE) return
        val pos = player.exo.currentPosition
        val dur = player.exo.duration
        if (dur > 0 && pos > 5_000) vm.recordRecent(ch, pos, dur, siguiente = siguienteDe(ch))
    }

    /** Guarda cómo se ve el canal ahora, para su cuadro en "Viste hace poco". */
    fun snapshot() {
        val ch = current ?: return
        if (ch.kind == ContentKind.LIVE && playing) com.fitotv.player.Frames.capture(playerView, context, ch.id)
    }

    fun exit() {
        snapshot()
        saveProgress()
        vm.flushData()
        vm.back()
    }

    /**
     * El aviso de reproducciones: sin reintentos solos. [lista] es lo que dijo el portal (en qué teles se
     * está viendo); si el aviso vino de la fuente, se le pregunta al portal.
     */
    fun mostrarLimite(lista: List<com.fitotv.data.TeleViendo>?) {
        buffering = false
        retried = true
        retryAt = 0L
        limiteBoton = 0
        limite = true
        error = LIMIT_TITLE
        viendoEn = lista.orEmpty()
        if (lista == null) scope.launch { viendoEn = vm.otrasTelesViendo() }
    }

    /** Desde el aviso de pantallas: un intento más, solo porque lo pediste (primero se pregunta al portal). */
    fun retryLimit() {
        val ch = current ?: return
        scope.launch {
            val r = vm.pedirReproduccion(ch)
            if (r is com.fitotv.data.Reproduccion.Lleno) {
                viendoEn = r.viendo
                return@launch
            }
            vm.latidos(ch)
            limite = false
            error = null
            retried = true
            attempts = 0
            buffering = true
            player.play(ch, if (ch.kind != ContentKind.LIVE) player.exo.currentPosition else 0L)
        }
    }

    fun bumpInfo() {
        showInfo = true
        infoKey += 1
    }

    /**
     * Los canales en el orden en que se ven en TV (el grupo donde estás, ya acomodado), no en el que tenían
     * al abrir el canal ni por número. Si el canal no está en ese grupo (lo abriste desde Recientes o con su
     * número), los de la lista con la que se abrió.
     */
    fun ordenDeLista(desde: Channel?): List<Channel> {
        if (desde == null || desde.kind != ContentKind.LIVE) return zap
        val grupo = vm.channelsOf(vm.selectedGroup)
        return if (grupo.any { it.id == desde.id || it.name == desde.name }) grupo else zap.ifEmpty { grupo }
    }

    /**
     * ▲ ▼ en un canal: consulta el canal de arriba o de abajo SIN cambiar la señal (no se abre nada, no ocupa
     * otra pantalla de la cuenta). La info muestra el consultado; OK cambia a él y Atrás (o esperar) regresa.
     */
    var consulta by remember { mutableStateOf<Channel?>(null) }
    // Hacia dónde se movió la última vez con ▲ ▼ / CH: la tarjeta gira siempre para ese lado (antes dependía del
    // número del canal, y como la lista va en su orden y no por número, a veces giraba al revés).
    var haciaAbajo by remember { mutableStateOf(true) }
    fun consultar(delta: Int) {
        haciaAbajo = delta > 0
        val ch = current ?: return
        // El mismo orden que dicen las flechitas de abajo (y que la guía de TV): antes la consulta usaba la lista
        // con la que se abrió el canal y las flechitas el orden del grupo, y saltaba a uno distinto del anunciado.
        val pool = ordenDeLista(ch).ifEmpty { vm.channelsOf(vm.selectedGroup) }
        if (pool.size < 2) return
        val base = consulta ?: ch
        val idx = pool.indexOfFirst { it.id == base.id }.takeIf { it >= 0 }
            ?: pool.indexOfFirst { it.name == base.name }.coerceAtLeast(0)
        val otro = pool[(idx + delta + pool.size) % pool.size]
        consulta = otro.takeIf { it.id != ch.id }
        consulta?.let { vm.wantEpg(it) }
        vm.sounds.play(Sfx.TICK)
    }

    /** El canal al que lleva ▲ (-1) o ▼ (+1) desde [desde], en el mismo orden que la consulta. */
    fun vecinoDe(desde: Channel?, delta: Int): Channel? {
        val pool = ordenDeLista(desde).ifEmpty { vm.channelsOf(vm.selectedGroup) }
        if (desde == null || pool.size < 2) return null
        val idx = pool.indexOfFirst { it.id == desde.id }.takeIf { it >= 0 }
            ?: pool.indexOfFirst { it.name == desde.name }.takeIf { it >= 0 } ?: return null
        return pool[(idx + delta + pool.size) % pool.size]
    }

    fun zapBy(delta: Int) {
        haciaAbajo = delta > 0
        val ch = current ?: return
        val pool = ordenDeLista(ch).ifEmpty { vm.channelsOf(vm.selectedGroup) }
        if (pool.size < 2) return
        // Si el canal cambió de dirección (y de id) al actualizarse la lista, se ubica por su nombre.
        val idx = pool.indexOfFirst { it.id == ch.id }.takeIf { it >= 0 }
            ?: pool.indexOfFirst { it.name == ch.name }.coerceAtLeast(0)
        snapshot()
        current = pool[(idx + delta + pool.size) % pool.size]
        vm.sounds.play(Sfx.TICK)
    }

    // Versión de lanzamiento: el portal de Fito ve qué tele está viendo qué (y la tele sabe si se acabó su acceso).
    LaunchedEffect(current?.id) { vm.watching(current?.name) }
    DisposableEffect(Unit) { onDispose { vm.watching(null) } }

    // Botón Inicio, reposo u otra app encima: se guarda dónde ibas, se sube y la conexión se suelta
    // (la suelta SegundoPlano). Al volver, la película queda en pausa ahí mismo y el canal se reabre.
    val onBackground = androidx.compose.runtime.rememberUpdatedState {
        snapshot()
        saveProgress()
        vm.flushData()
        vm.watching(null)
        vm.terminarReproduccion()
    }
    val onForeground = androidx.compose.runtime.rememberUpdatedState {
        vm.watching(current?.name)
        bumpInfo()
        // Algo de la fuente de la cuenta: antes de volver a abrirlo se pregunta si sigue habiendo lugar.
        if (com.fitotv.player.SegundoPlano.esperaPermiso(player)) {
            val ch = current
            scope.launch {
                val r = if (ch != null) vm.pedirReproduccion(ch) else com.fitotv.data.Reproduccion.Si
                if (r is com.fitotv.data.Reproduccion.Lleno) {
                    com.fitotv.player.SegundoPlano.descartar(player)
                    player.stop()
                    mostrarLimite(r.viendo)
                } else {
                    com.fitotv.player.SegundoPlano.reanudar(player)
                    ch?.let { vm.latidos(it) }
                }
            }
        }
    }
    DisposableEffect(Unit) {
        val l = object : com.fitotv.player.SegundoPlano.Listener {
            override fun alIrse() = onBackground.value()
            override fun alVolver() = onForeground.value()
        }
        com.fitotv.player.SegundoPlano.listen(l)
        onDispose { com.fitotv.player.SegundoPlano.unlisten(l) }
    }

    DisposableEffect(Unit) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING || retryAt > 0
                if (state == Player.STATE_READY) {
                    error = null
                    attempts = 0
                }
                if (state == Player.STATE_ENDED) {
                    val ch = current
                    // Un canal en vivo no se termina: el proveedor cortó la conexión (en el Fire Stick de Fito,
                    // a los ~2 minutos la imagen y el sonido se quedaban parados). Se vuelve a conectar solo;
                    // si se corta muy seguido (5 veces en menos de 30 s entre una y otra), se avisa (1.0.49).
                    if (ch != null && ch.kind == ContentKind.LIVE) {
                        val ahora = System.currentTimeMillis()
                        cortes = if (ahora - ultimoCorte < 30_000L) cortes + 1 else 1
                        ultimoCorte = ahora
                        if (cortes <= 4) {
                            android.util.Log.i("FitoVideo", "canal=${ch.name}: el proveedor cortó la transmisión; se vuelve a conectar ($cortes)")
                            buffering = true
                            retryAt = ahora + 600L
                        } else {
                            buffering = false
                            errorDatos = "La transmisión se cortó $cortes veces seguidas · FitoTV ${com.fitotv.BuildConfig.VERSION_NAME} · ${android.os.Build.MODEL}"
                            error = "La transmisión de este canal se corta a cada rato. Puede estar fallando en tu proveedor."
                        }
                    }
                    if (ch != null && ch.kind != ContentKind.LIVE) {
                        val dur = player.exo.duration
                        vm.recordRecent(ch, dur, dur)
                        // En series sigue el próximo episodio de la temporada.
                        val idx = zap.indexOfFirst { it.id == ch.id }
                        val next = if (ch.kind == ContentKind.SERIES && idx >= 0) zap.getOrNull(idx + 1) else null
                        if (next != null) current = next else vm.back()
                    }
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }

            override fun onTracksChanged(t: Tracks) {
                tracks = t
            }

            override fun onPlayerError(e: PlaybackException) {
                if (player.recoverAudio(e)) return
                val code = httpCode(e)
                val ch = current
                // Cuenta con límite de pantallas que contesta que ya no hay lugar: un solo intento y el
                // aviso. Insistir solo ocupa al proveedor (y no es que el link esté roto: no se avisa al portal).
                if (ch != null && code in com.fitotv.player.Conexiones.CODIGOS_LIMITE && com.fitotv.player.Conexiones.limitada(ch.url)) {
                    // Fuente de la cuenta que dice «no te conozco»: quizá Fito renovó la contraseña y esta tele
                    // todavía no se entera. Se le pregunta al portal y, si cambió, se abre otra vez con la nueva.
                    if ((code == 401 || code == 403) && !credsRetried && vm.esDeLaFuente(ch)) {
                        credsRetried = true
                        buffering = true
                        scope.launch {
                            if (vm.refrescarFuente() && current?.id == ch.id) {
                                android.util.Log.i("FitoConexiones", "la fuente no dejó entrar (HTTP $code): el portal tenía datos nuevos, otro intento")
                                player.play(ch, if (ch.kind != ContentKind.LIVE) player.exo.currentPosition else 0L)
                            } else if (current?.id == ch.id) onPlayerError(e)
                        }
                        return
                    }
                    // Recién se soltó el canal anterior: el proveedor puede seguir contándolo un momento.
                    // Un solo reintento callado antes del aviso (solo en ese caso).
                    if (!limitRetried && System.currentTimeMillis() - releasedAt < 6_000L) {
                        limitRetried = true
                        buffering = true
                        android.util.Log.i("FitoConexiones", "el proveedor no dejó abrir (HTTP $code) justo después de cambiar: un reintento en 2.5 s")
                        retryAt = System.currentTimeMillis() + 2_500L
                        return
                    }
                    // Si el portal dice que en la cuenta sí hay lugar, es el proveedor que todavía cuenta una
                    // conexión que ya se soltó (de esta tele o de otra que cambió de canal): un par de intentos
                    // callados más antes de avisar.
                    if (limitExtra < 2) {
                        limitExtra += 1
                        buffering = true
                        scope.launch {
                            val otras = vm.otrasTelesViendo()
                            val max = com.fitotv.player.Conexiones.maximo
                            if (current?.id != ch.id) return@launch
                            if (max > 0 && otras.size < max) {
                                android.util.Log.i("FitoConexiones", "el proveedor no dejó abrir (HTTP $code) pero el portal dice que hay lugar (${otras.size}/$max): otro intento en 3 s")
                                retryAt = System.currentTimeMillis() + 3_000L
                            } else {
                                limitExtra = 2
                                onPlayerError(e)
                            }
                        }
                        return
                    }
                    android.util.Log.i("FitoConexiones", "el proveedor no dejó abrir (HTTP $code): aviso de pantallas")
                    // No se está viendo: el lugar que apartó esta tele en el portal se suelta.
                    vm.terminarReproduccion()
                    mostrarLimite(null)
                    // Si en realidad la cuenta venció o está suspendida, se dice eso en lugar del aviso.
                    scope.launch {
                        if (vm.cuentaActiva() == false && limite && current?.id == ch.id) {
                            limite = false
                            error = "Tu proveedor dice que la cuenta está vencida o suspendida."
                        }
                    }
                    return
                }
                // La Fuente contesta 404 («no existe») también cuando los datos de acceso que tiene la tele
                // no son los vigentes, cuando el proveedor le cambió el número al canal o cuando la cuenta
                // está ocupada en otra tele. Se revisa todo eso al momento (sin esperas) y una sola vez.
                if (ch != null && code == 404 && vm.esDeLaFuente(ch)) {
                    if (!fuente404) {
                        fuente404 = true
                        buffering = true
                        val pos = if (ch.kind != ContentKind.LIVE) player.exo.currentPosition else 0L
                        scope.launch {
                            if (vm.refrescarFuente() && current?.id == ch.id) {
                                android.util.Log.i("FitoConexiones", "la fuente contestó 404: el portal tenía datos nuevos, otro intento")
                                player.play(ch, pos)
                                return@launch
                            }
                            val nuevo = vm.canalFuenteAlDia(ch)
                            if (current?.id != ch.id) return@launch
                            if (nuevo != null) {
                                android.util.Log.i("FitoConexiones", "la fuente contestó 404: el canal cambió de dirección, se abre la nueva")
                                current = nuevo
                                if (nuevo.id == ch.id) player.play(nuevo, 0L)
                                return@launch
                            }
                            val otras = vm.otrasTelesViendo()
                            if (current?.id != ch.id) return@launch
                            // Solo si las otras teles ya ocupan todas las pantallas de la cuenta (con 3, dos
                            // viendo no es motivo de aviso).
                            val max = com.fitotv.player.Conexiones.maximo
                            if (max > 0 && otras.size >= max) {
                                android.util.Log.i("FitoConexiones", "la fuente contestó 404 con ${otras.size} teles viendo: aviso de pantallas")
                                vm.terminarReproduccion()
                                mostrarLimite(otras)
                                return@launch
                            }
                            android.util.Log.i("FitoConexiones", "la fuente contestó 404: otro intento ya mismo")
                            player.play(ch, pos)
                        }
                        return
                    }
                    // Ya se revisó todo: el aviso, sin más esperas.
                    buffering = false
                    errorDatos = player.datosDelError(e)
                    error = "Tu Fuente Autorizada no abrió este canal."
                    return
                }
                // La dirección del canal ya no sirve (las listas gratis la cambian seguido): antes de
                // reintentar, se vuelve a bajar la lista y, si el canal tiene dirección nueva, se usa esa.
                if (ch != null && ch.kind == ContentKind.LIVE && healedFor != ch.name && healable(e, code)) {
                    healedFor = ch.name
                    buffering = true
                    scope.launch {
                        val fresh = vm.freshChannel(ch)
                        if (current?.id != ch.id) return@launch
                        if (fresh != null) current = fresh
                        else onPlayerError(e)
                    }
                    return
                }
                // Reintentos callados (hasta 3). Si el servidor dice que van demasiados pedidos (429), se
                // espera lo que pida, sin insistir.
                if (attempts < 3 && retryable(e)) {
                    attempts += 1
                    buffering = true
                    val wait = if (code == 429) {
                        ch?.let { com.fitotv.player.Cooldown.start(it.url, com.fitotv.player.Cooldown.waitMs(e)) }
                        maxOf(ch?.let { com.fitotv.player.Cooldown.left(it.url) } ?: 0L, 4_000L * attempts)
                    } else 1_500L * attempts
                    retryAt = System.currentTimeMillis() + wait
                    return
                }
                // Si falló el decodificador de video de la tele, una vez con el de FitoTV antes del aviso.
                // Si el canal no se pudo leer como venía (.ts que es HLS o al revés), una vez con el otro.
                if (player.recoverVideo(e) || player.recoverFormato(e)) {
                    buffering = true
                    return
                }
                buffering = false
                errorDatos = player.datosDelError(e)
                error = describe(e, maxScreens).let { if (current?.kind != null && current?.kind != ContentKind.LIVE) paraVideo(it) else it }
                    .let { m -> current?.let { if (com.fitotv.data.CatalogoFito.esDelCatalogo(it)) paraPortal(m) else m } ?: m }
                // Si no se pudo leer, se pregunta al servidor qué manda (para la foto).
                if (e.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
                    e.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED) {
                    val id = ch?.id
                    scope.launch {
                        val sondeo = player.sondear()
                        if (sondeo.isNotEmpty() && error != null && current?.id == id) errorDatos = (errorDatos ?: "") + "\n" + sondeo
                    }
                }
                // Si fue el servidor del video (404, 403…), el portal se entera de que ese link falló.
                ch?.let { vm.avisarSenal(it, ok = false, codigo = code) }
            }
        }
        player.exo.addListener(listener)
        onDispose {
            saveProgress()
            vm.flushData()
            vm.terminarReproduccion()
            player.exo.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(current?.id) {
        val stored = current ?: return@LaunchedEffect
        // Si la lista se actualizó, el canal se abre con su dirección vigente.
        val ch = vm.latest(stored)
        if (ch.id != stored.id) {
            current = ch
            return@LaunchedEffect
        }
        error = null
        limite = false
        limitRetried = false
        limitExtra = 0
        credsRetried = false
        fuente404 = false
        retried = false
        attempts = 0
        retryAt = 0L
        tracks = Tracks.EMPTY
        buffering = true
        if (opened) {
            // Cambio de canal: el anterior se suelta ya y el nuevo se abre solo si te quedas en él
            // un momento. Así, al pasar rápido por varios, la cuenta nunca tiene más de uno abierto.
            player.stop()
            releasedAt = System.currentTimeMillis()
            bumpInfo()
            delay(ZAP_WAIT_MS)
        }
        opened = true
        if (useHanded && ch.id == s.channelId) {
            useHanded = false
            // Ya venía conectado (vista previa o la película de fondo): igual se aparta su lugar en el portal.
            if (vm.esDeLaFuente(ch)) {
                val r = vm.pedirReproduccion(ch)
                if (current?.id != ch.id) return@LaunchedEffect
                if (r is com.fitotv.data.Reproduccion.Lleno) {
                    player.stop()
                    if (ch.kind == ContentKind.LIVE) vm.recordRecent(ch)
                    mostrarLimite(r.viendo)
                    return@LaunchedEffect
                }
                vm.latidos(ch)
            }
            android.util.Log.i("FitoDetalle", "sigue en ${player.exo.currentPosition / 1000} s (sin empezar de nuevo)")
            buffering = player.exo.playbackState == Player.STATE_BUFFERING
            playing = player.exo.isPlaying
            tracks = player.exo.currentTracks
            player.exo.playWhenReady = true
            if (ch.kind == ContentKind.LIVE) vm.recordRecent(ch)
            bumpInfo()
            return@LaunchedEffect
        }
        val start = if (ch.id == s.channelId) s.resumeMs else 0L
        if (ch.kind != ContentKind.LIVE) android.util.Log.i("FitoDetalle", "abre ${ch.id} en ${(if (start > 30_000) start - 3_000 else 0L) / 1000} s")
        // Si ese servidor pidió descansar (429), se espera lo que falta en lugar de que lo rechace otra vez.
        val rest = com.fitotv.player.Cooldown.left(ch.url)
        if (rest > 0) delay(rest)
        // Fuente de la cuenta: primero se pregunta al portal si hay lugar. Si no, el aviso y no se abre nada.
        if (vm.esDeLaFuente(ch)) {
            // Sin usuario y contraseña a la mano el proveedor contesta «no existe»: se piden antes de abrir.
            vm.asegurarFuente()
            if (current?.id != ch.id) return@LaunchedEffect
            val r = vm.pedirReproduccion(ch)
            if (current?.id != ch.id) return@LaunchedEffect
            if (r is com.fitotv.data.Reproduccion.Lleno) {
                if (ch.kind == ContentKind.LIVE) vm.recordRecent(ch)
                mostrarLimite(r.viendo)
                return@LaunchedEffect
            }
            vm.latidos(ch)
        }
        player.play(ch, if (start > 30_000) start - 3_000 else 0L)
        if (ch.kind == ContentKind.LIVE) vm.recordRecent(ch)
        bumpInfo()
    }

    // Si se ve bien unos segundos, la tele le avisa al portal que ese link sirve.
    LaunchedEffect(current?.id, playing) {
        val ch = current ?: return@LaunchedEffect
        if (!playing) return@LaunchedEffect
        delay(8_000)
        if (player.exo.isPlaying) vm.avisarSenal(ch, ok = true)
    }

    // Mientras ves un canal se guarda de vez en cuando cómo se ve (para "Viste hace poco").
    LaunchedEffect(current?.id, playing) {
        val ch = current ?: return@LaunchedEffect
        if (ch.kind != ContentKind.LIVE || !playing) return@LaunchedEffect
        delay(6_000)
        while (true) {
            com.fitotv.player.Frames.capture(playerView, context, ch.id)
            delay(60_000)
        }
    }

    // Imagen congelada con el sonido corriendo (Fire Stick con fuentes autenticadas): si en 3 s no se
    // muestra ningún cuadro nuevo mientras suena, se prueba el siguiente arreglo (cuadros por AUD y luego
    // el decodificador de FitoTV). Cuando la imagen ya se mueve, la tele recuerda ese arreglo para ese
    // proveedor y la próxima vez abre así directo. El recuadro de datos se queda un minuto (1.0.49).
    LaunchedEffect(current?.id) {
        datosVideo = null
        val ch = current ?: return@LaunchedEffect
        if (ch.kind != ContentKind.LIVE) return@LaunchedEffect
        var ultimo = -1
        var quietos = 0
        var moviendo = 0
        var historia = ""
        var ultimoAviso = 0L
        var porConfirmar = false
        var mejor = 0
        while (true) {
            delay(1_000)
            val ahora = player.cuadrosMostrados()
            val congelada = player.exo.isPlaying && player.traeVideo() && ahora == ultimo
            val mueve = player.exo.isPlaying && ahora > ultimo && ultimo >= 0
            quietos = if (congelada) quietos + 1 else 0
            moviendo = if (mueve) moviendo + 1 else 0
            if (com.fitotv.BuildConfig.DEBUG) {
                android.util.Log.d("FitoVideo", "vigilando ${ch.name}: suena=${player.exo.isPlaying} estado=${player.exo.playbackState} video=${player.traeVideo()} mostrados=$ahora quietos=$quietos")
            }
            ultimo = ahora
            if (ahora > mejor) mejor = ahora
            // Congelada desde el arranque: a los 2 s ya se prueba el arreglo (así tarda menos la primera vez).
            if (quietos >= (if (mejor >= 50) 3 else 2)) {
                val antes = player.datosDelVideo()
                android.util.Log.w("FitoVideo", "imagen detenida en ${ch.name}\n$antes")
                historia += "\n\nImagen detenida\n$antes"
                if (mejor >= 50) {
                    // Ya se veía bien y se paró (la señal brincó o se atoró): solo se vuelve a conectar,
                    // sin cambiar de decodificador ni guardar nada.
                    player.reabrir()
                    historia += "\nYa se veía bien: se vuelve a conectar."
                    porConfirmar = false
                } else {
                    // Se congeló desde el arranque: el siguiente arreglo (y se guarda si funciona).
                    val paso = player.siguientePaso()
                    historia += if (paso != null) "\nProbando: $paso…" else "\nYa no hay más que probar."
                    porConfirmar = paso != null
                }
                mejor = 0
                quietos = 0
                moviendo = 0
                ultimo = -1
                ultimoAviso = System.currentTimeMillis()
            } else if (porConfirmar && moviendo >= 6) {
                // Ya se mueve con lo último que se probó: esa tele abre así a ese proveedor desde el inicio.
                player.recordarModo()
                historia += "\n\nLa imagen ya se mueve. La próxima vez abre así directo."
                porConfirmar = false
                ultimoAviso = System.currentTimeMillis()
            }
            if (ultimoAviso > 0 && !verDatos) {
                if (System.currentTimeMillis() - ultimoAviso < 60_000) {
                    datosVideo = historia.trim() + "\n\nAhora\n" + player.datosDelVideo()
                } else {
                    datosVideo = null
                    ultimoAviso = 0L
                    historia = ""
                }
            }
        }
    }

    // Datos del video a pedido (⏩ o ⏪, o OK presionado un rato): se actualizan cada segundo durante un minuto.
    LaunchedEffect(verDatos, current?.id) {
        if (!verDatos) {
            if (datosVideo?.startsWith("Datos del video") == true) datosVideo = null
            return@LaunchedEffect
        }
        repeat(60) {
            datosVideo = "Datos del video\n" + player.datosDelVideo()
            delay(1_000)
        }
        verDatos = false
        datosVideo = null
    }

    // La barra de información se esconde sola (en canales) para no tapar.
    LaunchedEffect(showInfo, infoKey, playing) {
        if (showInfo && (!isVod || playing)) {
            delay(6_000)
            showInfo = false
        }
        if (!showInfo) { fila = 1; sel = if (isVod) 1 else 0; consulta = null }
    }
    // Cambiaste de canal (con OK, CH± o un número): ya no hay nada consultado.
    LaunchedEffect(current?.id) { consulta = null }
    LaunchedEffect(salto) {
        if (salto != 0) {
            delay(1_300)
            salto = 0
        }
    }

    // Avance de películas y series.
    LaunchedEffect(current?.id) {
        var ticks = 0
        while (true) {
            position = player.exo.currentPosition
            duration = player.exo.duration.coerceAtLeast(0L)
            delay(500)
            ticks += 1
            if (ticks % 30 == 0 && player.exo.isPlaying) saveProgress()
        }
    }

    // Reintento callado: mientras tanto se ve el círculo de carga, no un error.
    LaunchedEffect(retryAt) {
        if (retryAt <= 0) return@LaunchedEffect
        delay((retryAt - System.currentTimeMillis()).coerceAtLeast(0))
        retryAt = 0L
        val ch = current ?: return@LaunchedEffect
        val pos = if (ch.kind != ContentKind.LIVE) player.exo.currentPosition else 0L
        player.play(ch, pos)
    }

    // Un reintento automático si el canal falla sin haber reintentado antes (nunca más de 3 en total).
    LaunchedEffect(error) {
        val ch = current
        if (error != null && !retried && !limite && attempts == 0 && ch != null) {
            delay(2_500)
            retried = true
            player.play(ch)
        }
    }

    // Saltar a un canal tecleando su número.
    LaunchedEffect(digits) {
        if (digits.isNotEmpty()) {
            delay(1_600)
            val n = digits.toIntOrNull()
            val target = vm.lib.live.firstOrNull { it.num == n }
            if (target != null) current = target else vm.sounds.play(Sfx.BACK)
            digits = ""
        }
    }

    LaunchedEffect(Unit) {
        delay(60)
        runCatching { fr.requestFocus() }
    }

    // ----- Controles nuevos -----
    val esSerie = current?.kind == ContentKind.SERIES
    val episodiosLista = if (esSerie) zap else emptyList()
    val idxActual = episodiosLista.indexOfFirst { it.id == current?.id }
    val siguienteEp = if (idxActual >= 0) episodiosLista.getOrNull(idxActual + 1) else null
    val botonesVivo = buildList {
        add(BotonOsd.GUIA); if (hasOptions) add(BotonOsd.IDIOMA); add(BotonOsd.FAVORITO)
        if (current?.let { vm.canFixGuide(it) } == true) add(BotonOsd.CORREGIR)
    }
    val botonesVod = buildList {
        if (esSerie && episodiosLista.size > 1) add(BotonOsd.EPISODIOS)
        if (hasOptions) add(BotonOsd.IDIOMA)
        if (siguienteEp != null) add(BotonOsd.SIGUIENTE)
        if (!esSerie) add(BotonOsd.INICIO)
    }
    fun cerrarCorregir() {
        corrigiendo = null
        vm.guideFixClosed()
        runCatching { fr.requestFocus() }
        bumpInfo()
    }
    fun abrirLateral(pestana: Int = 0) {
        snapshot()
        consulta = null
        pestanaLateral = pestana
        prevPanel = true
        showInfo = false
    }
    fun usarBoton(b: BotonOsd) {
        when (b) {
            BotonOsd.GUIA -> abrirLateral(0)
            BotonOsd.CORREGIR -> current?.let { c ->
                consulta = null
                showInfo = false
                corrigiendo = c
            }
            BotonOsd.IDIOMA -> panel = true
            BotonOsd.FAVORITO -> current?.let { c ->
                vm.toggleFavorite(c.id)
                vm.toast = com.fitotv.ui.Toast(
                    if (vm.isFavorite(c.id)) "Agregaste ${c.nombreVisible} a Favoritos" else "Quitaste ${c.nombreVisible} de Favoritos",
                    if (vm.isFavorite(c.id)) "Lo encuentras en el grupo Favoritos." else "Ya no sale en el grupo Favoritos.",
                )
                bumpInfo()
            }
            BotonOsd.EPISODIOS -> {
                selEp = idxActual.coerceAtLeast(0)
                episodiosAbierto = true
                showInfo = false
            }
            BotonOsd.SIGUIENTE -> siguienteEp?.let {
                // Le diste «Siguiente» en los últimos 5 minutos: ahí empiezan los créditos de esta serie.
                val falta = if (player.exo.duration > 0) player.exo.duration - player.exo.currentPosition else -1L
                if (falta in 15_000..300_000) vm.aprenderCreditos(it.seriesId.ifBlank { current?.seriesId.orEmpty() }, falta)
                terminarEpisodio()
                snapshot(); current = it
            }
            BotonOsd.INICIO -> { player.exo.seekTo(0); bumpInfo() }
        }
    }
    // Al final de un episodio: el siguiente con cuenta regresiva de 8 segundos.
    val restante = if (duration > 0) duration - position else Long.MAX_VALUE
    // Sale antes de los créditos: lo aprendido de esta serie o una estimación por la duración.
    val serieClave = current?.seriesId.orEmpty()
    val antesDelFinal = if (duration > 0) vm.creditosAntes(serieClave, duration) else 20_000L
    // En los últimos minutos se revisa cada 2 s si la imagen ya pasó a los créditos (letras sobre negro):
    // en cuanto se ve dos veces seguidas, sale el aviso, y la serie aprende cuándo empiezan.
    val buscarCreditos = isVod && siguienteEp != null && duration > 5 * 60_000 && creditosVistos != current?.id &&
        creditos != current?.id && restante in 15_000..minOf(duration / 5, 12 * 60_000L) && error == null
    LaunchedEffect(buscarCreditos, current?.id) {
        if (!buscarCreditos) return@LaunchedEffect
        var seguidas = 0
        while (true) {
            delay(2_000)
            if (!player.exo.isPlaying) continue
            val si = com.fitotv.player.Frames.pareceCreditos(playerView) ?: continue
            seguidas = if (si) seguidas + 1 else 0
            if (seguidas >= 3) {
                val falta = player.exo.duration - player.exo.currentPosition
                android.util.Log.i("FitoCreditos", "empezaron los créditos a ${falta / 1000} s del final")
                vm.aprenderCreditos(serieClave, falta + 4_000)
                creditosVistos = current?.id
                return@LaunchedEffect
            }
        }
    }
    val mostrarSig = isVod && siguienteEp != null && duration > 60_000 && restante > 0 &&
        (restante <= antesDelFinal || creditosVistos == current?.id) && creditos != current?.id && error == null
    LaunchedEffect(mostrarSig, current?.id) {
        if (!mostrarSig) {
            cuentaSig = -1
            return@LaunchedEffect
        }
        selSig = 0
        cuentaSig = 10
        while (cuentaSig > 0) {
            delay(1_000)
            if (cuentaSig < 0) return@LaunchedEffect
            // Mientras estés sobre «Ver créditos», la cuenta se detiene.
            if (selSig == 0) cuentaSig -= 1
        }
        siguienteEp?.let { terminarEpisodio(); snapshot(); current = it }
        cuentaSig = -1
    }

    BackHandler {
        when {
            limite -> exit()
            corrigiendo != null -> cerrarCorregir()
            prevPanel -> {
                prevPanel = false
                runCatching { fr.requestFocus() }
            }
            panel && estiloAbierto -> {
                estiloAbierto = false
                volvioDeEstilo = true
            }
            panel -> {
                panel = false
                runCatching { fr.requestFocus() }
            }
            digits.isNotEmpty() -> digits = ""
            episodiosAbierto -> episodiosAbierto = false
            cuentaSig >= 0 -> {
                creditos = current?.id
                cuentaSig = -1
                // Lo quitaste sin que se vieran los créditos: todavía no empezaban. La próxima vez, más tarde.
                if (creditosVistos != current?.id && restante in 1..600_000) vm.aprenderCreditos(serieClave, (restante - 10_000).coerceAtLeast(15_000))
            }
            consulta != null -> consulta = null
            showInfo && !isVod -> showInfo = false
            showInfo && isVod && playing -> showInfo = false
            else -> exit()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(fr)
            .focusable()
            .onPreviewKeyEvent { e ->
                val code = e.nativeKeyEvent.keyCode
                // Con el panel de idioma abierto, las flechas y OK son del panel; Atrás lo cierra
                // (se atiende aquí, al soltar la tecla, para que el primer Atrás no se pierda).
                // «Corregir guía» se maneja solo (sus flechas, OK y su Atrás).
                if (corrigiendo != null) return@onPreviewKeyEvent false
                if (prevPanel) {
                    // ◀ Guía y ▶ Recientes (al apretar, así el ◀ que abrió el panel no hace nada más al
                    // soltarse). Atrás se atiende al soltar la tecla, para que no se pierda.
                    when (code) {
                        AndroidKey.KEYCODE_BACK, AndroidKey.KEYCODE_ESCAPE -> if (e.type == KeyEventType.KeyUp) {
                            prevPanel = false
                            runCatching { fr.requestFocus() }
                        }
                        AndroidKey.KEYCODE_DPAD_LEFT -> if (e.type == KeyEventType.KeyDown && pestanaLateral != 0) {
                            pestanaLateral = 0; vm.sounds.play(Sfx.TICK)
                        }
                        AndroidKey.KEYCODE_DPAD_RIGHT -> if (e.type == KeyEventType.KeyDown && pestanaLateral != 1 && vm.liveHistory(8).any { it.first.id != current?.id }) {
                            pestanaLateral = 1; vm.sounds.play(Sfx.TICK)
                        }
                        else -> return@onPreviewKeyEvent false
                    }
                    return@onPreviewKeyEvent true
                }
                if (panel) {
                    if (code == AndroidKey.KEYCODE_BACK || code == AndroidKey.KEYCODE_ESCAPE) {
                        if (e.type == KeyEventType.KeyUp) {
                            if (estiloAbierto) {
                                estiloAbierto = false
                                volvioDeEstilo = true
                            } else {
                                panel = false
                                runCatching { fr.requestFocus() }
                            }
                        }
                        return@onPreviewKeyEvent true
                    }
                    return@onPreviewKeyEvent false
                }
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (limite) {
                    when (code) {
                        AndroidKey.KEYCODE_DPAD_LEFT -> limiteBoton = 0
                        AndroidKey.KEYCODE_DPAD_RIGHT -> limiteBoton = 1
                        AndroidKey.KEYCODE_DPAD_CENTER, AndroidKey.KEYCODE_ENTER, AndroidKey.KEYCODE_NUMPAD_ENTER ->
                            if (limiteBoton == 0) exit() else retryLimit()
                        else -> return@onPreviewKeyEvent code != AndroidKey.KEYCODE_BACK
                    }
                    return@onPreviewKeyEvent true
                }
                val ok = code == AndroidKey.KEYCODE_DPAD_CENTER || code == AndroidKey.KEYCODE_ENTER || code == AndroidKey.KEYCODE_NUMPAD_ENTER
                // OK presionado un rato en un canal: los datos del video (el control de la onn no trae ⏩ ni ⏪).
                // Lo que se repite mientras lo sostienes no hace nada más (antes prendía y apagaba la tarjeta).
                if (!isVod && ok && e.nativeKeyEvent.repeatCount > 0) {
                    if (e.nativeKeyEvent.repeatCount == 1) {
                        verDatos = !verDatos
                        showInfo = false
                        vm.sounds.play(Sfx.TICK)
                    }
                    return@onPreviewKeyEvent true
                }
                when {
                    // Episodios abiertos: ◀ ▶ eligen, OK pone el episodio, ▲ cierra.
                    episodiosAbierto -> {
                        when {
                            code == AndroidKey.KEYCODE_DPAD_LEFT -> if (selEp > 0) { selEp -= 1; vm.sounds.play(Sfx.TICK) }
                            code == AndroidKey.KEYCODE_DPAD_RIGHT -> if (selEp < episodiosLista.lastIndex) { selEp += 1; vm.sounds.play(Sfx.TICK) }
                            ok -> {
                                episodiosLista.getOrNull(selEp)?.let { e -> if (e.id != current?.id) { snapshot(); current = e } }
                                episodiosAbierto = false
                            }
                            code == AndroidKey.KEYCODE_DPAD_UP -> episodiosAbierto = false
                        }
                        true
                    }
                    // Aviso del siguiente episodio: ◀ ▶ eligen entre «Siguiente episodio» y «Ver créditos»; OK usa.
                    cuentaSig >= 0 && (ok || code == AndroidKey.KEYCODE_DPAD_LEFT || code == AndroidKey.KEYCODE_DPAD_RIGHT) -> {
                        when {
                            code == AndroidKey.KEYCODE_DPAD_RIGHT -> if (selSig == 0) { selSig = 1; vm.sounds.play(Sfx.TICK) }
                            code == AndroidKey.KEYCODE_DPAD_LEFT -> if (selSig == 1) { selSig = 0; vm.sounds.play(Sfx.TICK) }
                            selSig == 0 -> {
                                siguienteEp?.let { terminarEpisodio(); snapshot(); current = it }
                                cuentaSig = -1
                            }
                            else -> {
                                creditos = current?.id
                                cuentaSig = -1
                            }
                        }
                        true
                    }
                    // Consultando otro canal: OK cambia a él; ◀ ▶ regresan a la info de tu canal; ▲ ▼ siguen consultando.
                    !isVod && consulta != null && (ok || code == AndroidKey.KEYCODE_DPAD_LEFT || code == AndroidKey.KEYCODE_DPAD_RIGHT) -> {
                        if (ok) consulta?.let { snapshot(); current = it }
                        consulta = null
                        if (!ok) infoKey += 1
                        true
                    }
                    // ▲ el canal de arriba, ▼ el de abajo: solo se consulta (la info lo muestra); OK cambia.
                    !isVod && error == null && (code == AndroidKey.KEYCODE_DPAD_UP || code == AndroidKey.KEYCODE_DPAD_DOWN) -> {
                        consultar(if (code == AndroidKey.KEYCODE_DPAD_UP) -1 else 1)
                        showInfo = true
                        infoKey += 1
                        true
                    }
                    // Canal con los controles a la vista: ◀ ▶ eligen botón y OK lo usa.
                    !isVod && showInfo && error == null && !limite && (code == AndroidKey.KEYCODE_DPAD_LEFT || code == AndroidKey.KEYCODE_DPAD_RIGHT || ok) -> {
                        when {
                            code == AndroidKey.KEYCODE_DPAD_RIGHT -> if (sel < botonesVivo.lastIndex) { sel += 1; vm.sounds.play(Sfx.TICK) }
                            code == AndroidKey.KEYCODE_DPAD_LEFT -> if (sel > 0) { sel -= 1; vm.sounds.play(Sfx.TICK) }
                            else -> botonesVivo.getOrNull(sel)?.let { usarBoton(it) }
                        }
                        if (showInfo) infoKey += 1
                        true
                    }
                    // Película o serie con los controles a la vista: ◀ ▶ eligen entre ⏪ ⏯ ⏩ y los botones
                    // (Episodios, Idioma…) y OK usa el elegido. Nada se adelanta ni se atrasa sin OK.
                    // En la línea del tiempo (▲ desde los botones): ◀ ▶ atrasan o adelantan 10 s cada vez
                    // (dejándolo presionado sigue), OK pausa o sigue, ▼ regresa a los botones.
                    isVod && showInfo && fila == 0 && (code == AndroidKey.KEYCODE_DPAD_LEFT || code == AndroidKey.KEYCODE_DPAD_RIGHT || code == AndroidKey.KEYCODE_DPAD_UP || code == AndroidKey.KEYCODE_DPAD_DOWN || ok) -> {
                        when {
                            code == AndroidKey.KEYCODE_DPAD_RIGHT -> {
                                salto = (if (salto > 0) salto else 0) + 10
                                player.exo.seekTo((player.exo.currentPosition + 10_000).coerceAtMost((player.exo.duration - 1_000).coerceAtLeast(0)))
                            }
                            code == AndroidKey.KEYCODE_DPAD_LEFT -> {
                                salto = (if (salto < 0) salto else 0) - 10
                                player.exo.seekTo((player.exo.currentPosition - 10_000).coerceAtLeast(0))
                            }
                            code == AndroidKey.KEYCODE_DPAD_DOWN -> { fila = 1; vm.sounds.play(Sfx.TICK) }
                            ok -> if (player.exo.isPlaying) {
                                player.exo.pause()
                                saveProgress()
                                vm.flushData()
                            } else player.exo.play()
                        }
                        bumpInfo()
                        true
                    }
                    isVod && showInfo && (code == AndroidKey.KEYCODE_DPAD_LEFT || code == AndroidKey.KEYCODE_DPAD_RIGHT || code == AndroidKey.KEYCODE_DPAD_UP || code == AndroidKey.KEYCODE_DPAD_DOWN || ok) -> {
                        val ultimo = 2 + botonesVod.size
                        when {
                            code == AndroidKey.KEYCODE_DPAD_UP -> { fila = 0; vm.sounds.play(Sfx.TICK) }
                            code == AndroidKey.KEYCODE_DPAD_RIGHT -> if (sel < ultimo) { sel += 1; vm.sounds.play(Sfx.TICK) }
                            code == AndroidKey.KEYCODE_DPAD_LEFT -> if (sel > 0) { sel -= 1; vm.sounds.play(Sfx.TICK) }
                            ok -> when (sel) {
                                0 -> {
                                    salto = (if (salto < 0) salto else 0) - 10
                                    player.exo.seekTo((player.exo.currentPosition - 10_000).coerceAtLeast(0))
                                }
                                1 -> if (player.exo.isPlaying) {
                                    player.exo.pause()
                                    saveProgress()
                                    vm.flushData()
                                } else player.exo.play()
                                2 -> {
                                    salto = (if (salto > 0) salto else 0) + 10
                                    player.exo.seekTo((player.exo.currentPosition + 10_000).coerceAtMost((player.exo.duration - 1_000).coerceAtLeast(0)))
                                }
                                else -> botonesVod.getOrNull(sel - 3)?.let { usarBoton(it) }
                            }
                        }
                        bumpInfo()
                        true
                    }
                    // Película o serie con los controles escondidos: cualquier flecha u OK solo los muestra (en ⏯).
                    isVod && !showInfo && (code == AndroidKey.KEYCODE_DPAD_LEFT || code == AndroidKey.KEYCODE_DPAD_RIGHT || code == AndroidKey.KEYCODE_DPAD_UP || code == AndroidKey.KEYCODE_DPAD_DOWN || ok) -> {
                        fila = 1
                        sel = 1
                        bumpInfo()
                        true
                    }
                    hasOptions && (code == AndroidKey.KEYCODE_MENU || code == AndroidKey.KEYCODE_CAPTIONS ||
                        code == AndroidKey.KEYCODE_MEDIA_AUDIO_TRACK || (isVod && code == AndroidKey.KEYCODE_DPAD_DOWN) ||
                        (!isVod && code == AndroidKey.KEYCODE_DPAD_RIGHT)) -> {
                        panel = true
                        true
                    }
                    code in AndroidKey.KEYCODE_0..AndroidKey.KEYCODE_9 && !isVod -> {
                        if (digits.length < 4) digits += (code - AndroidKey.KEYCODE_0).toString()
                        true
                    }
                    code == AndroidKey.KEYCODE_DPAD_UP || code == AndroidKey.KEYCODE_CHANNEL_UP -> {
                        if (!isVod) zapBy(+1) else bumpInfo()
                        true
                    }
                    code == AndroidKey.KEYCODE_DPAD_DOWN || code == AndroidKey.KEYCODE_CHANNEL_DOWN -> {
                        if (!isVod) zapBy(-1) else bumpInfo()
                        true
                    }
                    code == AndroidKey.KEYCODE_DPAD_CENTER || code == AndroidKey.KEYCODE_ENTER ||
                        code == AndroidKey.KEYCODE_NUMPAD_ENTER || code == AndroidKey.KEYCODE_MEDIA_PLAY_PAUSE -> {
                        if (isVod) {
                            if (player.exo.isPlaying) {
                                player.exo.pause()
                                saveProgress()
                                vm.flushData()
                            } else player.exo.play()
                            bumpInfo()
                        } else if (error != null) {
                            current?.let { player.play(it) }
                            error = null
                        } else {
                            showInfo = !showInfo
                            if (showInfo) infoKey += 1
                        }
                        true
                    }
                    isVod && (code == AndroidKey.KEYCODE_DPAD_RIGHT || code == AndroidKey.KEYCODE_MEDIA_FAST_FORWARD) -> {
                        val step = if (code == AndroidKey.KEYCODE_DPAD_RIGHT) 10_000 else 30_000
                        salto = (if (salto > 0) salto else 0) + step / 1000
                        player.exo.seekTo((player.exo.currentPosition + step).coerceAtMost((player.exo.duration - 1_000).coerceAtLeast(0)))
                        bumpInfo()
                        true
                    }
                    isVod && (code == AndroidKey.KEYCODE_DPAD_LEFT || code == AndroidKey.KEYCODE_MEDIA_REWIND) -> {
                        val step = if (code == AndroidKey.KEYCODE_DPAD_LEFT) 10_000 else 30_000
                        salto = (if (salto < 0) salto else 0) - step / 1000
                        player.exo.seekTo((player.exo.currentPosition - step).coerceAtLeast(0))
                        bumpInfo()
                        true
                    }
                    !isVod && (code == AndroidKey.KEYCODE_MEDIA_FAST_FORWARD || code == AndroidKey.KEYCODE_MEDIA_REWIND) -> {
                        // ⏩ o ⏪ en un canal: los datos del video en pantalla (para revisar una imagen congelada).
                        verDatos = !verDatos
                        true
                    }
                    !isVod && code == AndroidKey.KEYCODE_DPAD_LEFT -> {
                        // La guía de lado (y en su pestaña Recientes, los últimos canales que viste).
                        abrirLateral(0)
                        true
                    }
                    else -> false
                }
            }
    ) {
        // Al final de un episodio (con el siguiente): el video se hace chico a la izquierda, con los
        // créditos corriendo, y a la derecha la tarjeta del siguiente. «Ver créditos» lo regresa a grande.
        val alFinal = cuentaSig >= 0 && siguienteEp != null
        val pf by androidx.compose.animation.core.animateFloatAsState(
            if (alFinal) 1f else 0f,
            tween(com.fitotv.ui.components.motionMs(450), easing = androidx.compose.animation.core.FastOutSlowInEasing),
            label = "final",
        )
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
            if (pf > 0f) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = pf }
                        .background(Fc.Noche)
                        .background(Brush.radialGradient(listOf(Color(0x593A2A9A), Color.Transparent), center = androidx.compose.ui.geometry.Offset(Float.POSITIVE_INFINITY, 0f), radius = 1400f))
                )
            }
            // Medidas del diseño (pantalla de 960 de ancho), a escala de esta tele.
            val e = maxWidth / 960.dp
            val ancho = maxWidth + (528.dp * e - maxWidth) * pf
            val alto = maxHeight + (297.dp * e - maxHeight) * pf
            Box(
                Modifier
                    .offset(x = 42.dp * e * pf, y = 88.dp * e * pf)
                    .size(ancho, alto)
                    .clip(RoundedCornerShape(16.dp * e * pf))
                    .background(Color.Black.copy(alpha = pf))
            ) {
                VideoSurface(player, Modifier.fillMaxSize(), onView = { playerView = it })
            }
        }

        if (buffering && error == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Spinner(56.dp) }
        }

        if (limite) {
            LimitScreen(current, vm.activeList(d)?.name.orEmpty(), limiteBoton, viendoEn)
        }

        error?.takeIf { !limite }?.let { msg ->
            Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Box(Modifier.size(72.dp).clip(CircleShape).background(Fc.Ambar), contentAlignment = Alignment.Center) {
                    Ico(Icons.WARN, 40.dp, Fc.Noche, stroke = 2.8f)
                }
                Gap(h = 20.dp)
                T(current?.name ?: "", size = 20.sp, color = Fc.Muted2)
                Gap(h = 6.dp)
                T(msg, size = 30.sp, display = true, align = TextAlign.Center, maxLines = 2)
                Gap(h = 14.dp)
                T(
                    if (isVod) "Presiona OK para intentar otra vez o Atrás para salir." else "Presiona OK para intentar otra vez o cambia de canal con ▲▼.",
                    size = 18.sp, color = Fc.Muted,
                )
                errorDatos?.let {
                    Spacer(Modifier.height(18.dp))
                    T(it, size = 13.sp, color = Fc.Muted, maxLines = 3, align = TextAlign.Center, modifier = Modifier.widthIn(max = 1000.dp))
                }
            }
        }

        val ch = current
        val ahora = rememberNow()
        AnimatedVisibility(
            visible = !panel && !prevPanel && corrigiendo == null && !limite && !episodiosAbierto && cuentaSig < 0 && (showInfo || (isVod && !playing && !buffering)) && ch != null && error == null,
            // La tarjeta sube un poco al aparecer y baja al irse.
            enter = fadeIn(tween(220)) + androidx.compose.animation.slideInVertically(tween(340, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { it / 12 },
            exit = fadeOut(tween(220)) + androidx.compose.animation.slideOutVertically(tween(260)) { it / 16 },
        ) {
            if (ch != null) {
                if (isVod) OsdVod(
                    vm, ch, position, duration, playing, botonesVod, fila, sel, salto, ahora,
                    idioma = idiomaDelAudio(audioOpts.firstOrNull { it.selected }?.format, ch),
                    subtitulos = subtitulosDe(textOpts.firstOrNull { it.selected }?.format, ch),
                )
                else {
                    val visto = consulta ?: ch
                    OsdVivo(vm, ch, vm.activeList(d)?.name ?: "", botonesVivo, sel, vm.isFavorite(ch.id), ahora, consulta = consulta, haciaAbajo = haciaAbajo,
                        arriba = vecinoDe(visto, -1), abajo = vecinoDe(visto, 1))
                }
            }
        }
        // Al cambiar de canal, su número aparece grande un momento al centro.
        var numeroNuevo by remember { mutableStateOf<Channel?>(null) }
        var anteriorId by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(current?.id) {
            val c = current
            val antes = anteriorId
            anteriorId = c?.id
            if (c == null || c.kind != ContentKind.LIVE || antes == null || antes == c.id || c.num <= 0) return@LaunchedEffect
            numeroNuevo = c
            delay(900)
            if (numeroNuevo?.id == c.id) numeroNuevo = null
        }
        Box(Modifier.matchParentSize(), contentAlignment = Alignment.Center) {
            AnimatedVisibility(
                visible = numeroNuevo != null && !prevPanel && corrigiendo == null,
                enter = fadeIn(tween(180)) + androidx.compose.animation.scaleIn(tween(260), initialScale = 0.8f),
                exit = fadeOut(tween(260)) + androidx.compose.animation.scaleOut(tween(300), targetScale = 1.15f),
            ) {
                T((numeroNuevo?.num ?: 0).toString(), size = 88.sp, display = true, color = Color(0xEBFFFFFF))
            }
        }
        if (episodiosAbierto) PanelEpisodios(vm, episodiosLista, current?.id, selEp)
        if (cuentaSig >= 0) siguienteEp?.let { sig ->
            FinalEpisodio(current, sig, vm.infoEpisodios[sig.id], cuentaSig, cuentaSig / 10f, selSig, aparece = pf)
        }

        PanelLateral(
            visible = prevPanel,
            pestana = pestanaLateral,
            guia = if (prevPanel) ordenDeLista(current).ifEmpty { zap } else emptyList(),
            actual = current,
            recientes = remember(prevPanel, current?.id) { if (prevPanel) vm.liveHistory(9).filter { it.first.id != current?.id }.take(7) else emptyList() },
            grupo = current?.group.orEmpty(),
            vm = vm,
            onPick = { ch ->
                prevPanel = false
                runCatching { fr.requestFocus() }
                if (ch.id != current?.id) { snapshot(); current = ch }
            },
        )
        GuideFixPanel(vm, corrigiendo, ahora, oscurecer = false, onClose = { cerrarCorregir() })

        if (panel && estiloAbierto) {
            PanelEstiloSubs(subPrefs) { e, t, j -> subPrefs = vm.setEstiloSubs(e, t, j) }
        } else if (panel) {
            TracksPanel(
                audio = audioOpts,
                text = textOpts,
                onAudio = { chooseAudio(it) },
                onText = { chooseText(it) },
                estilo = com.fitotv.player.EstiloSubs.resumen(subPrefs),
                enfocarEstilo = volvioDeEstilo,
                onEstilo = { estiloAbierto = true },
            )
        }

        datosVideo?.let { texto ->
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 40.dp, bottom = 40.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xE60B1530))
                    .padding(horizontal = 20.dp, vertical = 14.dp)
            ) {
                T(texto, size = 15.sp, color = Color.White, maxLines = 20, modifier = Modifier.widthIn(max = 900.dp))
            }
        }

        if (digits.isNotEmpty()) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 40.dp, end = 56.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xE616143F))
                    .padding(horizontal = 26.dp, vertical = 12.dp)
            ) {
                T(digits, size = 56.sp, display = true, color = Fc.Num)
            }
        }
    }
}

/** Cuánto hay que quedarse en un canal al cambiar para que se abra (al pasar rápido no se abre ninguno). */
private const val ZAP_WAIT_MS = 400L

/** El aviso aprobado cuando la cuenta ya está en su máximo de reproducciones. */
private const val LIMIT_TITLE = "Has alcanzado el máximo de reproducciones simultáneas de tu cuenta"
private const val LIMIT_TEXT = "Finaliza la reproducción en otro dispositivo e inténtalo nuevamente."

/**
 * El aviso de pantallas (diseño aprobado en el lienzo): qué se quería ver arriba a la izquierda, el
 * aviso al centro y dos botones (◀ ▶ y OK). «Volver» regresa; «Intentar de nuevo» hace un solo intento.
 */
@Composable
private fun LimitScreen(ch: Channel?, listName: String, selected: Int, viendoEn: List<com.fitotv.data.TeleViendo>) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.radialGradient(listOf(Color(0xFF241E60), Fc.Noche, Color(0xFF050C2B)), center = androidx.compose.ui.geometry.Offset(380f, 140f), radius = 1500f))
    ) {
        if (ch != null) {
            Row(
                Modifier
                    .padding(start = 64.dp, top = 48.dp)
                    .graphicsLayer { alpha = 0.55f },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (ch.kind == ContentKind.LIVE && ch.num > 0) {
                    Box(Modifier.size(64.dp).clip(RoundedCornerShape(14.dp)).background(Fc.Azul), contentAlignment = Alignment.Center) {
                        T(ch.num.toString(), size = 26.sp, display = true)
                    }
                } else {
                    ChannelLogo(ch.nombreVisible, ch.logo, width = 64.dp, height = 64.dp, corner = 14.dp, fontSize = 14f)
                }
                Column {
                    T(ch.nombreVisible, size = 22.sp, weight = FontWeight.Bold)
                    if (listName.isNotBlank()) T(listName, size = 15.sp, color = Fc.Muted)
                }
            }
        }
        Column(
            Modifier
                .align(Alignment.Center)
                .width(820.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Box(Modifier.size(64.dp).clip(CircleShape).background(Color(0x29FFC53D)), contentAlignment = Alignment.Center) {
                Ico(Icons.TV, 32.dp, Fc.Ambar, stroke = 2.2f)
            }
            T(LIMIT_TITLE, size = 38.sp, display = true, letterSpacing = (-0.5).sp, maxLines = 3)
            T(LIMIT_TEXT, size = 21.sp, color = Fc.Muted2, maxLines = 2)
            // Dónde se está viendo (sin cerrar ninguna: eso se decide en esas teles).
            if (viendoEn.isNotEmpty()) {
                Column(Modifier.padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    T("Se está viendo en", size = 15.sp, weight = FontWeight.ExtraBold, color = Fc.Muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        viendoEn.take(4).forEach { t ->
                            Column(
                                Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0x12FFFFFF))
                                    .padding(horizontal = 18.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                T(t.nombre.ifBlank { "Otra tele" }, size = 17.sp, weight = FontWeight.Bold, maxLines = 1)
                                if (t.viendo.isNotBlank()) T(t.viendo, size = 14.sp, color = Fc.Muted, maxLines = 1)
                            }
                        }
                    }
                }
            }
            Row(Modifier.padding(top = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                LimitButton("Volver", selected == 0)
                LimitButton("Intentar de nuevo", selected == 1)
            }
        }
        T(
            "Puedes seguir navegando, ver la guía y cambiar de perfil. No se cierra nada en las otras teles.",
            size = 16.sp,
            color = Fc.Dim,
            align = TextAlign.Center,
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 34.dp),
        )
    }
}

@Composable
private fun LimitButton(label: String, on: Boolean) {
    Box(
        Modifier
            .height(56.dp)
            .then(if (on) Modifier.background(Color(0x8C2EE6D6), RoundedCornerShape(32.dp)).padding(4.dp) else Modifier.padding(4.dp))
            .clip(RoundedCornerShape(28.dp))
            .background(if (on) Fc.Text else Color(0x14FFFFFF))
            .padding(horizontal = 30.dp),
        contentAlignment = Alignment.Center,
    ) {
        T(label, size = 19.sp, weight = FontWeight.ExtraBold, color = if (on) Fc.Noche else Fc.Text)
    }
}

/** Errores que vale la pena reintentar solos: de red o del servidor (no de formato). */
private fun retryable(e: PlaybackException): Boolean = when (e.errorCode) {
    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
    PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
    PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW,
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED -> true
    else -> false
}

/**
 * Errores en los que vale la pena revisar si el canal cambió de dirección: el servidor dijo que no
 * existe o no da permiso, o no contestó. No los de formato ni los de "demasiados pedidos" (429).
 */
private fun healable(e: PlaybackException, code: Int?): Boolean = when (e.errorCode) {
    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> code != 429
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
    PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
    PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
    PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED -> true
    else -> false
}

/** El código HTTP con el que contestó el proveedor, si fue eso. */
private fun httpCode(e: PlaybackException): Int? {
    var c: Throwable? = e.cause
    repeat(4) {
        if (c is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) return (c as androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException).responseCode
        c = c?.cause
    }
    return null
}

/** Los mensajes hablan de «canal»; en películas y episodios se dice «video». */
/** Las películas y series del portal no vienen de un proveedor ni de una lista (sus avisos no los nombran). */
private fun paraPortal(m: String): String = when {
    m.startsWith("Tu proveedor no dejó abrir") -> "El servidor no dejó abrir este video. Avísale a Fito."
    m.startsWith("Este video ya no está en tu proveedor") -> "Este video ya no está disponible. Avísale a Fito."
    m.startsWith("El video está fallando del lado de tu proveedor") -> "El servidor de este video está fallando. Prueba en un rato."
    m.startsWith("El video no respondió") -> "El video no respondió. Prueba en un rato."
    m.startsWith("Este video no se pudo leer") -> "Este video no se pudo leer. Avísale a Fito."
    else -> m
}

private fun paraVideo(m: String): String = m
    .replace("Este canal ya no existe en tu proveedor.", "Este video ya no está en tu proveedor.")
    .replace("El servidor de este canal", "El servidor de este video")
    .replace("abrir el canal", "abrir el video")
    .replace("El canal está fallando", "El video está fallando")
    .replace("El canal no respondió", "El video no respondió")
    .replace("con el canal", "con el video")
    .replace("Este canal no está mandando video ahora. Puede estar caído en tu proveedor.", "Este video no se pudo leer. Puede estar dañado en tu proveedor.")
    .replace("Este canal no está disponible ahora.", "Este video no está disponible ahora.")

private fun describe(e: PlaybackException, maxScreens: Int = 0): String = when (e.errorCode) {
    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> when (httpCode(e)) {
        429 -> "El servidor de este canal está recibiendo demasiados pedidos. Espera un minuto y vuelve a intentar."
        401, 403, 406, 458, 509, 512, 551, 552 ->
            if (maxScreens > 0) "Tu proveedor no dejó abrir el canal. Tu cuenta permite $maxScreens ${if (maxScreens == 1) "pantalla" else "pantallas"} a la vez: cierra FitoTV en otra tele."
            else "Tu proveedor no dejó abrir el canal. Si la lista está abierta en otra tele, ciérrala."
        404, 410 -> "Este canal ya no existe en tu proveedor."
        in 500..599 -> "El canal está fallando del lado de tu proveedor."
        else -> "El canal no respondió. Puede estar caído o la cuenta venció."
    }
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "No pudimos conectarnos con el canal."
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
    PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
    PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
    PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED -> "Este canal no está mandando video ahora. Puede estar caído en tu proveedor."
    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED -> "Este formato de video no se puede reproducir en esta tele."
    PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> "Se perdió la señal un momento."
    else -> "Este canal no está disponible ahora."
}

private fun clock(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

@Composable
private fun Shade(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(130.dp)
                .background(Brush.verticalGradient(listOf(Color(0xBF0B0A24), Color(0x000B0A24))))
        )
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(330.dp)
                .background(Brush.verticalGradient(listOf(Color(0x000B0A24), Color(0xE00B0A24), Color(0xF70B0A24))))
        )
        content()
    }
}

@Composable
private fun LiveBanner(vm: AppViewModel, ch: Channel, avatar: String?, profileName: String, listName: String, hasOptions: Boolean) {
    val (now, next) = vm.epgFor(ch)
    Shade {
        Box(Modifier.fillMaxSize()) {
            Row(
                Modifier
                    .padding(start = 56.dp, top = 40.dp)
                    .height(48.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xE616143F))
                    .padding(start = 6.dp, end = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AvatarImage(avatar, 36.dp)
                T(profileName, size = 17.sp, weight = FontWeight.SemiBold)
                Box(Modifier.size(4.dp).clip(CircleShape).background(Color(0xFF7A72C0)))
                T(listName, size = 17.sp, color = Fc.Muted2)
            }
            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 56.dp, end = 56.dp, bottom = 44.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Pill("En vivo", bg = Color(0xE616143F), fg = Fc.Text, height = 32.dp, fontSize = 15f, dot = Fc.Menta)
                Row(verticalAlignment = Alignment.Bottom) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                        if (ch.num > 0) T(ch.num.toString(), size = 60.sp, display = true, color = Fc.Num)
                        ChannelLogo(ch.nombreVisible, ch.logo, width = 104.dp, height = 60.dp, corner = 14.dp, fontSize = 18f)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            T(ch.nombreVisible, size = 18.sp, color = Fc.Muted2)
                            T(now?.title ?: "En vivo", size = 36.sp, display = true, letterSpacing = (-0.5).sp)
                            if (now != null) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    T("${hhmm(now.start)} a ${hhmm(now.stop)}", size = 16.sp, color = Fc.Muted2)
                                    ProgressBar(progressOf(now), 200.dp)
                                    T(minutesLeft(now), size = 16.sp, color = Fc.Muted2)
                                }
                            }
                        }
                    }
                    Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (next != null) T("Después, a las ${hhmm(next.start)}: ${next.title}", size = 16.sp, color = Fc.Muted)
                        Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Keycap(icon = Icons.UPDOWN)
                                T("Cambiar de canal", size = 15.sp, color = Fc.Muted2)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Keycap(icon = Icons.BACK)
                                T("Canales anteriores", size = 15.sp, color = Fc.Muted2)
                            }
                            if (hasOptions) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Keycap(label = "▶")
                                    T("Idioma y subtítulos", size = 15.sp, color = Fc.Muted2)
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Keycap(label = "OK")
                                T("Ocultar", size = 15.sp, color = Fc.Muted2)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VodBanner(ch: Channel, position: Long, duration: Long, playing: Boolean, hasOptions: Boolean) {
    Shade {
        Column(
            Modifier
                .fillMaxSize()
                .padding(start = 56.dp, end = 56.dp, bottom = 44.dp),
            verticalArrangement = Arrangement.Bottom,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Pill(typeLabel(ch.kind))
                T(ch.group, size = 16.sp, color = Fc.Muted2)
            }
            Gap(h = 10.dp)
            T(ch.nombreVisible, size = 40.sp, display = true, letterSpacing = (-0.5).sp)
            Gap(h = 18.dp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Ico(if (playing) Icons.PAUSE else Icons.PLAY, 28.dp, Color.White, fill = true)
                T(clock(position), size = 16.sp, color = Fc.Muted2)
                Box(Modifier.weight(1f)) {
                    ProgressBar(if (duration > 0) position.toFloat() / duration else 0f, 2000.dp, height = 6.dp)
                }
                T(if (duration > 0) clock(duration) else "--:--", size = 16.sp, color = Fc.Muted2)
            }
            Gap(h = 16.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Keycap(label = "OK")
                    T(if (playing) "Pausa" else "Seguir", size = 15.sp, color = Fc.Muted2)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Keycap(label = "◀ ▶")
                    T("10 segundos", size = 15.sp, color = Fc.Muted2)
                }
                if (hasOptions) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Keycap(label = "▼")
                        T("Idioma y subtítulos", size = 15.sp, color = Fc.Muted2)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Keycap(label = "Atrás")
                    T("Salir y guardar dónde vas", size = 15.sp, color = Fc.Muted2)
                }
            }
        }
    }
}

// ----- Idioma y subtítulos -----

/** Una pista de audio o de subtítulos que se puede elegir. */
class TrackOption(val group: Tracks.Group, val index: Int, val format: Format, val label: String, val selected: Boolean)

private val esMx = java.util.Locale("es", "MX")

/**
 * El idioma de una pista como se lee en la viñeta (Fito, 6 dic 2026): «Español latino», «Español de España»,
 * «Español», «Inglés» u otro; null si la pista no dice su idioma.
 */
internal fun idiomaCorto(code: String?, label: String?): String? {
    val l = label.orEmpty().lowercase()
    val c = code.orEmpty().lowercase().replace('_', '-')
    if (Regex("latino|latam|latinoam|\\blat\\b|m[eé]xico").containsMatchIn(l) || c in setOf("es-419", "es-mx", "es-us", "es-la")) return "Español latino"
    if (Regex("castellano|espa[nñ]a|spain|\\bcast\\b").containsMatchIn(l) || c == "es-es") return "Español de España"
    if (c == "es" || c == "spa" || c.startsWith("es-") || l.contains("español") || l.contains("spanish")) return "Español"
    if (c == "en" || c == "eng" || c.startsWith("en-") || l.contains("english") || l.contains("inglés")) return "Inglés"
    if (c.isBlank() || c in setOf("und", "zxx", "mul", "mis")) return null
    val nombre = java.util.Locale.forLanguageTag(c).getDisplayLanguage(java.util.Locale("es", "MX"))
    return nombre.takeIf { it.isNotBlank() && !it.equals(c, ignoreCase = true) }?.replaceFirstChar { it.uppercaseChar() }
}

/** El idioma del audio que suena; si la pista no lo dice, lo que diga el nombre o la categoría («LAT», «Castellano»). */
internal fun idiomaDelAudio(f: Format?, ch: Channel): String? =
    idiomaCorto(f?.language, f?.label) ?: idiomaPorNombre("${ch.name} ${ch.group}")

internal fun idiomaPorNombre(texto: String): String? = when {
    Regex("\\b(lat|latino|latam|audio latino)\\b", RegexOption.IGNORE_CASE).containsMatchIn(texto) -> "Español latino"
    Regex("\\b(cast|castellano)\\b", RegexOption.IGNORE_CASE).containsMatchIn(texto) -> "Español de España"
    else -> null
}

/** Los subtítulos: los que están prendidos («Subtítulos en inglés»), o «Subtitulada» si el nombre o la categoría lo dice. */
internal fun subtitulosDe(f: Format?, ch: Channel): String? {
    if (f != null) return idiomaCorto(f.language, f.label)?.let { "Subtítulos en ${it.replaceFirstChar { c -> c.lowercaseChar() }}" } ?: "Con subtítulos"
    return if (Regex("\\b(sub|subs|subtitulad[ao]s?|vose|vos)\\b", RegexOption.IGNORE_CASE).containsMatchIn("${ch.name} ${ch.group}")) "Subtitulada" else null
}

/** Las pistas que el reproductor sabe tocar, con nombres en español ("Español", "Inglés · 5.1"). */
fun trackOptions(tracks: Tracks, type: Int): List<TrackOption> {
    val out = ArrayList<TrackOption>()
    var n = 0
    for (g in tracks.groups) {
        if (g.type != type) continue
        for (i in 0 until g.length) {
            if (!g.isTrackSupported(i)) continue
            n += 1
            val f = g.getTrackFormat(i)
            out += TrackOption(g, i, f, trackLabel(f, n, type), g.isTrackSelected(i))
        }
    }
    // Mismo nombre dos veces (dos pistas en español): se numeran para distinguirlas.
    val dup = out.groupingBy { it.label }.eachCount().filterValues { it > 1 }.keys
    if (dup.isEmpty()) return out
    val seen = HashMap<String, Int>()
    return out.map { o ->
        if (o.label !in dup) o else {
            val k = (seen[o.label] ?: 0) + 1
            seen[o.label] = k
            TrackOption(o.group, o.index, o.format, "${o.label} $k", o.selected)
        }
    }
}

private fun trackLabel(f: Format, n: Int, type: Int): String {
    val code = f.language?.takeIf { it.isNotBlank() && it != "und" && it != "zxx" && it != "mul" }
    val langName = code?.let {
        val name = java.util.Locale.forLanguageTag(it).getDisplayLanguage(esMx)
        if (name.isBlank() || name.equals(it, ignoreCase = true)) null else name.replaceFirstChar { c -> c.uppercaseChar() }
    }
    val label = f.label?.trim()?.takeIf { it.isNotEmpty() }
    var base = when {
        label != null && langName != null && !label.contains(langName, ignoreCase = true) -> "$langName · $label"
        label != null -> label
        langName != null -> langName
        type == C.TRACK_TYPE_AUDIO -> "Audio $n"
        else -> "Subtítulos $n"
    }
    if (type == C.TRACK_TYPE_AUDIO && f.channelCount >= 6) base += " · 5.1"
    if (type == C.TRACK_TYPE_TEXT && (f.selectionFlags and C.SELECTION_FLAG_FORCED) != 0) base += " (solo partes en otro idioma)"
    return base
}

@Composable
private fun TracksPanel(
    audio: List<TrackOption>,
    text: List<TrackOption>,
    onAudio: (TrackOption) -> Unit,
    onText: (TrackOption?) -> Unit,
    /** «Borde negro · Normal»: el estilo de los subtítulos del perfil. */
    estilo: String,
    /** Regresando de «Estilo de los subtítulos»: el foco va a ese renglón. */
    enfocarEstilo: Boolean,
    onEstilo: () -> Unit,
) {
    val first = remember { FocusRequester() }
    val estiloFr = remember { FocusRequester() }
    val lista = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(Unit) {
        delay(60)
        if (enfocarEstilo && text.isNotEmpty()) {
            runCatching { lista.scrollToItem(lista.layoutInfo.totalItemsCount.coerceAtLeast(1) - 1) }
            delay(60)
            if (runCatching { estiloFr.requestFocus() }.isFailure) runCatching { first.requestFocus() }
        } else runCatching { first.requestFocus() }
    }
    val subsOff = text.none { it.selected }
    val firstAudio = audio.indexOfFirst { it.selected }.coerceAtLeast(0)
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.horizontalGradient(listOf(Color(0x000B0A24), Color(0xCC0B0A24), Color(0xF20B0A24))))
        )
        Column(
            Modifier
                .align(Alignment.CenterEnd)
                .width(560.dp)
                .fillMaxHeight()
                .padding(start = 40.dp, end = 56.dp, top = 56.dp, bottom = 40.dp),
        ) {
            T("Idioma y subtítulos", size = 30.sp, display = true)
            Gap(h = 6.dp)
            T("Se recuerda para tus siguientes películas y series.", size = 15.sp, color = Fc.Muted)
            Gap(h = 22.dp)
            LazyColumn(state = lista, verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(6.dp)) {
                if (audio.size > 1) {
                    item(key = "a") { T("Idioma", size = 17.sp, weight = FontWeight.SemiBold, color = Fc.Muted2) }
                    items(audio.size, key = { "a$it" }) { i ->
                        val o = audio[i]
                        TrackRow(o.label, o.selected, if (i == firstAudio) first else null) { onAudio(o) }
                    }
                    item(key = "gap") { Gap(h = 12.dp) }
                }
                if (text.isNotEmpty()) {
                    item(key = "t") { T("Subtítulos", size = 17.sp, weight = FontWeight.SemiBold, color = Fc.Muted2) }
                    item(key = "off") {
                        TrackRow("Sin subtítulos", subsOff, if (audio.size <= 1 && subsOff) first else null) { onText(null) }
                    }
                    items(text.size, key = { "t$it" }) { i ->
                        val o = text[i]
                        TrackRow(o.label, o.selected, if (audio.size <= 1 && o.selected) first else null) { onText(o) }
                    }
                    item(key = "estilo") { FilaEstiloSubs(estilo, estiloFr, onEstilo) }
                }
            }
            Box(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Keycap(label = "Atrás")
                T("Cerrar", size = 15.sp, color = Fc.Muted2)
            }
        }
    }
}

/** «Estilo de los subtítulos  Borde negro · Normal ›», al final de los subtítulos. */
@Composable
private fun FilaEstiloSubs(estilo: String, fr: FocusRequester, onClick: () -> Unit) {
    FocusBox(
        onClick = onClick,
        focusRequester = fr,
        modifier = Modifier.fillMaxWidth().height(58.dp),
        bg = Fc.S1,
        focusedBg = Fc.Azul,
    ) { f ->
        Row(
            Modifier.fillMaxSize().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(Modifier.size(24.dp))
            T("Estilo de los subtítulos", size = 18.sp, modifier = Modifier.weight(1f))
            T(estilo, size = 15.sp, color = if (f) Color.White else Fc.Muted2)
            Ico("M9 5l7 7-7 7", 18.dp, if (f) Color.White else Fc.Muted2, stroke = 2.4f)
        }
    }
}

/**
 * «Estilo de los subtítulos»: estilo, tamaño y «Un renglón cuando quepa». A la izquierda, una muestra
 * con lo que tengas enfocado (así se ve antes de elegirlo); OK lo elige y se guarda en el perfil.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun PanelEstiloSubs(p: com.fitotv.data.TrackPrefs, onCambio: (estilo: String?, tam: String?, juntar: Boolean?) -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(60)
        runCatching { first.requestFocus() }
    }
    val est = com.fitotv.player.EstiloSubs.estiloDe(p)
    val tam = com.fitotv.player.EstiloSubs.tamDe(p)
    // Lo enfocado se ve en la muestra antes de elegirlo.
    var vistaEstilo by remember { mutableStateOf<String?>(null) }
    var vistaTam by remember { mutableStateOf<String?>(null) }
    val muestra = p.copy(subEstilo = vistaEstilo ?: est, subTam = vistaTam ?: tam)
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.horizontalGradient(listOf(Color(0x000B0A24), Color(0xCC0B0A24), Color(0xF20B0A24))))
        )
        // La muestra, del tamaño de la pantalla pero recorrida a la parte que se ve (lo demás lo tapa el panel).
        androidx.compose.ui.viewinterop.AndroidView(
            factory = { ctx -> androidx.media3.ui.SubtitleView(ctx) },
            update = { sv ->
                com.fitotv.player.EstiloSubs.aplicar(sv, muestra)
                val texto = "¿Ya la viste?\nEs muy bonita."
                val c = androidx.media3.common.text.Cue.Builder().setText(texto).build()
                sv.setCues(if (muestra.subJuntar) com.fitotv.player.EstiloSubs.juntar(listOf(c), com.fitotv.player.EstiloSubs.tamDe(muestra)) else listOf(c))
            },
            modifier = Modifier.fillMaxSize().offset(x = (-280).dp),
        )
        Box(
            Modifier
                .padding(start = 28.dp, top = 28.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xBF0B0A24))
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) { T("Así se van a ver", size = 14.sp, weight = FontWeight.SemiBold, color = Fc.Muted2) }
        Column(
            Modifier
                .align(Alignment.CenterEnd)
                .width(560.dp)
                .fillMaxHeight()
                .padding(start = 40.dp, end = 56.dp, top = 56.dp, bottom = 40.dp),
        ) {
            T("Estilo de los subtítulos", size = 30.sp, display = true)
            Gap(h = 6.dp)
            T("Se guarda en tu perfil, también en tus otras teles.", size = 15.sp, color = Fc.Muted)
            Gap(h = 22.dp)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(6.dp)) {
                item(key = "e") { T("Estilo", size = 17.sp, weight = FontWeight.SemiBold, color = Fc.Muted2) }
                items(com.fitotv.player.EstiloSubs.ESTILOS, key = { "e" + it.id }) { o ->
                    val sel = o.id == est
                    FocusBox(
                        onClick = { onCambio(o.id, null, null) },
                        focusRequester = if (sel) first else null,
                        onFocus = { vistaEstilo = o.id; vistaTam = null },
                        modifier = Modifier.fillMaxWidth().height(62.dp),
                        bg = if (sel) Fc.S3 else Fc.S1,
                        focusedBg = Fc.Azul,
                    ) { f ->
                        Row(
                            Modifier.fillMaxSize().padding(horizontal = 18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                                if (sel) Ico(Icons.CHECK, 22.dp, Fc.Menta, stroke = 2.6f)
                            }
                            MuestraEstilo(o.id)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                T(o.nombre, size = 18.sp, weight = if (sel) FontWeight.Bold else FontWeight.Normal)
                                T(o.detalle, size = 13.sp, color = if (f) Color(0xFFEDE8FF) else Fc.Muted)
                            }
                        }
                    }
                }
                item(key = "t") { T("Tamaño", size = 17.sp, weight = FontWeight.SemiBold, color = Fc.Muted2, modifier = Modifier.padding(top = 10.dp)) }
                item(key = "tams") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        com.fitotv.player.EstiloSubs.TAMANOS.forEach { (id, nombre) ->
                            val sel = id == tam
                            FocusBox(
                                onClick = { onCambio(null, id, null) },
                                onFocus = { vistaTam = id; vistaEstilo = null },
                                modifier = Modifier.weight(1f).height(48.dp),
                                bg = if (sel) Fc.S3 else Fc.S1,
                                focusedBg = Fc.Azul,
                                contentAlignment = Alignment.Center,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    if (sel) Ico(Icons.CHECK, 16.dp, Fc.Menta, stroke = 2.6f)
                                    T(nombre, size = 16.sp, weight = if (sel) FontWeight.Bold else FontWeight.Normal)
                                }
                            }
                        }
                    }
                }
                item(key = "j") {
                    FocusBox(
                        onClick = { onCambio(null, null, !p.subJuntar) },
                        onFocus = { vistaEstilo = null; vistaTam = null },
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(62.dp),
                        bg = Fc.S1,
                        focusedBg = Fc.Azul,
                    ) { f ->
                        Row(
                            Modifier.fillMaxSize().padding(horizontal = 20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                T("Un renglón cuando quepa", size = 18.sp)
                                T("Solo cuando habla una persona", size = 13.sp, color = if (f) Color(0xFFEDE8FF) else Fc.Muted)
                            }
                            Box(
                                Modifier
                                    .size(width = 46.dp, height = 26.dp)
                                    .clip(RoundedCornerShape(13.dp))
                                    .background(if (p.subJuntar) Fc.Menta else Fc.Line2)
                                    .padding(3.dp),
                                contentAlignment = if (p.subJuntar) Alignment.CenterEnd else Alignment.CenterStart,
                            ) {
                                Box(Modifier.size(20.dp).clip(CircleShape).background(if (p.subJuntar) Fc.Noche else Fc.Muted))
                            }
                        }
                    }
                }
            }
            Box(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Keycap(label = "Atrás")
                T("Regresar", size = 15.sp, color = Fc.Muted2)
            }
        }
    }
}

/** El cuadrito «Aa» con cada estilo, sobre un cielo y pasto de muestra. */
@Composable
private fun MuestraEstilo(id: String) {
    val base = androidx.compose.ui.text.TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Medium)
    val borde = base.copy(color = Color.Black, drawStyle = androidx.compose.ui.graphics.drawscope.Stroke(width = 4f, join = androidx.compose.ui.graphics.StrokeJoin.Round))
    Box(
        Modifier
            .size(width = 62.dp, height = 36.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Brush.verticalGradient(listOf(Color(0xFF9CC4EE), Color(0xFFB8D0A0), Color(0xFF5E8C3E)))),
        contentAlignment = Alignment.Center,
    ) {
        when (id) {
            "sombra" -> androidx.compose.material3.Text("Aa", style = base.copy(color = Color.White, shadow = androidx.compose.ui.graphics.Shadow(Color.Black, androidx.compose.ui.geometry.Offset(2f, 3f), 5f)))
            "negro" -> androidx.compose.material3.Text("Aa", style = base.copy(color = Color.White), modifier = Modifier.background(Color.Black).padding(horizontal = 4.dp))
            "recuadro" -> androidx.compose.material3.Text("Aa", style = base.copy(color = Color.White), modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(Color(0x99000000)).padding(horizontal = 6.dp, vertical = 1.dp))
            else -> Box(contentAlignment = Alignment.Center) {
                androidx.compose.material3.Text("Aa", style = borde)
                androidx.compose.material3.Text("Aa", style = base.copy(color = if (id == "amarillo") Color(com.fitotv.player.EstiloSubs.AMARILLO) else Color.White))
            }
        }
    }
}

@Composable
private fun TrackRow(label: String, selected: Boolean, fr: FocusRequester?, onClick: () -> Unit) {
    FocusBox(
        onClick = onClick,
        focusRequester = fr,
        modifier = Modifier.fillMaxWidth().height(58.dp),
        bg = if (selected) Fc.S3 else Fc.S1,
        focusedBg = Fc.Azul,
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                if (selected) Ico(Icons.CHECK, 22.dp, Fc.Menta, stroke = 2.6f)
            }
            T(label, size = 18.sp, weight = if (selected) FontWeight.Bold else FontWeight.Normal)
        }
    }
}


/**
 * La guía de lado (◀ mientras ves un canal): entra desde la izquierda sobre el video, que sigue a la
 * derecha. Dos pestañas: Guía (los canales del grupo con lo que pasa ahora; empieza en el tuyo) y
 * Recientes (los últimos que viste; el primero es el anterior). ◀ Guía, ▶ Recientes, OK cambia,
 * Atrás cierra.
 */
@Composable
private fun PanelLateral(
    visible: Boolean,
    pestana: Int,
    guia: List<Channel>,
    actual: Channel?,
    recientes: List<Pair<Channel, com.fitotv.data.RecentItem>>,
    grupo: String,
    vm: AppViewModel,
    onPick: (Channel) -> Unit,
) {
    val motion = com.fitotv.ui.components.LocalMotion.current
    androidx.compose.animation.AnimatedVisibility(
        visible = visible && guia.isNotEmpty(),
        enter = androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.tween(if (motion) 340 else 0)) { -it } +
            androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(if (motion) 200 else 0)),
        exit = androidx.compose.animation.slideOutHorizontally(androidx.compose.animation.core.tween(if (motion) 240 else 0)) { -it } +
            androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(if (motion) 200 else 0)),
    ) {
        val now = System.currentTimeMillis()
        val enGuia = pestana == 0 || recientes.isEmpty()
        val idx = remember(guia, actual?.id) { guia.indexOfFirst { it.id == actual?.id }.coerceAtLeast(0) }
        val frGuia = remember { FocusRequester() }
        val frRecientes = remember { FocusRequester() }
        LaunchedEffect(enGuia) {
            // Un poco después (y otra vez) por si la fila todavía no estaba armada.
            repeat(3) {
                delay(70)
                runCatching { (if (enGuia) frGuia else frRecientes).requestFocus() }
            }
        }
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .width(680.dp)
                    .fillMaxHeight()
                    .background(Brush.horizontalGradient(listOf(Color(0xF808123C), Color(0xF008123C), Color(0x0008123C))))
            )
            Column(
                Modifier
                    .width(520.dp)
                    .fillMaxHeight()
                    .padding(start = 48.dp, end = 12.dp, top = 40.dp, bottom = 30.dp),
            ) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        T("Guía", size = 32.sp, display = true)
                        T(listOf(grupo, "ahora, ${hhmm(now)}").filter { it.isNotBlank() }.joinToString(" · "), size = 14.sp, color = Fc.Muted, maxLines = 1)
                    }
                    Row(
                        Modifier.clip(RoundedCornerShape(21.dp)).background(Color(0x0FFFFFFF)).padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PestanaLateral("Guía", enGuia)
                        if (recientes.isNotEmpty()) PestanaLateral("Recientes", !enGuia)
                    }
                }
                Gap(h = 16.dp)
                Box(Modifier.weight(1f)) {
                    if (enGuia) {
                        val estado = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = (idx - 2).coerceAtLeast(0))
                        LazyColumn(state = estado, verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(6.dp)) {
                            items(guia.size, key = { guia[it].id }) { i ->
                                val ch = guia[i]
                                val (cur, sig) = vm.epgFor(ch)
                                val tuyo = ch.id == actual?.id
                                FilaLateral(
                                    vm, ch, cur, sig, now,
                                    derecha = null,
                                    enPantalla = tuyo,
                                    fr = if (i == idx) frGuia else null,
                                ) { onPick(ch) }
                            }
                        }
                    } else {
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(6.dp)) {
                            items(recientes.size, key = { recientes[it].first.id }) { i ->
                                val (ch, r) = recientes[i]
                                val (cur, sig) = vm.epgFor(ch)
                                FilaLateral(
                                    vm, ch, cur, sig, now,
                                    derecha = visitedShort(r.at, now),
                                    anterior = i == 0,
                                    fr = if (i == 0) frRecientes else null,
                                ) { onPick(ch) }
                            }
                        }
                    }
                }
                Gap(h = 12.dp)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Keycap(label = "OK")
                    T("Cambiar", size = 15.sp, color = Fc.Muted2)
                    if (recientes.isNotEmpty()) {
                        Gap(w = 12.dp)
                        Keycap(label = "◀ ▶")
                        T("Guía · Recientes", size = 15.sp, color = Fc.Muted2)
                    }
                    Gap(w = 12.dp)
                    Keycap(label = "Atrás")
                    T("Cerrar", size = 15.sp, color = Fc.Muted2)
                }
            }
        }
    }
}

@Composable
private fun PestanaLateral(texto: String, activa: Boolean) {
    Box(
        Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(17.dp))
            .background(if (activa) Color.White else Color(0x1AFFFFFF))
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) { T(texto, size = 14.sp, weight = FontWeight.ExtraBold, color = if (activa) Fc.Noche else Color.White) }
}

/**
 * Un canal en la guía de lado: logo, número y nombre (a la derecha «En pantalla» o cuándo lo viste);
 * abajo lo que pasa ahora con cuánto le queda, y lo que sigue con su hora.
 */
@Composable
private fun FilaLateral(
    vm: AppViewModel,
    ch: Channel,
    cur: com.fitotv.data.Programme?,
    sig: com.fitotv.data.Programme?,
    now: Long,
    derecha: String?,
    enPantalla: Boolean = false,
    anterior: Boolean = false,
    fr: FocusRequester?,
    onClick: () -> Unit,
) {
    FocusBox(
        onClick = onClick,
        focusRequester = fr,
        modifier = Modifier
            .fillMaxWidth()
            .height(if (sig != null) 84.dp else 68.dp),
        shape = RoundedCornerShape(14.dp),
        radius = 14.dp,
        bg = Color.Transparent,
        focusedBg = Fc.Azul,
    ) { f ->
        val suave = if (f) Color(0xFFECE8FF) else Fc.Muted
        Row(
            Modifier
                .fillMaxSize()
                .padding(start = 10.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ChannelLogo(ch.nombreVisible, ch.logo, width = 58.dp, height = 38.dp, corner = 10.dp, fontSize = 12f)
            if (ch.num > 0) T(ch.num.toString(), size = 18.sp, display = true, color = if (f) Color.White else Fc.Num)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    T(ch.nombreVisible, size = 16.sp, weight = FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                    if (anterior) {
                        Box(
                            Modifier
                                .height(22.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(if (f) Color.White else Color(0xFF2A2470))
                                .padding(horizontal = 9.dp),
                            contentAlignment = Alignment.Center,
                        ) { T("Anterior", size = 11.5.sp, weight = FontWeight.ExtraBold, color = if (f) Fc.Azul else Fc.Menta) }
                    }
                    Box(Modifier.weight(0.001f))
                    if (enPantalla) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(Color(0xFFFF3D5A)))
                            T("En pantalla", size = 12.5.sp, weight = FontWeight.Bold, color = Color.White)
                        }
                    } else if (derecha != null) T(derecha, size = 12.5.sp, color = if (f) Color(0xFFECE8FF) else Fc.Dim)
                }
                if (cur != null) {
                    // Ahora, cuánto le queda y lo que sigue (con su hora).
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        ProgressBar(progressOf(cur, now), 36.dp, 4.dp, track = if (f) Color(0xFF8F75FF) else Fc.Track)
                        T("Ahora: ${cur.title}", size = 13.sp, weight = FontWeight.SemiBold, color = if (f) Color.White else Fc.Text, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                        T("· ${minutesLeft(cur, now)}", size = 13.sp, color = suave, maxLines = 1)
                    }
                    if (sig != null) T("Después, ${hhmm(sig.start)}: ${sig.title}", size = 13.sp, color = suave, maxLines = 1)
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(Modifier.size(7.dp).clip(CircleShape).background(Fc.Menta))
                        T("En vivo", size = 13.sp, color = if (f) Color(0xFFECE8FF) else Fc.Muted2)
                    }
                }
            }
        }
    }
}

