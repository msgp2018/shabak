package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.RadioUiState
import com.example.ui.components.TacticalBackdrop
import com.example.ui.theme.AlertRed
import com.example.ui.theme.AlertRedDeep
import com.example.ui.theme.BevelLine
import com.example.ui.theme.BevelStrong
import com.example.ui.theme.CarbonBg
import com.example.ui.theme.CarbonElevated
import com.example.ui.theme.CarbonHigh
import com.example.ui.theme.CarbonSurface
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TransmitAmber

@Composable
fun LoginScreen(
  uiState: RadioUiState,
  onCodeChanged: (String) -> Unit,
  onSubmit: () -> Unit,
  onBiometricLoginClick: () -> Unit,
) {
  var showCode by remember { mutableStateOf(false) }

  // Offer fingerprint prompt immediately on opening LoginScreen if previously enrolled
  LaunchedEffect(uiState.biometricLoginAvailable) {
    if (uiState.biometricLoginAvailable && !uiState.isAuthenticating && uiState.loginError == null) {
      onBiometricLoginClick()
    }
  }

  Box(modifier = Modifier.fillMaxSize()) {
    TacticalBackdrop(accentTint = TransmitAmber.copy(alpha = 0.35f))

    Column(
      modifier = Modifier
        .fillMaxSize()
        .systemBarsPadding()
        .imePadding()
        .padding(horizontal = 24.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.Center,
    ) {
      Column(
        modifier = Modifier
          .widthIn(max = 420.dp)
          .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        // Minimal cover emblem
        Box(
          modifier = Modifier
            .size(88.dp)
            .clip(CircleShape)
            .background(CarbonSurface)
            .border(2.dp, BevelStrong, CircleShape),
          contentAlignment = Alignment.Center,
        ) {
          Image(
            painter = painterResource(R.drawable.cover_note_icon_fg_1797951689354),
            contentDescription = stringResource(R.string.app_name),
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
          )
        }

        Spacer(modifier = Modifier.height(20.dp))

        Text(
          text = stringResource(R.string.app_name),
          style = MaterialTheme.typography.displaySmall,
          color = TextPrimary,
          textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(6.dp))

        Text(
          text = stringResource(R.string.login_subtitle),
          style = MaterialTheme.typography.bodyMedium,
          color = TextSecondary,
          textAlign = TextAlign.Center,
        )

        Spacer(modifier = Modifier.height(32.dp))

        // Single numeric input card (no server settings exposed)
        Surface(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(20.dp),
          color = CarbonSurface.copy(alpha = 0.94f),
          border = BorderStroke(1.dp, BevelLine),
        ) {
          Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
          ) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
              OutlinedTextField(
                value = uiState.codeInput,
                onValueChange = onCodeChanged,
                modifier = Modifier
                  .fillMaxWidth()
                  .testTag("passcode_input"),
                singleLine = true,
                enabled = !uiState.isAuthenticating,
                label = {
                  Text(
                    text = stringResource(R.string.login_code_label),
                    style = MaterialTheme.typography.labelMedium,
                  )
                },
                placeholder = {
                  Text(
                    text = stringResource(R.string.login_code_placeholder),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMuted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                  )
                },
                leadingIcon = {
                  Icon(
                    imageVector = Icons.Rounded.Key,
                    contentDescription = null,
                    tint = TextSecondary,
                  )
                },
                trailingIcon = {
                  IconButton(
                    onClick = { showCode = !showCode },
                    modifier = Modifier.testTag("toggle_code_visibility"),
                  ) {
                    Icon(
                      imageVector = if (showCode) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                      contentDescription = stringResource(
                        if (showCode) R.string.login_hide_code else R.string.login_show_code
                      ),
                      tint = TextSecondary,
                    )
                  }
                },
                textStyle = TextStyle(
                  fontFamily = JetBrainsMonoFontFamily,
                  fontSize = 22.sp,
                  fontWeight = FontWeight.Bold,
                  color = TextPrimary,
                  letterSpacing = 4.sp,
                  textAlign = TextAlign.Center,
                ),
                visualTransformation = if (showCode) {
                  VisualTransformation.None
                } else {
                  PasswordVisualTransformation()
                },
                keyboardOptions = KeyboardOptions(
                  keyboardType = KeyboardType.NumberPassword,
                  imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(
                  onDone = { onSubmit() },
                ),
                isError = uiState.loginError != null,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                  focusedBorderColor = TransmitAmber,
                  unfocusedBorderColor = BevelStrong,
                  errorBorderColor = AlertRed,
                  focusedContainerColor = CarbonElevated,
                  unfocusedContainerColor = CarbonElevated,
                  focusedLabelColor = TransmitAmber,
                  unfocusedLabelColor = TextSecondary,
                  cursorColor = TransmitAmber,
                ),
              )
            }

            AnimatedVisibility(
              visible = uiState.loginError != null,
              enter = fadeIn(),
              exit = fadeOut(),
            ) {
              Surface(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(top = 12.dp)
                  .testTag("login_error_text"),
                shape = RoundedCornerShape(12.dp),
                color = AlertRedDeep.copy(alpha = 0.75f),
                border = BorderStroke(1.dp, AlertRed.copy(alpha = 0.5f)),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = AlertRed,
                    modifier = Modifier.size(18.dp),
                  )
                  Text(
                    text = uiState.loginError.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextPrimary,
                  )
                }
              }
            }

            Spacer(modifier = Modifier.height(18.dp))

            Button(
              onClick = onSubmit,
              enabled = !uiState.isAuthenticating,
              modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("login_button"),
              shape = RoundedCornerShape(14.dp),
              colors = ButtonDefaults.buttonColors(
                containerColor = TransmitAmber,
                contentColor = CarbonBg,
                disabledContainerColor = CarbonHigh,
                disabledContentColor = TextSecondary,
              ),
            ) {
              if (uiState.isAuthenticating) {
                CircularProgressIndicator(
                  modifier = Modifier.size(20.dp),
                  strokeWidth = 2.5.dp,
                  color = CarbonBg,
                )
                Spacer(modifier = Modifier.size(10.dp))
                Text(
                  text = stringResource(R.string.login_connecting),
                  style = MaterialTheme.typography.labelLarge,
                )
              } else {
                Text(
                  text = stringResource(R.string.login_submit),
                  style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                )
              }
            }

            if (uiState.biometricLoginAvailable) {
              Spacer(modifier = Modifier.height(12.dp))
              OutlinedButton(
                onClick = onBiometricLoginClick,
                enabled = !uiState.isAuthenticating,
                modifier = Modifier
                  .fillMaxWidth()
                  .height(50.dp)
                  .testTag("biometric_login_button"),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, TransmitAmber.copy(alpha = 0.55f)),
                colors = ButtonDefaults.outlinedButtonColors(
                  contentColor = TransmitAmber,
                ),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Fingerprint,
                  contentDescription = null,
                  modifier = Modifier.size(22.dp),
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                  text = stringResource(R.string.biometric_login_button),
                  style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                )
              }
            }
          }
        }
      }
    }
  }
}
