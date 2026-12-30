package com.hisbaan.notiq.codes

import com.hisbaan.notiq.NotiqApp
import com.hisbaan.notiq.actions.CodeNotification
import com.hisbaan.notiq.core.Code
import com.hisbaan.notiq.core.CodeFilter
import com.hisbaan.notiq.fill.FillService
import com.hisbaan.notiq.notification.ReadNotification
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Apply source, redaction and freshness checks before dispatching code actions. */
class CodePipeline(private val app: NotiqApp) {
    /** Touched only on the main thread (app.scope). */
    private val filter = CodeFilter()

    private val _recent = MutableStateFlow<List<Code>>(emptyList())

    /** In-memory history, newest first. Pruned on insertion and when the home screen opens. */
    val recent: StateFlow<List<Code>> = _recent

    fun onNotification(notification: ReadNotification) {
        // Settings may still be loading when the listener starts the process.
        app.scope.launch {
            val settings = app.settings.current()
            if (!notification.test && !settings.sources.accepts(notification.packageName, notification.sensitive)) {
                if (notification.code != null) {
                    app.diagnostics.event("Ignored code from ${notification.app} due to source settings")
                }
                return@launch
            }
            if (notification.redacted) {
                app.access.onRedacted(notification)
                return@launch
            }
            val message = notification.message ?: return@launch
            val code = notification.code ?: return@launch
            val now = System.currentTimeMillis()
            if (!filter.accept(message, code, now)) return@launch

            val found = Code(code, message, now)
            if (!notification.test) app.desktop.send(code, message.time)
            _recent.update { listOf(found) + it.filter { c -> now - c.at < RECENT_MS } }
            if (settings.copyCodes) app.clipboard.copyCode(code, settings.clearAfterSeconds)
            if (settings.showNotification) CodeNotification.post(app, found, copied = settings.copyCodes)
            app.fill.offer(found)
            if (settings.hideHeadsUp) {
                FillService.instance?.hideHeadsUpSoon(listOfNotNull(message.text.lineSequence().first().take(24), message.sender).filter { it.isNotBlank() })
            }
            app.diagnostics.event("Code from ${message.app}${if (settings.copyCodes) ", copied" else ""}")
        }
    }

    /** Drops expired codes; the home screen calls it when shown. */
    fun prune() {
        val now = System.currentTimeMillis()
        _recent.update { it.filter { c -> now - c.at < RECENT_MS } }
    }

    private companion object {
        const val RECENT_MS = 10 * 60_000L
    }
}
