package com.hisbaan.notiq

import android.Manifest
import android.companion.AssociationInfo
import android.companion.AssociationRequest
import android.companion.CompanionDeviceManager
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.hisbaan.notiq.diagnostics.TestNotification
import com.hisbaan.notiq.listener.NotiqListener
import com.hisbaan.notiq.settings.NotiqSettings
import com.hisbaan.notiq.shizuku.ShizukuShell
import com.hisbaan.notiq.ui.DiagnosticsActions
import com.hisbaan.notiq.ui.DiagnosticsScreen
import com.hisbaan.notiq.ui.DiagnosticsState
import com.hisbaan.notiq.ui.FillSetup
import com.hisbaan.notiq.ui.FillTestScreen
import com.hisbaan.notiq.ui.HomeScreen
import com.hisbaan.notiq.ui.NotiqTheme
import com.hisbaan.notiq.ui.SettingsScreen
import com.hisbaan.notiq.ui.SetupActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private enum class Screen(val parent: Screen?) {
        HOME(null),
        SETTINGS(HOME),
        FILL_TEST(SETTINGS),
        DIAGNOSTICS(HOME),
    }

    private val app get() = application as NotiqApp
    private var homeRequest by mutableIntStateOf(0)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == ACTION_SHOW_HOME) homeRequest++
    }

    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        app.refreshSetup()
    }

    private val associationLauncher = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        app.refreshSetup()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val setupActions = SetupActions(
            openListenerSettings = {
                startActivity(
                    Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                        .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, NotiqListener.component(this).flattenToString()),
                )
            },
            requestNotifications = { permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
            requestBattery = {
                // The listener needs to process codes while the activity is closed.
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.fromParts("package", packageName, null)))
            },
            openAppInfo = {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            },
            requestShizuku = app.shizuku::requestPermission,
            setUpWithShizuku = { app.scope.launch { app.grants.setUp() } },
            copyAdbCommand = { app.clipboard.copyText("adb command", app.grants.adbCommand) },
        )
        val diagnosticsActions = DiagnosticsActions(
            postTestCode = ::postTestCode,
            rebindListener = { NotiqListener.rebind(app) },
            grantWithShizuku = { app.scope.launch { app.grants.setUp() } },
            revokeWithShizuku = { app.scope.launch { app.grants.revokeSensitive() } },
            associate = ::associate,
            disassociateAll = ::disassociateAll,
            copyLog = {
                lifecycleScope.launch {
                    val log = withContext(Dispatchers.Default) { app.diagnostics.export() }
                    runCatching { app.clipboard.copyText("Notiq diagnostics", log, sensitive = true) }
                        .onFailure { Toast.makeText(this@MainActivity, "Couldn’t copy the log. It may be too large.", Toast.LENGTH_LONG).show() }
                }
            },
            clearLog = app.diagnostics::clear,
        )
        val update = { transform: (NotiqSettings) -> NotiqSettings -> app.scope.launch { app.settings.update(transform) }; Unit }
        setContent {
            NotiqTheme {
                val setup by app.setup.collectAsStateWithLifecycle()
                val shizuku by app.shizuku.state.collectAsStateWithLifecycle()
                val granting by app.grants.running.collectAsStateWithLifecycle()
                val settings by app.settings.settings.collectAsStateWithLifecycle()
                var screen by rememberSaveable(homeRequest) { mutableStateOf(Screen.HOME) }
                val settingsScroll = rememberScrollState()
                BackHandler(enabled = screen.parent != null) { screen.parent?.let { screen = it } }
                when (screen) {
                    Screen.HOME -> key(homeRequest) {
                        val codes by app.pipeline.recent.codes.collectAsStateWithLifecycle()
                        HomeScreen(
                            setup,
                            shizuku,
                            granting,
                            app.grants.adbCommand,
                            codes,
                            setupActions,
                            copyCode = { app.clipboard.copyCode(it, settings?.clearAfterSeconds ?: 0, now = true) },
                            openSettings = { screen = Screen.SETTINGS },
                            openDiagnostics = { screen = Screen.DIAGNOSTICS },
                        )
                    }
                    Screen.SETTINGS -> settings?.let {
                        val fill = FillSetup(
                            serviceOn = setup.fillService,
                            shizukuReady = shizuku == ShizukuShell.State.READY,
                            granting = granting,
                            enableWithShizuku = { app.scope.launch { app.grants.enableFillService() } },
                            openAccessibilitySettings = ::openFillServiceSettings,
                            openTryIt = { screen = Screen.FILL_TEST },
                        )
                        SettingsScreen(it, fill, update, settingsScroll, onBack = { screen = Screen.HOME })
                    }
                    Screen.FILL_TEST -> FillTestScreen(sendTestCode = ::postTestCode, onBack = { screen = Screen.SETTINGS })
                    Screen.DIAGNOSTICS -> {
                        val notifications by app.diagnostics.notifications.collectAsStateWithLifecycle()
                        val events by app.diagnostics.events.collectAsStateWithLifecycle()
                        DiagnosticsScreen(
                            DiagnosticsState(setup, shizuku, granting, notifications, events),
                            diagnosticsActions,
                            onBack = { screen = Screen.HOME },
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        app.refreshSetup()
        app.shizuku.refresh()
        app.pipeline.recent.prune()
    }

    private fun openFillServiceSettings() {
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    private fun postTestCode() {
        Toast.makeText(this, "Posting a test code in 5 s", Toast.LENGTH_SHORT).show()
        app.scope.launch {
            delay(5_000)
            val code = TestNotification.post(app)
            app.diagnostics.event(if (code != null) "Posted test code $code" else "Test code not posted: no notification permission")
        }
    }

    /** Open Android's companion picker so Diagnostics can test listener trust after a rebind. */
    private fun associate() {
        val manager = getSystemService(CompanionDeviceManager::class.java) ?: return
        val request = AssociationRequest.Builder().setSingleDevice(false).build()
        manager.associate(
            request,
            mainExecutor,
            object : CompanionDeviceManager.Callback() {
                override fun onAssociationPending(intentSender: IntentSender) {
                    associationLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
                }

                override fun onAssociationCreated(associationInfo: AssociationInfo) {
                    app.diagnostics.event("Companion association created: ${associationInfo.displayName ?: associationInfo.id}")
                    app.refreshSetup()
                }

                override fun onFailure(error: CharSequence?) {
                    app.diagnostics.event("Companion association failed: $error")
                }
            },
        )
    }

    private fun disassociateAll() {
        val manager = getSystemService(CompanionDeviceManager::class.java) ?: return
        manager.myAssociations.forEach { manager.disassociate(it.id) }
        app.diagnostics.event("Companion associations removed")
        app.refreshSetup()
    }

    companion object {
        const val ACTION_SHOW_HOME = "com.hisbaan.notiq.SHOW_HOME"
    }
}
