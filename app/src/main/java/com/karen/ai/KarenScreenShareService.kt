package com.karen.ai

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.Base64
import android.util.DisplayMetrics
import android.view.WindowManager
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class KarenScreenShareService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    @Volatile private var captureRequested = false
    private var stopping = false
    private lateinit var captureThread: HandlerThread
    private lateinit var captureHandler: Handler
    private val uploadExecutor = Executors.newSingleThreadExecutor()
    private var screenWidth = 0
    private var screenHeight = 0
    private var screenDensity = 0

    override fun onCreate() {
        super.onCreate()
        captureThread = HandlerThread("KarenScreenCapture").also { it.start() }
        captureHandler = Handler(captureThread.looper)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startCapture(intent)
            ACTION_ANALYZE -> {
                if (projection == null) broadcastStatus("Screen Share is not active. Start it first.")
                else {
                    captureRequested = true
                    broadcastStatus("Capturing the current screen. KAREN will analyze it after you approve each request.")
                }
            }
            ACTION_STOP -> stopCapture()
        }
        return START_NOT_STICKY
    }

    private fun startCapture(intent: Intent) {
        if (projection != null) {
            broadcastStatus("Screen Share is already active.")
            return
        }
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        @Suppress("DEPRECATION")
        val resultData = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }
        if (resultCode != Activity.RESULT_OK || resultData == null) {
            broadcastStatus("Screen capture permission was not granted.")
            stopSelf()
            return
        }

        createNotificationChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        try {
            val manager = getSystemService(MediaProjectionManager::class.java)
            projection = manager.getMediaProjection(resultCode, resultData)
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
            screenWidth = metrics.widthPixels
            screenHeight = metrics.heightPixels
            screenDensity = metrics.densityDpi

            val reader = ImageReader.newInstance(screenWidth, screenHeight, PixelFormat.RGBA_8888, 2)
            imageReader = reader
            reader.setOnImageAvailableListener({ source ->
                val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
                if (!captureRequested) {
                    image.close()
                    return@setOnImageAvailableListener
                }
                captureRequested = false
                captureAndUpload(image)
            }, captureHandler)

            projection?.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    stopCapture()
                }
            }, captureHandler)

            virtualDisplay = projection?.createVirtualDisplay(
                "KAREN Screen Share",
                screenWidth,
                screenHeight,
                screenDensity,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                captureHandler
            )
            broadcastStatus("Screen Share is active. Tap Analyze current screen when you want KAREN to inspect it.")
        } catch (error: Exception) {
            broadcastStatus("Could not start Screen Share: \${error.message ?: "Android blocked screen capture"}")
            stopCapture()
        }
    }

    private fun captureAndUpload(image: Image) {
        var bitmap: Bitmap? = null
        var cropped: Bitmap? = null
        try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val paddedWidth = screenWidth + (rowStride - pixelStride * screenWidth) / pixelStride
            bitmap = Bitmap.createBitmap(paddedWidth, screenHeight, Bitmap.Config.ARGB_8888)
            bitmap.copyPixelsFromBuffer(buffer)
            cropped = Bitmap.createBitmap(bitmap, 0, 0, screenWidth, screenHeight)
        } catch (error: Exception) {
            broadcastStatus("Could not capture the screen: \${error.message ?: "image error"}")
        } finally {
            image.close()
            bitmap?.recycle()
        }
        val captured = cropped ?: return
        uploadExecutor.execute {
            try {
                val token = KarenSecurity.getAppToken(this)
                if (token.isBlank()) throw IllegalStateException("Save the private KAREN AI access token before analyzing the screen.")
                val scaled = if (captured.width > 900) {
                    val newHeight = (captured.height * (900f / captured.width)).toInt().coerceAtLeast(1)
                    Bitmap.createScaledBitmap(captured, 900, newHeight, true)
                } else captured
                val output = ByteArrayOutputStream()
                scaled.compress(Bitmap.CompressFormat.JPEG, 65, output)
                if (scaled !== captured) scaled.recycle()
                val encoded = Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
                val connection = (URL("$API_BASE_URL/v1/screen/analyze").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15000
                    readTimeout = 45000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("x-karen-token", token)
                }
                try {
                    val payload = JSONObject()
                        .put("imageBase64", encoded)
                        .put("prompt", "Describe what is visible on my phone screen and help me with the task I may be looking at. Do not assume or perform actions; only explain.")
                        .toString()
                    connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                    val code = connection.responseCode
                    val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                    val body = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val data = JSONObject(body)
                    if (code !in 200..299) throw IllegalStateException(data.optString("error", "Screen analysis failed (HTTP $code)."))
                    val reply = data.optString("reply").trim()
                    if (reply.isBlank()) throw IllegalStateException("KAREN returned an empty screen analysis.")
                    sendBroadcast(Intent(ACTION_RESULT).setPackage(packageName).putExtra(EXTRA_REPLY, reply))
                } finally {
                    connection.disconnect()
                }
            } catch (error: Exception) {
                broadcastStatus("Screen analysis failed: \${error.message ?: "check connection"}")
            } finally {
                captured.recycle()
            }
        }
    }

    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "KAREN Screen Share", NotificationManager.IMPORTANCE_LOW))
    }

    private fun buildNotification(): Notification {
        val analyzeIntent = Intent(this, KarenScreenShareService::class.java).setAction(ACTION_ANALYZE)
        val stopIntent = Intent(this, KarenScreenShareService::class.java).setAction(ACTION_STOP)
        val analyzePending = PendingIntent.getService(this, 4105, analyzeIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stopPending = PendingIntent.getService(this, 4106, stopIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("KAREN Screen Share is ON")
            .setContentText("Screen is captured only when you tap Analyze.")
            .addAction(android.R.drawable.ic_menu_search, "Analyze", analyzePending)
            .addAction(android.R.drawable.ic_media_pause, "Stop", stopPending)
            .setOngoing(true)
            .build()
    }

    private fun broadcastStatus(message: String) {
        sendBroadcast(Intent(ACTION_STATUS).setPackage(packageName).putExtra(EXTRA_STATUS, message))
    }

    private fun stopCapture() {
        if (stopping) return
        stopping = true
        captureRequested = false
        try { virtualDisplay?.release() } catch (_: Exception) {}
        virtualDisplay = null
        try { imageReader?.setOnImageAvailableListener(null, null); imageReader?.close() } catch (_: Exception) {}
        imageReader = null
        try { projection?.stop() } catch (_: Exception) {}
        projection = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        broadcastStatus("Screen Share stopped. No screen frames are being captured.")
        stopSelf()
    }

    override fun onDestroy() {
        stopping = true
        try { virtualDisplay?.release() } catch (_: Exception) {}
        try { imageReader?.close() } catch (_: Exception) {}
        try { projection?.stop() } catch (_: Exception) {}
        uploadExecutor.shutdownNow()
        captureThread.quitSafely()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.karen.ai.SCREEN_SHARE_START"
        const val ACTION_ANALYZE = "com.karen.ai.SCREEN_SHARE_ANALYZE"
        const val ACTION_STOP = "com.karen.ai.SCREEN_SHARE_STOP"
        const val ACTION_STATUS = "com.karen.ai.SCREEN_SHARE_STATUS"
        const val ACTION_RESULT = "com.karen.ai.SCREEN_SHARE_RESULT"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val EXTRA_STATUS = "status"
        const val EXTRA_REPLY = "reply"
        private const val API_BASE_URL = "https://karen-ai-brain.onrender.com"
        private const val CHANNEL = "karen_screen_share_channel"
        private const val NOTIFICATION_ID = 4104
    }
}
