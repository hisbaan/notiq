@file:Suppress("DEPRECATION")

package com.hisbaan.notiq.ui

import android.Manifest
import android.content.pm.PackageManager
import android.hardware.Camera
import android.os.Build
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.google.zxing.BinaryBitmap
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.hisbaan.notiq.NotiqApp
import com.hisbaan.notiq.PairingStep
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DesktopSettings() {
    val sync = (LocalContext.current.applicationContext as NotiqApp).desktop
    val scope = rememberCoroutineScope()
    val pairing by sync.pairing.collectAsState()
    LaunchedEffect(sync) { withContext(Dispatchers.IO) { sync.refresh() } }
    var scanning by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    var stage by remember { mutableStateOf<PairingStep?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        scanning = it
        error = !it
    }
    Section("Desktop sync") {
        if (Build.VERSION.SDK_INT >= 37 && !scanning && !busy) {
            val context = LocalContext.current
            val access = Manifest.permission.ACCESS_LOCAL_NETWORK
            var granted by remember { mutableStateOf(context.checkSelfPermission(access) == PackageManager.PERMISSION_GRANTED) }
            var denied by remember { mutableStateOf(false) }
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
                granted = context.checkSelfPermission(access) == PackageManager.PERMISSION_GRANTED
            }
            val network = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                granted = it
                denied = !it
            }
            if (!granted) {
                Hint("If your relay is on your local network, allow Nearby devices for pairing and code delivery.")
                Button(onClick = { network.launch(access) }) { Text("Allow local network access") }
                if (denied) Hint("You can also grant Nearby devices in Android Settings → Apps → Notiq → Permissions.")
            }
        }
        pairing.orEmpty().forEach { desktop ->
            Hint("Desktop ${desktop.number} · " + (desktop.host ?: "Cannot open saved key. Unpair and scan again."))
            Button(enabled = !busy, onClick = {
                scope.launch(Dispatchers.IO) { sync.forget(desktop.id) }
            }) { Text("Unpair desktop ${desktop.number}") }
        }
        Hint(when (if (busy) stage else null) {
            PairingStep.CHECK -> "Checking the pairing QR…"
            PairingStep.SEND -> "Sending the pairing request to the relay…"
            PairingStep.CONFIRM -> "Waiting for desktop confirmation…"
            PairingStep.SAVE -> "Saving the pairing on this phone…"
            null -> "Only scan a QR from your own notiq pair command. Each paired desktop receives future verification codes."
        })
        if (scanning) {
            Scanner { text ->
                scanning = false
                if (text == null || !text.startsWith("notiq2 ")) error = true
                else pending = text
            }
        }
        pending?.let { qr ->
            val host = qr.substringAfter(" ").substringBefore(" ")
            Hint("Confirm this relay matches your terminal: $host")
            Button(onClick = {
                pending = null
                stage = PairingStep.CHECK
                busy = true
                scope.launch {
                    error = runCatching {
                        withContext(Dispatchers.IO) {
                            sync.pair(qr) { progress -> withContext(Dispatchers.Main) { stage = progress } }
                        }
                    }.isFailure
                    busy = false
                }
            }) { Text("Share codes with this desktop") }
        }
        if (error) Hint(when (stage) {
            null -> "Could not scan the QR. Check camera permission and try again."
            PairingStep.CHECK -> "Could not prepare pairing. Check both clocks and scan a fresh QR."
            PairingStep.SEND -> "Could not send the pairing request. Check relay access from this phone."
            PairingStep.CONFIRM -> "Could not verify desktop confirmation. If the desktop saved a key, run notiq unpair before retrying."
            PairingStep.SAVE -> "Could not save the pairing on this phone. Run notiq unpair on the desktop before retrying."
        })
        Button(enabled = !busy && pairing != null, onClick = {
            error = false
            stage = null
            when {
                pending != null -> pending = null
                scanning -> scanning = false
                else -> permission.launch(Manifest.permission.CAMERA)
            }
        }) { Text(if (scanning || pending != null) "Cancel" else "Scan desktop QR") }
    }
}

// Decode luminance locally. No camera image is saved or sent to another app.
@Composable
private fun Scanner(result: (String?) -> Unit) {
    AndroidView(modifier = Modifier.size(260.dp), factory = { context ->
        SurfaceView(context).apply {
            holder.addCallback(object : SurfaceHolder.Callback {
                var camera: Camera? = null
                override fun surfaceCreated(holder: SurfaceHolder) {
                    runCatching {
                        val cam = Camera.open()
                        camera = cam
                        cam.setPreviewDisplay(holder)
                        val params = cam.parameters
                        if (Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE in params.supportedFocusModes) {
                            params.focusMode = Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE
                            cam.parameters = params
                        }
                        val size = cam.parameters.previewSize
                        cam.setDisplayOrientation(90)
                        var last = 0L
                        cam.setPreviewCallback { bytes, _ ->
                            val now = android.os.SystemClock.elapsedRealtime()
                            if (now - last < 300) return@setPreviewCallback
                            last = now
                            val source = PlanarYUVLuminanceSource(bytes, size.width, size.height,
                                0, 0, size.width, size.height, false)
                            val text = runCatching {
                                QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source))).text
                            }.getOrNull() ?: return@setPreviewCallback
                            cam.setPreviewCallback(null)
                            result(text)
                        }
                        cam.startPreview()
                    }.onFailure { result(null) }
                }
                override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
                override fun surfaceDestroyed(holder: SurfaceHolder) {
                    camera?.release()
                    camera = null
                }
            })
        }
    })
}
