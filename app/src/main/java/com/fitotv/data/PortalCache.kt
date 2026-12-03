package com.fitotv.data

import android.content.Context
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Lo último que trajo el portal de cada título (foto horizontal de TMDB, descripción, IMDb y tráiler),
 * guardado en la tele: así Novedades y las portadas salen completas en cuanto abres la app, sin
 * esperar al portal (que de todos modos se vuelve a consultar para tenerlo al día).
 */
object PortalCache {
    private val json = Json { ignoreUnknownKeys = true }
    private const val MAXIMO = 1200

    private fun file(ctx: Context) = File(ctx.filesDir, "portal-titulos.json")

    fun load(ctx: Context): Fondos? = try {
        file(ctx).takeIf { it.exists() }?.let { json.decodeFromString(Fondos.serializer(), it.readText()) }
    } catch (e: Exception) {
        null
    }

    fun save(ctx: Context, f: Fondos) {
        try {
            val datos = if (f.datos.size > MAXIMO) f.datos.entries.take(MAXIMO).associate { it.toPair() } else f.datos
            val fondos = if (f.fondos.size > MAXIMO) f.fondos.entries.take(MAXIMO).associate { it.toPair() } else f.fondos
            val tmp = File(ctx.filesDir, "portal-titulos.tmp")
            tmp.writeText(json.encodeToString(Fondos.serializer(), Fondos(fondos, datos)))
            tmp.renameTo(file(ctx))
        } catch (e: Exception) {
            // si no se puede guardar, la próxima vez se espera al portal como antes
        }
    }
}
