package com.hisbaan.notiq.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DiagnosticsLogTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `file is trimmed to whole entries once it passes the cap`() {
        val file = folder.root.resolve("diagnostics.txt")
        val log = DiagnosticsLog(file) { it.run() }
        // Multi-line events whose body lines look like entry starts, to check the cut point.
        val body = "line\n12:00:00 not an entry\n" + "x".repeat(1_000)
        repeat(1_500) { log.event("event $it\n$body") }

        val text = file.readText()
        assertTrue("file is ${text.length} chars", text.length <= 512 * 1024)
        assertTrue(text.length > 128 * 1024)
        assertTrue(Regex("""^\d\d:\d\d:\d\d event \d+""").containsMatchIn(text))
        assertTrue(text.trimEnd().endsWith("x".repeat(1_000)))
        assertTrue(text.contains("event 1499"))
    }

    @Test
    fun `memory updates immediately and clearing is ordered with queued writes`() {
        val file = folder.root.resolve("diagnostics.txt")
        val pending = mutableListOf<Runnable>()
        val log = DiagnosticsLog(file) { pending.add(it) }
        log.event("first")
        assertTrue(log.export().contains("first"))
        log.clear()
        assertTrue(log.events.value.isEmpty())
        log.event("second")
        assertFalse(file.exists())
        pending.forEach { it.run() }
        assertFalse(file.readText().contains("first"))
        assertTrue(file.readText().contains("second"))
    }

    @Test
    fun `without a debug file only the newest 300 events are retained and no work is queued`() {
        val log = DiagnosticsLog(null) { error("unexpected file operation") }
        repeat(400) { log.event("event $it") }
        assertEquals((399 downTo 100).map { "event $it" }, log.events.value.map { it.text })
    }
}
