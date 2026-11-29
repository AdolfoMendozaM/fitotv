package com.fitotv.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitotv.data.AppData
import com.fitotv.data.Channel
import com.fitotv.data.Playlist
import com.fitotv.data.Programme
import com.fitotv.player.LivePreview
import com.fitotv.ui.AppViewModel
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
import com.fitotv.ui.components.RoundIconButton
import com.fitotv.ui.components.Spinner
import com.fitotv.ui.components.Tab
import com.fitotv.ui.components.motionMs
import com.fitotv.ui.rememberEntryFocus
import com.fitotv.ui.theme.Fc
import com.fitotv.ui.theme.T
import kotlinx.coroutines.delay

/** La hora de la tele, que se vuelve a pedir cada medio minuto (barras de avance, "quedan…"). */
@Composable
fun rememberNow(): Long {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(30_000)
            value = System.currentTimeMillis()
        }
    }
    return now
}

/**
 * TV: los canales del grupo con lo que pasan ahora y lo que sigue. Arriba el canal enfocado con
 * su video; el grupo es un botón que abre el panel de grupos a la derecha.
 */
@Composable
fun TvScreen(vm: AppViewModel) {
    val d by vm.data.collectAsState()
    val list = vm.activeList(d)
    val profile = vm.profile(d)
    MainScaffold(vm, Tab.TV) {
        when {
            list == null -> EmptyState(
                "Agrega tu primera lista",
                "Con un enlace, un archivo o el usuario y contraseña de tu proveedor.",
                "Agregar una lista",
                { vm.go(Screen.AddList(firstTime = false)) },
            )
            vm.lib.live.isEmpty() && vm.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Spinner(48.dp) }
            vm.lib.live.isEmpty() -> EmptyState(
                if (profile?.kids == true) "No hay canales infantiles aquí" else "Esta lista no trae canales en vivo",
                if (profile?.kids == true) "Esta lista no trae un grupo Infantil. Prueba con otra lista." else "Revisa la lista o elige otra.",
                "Cambiar de lista",
                { vm.go(Screen.Lists) },
                Icons.CONTROL,
            )
            else -> TvContent(vm, list, d)
        }
    }
}

@Composable
private fun BoxScope.TvContent(vm: AppViewModel, list: Playlist, d: AppData) {
    val group = vm.selectedGroup
    val channels = remember(vm.channels, group, d) { vm.channelsOf(group) }
    val favorites = remember(d) { vm.profileData(d).favorites.toHashSet() }
    val groupTitle = if (group == AppViewModel.FAVORITES) "Favoritos" else group ?: "Canales"
    var hero by remember(list.id, group) { mutableStateOf<Channel?>(null) }
    val shown = hero ?: channels.firstOrNull()
    var panel by remember { mutableStateOf(false) }
    val groupFr = remember { FocusRequester() }
    val ef = rememberEntryFocus(vm, "tv", list.id + "|" + group)
    val now = rememberNow()
    val listState = rememberLazyListState()

    fun play(ch: Channel) {
        vm.markReturn("tv", "r:" + ch.id)
        vm.play(ch, if (channels.any { it.id == ch.id }) channels else listOf(ch))
    }

    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 56.dp)
    ) {
        Gap(h = 32.dp)
        TvHero(vm, shown, list, now, onPlay = { play(it) })
        Gap(h = 30.dp)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            GroupButton(groupTitle, channels.size, group == AppViewModel.FAVORITES, groupFr) { panel = true }
            T("OK para cambiar de grupo", size = 14.sp, color = Fc.Dim)
        }
        Gap(h = 14.dp)
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(top = 6.dp, bottom = 48.dp, start = 4.dp, end = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(channels, key = { _, c -> c.id }) { i, ch ->
                val (cur, next) = vm.epgFor(ch)
                LiveRow(
                    ch, cur, next, now,
                    favorite = ch.id in favorites,
                    focusRequester = ef.of("r:" + ch.id, i == 0),
                    onFocus = { hero = ch },
                    onClick = { play(ch) },
                )
            }
        }
    }
    GroupsPanel(vm, list, visible = panel, onClose = {
        panel = false
        runCatching { groupFr.requestFocus() }
    })
}

/** Arriba: el canal enfocado, lo que pasa ahora y su video (sin letreros encima). */
@Composable
private fun TvHero(vm: AppViewModel, ch: Channel?, list: Playlist, now: Long, onPlay: (Channel) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(236.dp),
        horizontalArrangement = Arrangement.spacedBy(40.dp),
    ) {
        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
            ListPill(list.name, "${vm.lib.live.size} canales") { vm.go(Screen.Lists) }
            Gap(h = 16.dp)
            if (ch != null) {
                val (cur, next) = vm.epgFor(ch)
                val inMs = motionMs(220)
                val slideMs = motionMs(260)
                val outMs = motionMs(120)
                // El título y los datos cambian con un fundido al moverte de canal.
                AnimatedContent(
                    targetState = ch.id,
                    transitionSpec = {
                        (fadeIn(tween(inMs)) + slideInVertically(tween(slideMs)) { it / 12 })
                            .togetherWith(fadeOut(tween(outMs)))
                    },
                    label = "canal",
                ) { _ ->
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (ch.num > 0) T(ch.num.toString(), size = 28.sp, display = true, color = Fc.Num)
                            ChannelLogo(ch.name, ch.logo, width = 56.dp, height = 34.dp, corner = 9.dp, fontSize = 11f)
                            T(ch.name, size = 18.sp, weight = FontWeight.SemiBold, color = Fc.Muted2)
                        }
                        Gap(h = 6.dp)
                        T(cur?.title ?: "En vivo", size = 36.sp, display = true, letterSpacing = (-0.5).sp)
                        Gap(h = 6.dp)
                        if (cur != null) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                T("Ahora, ${hhmm(cur.start)} a ${hhmm(cur.stop)}", size = 15.sp, color = Fc.Muted2)
                                ProgressBar(progressOf(cur, now), 120.dp, 5.dp)
                                T(minutesLeft(cur, now), size = 15.sp, color = Fc.Muted)
                            }
                            if (next != null) {
                                Gap(h = 4.dp)
                                T("Después, ${next.title} a las ${hhmm(next.start)}", size = 14.sp, color = Fc.Muted)
                            }
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.size(8.dp).clip(CircleShape).background(Fc.Menta))
                                T("Este canal no trae guía", size = 15.sp, color = Fc.Muted)
                            }
                        }
                    }
                }
                Box(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    PrimaryButton("Ver ahora", onClick = { onPlay(ch) }, icon = Icons.PLAY, height = 46.dp)
                    val fav = vm.isFavorite(ch.id)
                    RoundIconButton(Icons.STAR, onClick = { vm.toggleFavorite(ch.id) }, size = 46.dp, fill = fav, tint = if (fav) Fc.Menta else Fc.Text)
                }
            }
        }
        Box(
            Modifier
                .width(420.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(20.dp))
                .background(Fc.S3)
                .border(1.dp, Fc.Line2, RoundedCornerShape(20.dp))
        ) {
            LivePreview(ch, Modifier.fillMaxSize())
        }
    }
}

/** La lista que ves, con su flechita para cambiar (no se movió de lugar). */
@Composable
fun ListPill(name: String, sub: String, onClick: () -> Unit) {
    FocusBox(
        onClick = onClick,
        modifier = Modifier.height(42.dp),
        shape = RoundedCornerShape(21.dp),
        radius = 21.dp,
    ) {
        Row(
            Modifier
                .height(42.dp)
                .padding(start = 7.dp, end = 15.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier.size(28.dp).clip(RoundedCornerShape(9.dp)).background(Fc.Menta),
                contentAlignment = Alignment.Center,
            ) {
                T(name.take(1).uppercase(), size = 14.sp, color = Fc.Noche, weight = FontWeight.Bold)
            }
            T(name, size = 15.sp, weight = FontWeight.SemiBold)
            T(sub, size = 15.sp, color = Fc.Muted)
            Ico(Icons.CHEVRON_DOWN, 18.dp, Fc.Muted, stroke = 2.2f)
        }
    }
}

/** El grupo como título: "Regionales · 31 canales ⌄". Con OK se abre el panel de grupos. */
@Composable
private fun GroupButton(title: String, count: Int, favorites: Boolean, fr: FocusRequester, onClick: () -> Unit) {
    FocusBox(
        onClick = onClick,
        focusRequester = fr,
        modifier = Modifier.height(48.dp),
        shape = RoundedCornerShape(24.dp),
        radius = 24.dp,
        bg = Fc.S2,
        focusedBg = Fc.Azul,
    ) { f ->
        Row(
            Modifier
                .height(48.dp)
                .padding(start = 8.dp, end = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier.size(34.dp).clip(CircleShape).background(if (f) Color(0xFF3C64EA) else Fc.S3),
                contentAlignment = Alignment.Center,
            ) {
                Ico(if (favorites) Icons.STAR else groupIcon(title), 19.dp, if (favorites) Fc.Menta else Color.White, fill = favorites)
            }
            T(title, size = 22.sp, display = true)
            T(if (count == 1) "1 canal" else "$count canales", size = 15.sp, color = if (f) Color(0xFFDCE4FF) else Fc.Muted)
            Ico(Icons.CHEVRON_DOWN, 20.dp, if (f) Color.White else Fc.Muted, stroke = 2.2f)
        }
    }
}

/**
 * Un canal en la lista: número, logo y nombre; lo que pasa ahora (con horario, avance y cuánto
 * queda) y lo que sigue. Si el canal no trae guía, solo "En vivo".
 */
@Composable
fun LiveRow(
    ch: Channel,
    cur: Programme?,
    next: Programme?,
    now: Long,
    favorite: Boolean,
    focusRequester: FocusRequester?,
    onFocus: () -> Unit,
    onClick: () -> Unit,
    nameWidth: Dp = 190.dp,
) {
    FocusBox(
        onClick = onClick,
        onFocus = onFocus,
        focusRequester = focusRequester,
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp),
        shape = RoundedCornerShape(14.dp),
        radius = 14.dp,
        bg = Fc.S1,
        focusedBg = Fc.Azul,
    ) { f ->
        Row(
            Modifier
                .fillMaxSize()
                .padding(start = 16.dp, end = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            T(if (ch.num > 0) ch.num.toString() else "", size = 21.sp, display = true, color = if (f) Color(0xFFDCE4FF) else Fc.Num, modifier = Modifier.width(44.dp))
            ChannelLogo(ch.name, ch.logo, width = 58.dp, height = 38.dp, corner = 10.dp, fontSize = 12f)
            Row(Modifier.width(nameWidth), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                T(ch.name, size = 16.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f, fill = false))
                if (favorite) Ico(Icons.STAR, 14.dp, Fc.Menta, fill = true)
            }
            if (cur == null) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(Fc.Menta))
                    T("En vivo", size = 15.sp, weight = FontWeight.SemiBold, color = Fc.Muted2)
                    T("Este canal no trae guía", size = 13.sp, color = if (f) Color(0xFFDCE4FF) else Fc.Muted)
                }
            } else {
                Column(Modifier.weight(1.25f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    T(cur.title, size = 16.sp, weight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        T("${hhmm(cur.start)} a ${hhmm(cur.stop)}", size = 12.5.sp, color = if (f) Color(0xFFDCE4FF) else Fc.Muted)
                        ProgressBar(progressOf(cur, now), 100.dp, 4.dp, track = if (f) Color(0xFF5B7BF0) else Fc.Track)
                        T(minutesLeft(cur, now), size = 12.5.sp, color = if (f) Color(0xFFDCE4FF) else Fc.Muted)
                    }
                }
                Box(
                    Modifier
                        .width(1.dp)
                        .height(36.dp)
                        .background(if (f) Color(0xFF5B7BF0) else Fc.Line2)
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (next != null) {
                        T("Después, ${hhmm(next.start)}", size = 12.5.sp, weight = FontWeight.Bold, color = if (f) Color.White else Fc.Menta)
                        T(next.title, size = 15.sp, color = if (f) Color.White else Fc.Muted2)
                    } else {
                        T("Después", size = 12.5.sp, weight = FontWeight.Bold, color = if (f) Color.White else Fc.Menta)
                        T("Sin información", size = 15.sp, color = if (f) Color(0xFFDCE4FF) else Fc.Muted)
                    }
                }
            }
        }
    }
}

/**
 * Panel de grupos que entra desde la derecha (el fondo se oscurece). Favoritos primero, el grupo
 * que ves marcado con "Viendo". Atrás lo cierra.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun BoxScope.GroupsPanel(vm: AppViewModel, list: Playlist, visible: Boolean, onClose: () -> Unit) {
    BackHandler(enabled = visible) { onClose() }
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.matchParentSize(),
        enter = fadeIn(tween(motionMs(260))),
        exit = fadeOut(tween(motionMs(200))),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0x9E060E2E))
        )
    }
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier
            .align(Alignment.CenterEnd)
            .fillMaxHeight(),
        enter = slideInHorizontally(tween(motionMs(340), easing = FastOutSlowInEasing)) { it } + fadeIn(tween(motionMs(200))),
        exit = slideOutHorizontally(tween(motionMs(260), easing = FastOutSlowInEasing)) { it } + fadeOut(tween(motionMs(200))),
    ) {
        val favCount = remember(vm.data.value) { vm.channelsOf(AppViewModel.FAVORITES).size }
        val groups = if (favCount > 0) listOf(com.fitotv.ui.Group(AppViewModel.FAVORITES, favCount)) + vm.groups else vm.groups
        val current = vm.selectedGroup ?: groups.firstOrNull()?.name
        val startIdx = groups.indexOfFirst { it.name == current }.coerceAtLeast(0)
        val first = remember { FocusRequester() }
        val state = rememberLazyListState(initialFirstVisibleItemIndex = (startIdx - 3).coerceAtLeast(0))
        LaunchedEffect(Unit) {
            delay(60)
            runCatching { first.requestFocus() }
        }
        Column(
            Modifier
                .width(470.dp)
                .fillMaxHeight()
                .background(Fc.Panel)
                .border(1.dp, Fc.Line2)
                .focusProperties { exit = { FocusRequester.Cancel } }
                .focusGroup()
                .padding(start = 36.dp, end = 36.dp, top = 40.dp, bottom = 26.dp),
        ) {
            T("Grupos", size = 30.sp, display = true)
            Gap(h = 4.dp)
            T("${list.name} · ${vm.lib.live.size} canales en ${vm.groups.size} grupos", size = 15.sp, color = Fc.Muted)
            Gap(h = 16.dp)
            LazyColumn(
                state = state,
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                contentPadding = PaddingValues(6.dp),
            ) {
                itemsIndexed(groups, key = { _, g -> g.name }) { i, g ->
                    val fav = g.name == AppViewModel.FAVORITES
                    val sel = g.name == current
                    FocusBox(
                        onClick = {
                            vm.selectGroup(g.name)
                            onClose()
                        },
                        focusRequester = if (i == startIdx) first else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(14.dp),
                        radius = 14.dp,
                        bg = if (sel) Fc.S3 else Color.Transparent,
                        focusedBg = Fc.Azul,
                    ) { f ->
                        Row(
                            Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (fav) Ico(Icons.STAR, 18.dp, Fc.Ambar, fill = true) else Box(Modifier.width(18.dp))
                            T(if (fav) "Favoritos" else g.name, size = 17.sp, weight = if (sel || f) FontWeight.ExtraBold else FontWeight.SemiBold, modifier = Modifier.weight(1f))
                            if (sel) T("Viendo", size = 12.sp, weight = FontWeight.Bold, color = if (f) Color.White else Fc.Menta)
                            T("${g.count}", size = 14.sp, color = if (f) Color(0xFFDCE4FF) else Fc.Dim)
                        }
                    }
                }
            }
            Gap(h = 10.dp)
            T("Atrás para cerrar", size = 13.sp, color = Fc.Dim)
        }
    }
}
