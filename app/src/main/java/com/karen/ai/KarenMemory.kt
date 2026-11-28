package com.karen.ai

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class KarenMemory(context: Context) {
    private val prefs = context.getSharedPreferences("karen_local_memory_v2", Context.MODE_PRIVATE)

    fun readMemories(): List<String> = runCatching {
        val json = JSONArray(prefs.getString("memories", "[]"))
        (0 until json.length()).map { json.getString(it) }
    }.getOrDefault(emptyList())

    fun addMemory(value: String) {
        val values = readMemories().toMutableList()
        values.add(value)
        prefs.edit().putString("memories", JSONArray(values).toString()).apply()
    }

    fun removeMemory(index: Int) {
        val values = readMemories().toMutableList()
        if (index in values.indices) values.removeAt(index)
        prefs.edit().putString("memories", JSONArray(values).toString()).apply()
    }

    fun readChat(): List<Pair<String, String>> = runCatching {
        val json = JSONArray(prefs.getString("chat", "[]"))
        (0 until json.length()).map { i ->
            val item = json.getJSONObject(i)
            item.getString("role") to item.getString("text")
        }
    }.getOrDefault(emptyList())

    fun appendChat(entry: Pair<String, String>) {
        val values = readChat().toMutableList()
        values.add(entry)
        val json = JSONArray()
        values.takeLast(200).forEach { (role, text) ->
            json.put(JSONObject().put("role", role).put("text", text))
        }
        prefs.edit().putString("chat", json.toString()).apply()
    }
    
    fun clearChat() {
        prefs.edit().putString("chat", "[]").apply()
    }
}
