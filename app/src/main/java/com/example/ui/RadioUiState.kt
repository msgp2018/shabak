package com.example.ui

import com.example.network.RoomMember

sealed interface AppScreen {
  data object Calculator : AppScreen
  data object Login : AppScreen
  data object Radio : AppScreen
  data object Admin : AppScreen
}

enum class ConnectionStatus {
  DISCONNECTED,
  CONNECTING,
  CONNECTED,
}

sealed interface DirectCallState {
  data object Idle : DirectCallState
  data class RingingOut(val peerId: Int, val peerLabel: String) : DirectCallState
  data class RingingIn(val peerId: Int, val peerLabel: String) : DirectCallState
  data class Active(val peerId: Int, val peerLabel: String) : DirectCallState
}

data class RadioUiState(
  val screen: AppScreen = AppScreen.Calculator,
  val serverUrl: String = "",
  val fallbackServerUrl: String = "",
  val connectionStatus: ConnectionStatus = ConnectionStatus.DISCONNECTED,
  val selfClientId: Int = 0,
  val selfNumber: Int = 0,
  val selfLabel: String = "",
  val onlineCount: Int = 0,
  val serverTalkingCount: Int = 0,
  val members: List<RoomMember> = emptyList(),
  val isAutoReconnecting: Boolean = false,
  val reconnectAttempt: Int = 0,
  val connectionQualityPercent: Int = 0,
  val pingMs: Int? = null,
  val isBackgroundEnabled: Boolean = false,

  // Login screen state
  val codeInput: String = "",
  val isAuthenticating: Boolean = false,
  val loginError: String? = null,
  val biometricLoginAvailable: Boolean = false,
  val showBiometricEnrollDialog: Boolean = false,

  // Radio PTT screen state
  val isTransmitting: Boolean = false,
  val txElapsedMs: Long = 0L,
  val txAudioLevel: Float = 0f,
  val activeRxSpeakers: Int = 0,
  val activeSpeakerId: Int? = null,
  val activeSpeakerLabel: String? = null,
  val channelBusyBanner: String? = null,
  val isBusyAlertActive: Boolean = false,
  val recentEventBanner: String? = null,
  val recentEventIsAlert: Boolean = false,
  val directCallState: DirectCallState = DirectCallState.Idle,
  val rxAudioLevel: Float = 0f,
  val isSpeakerMuted: Boolean = false,
  val isAlarmMuted: Boolean = false,
  val isCallSilent: Boolean = false,
  val isCallVibrateEnabled: Boolean = true,
  val isCallSpeakerEnabled: Boolean = false,
  val isCallHandsFreeEnabled: Boolean = true,
  val micPermissionMissing: Boolean = false,
  val radioErrorBanner: String? = null,

  // Admin screen state
  val newCodeInput: String = "",
  val isSavingCode: Boolean = false,
  val adminMessage: String? = null,
  val adminMessageIsError: Boolean = false,
  val newAdminCodeInput: String = "",
  val isSavingAdminCode: Boolean = false,
  val adminCodeMessage: String? = null,
  val adminCodeMessageIsError: Boolean = false,
  val adminServerMessage: String? = null,
  val adminServerMessageIsError: Boolean = false,
)
