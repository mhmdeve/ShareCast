package com.mhmdeve.fileserver

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** A server this phone has connected to before. Passwords are never saved. */
data class SavedConnection(
    val name: String,
    val address: String, // host:port
    val lastConnectedAt: Long,
    val passwordRequired: Boolean
)

/** The server this phone is currently connected to (this app session). */
data class ActiveConnection(
    val name: String,
    val base: String, // http://host:port
    val password: String
) {
    val address: String get() = base.removePrefix("http://")
}

object Connections {

    var active: ActiveConnection? = null

    private const val KEY = "connectionHistory"
    private const val MAX = 8

    fun history(ctx: Context): List<SavedConnection> {
        val raw = Util.prefs(ctx).getString(KEY, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                SavedConnection(
                    name = o.optString("name"),
                    address = o.optString("address"),
                    lastConnectedAt = o.optLong("at"),
                    passwordRequired = o.optBoolean("pw")
                )
            }.sortedByDescending { it.lastConnectedAt }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun record(ctx: Context, name: String, base: String, passwordRequired: Boolean) {
        val address = base.removePrefix("http://")
        val updated = (listOf(
            SavedConnection(name, address, System.currentTimeMillis(), passwordRequired)
        ) + history(ctx).filter { it.address != address }).take(MAX)
        save(ctx, updated)
    }

    fun remove(ctx: Context, address: String) {
        save(ctx, history(ctx).filter { it.address != address })
    }

    private fun save(ctx: Context, list: List<SavedConnection>) {
        val array = JSONArray()
        list.forEach { c ->
            array.put(
                JSONObject()
                    .put("name", c.name)
                    .put("address", c.address)
                    .put("at", c.lastConnectedAt)
                    .put("pw", c.passwordRequired)
            )
        }
        Util.prefs(ctx).edit().putString(KEY, array.toString()).apply()
    }
}
