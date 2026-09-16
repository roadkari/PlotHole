package com.app.plothole.utils

import android.content.Context
import java.util.UUID

object DeviceConfig {
    fun getDeviceId(context: Context): String {
        val prefs = context.getSharedPreferences("plothole_prefs", Context.MODE_PRIVATE)
        var id = prefs.getString("device_id", null)

        // If it's the first time the app is run, generate a new ID and save it
        if (id == null) {
            id = UUID.randomUUID().toString()
            prefs.edit().putString("device_id", id).apply()
        }
        return id
    }
}