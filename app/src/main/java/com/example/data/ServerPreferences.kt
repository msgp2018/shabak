package com.example.data

import android.content.Context

class ServerPreferences(context: Context) {
  private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  fun getServerUrl(): String {
    val saved = prefs.getString(KEY_SERVER_URL, DEFAULT_SERVER_URL)?.trim().orEmpty()
    return if (saved.isEmpty() || saved == LEGACY_PLACEHOLDER_URL) {
      DEFAULT_SERVER_URL
    } else {
      saved
    }
  }

  fun setServerUrl(url: String) {
    prefs.edit().putString(KEY_SERVER_URL, url.trim()).apply()
  }

  companion object {
    private const val PREFS_NAME = "tactical_ptt_prefs"
    private const val KEY_SERVER_URL = "ws_server_url"
    private const val LEGACY_PLACEHOLDER_URL = "wss://tactical-ptt-server.onrender.com"

    // Live Render.com WebSocket server URL
    const val DEFAULT_SERVER_URL = "wss://shabak.onrender.com"

    fun isValidWsUrl(raw: String): Boolean {
      val trimmed = raw.trim()
      if (trimmed.isEmpty()) return false
      val lower = trimmed.lowercase()
      return (lower.startsWith("wss://") || lower.startsWith("ws://")) &&
        trimmed.length > 6 &&
        !trimmed.contains(" ")
    }
  }
}
