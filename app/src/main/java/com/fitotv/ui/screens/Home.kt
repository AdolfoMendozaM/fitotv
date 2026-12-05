package com.fitotv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.fitotv.data.AppData
import com.fitotv.data.nombreVisible
import com.fitotv.data.Channel
import com.fitotv.data.ContentKind
import com.fitotv.data.Playlist
import com.fitotv.data.RecentItem
import com.fitotv.player.Frames
import com.fitotv.player.LivePreview
import com.fitotv.ui.AppViewModel
import com.fitotv.ui.Library
import com.fitotv.ui.Screen
import com.fitotv.ui.components.ChannelLogo
import com.fitotv.ui.components.EmptyState
import com.fitotv.ui.components.FocusBox
import com.fitotv.ui.components.Gap
import com.fitotv.ui.components.Ico
import com.fitotv.ui.components.Icons
import com.fitotv.ui.components.MainScaffold
import com.fitotv.ui.components.PrimaryButton
import com.fitotv.ui.components.ProgressBar
import com.fitotv.ui.components.Spinner
import com.fitotv.ui.components.Tab
import com.fitotv.ui.rememberEntryFocus
import com.fitotv.ui.theme.Fc
import com.fitotv.ui.theme.T
import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Animatable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Inicio: arriba "Viste hace poco" (tu último canal en grande y en vivo, y tres más del mismo
 * estilo con la última imagen que viste), luego lo que dejaste a medias y lo recién añadido.
 */
@Composable
fun HomeScreen(vm: AppViewModel) {
    val d by vm.data.collectAsState()
    val list = vm.activeList(d)
    val profile = vm.profile(d)
    MainScaffold(vm, Tab.HOME) {
        when {
            list == null && vm.lanzamiento -> EmptyState(
                "Todavía no tienes listas",
                "Fito te las agrega desde su portal. En cuanto lo haga, aparecen aquí solas.",
                null,
                null,
            )
            list == null -> EmptyState(
                "Agrega tu primera lista",
                "Con un enlace, un archivo o el usuario y contraseña de tu proveedor.",
                "Agregar una lista",
                { vm.go(Screen.AddList(firstTime = false)) },
            )
            vm.channels.isEmpty() && vm.loading -> Box(
                // Al centro de la tele (no del espacio a la derecha del menú lateral).
                Modifier.fillMaxSize().offset(x = (-40).dp),
                contentAlignment = Alignment.Center,
            ) { Spinner(48.dp) }
            vm.channels.isEmpty() -> EmptyState(
                if (profile?.kids == true) "No hay canales infantiles aquí" else "Esta lista no tiene canales",
                if (profile?.kids == true) "Esta lista no trae un grupo Infantil. Prueba con otra lista." else "Revisa la lista o elige otra.",
                "Cambiar de lista",
                { vm.go(Screen.Lists) },
            )
            else -> HomeContent(vm, list, d)
        }
    }
}

private val dayFmt = SimpleDateFormat("EEEE d 'de' MMMM", Locale("es", "MX"))
private val shortDay = SimpleDateFormat("d MMM", Locale("es", "MX"))
private val shortDayYear = SimpleDateFormat("d MMM yyyy", Locale("es", "MX"))

/** "Añadida hoy", "Añadida ayer", "Hace 3 días", "Añadida el 12 nov". */
private fun addedLabel(at: Long, now: Long): String {
    val days = ((startOfDay(now) - startOfDay(at)) / 86_400_000L).toInt()
    return when {
        days <= 0 -> "Añadida hoy"
        days == 1 -> "Añadida ayer"
        days < 7 -> "Hace $days días"
        days < 300 -> "Añadida el ${shortDay.format(Date(at)).replace(".", "")}"
        else -> "Añadida el ${shortDayYear.format(Date(at)).replace(".", "")}"
    }
}

fun startOfDay(t: Long): Long {
    val c = java.util.Calendar.getInstance()
    c.timeInMillis = t
    c.set(java.util.Calendar.HOUR_OF_DAY, 0)
    c.set(java.util.Calendar.MINUTE, 0)
    c.set(java.util.Calendar.SECOND, 0)
    c.set(java.util.Calendar.MILLISECOND, 0)
    return c.timeInMillis
}

@Composable
private fun HomeContent(vm: AppViewModel, list: Playlist, d: AppData) {
    val liveRecents = remember(d, vm.byId) { vm.recents(kindLive = true).take(4) }
    val vodRecents = remember(d, vm.byId) { vm.recents(kindLive = false) }
    val newMovies = remember(vm.lib) { vm.recienAgregadas(series = false) }
    val newShows = remember(vm.lib) { vm.recienAgregadas(series = true) }
    val topPelis = vm.topPeliculas
    val topSeries = vm.topSeries
    val recentMap = remember(d) { vm.profileData(d).recents.associateBy { it.channelId } }
    val miLista = remember(d, vm.byId) { vm.miLista(vm.profileData(d)) }
    val ef = rememberEntryFocus(vm, "home", list.id)
    val now = rememberNow()
    // Novedades: lo más nuevo, solo con imagen horizontal (se piden los detalles para saberlo).
    val candidatas = remember(vm.lib) { vm.candidatasNovedades() }
    // Al proveedor de la Fuente se le pide poquito y sin prisa (las imágenes y descripciones salen del
    // portal): solo las que no trajeron imagen del portal, unas cuantas y unos segundos después de abrir.
    LaunchedEffect(candidatas) {
        delay(4_000)
        candidatas.filter { vm.fondoDe(it) == null }.take(6).forEach { vm.wantDetails(it) }
    }
    // Las que no traen foto horizontal (o la traen vertical): se le pide al portal la de TMDB.
    // Se vigila sin leerlo al armar Inicio: cada dato que llega de una portada ya no vuelve a armar
    // la pantalla completa (con todas sus filas), que era lo que trababa al pasar de una portada a otra.
    LaunchedEffect(candidatas) {
        androidx.compose.runtime.snapshotFlow { vm.vodDetails.size to vm.imagenesMalas.size }.collectLatest {
            kotlinx.coroutines.delay(600)
            vm.pedirFondos(candidatas)
        }
    }
    // Eventos de la guía: máximo 2 en Novedades; todos en «En vivo y más tarde».
    // La guía se vigila sin leerla al armar Inicio: cada pedazo de guía que llega ya no rearma la pantalla.
    LaunchedEffect(now / 600_000L) {
        androidx.compose.runtime.snapshotFlow { System.identityHashCode(vm.epg) * 31 + System.identityHashCode(vm.lib) }.collectLatest { vm.revisarEventos() }
    }
    val eventosNov = vm.eventosParaNovedades(now)
    val eventosFila = vm.eventos.filter { it.enFila }
    // Solo cambia (y vuelve a armar Inicio) cuando de verdad entra o sale un título de Novedades.
    val titulosNov by remember(candidatas) { androidx.compose.runtime.derivedStateOf { vm.novedades(candidatas) } }
    val novedades: List<Novedad> = remember(eventosNov, titulosNov) {
        eventosNov.map { Novedad.DeEvento(it) } + titulosNov.take(8 - eventosNov.size).map { Novedad.Titulo(it) }
    }
    fun usarEvento(e: com.fitotv.data.Evento) {
        if (e.sinCanal && e.enVivo(System.currentTimeMillis())) {
            vm.toast = com.fitotv.ui.Toast("Ese canal no está en tu lista", e.canal.name)
        } else if (e.enVivo(System.currentTimeMillis())) {
            vm.markReturn("home", "ev:" + e.clave)
            vm.play(e.canal, listOf(e.canal))
        } else vm.alternarAviso(e)
    }
    val heroFr = remember { FocusRequester() }
    var heroListo by remember { mutableStateOf(false) }
    LaunchedEffect(novedades.isNotEmpty()) {
        // Al entrar a Inicio (no al regresar de algo), el foco empieza en Novedades.
        if (novedades.isNotEmpty() && ef.backKey == null && !heroListo) {
            heroListo = true
            delay(160)
            runCatching { heroFr.requestFocus() }
        }
    }
    // La primera vez en esta tele (con cuenta): el recorrido de la app, cuando Inicio ya se acomodó.
    LaunchedEffect(Unit) {
        if (vm.lanzamiento && !d.settings.recorridoVisto) {
            delay(1_800)
            if (vm.screen is Screen.Home && !vm.data.value.settings.recorridoVisto) vm.go(Screen.Recorrido)
        }
    }
    // El Top 10 de hoy (como mucho una vez por hora; el portal lo calcula en la mañana).
    LaunchedEffect(Unit) { vm.cargarTop10() }
    // Los números del Top 10 se pintan en otro hilo antes de que su fila llegue a la pantalla.
    val densidadTop = androidx.compose.ui.platform.LocalDensity.current
    LaunchedEffect(topPelis.isNotEmpty() || topSeries.isNotEmpty()) {
        if (topPelis.isNotEmpty() || topSeries.isNotEmpty()) { prepararNumerosTop(195.dp, densidadTop); prepararNumerosTop(210.dp, densidadTop) }
    }
    // Recién elegiste perfil: todo entra en cascada (menú, Novedades y filas).
    val motion = com.fitotv.ui.components.LocalMotion.current
    val entrada = remember { Animatable(if (motion && vm.entradaInicio) 0f else 1f) }
    LaunchedEffect(Unit) {
        vm.entradaInicio = false
        if (entrada.value < 1f) entrada.animateTo(1f, tween(900, easing = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)))
    }
    fun Modifier.cascada(desde: Float) = graphicsLayer {
        val p = ((entrada.value - desde) / 0.5f).coerceIn(0f, 1f)
        alpha = p
        translationY = (1f - p) * 26.dp.toPx()
    }

    fun openVod(ch: Channel, key: String) {
        vm.markReturn("home", key)
        if (ch.isShow) vm.go(Screen.Series(ch.id)) else vm.go(Screen.Movie(ch.id))
    }

    // Las pestañas de tus listas se quedan fijas arriba; lo demás se desplaza debajo (y se desvanece al
    // pasar por debajo de ellas). Las filas de portadas llegan hasta la orilla; lo demás lleva su margen.
    Column(Modifier.fillMaxSize()) {
    Box(Modifier.padding(start = 56.dp, end = 56.dp, top = 30.dp, bottom = 6.dp).cascada(0.1f)) { TopBar(vm, list, now) }
    val cf = rememberColumnaFocus()
    LazyColumn(
        Modifier
            .weight(1f)
            .fillMaxWidth()
            .columnaEntry(cf)
            // Arriba se desvanece con el color de la pantalla encima (antes la lista entera se volvía a pintar
            // aparte en cada cuadro para desvanecerla: era lo que más trababa al subir y bajar).
            .drawWithContent {
                drawContent()
                drawRect(Brush.verticalGradient(0f to Fc.Noche, 1f to Fc.Noche.copy(alpha = 0f), endY = 24.dp.toPx()), size = androidx.compose.ui.geometry.Size(size.width, 24.dp.toPx()))
            },
        contentPadding = PaddingValues(top = 24.dp, bottom = 56.dp),
        verticalArrangement = Arrangement.spacedBy(30.dp),
    ) {
        if (novedades.isNotEmpty()) fila(cf, "novedades") {
            Box(
                Modifier
                    .padding(start = 56.dp, end = 0.dp)
                    .graphicsLayer {
                        val p = ((entrada.value - 0.15f) / 0.5f).coerceIn(0f, 1f)
                        alpha = p
                        scaleX = 1.04f - 0.04f * p
                        scaleY = scaleX
                    }
            ) {
                NovedadesHero(
                    vm, novedades, heroFr, now, onOpen = { ch -> openVod(ch, "n:" + ch.id) }, onEvento = { usarEvento(it) },
                    regreso = ef.back.takeIf { ef.backKey?.startsWith("n:") == true },
                    regresoClave = ef.backKey?.takeIf { it.startsWith("n:") }?.removePrefix("n:"),
                )
            }
        }
        if (eventosFila.isNotEmpty()) fila(cf, "eventos") {
            val rf = rememberRowFocus()
            Box(Modifier.cascada(0.25f)) {
                PosterLine("En vivo y más tarde", rf, gap = 20.dp) {
                    itemsIndexed(eventosFila, key = { _, e -> e.clave }) { i, e ->
                        TarjetaEvento(e, now, e.clave in vm.avisarme, ef.of("ev:" + e.clave, false), rowItem(rf, i)) { usarEvento(e) }
                    }
                }
            }
        }
        fila(cf, "recientes") {
            if (liveRecents.isEmpty()) {
                Column(Modifier.padding(horizontal = 56.dp).cascada(0.3f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    T("Viste hace poco", size = 24.sp, display = true)
                    StartBlock(onGo = { vm.openTab(Screen.Tv) }, fr = ef.first)
                }
            } else {
                // Tiras compactas: logo, lo que pasa ahora, cuándo lo viste y su avance. Nada se reproduce solo.
                val rf = rememberRowFocus()
                val tiras = remember(d, vm.byId) { vm.recents(kindLive = true).take(10) }
                val zap = tiras.map { it.first }
                Box(Modifier.cascada(0.3f)) {
                    PosterLine("Viste hace poco", rf, gap = 16.dp) {
                        itemsIndexed(tiras, key = { _, p -> "t" + p.first.id }) { i, (ch, r) ->
                            TiraReciente(vm, ch, r, now, ef.of("t:" + ch.id, i == 0), rowItem(rf, i), pin = i) {
                                vm.markReturn("home", "t:" + ch.id)
                                vm.play(ch, zap)
                            }
                        }
                    }
                }
            }
        }
        if (vodRecents.isNotEmpty()) {
            fila(cf, "sigue") {
                val rf = rememberRowFocus()
                PosterLine("Sigue viendo", rf, gap = 18.dp) {
                    itemsIndexed(vodRecents, key = { _, p -> "c" + p.first.id }) { i, (ch, r) ->
                        ContinueCard(vm, ch, vodFraction(r), remaining(r), 300.dp, ef.of("c:" + ch.id, false), rowItem(rf, i), pin = i) {
                            // "Sigue viendo" sigue directo, sin pasar por la pantalla de la película.
                            vm.markReturn("home", "c:" + ch.id)
                            vm.play(ch, listOf(ch))
                        }
                    }
                }
            }
        }
        if (miLista.isNotEmpty()) {
            fila(cf, "milista") {
                val rf = rememberRowFocus()
                val note = if (miLista.size == 1) "1 título guardado" else "${miLista.size} títulos guardados"
                PosterLine("Mi lista", rf, note = note) {
                    itemsIndexed(miLista, key = { _, c -> "l" + c.id }) { i, ch ->
                        val r = recentMap[ch.id]
                        OpeningPoster(
                            vm, ch, 150.dp, 225.dp, r?.let { vodFraction(it) } ?: 0f, ef.of("l:" + ch.id, false),
                            vm.miListaSub(ch),
                            onClick = { openVod(ch, "l:" + ch.id) },
                            resumeMs = r?.positionMs ?: 0L,
                            modifier = rowItem(rf, i),
                            pin = i,
                            next = miLista.subList((i + 1).coerceAtMost(miLista.size), (i + 3).coerceAtMost(miLista.size)),
                            early = i < 2,
                        )
                    }
                }
            }
        }
        // Top 10 en FitoTV: lo más visto por la familia esta semana y tendencias (el portal lo arma cada mañana).
        if (topPelis.isNotEmpty()) {
            fila(cf, "top-pelis") {
                val rf = rememberRowFocus()
                FilaTop10(
                    vm, "Top 10 películas en FitoTV", "Lo más visto por tu familia y tendencias", topPelis, 130.dp, 195.dp, rf,
                    inicio = 56.dp, separacion = 26.dp, tituloTam = 24f,
                    foco = { _, p -> ef.of("tp:" + p.ch.id, false) },
                ) { p -> openVod(p.ch, "tp:" + p.ch.id) }
            }
        }
        if (newMovies.isNotEmpty()) {
            fila(cf, "pelis") {
                val rf = rememberRowFocus()
                PosterLine("Películas recién añadidas", rf) {
                    itemsIndexed(newMovies, key = { _, c -> "m" + c.id }) { i, ch ->
                        val r = recentMap[ch.id]
                        OpeningPoster(
                            vm, ch, 150.dp, 225.dp, r?.let { vodFraction(it) } ?: 0f, ef.of("m:" + ch.id, false),
                            if (ch.added > 0) addedLabel(ch.added * 1000, now) else ch.group,
                            onClick = { openVod(ch, "m:" + ch.id) },
                            resumeMs = r?.positionMs ?: 0L,
                            modifier = rowItem(rf, i),
                            pin = i,
                            next = newMovies.subList((i + 1).coerceAtMost(newMovies.size), (i + 3).coerceAtMost(newMovies.size)),
                            early = i < 2,
                        )
                    }
                }
            }
        }
        if (topSeries.isNotEmpty()) {
            fila(cf, "top-series") {
                val rf = rememberRowFocus()
                FilaTop10(
                    vm, "Top 10 series en FitoTV", "Lo más visto por tu familia y tendencias", topSeries, 130.dp, 195.dp, rf,
                    inicio = 56.dp, separacion = 26.dp, tituloTam = 24f,
                    foco = { _, p -> ef.of("ts:" + p.ch.id, false) },
                ) { p -> openVod(p.ch, "ts:" + p.ch.id) }
            }
        }
        if (newShows.isNotEmpty()) {
            fila(cf, "series") {
                val rf = rememberRowFocus()
                PosterLine("Series recién añadidas", rf) {
                    itemsIndexed(newShows, key = { _, c -> "s" + c.id }) { i, ch ->
                        OpeningPoster(
                            vm, ch, 150.dp, 225.dp, 0f, ef.of("s:" + ch.id, false),
                            if (ch.added > 0) addedLabel(ch.added * 1000, now) else ch.group,
                            onClick = { openVod(ch, "s:" + ch.id) },
                            modifier = rowItem(rf, i),
                            pin = i,
                            next = newShows.subList((i + 1).coerceAtMost(newShows.size), (i + 3).coerceAtMost(newShows.size)),
                            early = i < 2,
                        )
                    }
                }
            }
        }
    }
    }
}

/** La lista (sin moverla de lugar) y, a la derecha, la fecha y la hora. */
@Composable
private fun TopBar(vm: AppViewModel, list: Playlist, now: Long) {
    BarraListas(vm, list, now)
}

/** Sin canales vistos todavía: una invitación a TV en lugar de un hueco. */
@Composable
private fun StartBlock(onGo: () -> Unit, fr: FocusRequester?) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(150.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Fc.S1)
            .border(1.dp, Fc.Line2, RoundedCornerShape(22.dp))
            .padding(horizontal = 32.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Box(Modifier.size(64.dp).clip(CircleShape).background(Fc.S3), contentAlignment = Alignment.Center) {
            Ico(Icons.CONTROL, 30.dp, Fc.Num)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            T("Aquí van a aparecer los canales que veas", size = 20.sp, weight = FontWeight.SemiBold)
            T("Con lo que están pasando ahora, para regresar con un solo botón.", size = 15.sp, color = Fc.Muted)
        }
        PrimaryButton("Ver canales", onClick = onGo, icon = Icons.PLAY, height = 48.dp, focusRequester = fr)
    }
}

/**
 * Tu último canal en grande y en vivo; a la derecha, tres más del mismo estilo y del mismo alto
 * en total. Siempre son cuatro: si todavía no has visto tantos canales, se completan con tus
 * favoritos (o los primeros de la lista). El grande está en vivo aunque bajes a las películas:
 * sin sonido, y con sonido cuando lo seleccionas. Los chicos muestran el logo del canal y se
 * ponen en vivo con sonido al seleccionarlos; mientras tanto el grande se pausa (muestra su
 * logo), así solo hay una señal a la vez y no se ocupa otra pantalla de la cuenta. También se
 * pausa mientras suena el fragmento de una película (también usa la cuenta del proveedor).
 */
/** Una tira de «Viste hace poco»: el logo, lo que pasa ahora en ese canal, cuándo lo viste y el avance. */
@Composable
private fun TiraReciente(vm: AppViewModel, ch: Channel, r: RecentItem, now: Long, fr: FocusRequester?, modifier: Modifier, pin: Int, onClick: () -> Unit) {
    LaunchedEffect(ch.id) { vm.wantEpg(ch) }
    val (cur, sigue) = vm.epgFor(ch)
    // La fila se recorre con el foco (la tira elegida queda al inicio, como las portadas).
    val rowPin = LocalRowPin.current
    FocusBox(
        onClick = onClick,
        onFocusChange = { if (it) rowPin?.focus(pin) },
        focusRequester = fr,
        // La orilla clara siempre se ve, también sin el foco (como Novedades).
        modifier = modifier.width(370.dp).height(108.dp).border(2.dp, Color(0x80C9C3FF), RoundedCornerShape(16.dp)),
        shape = RoundedCornerShape(16.dp),
        radius = 16.dp,
        bg = Fc.S1,
        focusedBg = Fc.Azul,
        zoom = 1.04f,
    ) { f ->
        Row(
            Modifier.fillMaxSize().padding(start = 12.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ChannelLogo(ch.nombreVisible, ch.logo, width = 64.dp, height = 64.dp, corner = 14.dp, fontSize = 15f)
            // El canal, lo que pasa, su avance con lo que le falta y lo que sigue.
            val tenue = if (f) Color(0xFFECE8FF) else Fc.Muted
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val evento = if (cur == null) com.fitotv.data.EventosEnNombre.de(ch) else null
                T(evento?.cuando(now) ?: ch.nombreVisible, size = 12.sp, color = tenue)
                T(cur?.title ?: evento?.titulo ?: "En vivo", size = 16.sp, weight = FontWeight.Bold)
                if (cur != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ProgressBar(progressOf(cur, now), 110.dp, 4.dp, track = if (f) Color(0xFF8F75FF) else Fc.Track)
                        T(minutesLeft(cur, now), size = 12.sp, color = tenue)
                    }
                }
                if (sigue != null) {
                    Row {
                        T("Sigue ${hhmm(sigue.start)}", size = 12.5.sp, weight = FontWeight.Bold, color = if (f) Color.White else Color(0xFFD9D5FF))
                        T(" · ${sigue.title}", size = 12.5.sp, color = tenue)
                    }
                }
            }
        }
    }
}

@Composable
private fun RecentsBlock(vm: AppViewModel, recents: List<Pair<Channel, RecentItem>>, now: Long, ef: com.fitotv.ui.EntryFocus) {
    var liveIdx by remember(recents.firstOrNull()?.first?.id) { mutableIntStateOf(0) }
    var inside by remember { mutableStateOf(true) }
    val fillers = remember(recents, vm.lib, vm.data.value) {
        vm.homeFillers(recents.map { it.first.id }.toSet(), 4 - recents.size)
    }
    val tiles: List<Triple<Channel, RecentItem?, Boolean>> =
        recents.map { Triple(it.first, it.second, false) } + fillers.map { Triple(it.first, null, it.second) }
    val zap = tiles.map { it.first }
    fun play(i: Int) {
        val ch = tiles[i].first
        vm.markReturn("home", "t:" + ch.id)
        vm.play(ch, zap)
    }
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .onFocusChanged { inside = it.hasFocus }
    ) {
        val gap = 16.dp
        val bigW = (maxWidth - gap) * (804f / 1056f)
        val bigH = bigW * (9f / 16f)
        val smallW = maxWidth - gap - bigW
        val smallH = (bigH - gap * 2) / 3
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            val (ch0, r0, fav0) = tiles[0]
            RecentTile(
                vm, ch0, r0, fav0, now, big = true, live = !(inside && liveIdx != 0) && !vm.providerPreview, sound = inside && liveIdx == 0, order = 0,
                modifier = Modifier.size(bigW, bigH),
                fr = ef.of("t:" + ch0.id, true),
                onFocus = { liveIdx = 0 },
                onClick = { play(0) },
            )
            Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                for (i in 1 until 4) {
                    val t = tiles.getOrNull(i)
                    if (t == null) {
                        Box(Modifier.size(smallW, smallH))
                    } else {
                        val (ch, r, fav) = t
                        RecentTile(
                            vm, ch, r, fav, now, big = false, live = inside && liveIdx == i, sound = inside && liveIdx == i, order = 0,
                            modifier = Modifier.size(smallW, smallH),
                            fr = ef.of("t:" + ch.id, false),
                            onFocus = { liveIdx = i },
                            onClick = { play(i) },
                        )
                    }
                }
            }
        }
    }
}

private val shade = Brush.verticalGradient(listOf(Color(0x00060516), Color(0x99060516), Color(0xEB060516)))

@Composable
private fun RecentTile(
    vm: AppViewModel,
    ch: Channel,
    r: RecentItem?,
    favorite: Boolean,
    now: Long,
    big: Boolean,
    live: Boolean,
    sound: Boolean,
    order: Int,
    modifier: Modifier,
    fr: FocusRequester?,
    onFocus: () -> Unit,
    onClick: () -> Unit,
) {
    val (cur, _) = vm.epgFor(ch)
    val corner = if (big) 22.dp else 16.dp
    FocusBox(
        onClick = onClick,
        onFocus = onFocus,
        focusRequester = fr,
        modifier = modifier,
        shape = RoundedCornerShape(corner),
        radius = corner,
        bg = Fc.S3,
        focusedBg = Fc.S3,
        zoom = if (big) 1.015f else 1.05f,
    ) {
        if (live) {
            LivePreview(ch, Modifier.fillMaxSize(), muted = !sound, quietLoading = !big, small = !big, startDelayMs = order * 700L)
        } else {
            // Sin video: el logo del canal (lo que pasa ahora va abajo).
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Fc.tileFor(ch.name))
                    .padding(bottom = if (big) 90.dp else 52.dp),
                contentAlignment = Alignment.Center,
            ) {
                ChannelLogo(ch.nombreVisible, ch.logo, width = if (big) 160.dp else 72.dp, height = if (big) 96.dp else 44.dp, corner = 12.dp, fontSize = if (big) 26f else 13f)
            }
        }
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .height(if (big) 230.dp else 96.dp)
                .background(shade)
        )
        // Arriba: en vivo (el que se está viendo) y cuándo lo viste.
        if (live) {
            Chip(Modifier.align(Alignment.TopStart).padding(if (big) 16.dp else 10.dp), big) {
                Box(Modifier.size(if (big) 8.dp else 6.dp).clip(CircleShape).background(Fc.Menta))
                T("En vivo", size = if (big) 14.sp else 11.sp, weight = FontWeight.Bold)
            }
        }
        // Cuándo lo viste; los que completan los cuatro cuadros dicen si son de tus favoritos.
        if (r != null) {
            Chip(Modifier.align(Alignment.TopEnd).padding(if (big) 16.dp else 10.dp), big) {
                T(if (big) "Lo viste ${visitedShort(r.at, now).replaceFirstChar { it.lowercase() }}" else visitedShort(r.at, now), size = if (big) 14.sp else 11.5.sp, color = Color(0xFFECE8FF))
            }
        } else if (favorite) {
            Chip(Modifier.align(Alignment.TopEnd).padding(if (big) 16.dp else 10.dp), big) {
                Ico(Icons.STAR, if (big) 14.dp else 11.dp, Fc.Ambar, fill = true)
                T("Favorito", size = if (big) 14.sp else 11.5.sp, color = Color(0xFFECE8FF))
            }
        }
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(start = if (big) 24.dp else 14.dp, end = if (big) 24.dp else 14.dp, bottom = if (big) 20.dp else 11.dp),
            verticalArrangement = Arrangement.spacedBy(if (big) 6.dp else 4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (big) 10.dp else 8.dp)) {
                ChannelLogo(ch.nombreVisible, ch.logo, width = if (big) 48.dp else 34.dp, height = if (big) 30.dp else 22.dp, corner = if (big) 8.dp else 6.dp, fontSize = if (big) 11f else 9f)
                T(if (big && ch.num > 0) "${ch.num} · ${ch.nombreVisible}" else ch.nombreVisible, size = if (big) 16.sp else 13.sp, weight = FontWeight.Bold)
            }
            if (cur != null) {
                T(cur.title, size = if (big) 36.sp else 18.sp, display = true, letterSpacing = if (big) (-0.4).sp else 0.sp)
                if (big) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        T("${hhmm(cur.start)} a ${hhmm(cur.stop)}", size = 14.sp, color = Color(0xFFECE8FF))
                        ProgressBar(progressOf(cur, now), 140.dp, 5.dp, track = Color(0x47F5F7FF))
                        T(minutesLeft(cur, now), size = 14.sp, color = Color(0xFFECE8FF))
                    }
                } else {
                    ProgressBar(progressOf(cur, now), 150.dp, 4.dp, track = Color(0x47F5F7FF))
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(Fc.Menta))
                    T("En vivo", size = if (big) 20.sp else 14.sp, weight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun Chip(modifier: Modifier, big: Boolean, content: @Composable () -> Unit) {
    Row(
        modifier
            .height(if (big) 30.dp else 24.dp)
            .clip(RoundedCornerShape(15.dp))
            .background(Color(0x9E060516))
            .padding(horizontal = if (big) 13.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) { content() }
}

@Composable
private fun PosterLine(title: String, rf: RowFocus, gap: androidx.compose.ui.unit.Dp = 20.dp, note: String? = null, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.padding(start = 56.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            T(title, size = 24.sp, display = true)
            if (note != null) T(note, size = 15.sp, weight = FontWeight.SemiBold, color = Fc.Muted, modifier = Modifier.padding(bottom = 3.dp))
        }
        // Las portadas que se ven de la fila se arman antes de que la fila entre a la pantalla (al bajar o
        // subir), con la tele quieta, en lugar de todas de golpe cuando aparece.
        @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
        val st = androidx.compose.foundation.lazy.rememberLazyListState(
            prefetchStrategy = remember { androidx.compose.foundation.lazy.LazyListPrefetchStrategy(nestedPrefetchItemCount = 6) },
        )
        PinnedRow(st) {
            LazyRow(
                state = st,
                modifier = Modifier.rowEntry(rf),
                horizontalArrangement = Arrangement.spacedBy(gap),
                contentPadding = PaddingValues(start = 62.dp, top = 16.dp, end = 56.dp, bottom = 8.dp),
                content = content,
            )
        }
    }
}
