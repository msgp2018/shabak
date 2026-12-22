package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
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

          val micPermissionLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission(),
          ) { granted ->
            hasMicPermission = granted
            viewModel.onMicPermissionMissing(!granted)
          }

          // Disconnect and play disconnect cue whenever the app moves to background
          DisposableEffect(lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
              when (event) {
                Lifecycle.Event.ON_STOP -> {
                  viewModel.onAppBackgrounded()
                }
                Lifecycle.Event.ON_RESUME -> {
                  val granted = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.RECORD_AUDIO,
                  ) == PackageManager.PERMISSION_GRANTED
                  hasMicPermission = granted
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
              micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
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
              onBiometricLoginClick = {
                showBiometricPrompt(
                  title = getString(R.string.biometric_prompt_login_title),
                  subtitle = getString(R.string.biometric_prompt_login_subtitle),
                  onAuthenticated = { viewModel.submitBiometricLogin() },
                )
              },
              onBackToCalculator = viewModel::lockToCalculator,
            )

            AppScreen.Radio -> RadioScreen(
              uiState = uiState,
              hasMicPermission = hasMicPermission,
              onRequestMicPermission = {
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
              },
              onPttStart = viewModel::startTransmitting,
              onPttStop = { viewModel.stopTransmitting(playTone = true) },
              onToggleMute = viewModel::toggleSpeakerMute,
              onToggleAlarmMute = viewModel::toggleAlarmMute,
              onReconnect = viewModel::reconnect,
              onLogout = viewModel::logoutToLogin,
            )

            AppScreen.Admin -> AdminScreen(
              uiState = uiState,
              onNewCodeChanged = viewModel::onNewCodeInputChanged,
              onSaveNewCode = viewModel::saveNewUserCode,
              onNewAdminCodeChanged = viewModel::onNewAdminCodeInputChanged,
              onSaveNewAdminCode = viewModel::saveNewAdminCode,
              onReconnect = viewModel::reconnect,
              onLogout = viewModel::logoutToLogin,
            )
          }

          if (uiState.showBiometricEnrollDialog) {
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
    val executor = ContextCompat.getMainExecutor(this)
    val prompt = BiometricPrompt(
      this,
      executor,
      object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
          super.onAuthenticationSucceeded(result)
          onAuthenticated()
        }
      },
    )

    val infoBuilder = BiometricPrompt.PromptInfo.Builder()
      .setTitle(title)
      .setNegativeButtonText(getString(R.string.biometric_cancel))
      .setAllowedAuthenticators(BiometricAuthStore.AUTHENTICATORS)
    if (subtitle.isNotBlank()) {
      infoBuilder.setSubtitle(subtitle)
    }
    val info = infoBuilder.build()

    try {
      prompt.authenticate(info)
    } catch (_: Exception) {
    }
  }
}
