package com.app.plothole

import android.content.Context
import android.os.Build
import androidx.core.content.edit
import java.util.UUID

object DeviceConfig {
    fun getDeviceId(context: Context): String {
        val prefs = context.getSharedPreferences("plothole_prefs", Context.MODE_PRIVATE)
        var id = prefs.getString("device_id", null)

        if (id == null) {
            id = UUID.randomUUID().toString()
            prefs.edit { putString("device_id", id) }
        }
        return id
    }

    // --- NEW: Human-readable Alias ---
    fun getDeviceAlias(context: Context): String {
        val prefs = context.getSharedPreferences("plothole_prefs", Context.MODE_PRIVATE)
        var alias = prefs.getString("device_alias", null)

        if (alias == null) {
            val uuid = getDeviceId(context) // Ensure UUID exists
            val shortId = uuid.take(4).uppercase() // Grab first 4 chars

            // e.g., "Motorola edge 50 neo (A4F2)"
            val manufacturer = Build.MANUFACTURER
            val model = Build.MODEL

            alias = if (model.lowercase().startsWith(manufacturer.lowercase())) {
                "$model ($shortId)"
            } else {
                "$manufacturer $model ($shortId)"
            }

            prefs.edit { putString("device_alias", alias) }
        }
        return alias
    }

    fun setDeviceAlias(context: Context, newAlias: String) {
        val prefs = context.getSharedPreferences("plothole_prefs", Context.MODE_PRIVATE)
        prefs.edit { putString("device_alias", newAlias) }
    }

    fun isAdvancedMode(context: Context): Boolean {
        val prefs = context.getSharedPreferences("plothole_prefs", Context.MODE_PRIVATE)
        return prefs.getBoolean("advanced_mode", false)
    }

    fun setAdvancedMode(context: Context, enabled: Boolean) {
        val prefs = context.getSharedPreferences("plothole_prefs", Context.MODE_PRIVATE)
        prefs.edit { putBoolean("advanced_mode", enabled) }
    }
}