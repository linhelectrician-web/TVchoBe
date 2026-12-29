package com.example.tvkidsguard

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import java.text.SimpleDateFormat
import java.util.*

object Rules {
    fun prefs(c: Context): SharedPreferences = c.getSharedPreferences("KidsGuardPrefs", Context.MODE_PRIVATE)
    fun day(offset: Int = 0): String = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        .format(Calendar.getInstance().apply { add(Calendar.DATE, offset) }.time)
    fun num(p: SharedPreferences, k: String, d: Int) = p.getString(k, null)?.toIntOrNull() ?: d

    private fun inWindow(w: String): Boolean {
        val m = Regex("(\\d{1,2}):(\\d{2})-(\\d{1,2}):(\\d{2})").matchEntire(w.trim()) ?: return false
        val (a, b, c, d) = m.destructured
        val start = a.toInt() * 60 + b.toInt()
        val end = c.toInt() * 60 + d.toInt()
        val cal = Calendar.getInstance()
        val now = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return if (start <= end) now in start until end else now >= start || now < end
    }

    fun blockReason(p: SharedPreferences): String? {
        val t = System.currentTimeMillis()
        if (p.getBoolean("force_lock", false)) return "BỐ MẸ ĐÃ KHÓA TV"
        if (t < p.getLong("override_until", 0)) return null
        if (inWindow(p.getString("sleep", "21:00-06:30")!!)) return "ĐẾN GIỜ ĐI NGỦ"
        if (!p.getBoolean("holiday", false) && inWindow(p.getString("study", "")!!)) return "ĐẾN GIỜ HỌC BÀI"
        if (t < p.getLong("break_until", 0)) return "NGHỈ MẮT MỘT CHÚT"
        return null
    }

    fun weekend(date: String): Boolean {
        val cal = Calendar.getInstance().apply { time = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(date)!! }
        return cal.get(Calendar.DAY_OF_WEEK).let { it == Calendar.SATURDAY || it == Calendar.SUNDAY }
    }

    fun checkClockTamper(p: SharedPreferences): Boolean {
        val nowWall = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()
        val lastWall = p.getLong("last_wall_ms", 0L)
        val lastElapsed = p.getLong("last_elapsed_ms", 0L)

        var tampered = false
        if (lastWall > 0L && lastElapsed > 0L && nowElapsed > lastElapsed) {
            val elapsedDelta = nowElapsed - lastElapsed
            val wallDelta = nowWall - lastWall
            if (wallDelta < elapsedDelta - 60_000L) {
                tampered = true
            }
        }
        p.edit()
            .putLong("last_wall_ms", nowWall)
            .putLong("last_elapsed_ms", nowElapsed)
            .putBoolean("clock_tampered", p.getBoolean("clock_tampered", false) || tampered)
            .apply()
        return p.getBoolean("clock_tampered", false)
    }

    fun newDay(p: SharedPreferences) {
        checkClockTamper(p)
        val last = p.getString("day", "")!!
        if (last == day() && !p.getBoolean("reset", false)) return
        var bank = p.getInt("bank", 0)
        if (last.isNotEmpty() && last != day() && !weekend(last))
            bank = minOf(bank + p.getInt("remaining_seconds", 0), num(p, "cap", 60) * 60)
        val free = weekend(day()) || p.getBoolean("holiday", false)
        var seconds = (if (free) num(p, "weekend", 90) else num(p, "weekday", 60)) * 60
        val e = p.edit()
        if (weekend(day()) && last != day()) { seconds += bank; bank = 0 }
        e.putString("day", day())
            .putInt("remaining_seconds", seconds)
            .putInt("bank", bank)
            .putInt("bonus_count", 0)
            .putString("bonus_date", day())
            .putBoolean("clock_tampered", false)
            .putBoolean("reset", false)
        val keep = (0..6).map { day(-it) }
        p.all.keys.filter { it.startsWith("log:") && it.split(":")[1] !in keep }.forEach { e.remove(it) }
        e.apply()
    }

    fun free(p: SharedPreferences, app: String) = num(p, "lim:$app", -1) == 0
    fun over(p: SharedPreferences, app: String): Boolean {
        val limit = num(p, "lim:$app", -1)
        return limit > 0 && p.getInt("log:${day()}:$app", 0) >= limit * 60
    }

    fun chart(c: Context): String = (6 downTo 0).joinToString("") { i ->
        val d = day(-i)
        val min = prefs(c).all.filterKeys { it.startsWith("log:$d:") }.values.sumOf { it as Int } / 60
        "<div>${d.substring(5)} <span style='display:inline-block;height:12px;background:#38bdf8;width:${minOf(min, 240)}px'></span> $min phút</div>"
    }

    fun report(c: Context): String = (0..6).joinToString("\n") { i ->
        val d = day(-i)
        val rows = prefs(c).all.filterKeys { it.startsWith("log:$d:") }.map { (k, v) ->
            val pkg = k.substringAfterLast(":")
            val name = try {
                c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(pkg, 0)).toString()
            } catch (e: Exception) { pkg }
            "  $name: ${(v as Int) / 60} phút"
        }
        if (rows.isEmpty()) "" else "$d\n${rows.joinToString("\n")}"
    }.trim().ifEmpty { "Chưa có dữ liệu" }
}
