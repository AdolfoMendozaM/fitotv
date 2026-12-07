package com.fitotv.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.fitotv.data.Channel
import com.fitotv.data.ContentKind
import com.fitotv.data.RecentItem
import com.fitotv.data.SeriesNames
import com.fitotv.data.XtreamApi
import com.fitotv.player.FitoPlayer
import com.fitotv.player.PlayerHandoff
import com.fitotv.player.VideoSurface
import com.fitotv.ui.AppViewModel
import com.fitotv.ui.Screen
import com.fitotv.ui.components.EmptyState
import com.fitotv.ui.components.FocusBox
import com.fitotv.ui.components.Gap
import com.fitotv.ui.components.Ico
import com.fitotv.ui.components.Icons
import com.fitotv.ui.components.LocalMotion
import com.fitotv.ui.components.Spinner
import com.fitotv.ui.theme.Fc
import com.fitotv.ui.theme.T
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val leftShade = Brush.horizontalGradient(
    0f to Color(0xFF0B0A24),
    0.3f to Color(0xF00B0A24),
    0.58f to Color(0x8C0B0A24),
    0.85f to Color(0x1A0B0A24),
)
private val bottomFade = Brush.verticalGradient(0.55f to Color(0x000B0A24), 1f to Color(0xFF0B0A24))

/**
 * La pantalla de una película o una serie (como Netflix): al entrar empieza la película misma
 * de fondo (o el capítulo que toca), con sonido, sin picarle a nada. "Continuar" la pone en
 * grande y sigue justo donde iba; "Desde el inicio" la empieza de nuevo. Abajo, en películas, más
 * de su categoría; en series, las temporadas y sus capítulos.
 */
@Composable
fun DetailScreen(vm: AppViewModel, id: String) {
    val d by vm.data.collectAsState()
    val item = remember(id, vm.lib) { vm.channel(id) }
    if (item == null) {
        Box(Modifier.fillMaxSize().background(Fc.Noche)) {
            EmptyState("Ya no está en tu lista", "Puede que tu proveedor la haya quitado.", null, null, Icons.FILM)
        }
        return
    }
    val context = LocalContext.current
    val motion = LocalMotion.current
    LaunchedEffect(id) { vm.wantDetails(item) }
    val det = vm.vodDetails[id]
    val recents = vm.profileData(d).recents
    val byId = remember(recents) { recents.associateBy { it.channelId } }
    // Lo que este perfil ya terminó (en esta tele o en otra): id → cuándo.
    val vistos = vm.profileData(d).vistos
    val doneAt = remember(vistos) { vistos.entries.groupBy({ it.key.substringAfter('|') }, { it.value }).mapValues { (_, v) -> v.max() } }

    // Serie: temporadas y capítulos.
    var info by remember(id) { mutableStateOf<XtreamApi.SeriesInfo?>(null) }
    var infoError by remember(id) { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    if (item.isShow) {
        LaunchedEffect(id, attempt) {
            infoError = false
            vm.seriesInfo(item).onSuccess { info = it }.onFailure { infoError = true }
        }
    }
    val seasons = info?.seasons.orEmpty()
    val allEps = remember(info) { seasons.flatMap { it.episodes } }

    // Lo que se ve: la película, o el capítulo que dejaste a medias (si no, el primero).
    val target: Channel? = remember(item, allEps, recents, doneAt) {
        when {
            !item.isShow -> item
            allEps.isEmpty() -> null
            else -> {
                val last = recents.firstOrNull { r -> allEps.any { it.id == r.channelId } }
                // Si lo último fue terminar un capítulo, sigue el que viene.
                val done = allEps.withIndex().mapNotNull { (i, ep) -> doneAt[ep.id]?.let { i to it } }.maxByOrNull { it.second }
                if (done != null && (last == null || done.second > last.at)) allEps.getOrNull(done.first + 1) ?: allEps[done.first]
                else if (last == null) allEps.first() else {
                    val i = allEps.indexOfFirst { it.id == last.channelId }
                    if (vodFraction(last) >= 0.95f) allEps.getOrNull(i + 1) ?: allEps[i] else allEps[i]
                }
            }
        }
    }
    val tr: RecentItem? = target?.let { byId[it.id] }
    val started = tr != null && vodFraction(tr) in 0.01f..0.95f
    val seasonOf = { ep: Channel -> seasons.firstOrNull { s -> s.episodes.any { it.id == ep.id } } }
    fun zapFor(ch: Channel): List<Channel> = if (item.isShow) seasonOf(ch)?.episodes ?: listOf(ch) else listOf(ch)

    // La película de fondo (con sonido). Si pasas a verla en grande, el mismo reproductor sigue.
    val bg = remember { FitoPlayer(context, muted = false) }
    var handed by remember { mutableStateOf(false) }
    var firstFrame by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        val l = object : Player.Listener {
            override fun onRenderedFirstFrame() {
                firstFrame = true
            }
        }
        bg.exo.addListener(l)
        onDispose {
            bg.exo.removeListener(l)
            if (!handed) bg.release()
        }
    }
    LaunchedEffect(target?.id) {
        val t = target ?: return@LaunchedEffect
        firstFrame = false
        // Cuenta con límite de pantallas: no empieza sola de fondo (se queda la foto); se abre al elegir verla.
        if (com.fitotv.player.Conexiones.limitada(t.url)) return@LaunchedEffect
        delay(400)
        val at = if (started) tr!!.positionMs else 0L
        bg.play(t, if (at > 30_000) at - 3_000 else 0L)
    }

    fun watch(fromStart: Boolean) {
        val t = target ?: return
        if (bg.exo.playbackState != Player.STATE_IDLE) {
            if (fromStart) bg.exo.seekTo(0)
            android.util.Log.i("FitoDetalle", "pasa en grande en ${bg.exo.currentPosition / 1000} s")
            handed = true
            PlayerHandoff.give(bg, t.id)
            vm.go(Screen.Player(t.id, zapFor(t).map { it.id }, if (fromStart) 0L else bg.exo.currentPosition))
        } else {
            bg.stop()
            vm.play(t, zapFor(t), fromStart = fromStart)
        }
    }

    /** Otro capítulo: se corta el de fondo antes (para no ocupar dos pantallas de la cuenta). */
    fun playEpisode(ep: Channel, fromStart: Boolean = false) {
        bg.stop()
        vm.play(ep, zapFor(ep), fromStart = fromStart)
    }

    // El aviso de «Mi lista» (arriba a la derecha, unos segundos).
    var aviso by remember { mutableStateOf("") }
    var avisoN by remember { mutableIntStateOf(0) }

    // Tráiler a pantalla completa (Fito, 5 dic 2026): el del portal en español latino; si no, el del proveedor
    // o los demás que encontró el portal (si YouTube no deja ver uno fuera de su página, el siguiente).
    val extraT = vm.extras[item.id]
    LaunchedEffect(id) { if (!item.isEpisodio()) vm.quiereExtras(item, urgente = true, ficha = true) }
    val trailers = remember(extraT, det?.trailer) {
        listOfNotNull(
            extraT?.trailer?.takeIf { it.isNotEmpty() && extraT.trailerEs },
            det?.trailer?.takeIf { it.isNotEmpty() },
            extraT?.trailer?.takeIf { it.isNotEmpty() },
        ).plus(extraT?.trailers.orEmpty()).distinct()
    }
    var verTrailer by remember { mutableStateOf(false) }
    var abrioTrailer by remember { mutableStateOf(false) }
    // La lista se fija al abrir: si mientras lo ves llegan datos nuevos del portal, el tráiler no se cambia ni se corta.
    var listaTrailer by remember { mutableStateOf(emptyList<String>()) }
    var tActual by remember { mutableStateOf(0f) }
    var tTotal by remember { mutableStateOf(0f) }
    var tPausa by remember { mutableStateOf(false) }
    var tToque by remember { mutableIntStateOf(0) }
    // El idioma de cada tráiler (del portal) y lo de ▲ idioma y ▼ subtítulos.
    val idiomaDe = remember(extraT) {
        extraT?.trailers.orEmpty().zip(extraT?.trailersIdioma.orEmpty()).filter { it.second.isNotEmpty() }.toMap()
    }
    var idiomasT by remember { mutableStateOf(emptyMap<String, String>()) }
    var menuIdioma by remember { mutableStateOf(false) }
    var menuSel by remember { mutableIntStateOf(0) }
    var subs by remember { mutableStateOf(false) }
    var traeSubs by remember { mutableStateOf(false) }
    var tCargando by remember { mutableStateOf(false) }
    // Dónde iba cuando YouTube dejó de mandar el tráiler (null mientras va bien).
    var cortadoEn by remember { mutableStateOf<Float?>(null) }
    var trailerVa by remember { mutableIntStateOf(0) }
    var trailerSeVe by remember { mutableStateOf(false) }
    val trailerFr = remember { FocusRequester() }
    LaunchedEffect(verTrailer) {
        if (!verTrailer && abrioTrailer) {
            delay(60)
            runCatching { trailerFr.requestFocus() }
        }
    }
    var avisoVisible by remember { mutableStateOf(false) }
    LaunchedEffect(avisoN) {
        if (avisoN == 0) return@LaunchedEffect
        avisoVisible = true
        delay(2_600)
        avisoVisible = false
    }

    val main = remember { FocusRequester() }
    LaunchedEffect(target != null) {
        delay(120)
        runCatching { main.requestFocus() }
    }

    Box(Modifier.fillMaxSize().background(Fc.Noche)) {
        VideoSurface(bg, Modifier.fillMaxSize(), zoom = true)
        val photo by animateFloatAsState(if (firstFrame) 0f else 1f, tween(if (motion) 700 else 0), label = "foto")
        LaunchedEffect(item.id) { if (!item.isEpisodio()) vm.quiereExtras(item, urgente = true) }
        WideArt(
            vm.fondoAncho(item, grande = true),
            item.name,
            Modifier.fillMaxSize().graphicsLayer { alpha = photo },
            inset = false,
            onPortrait = { if (it) vm.fondoDe(item)?.let { u -> vm.imagenesMalas.add(u) } },
        )
        Box(Modifier.fillMaxSize().background(leftShade))
        Box(Modifier.fillMaxSize().background(bottomFade))

        Column(
            Modifier
                .padding(start = 80.dp, top = 34.dp)
                .width(680.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Ico(Icons.BACK, 16.dp, Fc.Muted, stroke = 2.2f)
                T(listOf(if (item.isShow) "Series" else "Películas", item.group).filter { it.isNotBlank() }.joinToString(" · "), size = 14.sp, color = Fc.Muted)
            }
            val logo = vm.extras[item.id]?.logo
            if (!logo.isNullOrBlank()) {
                com.fitotv.ui.screens.LogoOTitulo(item, logo, Modifier.height(124.dp).fillMaxWidth(0.8f), 52f, Alignment.CenterStart)
            } else {
                T(item.name, size = 52.sp, display = true, maxLines = 2, lineHeight = 54.sp, letterSpacing = (-0.8).sp)
            }
            DetailMeta(item, det, seasons.size, vm.extras[item.id]?.imdb.orEmpty(), vm.extras[item.id])
            val plot = det?.plot.orEmpty().ifEmpty { info?.plot.orEmpty() }.ifEmpty { vm.extras[item.id]?.sinopsis.orEmpty() }
            if (plot.isNotBlank()) T(plot, size = 17.sp, color = Color(0xFFECE8FF), maxLines = 3, lineHeight = 25.sp)
            // El del proveedor; si no trae, el de TMDB (se pide al portal una vez).
            val extra = vm.extras[item.id]
            var deTmdb by remember(item.id) { mutableStateOf(extra?.reparto.orEmpty() to extra?.direccion.orEmpty()) }
            LaunchedEffect(item.id, det?.cast, extra?.tmdb) {
                val tmdb = extra?.tmdb ?: 0L
                if (det?.cast.isNullOrBlank() && deTmdb.first.isBlank() && tmdb > 0) {
                    runCatching { withContext(Dispatchers.IO) { vm.account.reparto(item.isShow, tmdb) } }.getOrNull()?.let { deTmdb = it }
                }
            }
            val cast = det?.cast.orEmpty().ifBlank { deTmdb.first }
            val director = det?.director.orEmpty().ifBlank { deTmdb.second }
            if (cast.isNotBlank() || director.isNotBlank()) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (cast.isNotBlank()) T("Reparto: $cast", size = 14.5.sp, color = Fc.Muted)
                    if (director.isNotBlank()) T("Dirección: $director", size = 14.5.sp, color = Fc.Muted)
                }
            }
            Gap(h = 2.dp)
            // Con «Desde el inicio» y «Mi lista» pueden ser tres botones: la fila puede pasar del ancho del texto.
            Row(Modifier.wrapContentWidth(Alignment.Start, unbounded = true), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                val epLabel = target?.takeIf { item.isShow }?.let { "T${it.season.coerceAtLeast(1)} E${it.episode.coerceAtLeast(1)}" }
                when {
                    target == null && item.isShow -> BigButton(if (infoError) "Intentar otra vez" else "Cargando capítulos…", null, Icons.REFRESH, null, true, main) {
                        if (infoError) attempt += 1
                    }
                    started -> BigButton(if (epLabel != null) "Continuar $epLabel" else "Continuar viendo", remaining(tr), Icons.PLAY, vodFraction(tr), true, main) { watch(false) }
                    else -> BigButton(if (epLabel != null) "Ver $epLabel" else "Reproducir", null, Icons.PLAY, null, true, main) { watch(false) }
                }
                if (started) {
                    if (item.isShow) {
                        val first = allEps.firstOrNull()
                        BigButton("Desde el capítulo 1", null, Icons.RESTART, null, false, null) {
                            if (first != null) playEpisode(first, fromStart = true)
                        }
                    } else {
                        BigButton("Desde el inicio", null, Icons.RESTART, null, false, null) { watch(true) }
                    }
                }
                // Mi lista: el mismo botón la agrega y la quita.
                val guardada = vm.enMiLista(item, vm.profileData(d))
                BigButton(if (guardada) "En Mi lista" else "Mi lista", null, if (guardada) Icons.CHECK else Icons.PLUS, null, false, null) {
                    val quedo = vm.toggleMiLista(item)
                    val quien = vm.profile(d)?.name?.takeIf { it.isNotBlank() }
                    aviso = when {
                        quedo && quien != null -> "Agregada a la lista de $quien"
                        quedo -> "Agregada a Mi lista"
                        quien != null -> "Se quitó de la lista de $quien"
                        else -> "Se quitó de Mi lista"
                    }
                    avisoN += 1
                }
                if (trailers.isNotEmpty()) {
                    BigButton("Tráiler", null, Icons.CLAP, null, false, trailerFr) {
                        // El latino primero (Fito, 6 dic 2026), luego en el orden de siempre.
                        val orden = trailers.sortedBy { if (idiomaDe[it] == "lat") 0 else 1 }
                        // Se abre en la app de YouTube de la tele (Fito, 6 dic 2026: dentro de FitoTV, YouTube deja de
                        // mandar el video a medias en su tele). Si la tele no tiene la app, el de FitoTV como respaldo.
                        if (abrirEnYoutube(context, orden.first())) {
                            abrioTrailer = true
                            return@BigButton
                        }
                        listaTrailer = orden
                        idiomasT = idiomaDe
                        cortadoEn = null
                        menuIdioma = false
                        traeSubs = false
                        subs = false
                        trailerVa = 0
                        trailerSeVe = false
                        tActual = 0f
                        tTotal = 0f
                        tPausa = false
                        abrioTrailer = true
                        verTrailer = true
                    }
                }
            }
        }

        MiListaAviso(aviso, avisoN > 0 && avisoVisible, Modifier.align(Alignment.TopEnd).padding(end = 48.dp, top = 36.dp))

        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(bottom = 26.dp),
        ) {
            if (item.isShow) {
                if (seasons.isNotEmpty()) SeasonsRow(vm, item, info!!, byId, target) { ep -> playEpisode(ep) }
            } else {
                MoreLikeThis(vm, item) { bg.stop() }
            }
        }

        if (verTrailer) {
            // La película de fondo se pausa mientras ves el tráiler (y sigue al salir).
            DisposableEffect(Unit) {
                val sonaba = bg.exo.isPlaying
                bg.exo.pause()
                onDispose { if (sonaba && !handed) bg.exo.play() }
            }
            androidx.activity.compose.BackHandler { if (menuIdioma) menuIdioma = false else verTrailer = false }
            // Al salir, los subtítulos se apagan (las portadas usan el mismo reproductor).
            DisposableEffect(Unit) { onDispose { com.fitotv.player.TrailerHost.subtitulos(false) } }
            val videoAhora = listaTrailer.getOrNull(trailerVa)
            val idiomaAhora = videoAhora?.let { idiomasT[it] }
            // Los idiomas que sí hay, en el orden de siempre (latino, inglés, español, España, otro).
            val opciones = IDIOMAS_TRAILER.keys.filter { l -> listaTrailer.any { idiomasT[it] == l } }
            fun cambiarIdioma(l: String) {
                menuIdioma = false
                if (l == idiomaAhora) return
                listaTrailer = listaTrailer.filter { idiomasT[it] == l } + listaTrailer.filter { idiomasT[it] != l }
                trailerVa = 0
                trailerSeVe = false
                traeSubs = false
                tActual = 0f
                tTotal = 0f
                tPausa = false
                tToque++
            }
            val tapa = remember { FocusRequester() }
            LaunchedEffect(Unit) { runCatching { tapa.requestFocus() } }
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .focusRequester(tapa)
                    .focusable()
                    // OK pausa o sigue, ◀ ▶ brincan 10 s, Atrás sale; lo demás no pica nada de atrás.
                    .onPreviewKeyEvent { e ->
                        val k = e.nativeKeyEvent
                        if (k.keyCode == android.view.KeyEvent.KEYCODE_BACK) return@onPreviewKeyEvent false
                        val cortado = cortadoEn
                        if (k.action == android.view.KeyEvent.ACTION_DOWN && cortado != null) {
                            // YouTube lo cortó: OK lo abre en la app de YouTube en el mismo segundo; lo demás no hace nada.
                            if ((k.keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER || k.keyCode == android.view.KeyEvent.KEYCODE_ENTER) &&
                                k.repeatCount == 0
                            ) {
                                listaTrailer.getOrNull(trailerVa)?.let { v ->
                                    if (abrirEnYoutube(context, v, cortado.toInt())) verTrailer = false
                                }
                            }
                        } else if (k.action == android.view.KeyEvent.ACTION_DOWN && menuIdioma) {
                            // En la lista de idiomas: ▲ ▼ escogen, OK cambia; lo demás no hace nada.
                            when (k.keyCode) {
                                android.view.KeyEvent.KEYCODE_DPAD_UP -> menuSel = (menuSel - 1).coerceAtLeast(0)
                                android.view.KeyEvent.KEYCODE_DPAD_DOWN -> menuSel = (menuSel + 1).coerceAtMost(opciones.size - 1)
                                android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER ->
                                    if (k.repeatCount == 0) opciones.getOrNull(menuSel)?.let { cambiarIdioma(it) }
                                else -> Unit
                            }
                            tToque++
                        } else if (k.action == android.view.KeyEvent.ACTION_DOWN && trailerSeVe) {
                            when (k.keyCode) {
                                android.view.KeyEvent.KEYCODE_DPAD_UP -> {
                                    if (opciones.size >= 2) {
                                        menuSel = opciones.indexOf(idiomaAhora).coerceAtLeast(0)
                                        menuIdioma = true
                                    }
                                    tToque++
                                }
                                android.view.KeyEvent.KEYCODE_DPAD_DOWN -> {
                                    if (traeSubs && k.repeatCount == 0) {
                                        subs = !subs
                                        com.fitotv.player.TrailerHost.subtitulos(subs)
                                    }
                                    tToque++
                                }
                                android.view.KeyEvent.KEYCODE_DPAD_CENTER, android.view.KeyEvent.KEYCODE_ENTER,
                                android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, android.view.KeyEvent.KEYCODE_MEDIA_PLAY,
                                android.view.KeyEvent.KEYCODE_MEDIA_PAUSE -> if (k.repeatCount == 0) {
                                    if (tPausa) com.fitotv.player.TrailerHost.sigue() else com.fitotv.player.TrailerHost.pausa()
                                    tPausa = !tPausa
                                    tToque++
                                }
                                android.view.KeyEvent.KEYCODE_DPAD_LEFT, android.view.KeyEvent.KEYCODE_MEDIA_REWIND -> {
                                    com.fitotv.player.TrailerHost.salta(-10)
                                    tActual = (tActual - 10f).coerceAtLeast(0f)
                                    tToque++
                                }
                                android.view.KeyEvent.KEYCODE_DPAD_RIGHT, android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                                    com.fitotv.player.TrailerHost.salta(10)
                                    tActual = (tActual + 10f).coerceAtMost(tTotal.coerceAtLeast(tActual))
                                    tToque++
                                }
                                else -> tToque++
                            }
                        }
                        true
                    },
            ) {
                listaTrailer.getOrNull(trailerVa)?.let { video ->
                    com.fitotv.player.TrailerPreview(
                        video,
                        Modifier.fillMaxSize(),
                        cornerDp = 0,
                        completo = true,
                        onTiempo = { a, t, p ->
                            tActual = a
                            tTotal = t
                            tPausa = p
                        },
                        onPistas = { es -> traeSubs = es.isNotEmpty() },
                        onCargando = { tCargando = it },
                        onCortado = { cortadoEn = it },
                        onShown = { v ->
                            // Ya se veía y dejó de verse: terminó.
                            if (trailerSeVe && !v) verTrailer = false
                            trailerSeVe = v
                        },
                        onFail = { code ->
                            if (code == "tardó" || trailerVa + 1 >= listaTrailer.size) {
                                verTrailer = false
                                aviso = "Este tráiler no se pudo ver"
                                avisoN += 1
                            } else {
                                trailerVa += 1
                            }
                        },
                    )
                }
                // Mientras arranca (YouTube enseña sus botones los primeros segundos), la foto con un aviso.
                if (!trailerSeVe) {
                    Box(Modifier.fillMaxSize().background(Fc.Noche)) {
                        coil.compose.AsyncImage(
                            model = vm.fondoAncho(item, grande = true),
                            contentDescription = null,
                            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        Box(Modifier.fillMaxSize().background(Color(0xB30B0A24)))
                        Row(
                            Modifier.align(Alignment.Center),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            com.fitotv.ui.components.Spinner()
                            T("Cargando tráiler…", size = 22.sp, weight = FontWeight.SemiBold)
                        }
                    }
                }
                // Si a medio tráiler YouTube se para a cargar más de medio segundo: oscuro con «Cargando…» (no su
                // círculo chiquito sobre negro).
                var cargandoVisible by remember { mutableStateOf(false) }
                LaunchedEffect(tCargando, trailerSeVe) {
                    if (!tCargando || !trailerSeVe) { cargandoVisible = false; return@LaunchedEffect }
                    delay(600)
                    cargandoVisible = true
                }
                if (cargandoVisible && cortadoEn == null) {
                    Box(Modifier.fillMaxSize().background(Color(0xCC0B0A24)), contentAlignment = Alignment.Center) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            com.fitotv.ui.components.Spinner()
                            T("Cargando…", size = 22.sp, weight = FontWeight.SemiBold)
                        }
                    }
                }
                // YouTube dejó de mandar el tráiler: se ofrece terminarlo en la app de YouTube desde donde iba.
                cortadoEn?.let { seg ->
                    Box(Modifier.fillMaxSize().background(Color(0xEB0B0A24)), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            T("YouTube dejó de mandar el tráiler", size = 26.sp, weight = FontWeight.Bold)
                            T("Iba en ${"%d:%02d".format(seg.toInt() / 60, seg.toInt() % 60)}", size = 17.sp, color = Fc.Muted2)
                            Gap(h = 6.dp)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                com.fitotv.ui.components.Keycap("OK")
                                T("verlo completo en YouTube", size = 17.sp)
                                Gap(w = 14.dp)
                                com.fitotv.ui.components.Keycap("Atrás")
                                T("salir", size = 17.sp, color = Fc.Muted2)
                            }
                        }
                    }
                }
                // La barra de abajo: al abrir, al picar algo y mientras está en pausa; se esconde sola a los 3 s.
                var barra by remember { mutableStateOf(true) }
                LaunchedEffect(tToque, tPausa, trailerSeVe, menuIdioma) {
                    barra = true
                    if (!tPausa && !menuIdioma) {
                        delay(3_000)
                        barra = false
                    }
                }
                // El símbolo en medio: en pausa (❚❚), y unos 3 s al arrancar y al seguir (▶). Así además tapa el botón que
                // YouTube pone en medio en esos momentos (se quita solo a los 3 s).
                var centro by remember { mutableStateOf(false) }
                LaunchedEffect(tPausa, trailerSeVe) {
                    if (!trailerSeVe) return@LaunchedEffect
                    centro = true
                    if (!tPausa) {
                        delay(3_200)
                        centro = false
                    }
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = trailerSeVe && (tPausa || centro),
                    enter = androidx.compose.animation.fadeIn(),
                    exit = androidx.compose.animation.fadeOut(),
                    modifier = Modifier.align(Alignment.Center),
                ) {
                    Box(
                        Modifier.size(96.dp).clip(RoundedCornerShape(48.dp)).background(Color(0xF20B0A24)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (tPausa) {
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Box(Modifier.width(11.dp).height(36.dp).clip(RoundedCornerShape(3.dp)).background(Fc.Text))
                                Box(Modifier.width(11.dp).height(36.dp).clip(RoundedCornerShape(3.dp)).background(Fc.Text))
                            }
                        } else {
                            com.fitotv.ui.components.Ico(Icons.PLAY, 44.dp, Fc.Text, fill = true, modifier = Modifier.padding(start = 5.dp))
                        }
                    }
                }
                // ▲ idioma: la lista arriba a la derecha, solo con los idiomas que sí hay.
                if (menuIdioma) {
                    Column(
                        Modifier.align(Alignment.TopEnd).padding(top = 56.dp, end = 48.dp).width(280.dp)
                            .clip(RoundedCornerShape(16.dp)).background(Color(0xF514123A))
                            .border(1.dp, Color(0x59C9C3FF), RoundedCornerShape(16.dp)).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        T("Idioma del tráiler", size = 13.sp, color = Fc.Muted, modifier = Modifier.padding(start = 8.dp, top = 2.dp, bottom = 4.dp))
                        opciones.forEachIndexed { i, l ->
                            val sel = i == menuSel
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (sel) Fc.Text else Color.Transparent)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                val c = if (sel) Fc.Noche else Fc.Muted2
                                Box(Modifier.size(12.dp).clip(RoundedCornerShape(6.dp)).border(2.dp, c, RoundedCornerShape(6.dp))
                                    .background(if (l == idiomaAhora) c else Color.Transparent))
                                T(IDIOMAS_TRAILER[l]?.second.orEmpty(), size = 17.sp, weight = if (sel) FontWeight.Bold else FontWeight.Normal, color = c)
                            }
                        }
                    }
                }
                // YouTube pone su título arriba al arrancar y en pausa: una sombra lo tapa mientras se ve la barra.
                androidx.compose.animation.AnimatedVisibility(
                    visible = barra && trailerSeVe,
                    enter = androidx.compose.animation.fadeIn(),
                    exit = androidx.compose.animation.fadeOut(),
                    modifier = Modifier.align(Alignment.TopCenter),
                ) {
                    Box(Modifier.fillMaxWidth().height(110.dp).background(Brush.verticalGradient(listOf(Color(0xE60B0A24), Color.Transparent))))
                }
                androidx.compose.animation.AnimatedVisibility(
                    visible = barra || !trailerSeVe,
                    enter = androidx.compose.animation.fadeIn(),
                    exit = androidx.compose.animation.fadeOut(),
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) {
                    Column(
                        Modifier.fillMaxWidth()
                            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE60B0A24))))
                            .padding(start = 48.dp, end = 48.dp, top = 40.dp, bottom = 28.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            T(if (tPausa) "En pausa" else "Tráiler", size = 15.sp, weight = FontWeight.Bold, color = Fc.Muted2)
                            T(item.name, size = 20.sp, weight = FontWeight.Bold, maxLines = 1)
                            IDIOMAS_TRAILER[idiomaAhora]?.let { (corto, _) ->
                                Box(Modifier.clip(RoundedCornerShape(7.dp)).background(Fc.Menta).padding(horizontal = 8.dp, vertical = 2.dp)) {
                                    T(corto, size = 13.sp, weight = FontWeight.Bold, color = Fc.Noche)
                                }
                            }
                        }
                        if (tTotal > 0f) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                Box(Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x40FFFFFF))) {
                                    Box(Modifier.fillMaxWidth((tActual / tTotal).coerceIn(0f, 1f)).fillMaxHeight().background(Fc.Menta))
                                }
                                fun mmss(x: Float) = "%d:%02d".format(x.toInt() / 60, x.toInt() % 60)
                                T("${mmss(tActual)} / ${mmss(tTotal)}", size = 14.sp, color = Fc.Muted2)
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            com.fitotv.ui.components.Keycap("OK")
                            T(if (tPausa) "seguir" else "pausa", size = 14.sp, color = Fc.Muted2)
                            Gap(w = 10.dp)
                            com.fitotv.ui.components.Keycap("◀ ▶")
                            T("10 segundos", size = 14.sp, color = Fc.Muted2)
                            if (opciones.size >= 2) {
                                Gap(w = 10.dp)
                                com.fitotv.ui.components.Keycap("▲")
                                T("idioma", size = 14.sp, color = Fc.Muted2)
                            }
                            if (traeSubs) {
                                Gap(w = 10.dp)
                                com.fitotv.ui.components.Keycap("▼")
                                T(if (subs) "quitar subtítulos" else "subtítulos", size = 14.sp, color = Fc.Muted2)
                            }
                            Gap(w = 10.dp)
                            com.fitotv.ui.components.Keycap("Atrás")
                            T(if (menuIdioma) "cerrar" else "salir", size = 14.sp, color = Fc.Muted2)
                        }
                    }
                }
            }
        }
    }
}

/** ★ 7.4 | 2026 | 1 h 52 min | Comedia (solo lo que haya). */
@Composable
private fun DetailMeta(item: Channel, det: com.fitotv.data.VodDetails?, seasons: Int, rt: String = "", extra: com.fitotv.data.ExtraTitulo? = null) {
    val parts = ArrayList<String>()
    // Año y géneros del proveedor; si no los trae, los de TMDB. La clasificación («13+»), de TMDB.
    val anio = det?.year?.takeIf { it.isNotEmpty() } ?: extra?.estreno?.take(4)?.takeIf { it.length == 4 }
    if (anio != null) parts.add(anio)
    val s = if (seasons > 0) seasons else det?.seasons ?: 0
    if (item.isShow && s > 0) parts.add(if (s == 1) "1 temporada" else "$s temporadas")
    if (!item.isShow && det != null) durationText(det.durationMin).takeIf { it.isNotEmpty() }?.let { parts.add(it) }
    (det?.genre?.takeIf { it.isNotEmpty() } ?: extra?.generos?.takeIf { it.isNotEmpty() })?.let { parts.add(it) }
    // La de IMDb (del portal) si la hay; si no, la del proveedor.
    val rating = if (rt.isNotEmpty()) "" else det?.rating.orEmpty()
    val clasif = extra?.clasif.orEmpty()
    if (parts.isEmpty() && rating.isEmpty() && rt.isEmpty() && clasif.isEmpty()) return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (clasif.isNotEmpty()) {
            Box(Modifier.border(1.5.dp, Color(0x99F5F7FF), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 1.dp)) {
                T(clasif, size = 15.sp, weight = FontWeight.Bold, color = Color(0xFFECE8FF))
            }
        }
        if (rating.isNotEmpty()) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Ico(Icons.STAR, 15.dp, Fc.Ambar, fill = true)
                T(rating, size = 16.sp, weight = FontWeight.Bold, color = Fc.Ambar)
            }
        }
        if (rt.isNotEmpty()) ImdbNota(rt, 16f)
        parts.forEachIndexed { i, p ->
            if (i > 0 || rating.isNotEmpty() || rt.isNotEmpty()) T("|", size = 16.sp, color = Color(0xFF8A84C8))
            T(p, size = 16.sp, color = Color(0xFFECE8FF))
        }
    }
}

/** Botón grande redondo; con [progress], la barrita de lo que llevas. */
@Composable
private fun BigButton(label: String, sub: String?, icon: String, progress: Float?, primary: Boolean, fr: FocusRequester?, onClick: () -> Unit) {
    FocusBox(
        onClick = onClick,
        focusRequester = fr,
        modifier = Modifier.height(58.dp),
        shape = RoundedCornerShape(29.dp),
        radius = 29.dp,
        bg = if (primary) Fc.Azul else Color(0xD916143F),
        focusedBg = Color.White,
    ) { f ->
        Row(
            Modifier
                .height(58.dp)
                .padding(start = 20.dp, end = 26.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val fg = if (f) Fc.Noche else Color.White
            Ico(icon, 22.dp, fg, fill = icon == Icons.PLAY)
            Column {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    T(label, size = 18.sp, weight = FontWeight.ExtraBold, color = fg)
                    if (sub != null) T(sub, size = 13.sp, weight = FontWeight.SemiBold, color = fg.copy(alpha = 0.75f), modifier = Modifier.padding(bottom = 1.dp))
                }
                if (progress != null) {
                    Gap(h = 6.dp)
                    Box(Modifier.width(220.dp).height(4.dp).background(if (f) Color(0xFFCFCBF5) else Color(0x4DF5F7FF), RoundedCornerShape(2.dp))) {
                        Box(Modifier.fillMaxWidth(progress.coerceIn(0.02f, 1f)).height(4.dp).background(if (f) Fc.Azul else Fc.Menta, RoundedCornerShape(2.dp)))
                    }
                }
            }
        }
    }
}

/** «Agregada a la lista de Ana»: una pastilla clara con su palomita, que se desvanece sola. */
@Composable
private fun MiListaAviso(text: String, visible: Boolean, modifier: Modifier) {
    val motion = LocalMotion.current
    val a by animateFloatAsState(if (visible) 1f else 0f, tween(if (motion) 260 else 0), label = "aviso")
    if (a == 0f || text.isEmpty()) return
    Row(
        modifier
            .graphicsLayer { alpha = a; translationY = (1f - a) * -12f }
            .height(44.dp)
            .background(Color(0xFFF5F7FF), RoundedCornerShape(22.dp))
            .padding(start = 10.dp, end = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(26.dp).background(Fc.Menta, RoundedCornerShape(13.dp)), contentAlignment = Alignment.Center) {
            Ico(Icons.CHECK, 16.dp, Fc.Noche, stroke = 2.6f)
        }
        T(text, size = 15.sp, weight = FontWeight.ExtraBold, color = Fc.Noche)
    }
}

/** "Más de Comedia": otras de la misma categoría. */
@Composable
private fun MoreLikeThis(vm: AppViewModel, item: Channel, beforeOpen: () -> Unit) {
    val more = remember(item.id, vm.lib) {
        vm.catalog(ContentKind.MOVIE).byCat[item.group].orEmpty().filter { it.id != item.id }.take(20)
    }
    if (more.isEmpty()) return
    T("Más de ${item.group}", size = 21.sp, display = true, modifier = Modifier.padding(start = 80.dp))
    Gap(h = 8.dp)
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(start = 80.dp, top = 8.dp, end = 56.dp, bottom = 4.dp),
    ) {
        itemsIndexed(more, key = { _, c -> c.id }) { _, m ->
            FocusBox(
                onClick = {
                    beforeOpen()
                    vm.go(Screen.Movie(m.id))
                },
                modifier = Modifier.size(130.dp, 195.dp),
                radius = 14.dp,
                shape = RoundedCornerShape(14.dp),
                zoom = 1.05f,
            ) {
                PosterArt(m, Modifier.fillMaxSize(), fontSize = 26f)
            }
        }
    }
}

/** Las temporadas y, abajo, sus capítulos a lo ancho (lo que ya viste lleva su barrita). */
@Composable
private fun SeasonsRow(vm: AppViewModel, show: Channel, info: XtreamApi.SeriesInfo, byId: Map<String, RecentItem>, target: Channel?, onPlay: (Channel) -> Unit) {
    val start = remember(info, target) { info.seasons.indexOfFirst { s -> s.episodes.any { it.id == target?.id } }.coerceAtLeast(0) }
    var season by remember(info) { mutableIntStateOf(start) }
    val current = info.seasons[season.coerceIn(0, info.seasons.lastIndex)]
    if (info.seasons.size > 1) {
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(start = 80.dp, end = 56.dp, top = 4.dp, bottom = 4.dp),
        ) {
            itemsIndexed(info.seasons, key = { _, s -> s.number }) { idx, s ->
                val sel = idx == season
                FocusBox(
                    onClick = { season = idx },
                    onFocus = { season = idx },
                    modifier = Modifier.height(40.dp),
                    shape = RoundedCornerShape(20.dp),
                    radius = 20.dp,
                    bg = if (sel) Color.White else Color(0xD916143F),
                    focusedBg = if (sel) Color.White else Fc.S3,
                ) {
                    Box(Modifier.height(40.dp).padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
                        T(s.name, size = 15.sp, weight = FontWeight.Bold, color = if (sel) Fc.Noche else Fc.Muted2)
                    }
                }
            }
        }
        Gap(h = 10.dp)
    }
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        contentPadding = PaddingValues(start = 80.dp, top = 6.dp, end = 56.dp, bottom = 4.dp),
    ) {
        itemsIndexed(current.episodes, key = { _, e -> e.id }) { _, ep ->
            EpisodeCard(ep, byId[ep.id], 232.dp) {
                vm.markReturn("series-${show.id}", ep.id)
                onPlay(ep)
            }
        }
    }
}

@Composable
private fun EpisodeCard(ep: Channel, r: RecentItem?, width: Dp, onClick: () -> Unit) {
    val title = remember(ep.name) {
        SeriesNames.parse(ep.name)?.title?.takeIf { it.isNotBlank() } ?: ep.name.takeIf { !it.startsWith(ep.group) } ?: ""
    }
    val fraction = vodFraction(r)
    Column(Modifier.width(width)) {
        FocusBox(
            onClick = onClick,
            modifier = Modifier.size(width, width * (9f / 16f)),
            radius = 12.dp,
            shape = RoundedCornerShape(12.dp),
            zoom = 1.04f,
        ) {
            WideArt(ep.logo, ep.name, Modifier.fillMaxSize(), inset = false)
            if (fraction > 0f) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color(0xBF0B0A24))) {
                    Box(Modifier.fillMaxWidth(fraction).height(4.dp).background(Fc.Menta))
                }
            }
        }
        Gap(h = 9.dp)
        val n = if (ep.episode > 0) "${ep.episode}. " else ""
        T(n + title.ifBlank { "Episodio" }, size = 14.sp, weight = FontWeight.Bold)
        if (fraction >= 0.95f) T("Visto", size = 12.5.sp, color = Fc.Dim)
        else if (fraction > 0f) T(remaining(r), size = 12.5.sp, color = Fc.Dim)
    }
}

/** Los idiomas de los tráilers que manda el portal: lo corto (junto al nombre) y lo largo (en la lista de ▲ idioma). */
internal val IDIOMAS_TRAILER = linkedMapOf(
    "lat" to ("Latino" to "Español latino"),
    "en" to ("Inglés" to "Inglés"),
    "es" to ("Español" to "Español"),
    "esp" to ("España" to "Español de España"),
    "otro" to ("Otro" to "Otro idioma"),
)

/**
 * Abre el video en la app de YouTube de la tele (la de Google TV / Android TV, la de Fire TV o la que tenga para los
 * enlaces de YouTube), en el segundo [seg]. Con Atrás se regresa a FitoTV. false si la tele no tiene ninguna.
 */
internal fun abrirEnYoutube(context: android.content.Context, id: String, seg: Int = 0): Boolean {
    val web = android.net.Uri.parse("https://www.youtube.com/watch?v=$id" + if (seg > 0) "&t=${seg}s" else "")
    val intentos = listOf(
        android.content.Intent(android.content.Intent.ACTION_VIEW, web).setPackage("com.google.android.youtube.tv"),
        android.content.Intent(android.content.Intent.ACTION_VIEW, web).setPackage("com.amazon.firetv.youtube"),
        android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("vnd.youtube:$id")),
        android.content.Intent(android.content.Intent.ACTION_VIEW, web).setPackage("com.google.android.youtube"),
    )
    for (i in intentos) {
        if (runCatching { context.startActivity(i) }.isSuccess) {
            android.util.Log.i("FitoTrailer", "tráiler en la app de YouTube: ${i.`package` ?: i.data?.scheme}")
            return true
        }
    }
    return false
}
