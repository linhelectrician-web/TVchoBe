package com.example.tvkidsguard

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private val prefs by lazy { getSharedPreferences("KidsGuardPrefs", Context.MODE_PRIVATE) }
    private val dpm by lazy { getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager }
    private val adminComponent by lazy { ComponentName(this, GuardDeviceAdminReceiver::class.java) }

    private var pinReason: String? = null
    private lateinit var content: ScrollView

    private fun tvFocusBg(normalColor: String, focusColor: String, strokeColor: String = "#38BDF8") =
        StateListDrawable().apply {
            addState(
                intArrayOf(android.R.attr.state_focused),
                GradientDrawable().apply {
                    cornerRadius = 16f
                    setColor(Color.parseColor(focusColor))
                    setStroke(6, Color.parseColor(strokeColor))
                }
            )
            addState(
                intArrayOf(),
                GradientDrawable().apply {
                    cornerRadius = 16f
                    setColor(Color.parseColor(normalColor))
                    setStroke(2, Color.parseColor("#334155"))
                }
            )
        }

    private fun applyTvFocus(view: View) {
        view.isFocusable = true
        view.isFocusableInTouchMode = true
        view.setPadding(32, 20, 32, 20)

        if (view is Button) {
            view.setTextColor(Color.WHITE)
            view.background = tvFocusBg(normalColor = "#1E293B", focusColor = "#0284C7")
        } else if (view is EditText) {
            view.setTextColor(Color.WHITE)
            view.setHintTextColor(Color.parseColor("#94A3B8"))
            view.background = tvFocusBg(normalColor = "#0F172A", focusColor = "#1E293B")
        }

        val lp = (view.layoutParams as? LinearLayout.LayoutParams) ?: LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lp.setMargins(0, 8, 0, 8)
        view.layoutParams = lp

        view.setOnFocusChangeListener { v, focused ->
            v.animate().scaleX(if (focused) 1.03f else 1f).scaleY(if (focused) 1.03f else 1f).setDuration(100).start()
        }
    }

    private fun EditText.setupForTv(nextFocus: Boolean = true) {
        isFocusable = true
        isFocusableInTouchMode = true
        imeOptions = if (nextFocus) EditorInfo.IME_ACTION_NEXT else EditorInfo.IME_ACTION_DONE
        setOnClickListener {
            requestFocus()
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
        }
        setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_UP &&
                (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER)
            ) {
                requestFocus()
                val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
                true
            } else {
                false
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pinReason = intent.getStringExtra("require_pin_reason")

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#0B1120"))
            setPadding(80, 40, 80, 40)
        }

        val infoText = TextView(this).apply {
            text = "QUẢN LÝ THỜI GIAN XEM GOOGLE TV"
            textSize = 28f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 24)
        }

        val btn30 = Button(this).apply {
            text = "Đặt 30 phút & Bắt đầu"
            setOnClickListener { startGuard(30 * 60) }
        }

        val btn60 = Button(this).apply {
            text = "Đặt 60 phút & Bắt đầu"
            setOnClickListener { startGuard(60 * 60) }
        }

        val btnStop = Button(this).apply {
            text = "Tạm dừng / Tắt giới hạn (chỉ phụ huynh)"
            setOnClickListener {
                prefs.edit()
                    .putBoolean("is_running", false)
                    .putBoolean("parent_unlocked_stop", true)
                    .apply()
                stopService(Intent(this@MainActivity, TvGuardService::class.java))
                Toast.makeText(this@MainActivity, "Đã tắt giới hạn giờ (phụ huynh)", Toast.LENGTH_SHORT).show()
            }
        }

        val protectBtn = Button(this).apply {
            fun label() = if (dpm.isAdminActive(adminComponent)) {
                "Chống gỡ cài đặt (Device Admin): ĐANG BẬT"
            } else {
                "Bật chống gỡ cài đặt (bắt buộc PIN khi xóa)"
            }
            text = label()
            setOnClickListener {
                if (dpm.isAdminActive(adminComponent)) {
                    dpm.removeActiveAdmin(adminComponent)
                    Toast.makeText(this@MainActivity, "Đã tắt bảo vệ chống gỡ. Bạn có thể gỡ app trong Cài đặt.", Toast.LENGTH_LONG).show()
                    text = label()
                } else {
                    val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                        putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent)
                        putExtra(
                            DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                            "Kích hoạt để ngăn trẻ tự ý gỡ cài đặt TV Kids Guard mà không có mã PIN phụ huynh."
                        )
                    }
                    startActivity(intent)
                }
            }
        }

        val maxPlaysLabel = TextView(this).apply {
            text = "Số lượt thưởng Toán/ngày (0-10)"
            setTextColor(Color.parseColor("#CBD5E1"))
        }
        val maxPlaysInput = EditText(this).apply {
            hint = "Số lượt thưởng/ngày (0-10)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(prefs.getInt("max_daily_bonus_count", 3).toString())
            setupForTv()
        }

        val streakLabel = TextView(this).apply {
            text = "Số câu đúng liên tiếp (1-5)"
            setTextColor(Color.parseColor("#CBD5E1"))
        }
        val streakInput = EditText(this).apply {
            hint = "Số câu đúng liên tiếp (1-5)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(prefs.getInt("required_streak", 2).toString())
            setupForTv()
        }

        val rewardMinLabel = TextView(this).apply {
            text = "Phút thưởng mỗi lượt (1-30)"
            setTextColor(Color.parseColor("#CBD5E1"))
        }
        val rewardMinInput = EditText(this).apply {
            hint = "Phút thưởng mỗi lượt (1-30)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText((prefs.getInt("reward_seconds_per_bonus", 300) / 60).toString())
            setupForTv(nextFocus = false)
        }

        val saveConfigBtn = Button(this).apply {
            text = "Lưu cấu hình Toán"
            setOnClickListener {
                val maxPlays = maxPlaysInput.text.toString().toIntOrNull()?.coerceIn(0, 10) ?: 3
                val streak = streakInput.text.toString().toIntOrNull()?.coerceIn(1, 5) ?: 2
                val rewardMin = rewardMinInput.text.toString().toIntOrNull()?.coerceIn(1, 30) ?: 5
                prefs.edit()
                    .putInt("max_daily_bonus_count", maxPlays)
                    .putInt("required_streak", streak)
                    .putInt("reward_seconds_per_bonus", rewardMin * 60)
                    .apply()
                Toast.makeText(
                    this@MainActivity,
                    "Đã lưu: $maxPlays lượt/ngày, chuỗi $streak câu, +$rewardMin phút",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        val pickBtn = Button(this).apply {
            text = "Chọn ứng dụng con được dùng"
            setOnClickListener { pickApps() }
        }
        val kioskBtn = Button(this).apply {
            fun label() = if (prefs.getBoolean("kiosk_on", false)) "Chế độ trẻ em: ĐANG BẬT" else "Chế độ trẻ em: ĐANG TẮT"
            text = label()
            setOnClickListener {
                val on = !prefs.getBoolean("kiosk_on", false)
                if (on && prefs.getStringSet("allowed_apps", emptySet()).isNullOrEmpty()) {
                    pickApps()
                    return@setOnClickListener
                }
                prefs.edit().putBoolean("kiosk_on", on).apply()
                text = label()
                if (on) startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }
        val newPin = EditText(this).apply {
            hint = "Mã PIN mới (ít nhất 4 số)"
            inputType = PIN_TYPE
            setupForTv(nextFocus = false)
        }
        val pinBtn = Button(this).apply {
            text = "Đổi mã PIN"
            setOnClickListener {
                val p = newPin.text.toString()
                if (p.length >= 4) {
                    PinSecurity.setPin(prefs, p)
                    newPin.text.clear()
                }
                Toast.makeText(this@MainActivity, if (p.length >= 4) "Đã đổi PIN (đã mã hóa)" else "PIN quá ngắn", Toast.LENGTH_SHORT).show()
            }
        }

        layout.addView(infoText)
        val fields = listOf(
            Triple("weekday", "Phút xem ngày thường", "60"),
            Triple("weekend", "Phút xem cuối tuần", "90"),
            Triple("sleep", "Giờ ngủ (21:00-06:30, trống = tắt)", "21:00-06:30"),
            Triple("study", "Giờ học (vd 19:00-20:00)", ""),
            Triple("watch", "Xem liên tục bao nhiêu phút (0 = tắt)", "30"),
            Triple("rest", "Nghỉ mắt bao nhiêu phút", "5"),
            Triple("cap", "Trần phút để dành cho cuối tuần", "60"),
            Triple("grade", "Con học lớp mấy (1-5)", "1")
        ).plus(prefs.getStringSet("allowed_apps", emptySet()).orEmpty().map { app ->
            val name = try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(app, 0)).toString() }
                catch (e: Exception) { app }
            Triple("lim:$app", "$name: phút/ngày (trống = theo hạn mức chung, 0 = không giới hạn)", "")
        }).map { (key, label, def) ->
            layout.addView(TextView(this).apply {
                text = label
                setTextColor(Color.parseColor("#CBD5E1"))
            })
            val input = EditText(this).apply {
                setText(prefs.getString(key, def))
                setupForTv()
            }
            layout.addView(input)
            key to input
        }
        layout.addView(Button(this).apply {
            text = "Lưu lịch & Bật quản lý"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) return@setOnClickListener checkOverlayPermission()
                val e = prefs.edit()
                fields.forEach { (key, input) -> e.putString(key, input.text.toString().trim()) }
                e.putBoolean("reset", true)
                    .putBoolean("is_running", true)
                    .putBoolean("parent_unlocked_stop", false)
                    .putBoolean("clock_tampered", false)
                    .apply()
                startForegroundService(Intent(this@MainActivity, TvGuardService::class.java))
                Toast.makeText(this@MainActivity, "Đã lưu", Toast.LENGTH_SHORT).show()
            }
        })
        layout.addView(Button(this).apply {
            text = "Nhật ký xem TV"
            setOnClickListener {
                androidx.appcompat.app.AlertDialog.Builder(this@MainActivity)
                    .setMessage(Rules.report(this@MainActivity)).setPositiveButton("Đóng", null).show()
            }
        })
        val ip = java.net.NetworkInterface.getNetworkInterfaces().toList()
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is java.net.Inet4Address && it.isSiteLocalAddress }?.hostAddress
        layout.addView(TextView(this).apply {
            text = "Điều khiển từ điện thoại: http://${ip ?: "IP-tivi"}:8081"
            setTextColor(Color.parseColor("#38BDF8"))
            setPadding(0, 12, 0, 12)
        })
        layout.addView(protectBtn)
        layout.addView(pickBtn)
        layout.addView(kioskBtn)
        layout.addView(btn30)
        layout.addView(btn60)
        layout.addView(btnStop)
        layout.addView(maxPlaysLabel)
        layout.addView(maxPlaysInput)
        layout.addView(streakLabel)
        layout.addView(streakInput)
        layout.addView(rewardMinLabel)
        layout.addView(rewardMinInput)
        layout.addView(saveConfigBtn)
        layout.addView(TextView(this).apply {
            text = "Đổi mã PIN phụ huynh"
            setTextColor(Color.parseColor("#CBD5E1"))
        })
        layout.addView(newPin)
        layout.addView(pinBtn)

        layout.addView(TextView(this).apply {
            text = "Copyright by Linh Nguyễn Zalo :0968570017\nứng dụng miễn phí dành cho các cháu ham chơi"
            textSize = 16f
            setTextColor(Color.GRAY)
            gravity = Gravity.CENTER
            setPadding(0, 36, 0, 12)
        })

        for (i in 0 until layout.childCount) {
            val child = layout.getChildAt(i)
            if (child is Button || child is EditText) {
                applyTvFocus(child)
            }
        }

        content = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0B1120"))
            addView(layout)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pinReason = intent.getStringExtra("require_pin_reason")
    }

    override fun onStart() {
        super.onStart()
        val reason = pinReason ?: intent.getStringExtra("require_pin_reason")
        val label = TextView(this).apply {
            text = reason ?: "Khu vực dành riêng cho Phụ huynh"
            textSize = 22f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 20)
        }
        val input = EditText(this).apply {
            hint = "Nhập mã PIN phụ huynh"
            inputType = PIN_TYPE
            gravity = Gravity.CENTER
            setupForTv(nextFocus = false)
        }
        val ok = Button(this).apply {
            text = "Vào cài đặt"
            setOnClickListener {
                if (PinSecurity.verify(prefs, input.text.toString())) {
                    intent.removeExtra("require_pin_reason")
                    pinReason = null
                    prefs.edit().putLong("parent_unlocked_until", System.currentTimeMillis() + 5 * 60_000L).apply()
                    setContentView(content)
                    checkOverlayPermission()
                } else input.error = "Sai mã PIN"
            }
        }
        applyTvFocus(input)
        applyTvFocus(ok)
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#0B1120"))
            setPadding(80, 40, 80, 40)
            addView(label)
            addView(input)
            addView(ok)
        })
        input.requestFocus()
    }

    private fun pickApps() {
        val apps = listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER)
            .flatMap { packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(it), 0) }
            .distinctBy { it.activityInfo.packageName }
            .filter { it.activityInfo.packageName != packageName }
            .map { it.activityInfo.packageName to it.loadLabel(packageManager).toString() }
            .sortedBy { it.second.lowercase() }
        val chosen = prefs.getStringSet("allowed_apps", emptySet()).orEmpty().toMutableSet()
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Con được dùng ứng dụng nào?")
            .setMultiChoiceItems(
                apps.map { it.second }.toTypedArray(),
                apps.map { it.first in chosen }.toBooleanArray()
            ) { _, i, on -> if (on) chosen.add(apps[i].first) else chosen.remove(apps[i].first) }
            .setPositiveButton("Lưu") { _, _ ->
                chosen.retainAll(apps.map { it.first }.toSet())
                prefs.edit().putStringSet("allowed_apps", chosen).apply()
            }
            .setNegativeButton("Hủy", null)
            .show()
    }

    private val PIN_TYPE = android.text.InputType.TYPE_CLASS_NUMBER or
        android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD

    private fun checkOverlayPermission() {
        if (!Settings.canDrawOverlays(this)) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
            Toast.makeText(this, "Vui lòng bật quyền 'Hiển thị trên ứng dụng khác'", Toast.LENGTH_LONG).show()
        }
    }

    private fun startGuard(seconds: Int) {
        if (!Settings.canDrawOverlays(this)) {
            checkOverlayPermission()
            return
        }
        prefs.edit()
            .putInt("remaining_seconds", seconds)
            .putString("day", Rules.day())
            .putBoolean("is_running", true)
            .putBoolean("parent_unlocked_stop", false)
            .putBoolean("reset_warning_flag", true)
            .apply()
        startForegroundService(Intent(this, TvGuardService::class.java))
        Toast.makeText(this, "Đã kích hoạt: ${seconds / 60} phút", Toast.LENGTH_SHORT).show()
        moveTaskToBack(true)
    }
}
