package com.karen.ai

import android.media.Image
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mediapipe.framework.image.MediaImageBuilder
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarkerResult

class HandGestureAnalyzer(
    private val landmarker: HandLandmarker,
    private val onGesture: (String) -> Unit
) : ImageAnalysis.Analyzer {
    private var lastGesture = ""
    private var lastEmitAt = 0L

    override fun analyze(imageProxy: ImageProxy) {
        try {
            val mediaImage: Image = imageProxy.image ?: return
            val mpImage = MediaImageBuilder(mediaImage).setRotation(imageProxy.imageInfo.rotationDegrees).build()
            try {
                val result = landmarker.detectForVideo(mpImage, System.currentTimeMillis())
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
            }
        } catch (_: Exception) {
            // Frames may be dropped while the device is busy.
        } finally {
            imageProxy.close()
        }
    }

    private fun classify(result: HandLandmarkerResult): String {
        val hands = result.handLandmarks()
        if (hands.isEmpty()) return ""
        val p = hands[0]
        if (p.size < 21) return ""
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

    companion object {
        const val MODEL_URL = "https://storage.googleapis.com/mediapipe-models/hand_landmarker/hand_landmarker/float16/1/hand_landmarker.task"
    }
}
