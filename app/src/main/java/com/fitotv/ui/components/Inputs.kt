package com.fitotv.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitotv.ui.theme.Fc
import com.fitotv.ui.theme.Jakarta
import com.fitotv.ui.theme.T
import kotlinx.coroutines.delay

/**
 * Campo de texto pensado para el control remoto: primero se enfoca como cualquier
 * botón y, al presionar OK, se abre el teclado de la tele. "Listo" pasa al siguiente campo;
 * Atrás lo cierra; con el teclado cerrado, las flechas salen del campo.
 *
 * El botón se queda debajo mientras escribes: así el foco pasa directo del botón al campo y de
 * regreso. Antes el botón desaparecía un instante, el foco caía en lo primero de la pantalla
 * (la pestaña "Enlace") y el formulario de usuario y contraseña se cambiaba solo.
 */
@Composable
fun TvTextField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    width: Dp = 460.dp,
    password: Boolean = false,
    keyboard: KeyboardType = KeyboardType.Text,
    focusRequester: FocusRequester? = null,
    /** A dónde pasa al terminar de escribir («Listo» en el teclado). */
    alTerminar: FocusDirection = FocusDirection.Next,
) {
    var editing by remember { mutableStateOf(false) }
    var hadFocus by remember { mutableStateOf(false) }
    val editFr = remember { FocusRequester() }
    val boxFr = focusRequester ?: remember { FocusRequester() }
    val kb = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val shape = RoundedCornerShape(14.dp)

    fun finish(move: FocusDirection?) {
        if (!editing) return
        kb?.hide()
        runCatching { boxFr.requestFocus() }
        editing = false
        hadFocus = false
        if (move != null) scope.launch {
            delay(40)
            focusManager.moveFocus(move)
        }
    }

    Box(modifier.width(width).height(60.dp)) {
        FocusBox(
            onClick = { editing = true; hadFocus = false },
            modifier = Modifier.matchParentSize(),
            shape = shape,
            radius = 14.dp,
            bg = Fc.S1,
            focusedBg = Fc.S2,
            focusRequester = boxFr,
        ) { f ->
            Row(
                Modifier
                    .fillMaxSize()
                    .border(2.dp, if (f) Fc.Menta else Fc.Line2, shape)
                    .padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val shown = when {
                    value.isEmpty() -> placeholder
                    password -> "•".repeat(value.length.coerceAtMost(24))
                    else -> value
                }
                if (!editing) T(shown, size = 20.sp, color = if (value.isEmpty()) Fc.Dim else Fc.Text)
            }
        }
        if (editing) {
            BackHandler { finish(null) }
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = true,
                textStyle = TextStyle(color = Fc.Text, fontSize = 20.sp, fontFamily = Jakarta),
                cursorBrush = SolidColor(Fc.Menta),
                visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(keyboardType = keyboard, imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(
                    onNext = { finish(alTerminar) },
                    onDone = { finish(alTerminar) },
                ),
                modifier = Modifier
                    .matchParentSize()
                    // Con el teclado cerrado, las flechas del control salen del campo hacia el siguiente.
                    // Antes se quedaban atrapadas adentro y todo lo que escribías caía en el mismo campo.
                    .onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        val dir = when (e.key) {
                            Key.DirectionDown -> FocusDirection.Down
                            Key.DirectionUp -> FocusDirection.Up
                            Key.DirectionLeft -> FocusDirection.Left
                            Key.DirectionRight -> FocusDirection.Right
                            else -> return@onPreviewKeyEvent false
                        }
                        finish(dir)
                        true
                    }
                    .focusRequester(editFr)
                    .onFocusChanged {
                        // Si el foco se va a otro lado sin pasar por aquí, solo se cierra el campo.
                        if (it.isFocused) hadFocus = true
                        else if (hadFocus) {
                            editing = false
                            hadFocus = false
                        }
                    }
                    .clip(shape)
                    .background(Fc.S1)
                    .border(2.dp, Fc.Menta, shape)
                    .padding(horizontal = 18.dp, vertical = 17.dp),
            )
            LaunchedEffect(Unit) {
                delay(30)
                runCatching { editFr.requestFocus() }
                kb?.show()
            }
        }
    }
}

/**
 * Campo de contraseña con su ojito: ▶ desde el campo llega a él y OK enseña u oculta lo escrito. Al terminar de
 * escribir el foco baja al botón (Entrar o Guardar), no al ojito.
 */
@Composable
fun CampoClave(value: String, onChange: (String) -> Unit, placeholder: String, width: Dp = 520.dp, focusRequester: FocusRequester? = null) {
    var ver by remember { mutableStateOf(false) }
    var enOjo by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(14.dp)
    Row(verticalAlignment = Alignment.CenterVertically) {
        TvTextField(
            value, onChange, placeholder,
            width = width - 72.dp, password = !ver, keyboard = KeyboardType.Password,
            focusRequester = focusRequester, alTerminar = FocusDirection.Down,
        )
        FocusBox(
            onClick = { ver = !ver },
            modifier = Modifier
                .padding(start = 12.dp)
                .size(60.dp)
                .semantics { contentDescription = if (ver) "Ocultar contraseña" else "Mostrar contraseña" },
            shape = shape,
            radius = 14.dp,
            bg = Fc.S1,
            focusedBg = Fc.S2,
            onFocusChange = { enOjo = it },
            contentAlignment = Alignment.Center,
        ) { f ->
            Box(Modifier.fillMaxSize().border(2.dp, if (f) Fc.Menta else Fc.Line2, shape), contentAlignment = Alignment.Center) {
                Ico(if (ver) Icons.EYE_OFF else Icons.EYE, 28.dp, Fc.Muted2, stroke = 1.8f)
            }
        }
        if (enOjo) T(if (ver) "Ocultar" else "Mostrar", size = 18.sp, modifier = Modifier.padding(start = 20.dp))
    }
}

/** Interruptor de encendido/apagado como el del diseño. */
@Composable
fun Switch(on: Boolean) {
    Box(
        Modifier
            .width(56.dp)
            .height(32.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (on) Fc.Menta else Fc.Track)
    ) {
        Box(
            Modifier
                .offset(x = if (on) 27.dp else 3.dp, y = 3.dp)
                .size(26.dp)
                .clip(CircleShape)
                .background(if (on) Fc.Noche else Fc.Muted2)
        )
    }
}

/**
 * Cargando: los tres plays del logo se encienden uno tras otro, como una ola de luz («Relevo»).
 * [color] ya no se usa (van los colores del logo); se deja para no cambiar a quien lo llama.
 */
@Composable
@Suppress("UNUSED_PARAMETER")
fun Spinner(size: Dp = 18.dp, color: Color = Fc.Menta) {
    // La órbita de luz de SAGA+: una lucecita aqua que da la vuelta (1.3 s) con su estela lila sobre un aro tenue.
    val t = rememberInfiniteTransition(label = "orbita")
    val giro by t.animateFloat(0f, 360f, infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Restart), label = "giro")
    androidx.compose.foundation.Canvas(Modifier.size(size)) {
        val lado = this.size.width
        val c = androidx.compose.ui.geometry.Offset(lado / 2f, this.size.height / 2f)
        val r = lado * 0.36f
        val punto = (lado * 0.07f).coerceAtLeast(1.6f)
        drawCircle(Color(0x21B9C8FF), r, c, style = androidx.compose.ui.graphics.drawscope.Stroke(width = (lado * 0.014f).coerceAtLeast(1f)))
        val n = 24
        for (i in n - 1 downTo 0) {
            val q = i / (n - 1f)
            val ang = Math.toRadians((giro - 90f - i * 5.5f).toDouble())
            val col = androidx.compose.ui.graphics.lerp(Color(0xFF6FE3D0), Color(0xFF8E9CFF), (q * 1.4f).coerceAtMost(1f))
            val alfa = Math.pow((1f - i / n.toFloat()).toDouble(), 1.3).toFloat()
            val centro = androidx.compose.ui.geometry.Offset(c.x + r * kotlin.math.cos(ang).toFloat(), c.y + r * kotlin.math.sin(ang).toFloat())
            drawCircle(col, punto * (1f - i / n.toFloat() * 0.7f), centro, alpha = alfa)
        }
    }
}

/** Entrada y salida suaves (0 → 1). */
private fun suave(x: Float): Float = x * x * (3f - 2f * x)

/** Botones tipo pestaña (Enlace / Usuario y contraseña…). Se cambian con OK, no con solo pasar encima. */
@Composable
fun TabChips(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            FocusBox(
                onClick = { onSelect(i) },
                modifier = Modifier.height(44.dp),
                shape = RoundedCornerShape(22.dp),
                radius = 22.dp,
                bg = if (on) Fc.Azul else Fc.S2,
                focusedBg = if (on) Fc.Azul else Fc.S3,
            ) {
                Box(Modifier.height(44.dp).padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
                    T(label, size = 16.sp, weight = FontWeight.SemiBold, color = if (on) Color.White else Fc.Muted2)
                }
            }
        }
    }
}
