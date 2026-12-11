package com.fitotv.ui.components

import androidx.compose.foundation.background
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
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

private val ITEM_H = 52.dp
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
@OptIn(ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun MainScaffold(vm: AppViewModel, tab: Tab, content: @Composable BoxScope.() -> Unit) {
    val d by vm.data.collectAsState()
    val profile = vm.profile(d)
    val current = remember { FocusRequester() }
    val contenido = remember { FocusRequester() }
    val motion = LocalMotion.current
    // (cuenta solo de películas: sin Inicio, TV ni Recientes)
    val soloPelis = vm.soloPeliculas(d)
    val items = navItems.filter { item ->
        when (item.tab) {
            Tab.MOVIES -> vm.lib.movies.items.isNotEmpty() || tab == Tab.MOVIES
            Tab.SERIES -> vm.lib.shows.items.isNotEmpty() || tab == Tab.SERIES
            Tab.HOME, Tab.TV, Tab.RECENTS -> !soloPelis
            else -> true
        }
    }
    // El menú se abre cuando el control entra en él (como en Disney+): encima de la pantalla, sin moverla.
    var abierto by remember { mutableStateOf(false) }
    // Si el foco cayó en el menú sin que lo pidieras (al entrar a Inicio mientras carga, por ejemplo), se
    // queda cerrado: solo se abre con ◀ / Atrás o en cuanto aprietas algo estando en él.
    var mostrar by remember { mutableStateOf(false) }
    val apertura = androidx.compose.animation.core.animateFloatAsState(
        if (abierto && mostrar) 1f else 0f,
        androidx.compose.animation.core.tween(if (motion) 240 else 0, easing = androidx.compose.animation.core.FastOutSlowInEasing),
        label = "menu",
    )
    // La caja de foco recorre las secciones de una a otra.
    var enfocado by remember { mutableStateOf(-1) }
    val caja = remember { androidx.compose.animation.core.Animatable(items.indexOfFirst { it.tab == tab }.coerceAtLeast(0).toFloat()) }
    androidx.compose.runtime.LaunchedEffect(enfocado) {
        if (enfocado >= 0) {
            if (motion && abierto && mostrar) caja.animateTo(enfocado.toFloat(), androidx.compose.animation.core.tween(200, easing = androidx.compose.animation.core.FastOutSlowInEasing))
            else caja.snapTo(enfocado.toFloat())
        }
    }
    androidx.compose.runtime.LaunchedEffect(tab) { vm.railTab = tab }
    // La pantalla nueva entra suave desde un lado (solo si vienes de otra sección).
    val slideIn = remember { androidx.compose.animation.core.Animatable(if (motion && vm.railTab != tab) 1f else 0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (slideIn.value > 0f) slideIn.animateTo(0f, androidx.compose.animation.core.tween(300, easing = androidx.compose.animation.core.FastOutSlowInEasing))
    }
    // El menú se abrió solo (al volver de elegir una lista, por ejemplo): el foco baja al contenido
    // en cuanto haya algo que enfocar, salvo que ya estés usando el menú.
    var sinPedir by remember { mutableStateOf(0) }
    androidx.compose.runtime.LaunchedEffect(sinPedir) {
        if (sinPedir == 0) return@LaunchedEffect
        val tecla = vm.ultimaTecla
        repeat(40) {
            if (!abierto || vm.ultimaTecla != tecla) return@LaunchedEffect
            runCatching { contenido.requestFocus() }
            kotlinx.coroutines.delay(100)
        }
    }
    // Al regresar del menú (▶), el foco vuelve a lo que tenías elegido sin que la pantalla se recorra.
    val quietoHasta = remember { longArrayOf(0L) }
    val base = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
    val quieto = remember(base) {
        object : androidx.compose.foundation.gestures.BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
                if (android.os.SystemClock.uptimeMillis() < quietoHasta[0]) 0f else base.calculateScrollDistance(offset, size, containerSize)
        }
    }
    val ancho = RAIL_CERRADO + (RAIL_ABIERTO - RAIL_CERRADO) * apertura.value
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(start = RAIL_CERRADO)
                .graphicsLayer { translationX = slideIn.value * 22.dp.toPx() }
                .focusRequester(contenido)
                .focusProperties {
                    exit = { dir ->
                        if (dir == FocusDirection.Up || dir == FocusDirection.Down) FocusRequester.Cancel else FocusRequester.Default
                    }
                }
                .focusRestorer()
                .focusGroup()
        ) {
            androidx.compose.runtime.CompositionLocalProvider(LocalMenu provides current, androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides quieto) { content() }
        }
        // Al abrirse, la pantalla de atrás se oscurece desde la izquierda.
        if (apertura.value > 0f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = apertura.value }
                    .background(androidx.compose.ui.graphics.Brush.horizontalGradient(0f to Fc.Noche.copy(alpha = 0.92f), 0.55f to Fc.Noche.copy(alpha = 0.55f), 1f to Color.Transparent))
            )
        }
        Column(
            Modifier
                .width(ancho)
                .fillMaxHeight()
                .padding(start = 12.dp * apertura.value, top = 12.dp * apertura.value, bottom = 12.dp * apertura.value)
                .then(
                    if (apertura.value > 0f) Modifier
                        .background(Fc.S1.copy(alpha = 0.97f * apertura.value), RoundedCornerShape(24.dp))
                        .border(1.dp, Fc.Line2.copy(alpha = apertura.value), RoundedCornerShape(24.dp))
                    else Modifier
                )
                .onFocusChanged {
                    if (it.hasFocus && !abierto) {
                        // ¿Lo abriste tú (◀ o Atrás hace un momento)? Si no, el foco cayó aquí al cambiar de pantalla.
                        val hace = android.os.SystemClock.uptimeMillis() - vm.ultimaTecla
                        // Atrás que te regresó a esta pantalla (de Películas a Inicio, por ejemplo) no cuenta: se
                        // apretó en la pantalla de antes.
                        val pedido = hace < 900 && vm.ultimaTeclaCodigo in TECLAS_MENU && vm.ultimaTeclaPantalla === vm.screen
                        if (!pedido) sinPedir++
                        mostrar = pedido
                    }
                    if (!it.hasFocus) mostrar = false
                    if (!it.hasFocus && abierto) quietoHasta[0] = android.os.SystemClock.uptimeMillis() + 700
                    abierto = it.hasFocus
                }
                .onPreviewKeyEvent {
                    // Ya estás usando el menú: se abre.
                    if (abierto && !mostrar && it.nativeKeyEvent.action == android.view.KeyEvent.ACTION_DOWN &&
                        it.nativeKeyEvent.keyCode != android.view.KeyEvent.KEYCODE_DPAD_RIGHT) mostrar = true
                    false
                }
                .focusProperties {
                    // Al entrar al menú, a la sección donde estás. En pantallas que no están en el menú (la Guía
                    // que se abre desde un canal), a la que quede más cerca: pedir el foco a una sección que no
                    // existe cerraba la app.
                    enter = { if (items.any { it.tab == tab } || tab == Tab.SETTINGS) current else FocusRequester.Default }
                    exit = { dir -> if (dir == FocusDirection.Right) contenido else FocusRequester.Default }
                }
                .focusGroup()
                .padding(horizontal = 12.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Perfil arriba: el avatar y, abierto, el nombre con «Cambiar perfil».
            FocusBox(
                onClick = {
                    vm.avatarVuela = true
                    vm.go(Screen.Profiles)
                },
                modifier = Modifier.fillMaxWidth().height(60.dp),
                radius = 18.dp,
                bg = Color.Transparent,
                focusedBg = Fc.S3,
                ring = false,
            ) { foco ->
                Row(Modifier.fillMaxSize().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).clip(CircleShape).then(if (foco) Modifier.border(3.dp, Color.White, CircleShape) else Modifier)) {
                        AvatarImage(profile?.avatar, 40.dp, Modifier.avatarCompartido(profile?.id?.takeIf { vm.avatarVuela }))
                    }
                    if (apertura.value > 0.3f) {
                        Column(Modifier.padding(start = 14.dp).graphicsLayer { alpha = ((apertura.value - 0.3f) / 0.7f).coerceIn(0f, 1f) }) {
                            T(profile?.name ?: "", size = 17.sp, weight = FontWeight.Bold)
                            T("Cambiar perfil", size = 13.sp, color = Fc.Muted)
                        }
                    }
                }
            }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                Box {
                    // La caja blanca que recorre las secciones (solo con el menú abierto).
                    if (enfocado >= 0 && apertura.value > 0f) {
                        Box(
                            Modifier
                                .graphicsLayer { translationY = caja.value * (ITEM_H + ITEM_GAP).toPx(); alpha = apertura.value }
                                .fillMaxWidth()
                                .height(ITEM_H)
                                .background(Color(0xFFECE8FF), RoundedCornerShape(16.dp))
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(ITEM_GAP)) {
                        items.forEachIndexed { i, item ->
                            RailButton(
                                item.label, item.icon, item.fillIcon,
                                selected = item.tab == tab,
                                abierto = apertura.value,
                                fr = if (item.tab == tab) current else null,
                                onFocusChange = { f -> if (f) enfocado = i else if (enfocado == i) enfocado = -1 },
                            ) {
                                if (item.tab != tab) vm.openTab(item.screen)
                            }
                        }
                    }
                }
            }
            RailButton(
                "Ajustes", Icons.SETTINGS, null,
                selected = tab == Tab.SETTINGS,
                abierto = apertura.value,
                fr = if (tab == Tab.SETTINGS) current else null,
                cajaPropia = true,
            ) {
                if (tab != Tab.SETTINGS) vm.openTab(Screen.Settings)
            }
            Gap(h = 10.dp)
            // El logo abajo: los tres plays cerrado; con el nombre, abierto.
            Box(Modifier.fillMaxWidth().height(40.dp).padding(start = 11.dp), contentAlignment = Alignment.CenterStart) {
                if (apertura.value < 0.5f) LogoMarca(34.dp, Modifier.graphicsLayer { alpha = 1f - apertura.value * 2f })
                else LogoCompleto(34.dp, Modifier.graphicsLayer { alpha = (apertura.value - 0.5f) * 2f })
            }
        }
    }
}

/** La sección del menú donde estás: para mandarle el foco con ◀ desde la pantalla (Novedades, por ejemplo). */
val LocalMenu = androidx.compose.runtime.staticCompositionLocalOf<FocusRequester?> { null }

private val TECLAS_MENU = setOf(android.view.KeyEvent.KEYCODE_DPAD_LEFT, android.view.KeyEvent.KEYCODE_BACK, android.view.KeyEvent.KEYCODE_ESCAPE)

private val RAIL_CERRADO = 80.dp
private val RAIL_ABIERTO = 300.dp

@Composable
private fun RailButton(
    label: String,
    icon: String,
    fillIcon: String?,
    selected: Boolean,
    abierto: Float,
    fr: FocusRequester? = null,
    cajaPropia: Boolean = false,
    onFocusChange: ((Boolean) -> Unit)? = null,
    onClick: () -> Unit,
) {
    var foco by remember { mutableStateOf(false) }
    // Abierto, la caja blanca que recorre pinta el foco (Ajustes pinta la suya); cerrado, un fondo suave.
    val fondoFoco = when {
        abierto > 0.5f && !cajaPropia -> Color.Transparent
        abierto > 0.5f -> Color(0xFFECE8FF)
        else -> Fc.S3
    }
    FocusBox(
        onClick = onClick,
        focusRequester = fr,
        modifier = Modifier.fillMaxWidth().height(ITEM_H),
        bg = Color.Transparent,
        focusedBg = fondoFoco,
        ring = false,
        onFocusChange = { foco = it; onFocusChange?.invoke(it) },
        contentAlignment = Alignment.CenterStart,
    ) {
        val oscuro = foco && abierto > 0.5f
        val tint = when {
            oscuro -> Fc.Noche
            selected || foco -> Color.White
            else -> Fc.Dim
        }
        // La sección donde estás: una rayita blanca a la izquierda.
        if (selected && !oscuro) {
            Box(Modifier.padding(start = 0.dp).size(3.dp, 22.dp).background(Color.White, RoundedCornerShape(2.dp)))
        }
        Row(Modifier.fillMaxSize().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                Ico(icon, 24.dp, tint)
                if (fillIcon != null) Ico(fillIcon, 24.dp, tint, fill = true)
            }
            if (abierto > 0.3f) {
                T(
                    label,
                    size = 18.sp,
                    weight = if (selected || oscuro) FontWeight.Bold else FontWeight.SemiBold,
                    color = tint,
                    modifier = Modifier.padding(start = 18.dp).graphicsLayer { alpha = ((abierto - 0.3f) / 0.7f).coerceIn(0f, 1f) },
                )
            }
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
