package com.example.ui

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.audio.PttAudioEngine
import com.example.audio.TacticalTonePlayer
import com.example.data.ServerPreferences
import com.example.network.RadioSocketClient
import com.example.network.RadioSocketEvent
import com.example.network.UserRole
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class RadioViewModel(application: Application) : AndroidViewModel(application) {
  private val appContext = application.applicationContext
  private val serverPrefs = ServerPreferences(appContext)
  private val tonePlayer = TacticalTonePlayer()

  private val _uiState = MutableStateFlow(
    RadioUiState(serverUrl = serverPrefs.getServerUrl())
  )
  val uiState: StateFlow<RadioUiState> = _uiState.asStateFlow()

  // Held in memory only during active session so quick reconnect works; cleared on logout
  private var sessionCode: String? = null
  private var txTimerJob: Job? = null
  private var authTimeoutJob: Job? = null

  private val socketClient = RadioSocketClient(::handleSocketEvent)

  private val audioEngine = PttAudioEngine(
    context = appContext,
    onAudioFrameCaptured = { pcm ->
      socketClient.sendAudioFrame(pcm)
    },
    onTxLevelChanged = { level ->
      _uiState.update { state ->
        if (state.isTransmitting) state.copy(txAudioLevel = level)
        else if (state.txAudioLevel != 0f) state.copy(txAudioLevel = 0f)
        else state
      }
    },
    onRxStateChanged = { activeSpeakers, level ->
      _uiState.update { state ->
        state.copy(
          activeRxSpeakers = activeSpeakers,
          rxAudioLevel = if (activeSpeakers > 0) level else 0f,
        )
      }
    },
    onAudioError = { message ->
      viewModelScope.launch {
        stopTransmitting(playTone = false)
        _uiState.update { it.copy(radioErrorBanner = message) }
        tonePlayer.playDisconnectError()
      }
    },
  )

  fun onCodeInputChanged(input: String) {
    val digitsOnly = input.filter { it.isDigit() }.take(12)
    _uiState.update { it.copy(codeInput = digitsOnly, loginError = null) }
  }

  fun onNewCodeInputChanged(input: String) {
    val digitsOnly = input.filter { it.isDigit() }.take(12)
    _uiState.update {
      it.copy(
        newCodeInput = digitsOnly,
        adminMessage = null,
        adminMessageIsError = false,
      )
    }
  }

  fun updateServerUrl(newUrl: String): Boolean {
    val trimmed = newUrl.trim()
    if (!ServerPreferences.isValidWsUrl(trimmed)) return false
    serverPrefs.setServerUrl(trimmed)
    _uiState.update { it.copy(serverUrl = trimmed, loginError = null) }
    return true
  }

  fun submitLogin() {
    val state = _uiState.value
    if (state.isAuthenticating) return

    val code = state.codeInput.trim()
    if (code.isEmpty()) {
      _uiState.update { it.copy(loginError = appContext.getString(R.string.login_error_empty_code)) }
      return
    }

    val url = state.serverUrl.trim()
    if (!ServerPreferences.isValidWsUrl(url)) {
      _uiState.update {
        it.copy(loginError = appContext.getString(R.string.login_error_server_not_configured))
      }
      return
    }

    sessionCode = code
    _uiState.update {
      it.copy(
        isAuthenticating = true,
        loginError = null,
        connectionStatus = ConnectionStatus.CONNECTING,
      )
    }

    startAuthTimeout()
    socketClient.connectAndAuth(url, code)
  }

  fun reconnect() {
    val code = sessionCode
    val url = _uiState.value.serverUrl.trim()
    if (code.isNullOrEmpty() || !ServerPreferences.isValidWsUrl(url)) {
      logoutToLogin()
      return
    }
    _uiState.update {
      it.copy(
        connectionStatus = ConnectionStatus.CONNECTING,
        radioErrorBanner = null,
        adminMessage = null,
      )
    }
    startAuthTimeout()
    socketClient.connectAndAuth(url, code)
  }

  fun startTransmitting() {
    val state = _uiState.value
    if (state.screen != AppScreen.Radio) return
    if (state.connectionStatus != ConnectionStatus.CONNECTED) {
      tonePlayer.playDisconnectError()
      return
    }
    if (state.isTransmitting) return

    val started = audioEngine.startRecording()
    if (!started) {
      return
    }

    tonePlayer.playTxStart()
    val startedAt = SystemClock.elapsedRealtime()
    _uiState.update {
      it.copy(
        isTransmitting = true,
        txElapsedMs = 0L,
        radioErrorBanner = null,
        micPermissionMissing = false,
      )
    }

    txTimerJob?.cancel()
    txTimerJob = viewModelScope.launch {
      while (true) {
        delay(100L)
        val elapsed = SystemClock.elapsedRealtime() - startedAt
        _uiState.update { if (it.isTransmitting) it.copy(txElapsedMs = elapsed) else it }
      }
    }
  }

  fun stopTransmitting(playTone: Boolean = true) {
    val wasTransmitting = _uiState.value.isTransmitting
    txTimerJob?.cancel()
    txTimerJob = null

    if (wasTransmitting) {
      audioEngine.stopRecording()
      socketClient.sendTxStop()
      if (playTone) {
        tonePlayer.playTxStop()
      }
    }

    _uiState.update {
      it.copy(
        isTransmitting = false,
        txElapsedMs = 0L,
        txAudioLevel = 0f,
      )
    }
  }

  fun onMicPermissionMissing(missing: Boolean) {
    _uiState.update { it.copy(micPermissionMissing = missing) }
  }

  fun toggleSpeakerMute() {
    val newMuted = !_uiState.value.isSpeakerMuted
    audioEngine.setMuted(newMuted)
    _uiState.update { it.copy(isSpeakerMuted = newMuted) }
  }

  fun saveNewUserCode() {
    val state = _uiState.value
    if (state.screen != AppScreen.Admin || state.isSavingCode) return

    if (state.connectionStatus != ConnectionStatus.CONNECTED) {
      _uiState.update {
        it.copy(
          adminMessage = appContext.getString(R.string.admin_error_disconnected),
          adminMessageIsError = true,
        )
      }
      return
    }

    val newCode = state.newCodeInput.trim()
    if (!USER_CODE_REGEX.matches(newCode)) {
      _uiState.update {
        it.copy(
          adminMessage = appContext.getString(R.string.admin_error_invalid_format),
          adminMessageIsError = true,
        )
      }
      return
    }

    _uiState.update {
      it.copy(
        isSavingCode = true,
        adminMessage = null,
        adminMessageIsError = false,
      )
    }

    val sent = socketClient.sendUpdateUserCode(newCode)
    if (!sent) {
      _uiState.update {
        it.copy(
          isSavingCode = false,
          adminMessage = appContext.getString(R.string.admin_error_disconnected),
          adminMessageIsError = true,
        )
      }
    }
  }

  fun onAppBackgrounded() {
    val state = _uiState.value
    if (state.screen == AppScreen.Login && !state.isAuthenticating) {
      return
    }

    val wasConnectedOrConnecting = state.connectionStatus != ConnectionStatus.DISCONNECTED
    stopTransmitting(playTone = false)
    authTimeoutJob?.cancel()
    audioEngine.stopAll()
    socketClient.disconnect(intentional = true)

    if (wasConnectedOrConnecting) {
      tonePlayer.playTxStop()
    }

    _uiState.update {
      it.copy(
        connectionStatus = ConnectionStatus.DISCONNECTED,
        isAuthenticating = false,
        isSavingCode = false,
        activeRxSpeakers = 0,
        rxAudioLevel = 0f,
      )
    }
  }

  fun logoutToLogin() {
    stopTransmitting(playTone = false)
    authTimeoutJob?.cancel()
    audioEngine.stopAll()
    socketClient.disconnect(intentional = true)
    sessionCode = null

    _uiState.update {
      RadioUiState(serverUrl = it.serverUrl)
    }
  }

  private fun startAuthTimeout() {
    authTimeoutJob?.cancel()
    authTimeoutJob = viewModelScope.launch {
      delay(AUTH_TIMEOUT_MS)
      if (_uiState.value.isAuthenticating) {
        socketClient.disconnect(intentional = true)
        _uiState.update {
          it.copy(
            isAuthenticating = false,
            connectionStatus = ConnectionStatus.DISCONNECTED,
            loginError = appContext.getString(R.string.login_error_timeout),
          )
        }
        tonePlayer.playDisconnectError()
      }
    }
  }

  private fun handleSocketEvent(event: RadioSocketEvent) {
    viewModelScope.launch {
      when (event) {
        is RadioSocketEvent.Authenticated -> {
          authTimeoutJob?.cancel()
          val targetScreen = if (event.role == UserRole.ADMIN) {
            audioEngine.stopAll()
            AppScreen.Admin
          } else {
            audioEngine.startPlayback()
            AppScreen.Radio
          }
          _uiState.update {
            it.copy(
              screen = targetScreen,
              connectionStatus = ConnectionStatus.CONNECTED,
              onlineCount = event.onlineCount,
              isAuthenticating = false,
              loginError = null,
              radioErrorBanner = null,
              codeInput = "",
            )
          }
        }

        is RadioSocketEvent.AuthFailed -> {
          authTimeoutJob?.cancel()
          sessionCode = null
          audioEngine.stopAll()
          socketClient.disconnect(intentional = true)
          _uiState.update {
            it.copy(
              screen = AppScreen.Login,
              isAuthenticating = false,
              connectionStatus = ConnectionStatus.DISCONNECTED,
              loginError = event.message,
            )
          }
          tonePlayer.playDisconnectError()
        }

        is RadioSocketEvent.RoomStateUpdated -> {
          _uiState.update { it.copy(onlineCount = event.onlineCount) }
        }

        is RadioSocketEvent.AudioFrameReceived -> {
          if (_uiState.value.screen == AppScreen.Radio) {
            audioEngine.enqueueIncomingAudio(
              senderId = event.senderId,
              pcmBytes = event.bytes,
              offset = event.offset,
              length = event.length,
            )
          }
        }

        is RadioSocketEvent.SenderStopped -> {
          audioEngine.removeSender(event.senderId)
        }

        is RadioSocketEvent.UserCodeUpdated -> {
          _uiState.update {
            it.copy(
              isSavingCode = false,
              newCodeInput = if (event.ok) "" else it.newCodeInput,
              adminMessage = event.message,
              adminMessageIsError = !event.ok,
            )
          }
          if (event.ok) {
            tonePlayer.playTxStart()
          } else {
            tonePlayer.playDisconnectError()
          }
        }

        is RadioSocketEvent.Disconnected -> {
          authTimeoutJob?.cancel()
          val current = _uiState.value
          stopTransmitting(playTone = false)
          audioEngine.stopAll()

          if (event.unexpected) {
            tonePlayer.playDisconnectError()
          }

          if (current.screen == AppScreen.Login) {
            _uiState.update {
              it.copy(
                isAuthenticating = false,
                connectionStatus = ConnectionStatus.DISCONNECTED,
                loginError = if (event.unexpected) {
                  appContext.getString(R.string.login_error_connection)
                } else {
                  it.loginError
                },
              )
            }
          } else {
            _uiState.update {
              it.copy(
                connectionStatus = ConnectionStatus.DISCONNECTED,
                isSavingCode = false,
                activeRxSpeakers = 0,
                rxAudioLevel = 0f,
              )
            }
          }
        }
      }
    }
  }

  override fun onCleared() {
    authTimeoutJob?.cancel()
    txTimerJob?.cancel()
    audioEngine.stopAll()
    socketClient.shutdown()
    tonePlayer.release()
    super.onCleared()
  }

  companion object {
    private const val AUTH_TIMEOUT_MS = 18_000L
    private val USER_CODE_REGEX = Regex("^\\d{4,12}$")
  }
}
