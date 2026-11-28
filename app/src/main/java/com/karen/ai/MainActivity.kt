package com.karen.ai

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Ink = Color(0xFF080D18)
private val Panel = Color(0xFF111B2C)
private val Accent = Color(0xFF54D9E8)
private val Soft = Color(0xFF9FB4C9)

enum class KarenPage(val title: String, val subtitle: String) {
    HOME("KAREN", "Your AI companion"),
    CHAT("Chat", "Talk with KAREN"),
    VOICE("Voice Assistant", "Wake word, listening and spoken replies"),
    MEMORY("Memory", "Conversation history and saved memories"),
    FACE("Face & Emotion", "Camera-based face and expression analysis"),
    HANDS("Hand Gestures", "Hand and finger command controls"),
    APPS("App Control", "Phone actions with your permission"),
    SETTINGS("Settings", "Voice, camera, avatar and privacy"),
    OFFLINE("Offline Mode", "On-device capabilities and availability"),
    AVATAR("3D AI Model", "Avatar engine and tracking configuration")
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
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Accent, background = Ink, surface = Panel,
            onPrimary = Ink, onBackground = Color.White, onSurface = Color.White
        )
    ) {
        Row(Modifier.fillMaxSize().background(Ink)) {
            NavigationRail(containerColor = Ink, header = {
                Text("K", color = Accent, fontSize = 24.sp, fontWeight = FontWeight.Black,
                    modifier = Modifier.padding(vertical = 18.dp))
            }) {
                listOf(KarenPage.HOME, KarenPage.CHAT, KarenPage.VOICE, KarenPage.MEMORY,
                    KarenPage.FACE, KarenPage.HANDS, KarenPage.APPS, KarenPage.SETTINGS,
                    KarenPage.OFFLINE, KarenPage.AVATAR).forEach { item ->
                    NavigationRailItem(
                        selected = page == item,
                        onClick = { page = item },
                        icon = { Icon(pageIcon(item), contentDescription = item.title) },
                        label = { Text(item.title.take(7), fontSize = 9.sp) },
                        alwaysShowLabel = false,
                        colors = NavigationRailItemDefaults.colors(
                            selectedIconColor = Accent, indicatorColor = Panel,
                            unselectedIconColor = Soft
                        )
                    )
                }
            }
            Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 22.dp)) {
                Text(page.title, color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold)
                Text(page.subtitle, color = Soft, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp, bottom = 20.dp))
                when (page) {
                    KarenPage.HOME -> HomePage(onOpen = { page = it })
                    KarenPage.CHAT -> ChatPage()
                    else -> FeaturePage(page)
                }
            }
        }
    }
}

@Composable
private fun HomePage(onOpen: (KarenPage) -> Unit) {
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(22.dp))
        AvatarSurface(Modifier.fillMaxWidth().weight(1f))
        Text("KAREN IS READY", color = Accent, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        Text("Tap the avatar area to activate voice after setup", color = Soft, fontSize = 12.sp,
            modifier = Modifier.padding(top = 8.dp))
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(KarenPage.VOICE, KarenPage.FACE, KarenPage.HANDS).forEach {
                FilledTonalButton(onClick = { onOpen(it) }) { Text(it.title) }
            }
        }
    }
}

@Composable
private fun AvatarSurface(modifier: Modifier = Modifier) {
    // Original KAREN GLB avatar is deliberately not substituted by a generic character.
    // Renderer integration is isolated here; asset path: app/src/main/assets/karen_avatar.glb
    Box(modifier.fillMaxWidth().padding(10.dp).background(Panel, RoundedCornerShape(28.dp)),
        contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Default.ViewInAr, contentDescription = null, tint = Accent,
                modifier = Modifier.size(76.dp))
            Text("KAREN 3D AVATAR", color = Color.White, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 12.dp))
            Text("Original model renderer slot", color = Soft, fontSize = 12.sp)
        }
    }
}

@Composable
private fun ChatPage() {
    var message by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth().background(Panel, RoundedCornerShape(22.dp)).padding(16.dp)) {
            Text("Your conversation with KAREN will appear here.", color = Soft)
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = message, onValueChange = { message = it },
                modifier = Modifier.weight(1f), placeholder = { Text("Message KAREN…") },
                shape = RoundedCornerShape(18.dp), singleLine = true)
            Spacer(Modifier.width(8.dp))
            IconButton(onClick = { /* AI transport is added in the brain module */ }) {
                Icon(Icons.Default.Send, contentDescription = "Send", tint = Accent)
            }
        }
    }
}

@Composable
private fun FeaturePage(page: KarenPage) {
    val details = when (page) {
        KarenPage.VOICE -> listOf("Wake word: KAREN", "Speech recognition", "Spoken responses", "Background listening controls")
        KarenPage.MEMORY -> listOf("Conversation history", "Saved memories", "Review and edit memory", "Clear individual conversation data")
        KarenPage.FACE -> listOf("Camera permission required", "Face presence and landmarks", "Expression estimation", "Camera indicator and pause control")
        KarenPage.HANDS -> listOf("Hand landmark tracking", "Finger pose recognition", "Gesture-to-command mapping", "Avatar gaze and hand coordination")
        KarenPage.APPS -> listOf("Permission-gated phone actions", "Open installed apps", "System intents and confirmations", "Action history")
        KarenPage.SETTINGS -> listOf("Voice and wake-word settings", "Camera and tracking settings", "Avatar and theme settings", "Privacy and permissions")
        KarenPage.OFFLINE -> listOf("Offline command catalogue", "On-device speech options", "Local memory availability", "Network status")
        KarenPage.AVATAR -> listOf("Original GLB model integration", "Face and eye tracking", "Hand and finger tracking", "Model-matched colour tokens")
        else -> emptyList()
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("MODULE", color = Accent, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
            Text("Each KAREN capability lives on its own screen. Sensitive features stay disabled until permission is granted.",
                color = Soft, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp, bottom = 8.dp))
        }
        items(details.size) { index ->
            Row(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(16.dp)).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.CheckCircleOutline, contentDescription = null, tint = Accent)
                Text(details[index], color = Color.White, modifier = Modifier.padding(start = 12.dp))
            }
        }
    }
}

private fun pageIcon(page: KarenPage) = when (page) {
    KarenPage.HOME -> Icons.Default.Home
    KarenPage.CHAT -> Icons.Default.Chat
    KarenPage.VOICE -> Icons.Default.Mic
    KarenPage.MEMORY -> Icons.Default.Memory
    KarenPage.FACE -> Icons.Default.Face
    KarenPage.HANDS -> Icons.Default.BackHand
    KarenPage.APPS -> Icons.Default.PhoneAndroid
    KarenPage.SETTINGS -> Icons.Default.Settings
    KarenPage.OFFLINE -> Icons.Default.CloudOff
    KarenPage.AVATAR -> Icons.Default.ViewInAr
}
