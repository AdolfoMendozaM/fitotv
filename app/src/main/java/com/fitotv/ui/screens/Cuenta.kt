package com.fitotv.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitotv.R
import com.fitotv.data.CuentaAcceso
import com.fitotv.pairing.PairingServer
import com.fitotv.sound.Sfx
import com.fitotv.ui.AppViewModel
import com.fitotv.ui.components.FocusBox
import com.fitotv.ui.components.Gap
import com.fitotv.ui.components.Ico
import com.fitotv.ui.components.Icons
import com.fitotv.ui.components.LogoFull
import com.fitotv.ui.components.Pill
import com.fitotv.ui.components.PrimaryButton
import com.fitotv.ui.components.SecondaryButton
import com.fitotv.ui.components.Spinner
import com.fitotv.ui.components.TvTextField
import com.fitotv.ui.rememberAutoFocus
import com.fitotv.ui.theme.Fc
import com.fitotv.ui.theme.T
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** "Tienes acceso hasta el 31 de diciembre de 2026", "Prueba de 1 hora", etc. */
fun accesoTexto(a: CuentaAcceso?): String? {
    if (a == null) return null
    if (!a.ok) return when (a.motivo) {
        "pausado" -> "Tu acceso está en pausa"
        "baja" -> "Tu cuenta está dada de baja"
        "prueba_terminada" -> "Tu prueba terminó"
        else -> "Tu acceso terminó"
    }
    if (a.ilimitado) return "Acceso ilimitado"
    val hasta = a.hasta ?: return if (a.prueba) "Prueba de 1 hora" else null
    if (a.prueba) {
        val min = ((hasta - System.currentTimeMillis()) / 60_000L).coerceAtLeast(1)
        return "Prueba: quedan $min min"
    }
    return "Acceso hasta el ${fechaLarga(hasta)}"
}

private fun fechaLarga(ms: Long): String = SimpleDateFormat("d 'de' MMMM 'de' yyyy", Locale("es", "MX")).format(Date(ms))

// ---------------------------------------------------------------------------
// Iniciar sesión
// ---------------------------------------------------------------------------

@Composable
fun LoginScreen(vm: AppViewModel) {
    val scope = rememberCoroutineScope()
    var usuario by remember { mutableStateOf("") }
    var clave by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var codigo by remember { mutableStateOf<com.fitotv.data.CodigoTele?>(null) }
    var codigoError by remember { mutableStateOf(false) }
    val firstFr = rememberAutoFocus()

    // Entrar con el celular: un código que se renueva antes de vencer; la tele pregunta cada 3 segundos.
    LaunchedEffect(Unit) {
        while (true) {
            val c = runCatching { vm.account.pedirCodigo() }.getOrNull()
            codigo = c
            codigoError = c == null
            if (c == null) {
                delay(10_000)
                continue
            }
            val until = System.currentTimeMillis() + 9 * 60_000L
            while (System.currentTimeMillis() < until) {
                delay(3_000)
                val cuenta = try {
                    vm.account.revisarCodigo(c.codigo)
                } catch (e: com.fitotv.data.AccountException) {
                    break
                } catch (e: Exception) {
                    null
                }
                if (cuenta != null) {
                    vm.sounds.play(Sfx.SUCCESS)
                    vm.loggedIn(cuenta)
                    return@LaunchedEffect
                }
            }
        }
    }

    fun entrar() {
        if (busy) return
        if (usuario.isBlank() || clave.isEmpty()) {
            error = "Escribe tu usuario y tu contraseña."
            return
        }
        busy = true
        error = null
        scope.launch {
            try {
                val c = vm.account.entrar(usuario, clave)
                vm.sounds.play(Sfx.SUCCESS)
                vm.loggedIn(c)
            } catch (e: Exception) {
                error = e.message ?: "No se pudo entrar."
                busy = false
            }
        }
    }

    val qr = remember(codigo?.url) { codigo?.url?.let { PairingServer.qr(it, 400).asImageBitmap() } }

    Box(
        Modifier
            .fillMaxSize()
            .background(Fc.Noche)
    ) {
        // De fondo, el muro de avatares de FitoTV (el mismo del Roku), ya con su velo: casi liso a la izquierda,
        // donde va el formulario, y apenas más visible a la derecha.
        Image(
            painterResource(R.drawable.entrar_muro),
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop,
        )
        LogoFull(40.dp, Modifier.offset(80.dp, 44.dp))
        Column(Modifier.padding(start = 80.dp, top = 128.dp).width(560.dp)) {
            T("Inicia sesión", size = 54.sp, display = true, letterSpacing = (-1).sp)
            Gap(h = 12.dp)
            T("Con el usuario y la contraseña que te dio Fito.", size = 20.sp, color = Fc.Muted)
            Gap(h = 28.dp)
            T("Usuario", size = 16.sp, weight = FontWeight.SemiBold, color = Fc.Muted2)
            Gap(h = 8.dp)
            TvTextField(usuario, { usuario = it.trim().lowercase().take(40) }, "Tu usuario", width = 520.dp, focusRequester = firstFr)
            Gap(h = 18.dp)
            T("Contraseña", size = 16.sp, weight = FontWeight.SemiBold, color = Fc.Muted2)
            Gap(h = 8.dp)
            TvTextField(clave, { clave = it.take(60) }, "Tu contraseña", width = 520.dp, password = true, keyboard = KeyboardType.Password)
            Gap(h = 24.dp)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                PrimaryButton(if (busy) "Entrando…" else "Entrar", onClick = { entrar() }, icon = Icons.CHECK)
                if (busy) Spinner(24.dp)
            }
            error?.let {
                Gap(h = 16.dp)
                T(it, size = 17.sp, color = Fc.Ambar, maxLines = 3, lineHeight = 24.sp)
            }
        }
        // Separador "o"
        Box(
            Modifier
                .offset(740.dp, 150.dp)
                .width(1.dp)
                .height(450.dp)
                .background(Fc.Line2)
        )
        Box(
            Modifier
                .offset(724.dp, 356.dp)
                .size(34.dp)
                .clip(CircleShape)
                .background(Fc.Noche),
            contentAlignment = Alignment.Center,
        ) { T("o", size = 15.sp, color = Fc.Muted) }
        Column(
            Modifier
                .offset(800.dp, 128.dp)
                .width(400.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Ico(Icons.PHONE, 24.dp, Fc.Menta)
                T("Entra con tu celular", size = 22.sp, display = true)
            }
            Gap(h = 18.dp)
            Box(
                Modifier
                    .size(250.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color.White)
                    .padding(12.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (qr != null) Image(qr, contentDescription = "Código QR para entrar con el celular", modifier = Modifier.size(226.dp))
                else if (codigoError) T("Sin conexión", size = 16.sp, color = Fc.Noche)
                else Spinner(32.dp, Fc.Azul)
            }
            Gap(h = 16.dp)
            T(
                if (codigoError) "No hay conexión con FitoTV. Revisa el internet de la tele."
                else "Escanéalo, pon tu usuario y contraseña en el celular y la tele se abre sola.",
                size = 16.sp, color = if (codigoError) Fc.Ambar else Fc.Muted2, maxLines = 3, align = TextAlign.Center, lineHeight = 23.sp,
                modifier = Modifier.width(340.dp),
            )
            codigo?.let {
                Gap(h = 12.dp)
                T(it.codigo, size = 32.sp, display = true, letterSpacing = 5.sp)
            }
        }
        T(
            "¿No tienes cuenta? Pídesela a Fito.",
            size = 16.sp,
            color = Fc.Muted,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 80.dp, bottom = 36.dp),
        )
    }
}

// ---------------------------------------------------------------------------
// Acceso vencido, en pausa o de baja
// ---------------------------------------------------------------------------

@Composable
fun NoAccessScreen(vm: AppViewModel) {
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var still by remember { mutableStateOf(false) }
    val a = vm.cuenta?.acceso
    val (title, text) = when (a?.motivo) {
        "pausado" -> "Tu acceso está en pausa" to "Fito pausó tu cuenta por ahora. Cuando la reactive, la tele se abre sola."
        "baja" -> "Tu cuenta se dio de baja" to "Si crees que es un error, habla con Fito."
        "prueba_terminada" -> "Terminó tu hora de prueba" to "Si te gustó, pídele a Fito tu acceso. En cuanto te lo dé, la tele se abre sola."
        else -> "Tu acceso terminó" to ((a?.hasta?.let { "Venció el ${fechaLarga(it)}. " } ?: "") + "Pídele a Fito que te lo renueve. En cuanto lo haga, la tele se abre sola.")
    }
    val firstFr = rememberAutoFocus()

    fun revisar(manual: Boolean) {
        if (checking) return
        checking = true
        scope.launch {
            try {
                val c = vm.account.cuenta()
                if (c.acceso.ok) {
                    vm.sounds.play(Sfx.SUCCESS)
                    vm.loggedIn(c)
                } else if (manual) still = true
            } catch (e: com.fitotv.data.AccountException) {
                if (e.code == 401) vm.logout()
            } catch (e: Exception) {
                // sin internet
            } finally {
                checking = false
            }
        }
    }

    // Se revisa sola cada minuto: en cuanto Fito lo renueva, se abre.
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            revisar(false)
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Fc.Noche)
    ) {
        LogoFull(40.dp, Modifier.offset(80.dp, 44.dp))
        Column(
            Modifier
                .fillMaxWidth()
                .padding(top = 170.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.size(84.dp).clip(CircleShape).background(Fc.S1), contentAlignment = Alignment.Center) {
                Ico(Icons.CLOCK, 40.dp, Fc.Ambar)
            }
            Gap(h = 24.dp)
            T(title, size = 50.sp, display = true, letterSpacing = (-1).sp)
            Gap(h = 16.dp)
            T(text, size = 20.sp, color = Fc.Muted, maxLines = 3, align = TextAlign.Center, lineHeight = 30.sp, modifier = Modifier.width(660.dp))
            Gap(h = 32.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                PrimaryButton(if (checking) "Revisando…" else "Revisar otra vez", onClick = { revisar(true) }, icon = Icons.REFRESH, focusRequester = firstFr)
                SecondaryButton("Cerrar sesión", onClick = { vm.logout() })
            }
            if (still) {
                Gap(h = 16.dp)
                T("Todavía no. Avísale a Fito.", size = 17.sp, color = Fc.Ambar)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Contraseña propia
// ---------------------------------------------------------------------------

@Composable
fun NewPasswordScreen(vm: AppViewModel) {
    val scope = rememberCoroutineScope()
    var clave by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val firstFr = rememberAutoFocus()

    fun seguir() = vm.replaceAll(vm.afterAccount())

    Box(
        Modifier
            .fillMaxSize()
            .background(Fc.Noche)
    ) {
        LogoFull(40.dp, Modifier.offset(80.dp, 44.dp))
        Column(Modifier.padding(start = 80.dp, top = 150.dp).width(700.dp)) {
            T("Pon una contraseña tuya", size = 50.sp, display = true, letterSpacing = (-1).sp)
            Gap(h = 12.dp)
            T("La que te dio Fito es temporal. Escribe una que recuerdes, de al menos 6 letras o números.", size = 20.sp, color = Fc.Muted, maxLines = 2, lineHeight = 28.sp)
            Gap(h = 30.dp)
            TvTextField(clave, { clave = it.take(60) }, "Tu contraseña nueva", width = 520.dp, password = true, keyboard = KeyboardType.Password, focusRequester = firstFr)
            Gap(h = 24.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                PrimaryButton(if (busy) "Guardando…" else "Guardar", icon = Icons.CHECK, onClick = {
                    if (busy) return@PrimaryButton
                    if (clave.length < 6) {
                        error = "Necesita al menos 6 letras o números."
                        return@PrimaryButton
                    }
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            vm.account.cambiarClave(clave)
                            vm.sounds.play(Sfx.SUCCESS)
                            vm.toast = com.fitotv.ui.Toast("Listo", "Ya puedes entrar con tu contraseña nueva en otras teles.")
                            seguir()
                        } catch (e: Exception) {
                            error = e.message
                            busy = false
                        }
                    }
                })
                SecondaryButton("Ahora no", onClick = {
                    vm.passwordLater = true
                    seguir()
                })
            }
            error?.let {
                Gap(h = 16.dp)
                T(it, size = 17.sp, color = Fc.Ambar, maxLines = 2)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Tus listas (no se pueden agregar, editar ni quitar) y tu cuenta
// ---------------------------------------------------------------------------

@Composable
fun AccountListsScreen(vm: AppViewModel) {
    val d by vm.data.collectAsState()
    val lists = vm.listsOf(d)
    val active = vm.activeList(d)
    val c = vm.cuenta
    val firstFr = rememberAutoFocus()
    LaunchedEffect(Unit) { vm.syncAccount() }
    Box(
        Modifier
            .fillMaxSize()
            .background(Fc.Noche)
            .padding(start = 72.dp, top = 56.dp, end = 48.dp)
    ) {
        Column(Modifier.width(640.dp).fillMaxHeight()) {
            T("Tus listas", size = 46.sp, display = true, letterSpacing = (-1).sp)
            Gap(h = 8.dp)
            T("Elige cuál quieres ver. Fito las mantiene al día y se actualizan solas.", size = 20.sp, color = Fc.Muted, maxLines = 2)
            Gap(h = 28.dp)
            if (lists.isEmpty()) {
                T("Todavía no tienes listas. Fito te las agrega desde su portal.", size = 19.sp, color = Fc.Muted2, maxLines = 2)
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(vertical = 8.dp, horizontal = 8.dp)) {
                itemsIndexed(lists, key = { _, l -> l.id }) { i, l ->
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
                                T(
                                    if (l.channelCount > 0) "${l.channelCount} canales" + (if (l.updatedAt > 0) ", actualizada " + SimpleDateFormat("d MMM, HH:mm", Locale("es", "MX")).format(Date(l.updatedAt)) else "")
                                    else "Se baja al elegirla",
                                    size = 15.sp, color = Fc.Muted,
                                )
                            }
                            if (l.id == active?.id) Pill("Viendo")
                        }
                    }
                }
            }
        }
        // Tu cuenta
        Column(
            Modifier
                .align(Alignment.TopEnd)
                .padding(top = 150.dp, end = 32.dp)
                .width(440.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(Fc.S1)
                .padding(28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            T("Tu cuenta", size = 15.sp, weight = FontWeight.SemiBold, color = Fc.Muted2)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(48.dp).clip(CircleShape).background(Color(0xFFFFC53D)), contentAlignment = Alignment.Center) {
                    T((c?.usuario?.nombre ?: "?").take(1).uppercase(), size = 20.sp, color = Fc.Noche, display = true)
                }
                Column {
                    T(c?.usuario?.nombre ?: "", size = 20.sp, weight = FontWeight.Bold)
                    T("Usuario: ${c?.usuario?.usuario ?: ""}", size = 15.sp, color = Fc.Muted)
                }
            }
            accesoTexto(c?.acceso)?.let { T("$it.", size = 16.sp, color = Fc.Text, maxLines = 2) }
            Gap(h = 2.dp)
            SecondaryButton("Cerrar sesión en esta tele", onClick = { vm.logout() })
        }
        T(
            "Aquí no se pueden agregar, editar ni quitar listas · Atrás para cerrar",
            size = 15.sp,
            color = Fc.Muted,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(bottom = 32.dp),
        )
    }
}
