package com.hisbaan.notiq

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertThrows
import org.junit.Assert.assertNull
import java.io.File
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class DesktopSyncTest {
    private val key = SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")
    private val event = "receive 1700000000000 012345"

    @Test fun onlyNumberedPairingsReceiveCodes() {
        val prefs = mutableMapOf<String, Any>("pair" to "obsolete", "pair-1" to "first", "pair-2" to "second", "next" to 3L)
        assertEquals(mapOf("pair-1" to "first", "pair-2" to "second"), pairingRecords(prefs))
        prefs.remove("pair-1")
        assertEquals(mapOf("pair-2" to "second"), pairingRecords(prefs))
    }

    @Test fun matchesDesktopWireFixture() {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, ByteArray(12) { it.toByte() }))
        assertEquals(File("../protocol/vector.txt").readText().trim(), encodeFrame(cipher, event))
    }

    @Test fun deliveryDiagnosticsUseWireDigestAndSafeFailureLabels() {
        assertEquals("c824e10e40c1", deliveryId(File("../protocol/vector.txt").readText().trim()))
        assertEquals("HTTP 429", deliveryFailure(RelayStatus(429)))
        assertEquals("DNS lookup failed", deliveryFailure(java.net.UnknownHostException("private.example")))
        assertEquals("timeout", deliveryFailure(java.net.SocketTimeoutException(event)))
        assertEquals("TLS failed", deliveryFailure(javax.net.ssl.SSLException(event)))
        assertEquals("network error", deliveryFailure(java.io.IOException(event)))
        assertEquals("local error", deliveryFailure(IllegalStateException(event)))
    }

    @Test fun independentEventsUseFreshNonces() {
        assertNotEquals(seal(key, event), seal(key, event))
    }

    @Test fun confirmationAuthenticatesTheExactPairingFrame() {
        val secret = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8"
        val expected = pairProof(secret, "frame")
        assertEquals("ca228fb258fbccda4b4131a786b4597c2a01afab808668e4f935765320e75540", expected)
        var polls = 0
        runBlocking { awaitConfirmation(expected, Long.MAX_VALUE) { if (++polls == 1) null else expected } }
        assertEquals(2, polls)
        assertThrows(IllegalStateException::class.java) {
            runBlocking { awaitConfirmation(expected, Long.MAX_VALUE) { pairProof(secret, "other") } }
        }
        assertThrows(IllegalStateException::class.java) {
            runBlocking { awaitConfirmation(expected, 0) { expected } }
        }
    }

    @Test fun restoredPairingRequiresItsOriginalUsableKey() {
        val fields = listOf("relay.example", "a".repeat(64), "AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8")
        val record = seal(key, fields.joinToString(" "))
        assertEquals(fields, readPairing(record) { key })
        assertNull(readPairing(record) { null })
        assertNull(readPairing(record) { SecretKeySpec(ByteArray(32), "AES") })
        assertNull(readPairing(record) { throw java.security.UnrecoverableKeyException() })
        assertNull(readPairing("malformed") { key })
    }
}
