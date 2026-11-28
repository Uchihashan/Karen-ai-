package com.karen.ai

import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mediapipe.framework.image.MediaImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.core.ImageProcessingOptions
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URL
import java.util.concurrent.Executors

private const val HAND_MODEL_URL = "https://storage.googleapis.com/mediapipe-models/hand_landmarker/hand_landmarker/float16/1/hand_landmarker.task"

@Composable
fun HandGestureScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var cameraAllowed by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var modelReady by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Preparing hand tracker…") }
    var gesture by remember { mutableStateOf("Show your hand to the camera") }
    var landmarker by remember { mutableStateOf<HandLandmarker?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { cameraAllowed = it }

    LaunchedEffect(Unit) {
        status = "Downloading the hand landmark model…"
        val model = withContext(Dispatchers.IO) {
            val file = File(context.filesDir, "hand_landmarker.task")
            if (!file.exists() || file.length() < 100_000L) {
                runCatching {
                    URL(HAND_MODEL_URL).openStream().use { input ->
                        file.outputStream().use { output -> input.copyTo(output) }
                    }
                }.onFailure { file.delete() }
            }
            file.takeIf { it.exists() && it.length() > 100_000L }
        }
        if (model == null) {
            status = "Could not download hand model. Connect to internet and reopen this screen."
        } else {
            runCatching {
                val modelBuffer = java.nio.ByteBuffer.allocateDirect(model.length().toInt()).apply { put(model.readBytes()); rewind() }
                val base = BaseOptions.builder().setModelAssetBuffer(modelBuffer).build()
                val options = HandLandmarker.HandLandmarkerOptions.builder()
                    .setBaseOptions(base)
                    .setRunningMode(RunningMode.LIVE_STREAM)
                    .setNumHands(2)
                    .setResultListener { result, _ ->
                        val first = result.landmarks().firstOrNull()
                        gesture = if (first == null || first.size < 21) "No hand detected" else classifyHand(
                            first[8].y(), first[6].y(), first[12].y(), first[10].y(),
                            first[16].y(), first[14].y(), first[20].y(), first[18].y()
                        )
                    }
                    .setErrorListener { status = "Hand tracking error: ${it.message ?: "unknown"}" }
                    .build()
                landmarker = HandLandmarker.createFromOptions(context, options)
                modelReady = true
                status = "Hand tracking ready"
            }.onFailure { status = "Hand tracker could not start: ${it.message ?: "unknown"}" }
        }
    }

    DisposableEffect(Unit) {
        onDispose { landmarker?.close(); landmarker = null }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Hand landmarks are processed on-device. The model is downloaded once and stored in app-private storage.", color = MaterialTheme.colorScheme.onSurface)
        Text(status, color = MaterialTheme.colorScheme.primary)
        if (!cameraAllowed) {
            Button(onClick = { permission.launch(Manifest.permission.CAMERA) }) { Text("Allow camera") }
        } else if (modelReady) {
            AndroidView(
                modifier = Modifier.fillMaxWidth().height(330.dp),
                factory = { ctx ->
                    val previewView = PreviewView(ctx)
                    val providerFuture = ProcessCameraProvider.getInstance(ctx)
                    val executor = Executors.newSingleThreadExecutor()
                    providerFuture.addListener({
                        val provider = providerFuture.get()
                        val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
                        val analysis = ImageAnalysis.Builder()
                             .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                            .build()
                        analysis.setAnalyzer(executor) { proxy ->
                            try {
                                val mediaImage = proxy.image ?: return@setAnalyzer
                                val mpImage = MediaImageBuilder(mediaImage).build()
                                val processingOptions = ImageProcessingOptions.builder()
                                    .setRotationDegrees(proxy.imageInfo.rotationDegrees)
                                    .build()
                                landmarker?.detectAsync(mpImage, processingOptions, SystemClock.uptimeMillis())
                            } catch (_: Exception) {
                                // Drop malformed frames; camera analysis must keep flowing.
                            } finally {
                                proxy.close()
                            }
                        }
                        try {
                            provider.unbindAll()
                            provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_FRONT_CAMERA, preview, analysis)
                        } catch (_: Exception) { status = "Unable to start front camera" }
                    }, ContextCompat.getMainExecutor(ctx))
                    previewView
                }
            )
            Text("Detected gesture: $gesture", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
        }
    }
}

private fun classifyHand(
    indexTip: Float, indexPip: Float, middleTip: Float, middlePip: Float,
    ringTip: Float, ringPip: Float, pinkyTip: Float, pinkyPip: Float
): String {
    val index = indexTip < indexPip
    val middle = middleTip < middlePip
    val ring = ringTip < ringPip
    val pinky = pinkyTip < pinkyPip
    return when {
        index && middle && ring && pinky -> "OPEN PALM"
        !index && !middle && !ring && !pinky -> "FIST"
        index && !middle && !ring && !pinky -> "POINT"
        index && middle && !ring && !pinky -> "PEACE"
        else -> "HAND DETECTED"
    }
}
