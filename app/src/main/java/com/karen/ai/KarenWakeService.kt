package com.karen.ai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.provider.Settings
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

class KarenWakeService : Service(), TextToSpeech.OnInitListener {
    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var stopping = false
    private var speaking = false
    private var awakeUntil = 0L
    private var unlockedUntil = 0L
    private var locale = "ta-LK"
    private var pendingWhatsAppMessage = ""

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(this, this)
        locale = getSharedPreferences("karen_settings", MODE_PRIVATE).getString("voice_locale", "ta-LK") ?: "ta-LK"
        createNotification()
        startRecognition()
    }

    private fun createNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "KAREN Wake Listening", NotificationManager.IMPORTANCE_LOW))
        }
        val stopIntent = Intent(this, KarenWakeService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(this, 1, stopIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val notification = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("KAREN wake listening is ON")
                .setContentText("Say Hello Karen to activate voice commands.")
                .addAction(android.R.drawable.ic_media_pause, "Stop", stopPending)
                .setOngoing(true)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("KAREN wake listening is ON")
                .setContentText("Say Hello Karen to activate voice commands.")
                .addAction(android.R.drawable.ic_media_pause, "Stop", stopPending)
                .setOngoing(true)
                .build()
        }
        if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        else startForeground(NOTIFICATION_ID, notification)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) stopListening()
        return START_NOT_STICKY
    }

    private fun startRecognition() {
        if (stopping) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            stopSelf()
            return
        }
        try {
            recognizer?.destroy()
            recognizer = SpeechRecognizer.createSpeechRecognizer(this).also { sr ->
                sr.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: android.os.Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onError(error: Int) {
                        if (speaking) return
                        if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                            stopListening()
                            return
                        }
                        if (error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED || error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE) {
                            locale = when (locale) {
                                "ta-LK" -> "ta-IN"
                                "ta-IN" -> "en-US"
                                else -> {
                                    speak("This phone does not support the selected wake-listening language.")
                                    stopListening()
                                    return
                                }
                            }
                            getSharedPreferences("karen_settings", MODE_PRIVATE).edit().putString("voice_locale", locale).apply()
                        }
                        scheduleRestart(if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) 1500 else 900)
                    }
                    override fun onResults(results: android.os.Bundle?) {
                        val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                        if (spoken.isNotBlank()) handleSpeech(spoken)
                        if (!speaking) scheduleRestart(700)
                    }
                    override fun onPartialResults(partialResults: android.os.Bundle?) {}
                    override fun onEvent(eventType: Int, params: android.os.Bundle?) {}
                })
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, locale)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, locale)
                    putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 2)
                }
                sr.startListening(intent)
            }
        } catch (_: Exception) {
            scheduleRestart(1500)
        }
    }

    private fun scheduleRestart(delay: Long) {
        if (!stopping) handler.postDelayed({ startRecognition() }, delay)
    }

    private fun handleSpeech(raw: String) {
        val rawText = raw.trim()
        val words = rawText.lowercase()
        if (words.contains("goodbye karen") || words.contains("குட்பை கரென்")) {
            speak("KAREN wake listening stopped.")
            sendBroadcast(Intent(ACTION_GOODBYE).setPackage(packageName))
            stopService(Intent(this, KarenGestureService::class.java))
            stopListening()
            return
        }
        val wake = words.contains("hello karen") || words.contains("ஹலோ கரென்") ||
            words.contains("ஹலோ கேரன்") || Regex("\\bkaren\\b").containsMatchIn(words) ||
            words.contains("கரென்") || words.contains("கேரன்")
        if (wake) {
            awakeUntil = System.currentTimeMillis() + 60_000L
            val remainder = words.replace("hello karen", "")
                .replace("ஹலோ கரென்", "").replace("ஹலோ கேரன்", "")
                .replace(Regex("\\bkaren\\b"), "")
                .replace("கரென்", "").replace("கேரன்", "").replace(Regex("^[,\\s]+"), "").trim()
            val originalRemainder = rawText
                .replace(Regex("hello karen", RegexOption.IGNORE_CASE), "")
                .replace(Regex("ஹலோ கரென்|ஹலோ கேரன்|கரென்|கேரன்"), "")
                .replace(Regex("\\bkaren\\b", RegexOption.IGNORE_CASE), "").replace(Regex("^[,\\s]+"), "").trim()
            if (remainder.isBlank()) {
                speak("வணக்கம். சொல்லுங்கள்.")
                return
            }
            executeRecognizedCommand(remainder, originalRemainder)
            return
        }
        if (System.currentTimeMillis() > awakeUntil) return
        executeRecognizedCommand(words, rawText)
    }

    private fun executeRecognizedCommand(words: String, original: String = words) {
        val prefs = getSharedPreferences("karen_settings", MODE_PRIVATE)
        val phrase = KarenSecurity.getPassphrase(this)
        if (phrase.isBlank()) {
            speak("Set a voice passphrase in the KAREN app before using wake commands.")
            return
        }
        if (System.currentTimeMillis() > unlockedUntil) {
            if (words == phrase) {
                unlockedUntil = System.currentTimeMillis() + 120_000L
                speak("Unlocked.")
            } else {
                speak("Please say your KAREN voice passphrase first.")
            }
            return
        }
        if (handlePhoneAndMessagingCommands(words, original)) return
        val action = when {
            listOf("recent apps", "open recent", "show recent", "app history", "multitasking", "சமீபத்திய செயலிகள்", "முன்பு பார்த்த app").any(words::contains) -> "RECENTS"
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
        } ?: return
        val service = KarenAccessibilityService.instance
        val success = when (action) {
            "BACK" -> service?.goBack() ?: false
            "HOME" -> service?.goHome() ?: false
            "RECENTS" -> service?.showRecentApps() ?: false
            "SCROLL_UP" -> service?.scroll(false) ?: false
            "SCROLL_DOWN" -> service?.scroll(true) ?: false
            "VOLUME_UP", "VOLUME_DOWN" -> {
                val audio = getSystemService(AUDIO_SERVICE) as AudioManager
                audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (action == "VOLUME_UP") AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
                true
            }
            "BRIGHTNESS_AUTO" -> {
                if (Settings.System.canWrite(this)) Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC) else false
            }
            "BRIGHTNESS_UP", "BRIGHTNESS_DOWN" -> {
                if (!Settings.System.canWrite(this)) {
                    false
                } else {
                    Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                    val current = Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
                    val delta = if (action == "BRIGHTNESS_UP") 32 else -32
                    Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, (current + delta).coerceIn(10, 255))
                }
            }
            else -> {
                val audio = getSystemService(AUDIO_SERVICE) as AudioManager
                audio.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
                audio.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
                true
            }
        }
        val reply = when {
            action.startsWith("BRIGHTNESS") && !Settings.System.canWrite(this) -> "Open KAREN app and allow Modify system settings."
            success -> "Done."
            else -> "Enable KAREN Accessibility in Android Settings first."
        }
        speak(reply)
    }

    private fun handlePhoneAndMessagingCommands(words: String, original: String): Boolean {
        val answerCall = listOf("answer call", "pick up call", "accept call", "answer the phone", "call eduthu", "அழைப்பை எடு", "கால் எடு").any(words::contains)
        val endCall = listOf("end the call", "end call", "hang up", "disconnect call", "cut the call", "call cut", "அழைப்பை துண்டி", "கால் கட்").any(words::contains)
        if (answerCall) {
            speak(KarenPhoneActions.answerCall(this))
            return true
        }
        if (endCall) {
            speak(KarenPhoneActions.endCall(this))
            return true
        }

        if (listOf("confirm send", "send it", "ஆம் அனுப்பு", "அனுப்பு", "confirm message").any(words::contains)) {
            if (pendingWhatsAppMessage.isBlank()) {
                speak("There is no pending WhatsApp message to send.")
                return true
            }
            val sent = KarenAccessibilityService.instance?.sendWhatsAppDraft() ?: false
            if (sent) {
                pendingWhatsAppMessage = ""
                speak("WhatsApp message sent.")
            } else {
                speak("I could not find the WhatsApp send button. Check that the correct chat is open.")
            }
            return true
        }
        if (listOf("cancel message", "cancel send", "வேண்டாம் அனுப்பாதே").any(words::contains)) {
            KarenAccessibilityService.instance?.clearWhatsAppDraft()
            pendingWhatsAppMessage = ""
            speak("Message cancelled.")
            return true
        }

        val message = extractWhatsAppMessage(original)
        if (message != null) {
            if (message.isBlank()) {
                speak("Tell me the message after saying WhatsApp message.")
                return true
            }
            val typed = KarenAccessibilityService.instance?.typeWhatsAppDraft(message) ?: false
            if (!typed) {
                speak("Open the recipient chat in WhatsApp and enable KAREN Accessibility, then repeat the message command.")
            } else {
                pendingWhatsAppMessage = message
                speak("Message typed in the current WhatsApp chat. Say Karen confirm send to send it, or Karen cancel message.")
            }
            return true
        }

        if (listOf("open whatsapp", "launch whatsapp", "whatsapp open", "வாட்ஸ்அப் திற").any(words::contains)) {
            val reply = KarenPhoneActions.openApp(this, "WhatsApp") ?: "WhatsApp is not installed or Android could not open it."
            speak(reply)
            return true
        }

        val appName = extractAppName(words)
        if (appName != null) {
            val reply = KarenPhoneActions.openApp(this, appName)
            speak(reply ?: "I could not find an installed app named $appName.")
            return true
        }
        return false
    }

    private fun extractWhatsAppMessage(original: String): String? {
        val markers = listOf(
            "send whatsapp message", "send a whatsapp message", "whatsapp message",
            "whatsapp la message", "whatsapp-ல் message", "message on whatsapp saying", "whatsapp la"
        )
        val normalized = original.lowercase()
        val marker = markers.firstOrNull { normalized.contains(it) } ?: return null
        val start = normalized.indexOf(marker) + marker.length
        var message = original.substring(start).trim()
        message = message.replace(Regex("\\s+(send|send pannu|anuppu|anupu|அனுப்பு|அனுப்பி விடு)$", RegexOption.IGNORE_CASE), "").trim()
        return message
    }

    private fun extractAppName(words: String): String? {
        val prefixes = listOf("open app ", "open ", "launch ", "start app ", "start ", "திற ")
        val prefix = prefixes.firstOrNull { words.startsWith(it) } ?: return null
        return words.removePrefix(prefix).trim().removeSuffix(" app").trim().takeIf { it.isNotBlank() }
    }

    private fun speak(text: String) {
        val engine = tts
        if (engine == null) {
            scheduleRestart(700)
            return
        }
        speaking = true
        val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "karen_wake_reply")
        if (result == TextToSpeech.ERROR) {
            speaking = false
            scheduleRestart(700)
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val result = tts?.setLanguage(Locale("ta", "LK"))
            if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) tts?.setLanguage(Locale("ta", "IN"))
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    handler.post {
                        speaking = false
                        scheduleRestart(350)
                    }
                }
                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    handler.post {
                        speaking = false
                        scheduleRestart(700)
                    }
                }
            })
        }
    }

    private fun stopListening() {
        stopping = true
        handler.removeCallbacksAndMessages(null)
        try { recognizer?.cancel(); recognizer?.destroy() } catch (_: Exception) {}
        recognizer = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopping = true
        handler.removeCallbacksAndMessages(null)
        recognizer?.destroy()
        tts?.shutdown()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "com.karen.ai.STOP_WAKE"
        const val ACTION_GOODBYE = "com.karen.ai.GOODBYE"
        private const val CHANNEL = "karen_wake_channel"
        private const val NOTIFICATION_ID = 4102
    }
}
