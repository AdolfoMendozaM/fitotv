package com.fitotv.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.shape.CircleShape
import kotlinx.coroutines.launch
import com.fitotv.ui.components.motionMs
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import kotlinx.coroutines.delay
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitotv.BuildConfig
import com.fitotv.data.Channel
import com.fitotv.data.nombreVisible
import com.fitotv.data.ContentKind
import com.fitotv.data.ListKind
import com.fitotv.data.Playlist
import com.fitotv.data.RecentItem
import com.fitotv.ui.AppViewModel
import com.fitotv.ui.Screen
import com.fitotv.ui.components.EmptyState
import com.fitotv.ui.components.FocusBox
import com.fitotv.ui.components.Gap
import com.fitotv.ui.components.Ico
import com.fitotv.ui.components.Icons
import com.fitotv.ui.components.MainScaffold
import com.fitotv.ui.components.Pill
import com.fitotv.ui.components.SectionTitle
import com.fitotv.ui.components.Switch
import com.fitotv.ui.components.Tab
import com.fitotv.ui.components.TvTextField
import com.fitotv.ui.rememberAutoFocus
import com.fitotv.ui.rememberEntryFocus
import com.fitotv.ui.theme.Fc
import com.fitotv.ui.theme.T
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ---------------------------------------------------------------------------
// Listas de un perfil
// ---------------------------------------------------------------------------

@Composable
fun ListsScreen(vm: AppViewModel) {
    val d by vm.data.collectAsState()
    val profile = vm.profile(d)
    val lists = vm.listsOf(d)
    val active = vm.activeList(d)
    val firstFr = rememberAutoFocus()
    var confirm by remember { mutableStateOf<String?>(null) }
    Box(
        Modifier
            .fillMaxSize()
            .background(Fc.Noche)
            .padding(start = 72.dp, top = 56.dp, end = 48.dp)
    ) {
        Column {
            T("Listas de ${profile?.name ?: ""}", size = 46.sp, display = true, letterSpacing = (-1).sp)
            Gap(h = 8.dp)
            T("Elige cuál quieres ver. Cada perfil tiene las suyas.", size = 20.sp, color = Fc.Muted)
            Gap(h = 32.dp)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(vertical = 8.dp, horizontal = 8.dp)) {
                itemsIndexed(lists, key = { _, l -> l.id }) { i, l ->
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        FocusBox(
                            onClick = {
                                if (l.id != active?.id) vm.setActiveList(l.id)
                                vm.back()
                            },
                            modifier = Modifier.size(600.dp, 88.dp),
                            focusRequester = if (l.id == active?.id || (active == null && i == 0)) firstFr else null,
                            bg = Fc.S1,
                            focusedBg = Fc.S3,
                        ) {
                            Row(
                                Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 20.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                Box(Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(Fc.Menta), contentAlignment = Alignment.Center) {
                                    T(l.name.take(1).uppercase(), size = 22.sp, color = Fc.Noche, weight = FontWeight.ExtraBold)
                                }
                                Column(Modifier.weight(1f)) {
                                    T(l.name, size = 20.sp, weight = FontWeight.SemiBold)
                                    T(listSubtitle(l), size = 15.sp, color = if (l.lastError != null) Fc.Ambar else Fc.Muted)
                                }
                                if (l.id == active?.id) Pill("Viendo")
                            }
                        }
                        SmallAction(Icons.EDIT, "Editar") { vm.go(Screen.AddList(firstTime = false, editId = l.id)) }
                        SmallAction(Icons.REFRESH, "Actualizar") {
                            if (l.id != active?.id) vm.setActiveList(l.id) else vm.refreshActive(quietWhenSame = false)
                        }
                        SmallAction(Icons.TRASH, if (confirm == l.id) "¿Seguro? Otra vez" else "Quitar") {
                            if (confirm == l.id) {
                                vm.removeList(l.id)
                                confirm = null
                            } else confirm = l.id
                        }
                    }
                }
                item(key = "agregar") {
                    FocusBox(
                        onClick = { vm.go(Screen.AddList(firstTime = false)) },
                        modifier = Modifier.size(600.dp, 88.dp),
                        focusRequester = if (lists.isEmpty()) firstFr else null,
                        bg = Color.Transparent,
                        focusedBg = Fc.S2,
                    ) {
                        Row(
                            Modifier
                                .fillMaxSize()
                                .border(2.dp, Fc.Line3, RoundedCornerShape(16.dp))
                                .padding(horizontal = 20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Box(Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(Fc.S2), contentAlignment = Alignment.Center) {
                                Ico(Icons.PLUS, 26.dp, Fc.Num)
                            }
                            Column {
                                T("Agregar una lista", size = 20.sp, weight = FontWeight.SemiBold)
                                T("Desde tu celular con el QR, sin escribir con el control", size = 15.sp, color = Fc.Muted)
                            }
                        }
                    }
                }
            }
        }
        T(
            "Presiona Atrás para cerrar",
            size = 15.sp,
            color = Fc.Muted,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(bottom = 32.dp),
        )
    }
}

private fun listSubtitle(l: Playlist): String {
    if (l.lastError != null) return "No se pudo actualizar: ${l.lastError}"
    val kind = when (l.kind) {
        ListKind.URL -> "Enlace"
        ListKind.FILE -> "Archivo"
        ListKind.XTREAM -> "Usuario y contraseña"
    }
    val updated = if (l.updatedAt > 0) ", actualizada " + SimpleDateFormat("d MMM, HH:mm", Locale("es", "MX")).format(Date(l.updatedAt)) else ""
    return "${l.channelCount} canales, $kind$updated"
}

@Composable
private fun SmallAction(icon: String, label: String, onClick: () -> Unit) {
    FocusBox(
        onClick = onClick,
        modifier = Modifier.height(56.dp),
        shape = RoundedCornerShape(28.dp),
        radius = 28.dp,
    ) {
        Row(
            Modifier
                .height(56.dp)
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Ico(icon, 20.dp, Fc.Muted2)
            T(label, size = 16.sp, weight = FontWeight.SemiBold, color = Fc.Muted2)
        }
    }
}

// ---------------------------------------------------------------------------
// Grupos
// ---------------------------------------------------------------------------

fun groupIcon(name: String): String {
    val g = AppViewModel.fold(name)
    return when {
        listOf("notici", "news", "informa").any { g.contains(it) } -> Icons.NEWS
        listOf("deport", "sport", "futbol", "liga", "box", "nfl", "nba").any { g.contains(it) } -> Icons.BALL
        AppViewModel.isKidsGroup(name) -> Icons.KIDS
        listOf("cine", "pelic", "movie", "film").any { g.contains(it) } -> Icons.FILM
        listOf("musica", "music", "radio").any { g.contains(it) } -> Icons.MUSIC
        listOf("document", "cultura", "educa").any { g.contains(it) } -> Icons.BOOK
        listOf("mexico", "local", "nacional", "abierta").any { g.contains(it) } -> Icons.PIN
        listOf("usa", "latino", "espana", "internacional", "world", "argentina", "colombia").any { g.contains(it) } -> Icons.GLOBE
        else -> Icons.TV
    }
}

@Composable
fun GroupsScreen(vm: AppViewModel) {
    val d by vm.data.collectAsState()
    val list = vm.activeList(d)
    val favCount = remember(d) { vm.channelsOf(AppViewModel.FAVORITES).size }
    val groups = if (favCount > 0) listOf(com.fitotv.ui.Group(AppViewModel.FAVORITES, favCount)) + vm.groups else vm.groups
    val total = vm.groups.sumOf { it.count }
    val firstFr = rememberAutoFocus()
    Column(
        Modifier
            .fillMaxSize()
            .background(Fc.Noche)
            .padding(start = 96.dp, top = 56.dp, end = 96.dp)
    ) {
        T("Grupos de ${list?.name ?: ""}", size = 46.sp, display = true, letterSpacing = (-1).sp)
        Gap(h = 8.dp)
        T("$total canales en ${vm.groups.size} grupos. Elige uno para ver sus canales.", size = 20.sp, color = Fc.Muted)
        Gap(h = 28.dp)
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(8.dp, 8.dp, 8.dp, 40.dp),
        ) {
            itemsIndexed(groups, key = { _, g -> g.name }) { i, g ->
                val selected = g.name == vm.selectedGroup
                val fav = g.name == AppViewModel.FAVORITES
                val label = if (fav) "Favoritos" else g.name
                FocusBox(
                    onClick = {
                        vm.selectGroup(g.name)
                        vm.back()
                    },
                    modifier = Modifier.height(96.dp),
                    focusRequester = if (selected || (vm.selectedGroup == null && i == 0)) firstFr else null,
                    bg = if (selected) Fc.S3 else Fc.S2,
                ) {
                    Row(
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(if (selected) Fc.Azul else Fc.S3), contentAlignment = Alignment.Center) {
                            Ico(if (fav) Icons.STAR else groupIcon(g.name), 24.dp, if (fav) Fc.Menta else Color.White, fill = fav)
                        }
                        Column(Modifier.weight(1f)) {
                            T(label, size = 18.sp, weight = FontWeight.SemiBold, maxLines = 2, lineHeight = 22.sp)
                            T(if (g.count == 1) "1 canal" else "${g.count} canales", size = 14.sp, color = Fc.Muted)
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Películas y series
// ---------------------------------------------------------------------------

/**
 * Películas o series como en Netflix: arriba las categorías para brincar a una; abajo filas
 * con lo que dejaste a medias, lo más nuevo y una fila por categoría. Al elegir una categoría
 * se ve completa en cuadrícula.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun CatalogScreen(vm: AppViewModel, s: Screen.Catalog) {
    val d by vm.data.collectAsState()
    val tab = if (s.kind == ContentKind.MOVIE) Tab.MOVIES else Tab.SERIES
    val title = if (s.kind == ContentKind.MOVIE) "Películas" else "Series"
    val catalog = vm.catalog(s.kind)
    val all = catalog.items
    val cats = catalog.cats
    var cat by rememberSaveable(s.kind) { mutableStateOf<String?>(null) }
    // Al elegir una categoría el foco baja a sus portadas (al regresar de una película no).
    var jump by remember { mutableStateOf(false) }
    fun pick(c: String?) {
        cat = c
        jump = c != null
    }
    val recents = remember(d) { vm.profileData(d).recents.associateBy { it.channelId } }
    val continueItems = remember(d, vm.byId, s.kind) {
        vm.recents(kindLive = false).filter { (ch, _) -> ch.kind == s.kind }
    }
    val key = "catalog-${s.kind}"
    val ef = rememberEntryFocus(vm, key, s.kind)
    // Las categorías ya no van en fila encima de la foto: un botón junto al título abre el panel de la derecha.
    var panelCat by remember { mutableStateOf(false) }
    val botonCatFr = remember { androidx.compose.ui.focus.FocusRequester() }
    val alcance = androidx.compose.runtime.rememberCoroutineScope()
    fun cerrarCategorias(alBoton: Boolean) {
        panelCat = false
        if (alBoton) alcance.launch { kotlinx.coroutines.delay(120); runCatching { botonCatFr.requestFocus() } }
    }

    fun open(ch: Channel, itemKey: String) {
        vm.markReturn(key, itemKey)
        if (ch.isShow) vm.go(Screen.Series(ch.id)) else vm.go(Screen.Movie(ch.id))
    }

    // Arriba, como Prime (Fito, 8 dic 2026): el título que tienes enfrente en «Lo más nuevo» o en el Top 10, en grande (foto,
    // logo, etiquetas, datos y sinopsis; si te quedas 2 s, su tráiler). Cambia hasta que te detienes un instante.
    val top = if (s.kind == ContentKind.MOVIE) vm.topPeliculas else vm.topSeries
    val serie = s.kind == ContentKind.SERIES
    val newest = all.take(24)
    val colState = androidx.compose.foundation.lazy.rememberLazyListState()
    var enfrenteYa by remember(s.kind) { mutableStateOf<Arriba?>(null) }
    var enfrente by remember(s.kind) { mutableStateOf<Arriba?>(null) }
    LaunchedEffect(enfrenteYa) {
        if (enfrente != null) delay(220)
        enfrente = enfrenteYa
    }
    val arriba = enfrente ?: newest.firstOrNull()?.let { Arriba(it, null) }
    // ¿El foco está arriba (Lo más nuevo o el Top 10)? Abajo (Sigue viendo y las categorías), lo grande de arriba se va.
    var zonaArriba by remember(s.kind) { mutableStateOf(true) }
    // (en el Top 10 la portada queda más abajo en su fila: lleva el aire de arriba, el título y la nota)
    var enTop10 by remember(s.kind) { mutableStateOf(false) }
    val motionOn = com.fitotv.ui.components.LocalMotion.current
    val arribaAlfa = animateFloatAsState(if (zonaArriba && cat == null) 1f else 0f, tween(if (motionOn) 300 else 0), label = "arriba")
    LaunchedEffect(Unit) { vm.cargarTop10() }
    val densidadTop = androidx.compose.ui.platform.LocalDensity.current
    LaunchedEffect(top.isNotEmpty()) { if (top.isNotEmpty()) prepararNumerosTop(210.dp, densidadTop) }

    // Si cambiaste a una lista sin películas (o series), no te deja en una pantalla vacía.
    LaunchedEffect(all.isEmpty(), vm.loading, vm.lib) {
        if (all.isEmpty() && !vm.loading && vm.lib.all.isNotEmpty()) vm.openTab(Screen.Home)
    }
    MainScaffold(vm, tab) {
        if (cat == null && arribaAlfa.value > 0f) FondoArriba(
            vm, arriba, quieto = zonaArriba && enfrente != null && enfrente === enfrenteYa,
            Modifier
                .align(Alignment.TopEnd)
                .graphicsLayer { alpha = arribaAlfa.value },
        )
        if (all.isEmpty()) {
            EmptyState(
                "Tu lista no trae $title".lowercase().replaceFirstChar { it.uppercase() },
                "Algunas listas solo traen canales en vivo. Si tu proveedor te dio otra lista con ${title.lowercase()}, agrégala.",
                null, null, if (s.kind == ContentKind.MOVIE) Icons.FILM else Icons.TV,
            )
            return@MainScaffold
        }
        Column(
            Modifier
                .fillMaxSize()
                .padding(start = 52.dp, top = 36.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                T(title, size = 40.sp, display = true, letterSpacing = (-0.5).sp)
                if (cats.isNotEmpty()) BotonCategorias(cat ?: "Todo", botonCatFr) { panelCat = true }
            }
            Gap(h = 12.dp)
            val selected = cat
            if (selected == null) {
                val cf = rememberColumnaFocus()
                val dens = androidx.compose.ui.platform.LocalDensity.current
                // Arriba, la fila enfocada queda justo abajo de lo grande; abajo, cada fila sube hasta arriba (como Netflix).
                val arribaPx = with(dens) { (ALTO_ARRIBA + AIRE_ARRIBA).toPx() }
                // (lo que se pide ver es la portada enfocada: su fila empieza ~44 dp más arriba, con su título)
                val metaArriba = with(dens) { (ALTO_ARRIBA + AIRE_ARRIBA + 44.dp).toPx() }
                val metaTop10 = with(dens) { (ALTO_ARRIBA + AIRE_ARRIBA + 44.dp + AIRE_TOP10 + 6.dp).toPx() }
                val metaAbajo = with(dens) { 52.dp.toPx() }
                // Al moverse de lado en la misma fila, la portada que crece al enfocarla pedía acomodar la columna unos
                // pocos dp y todo daba un saltito hacia arriba y de regreso (Fito, 11 dic 2026). Esos ajustes chicos se
                // ignoran; al cambiar de fila el ajuste es grande y se llega hasta el lugar exacto (los últimos pasos de ese
                // mismo recorrido, aunque ya sean chicos, sí se hacen: 700 ms).
                val umbral = with(dens) { 20.dp.toPx() }
                val vista = remember(dens) {
                    object : androidx.compose.foundation.gestures.BringIntoViewSpec {
                        var recorriendoHasta = 0L
                        override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
                            val d = offset - (if (!zonaArriba) metaAbajo else if (enTop10) metaTop10 else metaArriba)
                            val ahora = android.os.SystemClock.uptimeMillis()
                            if (kotlin.math.abs(d) >= umbral) recorriendoHasta = ahora + 700
                            else if (ahora >= recorriendoHasta) return 0f
                            return d
                        }
                    }
                }
                Box(Modifier.fillMaxSize()) {
                    TextoArriba(vm, arriba, serie, Modifier.padding(start = 4.dp).graphicsLayer {
                        alpha = arribaAlfa.value
                        translationY = -(1f - arribaAlfa.value) * 60.dp.toPx()
                    })
                    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides vista) {
                    LazyColumn(
                        modifier = Modifier
                            .columnaEntry(cf)
                            // mientras se ve lo grande de arriba, las filas se esconden debajo de él (solo al dibujar)
                            // (a los lados el recorte deja 24 dp de aire: si no, cortaba la orilla de foco de la primera
                            // portada de cada fila, que crece al enfocarla y se sale un poco a la izquierda)
                            .drawWithContent {
                                val t = arribaPx * arribaAlfa.value - 14.dp.toPx()
                                val aire = 24.dp.toPx()
                                clipRect(left = -aire, top = t.coerceAtLeast(0f), right = size.width + aire, bottom = size.height) {
                                    this@drawWithContent.drawContent()
                                }
                            },
                        state = colState,
                        verticalArrangement = Arrangement.spacedBy(26.dp),
                        contentPadding = PaddingValues(top = ALTO_ARRIBA + AIRE_ARRIBA, bottom = 380.dp),
                    ) {
                        var firstUsed = false
                        fun isFirst(): Boolean = if (!firstUsed) { firstUsed = true; true } else false
                        if (newest.isNotEmpty()) {
                            val first = isFirst()
                            fila(cf, "nuevo") {
                                Column(Modifier.onFocusChanged { f -> if (f.hasFocus) { zonaArriba = true; enTop10 = false } }) {
                                    T("Lo más nuevo", size = 21.sp, display = true, modifier = Modifier.padding(start = 4.dp))
                                    Gap(h = 10.dp)
                                    // (la fila empieza 10 dp más a la izquierda con 10 dp más de aire: la orilla de foco de la
                                    // primera tarjeta, que crece al enfocarla, se cortaba del lado izquierdo; todo queda donde estaba)
                                    LazyRow(
                                        modifier = Modifier.offset(x = (-10).dp),
                                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                                        contentPadding = PaddingValues(start = 16.dp, top = 6.dp, end = 56.dp, bottom = 6.dp),
                                    ) {
                                        itemsIndexed(newest, key = { _, c -> "n" + c.id }) { i, ch ->
                                            TarjetaHorizontal(
                                                vm, ch, 192.dp, ef.of("n:" + ch.id, first && i == 0),
                                                onFoco = { enfrenteYa = Arriba(ch, null) },
                                            ) { open(ch, "n:" + ch.id) }
                                        }
                                    }
                                }
                            }
                        }
                        if (top.isNotEmpty()) {
                            val first = isFirst()
                            fila(cf, "top10") {
                                val rf = rememberRowFocus()
                                // (un poco de aire entre «Lo más nuevo» y el Top 10. Fito, 8 dic 2026)
                                Column(Modifier.padding(top = AIRE_TOP10).onFocusChanged { f -> if (f.hasFocus) { zonaArriba = true; enTop10 = true } }) {
                                    FilaTop10(
                                        vm, "Top 10 en SAGA+", NOTA_TOP10, top, 140.dp, 210.dp, rf,
                                        inicio = 4.dp, separacion = 30.dp, tituloTam = 21f,
                                        foco = { i, p -> ef.of("top:" + p.ch.id, first && i == 0) },
                                        onFoco = { enfrenteYa = Arriba(it.ch, it) },
                                    ) { p -> open(p.ch, "top:" + p.ch.id) }
                                }
                            }
                        }
                        if (continueItems.isNotEmpty()) {
                            val first = isFirst()
                            fila(cf, "continua") {
                                val rf = rememberRowFocus()
                                Column(Modifier.onFocusChanged { f -> if (f.hasFocus) zonaArriba = false }) {
                                    PosterRow("Sigue viendo", null, rf) {
                                        itemsIndexed(continueItems, key = { _, p -> "c" + p.first.id }) { i, (ch, r) ->
                                            ContinueCard(vm, ch, vodFraction(r), remaining(r), 240.dp, ef.of("c:" + ch.id, first && i == 0), rowItem(rf, i), pin = i, onLongClick = { vm.quitarSigue = ch }) {
                                                vm.markReturn(key, "c:" + ch.id)
                                                vm.play(ch, listOf(ch))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        // Las categorías: filas estilo Netflix (la primera a lo ancho; al bajar se destapa).
                        filas(cf, cats, key = { "row:$it" }) { c ->
                            val inCat = catalog.byCat[c].orEmpty()
                            Column(Modifier.onFocusChanged { f -> if (f.hasFocus) zonaArriba = false }) {
                                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(start = 4.dp)) {
                                    T(c, size = 21.sp, display = true)
                                    T(if (inCat.size == 1) "1 título" else "${inCat.size} títulos", size = 14.sp, color = Fc.Muted, modifier = Modifier.padding(bottom = 2.dp))
                                }
                                Gap(h = 10.dp)
                                val shownCat = remember(inCat) { inCat.take(20) }
                                // (un poco más grandes que antes: 160 × 240, a lo ancho 427 × 240. Fito, 8 dic 2026)
                                FilaNetflix(
                                    vm, "$key:$c", shownCat, 160.dp, 240.dp, ef.of("fila:$c", false),
                                    inicio = 6.dp, separacion = 18.dp, corner = 14.dp, tituloTam = 25f,
                                    avance = { ch -> recents[ch.id]?.let { vodFraction(it) } ?: 0f },
                                    total = inCat.size,
                                    onVerTodo = { pick(c) },
                                ) { ch -> open(ch, "fila:$c") }
                            }
                        }
                    }
                    }
                }
            } else {
                val shown = catalog.byCat[selected].orEmpty()
                val gridFirst = remember { androidx.compose.ui.focus.FocusRequester() }
                LaunchedEffect(selected, jump) {
                    if (jump) {
                        kotlinx.coroutines.delay(80)
                        runCatching { gridFirst.requestFocus() }
                        jump = false
                    }
                }
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    T(selected, size = 24.sp, display = true)
                    T(if (shown.size == 1) "1 título" else "${shown.size} títulos", size = 15.sp, color = Fc.Muted, modifier = Modifier.padding(bottom = 3.dp))
                }
                Gap(h = 10.dp)
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(140.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalArrangement = Arrangement.spacedBy(22.dp),
                    contentPadding = PaddingValues(start = 6.dp, top = 8.dp, end = 52.dp, bottom = 48.dp),
                ) {
                    itemsIndexed(shown, key = { _, c -> c.id }) { i, ch ->
                        val back = ef.of("g:" + ch.id, false)
                        PosterCard(ch, recents[ch.id]?.let { vodFraction(it) } ?: 0f, back ?: if (i == 0) gridFirst else null) { open(ch, "g:" + ch.id) }
                    }
                }
            }
        }
        PanelCategorias(
            visible = panelCat, titulo = title, total = all.size, cats = cats,
            cuenta = { c -> catalog.byCat[c]?.size ?: 0 }, actual = cat,
            onPick = { c ->
                pick(c)
                // Al elegir una categoría el foco baja a sus portadas; con «Todo», regresa al botón.
                cerrarCategorias(alBoton = c == null)
            },
            onClose = { cerrarCategorias(alBoton = true) },
        )
    }
}

/** Junto al título: la categoría que ves y, al apretarlo, el panel con todas (entra por la derecha). */
@Composable
private fun BotonCategorias(actual: String, fr: androidx.compose.ui.focus.FocusRequester, onClick: () -> Unit) {
    FocusBox(
        onClick = onClick,
        focusRequester = fr,
        modifier = Modifier.height(32.dp),
        shape = RoundedCornerShape(16.dp),
        radius = 16.dp,
        bg = Color(0x8C070F1F),
        focusedBg = Color.White,
    ) { f ->
        Row(
            Modifier
                .height(32.dp)
                .then(if (f) Modifier else Modifier.border(1.5.dp, Fc.Line3, RoundedCornerShape(16.dp)))
                .padding(horizontal = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Ico(Icons.GRID, 13.dp, if (f) Fc.Noche else Fc.Text)
            T(actual, size = 13.5.sp, weight = FontWeight.ExtraBold, color = if (f) Fc.Noche else Fc.Text, maxLines = 1)
            T("· categorías", size = 13.5.sp, weight = FontWeight.SemiBold, color = if (f) Color(0xFF34466E) else Fc.Muted)
            Ico(Icons.CHEVRON_DOWN, 13.dp, if (f) Fc.Noche else Fc.Text)
        }
    }
}

/**
 * Las categorías de Películas o Series: entran por la derecha (como el panel de Grupos en TV). La que ves
 * dice «Viendo»; OK elige y Atrás cierra.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun androidx.compose.foundation.layout.BoxScope.PanelCategorias(
    visible: Boolean,
    titulo: String,
    total: Int,
    cats: List<String>,
    cuenta: (String) -> Int,
    actual: String?,
    onPick: (String?) -> Unit,
    onClose: () -> Unit,
) {
    androidx.activity.compose.BackHandler(enabled = visible) { onClose() }
    val entra = motionMs(340)
    val sale = motionMs(240)
    androidx.compose.animation.AnimatedVisibility(
        visible = visible,
        modifier = Modifier.matchParentSize(),
        enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(motionMs(260))),
        exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(motionMs(200))),
    ) {
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0x2608123C), 0.45f to Color(0x9908123C), 1f to Color(0xF208123C))))
    }
    androidx.compose.animation.AnimatedVisibility(
        visible = visible,
        modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
        enter = androidx.compose.animation.slideInHorizontally(androidx.compose.animation.core.tween(entra, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { it } +
            androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(motionMs(200))),
        exit = androidx.compose.animation.slideOutHorizontally(androidx.compose.animation.core.tween(sale, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { it } +
            androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(motionMs(200))),
    ) {
        val opciones = remember(cats) { listOf<String?>(null) + cats }
        val inicio = opciones.indexOf(actual).coerceAtLeast(0)
        val primero = remember { androidx.compose.ui.focus.FocusRequester() }
        val estado = androidx.compose.foundation.lazy.rememberLazyListState(initialFirstVisibleItemIndex = (inicio - 3).coerceAtLeast(0))
        LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(60)
            runCatching { primero.requestFocus() }
        }
        Column(
            Modifier
                .width(520.dp)
                .fillMaxHeight()
                .focusProperties { exit = { androidx.compose.ui.focus.FocusRequester.Cancel } }
                .focusGroup()
                .padding(start = 24.dp, end = 48.dp, top = 40.dp, bottom = 30.dp),
        ) {
            T("Categorías", size = 32.sp, display = true)
            Gap(h = 2.dp)
            T("$titulo · $total títulos", size = 14.sp, color = Fc.Muted)
            Gap(h = 18.dp)
            LazyColumn(
                state = estado,
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(6.dp),
            ) {
                itemsIndexed(opciones, key = { _, c -> c ?: "\u0000todo" }) { i, c ->
                    val viendo = c == actual
                    FocusBox(
                        onClick = { onPick(c) },
                        focusRequester = if (i == inicio) primero else null,
                        modifier = Modifier.fillMaxWidth().height(60.dp),
                        shape = RoundedCornerShape(14.dp),
                        radius = 14.dp,
                        bg = Fc.S2,
                        focusedBg = Fc.Azul,
                    ) { f ->
                        Row(
                            Modifier.fillMaxSize().padding(horizontal = 20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            T(c ?: "Todo", size = 17.sp, weight = if (f) FontWeight.ExtraBold else FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f))
                            if (viendo) {
                                Row(
                                    Modifier
                                        .height(22.dp)
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(if (f) Color(0x38FFFFFF) else Fc.MentaSoft)
                                        .padding(horizontal = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Box(Modifier.size(6.dp).clip(CircleShape).background(if (f) Color.White else Fc.Menta))
                                    T("Viendo", size = 11.5.sp, weight = FontWeight.ExtraBold, color = if (f) Color.White else Fc.Menta)
                                }
                            }
                            T("${if (c == null) total else cuenta(c)}", size = 14.sp, weight = FontWeight.Bold, color = if (f) Color(0xFFEAF0FA) else Fc.Muted)
                        }
                    }
                }
            }
            Gap(h = 12.dp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                com.fitotv.ui.components.Keycap(label = "OK")
                T("Elegir", size = 15.sp, color = Fc.Muted2)
                Box(Modifier.width(14.dp))
                com.fitotv.ui.components.Keycap(label = "Atrás")
                T("Cerrar", size = 15.sp, color = Fc.Muted2)
            }
        }
    }
}

/** Una fila de portadas con su título, como en Netflix. */
@Composable
private fun PosterRow(title: String, sub: String?, rf: RowFocus, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    Column {
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(start = 4.dp)) {
            T(title, size = 21.sp, display = true)
            if (sub != null) T(sub, size = 14.sp, color = Fc.Muted, modifier = Modifier.padding(bottom = 2.dp))
        }
        Gap(h = 10.dp)
        // Las portadas que se ven de la fila se arman antes de que la fila entre a la pantalla (al bajar o
        // subir), con la tele quieta, en lugar de todas de golpe cuando aparece.
        @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
        val st = androidx.compose.foundation.lazy.rememberLazyListState(
            prefetchStrategy = remember { androidx.compose.foundation.lazy.LazyListPrefetchStrategy(nestedPrefetchItemCount = 6) },
        )
        PinnedRow(st) {
            // (igual que «Lo más nuevo»: 10 dp más a la izquierda y 10 dp más de aire, para que la orilla de foco de la
            // primera portada no se corte)
            LazyRow(
                state = st,
                modifier = Modifier.offset(x = (-10).dp).rowEntry(rf),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(start = 16.dp, top = 6.dp, end = 56.dp, bottom = 6.dp),
                content = content,
            )
        }
    }
}

@Composable
private fun SeeAllCard(count: Int, pin: Int, onClick: () -> Unit) {
    val rowPin = LocalRowPin.current
    FocusBox(
        onClick = onClick,
        onFocusChange = { if (it) rowPin?.focus(pin) else rowPin?.solto(pin) },
        modifier = Modifier.size(140.dp, 210.dp),
        bg = Color.Transparent,
        focusedBg = Fc.S2,
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.fillMaxSize().border(2.dp, Fc.Line3, RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Ico(Icons.GRID, 26.dp, Fc.Num)
                T("Ver todo", size = 15.sp, weight = FontWeight.SemiBold)
                T("$count títulos", size = 13.sp, color = Fc.Muted)
            }
        }
    }
}

/** Las pastillas de Buscar (Todo, Canales, Películas, Series). */
@Composable
private fun CatChip(name: String, selected: Boolean, onClick: () -> Unit) {
    FocusBox(
        onClick = onClick,
        modifier = Modifier.height(44.dp),
        shape = RoundedCornerShape(12.dp),
        radius = 12.dp,
        bg = if (selected) Color.White else Fc.S2,
        focusedBg = if (selected) Color.White else Fc.S3,
    ) {
        Box(Modifier.height(44.dp).padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
            T(name, size = 16.sp, weight = FontWeight.Bold, color = if (selected) Fc.Noche else Fc.Muted2)
        }
    }
}

/** En las filas: la portada que se abre a lo ancho al pasarle encima. */
@Composable
private fun RowPoster(
    vm: AppViewModel,
    ch: Channel,
    r: RecentItem?,
    fr: androidx.compose.ui.focus.FocusRequester?,
    modifier: Modifier,
    next: List<Channel> = emptyList(),
    early: Boolean = false,
    pin: Int = -1,
    onClick: () -> Unit,
) {
    OpeningPoster(
        vm, ch, 140.dp, 210.dp, r?.let { vodFraction(it) } ?: 0f, fr, null,
        onClick = onClick,
        resumeMs = r?.positionMs ?: 0L,
        corner = 12.dp,
        titleSize = 23f,
        nameGap = 8.dp,
        modifier = modifier,
        next = next,
        early = early,
        pin = pin,
    )
}

/** Portada vertical con el nombre abajo y, si la dejaste a medias, la barrita de avance (en la cuadrícula crece un poco). */
@Composable
private fun PosterCard(ch: Channel, progress: Float, fr: androidx.compose.ui.focus.FocusRequester?, onClick: () -> Unit) {
    Column(Modifier.width(140.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FocusBox(onClick = onClick, focusRequester = fr, modifier = Modifier.size(140.dp, 210.dp), radius = 12.dp, shape = RoundedCornerShape(12.dp), zoom = 1.05f) {
            PosterArt(ch, Modifier.fillMaxSize(), fontSize = 30f)
            if (progress > 0f) {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(5.dp)
                        .background(Color(0xB3070F1F))
                ) {
                    Box(Modifier.fillMaxWidth(progress).height(5.dp).background(Fc.Menta))
                }
            }
        }
        T(ch.nombreVisible, size = 14.sp, weight = FontWeight.SemiBold, maxLines = 1, color = Fc.Muted2)
    }
}

// ---------------------------------------------------------------------------
// Buscar
// ---------------------------------------------------------------------------

private val searchKinds = listOf<Pair<String, ContentKind?>>(
    "Todo" to null,
    "Canales" to ContentKind.LIVE,
    "Películas" to ContentKind.MOVIE,
    "Series" to ContentKind.SERIES,
)

@Composable
fun SearchScreen(vm: AppViewModel) {
    var query by rememberSaveable { mutableStateOf("") }
    var kindIdx by rememberSaveable { mutableStateOf(0) }
    var results by remember { mutableStateOf<List<Channel>>(emptyList()) }
    val ef = rememberEntryFocus(vm, "search")
    val kind = searchKinds[kindIdx].second
    // Cuenta solo de películas: sin canales que buscar
    val soloPelis = vm.soloPeliculas()
    // La búsqueda corre fuera de la pantalla y espera a que dejes de escribir un momento.
    LaunchedEffect(query, kindIdx, vm.lib) {
        if (query.trim().length < 2) {
            results = emptyList()
            return@LaunchedEffect
        }
        kotlinx.coroutines.delay(180)
        results = vm.search(query, kind)
    }
    MainScaffold(vm, Tab.SEARCH) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(start = 52.dp, top = 36.dp, end = 52.dp)
        ) {
            T("Buscar", size = 40.sp, display = true)
            Gap(h = 16.dp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                TvTextField(query, { query = it }, if (soloPelis) "Película o serie" else "Canal, película o serie", width = 520.dp, focusRequester = ef.first)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    searchKinds.forEachIndexed { i, (label, k) ->
                        // Si la lista no trae películas o series, ese filtro no aparece.
                        val has = when (k) {
                            ContentKind.MOVIE -> vm.lib.movies.items.isNotEmpty()
                            ContentKind.SERIES -> vm.lib.shows.items.isNotEmpty()
                            ContentKind.LIVE -> !soloPelis
                            else -> true
                        }
                        if (has || i == kindIdx) CatChip(label, i == kindIdx) { kindIdx = i }
                    }
                }
            }
            Gap(h = 24.dp)
            val what = when (kind) {
                ContentKind.LIVE -> "canales"
                ContentKind.MOVIE -> "películas"
                ContentKind.SERIES -> "series"
                null -> "resultados"
            }
            when {
                query.trim().length < 2 -> T(
                    if (soloPelis) "Escribe al menos dos letras. Presiona OK para abrir el teclado y elige si buscas películas o series."
                    else "Escribe al menos dos letras. Presiona OK para abrir el teclado y elige si buscas canales, películas o series.",
                    size = 18.sp, color = Fc.Muted, maxLines = 2, lineHeight = 26.sp,
                )
                results.isEmpty() -> T(if (soloPelis) "No encontramos $what con \"${query.trim()}\"." else "No encontramos $what con \"${query.trim()}\" en esta lista.", size = 18.sp, color = Fc.Muted)
                else -> {
                    SectionTitle(what.replaceFirstChar { it.uppercase() }, "${results.size}")
                    Gap(h = 8.dp)
                    if (kind == ContentKind.MOVIE || kind == ContentKind.SERIES) {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(140.dp),
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                            verticalArrangement = Arrangement.spacedBy(22.dp),
                            contentPadding = PaddingValues(8.dp, 8.dp, 8.dp, 40.dp),
                        ) {
                            itemsIndexed(results, key = { _, c -> c.id }) { _, ch ->
                                PosterCard(ch, 0f, ef.of(ch.id, false)) {
                                    vm.markReturn("search", ch.id)
                                    if (ch.isShow) vm.go(Screen.Series(ch.id)) else vm.go(Screen.Movie(ch.id))
                                }
                            }
                        }
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(5),
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp),
                            contentPadding = PaddingValues(8.dp, 8.dp, 8.dp, 40.dp),
                        ) {
                            itemsIndexed(results, key = { _, c -> c.id }) { _, ch ->
                                ChannelCard(
                                    ch,
                                    if (ch.kind == ContentKind.LIVE) vm.epgFor(ch).first else null,
                                    focusRequester = ef.of(ch.id, false),
                                    onClick = {
                                        vm.markReturn("search", ch.id)
                                        when {
                                            ch.isShow -> vm.go(Screen.Series(ch.id))
                                            ch.kind == ContentKind.LIVE -> vm.play(ch, results.filter { it.kind == ContentKind.LIVE })
                                            ch.kind == ContentKind.MOVIE -> vm.go(Screen.Movie(ch.id))
                                            else -> vm.play(ch, listOf(ch))
                                        }
                                    },
                                    onFocus = {},
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Ajustes
// ---------------------------------------------------------------------------

@Composable
fun SettingsScreen(vm: AppViewModel) {
    var confirmarSalir by remember { mutableStateOf(false) }
    if (confirmarSalir) {
        com.fitotv.ui.components.ConfirmarDialogo(
            titulo = "¿Cerrar sesión en esta tele?",
            texto = "Para volver a entrar vas a necesitar tu usuario y contraseña. Tus perfiles, favoritos y lo que dejaste a medias se quedan en tu cuenta.",
            si = "Cerrar sesión",
            no = "Cancelar",
            onSi = { confirmarSalir = false; vm.logout() },
            onNo = { confirmarSalir = false },
        )
    }
    val d by vm.data.collectAsState()
    val profile = vm.profile(d)
    val list = vm.activeList(d)
    // Cuenta solo de películas (sin listas ni Fuente): sin la cuenta, el recorrido ni los atajos, que son de canales
    val soloPelis = vm.soloPeliculas(d)
    val firstFr = rememberAutoFocus()
    var about by remember { mutableStateOf(false) }
    LaunchedEffect(list?.id) { vm.refreshAccount() }
    MainScaffold(vm, Tab.SETTINGS) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(androidx.compose.foundation.rememberScrollState())
                .padding(start = 64.dp, top = 48.dp, end = 64.dp, bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            T("Ajustes", size = 46.sp, display = true, letterSpacing = (-1).sp)
            Gap(h = 10.dp)
            val upd = vm.update
            if (upd != null) {
                val prog = vm.updateProgress
                SettingRow(
                    "Actualizar SAGA+ a la ${upd.versionName}",
                    when {
                        prog != null -> "Descargando… ${(prog * 100).toInt()} %"
                        upd.notes.isNotBlank() -> upd.notes
                        soloPelis -> "Tienes la ${BuildConfig.VERSION_NAME}. Se instala encima sin borrar perfiles."
                        else -> "Tienes la ${BuildConfig.VERSION_NAME}. Se instala encima sin borrar perfiles ni listas."
                    },
                    focusRequester = firstFr,
                    onClick = { vm.installUpdate() },
                ) {
                    Ico(Icons.REFRESH, 24.dp, Fc.Menta)
                }
                vm.updateMsg?.let { msg ->
                    T(msg, size = 16.sp, color = Fc.Ambar, maxLines = 3, lineHeight = 23.sp, modifier = Modifier.width(820.dp))
                }
            }
            SettingRow("Sonidos", "Los sonidos de marimba al moverte y al abrir SAGA+", focusRequester = if (upd == null) firstFr else null, onClick = { vm.setSound(!d.settings.sound) }) {
                Switch(d.settings.sound)
            }
            SettingRow("Animaciones", if (soloPelis) "Movimientos suaves al cambiar de sección y abrir películas. Apágalas si tu tele es lenta" else "Movimientos suaves al cambiar de sección y abrir canales. Apágalas si tu tele es lenta", onClick = { vm.setAnimations(!d.settings.animations) }) {
                Switch(d.settings.animations)
            }
            if (vm.lanzamiento) {
                val c = vm.cuenta
                if (!soloPelis) SettingRow("Tu cuenta y tus listas", listOfNotNull(c?.usuario?.usuario, accesoTexto(c?.acceso)).joinToString(" · "), onClick = { vm.go(Screen.Lists) }) {
                    T("Abrir", size = 16.sp, color = Fc.Muted)
                }
            } else SettingRow("Mis listas", "${vm.listsOf(d).size} de ${profile?.name ?: "este perfil"}", onClick = { vm.go(Screen.Lists) }) {
                T("Abrir", size = 16.sp, color = Fc.Muted)
            }
            if (list != null && vm.hasAccountInfo(list)) {
                val (sub, warn) = accountText(list)
                SettingRow("Vigencia de tu cuenta de ${list.name}", sub, onClick = { vm.refreshAccount(force = true) }, subColor = if (warn) Fc.Ambar else Fc.Muted) {
                    Ico(Icons.CLOCK, 24.dp, if (warn) Fc.Ambar else Fc.Menta)
                }
            }
            if (list != null && com.fitotv.data.FuenteCuenta.esFuente(list)) {
                // La fuente de la cuenta se actualiza sola menos seguido (pesa más): aquí, cuando tú quieras.
                SettingRow("Actualizar catálogo", "Canales, películas y series de ${list.name}. Solos: canales cada hora, lo demás una vez al día", onClick = { vm.refreshActive(quietWhenSame = false) }) {
                    Ico(Icons.REFRESH, 24.dp, Fc.Muted2)
                }
            } else if (list != null) {
                SettingRow("Actualizar ${list.name} ahora", "Se actualiza sola en segundo plano varias veces al día", onClick = { vm.refreshActive(quietWhenSame = false) }) {
                    Ico(Icons.REFRESH, 24.dp, Fc.Muted2)
                }
            }
            if (!soloPelis) {
                SettingRow("Recorrido de la app", "Dónde está cada cosa y lo que no se ve a simple vista, en 13 pasos", onClick = { vm.go(Screen.Recorrido) }) {
                    Ico(Icons.INFO, 24.dp, Fc.Muted2)
                }
                SettingRow("Atajos del control", "Todo lo que hace cada botón, en TV, en los canales y en películas", onClick = { vm.go(Screen.Atajos) }) {
                    Ico(Icons.REMOTE, 24.dp, Fc.Muted2)
                }
            }
            SettingRow("Cambiar de perfil", "Ahora: ${profile?.name ?: ""}", onClick = { vm.go(Screen.Profiles) }) {
                Ico(Icons.USER, 24.dp, Fc.Muted2)
            }
            SettingRow(
                "Acerca de SAGA+",
                if (BuildConfig.SELF_UPDATE) "Versión ${BuildConfig.VERSION_NAME} · OK para buscar actualizaciones"
                else "Versión ${BuildConfig.VERSION_NAME} · Se actualiza sola desde la tienda de Amazon",
                onClick = { about = true; vm.checkUpdate(manual = true) },
            ) {
                Ico(Icons.INFO, 24.dp, Fc.Muted2)
            }
            if (about) {
                // (escondido: solo sale al abrir «Acerca de FitoTV»)
                SettingRow("Medidor de fluidez", "Dónde y cuándo se traba la app en esta tele, para mandarle foto a Fito", onClick = { vm.go(Screen.Medidor) }) {
                    Ico(Icons.INFO, 24.dp, Fc.Muted2)
                }
                T(
                    if (soloPelis) "SAGA+ muestra los videos que tu familia y amigos comparten en su cuenta."
                    else "SAGA+ es solo un reproductor: no incluye canales. Reproduce las listas que tú agregas, de proveedores que tengas permiso de usar.",
                    size = 16.sp, color = Fc.Muted, maxLines = 3, lineHeight = 23.sp, modifier = Modifier.width(820.dp),
                )
                if (vm.lanzamiento) {
                    // Atribución que pide TMDB por usar sus fotos en Novedades.
                    T(
                        if (soloPelis) "Algunas fotos y logos de Películas vienen de TMDB (themoviedb.org). Este producto usa la API de TMDB, pero TMDB no lo respalda ni lo certifica."
                        else "Algunas fotos de Novedades vienen de TMDB (themoviedb.org). Este producto usa la API de TMDB, pero TMDB no lo respalda ni lo certifica.",
                        size = 14.sp, color = Fc.Muted, maxLines = 3, lineHeight = 20.sp, modifier = Modifier.width(820.dp),
                    )
                }
            }
            if (vm.lanzamiento) {
                val usuario = vm.cuenta?.usuario?.usuario
                val queda = if (soloPelis) "Tus perfiles se quedan en tu cuenta." else "Tus perfiles y listas se quedan en tu cuenta."
                SettingRow(
                    "Cerrar sesión",
                    if (usuario != null) "Sales de la cuenta «$usuario» en esta tele. $queda" else "Sales de tu cuenta en esta tele. $queda",
                    onClick = { confirmarSalir = true },
                    subColor = Fc.Muted,
                ) {
                    Ico(Icons.LOGOUT, 24.dp, Color(0xFFFF8A9B))
                }
            }
        }
    }
}

/** "Vence el 12 de enero de 2027 · faltan 45 días · 2 pantallas a la vez" y si hay que avisar. */
private fun accountText(l: Playlist, now: Long = System.currentTimeMillis()): Pair<String, Boolean> {
    if (l.accountCheckedAt == 0L) return "Preguntando a tu proveedor…" to false
    val screens = when {
        l.maxScreens == 1 -> " · 1 pantalla a la vez"
        l.maxScreens > 1 -> " · ${l.maxScreens} pantallas a la vez"
        else -> ""
    }
    val trial = if (l.trial) " · Cuenta de prueba" else ""
    val status = l.accountStatus.lowercase()
    if (status == "banned" || status == "disabled") return "Tu proveedor desactivó la cuenta" to true
    if (l.expiresAt < 0) return "Sin fecha de vencimiento$screens$trial" to false
    if (l.expiresAt == 0L) return "Tu proveedor no dice cuándo vence$screens" to false
    val date = SimpleDateFormat("d 'de' MMMM 'de' yyyy", Locale("es", "MX")).format(Date(l.expiresAt))
    val days = ((l.expiresAt - now) / 86_400_000L).toInt()
    return when {
        l.expiresAt <= now || status == "expired" -> "Venció el $date. Renuévala con tu proveedor$screens" to true
        days == 0 -> "Vence hoy, $date$screens$trial" to true
        days == 1 -> "Vence mañana, $date$screens$trial" to true
        else -> "Vence el $date · faltan $days días$screens$trial" to (days <= 7)
    }
}

@Composable
private fun SettingRow(
    title: String,
    sub: String,
    onClick: () -> Unit,
    focusRequester: androidx.compose.ui.focus.FocusRequester? = null,
    subColor: Color = Fc.Muted,
    trailing: @Composable () -> Unit,
) {
    FocusBox(
        onClick = onClick,
        modifier = Modifier.size(820.dp, 84.dp),
        focusRequester = focusRequester,
        bg = Fc.S1,
        focusedBg = Fc.S3,
    ) {
        Row(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                T(title, size = 19.sp, weight = FontWeight.SemiBold)
                T(sub, size = 15.sp, color = subColor)
            }
            trailing()
        }
    }
}
