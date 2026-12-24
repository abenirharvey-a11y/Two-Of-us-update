package com.twoofus.app

import android.content.Context

/** My saved places. They stay on this phone; only the name is sent, when I arrive or leave. */
object Places {
    private fun store(context: Context) = context.getSharedPreferences("places", Context.MODE_PRIVATE)

    fun all(context: Context): Map<String, Pair<Double, Double>> = store(context).all.mapNotNull { (name, value) ->
        val parts = (value as? String)?.split(",") ?: return@mapNotNull null
        name to (parts[0].toDouble() to parts[1].toDouble())
    }.toMap()

    fun save(context: Context, name: String, lat: Double, lng: Double) =
        store(context).edit().putString(name, "$lat,$lng").apply()

    fun remove(context: Context, name: String) = store(context).edit().remove(name).apply()
}
