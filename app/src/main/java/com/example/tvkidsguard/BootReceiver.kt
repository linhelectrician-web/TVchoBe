package com.example.tvkidsguard

import android.content.*

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        if ((intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == "restart") && Rules.prefs(c).getBoolean("is_running", false))
            c.startForegroundService(Intent(c, TvGuardService::class.java))
    }
}
