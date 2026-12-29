package com.example.tvkidsguard

import android.content.Context
import java.net.*

class RemoteServer(private val c: Context) : Thread() {
    private var server: ServerSocket? = null
    private var fails = 0
    private var blockedUntil = 0L

    override fun run() {
        try {
            val s = ServerSocket(8081).also { server = it }
            while (!s.isClosed) try { s.accept().use(::handle) } catch (e: Exception) {}
        } catch (e: Exception) {}
    }

    fun close() { server?.close() }

    private fun handle(socket: Socket) {
        socket.soTimeout = 3000
        val input = socket.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        var length = 0
        while (true) {
            val line = input.readLine() ?: return
            if (line.isEmpty()) break
            if (line.startsWith("Content-Length:", true)) length = line.substringAfter(":").trim().toIntOrNull() ?: 0
        }
        val body = CharArray(length.coerceIn(0, 2000))
        var n = 0
        while (n < body.size) {
            val r = input.read(body, n, body.size - n)
            if (r < 0) break
            n += r
        }
        val form = String(body, 0, n).split("&")
            .filter { it.isNotEmpty() }
            .associate { it.substringBefore("=") to it.substringAfter("=", "") }
        val message = if (form.isEmpty() || "pin" !in form) "" else act(
            form["pin"]!!,
            form["do"] ?: "",
            java.net.URLDecoder.decode(form["msg"] ?: "", "UTF-8").take(100)
        )
        val html = """<meta charset="utf-8"><meta name="viewport" content="width=device-width">
<h2>TV Kids Guard</h2><form method="post">
<p><input name="pin" type="password" inputmode="numeric" placeholder="Mã PIN"></p>
<p><input name="msg" placeholder="Lời nhắn lên tivi"> <button name="do" value="msg">Gửi</button></p>
<button name="do" value="hw">✔ Làm bài xong +15</button> <button name="do" value="room">✔ Dọn phòng +10</button>
<button name="do" value="holiday">Bật/tắt nghỉ lễ, hè</button>
<button name="do" value="view">Xem tình trạng</button> <button name="do" value="add">Cho thêm 30 phút</button>
<button name="do" value="lock">Khóa ngay</button> <button name="do" value="unlock">Bỏ lệnh khóa</button>
</form>$message"""
        val bytes = html.toByteArray()
        socket.getOutputStream().apply {
            write("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
            write(bytes)
            flush()
        }
    }

    private fun act(pin: String, action: String, msg: String): String {
        val p = Rules.prefs(c)
        if (PinSecurity.isDefaultPin(p)) return "Hãy đổi mã PIN trên tivi trước."
        if (System.currentTimeMillis() < blockedUntil) return "Sai quá nhiều lần, chờ 5 phút."
        if (!PinSecurity.verify(p, pin)) {
            if (++fails >= 5) { blockedUntil = System.currentTimeMillis() + 300_000; fails = 0 }
            return "Sai mã PIN"
        }
        fails = 0
        fun bonus(minutes: Int) = p.edit().putInt("remaining_seconds", p.getInt("remaining_seconds", 0) + minutes * 60)
            .putBoolean("reset_warning_flag", true).apply()
        when (action) {
            "msg" -> if (msg.isNotBlank()) p.edit().putString("message", msg).apply()
            "hw" -> bonus(15)
            "room" -> bonus(10)
            "holiday" -> p.edit().putBoolean("holiday", !p.getBoolean("holiday", false)).putBoolean("reset", true).apply()
            "add" -> p.edit().putInt("remaining_seconds", p.getInt("remaining_seconds", 0) + 1800)
                .putLong("override_until", System.currentTimeMillis() + 1_800_000)
                .putBoolean("force_lock", false).putBoolean("reset_warning_flag", true).apply()
            "lock" -> p.edit().putBoolean("force_lock", true).apply()
            "unlock" -> p.edit().putBoolean("force_lock", false).apply()
        }
        val report = Rules.report(c).replace("&", "&amp;").replace("<", "&lt;")
        return "<pre>Nghỉ lễ/hè: ${if (p.getBoolean("holiday", false)) "BẬT" else "tắt"}\nĐể dành: ${p.getInt("bank", 0) / 60} phút\nCòn lại hôm nay: ${p.getInt("remaining_seconds", 0) / 60} phút\n${Rules.blockReason(p) ?: ""}\n\n$report</pre>${Rules.chart(c)}"
    }
}
