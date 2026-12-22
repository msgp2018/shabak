package com.example

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.audio.ImaAdpcmCodec
import com.example.audio.PttAudioEngine
import com.example.network.MemberStatus
import com.example.network.RoomMember
import com.example.ui.AppScreen
import com.example.ui.ConnectionStatus
import com.example.ui.RadioUiState
import com.example.ui.screens.AdminScreen
import com.example.ui.screens.CalculatorScreen
import com.example.ui.screens.LoginScreen
import com.example.ui.screens.RadioScreen
import com.example.ui.theme.TacticalRadioTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LoginCrashAuditTest {

  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun calculator_unlocks_with_85_times_85() {
    var unlocked = false
    composeRule.setContent {
      TacticalRadioTheme {
        CalculatorScreen(
          biometricLoginAvailable = false,
          isAuthenticating = false,
          onUnlockToLogin = { unlocked = true },
          onSilentBiometricTrigger = {},
        )
      }
    }
    composeRule.onNodeWithTag("calc_8").performClick()
    composeRule.onNodeWithTag("calc_5").performClick()
    composeRule.onNodeWithTag("calc_mul").performClick()
    composeRule.onNodeWithTag("calc_8").performClick()
    composeRule.onNodeWithTag("calc_5").performClick()
    composeRule.onNodeWithTag("calc_eq").performClick()
    composeRule.waitForIdle()
    assertTrue("Expected 85×85= to unlock calculator", unlocked)
  }

  @Test
  fun radio_screen_renders_connected_with_members_and_sheet() {
    val members = listOf(
      RoomMember(id = 1, label = "کاربر ۱", status = MemberStatus.ONLINE),
      RoomMember(id = 2, label = "کاربر ۲", status = MemberStatus.TALKING),
      RoomMember(id = 3, label = "کاربر ۳", status = MemberStatus.RECONNECTING),
      RoomMember(id = 4, label = "کاربر ۴", status = MemberStatus.OFFLINE),
    )
    composeRule.setContent {
      TacticalRadioTheme {
        RadioScreen(
          uiState = RadioUiState(
            screen = AppScreen.Radio,
            connectionStatus = ConnectionStatus.CONNECTED,
            selfClientId = 1,
            onlineCount = 2,
            serverTalkingCount = 1,
            members = members,
            connectionQualityPercent = 88,
            pingMs = 112,
          ),
          hasMicPermission = true,
          onRequestMicPermission = {},
          onPttStart = {},
          onPttStop = {},
          onToggleMute = {},
          onToggleAlarmMute = {},
          onReconnect = {},
          onLogout = {},
        )
      }
    }
    composeRule.waitForIdle()
    composeRule.onNodeWithTag("online_count_badge").performClick()
    composeRule.waitForIdle()
  }

  @Test
  fun admin_screen_renders_connected_with_members() {
    val members = listOf(
      RoomMember(id = 1, label = "کاربر ۱", status = MemberStatus.ONLINE),
      RoomMember(id = 2, label = "کاربر ۲", status = MemberStatus.RECONNECTING),
    )
    composeRule.setContent {
      TacticalRadioTheme {
        AdminScreen(
          uiState = RadioUiState(
            screen = AppScreen.Admin,
            connectionStatus = ConnectionStatus.CONNECTED,
            onlineCount = 1,
            members = members,
            connectionQualityPercent = 92,
            pingMs = 95,
          ),
          onNewCodeChanged = {},
          onSaveNewCode = {},
          onNewAdminCodeChanged = {},
          onSaveNewAdminCode = {},
          onReconnect = {},
          onLogout = {},
        )
      }
    }
    composeRule.waitForIdle()
  }

  @Test
  fun login_screen_renders_and_accepts_input() {
    composeRule.setContent {
      TacticalRadioTheme {
        LoginScreen(
          uiState = RadioUiState(
            screen = AppScreen.Login,
            codeInput = "8885",
            biometricLoginAvailable = false,
          ),
          onCodeChanged = {},
          onSubmit = {},
          onBackToCalculator = {},
        )
      }
    }
    composeRule.waitForIdle()
  }

  @Test
  fun adpcm_round_trip_and_audio_engine_playback() {
    val samples = ShortArray(320) { i -> (i * 50 % 10000).toShort() }
    val encoded = ImaAdpcmCodec.encode(samples, 320)
    assertTrue(ImaAdpcmCodec.isAdpcmFrame(encoded, 0, encoded.size))
    val decoded = ImaAdpcmCodec.decode(encoded, 0, encoded.size)
    assertEquals(320, decoded.size)

    val context = ApplicationProvider.getApplicationContext<Context>()
    val engine = PttAudioEngine(
      context = context,
      onAudioFrameCaptured = {},
      onTxLevelChanged = {},
      onRxStateChanged = { _, _ -> },
      onAudioError = {},
    )
    engine.startPlayback()
    engine.enqueueIncomingAudio(1, encoded, 0, encoded.size)
    engine.stopAll()
  }
}
