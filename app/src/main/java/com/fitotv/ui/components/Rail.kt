package com.fitotv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitotv.data.ContentKind
import com.fitotv.ui.AppViewModel
import com.fitotv.ui.Screen
import com.fitotv.ui.theme.Fc
import com.fitotv.ui.theme.T

enum class Tab { HOME, TV, RECENTS, GUIDE, MOVIES, SERIES, SEARCH, SETTINGS }

private data class NavItem(val tab: Tab, val label: String, val icon: String, val screen: Screen, val fillIcon: String? = null)

private val navItems = listOf(
    NavItem(Tab.HOME, "Inicio", Icons.HOME, Screen.Home),
    NavItem(Tab.TV, "TV", Icons.CONTROL, Screen.Tv),
    NavItem(Tab.RECENTS, "Recientes", Icons.CLOCK, Screen.Recents),
    NavItem(Tab.MOVIES, "Películas", Icons.CLAP, Screen.Catalog(ContentKind.MOVIE)),
    NavItem(Tab.SERIES, "Series", Icons.SEASONS, Screen.Catalog(ContentKind.SERIES), fillIcon = Icons.SEASONS_PLAY),
    NavItem(Tab.SEARCH, "Buscar", Icons.SEARCH, Screen.Search),
)

private val ITEM_H = 64.dp
private val ITEM_GAP = 6.dp

/**
 * Menú lateral de las pantallas principales, como en el diseño.
 *
 * El menú solo se activa con la flecha izquierda: subir o bajar dentro de la pantalla nunca salta
 * al menú. Al entrar al menú el foco cae en la sección donde estás, y al volver a la derecha
 * regresa a lo último que tenías elegido.
 *
 * Películas y Series solo aparecen si la lista activa las trae. El fondo azul de la sección
 * elegida se desliza desde la sección anterior, y la pantalla nueva entra suave desde un lado.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun MainScaffold(vm: AppViewModel, tab: Tab, content: @Composable BoxScope.() -> Unit) {
    val d by vm.data.collectAsState()
    val profile = vm.profile(d)
    val current = remember { FocusRequester() }
    val motion = LocalMotion.current
    val items = navItems.filter { item ->
        when (item.tab) {
            Tab.MOVIES -> vm.lib.movies.items.isNotEmpty() || tab == Tab.MOVIES
            Tab.SERIES -> vm.lib.shows.items.isNotEmpty() || tab == Tab.SERIES
            else -> true
        }
    }
    val index = items.indexOfFirst { it.tab == tab }
    val fromIndex = items.indexOfFirst { it.tab == vm.railTab }.takeIf { it >= 0 } ?: index
    val step = ITEM_H + ITEM_GAP
    // El fondo azul sale de donde estaba la sección anterior y se desliza a la nueva.
    val pill = remember { androidx.compose.animation.core.Animatable(fromIndex.coerceAtLeast(0).toFloat()) }
    androidx.compose.runtime.LaunchedEffect(index) {
        if (index >= 0) {
            if (motion) pill.animateTo(index.toFloat(), androidx.compose.animation.core.tween(320, easing = androidx.compose.animation.core.FastOutSlowInEasing))
            else pill.snapTo(index.toFloat())
        }
        vm.railTab = tab
    }
    // La pantalla nueva entra suave desde un lado (solo si vienes de otra sección).
    val slideIn = remember { androidx.compose.animation.core.Animatable(if (motion && vm.railTab != tab) 1f else 0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (slideIn.value > 0f) slideIn.animateTo(0f, androidx.compose.animation.core.tween(360, easing = androidx.compose.animation.core.FastOutSlowInEasing))
    }
    Row(
        Modifier
            .fillMaxSize()
    ) {
        Column(
            Modifier
                .width(96.dp)
                .fillMaxHeight()
                .background(Fc.Panel)
                .border(width = 1.dp, color = Fc.Line, shape = RoundedCornerShape(0.dp))
                .focusProperties { enter = { current } }
                .focusGroup()
                .padding(vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LogoIcon(44.dp)
            Gap(h = 10.dp)
            FocusBox(
                onClick = { vm.go(Screen.Profiles) },
                modifier = Modifier.size(50.dp),
                shape = CircleShape,
                radius = 25.dp,
                bg = Color.Transparent,
                focusedBg = Color.Transparent,
            ) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .border(3.dp, Fc.Menta, CircleShape)
                ) {
                    AvatarImage(profile?.avatar, 50.dp, Modifier.avatarCompartido(profile?.id))
                }
            }
            Gap(h = 16.dp)
            Box {
                if (index >= 0) {
                    Box(
                        Modifier
                            .padding(start = 0.dp)
                            .graphicsLayer { translationY = (pill.value * step.toPx()) }
                            .size(72.dp, ITEM_H)
                            .background(Fc.Azul, RoundedCornerShape(16.dp))
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(ITEM_GAP)) {
                    items.forEach { item ->
                        RailButton(item.label, item.icon, item.fillIcon, selected = item.tab == tab, fr = if (item.tab == tab) current else null) {
                            if (item.tab != tab) vm.openTab(item.screen)
                        }
                    }
                }
            }
            Box(Modifier.weight(1f))
            RailButton("Ajustes", Icons.SETTINGS, null, selected = tab == Tab.SETTINGS, fr = if (tab == Tab.SETTINGS) current else null, solid = true) {
                if (tab != Tab.SETTINGS) vm.openTab(Screen.Settings)
            }
        }
        Box(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .graphicsLayer {
                    translationX = slideIn.value * 28.dp.toPx()
                    alpha = 1f - slideIn.value
                }
                .focusProperties {
                    exit = { dir ->
                        if (dir == FocusDirection.Up || dir == FocusDirection.Down) FocusRequester.Cancel else FocusRequester.Default
                    }
                }
                .focusRestorer()
                .focusGroup()
        ) {
            content()
        }
    }
}

@Composable
private fun RailButton(
    label: String,
    icon: String,
    fillIcon: String?,
    selected: Boolean,
    fr: FocusRequester? = null,
    solid: Boolean = false,
    onClick: () -> Unit,
) {
    // La sección elegida no pinta su fondo: lo pinta el fondo azul que se desliza (salvo Ajustes).
    val selectedBg = if (solid) Fc.Azul else Color.Transparent
    FocusBox(
        onClick = onClick,
        focusRequester = fr,
        modifier = Modifier.size(72.dp, ITEM_H),
        bg = if (selected) selectedBg else Color.Transparent,
        focusedBg = if (selected) selectedBg else Fc.S3,
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val tint = if (selected) Color.White else Fc.Muted
            Box {
                Ico(icon, 24.dp, tint)
                if (fillIcon != null) Ico(fillIcon, 24.dp, tint, fill = true)
            }
            T(label, size = 12.sp, weight = FontWeight.SemiBold, color = tint)
        }
    }
}

/** Pantalla vacía con una acción clara (sin lista, sin canales, sin resultados…). */
@Composable
fun EmptyState(title: String, text: String, action: String?, onAction: (() -> Unit)?, icon: String = Icons.LIST) {
    Column(
        Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier
                .size(84.dp)
                .background(Fc.S2, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Ico(icon, 40.dp, Fc.Num) }
        Gap(h = 24.dp)
        T(title, size = 34.sp, display = true)
        Gap(h = 10.dp)
        T(text, size = 19.sp, color = Fc.Muted, maxLines = 3)
        if (action != null && onAction != null) {
            Gap(h = 28.dp)
            val fr = com.fitotv.ui.rememberAutoFocus()
            PrimaryButton(action, onClick = onAction, icon = Icons.PLUS, focusRequester = fr)
        }
    }
}

@Composable
fun Crumb(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        T(text, size = 14.sp, color = Fc.Muted)
    }
}
