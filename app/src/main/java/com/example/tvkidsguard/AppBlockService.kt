package com.example.tvkidsguard

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager

class AppBlockService : AccessibilityService() {
    private val prefs by lazy { getSharedPreferences("KidsGuardPrefs", Context.MODE_PRIVATE) }
    private val homePresses = mutableListOf<Long>()

    private val system = setOf(
        "android", "com.android.systemui", "com.google.android.gms",
        "com.google.android.apps.tv.dreamx"
    )

    private val settingsPkgs = setOf(
        "com.android.settings",
        "com.android.tv.settings",
        "com.google.android.settings"
    )

    override fun onServiceConnected() {
        if (prefs.getBoolean("is_running", false)) {
            startForegroundService(Intent(this, TvGuardService::class.java))
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName || pkg in system) return
        val ime = getSystemService(InputMethodManager::class.java)
        if (ime.enabledInputMethodList.any { it.packageName == pkg }) return

        val isParentUnlocked = System.currentTimeMillis() < prefs.getLong("parent_unlocked_until", 0L)
        if (pkg in settingsPkgs && !isParentUnlocked && prefs.getBoolean("is_running", false)) {
            val textContent = event.text.joinToString(" ").lowercase()
            val cls = event.className?.toString()?.lowercase().orEmpty()
            val isUninstallOrAppInfo =
                "tv kids guard" in textContent ||
                "tvkidsguard" in textContent ||
                "uninstall" in textContent ||
                "gỡ cài đặt" in textContent ||
                "force stop" in textContent ||
                "buộc dừng" in textContent ||
                "installedappdetails" in cls ||
                "uninstaller" in cls ||
                "appinfo" in cls ||
                prefs.getBoolean("kiosk_on", false)

            if (isUninstallOrAppInfo) {
                val intent = Intent(this, MainActivity::class.java).apply {
                    putExtra("require_pin_reason", "Cần mã PIN phụ huynh để mở Cài đặt / gỡ ứng dụng")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                }
                startActivity(intent)
                return
            }
        }

        prefs.edit().putString("current_app", pkg).apply()
        if (!prefs.getBoolean("kiosk_on", false)) return

        val allowed = prefs.getStringSet("allowed_apps", emptySet()) ?: emptySet()
        if (pkg in allowed && !Rules.over(prefs, pkg)) return

        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        if (packageManager.queryIntentActivities(home, 0).any { it.activityInfo.packageName == pkg }) {
            val now = SystemClock.elapsedRealtime()
            homePresses.removeAll { now - it > 5000 }
            homePresses.add(now)
            if (homePresses.size >= 3) {
                homePresses.clear()
                open(Intent(this, MainActivity::class.java))
                return
            }
        }

        val target = allowed.filter { !Rules.over(prefs, it) }.firstNotNullOfOrNull {
            packageManager.getLeanbackLaunchIntentForPackage(it)
                ?: packageManager.getLaunchIntentForPackage(it)
        }
        open(target ?: Intent(this, MainActivity::class.java))
    }

    private fun open(intent: Intent) = startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    override fun onInterrupt() {}
}
