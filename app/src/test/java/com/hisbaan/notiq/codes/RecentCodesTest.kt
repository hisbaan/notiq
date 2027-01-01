package com.hisbaan.notiq.codes

import com.hisbaan.notiq.core.Code
import com.hisbaan.notiq.core.Message
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RecentCodesTest {
    private fun code(value: String, at: Long) = Code(value, Message("key", "app", "App", null, value, at), at)

    @Test
    fun `each code leaves the open screen ten minutes after arrival`() = runTest {
        val history = RecentCodes(this) { currentTime }
        val first = code("123456", currentTime)
        history.add(first)
        advanceTimeBy(60_000)
        val second = code("654321", currentTime)
        history.add(second)
        assertEquals(listOf(second, first), history.codes.value)
        advanceTimeBy(9 * 60_000)
        runCurrent()
        assertEquals(listOf(second), history.codes.value)
        advanceTimeBy(60_000)
        runCurrent()
        assertTrue(history.codes.value.isEmpty())
    }

    @Test
    fun `resume after sleep removes expired codes without waiting for the timer`() = runTest {
        var slept = 0L
        val history = RecentCodes(this) { currentTime + slept }
        history.add(code("123456", currentTime))
        slept = 11 * 60_000L
        history.prune()
        assertTrue(history.codes.value.isEmpty())
    }
}
