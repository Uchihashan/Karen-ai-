package com.karen.ai

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.provider.Settings as AndroidSettings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import java.util.Locale

private val Ink = Color(0xFF080D18)
private val Panel = Color(0xFF111B2C)
private val Accent = Color(0xFF54D9E8)
private val Soft = Color(0xFF9FB4C9)

enum class KarenPage(val title: String, val subtitle: String) {
    HOME("KAREN", "Your AI companion"), CHAT("Chat", "Talk with KAREN"),
    VOICE("Voice Assistant", "Voice input and spoken responses"),
    MEMORY("Memory", "Conversation history and saved memories"),
    FACE("Face & Emotion", "Camera analysis controls"),
    HANDS("Hand Gestures", "Hand and finger command controls"),
    APPS("App Control", "Phone actions with your permission"),
    SETTINGS("Settings", "Voice, camera, avatar and privacy"),
    OFFLINE("Offline Mode", "On-device capabilities"),
    AVATAR("3D AI Model", "Avatar engine and tracking")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { KarenApp() }
    }
}

@Composable
private fun KarenApp() {
    var page by remember { mutableStateOf(KarenPage.HOME) }
    MaterialTheme(colorScheme = darkColorScheme(
        primary = Accent, background = Ink, surface = Panel,
        onPrimary = Ink, onBackground = Color.White, onSurface = Color.White
    )) {
        Row(Modifier.fillMaxSize().background(Ink)) {
            NavigationRail(containerColor = Ink) {
                listOf(KarenPage.HOME, KarenPage.CHAT, KarenPage.VOICE, KarenPage.MEMORY,
                    KarenPage.FACE, KarenPage.HANDS, KarenPage.APPS, KarenPage.SETTINGS,
                    KarenPage.OFFLINE, KarenPage.AVATAR).forEach { item ->
                    NavigationRailItem(
                        selected = page == item, onClick = { page = item },
                        icon = { Icon(pageIcon(item), contentDescription = item.title) },
                        alwaysShowLabel = false,
                        colors = NavigationRailItemDefaults.colors(
                            selectedIconColor = Accent, indicatorColor = Panel, unselectedIconColor = Soft
                        )
                    )
                }
            }
            Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 18.dp)) {
                if (page != KarenPage.HOME) {
                    Text(page.title, color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                    Text(page.subtitle, color = Soft, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp, bottom = 16.dp))
                }
                when (page) {
                    KarenPage.HOME -> HomePage()
                    KarenPage.CHAT -> ChatPage()
                    KarenPage.VOICE -> VoicePage()
                    KarenPage.MEMORY -> MemoryPage()
                    KarenPage.APPS -> AppControlPage()
                    KarenPage.SETTINGS -> SettingsPage()
                    KarenPage.OFFLINE -> OfflinePage()
                    KarenPage.FACE -> FaceAnalysisScreen()
                    KarenPage.HANDS -> HandGestureScreen()
                    KarenPage.AVATAR -> AvatarPage()
                }
            }
        }
    }
}

@Composable
private fun HomePage() {
    // Home intentionally contains only the avatar interaction surface.
    AvatarSurface(Modifier.fillMaxSize())
}

@Composable
private fun AvatarSurface(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().background(Ink, RoundedCornerShape(26.dp)), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.SmartToy, contentDescription = null, tint = Accent, modifier = Modifier.size(92.dp))
            Text("KAREN", color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 14.dp))
            Text("Original 3D avatar renderer slot", color = Soft, fontSize = 12.sp)
        }
    }
}

@Composable
private fun ChatPage() {
    val context = LocalContext.current
    val store = remember { KarenMemory(context) }
    var message by remember { mutableStateOf("") }
    var history by remember { mutableStateOf(store.readChat()) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = {
                store.clearChat()
                history = emptyList()
            }, enabled = history.isNotEmpty()) {
                Text("Clear chat history", color = Accent)
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (history.isEmpty()) item { Text("Start chatting with KAREN.", color = Soft) }
            items(history) { entry ->
                Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(14.dp)).padding(12.dp)) {
                    Text(entry.first, color = Accent, fontWeight = FontWeight.SemiBold, fontSize = 11.sp)
                    Text(entry.second, color = Color.White)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = message, onValueChange = { message = it }, modifier = Modifier.weight(1f),
                placeholder = { Text("Message KAREN…") }, singleLine = true)
            IconButton(onClick = {
                val input = message.trim()
                if (input.isNotEmpty()) {
                    val reply = KarenBrain.reply(input)
                    store.appendChat("You" to input)
                    store.appendChat("KAREN" to reply)
                    history = store.readChat()
                    message = ""
                }
            }) { Icon(Icons.Default.Send, contentDescription = "Send", tint = Accent) }
        }
    }
}

@Composable
private fun VoicePage() {
    val context = LocalContext.current
    var status by remember { mutableStateOf("Voice assistant is idle") }
    var recognized by remember { mutableStateOf("") }
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    DisposableEffect(context) {
        val engine = TextToSpeech(context) { }
        tts = engine
        onDispose { engine.stop(); engine.shutdown(); tts = null }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        status = if (granted) "Microphone permission granted. Tap Listen." else "Microphone permission denied."
    }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(status, color = Soft)
        Button(onClick = {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (!granted) permission.launch(Manifest.permission.RECORD_AUDIO)
            else if (!SpeechRecognizer.isRecognitionAvailable(context)) status = "Speech recognition is not available on this phone."
            else {
                val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
                recognizer.setRecognitionListener(object : android.speech.RecognitionListener {
                    override fun onReadyForSpeech(params: android.os.Bundle?) { status = "Listening…" }
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() { status = "Processing…" }
                    override fun onError(error: Int) { status = "Could not recognise speech. Try again."; recognizer.destroy() }
                    override fun onResults(results: android.os.Bundle?) {
                        recognized = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                        status = if (recognized.isBlank()) "No speech detected." else "Recognised"
                        if (recognized.isNotBlank()) tts?.speak(KarenBrain.reply(recognized), TextToSpeech.QUEUE_FLUSH, null, "karen-reply")
                        recognizer.destroy()
                    }
                    override fun onPartialResults(partialResults: android.os.Bundle?) {}
                    override fun onEvent(eventType: Int, params: android.os.Bundle?) {}
                })
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ta-LK")
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "ta-LK")
                    putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                }
                recognizer.startListening(intent)
            }
        }) { Text("Listen") }
        if (recognized.isNotBlank()) Text("You said: $recognized", color = Color.White)
        Text("Wake-word listening in the background is not enabled yet; this screen uses tap-to-listen.", color = Soft, fontSize = 12.sp)
    }
}

@Composable
private fun MemoryPage() {
    val context = LocalContext.current
    val store = remember { KarenMemory(context) }
    var memories by remember { mutableStateOf(store.readMemories()) }
    var newMemory by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(newMemory, { newMemory = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Save a memory") })
        Button(onClick = {
            if (newMemory.isNotBlank()) { store.addMemory(newMemory.trim()); memories = store.readMemories(); newMemory = "" }
        }) { Text("Save memory") }
        memories.forEachIndexed { index, value ->
            Row(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(12.dp)).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(value, color = Color.White, modifier = Modifier.weight(1f))
                IconButton(onClick = { store.removeMemory(index); memories = store.readMemories() }) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete memory", tint = Accent)
                }
            }
        }
        if (memories.isEmpty()) Text("No saved memories yet.", color = Soft)
    }
}

@Composable
private fun AppControlPage() {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Choose a phone action. Android opens the relevant system screen; KAREN does not bypass device security.", color = Soft)
        Button(onClick = { context.startActivity(Intent(AndroidSettings.ACTION_SETTINGS)) }) { Text("Open phone Settings") }
        OutlinedButton(onClick = { context.startActivity(Intent(Intent.ACTION_DIAL)) }) { Text("Open Phone dialler") }
        OutlinedButton(onClick = { context.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)) }) { Text("Go to Home screen") }
    }
}

@Composable
private fun SettingsPage() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("karen_settings_v2", android.content.Context.MODE_PRIVATE) }
    var voice by remember { mutableStateOf(prefs.getBoolean("voice_responses", true)) }
    var camera by remember { mutableStateOf(prefs.getBoolean("camera_analysis", false)) }
    var offline by remember { mutableStateOf(prefs.getBoolean("offline_commands", true)) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingToggle("Voice responses", voice) {
            voice = it
            prefs.edit().putBoolean("voice_responses", it).apply()
        }
        SettingToggle("Camera analysis (off until explicitly enabled)", camera) {
            camera = it
            prefs.edit().putBoolean("camera_analysis", it).apply()
        }
        SettingToggle("Offline command mode", offline) {
            offline = it
            prefs.edit().putBoolean("offline_commands", it).apply()
        }
        Text("Settings are saved on this device. Camera permission is requested only when camera features are opened.", color = Soft, fontSize = 12.sp)
    }
}
@Composable
private fun SettingToggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(14.dp)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, modifier = Modifier.weight(1f))
        Switch(checked, onChange)
    }
}

@Composable
private fun OfflinePage() {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Available locally now", color = Accent, fontWeight = FontWeight.Bold)
        listOf("Basic Tamil/English keyword replies", "Saved memories on this device", "Chat history on this device").forEach {
            Text("• $it", color = Color.White)
        }
        Text("Cloud AI answers, full offline speech recognition, and downloadable offline models are not connected yet.", color = Soft)
    }
}

@Composable
private fun PermissionFeaturePage(permissionName: String, title: String, description: String) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, permissionName) == PackageManager.PERMISSION_GRANTED) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(description, color = Soft)
        Text(if (granted) "Permission granted" else "Permission not granted", color = if (granted) Accent else Soft)
        Button(onClick = { launcher.launch(permissionName) }) { Text(if (granted) "Check permission again" else "Grant permission") }
    }
}

@Composable
private fun AvatarPage() {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("The new avatar renderer is isolated from the rest of the app.", color = Soft)
        Text("Expected original asset: app/src/main/assets/karen_avatar.glb", color = Accent)
        Text("Face gaze, eye movement, and hand/finger landmarks will be connected to the original model after its asset is located in the existing project history.", color = Soft)
    }
}

private fun pageIcon(page: KarenPage) = when (page) {
    KarenPage.HOME -> Icons.Default.Home
    KarenPage.CHAT -> Icons.Default.Chat
    KarenPage.VOICE -> Icons.Default.Mic
    KarenPage.MEMORY -> Icons.Default.Memory
    KarenPage.FACE -> Icons.Default.Face
    KarenPage.HANDS -> Icons.Default.PanTool
    KarenPage.APPS -> Icons.Default.PhoneAndroid
    KarenPage.SETTINGS -> Icons.Default.Settings
    KarenPage.OFFLINE -> Icons.Default.CloudOff
    KarenPage.AVATAR -> Icons.Default.SmartToy
}
