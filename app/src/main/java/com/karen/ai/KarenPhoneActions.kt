package com.karen.ai

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.telecom.TelecomManager
import androidx.core.content.ContextCompat

object KarenPhoneActions {
    fun answerCall(context: Context): String {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED) {
            return "Call permission is missing. Open KAREN and enable phone call permission."
        }
        return try {
            val telecom = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            @Suppress("DEPRECATION")
            telecom.acceptRingingCall()
            "Answer call command sent."
        } catch (error: Exception) {
            "Could not answer the call. Check phone permission and Android call state."
        }
    }

    fun endCall(context: Context): String {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED) {
            return "Call permission is missing. Open KAREN and enable phone call permission."
        }
        return try {
            val telecom = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            @Suppress("DEPRECATION")
            val ended = telecom.endCall()
            if (ended) "Call ended." else "Android did not allow KAREN to end the call."
        } catch (error: Exception) {
            "Could not end the call. Check phone permission and Android call state."
        }
    }

    fun openApp(context: Context, spokenName: String): String? {
        val requested = spokenName.trim()
            .replace(Regex("^(please\\s+)?(open|launch|start|திற|open app)\\s+", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+(app|application)$", RegexOption.IGNORE_CASE), "")
            .trim()
        if (requested.isBlank()) return null
        val pm = context.packageManager
        val candidates = try {
            pm.getInstalledApplications(PackageManager.MATCH_ALL)
        } catch (_: Exception) {
            emptyList()
        }
        val normalized = requested.lowercase().replace(Regex("[^a-z0-9]"), "")
        val match = candidates.asSequence()
            .filter { it.packageName != context.packageName }
            .mapNotNull { info ->
                val label = try { pm.getApplicationLabel(info).toString() } catch (_: Exception) { "" }
                val key = label.lowercase().replace(Regex("[^a-z0-9]"), "")
                val score = when {
                    key == normalized -> 0
                    key.startsWith(normalized) -> 1
                    normalized.startsWith(key) && key.length >= 3 -> 2
                    key.contains(normalized) && normalized.length >= 3 -> 3
                    else -> 99
                }
                if (score == 99) null else Triple(score, info.packageName, label)
            }
            .sortedBy { it.first }
            .firstOrNull() ?: return null
        val launch = pm.getLaunchIntentForPackage(match.second) ?: return null
        launch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(launch)
            "Opening ${match.third}."
        } catch (_: Exception) {
            "Android could not open ${match.third}."
        }
    }
}
