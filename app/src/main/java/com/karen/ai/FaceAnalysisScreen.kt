package com.karen.ai

import android.Manifest
import android.content.pm.PackageManager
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
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.util.concurrent.Executors

@Composable
fun FaceAnalysisScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var allowed by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var faces by remember { mutableIntStateOf(0) }
    var state by remember { mutableStateOf("Camera paused") }
    var expression by remember { mutableStateOf("Expression: waiting for face") }
    var eyes by remember { mutableStateOf("Eye state: waiting for face") }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Face detection runs on-device. Frames are analysed locally and are not uploaded.", color = MaterialTheme.colorScheme.onSurface)
        if (!allowed) {
            Button(onClick = { request.launch(Manifest.permission.CAMERA) }) { Text("Allow camera") }
        } else {
            AndroidView(
                modifier = Modifier.fillMaxWidth().height(330.dp),
                factory = { ctx ->
                    val previewView = PreviewView(ctx)
                    val providerFuture = ProcessCameraProvider.getInstance(ctx)
                    val executor = Executors.newSingleThreadExecutor()
                    providerFuture.addListener({
                        val provider = providerFuture.get()
                        val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
                        val options = FaceDetectorOptions.Builder()
                            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                            .build()
                        val detector = FaceDetection.getClient(options)
                        val analysis = ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                        analysis.setAnalyzer(executor) { proxy ->
                            val media = proxy.image
                            if (media == null) {
                                proxy.close()
                            } else {
                                detector.process(InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees))
                                    .addOnSuccessListener { result ->
                                        faces = result.size
                                        state = if (result.isEmpty()) "No face detected" else "Face landmarks detected"
                                        val face = result.firstOrNull()
                                        val smile = face?.smilingProbability
                                        val left = face?.leftEyeOpenProbability
                                        val right = face?.rightEyeOpenProbability
                                        expression = smile?.let { "Smile estimate: ${(it * 100).toInt()}%" } ?: "Smile estimate unavailable"
                                        eyes = if (left != null && right != null) "Eye openness — L: ${(left * 100).toInt()}%, R: ${(right * 100).toInt()}%" else "Eye state unavailable"
                                    }
                                    .addOnFailureListener { state = "Face analysis error" }
                                    .addOnCompleteListener { proxy.close() }
                            }
                        }
                        try {
                            provider.unbindAll()
                            provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_FRONT_CAMERA, preview, analysis)
                        } catch (_: Exception) { state = "Unable to start front camera" }
                    }, ContextCompat.getMainExecutor(ctx))
                    previewView
                }
            )
            Text("Faces detected: $faces", color = MaterialTheme.colorScheme.primary)
            Text(state, color = MaterialTheme.colorScheme.onSurface)
            Text(expression, color = MaterialTheme.colorScheme.onSurface)
            Text(eyes, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}
