package com.hisbaan.notiq.codes

import com.hisbaan.notiq.core.Code
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Main-thread history, newest first. Only wake when the next entry is due to leave. */
internal class RecentCodes(private val scope: CoroutineScope, private val now: () -> Long = System::currentTimeMillis) {
    private val history = MutableStateFlow<List<Code>>(emptyList())
    val codes = history.asStateFlow()
    private var expiry: Job? = null

    fun add(code: Code) = refresh(listOf(code) + history.value)

    // Android can suspend the delay during deep sleep. Recheck wall time on resume.
    fun prune() = refresh(history.value)

    private fun refresh(entries: List<Code>) {
        expiry?.cancel()
        val time = now()
        val active = entries.filter { time - it.at < RETENTION_MS }
        history.value = active
        val oldest = active.minOfOrNull { it.at } ?: return
        expiry = scope.launch {
            delay(oldest + RETENTION_MS - time)
            prune()
        }
    }

    private companion object {
        const val RETENTION_MS = 10 * 60_000L
    }
}
