package com.fitotv.data

import android.content.Context
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Lo que dice el proveedor de cada película o serie (foto horizontal, sinopsis…), guardado una
 * semana: así la portada abierta y "Sigue viendo" salen al instante la siguiente vez.
 */
object DetailsCache {
    private val json = Json { ignoreUnknownKeys = true }
    private const val WEEK = 7 * 24 * 3600_000L

    private fun file(ctx: Context, key: String): File =
        File(File(ctx.cacheDir, "detalles").apply { mkdirs() }, "v2-%08x.json".format(key.hashCode()))

    fun load(ctx: Context, key: String): VodDetails? {
        val f = file(ctx, key)
        if (!f.exists() || System.currentTimeMillis() - f.lastModified() > WEEK) return null
        return try {
            json.decodeFromString(VodDetails.serializer(), f.readText())
        } catch (e: Exception) {
            null
        }
    }

    fun save(ctx: Context, key: String, d: VodDetails) {
        try {
            file(ctx, key).writeText(json.encodeToString(VodDetails.serializer(), d))
        } catch (e: Exception) {
            // si no se puede guardar, se vuelve a pedir la próxima vez
        }
    }
}
