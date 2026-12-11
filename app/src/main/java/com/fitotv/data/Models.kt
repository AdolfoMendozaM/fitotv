package com.fitotv.data

import kotlinx.serialization.Serializable

/** Cómo se agregó la lista. */
@Serializable
enum class ListKind { URL, FILE, XTREAM }

/** Qué es cada elemento de la lista. */
@Serializable
enum class ContentKind { LIVE, MOVIE, SERIES }

/** Los avatares que vienen con la app (personajes originales). En pantalla no llevan nombre. */
enum class AvatarId(val key: String, val label: String) {
    NINA("nina", "Niña con trenzas y moños"),
    NINO("nino", "Niño con sudadera roja"),
    CHAVA("chava", "Chava con audífonos"),
    CHAVO("chavo", "Chavo con gorra"),
    MAMA("mama", "Mamá con trenzas y aretes"),
    PAPA("papa", "Papá con barba y guayabera"),
    ABUELA("abuela", "Abuelita con lentes y rebozo"),
    ABUELO("abuelo", "Abuelito con sombrero"),
    PERRITO("perrito", "Perrito con paliacate"),
    GATITO("gatito", "Gatito con cascabel"),
    AJOLOTE("ajolote", "Ajolote"),
    XOLO("xolo", "Xoloitzcuintle"),
    JAGUAR("jaguar", "Jaguarcito");

    companion object {
        /** Los perfiles hechos con los avatares anteriores pasan al más parecido. */
        private val legacy = mapOf(
            "audifonos" to CHAVA, "pelo_largo" to MAMA, "gorra" to CHAVO, "chongo" to ABUELA, "coletas" to NINA,
        )

        fun of(key: String?): AvatarId = entries.firstOrNull { it.key == key } ?: legacy[key] ?: NINA
    }
}

@Serializable
data class Profile(
    val id: String,
    val name: String,
    val avatar: String,
    val kids: Boolean = false,
    val activeListId: String? = null,
    val createdAt: Long = 0,
)

@Serializable
data class Playlist(
    val id: String,
    val profileId: String,
    val name: String,
    val kind: ListKind,
    val url: String = "",
    val server: String = "",
    val user: String = "",
    val pass: String = "",
    val epgUrl: String = "",
    val addedAt: Long = 0,
    val updatedAt: Long = 0,
    /** Fuente de la cuenta: cuándo se bajaron películas y series (los canales se bajan más seguido). */
    val vodUpdatedAt: Long = 0,
    val channelCount: Int = 0,
    val lastError: String? = null,
    /** Con qué versión de la limpieza se guardaron los nombres (para limpiar otra vez si mejora). */
    val namesVersion: Int = 0,
    /** Cuenta del proveedor (solo usuario y contraseña): vencimiento en ms, 0 si no se sabe, -1 sin vencimiento. */
    val expiresAt: Long = 0,
    /** Cuántas pantallas a la vez permite la cuenta (0 si no se sabe). */
    val maxScreens: Int = 0,
    /** "Active", "Expired", "Banned"… tal como lo dice el proveedor. */
    val accountStatus: String = "",
    val trial: Boolean = false,
    val accountCheckedAt: Long = 0,
    /** Versión de la guía guardada (2: incluye la guía pública por nombre). */
    val epgVersion: Int = 0,
    /** "Corregir guía": la señal que elegiste y cuánto correr la hora, por canal (clave de la guía). */
    val guideFixes: Map<String, GuideFix> = emptyMap(),
)

/**
 * Lo que se eligió en "Corregir guía" para un canal: [alt] es la señal (vacío: automático) y
 * [shiftMin] cuántos minutos se corre la hora (de 5 en 5). [at] cuándo se eligió y [by] quién, si
 * vino de otra tele de la familia por el portal (vacío: en esta tele).
 */
@Serializable
data class GuideFix(val alt: String = "", val shiftMin: Int = 0, val at: Long = 0, val by: String = "") {
    /** Automática y a la misma hora: como si no se hubiera corregido. */
    val automatica: Boolean get() = alt.isEmpty() && shiftMin == 0
}

/**
 * Lo que dice el proveedor de una película o serie para la portada abierta: foto horizontal,
 * de qué trata, año, duración, género y calificación. [previewUrl]/[previewName] es lo que se
 * reproduce sin sonido como vista previa (en las series, el primer episodio).
 */
@Serializable
data class VodDetails(
    val backdrop: String = "",
    val plot: String = "",
    val year: String = "",
    val durationMin: Int = 0,
    val genre: String = "",
    val rating: String = "",
    val seasons: Int = 0,
    val previewUrl: String = "",
    /** Código del tráiler en YouTube, si el proveedor lo manda. */
    val trailer: String = "",
    /** Reparto y dirección (para la pantalla de la película o serie). */
    val cast: String = "",
    val director: String = "",
    /** El número de la película en TMDB, si el proveedor lo manda. */
    val tmdb: String = "",
)

/** Lo que dice el proveedor de la cuenta (Xtream). */
data class AccountInfo(
    val expiresAt: Long,
    val maxScreens: Int,
    val activeScreens: Int,
    val status: String,
    val trial: Boolean,
)

@Serializable
data class Channel(
    val id: String,
    val num: Int,
    val name: String,
    val url: String,
    val logo: String = "",
    val group: String = "",
    val tvgId: String = "",
    val kind: ContentKind = ContentKind.LIVE,
    val userAgent: String = "",
    val referrer: String = "",
    /**
     * Series: en una serie completa (Xtream) o en un episodio, a qué serie pertenece.
     * "x:123" viene del proveedor (series_id); "m:Nombre" se armó con los nombres de la lista M3U.
     */
    val seriesId: String = "",
    val season: Int = 0,
    val episode: Int = 0,
    /** Cuándo lo subió el proveedor (segundos), si lo dice. Sirve para ordenar de lo más nuevo a lo más viejo. */
    val added: Long = 0,
    /** El número de la película o serie en TMDB, si el proveedor lo manda (así el portal no tiene que adivinar por el nombre). */
    val tmdb: String = "",
    /**
     * El año que trae el proveedor en su lista (no en el detalle): siempre el mismo para el mismo título,
     * así el portal no encuentra una versión distinta según si ya se abrió o no («Mujeres asesinas» 2005 o 2022).
     */
    val anio: String = "",
) {
    /** Una serie completa: se abre para ver sus temporadas en lugar de reproducirse. */
    val isShow: Boolean get() = kind == ContentKind.SERIES && url.isEmpty() && seriesId.isNotEmpty()
}

@Serializable
data class RecentItem(
    val channelId: String,
    val listId: String,
    val kind: ContentKind,
    val at: Long,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    /** Copia del episodio cuando no forma parte de la lista guardada (episodios de Xtream). */
    val snapshot: Channel? = null,
    /**
     * Para «Mi cuenta» en el portal (lo que no es del catálogo del portal): el título (de un episodio, el de
     * su serie) y la portada que muestra la tele. Las versiones anteriores de la app no los conocen y los ignoran.
     */
    val nombre: String = "",
    val imagen: String = "",
)

/** Una película o serie guardada en «Mi lista» (las del portal van con [CatalogoFito.LISTA]). */
@Serializable
data class MiListaItem(
    val channelId: String,
    val listId: String,
    val kind: ContentKind,
    val at: Long,
    /** Para «Mi cuenta» en el portal (lo que no es del catálogo del portal): el título y la portada que muestra la tele. */
    val nombre: String = "",
    val imagen: String = "",
)

@Serializable
data class ProfileData(
    val recents: List<RecentItem> = emptyList(),
    val favorites: List<String> = emptyList(),
    /** «Mi lista»: lo que el perfil guardó para ver después, lo más nuevo primero. */
    val miLista: List<MiListaItem> = emptyList(),
    /** Último grupo elegido en cada lista. */
    val lastGroup: Map<String, String> = emptyMap(),
    /** Cuándo cambió por última vez (versión de lanzamiento: gana el cambio más nuevo entre teles). */
    val updatedAt: Long = 0,
    /** Películas y episodios que terminó: «lista|id» → cuándo (ya no salen en «Seguir viendo»). */
    val vistos: Map<String, Long> = emptyMap(),
    /** Cuándo se agregó cada favorito (para mezclar lo de dos teles). */
    val favAt: Map<String, Long> = emptyMap(),
    /** Lo que se quitó y cuándo («f:id», «r:lista|id», «m:lista|id»): así otra tele no lo regresa. */
    val quitados: Map<String, Long> = emptyMap(),
    /** Idioma y subtítulos de este perfil (antes eran de toda la tele). */
    val prefs: TrackPrefs? = null,
)

/** Idioma de audio y de subtítulos que eligió un perfil ("off" sin subtítulos), cómo se ven y cuándo. */
@Serializable
data class TrackPrefs(
    val audioLang: String = "",
    val subLang: String = "",
    val at: Long = 0,
    /** Estilo de los subtítulos: «borde» (sin elegir), «sombra», «negro», «recuadro» o «amarillo». */
    val subEstilo: String = "",
    /** Tamaño de los subtítulos: «chico», «normal» (sin elegir), «grande» o «muygrande». */
    val subTam: String = "",
    /** «Un renglón cuando quepa»: junta los renglones si habla una sola persona. */
    val subJuntar: Boolean = false,
)

@Serializable
data class Settings(
    val sound: Boolean = true,
    val lastProfileId: String? = null,
    val onboarded: Boolean = false,
    /** Versión con cuenta: ya vio el tutorial en esta tele (sale una vez, antes de elegir o crear perfil). */
    val tutorialVisto: Boolean = false,
    /** Idioma de audio y de subtítulos que elegiste la última vez (código como "spa" o "es"; "off" sin subtítulos). */
    val audioLang: String = "",
    val subLang: String = "",
    /** Animaciones de la interfaz (se pueden apagar en teles lentas). */
    val animations: Boolean = true,
    /** Ya vio el recorrido de la app en esta tele (sale solo una vez, al entrar a Inicio). */
    val recorridoVisto: Boolean = false,
)

@Serializable
data class AppData(
    val profiles: List<Profile> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val profileData: Map<String, ProfileData> = emptyMap(),
    val settings: Settings = Settings(),
)

@Serializable
data class Programme(
    val start: Long,
    val stop: Long,
    val title: String,
    val desc: String = "",
)

fun newId(): String = java.util.UUID.randomUUID().toString().replace("-", "").take(12)
