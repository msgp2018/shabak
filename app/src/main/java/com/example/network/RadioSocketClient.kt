package com.example.network

import android.os.SystemClock
import android.util.Log
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import javax.net.SocketFactory
import kotlin.math.roundToInt

enum class UserRole {
  USER,
  ADMIN,
}

enum class MemberStatus {
  TALKING,
  IN_CALL,
  ONLINE,
  RECONNECTING,
  OFFLINE,
}

data class RoomMember(
  val id: Int,
  val label: String,
  val status: MemberStatus,
  val number: Int = 0,
  val inCall: Boolean = false,
)

sealed interface RadioSocketEvent {
  data class Authenticated(
    val role: UserRole,
    val clientId: Int,
    val onlineCount: Int,
    val members: List<RoomMember>,
    val floorSpeakerId: Int? = null,
    val floorSpeakerLabel: String? = null,
    val selfNumber: Int = 0,
    val selfLabel: String? = null,
  ) : RadioSocketEvent

  data class AuthFailed(val message: String) : RadioSocketEvent
  data class ForceLoggedOut(val message: String) : RadioSocketEvent
  data class RoomStateUpdated(
    val onlineCount: Int,
    val talkingCount: Int,
    val members: List<RoomMember>,
    val floorSpeakerId: Int? = null,
    val floorSpeakerLabel: String? = null,
  ) : RadioSocketEvent
  data class AudioFrameReceived(
    val senderId: Int,
    val bytes: ByteArray,
    val offset: Int,
    val length: Int,
  ) : RadioSocketEvent
  data class SenderStarted(
    val senderId: Int,
    val speakerLabel: String? = null,
    val isDirectCall: Boolean = false,
  ) : RadioSocketEvent
  data class SenderStopped(
    val senderId: Int,
    val isDirectCall: Boolean = false,
  ) : RadioSocketEvent
  data class TxBusy(val speakerId: Int?, val speakerLabel: String?, val message: String) : RadioSocketEvent
  data class MemberPresenceEvent(
    val eventType: String,
    val memberId: Int,
    val number: Int,
    val label: String,
    val message: String,
  ) : RadioSocketEvent
  data class DirectCallIncoming(val peerId: Int, val peerLabel: String, val peerNumber: Int) : RadioSocketEvent
  data class DirectCallRinging(val peerId: Int, val peerLabel: String, val peerNumber: Int) : RadioSocketEvent
  data class DirectCallConnected(val peerId: Int, val peerLabel: String) : RadioSocketEvent
  data class DirectCallEnded(val peerId: Int, val peerLabel: String?, val reason: String) : RadioSocketEvent
  data class DirectCallError(val message: String) : RadioSocketEvent
  data class UserCodeUpdated(val ok: Boolean, val message: String) : RadioSocketEvent
  data class AdminCodeUpdated(val ok: Boolean, val newCode: String, val message: String) : RadioSocketEvent
  data class ConnectionQualityUpdated(val percent: Int, val rttMs: Int) : RadioSocketEvent
  data class Disconnected(val unexpected: Boolean, val reason: String) : RadioSocketEvent
}

class RadioSocketClient(
  private val onEvent: (RadioSocketEvent) -> Unit,
) {
  private val client = OkHttpClient.Builder()
    .socketFactory(NoDelaySocketFactory())
    .protocols(listOf(Protocol.HTTP_1_1))
    .connectionPool(ConnectionPool(2, 60, TimeUnit.SECONDS))
    .connectTimeout(20, TimeUnit.SECONDS)
    .readTimeout(0, TimeUnit.MILLISECONDS)
    .writeTimeout(15, TimeUnit.SECONDS)
    .pingInterval(10, TimeUnit.SECONDS)
    .retryOnConnectionFailure(true)
    .build()

  private val pingExecutor = Executors.newSingleThreadScheduledExecutor { r ->
    Thread(r, "PTT-RttProbe").apply { isDaemon = true }
  }
  @Volatile private var pingFuture: ScheduledFuture<*>? = null
  @Volatile private var smoothedRttMs: Double? = null

  @Volatile private var webSocket: WebSocket? = null
  private val closedIntentionally = AtomicBoolean(false)
  private val forceLogoutHandled = AtomicBoolean(false)
  private val generationCounter = AtomicLong(0L)

  /**
   * Fires a lightweight HTTP /health ping to wake Render and warm TLS/DNS while the user
   * types their passcode so login connects almost instantaneously.
   */
  fun preWarmServer(wsServerUrl: String) {
    val httpUrl = wsServerUrl.trim()
      .replaceFirst(Regex("^wss://", RegexOption.IGNORE_CASE), "https://")
      .replaceFirst(Regex("^ws://", RegexOption.IGNORE_CASE), "http://")
      .trimEnd('/') + "/health"

    val request = try {
      Request.Builder().url(httpUrl).get().build()
    } catch (_: Exception) {
      return
    }

    client.newCall(request).enqueue(object : Callback {
      override fun onFailure(call: Call, e: IOException) {
        Log.d(TAG, "Pre-warm skipped: ${e.message}")
      }

      override fun onResponse(call: Call, response: Response) {
        response.close()
        Log.d(TAG, "Server pre-warmed (HTTP ${response.code})")
      }
    })
  }

  fun connectAndAuth(serverUrl: String, code: String, deviceId: String) {
    val myGen = generationCounter.incrementAndGet()
    disconnectInternal(intentional = true, sendLogoutFrame = false)
    closedIntentionally.set(false)
    forceLogoutHandled.set(false)

    val request = try {
      Request.Builder().url(serverUrl.trim()).build()
    } catch (_: IllegalArgumentException) {
      onEvent(RadioSocketEvent.Disconnected(unexpected = true, reason = "نشانی سرور نامعتبر است"))
      return
    }

    val newSocket = client.newWebSocket(
      request,
      object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
          if (myGen != generationCounter.get()) return
          val authPayload = JSONObject()
            .put("type", "auth")
            .put("code", code)
            .put("deviceId", deviceId)
            .toString()
          webSocket.send(authPayload)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
          if (myGen != generationCounter.get()) return
          handleControlMessage(text)
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
          if (myGen != generationCounter.get()) return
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
          if (myGen != generationCounter.get()) return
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
          if (myGen != generationCounter.get()) return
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
    webSocket = newSocket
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
        val members = parseMembers(json)
        val floorId = json.optInt("floorSpeakerId", 0).takeIf { it > 0 }
        val floorLabel = json.optString("floorSpeakerLabel").takeIf { it.isNotBlank() }
        val selfNumber = json.optInt("selfNumber", 0)
        val selfLabel = json.optString("selfLabel").takeIf { it.isNotBlank() }
        startRttProbe()
        onEvent(
          RadioSocketEvent.Authenticated(
            role = role,
            clientId = clientId,
            onlineCount = onlineCount,
            members = members,
            floorSpeakerId = floorId,
            floorSpeakerLabel = floorLabel,
            selfNumber = selfNumber,
            selfLabel = selfLabel,
          )
        )
      }

      "pong" -> {
        val sentTs = json.optLong("clientTs", -1L)
        if (sentTs > 0L) {
          val sampleRtt = (SystemClock.elapsedRealtime() - sentTs).coerceAtLeast(1L).toDouble()
          val prev = smoothedRttMs
          val smoothed = if (prev == null) sampleRtt else (prev * 0.4 + sampleRtt * 0.6)
          smoothedRttMs = smoothed
          val rttInt = smoothed.roundToInt()
          onEvent(
            RadioSocketEvent.ConnectionQualityUpdated(
              percent = rttToQualityPercent(rttInt),
              rttMs = rttInt,
            )
          )
        }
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
        val members = parseMembers(json)
        val floorId = json.optInt("floorSpeakerId", 0).takeIf { it > 0 }
        val floorLabel = json.optString("floorSpeakerLabel").takeIf { it.isNotBlank() }
        onEvent(RadioSocketEvent.RoomStateUpdated(onlineCount, talkingCount, members, floorId, floorLabel))
      }

      "tx_start" -> {
        val senderId = json.optInt("senderId", 0)
        val speakerLabel = json.optString("speakerLabel").takeIf { it.isNotBlank() }
        val isDirect = json.optBoolean("isDirectCall", false)
        if (senderId > 0) {
          onEvent(RadioSocketEvent.SenderStarted(senderId, speakerLabel, isDirect))
        }
      }

      "tx_stop" -> {
        val senderId = json.optInt("senderId", 0)
        val isDirect = json.optBoolean("isDirectCall", false)
        if (senderId > 0) {
          onEvent(RadioSocketEvent.SenderStopped(senderId, isDirect))
        }
      }

      "tx_busy" -> {
        val speakerId = json.optInt("speakerId", 0).takeIf { it > 0 }
        val speakerLabel = json.optString("speakerLabel").takeIf { it.isNotBlank() }
        val message = json.optString("message").ifBlank { "شبکه مشغول است" }
        onEvent(RadioSocketEvent.TxBusy(speakerId, speakerLabel, message))
      }

      "member_event" -> {
        val eventType = json.optString("event")
        val memberId = json.optInt("memberId", 0)
        val number = json.optInt("number", 0)
        val label = json.optString("label").ifBlank { if (number > 0) "کاربر $number" else "کاربر" }
        val message = json.optString("message").ifBlank { label }
        onEvent(RadioSocketEvent.MemberPresenceEvent(eventType, memberId, number, label, message))
      }

      "direct_call_incoming" -> {
        val peerId = json.optInt("peerId", 0)
        val peerNumber = json.optInt("peerNumber", 0)
        val peerLabel = json.optString("peerLabel").ifBlank { if (peerNumber > 0) "کاربر $peerNumber" else "کاربر" }
        if (peerId > 0) {
          onEvent(RadioSocketEvent.DirectCallIncoming(peerId, peerLabel, peerNumber))
        }
      }

      "direct_call_ringing" -> {
        val peerId = json.optInt("peerId", 0)
        val peerNumber = json.optInt("peerNumber", 0)
        val peerLabel = json.optString("peerLabel").ifBlank { if (peerNumber > 0) "کاربر $peerNumber" else "کاربر" }
        if (peerId > 0) {
          onEvent(RadioSocketEvent.DirectCallRinging(peerId, peerLabel, peerNumber))
        }
      }

      "direct_call_connected" -> {
        val peerId = json.optInt("peerId", 0)
        val peerLabel = json.optString("peerLabel").ifBlank { "کاربر" }
        if (peerId > 0) {
          onEvent(RadioSocketEvent.DirectCallConnected(peerId, peerLabel))
        }
      }

      "direct_call_ended" -> {
        val peerId = json.optInt("peerId", 0)
        val peerLabel = json.optString("peerLabel").takeIf { it.isNotBlank() }
        val reason = json.optString("reason").ifBlank { "ended" }
        onEvent(RadioSocketEvent.DirectCallEnded(peerId, peerLabel, reason))
      }

      "direct_call_error" -> {
        val message = json.optString("message").ifBlank { "برقراری تماس ممکن نشد" }
        onEvent(RadioSocketEvent.DirectCallError(message))
      }

      "update_user_code_result" -> {
        val ok = json.optBoolean("ok", false)
        val message = json.optString("message")
        onEvent(RadioSocketEvent.UserCodeUpdated(ok = ok, message = message))
      }

      "update_admin_code_result" -> {
        val ok = json.optBoolean("ok", false)
        val newCode = json.optString("newCode")
        val message = json.optString("message")
        onEvent(RadioSocketEvent.AdminCodeUpdated(ok = ok, newCode = newCode, message = message))
      }
    }
  }

  private fun parseMembers(json: JSONObject): List<RoomMember> {
    val array = json.optJSONArray("members") ?: return emptyList()
    val result = ArrayList<RoomMember>(array.length())
    for (i in 0 until array.length()) {
      val item = array.optJSONObject(i) ?: continue
      val id = item.optInt("id", 0)
      val number = item.optInt("number", 0)
      val inCall = item.optBoolean("inCall", false)
      val label = item.optString("label").ifBlank { if (number > 0) "کاربر $number" else "کاربر" }
      val status = when (item.optString("status")) {
        "talking" -> MemberStatus.TALKING
        "in_call" -> MemberStatus.IN_CALL
        "online" -> MemberStatus.ONLINE
        "reconnecting" -> MemberStatus.RECONNECTING
        else -> MemberStatus.OFFLINE
      }
      if (id > 0) {
        result.add(RoomMember(id = id, label = label, status = status, number = number, inCall = inCall))
      }
    }
    return result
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

  fun sendDirectCallRequest(targetId: Int, targetNumber: Int = 0): Boolean {
    val ws = webSocket ?: return false
    val json = JSONObject().put("type", "direct_call_request")
    if (targetId > 0) json.put("targetId", targetId)
    if (targetNumber > 0) json.put("targetNumber", targetNumber)
    return ws.send(json.toString())
  }

  fun sendDirectCallAccept(): Boolean {
    val ws = webSocket ?: return false
    return ws.send(JSONObject().put("type", "direct_call_accept").toString())
  }

  fun sendDirectCallReject(): Boolean {
    val ws = webSocket ?: return false
    return ws.send(JSONObject().put("type", "direct_call_reject").toString())
  }

  fun sendDirectCallEnd(): Boolean {
    val ws = webSocket ?: return false
    return ws.send(JSONObject().put("type", "direct_call_end").toString())
  }

  fun sendUpdateUserCode(newCode: String): Boolean {
    val ws = webSocket ?: return false
    val payload = JSONObject()
      .put("type", "update_user_code")
      .put("newCode", newCode)
      .toString()
    return ws.send(payload)
  }

  fun sendUpdateAdminCode(newCode: String): Boolean {
    val ws = webSocket ?: return false
    val payload = JSONObject()
      .put("type", "update_admin_code")
      .put("newCode", newCode)
      .toString()
    return ws.send(payload)
  }

  fun disconnect(intentional: Boolean, sendLogoutFrame: Boolean = true) {
    generationCounter.incrementAndGet()
    disconnectInternal(intentional, sendLogoutFrame)
  }

  private fun disconnectInternal(intentional: Boolean, sendLogoutFrame: Boolean) {
    stopRttProbe()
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

  private fun startRttProbe() {
    stopRttProbe()
    smoothedRttMs = null
    sendRttPing()
    pingFuture = pingExecutor.scheduleWithFixedDelay(
      { sendRttPing() },
      RTT_PING_INTERVAL_MS,
      RTT_PING_INTERVAL_MS,
      TimeUnit.MILLISECONDS,
    )
  }

  private fun stopRttProbe() {
    pingFuture?.cancel(false)
    pingFuture = null
    smoothedRttMs = null
  }

  private fun sendRttPing() {
    val ws = webSocket ?: return
    try {
      val payload = JSONObject()
        .put("type", "ping")
        .put("clientTs", SystemClock.elapsedRealtime())
        .toString()
      ws.send(payload)
    } catch (_: Exception) {
    }
  }

  private fun rttToQualityPercent(rttMs: Int): Int {
    return when {
      rttMs <= 60 -> 100
      rttMs <= 150 -> (100 - ((rttMs - 60) * 15f / 90f)).roundToInt()
      rttMs <= 300 -> (85 - ((rttMs - 150) * 20f / 150f)).roundToInt()
      rttMs <= 550 -> (65 - ((rttMs - 300) * 25f / 250f)).roundToInt()
      rttMs <= 900 -> (40 - ((rttMs - 550) * 20f / 350f)).roundToInt()
      rttMs <= 1800 -> (20 - ((rttMs - 900) * 15f / 900f)).roundToInt()
      else -> 0
    }.coerceIn(0, 100)
  }

  fun shutdown() {
    disconnect(intentional = true, sendLogoutFrame = true)
    pingExecutor.shutdownNow()
    client.dispatcher.executorService.shutdown()
  }

  private class NoDelaySocketFactory : SocketFactory() {
    private val delegate: SocketFactory = getDefault()

    private fun configure(socket: Socket): Socket {
      try {
        socket.tcpNoDelay = true
      } catch (_: Exception) {
      }
      return socket
    }

    override fun createSocket(): Socket = configure(delegate.createSocket())
    override fun createSocket(host: String, port: Int): Socket =
      configure(delegate.createSocket(host, port))
    override fun createSocket(host: String, port: Int, localHost: InetAddress, localPort: Int): Socket =
      configure(delegate.createSocket(host, port, localHost, localPort))
    override fun createSocket(host: InetAddress, port: Int): Socket =
      configure(delegate.createSocket(host, port))
    override fun createSocket(
      address: InetAddress,
      port: Int,
      localAddress: InetAddress,
      localPort: Int,
    ): Socket = configure(delegate.createSocket(address, port, localAddress, localPort))
  }

  companion object {
    private const val TAG = "RadioSocketClient"
    private const val HEADER_BYTES = 4
    private const val MAX_SEND_QUEUE_BYTES = 4096L // ~24 compressed ADPCM frames (~480ms resilience cap)
    private const val RTT_PING_INTERVAL_MS = 2_500L
    private const val CLOSE_AUTH_INVALID = 4003
    private const val CLOSE_CODE_CHANGED = 4004
    private const val CLOSE_REPLACED_SESSION = 4005
    private const val CLOSE_RATE_LIMITED = 4029
    private const val CODE_CHANGED_FALLBACK_MSG = "کد ورود تغییر کرد. لطفاً کد جدید را وارد کنید."
  }
}
