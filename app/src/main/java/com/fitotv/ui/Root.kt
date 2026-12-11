package com.fitotv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import com.fitotv.ui.components.ToastHost
import com.fitotv.ui.components.UpdateDialog
import com.fitotv.ui.screens.AddListScreen
import com.fitotv.ui.screens.CatalogScreen
import com.fitotv.ui.screens.CreateProfileScreen
import com.fitotv.ui.screens.GroupsScreen
import com.fitotv.ui.screens.GuideScreen
import com.fitotv.ui.screens.HolaScreen
import com.fitotv.ui.screens.HomeScreen
import com.fitotv.ui.screens.ListsScreen
import com.fitotv.ui.screens.PlayerScreen
import com.fitotv.ui.screens.ProfilesScreen
import com.fitotv.ui.screens.RevealOverlay
import com.fitotv.ui.screens.SearchScreen
import com.fitotv.ui.screens.SettingsScreen
import com.fitotv.ui.screens.SplashScreen
import com.fitotv.ui.screens.TutorialScreen
import kotlinx.coroutines.delay

@OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)
@Composable
fun Root(vm: AppViewModel) {
    BackHandler(enabled = vm.stack.size > 1 && vm.screen !is Screen.Player) { vm.back() }
    // El vuelo del avatar dura 0.7 s; después el del menú vuelve a ser uno normal.
    androidx.compose.runtime.LaunchedEffect(vm.avatarVuela) {
        if (vm.avatarVuela) {
            delay(1_400)
            vm.avatarVuela = false
        }
    }

    Box(Modifier.fillMaxSize()) {
        // Cada pantalla guarda su desplazamiento: al regresar de un canal o una película queda igual.
        val saved = rememberSaveableStateHolder()
        val motion = com.fitotv.ui.components.LocalMotion.current
        // La nieve de temporada se quitó (Fito, 4 dic 2026): la pantalla queda más limpia y la tele no la dibuja.
        androidx.compose.animation.SharedTransitionLayout(Modifier.fillMaxSize()) {
        val compartido = this
        androidx.compose.animation.AnimatedContent(
            targetState = vm.screen,
            contentKey = { screenKey(it) },
            transitionSpec = {
                val ms = if (motion) 1 else 0
                when {
                    // De la carga a los perfiles: el logo ya subió a su lugar, no hay fundido.
                    initialState is Screen.Splash && targetState is Screen.Profiles ->
                        androidx.compose.animation.EnterTransition.None.togetherWith(androidx.compose.animation.ExitTransition.None)
                    // Elegir perfil: el avatar vuela a su lugar en el menú mientras entra Inicio.
                    initialState is Screen.Profiles && targetState !is Screen.Profiles && targetState !is Screen.CreateProfile ->
                        androidx.compose.animation.fadeIn(tween(420 * ms, delayMillis = 120 * ms)).togetherWith(androidx.compose.animation.fadeOut(tween(260 * ms)))
                    // Abrir un canal o una película: la imagen crece hasta llenar la pantalla.
                    targetState is Screen.Player && initialState !is Screen.Player ->
                        (androidx.compose.animation.fadeIn(tween(260 * ms)) + androidx.compose.animation.scaleIn(tween(360 * ms, easing = androidx.compose.animation.core.FastOutSlowInEasing), initialScale = 0.86f))
                            .togetherWith(androidx.compose.animation.fadeOut(tween(200 * ms)))
                    // Regresar: el video se encoge un poco mientras aparece la pantalla de antes.
                    initialState is Screen.Player && targetState !is Screen.Player ->
                        androidx.compose.animation.fadeIn(tween(260 * ms))
                            .togetherWith(androidx.compose.animation.fadeOut(tween(220 * ms)) + androidx.compose.animation.scaleOut(tween(300 * ms), targetScale = 0.92f))
                    // Entre secciones del menú: la nueva entra deslizándose (lo hace el menú) y la de antes se va
                    // de inmediato. Un fundido dibuja las dos pantallas completas a la vez y traba la tele.
                    esPrincipal(initialState) && esPrincipal(targetState) ->
                        androidx.compose.animation.EnterTransition.None.togetherWith(androidx.compose.animation.ExitTransition.None)
                    else -> androidx.compose.animation.fadeIn(tween(220 * ms)).togetherWith(androidx.compose.animation.fadeOut(tween(160 * ms)))
                }
            },
            label = "pantallas",
        ) { s ->
            // (el medidor de fluidez anota en qué pantalla pasa cada trabón)
            androidx.compose.runtime.SideEffect { if (s == vm.screen) com.fitotv.ui.Medidor.pantalla = nombreMedidor(s) }
            androidx.compose.runtime.CompositionLocalProvider(
                com.fitotv.ui.components.LocalTransicion provides compartido,
                com.fitotv.ui.components.LocalVisibilidad provides this,
            ) {
            saved.SaveableStateProvider(screenKey(s)) {
            // Cuenta solo de películas: Inicio, TV, Recientes y la guía no existen; se va a Películas.
            val soloPelis = (s == Screen.Home || s == Screen.Tv || s == Screen.Recents || s == Screen.Guide) && vm.soloPeliculas()
            if (soloPelis) androidx.compose.runtime.LaunchedEffect(s) { vm.replaceAll(vm.inicioSoloPeliculas()) }
            else when (s) {
                Screen.Splash -> com.fitotv.ui.screens.CargaScreen(vm)
                Screen.Login -> com.fitotv.ui.screens.LoginScreen(vm)
                Screen.NoAccess -> com.fitotv.ui.screens.NoAccessScreen(vm)
                Screen.NewPassword -> com.fitotv.ui.screens.NewPasswordScreen(vm)
                Screen.Tutorial -> TutorialScreen(vm)
                is Screen.CreateProfile -> CreateProfileScreen(vm, s)
                is Screen.AddList -> AddListScreen(vm, s)
                Screen.Profiles -> ProfilesScreen(vm)
                Screen.Hola -> HolaScreen(vm)
                Screen.Home -> HomeScreen(vm)
                Screen.Tv -> com.fitotv.ui.screens.TvScreen(vm)
                Screen.Recents -> com.fitotv.ui.screens.RecentsScreen(vm)
                Screen.Guide -> GuideScreen(vm)
                Screen.Lists -> if (vm.lanzamiento) com.fitotv.ui.screens.AccountListsScreen(vm) else ListsScreen(vm)
                Screen.Groups -> GroupsScreen(vm)
                is Screen.Catalog -> CatalogScreen(vm, s)
                Screen.Search -> SearchScreen(vm)
                is Screen.Series -> com.fitotv.ui.screens.DetailScreen(vm, s.showId)
                is Screen.Movie -> com.fitotv.ui.screens.DetailScreen(vm, s.movieId)
                Screen.Settings -> SettingsScreen(vm)
                Screen.Recorrido -> com.fitotv.ui.screens.RecorridoScreen(vm)
                Screen.Atajos -> com.fitotv.ui.screens.AtajosScreen(vm)
                Screen.Medidor -> com.fitotv.ui.screens.MedidorScreen(vm)
                is Screen.Player -> PlayerScreen(vm, s)
            }
            }
            }
        }
        }
        if (vm.revealing) RevealOverlay(onDone = { vm.revealing = false })
        ToastHost(vm.toast, onDone = { vm.toast = null })
        // Versión nueva: ventana emergente en las pantallas principales, nunca encima de un canal.
        val main = when (vm.screen) {
            Screen.Home, Screen.Tv, Screen.Recents, Screen.Guide, Screen.Lists, Screen.Groups, Screen.Search, Screen.Settings, is Screen.Catalog, is Screen.Series, is Screen.Movie -> true
            else -> false
        }
        if (vm.updatePrompt && vm.update != null && main && !vm.revealing) UpdateDialog(vm)
        // Un evento que pediste que te avisara ya empezó.
        vm.avisoEvento?.let { e ->
            com.fitotv.ui.components.ConfirmarDialogo(
                titulo = "Ya empezó ${e.titulo}",
                texto = "En ${e.canal.name}, de ${com.fitotv.ui.screens.hhmm(e.inicio)} a ${com.fitotv.ui.screens.hhmm(e.fin)}.",
                si = "Ver ahora",
                no = "Ahora no",
                onSi = { vm.avisoEvento = null; if (e.sinCanal) vm.toast = com.fitotv.ui.Toast("Ese canal no está en tu lista", e.canal.name) else vm.play(e.canal, listOf(e.canal)) },
                onNo = { vm.avisoEvento = null },
            )
        }
        // OK sostenido en «Sigue viendo»: ¿quitarlo? (de una serie, todos sus episodios a medias)
        vm.quitarSigue?.let { ch ->
            val titulo = if (ch.kind == com.fitotv.data.ContentKind.SERIES && !ch.isShow) com.fitotv.ui.screens.showNameOf(vm, ch) else ch.name
            com.fitotv.ui.components.ConfirmarDialogo(
                titulo = "¿Quitar «$titulo» de Sigue viendo?",
                texto = "Se quita en todas las teles de este perfil. Si lo vuelves a abrir, regresa.",
                si = "Quitar",
                no = "Cancelar",
                onSi = { vm.quitarSigue = null; vm.quitarDeSigue(ch) },
                onNo = { vm.quitarSigue = null },
            )
        }
    }
}

/** El nombre de la pantalla en el medidor de fluidez. */
fun nombreMedidor(s: Screen): String = when (s) {
    Screen.Home -> "Inicio"
    Screen.Tv -> "TV"
    Screen.Recents -> "Recientes"
    Screen.Guide -> "Guía"
    is Screen.Catalog -> if (s.kind == com.fitotv.data.ContentKind.SERIES) "Series" else "Películas"
    is Screen.Series -> "Ficha de serie"
    is Screen.Movie -> "Ficha de película"
    is Screen.Player -> "Reproductor"
    Screen.Settings -> "Ajustes"
    Screen.Search -> "Buscar"
    Screen.Medidor -> "Medidor"
    Screen.Atajos -> "Atajos"
    Screen.Recorrido -> "Recorrido"
    Screen.Profiles -> "Perfiles"
    Screen.Lists -> "Listas"
    Screen.Groups -> "Grupos"
    Screen.Splash -> "Carga"
    Screen.Hola -> "Hola"
    else -> "Otra"
}

/** Secciones con el menú a la izquierda (donde va la nieve de temporada). */
fun esPrincipal(s: Screen): Boolean = when (s) {
    Screen.Home, Screen.Tv, Screen.Recents, Screen.Guide, Screen.Search, Screen.Settings, is Screen.Catalog -> true
    else -> false
}

fun screenKey(s: Screen): String = when (s) {
    is Screen.Catalog -> "catalog-${s.kind}"
    is Screen.Series -> "series-${s.showId}"
    is Screen.Movie -> "movie-${s.movieId}"
    is Screen.Player -> "player"
    is Screen.CreateProfile -> "profile-${s.editId}"
    is Screen.AddList -> "addlist-${s.editId}"
    else -> s.toString()
}

/** Primer elemento de la pantalla y, si regresas, el elemento que habías elegido. */
class EntryFocus(val first: FocusRequester, val back: FocusRequester, val backKey: String?) {
    /** El FocusRequester que le toca a un elemento: el que elegiste antes, o el primero. */
    fun of(itemKey: String, isFirst: Boolean): FocusRequester? = when {
        backKey != null && itemKey == backKey -> back
        isFirst -> first
        else -> null
    }
}

/**
 * Al entrar a una pantalla: si vienes de regreso (de un canal, película o serie), el foco vuelve a
 * lo que elegiste; si no, va al primer elemento.
 */
@Composable
fun rememberEntryFocus(vm: AppViewModel, screenKey: String, key: Any? = Unit): EntryFocus {
    val ef = remember(screenKey) { EntryFocus(FocusRequester(), FocusRequester(), vm.returnTo.remove(screenKey)) }
    LaunchedEffect(screenKey, key) {
        delay(80)
        if (ef.backKey != null) {
            // Lo elegido puede tardar en aparecer (temporadas que se piden, búsquedas): se espera un poco.
            repeat(25) {
                if (runCatching { ef.back.requestFocus() }.isSuccess) return@LaunchedEffect
                delay(60)
            }
        }
        // Lo primero también puede tardar un poco en aparecer (la rejilla de TV se arma después de medirse).
        repeat(10) {
            if (runCatching { ef.first.requestFocus() }.isSuccess) return@LaunchedEffect
            delay(60)
        }
    }
    return ef
}

/** Pide el foco para el primer elemento de una pantalla en cuanto aparece. */
@Composable
fun rememberAutoFocus(key: Any? = Unit, delayMs: Long = 80): FocusRequester {
    val fr = remember { FocusRequester() }
    LaunchedEffect(key) {
        delay(delayMs)
        runCatching { fr.requestFocus() }
    }
    return fr
}
