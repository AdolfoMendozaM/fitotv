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
import androidx.compose.foundation.layout.offset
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
import com.fitotv.data.nombreVisible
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
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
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
import kotlinx.coroutines.launch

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
            vm.lib.live.isEmpty() && vm.loading -> Box(
                // Al centro de la tele (no del espacio a la derecha del menú lateral).
                Modifier.fillMaxSize().offset(x = (-40).dp),
                contentAlignment = Alignment.Center,
            ) { Spinner(48.dp) }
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
    val channels = remember(vm.channels, group, d, vm.ordenVersion) { vm.channelsOf(group) }
    val favorites = remember(d) { vm.profileData(d).favorites.toHashSet() }
    val groupTitle = if (group == AppViewModel.FAVORITES) "Favoritos" else group ?: "Canales"
    var hero by remember(list.id, group) { mutableStateOf<Channel?>(null) }
    /** El canal cuya vista previa encendiste con OK (Fuente Autorizada). */
    var previaDe by remember(list.id, group) { mutableStateOf<String?>(null) }
    // Mientras la vista previa está encendida ocupa una pantalla de la cuenta; al apagarla (o salir) se suelta.
    androidx.compose.runtime.DisposableEffect(previaDe) {
        val habia = previaDe
        onDispose { if (habia != null) vm.terminarReproduccion() }
    }
    val shown = hero ?: channels.firstOrNull()
    var panel by remember { mutableStateOf(false) }
    var grupoAlAbrir by remember { mutableStateOf<String?>(null) }
    val groupFr = remember { FocusRequester() }
    var fixing by remember { mutableStateOf<Channel?>(null) }
    val fixFr = remember { FocusRequester() }
    val ef = rememberEntryFocus(vm, "tv", list.id + "|" + group)
    val now = rememberNow()
    val listState = rememberLazyListState()
    val cierre = androidx.compose.runtime.rememberCoroutineScope()

    fun play(ch: Channel) {
        vm.markReturn("tv", "r:" + ch.id)
        vm.play(ch, if (channels.any { it.id == ch.id }) channels else listOf(ch))
    }

    Column(
        Modifier
            .fillMaxSize()
            .padding(horizontal = 56.dp)
    ) {
        Gap(h = 26.dp)
        // Las pestañas de tus listas, fijas arriba y al centro (como en Inicio); la hora a la derecha.
        BarraListas(vm, list, now)
        Gap(h = 14.dp)
        TvHero(
            vm, shown, list, now, onPlay = { play(it) }, fixFr = fixFr, onFix = { fixing = it },
            // El cuadro sigue con el canal que encendiste con OK aunque bajes por la guía (no ocupa otra pantalla:
            // es la misma conexión); cambia hasta que le das OK a otro canal.
            previa = previaDe?.let { id -> channels.firstOrNull { it.id == id } ?: vm.channel(id) },
            // De los datos que se vigilan: la estrella cambia en cuanto la picas (antes hasta volver a abrir el canal).
            favorito = shown != null && shown.id in favorites,
        )
        Gap(h = 22.dp)
        // Los grupos como pastillas («Grupos» abre el panel con todos) y abajo la rejilla con la hora.
        FilaGrupos(
            vm, group, groupFr,
            nota = if (com.fitotv.data.FuenteCuenta.esFuente(list)) "Los más vistos primero · sin guía al final" else null,
            onTodos = { grupoAlAbrir = vm.selectedGroup; panel = true },
        )
        Gap(h = 14.dp)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            // «Favoritos» siempre está a la mano: si todavía no hay ninguno, se dice cómo agregarlos.
            if (group == AppViewModel.FAVORITES && channels.isEmpty()) {
                Column(Modifier.align(Alignment.Center).padding(bottom = 40.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    com.fitotv.ui.components.Ico(Icons.STAR, 30.dp, Fc.Menta, fill = true)
                    T("Todavía no tienes favoritos", size = 20.sp, weight = FontWeight.Bold)
                    T("En cualquier grupo, ponte sobre un canal y pica la ★ de arriba para guardarlo aquí.", size = 15.sp, color = Fc.Muted)
                }
            }
            // La guía como «Ahora y después» (una tarjeta por canal, sin huecos); la rejilla de antes sigue en TvRejilla.kt.
            ListaGuia(
                vm, channels, now, listState, groupFr,
                focoDe = { ch, primero -> ef.of("r:" + ch.id, primero) },
                enPantalla = previaDe,
                onFoco = { hero = it },
                onVer = { ch ->
                    // Fuente Autorizada (cuenta con límite): el primer OK lo pone en el cuadro de arriba;
                    // el segundo lo abre en grande con esa misma conexión.
                    if (com.fitotv.player.Conexiones.limitada(ch.url) && previaDe != ch.id) {
                        hero = ch
                        // Si ya había otra en el cuadro, primero se suelta (su lugar en la cuenta) y luego se pide la nueva:
                        // así nunca hay dos al mismo tiempo ni se queda la nueva sin avisar que sigue viéndose.
                        val habia = previaDe != null
                        previaDe = null
                        cierre.launch {
                            if (habia) { androidx.compose.runtime.withFrameNanos { }; kotlinx.coroutines.delay(150) }
                            if (vm.ocuparParaPrevia(ch)) previaDe = ch.id
                        }
                    } else play(ch)
                },
            )
        }
    }
    GroupsPanel(vm, list, visible = panel, onClose = {
        panel = false
        vm.ultimaTeclaCodigo = 0
        // El foco regresa a «Grupos» (fijo a la izquierda): se pide de nuevo un momento después,
        // cuando el panel ya soltó el foco, para que no caiga en el menú ni en las listas de arriba.
        if (vm.selectedGroup != grupoAlAbrir) return@GroupsPanel   // eligió otro grupo: el foco va a su primer canal
        runCatching { groupFr.requestFocus() }
        cierre.launch {
            repeat(3) {
                delay(80)
                runCatching { groupFr.requestFocus() }
            }
        }
    })
    GuideFixPanel(vm, fixing, now, onClose = {
        // El Atrás que cerró el panel ya se usó: que el menú lateral no lo tome como si lo hubieras pedido.
        vm.ultimaTeclaCodigo = 0
        // El foco pasa a «Corregir» antes de quitar el panel: si no, caía un instante en el menú lateral.
        runCatching { fixFr.requestFocus() }
        fixing = null
        vm.guideFixClosed()
        cierre.launch {
            repeat(3) {
                delay(80)
                runCatching { fixFr.requestFocus() }
            }
        }
    })
}

/** Arriba: el canal enfocado, lo que pasa ahora y su video (sin letreros encima). */
@Composable
private fun TvHero(
    vm: AppViewModel,
    ch: Channel?,
    list: Playlist,
    now: Long,
    onPlay: (Channel) -> Unit,
    fixFr: FocusRequester,
    onFix: (Channel) -> Unit,
    /** El canal que está en el cuadro de arriba (lo encendiste con OK); sigue ahí aunque te muevas por la guía. */
    previa: Channel? = null,
    favorito: Boolean = false,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(190.dp),
        horizontalArrangement = Arrangement.spacedBy(40.dp),
    ) {
        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
        ) {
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
                    // Canal de evento sin guía: arriba la hora, en grande el partido.
                    val evento = if (cur == null) com.fitotv.data.EventosEnNombre.de(ch) else null
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (ch.num > 0) T(ch.num.toString(), size = 28.sp, display = true, color = Fc.Num)
                            ChannelLogo(ch.nombreVisible, ch.logo, width = 56.dp, height = 34.dp, corner = 9.dp, fontSize = 11f)
                            T(evento?.cuando(now) ?: ch.nombreVisible, size = 18.sp, weight = FontWeight.SemiBold, color = Fc.Muted2)
                        }
                        Gap(h = 6.dp)
                        T(cur?.title ?: evento?.titulo ?: "En vivo", size = 36.sp, display = true, letterSpacing = (-0.5).sp)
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
                            // Sin programa a esta hora pero con guía más tarde: no se dice que no trae guía.
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.size(8.dp).clip(CircleShape).background(Fc.Menta))
                                T(
                                    when {
                                        evento != null -> when (evento.fase(now)) {
                                            com.fitotv.data.EventoEnNombre.Fase.ANTES -> "Todavía no empieza"
                                            com.fitotv.data.EventoEnNombre.Fase.DESPUES -> "Ya terminó"
                                            else -> "En vivo"
                                        }
                                        next != null -> "Sin programa en la guía a esta hora"
                                        else -> "Este canal no trae guía"
                                    },
                                    size = 15.sp, color = Fc.Muted,
                                )
                            }
                            if (next != null) {
                                Gap(h = 4.dp)
                                T("Después, ${next.title} a las ${hhmm(next.start)}", size = 14.sp, color = Fc.Muted)
                            }
                        }
                    }
                }
                Box(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    PrimaryButton("Ver ahora", onClick = { onPlay(ch) }, icon = Icons.PLAY, height = 46.dp)
                    RoundIconButton(Icons.STAR, onClick = { vm.toggleFavorite(ch.id) }, size = 46.dp, fill = favorito, tint = if (favorito) Fc.Menta else Fc.Text)
                    if (vm.canFixGuide(ch)) FixGuideButton(fixFr) { onFix(ch) }
                }
            }
        }
        Box(
            Modifier
                .width(338.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(20.dp))
                .background(Fc.S3)
                .border(1.dp, Fc.Line2, RoundedCornerShape(20.dp))
        ) {
            LivePreview(previa ?: ch, Modifier.fillMaxSize(), encendida = previa != null)
            // Si estás parado en otro canal, abajo del cuadro dice cuál se está viendo.
            if (previa != null && previa.id != ch?.id) {
                Row(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(10.dp)
                        .height(26.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(Color(0xCC070F1F))
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(Color(0xFFFF3D5A)))
                    T("En pantalla · ${previa.nombreVisible}", size = 12.5.sp, weight = FontWeight.Bold, maxLines = 1)
                }
            }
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

/** Arriba de Inicio y de TV: las pestañas de tus listas al centro y la hora a la derecha (no se mueven). */
@Composable
fun BarraListas(vm: AppViewModel, list: Playlist, now: Long) {
    Box(Modifier.fillMaxWidth().height(44.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 110.dp), horizontalArrangement = Arrangement.Center) {
            ListSwitcher(vm, list)
        }
        T(hhmm(now), size = 20.sp, display = true, color = Fc.Muted2, modifier = Modifier.align(Alignment.CenterEnd))
    }
}

/**
 * Las listas como botones: con dos o tres se cambia de lista ahí mismo (sin abrir otra pantalla).
 * Con una sola, o con más de tres, se queda el botón que abre tus listas.
 */
@Composable
fun ListSwitcher(vm: AppViewModel, list: Playlist) {
    val lists = vm.listsOf()
    // Una pestaña por lista (hasta 4); con más, la abierta y «Más listas».
    val visibles = if (lists.size <= 4) lists else listOf(list)
    Row(
        Modifier
            .clip(RoundedCornerShape(22.dp))
            .background(Color(0xB81C2B4D))
            .border(1.dp, Color(0xFF2A3B66), RoundedCornerShape(22.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        visibles.forEach { l ->
            val on = l.id == list.id
            Pestana(l.name, on) {
                if (!on) vm.setActiveList(l.id) else if (lists.size == 1) vm.go(Screen.Lists)
            }
        }
        if (lists.size > 4) Pestana("Más listas", false) { vm.go(Screen.Lists) }
    }
}

/** Una pestaña de lista: la abierta va clara; con el foco, borde blanco. */
@Composable
private fun Pestana(nombre: String, on: Boolean, onClick: () -> Unit) {
    FocusBox(
        onClick = onClick,
        modifier = Modifier.height(36.dp),
        shape = RoundedCornerShape(18.dp),
        radius = 18.dp,
        bg = if (on) Color(0xFFEAF0FA) else Color.Transparent,
        focusedBg = if (on) Color(0xFFEAF0FA) else Fc.S3,
        contentAlignment = Alignment.Center,
    ) {
        T(
            nombre,
            size = 15.sp,
            weight = FontWeight.Bold,
            color = if (on) Fc.Noche else Fc.Muted2,
            modifier = Modifier.padding(horizontal = 18.dp),
        )
    }
}

/** Un botón de lista: la abierta va llena (con su letra en menta); las demás, solo con su borde. */
@Composable
private fun ListButton(name: String, sub: String, on: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(21.dp)
    FocusBox(
        onClick = onClick,
        modifier = Modifier.height(42.dp),
        shape = shape,
        radius = 21.dp,
        bg = if (on) Fc.S2 else Color.Transparent,
    ) {
        Row(
            Modifier
                .height(42.dp)
                .then(if (on) Modifier else Modifier.border(1.5.dp, Fc.S3, shape))
                .padding(start = 7.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier.size(28.dp).clip(RoundedCornerShape(9.dp)).background(if (on) Fc.Menta else Fc.S3),
                contentAlignment = Alignment.Center,
            ) {
                T(name.take(1).uppercase(), size = 14.sp, color = if (on) Fc.Noche else Fc.Muted, weight = FontWeight.Bold)
            }
            T(name, size = 15.sp, weight = FontWeight.SemiBold, color = if (on) Fc.Text else Fc.Muted)
            if (sub.isNotEmpty()) T(sub, size = 15.sp, color = Fc.Muted)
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
                Modifier.size(34.dp).clip(CircleShape).background(if (f) Color(0xFF8CEBDC) else Fc.S3),
                contentAlignment = Alignment.Center,
            ) {
                Ico(if (favorites) Icons.STAR else groupIcon(title), 19.dp, if (favorites) Fc.Menta else Color.White, fill = favorites)
            }
            T(title, size = 22.sp, display = true)
            T(if (count == 1) "1 canal" else "$count canales", size = 15.sp, color = if (f) Color(0xFFEAF0FA) else Fc.Muted)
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
            T(if (ch.num > 0) ch.num.toString() else "", size = 21.sp, display = true, color = if (f) Color(0xFFEAF0FA) else Fc.Num, modifier = Modifier.width(44.dp))
            ChannelLogo(ch.nombreVisible, ch.logo, width = 58.dp, height = 38.dp, corner = 10.dp, fontSize = 12f)
            Row(Modifier.width(nameWidth), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                T(ch.nombreVisible, size = 16.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f, fill = false))
                if (favorite) Ico(Icons.STAR, 14.dp, Fc.Menta, fill = true)
            }
            if (cur == null) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(Fc.Menta))
                    T("En vivo", size = 15.sp, weight = FontWeight.SemiBold, color = Fc.Muted2)
                    T(com.fitotv.data.EventosEnNombre.de(ch)?.cuando() ?: "Este canal no trae guía", size = 13.sp, color = if (f) Color(0xFFEAF0FA) else Fc.Muted)
                }
            } else {
                Column(Modifier.weight(1.25f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    T(cur.title, size = 16.sp, weight = FontWeight.Bold)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        T("${hhmm(cur.start)} a ${hhmm(cur.stop)}", size = 12.5.sp, color = if (f) Color(0xFFEAF0FA) else Fc.Muted)
                        ProgressBar(progressOf(cur, now), 100.dp, 4.dp, track = if (f) Color(0x38FFFFFF) else Fc.Track)
                        T(minutesLeft(cur, now), size = 12.5.sp, color = if (f) Color(0xFFEAF0FA) else Fc.Muted)
                    }
                }
                Box(
                    Modifier
                        .width(1.dp)
                        .height(36.dp)
                        .background(if (f) Color(0xFF8CEBDC) else Fc.Line2)
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (next != null) {
                        T("Después, ${hhmm(next.start)}", size = 12.5.sp, weight = FontWeight.Bold, color = if (f) Color.White else Fc.Menta)
                        T(next.title, size = 15.sp, color = if (f) Color.White else Fc.Muted2)
                    } else {
                        T("Después", size = 12.5.sp, weight = FontWeight.Bold, color = if (f) Color.White else Fc.Menta)
                        T("Sin información", size = 15.sp, color = if (f) Color(0xFFEAF0FA) else Fc.Muted)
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
                .background(Color(0x9E050B17))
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
                            T("${g.count}", size = 14.sp, color = if (f) Color(0xFFEAF0FA) else Fc.Dim)
                        }
                    }
                }
            }
            Gap(h = 10.dp)
            T("Atrás para cerrar", size = 13.sp, color = Fc.Dim)
        }
    }
}

/** "Corregir guía", junto a Ver ahora y la estrella. */
@Composable
private fun FixGuideButton(fr: FocusRequester, onClick: () -> Unit) {
    FocusBox(
        onClick = onClick,
        focusRequester = fr,
        modifier = Modifier.height(46.dp),
        shape = RoundedCornerShape(23.dp),
        radius = 23.dp,
        bg = Fc.S2,
        focusedBg = Fc.Azul,
    ) {
        Row(
            Modifier
                .height(46.dp)
                .padding(start = 16.dp, end = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Ico(Icons.GUIDE_FIX, 20.dp, Color.White, stroke = 2f)
            T("Corregir guía", size = 16.sp, weight = FontWeight.Bold)
        }
    }
}

/** «Igual», «+20 min», «−1 h 15 min». */
internal fun corrimiento(min: Int): String {
    if (min == 0) return "Igual"
    val a = kotlin.math.abs(min)
    val txt = listOfNotNull((a / 60).takeIf { it > 0 }?.let { "$it h" }, (a % 60).takeIf { it > 0 }?.let { "$it min" }).joinToString(" ")
    return (if (min > 0) "+" else "−") + txt
}

/** "Señal de México"; si la guía no dice el país, el nombre del canal en esa guía. */
private fun altLabels(alts: List<com.fitotv.data.GuideAlt>): List<String> {
    val base = alts.map { a -> com.fitotv.data.EpgNames.countryName(a.country)?.let { "Señal de $it" } ?: a.name }
    return base.mapIndexed { i, l ->
        if (base.count { it == l } > 1 && l != alts[i].name) "$l · ${alts[i].name}" else l
    }
}

/**
 * "Corregir guía" de un canal: entra desde la izquierda y deja ver el video del canal a la
 * derecha para comparar. Arriba "Automático" y las señales del canal en las guías, cada una con
 * lo que pasa ahora; abajo "Correr la hora". Lo que elijas se ve al instante y se recuerda para
 * este canal en esta lista.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun BoxScope.GuideFixPanel(vm: AppViewModel, ch: Channel?, now: Long, oscurecer: Boolean = true, onClose: () -> Unit) {
    val visible = ch != null
    BackHandler(enabled = visible) { onClose() }
    // Se oscurece la lista de canales (el video de arriba a la derecha queda a la vista). En el canal en
    // grande no: ahí el video es todo lo de la derecha.
    AnimatedVisibility(
        visible = visible && oscurecer,
        modifier = Modifier
            .matchParentSize()
            .padding(top = 284.dp),
        enter = fadeIn(tween(motionMs(260))),
        exit = fadeOut(tween(motionMs(200))),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0x9E050B17))
        )
    }
    var last by remember { mutableStateOf<Channel?>(null) }
    if (ch != null) last = ch
    val shownCh = ch ?: last
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier
            .align(Alignment.CenterStart)
            .fillMaxHeight(),
        enter = slideInHorizontally(tween(motionMs(340), easing = FastOutSlowInEasing)) { -it } + fadeIn(tween(motionMs(200))),
        exit = slideOutHorizontally(tween(motionMs(260), easing = FastOutSlowInEasing)) { -it } + fadeOut(tween(motionMs(200))),
    ) {
        val c = shownCh ?: return@AnimatedVisibility
        // Se vuelve a armar en cuanto se guarda: lo elegido y «Correr la hora» se ven al momento (en el canal
        // en grande no se veían: la pantalla no se enteraba del cambio y las flechas siempre partían de «Igual»).
        val datos by vm.data.collectAsState()
        val fix = remember(datos, c.id) { vm.guideFixOf(c) }
        val fixActual by androidx.compose.runtime.rememberUpdatedState(fix)
        // Lo que corrigió la familia en otras teles se revisa al abrir (antes tardaba hasta 30 minutos).
        LaunchedEffect(c.id) { vm.bajarGuias(); vm.pedirGuiaProveedor(c) }
        // (se vuelve a armar cuando cambia la guía: llega la del proveedor o se acomoda la hora)
        @Suppress("UNUSED_VARIABLE") val guiaVer = vm.epg
        val alts = vm.guideAltsOf(c)
        val labels = remember(alts) { altLabels(alts) }
        // La hora como se ve: lo que se corrió más lo que se acomodó sola con la guía del proveedor.
        val efectivo = vm.corrimientoEfectivo(c)
        val shift = efectivo * 60_000L
        val first = remember { FocusRequester() }
        // «Del proveedor» (como en la web y en Roku): la guía que trae el proveedor para SU señal.
        val provKey = vm.altProveedor(c)
        val provProgs = vm.guiaProveedorDe(c)
        val conProv = provKey != null && alts.none { it.key == provKey } && (provProgs.isNotEmpty() || fix.alt == provKey)
        val selectedIdx = when {
            fix.alt.isEmpty() -> 0
            conProv && fix.alt == provKey -> -1
            else -> (alts.indexOfFirst { it.key == fix.alt } + 1).coerceAtLeast(0)
        }
        LaunchedEffect(Unit) {
            delay(60)
            runCatching { first.requestFocus() }
        }
        Box(
            Modifier
                .width(540.dp)
                .fillMaxHeight()
                .background(Fc.Panel)
                .border(1.dp, Fc.Line2)
        ) {
        Column(
            Modifier
                .fillMaxHeight()
                .onPreviewKeyEvent { e ->
                    val k = e.nativeKeyEvent.keyCode
                    if (k != android.view.KeyEvent.KEYCODE_BACK && k != android.view.KeyEvent.KEYCODE_ESCAPE) return@onPreviewKeyEvent false
                    if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) onClose()
                    true
                }
                .focusProperties { exit = { FocusRequester.Cancel } }
                .focusGroup()
                .padding(start = 40.dp, end = 36.dp, top = 40.dp, bottom = 60.dp),
        ) {
            T("Guía de ${c.nombreVisible}", size = 30.sp, display = true)
            Gap(h = 4.dp)
            T("Elige la que coincida con lo que ves en el video de la derecha", size = 15.sp, color = Fc.Muted, maxLines = 2)
            Gap(h = 18.dp)
            LazyColumn(
                modifier = Modifier.weight(1f, fill = false),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(6.dp),
            ) {
                // Si la eligió otra tele de la familia, sale como «Recomendada» con quién y cuánto corrió la hora.
                val deOtro = fix.by.isNotEmpty()
                val quien = fix.by.substringBefore(" · ")
                val nota = if (deOtro) "la eligió $quien" + (if (fix.shiftMin != 0) ", ${corrimiento(fix.shiftMin)}" else "") else null
                item(key = "auto") {
                    val usedIdx = alts.indexOfFirst { it.used }
                    val sub = if (usedIdx >= 0) "Ahora usa: ${labels[usedIdx]}" else "SAGA+ elige la que mejor coincide"
                    FixOption(
                        title = "Automático",
                        tag = if (fix.alt.isEmpty()) (if (deOtro) "Recomendada" else "Elegido") else null,
                        recomendada = deOtro && fix.alt.isEmpty(),
                        line = if (deOtro && fix.alt.isEmpty()) "$sub · $nota" else sub,
                        progress = null,
                        selected = fix.alt.isEmpty(),
                        fr = if (selectedIdx == 0) first else null,
                    ) { vm.setGuideFix(c, fix.copy(alt = "")) }
                }
                if (conProv && provKey != null) item(key = "proveedor") {
                    // (su hora es la del proveedor: al elegirla se quita lo que se haya corrido)
                    val usa = fix.alt == provKey
                    val progs = if (usa && fix.shiftMin != 0) com.fitotv.data.AjusteHora.mover(provProgs, fix.shiftMin * 60_000L) else provProgs
                    val (cur, _) = com.fitotv.data.EpgRepository.nowNext(progs, now)
                    val esRecomendada = deOtro && usa
                    val ahoraTxt = if (cur != null) "Ahora: ${cur.title} · ${hhmm(cur.start)} a ${hhmm(cur.stop)}" else "Ahora: sin información"
                    FixOption(
                        title = "Del proveedor",
                        tag = if (esRecomendada) "Recomendada" else if (usa) "La que usas" else null,
                        recomendada = esRecomendada,
                        line = if (esRecomendada) "$ahoraTxt · $nota" else ahoraTxt,
                        progress = cur?.let { progressOf(it, now) },
                        selected = usa,
                        fr = if (selectedIdx == -1) first else null,
                    ) { vm.setGuideFix(c, fix.copy(alt = provKey, shiftMin = 0)) }
                }
                itemsIndexed(alts, key = { _, a -> a.key }) { i, a ->
                    val progs = if (shift == 0L) a.progs else a.progs.map { it.copy(start = it.start + shift, stop = it.stop + shift) }
                    val (cur, _) = com.fitotv.data.EpgRepository.nowNext(progs, now)
                    val inUse = if (fix.alt.isEmpty()) a.used else fix.alt == a.key
                    val esRecomendada = deOtro && fix.alt == a.key
                    val ahoraTxt = if (cur != null) "Ahora: ${cur.title} · ${hhmm(cur.start)} a ${hhmm(cur.stop)}" else "Ahora: sin información"
                    FixOption(
                        title = labels[i],
                        tag = if (esRecomendada) "Recomendada" else if (inUse) "La que usas" else null,
                        recomendada = esRecomendada,
                        line = if (esRecomendada) "$ahoraTxt · $nota" else ahoraTxt,
                        progress = cur?.let { progressOf(it, now) },
                        selected = fix.alt == a.key,
                        fr = if (selectedIdx == i + 1) first else null,
                    ) { vm.setGuideFix(c, fix.copy(alt = a.key)) }
                }
            }
            Gap(h = 20.dp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                T("Correr la hora", size = 17.sp, weight = FontWeight.SemiBold)
                // ◀ ▶ de 5 en 5 minutos (hasta 3 h para cada lado); OK la regresa a «Igual».
                FocusBox(
                    onClick = { if (fix.shiftMin != 0 || efectivo != 0) vm.setGuideFix(c, fix.copy(shiftMin = 0)) },
                    modifier = Modifier
                        .height(46.dp)
                        .onPreviewKeyEvent { e ->
                            val k = e.nativeKeyEvent.keyCode
                            if (k != android.view.KeyEvent.KEYCODE_DPAD_LEFT && k != android.view.KeyEvent.KEYCODE_DPAD_RIGHT) return@onPreviewKeyEvent false
                            if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) {
                                val f = fixActual
                                // (desde la hora como se ve, de 5 en 5; moverla a mano manda sobre la que se acomoda sola)
                                val desde = Math.round(vm.corrimientoEfectivo(c) / 5.0).toInt() * 5
                                val nuevo = (desde + if (k == android.view.KeyEvent.KEYCODE_DPAD_RIGHT) 5 else -5).coerceIn(-180, 180)
                                if (nuevo != f.shiftMin || com.fitotv.data.AjusteHora.seAcomodaSola(f)) {
                                    vm.setGuideFix(c, f.copy(shiftMin = nuevo))
                                    vm.sounds.play(com.fitotv.sound.Sfx.TICK)
                                }
                            }
                            true
                        },
                    shape = RoundedCornerShape(23.dp),
                    radius = 23.dp,
                    bg = Fc.S2,
                    focusedBg = Fc.S3,
                ) { f ->
                    Row(Modifier.height(46.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(34.dp).clip(CircleShape).background(Color(0x1FFFFFFF)), contentAlignment = Alignment.Center) { Ico("M14.5 6l-6 6 6 6", 16.dp, Color.White, stroke = 2.4f) }
                        Box(Modifier.width(110.dp), contentAlignment = Alignment.Center) { T(corrimiento(efectivo), size = 16.sp, weight = FontWeight.ExtraBold) }
                        Box(Modifier.size(34.dp).clip(CircleShape).background(Color(0x1FFFFFFF)), contentAlignment = Alignment.Center) { Ico("M9.5 6l6 6-6 6", 16.dp, Color.White, stroke = 2.4f) }
                    }
                }
                T("◀ ▶ de 5 en 5 min", size = 13.sp, color = Fc.Dim)
            }
        }
        T(
            "Se guarda para todas las teles de la familia · Atrás para cerrar",
            size = 13.sp,
            color = Fc.Dim,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 40.dp, bottom = 26.dp),
        )
        }
    }
}

@Composable
private fun FixOption(
    title: String,
    tag: String?,
    recomendada: Boolean = false,
    line: String,
    progress: Float?,
    selected: Boolean,
    fr: FocusRequester?,
    onClick: () -> Unit,
) {
    FocusBox(
        onClick = onClick,
        focusRequester = fr,
        modifier = Modifier
            .fillMaxWidth()
            .height(74.dp),
        shape = RoundedCornerShape(16.dp),
        radius = 16.dp,
        bg = if (selected) Fc.S3 else Color.Transparent,
        focusedBg = Fc.Azul,
    ) { f ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                T(title, size = 18.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f, fill = false))
                if (tag != null) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (f) Color(0x33FFFFFF) else if (recomendada) Color(0x2EFFD27A) else Fc.MentaSoft)
                            .padding(horizontal = 9.dp, vertical = 3.dp)
                    ) { T(tag, size = 12.sp, weight = FontWeight.Bold, color = if (f) Color.White else if (recomendada) Color(0xFFFFD27A) else Fc.Menta) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (progress != null) ProgressBar(progress, 40.dp, 4.dp, track = if (f) Color(0x38FFFFFF) else Fc.Track)
                T(line, size = 14.sp, color = if (f) Color(0xFFEAF0FA) else Fc.Muted2)
            }
        }
    }
}
