package com.hisbaan.notiq

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.DataInputStream
import java.net.URL
import java.security.Key
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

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

internal fun pairProof(key: String, frame: String): String {
    val mac = Mac.getInstance("HmacSHA256")
    mac.init(SecretKeySpec(key.decode(), "HmacSHA256"))
    return mac.doFinal("notiq2 confirm $frame".toByteArray()).joinToString("") { "%02x".format(it) }
}

internal suspend fun awaitConfirmation(expected: String, expires: Long, poll: () -> String?) {
    repeat(20) {
        check(System.currentTimeMillis() < expires)
        val proof = poll()
        if (proof != null) {
            check(System.currentTimeMillis() < expires && MessageDigest.isEqual(expected.toByteArray(), proof.toByteArray()))
            return
        }
        delay(500)
    }
    error("Desktop confirmation timed out")
}

internal fun readPairing(record: String, loadKey: () -> Key?): List<String>? {
    return try {
        val raw = record.decode()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, loadKey() ?: return null, GCMParameterSpec(128, raw, 0, 12))
        val fields = cipher.doFinal(raw, 12, raw.size - 12).decodeToString().split(" ")
        fields.takeIf { it.size == 3 && it[2].decode().size == 32 }
    } catch (_: Exception) {
        // A restored record can outlive its device-bound key. Keep it until explicit unpair.
        null
    }
}

data class PairedDesktop(val id: String, val host: String?) {
    val number get() = id.removePrefix("pair-")
}

internal fun pairingRecords(values: Map<String, *>): Map<String, String> =
    values.mapNotNull { (id, value) ->
        if (id.startsWith("pair-") && value is String) id to value else null
    }.toMap()

private fun alias(id: String) = "notiq-desktop-v1-$id"

enum class PairingStep { CHECK, SEND, CONFIRM, SAVE }

class DesktopSync(private val app: NotiqApp) {
    private val prefs = app.getSharedPreferences("desktop", 0)
    private val state = MutableStateFlow<List<PairedDesktop>?>(null)
    val pairing = state.asStateFlow()
    private val store by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }

    @Synchronized
    fun refresh() {
        state.value = pairingRecords(prefs.all).toSortedMap().map { (id, record) ->
            PairedDesktop(id, restore(id, record)?.first())
        }
    }

    @Synchronized
    private fun restore(id: String, record: String): List<String>? {
        if (prefs.getString(id, null) != record) return null
        return readPairing(record) { store.getKey(alias(id), null) }
    }

    @Synchronized
    fun forget(id: String) {
        prefs.edit().remove(id).apply()
        runCatching { store.deleteEntry(alias(id)) }
        refresh()
    }

    // Caller runs on IO. The one-time QR key wraps an independent phone-generated key.
    suspend fun pair(qr: String, progress: suspend (PairingStep) -> Unit) {
        val parts = qr.split(" ")
        require(parts.size == 5 && parts[0] == "notiq2")
        val (_, host, token, bootstrap, expiry) = parts
        require(host.matches(Regex("[a-zA-Z0-9.-]+(:[0-9]{1,5})?")))
        require(token.matches(Regex("[0-9a-f]{64}")) && bootstrap.decode().size == 32)
        require(expiry.toLong() - System.currentTimeMillis() in 1..120000)
        val key = ByteArray(32).also { SecureRandom().nextBytes(it) }.encode()
        val frame = seal(SecretKeySpec(bootstrap.decode(), "AES"), "pair $key")
        progress(PairingStep.SEND)
        post(host, token, frame)
        progress(PairingStep.CONFIRM)
        awaitConfirmation(pairProof(key, frame), expiry.toLong()) {
            request(host, token, "confirmation", null)
        }
        progress(PairingStep.SAVE)
        save(host, token, key)
    }

    @Synchronized
    private fun save(host: String, token: String, key: String) {
        val number = prefs.getLong("next", 1L)
        val id = "pair-$number"
        val local = KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias(id), KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
        check(prefs.edit().putLong("next", number + 1).putString(id, seal(local, "$host $token $key")).commit())
        refresh()
    }

    fun send(code: String, at: Long) {
        if (!code.matches(Regex("[0-9]{4,10}"))) return
        for ((id, record) in pairingRecords(prefs.all)) {
            app.scope.launch(Dispatchers.IO) {
                runCatching {
                    val (host, token, key) = restore(id, record) ?: return@launch
                    val body = seal(SecretKeySpec(key.decode(), "AES"), "receive $at $code")
                    repeat(3) {
                        if (prefs.getString(id, null) != record || System.currentTimeMillis() - at !in 0 until 120000L) return@launch
                        if (runCatching { post(host, token, body) }.isSuccess) return@launch
                        delay(1500L shl it)
                    }
                }
            }
        }
    }

    private fun post(host: String, token: String, body: String) {
        request(host, token, "code", body)
    }

    private fun request(host: String, token: String, path: String, body: String?): String? {
        val connection = URL("https://$host/v1/$path").openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 5000
            connection.readTimeout = 5000
            connection.useCaches = false
            connection.setRequestProperty("Authorization", "Bearer $token")
            if (body == null) {
                if (connection.responseCode == 204) return null
                check(connection.responseCode == 200)
                return DataInputStream(connection.inputStream).use { input ->
                    val proof = ByteArray(64)
                    input.readFully(proof)
                    check(input.read() == -1)
                    proof.decodeToString()
                }
            }
            connection.doOutput = true
            connection.requestMethod = "POST"
            connection.setFixedLengthStreamingMode(body.length)
            connection.outputStream.use { it.write(body.toByteArray()) }
            check(connection.responseCode == 204)
            return null
        } finally {
            connection.disconnect()
        }
    }
}
