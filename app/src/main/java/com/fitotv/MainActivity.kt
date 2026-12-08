package com.fitotv

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.fitotv.ui.AppViewModel
import com.fitotv.ui.Root
import com.fitotv.ui.components.LocalSounds
import com.fitotv.ui.theme.Fc

open class MainActivity : ComponentActivity() {
    private val appVm: AppViewModel by viewModels()

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.action == android.view.KeyEvent.ACTION_DOWN) { com.fitotv.ui.Medidor.ultimaTecla = android.os.SystemClock.uptimeMillis(); appVm.ultimaTecla = event.eventTime; appVm.ultimaTeclaCodigo = event.keyCode; appVm.ultimaTeclaPantalla = appVm.screen; appVm.teclaApretada() }
        return super.dispatchKeyEvent(event)
    }

    override fun onResume() {
        super.onResume()
        com.fitotv.ui.Medidor.empezar()
        appVm.onAppResumed()
    }

    /**
     * FitoTV pasa a segundo plano (botón Inicio, reposo, otra app): se guarda lo que estabas viendo y
     * se sueltan todas las conexiones de video. Al volver, todo sigue donde iba.
     */
    override fun onStop() {
        super.onStop()
        com.fitotv.ui.Medidor.parar()
        com.fitotv.player.SegundoPlano.irse()
        appVm.onAppStopped()
        runCatching { (application as FitoApp).acomodarLogo() }
    }

    override fun onStart() {
        super.onStart()
        com.fitotv.player.SegundoPlano.volver()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // Pruebas en el emulador: de dónde bajar las guías preparadas (solo en la versión de prueba).
        if (com.fitotv.BuildConfig.DEBUG) intent?.getStringExtra("guias")?.let { com.fitotv.data.EpgRepository.readyOverride = it }
        // Pruebas de la versión de lanzamiento: el servidor de FitoTV corriendo en la compu.
        if (com.fitotv.BuildConfig.DEBUG) intent?.getStringExtra("portal")?.let { (application as FitoApp).container.account.baseOverride = it }
        // Pruebas en el emulador: sin el recorrido de la app (taparía Inicio y se comería las teclas).
        if (com.fitotv.BuildConfig.DEBUG && intent?.getBooleanExtra("sinRecorrido", false) == true) {
            (application as FitoApp).container.store.update { it.copy(settings = it.settings.copy(recorridoVisto = true)) }
        }
        // Pruebas en el emulador: reproducir todos los canales de la primera lista y anotar cuáles se ven.
        if (com.fitotv.BuildConfig.DEBUG && intent?.getBooleanExtra("revisar", false) == true) {
            val c = (application as FitoApp).container
            lifecycleScope.launch {
                val list = c.store.data.value.playlists.firstOrNull() ?: return@launch
                com.fitotv.player.ChannelCheck.run(this@MainActivity, c.playlists.channels(list.id))
            }
        }
        setContent {
            val vm = appVm
            BoxWithConstraints(
                Modifier
                    .fillMaxSize()
                    .background(Fc.Noche)
            ) {
                // Todas las pantallas se diseñaron a 1280 de ancho: así se ven igual en
                // una tele de 720p, de 1080p o de 4K.
                val widthPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                val design = Density(density = widthPx / 1280f, fontScale = 1f)
                val settings by vm.data.collectAsState()
                CompositionLocalProvider(
                    LocalDensity provides design,
                    LocalSounds provides vm.sounds,
                    com.fitotv.ui.components.LocalMotion provides settings.settings.animations,
                    // Cambia junto con la biblioteca (cuando llega un catálogo nuevo, las portadas se vuelven a pintar).
                    com.fitotv.ui.screens.LocalEtiquetas provides androidx.compose.runtime.remember(vm.lib) { { ch: com.fitotv.data.Channel -> vm.etiquetaDe(ch) } },
                    // El póster sin letras y el logo del título que trajo el portal (de TMDB).
                    com.fitotv.ui.screens.LocalArteTmdb provides androidx.compose.runtime.remember { { ch: com.fitotv.data.Channel -> vm.extras[ch.id] } },
                    com.fitotv.ui.screens.LocalFondoTmdb provides androidx.compose.runtime.remember { { ch: com.fitotv.data.Channel -> vm.fondosTmdb[ch.id] } },
                ) {
                    Root(vm)
                }
            }
        }
    }
}

/** La misma pantalla principal, con el logo sin fondo en la fila de apps del Fire Stick. */
class MainActivityFire : MainActivity()
