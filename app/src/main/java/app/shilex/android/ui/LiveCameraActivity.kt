package app.shilex.android.ui

import android.Manifest
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Bundle
import android.os.SystemClock
import android.util.Size
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import app.shilex.android.Diag
import app.shilex.android.assistant.Phase
import app.shilex.android.assistant.VoiceSession
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.delay
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

/**
 * Live camera: shows what the camera sees and sends a small picture to the running Gemini Live session
 * about once a second. Jarvis stays quiet about it and answers only when the user asks. Closes itself
 * after five minutes or when the screen is left.
 */
class LiveCameraActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent { ShilexTheme { LiveCameraScreen(onClose = { finish() }) } }
    }

    override fun onStop() {
        super.onStop()
        // Never keep looking (and sending) from the background.
        if (!isChangingConfigurations) finish()
    }
}

@Composable
private fun LiveCameraScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val session = remember { VoiceSession.get(context) }
    val state by session.state.collectAsState()
    var allowed by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED,
        )
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        allowed = result.values.all { it }
    }
    var back by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) { if (!allowed) ask.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)) }
    // Talking needs a running session; start one if the user opened the camera by hand.
    LaunchedEffect(allowed) { if (allowed && state.phase == Phase.Off && state.hasKey) session.start() }
    // Tell Gemini the camera is live every time a (re)connection is up, and that it is off when leaving.
    var noted by remember { mutableStateOf(false) }
    LaunchedEffect(state.phase) {
        if (state.phase == Phase.Connecting || state.phase == Phase.Off) noted = false
        else if (!noted) { session.sendNote(LiveCameraRules.START_NOTE); noted = true }
    }
    DisposableEffect(Unit) { onDispose { session.sendNote(LiveCameraRules.STOP_NOTE) } }
    LaunchedEffect(Unit) { delay(LiveCameraRules.MAX_MS); onClose() }

    Box(Modifier.fillMaxSize()) {
        if (allowed) CameraPreview(back = back, onFrame = session::sendFrame)
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Text(
                when {
                    !allowed -> "Camera aur mic ki ijazat chahiye."
                    !state.hasKey -> "Pehle Gemini key daalo."
                    state.phase == Phase.Connecting -> "Jud raha hai..."
                    else -> "Live camera chalu. Puchho: \"ye kya hai?\". Main tabhi bolunga jab aap puchoge. Tasveer Gemini ko ~1 baar/second jaati hai."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = androidx.compose.ui.graphics.Color.White,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { back = !back }, modifier = Modifier.weight(1f)) { Text("Camera badlo") }
                Button(onClick = onClose, modifier = Modifier.weight(1f)) { Text("Band karo") }
            }
        }
    }
}

@Composable
private fun CameraPreview(back: Boolean, onFrame: (ByteArray) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val view = remember { PreviewView(context) }
    val executor = remember { Executors.newSingleThreadExecutor() }
    DisposableEffect(back) {
        val future = ProcessCameraProvider.getInstance(context)
        var provider: ProcessCameraProvider? = null
        future.addListener({
            runCatching {
                val p = future.get()
                provider = p
                val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
                var last = 0L
                val analysis = ImageAnalysis.Builder()
                    .setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setResolutionStrategy(
                                ResolutionStrategy(Size(LiveCameraRules.MAX_SIDE, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER),
                            ).build(),
                    )
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .build()
                analysis.setAnalyzer(executor) { image ->
                    try {
                        val now = SystemClock.elapsedRealtime()
                        if (LiveCameraRules.shouldSend(now, last)) {
                            last = now
                            val raw = image.toBitmap()
                            val turned = Bitmap.createBitmap(
                                raw, 0, 0, raw.width, raw.height,
                                Matrix().apply { postRotate(image.imageInfo.rotationDegrees.toFloat()) }, true,
                            )
                            onFrame(ByteArrayOutputStream().also { turned.compress(Bitmap.CompressFormat.JPEG, LiveCameraRules.QUALITY, it) }.toByteArray())
                        }
                    } catch (e: Exception) {
                        Diag.w("camera: frame failed (${Diag.clean(e.message)})")
                    } finally {
                        image.close()
                    }
                }
                p.unbindAll()
                p.bindToLifecycle(
                    owner,
                    if (back) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA,
                    preview,
                    analysis,
                )
            }.onFailure { Diag.w("camera: couldn't start (${Diag.clean(it.message)})") }
        }, ContextCompat.getMainExecutor(context))
        onDispose { runCatching { provider?.unbindAll() } }
    }
    AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
}
