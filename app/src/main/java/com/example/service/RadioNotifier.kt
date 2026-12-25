package com.example.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R

object RadioNotifier {
  const val CHANNEL_SERVICE = "ptt_service_channel"
  const val CHANNEL_CALLS = "ptt_calls_channel"
  const val CHANNEL_PRESENCE = "ptt_presence_channel"

  const val ID_FOREGROUND_SERVICE = 4101
  const val ID_INCOMING_CALL = 4102
  const val ID_PRESENCE_BASE = 4200

  fun ensureChannels(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val manager = context.getSystemService(NotificationManager::class.java) ?: return

    val serviceChannel = NotificationChannel(
      CHANNEL_SERVICE,
      context.getString(R.string.notif_channel_service),
      NotificationManager.IMPORTANCE_LOW,
    ).apply {
      setShowBadge(false)
      description = context.getString(R.string.notif_channel_service_desc)
    }

    val callsChannel = NotificationChannel(
      CHANNEL_CALLS,
      context.getString(R.string.notif_channel_calls),
      NotificationManager.IMPORTANCE_HIGH,
    ).apply {
      enableVibration(true)
      description = context.getString(R.string.notif_channel_calls_desc)
      lockscreenVisibility = Notification.VISIBILITY_PUBLIC
    }

    val presenceChannel = NotificationChannel(
      CHANNEL_PRESENCE,
      context.getString(R.string.notif_channel_presence),
      NotificationManager.IMPORTANCE_DEFAULT,
    ).apply {
      enableVibration(false)
      description = context.getString(R.string.notif_channel_presence_desc)
    }

    manager.createNotificationChannel(serviceChannel)
    manager.createNotificationChannel(callsChannel)
    manager.createNotificationChannel(presenceChannel)
  }

  fun hasNotificationPermission(context: Context): Boolean {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.POST_NOTIFICATIONS,
      ) == PackageManager.PERMISSION_GRANTED
    } else {
      true
    }
  }

  private fun contentIntent(context: Context): PendingIntent {
    val intent = Intent(context, MainActivity::class.java).apply {
      flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    return PendingIntent.getActivity(
      context,
      0,
      intent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
  }

  fun buildServiceNotification(context: Context, body: String): Notification {
    ensureChannels(context)
    return NotificationCompat.Builder(context, CHANNEL_SERVICE)
      .setSmallIcon(R.mipmap.ic_launcher)
      .setContentTitle(context.getString(R.string.app_name))
      .setContentText(body)
      .setOngoing(true)
      .setSilent(true)
      .setPriority(NotificationCompat.PRIORITY_LOW)
      .setCategory(NotificationCompat.CATEGORY_SERVICE)
      .setContentIntent(contentIntent(context))
      .build()
  }

  fun notifyIncomingCall(context: Context, callerLabel: String, isMuted: Boolean) {
    if (!hasNotificationPermission(context)) return
    ensureChannels(context)
    val builder = NotificationCompat.Builder(context, CHANNEL_CALLS)
      .setSmallIcon(R.mipmap.ic_launcher)
      .setContentTitle(context.getString(R.string.notif_incoming_call_title))
      .setContentText(context.getString(R.string.notif_incoming_call_body, callerLabel))
      .setPriority(NotificationCompat.PRIORITY_HIGH)
      .setCategory(NotificationCompat.CATEGORY_CALL)
      .setAutoCancel(true)
      .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
      .setContentIntent(contentIntent(context))
    if (isMuted) {
      builder.setSilent(true)
    }
    try {
      NotificationManagerCompat.from(context).notify(ID_INCOMING_CALL, builder.build())
    } catch (_: SecurityException) {
    }
  }

  fun cancelIncomingCall(context: Context) {
    try {
      NotificationManagerCompat.from(context).cancel(ID_INCOMING_CALL)
    } catch (_: Exception) {
    }
  }

  fun notifyPresenceEvent(
    context: Context,
    memberNumber: Int?,
    title: String,
    body: String,
    isMuted: Boolean,
  ) {
    if (!hasNotificationPermission(context)) return
    ensureChannels(context)
    val notificationId = ID_PRESENCE_BASE + ((memberNumber ?: 0) % 50)
    val builder = NotificationCompat.Builder(context, CHANNEL_PRESENCE)
      .setSmallIcon(R.mipmap.ic_launcher)
      .setContentTitle(title)
      .setContentText(body)
      .setPriority(NotificationCompat.PRIORITY_DEFAULT)
      .setAutoCancel(true)
      .setContentIntent(contentIntent(context))
    if (isMuted) {
      builder.setSilent(true)
    }
    try {
      NotificationManagerCompat.from(context).notify(notificationId, builder.build())
    } catch (_: SecurityException) {
    }
  }
}
