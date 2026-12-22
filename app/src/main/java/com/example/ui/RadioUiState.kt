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

data class RadioUiState(
  val screen: AppScreen = AppScreen.Calculator,
  val serverUrl: String = "",
  val connectionStatus: ConnectionStatus = ConnectionStatus.DISCONNECTED,
  val selfClientId: Int = 0,
  val onlineCount: Int = 0,
  val serverTalkingCount: Int = 0,
  val members: List<RoomMember> = emptyList(),
  val isAutoReconnecting: Boolean = false,
  val reconnectAttempt: Int = 0,
  val connectionQualityPercent: Int = 0,
  val pingMs: Int? = null,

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
  val rxAudioLevel: Float = 0f,
  val isSpeakerMuted: Boolean = false,
  val isAlarmMuted: Boolean = false,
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
)
