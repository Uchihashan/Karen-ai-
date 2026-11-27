package com.karen.ai

import android.content.Context

object KarenGestureStore {
    private const val PREFS = "karen_settings"
    private const val POSE_PREFIX = "custom_pose_"
    private const val ACTION_PREFIX = "map_CUSTOM_"
    private const val VECTOR_SIZE = 42

    fun load(context: Context): Map<String, FloatArray> {
        val all = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all
        val result = linkedMapOf<String, FloatArray>()
        for ((key, value) in all) {
            if (!key.startsWith(POSE_PREFIX) || value !is String) continue
            val vector = value.split(',').mapNotNull { it.toFloatOrNull() }
            if (vector.size == VECTOR_SIZE) result[key.removePrefix(POSE_PREFIX)] = vector.toFloatArray()
        }
        return result
    }

    fun save(context: Context, name: String, pose: FloatArray, action: String) {
        if (pose.size != VECTOR_SIZE) return
        val safeName = normalizeName(name)
        if (safeName.isBlank()) return
        val encoded = pose.joinToString(",") { it.toString() }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(POSE_PREFIX + safeName, encoded)
            .putString(ACTION_PREFIX + safeName, action)
            .apply()
    }

    fun normalizeName(name: String): String =
        name.trim().uppercase().replace(Regex("[^A-Z0-9_]+"), "_").trim('_')
}
