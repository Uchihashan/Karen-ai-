package com.karen.ai

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import android.os.SystemClock
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.vision.core.ImageProcessingOptions
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult

class HandGestureAnalyzer(
    private val landmarker: HandLandmarker,
    private val onGesture: (String) -> Unit,
    initialCustomTemplates: Map<String, FloatArray> = emptyMap(),
    private val onPose: ((FloatArray) -> Unit)? = null
) : ImageAnalysis.Analyzer {
    @Volatile private var customTemplates: Map<String, FloatArray> = initialCustomTemplates

    fun updateCustomTemplates(templates: Map<String, FloatArray>) {
        customTemplates = templates
    }
    private var lastGesture = ""
    private var lastEmitAt = 0L

    override fun analyze(imageProxy: ImageProxy) {
        try {
            val bitmap = imageProxy.toBitmap()
            val mpImage = BitmapImageBuilder(bitmap).build()
            try {
                val processing = ImageProcessingOptions.builder()
                    .setRotationDegrees(imageProxy.imageInfo.rotationDegrees)
                    .build()
                val result = landmarker.detectForVideo(mpImage, processing, SystemClock.uptimeMillis())
                val gesture = classify(result)
                val now = System.currentTimeMillis()
                if (gesture.isEmpty()) {
                    lastGesture = ""
                } else if (gesture != lastGesture && now - lastEmitAt > 650L) {
                    lastGesture = gesture
                    lastEmitAt = now
                    onGesture(gesture)
                }
            } finally {
                mpImage.close()
                bitmap.recycle()
            }
        } catch (_: Exception) {
            // Frames may be dropped while the device is busy.
        } finally {
            imageProxy.close()
        }
    }

    private fun classify(result: HandLandmarkerResult): String {
        val hands = result.landmarks()
        if (hands.isEmpty()) return ""
        val p = hands[0]
        if (p.size < 21) return ""
        val pose = poseVector(p)
        onPose?.invoke(pose)
        matchCustomPose(pose)?.let { return "CUSTOM_$it" }
        fun up(tip: Int, pip: Int) = p[tip].y() < p[pip].y()
        val index = up(8, 6)
        val middle = up(12, 10)
        val ring = up(16, 14)
        val pinky = up(20, 18)
        val thumbDx = p[4].x() - p[2].x()
        val thumbDy = p[4].y() - p[2].y()
        val thumbExtended = thumbDx * thumbDx + thumbDy * thumbDy > 0.01f
        val thumbUp = p[4].y() < p[3].y() && thumbExtended
        val thumbDown = p[4].y() > p[3].y() && thumbExtended
        val dx = p[4].x() - p[8].x()
        val dy = p[4].y() - p[8].y()
        val pinch = dx * dx + dy * dy < 0.003025f
        return when {
            pinch -> "PINCH"
            index && middle && ring && pinky -> "OPEN_PALM"
            !index && !middle && !ring && !pinky && !thumbExtended -> "FIST"
            index && middle && !ring && !pinky -> "VICTORY"
            index && !middle && !ring && !pinky -> "POINT"
            thumbUp && !index && !middle && !ring && !pinky -> "THUMBS_UP"
            thumbDown && !index && !middle && !ring && !pinky -> "THUMBS_DOWN"
            else -> ""
        }
    }

    private fun poseVector(points: List<com.google.mediapipe.tasks.components.containers.NormalizedLandmark>): FloatArray {
        val originX = points[0].x()
        val originY = points[0].y()
        val dx = points[9].x() - originX
        val dy = points[9].y() - originY
        val scale = kotlin.math.sqrt(dx * dx + dy * dy).coerceAtLeast(0.05f)
        val vector = FloatArray(42)
        for (index in 0 until 21) {
            vector[index * 2] = (points[index].x() - originX) / scale
            vector[index * 2 + 1] = (points[index].y() - originY) / scale
        }
        return vector
    }

    private fun matchCustomPose(pose: FloatArray): String? {
        var bestName: String? = null
        var bestDistance = 0.30f
        for ((name, template) in customTemplates) {
            if (template.size != pose.size) continue
            var sum = 0f
            for (index in pose.indices) {
                val delta = pose[index] - template[index]
                sum += delta * delta
            }
            val distance = kotlin.math.sqrt(sum / pose.size)
            if (distance < bestDistance) {
                bestDistance = distance
                bestName = name
            }
        }
        return bestName
    }

    companion object {
        const val MODEL_URL = "https://storage.googleapis.com/mediapipe-models/hand_landmarker/hand_landmarker/float16/1/hand_landmarker.task"
    }
}
