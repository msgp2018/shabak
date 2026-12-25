package com.example.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.R

/**
 * Lightweight foreground keep-alive service enabled ONLY when the user opts into
 * background/lock-screen operation inside Settings. Keeps the WebSocket connection
 * and incoming radio/call notifications alive even when the screen is locked.
 */
class RadioKeepAliveService : Service() {
  private var wakeLock: PowerManager.WakeLock? = null

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onCreate() {
    super.onCreate()
    RadioNotifier.ensureChannels(this)
    acquireWakeLock()
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent?.action == ACTION_STOP) {
      stopSelf()
      return START_NOT_STICKY
    }
    val text = intent?.getStringExtra(EXTRA_STATUS_TEXT)
      ?.takeIf { it.isNotBlank() }
      ?: getString(R.string.notif_service_standby)
    promoteToForeground(text)
    return START_STICKY
  }

  private fun promoteToForeground(text: String) {
    val notification = RadioNotifier.buildServiceNotification(this, text)
    try {
      val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
      } else {
        0
      }
      ServiceCompat.startForeground(
        this,
        RadioNotifier.ID_FOREGROUND_SERVICE,
        notification,
        fgsType,
      )
    } catch (e: Exception) {
      Log.w(TAG, "Unable to promote keep-alive service to foreground", e)
      stopSelf()
    }
  }

  private fun acquireWakeLock() {
    try {
      if (wakeLock?.isHeld == true) return
      val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
      wakeLock = pm.newWakeLock(
        PowerManager.PARTIAL_WAKE_LOCK,
        "daftarche:ptt_keepalive",
      ).apply {
        setReferenceCounted(false)
        acquire(6 * 60 * 60 * 1000L) // Safe 6h max lease
      }
    } catch (e: Exception) {
      Log.w(TAG, "WakeLock unavailable", e)
    }
  }

  private fun releaseWakeLock() {
    try {
      if (wakeLock?.isHeld == true) {
        wakeLock?.release()
      }
    } catch (_: Exception) {
    }
    wakeLock = null
  }

  override fun onDestroy() {
    releaseWakeLock()
    try {
      ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    } catch (_: Exception) {
    }
    super.onDestroy()
  }

  companion object {
    private const val TAG = "RadioKeepAliveService"
    private const val ACTION_START = "com.example.service.ACTION_START"
    private const val ACTION_STOP = "com.example.service.ACTION_STOP"
    private const val EXTRA_STATUS_TEXT = "extra_status_text"

    fun startOrUpdate(context: Context, statusText: String) {
      val intent = Intent(context, RadioKeepAliveService::class.java).apply {
        action = ACTION_START
        putExtra(EXTRA_STATUS_TEXT, statusText)
      }
      try {
        ContextCompat.startForegroundService(context, intent)
      } catch (e: Exception) {
        Log.w(TAG, "startForegroundService rejected", e)
      }
    }

    fun stop(context: Context) {
      try {
        context.stopService(Intent(context, RadioKeepAliveService::class.java))
      } catch (_: Exception) {
      }
    }
  }
}
