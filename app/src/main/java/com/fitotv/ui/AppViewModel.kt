package com.fitotv.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.fitotv.FitoApp
import com.fitotv.data.AppData
import com.fitotv.data.Channel
import com.fitotv.data.ContentKind
import com.fitotv.data.ListKind
import com.fitotv.data.Playlist
import com.fitotv.data.Profile
import com.fitotv.data.ProfileData
import com.fitotv.data.Programme
import com.fitotv.data.RecentItem
import com.fitotv.data.RefreshResult
import com.fitotv.data.newId
import com.fitotv.update.UpdateInfo
import com.fitotv.update.Updater
import com.fitotv.pairing.PairedList
import com.fitotv.sound.Sfx
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface Screen {
    data object Splash : Screen
    /** Versión de lanzamiento: entrar con usuario y contraseña (o con el celular). */
    data object Login : Screen
    /** Versión de lanzamiento: el acceso venció, está en pausa o se dio de baja. */
    data object NoAccess : Screen
    /** Versión de lanzamiento: cambiar la contraseña que dio Fito por una propia. */
    data object NewPassword : Screen
    data object Tutorial : Screen
    data class CreateProfile(val firstTime: Boolean, val editId: String? = null) : Screen
    data class AddList(val firstTime: Boolean, val editId: String? = null) : Screen
    data object Profiles : Screen
    data object Hola : Screen
    data object Home : Screen
    /** Canales en vivo con "Ahora" y "Después" (lo que antes era Inicio). */
    data object Tv : Screen
    /** Canales que viste, de hoy, de ayer y de antes. */
    data object Recents : Screen
    data object Guide : Screen
    data object Lists : Screen
    data object Groups : Screen
    data class Catalog(val kind: ContentKind) : Screen
    data object Search : Screen
    data class Series(val showId: String) : Screen
    /** La pantalla de una película (con la película misma de fondo). */
    data class Movie(val movieId: String) : Screen
    data object Settings : Screen
    /** El recorrido de la app (sale una vez al entrar a Inicio por primera vez; se vuelve a ver en Ajustes). */
    data object Recorrido : Screen
    /** Ajustes → Atajos del control. */
    data object Atajos : Screen
    /** Ajustes → Acerca de FitoTV → Medidor de fluidez (para mandarle foto a Fito). */
    data object Medidor : Screen
    data class Player(val channelId: String, val zap: List<String>, val resumeMs: Long = 0) : Screen
}

data class Toast(val title: String, val text: String, val warn: Boolean = false, val id: Long = System.nanoTime())

data class Group(val name: String, val count: Int)

class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val container = (app as FitoApp).container
    val store = container.store
    private val repo = container.playlists
    private val epgRepo = container.epg
    val sounds = container.sounds

    val data: StateFlow<AppData> = store.data

    // ----- Navegación -----

    val stack = mutableStateListOf<Screen>(Screen.Splash)
    val screen: Screen get() = stack.last()

    fun go(s: Screen) {
        stack.add(s)
    }

    fun replaceAll(s: Screen) {
        stack.clear()
        stack.add(s)
    }

    /** Abre una sección del menú lateral: siempre queda Inicio debajo para regresar (en una cuenta solo de películas, Películas). */
    fun openTab(s: Screen) {
        reacomodarEventos()
        stack.clear()
        val base = if (soloPeliculas()) inicioSoloPeliculas() else Screen.Home
        stack.add(base)
        if (s != base && s != Screen.Home) stack.add(s)
    }

    /**
     * Cuenta sin listas ni Fuente pero con películas o series del portal: solo Películas y Series (y Buscar), sin
     * Inicio, TV ni Recientes, que son de canales (Fito, 11 dic 2026). Sin nada de nada, sigue el aviso de siempre.
     */
    fun soloPeliculas(d: AppData = data.value): Boolean =
        lanzamiento && profile(d) != null && activeList(d) == null && (lib.movies.items.isNotEmpty() || lib.shows.items.isNotEmpty())

    /**
     * Lo mismo pero de toda la cuenta, aunque todavía no se elija perfil (tutorial, «¿Quién va a ver?», crear perfil):
     * la cuenta no trae listas ni Fuente, solo lo del portal.
     */
    fun cuentaSoloPeliculas(d: AppData = data.value): Boolean =
        lanzamiento && cuenta?.catalogo != null && d.playlists.isEmpty()

    /** Donde empieza una cuenta solo de películas: Películas (o Series, si solo trae series). */
    fun inicioSoloPeliculas(): Screen =
        Screen.Catalog(if (lib.movies.items.isNotEmpty()) ContentKind.MOVIE else ContentKind.SERIES)

    /** Sección del menú lateral que se vio al último (para que el fondo azul se deslice desde ahí). */
    var railTab: com.fitotv.ui.components.Tab? = null

    /** Pantalla de carga: se muestra encima mientras se abre la siguiente. */
    var revealing by mutableStateOf(false)

    /** Cuándo se apretó la última tecla del control (la nieve se queda quieta mientras te mueves). */
    // La última tecla del control (uptime) y cuál fue: para saber si el menú se abrió porque lo pediste.
    // No es estado de Compose: cambiar de tecla no redibuja nada.
    @Volatile var ultimaTecla = 0L
    @Volatile var ultimaTeclaCodigo = 0

    /**
     * Te estás moviendo con el control (hasta 1.2 s después de la última tecla). Mientras, la nieve se queda
     * quieta: así la tele usa todo para mover la pantalla y no se traba al subir y bajar.
     */
    var navegando by mutableStateOf(false)
        private set
    private var navegandoTrabajo: kotlinx.coroutines.Job? = null

    fun teclaApretada() {
        if (!navegando) navegando = true
        navegandoTrabajo?.cancel()
        navegandoTrabajo = viewModelScope.launch {
            kotlinx.coroutines.delay(1_200)
            navegando = false
        }
    }
    /** En qué pantalla se apretó la última tecla (Atrás para regresar no es Atrás para abrir el menú). */
    @Volatile var ultimaTeclaPantalla: Any? = null

    /** La pantalla de carga acaba de subir el logo: los perfiles aparecen con su entrada. */
    var logoArriba by mutableStateOf(false)

    fun beginReveal(next: Screen) {
        replaceAll(next)
        revealing = true
    }

    fun back(): Boolean {
        if (stack.size <= 1) return false
        stack.removeAt(stack.lastIndex)
        sounds.play(Sfx.BACK)
        return true
    }

    // ----- Sesión -----

    var profileId by mutableStateOf<String?>(null)
        private set
    /** Todo lo de la lista activa ya ordenado e indexado (se arma fuera del hilo de la pantalla). */
    var lib by mutableStateOf(Library.EMPTY)
        private set
    val channels: List<Channel> get() = lib.all
    val byId: Map<String, Channel> get() = lib.byId
    val groups: List<Group> get() = lib.groups

    /** Episodios que no vienen en la lista guardada (series de Xtream, se piden al abrirlas). */
    private val extra = java.util.concurrent.ConcurrentHashMap<String, Channel>()

    // ----- Películas y Series del portal (versión de lanzamiento) -----

    private val catalogoGuardado = com.fitotv.data.CatalogoGuardado(getApplication<Application>().filesDir)
    /** La copia guardada abre al instante; se vuelve a bajar cuando el portal dice que cambió. */
    @Volatile
    private var catalogo: com.fitotv.data.Catalogo? = if (com.fitotv.BuildConfig.LANZAMIENTO) catalogoGuardado.load() else null
    private val catalogoMutex = kotlinx.coroutines.sync.Mutex()
    private val seriesCatalogo = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, com.fitotv.data.XtreamApi.SeriesInfo>>()

    private fun catalogoCanales(kids: Boolean): List<Channel> =
        catalogo?.let { com.fitotv.data.CatalogoFito.canales(it, kids) } ?: emptyList()

    /** Baja el catálogo si cambió su versión y vuelve a armar la biblioteca (sin tocar la lista de canales). */
    private suspend fun actualizarCatalogo(version: Long) = catalogoMutex.withLock {
        if (catalogo?.version == version) return@withLock
        val texto = try {
            account.catalogo()
        } catch (e: Exception) {
            return@withLock
        }
        val nuevo = try {
            com.fitotv.data.CatalogoFito.json.decodeFromString(com.fitotv.data.Catalogo.serializer(), texto)
        } catch (e: Exception) {
            return@withLock
        }
        withContext(Dispatchers.IO) { catalogoGuardado.save(texto) }
        catalogo = nuevo
        seriesCatalogo.clear()
        vodDetails.keys.filter { it.startsWith("fp") || it.startsWith("fs") }.forEach { vodDetails.remove(it); detailsAsked.remove(it) }
        val list = activeList()
        applyChannels(if (list != null) repo.channels(list.id) else emptyList())
    }

    /** Temporadas y episodios de una serie del portal (se piden al abrirla y se recuerdan un rato). */
    private suspend fun catalogoSerie(show: Channel): com.fitotv.data.XtreamApi.SeriesInfo = withContext(Dispatchers.IO) {
        val id = com.fitotv.data.CatalogoFito.serieId(show)
        seriesCatalogo[id]?.let { (at, info) -> if (System.currentTimeMillis() - at < 30 * 60_000L) return@withContext info }
        val texto = try {
            account.catalogoSerie(id)
        } catch (e: com.fitotv.data.AccountException) {
            throw IOException(e.message ?: "Esta serie ya no está")
        } catch (e: IOException) {
            throw IOException("No pudimos conectarnos con SAGA+. Revisa el internet de la tele")
        }
        val info = com.fitotv.data.CatalogoFito.serieInfo(catalogo, com.fitotv.data.CatalogoFito.json.decodeFromString(com.fitotv.data.CatSerieInfo.serializer(), texto), show)
        seriesCatalogo[id] = System.currentTimeMillis() to info
        info
    }

    fun channel(id: String): Channel? = lib.byId[id] ?: extra[id]

    /**
     * Lo que elegiste en cada pantalla ("home", "catalog-MOVIE", "series-…"), para que al regresar
     * de un canal, una película o una serie el foco vuelva a ese mismo lugar y no al principio.
     */
    val returnTo = HashMap<String, String>()

    /** En qué título te quedaste de cada fila estilo Netflix (FilaNetflix), para volver ahí. */
    val posFila = HashMap<String, Int>()

    fun markReturn(screenKey: String, itemKey: String) {
        returnTo[screenKey] = itemKey
    }
    var epg by mutableStateOf<Map<String, List<Programme>>>(emptyMap())
        private set
    var selectedGroup by mutableStateOf<String?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var toast by mutableStateOf<Toast?>(null)

    // ----- Actualizaciones de la app -----

    private val updater = Updater(app)
    private var lastUpdateCheck = 0L
    private var updateFile: java.io.File? = null

    /** Versión nueva publicada en GitHub (null si ya tienes la más reciente). */
    var update by mutableStateOf<UpdateInfo?>(null)
        private set
    /** Avance de la descarga, 0 a 1; null si no se está bajando. */
    var updateProgress by mutableStateOf<Float?>(null)
        private set
    /** Mensaje para Ajustes cuando algo pide un paso tuyo. */
    var updateMsg by mutableStateOf<String?>(null)
        private set
    /** Ventana emergente "Hay una versión nueva" (se muestra fuera del reproductor). Es obligatoria. */
    var updatePrompt by mutableStateOf(false)
        private set
    /** La descarga o la instalación falló: la ventana deja reintentar o seguir por ahora. */
    var updateFailed by mutableStateOf(false)
        private set

    /** Solo después de un fallo: cierra la ventana; vuelve a salir la próxima vez que abras FitoTV. */
    fun postponeUpdate() {
        updatePrompt = false
        updateMsg = null
        updateFailed = false
    }

    /** FitoTV se fue a segundo plano: lo que cambió del perfil se sube ya (la tele puede apagarse). */
    fun onAppStopped() {
        enPrimerPlano = false
        flushData()
    }

    /** Si FitoTV está en pantalla (para revisar la cuenta cada minuto solo mientras se usa). */
    private var enPrimerPlano = true

    /** Al volver a FitoTV (del instalador, de Ajustes del sistema o de otra app). */
    fun onAppResumed() {
        enPrimerPlano = true
        com.fitotv.data.LogosBlancos.revisar(getApplication<Application>().filesDir)
        syncAccount()
        if (profileId == null) return
        // Las teles dejan FitoTV abierta días: al regresar se revisa si la lista ya está vieja.
        refreshIfStale()
        if (update != null) {
            if (updateProgress == null) updatePrompt = true
        } else checkUpdate()
    }

    /** Revisa en silencio una vez por arranque; a mano desde Ajustes avisa también si estás al día. */
    fun checkUpdate(manual: Boolean = false) {
        // La versión de Amazon se actualiza por la tienda.
        if (!com.fitotv.BuildConfig.SELF_UPDATE) return
        // Las versiones de prueba (emulador) solo revisan cuando se pide en Ajustes.
        if (!manual && com.fitotv.BuildConfig.DEBUG) return
        // Las teles dejan la app abierta días: se vuelve a revisar al regresar, cada 3 horas como máximo.
        val now = System.currentTimeMillis()
        if (!manual && now - lastUpdateCheck < 3 * 60 * 60 * 1000L) return
        lastUpdateCheck = now
        viewModelScope.launch {
            if (!manual) kotlinx.coroutines.delay(8_000)
            val info = updater.check()
            update = info
            if (info != null) updatePrompt = true
            else if (manual) toast = Toast("SAGA+ está al día", "Tienes la versión más nueva (${com.fitotv.BuildConfig.VERSION_NAME}).")
        }
    }

    /** Baja la versión nueva y abre el instalador. Perfiles y listas se quedan como están. */
    fun installUpdate() {
        val info = update ?: return
        if (updateProgress != null) return
        if (!updater.canInstall()) {
            val opened = updater.openInstallPermission()
            updateMsg = if (opened) {
                "Activa el permiso para SAGA+, regresa y vuelve a elegir Actualizar SAGA+."
            } else {
                "Falta un permiso: ve a Configuración, Mi Fire TV, Opciones para desarrolladores, Instalar apps desconocidas, y activa SAGA+. Luego vuelve a elegir Actualizar SAGA+."
            }
            return
        }
        viewModelScope.launch {
            updateMsg = null
            updateFailed = false
            updateProgress = 0f
            try {
                val ready = updateFile?.takeIf { it.exists() && it.name.contains(info.versionName) }
                val file = ready ?: updater.download(info) { p -> viewModelScope.launch { updateProgress = p } }
                updateFile = file
                // La ventana se queda: si cancelas el instalador, al regresar sigue ahí.
                updater.install(file)
            } catch (e: Exception) {
                updateMsg = "No se pudo bajar la actualización. Revisa tu internet e intenta de nuevo."
                updateFailed = true
            } finally {
                updateProgress = null
            }
        }
    }

    fun profile(d: AppData = data.value): Profile? = d.profiles.firstOrNull { it.id == profileId }

    fun profileData(d: AppData = data.value): ProfileData = d.profileData[profileId] ?: ProfileData()

    fun listsOf(d: AppData = data.value, pid: String? = profileId): List<Playlist> =
        d.playlists.filter { it.profileId == pid || it.profileId == SHARED }.sortedBy { it.addedAt }

    fun activeList(d: AppData = data.value): Playlist? {
        val p = profile(d) ?: return null
        val mine = listsOf(d, p.id)
        return mine.firstOrNull { it.id == p.activeListId } ?: mine.firstOrNull()
    }

    fun startSession(id: String) {
        profileId?.takeIf { it != id }?.let { flushData(it) }
        profileId = id
        // (si se precargó la lista de otro perfil, se suelta en cuanto termine de leerse)
        precarga?.let { (lid, job) ->
            precarga = null
            if (listsOf().none { it.id == lid }) job.invokeOnCompletion { repo.soltar(lid) }
        }
        com.fitotv.player.Conexiones.usar(activeList())
        if (lanzamiento) viewModelScope.launch { pullData(id) }
        checkUpdate()
        store.update { it.copy(settings = it.settings.copy(lastProfileId = id)) }
        viewModelScope.launch {
            loadActive()
            refreshIfStale()
            // El Top 10 en FitoTV (el portal lo calcula cada mañana).
            cargarTop10()
            // Lo que corrigieron las demás teles de la familia en «Corregir guía».
            kotlinx.coroutines.delay(8_000)
            bajarGuias()
        }
        startEpgTimer()
    }

    /**
     * Al abrir FitoTV se usa la copia guardada (abre al instante) y la lista se vuelve a bajar
     * en segundo plano si ya está vieja. Muchas listas gratis cambian las direcciones de sus
     * canales varias veces al día: con una copia vieja esos canales dejan de abrir.
     */
    private fun refreshIfStale() {
        val list = activeList() ?: return
        if (com.fitotv.data.FuenteCuenta.esFuente(list)) {
            refreshFuenteIfStale(list)
            return
        }
        val age = System.currentTimeMillis() - list.updatedAt
        if (lib.all.isEmpty() || list.updatedAt == 0L || age > LIST_STALE_MS) {
            refreshActive(quietWhenSame = true)
        } else {
            refreshEpgIfOld(list)
        }
    }

    /**
     * La fuente de la cuenta pesa mucho más que una lista M3U: los canales se vuelven a bajar cada hora (el proveedor a veces les cambia el número)
     * y las películas y series cada 24. Nunca mientras se ve algo (se deja para la siguiente revisión).
     */
    private fun refreshFuenteIfStale(list: Playlist) {
        val now = System.currentTimeMillis()
        when {
            lib.all.isEmpty() || list.updatedAt == 0L -> refreshActive(quietWhenSame = true)
            screen is Screen.Player -> refreshEpgIfOld(list)
            now - list.vodUpdatedAt > FUENTE_VOD_MS -> refreshActive(quietWhenSame = true)
            now - list.updatedAt > FUENTE_VIVO_MS -> refreshActive(quietWhenSame = true, soloVivo = true)
            else -> refreshEpgIfOld(list)
        }
    }

    private suspend fun loadActive() {
        val list = activeList()
        if (list == null) {
            applyChannels(emptyList())
            rawEpg = emptyMap()
            guideAlts = emptyMap()
            epg = emptyMap()
            return
        }
        loading = true
        val t0 = android.os.SystemClock.elapsedRealtime()
        precargaEnCurso?.let { (lid, job) ->
            precargaEnCurso = null
            if (lid == list.id) job.join()
        }
        val all = repo.channels(list.id)
        val t1 = android.os.SystemClock.elapsedRealtime()
        applyChannels(all)
        val t2 = android.os.SystemClock.elapsedRealtime()
        rawEpg = epgRepo.load(list.id)
        guideAlts = epgRepo.loadAlts(list.id)
        publishEpg()
        android.util.Log.i("SAGA-carga", "al entrar: lista ${t1 - t0} ms · biblioteca ${t2 - t1} ms · guía ${android.os.SystemClock.elapsedRealtime() - t2} ms (${all.size} canales)")
        lastEpgAt = epgRepo.savedAt(list.id)
        val last = profileData().lastGroup[list.id]
        val lastClean = last?.let { com.fitotv.data.NameText.cleanGroup(it) }
        selectedGroup = if (last == FAVORITES && profileData().favorites.isNotEmpty()) FAVORITES
        else groups.firstOrNull { it.name == last || it.name == lastClean }?.name ?: groups.firstOrNull()?.name
        loading = false
    }

    /** Los nombres ya vienen limpios desde que se bajó la lista; aquí solo se indexa, fuera de la pantalla. */
    private suspend fun applyChannels(raw: List<Channel>) {
        val kids = profile()?.kids == true
        val delPortal = catalogoCanales(kids)
        val fuente = com.fitotv.data.FuenteCuenta.esFuente(activeList())
        val pre = bibliotecaPrecargada
        bibliotecaPrecargada = null
        lib = if (pre != null && pre.raw === raw && pre.kids == kids && pre.fuente == fuente && pre.catVersion == catalogo?.version) pre.lib
        else withContext(Dispatchers.Default) { Library.build(if (fuente) com.fitotv.data.Ids.limpiar(raw) else raw, kids, delPortal) }
        acomodarTop10()
        com.fitotv.data.EpgRepository.fuenteGithub = sinCorregidos(if (com.fitotv.data.FuenteCuenta.esFuente(activeList())) guiaFuenteGithub else emptyMap())
        ordenFuente.clear()
        ordenEpg.clear()
        ordenFavs = null
        ordenConGuia = false
        // El nombre limpio y la demanda de cada canal se calculan aquí, fuera de la pantalla: entrar a TV
        // solo acomoda (antes se calculaba todo al entrar y se trababa).
        val vivos = lib.live
        viewModelScope.launch(Dispatchers.Default) { vivos.forEach { claveOrden(it) } }
        // Proveedores enormes de Xtream: la guía completa (XMLTV) pesa cientos de megas y llenaría la
        // memoria; se pide canal por canal lo que está en pantalla.
        val list = activeList()
        val creds = when (list?.kind) {
            // (la de la cuenta con su contraseña de verdad: la guardada en la lista no es la que vale)
            ListKind.XTREAM -> com.fitotv.data.XtreamApi.Creds(list.server, list.user, com.fitotv.data.FuenteCuenta.claveDe(list))
            ListKind.URL -> com.fitotv.data.XtreamApi.credsFromUrl(list.url)
            else -> null
        }
        // Con cualquier cuenta de Xtream se puede pedir la guía de un canal que se quedó sin guía.
        shortEpgCreds = creds
        hugeList = creds != null && lib.live.size > 2500
        vodDetails.clear()
        detailsAsked.clear()
        epgRequested.clear()
        shortKeys.clear()
    }

    // ----- Guía por canal (listas enormes de Xtream) -----

    private var shortEpgCreds: com.fitotv.data.XtreamApi.Creds? = null
    /** Listas enormes: su guía completa no se baja; se pide canal por canal. */
    private var hugeList = false
    private val epgRequested = HashSet<String>()
    /** Lo que llegó canal por canal (se conserva cuando se vuelve a bajar la guía completa). */
    private val shortKeys = HashSet<String>()

    /**
     * Con calma para no molestar al proveedor (algunos bloquean un rato a quien pide mucho de golpe):
     * una petición a la vez, con una pausa entre cada una, máximo 120 cada 10 minutos, y si el
     * servidor contesta con error se deja de pedir guía 10 minutos.
     */
    private val epgMutex = kotlinx.coroutines.sync.Mutex()
    private val epgTimes = ArrayDeque<Long>()
    private var epgPausedUntil = 0L

    /** Lo que pasa ahora y después; en listas enormes lo pide al proveedor la primera vez. */
    fun epgFor(ch: Channel): Pair<Programme?, Programme?> {
        wantEpg(ch)
        return com.fitotv.ui.screens.epgFor(epg, ch)
    }

    fun wantEpg(ch: Channel) {
        val creds = shortEpgCreds ?: return
        if (ch.kind != ContentKind.LIVE || ch.tvgId.isBlank()) return
        if (System.currentTimeMillis() < epgPausedUntil) return
        // En listas normales primero se espera la guía completa; esto es solo para los que faltan.
        if (!hugeList && (lastEpgAt == 0L || epgRunning)) return
        if (!com.fitotv.data.EpgRepository.programmesOf(epg, ch).isNullOrEmpty()) return
        val key = ch.tvgId.lowercase()
        if (!epgRequested.add(key)) return
        val sid = ch.url.substringBefore('?').substringAfterLast('/').substringBefore('.')
        if (sid.isEmpty() || !sid.all { it.isDigit() }) return
        viewModelScope.launch {
            val progs = epgMutex.withLock {
                val now = System.currentTimeMillis()
                while (epgTimes.isNotEmpty() && now - epgTimes.first() > 10 * 60_000L) epgTimes.removeFirst()
                if (now < epgPausedUntil || epgTimes.size >= 120) {
                    epgRequested.remove(key)
                    return@withLock null
                }
                epgTimes.addLast(now)
                val r = try {
                    withContext(Dispatchers.IO) { com.fitotv.data.XtreamApi.shortEpg(creds, sid) }
                } catch (e: Exception) {
                    epgPausedUntil = System.currentTimeMillis() + 10 * 60_000L
                    epgRequested.remove(key)
                    null
                }
                kotlinx.coroutines.delay(350)
                r
            } ?: return@launch
            if (progs.isNotEmpty() && shortEpgCreds == creds) {
                shortKeys.add(key)
                rawEpg = rawEpg + (key to progs)
                publishEpg()
            }
        }
    }

    fun refreshActive(quietWhenSame: Boolean = false, soloVivo: Boolean = false) {
        val list = activeList() ?: return
        viewModelScope.launch { refreshNow(list, quietWhenSame, soloVivo) }
    }

    /** Canales que cambiaron de id al actualizar la lista (id viejo → id nuevo). */
    private val renamed = HashMap<String, String>()
    private val refreshMutex = kotlinx.coroutines.sync.Mutex()

    private suspend fun refreshNow(list: Playlist, quietWhenSame: Boolean, soloVivo: Boolean = false): Boolean = refreshMutex.withLock {
        // Si otra actualización acaba de terminar mientras esperábamos, no se baja otra vez.
        val latest = data.value.playlists.firstOrNull { it.id == list.id } ?: list
        if (latest.updatedAt > 0 && System.currentTimeMillis() - latest.updatedAt < 20_000L && lib.all.isNotEmpty()) return@withLock true
        run {
            // Una lista que todavía no se baja (las de la cuenta, la primera vez): se ve cargando, no vacía.
            val firstTime = lib.all.isEmpty()
            if (firstTime) loading = true
            val r = try { repo.refresh(list, soloVivo) } finally { if (firstTime) loading = false }
            if (com.fitotv.data.FuenteCuenta.esFuente(list)) {
                // La fuente dice cuándo vence la cuenta: la tele se lo cuenta al portal (el portal no
                // siempre la alcanza). Si no dejó entrar, se pregunta solo por la cuenta para saber por qué.
                if (r is RefreshResult.Failed) viewModelScope.launch { repo.account(list); reportarFuente(list.id, force = true) }
                else reportarFuente(list.id)
            }
            when (r) {
                is RefreshResult.Ok -> {
                    if (r.remap.isNotEmpty()) {
                        keepFavoritesAndRecents(list.id, r.remap)
                        // Lo que ya apuntaba a un id viejo (A→B) ahora apunta al más nuevo (A→C).
                        for (k in renamed.keys.toList()) renamed[k] = r.remap[renamed[k]] ?: renamed[k]!!
                        renamed.putAll(r.remap)
                    }
                    if (activeList()?.id != list.id) return@withLock true
                    applyChannels(repo.channels(list.id))
                    if (selectedGroup == null || groups.none { it.name == selectedGroup }) selectedGroup = groups.firstOrNull()?.name
                    when {
                        r.newLive > 0 -> toast = Toast(
                            "${list.name} está al día",
                            if (r.newLive == 1) "Llegó 1 canal nuevo." else "Llegaron ${r.newLive} canales nuevos.",
                        )
                        !quietWhenSame -> toast = Toast("${list.name} está al día", "Sin cambios desde la última vez.")
                    }
                }
                is RefreshResult.Failed -> {
                    // Sin internet un momento o el servidor de la lista ocupado: no se molesta cada vez.
                    if (!quietWhenSame || !r.hasSavedCopy) toast = if (r.hasSavedCopy) Toast(
                        "No pudimos actualizar ${list.name}",
                        "Seguimos con la copia guardada${savedWhen(r.savedAt)}. Lo volvemos a intentar solos.",
                        warn = true,
                    ) else Toast("No pudimos abrir ${list.name}", r.message, warn = true)
                    activeList()?.let { refreshEpgIfOld(it) }
                    return@withLock false
                }
            }
            activeList()?.let { refreshEpgIfOld(it) }
            true
        }
    }

    /**
     * El mismo canal en la lista más nueva: por su id o, si su dirección cambió, por el id nuevo.
     * Así un canal de "Recientes", favoritos o del cambio de canal abre con la dirección vigente.
     */
    fun latest(ch: Channel): Channel {
        if (ch.kind != ContentKind.LIVE) return ch
        lib.byId[ch.id]?.let { return it }
        var id = ch.id
        repeat(4) { id = renamed[id] ?: return@repeat }
        lib.byId[id]?.let { return it }
        // Por nombre (y grupo), solo si no se repite.
        val same = lib.live.filter { it.name == ch.name && it.group == ch.group }
        if (same.size == 1) return same[0]
        val byName = lib.live.filter { it.name == ch.name }
        return if (byName.size == 1) byName[0] else ch
    }

    /**
     * Un canal no abrió: se vuelve a bajar la lista (si no se bajó hace un momento) por si su
     * dirección cambió. Devuelve el canal con la dirección nueva, o null si sigue igual.
     */
    suspend fun freshChannel(ch: Channel): Channel? {
        if (ch.kind != ContentKind.LIVE) return null
        latest(ch).takeIf { it.url != ch.url }?.let { return it }
        val list = activeList() ?: return null
        // Archivos y cuentas de proveedor (Xtream) no cambian las direcciones de sus canales.
        if (list.kind == ListKind.FILE || repo.credsOf(list) != null) return null
        if (System.currentTimeMillis() - list.updatedAt > 30_000L) refreshNow(list, quietWhenSame = true)
        return latest(ch).takeIf { it.url != ch.url }
    }

    /**
     * La guía se actualiza cada 4 horas o si todavía no hay; en segundo plano y con calma. Las
     * listas enormes piden la guía del proveedor canal por canal, pero también usan la pública.
     */
    private fun refreshEpgIfOld(list: Playlist) {
        // La guía preparada en GitHub es un archivo chiquito y se arma cada hora: se revisa cada 30 min
        // (así un canal que corregiste en el portal agarra su guía pronto). La que se arma aquí, cada 4 horas.
        val ready = epgRepo.readyAt(list.id) > 0
        val window = if (ready) 30 * 60_000L else 4 * 3600_000L
        val fresh = list.epgVersion >= EPG_VERSION && lastEpgAt > 0 && System.currentTimeMillis() - lastEpgAt < window
        if (fresh && (epg.isNotEmpty() || hugeList)) return
        viewModelScope.launch {
            // Que primero se acomode la pantalla (poquito si todavía no hay guía).
            kotlinx.coroutines.delay(if (epg.isEmpty()) 2_000 else if (ready) 5_000 else 15_000)
            if (activeList()?.id != list.id) return@launch
            updateEpg(list, lib.live)
        }
    }

    private var epgRunning = false

    private suspend fun updateEpg(list: Playlist, channels: List<Channel>) {
        if (epgRunning) return
        epgRunning = true
        try {
            val prefs = (activeList()?.takeIf { it.id == list.id } ?: list).guideFixes
                .filterValues { it.alt.isNotEmpty() }
                .mapValues { it.value.alt }
            if (epgRepo.refresh(list, channels, providerGuide = !hugeList, prefs = prefs)) {
                // Si no se pudo bajar alguna guía principal, se vuelve a intentar en media hora (no en 4 horas).
                lastEpgAt = System.currentTimeMillis() - if (epgRepo.lastPartial) 3 * 3600_000L + 30 * 60_000L else 0L
                store.update { d -> d.copy(playlists = d.playlists.map { if (it.id == list.id) it.copy(epgVersion = EPG_VERSION) else it }) }
                if (activeList()?.id == list.id) {
                    val fromShort = rawEpg.filterKeys { it in shortKeys }
                    rawEpg = fromShort + epgRepo.cached(list.id)
                    guideAlts = epgRepo.cachedAlts(list.id)
                    publishEpg()
                    pedirGuiasProveedor()
                }
            }
        } finally {
            epgRunning = false
        }
    }

    private var lastEpgAt = 0L

    // ----- Corregir guía -----

    /** La guía tal como se bajó (sin lo que corregiste); [epg] es esta con tus correcciones. */
    private var rawEpg: Map<String, List<Programme>> = emptyMap()

    /** Las otras señales de cada canal en las guías. */
    var guideAlts by mutableStateOf<Map<String, List<com.fitotv.data.GuideAlt>>>(emptyMap())
        private set

    private var guideEdited = false

    private fun publishEpg() {
        epg = withFixes(rawEpg)
        epgVer++
        // La primera vez que llega la guía completa, el orden de la Fuente se rehace con ella (con la guía
        // de un solo canal no: el orden no se mueve mientras recorres).
        if (!ordenConGuia && guiaCompleta()) {
            ordenFuente.clear()
            ordenFavs = null
            ordenVersion++
        }
    }

    /** Aplica la señal que elegiste y el corrimiento de hora de cada canal que corregiste. */
    private fun withFixes(raw: Map<String, List<Programme>>): Map<String, List<Programme>> {
        val fixes = activeList()?.guideFixes.orEmpty()
        autoMs.keys.retainAll(fixes.keys)
        if (fixes.isEmpty()) return raw
        val out = HashMap(raw)
        val ahora = System.currentTimeMillis()
        for ((key, fix) in fixes) {
            // «Del proveedor»: su guía corta (la de SU señal), con la hora que se haya corrido.
            if (esAltProveedor(fix.alt) && guideAlts[key].orEmpty().none { it.key == fix.alt && it.progs.isNotEmpty() }) {
                autoMs.remove(key)
                val pr = guiaProv[key]?.second
                if (!pr.isNullOrEmpty()) {
                    out[key] = com.fitotv.data.AjusteHora.mover(pr, fix.shiftMin * 60_000L)
                    continue
                }
            }
            val alts = guideAlts[key].orEmpty()
            // (la que se usa: la de GitHub si la hay, si no la que armó esta tele)
            val usada = githubCorregidos[key] ?: raw[key]
            val base = if (fix.alt.isEmpty() || alts.any { it.used && it.key == fix.alt }) usada
            else alts.firstOrNull { it.key == fix.alt }?.progs ?: usada
            if (base.isNullOrEmpty()) continue
            var ms = fix.shiftMin * 60_000L
            // La de GitHub ya viene con la hora corrida (GitHub también aplica «Correr la hora»): se suma solo lo que
            // falte, para que quede igual que la señal en «Corregir guía» (antes se sumaba dos veces: +50 eran +100).
            if (base === githubCorregidos[key]) {
                val misma = if (fix.alt.isEmpty()) alts.firstOrNull { it.used } else alts.firstOrNull { it.key == fix.alt }
                com.fitotv.data.GuiaCorrida.yaCorrido(base, misma?.progs, System.currentTimeMillis())?.let { ms -= it }
            }
            var final = if (ms == 0L) base else base.map { it.copy(start = it.start + ms, stop = it.stop + ms) }
            // La hora que se acomoda sola: comparada con la guía del proveedor (si nadie la movió a mano después).
            val pr = guiaProv[key]?.second
            val r = if (!esAltProveedor(fix.alt) && !pr.isNullOrEmpty() && com.fitotv.data.AjusteHora.seAcomodaSola(fix))
                com.fitotv.data.AjusteHora.alinear(final, pr, ahora) else null
            if (r != null && r != 0L) {
                final = com.fitotv.data.AjusteHora.mover(final, r)
                autoMs[key] = r
            } else if (r == null) {
                autoMs.remove(key)
            } else {
                autoMs[key] = 0L
            }
            out[key] = final
        }
        return out
    }

    // ----- La guía del proveedor de los canales corregidos («Del proveedor» y la hora que se acomoda sola) -----

    /** Por clave de guía: cuándo se pidió y la guía corta del proveedor (la de SU señal). */
    private val guiaProv = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<Programme>>>()
    private val guiaProvPidiendo = java.util.Collections.synchronizedSet(HashSet<String>())
    /** Cuánto movió sola la hora de cada canal corregido (ms), para «Corregir guía». */
    private val autoMs = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** Lo que trae el proveedor para ese canal (vacío si todavía no llega o no trae). */
    fun guiaProveedorDe(ch: Channel): List<Programme> = guiaProv[guideKey(ch)]?.second.orEmpty()

    /** La hora como se ve ahora en ese canal: lo que se corrió más lo que se acomodó sola (minutos). */
    fun corrimientoEfectivo(ch: Channel): Int {
        val fix = guideFixOf(ch)
        return fix.shiftMin + ((autoMs[guideKey(ch)] ?: 0L) / 60_000L).toInt()
    }

    /** «Del proveedor» como lo guarda esta lista (dirección de su guía | id del canal); null si no se puede. */
    fun altProveedor(ch: Channel): String? {
        val list = activeList() ?: return null
        val prov = epgRepo.guideUrl(list)
        if (prov.isEmpty() || ch.tvgId.isBlank()) return null
        return "$prov|${ch.tvgId}"
    }

    private fun esAltProveedor(alt: String): Boolean {
        if (alt.isEmpty()) return false
        val list = activeList() ?: return false
        val prov = epgRepo.guideUrl(list)
        return prov.isNotEmpty() && alt.startsWith("$prov|")
    }

    /**
     * Pide la guía corta del proveedor de [ch] si no se pidió hace poco (2 h, o antes si ya se le acaba). Con la misma
     * calma que la de las listas enormes: una a la vez, con pausa, y si el proveedor contesta con error se espera.
     */
    fun pedirGuiaProveedor(ch: Channel) {
        val creds = shortEpgCreds ?: return
        if (ch.kind != ContentKind.LIVE) return
        val key = guideKey(ch)
        if (key.isEmpty()) return
        val now = System.currentTimeMillis()
        val previa = guiaProv[key]
        if (previa != null && now - previa.first < 2 * 3600_000L &&
            (previa.second.isEmpty() || previa.second.maxOf { it.stop } > now + 3600_000L)) return
        if (now < epgPausedUntil) return
        val sid = ch.url.substringBefore('?').substringAfterLast('/').substringBefore('.')
        if (sid.isEmpty() || !sid.all { it.isDigit() }) return
        if (!guiaProvPidiendo.add(key)) return
        viewModelScope.launch {
            try {
                val progs = epgMutex.withLock {
                    val t = System.currentTimeMillis()
                    while (epgTimes.isNotEmpty() && t - epgTimes.first() > 10 * 60_000L) epgTimes.removeFirst()
                    if (t < epgPausedUntil || epgTimes.size >= 120) return@withLock null
                    epgTimes.addLast(t)
                    val r = try {
                        withContext(Dispatchers.IO) { com.fitotv.data.XtreamApi.shortEpg(creds, sid) }
                    } catch (e: Exception) {
                        epgPausedUntil = System.currentTimeMillis() + 10 * 60_000L
                        null
                    }
                    kotlinx.coroutines.delay(350)
                    r
                } ?: return@launch
                if (shortEpgCreds != creds) return@launch
                guiaProv[key] = System.currentTimeMillis() to progs
                publishEpg()
            } finally {
                guiaProvPidiendo.remove(key)
            }
        }
    }

    /** La de todos los canales corregidos de la lista que ves (cada 20 min se revisa si toca volver a pedirla). */
    private fun pedirGuiasProveedor() {
        val fixes = activeList()?.guideFixes.orEmpty()
        if (fixes.isEmpty() || shortEpgCreds == null) return
        val vistos = HashSet<String>()
        for (ch in lib.live) {
            if (vistos.size >= fixes.size) break
            val key = guideKey(ch)
            if (key in fixes && vistos.add(key)) pedirGuiaProveedor(ch)
        }
    }

    fun guideKey(ch: Channel): String = com.fitotv.data.EpgRepository.storeKey(ch)

    fun guideFixOf(ch: Channel): com.fitotv.data.GuideFix =
        activeList()?.guideFixes?.get(guideKey(ch)) ?: com.fitotv.data.GuideFix()

    /** Las señales de un canal; la que se usa ahora va marcada. */
    fun guideAltsOf(ch: Channel): List<com.fitotv.data.GuideAlt> = guideAlts[guideKey(ch)].orEmpty()

    /** Si tiene caso abrir "Corregir guía" (trae guía o hay alguna señal en las guías). */
    fun canFixGuide(ch: Channel): Boolean =
        ch.kind == ContentKind.LIVE && (guideAltsOf(ch).isNotEmpty() || !com.fitotv.data.EpgRepository.programmesOf(epg, ch).isNullOrEmpty())

    fun setGuideFix(ch: Channel, fix: com.fitotv.data.GuideFix) {
        val list = activeList() ?: return
        val key = guideKey(ch)
        if (key.isEmpty()) return
        val before = list.guideFixes[key] ?: com.fitotv.data.GuideFix()
        // De una señal elegida a "Automático": mientras se vuelve a bajar la guía, la mejor de las demás.
        if (fix.alt.isEmpty() && before.alt.isNotEmpty()) {
            val now = System.currentTimeMillis()
            val alts = guideAltsOf(ch)
            val auto = alts.firstOrNull { a -> a.progs.any { it.start <= now && it.stop > now } } ?: alts.firstOrNull()
            if (auto != null && rawEpg[key] != null && alts.none { it.used && it.key == auto.key }) rawEpg = rawEpg + (key to auto.progs)
        }
        store.update { d ->
            d.copy(playlists = d.playlists.map { p ->
                if (p.id != list.id) p
                else p.copy(guideFixes = if (fix.automatica) p.guideFixes - key else p.guideFixes + (key to fix.copy(at = System.currentTimeMillis(), by = "")))
            })
        }
        guideEdited = true
        guiasEditadas[key] = ch
        ponerGuiaFuenteGithub()
    }

    // ----- Corregir guía para todas las teles (por el portal) -----

    /** Los canales que se corrigieron en esta tele desde que se abrió «Corregir guía» (se suben al cerrar). */
    private val guiasEditadas = LinkedHashMap<String, Channel>()

    /** Hasta dónde ya se bajaron las correcciones de la familia (hora del portal). */
    private var guiasDesde = 0L

    /**
     * La señal como viaja por el portal: las guías públicas tal cual y la del proveedor como
     * «proveedor|id» (sin su dirección, que lleva usuario y contraseña). null: esa no se comparte.
     */
    private fun altCompartible(p: Playlist, alt: String): String? {
        if (alt.isEmpty()) return ""
        val prov = epgRepo.guideUrl(p)
        if (prov.isNotEmpty() && alt.startsWith("$prov|")) return "proveedor|" + alt.removePrefix("$prov|")
        val url = alt.substringBeforeLast('|')
        val publica = listOf("https://raw.githubusercontent.com/", "https://cdn.jsdelivr.net/gh/", "https://epgshare01.online/").any { url.startsWith(it) }
        return if (publica && !Regex("[?&](user(name)?|pass(word)?|token|key|auth)=", RegexOption.IGNORE_CASE).containsMatchIn(url)) alt else null
    }

    /** De cómo viaja por el portal a como la usa esta lista. */
    private fun altLocal(p: Playlist, alt: String): String? {
        if (!alt.startsWith("proveedor|")) return alt
        val prov = epgRepo.guideUrl(p)
        return if (prov.isEmpty()) null else prov + alt.removePrefix("proveedor")
    }

    /** Cómo se llama una señal en «Corregir guía» («Señal de México»). */
    private fun nombreSenal(a: com.fitotv.data.GuideAlt?): String =
        a?.let { com.fitotv.data.EpgNames.countryName(it.country)?.let { c -> "Señal de $c" } ?: it.name } ?: "Automática"

    /** Sube lo que se corrigió en esta tele (al cerrar «Corregir guía»). */
    private fun subirGuias() {
        if (!lanzamiento || !account.loggedIn || guiasEditadas.isEmpty()) return
        val list = activeList() ?: return
        val canales = guiasEditadas.toMap()
        guiasEditadas.clear()
        viewModelScope.launch {
            for ((key, ch) in canales) {
                val fix = list.let { activeList()?.guideFixes?.get(key) } ?: com.fitotv.data.GuideFix()
                val alt = altCompartible(list, fix.alt) ?: continue
                val nombre = if (fix.alt.isEmpty()) "Automática" else nombreSenal(guideAlts[key]?.firstOrNull { it.key == fix.alt })
                runCatching { account.subirGuia(key, alt, nombre, fix.shiftMin, ch.name, ch.num) }
                    .onFailure { android.util.Log.w("FitoGuia", "no se pudo subir la corrección: ${it.message}") }
            }
        }
    }

    /**
     * Baja lo que corrigieron las demás teles de la familia y lo pone en las listas de esta tele (si es
     * más nuevo que lo que se eligió aquí). Si cambió algo, se vuelve a armar la guía.
     */
    fun bajarGuias() {
        if (!lanzamiento || !account.loggedIn) return
        viewModelScope.launch {
            val r = runCatching { account.guias(guiasDesde) }.getOrNull() ?: return@launch
            if (r.ahora > 0) guiasDesde = r.ahora - 60_000L
            if (r.guias.isEmpty()) return@launch
            var cambio = false
            store.update { d ->
                d.copy(playlists = d.playlists.map { p ->
                    var fixes = p.guideFixes
                    for (g in r.guias) {
                        val antes = fixes[g.clave]
                        if (antes != null && antes.at >= g.cambiada) continue
                        val alt = altLocal(p, g.alt) ?: continue
                        val nuevo = com.fitotv.data.GuideFix(alt, g.correr, g.cambiada, g.quien.ifEmpty { "Alguien" })
                        if (antes != null && antes.alt == nuevo.alt && antes.shiftMin == nuevo.shiftMin) continue
                        fixes = if (nuevo.automatica) fixes - g.clave else fixes + (g.clave to nuevo)
                        if (p.id == activeList()?.id) cambio = true
                    }
                    if (fixes === p.guideFixes) p else p.copy(guideFixes = fixes)
                })
            }
            if (cambio) {
                android.util.Log.i("FitoGuia", "llegaron ${r.guias.size} correcciones de la familia")
                ponerGuiaFuenteGithub()
                pedirGuiasProveedor()
                activeList()?.let { list -> updateEpg(list, lib.live) }
            }
        }
    }

    /** Al cerrar "Corregir guía": si cambiaste algo, la guía se vuelve a bajar con tu elección. */
    fun guideFixClosed() {
        if (!guideEdited) return
        guideEdited = false
        subirGuias()
        val list = activeList() ?: return
        viewModelScope.launch {
            kotlinx.coroutines.delay(3_000)
            if (activeList()?.id == list.id) updateEpg(list, lib.live)
        }
    }

    /** Mientras FitoTV está abierto, cada media hora revisa si ya toca bajar la guía (cada 4 horas). */
    private var epgTimer: kotlinx.coroutines.Job? = null

    private fun startEpgTimer() {
        if (epgTimer?.isActive == true) return
        epgTimer = viewModelScope.launch {
            while (true) {
                kotlinx.coroutines.delay(30 * 60_000L)
                // La lista también: con la tele prendida días, sus direcciones se van venciendo.
                refreshIfStale()
                activeList()?.let { refreshEpgIfOld(it) }
                bajarGuias()
            }
        }
    }

    // ----- Portada abierta: foto horizontal, datos y vista previa -----

    /**
     * Mientras suena el fragmento de una película o serie (usa una pantalla de la cuenta del
     * proveedor), el cuadro grande de Inicio se pausa. Los tráilers son de YouTube y no cuentan.
     */
    var providerPreview by mutableStateOf(false)

    // ----- Novedades (el carrusel grande de Inicio) -----

    // ----- Eventos (de la guía de tus canales; los del portal llegan en la etapa 5) -----

    /** Partidos y eventos importantes: en vivo y de los próximos 3 días. */
    var eventos by mutableStateOf<List<com.fitotv.data.Evento>>(emptyList())
        private set
    private var eventosDe: Any? = null

    /** Se recalculan cuando cambia la guía (en segundo plano: son muchos canales). */
    fun revisarEventos() {
        val e = epg
        val canales = lib.live
        val bloque = System.currentTimeMillis() / 600_000L
        val marca = Triple(System.identityHashCode(e), canales.size, bloque)
        if (marca == eventosDe) return
        eventosDe = marca
        viewModelScope.launch {
            // Los que agregó Fito en el portal: se piden cada 10 minutos (solo con cuenta del portal).
            if (com.fitotv.BuildConfig.LANZAMIENTO && account.cached != null && eventosFitoDe != bloque) {
                eventosFitoDe = bloque
                runCatching { withContext(Dispatchers.IO) { account.eventos() } }.onSuccess { eventosFito = it.eventos; eventosAuto = it.automaticos }
            }
            val fito = eventosFito
            val ahora = System.currentTimeMillis()
            // Los que la app encuentra sola en la guía (sin foto) solo si Fito los prende en el portal.
            val auto = eventosAuto
            eventos = withContext(Dispatchers.Default) {
                com.fitotv.data.DetectorEventos.combinar(
                    if (auto) com.fitotv.data.DetectorEventos.buscar(canales, e, ahora) else emptyList(),
                    com.fitotv.data.DetectorEventos.deFito(fito, canales, ahora),
                    ahora,
                )
            }
        }
    }
    private var eventosFito: List<com.fitotv.data.EventoPortal> = emptyList()
    private var eventosAuto = false
    private var eventosFitoDe = -1L

    /**
     * Eventos para Novedades: máximo 2. Primero los que marcaste en el portal (casilla ②); si queda lugar,
     * los que la app encontró sola y empiezan en menos de 24 horas. Uno tuyo sin la casilla ② no sube.
     */
    fun eventosParaNovedades(ahora: Long): List<com.fitotv.data.Evento> =
        eventos.filter { it.destacado || (!it.manual && (it.enVivo(ahora) || it.inicio - ahora <= 86_400_000L)) }
            .sortedWith(compareBy<com.fitotv.data.Evento>({ if (it.destacado) 0 else 1 }, { if (it.enVivo(ahora)) 0 else 1 }, { it.inicio }))
            .take(2)

    /** Eventos que pediste que te avisara (por su clave). */
    val avisarme = androidx.compose.runtime.mutableStateListOf<String>()
    var avisoEvento by mutableStateOf<com.fitotv.data.Evento?>(null)

    fun alternarAviso(e: com.fitotv.data.Evento) {
        if (e.clave in avisarme) {
            avisarme.remove(e.clave)
            toast = Toast("Ya no te aviso", e.titulo)
        } else {
            avisarme.add(e.clave)
            toast = Toast("Te aviso cuando empiece", "${e.titulo} · ${e.canal.name}")
        }
    }

    init {
        // La guía del proveedor de los canales corregidos: cada 20 min se ve si toca volver a pedirla.
        viewModelScope.launch {
            while (true) {
                kotlinx.coroutines.delay(20 * 60_000L)
                runCatching { pedirGuiasProveedor() }
            }
        }
    }

    init {
        // Revisa cada 30 segundos si empezó un evento que pediste que te avisara.
        viewModelScope.launch {
            while (true) {
                kotlinx.coroutines.delay(30_000)
                val ahora = System.currentTimeMillis()
                val toca = eventos.firstOrNull { it.clave in avisarme && it.inicio <= ahora && ahora < it.fin }
                if (toca != null && screen !is Screen.Player) {
                    avisarme.remove(toca.clave)
                    avisoEvento = toca
                }
            }
        }
    }

    /** Títulos cuya imagen «horizontal» resultó vertical: no entran a Novedades. */
    /** Fotos que no sirven para Novedades (salieron verticales o no cargan): se usa otra o el título no entra. */
    val imagenesMalas = androidx.compose.runtime.mutableStateListOf<String>()
    /** Fotos horizontales de TMDB (por el portal) para los títulos cuyo proveedor no trae la suya. */
    val fondosTmdb = androidx.compose.runtime.mutableStateMapOf<String, String>()
    /** Cuándo se pidió cada título al portal (los que regresaron sin nada se vuelven a pedir a los 5 min). */
    private val fondosPedidos = HashMap<String, Long>()
    /** Títulos abiertos en su ficha que se le piden al portal con «ficha» (para buscar su tráiler en latino). */
    private val fichasPedidas = java.util.Collections.synchronizedSet(HashSet<String>())
    private val extrasFicha = java.util.Collections.synchronizedSet(HashSet<String>())

    /** La foto horizontal de un título: la del proveedor y, si no sirve, la de TMDB. */
    fun fondoDe(c: Channel): String? {
        // Con logo del título, primero la foto de TMDB (sin letras): así el logo no queda encima de otro título.
        val conLogo = extras[c.id]?.logo?.isNotBlank() == true
        val fotos = if (conLogo) listOfNotNull(fondosTmdb[c.id], vodDetails[c.id]?.backdrop) else listOfNotNull(vodDetails[c.id]?.backdrop, fondosTmdb[c.id])
        return fotos.firstOrNull { it.isNotBlank() && it !in imagenesMalas }
    }

    /** Sinopsis en español y calificaciones (Rotten Tomatoes, IMDb) que trajo el portal, por título. */
    val extras = androidx.compose.runtime.mutableStateMapOf<String, com.fitotv.data.ExtraTitulo>()
    private val extrasCola = LinkedHashMap<String, Channel>()
    private var extrasTrabajo: kotlinx.coroutines.Job? = null
    private var guardarPortalTrabajo: kotlinx.coroutines.Job? = null

    /** Lo que trajo el portal la vez pasada: Novedades y las portadas salen completas desde que abres. */
    private val portalGuardado = viewModelScope.async {
        val c = withContext(Dispatchers.IO) { com.fitotv.data.PortalCache.load(getApplication()) } ?: return@async
        c.fondos.forEach { (k, v) -> if (!fondosTmdb.containsKey(k)) fondosTmdb[k] = v }
        c.datos.forEach { (k, v) -> if (!extras.containsKey(k)) extras[k] = v }
    }

    private fun guardarPortal() {
        guardarPortalTrabajo?.cancel()
        guardarPortalTrabajo = viewModelScope.launch {
            kotlinx.coroutines.delay(3_000)
            val f = com.fitotv.data.Fondos(fondosTmdb.toMap(), extras.toMap())
            withContext(Dispatchers.IO) { com.fitotv.data.PortalCache.save(getApplication(), f) }
        }
    }

    /**
     * Las fotos de TMDB al tamaño que se ve en la tele: la «original» pesa varias veces más y la tele
     * tarda en bajarla y achicarla, lo que traba al moverte. [ancho]: 1280 para lo grande, 300 para lo chico.
     */
    fun tamTmdb(url: String, ancho: Int = 1280): String = com.fitotv.data.Tmdb.tam(url, ancho)

    /**
     * La foto horizontal para un cuadro ancho: la del proveedor, la de TMDB o (si no hay) la portada.
     * En las portadas va a 1280 de ancho; [grande] (la ficha a pantalla completa) la deja original.
     */
    fun fondoAncho(c: Channel, grande: Boolean = false, anchoPx: Int = 1280): String =
        // (más de 1400 puntos, como lo de arriba de Películas en la onn: la original, que la de 1280 estirada se ve borrosa)
        (fondoDe(c) ?: c.logo).let { if (grande || anchoPx > 1400) it else tamTmdb(it, tmdbPara(anchoPx)) }

    /**
     * El tamaño de TMDB que alcanza para [anchoPx] puntos de la tele sin verse borroso (780 o 1280). En el Fire TV Stick
     * la portada abierta mide unos 600 y bajar y descomprimir la de 1280 era trabajo de más (Medidor, 8 dic 2026).
     */
    fun tmdbPara(anchoPx: Int): Int = if (anchoPx <= 780) 780 else 1280

    /** De qué trata: lo del proveedor o, si no trae, la sinopsis en español de TMDB. */
    fun sinopsisDe(c: Channel, det: com.fitotv.data.VodDetails? = vodDetails[c.id]): String =
        det?.plot?.takeIf { it.isNotBlank() } ?: extras[c.id]?.sinopsis.orEmpty()

    /**
     * Pide al portal lo que el proveedor no trae de este título (foto horizontal, sinopsis, Rotten
     * Tomatoes). Se juntan unos cuantos y se piden de una vez; cada título se pide una sola vez.
     */
    fun quiereExtras(c: Channel, urgente: Boolean = false, ficha: Boolean = false) {
        if (!com.fitotv.BuildConfig.LANZAMIENTO || account.cached == null) return
        if (c.kind == ContentKind.LIVE) return
        // Abierto en su ficha y sin tráiler en latino: se pide otra vez (una por sesión) para que el portal lo busque.
        if (ficha && extras[c.id]?.trailersIdioma?.contains("lat") != true && fichasPedidas.add(c.id)) {
            fondosPedidos.remove(c.id)
            extrasFicha.add(c.id)
        }
        // El que tienes enfrente se adelanta en la fila (si todavía no se había pedido).
        if (urgente) synchronized(extrasCola) {
            if (extrasCola.containsKey(c.id) && extrasCola.keys.first() != c.id) {
                val resto = LinkedHashMap(extrasCola)
                resto.remove(c.id)
                extrasCola.clear()
                extrasCola[c.id] = c
                extrasCola.putAll(resto)
            }
        }
        val antes = fondosPedidos[c.id]
        val ahora = System.currentTimeMillis()
        if (antes != null && (extras.containsKey(c.id) || fondosTmdb.containsKey(c.id) || ahora - antes < 5 * 60_000L)) return
        fondosPedidos[c.id] = ahora
        synchronized(extrasCola) {
            if (urgente) {
                val resto = LinkedHashMap(extrasCola)
                extrasCola.clear()
                extrasCola[c.id] = c
                extrasCola.putAll(resto)
            } else extrasCola[c.id] = c
        }
        if (extrasTrabajo?.isActive == true) return
        extrasTrabajo = viewModelScope.launch {
            kotlinx.coroutines.delay(400)
            while (true) {
                val lote = synchronized(extrasCola) { extrasCola.values.take(6).also { l -> l.forEach { extrasCola.remove(it.id) } } }
                if (lote.isEmpty()) break
                val r = runCatching {
                    withContext(Dispatchers.IO) {
                        account.fondos(lote.map { x ->
                            val det = vodDetails[x.id]
                            // El año de la lista del proveedor (siempre el mismo), no el del detalle: con el del
                            // detalle el portal encontraba otra versión cuando ya se había abierto la ficha.
                            com.fitotv.data.Account.TituloPedido(
                                x.id, x.name, if (x.kind == ContentKind.SERIES) "serie" else "peli",
                                x.anio, x.tmdb.ifEmpty { det?.tmdb.orEmpty() }, ficha = extrasFicha.remove(x.id),
                            )
                        })
                    }
                }.getOrNull()
                if (r == null) {
                    // No se pudo (sin internet un momento): esos títulos se vuelven a pedir cuando aparezcan.
                    lote.forEach { fondosPedidos.remove(it.id) }
                    break
                }
                fondosTmdb.putAll(r.fondos)
                extras.putAll(r.datos)
                if (r.fondos.isNotEmpty() || r.datos.isNotEmpty()) guardarPortal()
            }
        }
    }

    /** Novedades: pide los datos de TMDB de las candidatas. */
    fun pedirFondos(candidatas: List<Channel>) = candidatas.forEach { quiereExtras(it) }

    /** Recién elegiste perfil: Inicio entra en cascada. */
    var entradaInicio by mutableStateOf(false)

    /**
     * El avatar vuela entre «¿Quién va a ver?» y el menú solo al elegir o cambiar de perfil: en los demás
     * cambios de sección el avatar del menú no se anima (esa animación le cuesta a la tele en cada cambio).
     */
    var avatarVuela by mutableStateOf(false)

    /**
     * Candidatas a Novedades, solas: lo más nuevo que agregó el proveedor (o Fito en el portal),
     * alternando película y serie para que ninguna se adueñe del carrusel. Se piden sus detalles
     * para saber si traen imagen horizontal; las que no, no entran.
     */
    fun candidatasNovedades(): List<Channel> {
        if (candidatasDe === lib) return candidatas
        candidatas = calcularCandidatas()
        candidatasDe = lib
        return candidatas
    }
    private var candidatasDe: Any? = null
    private var candidatas: List<Channel> = emptyList()

    /** Lo recién agregado de películas o series (las 20 más nuevas), calculado una vez por catálogo. */
    fun recienAgregadas(series: Boolean): List<Channel> {
        if (recientesDe !== lib) {
            recientesPelis = recienAgregadasDe(lib.movies.items)
            recientesSeries = recienAgregadasDe(lib.shows.items)
            recientesDe = lib
        }
        return if (series) recientesSeries else recientesPelis
    }
    private var recientesDe: Any? = null
    private var recientesPelis: List<Channel> = emptyList()
    private var recientesSeries: List<Channel> = emptyList()

    private fun recienAgregadasDe(items: List<Channel>): List<Channel> {
        val dated = items.filter { it.added > 0 }
        if (dated.size >= 4) return dated.sortedByDescending { it.added }.take(20)
        // (la fecha del proveedor viene en segundos)
        val numbered = items.filter { com.fitotv.ui.Library.recency(it) > 0 }
        return if (numbered.size >= 4) numbered.take(20) else emptyList()
    }

    private fun calcularCandidatas(): List<Channel> {
        fun nuevas(items: List<Channel>) = items.filter { it.added > 0 }.sortedByDescending { it.added }.take(14)
        val pelis = nuevas(lib.movies.items)
        val series = nuevas(lib.shows.items)
        val out = ArrayList<Channel>(28)
        for (i in 0 until maxOf(pelis.size, series.size)) {
            pelis.getOrNull(i)?.let { out += it }
            series.getOrNull(i)?.let { out += it }
        }
        return out
    }

    /** Las 8 de Novedades: solo las que ya tienen su imagen horizontal. */
    fun novedades(candidatas: List<Channel>): List<Channel> =
        candidatas.filter { c -> fondoDe(c) != null }.take(8)

    /** Lo que dice el proveedor de cada película o serie (se pide al pasarle encima). */
    val vodDetails = androidx.compose.runtime.mutableStateMapOf<String, com.fitotv.data.VodDetails>()
    private val detailsAsked = HashSet<String>()
    private val detailsMutex = kotlinx.coroutines.sync.Mutex()

    fun wantDetails(ch: Channel) {
        if (ch.kind == ContentKind.LIVE) return
        if (vodDetails.containsKey(ch.id) || !detailsAsked.add(ch.id)) return
        val ctx = getApplication<Application>()
        val cacheKey = (activeList()?.id ?: "") + ":" + ch.id
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) { com.fitotv.data.DetailsCache.load(ctx, cacheKey) }
            val d = saved ?: fetchDetails(ch, cacheKey)
            if (d != null) vodDetails[ch.id] = d else detailsAsked.remove(ch.id)
        }
    }

    private suspend fun fetchDetails(ch: Channel, cacheKey: String): com.fitotv.data.VodDetails? {
        val creds = shortEpgCreds
        val ctx = getApplication<Application>()
        return when {
            ch.kind == ContentKind.MOVIE && com.fitotv.data.CatalogoFito.esDelCatalogo(ch) ->
                catalogo?.let { com.fitotv.data.CatalogoFito.detallesPelicula(it, ch) } ?: com.fitotv.data.VodDetails(previewUrl = ch.url)
            ch.isShow -> {
                val info = detailsMutex.withLock { seriesInfo(ch).getOrNull() } ?: return null
                info.details.copy(plot = info.details.plot.ifEmpty { info.plot }).also {
                    if (ch.seriesId.startsWith("x:")) withContext(Dispatchers.IO) { com.fitotv.data.DetailsCache.save(ctx, cacheKey, it) }
                }
            }
            ch.kind == ContentKind.MOVIE && creds != null && ch.id.startsWith("xm") -> {
                val d = detailsMutex.withLock {
                    try {
                        withContext(Dispatchers.IO) { com.fitotv.data.XtreamApi.vodInfo(creds, ch) }
                    } catch (e: Exception) {
                        null
                    }
                } ?: return com.fitotv.data.VodDetails(previewUrl = ch.url)
                withContext(Dispatchers.IO) { com.fitotv.data.DetailsCache.save(ctx, cacheKey, d) }
                d
            }
            ch.kind == ContentKind.MOVIE -> com.fitotv.data.VodDetails(previewUrl = ch.url)
            else -> null
        }
    }

    /**
     * Cuántos cuadros de "Viste hace poco" pueden estar en vivo a la vez (el grande y, al
     * seleccionarlo, uno chico): lo que deje la cuenta del proveedor (si no, cortaría la señal) y
     * máximo 2 en teles de poca memoria.
     */
    fun liveTiles(): Int {
        var n = 4
        val screens = activeList()?.maxScreens ?: 0
        if (screens in 1..3) n = screens
        val am = getApplication<Application>().getSystemService(android.content.Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
        if (am?.isLowRamDevice == true) n = minOf(n, 2)
        return n
    }

    /**
     * Para "Viste hace poco" cuando todavía no has visto 4 canales: tus favoritos y, si no
     * alcanzan, los primeros canales de la lista. El booleano dice si es favorito.
     */
    fun homeFillers(exclude: Set<String>, count: Int): List<Pair<Channel, Boolean>> {
        if (count <= 0) return emptyList()
        val favIds = profileData().favorites
        val favs = favIds.mapNotNull { lib.byId[it] }.filter { it.kind == ContentKind.LIVE && it.id !in exclude }
        val out = ArrayList<Pair<Channel, Boolean>>()
        favs.take(count).forEach { out.add(it to true) }
        if (out.size < count) {
            val taken = exclude + favs.map { it.id }
            lib.live.asSequence().filter { it.id !in taken }.take(count - out.size).forEach { out.add(it to false) }
        }
        return out
    }

    /** Los favoritos y lo que estabas viendo siguen ahí aunque el canal haya cambiado de id. */
    private fun keepFavoritesAndRecents(listId: String, remap: Map<String, String>) {
        store.update { d ->
            d.copy(profileData = d.profileData.mapValues { (_, pd) ->
                pd.copy(
                    favorites = pd.favorites.map { remap[it] ?: it }.distinct(),
                    favAt = pd.favAt.mapKeys { (k, _) -> remap[k] ?: k },
                    recents = pd.recents.map { if (it.listId == listId) it.copy(channelId = remap[it.channelId] ?: it.channelId) else it },
                    vistos = pd.vistos.mapKeys { (k, _) ->
                        val id = k.removePrefix("$listId|")
                        if (id != k) com.fitotv.data.PerfilMezcla.clave(listId, remap[id] ?: id) else k
                    },
                )
            })
        }
    }

    private fun savedWhen(at: Long): String {
        if (at <= 0) return ""
        val fmt = SimpleDateFormat("HH:mm", Locale("es", "MX"))
        val today = SimpleDateFormat("yyyyMMdd", Locale.US)
        val sameDay = today.format(Date(at)) == today.format(Date())
        return if (sameDay) " de hoy a las ${fmt.format(Date(at))}" else " del ${SimpleDateFormat("d 'de' MMMM", Locale("es", "MX")).format(Date(at))}"
    }

    fun selectGroup(name: String) {
        reacomodarEventos()
        selectedGroup = name
        val list = activeList() ?: return
        updateProfileData { it.copy(lastGroup = it.lastGroup + (list.id to name)) }
    }

    fun channelsOf(group: String?): List<Channel> {
        if (group == FAVORITES) {
            val favs = profileData().favorites.mapNotNull { lib.byId[it] }.filter { it.kind == ContentKind.LIVE }
            // Como los grupos: primero los que traen guía (en el orden en que los guardaste) y al final los que no.
            // El orden se queda mientras los recorres; se rehace si cambian tus favoritos o al volver a entrar.
            val ids = favs.map { it.id }
            ordenFavs?.let { (antes, orden) -> if (antes == ids) return orden }
            val ahora = System.currentTimeMillis()
            val orden = favs.sortedBy { if (com.fitotv.data.EpgRepository.programmesOf(epg, it)?.any { p -> p.stop > ahora } == true || com.fitotv.data.EventosEnNombre.es247(it)) 0 else 1 }
            ordenFavs = ids to orden
            ordenFavsEpg = epgVer
            return orden
        }
        val base = if (group == null) lib.live else lib.liveByGroup[group] ?: emptyList()
        // La Fuente Autorizada se acomoda: con guía primero (los de más demanda hasta arriba) y sin guía al final.
        if (!com.fitotv.data.FuenteCuenta.esFuente(activeList())) return base
        val clave = group ?: ""
        ordenFuente[clave]?.let { return it }
        return ordenarGrupo(base).also {
            ordenFuente[clave] = it
            ordenEpg[clave] = epgVer
            ordenConGuia = ordenConGuia || guiaCompleta()
            if (it.any { c -> com.fitotv.data.EventosEnNombre.de(c) != null }) ordenEventos[clave] = System.currentTimeMillis()
            ordenCuando[clave] = System.currentTimeMillis()
        }
    }

    /** Orden ya calculado de cada grupo (no se mueve mientras recorres; se rehace al cambiar la lista o la guía). */
    private val ordenFuente = HashMap<String, List<Channel>>()
    private var ordenConGuia = false

    /**
     * La guía va llegando por partes (la completa por fuentes, y la de cada canal que se ve en pantalla): sube
     * cada vez que cambia. Un grupo acomodado con una guía de antes se vuelve a acomodar al entrar a TV o al
     * cambiar de grupo (nunca mientras lo recorres): así un canal cuya guía llegó después ya no se queda abajo,
     * entre los que no traen.
     */
    private var epgVer = 0
    private val ordenEpg = HashMap<String, Int>()

    /** Favoritos ya acomodados (con los ids de cuando se acomodaron) y con qué guía. */
    private var ordenFavs: Pair<List<String>, List<Channel>>? = null
    private var ordenFavsEpg = -1

    /** Grupos con canales de evento y cuándo se acomodaron: al entrar otra vez se reacomodan si ya pasó un rato. */
    private val ordenEventos = HashMap<String, Long>()

    /**
     * Los partidos van cambiando de «en vivo» a «ya pasó»: al entrar a TV o cambiar de grupo, los grupos con
     * canales de evento acomodados hace más de 10 min se vuelven a acomodar (nunca mientras los recorres).
     */
    private fun reacomodarEventos() {
        val ahora = System.currentTimeMillis()
        // Los grupos (y Favoritos) acomodados con una guía que ya cambió.
        ordenEpg.entries.removeAll { (clave, ver) -> (ver != epgVer).also { viejo -> if (viejo) ordenFuente.remove(clave) } }
        if (ordenFavsEpg != epgVer) ordenFavs = null
        ordenEventos.entries.removeAll { (clave, cuando) ->
            (ahora - cuando > 10 * 60_000L).also { viejo -> if (viejo) ordenFuente.remove(clave) }
        }
        // Los demás grupos, cada media hora: la guía de algunos canales se acaba a media mañana y esos se van al final.
        ordenCuando.entries.removeAll { (clave, cuando) ->
            (ahora - cuando > 30 * 60_000L).also { viejo -> if (viejo) ordenFuente.remove(clave) }
        }
    }

    /** Cuándo se acomodó cada grupo. */
    private val ordenCuando = HashMap<String, Long>()

    /**
     * Cómo se acomoda cada grupo de la Fuente: primero los que traen guía y al final los que no. En cada
     * parte, hasta arriba los de más demanda en México (en su orden), luego los demás conocidos y luego el
     * resto, por nombre y número («Canal 2» antes que «Canal 11»). Solo cambia el orden en que se ven: cada
     * canal se sigue abriendo igual (por su dirección) y conserva el número del proveedor.
     */
    private fun ordenarGrupo(base: List<Channel>): List<Channel> {
        // «Con guía» es que la guía trae programas para el canal. Mientras no ha llegado la guía completa
        // (la primera vez), se toma el que diga a qué guía pertenece; al llegar, el grupo se vuelve a acomodar.
        val completa = guiaCompleta()
        val ahora = System.currentTimeMillis()
        // Con guía = trae algo de ahora o de más tarde (lo mismo que decide «Este canal no trae guía» en la lista):
        // un canal cuya guía ya se acabó (solo programas viejos) se va al final con los que no traen.
        // (un canal 24/7 cuenta como con guía: siempre pasa lo mismo y se enseña)
        fun conGuia(c: Channel) = com.fitotv.data.EpgRepository.programmesOf(epg, c)?.any { it.stop > ahora } == true || (!completa && c.tvgId.isNotBlank()) ||
            com.fitotv.data.EventosEnNombre.es247(c)
        // Cada nombre se limpia una sola vez (no en cada comparación): con miles de canales eso trababa la entrada a TV.
        // Canales de evento (Agenda Sports…): primero los que van en vivo, luego los que siguen por hora y al
        // final los que ya pasaron (ver EventosEnNombre.lugar); los demás canales quedan en medio, como siempre.
        class Orden(val c: Channel, val guia: Int, val lugar: Int, val faltan: Int, val demanda: Int, val conocido: Int, val nombre: String)
        return base.map { c ->
            val k = claveOrden(c)
            val (lugar, faltan) = com.fitotv.data.EventosEnNombre.lugar(c, ahora)
            Orden(c, if (conGuia(c)) 0 else 1, lugar, faltan, k.demanda, k.conocido, k.nombre)
        }.sortedWith(
            compareBy<Orden>({ it.guia }, { it.lugar }, { it.faltan }, { it.demanda }, { it.conocido })
                .thenComparator { a, b -> com.fitotv.data.Conocidos.natural.compare(a.nombre, b.nombre) }
                .thenBy { it.c.num }
        ).map { it.c }
    }

    private class ClaveOrden(val nombre: String, val demanda: Int, val conocido: Int)
    private val clavesOrden = java.util.concurrent.ConcurrentHashMap<String, ClaveOrden>()

    /** El nombre limpio, la demanda y si es conocido, calculados una vez por nombre de canal. */
    private fun claveOrden(c: Channel): ClaveOrden = clavesOrden.getOrPut(c.name) {
        val limpio = com.fitotv.data.Conocidos.limpiar(c.name)
        ClaveOrden(limpio, com.fitotv.data.Conocidos.demandaLimpio(limpio), if (com.fitotv.data.Conocidos.esLimpio(limpio)) 0 else 1)
    }

    /** Ya llegó la guía completa (la que se baja para toda la lista, no solo la de los canales que abriste). */
    private fun guiaCompleta(): Boolean = rawEpg.keys.any { it !in shortKeys }

    /** Sube cuando el orden de los grupos se rehace con la guía completa (la pantalla de TV lo vuelve a pedir). */
    var ordenVersion by androidx.compose.runtime.mutableIntStateOf(0)
        private set

    /** Películas o series (una entrada por serie) con sus categorías. */
    fun catalog(kind: ContentKind): Catalog = if (kind == ContentKind.MOVIE) lib.movies else lib.shows

    /** Temporadas y episodios de una serie: del proveedor (Xtream) o de los episodios sueltos de la lista. */
    suspend fun seriesInfo(show: Channel): Result<com.fitotv.data.XtreamApi.SeriesInfo> {
        if (com.fitotv.data.CatalogoFito.esSerie(show)) return try {
            val info = catalogoSerie(show)
            info.seasons.forEach { s -> s.episodes.forEach { e -> if (lib.byId[e.id] == null) extra[e.id] = e } }
            infoEpisodios.putAll(info.episodios)
            Result.success(info)
        } catch (e: Exception) {
            Result.failure(e)
        }
        val list = activeList() ?: return Result.failure(IOException("No hay una lista abierta"))
        return try {
            val info = if (show.seriesId.startsWith("x:")) {
                repo.seriesInfo(list, show)
            } else {
                val eps = lib.episodesByShow[show.seriesId].orEmpty()
                val seasons = eps.groupBy { it.season }.toSortedMap().map { (n, list) ->
                    com.fitotv.data.XtreamApi.Season(n, if (n > 0) "Temporada $n" else "Episodios", list)
                }
                com.fitotv.data.XtreamApi.SeriesInfo(
                    plot = "",
                    cover = show.logo,
                    year = "",
                    seasons = seasons,
                    details = com.fitotv.data.VodDetails(
                        seasons = seasons.size,
                        previewUrl = seasons.firstOrNull()?.episodes?.minByOrNull { it.episode }?.url.orEmpty(),
                    ),
                )
            }
            info.seasons.forEach { s -> s.episodes.forEach { e -> if (lib.byId[e.id] == null) extra[e.id] = e } }
            infoEpisodios.putAll(info.episodios)
            Result.success(info)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Los episodios de la temporada de [ep] (para que un episodio abierto desde «Sigue viendo», la búsqueda
     * o Inicio tenga los mismos controles que desde la serie: Episodios y Siguiente episodio).
     */
    /** De qué trata cada episodio y cuánto dura (lo que dijo el proveedor al pedir su serie). */
    val infoEpisodios = java.util.concurrent.ConcurrentHashMap<String, com.fitotv.data.XtreamApi.EpisodioInfo>()

    suspend fun episodiosDe(ep: Channel): List<Channel>? {
        if (ep.kind != ContentKind.SERIES || ep.isShow || ep.seriesId.isEmpty()) return null
        val show = lib.shows.items.firstOrNull { it.isShow && it.seriesId == ep.seriesId } ?: return null
        val info = seriesInfo(show).getOrNull() ?: return null
        return info.seasons.firstOrNull { s -> s.episodes.any { it.id == ep.id } }?.episodes
    }

    // ----- Cuenta (versión de lanzamiento) -----

    val lanzamiento: Boolean = com.fitotv.BuildConfig.LANZAMIENTO
    val account = container.account

    /** Lo último que dijo el servidor de la cuenta de esta tele. */
    var cuenta by mutableStateOf(if (lanzamiento) account.cached else null)
        private set

    /** Si eligió "Ahora no" al cambiar la contraseña, no se vuelve a pedir hasta que abra otra vez. */
    var passwordLater = false

    private val profileJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; encodeDefaults = false }

    /** A dónde ir después de la pantalla de carga. */
    suspend fun nextAfterSplash(): Screen {
        // Que Inicio ya tenga las fotos de Novedades cuando aparezca (se leen de la tele, es rápido).
        kotlinx.coroutines.withTimeoutOrNull(1_500) { portalGuardado.await() }
        if (lanzamiento) {
            if (!account.loggedIn) return Screen.Login
            val guardada = account.cached
            // Entrar sin esperar solo si la tele tiene a la mano los datos de la Fuente; si no los pudo
            // leer (o nunca los tuvo), se piden al portal como antes: sin ellos los canales no abren.
            val fuenteLista = guardada?.fuente == null || com.fitotv.data.FuenteCuenta.datos() != null
            if (guardada != null && fuenteLista) {
                applyCuenta(guardada)
                viewModelScope.launch { revisarCuentaPorDetras() }
                if (!guardada.acceso.ok) return Screen.NoAccess
                if (guardada.usuario.cambiarClave && !passwordLater) return Screen.NewPassword
                return afterAccount()
            }
            val c = try {
                kotlinx.coroutines.withTimeout(6_000) { account.cuenta() }
            } catch (e: com.fitotv.data.AccountException) {
                if (e.code == 401) {
                    clearAccountData()
                    return Screen.Login
                }
                account.cached
            } catch (e: Exception) {
                account.cached
            }
            if (c != null) {
                applyCuenta(c)
                if (!c.acceso.ok) return Screen.NoAccess
                if (c.usuario.cambiarClave && !passwordLater) return Screen.NewPassword
            }
        }
        return afterAccount()
    }

    /**
     * La cuenta al día, sin hacer esperar al arranque: si el servidor dice que la sesión ya no vale,
     * se regresa a entrar; si se quitó el acceso, se avisa; si no, solo se actualizan listas y perfiles.
     */
    private suspend fun revisarCuentaPorDetras() {
        val c = try {
            kotlinx.coroutines.withTimeout(15_000) { account.cuenta() }
        } catch (e: com.fitotv.data.AccountException) {
            if (e.code == 401) {
                clearAccountData()
                replaceAll(Screen.Login)
            }
            return
        } catch (e: Exception) {
            return
        }
        applyCuenta(c)
        if (!c.acceso.ok && screen !is Screen.NoAccess) replaceAll(Screen.NoAccess)
    }

    /** La lista que se está leyendo de antemano mientras se elige perfil (su id y la tarea). */
    private var precarga: Pair<String, kotlinx.coroutines.Job>? = null

    /**
     * Mientras se ve la carga y «¿Quién va a ver?», se va leyendo de la memoria de la tele la lista del último perfil
     * que entró (casi siempre el que se vuelve a elegir). Antes se leía hasta elegir perfil y, con listas grandes,
     * la Fire TV se quedaba varios segundos con la ruedita.
     */
    private fun precargar() {
        if (precarga != null) return
        val d = data.value
        val ultimo = d.settings.lastProfileId?.let { pid -> d.profiles.firstOrNull { it.id == pid } } ?: return
        val mine = listsOf(d, ultimo.id)
        val lista = mine.firstOrNull { it.id == ultimo.activeListId } ?: mine.firstOrNull() ?: return
        val job = viewModelScope.launch {
            val t0 = android.os.SystemClock.elapsedRealtime()
            try {
                val raw = repo.channels(lista.id)
                // (y su biblioteca, con lo de ese perfil: si se elige otro, se arma otra al entrar)
                val kids = ultimo.kids
                val fuente = com.fitotv.data.FuenteCuenta.esFuente(lista)
                val delPortal = catalogoCanales(kids)
                val catV = catalogo?.version
                val l = withContext(kotlinx.coroutines.Dispatchers.Default) { Library.build(if (fuente) com.fitotv.data.Ids.limpiar(raw) else raw, kids, delPortal) }
                bibliotecaPrecargada = BibliotecaPrecargada(raw, kids, fuente, catV, l)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {}
            android.util.Log.i("SAGA-carga", "precarga: ${android.os.SystemClock.elapsedRealtime() - t0} ms")
        }
        precarga = lista.id to job
        precargaEnCurso = lista.id to job
    }

    /** La biblioteca que se armó de antemano (se usa si al entrar todo coincide: la misma lista leída, perfil infantil o no y catálogo). */
    private class BibliotecaPrecargada(val raw: List<Channel>, val kids: Boolean, val fuente: Boolean, val catVersion: Long?, val lib: Library)
    private var bibliotecaPrecargada: BibliotecaPrecargada? = null
    /** La precarga, para esperarla al entrar en vez de leer y armar todo dos veces al mismo tiempo. */
    private var precargaEnCurso: Pair<String, kotlinx.coroutines.Job>? = null

    /** Con la cuenta lista: elegir perfil (o crear el primero). */
    fun afterAccount(): Screen {
        // Versión con cuenta: la primera vez en esta tele, el tutorial (una sola vez).
        if (lanzamiento && !data.value.settings.tutorialVisto) return Screen.Tutorial
        val profiles = data.value.profiles
        return when {
            profiles.isEmpty() -> if (lanzamiento) Screen.CreateProfile(firstTime = true) else Screen.Tutorial
            profiles.size == 1 -> {
                startSession(profiles.first().id)
                Screen.Home
            }
            else -> {
                precargar()
                Screen.Profiles
            }
        }
    }

    /** Acaba de entrar (con usuario y contraseña o con el celular). */
    fun loggedIn(c: com.fitotv.data.Cuenta) {
        applyCuenta(c)
        replaceAll(
            when {
                !c.acceso.ok -> Screen.NoAccess
                c.usuario.cambiarClave && !passwordLater -> Screen.NewPassword
                else -> afterAccount()
            }
        )
    }

    /**
     * Pone en la tele lo que dice la cuenta: sus listas (las que le asignó Fito) y sus perfiles.
     * Las listas de la cuenta las ven todos los perfiles; cada perfil elige cuál está viendo.
     */
    private fun applyCuenta(c: com.fitotv.data.Cuenta) {
        cuenta = c
        if (!c.acceso.ok) return
        c.catalogo?.version?.let { v -> if (v != catalogo?.version) viewModelScope.launch { actualizarCatalogo(v) } }
        val before = data.value
        val wanted = c.listas.mapIndexed { i, l -> "s" + l.id to (l to i) }.toMap()
        // La fuente autenticada de la cuenta: una lista de usuario y contraseña que ven todos los perfiles.
        // Su id no cambia aunque Fito renueve la contraseña (favoritos y progreso siguen).
        val fuente = c.fuente
        val fuenteId = fuente?.let { "a" + it.id }
        val wantedIds = wanted.keys + listOfNotNull(fuenteId)
        val gone = before.playlists.filter { it.profileId == SHARED && it.id !in wantedIds }
        gone.forEach { repo.forget(it.id); epgRepo.forget(it.id) }
        val activeBefore = activeList(before)
        // Perfiles creados en la tele que el servidor todavía no tiene (sin internet): se suben.
        val serverIds = c.perfiles.map { it.id }.toSet()
        val toPush = before.profiles.filter { it.id !in serverIds }
        store.update { d ->
            val existing = d.playlists.associateBy { it.id }
            val shared = wanted.map { (id, pair) ->
                val (l, i) = pair
                val old = existing[id]
                old?.copy(name = l.nombre, url = l.url, addedAt = i + 1L, updatedAt = if (old.url != l.url) 0L else old.updatedAt)
                    ?: Playlist(id = id, profileId = SHARED, name = l.nombre, kind = ListKind.URL, url = l.url, addedAt = i + 1L)
            }
            val deFuente = fuente?.let { f ->
                val old = existing[fuenteId]
                // Otro servidor u otro usuario: se vuelve a bajar todo (y se reacomoda por nombre).
                val otra = old != null && (old.server != f.servidor || old.user != f.usuario)
                old?.copy(
                    name = f.nombre.ifBlank { old.name }, server = f.servidor, user = f.usuario, pass = "",
                    maxScreens = f.max, expiresAt = f.vence ?: old.expiresAt,
                    updatedAt = if (otra) 0L else old.updatedAt, vodUpdatedAt = if (otra) 0L else old.vodUpdatedAt,
                ) ?: Playlist(
                    id = fuenteId!!, profileId = SHARED, name = f.nombre.ifBlank { "Mi fuente" }, kind = ListKind.XTREAM,
                    server = f.servidor, user = f.usuario, pass = "", addedAt = 0L, maxScreens = f.max, expiresAt = f.vence ?: 0L,
                )
            }
            val local = d.profiles.associateBy { it.id }
            val profiles = c.perfiles.filterNot { it.borrado }.map { sp ->
                val lp = local[sp.id]
                Profile(
                    id = sp.id,
                    name = sp.nombre,
                    avatar = sp.avatar.ifEmpty { lp?.avatar ?: com.fitotv.data.AvatarId.entries.first().key },
                    kids = sp.infantil,
                    activeListId = (sp.listaId ?: lp?.activeListId)?.takeIf { it in wantedIds },
                    createdAt = sp.creado,
                )
            } + toPush
            val keepIds = profiles.map { it.id }.toSet()
            d.copy(
                playlists = d.playlists.filterNot { it.profileId == SHARED } + listOfNotNull(deFuente) + shared,
                profiles = profiles.sortedBy { it.createdAt },
                profileData = d.profileData.filterKeys { it in keepIds },
            )
        }
        toPush.forEach { pushProfile(it.id) }
        val pid = profileId
        if (pid != null && data.value.profiles.none { it.id == pid }) {
            // Borraron este perfil desde otra tele.
            profileId = null
            replaceAll(Screen.Profiles)
            return
        }
        val activeNow = activeList()
        val otraFuente = activeNow != null && (activeNow.url != activeBefore?.url || activeNow.server != activeBefore?.server || activeNow.user != activeBefore?.user)
        if (pid != null && (activeNow?.id != activeBefore?.id || otraFuente)) {
            viewModelScope.launch {
                loadActive()
                refreshActive(quietWhenSame = true)
            }
        }
    }

    /** Revisa la cuenta con el servidor (al volver a la app y cada 10 minutos). */
    fun syncAccount() {
        if (!lanzamiento || !account.loggedIn) return
        viewModelScope.launch {
            try {
                val c = account.cuenta()
                applyCuenta(c)
                if (!c.acceso.ok) showNoAccess()
                profileId?.let { pullData(it) }
            } catch (e: com.fitotv.data.AccountException) {
                if (e.code == 401) sessionClosed()
            } catch (e: Exception) {
                // Sin internet: sigue con lo que ya tenía.
            }
        }
    }

    private fun showNoAccess() {
        if (screen != Screen.NoAccess) replaceAll(Screen.NoAccess)
    }

    /** El servidor cerró la sesión de esta tele (Fito la cerró, cambió la contraseña o lo dio de baja). */
    private fun sessionClosed() {
        clearAccountData()
        replaceAll(Screen.Login)
        toast = Toast("Se cerró la sesión de esta tele", "Vuelve a entrar con tu usuario y contraseña.", warn = true)
    }

    fun logout() {
        viewModelScope.launch {
            profileId?.let { pid ->
                pushJobs.remove(pid)?.let { job ->
                    job.cancel()
                    pushData(pid)
                }
            }
            account.salir()
            clearAccountData()
            replaceAll(Screen.Login)
        }
    }

    /** Sin cuenta, la tele no guarda perfiles ni listas de nadie. */
    private fun clearAccountData() {
        terminarReproduccion()
        account.olvidar()
        profileId = null
        cuenta = null
        passwordLater = false
        data.value.playlists.filter { it.profileId == SHARED }.forEach { repo.forget(it.id); epgRepo.forget(it.id) }
        store.update { d ->
            d.copy(
                profiles = emptyList(),
                playlists = d.playlists.filterNot { it.profileId == SHARED },
                profileData = emptyMap(),
                settings = d.settings.copy(lastProfileId = null),
            )
        }
        viewModelScope.launch { applyChannels(emptyList()) }
    }

    private fun pushProfile(id: String) {
        if (!lanzamiento || !account.loggedIn) return
        val p = data.value.profiles.firstOrNull { it.id == id } ?: return
        viewModelScope.launch {
            try {
                account.guardarPerfil(p, System.currentTimeMillis())
            } catch (e: com.fitotv.data.AccountException) {
                if (e.code == 401) sessionClosed() else toast = Toast("No se guardó el perfil en tu cuenta", e.message ?: "", warn = true)
            } catch (e: Exception) {
                // Sin internet: se sube en la próxima revisión de la cuenta.
            }
        }
    }

    private val pushJobs = HashMap<String, kotlinx.coroutines.Job>()

    /** Favoritos, recientes y lo que dejó a medias suben a la cuenta unos segundos después de cambiar. */
    private fun schedulePush(pid: String) {
        if (!lanzamiento || !account.loggedIn) return
        pushJobs[pid]?.cancel()
        pushJobs[pid] = viewModelScope.launch {
            kotlinx.coroutines.delay(12_000)
            pushJobs.remove(pid)
            pushData(pid)
        }
    }

    /** Sube lo de este perfil a la cuenta (primero se mezcla con lo que ya tenga: ver [syncData]). */
    private suspend fun pushData(pid: String) = syncData(pid, push = true)

    /**
     * Sube ya lo que cambió (al salir del video, pausar, cambiar de perfil, cerrar sesión o mandar
     * la app a segundo plano), sin esperar los segundos de costumbre.
     */
    fun flushData(pid: String? = profileId) {
        if (pid == null || !lanzamiento || !account.loggedIn) return
        val pending = pushJobs.remove(pid) ?: return
        pending.cancel()
        viewModelScope.launch { pushData(pid) }
    }

    /** Trae lo que otra tele guardó de este perfil y lo mezcla con lo de aquí. */
    private suspend fun pullData(pid: String) = syncData(pid, push = false)

    /**
     * La guía de la Fuente que arma GitHub (ver EpgRepository.fuenteGithub): la tele la usa primero, solo con la
     * Fuente abierta (los canales de otra lista Xtream pueden tener el mismo número).
     */
    private var guiaFuenteGithub: Map<String, List<com.fitotv.data.Programme>> = emptyMap()

    private suspend fun cargarGuiaFuenteGithub(): Boolean {
        val codigo = cuenta?.fuente?.guia.orEmpty()
        if (codigo.isEmpty()) return false
        val m = withContext(Dispatchers.IO) { epgRepo.fuenteGithub(codigo) } ?: return false
        guiaFuenteGithub = m
        ponerGuiaFuenteGithub()
        return true
    }

    private fun ponerGuiaFuenteGithub() {
        val base = if (com.fitotv.data.FuenteCuenta.esFuente(activeList())) guiaFuenteGithub else emptyMap()
        com.fitotv.data.EpgRepository.fuenteGithub = sinCorregidos(base)
        publishEpg()
    }

    /** La guía de GitHub de cada canal que corregiste (por su clave de guía): la base si solo corriste la hora. */
    private var githubCorregidos: Map<String, List<Programme>> = emptyMap()

    /**
     * La guía de GitHub sin los canales que corregiste en «Corregir guía»: lo que elegiste en esta tele le gana,
     * al momento (antes no se veía hasta que GitHub lo incluía y la app volvía a bajar su guía).
     */
    private fun sinCorregidos(m: Map<String, List<Programme>>): Map<String, List<Programme>> {
        val fixes = activeList()?.guideFixes.orEmpty()
        if (fixes.isEmpty()) {
            githubCorregidos = emptyMap()
            com.fitotv.data.EpgRepository.elegidos = emptySet()
            return m
        }
        val quitar = HashSet<String>()
        val elegidos = HashSet<String>()
        val porClave = HashMap<String, List<Programme>>()
        for (ch in lib.live) {
            val key = com.fitotv.data.EpgRepository.storeKey(ch)
            if (key !in fixes) continue
            elegidos += ch.id
            val g = m[ch.id] ?: continue
            quitar += ch.id
            porClave.putIfAbsent(key, g)
        }
        githubCorregidos = porClave
        com.fitotv.data.EpgRepository.elegidos = elegidos
        return if (quitar.isEmpty()) m else m - quitar
    }

    /**
     * Lo de otra tele con el mismo perfil se mezcla con lo de aquí, elemento por elemento (gana lo más
     * nuevo de cada uno), antes de guardar y antes de subir: así ninguna tele borra lo que hizo la otra.
     * Se sube la mezcla si aquí había algo que la cuenta no tenía (o si se pidió subir y cambió algo).
     */
    private suspend fun syncData(pid: String, push: Boolean) {
        if (!lanzamiento || !account.loggedIn) return
        val got = runCatching { account.datos(pid) }.getOrNull() ?: return
        val (raw, at) = got
        val local = data.value.profileData[pid]
        val remote = raw?.let { runCatching { profileJson.decodeFromString(ProfileData.serializer(), it) }.getOrNull() }?.copy(updatedAt = at)
        // Si la cuenta trae algo que esta versión no entiende, no se pisa: se deja como está (así no se pierde
        // lo que guardó otra tele) y aquí se sigue con lo que ya se tenía.
        if (!raw.isNullOrBlank() && remote == null) return
        val now = System.currentTimeMillis()
        val base = remote ?: ProfileData()
        val merged = com.fitotv.data.PerfilMezcla.mezclar(base, local ?: ProfileData(), now)
        val traeAlgo = local != null && (remote == null || !com.fitotv.data.PerfilMezcla.mismoContenido(merged, com.fitotv.data.PerfilMezcla.mezclar(base, ProfileData(), now)))
        val result = if (traeAlgo) merged.copy(updatedAt = maxOf(now, at + 1)) else merged
        if (local == null || !com.fitotv.data.PerfilMezcla.mismoContenido(result, local) || result.updatedAt != local.updatedAt) {
            // Por si cambió algo aquí mientras llegaba la respuesta: también entra en la mezcla.
            store.update { d ->
                val cur = d.profileData[pid]
                d.copy(profileData = d.profileData + (pid to if (cur == null || cur == local) result else com.fitotv.data.PerfilMezcla.mezclar(result, cur, now)))
            }
        }
        if (traeAlgo || (push && remote == null && local != null)) {
            val up = data.value.profileData[pid] ?: return
            runCatching { account.guardarDatos(pid, profileJson.encodeToString(ProfileData.serializer(), up), up.updatedAt) }
        }
    }

    private var watchJob: kotlinx.coroutines.Job? = null

    /** Lo que está viendo esta tele (para "Viendo ahora" en el portal); null al salir del video. */
    fun watching(name: String?) {
        if (!lanzamiento || !account.loggedIn) return
        watchJob?.cancel()
        watchJob = viewModelScope.launch {
            if (name == null) {
                runCatching { account.viendo("") }
                return@launch
            }
            while (true) {
                try {
                    if (!account.viendo(name)) {
                        // Se le acabó el acceso mientras veía.
                        syncAccount()
                        return@launch
                    }
                } catch (e: com.fitotv.data.AccountException) {
                    if (e.code == 401) {
                        sessionClosed()
                        return@launch
                    }
                } catch (e: Exception) {
                    // sin internet: se vuelve a intentar
                }
                kotlinx.coroutines.delay(60_000)
            }
        }
    }

    init {
        if (lanzamiento) viewModelScope.launch {
            while (true) {
                kotlinx.coroutines.delay(10 * 60_000L)
                syncAccount()
            }
        }
        // La guía de la Fuente que arma GitHub (la misma del Roku): al abrir y cada 30 minutos.
        if (lanzamiento) viewModelScope.launch {
            while (true) {
                val ok = runCatching { cargarGuiaFuenteGithub() }.getOrDefault(false)
                // (si todavía no llega la cuenta o no se pudo bajar, se intenta otra vez en un minuto)
                kotlinx.coroutines.delay(if (ok) 30 * 60_000L else 60_000L)
            }
        }
        // Favoritos, recientes, «Sigue viendo» y «Mi lista» de otra tele (el Roku, otra onn): cada minuto
        // mientras FitoTV está en pantalla, para que lo de una tele salga pronto en la otra.
        if (lanzamiento) viewModelScope.launch {
            while (true) {
                kotlinx.coroutines.delay(60_000L)
                if (enPrimerPlano) profileId?.let { runCatching { pullData(it) } }
            }
        }
    }

    init {
        // Las reglas de conexiones siguen a la lista abierta: con límite de pantallas, sin vistas previas solas.
        viewModelScope.launch { data.collect { d -> com.fitotv.player.Conexiones.usar(activeList(d)) } }
    }

    // ----- Perfiles -----

    fun createProfile(name: String, avatar: String, kids: Boolean): String {
        val id = newId()
        store.update { d ->
            d.copy(profiles = d.profiles + Profile(id, name.trim().ifEmpty { "Yo" }, avatar, kids, createdAt = System.currentTimeMillis()))
        }
        pushProfile(id)
        return id
    }

    fun updateProfile(id: String, name: String, avatar: String, kids: Boolean) {
        store.update { d ->
            d.copy(profiles = d.profiles.map { if (it.id == id) it.copy(name = name.trim().ifEmpty { it.name }, avatar = avatar, kids = kids) else it })
        }
        pushProfile(id)
        if (id == profileId) viewModelScope.launch { loadActive() }
    }

    fun deleteProfile(id: String) {
        val owned = data.value.playlists.filter { it.profileId == id }
        owned.forEach { repo.forget(it.id); epgRepo.forget(it.id) }
        store.update { d ->
            d.copy(
                profiles = d.profiles.filterNot { it.id == id },
                playlists = d.playlists.filterNot { it.profileId == id },
                profileData = d.profileData - id,
                settings = if (d.settings.lastProfileId == id) d.settings.copy(lastProfileId = null) else d.settings,
            )
        }
        if (profileId == id) profileId = null
        if (lanzamiento && account.loggedIn) viewModelScope.launch { runCatching { account.borrarPerfil(id) } }
    }

    fun finishOnboarding() {
        store.update { it.copy(settings = it.settings.copy(onboarded = true)) }
    }

    /** Versión con cuenta: el tutorial ya se vio (o se saltó); sigue a elegir o crear perfil. */
    fun finishTutorial() {
        store.update { it.copy(settings = it.settings.copy(tutorialVisto = true)) }
        replaceAll(afterAccount())
    }

    /** Terminó (o saltó) el recorrido de la app: no vuelve a salir solo en esta tele. */
    fun terminarRecorrido() {
        store.update { it.copy(settings = it.settings.copy(recorridoVisto = true)) }
        if (screen is Screen.Recorrido) back()
    }

    fun setAnimations(on: Boolean) {
        store.update { it.copy(settings = it.settings.copy(animations = on)) }
    }

    fun setSound(on: Boolean) {
        sounds.enabled = on
        store.update { it.copy(settings = it.settings.copy(sound = on)) }
        sounds.play(if (on) Sfx.ON else Sfx.OFF)
    }

    // ----- Listas -----

    /** Revisa y guarda una lista nueva. Devuelve cuántos canales trae o el motivo del error. */
    suspend fun addList(pid: String, paired: PairedList): Result<Int> {
        val p = Playlist(
            id = newId(),
            profileId = pid,
            name = paired.name.trim().ifEmpty { "Mi lista" },
            kind = paired.kind,
            url = paired.url.trim(),
            server = paired.server.trim(),
            user = paired.user.trim(),
            pass = paired.pass,
            addedAt = System.currentTimeMillis(),
        )
        return try {
            if (p.kind == ListKind.FILE) {
                withContext(Dispatchers.IO) { store.listFile(p.id).writeText(paired.fileText.orEmpty()) }
            }
            val result = repo.fetch(p)
            if (result.channels.isEmpty()) throw IOException("La lista no trae canales. Revisa que sea una lista M3U.")
            store.update { d ->
                d.copy(
                    playlists = d.playlists + p,
                    profiles = d.profiles.map { if (it.id == pid) it.copy(activeListId = p.id) else it },
                )
            }
            repo.commit(p, result)
            if (pid == profileId) {
                loadActive()
                refreshEpgInBackground(p.id)
            }
            Result.success(result.channels.size)
        } catch (e: Exception) {
            withContext(Dispatchers.IO) { store.listFile(p.id).delete() }
            Result.failure(e)
        }
    }

    private fun refreshEpgInBackground(listId: String) {
        viewModelScope.launch {
            val p = data.value.playlists.firstOrNull { it.id == listId } ?: return@launch
            updateEpg(p, repo.channels(listId))
        }
    }

    fun setActiveList(listId: String) {
        val pid = profileId ?: return
        store.update { d -> d.copy(profiles = d.profiles.map { if (it.id == pid) it.copy(activeListId = listId) else it }) }
        pushProfile(pid)
        viewModelScope.launch {
            loadActive()
            refreshActive(quietWhenSame = true)
        }
    }

    fun removeList(listId: String) {
        repo.forget(listId)
        epgRepo.forget(listId)
        store.update { d ->
            d.copy(
                playlists = d.playlists.filterNot { it.id == listId },
                profiles = d.profiles.map { if (it.activeListId == listId) it.copy(activeListId = null) else it },
            )
        }
        viewModelScope.launch { loadActive() }
    }

    // ----- Recientes y favoritos -----

    private fun updateProfileData(transform: (ProfileData) -> ProfileData) {
        val pid = profileId ?: return
        val now = System.currentTimeMillis()
        store.update { d -> d.copy(profileData = d.profileData + (pid to transform(d.profileData[pid] ?: ProfileData()).copy(updatedAt = now))) }
        schedulePush(pid)
    }

    /**
     * Para «Mi cuenta» en el portal: el título y la portada de lo que no es del catálogo del portal (de un
     * episodio, los de su serie). La portada es la del proveedor o, si no trae, la de TMDB; nunca una dirección
     * que lleve el usuario o la contraseña de la lista.
     */
    private fun nombreImagen(ch: Channel): Pair<String, String> {
        if (com.fitotv.data.CatalogoFito.esDelCatalogo(ch)) return "" to ""
        val episodio = ch.kind == ContentKind.SERIES && !ch.isShow
        val show = if (episodio) lib.shows.items.firstOrNull { it.seriesId.isNotEmpty() && it.seriesId == ch.seriesId } else null
        val nombre = (if (episodio) show?.name ?: com.fitotv.ui.screens.showNameOf(this, ch) else ch.name).trim().take(120)
        val base = show ?: ch
        val imagen = listOf(base.logo, ch.logo).firstOrNull { it.isNotBlank() && imagenSegura(it) }
            ?: extras[base.id]?.poster?.takeIf { it.isNotBlank() }?.let { tamTmdb(it, 500) }
            ?: ""
        return nombre to imagen
    }

    /** Una portada que se puede guardar en la cuenta: http(s) y sin el usuario ni la contraseña de la lista. */
    private fun imagenSegura(url: String): Boolean {
        if (url.length > 600 || !(url.startsWith("https://") || url.startsWith("http://"))) return false
        val u = url.lowercase()
        if ("username=" in u || "password=" in u || "token=" in u) return false
        val l = activeList() ?: return true
        val desdeUrl = com.fitotv.data.XtreamApi.credsFromUrl(l.url)
        val secretos = listOfNotNull(l.user, l.pass, desdeUrl?.user, desdeUrl?.pass).filter { it.length >= 3 }
        return secretos.none { it in url }
    }

    fun recordRecent(channel: Channel, positionMs: Long = 0, durationMs: Long = 0, siguiente: Channel? = null) {
        // Películas y series del portal: no dependen de la lista abierta.
        val listId = if (com.fitotv.data.CatalogoFito.esDelCatalogo(channel)) com.fitotv.data.CatalogoFito.LISTA else activeList()?.id ?: return
        // Los episodios de Xtream no están en la lista guardada: se guarda una copia para "Continuar viendo".
        val snap = if (lib.byId[channel.id] == null) channel else null
        val (nombre, imagen) = nombreImagen(channel)
        val item = RecentItem(channel.id, listId, channel.kind, System.currentTimeMillis(), positionMs, durationMs, snap, nombre, imagen)
        updateProfileData { pd ->
            // Si ya casi terminó una película o episodio, sale de "Continuar viendo" y queda como visto
            // (así otra tele con el mismo perfil tampoco lo muestra a medias).
            val finished = channel.kind != ContentKind.LIVE && durationMs > 0 && positionMs > durationMs * 0.95
            val rest = pd.recents.filterNot { it.channelId == channel.id && it.listId == listId }
            // Terminaste un episodio: el siguiente queda en «Sigue viendo» (sin empezar) aunque todavía no lo abras.
            val sig = siguiente?.takeIf { finished && it.id != channel.id }?.let { nx ->
                val (n2, i2) = nombreImagen(nx)
                RecentItem(nx.id, listId, nx.kind, item.at + 1, 0, 0, if (lib.byId[nx.id] == null) nx else null, n2, i2)
            }
            if (finished) pd.copy(
                recents = (listOfNotNull(sig) + rest.filterNot { r -> sig != null && r.channelId == sig.channelId && r.listId == listId }).take(com.fitotv.data.PerfilMezcla.MAX_RECIENTES),
                vistos = pd.vistos + (com.fitotv.data.PerfilMezcla.clave(listId, channel.id) to item.at),
            )
            else pd.copy(recents = (listOf(item) + rest).take(com.fitotv.data.PerfilMezcla.MAX_RECIENTES))
        }
        if (channel.kind != ContentKind.LIVE) contarParaTop(channel, positionMs, durationMs)
    }

    // ---- Top 10 en FitoTV ----

    /** El Top 10 de esta tele: los primeros 10 del portal que hay en la lista (vacío si no hay ninguno). */
    var topPeliculas by mutableStateOf<List<com.fitotv.data.TopDiez.Puesto>>(emptyList())
        private set
    var topSeries by mutableStateOf<List<com.fitotv.data.TopDiez.Puesto>>(emptyList())
        private set
    private var topDiez: com.fitotv.data.TopDiez.Lista? = null
    private var topBajado = 0L
    private var topTrabajo: kotlinx.coroutines.Job? = null
    private val topPrefs by lazy { getApplication<Application>().getSharedPreferences("top10", android.content.Context.MODE_PRIVATE) }
    private val topJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

    /** Lo que ya se contó hoy (perfil, título): cada uno se avisa una vez al día. */
    private val topContados = HashSet<String>()
    private var topContadosDia = 0L

    /**
     * Baja el Top del portal (como mucho cada hora; el portal lo calcula una vez en la mañana). Mientras
     * llega se usa el que se guardó la vez pasada, así las filas salen desde que abres.
     */
    fun cargarTop10() {
        if (!lanzamiento || account.cached == null) return
        if (topDiez == null) {
            topPrefs.getString("lista", null)?.let { s ->
                runCatching { topJson.decodeFromString(com.fitotv.data.TopDiez.Lista.serializer(), s) }.getOrNull()?.let {
                    topDiez = it
                    acomodarTop10()
                }
            }
        }
        val ahora = System.currentTimeMillis()
        if (ahora - topBajado < 60 * 60_000L) return
        topBajado = ahora
        viewModelScope.launch {
            val r = runCatching { withContext(Dispatchers.IO) { account.top10() } }.getOrNull()
            if (r == null) {
                topBajado = 0L   // sin internet un momento: se vuelve a pedir la próxima vez
                return@launch
            }
            if (r.calculado == topDiez?.calculado) return@launch
            topDiez = r
            withContext(Dispatchers.IO) { topPrefs.edit().putString("lista", topJson.encodeToString(com.fitotv.data.TopDiez.Lista.serializer(), r)).apply() }
            acomodarTop10()
        }
    }

    /** Busca en la lista abierta los títulos del Top (fuera de la pantalla: las listas grandes traen miles). */
    private fun acomodarTop10() {
        val top = topDiez ?: return
        val l = lib
        // El número de TMDB que trae el proveedor o que ya encontró el portal.
        val porExtras = extras.toMap()
        val porDetalle = vodDetails.toMap()
        topTrabajo?.cancel()
        topTrabajo = viewModelScope.launch {
            val (p, s) = withContext(Dispatchers.Default) {
                fun tmdbDe(c: Channel): Long = c.tmdb.toLongOrNull() ?: porExtras[c.id]?.tmdb?.takeIf { it > 0 } ?: porDetalle[c.id]?.tmdb?.toLongOrNull() ?: 0L
                com.fitotv.data.TopDiez.enLista(top.peliculas, l.movies.items, ::tmdbDe) to
                    com.fitotv.data.TopDiez.enLista(top.series, l.shows.items, ::tmdbDe)
            }
            if (lib !== l) return@launch
            topPeliculas = p
            topSeries = s
            // Fotos, logos y datos de los diez, para que estén cuando llegues a la fila.
            (p + s).forEach { quiereExtras(it.ch) }
        }
    }

    /**
     * Un perfil vio un rato una película o un episodio (10 minutos, o la mitad si dura menos de 20): se
     * le avisa al portal para el Top 10. De una serie cuenta la serie, no el episodio.
     */
    private fun contarParaTop(ch: Channel, positionMs: Long, durationMs: Long) {
        if (!lanzamiento || account.cached == null) return
        val pid = profileId ?: return
        val minimo = if (durationMs in 1 until 20 * 60_000L) durationMs / 2 else 10 * 60_000L
        if (positionMs < minimo) return
        val serie = ch.kind == ContentKind.SERIES
        val show = if (serie) lib.shows.items.firstOrNull { it.seriesId.isNotEmpty() && it.seriesId == ch.seriesId } else null
        val nombre = when {
            !serie -> ch.name
            show != null -> show.name
            else -> com.fitotv.ui.screens.showNameOf(this, ch)
        }.trim()
        if (nombre.length < 2) return
        val base = show ?: ch
        val anio = if (serie && show == null) "" else base.anio
        val tmdb = base.tmdb.ifEmpty { extras[base.id]?.tmdb?.takeIf { it > 0 }?.toString() ?: vodDetails[base.id]?.tmdb.orEmpty() }
        val dia = System.currentTimeMillis() / 86_400_000L
        if (dia != topContadosDia) {
            topContados.clear()
            topContadosDia = dia
        }
        if (!topContados.add("$pid|$serie|$nombre")) return
        viewModelScope.launch {
            val ok = runCatching { withContext(Dispatchers.IO) { account.topVisto(pid, if (serie) "serie" else "peli", nombre, anio, tmdb) } }.isSuccess
            if (!ok) topContados.remove("$pid|$serie|$nombre")   // se vuelve a intentar en el siguiente guardado
        }
    }

    // ---- Créditos: cuánto antes del final sale «Siguiente episodio», por serie ----
    private val creditosPrefs by lazy { getApplication<Application>().getSharedPreferences("creditos", android.content.Context.MODE_PRIVATE) }

    /**
     * Cuántos ms antes del final empiezan los créditos de esta serie: lo aprendido (cuando le diste
     * «Siguiente» antes, o quitaste el aviso porque todavía no terminaba) o, si no, una estimación
     * por la duración del episodio: entre 40 s y 90 s (el 3.5 %).
     */
    fun creditosAntes(serie: String, duracionMs: Long): Long {
        val aprendido = creditosPrefs.getLong(serie, -1L)
        if (aprendido in 15_000L..900_000L) return aprendido
        // Sin aprender todavía: el aviso lo pone la detección de créditos (la imagen pasa a letras sobre
        // negro); esto es solo por si no se detectan (créditos encima de una escena).
        return (duracionMs * 0.02).toLong().coerceIn(25_000L, 45_000L)
    }

    /** Aprende cuándo empiezan los créditos de una serie (se guarda en esta tele). */
    fun aprenderCreditos(serie: String, msAntesDelFinal: Long) {
        if (serie.isBlank() || msAntesDelFinal !in 15_000L..900_000L) return
        creditosPrefs.edit().putLong(serie, msAntesDelFinal).apply()
    }

    fun recents(kindLive: Boolean): List<Pair<Channel, RecentItem>> {
        val listId = activeList()?.id
        if (listId == null && kindLive) return emptyList()
        val todos = profileData().recents.asSequence()
            .filter { (it.listId == listId || (!kindLive && it.listId == com.fitotv.data.CatalogoFito.LISTA)) && (it.kind == ContentKind.LIVE) == kindLive }
            .mapNotNull { r ->
                val ch = lib.byId[r.channelId] ?: r.snapshot?.also { extra[it.id] = it }
                ch?.let { it to r }
            }
        return (if (kindLive) todos else unoPorSerie(todos)).take(12).toList()
    }

    /** La serie de un episodio en «Sigue viendo» (null si no es un episodio). */
    private fun serieDeSigue(ch: Channel): String? =
        if (ch.kind == ContentKind.SERIES && !ch.isShow) ch.seriesId.ifEmpty { "t:" + ch.group } else null

    /**
     * «Sigue viendo»: de cada serie, solo su episodio más adelantado (temporada y episodio), en el lugar de lo
     * último que se vio de ella. Igual en el Roku.
     */
    private fun unoPorSerie(lst: Sequence<Pair<Channel, RecentItem>>): Sequence<Pair<Channel, RecentItem>> {
        val todos = lst.toList()
        val mejor = HashMap<String, Pair<Channel, RecentItem>>()
        for (p in todos) {
            val s = serieDeSigue(p.first) ?: continue
            val o = mejor[s]
            if (o == null || p.first.season * 10000 + p.first.episode > o.first.season * 10000 + o.first.episode) mejor[s] = p
        }
        val usadas = HashSet<String>()
        return todos.asSequence().mapNotNull { p ->
            val s = serieDeSigue(p.first)
            when {
                s == null -> p
                usadas.add(s) -> mejor[s]
                else -> null
            }
        }
    }

    /** Lo que se pidió quitar de «Sigue viendo» (OK sostenido en su tarjeta); se confirma en Root. */
    var quitarSigue by mutableStateOf<Channel?>(null)

    /**
     * Quita de «Sigue viendo» una película o, de una serie, todos sus episodios a medias; queda anotado en
     * «quitados» para que la cuenta y las otras teles (también el Roku) no lo regresen.
     */
    fun quitarDeSigue(ch: Channel) {
        val listId = activeList()?.id
        val now = System.currentTimeMillis()
        val serie = serieDeSigue(ch)
        updateProfileData { pd ->
            val gone = pd.recents.filter { r ->
                r.kind != ContentKind.LIVE && (r.listId == listId || r.listId == com.fitotv.data.CatalogoFito.LISTA) &&
                    (r.channelId == ch.id || (serie != null && (lib.byId[r.channelId] ?: r.snapshot)?.let { serieDeSigue(it) } == serie))
            }
            pd.copy(
                recents = pd.recents - gone.toSet(),
                quitados = pd.quitados + gone.map { com.fitotv.data.PerfilMezcla.quitadoReciente(it.listId, it.channelId) to now },
            )
        }
    }

    /** Todos los canales que viste en esta lista, del más reciente al más viejo. */
    fun liveHistory(limit: Int = 40): List<Pair<Channel, RecentItem>> {
        val list = activeList() ?: return emptyList()
        return profileData().recents.asSequence()
            .filter { it.listId == list.id && it.kind == ContentKind.LIVE }
            .mapNotNull { r -> lib.byId[r.channelId]?.let { it to r } }
            .take(limit)
            .toList()
    }

    /** Quita un canal de "Viste hace poco" y de Recientes. */
    fun removeRecent(channelId: String) {
        val listId = activeList()?.id
        val now = System.currentTimeMillis()
        updateProfileData { pd ->
            val gone = pd.recents.filter { it.channelId == channelId && (it.listId == listId || it.listId == com.fitotv.data.CatalogoFito.LISTA) }
            pd.copy(
                recents = pd.recents - gone.toSet(),
                quitados = pd.quitados + gone.map { com.fitotv.data.PerfilMezcla.quitadoReciente(it.listId, it.channelId) to now },
            )
        }
        com.fitotv.player.Frames.forget(getApplication(), channelId)
    }

    fun isFavorite(channelId: String): Boolean = channelId in profileData().favorites

    fun toggleFavorite(channelId: String) {
        val now = System.currentTimeMillis()
        updateProfileData { pd ->
            if (channelId in pd.favorites) pd.copy(
                favorites = pd.favorites - channelId,
                favAt = pd.favAt - channelId,
                quitados = pd.quitados + (com.fitotv.data.PerfilMezcla.quitadoFavorito(channelId) to now),
            ) else pd.copy(favorites = listOf(channelId) + pd.favorites, favAt = pd.favAt + (channelId to now))
        }
    }

    // ----- Etiquetas en las portadas (las pone Fito en el portal) -----

    private var etiquetasCache: Pair<com.fitotv.data.Catalogo, Map<String, com.fitotv.data.CatalogoFito.Etiqueta>>? = null

    /** «Recién agregado», «Nuevo episodio» y la calidad de una película o serie del portal (null si no tiene). */
    fun etiquetaDe(ch: Channel): com.fitotv.data.EtiquetaPortada? {
        val c = catalogo
        if (c != null) {
            val map = etiquetasCache?.takeIf { it.first === c }?.second
                ?: com.fitotv.data.CatalogoFito.etiquetas(c).also { etiquetasCache = c to it }
            map[ch.id]?.ahora(System.currentTimeMillis() / 1000)?.let { return it }
        }
        return etiquetaDelProveedor(ch)
    }

    /**
     * Películas y series de la Fuente Autorizada (o de cualquier cuenta de usuario y contraseña): la
     * etiqueta sale sola con la fecha en que el proveedor la subió (las series, su último episodio) y,
     * si el portal la encontró en TMDB, con su fecha de estreno y su último episodio:
     * - película subida hace 14 días o menos: «Estreno» si se estrenó hace menos de 6 meses; si no, «Recién agregada».
     * - serie con algo subido hace 14 días o menos: «Nueva serie» si empezó hace menos de 6 meses (primera
     *   temporada); «Recién agregada» si su último episodio salió hace más de 2 meses (la subieron completa).
     * - serie con un episodio subido hace 7 días o menos: «Nueva temporada» si es el primero de una
     *   temporada nueva; si no, «Nuevo episodio».
     * La calidad, de su nombre o grupo.
     */
    private fun etiquetaDelProveedor(ch: Channel): com.fitotv.data.EtiquetaPortada? {
        if (!ch.id.startsWith("xm") && !ch.id.startsWith("xs")) return null
        val ahora = System.currentTimeMillis() / 1000
        val serie = ch.kind == ContentKind.SERIES
        val hace = if (ch.added > 0 && ch.added <= ahora + 86_400L) (ahora - ch.added) / 86_400L else null
        val e = extras[ch.id]
        val estreno = com.fitotv.data.Tmdb.diasDesde(e?.estreno, ahora)
        val cinta = when {
            hace == null || hace > 14 -> null
            !serie -> if (estreno != null && estreno in -30..183) "Estreno" else "Recién agregada"
            else -> {
                val ep = com.fitotv.data.Tmdb.diasDesde(e?.epFecha, ahora)
                when {
                    estreno != null && estreno in -30..183 && (e?.temporada ?: 0) <= 1 -> "Nueva serie"
                    ep != null && ep > 60 -> "Recién agregada"
                    hace > 7 -> null
                    e != null && e.episodio == 1 && e.temporada > 1 && ep != null && ep <= 30 -> "Nueva temporada"
                    else -> "Nuevo episodio"
                }
            }
        }
        val calidad = calidadDe(ch.name + " " + ch.group)
        if (cinta == null && calidad == null) return null
        return com.fitotv.data.EtiquetaPortada(cinta, serie && cinta != null, calidad)
    }

    private val reg4k = Regex("(?i)(^|[^a-z0-9])(4k|uhd|2160p?)([^a-z0-9]|$)")
    private val regHd = Regex("(?i)(^|[^a-z0-9])(fhd|full ?hd|1080p?|hd)([^a-z0-9]|$)")
    private fun calidadDe(texto: String): String? = when {
        reg4k.containsMatchIn(texto) -> "4K"
        regHd.containsMatchIn(texto) -> "HD"
        else -> null
    }

    // ----- Las teles le avisan al portal si algo se ve bien (o si su servidor falla) -----

    /** Cuándo avisó esta tele por última vez de cada cosa (así avisa como mucho cada pocas horas). */
    private val avisosSenal = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /** Qué es para el portal: un canal de una lista de la cuenta, o una película o episodio del portal. */
    private fun senalPortal(ch: Channel): Triple<String, String?, String>? {
        val url = ch.url.trim().takeIf { it.startsWith("http", ignoreCase = true) } ?: return null
        com.fitotv.data.CatalogoFito.portalDe(ch, catalogo)?.let { (tipo, id) -> return Triple(tipo, id, url) }
        // Canales: solo los de las listas que da la cuenta (el portal los reconoce por su dirección).
        val abierta = activeList()
        if (ch.kind == ContentKind.LIVE && abierta?.profileId == SHARED && !com.fitotv.data.FuenteCuenta.esFuente(abierta)) return Triple("canal", null, url)
        return null
    }

    /**
     * La tele vio bien [ch] unos segundos ([ok]) o su servidor contestó con error [codigo] (404, 403…).
     * Se le avisa al portal para que Fito sepa si el link sirve aunque el portal no lo pueda revisar.
     * Sin internet o con un error de la casa (sin código del servidor) no se avisa nada.
     */
    fun avisarSenal(ch: Channel, ok: Boolean, codigo: Int? = null) {
        if (!lanzamiento || !account.loggedIn) return
        if (!ok && (codigo == null || codigo !in 400..599 || codigo == 429)) return
        val (tipo, id, url) = senalPortal(ch) ?: return
        val cosa = tipo + ":" + (id ?: url)
        val key = (if (ok) "ok:" else "mal:") + cosa
        val now = android.os.SystemClock.elapsedRealtime()
        val last = avisosSenal[key]
        if (last != null && now - last < (if (ok) 6 * 3_600_000L else 3_600_000L)) return
        avisosSenal[key] = now
        // Si cambió (falló y luego se vio, o al revés), el aviso contrario vuelve a valer.
        avisosSenal.remove((if (ok) "mal:" else "ok:") + cosa)
        viewModelScope.launch {
            runCatching { account.senal(tipo, id, url, ok, codigo) }
                .onSuccess { android.util.Log.i("FitoSenal", "aviso al portal: $tipo ${if (ok) "se ve" else "falló ($codigo)"}") }
                .onFailure { avisosSenal.remove(key) } // sin internet: se intenta la próxima vez
        }
    }

    // ----- Mi lista -----

    /** La lista a la que pertenece una película o serie (las del portal no dependen de la lista abierta). */
    private fun listaDe(ch: Channel): String? =
        if (com.fitotv.data.CatalogoFito.esDelCatalogo(ch)) com.fitotv.data.CatalogoFito.LISTA else activeList()?.id

    fun enMiLista(ch: Channel, pd: ProfileData = profileData()): Boolean {
        val listId = listaDe(ch) ?: return false
        return pd.miLista.any { it.channelId == ch.id && it.listId == listId }
    }

    /** Agrega o quita de «Mi lista». Devuelve true si quedó guardada. */
    fun toggleMiLista(ch: Channel): Boolean {
        val listId = listaDe(ch) ?: return false
        val ya = enMiLista(ch)
        updateProfileData { pd ->
            val rest = pd.miLista.filterNot { it.channelId == ch.id && it.listId == listId }
            val now = System.currentTimeMillis()
            if (ya) pd.copy(miLista = rest, quitados = pd.quitados + (com.fitotv.data.PerfilMezcla.quitadoMiLista(listId, ch.id) to now))
            else {
                val (nombre, imagen) = nombreImagen(ch)
                pd.copy(miLista = (listOf(com.fitotv.data.MiListaItem(ch.id, listId, ch.kind, now, nombre, imagen)) + rest).take(com.fitotv.data.PerfilMezcla.MAX_MI_LISTA))
            }
        }
        return !ya
    }

    /**
     * Lo guardado en «Mi lista» que sigue disponible: lo de la lista abierta y lo del portal. Lo que
     * Fito borra o apaga en el portal (o que el proveedor quita) ya no está en la biblioteca y no sale.
     */
    fun miLista(pd: ProfileData = profileData()): List<Channel> {
        val listId = activeList()?.id
        return pd.miLista.asSequence()
            .filter { it.listId == listId || it.listId == com.fitotv.data.CatalogoFito.LISTA }
            .mapNotNull { lib.byId[it.channelId] }
            .distinctBy { it.id }
            .toList()
    }

    /** «Película · 2019» o «Serie · 2 temporadas» (con lo que se sepa). */
    fun miListaSub(ch: Channel): String {
        val c = catalogo
        val det = vodDetails[ch.id]
        return if (ch.isShow) {
            val n = if (c != null && com.fitotv.data.CatalogoFito.esSerie(ch)) {
                c.series.firstOrNull { it.id == com.fitotv.data.CatalogoFito.serieId(ch) }?.temporadas ?: 0
            } else det?.seasons ?: 0
            if (n > 0) "Serie · " + (if (n == 1) "1 temporada" else "$n temporadas") else "Serie"
        } else {
            val year = det?.year?.takeIf { it.isNotBlank() } ?: c?.let { com.fitotv.data.CatalogoFito.detallesPelicula(it, ch)?.year }.orEmpty()
            if (year.isNotBlank()) "Película · $year" else "Película"
        }
    }

    fun play(channel: Channel, zap: List<Channel>, fromStart: Boolean = false) {
        val resume = if (channel.kind == ContentKind.LIVE || fromStart) 0L else
            profileData().recents.firstOrNull { it.channelId == channel.id }?.positionMs ?: 0L
        if (channel.kind == ContentKind.LIVE) recordRecent(channel)
        go(Screen.Player(channel.id, zap.map { it.id }, resume))
    }

    suspend fun search(query: String, kind: ContentKind? = null): List<Channel> {
        val l = lib
        return withContext(Dispatchers.Default) { l.search(query, kind = kind) }
    }

    // ----- Cuenta del proveedor -----

    /** Vuelve a preguntar al proveedor el vencimiento y las pantallas (al abrir Ajustes, máximo cada hora). */
    fun refreshAccount(force: Boolean = false) {
        val list = activeList() ?: return
        if (repo.credsOf(list) == null) return
        if (!force && System.currentTimeMillis() - list.accountCheckedAt < 3600_000L) return
        viewModelScope.launch {
            repo.account(list)
            reportarFuente(list.id, force = true)
        }
    }

    fun hasAccountInfo(list: Playlist): Boolean = repo.credsOf(list) != null

    /**
     * Cuando el proveedor no deja abrir un video: ¿la cuenta sigue activa? Una sola pregunta ligera a la
     * cuenta (no abre video). null si no se pudo saber.
     */
    suspend fun cuentaActiva(): Boolean? {
        val list = activeList() ?: return null
        val info = repo.account(list) ?: return null
        val vencida = info.expiresAt > 0 && info.expiresAt < System.currentTimeMillis()
        return !vencida && (info.status.isBlank() || info.status.equals("Active", ignoreCase = true))
    }

    // ----- Editar una lista -----

    /**
     * Guarda los cambios de una lista. Si solo cambia el nombre se guarda al instante; si cambian el
     * enlace o los datos de la cuenta, primero se revisa que abra y luego se reemplaza.
     */
    suspend fun editList(listId: String, paired: PairedList): Result<Int> {
        val old = data.value.playlists.firstOrNull { it.id == listId } ?: return Result.failure(IOException("Esa lista ya no existe"))
        val name = paired.name.trim().ifEmpty { old.name }
        val updated = old.copy(
            name = name,
            kind = paired.kind,
            url = if (paired.kind == ListKind.URL) paired.url.trim() else "",
            server = if (paired.kind == ListKind.XTREAM) paired.server.trim() else "",
            user = if (paired.kind == ListKind.XTREAM) paired.user.trim() else "",
            pass = if (paired.kind == ListKind.XTREAM) paired.pass.ifEmpty { old.pass } else "",
            epgUrl = if (paired.kind == old.kind && paired.url.trim() == old.url && paired.server.trim() == old.server) old.epgUrl else "",
        )
        val sameSource = updated.kind == old.kind && updated.url == old.url && updated.server == old.server &&
            updated.user == old.user && updated.pass == old.pass
        if (sameSource || old.kind == ListKind.FILE && paired.kind == ListKind.FILE) {
            store.update { d -> d.copy(playlists = d.playlists.map { if (it.id == listId) it.copy(name = name) else it }) }
            return Result.success(old.channelCount)
        }
        return try {
            val before = repo.channels(listId)
            val result = repo.fetch(updated)
            if (result.channels.isEmpty()) throw IOException("La lista no trae canales. Revisa los datos.")
            store.update { d -> d.copy(playlists = d.playlists.map { if (it.id == listId) updated.copy(lastError = null) else it }) }
            repo.commit(updated, result)
            val remap = HashMap<String, String>()
            // Mismo canal con otro id (por ejemplo, de enlace a usuario y contraseña): favoritos y recientes siguen.
            val newIds = result.channels.mapTo(HashSet()) { it.id }
            val byKey = HashMap<String, String>()
            result.channels.forEach { c -> streamKey(c)?.let { byKey.putIfAbsent(it, c.id) } }
            before.forEach { o -> if (o.id !in newIds) streamKey(o)?.let { byKey[it] }?.let { remap[o.id] = it } }
            if (remap.isNotEmpty()) keepFavoritesAndRecents(listId, remap)
            if (activeList()?.id == listId) {
                loadActive()
                refreshEpgInBackground(listId)
            }
            Result.success(result.channels.size)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun streamKey(c: Channel): String? {
        val last = c.url.substringBefore('?').substringAfterLast('/').substringBefore('.')
        if (last.isEmpty() || !last.all { it.isDigit() }) return null
        return c.kind.name + ":" + last
    }

    // ----- Reproducciones de la fuente de la cuenta -----

    /** ¿Sale de la fuente de la cuenta? (las películas y series del portal y las listas M3U no cuentan). */
    fun esDeLaFuente(ch: Channel?): Boolean =
        lanzamiento && ch != null && !com.fitotv.data.CatalogoFito.esDelCatalogo(ch) && com.fitotv.data.FuenteCuenta.deLaFuente(ch.url)

    private val reproMutex = kotlinx.coroutines.sync.Mutex()
    private var latidoJob: kotlinx.coroutines.Job? = null

    /**
     * Antes de abrir algo de la fuente: ¿hay lugar en la cuenta? Sin internet o con el portal caído se deja
     * ver (la fuente sigue decidiendo). Si la sesión se cerró o se acabó el acceso, se dice eso.
     */
    suspend fun pedirReproduccion(ch: Channel): com.fitotv.data.Reproduccion {
        if (!esDeLaFuente(ch) || !account.loggedIn) return com.fitotv.data.Reproduccion.Si
        return reproMutex.withLock {
            try {
                account.reproduccion("iniciar", ch.name, profileId).also {
                    android.util.Log.i("FitoConexiones", "portal: " + if (it is com.fitotv.data.Reproduccion.Lleno) "sin lugar (${it.viendo.size} teles viendo)" else "hay lugar")
                }
            } catch (e: com.fitotv.data.AccountException) {
                when (e.code) {
                    401 -> sessionClosed()
                    403 -> syncAccount()
                }
                com.fitotv.data.Reproduccion.Si
            } catch (e: Exception) {
                android.util.Log.i("FitoConexiones", "portal: sin respuesta, se deja abrir")
                com.fitotv.data.Reproduccion.Si
            }
        }
    }

    /**
     * La vista previa con OK (Fuente) también ocupa una pantalla de la cuenta: se aparta en el portal antes
     * de conectarla. Si la cuenta ya está llena, se avisa y no se enciende.
     */
    suspend fun ocuparParaPrevia(ch: Channel): Boolean {
        val r = pedirReproduccion(ch)
        if (r is com.fitotv.data.Reproduccion.Lleno) {
            toast = Toast(
                "Tu cuenta ya está ocupada",
                r.viendo.firstOrNull()?.nombre?.takeIf { it.isNotBlank() }?.let { "Se está viendo en $it." } ?: r.mensaje,
                warn = true,
            )
            return false
        }
        latidos(ch)
        return true
    }

    /** Mientras se ve algo de la fuente: un latido cada 30 s (si la tele se apaga de golpe, el lugar se libera en 90 s). */
    fun latidos(ch: Channel) {
        latidoJob?.cancel()
        latidoJob = null
        if (!esDeLaFuente(ch) || !account.loggedIn) return
        val pid = profileId
        latidoJob = viewModelScope.launch {
            while (true) {
                kotlinx.coroutines.delay(LATIDO_MS)
                reproMutex.withLock { runCatching { account.reproduccion("latido", ch.name, pid) } }
            }
        }
    }

    /** Se dejó de ver (salir, Inicio, reposo, cambiar de perfil o cerrar sesión): el lugar se suelta ya. */
    fun terminarReproduccion() {
        val habia = latidoJob != null
        latidoJob?.cancel()
        latidoJob = null
        if (!habia || !account.loggedIn) return
        viewModelScope.launch { reproMutex.withLock { runCatching { account.reproduccion("terminar") } } }
    }

    /**
     * La fuente no dejó entrar: se le pregunta al portal por los datos de acceso. true si cambiaron (Fito
     * renovó la contraseña o cambió de servidor) y vale la pena intentar otra vez.
     */
    suspend fun refrescarFuente(): Boolean {
        if (!lanzamiento || !account.loggedIn) return false
        val antes = com.fitotv.data.FuenteCuenta.datos()
        return try {
            applyCuenta(account.cuenta())
            val ahora = com.fitotv.data.FuenteCuenta.datos()
            ahora != null && ahora != antes
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Antes de abrir algo de la Fuente: que la tele tenga su usuario y contraseña. Si no los tiene (no los
     * pudo leer al arrancar), se piden al portal en ese momento. Devuelve si ya están.
     */
    suspend fun asegurarFuente(): Boolean {
        if (com.fitotv.data.FuenteCuenta.datos() != null) return true
        android.util.Log.i("FitoConexiones", "la tele no tenía los datos de la fuente: se piden al portal antes de abrir")
        refrescarFuente()
        return com.fitotv.data.FuenteCuenta.datos() != null
    }

    /**
     * La Fuente contestó «no existe» (404) en un canal: quizá el proveedor le cambió el número. Se vuelven a
     * bajar sus canales (si no se bajaron hace un momento) y, si el canal tiene dirección nueva, se usa esa.
     */
    suspend fun canalFuenteAlDia(ch: Channel): Channel? {
        if (ch.kind != ContentKind.LIVE) return null
        latest(ch).takeIf { it.url != ch.url }?.let { return it }
        val list = activeList()?.takeIf { com.fitotv.data.FuenteCuenta.esFuente(it) } ?: return null
        if (System.currentTimeMillis() - list.updatedAt > 60_000L) refreshNow(list, quietWhenSame = true, soloVivo = true)
        return latest(ch).takeIf { it.url != ch.url }
    }

    /** Las otras teles de la cuenta que están viendo algo (vacío si no se sabe o sin cuenta). */
    suspend fun otrasTelesViendo(): List<com.fitotv.data.TeleViendo> {
        if (!lanzamiento || !account.loggedIn) return emptyList()
        return runCatching { account.otrasViendo() }.getOrDefault(emptyList())
    }

    /** Cuándo le contó esta tele al portal cómo está la cuenta de la fuente (como mucho cada 6 horas). */
    private var fuenteReportada = 0L

    private fun reportarFuente(listId: String, force: Boolean = false) {
        if (!lanzamiento || !account.loggedIn) return
        val list = data.value.playlists.firstOrNull { it.id == listId } ?: return
        if (!com.fitotv.data.FuenteCuenta.esFuente(list) || list.accountCheckedAt == 0L) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (!force && fuenteReportada != 0L && now - fuenteReportada < 6 * 3_600_000L) return
        fuenteReportada = now
        viewModelScope.launch {
            runCatching { account.fuenteEstado(list.accountStatus, list.expiresAt, list.maxScreens) }
                .onFailure { fuenteReportada = 0L }
        }
    }

    // ----- Subtítulos e idioma -----

    /** Idioma y subtítulos del perfil; si nunca eligió, los que se usaban en la tele. */
    fun trackPrefs(): com.fitotv.data.TrackPrefs =
        profileData().prefs ?: data.value.settings.let { com.fitotv.data.TrackPrefs(it.audioLang, it.subLang) }

    fun setTrackPrefs(audioLang: String? = null, subLang: String? = null) {
        val cur = trackPrefs()
        val now = System.currentTimeMillis()
        updateProfileData { pd -> pd.copy(prefs = cur.copy(audioLang = audioLang ?: cur.audioLang, subLang = subLang ?: cur.subLang, at = now)) }
    }

    /** Estilo, tamaño y «Un renglón cuando quepa» de los subtítulos del perfil. */
    fun setEstiloSubs(estilo: String? = null, tam: String? = null, juntar: Boolean? = null): com.fitotv.data.TrackPrefs {
        val cur = trackPrefs()
        val nuevo = cur.copy(
            subEstilo = estilo ?: cur.subEstilo,
            subTam = tam ?: cur.subTam,
            subJuntar = juntar ?: cur.subJuntar,
            at = System.currentTimeMillis(),
        )
        updateProfileData { pd -> pd.copy(prefs = nuevo) }
        return nuevo
    }

    companion object {
        /** Grupo especial con los favoritos del perfil. */
        const val FAVORITES = "\u0000favoritos"

        /** Versión de lanzamiento: las listas de la cuenta las ven todos los perfiles. */
        const val SHARED = "*"

        /** Cada cuánto se vuelve a bajar la lista sola (al abrir, al regresar a la app y con la app abierta). */
        const val LIST_STALE_MS = 2 * 3600_000L

        /** Fuente de la cuenta: canales cada 6 horas; películas y series cada 24. */
        const val FUENTE_VIVO_MS = 1 * 3600_000L
        const val FUENTE_VOD_MS = 24 * 3600_000L

        /** Cada cuánto le dice la tele al portal que sigue viendo algo de la fuente. */
        const val LATIDO_MS = 30_000L

        /** Versión de la guía guardada: 2 ya incluye la guía pública buscada por nombre. */
        const val EPG_VERSION = 7

        fun fold(s: String): String = com.fitotv.data.Fold.fold(s)

        fun isKidsGroup(group: String): Boolean = com.fitotv.data.Fold.isKidsGroup(group)
    }
}
