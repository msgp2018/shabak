package com.example.ui

import android.app.Application
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.audio.PttAudioEngine
import com.example.audio.TacticalTonePlayer
import com.example.data.BiometricAuthStore
import com.example.data.ServerPreferences
import com.example.network.MemberStatus
import com.example.network.RadioSocketClient
import com.example.network.RadioSocketEvent
import com.example.network.UserRole
import com.example.service.RadioKeepAliveService
import com.example.service.RadioNotifier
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
  private val biometricStore = BiometricAuthStore(appContext)
  private val deviceId = serverPrefs.getDeviceId()
  private val tonePlayer = TacticalTonePlayer(appContext).apply {
    setAlarmMuted(serverPrefs.isAlarmMuted())
  }

  private val _uiState = MutableStateFlow(
    RadioUiState(
      serverUrl = serverPrefs.getServerUrl(),
      fallbackServerUrl = serverPrefs.getFallbackServerUrl(),
      isAlarmMuted = serverPrefs.isAlarmMuted(),
      isCallSilent = serverPrefs.isCallSilent(),
      isCallVibrateEnabled = serverPrefs.isCallVibrateEnabled(),
      isCallSpeakerEnabled = serverPrefs.isCallSpeakerDefault(),
      isBackgroundEnabled = serverPrefs.isBackgroundEnabled(),
      biometricLoginAvailable = biometricStore.isBiometricAvailable() && biometricStore.hasSavedCode(),
    )
  )
  val uiState: StateFlow<RadioUiState> = _uiState.asStateFlow()

  private var sessionCode: String? = null
  private var pendingBiometricCode: String? = null
  private var lastLoginUsedBiometric: Boolean = false
  private var txTimerJob: Job? = null
  private var busyBannerJob: Job? = null
  private var eventBannerJob: Job? = null
  private var authTimeoutJob: Job? = null
  private var authRetryCount: Int = 0
  private var pendingRetryJob: Job? = null
  private var autoReconnectJob: Job? = null
  private var reconnectAttemptCount: Int = 0
  private var isAppInForeground: Boolean = true
  private var useFallbackUrlNext: Boolean = false

  private val activeRemoteIds = mutableSetOf<Int>()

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

  fun onNewAdminCodeInputChanged(input: String) {
    val digitsOnly = input.filter { it.isDigit() }.take(12)
    _uiState.update {
      it.copy(
        newAdminCodeInput = digitsOnly,
        adminCodeMessage = null,
        adminCodeMessageIsError = false,
      )
    }
  }

  fun preWarmServer() {
    val url = _uiState.value.serverUrl.trim()
    if (ServerPreferences.isValidWsUrl(url)) {
      socketClient.preWarmServer(url)
    }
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
    lastLoginUsedBiometric = false
    authRetryCount = 0
    pendingRetryJob?.cancel()
    _uiState.update {
      it.copy(
        isAuthenticating = true,
        loginError = null,
        connectionStatus = ConnectionStatus.CONNECTING,
      )
    }

    startAuthTimeout()
    socketClient.connectAndAuth(url, code, deviceId)
  }

  fun unlockCalculator() {
    _uiState.update {
      it.copy(
        screen = AppScreen.Login,
        loginError = null,
      )
    }
  }

  fun lockToCalculator() {
    _uiState.update {
      it.copy(
        screen = AppScreen.Calculator,
        codeInput = "",
        loginError = null,
      )
    }
  }

  fun submitBiometricLogin() {
    val state = _uiState.value
    if (state.isAuthenticating) return

    val savedCode = biometricStore.readSavedCode()
    if (savedCode.isNullOrEmpty()) {
      biometricStore.clear()
      _uiState.update {
        it.copy(
          biometricLoginAvailable = false,
          loginError = appContext.getString(R.string.login_error_invalid_code),
        )
      }
      return
    }

    val url = state.serverUrl.trim()
    if (!ServerPreferences.isValidWsUrl(url)) {
      _uiState.update {
        it.copy(loginError = appContext.getString(R.string.login_error_server_not_configured))
      }
      return
    }

    sessionCode = savedCode
    lastLoginUsedBiometric = true
    authRetryCount = 0
    pendingRetryJob?.cancel()
    _uiState.update {
      it.copy(
        isAuthenticating = true,
        loginError = null,
        connectionStatus = ConnectionStatus.CONNECTING,
      )
    }

    startAuthTimeout()
    socketClient.connectAndAuth(url, savedCode, deviceId)
  }

  fun confirmBiometricEnroll() {
    val codeToSave = pendingBiometricCode ?: sessionCode
    if (!codeToSave.isNullOrEmpty()) {
      val saved = biometricStore.saveCode(codeToSave)
      _uiState.update {
        it.copy(
          biometricLoginAvailable = saved,
          showBiometricEnrollDialog = false,
        )
      }
      if (saved) {
        tonePlayer.playConfirm()
      }
    } else {
      _uiState.update { it.copy(showBiometricEnrollDialog = false) }
    }
    pendingBiometricCode = null
  }

  fun dismissBiometricEnroll() {
    pendingBiometricCode = null
    _uiState.update { it.copy(showBiometricEnrollDialog = false) }
  }

  fun reconnect() {
    val code = sessionCode
    val url = _uiState.value.serverUrl.trim()
    if (code.isNullOrEmpty() || !ServerPreferences.isValidWsUrl(url)) {
      logoutToLogin()
      return
    }
    autoReconnectJob?.cancel()
    reconnectAttemptCount = (reconnectAttemptCount + 1).coerceAtLeast(1)
    _uiState.update {
      it.copy(
        connectionStatus = ConnectionStatus.CONNECTING,
        isAutoReconnecting = true,
        reconnectAttempt = reconnectAttemptCount,
        radioErrorBanner = null,
        adminMessage = null,
      )
    }
    startSessionReconnectTimeout()
    socketClient.connectAndAuth(url, code, deviceId)
  }

  fun onAppResumed() {
    isAppInForeground = true
    val state = _uiState.value
    if (
      (state.screen == AppScreen.Radio || state.screen == AppScreen.Admin) &&
      state.connectionStatus == ConnectionStatus.DISCONNECTED &&
      !sessionCode.isNullOrEmpty()
    ) {
      reconnectAttemptCount = 0
      startAutoReconnect(immediate = true)
    }
  }

  fun startTransmitting() {
    val state = _uiState.value
    if (state.screen != AppScreen.Radio) return
    if (state.connectionStatus != ConnectionStatus.CONNECTED) {
      tonePlayer.playDisconnectError()
      return
    }
    if (state.isTransmitting) return

    val inDirectCall = state.directCallState is DirectCallState.Active
    // Half-duplex busy lock applies on the public channel; direct 1-to-1 calls are private & unobstructed
    val otherSpeakerActive = !inDirectCall && (
      (state.activeSpeakerId != null && state.activeSpeakerId != state.selfClientId) ||
        state.activeRxSpeakers > 0 ||
        state.serverTalkingCount > 0
      )
    if (otherSpeakerActive) {
      showChannelBusy(
        message = if (!state.activeSpeakerLabel.isNullOrBlank()) {
          appContext.getString(R.string.ptt_receiving_who, state.activeSpeakerLabel)
        } else {
          appContext.getString(R.string.ptt_channel_busy_detail)
        }
      )
      return
    }

    // Signal server and play chirp/vibration INSTANTLY before blocking on AudioRecord startup
    socketClient.sendTxStart()
    tonePlayer.playTxStart()
    tonePlayer.vibrateTxStart()

    val startedAt = SystemClock.elapsedRealtime()
    _uiState.update {
      it.copy(
        isTransmitting = true,
        txElapsedMs = 0L,
        radioErrorBanner = null,
        micPermissionMissing = false,
      )
    }

    val started = audioEngine.startRecording()
    if (!started) {
      socketClient.sendTxStop()
      _uiState.update { it.copy(isTransmitting = false, txElapsedMs = 0L) }
      return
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

  private fun showChannelBusy(message: String) {
    tonePlayer.playChannelBusy()
    tonePlayer.vibrateBusy()
    busyBannerJob?.cancel()
    _uiState.update { it.copy(channelBusyBanner = message, isBusyAlertActive = true) }
    busyBannerJob = viewModelScope.launch {
      delay(2_400L)
      _uiState.update { it.copy(channelBusyBanner = null, isBusyAlertActive = false) }
    }
  }

  private fun showPresenceBanner(message: String, isAlert: Boolean) {
    eventBannerJob?.cancel()
    _uiState.update { it.copy(recentEventBanner = message, recentEventIsAlert = isAlert) }
    eventBannerJob = viewModelScope.launch {
      delay(3_600L)
      _uiState.update { it.copy(recentEventBanner = null) }
    }
  }

  fun stopTransmitting(playTone: Boolean = true, forceStopInHandsFree: Boolean = false) {
    val state = _uiState.value
    val keepHandsFreeActive = !forceStopInHandsFree &&
      state.directCallState is DirectCallState.Active &&
      state.isCallHandsFreeEnabled
    if (keepHandsFreeActive) return

    val wasTransmitting = state.isTransmitting
    txTimerJob?.cancel()
    txTimerJob = null

    if (wasTransmitting) {
      audioEngine.stopRecording()
      socketClient.sendTxStop()
      if (playTone) {
        tonePlayer.playTxStop()
        tonePlayer.vibrateTxStop()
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

  fun toggleAlarmMute() {
    val newMuted = !_uiState.value.isAlarmMuted
    serverPrefs.setAlarmMuted(newMuted)
    tonePlayer.setAlarmMuted(newMuted)
    _uiState.update { it.copy(isAlarmMuted = newMuted) }
    if (!newMuted) {
      tonePlayer.playConfirm()
    }
  }

  fun toggleCallSilent() {
    val newSilent = !_uiState.value.isCallSilent
    serverPrefs.setCallSilent(newSilent)
    _uiState.update { it.copy(isCallSilent = newSilent) }
    if (newSilent) {
      tonePlayer.silenceIncomingCallRingtone()
    } else {
      tonePlayer.playConfirm()
    }
  }

  fun toggleCallVibrate() {
    val newVibrate = !_uiState.value.isCallVibrateEnabled
    serverPrefs.setCallVibrateEnabled(newVibrate)
    _uiState.update { it.copy(isCallVibrateEnabled = newVibrate) }
    if (newVibrate) {
      tonePlayer.vibrateTxStart()
    }
  }

  fun silenceIncomingCallAlert() {
    tonePlayer.silenceIncomingCallRingtone()
  }

  fun toggleCallSpeakerphone() {
    val newSpeaker = !_uiState.value.isCallSpeakerEnabled
    serverPrefs.setCallSpeakerDefault(newSpeaker)
    _uiState.update { it.copy(isCallSpeakerEnabled = newSpeaker) }
    if (_uiState.value.directCallState is DirectCallState.Active) {
      audioEngine.setCallSpeakerphone(newSpeaker)
    }
  }

  fun toggleCallHandsFreeMode() {
    val state = _uiState.value
    val nextHandsFree = !state.isCallHandsFreeEnabled
    _uiState.update { it.copy(isCallHandsFreeEnabled = nextHandsFree) }
    if (state.directCallState is DirectCallState.Active) {
      if (nextHandsFree) {
        startHandsFreeCallAudio()
      } else {
        stopTransmitting(playTone = false, forceStopInHandsFree = true)
      }
    }
  }

  private fun startHandsFreeCallAudio() {
    val state = _uiState.value
    if (state.screen != AppScreen.Radio || state.connectionStatus != ConnectionStatus.CONNECTED) return
    if (state.directCallState !is DirectCallState.Active) return
    if (state.isTransmitting) return

    socketClient.sendTxStart()
    val startedAt = SystemClock.elapsedRealtime()
    _uiState.update {
      it.copy(
        isTransmitting = true,
        txElapsedMs = 0L,
        radioErrorBanner = null,
        micPermissionMissing = false,
      )
    }
    val started = audioEngine.startRecording()
    if (!started) {
      socketClient.sendTxStop()
      _uiState.update { it.copy(isTransmitting = false, txElapsedMs = 0L) }
      return
    }
    txTimerJob?.cancel()
    txTimerJob = viewModelScope.launch {
      while (true) {
        delay(250L)
        val elapsed = SystemClock.elapsedRealtime() - startedAt
        _uiState.update { if (it.isTransmitting) it.copy(txElapsedMs = elapsed) else it }
      }
    }
  }

  fun toggleBackgroundMode(enabled: Boolean) {
    serverPrefs.setBackgroundEnabled(enabled)
    _uiState.update { it.copy(isBackgroundEnabled = enabled) }
    val state = _uiState.value
    if (enabled && state.screen == AppScreen.Radio && state.connectionStatus == ConnectionStatus.CONNECTED) {
      RadioKeepAliveService.startOrUpdate(
        appContext,
        appContext.getString(R.string.notif_service_online, state.onlineCount),
      )
    } else if (!enabled) {
      RadioKeepAliveService.stop(appContext)
    }
    showPresenceBanner(
      appContext.getString(if (enabled) R.string.bg_mode_enabled_toast else R.string.bg_mode_disabled_toast),
      isAlert = false,
    )
  }

  fun startDirectCall(targetId: Int, targetLabel: String, targetNumber: Int = 0) {
    val state = _uiState.value
    if (state.connectionStatus != ConnectionStatus.CONNECTED) {
      showPresenceBanner(appContext.getString(R.string.ptt_offline), isAlert = true)
      return
    }
    if (targetId <= 0 && targetNumber <= 0) {
      return
    }
    if (targetId > 0 && targetId == state.selfClientId) {
      showPresenceBanner(appContext.getString(R.string.dialer_self_error), isAlert = true)
      return
    }
    if (targetNumber > 0 && targetNumber == state.selfNumber) {
      showPresenceBanner(appContext.getString(R.string.dialer_self_error), isAlert = true)
      return
    }
    if (state.directCallState !is DirectCallState.Idle) {
      showPresenceBanner(appContext.getString(R.string.direct_call_busy_error), isAlert = true)
      return
    }
    stopTransmitting(playTone = false)
    val sent = socketClient.sendDirectCallRequest(targetId = targetId, targetNumber = targetNumber)
    if (sent) {
      val displayLabel = targetLabel.ifBlank { if (targetNumber > 0) "کاربر $targetNumber" else "کاربر" }
      _uiState.update { it.copy(directCallState = DirectCallState.RingingOut(targetId, displayLabel)) }
      tonePlayer.playConfirm()
    }
  }

  fun startDirectCallByNumber(number: Int) {
    val state = _uiState.value
    if (number <= 0) {
      showPresenceBanner(appContext.getString(R.string.dialer_invalid_number), isAlert = true)
      return
    }
    if (state.connectionStatus != ConnectionStatus.CONNECTED) {
      showPresenceBanner(appContext.getString(R.string.ptt_offline), isAlert = true)
      return
    }
    if (state.selfNumber > 0 && number == state.selfNumber) {
      showPresenceBanner(appContext.getString(R.string.dialer_self_error), isAlert = true)
      return
    }
    if (state.directCallState !is DirectCallState.Idle) {
      showPresenceBanner(appContext.getString(R.string.direct_call_busy_error), isAlert = true)
      return
    }
    val member = state.members.firstOrNull { it.number == number }
    if (member != null && member.id == state.selfClientId) {
      showPresenceBanner(appContext.getString(R.string.dialer_self_error), isAlert = true)
      return
    }
    if (member != null && member.status == com.example.network.MemberStatus.OFFLINE) {
      showPresenceBanner(appContext.getString(R.string.dialer_user_offline_msg, number), isAlert = true)
      return
    }
    if (member != null && member.inCall) {
      showPresenceBanner(appContext.getString(R.string.dialer_user_busy_msg, number), isAlert = true)
      return
    }
    startDirectCall(
      targetId = member?.id ?: 0,
      targetLabel = member?.label ?: "کاربر $number",
      targetNumber = number,
    )
  }

  fun acceptDirectCall() {
    if (_uiState.value.directCallState !is DirectCallState.RingingIn) return
    tonePlayer.stopIncomingCallAlert()
    stopTransmitting(playTone = false, forceStopInHandsFree = true)
    RadioNotifier.cancelIncomingCall(appContext)
    socketClient.sendDirectCallAccept()
  }

  fun rejectDirectCall() {
    tonePlayer.stopIncomingCallAlert()
    RadioNotifier.cancelIncomingCall(appContext)
    socketClient.sendDirectCallReject()
    audioEngine.setCallAudioMode(active = false, speakerphone = false)
    _uiState.update { it.copy(directCallState = DirectCallState.Idle) }
  }

  fun endDirectCall() {
    tonePlayer.stopIncomingCallAlert()
    stopTransmitting(playTone = false, forceStopInHandsFree = true)
    audioEngine.setCallAudioMode(active = false, speakerphone = false)
    RadioNotifier.cancelIncomingCall(appContext)
    socketClient.sendDirectCallEnd()
    _uiState.update { it.copy(directCallState = DirectCallState.Idle) }
  }

  fun saveServerUrls(primaryRaw: String, fallbackRaw: String) {
    val primary = primaryRaw.trim()
    val fallback = fallbackRaw.trim()
    if (!ServerPreferences.isValidWsUrl(primary)) {
      _uiState.update {
        it.copy(
          adminServerMessage = appContext.getString(R.string.admin_server_invalid),
          adminServerMessageIsError = true,
        )
      }
      return
    }
    if (fallback.isNotEmpty() && !ServerPreferences.isValidWsUrl(fallback)) {
      _uiState.update {
        it.copy(
          adminServerMessage = appContext.getString(R.string.admin_server_invalid),
          adminServerMessageIsError = true,
        )
      }
      return
    }
    serverPrefs.setServerUrl(primary)
    serverPrefs.setFallbackServerUrl(fallback)
    useFallbackUrlNext = false
    _uiState.update {
      it.copy(
        serverUrl = primary,
        fallbackServerUrl = fallback,
        adminServerMessage = appContext.getString(R.string.admin_server_saved),
        adminServerMessageIsError = false,
      )
    }
    tonePlayer.playConfirm()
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

  fun saveNewAdminCode() {
    val state = _uiState.value
    if (state.screen != AppScreen.Admin || state.isSavingAdminCode) return

    if (state.connectionStatus != ConnectionStatus.CONNECTED) {
      _uiState.update {
        it.copy(
          adminCodeMessage = appContext.getString(R.string.admin_error_disconnected),
          adminCodeMessageIsError = true,
        )
      }
      return
    }

    val newCode = state.newAdminCodeInput.trim()
    if (!USER_CODE_REGEX.matches(newCode)) {
      _uiState.update {
        it.copy(
          adminCodeMessage = appContext.getString(R.string.admin_error_invalid_format),
          adminCodeMessageIsError = true,
        )
      }
      return
    }

    _uiState.update {
      it.copy(
        isSavingAdminCode = true,
        adminCodeMessage = null,
        adminCodeMessageIsError = false,
      )
    }

    val sent = socketClient.sendUpdateAdminCode(newCode)
    if (!sent) {
      _uiState.update {
        it.copy(
          isSavingAdminCode = false,
          adminCodeMessage = appContext.getString(R.string.admin_error_disconnected),
          adminCodeMessageIsError = true,
        )
      }
    }
  }

  fun onAppBackgrounded() {
    isAppInForeground = false
    val state = _uiState.value
    if ((state.screen == AppScreen.Login || state.screen == AppScreen.Calculator) && !state.isAuthenticating) {
      return
    }

    // Release mic unless we are in an active direct phone call (e.g. held to ear / locked briefly)
    val inActiveDirectCall = state.directCallState is DirectCallState.Active
    if (!inActiveDirectCall) {
      stopTransmitting(playTone = false, forceStopInHandsFree = true)
    }

    // Keep WebSocket & incoming audio/notifications live in background when opted in or during an active call
    if ((state.isBackgroundEnabled || inActiveDirectCall) && state.screen == AppScreen.Radio && !sessionCode.isNullOrEmpty()) {
      val statusText = if (state.connectionStatus == ConnectionStatus.CONNECTED) {
        appContext.getString(R.string.notif_service_online, state.onlineCount)
      } else {
        appContext.getString(R.string.notif_service_standby)
      }
      RadioKeepAliveService.startOrUpdate(appContext, statusText)
      return
    }

    val wasConnectedOrConnecting = state.connectionStatus != ConnectionStatus.DISCONNECTED
    authTimeoutJob?.cancel()
    pendingRetryJob?.cancel()
    autoReconnectJob?.cancel()
    reconnectAttemptCount = 0
    activeRemoteIds.clear()
    audioEngine.stopAll()
    socketClient.disconnect(intentional = true, sendLogoutFrame = true)
    RadioKeepAliveService.stop(appContext)
    RadioNotifier.cancelIncomingCall(appContext)

    if (wasConnectedOrConnecting) {
      tonePlayer.playTxStop()
    }

    _uiState.update {
      it.copy(
        connectionStatus = ConnectionStatus.DISCONNECTED,
        isAuthenticating = false,
        isAutoReconnecting = false,
        reconnectAttempt = 0,
        connectionQualityPercent = 0,
        pingMs = null,
        isSavingCode = false,
        activeRxSpeakers = 0,
        serverTalkingCount = 0,
        rxAudioLevel = 0f,
        directCallState = DirectCallState.Idle,
      )
    }
  }

  fun logoutToLogin() {
    tonePlayer.stopIncomingCallAlert()
    stopTransmitting(playTone = false, forceStopInHandsFree = true)
    authTimeoutJob?.cancel()
    pendingRetryJob?.cancel()
    autoReconnectJob?.cancel()
    busyBannerJob?.cancel()
    eventBannerJob?.cancel()
    reconnectAttemptCount = 0
    activeRemoteIds.clear()
    audioEngine.setEncryptionKey(null)
    audioEngine.stopAll()
    socketClient.disconnect(intentional = true, sendLogoutFrame = true)
    RadioKeepAliveService.stop(appContext)
    RadioNotifier.cancelIncomingCall(appContext)
    sessionCode = null

    _uiState.update {
      RadioUiState(
        serverUrl = it.serverUrl,
        fallbackServerUrl = it.fallbackServerUrl,
        isAlarmMuted = it.isAlarmMuted,
        isBackgroundEnabled = it.isBackgroundEnabled,
        biometricLoginAvailable = biometricStore.isBiometricAvailable() && biometricStore.hasSavedCode(),
      )
    }
  }

  private fun startAuthTimeout() {
    authTimeoutJob?.cancel()
    authTimeoutJob = viewModelScope.launch {
      delay(AUTH_TIMEOUT_MS)
      if (_uiState.value.isAuthenticating) {
        socketClient.disconnect(intentional = true, sendLogoutFrame = false)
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

  private fun startSessionReconnectTimeout() {
    authTimeoutJob?.cancel()
    authTimeoutJob = viewModelScope.launch {
      delay(RECONNECT_ATTEMPT_TIMEOUT_MS)
      val state = _uiState.value
      if (
        (state.screen == AppScreen.Radio || state.screen == AppScreen.Admin) &&
        state.connectionStatus == ConnectionStatus.CONNECTING &&
        isAppInForeground &&
        !sessionCode.isNullOrEmpty()
      ) {
        socketClient.disconnect(intentional = true, sendLogoutFrame = false)
        startAutoReconnect(immediate = false)
      }
    }
  }

  private fun resolveActiveServerUrl(): String {
    val primary = _uiState.value.serverUrl.trim()
    val fallback = _uiState.value.fallbackServerUrl.trim()
    return if (useFallbackUrlNext && ServerPreferences.isValidWsUrl(fallback)) {
      fallback
    } else {
      primary
    }
  }

  private fun startAutoReconnect(immediate: Boolean) {
    val code = sessionCode ?: return
    val stateNow = _uiState.value
    val canRunInBackground = stateNow.isBackgroundEnabled && stateNow.screen == AppScreen.Radio
    if ((!isAppInForeground && !canRunInBackground) || !ServerPreferences.isValidWsUrl(stateNow.serverUrl.trim())) return

    autoReconnectJob?.cancel()
    autoReconnectJob = viewModelScope.launch {
      val nextAttempt = reconnectAttemptCount + 1
      val delayMs = if (immediate) {
        0L
      } else {
        when (nextAttempt) {
          1 -> 1_200L
          2 -> 2_000L
          3 -> 3_000L
          4 -> 4_000L
          else -> 5_000L
        }
      }

      if (stateNow.fallbackServerUrl.isNotBlank() && nextAttempt >= 2) {
        useFallbackUrlNext = !useFallbackUrlNext
      }

      _uiState.update {
        it.copy(
          connectionStatus = ConnectionStatus.CONNECTING,
          isAutoReconnecting = true,
          reconnectAttempt = nextAttempt,
        )
      }

      if (delayMs > 0L) {
        delay(delayMs)
      }

      val state = _uiState.value
      val stillAllowed = isAppInForeground || (state.isBackgroundEnabled && state.screen == AppScreen.Radio)
      if (
        !stillAllowed ||
        sessionCode == null ||
        (state.screen != AppScreen.Radio && state.screen != AppScreen.Admin) ||
        state.connectionStatus == ConnectionStatus.CONNECTED
      ) {
        return@launch
      }

      reconnectAttemptCount = nextAttempt
      startSessionReconnectTimeout()
      socketClient.connectAndAuth(resolveActiveServerUrl(), code, deviceId)
    }
  }

  private fun handleSocketEvent(event: RadioSocketEvent) {
    // CRITICAL: Audio packets go straight to the lock-free playback queue on the socket
    // reader thread so incoming speech never waits on Compose / main-thread frames.
    if (event is RadioSocketEvent.AudioFrameReceived) {
      if (_uiState.value.screen == AppScreen.Radio) {
        audioEngine.enqueueIncomingAudio(
          senderId = event.senderId,
          pcmBytes = event.bytes,
          offset = event.offset,
          length = event.length,
        )
      }
      return
    }

    viewModelScope.launch {
      when (event) {
        is RadioSocketEvent.Authenticated -> {
          authTimeoutJob?.cancel()
          autoReconnectJob?.cancel()
          pendingRetryJob?.cancel()
          reconnectAttemptCount = 0
          activeRemoteIds.clear()
          // Hard policy: Biometric login is NEVER allowed for the master/admin code.
          if (lastLoginUsedBiometric && event.role == UserRole.ADMIN) {
            pendingBiometricCode = null
            biometricStore.clear()
            sessionCode = null
            audioEngine.stopAll()
            socketClient.disconnect(intentional = true, sendLogoutFrame = true)
            _uiState.update {
              it.copy(
                screen = AppScreen.Login,
                connectionStatus = ConnectionStatus.DISCONNECTED,
                isAuthenticating = false,
                isAutoReconnecting = false,
                reconnectAttempt = 0,
                members = emptyList(),
                biometricLoginAvailable = false,
                showBiometricEnrollDialog = false,
                loginError = appContext.getString(R.string.biometric_error_admin_forbidden),
              )
            }
            tonePlayer.playDisconnectError()
            return@launch
          }

          val targetScreen = if (event.role == UserRole.ADMIN) {
            audioEngine.setEncryptionKey(null)
            audioEngine.stopAll()
            AppScreen.Admin
          } else {
            audioEngine.setEncryptionKey(sessionCode)
            audioEngine.startPlayback()
            tonePlayer.playConfirm()
            AppScreen.Radio
          }
          val currentCode = sessionCode
          // Only offer fingerprint enrollment for regular USER logins (never for master/admin code).
          val shouldOfferBiometric =
            event.role == UserRole.USER &&
              !lastLoginUsedBiometric &&
              !currentCode.isNullOrEmpty() &&
              biometricStore.isBiometricAvailable() &&
              !biometricStore.isSameAsSaved(currentCode)
          if (shouldOfferBiometric) {
            pendingBiometricCode = currentCode
          } else if (event.role == UserRole.ADMIN) {
            pendingBiometricCode = null
          }
          lastLoginUsedBiometric = true

          if (targetScreen == AppScreen.Radio && _uiState.value.isBackgroundEnabled) {
            RadioKeepAliveService.startOrUpdate(
              appContext,
              appContext.getString(R.string.notif_service_online, event.onlineCount),
            )
          }

          _uiState.update {
            it.copy(
              screen = targetScreen,
              connectionStatus = ConnectionStatus.CONNECTED,
              selfClientId = event.clientId,
              selfNumber = event.selfNumber,
              selfLabel = event.selfLabel ?: if (event.selfNumber > 0) "کاربر ${event.selfNumber}" else "",
              onlineCount = event.onlineCount,
              serverTalkingCount = if (event.floorSpeakerId != null && event.floorSpeakerId != event.clientId) 1 else 0,
              activeSpeakerId = event.floorSpeakerId?.takeIf { id -> id != event.clientId },
              activeSpeakerLabel = event.floorSpeakerLabel?.takeIf { event.floorSpeakerId != event.clientId },
              channelBusyBanner = null,
              isBusyAlertActive = false,
              members = event.members,
              isAutoReconnecting = false,
              reconnectAttempt = 0,
              isAuthenticating = false,
              loginError = null,
              radioErrorBanner = null,
              codeInput = "",
              biometricLoginAvailable = biometricStore.isBiometricAvailable() && biometricStore.hasSavedCode(),
              showBiometricEnrollDialog = when {
                event.role == UserRole.ADMIN -> false
                shouldOfferBiometric -> true
                else -> it.showBiometricEnrollDialog
              },
            )
          }
        }

        is RadioSocketEvent.AuthFailed -> {
          authTimeoutJob?.cancel()
          autoReconnectJob?.cancel()
          pendingRetryJob?.cancel()
          reconnectAttemptCount = 0
          pendingBiometricCode = null
          biometricStore.clear()
          sessionCode = null
          activeRemoteIds.clear()
          audioEngine.stopAll()
          socketClient.disconnect(intentional = true, sendLogoutFrame = false)
          _uiState.update {
            it.copy(
              screen = AppScreen.Login,
              isAuthenticating = false,
              isAutoReconnecting = false,
              reconnectAttempt = 0,
              connectionStatus = ConnectionStatus.DISCONNECTED,
              members = emptyList(),
              biometricLoginAvailable = false,
              showBiometricEnrollDialog = false,
              loginError = event.message,
            )
          }
          tonePlayer.playDisconnectError()
        }

        is RadioSocketEvent.ForceLoggedOut -> {
          authTimeoutJob?.cancel()
          autoReconnectJob?.cancel()
          pendingRetryJob?.cancel()
          reconnectAttemptCount = 0
          pendingBiometricCode = null
          biometricStore.clear()
          sessionCode = null
          stopTransmitting(playTone = false)
          activeRemoteIds.clear()
          audioEngine.stopAll()
          socketClient.disconnect(intentional = true, sendLogoutFrame = false)
          tonePlayer.playDisconnectError()
          _uiState.update {
            RadioUiState(
              serverUrl = it.serverUrl,
              screen = AppScreen.Login,
              isAlarmMuted = it.isAlarmMuted,
              biometricLoginAvailable = false,
              loginError = event.message,
            )
          }
        }

        is RadioSocketEvent.RoomStateUpdated -> {
          if (_uiState.value.isBackgroundEnabled && _uiState.value.screen == AppScreen.Radio && !isAppInForeground) {
            RadioKeepAliveService.startOrUpdate(
              appContext,
              appContext.getString(R.string.notif_service_online, event.onlineCount),
            )
          }
          _uiState.update {
            val otherSpeakerId = event.floorSpeakerId?.takeIf { id -> id != it.selfClientId }
            val otherSpeakerLabel = if (otherSpeakerId != null) {
              event.floorSpeakerLabel ?: event.members.firstOrNull { m -> m.id == otherSpeakerId }?.label
            } else {
              null
            }
            it.copy(
              onlineCount = event.onlineCount,
              serverTalkingCount = event.talkingCount,
              activeSpeakerId = otherSpeakerId,
              activeSpeakerLabel = otherSpeakerLabel,
              members = event.members,
            )
          }
        }

        is RadioSocketEvent.MemberPresenceEvent -> {
          val isDisconnect = event.eventType != "online"
          showPresenceBanner(event.message, isAlert = isDisconnect)
          val title = appContext.getString(
            if (isDisconnect) R.string.notif_member_offline_title else R.string.notif_member_online_title
          )
          RadioNotifier.notifyPresenceEvent(
            context = appContext,
            memberNumber = event.number.takeIf { it > 0 },
            title = title,
            body = event.message,
            isMuted = _uiState.value.isAlarmMuted,
          )
        }

        is RadioSocketEvent.DirectCallIncoming -> {
          val cur = _uiState.value
          tonePlayer.startIncomingCallAlert(
            vibrate = cur.isCallVibrateEnabled,
            playRingtone = !cur.isCallSilent && !cur.isAlarmMuted,
          )
          _uiState.update {
            it.copy(directCallState = DirectCallState.RingingIn(event.peerId, event.peerLabel))
          }
          RadioNotifier.notifyIncomingCall(
            context = appContext,
            callerLabel = event.peerLabel,
            isMuted = cur.isCallSilent || cur.isAlarmMuted,
          )
        }

        is RadioSocketEvent.DirectCallRinging -> {
          _uiState.update {
            it.copy(directCallState = DirectCallState.RingingOut(event.peerId, event.peerLabel))
          }
        }

        is RadioSocketEvent.DirectCallConnected -> {
          tonePlayer.stopIncomingCallAlert()
          RadioNotifier.cancelIncomingCall(appContext)
          tonePlayer.vibrateTxStart()
          val useSpeaker = _uiState.value.isCallSpeakerEnabled
          audioEngine.setCallAudioMode(active = true, speakerphone = useSpeaker)
          _uiState.update {
            it.copy(
              directCallState = DirectCallState.Active(event.peerId, event.peerLabel),
              isCallHandsFreeEnabled = true,
              channelBusyBanner = null,
              isBusyAlertActive = false,
            )
          }
          showPresenceBanner(
            appContext.getString(R.string.direct_call_connected_banner, event.peerLabel),
            isAlert = false,
          )
          // Automatically open live full-duplex two-way voice for BOTH peers without holding PTT
          startHandsFreeCallAudio()
        }

        is RadioSocketEvent.DirectCallEnded -> {
          tonePlayer.stopIncomingCallAlert()
          RadioNotifier.cancelIncomingCall(appContext)
          stopTransmitting(playTone = false, forceStopInHandsFree = true)
          audioEngine.setCallAudioMode(active = false, speakerphone = false)
          tonePlayer.playTxStop()
          _uiState.update { it.copy(directCallState = DirectCallState.Idle) }
          val msg = when (event.reason) {
            "rejected" -> appContext.getString(R.string.direct_call_rejected_msg)
            "disconnected" -> appContext.getString(R.string.direct_call_disconnected_msg)
            else -> appContext.getString(R.string.direct_call_ended_msg)
          }
          showPresenceBanner(msg, isAlert = event.reason != "ended")
        }

        is RadioSocketEvent.DirectCallError -> {
          tonePlayer.stopIncomingCallAlert()
          audioEngine.setCallAudioMode(active = false, speakerphone = false)
          _uiState.update { it.copy(directCallState = DirectCallState.Idle) }
          tonePlayer.playDisconnectError()
          showPresenceBanner(event.message, isAlert = true)
        }

        is RadioSocketEvent.SenderStarted -> {
          if (_uiState.value.screen == AppScreen.Radio) {
            val isNew = activeRemoteIds.add(event.senderId)
            if (isNew) {
              tonePlayer.vibrateRxStart()
              if (!_uiState.value.isSpeakerMuted) {
                tonePlayer.playRxStart()
              }
            }
            _uiState.update { state ->
              val label = event.speakerLabel ?: state.members.firstOrNull { m -> m.id == event.senderId }?.label
              state.copy(
                activeSpeakerId = event.senderId,
                activeSpeakerLabel = label,
                members = state.members.map { m ->
                  if (m.id == event.senderId) m.copy(status = MemberStatus.TALKING) else m
                }
              )
            }
          }
        }

        is RadioSocketEvent.SenderStopped -> {
          activeRemoteIds.remove(event.senderId)
          audioEngine.removeSender(event.senderId)
          _uiState.update { state ->
            val clearFloor = state.activeSpeakerId == event.senderId
            state.copy(
              activeSpeakerId = if (clearFloor) null else state.activeSpeakerId,
              activeSpeakerLabel = if (clearFloor) null else state.activeSpeakerLabel,
              members = state.members.map { m ->
                if (m.id == event.senderId && m.status == MemberStatus.TALKING) {
                  m.copy(status = MemberStatus.ONLINE)
                } else {
                  m
                }
              }
            )
          }
        }

        is RadioSocketEvent.TxBusy -> {
          stopTransmitting(playTone = false)
          _uiState.update { state ->
            state.copy(
              activeSpeakerId = event.speakerId ?: state.activeSpeakerId,
              activeSpeakerLabel = event.speakerLabel ?: state.activeSpeakerLabel,
            )
          }
          showChannelBusy(
            if (!event.speakerLabel.isNullOrBlank()) {
              appContext.getString(R.string.ptt_receiving_who, event.speakerLabel)
            } else {
              event.message.ifBlank { appContext.getString(R.string.ptt_channel_busy_detail) }
            }
          )
        }

        is RadioSocketEvent.UserCodeUpdated -> {
          if (event.ok) {
            // Invalidate any previously saved user code on this device immediately.
            biometricStore.clear()
          }
          _uiState.update {
            it.copy(
              isSavingCode = false,
              newCodeInput = if (event.ok) "" else it.newCodeInput,
              adminMessage = event.message,
              adminMessageIsError = !event.ok,
              biometricLoginAvailable = if (event.ok) false else it.biometricLoginAvailable,
            )
          }
          if (event.ok) {
            tonePlayer.playConfirm()
          } else {
            tonePlayer.playDisconnectError()
          }
        }

        is RadioSocketEvent.ConnectionQualityUpdated -> {
          audioEngine.setHighLatencyMode(event.rttMs > 320)
          _uiState.update {
            if (it.connectionStatus == ConnectionStatus.CONNECTED) {
              it.copy(
                connectionQualityPercent = event.percent,
                pingMs = event.rttMs,
              )
            } else {
              it
            }
          }
        }

        is RadioSocketEvent.AdminCodeUpdated -> {
          if (event.ok && event.newCode.isNotBlank()) {
            sessionCode = event.newCode
          }
          _uiState.update {
            it.copy(
              isSavingAdminCode = false,
              newAdminCodeInput = if (event.ok) "" else it.newAdminCodeInput,
              adminCodeMessage = event.message,
              adminCodeMessageIsError = !event.ok,
            )
          }
          if (event.ok) {
            tonePlayer.playConfirm()
          } else {
            tonePlayer.playDisconnectError()
          }
        }

        is RadioSocketEvent.Disconnected -> {
          authTimeoutJob?.cancel()
          val current = _uiState.value

          // Auto-retry once on transient handshake failure while logging in (handles wake-up smoothly)
          if ((current.screen == AppScreen.Login || current.screen == AppScreen.Calculator) &&
            current.isAuthenticating &&
            event.unexpected &&
            authRetryCount < 1
          ) {
            val code = sessionCode
            val url = current.serverUrl.trim()
            if (!code.isNullOrEmpty() && ServerPreferences.isValidWsUrl(url)) {
              authRetryCount++
              pendingRetryJob?.cancel()
              pendingRetryJob = viewModelScope.launch {
                delay(900L)
                if (_uiState.value.isAuthenticating &&
                  (_uiState.value.screen == AppScreen.Login || _uiState.value.screen == AppScreen.Calculator)
                ) {
                  startAuthTimeout()
                  socketClient.connectAndAuth(url, code, deviceId)
                }
              }
              return@launch
            }
          }

          stopTransmitting(playTone = false)
          activeRemoteIds.clear()
          audioEngine.stopAll()

          if (current.screen == AppScreen.Login || current.screen == AppScreen.Calculator) {
            if (event.unexpected) {
              tonePlayer.playDisconnectError()
            }
            _uiState.update {
              it.copy(
                screen = AppScreen.Login,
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
            val canRetryInBackground = current.isBackgroundEnabled && current.screen == AppScreen.Radio
            val shouldKeepRetrying = event.unexpected && (isAppInForeground || canRetryInBackground) && !sessionCode.isNullOrEmpty()
            // Sound the disconnect alert once on the initial drop, not on every retry attempt
            if (event.unexpected && !current.isAutoReconnecting) {
              tonePlayer.playDisconnectError()
            }

            _uiState.update {
              it.copy(
                connectionStatus = if (shouldKeepRetrying) {
                  ConnectionStatus.CONNECTING
                } else {
                  ConnectionStatus.DISCONNECTED
                },
                connectionQualityPercent = 0,
                pingMs = null,
                isSavingCode = false,
                activeRxSpeakers = 0,
                serverTalkingCount = 0,
                rxAudioLevel = 0f,
                directCallState = DirectCallState.Idle,
                members = it.members.map { m ->
                  if (m.status == MemberStatus.ONLINE || m.status == MemberStatus.TALKING || m.status == MemberStatus.IN_CALL) {
                    m.copy(status = MemberStatus.RECONNECTING)
                  } else {
                    m
                  }
                },
              )
            }

            if (shouldKeepRetrying) {
              startAutoReconnect(immediate = false)
            }
          }
        }

        is RadioSocketEvent.AudioFrameReceived -> Unit
      }
    }
  }

  override fun onCleared() {
    tonePlayer.stopIncomingCallAlert()
    authTimeoutJob?.cancel()
    pendingRetryJob?.cancel()
    autoReconnectJob?.cancel()
    busyBannerJob?.cancel()
    eventBannerJob?.cancel()
    txTimerJob?.cancel()
    audioEngine.setEncryptionKey(null)
    audioEngine.stopAll()
    socketClient.shutdown()
    RadioKeepAliveService.stop(appContext)
    RadioNotifier.cancelIncomingCall(appContext)
    tonePlayer.release()
    super.onCleared()
  }

  companion object {
    private const val AUTH_TIMEOUT_MS = 45_000L // Generous for Render free-tier wake-up
    private const val RECONNECT_ATTEMPT_TIMEOUT_MS = 18_000L
    private val USER_CODE_REGEX = Regex("^\\d{4,12}$")
  }
}
