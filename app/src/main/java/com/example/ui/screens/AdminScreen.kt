package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.ConnectionStatus
import com.example.ui.RadioUiState
import com.example.ui.components.ConnectionQualityBadge
import com.example.ui.components.ConnectionStatusPill
import com.example.ui.components.MemberStatusCardList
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
import com.example.ui.theme.ReceiveCyan
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.SignalGreenDim
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TransmitAmber
import com.example.ui.theme.WarningYellow

@Composable
fun AdminScreen(
  uiState: RadioUiState,
  onNewCodeChanged: (String) -> Unit,
  onSaveNewCode: () -> Unit,
  onNewAdminCodeChanged: (String) -> Unit,
  onSaveNewAdminCode: () -> Unit,
  onReconnect: () -> Unit,
  onLogout: () -> Unit,
  onSaveServerUrls: (primary: String, fallback: String) -> Unit = { _, _ -> },
) {
  BackHandler { onLogout() }
  var primaryServerDraft by remember(uiState.serverUrl) { mutableStateOf(uiState.serverUrl) }
  var fallbackServerDraft by remember(uiState.fallbackServerUrl) { mutableStateOf(uiState.fallbackServerUrl) }

  Box(modifier = Modifier.fillMaxSize()) {
    TacticalBackdrop(accentTint = ReceiveCyan.copy(alpha = 0.45f))

    Column(
      modifier = Modifier
        .fillMaxSize()
        .systemBarsPadding()
        .imePadding()
        .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        IconButton(
          onClick = onLogout,
          modifier = Modifier.testTag("admin_back_button"),
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
            contentDescription = stringResource(R.string.cd_admin_back),
            tint = TextPrimary,
          )
        }

        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          ConnectionQualityBadge(
            percent = uiState.connectionQualityPercent,
            pingMs = uiState.pingMs,
            status = uiState.connectionStatus,
          )
          ConnectionStatusPill(status = uiState.connectionStatus)
        }
      }

      Column(
        modifier = Modifier
          .weight(1f)
          .fillMaxWidth()
          .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
      ) {
        Column(
          modifier = Modifier.widthIn(max = 440.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Box(
            modifier = Modifier
              .size(72.dp)
              .clip(CircleShape)
              .background(CarbonElevated)
              .border(1.5.dp, ReceiveCyan.copy(alpha = 0.55f), CircleShape),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = Icons.Rounded.AdminPanelSettings,
              contentDescription = null,
              tint = ReceiveCyan,
              modifier = Modifier.size(36.dp),
            )
          }

          Spacer(modifier = Modifier.height(14.dp))

          Text(
            text = stringResource(R.string.admin_title),
            style = MaterialTheme.typography.headlineMedium,
            color = TextPrimary,
          )

          Spacer(modifier = Modifier.height(6.dp))

          Text(
            text = stringResource(R.string.admin_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
            textAlign = TextAlign.Center,
          )

          Spacer(modifier = Modifier.height(22.dp))

          // Prominent live online user counter card
          Surface(
            modifier = Modifier
              .fillMaxWidth()
              .testTag("admin_online_count_badge"),
            shape = RoundedCornerShape(18.dp),
            color = CarbonSurface.copy(alpha = 0.94f),
            border = BorderStroke(1.dp, SignalGreen.copy(alpha = 0.38f)),
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                Box(
                  modifier = Modifier
                    .size(40.dp)
                    .background(SignalGreenDim.copy(alpha = 0.7f), CircleShape),
                  contentAlignment = Alignment.Center,
                ) {
                  Icon(
                    imageVector = Icons.Rounded.People,
                    contentDescription = null,
                    tint = SignalGreen,
                    modifier = Modifier.size(22.dp),
                  )
                }
                Text(
                  text = stringResource(R.string.admin_online_label),
                  style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                  color = TextPrimary,
                )
              }

              CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                  text = uiState.onlineCount.toString(),
                  style = MaterialTheme.typography.headlineMedium.copy(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                  ),
                  color = SignalGreen,
                )
              }
            }
          }

          Spacer(modifier = Modifier.height(14.dp))

          MemberStatusCardList(
            members = uiState.members,
            selfClientId = uiState.selfClientId,
          )

          Spacer(modifier = Modifier.height(14.dp))

          // Fixed master code + force kick notice pill
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = CarbonElevated,
            border = BorderStroke(1.dp, BevelLine),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = null,
                tint = TransmitAmber,
                modifier = Modifier.size(18.dp),
              )
              Text(
                text = stringResource(R.string.admin_fixed_notice),
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
              )
            }
          }

          Spacer(modifier = Modifier.height(16.dp))

          // Edit normal user passcode card
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = CarbonSurface.copy(alpha = 0.95f),
            border = BorderStroke(1.dp, BevelLine),
          ) {
            Column(
              modifier = Modifier.padding(20.dp),
              verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
              CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                OutlinedTextField(
                  value = uiState.newCodeInput,
                  onValueChange = onNewCodeChanged,
                  modifier = Modifier
                    .fillMaxWidth()
                    .testTag("admin_new_code_input"),
                  singleLine = true,
                  enabled = !uiState.isSavingCode && uiState.connectionStatus == ConnectionStatus.CONNECTED,
                  label = {
                    Text(
                      text = stringResource(R.string.admin_new_code_label),
                      style = MaterialTheme.typography.labelMedium,
                    )
                  },
                  placeholder = {
                    Text(
                      text = stringResource(R.string.admin_new_code_placeholder),
                      style = MaterialTheme.typography.bodySmall,
                      color = TextMuted,
                      textAlign = TextAlign.Center,
                      modifier = Modifier.fillMaxWidth(),
                    )
                  },
                  textStyle = TextStyle(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    letterSpacing = 3.sp,
                    textAlign = TextAlign.Center,
                  ),
                  keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done,
                  ),
                  keyboardActions = KeyboardActions(
                    onDone = { onSaveNewCode() },
                  ),
                  shape = RoundedCornerShape(14.dp),
                  colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = TransmitAmber,
                    unfocusedBorderColor = BevelStrong,
                    focusedContainerColor = CarbonElevated,
                    unfocusedContainerColor = CarbonElevated,
                    focusedLabelColor = TransmitAmber,
                    unfocusedLabelColor = TextSecondary,
                    cursorColor = TransmitAmber,
                  ),
                )
              }

              AnimatedVisibility(
                visible = uiState.adminMessage != null,
                enter = fadeIn(),
                exit = fadeOut(),
              ) {
                val isErr = uiState.adminMessageIsError
                Surface(
                  modifier = Modifier
                    .fillMaxWidth()
                    .testTag("admin_status_message"),
                  shape = RoundedCornerShape(12.dp),
                  color = if (isErr) AlertRedDeep.copy(alpha = 0.8f) else SignalGreenDim.copy(alpha = 0.75f),
                  border = BorderStroke(
                    1.dp,
                    if (isErr) AlertRed.copy(alpha = 0.5f) else SignalGreen.copy(alpha = 0.55f),
                  ),
                ) {
                  Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    Icon(
                      imageVector = if (isErr) {
                        Icons.Rounded.ErrorOutline
                      } else {
                        Icons.Rounded.CheckCircleOutline
                      },
                      contentDescription = null,
                      tint = if (isErr) AlertRed else SignalGreen,
                      modifier = Modifier.size(18.dp),
                    )
                    Text(
                      text = uiState.adminMessage.orEmpty(),
                      style = MaterialTheme.typography.bodySmall,
                      color = TextPrimary,
                    )
                  }
                }
              }

              Button(
                onClick = onSaveNewCode,
                enabled = !uiState.isSavingCode && uiState.connectionStatus == ConnectionStatus.CONNECTED,
                modifier = Modifier
                  .fillMaxWidth()
                  .height(54.dp)
                  .testTag("admin_save_button"),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                  containerColor = TransmitAmber,
                  contentColor = CarbonBg,
                  disabledContainerColor = CarbonHigh,
                  disabledContentColor = TextMuted,
                ),
              ) {
                if (uiState.isSavingCode) {
                  CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.5.dp,
                    color = CarbonBg,
                  )
                  Spacer(modifier = Modifier.width(10.dp))
                  Text(
                    text = stringResource(R.string.admin_saving),
                    style = MaterialTheme.typography.labelLarge,
                  )
                } else {
                  Icon(
                    imageVector = Icons.Rounded.Save,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                  )
                  Spacer(modifier = Modifier.width(8.dp))
                  Text(
                    text = stringResource(R.string.admin_save),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                  )
                }
              }

              if (uiState.connectionStatus == ConnectionStatus.DISCONNECTED || uiState.isAutoReconnecting) {
                Column(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                  if (uiState.isAutoReconnecting && uiState.reconnectAttempt > 0) {
                    Text(
                      text = stringResource(R.string.status_reconnecting_attempt, uiState.reconnectAttempt),
                      style = MaterialTheme.typography.bodySmall,
                      color = WarningYellow,
                    )
                  }
                  TextButton(
                    onClick = onReconnect,
                    modifier = Modifier.testTag("admin_reconnect_button"),
                  ) {
                    Text(
                      text = stringResource(
                        if (uiState.isAutoReconnecting) R.string.ptt_reconnect_now else R.string.ptt_reconnect
                      ),
                      color = ReceiveCyan,
                      style = MaterialTheme.typography.labelLarge,
                    )
                  }
                }
              }
            }
          }

          Spacer(modifier = Modifier.height(16.dp))

          // Edit master/admin passcode card
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = CarbonSurface.copy(alpha = 0.95f),
            border = BorderStroke(1.dp, ReceiveCyan.copy(alpha = 0.35f)),
          ) {
            Column(
              modifier = Modifier.padding(20.dp),
              verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Lock,
                  contentDescription = null,
                  tint = ReceiveCyan,
                  modifier = Modifier.size(18.dp),
                )
                Text(
                  text = stringResource(R.string.admin_master_section_title),
                  style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                  color = TextPrimary,
                )
              }

              CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                OutlinedTextField(
                  value = uiState.newAdminCodeInput,
                  onValueChange = onNewAdminCodeChanged,
                  modifier = Modifier
                    .fillMaxWidth()
                    .testTag("admin_new_master_code_input"),
                  singleLine = true,
                  enabled = !uiState.isSavingAdminCode && uiState.connectionStatus == ConnectionStatus.CONNECTED,
                  label = {
                    Text(
                      text = stringResource(R.string.admin_new_master_code_label),
                      style = MaterialTheme.typography.labelMedium,
                    )
                  },
                  placeholder = {
                    Text(
                      text = stringResource(R.string.admin_new_code_placeholder),
                      style = MaterialTheme.typography.bodySmall,
                      color = TextMuted,
                      textAlign = TextAlign.Center,
                      modifier = Modifier.fillMaxWidth(),
                    )
                  },
                  textStyle = TextStyle(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    letterSpacing = 3.sp,
                    textAlign = TextAlign.Center,
                  ),
                  keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Done,
                  ),
                  keyboardActions = KeyboardActions(
                    onDone = { onSaveNewAdminCode() },
                  ),
                  shape = RoundedCornerShape(14.dp),
                  colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = ReceiveCyan,
                    unfocusedBorderColor = BevelStrong,
                    focusedContainerColor = CarbonElevated,
                    unfocusedContainerColor = CarbonElevated,
                    focusedLabelColor = ReceiveCyan,
                    unfocusedLabelColor = TextSecondary,
                    cursorColor = ReceiveCyan,
                  ),
                )
              }

              AnimatedVisibility(
                visible = uiState.adminCodeMessage != null,
                enter = fadeIn(),
                exit = fadeOut(),
              ) {
                val isErr = uiState.adminCodeMessageIsError
                Surface(
                  modifier = Modifier
                    .fillMaxWidth()
                    .testTag("admin_master_status_message"),
                  shape = RoundedCornerShape(12.dp),
                  color = if (isErr) AlertRedDeep.copy(alpha = 0.8f) else SignalGreenDim.copy(alpha = 0.75f),
                  border = BorderStroke(
                    1.dp,
                    if (isErr) AlertRed.copy(alpha = 0.5f) else SignalGreen.copy(alpha = 0.55f),
                  ),
                ) {
                  Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    Icon(
                      imageVector = if (isErr) {
                        Icons.Rounded.ErrorOutline
                      } else {
                        Icons.Rounded.CheckCircleOutline
                      },
                      contentDescription = null,
                      tint = if (isErr) AlertRed else SignalGreen,
                      modifier = Modifier.size(18.dp),
                    )
                    Text(
                      text = uiState.adminCodeMessage.orEmpty(),
                      style = MaterialTheme.typography.bodySmall,
                      color = TextPrimary,
                    )
                  }
                }
              }

              Button(
                onClick = onSaveNewAdminCode,
                enabled = !uiState.isSavingAdminCode && uiState.connectionStatus == ConnectionStatus.CONNECTED,
                modifier = Modifier
                  .fillMaxWidth()
                  .height(52.dp)
                  .testTag("admin_save_master_button"),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                  containerColor = ReceiveCyan,
                  contentColor = CarbonBg,
                  disabledContainerColor = CarbonHigh,
                  disabledContentColor = TextMuted,
                ),
              ) {
                if (uiState.isSavingAdminCode) {
                  CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.5.dp,
                    color = CarbonBg,
                  )
                  Spacer(modifier = Modifier.width(10.dp))
                  Text(
                    text = stringResource(R.string.admin_saving),
                    style = MaterialTheme.typography.labelLarge,
                  )
                } else {
                  Icon(
                    imageVector = Icons.Rounded.Save,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                  )
                  Spacer(modifier = Modifier.width(8.dp))
                  Text(
                    text = stringResource(R.string.admin_save_master),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                  )
                }
              }
            }
          }

          Spacer(modifier = Modifier.height(16.dp))

          // Discreet domestic/backup server URL configuration (Admin only)
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = CarbonSurface.copy(alpha = 0.95f),
            border = BorderStroke(1.dp, SignalGreen.copy(alpha = 0.3f)),
          ) {
            Column(
              modifier = Modifier.padding(20.dp),
              verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Dns,
                  contentDescription = null,
                  tint = SignalGreen,
                  modifier = Modifier.size(18.dp),
                )
                Text(
                  text = stringResource(R.string.admin_server_section_title),
                  style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                  color = TextPrimary,
                )
              }

              Text(
                text = stringResource(R.string.admin_server_desc),
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
              )

              CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                OutlinedTextField(
                  value = primaryServerDraft,
                  onValueChange = { primaryServerDraft = it },
                  modifier = Modifier
                    .fillMaxWidth()
                    .testTag("admin_primary_server_input"),
                  singleLine = true,
                  label = { Text(stringResource(R.string.admin_primary_server_label), style = MaterialTheme.typography.labelMedium) },
                  textStyle = TextStyle(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 13.sp,
                    color = TextPrimary,
                  ),
                  shape = RoundedCornerShape(14.dp),
                  colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = SignalGreen,
                    unfocusedBorderColor = BevelStrong,
                    focusedContainerColor = CarbonElevated,
                    unfocusedContainerColor = CarbonElevated,
                    focusedLabelColor = SignalGreen,
                    unfocusedLabelColor = TextSecondary,
                    cursorColor = SignalGreen,
                  ),
                )
              }

              CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                OutlinedTextField(
                  value = fallbackServerDraft,
                  onValueChange = { fallbackServerDraft = it },
                  modifier = Modifier
                    .fillMaxWidth()
                    .testTag("admin_fallback_server_input"),
                  singleLine = true,
                  label = { Text(stringResource(R.string.admin_fallback_server_label), style = MaterialTheme.typography.labelMedium) },
                  placeholder = {
                    Text(
                      text = stringResource(R.string.admin_fallback_server_placeholder),
                      style = MaterialTheme.typography.bodySmall,
                      color = TextMuted,
                    )
                  },
                  textStyle = TextStyle(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 13.sp,
                    color = TextPrimary,
                  ),
                  shape = RoundedCornerShape(14.dp),
                  colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = SignalGreen,
                    unfocusedBorderColor = BevelStrong,
                    focusedContainerColor = CarbonElevated,
                    unfocusedContainerColor = CarbonElevated,
                    focusedLabelColor = SignalGreen,
                    unfocusedLabelColor = TextSecondary,
                    cursorColor = SignalGreen,
                  ),
                )
              }

              AnimatedVisibility(
                visible = uiState.adminServerMessage != null,
                enter = fadeIn(),
                exit = fadeOut(),
              ) {
                val isErr = uiState.adminServerMessageIsError
                Surface(
                  modifier = Modifier.fillMaxWidth(),
                  shape = RoundedCornerShape(12.dp),
                  color = if (isErr) AlertRedDeep.copy(alpha = 0.8f) else SignalGreenDim.copy(alpha = 0.75f),
                  border = BorderStroke(
                    1.dp,
                    if (isErr) AlertRed.copy(alpha = 0.5f) else SignalGreen.copy(alpha = 0.55f),
                  ),
                ) {
                  Text(
                    text = uiState.adminServerMessage.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextPrimary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                  )
                }
              }

              Button(
                onClick = { onSaveServerUrls(primaryServerDraft, fallbackServerDraft) },
                modifier = Modifier
                  .fillMaxWidth()
                  .height(50.dp)
                  .testTag("admin_save_server_button"),
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                  containerColor = SignalGreen,
                  contentColor = CarbonBg,
                ),
              ) {
                Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                  text = stringResource(R.string.admin_server_save),
                  style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                )
              }
            }
          }

          Spacer(modifier = Modifier.height(14.dp))

          TextButton(
            onClick = onLogout,
            modifier = Modifier.testTag("admin_logout_button"),
          ) {
            Text(
              text = stringResource(R.string.admin_logout),
              color = TextSecondary,
              style = MaterialTheme.typography.labelLarge,
            )
          }
        }
      }
    }
  }
}
