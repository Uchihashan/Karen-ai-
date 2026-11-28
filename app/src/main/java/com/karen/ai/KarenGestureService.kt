package com.karen.ai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class KarenGestureService : LifecycleService() {
    private val cameraExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var cameraProvider: ProcessCameraProvider? = null
    private var landmarker: HandLandmarker? = null
    private var stopping = false

    override fun onCreate() {
        super.onCreate()
        startAsForeground()
        loadModelAndStartCamera()
    }

    private fun startAsForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "KAREN Gesture Control", NotificationManager.IMPORTANCE_LOW))
        }
        val stopIntent = Intent(this, KarenGestureService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(this, 2, stopIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setContentTitle("KAREN gesture control is ON")
                .setContentText("Front camera is active for phone-wide gestures.")
                .addAction(android.R.drawable.ic_media_pause, "Stop", stopPending)
                .setOngoing(true)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setSmallIcon(android.R.drawable.ic_menu_camera)
                .setContentTitle("KAREN gesture control is ON")
                .setContentText("Front camera is active for phone-wide gestures.")
                .addAction(android.R.drawable.ic_media_pause, "Stop", stopPending)
                .setOngoing(true)
                .build()
        }
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)
        else startForeground(NOTIFICATION_ID, notification)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_STOP) stopControl()
        return START_NOT_STICKY
    }

    private fun loadModelAndStartCamera() {
        cameraExecutor.execute {
            try {
                val file = File(filesDir, "hand_landmarker.task")
                if (!file.exists() || file.length() < 1_000_000L) {
                    val temporary = File(filesDir, "hand_landmarker.task.download")
                    temporary.delete()
                    val connection = URL(HandGestureAnalyzer.MODEL_URL).openConnection() as HttpURLConnection
                    try {
                        connection.connectTimeout = 15000
                        connection.readTimeout = 45000
                        if (connection.responseCode !in 200..299) throw java.io.IOException("Model download failed")
                        connection.inputStream.use { input -> temporary.outputStream().use { output -> input.copyTo(output) } }
                    } finally {
                        connection.disconnect()
                    }
                    if (temporary.length() < 1_000_000L) {
                        temporary.delete()
                        throw java.io.IOException("Downloaded model is incomplete")
                    }
                    file.delete()
                    if (!temporary.renameTo(file)) throw java.io.IOException("Could not save hand model")
                }
                val base = BaseOptions.builder().setModelAssetBuffer(directBuffer(file.readBytes())).build()
                val options = HandLandmarker.HandLandmarkerOptions.builder()
                    .setBaseOptions(base)
                    .setRunningMode(RunningMode.VIDEO)
                    .setNumHands(1)
                    .setMinHandDetectionConfidence(0.55f)
                    .setMinHandPresenceConfidence(0.55f)
                    .setMinTrackingConfidence(0.55f)
                    .build()
                val model = HandLandmarker.createFromOptions(this, options)
                mainHandler.post {
                    if (stopping) { model.close(); return@post }
                    landmarker = model
                    bindCamera(model)
                }
            } catch (_: Exception) {
                mainHandler.post { stopControl() }
            }
        }
    }

    private fun bindCamera(model: HandLandmarker) {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val provider = future.get()
                cameraProvider = provider
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                val analyzer = HandGestureAnalyzer(
                    model,
                    onGesture = { gesture -> mainHandler.post { applyGesture(gesture) } },
                    initialCustomTemplates = KarenGestureStore.load(this)
                )
                analysis.setAnalyzer(cameraExecutor, analyzer)
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, analysis)
            } catch (_: Exception) {
                stopControl()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun applyGesture(gesture: String) {
        val prefs = getSharedPreferences("karen_settings", MODE_PRIVATE)
        val action = prefs.getString("map_$gesture", defaultAction(gesture)) ?: return
        val service = KarenAccessibilityService.instance
        when (action) {
            "BACK" -> service?.goBack()
            "HOME" -> service?.goHome()
            "RECENTS" -> service?.showRecentApps()
            "SCROLL_UP" -> service?.scroll(false)
            "SCROLL_DOWN" -> service?.scroll(true)
            "TAP_CENTER" -> service?.tapCenter()
            "VOLUME_UP", "VOLUME_DOWN" -> {
                val audio = getSystemService(AUDIO_SERVICE) as AudioManager
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (action == "VOLUME_UP") AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            }
            "MEDIA_TOGGLE" -> {
                val audio = getSystemService(AUDIO_SERVICE) as AudioManager
                audio.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
                audio.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
            }
            "BRIGHTNESS_AUTO" -> {
                if (Settings.System.canWrite(this)) Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC)
            }
            "BRIGHTNESS_UP", "BRIGHTNESS_DOWN" -> {
                if (Settings.System.canWrite(this)) {
                    Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                    val current = Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
                    val delta = if (action == "BRIGHTNESS_UP") 32 else -32
                    Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, (current + delta).coerceIn(10, 255))
                }
            }
        }
    }

    private fun defaultAction(gesture: String): String? = when (gesture) {
        "OPEN_PALM" -> "SCROLL_DOWN"
        "FIST" -> "BACK"
        "VICTORY" -> "HOME"
        "POINT" -> "SCROLL_UP"
        "THUMBS_UP" -> "VOLUME_UP"
        "THUMBS_DOWN" -> "VOLUME_DOWN"
        "PINCH" -> "TAP_CENTER"
        else -> null
    }

    private fun directBuffer(bytes: ByteArray): ByteBuffer = ByteBuffer.allocateDirect(bytes.size).apply { put(bytes); rewind() }

    private fun stopControl() {
        if (stopping) return
        stopping = true
        cameraProvider?.unbindAll()
        landmarker?.close()
        landmarker = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopping = true
        cameraProvider?.unbindAll()
        landmarker?.close()
        cameraExecutor.shutdownNow()
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }


    companion object {
        const val ACTION_STOP = "com.karen.ai.STOP_GESTURES"
        private const val CHANNEL = "karen_gesture_channel"
        private const val NOTIFICATION_ID = 4103
    }
}
