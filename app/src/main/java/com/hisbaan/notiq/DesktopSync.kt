package com.hisbaan.notiq

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.net.URL
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.HttpsURLConnection

private const val ALIAS = "notiq-desktop-v1"
private fun ByteArray.encode() = Base64.getUrlEncoder().withoutPadding().encodeToString(this)
private fun String.decode() = Base64.getUrlDecoder().decode(this)

internal fun seal(key: SecretKey, text: String): String {
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, key)
    return encodeFrame(cipher, text)
}

internal fun encodeFrame(cipher: Cipher, text: String): String {
    require(cipher.iv.size == 12)
    return (cipher.iv + cipher.doFinal(text.toByteArray())).encode()
}

class DesktopSync(private val app: NotiqApp) {
    private val prefs = app.getSharedPreferences("desktop", 0)
    val paired get() = prefs.contains("pair")
    private val store by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }

    private fun restore(record: String): List<String> {
        val raw = record.decode()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, store.getKey(ALIAS, null), GCMParameterSpec(128, raw, 0, 12))
        return cipher.doFinal(raw, 12, raw.size - 12).decodeToString().split(" ")
    }

    fun forget() {
        prefs.edit().clear().apply()
        store.deleteEntry(ALIAS)
    }

    // Caller runs on IO. The one-time QR key wraps an independent phone-generated key.
    fun pair(qr: String) {
        val parts = qr.split(" ")
        require(parts.size == 5 && parts[0] == "notiq1")
        val (_, host, token, bootstrap, expiry) = parts
        require(host.matches(Regex("[a-zA-Z0-9.-]+(:[0-9]{1,5})?")))
        require(token.matches(Regex("[0-9a-f]{64}")) && bootstrap.decode().size == 32)
        require(expiry.toLong() - System.currentTimeMillis() in 1..120000)
        val key = ByteArray(32).also { SecureRandom().nextBytes(it) }.encode()
        post(host, token, seal(SecretKeySpec(bootstrap.decode(), "AES"), "pair $key"))
        val local = KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
        check(prefs.edit().putString("pair", seal(local, "$host $token $key")).commit())
    }

    fun send(code: String, at: Long) {
        val record = prefs.getString("pair", null) ?: return
        if (!code.matches(Regex("[0-9]{4,10}"))) return
        app.scope.launch(Dispatchers.IO) {
            runCatching {
                val (host, token, key) = restore(record)
                val body = seal(SecretKeySpec(key.decode(), "AES"), "receive $at $code")
                repeat(3) {
                    if (prefs.getString("pair", null) != record || System.currentTimeMillis() - at !in 0 until 120000L) return@launch
                    if (runCatching { post(host, token, body) }.isSuccess) return@launch
                    delay(1500L shl it)
                }
            }
        }
    }

    private fun post(host: String, token: String, body: String) {
        val connection = URL("https://$host/v1/code").openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 5000
            connection.readTimeout = 5000
            connection.doOutput = true
            connection.requestMethod = "POST"
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setFixedLengthStreamingMode(body.length)
            connection.outputStream.use { it.write(body.toByteArray()) }
            check(connection.responseCode == 204)
        } finally {
            connection.disconnect()
        }
    }
}
