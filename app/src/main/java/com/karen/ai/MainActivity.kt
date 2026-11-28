package com.karen.ai

import android.Manifest
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.Image
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.hardware.display.DisplayManager
import android.graphics.Bitmap
import android.util.Base64
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicBoolean
import android.os.Bundle
import android.os.Build
import android.net.Uri
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.provider.Settings
import android.view.View
import android.graphics.Color
import android.content.res.ColorStateList
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.ConcurrentLinkedDeque

class MainActivity : ComponentActivity(), TextToSpeech.OnInitListener {
    private lateinit var status: TextView
    private lateinit var gestureText: TextView
    private lateinit var preview: PreviewView
    private lateinit var mapping: Spinner
    private lateinit var language: Spinner
    private lateinit var passphrase: EditText
    private lateinit var currentPassphrase: EditText
    private lateinit var customGestureName: EditText
    private val cameraExecutor = Executors.newSingleThreadExecutor()
    private val aiExecutor = Executors.newSingleThreadExecutor()
    private val aiHistory = mutableListOf<JSONObject>()
    private lateinit var aiTokenInput: EditText
    private lateinit var aiMessageInput: EditText
    private lateinit var aiConversation: TextView
    private val aiApiBaseUrl = "https://karen-ai-brain.onrender.com"
    private var provider: ProcessCameraProvider? = null
    private var tracker: HandLandmarker? = null
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var active = false
    private var currentGesture = ""
    private val poseSamples = ConcurrentLinkedDeque<FloatArray>()
    private var previewAnalyzer: HandGestureAnalyzer? = null
    private var unlockedUntil = 0L
    private var pending = ""
    private lateinit var providerStatus: TextView
    private lateinit var screenPreview: ImageView
    private var screenProjection: MediaProjection? = null
    private var screenVirtualDisplay: android.hardware.display.VirtualDisplay? = null
    private var screenImageReader: ImageReader? = null
    private var latestScreenShotBase64: String? = null
    private val screenHandler = Handler(Looper.getMainLooper())
    private val screenCaptureExecutor = Executors.newSingleThreadExecutor()
    private val screenCaptureBusy = AtomicBoolean(false)
    private var lastScreenFrameAt = 0L
    private val screenCaptureLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK && result.data != null) beginScreenCapture(result.resultCode, result.data!!)
        else setStatus("Screen sharing permission was not granted.")
    }
    private val goodbyeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            stopTracking()
            stopBackgroundGestures()
            stopWakeListening()
            setStatus("KAREN is off. Camera and wake listening stopped.")
        }
    }

    private val permissionRequest = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        when (pending) {
            "camera" -> if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startTracking() else setStatus("Camera permission denied.")
            "voice" -> if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) listen() else setStatus("Microphone permission denied.")
            "wake" -> if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                startWakeListening()
                if (Build.VERSION.SDK_INT >= 33 && result[Manifest.permission.POST_NOTIFICATIONS] == false) setStatus("Wake listening started, but notification permission is off. Android may hide its notification from the notification shade.")
            } else setStatus("Microphone permission denied. Wake listening was not started.")
            "bg_gesture" -> if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                startBackgroundGestures()
                if (Build.VERSION.SDK_INT >= 33 && result[Manifest.permission.POST_NOTIFICATIONS] == false) setStatus("Gesture control started, but notification permission is off. Android may hide its notification from the notification shade.")
            } else setStatus("Camera permission denied. Phone-wide gestures were not started.")
            "full_mode" -> {
                val cameraOk = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                val micOk = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                if (cameraOk) startBackgroundGestures()
                if (micOk) startWakeListening()
                if (!cameraOk || !micOk) setStatus("Full Control Mode needs both camera and microphone permissions.")
                else if (Build.VERSION.SDK_INT >= 33 && result[Manifest.permission.POST_NOTIFICATIONS] == false) setStatus("Control Mode started, but notification permission is off.")
            }
        }
        pending = ""
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        loadAiHistory()
        buildUi()
        ContextCompat.registerReceiver(this, goodbyeReceiver, IntentFilter(KarenWakeService.ACTION_GOODBYE), ContextCompat.RECEIVER_NOT_EXPORTED)
        checkProviderStatus()
    }

    private fun buildUi() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 32, 28, 32)
            setBackgroundColor(Color.rgb(8, 13, 28))
        }
        fun label(s: String, size: Float = 16f) = TextView(this).apply {
            text = s
            textSize = size
            setTextColor(Color.rgb(225, 238, 250))
            setPadding(0, 12, 0, 8)
        }
        fun button(s: String, click: () -> Unit) = Button(this).apply {
            text = s
            setTextColor(Color.rgb(5, 16, 28))
            backgroundTintList = ColorStateList.valueOf(Color.rgb(0, 215, 255))
            setOnClickListener { click() }
        }
        panel.addView(label("KAREN AI", 32f).apply { setTextColor(Color.rgb(0, 215, 255)) })
        panel.addView(label("Tamil • Tanglish • English assistant"))
        status = label("Control Mode OFF. Camera and microphone are inactive.").apply { setTextColor(Color.rgb(0, 215, 255)) }
        panel.addView(status)
        panel.addView(label("HAND GESTURE CONTROL", 20f))
        preview = PreviewView(this).apply { visibility = View.GONE; layoutParams = LinearLayout.LayoutParams(-1, dp(230)) }
        panel.addView(preview)
        gestureText = label("Detected gesture: none")
        panel.addView(gestureText)
        panel.addView(button("Start hand tracking preview") { askCamera() })
        panel.addView(button("Stop hand tracking preview") { stopTracking() })
        panel.addView(button("Start full Control Mode (camera + voice)") { askFullControlMode() })
        panel.addView(button("Stop all Control Mode") { stopAllControlMode() })
        panel.addView(button("Enable gestures across apps") { askBackgroundGestures() })
        panel.addView(button("Stop phone-wide gestures") { stopBackgroundGestures() })
        panel.addView(label("Teach / change gesture action", 20f))
        mapping = Spinner(this)
        mapping.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, listOf("Scroll Down", "Scroll Up", "Back", "Home", "Volume Up", "Volume Down", "Media Play/Pause", "Brightness Up", "Brightness Down", "Tap Center", "Auto Brightness"))
        panel.addView(mapping)
        panel.addView(button("Save action for current gesture") { saveMapping() })
        customGestureName = EditText(this).apply { hint = "Name your custom hand pose"; isSingleLine = true; setTextColor(Color.WHITE); setHintTextColor(Color.GRAY) }
        panel.addView(customGestureName)
        panel.addView(button("Teach and save this pose as a custom gesture") { saveCustomGesture() })
        panel.addView(label("Hold a distinct hand pose steadily for about one second, name it, and choose its action. Custom poses are stored on this phone.", 12f))
        panel.addView(label("Built-in recognition: Open Palm, Fist, Victory, Point, Thumbs Up/Down, Pinch", 13f))
        panel.addView(label("VOICE COMMANDS", 20f))
        language = Spinner(this)
        language.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, listOf("Tamil (Sri Lanka)", "Tamil (India)", "English / Tanglish"))
        panel.addView(language)
        panel.addView(button("Speak a command") { askMicrophone() })
        panel.addView(label("Current device commands use local phrase matching with Android speech recognition.", 12f))
        panel.addView(label("AI PROVIDER CONNECTION", 20f))
        providerStatus = label("Checking Gemini / OpenAI connection...")
        panel.addView(providerStatus)
        panel.addView(label("API keys stay securely in the KAREN AI Brain server's Render Environment. They are never stored in this Android app.", 12f))
        panel.addView(button("Refresh AI connection status") { checkProviderStatus() })
        panel.addView(button("Manage Gemini / OpenAI API keys on Render") {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://dashboard.render.com/web/srv-dc560rui0phs73chmicg")))
        })
        panel.addView(label("SCREEN SHARE", 20f))
        panel.addView(label("Share your screen only after Android permission. Stop sharing at any time. KAREN can analyze the latest captured screen when you ask.", 12f))
        screenPreview = ImageView(this).apply {
            visibility = View.GONE
            adjustViewBounds = true
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams(-1, dp(240))
        }
        panel.addView(screenPreview)
        panel.addView(button("Start screen sharing") { requestScreenShare() })
        panel.addView(button("Stop screen sharing") { stopScreenShare() })
        panel.addView(button("Ask KAREN to analyze shared screen") {
            if (latestScreenShotBase64.isNullOrBlank()) setStatus("Start screen sharing first and wait for the screen preview.")
            else { aiMessageInput.setText("இந்த screen-ல் என்ன இருக்கிறது? இதை analyze செய்து விளக்கவும்."); sendAiMessage() }
        })
        panel.addView(label("KAREN AI BRAIN CHAT", 20f))
        panel.addView(label("Gemini first, OpenAI fallback. Recent chat history stays on this phone. Add the private access token supplied by the app owner.", 12f))
        aiTokenInput = EditText(this).apply {
            hint = "Private KAREN AI access token"
            isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setTextColor(Color.WHITE); setHintTextColor(Color.GRAY)
        }
        panel.addView(aiTokenInput)
        panel.addView(button("Save private AI access token") {
            val token = aiTokenInput.text.toString().trim()
            if (token.length < 24) setStatus("AI access token must be at least 24 characters.")
            else { KarenSecurity.saveAppToken(this, token); aiTokenInput.text.clear(); setStatus("AI access token encrypted and saved on this phone.") }
        })
        panel.addView(button("Clear AI access token") { KarenSecurity.clearAppToken(this); aiTokenInput.text.clear(); setStatus("AI access token cleared.") })
        aiConversation = label("")
        panel.addView(aiConversation)
        renderAiHistory()
        aiMessageInput = EditText(this).apply {
            hint = "Ask KAREN in Tamil, Tanglish, or English..."
            setTextColor(Color.WHITE); setHintTextColor(Color.GRAY)
            minLines = 2; maxLines = 4
        }
        panel.addView(aiMessageInput)
        panel.addView(button("Send to KAREN AI") { sendAiMessage() })
        panel.addView(button("Enable Hello Karen wake listening") { askWakeListening() })
        panel.addView(button("Stop wake listening") { stopWakeListening() })
        panel.addView(label("Wake listening repeatedly uses Android SpeechRecognizer, not a dedicated low-power wake-word chip/model. Battery and offline support vary; the provider may process audio online. A persistent notification stays visible while listening.", 12f))
        panel.addView(button("Enable phone-wide controls") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) })
        panel.addView(label("VOICE PASSPHRASE FOR WAKE CONTROL", 20f))
        panel.addView(label("Security note: this checks a spoken phrase, not your unique voice biometrics. Anyone who knows or replays the phrase may unlock commands. Do not use it as high-security authentication.", 12f))
        currentPassphrase = EditText(this).apply { hint = "Current passphrase (needed to replace)"; isSingleLine = true; setTextColor(Color.WHITE); setHintTextColor(Color.GRAY) }
        panel.addView(currentPassphrase)
        passphrase = EditText(this).apply { hint = "New private unlock phrase"; isSingleLine = true; setTextColor(Color.WHITE); setHintTextColor(Color.GRAY) }
        panel.addView(passphrase)
        panel.addView(button("Save / replace voice passphrase") {
            val existing = KarenSecurity.getPassphrase(this)
            val oldInput = currentPassphrase.text.toString().trim().lowercase()
            val value = passphrase.text.toString().trim().lowercase()
            if (existing.isNotBlank() && oldInput != existing) setStatus("Enter the current passphrase before changing it.")
            else if (value.length < 4) setStatus("New passphrase must contain at least four characters.")
            else { KarenSecurity.savePassphrase(this, value); passphrase.text.clear(); currentPassphrase.text.clear(); setStatus("Passphrase encrypted with Android Keystore. Say it to unlock commands for two minutes.") }
        })
        panel.addView(button("Clear voice passphrase") {
            val existing = KarenSecurity.getPassphrase(this)
            if (existing.isNotBlank() && currentPassphrase.text.toString().trim().lowercase() != existing) setStatus("Enter the current passphrase before clearing it.")
            else { KarenSecurity.clearPassphrase(this); currentPassphrase.text.clear(); passphrase.text.clear(); setStatus("Voice passphrase cleared.") }
        })
        panel.addView(label("Security: encrypted at rest with Android Keystore. This is still a spoken passphrase, not biometric voice identification; a recording or cloned voice may imitate it.", 12f))
        panel.addView(label("Privacy: camera runs only after you start preview or phone-wide gesture mode. No video is saved or uploaded by KAREN.", 12f))
        setContentView(ScrollView(this).apply { addView(panel); setFillViewport(true); setBackgroundColor(Color.rgb(8, 13, 28)) })
    }

    private fun askCamera() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startTracking()
        else { pending = "camera"; permissionRequest.launch(arrayOf(Manifest.permission.CAMERA)) }
    }

    private fun startTracking() {
        if (active) return
        stopService(Intent(this, KarenGestureService::class.java))
        preview.visibility = View.VISIBLE
        setStatus("Downloading hand-tracking model if needed...")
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
                val options = HandLandmarker.HandLandmarkerOptions.builder().setBaseOptions(base).setRunningMode(RunningMode.VIDEO)
                    .setNumHands(1).setMinHandDetectionConfidence(0.55f).setMinHandPresenceConfidence(0.55f)
                    .setMinTrackingConfidence(0.55f).build()
                val model = HandLandmarker.createFromOptions(this, options)
                runOnUiThread { tracker?.close(); tracker = model; bindCamera(model) }
            } catch (e: Exception) {
                runOnUiThread { preview.visibility = View.GONE; setStatus("Hand tracking setup failed: ${e.message ?: "check internet"}") }
            }
        }
    }

    private fun bindCamera(model: HandLandmarker) {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            try {
                val cam = future.get(); provider = cam
                val pv = Preview.Builder().build().also { it.setSurfaceProvider(preview.surfaceProvider) }
                val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                val analyzer = HandGestureAnalyzer(
                    model,
                    onGesture = { g -> runOnUiThread { onGesture(g) } },
                    initialCustomTemplates = KarenGestureStore.load(this),
                    onPose = { pose ->
                        poseSamples.addLast(pose.copyOf())
                        while (poseSamples.size > 20) poseSamples.pollFirst()
                    }
                )
                previewAnalyzer = analyzer
                analysis.setAnalyzer(cameraExecutor, analyzer)
                cam.unbindAll()
                cam.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, pv, analysis)
                active = true
                setStatus("Hand tracking active. Show your hand to the front camera.")
            } catch (e: Exception) { setStatus("Camera error: ${e.message ?: "unavailable"}") }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun onGesture(g: String) {
        currentGesture = g
        gestureText.text = "Detected: ${g.replace('_', ' ')}"
        val action = prefs().getString("map_$g", defaultAction(g)) ?: return
        perform(action, true)
    }

    private fun defaultAction(g: String): String? = when (g) {
        "OPEN_PALM" -> "SCROLL_DOWN"
        "FIST" -> "BACK"
        "VICTORY" -> "HOME"
        "POINT" -> "SCROLL_UP"
        "THUMBS_UP" -> "VOLUME_UP"
        "THUMBS_DOWN" -> "VOLUME_DOWN"
        "PINCH" -> "TAP_CENTER"
        else -> null
    }

    private fun saveCustomGesture() {
        val samples = poseSamples.toList().takeLast(10)
        if (samples.size < 5) { setStatus("Hold the pose steadily in front of the camera for about one second, then save it."); return }
        val pose = FloatArray(42) { index -> samples.map { it[index] }.average().toFloat() }
        val name = KarenGestureStore.normalizeName(customGestureName.text.toString())
        if (name.length < 2) { setStatus("Enter a custom gesture name with at least two letters or numbers."); return }
        val action = listOf("SCROLL_DOWN", "SCROLL_UP", "BACK", "HOME", "VOLUME_UP", "VOLUME_DOWN", "MEDIA_TOGGLE", "BRIGHTNESS_UP", "BRIGHTNESS_DOWN", "TAP_CENTER", "BRIGHTNESS_AUTO")[mapping.selectedItemPosition]
        KarenGestureStore.save(this, name, pose, action)
        previewAnalyzer?.updateCustomTemplates(KarenGestureStore.load(this))
        customGestureName.text.clear()
        setStatus("Custom pose $name saved. Hold the same pose to trigger ${action.replace('_', ' ')}.")
    }

    private fun saveMapping() {
        if (currentGesture.isBlank()) { setStatus("Show a gesture to the camera first."); return }
        val action = listOf("SCROLL_DOWN", "SCROLL_UP", "BACK", "HOME", "VOLUME_UP", "VOLUME_DOWN", "MEDIA_TOGGLE", "BRIGHTNESS_UP", "BRIGHTNESS_DOWN", "TAP_CENTER", "BRIGHTNESS_AUTO")[mapping.selectedItemPosition]
        prefs().edit().putString("map_$currentGesture", action).apply()
        setStatus("${currentGesture.replace('_', ' ')} saved as ${action.replace('_', ' ')}.")
    }

    private fun stopTracking() {
        if (active) provider?.unbindAll()
        provider = null
        previewAnalyzer = null
        poseSamples.clear()
        active = false
        preview.visibility = View.GONE
        gestureText.text = "Detected gesture: none"
        setStatus("Hand tracking preview stopped.")
    }

    private fun askWakeListening() {
        if (KarenSecurity.getPassphrase(this).isBlank()) { setStatus("Set a voice passphrase first. Background wake commands stay locked until it is enrolled."); return }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { setStatus("No speech recognition service is available."); return }
        val requested = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) requested.add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requested.add(Manifest.permission.POST_NOTIFICATIONS)
        if (requested.isEmpty()) startWakeListening()
        else { pending = "wake"; permissionRequest.launch(requested.toTypedArray()) }
    }

    private fun startWakeListening() {
        if (KarenSecurity.getPassphrase(this).isBlank()) { setStatus("Set a voice passphrase before enabling wake listening."); return }
        val locale = when (language.selectedItemPosition) { 0 -> "ta-LK"; 1 -> "ta-IN"; else -> "en-US" }
        prefs().edit().putString("voice_locale", locale).apply()
        try {
            val intent = Intent(this, KarenWakeService::class.java)
            if (Build.VERSION.SDK_INT >= 26) ContextCompat.startForegroundService(this, intent) else startService(intent)
            setStatus("Hello Karen wake listening started. A permanent Android notification will remain visible while it listens.")
        } catch (e: Exception) {
            setStatus("Could not start wake listening: ${e.message ?: "Android blocked the microphone service"}")
        }
    }

    private fun stopWakeListening() {
        stopService(Intent(this, KarenWakeService::class.java))
        setStatus("Wake listening stop requested.")
    }

    private fun askFullControlMode() {
        if (KarenSecurity.getPassphrase(this).isBlank()) { setStatus("Set your voice passphrase before starting full Control Mode."); return }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { setStatus("No speech recognition service is available on this phone."); return }
        val requested = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) requested.add(Manifest.permission.CAMERA)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) requested.add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requested.add(Manifest.permission.POST_NOTIFICATIONS)
        if (requested.isEmpty()) {
            startBackgroundGestures()
            startWakeListening()
        } else {
            pending = "full_mode"
            permissionRequest.launch(requested.toTypedArray())
        }
    }

    private fun stopAllControlMode() {
        stopTracking()
        stopBackgroundGestures()
        stopWakeListening()
        setStatus("KAREN Control Mode is OFF. Camera and microphone services stopped.")
    }

    private fun askBackgroundGestures() {
        val requested = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) requested.add(Manifest.permission.CAMERA)
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) requested.add(Manifest.permission.POST_NOTIFICATIONS)
        if (requested.isEmpty()) startBackgroundGestures()
        else { pending = "bg_gesture"; permissionRequest.launch(requested.toTypedArray()) }
    }

    private fun startBackgroundGestures() {
        if (active) {
            provider?.unbindAll()
            provider = null
            previewAnalyzer = null
            poseSamples.clear()
            active = false
            preview.visibility = View.GONE
        }
        try {
            val intent = Intent(this, KarenGestureService::class.java)
            if (Build.VERSION.SDK_INT >= 26) ContextCompat.startForegroundService(this, intent) else startService(intent)
            setStatus("Phone-wide gesture control starting. Android will show a persistent camera notification.")
        } catch (e: Exception) {
            setStatus("Could not start phone-wide gestures: ${e.message ?: "Android blocked camera access"}")
        }
    }

    private fun stopBackgroundGestures() {
        stopService(Intent(this, KarenGestureService::class.java))
        setStatus("Phone-wide gesture stop requested. Camera will turn off.")
    }

    private fun askMicrophone() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { setStatus("No speech recognition service is available."); return }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) listen()
        else { pending = "voice"; permissionRequest.launch(arrayOf(Manifest.permission.RECORD_AUDIO)) }
    }

    private fun listen() {
        try {
            recognizer?.destroy()
            recognizer = SpeechRecognizer.createSpeechRecognizer(this).also { sr ->
                sr.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) { setStatus("Listening...") }
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() { setStatus("Processing...") }
                    override fun onError(error: Int) { setStatus("Didn't catch that. Tap Speak a command and try again.") }
                    override fun onResults(results: Bundle?) {
                        val words = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                        if (words.isNullOrBlank()) setStatus("No speech detected.") else handleSpeech(words)
                    }
                    override fun onPartialResults(partialResults: Bundle?) {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
                val locale = when (language.selectedItemPosition) { 0 -> "ta-LK"; 1 -> "ta-IN"; else -> "en-US" }
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, locale)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, locale)
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                }
                sr.startListening(intent)
            }
        } catch (e: Exception) { setStatus("Voice error: ${e.message ?: "try again"}") }
    }

    private fun handleSpeech(raw: String) {
        val words = raw.lowercase().trim()
        if (words.contains("hello karen") || words.contains("ஹலோ கரென்")) { setStatus("வணக்கம்! KAREN தயார்."); return }
        if (words.contains("goodbye karen") || words.contains("குட்பை கரென்")) { stopTracking(); stopBackgroundGestures(); stopService(Intent(this, KarenWakeService::class.java)); setStatus("KAREN நிறுத்தப்பட்டது."); return }
        val lock = KarenSecurity.getPassphrase(this)
        if (lock.isNotBlank() && System.currentTimeMillis() > unlockedUntil) {
            if (words == lock) { unlockedUntil = System.currentTimeMillis() + 120000; setStatus("Unlocked for two minutes."); }
            else setStatus("முதலில் உங்கள் voice passphrase சொல்லுங்கள்.")
            return
        }
        val action = when {
            listOf("scroll down", "swipe down", "keela scroll", "keela po", "கீழே போ", "கீழே scroll").any(words::contains) -> "SCROLL_DOWN"
            listOf("scroll up", "swipe up", "mele scroll", "mele po", "மேலே போ", "மேலே scroll").any(words::contains) -> "SCROLL_UP"
            listOf("go back", "back", "pinnadi", "திரும்பு", "பின்னால்").any(words::contains) -> "BACK"
            listOf("go home", "home", "veetuku po", "முகப்பு", "வீட்டுக்கு போ").any(words::contains) -> "HOME"
            listOf("volume up", "sound up", "volume kootu", "சத்தம் கூட்டு").any(words::contains) -> "VOLUME_UP"
            listOf("volume down", "sound down", "volume kura", "சத்தம் குறை").any(words::contains) -> "VOLUME_DOWN"
            listOf("play pause", "pause music", "play music", "பாட்டு நிறுத்து").any(words::contains) -> "MEDIA_TOGGLE"
            listOf("brightness up", "screen brighter", "velicham kootu", "வெளிச்சம் கூட்டு").any(words::contains) -> "BRIGHTNESS_UP"
            listOf("brightness down", "screen dim", "velicham kura", "வெளிச்சம் குறை").any(words::contains) -> "BRIGHTNESS_DOWN"
            listOf("auto brightness", "automatic brightness", "automatic velicham", "தானியங்கி வெளிச்சம்").any(words::contains) -> "BRIGHTNESS_AUTO"
            listOf("tap center", "click center", "nadula tap", "நடுவில் தட்டு").any(words::contains) -> "TAP_CENTER"
            else -> null
        }
        if (action == null) {
            if (KarenSecurity.getAppToken(this).isNotBlank()) {
                aiMessageInput.setText(raw)
                sendAiMessage()
            } else setStatus("Command not recognized. Save the private AI token to chat with KAREN.")
        } else perform(action, false)
    }

    private fun loadAiHistory() {
        aiHistory.clear()
        try {
            val saved = JSONArray(prefs().getString("ai_chat_history", "[]") ?: "[]")
            for (i in 0 until saved.length()) {
                val item = saved.getJSONObject(i)
                if (item.optString("role") == "user" || item.optString("role") == "assistant") {
                    aiHistory.add(JSONObject().put("role", item.getString("role")).put("content", item.getString("content")))
                }
            }
        } catch (_: Exception) { aiHistory.clear() }
        while (aiHistory.size > 12) aiHistory.removeAt(0)
    }

    private fun saveAiHistory() {
        val array = JSONArray()
        aiHistory.forEach { array.put(it) }
        prefs().edit().putString("ai_chat_history", array.toString()).apply()
    }

    private fun renderAiHistory() {
        if (!::aiConversation.isInitialized) return
        aiConversation.text = if (aiHistory.isEmpty()) "KAREN: வணக்கம்! என்ன உதவி வேண்டும்?" else aiHistory.joinToString("\n\n") {
            val who = if (it.optString("role") == "user") "நீங்கள்" else "KAREN"
            who + ": " + it.optString("content")
        }
    }

    private fun sendAiMessage() {
        val message = aiMessageInput.text.toString().trim()
        val screenshot = latestScreenShotBase64
        if (message.isEmpty() && screenshot.isNullOrBlank()) { setStatus("முதலில் உங்கள் கேள்வியை எழுதுங்கள் அல்லது screen share செய்யுங்கள்."); return }
        val token = KarenSecurity.getAppToken(this)
        if (token.isBlank()) { setStatus("முதலில் private AI access token-ஐ save செய்யுங்கள்."); return }
        aiHistory.add(JSONObject().put("role", "user").put("content", message))
        while (aiHistory.size > 12) aiHistory.removeAt(0)
        saveAiHistory()
        renderAiHistory()
        aiMessageInput.isEnabled = false
        setStatus("KAREN யோசிக்கிறது...")
        aiExecutor.execute {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL("$aiApiBaseUrl/v1/chat").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15000
                    readTimeout = 40000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("x-karen-token", token)
                }
                val messages = JSONArray()
                aiHistory.forEach { messages.put(JSONObject().put("role", it.getString("role")).put("content", it.getString("content"))) }
                val payloadObject = JSONObject().put("messages", messages)
                if (!screenshot.isNullOrBlank()) payloadObject.put("screenshotBase64", screenshot)
                val payload = payloadObject.toString()
                connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val body = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val data = JSONObject(body)
                if (code !in 200..299) throw java.io.IOException(data.optString("error", "AI request failed (HTTP " + code + ")"))
                val answer = data.optString("reply").trim()
                if (answer.isBlank()) throw java.io.IOException("KAREN received an empty reply.")
                runOnUiThread {
                    aiHistory.add(JSONObject().put("role", "assistant").put("content", answer))
                    while (aiHistory.size > 12) aiHistory.removeAt(0)
                    saveAiHistory()
                    renderAiHistory()
                    aiMessageInput.isEnabled = true
                    aiMessageInput.text.clear()
                    if (!screenshot.isNullOrBlank()) latestScreenShotBase64 = null
                    setStatus("KAREN replied via " + data.optString("provider", "AI") + ".")
                    speak(answer)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    aiMessageInput.isEnabled = true
                    setStatus("AI connection failed: " + (e.message ?: "check internet and token"))
                }
            } finally { connection?.disconnect() }
        }
    }

    private fun checkProviderStatus() {
        providerStatus.text = "Checking KAREN AI Brain..."
        aiExecutor.execute {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL("$aiApiBaseUrl/health").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000
                    readTimeout = 10000
                    requestMethod = "GET"
                }
                val code = connection.responseCode
                val body = (if (code in 200..299) connection.inputStream else connection.errorStream)
                    .bufferedReader(Charsets.UTF_8).use { it.readText() }
                if (code !in 200..299) throw java.io.IOException("Health check HTTP " + code)
                val data = JSONObject(body)
                val providers = data.optJSONObject("providers") ?: JSONObject()
                val gemini = providers.optBoolean("geminiConfigured")
                val openai = providers.optBoolean("openaiConfigured")
                runOnUiThread {
                    providerStatus.text = "Brain: " + (if (data.optBoolean("ok")) "Online" else "Unavailable") +
                        "\nGemini key: " + (if (gemini) "Configured" else "Missing") +
                        "\nOpenAI key: " + (if (openai) "Configured" else "Missing")
                }
            } catch (e: Exception) {
                runOnUiThread { providerStatus.text = "KAREN AI Brain: Connection failed (" + (e.message ?: "check internet") + ")." }
            } finally { connection?.disconnect() }
        }
    }

    private fun requestScreenShare() {
        if (screenProjection != null) {
            setStatus("Screen sharing is already active.")
            return
        }
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        screenCaptureLauncher.launch(manager.createScreenCaptureIntent())
    }

    private fun beginScreenCapture(resultCode: Int, data: Intent) {
        try {
            val serviceIntent = Intent(this, KarenScreenShareService::class.java)
            if (Build.VERSION.SDK_INT >= 26) ContextCompat.startForegroundService(this, serviceIntent)
            else startService(serviceIntent)
            screenHandler.postDelayed({
                try {
                    val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    val projection = manager.getMediaProjection(resultCode, data)
                    screenProjection = projection
                    projection.registerCallback(object : MediaProjection.Callback() {
                        override fun onStop() {
                            runOnUiThread { stopScreenShare() }
                        }
                    }, screenHandler)
                    val metrics = DisplayMetrics()
                    @Suppress("DEPRECATION")
                    (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
                    val width = metrics.widthPixels.coerceAtMost(1600)
                    val height = (metrics.heightPixels * width.toFloat() / metrics.widthPixels).toInt()
                    val reader = ImageReader.newInstance(width, height, android.graphics.PixelFormat.RGBA_8888, 2)
                    screenImageReader = reader
                    reader.setOnImageAvailableListener({ source ->
                        val image = source.acquireLatestImage() ?: return@setOnImageAvailableListener
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (now - lastScreenFrameAt < 1200L) { image.close(); return@setOnImageAvailableListener }
                        lastScreenFrameAt = now
                        if (!screenCaptureBusy.compareAndSet(false, true)) {
                            image.close()
                            return@setOnImageAvailableListener
                        }
                        screenCaptureExecutor.execute {
                            try {
                                val bitmap = imageToBitmap(image)
                                val scaled = if (bitmap.width > 1280) {
                                    val newHeight = (bitmap.height * 1280f / bitmap.width).toInt()
                                    Bitmap.createScaledBitmap(bitmap, 1280, newHeight, true)
                                } else bitmap
                                val output = ByteArrayOutputStream()
                                scaled.compress(Bitmap.CompressFormat.JPEG, 62, output)
                                val encoded = Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
                                runOnUiThread {
                                    if (screenProjection != null) {
                                        latestScreenShotBase64 = encoded
                                        screenPreview.setImageBitmap(scaled)
                                        screenPreview.visibility = View.VISIBLE
                                    }
                                }
                                if (scaled !== bitmap) bitmap.recycle()
                            } catch (_: Exception) {
                            } finally {
                                image.close()
                                screenCaptureBusy.set(false)
                            }
                        }
                    }, screenHandler)
                    screenVirtualDisplay = projection.createVirtualDisplay(
                        "KAREN-ScreenShare", width, height, metrics.densityDpi,
                        DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                        reader.surface, null, screenHandler
                    )
                    setStatus("Screen sharing is ON. Android displays its screen-capture indicator.")
                } catch (e: Exception) {
                    stopScreenShare()
                    setStatus("Could not start screen sharing: " + (e.message ?: "permission or device restriction"))
                }
            }, 350)
        } catch (e: Exception) {
            stopScreenShare()
            setStatus("Screen sharing failed: " + (e.message ?: "unknown error"))
        }
    }

    private fun imageToBitmap(image: Image): Bitmap {
        val plane = image.planes[0]
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        val rowPadding = rowStride - pixelStride * image.width
        val padded = Bitmap.createBitmap(
            image.width + rowPadding / pixelStride,
            image.height,
            Bitmap.Config.ARGB_8888
        )
        padded.copyPixelsFromBuffer(plane.buffer)
        val cropped = Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
        padded.recycle()
        return cropped
    }

    private fun stopScreenShare() {
        screenVirtualDisplay?.release()
        screenVirtualDisplay = null
        screenImageReader?.setOnImageAvailableListener(null, null)
        screenImageReader?.close()
        screenImageReader = null
        val projection = screenProjection
        screenProjection = null
        try { projection?.stop() } catch (_: Exception) {}
        latestScreenShotBase64 = null
        if (::screenPreview.isInitialized) {
            screenPreview.setImageDrawable(null)
            screenPreview.visibility = View.GONE
        }
        stopService(Intent(this, KarenScreenShareService::class.java))
        if (::status.isInitialized && !isFinishing) status.text = "Screen sharing stopped. No further screen frames are captured."
    }

    private fun perform(action: String, gesture: Boolean) {
        val service = KarenAccessibilityService.instance
        val success = when (action) {
            "BACK" -> service?.goBack() ?: false
            "HOME" -> service?.goHome() ?: false
            "SCROLL_UP" -> service?.scroll(false) ?: false
            "SCROLL_DOWN" -> service?.scroll(true) ?: false
            "VOLUME_UP", "VOLUME_DOWN" -> {
                val audio = getSystemService(AUDIO_SERVICE) as AudioManager
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (action == "VOLUME_UP") AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                true
            }
            "MEDIA_TOGGLE" -> {
                val audio = getSystemService(AUDIO_SERVICE) as AudioManager
                audio.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
                audio.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
                true
            }
            "BRIGHTNESS_UP" -> changeBrightness(true)
            "BRIGHTNESS_DOWN" -> changeBrightness(false)
            "BRIGHTNESS_AUTO" -> restoreAutoBrightness()
            "TAP_CENTER" -> service?.tapCenter() ?: false
            else -> false
        }
        val message = when {
            action.startsWith("VOLUME") -> if (action == "VOLUME_UP") "Volume up." else "Volume down."
            action.startsWith("BRIGHTNESS") && !Settings.System.canWrite(this) -> "Allow Modify system settings for KAREN, then repeat the brightness command."
            action == "BRIGHTNESS_AUTO" && success -> "Automatic brightness restored."
            action.startsWith("BRIGHTNESS") && success -> "Screen brightness changed."
            action == "MEDIA_TOGGLE" -> "Media command sent."
            action == "TAP_CENTER" && success -> "Tapped the center of the screen."
            success -> "${action.replace('_', ' ')} done."
            else -> "Enable KAREN in Android Accessibility settings for phone-wide controls."
        }
        status.text = message
        if (!gesture) speak(message)
    }

    private fun changeBrightness(up: Boolean): Boolean {
        if (!Settings.System.canWrite(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
            return false
        }
        Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        val current = Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
        val next = (current + if (up) 32 else -32).coerceIn(10, 255)
        return Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, next)
    }

    private fun restoreAutoBrightness(): Boolean {
        if (!Settings.System.canWrite(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
            return false
        }
        return Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC)
    }

    private fun prefs() = getSharedPreferences("karen_settings", MODE_PRIVATE)
    private fun setStatus(s: String) { status.text = s; speak(s) }
    private fun speak(s: String) { tts?.speak(s, TextToSpeech.QUEUE_FLUSH, null, "karen_voice") }
    override fun onInit(result: Int) {
        if (result == TextToSpeech.SUCCESS) {
            val r = tts?.setLanguage(Locale("ta", "LK"))
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) tts?.setLanguage(Locale("ta", "IN"))
        }
    }
    private fun directBuffer(bytes: ByteArray): ByteBuffer = ByteBuffer.allocateDirect(bytes.size).apply { put(bytes); rewind() }
    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    override fun onPause() { super.onPause(); if (active) stopTracking() }
    override fun onDestroy() {
        unregisterReceiver(goodbyeReceiver)
        provider?.unbindAll(); tracker?.close(); recognizer?.destroy(); tts?.shutdown(); cameraExecutor.shutdown(); aiExecutor.shutdownNow()
        super.onDestroy()
    }
}
