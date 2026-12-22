package com.example.network

import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

enum class UserRole {
  USER,
  ADMIN,
}

sealed interface RadioSocketEvent {
  data class Authenticated(
    val role: UserRole,
    val clientId: Int,
    val onlineCount: Int,
  ) : RadioSocketEvent

  data class AuthFailed(val message: String) : RadioSocketEvent
  data class ForceLoggedOut(val message: String) : RadioSocketEvent
  data class RoomStateUpdated(val onlineCount: Int, val talkingCount: Int) : RadioSocketEvent
  data class AudioFrameReceived(
    val senderId: Int,
    val bytes: ByteArray,
    val offset: Int,
    val length: Int,
  ) : RadioSocketEvent
  data class SenderStarted(val senderId: Int) : RadioSocketEvent
  data class SenderStopped(val senderId: Int) : RadioSocketEvent
  data class UserCodeUpdated(val ok: Boolean, val message: String) : RadioSocketEvent
  data class Disconnected(val unexpected: Boolean, val reason: String) : RadioSocketEvent
}

class RadioSocketClient(
  private val onEvent: (RadioSocketEvent) -> Unit,
) {
  private val client = OkHttpClient.Builder()
    .connectTimeout(12, TimeUnit.SECONDS)
    .readTimeout(0, TimeUnit.MILLISECONDS)
    .pingInterval(8, TimeUnit.SECONDS)
    .retryOnConnectionFailure(false)
    .build()

  @Volatile private var webSocket: WebSocket? = null
  private val closedIntentionally = AtomicBoolean(false)
  private val forceLogoutHandled = AtomicBoolean(false)

  fun connectAndAuth(serverUrl: String, code: String, deviceId: String) {
    disconnect(intentional = true, sendLogoutFrame = false)
    closedIntentionally.set(false)
    forceLogoutHandled.set(false)

    val request = try {
      Request.Builder().url(serverUrl.trim()).build()
    } catch (_: IllegalArgumentException) {
      onEvent(RadioSocketEvent.Disconnected(unexpected = true, reason = "نشانی سرور نامعتبر است"))
      return
    }

    webSocket = client.newWebSocket(
      request,
      object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
          val authPayload = JSONObject()
            .put("type", "auth")
            .put("code", code)
            .put("deviceId", deviceId)
            .toString()
          webSocket.send(authPayload)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
          handleControlMessage(text)
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
          val raw = bytes.toByteArray()
          if (raw.size <= HEADER_BYTES || (raw.size - HEADER_BYTES) % 2 != 0) {
            return
          }
          val senderId = ((raw[0].toInt() and 0xFF) shl 24) or
            ((raw[1].toInt() and 0xFF) shl 16) or
            ((raw[2].toInt() and 0xFF) shl 8) or
            (raw[3].toInt() and 0xFF)

          onEvent(
            RadioSocketEvent.AudioFrameReceived(
              senderId = senderId,
              bytes = raw,
              offset = HEADER_BYTES,
              length = raw.size - HEADER_BYTES,
            )
          )
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
          webSocket.close(code, reason)
        }

        override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
          if (this@RadioSocketClient.webSocket === webSocket) {
            this@RadioSocketClient.webSocket = null
          }
          if (code == CLOSE_CODE_CHANGED) {
            if (forceLogoutHandled.compareAndSet(false, true)) {
              onEvent(RadioSocketEvent.ForceLoggedOut(CODE_CHANGED_FALLBACK_MSG))
            }
            return
          }
          if (code == CLOSE_REPLACED_SESSION) {
            return
          }
          val intentional = closedIntentionally.get()
          val authRejected = code == CLOSE_AUTH_INVALID || code == CLOSE_RATE_LIMITED
          if (!intentional && !authRejected && !forceLogoutHandled.get()) {
            onEvent(RadioSocketEvent.Disconnected(unexpected = true, reason = reason))
          } else if (intentional) {
            onEvent(RadioSocketEvent.Disconnected(unexpected = false, reason = reason))
          }
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
          if (this@RadioSocketClient.webSocket === webSocket) {
            this@RadioSocketClient.webSocket = null
          }
          Log.w(TAG, "WebSocket failure: ${t.message}")
          if (!closedIntentionally.get() && !forceLogoutHandled.get()) {
            onEvent(
              RadioSocketEvent.Disconnected(
                unexpected = true,
                reason = t.message.orEmpty(),
              )
            )
          }
        }
      },
    )
  }

  private fun handleControlMessage(text: String) {
    val json = try {
      JSONObject(text)
    } catch (_: Exception) {
      return
    }

    when (json.optString("type")) {
      "auth_ok" -> {
        val role = if (json.optString("role") == "admin") UserRole.ADMIN else UserRole.USER
        val clientId = json.optInt("clientId", 0)
        val onlineCount = json.optInt("onlineCount", 0)
        onEvent(RadioSocketEvent.Authenticated(role = role, clientId = clientId, onlineCount = onlineCount))
      }

      "auth_error" -> {
        val message = json.optString("message").ifBlank { "کد نامعتبر" }
        onEvent(RadioSocketEvent.AuthFailed(message))
      }

      "force_logout" -> {
        if (forceLogoutHandled.compareAndSet(false, true)) {
          val message = json.optString("message").ifBlank { CODE_CHANGED_FALLBACK_MSG }
          onEvent(RadioSocketEvent.ForceLoggedOut(message))
        }
      }

      "room_state" -> {
        val onlineCount = json.optInt("onlineCount", 0)
        val talkingCount = json.optInt("talkingCount", 0)
        onEvent(RadioSocketEvent.RoomStateUpdated(onlineCount, talkingCount))
      }

      "tx_start" -> {
        val senderId = json.optInt("senderId", 0)
        if (senderId > 0) {
          onEvent(RadioSocketEvent.SenderStarted(senderId))
        }
      }

      "tx_stop" -> {
        val senderId = json.optInt("senderId", 0)
        if (senderId > 0) {
          onEvent(RadioSocketEvent.SenderStopped(senderId))
        }
      }

      "update_user_code_result" -> {
        val ok = json.optBoolean("ok", false)
        val message = json.optString("message")
        onEvent(RadioSocketEvent.UserCodeUpdated(ok = ok, message = message))
      }
    }
  }

  fun sendAudioFrame(pcmBytes: ByteArray): Boolean {
    val ws = webSocket ?: return false
    if (ws.queueSize() > MAX_SEND_QUEUE_BYTES) {
      return false
    }
    return ws.send(pcmBytes.toByteString(0, pcmBytes.size))
  }

  fun sendTxStart() {
    val ws = webSocket ?: return
    ws.send(JSONObject().put("type", "tx_start").toString())
  }

  fun sendTxStop() {
    val ws = webSocket ?: return
    ws.send(JSONObject().put("type", "tx_stop").toString())
  }

  fun sendUpdateUserCode(newCode: String): Boolean {
    val ws = webSocket ?: return false
    val payload = JSONObject()
      .put("type", "update_user_code")
      .put("newCode", newCode)
      .toString()
    return ws.send(payload)
  }

  fun disconnect(intentional: Boolean, sendLogoutFrame: Boolean = true) {
    closedIntentionally.set(intentional)
    val ws = webSocket
    webSocket = null
    if (ws != null) {
      try {
        if (intentional && sendLogoutFrame) {
          ws.send(JSONObject().put("type", "logout").toString())
        }
        ws.close(1000, if (intentional) "Client disconnect" else "Reset")
      } catch (_: Exception) {
        ws.cancel()
      }
    }
  }

  fun shutdown() {
    disconnect(intentional = true, sendLogoutFrame = true)
    client.dispatcher.executorService.shutdown()
  }

  companion object {
    private const val TAG = "RadioSocketClient"
    private const val HEADER_BYTES = 4
    private const val MAX_SEND_QUEUE_BYTES = 24576L
    private const val CLOSE_AUTH_INVALID = 4003
    private const val CLOSE_CODE_CHANGED = 4004
    private const val CLOSE_REPLACED_SESSION = 4005
    private const val CLOSE_RATE_LIMITED = 4029
    private const val CODE_CHANGED_FALLBACK_MSG = "کد ورود تغییر کرد. لطفاً کد جدید را وارد کنید."
  }
}
