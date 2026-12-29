package com.example.tvkidsguard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        val action = intent.action ?: return
        val shouldStart = when (action) {
            Intent.ACTION_LOCKED_BOOT_COMPLETED -> true
            Intent.ACTION_BOOT_COMPLETED, "restart" -> {
                val safeCtx = if (c.isDeviceProtectedStorage) c else c
                try {
                    Rules.prefs(safeCtx).getBoolean("is_running", false)
                } catch (_: IllegalStateException) {
                    false
                }
            }
            else -> false
        }

        if (shouldStart) {
            try {
                c.startForegroundService(Intent(c, TvGuardService::class.java))
            } catch (_: Exception) {
            }
        }
    }
}