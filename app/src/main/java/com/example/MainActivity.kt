package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricPrompt
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.data.BiometricAuthStore
import com.example.service.RadioNotifier
import com.example.ui.AppScreen
import com.example.ui.RadioViewModel
import com.example.ui.screens.AdminScreen
import com.example.ui.screens.CalculatorScreen
import com.example.ui.screens.LoginScreen
import com.example.ui.screens.RadioScreen
import com.example.ui.theme.CarbonBg
import com.example.ui.theme.CarbonElevated
import com.example.ui.theme.TacticalRadioTheme
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TransmitAmber

class MainActivity : FragmentActivity() {
  private var isShowingBiometricPrompt: Boolean = false
  private var isRequestingMicPermission: Boolean = false

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge(
      statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
      navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
    )

    setContent {
      TacticalRadioTheme {
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
          val viewModel: RadioViewModel = viewModel()
          val uiState by viewModel.uiState.collectAsStateWithLifecycle()
          val context = LocalContext.current
          val lifecycleOwner = LocalLifecycleOwner.current

          var hasMicPermission by remember {
            mutableStateOf(
              ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
              ) == PackageManager.PERMISSION_GRANTED
            )
          }
          var hasNotificationPermission by remember {
            mutableStateOf(RadioNotifier.hasNotificationPermission(context))
          }
          var micPermissionFlowActive by remember { mutableStateOf(false) }

          val micPermissionLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission(),
          ) { granted ->
            isRequestingMicPermission = false
            micPermissionFlowActive = false
            hasMicPermission = granted
            viewModel.onMicPermissionMissing(!granted)
          }

          val notificationPermissionLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission(),
          ) { granted ->
            isRequestingMicPermission = false
            hasNotificationPermission = granted
          }

          fun requestMicPermissionSafely() {
            if (!micPermissionFlowActive) {
              isRequestingMicPermission = true
              micPermissionFlowActive = true
              try {
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
              } catch (_: Exception) {
                isRequestingMicPermission = false
                micPermissionFlowActive = false
              }
            }
          }

          fun requestNotificationPermissionSafely() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
              isRequestingMicPermission = true
              try {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
              } catch (_: Exception) {
                isRequestingMicPermission = false
              }
            } else {
              hasNotificationPermission = true
            }
          }

          fun openBatterySettingsSafely() {
            val batteryIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            try {
              startActivity(batteryIntent)
            } catch (_: Exception) {
              try {
                val appIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                  data = Uri.fromParts("package", packageName, null)
                }
                startActivity(appIntent)
              } catch (_: Exception) {
              }
            }
          }

          // Disconnect and play disconnect cue whenever the app moves to background
          // (skip transient ON_STOP triggered by system permission or biometric overlay)
          DisposableEffect(lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
              when (event) {
                Lifecycle.Event.ON_STOP -> {
                  if (!isRequestingMicPermission && !isShowingBiometricPrompt) {
                    viewModel.onAppBackgrounded()
                  }
                }
                Lifecycle.Event.ON_RESUME -> {
                  val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO,
                  ) == PackageManager.PERMISSION_GRANTED
                  hasMicPermission = granted
                  hasNotificationPermission = RadioNotifier.hasNotificationPermission(context)
                  if (granted) {
                    viewModel.onMicPermissionMissing(false)
                  }
                  viewModel.onAppResumed()
                }
                else -> Unit
              }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
              lifecycleOwner.lifecycle.removeObserver(observer)
            }
          }

          // Pre-warm server while user is on the login screen so sign-in is instant
          LaunchedEffect(Unit) {
            viewModel.preWarmServer()
          }

          // Prompt for microphone permission smoothly when entering the PTT radio screen
          LaunchedEffect(uiState.screen) {
            if (uiState.screen == AppScreen.Radio && !hasMicPermission) {
              requestMicPermissionSafely()
            }
          }

          when (uiState.screen) {
            AppScreen.Calculator -> CalculatorScreen(
              biometricLoginAvailable = uiState.biometricLoginAvailable,
              isAuthenticating = uiState.isAuthenticating,
              onUnlockToLogin = viewModel::unlockCalculator,
              onSilentBiometricTrigger = {
                showBiometricPrompt(
                  title = getString(R.string.calculator_title),
                  subtitle = "",
                  onAuthenticated = { viewModel.submitBiometricLogin() },
                )
              },
            )

            AppScreen.Login -> LoginScreen(
              uiState = uiState,
              onCodeChanged = viewModel::onCodeInputChanged,
              onSubmit = viewModel::submitLogin,
              onBackToCalculator = viewModel::lockToCalculator,
            )

            AppScreen.Radio -> RadioScreen(
              uiState = uiState,
              hasMicPermission = hasMicPermission,
              onRequestMicPermission = { requestMicPermissionSafely() },
              onPttStart = viewModel::startTransmitting,
              onPttStop = { viewModel.stopTransmitting(playTone = true) },
              onToggleMute = viewModel::toggleSpeakerMute,
              onToggleAlarmMute = viewModel::toggleAlarmMute,
              onReconnect = viewModel::reconnect,
              onLogout = viewModel::logoutToLogin,
              hasNotificationPermission = hasNotificationPermission,
              onRequestNotificationPermission = { requestNotificationPermissionSafely() },
              onToggleBackgroundMode = { enabled ->
                if (enabled && !hasNotificationPermission) {
                  requestNotificationPermissionSafely()
                }
                viewModel.toggleBackgroundMode(enabled)
              },
              onOpenBatterySettings = { openBatterySettingsSafely() },
              onStartDirectCall = { member ->
                viewModel.startDirectCall(member.id, member.label, member.number)
              },
              onStartDirectCallByNumber = viewModel::startDirectCallByNumber,
              onAcceptDirectCall = viewModel::acceptDirectCall,
              onRejectDirectCall = viewModel::rejectDirectCall,
              onEndDirectCall = viewModel::endDirectCall,
              onSilenceIncomingCall = viewModel::silenceIncomingCallAlert,
              onToggleCallSilent = viewModel::toggleCallSilent,
              onToggleCallVibrate = viewModel::toggleCallVibrate,
              onToggleCallSpeaker = viewModel::toggleCallSpeakerphone,
              onToggleCallHandsFree = viewModel::toggleCallHandsFreeMode,
            )

            AppScreen.Admin -> AdminScreen(
              uiState = uiState,
              onNewCodeChanged = viewModel::onNewCodeInputChanged,
              onSaveNewCode = viewModel::saveNewUserCode,
              onNewAdminCodeChanged = viewModel::onNewAdminCodeInputChanged,
              onSaveNewAdminCode = viewModel::saveNewAdminCode,
              onReconnect = viewModel::reconnect,
              onLogout = viewModel::logoutToLogin,
              onSaveServerUrls = viewModel::saveServerUrls,
            )
          }

          // Only display biometric enrollment prompt after entering Radio and once any OS mic prompt settles
          if (uiState.showBiometricEnrollDialog && uiState.screen == AppScreen.Radio && !micPermissionFlowActive) {
            AlertDialog(
              onDismissRequest = viewModel::dismissBiometricEnroll,
              containerColor = CarbonElevated,
              icon = {
                Icon(
                  imageVector = Icons.Rounded.Fingerprint,
                  contentDescription = null,
                  tint = TransmitAmber,
                )
              },
              title = {
                Text(
                  text = stringResource(R.string.biometric_enroll_title),
                  style = MaterialTheme.typography.titleMedium,
                  color = TextPrimary,
                )
              },
              text = {
                Text(
                  text = stringResource(R.string.biometric_enroll_body),
                  style = MaterialTheme.typography.bodyMedium,
                  color = TextSecondary,
                )
              },
              confirmButton = {
                Button(
                  onClick = {
                    showBiometricPrompt(
                      title = getString(R.string.biometric_prompt_enroll_title),
                      subtitle = getString(R.string.biometric_prompt_enroll_subtitle),
                      onAuthenticated = { viewModel.confirmBiometricEnroll() },
                    )
                  },
                  modifier = Modifier.testTag("enable_biometric_button"),
                  colors = ButtonDefaults.buttonColors(
                    containerColor = TransmitAmber,
                    contentColor = CarbonBg,
                  ),
                ) {
                  Text(text = stringResource(R.string.biometric_enroll_confirm))
                }
              },
              dismissButton = {
                TextButton(
                  onClick = viewModel::dismissBiometricEnroll,
                  modifier = Modifier.testTag("skip_biometric_button"),
                ) {
                  Text(
                    text = stringResource(R.string.biometric_enroll_later),
                    color = TextSecondary,
                  )
                }
              },
            )
          }
        }
      }
    }
  }

  private fun showBiometricPrompt(
    title: String,
    subtitle: String,
    onAuthenticated: () -> Unit,
  ) {
    if (isShowingBiometricPrompt || isFinishing || isDestroyed) return
    if (supportFragmentManager.isStateSaved) return
    if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return

    isShowingBiometricPrompt = true
    try {
      val executor = ContextCompat.getMainExecutor(this)
      val prompt = BiometricPrompt(
        this,
        executor,
        object : BiometricPrompt.AuthenticationCallback() {
          override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
            super.onAuthenticationSucceeded(result)
            isShowingBiometricPrompt = false
            onAuthenticated()
          }

          override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
            super.onAuthenticationError(errorCode, errString)
            isShowingBiometricPrompt = false
          }

          override fun onAuthenticationFailed() {
            super.onAuthenticationFailed()
          }
        },
      )

      val infoBuilder = BiometricPrompt.PromptInfo.Builder()
        .setTitle(title)
        .setNegativeButtonText(getString(R.string.biometric_cancel))
        .setAllowedAuthenticators(BiometricAuthStore.AUTHENTICATORS)
        .setConfirmationRequired(false)
      if (subtitle.isNotBlank()) {
        infoBuilder.setSubtitle(subtitle)
      }
      prompt.authenticate(infoBuilder.build())
    } catch (_: Exception) {
      isShowingBiometricPrompt = false
    }
  }
}
