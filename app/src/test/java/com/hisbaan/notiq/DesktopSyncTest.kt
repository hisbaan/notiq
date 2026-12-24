package com.hisbaan.notiq

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.io.File
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class DesktopSyncTest {
    private val key = SecretKeySpec(ByteArray(32) { it.toByte() }, "AES")
    private val event = "receive 1700000000000 012345"

    @Test fun matchesDesktopWireFixture() {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, ByteArray(12) { it.toByte() }))
        assertEquals(File("../protocol/vector.txt").readText().trim(), encodeFrame(cipher, event))
    }

    @Test fun independentEventsUseFreshNonces() {
        assertNotEquals(seal(key, event), seal(key, event))
    }
}
