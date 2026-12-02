package com.fitotv.ui.components

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier

/** Cambio de pantalla en curso: con estos dos, un elemento puede «volar» de una pantalla a otra. */
@OptIn(ExperimentalSharedTransitionApi::class)
val LocalTransicion = staticCompositionLocalOf<SharedTransitionScope?> { null }
val LocalVisibilidad = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

/**
 * El avatar del perfil es el mismo en «¿Quién va a ver?» y en el menú: al elegir un perfil, el
 * círculo vuela y se encoge hasta su lugar en el menú mientras entra Inicio.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.avatarCompartido(perfilId: String?): Modifier {
    val transicion = LocalTransicion.current ?: return this
    val visibilidad = LocalVisibilidad.current ?: return this
    if (perfilId == null || !LocalMotion.current) return this
    return with(transicion) {
        this@avatarCompartido.sharedElement(
            rememberSharedContentState("avatar-$perfilId"),
            visibilidad,
            boundsTransform = { _, _ -> tween(700, easing = CubicBezierEasing(0.6f, 0f, 0.2f, 1f)) },
        )
    }
}
