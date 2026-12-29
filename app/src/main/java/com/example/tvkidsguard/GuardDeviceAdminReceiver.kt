package com.example.tvkidsguard

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent

class GuardDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        val prefs = context.getSharedPreferences("KidsGuardPrefs", Context.MODE_PRIVATE)
        val isParentUnlocked = System.currentTimeMillis() < prefs.getLong("parent_unlocked_until", 0L)
        if (!isParentUnlocked) {
            val lockIntent = Intent(context, MainActivity::class.java).apply {
                putExtra("require_pin_reason", "Cần mã PIN phụ huynh để tắt bảo vệ / gỡ ứng dụng")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            context.startActivity(lockIntent)
            return "Không thể tắt bảo vệ! Vui lòng nhập mã PIN phụ huynh trong TV Kids Guard."
        }
        return "Đang tắt bảo vệ chống gỡ cài đặt."
    }
}
