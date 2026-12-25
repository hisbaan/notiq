@file:Suppress("DEPRECATION")

package com.hisbaan.notiq.ui

import android.Manifest
import android.hardware.Camera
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
import com.google.zxing.BinaryBitmap
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.hisbaan.notiq.NotiqApp
import com.hisbaan.notiq.Pairing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DesktopSettings() {
    val sync = (LocalContext.current.applicationContext as NotiqApp).desktop
    val scope = rememberCoroutineScope()
    val pairing by sync.pairing.collectAsState()
    LaunchedEffect(sync) { withContext(Dispatchers.IO) { sync.refresh() } }
    val paired = pairing == Pairing.PAIRED || pairing == Pairing.UNREADABLE
    var scanning by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        scanning = it
        error = !it
    }
    Section("Desktop sync") {
        Hint(if (pairing == Pairing.UNREADABLE) "Cannot open the saved desktop key. Unpair here and on the desktop, then scan a new QR."
             else if (busy) "Waiting for desktop confirmation…"
             else if (paired) "Sharing encrypted numeric codes with your desktop."
             else "Only scan a QR from your own notiq pair command. This shares future verification codes.")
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
                busy = true
                scope.launch {
                    error = withContext(Dispatchers.IO) { runCatching { sync.pair(qr) }.isFailure }
                    busy = false
                }
            }) { Text("Share codes with this desktop") }
        }
        if (error) Hint("Could not verify pairing. Check camera permission and the relay. If the desktop saved a key, run notiq unpair before retrying.")
        Button(enabled = !busy && pairing != Pairing.CHECKING, onClick = {
            error = false
            when {
                paired -> scope.launch(Dispatchers.IO) { sync.forget() }
                pending != null -> pending = null
                scanning -> scanning = false
                else -> permission.launch(Manifest.permission.CAMERA)
            }
        }) { Text(if (paired) "Unpair" else if (scanning || pending != null) "Cancel" else "Scan desktop QR") }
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
