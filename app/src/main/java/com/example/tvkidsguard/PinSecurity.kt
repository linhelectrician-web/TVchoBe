package com.example.tvkidsguard

import android.content.SharedPreferences
import java.security.MessageDigest
import java.security.SecureRandom

object PinSecurity {
    private const val KEY_HASH = "parent_pin_hash"
    private const val KEY_SALT = "parent_pin_salt"
    private const val KEY_LEGACY = "parent_pin"

    fun setPin(prefs: SharedPreferences, rawPin: String) {
        val saltBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val saltHex = saltBytes.toHex()
        val hashHex = hash(rawPin, saltHex)
        prefs.edit()
            .putString(KEY_SALT, saltHex)
            .putString(KEY_HASH, hashHex)
            .remove(KEY_LEGACY)
            .commit()
    }

    fun verify(prefs: SharedPreferences, input: String): Boolean {
        val salt = prefs.getString(KEY_SALT, null)
        val storedHash = prefs.getString(KEY_HASH, null)
        if (salt != null && storedHash != null) {
            return constantTimeEquals(hash(input, salt), storedHash)
        }
        val legacy = prefs.getString(KEY_LEGACY, "1234") ?: "1234"
        if (input == legacy) {
            setPin(prefs, input)
            return true
        }
        return false
    }

    fun isDefaultPin(prefs: SharedPreferences): Boolean {
        return !prefs.contains(KEY_HASH) && (prefs.getString(KEY_LEGACY, "1234") ?: "1234") == "1234"
    }

    private fun hash(pin: String, saltHex: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(saltHex.toByteArray(Charsets.UTF_8))
        return md.digest(pin.toByteArray(Charsets.UTF_8)).toHex()
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var diff = 0
        for (i in a.indices) diff = diff or (a[i].code xor b[i].code)
        return diff == 0
    }
}
