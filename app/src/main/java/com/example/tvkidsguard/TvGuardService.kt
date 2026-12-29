package com.example.tvkidsguard

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.*
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.*
import androidx.core.app.NotificationCompat

class TvGuardService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private var windowManager: WindowManager? = null
    private var lockView: LinearLayout? = null
    private var warningView: LinearLayout? = null
    private var isLocked = false
    private var isWarningVisible = false
    private var warningShownForCurrentSession = false

    private val mathEngine by lazy { MathGameEngine(this) }
    private var currentQuestion: MathQuestion? = null
    private var currentStreak = 0
    private var gameContainer: LinearLayout? = null
    private var gameFeedbackText: TextView? = null

    private val prefs by lazy { getSharedPreferences("KidsGuardPrefs", Context.MODE_PRIVATE) }

    private val audioFocus by lazy {
        android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN).build()
    }

    private var lockReason: String? = null
    private var screenOffSince = 0L
    private var watched = 0
    private val remote by lazy { RemoteServer(this) }

    private var badge: TextView? = null
    private val tempViews = mutableListOf<View>()

    private fun safeRemoveView(v: View?) {
        v ?: return
        tempViews.remove(v)
        try {
            windowManager?.removeView(v)
        } catch (_: Exception) {
        }
    }

    private fun safeAddCorner(value: String, place: Int, size: Float, autoRemoveMs: Long = 0L): TextView? {
        return try {
            val view = TextView(this).apply {
                text = value
                textSize = size
                setTextColor(Color.WHITE)
                setBackgroundColor(Color.parseColor("#CC000000"))
                setPadding(24, 12, 24, 12)
            }
            val params = WindowManager.LayoutParams(
                -2, -2,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT
            )
            params.gravity = place
            windowManager?.addView(view, params)
            if (autoRemoveMs > 0L) {
                tempViews.add(view)
                handler.postDelayed({ safeRemoveView(view) }, autoRemoveMs)
            }
            view
        } catch (_: Exception) {
            null
        }
    }

    private fun hideBadge() {
        badge?.let { safeRemoveView(it) }
        badge = null
    }

    private val timerRunnable = object : Runnable {
        override fun run() {
            tick()
            handler.postDelayed(this, 1000)
        }
    }

    private fun restoreAccessibility() {
        if (!prefs.getBoolean("kiosk_on", false)) return
        if (checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return
        val secure = android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        val mine = android.content.ComponentName(this, AppBlockService::class.java)
        val current = android.provider.Settings.Secure.getString(contentResolver, secure).orEmpty()
        if (current.split(":").any { android.content.ComponentName.unflattenFromString(it) == mine }) return
        val list = if (current.isEmpty()) mine.flattenToString() else current + ":" + mine.flattenToString()
        android.provider.Settings.Secure.putString(contentResolver, secure, list)
        android.provider.Settings.Secure.putInt(contentResolver, android.provider.Settings.Secure.ACCESSIBILITY_ENABLED, 1)
    }

    private var beats = 0

    private fun scheduleRestart() {
        val intent = Intent(this, BootReceiver::class.java).setAction("restart")
        val pending = PendingIntent.getBroadcast(
            this, 1, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        getSystemService(AlarmManager::class.java).setAndAllowWhileIdle(
            AlarmManager.ELAPSED_REALTIME_WAKEUP,
            SystemClock.elapsedRealtime() + 60_000, pending
        )
    }

    private fun tick() {
        if (!prefs.getBoolean("is_running", false)) {
            hideBadge()
            removeWarningOverlay()
            removeLockOverlay()
            return
        }
        Rules.newDay(prefs)
        restoreAccessibility()
        if (beats++ % 30 == 0) scheduleRestart()
        if (prefs.getBoolean("reset_warning_flag", false)) {
            warningShownForCurrentSession = false
            removeWarningOverlay()
            prefs.edit().putBoolean("reset_warning_flag", false).apply()
        }
        val now = System.currentTimeMillis()
        val rest = Rules.num(prefs, "rest", 5)
        if (!getSystemService(PowerManager::class.java).isInteractive) {
            if (screenOffSince == 0L) screenOffSince = now
            return
        }
        if (screenOffSince != 0L && now - screenOffSince >= rest * 60_000L) watched = 0
        screenOffSince = 0L

        prefs.getString("message", null)?.let {
            prefs.edit().remove("message").apply()
            safeAddCorner("💬 $it", Gravity.TOP or Gravity.CENTER_HORIZONTAL, 30f, 15_000L)
        }
        val app = prefs.getString("current_app", null)
        val free = app != null && Rules.free(prefs, app)
        val remaining = prefs.getInt("remaining_seconds", 0)
        val reason = Rules.blockReason(prefs)
        if (reason != null || (remaining <= 0 && !free)) {
            hideBadge()
            removeWarningOverlay()
            if (isLocked && lockReason != reason) removeLockOverlay()
            if (!isLocked) {
                lockReason = reason
                showLockOverlay()
            }
            return
        }
        removeLockOverlay()
        if (!free && remaining <= 300 && !warningShownForCurrentSession) {
            warningShownForCurrentSession = true
            showFiveMinuteWarningOverlay(remaining)
        }
        if (badge == null) badge = safeAddCorner("", Gravity.TOP or Gravity.END, 16f)
        badge?.text = if (free) "∞" else "⏱ %d:%02d".format(remaining / 60, remaining % 60)
        val e = prefs.edit()
        if (!free) e.putInt("remaining_seconds", (remaining - 1).coerceAtLeast(0))
        if (app != null) {
            val key = "log:${Rules.day()}:$app"
            e.putInt(key, prefs.getInt(key, 0) + 1)
            if (Rules.over(prefs, app)) startActivity(
                Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        val limit = Rules.num(prefs, "watch", 30) * 60
        if (limit > 0 && ++watched >= limit) {
            watched = 0
            e.putLong("break_until", now + rest * 60_000L)
        }
        e.apply()
    }

    override fun onCreate() {
        super.onCreate()
        startForegroundNotification()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        handler.post(timerRunnable)
        remote.start()
    }

    private fun startForegroundNotification() {
        val channelId = "tv_guard_channel"
        val channel = NotificationChannel(channelId, "TV Kids Guard", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)

        val notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("Đang quản lý thời gian xem TV")
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .build()
        startForeground(1, notification)
    }

    private fun showFiveMinuteWarningOverlay(remainingSec: Int) {
        isWarningVisible = true
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_FULLSCREEN,
            PixelFormat.TRANSLUCENT
        )

        val mins = (remainingSec + 59) / 60
        val ackButton = Button(this).apply {
            text = "Dạ con biết rồi"
            textSize = 22f
            setPadding(48, 24, 48, 24)
            setOnClickListener { removeWarningOverlay() }
        }

        warningView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#E6111827"))
            setPadding(80, 80, 80, 80)
            isFocusableInTouchMode = true

            addView(TextView(context).apply {
                text = "SẮP HẾT GIỜ XEM TV!"
                textSize = 38f
                setTextColor(Color.parseColor("#FBBF24"))
                gravity = Gravity.CENTER
            })

            addView(TextView(context).apply {
                text = "Thời gian xem chỉ còn khoảng $mins phút. Bé chuẩn bị nghỉ nhé!"
                textSize = 22f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(0, 24, 0, 40)
            })

            addView(ackButton)
        }

        try {
            windowManager?.addView(warningView, params)
            ackButton.requestFocus()
        } catch (_: Exception) {
            warningView = null
            isWarningVisible = false
        }
    }

    private fun removeWarningOverlay() {
        warningView?.let {
            safeRemoveView(it)
            warningView = null
        }
        isWarningVisible = false
    }

    private fun showLockOverlay() {
        isLocked = true
        try {
            getSystemService(android.media.AudioManager::class.java).requestAudioFocus(audioFocus)
        } catch (_: Exception) {
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_FULLSCREEN,
            PixelFormat.TRANSLUCENT
        )

        lockView = object : LinearLayout(this) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#F20F172A"))
            setPadding(80, 80, 80, 80)

            val title = TextView(context).apply {
                text = lockReason ?: "ĐÃ HẾT GIỜ XEM TV!"
                textSize = 36f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
            }

            val sub = TextView(context).apply {
                text = "Nghỉ ngơi mắt hoặc học bài nhé. Bố mẹ nhập mã PIN để mở thêm giờ:"
                textSize = 18f
                setTextColor(Color.LTGRAY)
                setPadding(0, 20, 0, 30)
                gravity = Gravity.CENTER
            }

            val pinInput = EditText(context).apply {
                hint = "Nhập mã PIN"
                inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
                setTextColor(Color.WHITE)
                setHintTextColor(Color.GRAY)
                textSize = 24f
                gravity = Gravity.CENTER
                width = 500
            }

            val statusText = TextView(context).apply {
                setTextColor(Color.RED)
                textSize = 16f
                setPadding(0, 10, 0, 16)
            }

            val unlockBtn = Button(context).apply {
                text = "Mở khóa (+30 phút)"
                textSize = 18f
                setOnClickListener {
                    if (PinSecurity.verify(prefs, pinInput.text.toString())) {
                        prefs.edit()
                            .putInt("remaining_seconds", maxOf(prefs.getInt("remaining_seconds", 0), 1800))
                            .putLong("override_until", System.currentTimeMillis() + 1_800_000)
                            .putBoolean("force_lock", false)
                            .putBoolean("reset_warning_flag", true)
                            .commit()
                        removeLockOverlay()
                        reopenChildApp()
                    } else {
                        statusText.text = "Sai mã PIN! Thử lại."
                        pinInput.text.clear()
                    }
                }
            }

            val remainingPlays = mathEngine.remainingBonusPlaysToday()
            val playGameBtn = Button(context).apply {
                val mins = mathEngine.rewardSecondsPerQuestion / 60
                text = if (remainingPlays > 0) {
                    "Đố vui học tập (+$mins phút, còn $remainingPlays lượt hôm nay)"
                } else {
                    "Hôm nay đã hết lượt thưởng Toán"
                }
                textSize = 18f
                isEnabled = remainingPlays > 0
                setOnClickListener {
                    openMathQuiz(statusText, this)
                }
            }

            gameFeedbackText = TextView(context).apply {
                textSize = 20f
                gravity = Gravity.CENTER
                setPadding(0, 12, 0, 12)
            }

            gameContainer = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(0, 20, 0, 0)
            }

            addView(title)
            addView(sub)
            addView(pinInput)
            addView(statusText)
            addView(unlockBtn)
            if (lockReason == null) addView(playGameBtn)
            addView(gameFeedbackText)
            addView(gameContainer)
        }

        try {
            windowManager?.addView(lockView, params)
        } catch (_: Exception) {
            lockView = null
            isLocked = false
        }
    }

    private fun openMathQuiz(lockStatusText: TextView, playGameBtn: Button) {
        val container = gameContainer ?: return
        val remainingPlays = mathEngine.remainingBonusPlaysToday()
        val requiredStreak = mathEngine.getRequiredStreak()

        if (remainingPlays <= 0) {
            playGameBtn.isEnabled = false
            playGameBtn.text = "Hôm nay đã hết lượt thưởng Toán"
            gameFeedbackText?.setTextColor(Color.YELLOW)
            gameFeedbackText?.text = "Đã đạt giới hạn thưởng hôm nay. Nhờ bố mẹ nhập mã PIN nhé."
            return
        }

        val q = mathEngine.generateQuestion()
        currentQuestion = q
        container.removeAllViews()

        lockView?.let {
            for (i in 0 until it.childCount) {
                val child = it.getChildAt(i)
                if (child !== container && child !== gameFeedbackText) child.visibility = View.GONE
            }
        }

        container.addView(TextView(this).apply {
            text = "🦉 Cú Mèo đố bé   " + "⭐".repeat(currentStreak) + "☆".repeat((requiredStreak - currentStreak).coerceAtLeast(0))
            textSize = 18f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 10)
        })

        val questionView = TextView(this).apply {
            text = q.prompt
            textSize = 32f
            setTextColor(Color.parseColor("#38BDF8"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 20)
        }
        container.addView(questionView)
        questionView.scaleX = 0.5f
        questionView.scaleY = 0.5f
        questionView.animate().scaleX(1f).scaleY(1f).setDuration(350)
            .setInterpolator(android.view.animation.OvershootInterpolator()).start()

        Regex("(\\d+) ([+-]) (\\d+) = \\?").matchEntire(q.prompt)?.destructured?.let { (x, op, y) ->
            val a = x.toInt()
            val b = y.toInt()
            if (a <= 10 && b <= 10) {
                val fruit = listOf("🍎", "🍓", "🍊", "🐥", "🐠", "🎈").random()
                container.addView(TextView(this).apply {
                    text = if (op == "+") fruit.repeat(a) + "  ➕  " + fruit.repeat(b)
                    else fruit.repeat(a) + "  bớt đi " + b
                    textSize = 24f
                    setTextColor(Color.WHITE)
                    gravity = Gravity.CENTER
                    setPadding(0, 0, 0, 16)
                })
            }
        }

        val colors = listOf("#EF4444", "#F59E0B", "#10B981").shuffled()
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        q.choices.forEach { choice ->
            val btn = Button(this).apply {
                text = choice
                textSize = 30f
                setTextColor(Color.WHITE)
                val shape = android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = 40f
                    setColor(Color.parseColor(colors[row.childCount % colors.size]))
                }
                background = shape
                setOnFocusChangeListener { v, focused ->
                    shape.setStroke(if (focused) 8 else 0, Color.WHITE)
                    v.animate().scaleX(if (focused) 1.2f else 1f).scaleY(if (focused) 1.2f else 1f).setDuration(150).start()
                }
                setPadding(48, 24, 48, 24)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(16, 0, 16, 0) }

                setOnClickListener {
                    lockStatusText.text = ""
                    if (choice == q.correctAnswer) {
                        currentStreak++
                        if (currentStreak >= requiredStreak) {
                            if (mathEngine.consumeBonusPlay()) {
                                val currentRem = prefs.getInt("remaining_seconds", 0).coerceAtLeast(0)
                                val updatedRem = currentRem + mathEngine.rewardSecondsPerQuestion
                                prefs.edit()
                                    .putInt("remaining_seconds", updatedRem)
                                    .putBoolean("force_lock", false)
                                    .putBoolean("reset_warning_flag", false)
                                    .commit()

                                warningShownForCurrentSession = true
                                currentStreak = 0
                                container.removeAllViews()
                                removeWarningOverlay()
                                removeLockOverlay()

                                safeAddCorner(
                                    "🎉🏆 Bé giỏi quá! Thêm ${mathEngine.rewardSecondsPerQuestion / 60} phút 🌟",
                                    Gravity.CENTER,
                                    36f,
                                    3000L
                                )

                                if (Rules.blockReason(prefs) == null) {
                                    reopenChildApp()
                                }
                            }
                        } else {
                            gameFeedbackText?.setTextColor(Color.parseColor("#4ADE80"))
                            gameFeedbackText?.text = "🎉 Đúng rồi! Còn ${requiredStreak - currentStreak} ngôi sao nữa nhé."
                            openMathQuiz(lockStatusText, playGameBtn)
                        }
                    } else {
                        currentStreak = 0
                        gameFeedbackText?.setTextColor(Color.parseColor("#F87171"))
                        gameFeedbackText?.text = "🤗 Gần đúng rồi! Mình thử lại từ đầu nhé."
                        openMathQuiz(lockStatusText, playGameBtn)
                    }
                }
            }
            row.addView(btn)
        }

        container.addView(row)
        container.addView(Button(this).apply {
            text = "Quay lại"
            setOnClickListener {
                removeLockOverlay()
                showLockOverlay()
            }
        })
        row.getChildAt(0)?.requestFocus()
    }

    private fun reopenChildApp() {
        val allowed = prefs.getStringSet("allowed_apps", emptySet()).orEmpty()
        val current = prefs.getString("current_app", null)
        val candidates = (listOfNotNull(current?.takeIf { it in allowed && it != packageName }) +
            allowed.filter { it != packageName })
            .distinct()
            .filter { !Rules.over(prefs, it) }

        val target = candidates.firstNotNullOfOrNull {
            packageManager.getLeanbackLaunchIntentForPackage(it)
                ?: packageManager.getLaunchIntentForPackage(it)
        } ?: return

        try {
            startActivity(target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
        }
    }

    private fun removeLockOverlay() {
        lockView?.let {
            safeRemoveView(it)
            lockView = null
        }
        isLocked = false
        try {
            getSystemService(android.media.AudioManager::class.java).abandonAudioFocusRequest(audioFocus)
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(timerRunnable)
        remote.close()
        hideBadge()
        removeWarningOverlay()
        removeLockOverlay()
        tempViews.toList().forEach { safeRemoveView(it) }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
