package com.fitotv

import android.app.Application
import android.content.Context
import com.fitotv.data.EpgRepository
import com.fitotv.data.PlaylistRepository
import com.fitotv.data.Store
import com.fitotv.sound.Sounds

class AppContainer(context: Context) {
    val store = Store(context.filesDir)
    val playlists = PlaylistRepository(store)
    val epg = EpgRepository(store)
    val sounds = Sounds(context).apply { enabled = store.data.value.settings.sound }
    /** Versión de lanzamiento: la sesión de esta tele con el servidor de FitoTV. */
    val account = com.fitotv.data.Account(context)
}

class FitoApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        // Si la app se llega a cerrar por un error, se anota cuándo y dónde (sale en el Medidor de fluidez).
        com.fitotv.ui.Medidor.prepararCierres(filesDir)
        com.fitotv.ui.Medidor.prepararPruebas(this)
        container = AppContainer(this)
        // Los logos en blanco de los canales que el proveedor manda sin logo (GitHub los arma).
        com.fitotv.data.LogosBlancos.revisar(filesDir)
    }

    /**
     * En el Fire Stick la app sale en la fila con el logo sin fondo; en las demás teles, con su fondo
     * morado. Son dos entradas de la misma app y solo una está prendida a la vez. Se acomoda al
     * salir de la app (nunca mientras arranca), y el cambio se ve la siguiente vez.
     */
    fun acomodarLogo() {
        val pm = packageManager
        val principal = android.content.ComponentName(this, MainActivity::class.java)
        val deFire = android.content.ComponentName(this, MainActivityFire::class.java)
        val esFire = pm.hasSystemFeature("amazon.hardware.fire_tv") ||
            (android.os.Build.MANUFACTURER.equals("Amazon", ignoreCase = true) && android.os.Build.MODEL.startsWith("AFT"))
        val on = android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        val off = android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        val porDefecto = android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        val sinCerrar = android.content.pm.PackageManager.DONT_KILL_APP
        if (esFire) {
            if (pm.getComponentEnabledSetting(deFire) != on) pm.setComponentEnabledSetting(deFire, on, sinCerrar)
            if (pm.getComponentEnabledSetting(principal) != off) pm.setComponentEnabledSetting(principal, off, sinCerrar)
        } else {
            if (pm.getComponentEnabledSetting(deFire) != porDefecto) pm.setComponentEnabledSetting(deFire, porDefecto, sinCerrar)
            if (pm.getComponentEnabledSetting(principal) != porDefecto) pm.setComponentEnabledSetting(principal, porDefecto, sinCerrar)
        }
    }
}
