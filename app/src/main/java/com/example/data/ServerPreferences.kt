package com.example.data

import android.content.Context
import java.util.UUID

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

  /**
   * Stable per-install device identifier sent only during auth so the server can
   * replace stale half-open sockets from the exact same phone and keep onlineCount exact.
   */
  fun getDeviceId(): String {
    val existing = prefs.getString(KEY_DEVICE_ID, null)?.trim()
    if (!existing.isNullOrEmpty() && existing.length >= 8) {
      return existing
    }
    val generated = UUID.randomUUID().toString().replace("-", "").take(24)
    prefs.edit().putString(KEY_DEVICE_ID, generated).apply()
    return generated
  }

  fun isAlarmMuted(): Boolean {
    return prefs.getBoolean(KEY_ALARM_MUTED, false)
  }

  fun setAlarmMuted(muted: Boolean) {
    prefs.edit().putBoolean(KEY_ALARM_MUTED, muted).apply()
  }

  fun isBackgroundEnabled(): Boolean {
    return prefs.getBoolean(KEY_BACKGROUND_ENABLED, false)
  }

  fun setBackgroundEnabled(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_BACKGROUND_ENABLED, enabled).apply()
  }

  fun getFallbackServerUrl(): String {
    return prefs.getString(KEY_FALLBACK_SERVER_URL, "")?.trim().orEmpty()
  }

  fun setFallbackServerUrl(url: String) {
    prefs.edit().putString(KEY_FALLBACK_SERVER_URL, url.trim()).apply()
  }

  fun isCallSilent(): Boolean {
    return prefs.getBoolean(KEY_CALL_SILENT, false)
  }

  fun setCallSilent(silent: Boolean) {
    prefs.edit().putBoolean(KEY_CALL_SILENT, silent).apply()
  }

  fun isCallVibrateEnabled(): Boolean {
    return prefs.getBoolean(KEY_CALL_VIBRATE, true)
  }

  fun setCallVibrateEnabled(enabled: Boolean) {
    prefs.edit().putBoolean(KEY_CALL_VIBRATE, enabled).apply()
  }

  fun isCallSpeakerDefault(): Boolean {
    return prefs.getBoolean(KEY_CALL_SPEAKER_DEFAULT, false)
  }

  fun setCallSpeakerDefault(speaker: Boolean) {
    prefs.edit().putBoolean(KEY_CALL_SPEAKER_DEFAULT, speaker).apply()
  }

  companion object {
    private const val PREFS_NAME = "tactical_ptt_prefs"
    private const val KEY_SERVER_URL = "ws_server_url"
    private const val KEY_FALLBACK_SERVER_URL = "ws_fallback_server_url"
    private const val KEY_DEVICE_ID = "device_session_id"
    private const val KEY_ALARM_MUTED = "alarm_sounds_muted"
    private const val KEY_BACKGROUND_ENABLED = "keep_alive_background_enabled"
    private const val KEY_CALL_SILENT = "call_ring_silent"
    private const val KEY_CALL_VIBRATE = "call_ring_vibrate"
    private const val KEY_CALL_SPEAKER_DEFAULT = "call_speaker_default"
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
