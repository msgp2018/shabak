package com.example.data

import android.content.Context

class ServerPreferences(context: Context) {
  private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  fun getServerUrl(): String {
    return prefs.getString(KEY_SERVER_URL, DEFAULT_SERVER_URL)?.trim().orEmpty()
  }

  fun setServerUrl(url: String) {
    prefs.edit().putString(KEY_SERVER_URL, url.trim()).apply()
  }

  companion object {
    private const val PREFS_NAME = "tactical_ptt_prefs"
    private const val KEY_SERVER_URL = "ws_server_url"

    // Replace this with your deployed Render.com WebSocket URL, or edit in-app via the Settings button.
    const val DEFAULT_SERVER_URL = "wss://tactical-ptt-server.onrender.com"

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
