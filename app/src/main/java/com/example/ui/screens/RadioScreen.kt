package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.People
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.ConnectionStatus
import com.example.ui.RadioUiState
import com.example.ui.components.ConnectionQualityBadge
import com.example.ui.components.ConnectionStatusPill
import com.example.ui.components.MemberStatusStrip
import com.example.ui.components.MembersBottomSheet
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
import com.example.ui.theme.ReceiveDeep
import com.example.ui.theme.SignalGreen
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TransmitAmber
import com.example.ui.theme.TransmitDeep
import com.example.ui.theme.TransmitGlow
import com.example.ui.theme.WarningYellow
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun RadioScreen(
  uiState: RadioUiState,
  hasMicPermission: Boolean,
  onRequestMicPermission: () -> Unit,
  onPttStart: () -> Unit,
  onPttStop: () -> Unit,
  onToggleMute: () -> Unit,
  onToggleAlarmMute: () -> Unit,
  onReconnect: () -> Unit,
  onLogout: () -> Unit,
) {
  BackHandler { onLogout() }

  val latestOnPttStop by rememberUpdatedState(onPttStop)
  DisposableEffect(Unit) {
    onDispose {
      latestOnPttStop()
    }
  }

  var showMembersSheet by remember { mutableStateOf(false) }

  val isConnected = uiState.connectionStatus == ConnectionStatus.CONNECTED
  val effectiveRxCount = maxOf(
    uiState.activeRxSpeakers,
    if (!uiState.isTransmitting) uiState.serverTalkingCount else 0,
  )
  val isReceiving = !uiState.isTransmitting && effectiveRxCount > 0 && isConnected

  val ambientColor by animateColorAsState(
    targetValue = when {
      uiState.isTransmitting -> TransmitAmber
      isReceiving -> ReceiveCyan
      isConnected -> SignalGreen.copy(alpha = 0.42f)
      else -> AlertRed.copy(alpha = 0.55f)
    },
    animationSpec = tween(220),
    label = "radioAmbientColor",
  )

  val activeLevel by animateFloatAsState(
    targetValue = when {
      uiState.isTransmitting -> uiState.txAudioLevel
      isReceiving -> maxOf(uiState.rxAudioLevel, 0.25f)
      else -> 0f
    },
    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
    label = "audioLevelSmooth",
  )

  val isReconnecting = !isConnected && uiState.connectionStatus == ConnectionStatus.CONNECTING
  val isChannelBusy = isReceiving ||
    (!uiState.isTransmitting && isConnected && uiState.activeSpeakerId != null && uiState.activeSpeakerId != uiState.selfClientId)
  val statusHeadline = when {
    isReconnecting && uiState.reconnectAttempt > 0 ->
      stringResource(R.string.status_reconnecting_attempt, uiState.reconnectAttempt)
    isReconnecting ->
      stringResource(R.string.status_connecting)
    !isConnected ->
      stringResource(R.string.ptt_offline)
    uiState.isTransmitting ->
      stringResource(R.string.ptt_transmitting)
    isChannelBusy && effectiveRxCount > 1 ->
      stringResource(R.string.ptt_receiving_multi, effectiveRxCount)
    isChannelBusy && !uiState.activeSpeakerLabel.isNullOrBlank() ->
      stringResource(R.string.ptt_receiving_who, uiState.activeSpeakerLabel)
    isChannelBusy ->
      stringResource(R.string.ptt_receiving)
    else ->
      stringResource(R.string.ptt_standby)
  }

  val modeTag = when {
    isReconnecting -> "RETRY"
    !isConnected -> "OFF"
    uiState.isTransmitting -> "TX"
    isChannelBusy -> "BUSY"
    else -> "LIVE"
  }

  val modeSubtext = when {
    isReconnecting -> stringResource(R.string.status_connecting)
    !isConnected -> stringResource(R.string.ptt_mode_off)
    uiState.isTransmitting -> stringResource(R.string.ptt_mode_tx)
    isChannelBusy -> stringResource(R.string.ptt_mode_rx)
    else -> stringResource(R.string.ptt_mode_idle)
  }

  val statusColor by animateColorAsState(
    targetValue = when {
      isReconnecting -> WarningYellow
      !isConnected -> AlertRed
      uiState.isTransmitting -> TransmitGlow
      isReceiving -> ReceiveCyan
      else -> SignalGreen
    },
    label = "headlineColor",
  )

  Box(modifier = Modifier.fillMaxSize()) {
    TacticalBackdrop(accentTint = ambientColor)

    Column(
      modifier = Modifier
        .fillMaxSize()
        .systemBarsPadding()
        .padding(horizontal = 20.dp, vertical = 12.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      // Top telemetry bar
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          ConnectionStatusPill(status = uiState.connectionStatus)

          AnimatedVisibility(visible = isConnected || uiState.members.isNotEmpty()) {
            Surface(
              modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("online_count_badge")
                .clickable { showMembersSheet = true },
              shape = RoundedCornerShape(50),
              color = CarbonElevated.copy(alpha = 0.94f),
              border = BorderStroke(1.dp, SignalGreen.copy(alpha = 0.35f)),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.People,
                  contentDescription = null,
                  tint = SignalGreen,
                  modifier = Modifier.size(16.dp),
                )
                Text(
                  text = stringResource(R.string.online_count_format, uiState.onlineCount),
                  style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                  color = TextPrimary,
                )
              }
            }
          }
        }

        IconButton(
          onClick = onLogout,
          modifier = Modifier.testTag("logout_button"),
        ) {
          Icon(
            imageVector = Icons.AutoMirrored.Rounded.Logout,
            contentDescription = stringResource(R.string.cd_disconnect_logout),
            tint = TextSecondary,
            modifier = Modifier.size(22.dp),
          )
        }
      }

      Spacer(modifier = Modifier.height(14.dp))

      // Live Channel Status & Spectrum Console Card
      Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = CarbonSurface.copy(alpha = 0.92f),
        border = BorderStroke(
          1.dp,
          when {
            uiState.isTransmitting -> TransmitAmber.copy(alpha = 0.65f)
            isReceiving -> ReceiveCyan.copy(alpha = 0.65f)
            else -> BevelLine
          },
        ),
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(
              modifier = Modifier.weight(1f),
              verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
              Text(
                text = statusHeadline,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = statusColor,
              )
              Text(
                text = modeSubtext,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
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

              Surface(
                shape = RoundedCornerShape(10.dp),
                color = statusColor.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, statusColor.copy(alpha = 0.55f)),
              ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                  Text(
                    text = if (uiState.isTransmitting) {
                      formatElapsed(uiState.txElapsedMs)
                    } else {
                      modeTag
                    },
                    style = MaterialTheme.typography.labelSmall.copy(
                      fontFamily = JetBrainsMonoFontFamily,
                      fontWeight = FontWeight.Bold,
                      fontSize = 12.sp,
                      letterSpacing = 1.2.sp,
                    ),
                    color = statusColor,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                  )
                }
              }
            }
          }

          LiveSpectrumBar(
            level = activeLevel,
            isActive = uiState.isTransmitting || isChannelBusy,
            barColor = statusColor,
          )

          Row(
            modifier = Modifier
              .fillMaxWidth()
              .testTag("encrypted_notice_badge"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Icon(
              imageVector = Icons.Rounded.Lock,
              contentDescription = null,
              tint = SignalGreen.copy(alpha = 0.85f),
              modifier = Modifier.size(13.dp),
            )
            Text(
              text = stringResource(R.string.ptt_encrypted_notice),
              style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
              color = SignalGreen.copy(alpha = 0.9f),
            )
          }
        }
      }

      if (uiState.members.isNotEmpty()) {
        Spacer(modifier = Modifier.height(10.dp))
        MemberStatusStrip(
          members = uiState.members,
          selfClientId = uiState.selfClientId,
          onClick = { showMembersSheet = true },
        )
      }

      // Main adaptive Push-to-Talk center stage
      BoxWithConstraints(
        modifier = Modifier
          .weight(1f)
          .fillMaxWidth(),
        contentAlignment = Alignment.Center,
      ) {
        val maxSide = minOf(maxWidth, maxHeight)
        val buttonSize = (maxSide * 0.65f).coerceIn(196.dp, 268.dp)
        val ringSize = buttonSize + 84.dp

        TacticalPttControl(
          buttonSize = buttonSize,
          ringSize = ringSize,
          isConnected = isConnected,
          isTransmitting = uiState.isTransmitting,
          isReceiving = isChannelBusy,
          audioLevel = activeLevel,
          hasMicPermission = hasMicPermission,
          onRequestMicPermission = onRequestMicPermission,
          onPttStart = onPttStart,
          onPttStop = onPttStop,
        )
      }

      // Action banners (reconnect / permission / error)
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(bottom = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        AnimatedVisibility(
          visible = uiState.connectionStatus == ConnectionStatus.DISCONNECTED || uiState.isAutoReconnecting,
          enter = fadeIn(),
          exit = fadeOut(),
        ) {
          Button(
            onClick = onReconnect,
            modifier = Modifier
              .height(48.dp)
              .testTag("reconnect_button"),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
              containerColor = if (uiState.isAutoReconnecting) CarbonElevated else AlertRedDeep,
              contentColor = if (uiState.isAutoReconnecting) WarningYellow else TextPrimary,
            ),
            border = BorderStroke(
              1.dp,
              if (uiState.isAutoReconnecting) WarningYellow.copy(alpha = 0.55f) else AlertRed.copy(alpha = 0.6f),
            ),
          ) {
            Icon(
              imageVector = Icons.Rounded.Refresh,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
              text = stringResource(
                if (uiState.isAutoReconnecting) R.string.ptt_reconnect_now else R.string.ptt_reconnect
              ),
              style = MaterialTheme.typography.labelLarge,
            )
          }
        }

        AnimatedVisibility(
          visible = uiState.micPermissionMissing || (!hasMicPermission && isConnected),
          enter = fadeIn(),
          exit = fadeOut(),
        ) {
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(14.dp),
            color = CarbonElevated,
            border = BorderStroke(1.dp, TransmitAmber.copy(alpha = 0.55f)),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                Icon(
                  imageVector = Icons.Rounded.MicOff,
                  contentDescription = null,
                  tint = TransmitAmber,
                  modifier = Modifier.size(18.dp),
                )
                Text(
                  text = stringResource(R.string.ptt_mic_permission_required),
                  style = MaterialTheme.typography.bodySmall,
                  color = TextPrimary,
                )
              }
              TextButton(
                onClick = onRequestMicPermission,
                modifier = Modifier.testTag("grant_mic_button"),
              ) {
                Text(
                  text = stringResource(R.string.ptt_mic_permission_grant),
                  style = MaterialTheme.typography.labelLarge,
                  color = TransmitAmber,
                )
              }
            }
          }
        }

        AnimatedVisibility(
          visible = uiState.channelBusyBanner != null,
          enter = fadeIn(),
          exit = fadeOut(),
        ) {
          Surface(
            modifier = Modifier
              .fillMaxWidth()
              .testTag("channel_busy_banner"),
            shape = RoundedCornerShape(12.dp),
            color = WarningYellow.copy(alpha = 0.16f),
            border = BorderStroke(1.dp, WarningYellow.copy(alpha = 0.65f)),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = null,
                tint = WarningYellow,
                modifier = Modifier.size(18.dp),
              )
              Text(
                text = uiState.channelBusyBanner.orEmpty(),
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                color = TextPrimary,
              )
            }
          }
        }

        AnimatedVisibility(
          visible = uiState.radioErrorBanner != null,
          enter = fadeIn(),
          exit = fadeOut(),
        ) {
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            color = AlertRedDeep.copy(alpha = 0.78f),
            border = BorderStroke(1.dp, AlertRed.copy(alpha = 0.45f)),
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
                text = uiState.radioErrorBanner.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = TextPrimary,
              )
            }
          }
        }
      }

      // Bottom minimal hardware control bar (Speaker Mute + Alarm Mute + Codec readout)
      Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = CarbonSurface.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, BevelLine),
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Surface(
              onClick = onToggleAlarmMute,
              modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag("alarm_mute_toggle_button"),
              shape = RoundedCornerShape(12.dp),
              color = if (uiState.isAlarmMuted) AlertRedDeep else CarbonHigh,
              border = BorderStroke(
                1.dp,
                if (uiState.isAlarmMuted) AlertRed.copy(alpha = 0.55f) else BevelLine,
              ),
            ) {
              Row(
                modifier = Modifier
                  .padding(horizontal = 12.dp, vertical = 10.dp)
                  .semantics {
                    contentDescription = if (uiState.isAlarmMuted) "آلارم ساکت" else "آلارم فعال"
                  },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
              ) {
                Icon(
                  imageVector = if (uiState.isAlarmMuted) {
                    Icons.Rounded.NotificationsOff
                  } else {
                    Icons.Rounded.NotificationsActive
                  },
                  contentDescription = stringResource(R.string.cd_toggle_alarm),
                  tint = if (uiState.isAlarmMuted) AlertRed else TransmitAmber,
                  modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                  text = stringResource(
                    if (uiState.isAlarmMuted) R.string.ptt_alarm_muted else R.string.ptt_alarm_on
                  ),
                  style = MaterialTheme.typography.labelMedium,
                  color = if (uiState.isAlarmMuted) AlertRed else TextPrimary,
                )
              }
            }

            Surface(
              onClick = onToggleMute,
              modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .testTag("mute_toggle_button"),
              shape = RoundedCornerShape(12.dp),
              color = if (uiState.isSpeakerMuted) AlertRedDeep else CarbonHigh,
              border = BorderStroke(
                1.dp,
                if (uiState.isSpeakerMuted) AlertRed.copy(alpha = 0.55f) else BevelLine,
              ),
            ) {
              Row(
                modifier = Modifier
                  .padding(horizontal = 12.dp, vertical = 10.dp)
                  .semantics {
                    contentDescription = if (uiState.isSpeakerMuted) "بی‌صدا" else "بلندگو"
                  },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
              ) {
                Icon(
                  imageVector = if (uiState.isSpeakerMuted) {
                    Icons.AutoMirrored.Rounded.VolumeOff
                  } else {
                    Icons.AutoMirrored.Rounded.VolumeUp
                  },
                  contentDescription = stringResource(R.string.cd_toggle_mute),
                  tint = if (uiState.isSpeakerMuted) AlertRed else SignalGreen,
                  modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                  text = stringResource(
                    if (uiState.isSpeakerMuted) R.string.ptt_speaker_muted else R.string.ptt_speaker_on
                  ),
                  style = MaterialTheme.typography.labelMedium,
                  color = if (uiState.isSpeakerMuted) AlertRed else TextPrimary,
                )
              }
            }
          }

          CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(
              text = stringResource(R.string.ptt_codec_info),
              style = MaterialTheme.typography.labelSmall.copy(
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 10.sp,
                letterSpacing = 0.8.sp,
              ),
              color = TextMuted,
              textAlign = TextAlign.Center,
              modifier = Modifier.fillMaxWidth(),
            )
          }
        }
      }
    }

    if (showMembersSheet) {
      MembersBottomSheet(
        members = uiState.members,
        selfClientId = uiState.selfClientId,
        onlineCount = uiState.onlineCount,
        onDismiss = { showMembersSheet = false },
      )
    }
  }
}

@Composable
private fun LiveSpectrumBar(
  level: Float,
  isActive: Boolean,
  barColor: Color,
) {
  val inf = rememberInfiniteTransition(label = "spectrumWave")
  val phase by inf.animateFloat(
    initialValue = 0f,
    targetValue = (2.0 * PI).toFloat(),
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 900),
      repeatMode = RepeatMode.Restart,
    ),
    label = "spectrumPhase",
  )

  Canvas(
    modifier = Modifier
      .fillMaxWidth()
      .height(26.dp),
  ) {
    val barCount = 28
    val gap = 4.dp.toPx()
    val totalGap = gap * (barCount - 1)
    val barWidth = ((size.width - totalGap) / barCount).coerceAtLeast(2.dp.toPx())
    val mid = (barCount - 1) / 2f

    for (i in 0 until barCount) {
      val distNorm = abs(i - mid) / mid // 0 at center, 1 at edges
      val weight = 1f - distNorm * 0.65f
      val wave = (0.5f + 0.5f * sin(phase + i * 0.65f))
      val fraction = if (isActive) {
        (0.18f + level * 0.82f * weight * (0.45f + 0.55f * wave)).coerceIn(0.14f, 1f)
      } else {
        0.12f
      }
      val h = size.height * fraction
      val x = i * (barWidth + gap)
      val y = (size.height - h) / 2f
      drawRoundRect(
        color = if (isActive) barColor.copy(alpha = 0.55f + 0.45f * fraction) else BevelLine,
        topLeft = Offset(x, y),
        size = Size(barWidth, h),
        cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
      )
    }
  }
}

@Composable
private fun TacticalPttControl(
  buttonSize: Dp,
  ringSize: Dp,
  isConnected: Boolean,
  isTransmitting: Boolean,
  isReceiving: Boolean,
  audioLevel: Float,
  hasMicPermission: Boolean,
  onRequestMicPermission: () -> Unit,
  onPttStart: () -> Unit,
  onPttStop: () -> Unit,
) {
  val haptics = LocalHapticFeedback.current
  val latestConnected by rememberUpdatedState(isConnected)
  val latestHasMic by rememberUpdatedState(hasMicPermission)
  val latestRequestMic by rememberUpdatedState(onRequestMicPermission)
  val latestStart by rememberUpdatedState(onPttStart)
  val latestStop by rememberUpdatedState(onPttStop)

  val inf = rememberInfiniteTransition(label = "sonarPulse")
  val sonarProgress by inf.animateFloat(
    initialValue = 0f,
    targetValue = 1f,
    animationSpec = infiniteRepeatable(
      animation = tween(durationMillis = 1200),
      repeatMode = RepeatMode.Restart,
    ),
    label = "sonarProgress",
  )

  val pressScale by animateFloatAsState(
    targetValue = if (isTransmitting) 0.94f else 1f,
    animationSpec = spring(
      dampingRatio = Spring.DampingRatioMediumBouncy,
      stiffness = Spring.StiffnessMedium,
    ),
    label = "pttScale",
  )

  val ringAccent by animateColorAsState(
    targetValue = when {
      isTransmitting -> TransmitAmber
      isReceiving -> ReceiveCyan
      isConnected -> BevelStrong
      else -> AlertRed.copy(alpha = 0.45f)
    },
    label = "pttRingColor",
  )

  val cdPtt = stringResource(R.string.cd_ptt_button)

  Box(
    modifier = Modifier.size(ringSize),
    contentAlignment = Alignment.Center,
  ) {
    Canvas(modifier = Modifier.fillMaxSize()) {
      val center = Offset(size.width / 2f, size.height / 2f)
      val maxRadius = size.minDimension / 2f
      val baseRingRadius = (maxRadius - 26.dp.toPx()).coerceAtLeast(1f)

      // Outer expanding sonar rings when live TX or RX
      if (isTransmitting || isReceiving) {
        val rippleColor = if (isTransmitting) TransmitAmber else ReceiveCyan
        val r1 = baseRingRadius + sonarProgress * 26.dp.toPx()
        val a1 = (1f - sonarProgress) * (0.45f + 0.35f * audioLevel)
        drawCircle(
          color = rippleColor.copy(alpha = a1.coerceIn(0f, 0.85f)),
          radius = r1,
          center = center,
          style = Stroke(width = 2.5.dp.toPx()),
        )

        val p2 = (sonarProgress + 0.5f) % 1f
        val r2 = baseRingRadius + p2 * 26.dp.toPx()
        val a2 = (1f - p2) * (0.35f + 0.25f * audioLevel)
        drawCircle(
          color = rippleColor.copy(alpha = a2.coerceIn(0f, 0.7f)),
          radius = r2,
          center = center,
          style = Stroke(width = 1.8.dp.toPx()),
        )
      }

      // Machined outer bezel ring
      drawCircle(
        brush = Brush.linearGradient(
          colors = listOf(BevelStrong, CarbonSurface, BevelLine),
        ),
        radius = baseRingRadius + 4.dp.toPx(),
        center = center,
        style = Stroke(width = 1.5.dp.toPx()),
      )

      // 60 radial dial ticks
      val tickCount = 60
      val innerTick = baseRingRadius - 7.dp.toPx()
      val outerTickMajor = baseRingRadius + 2.dp.toPx()
      val outerTickMinor = baseRingRadius - 2.dp.toPx()
      for (i in 0 until tickCount) {
        val angle = (i * 2.0 * PI / tickCount) - (PI / 2.0)
        val isMajor = i % 5 == 0
        val outer = if (isMajor) outerTickMajor else outerTickMinor
        val start = Offset(
          x = center.x + (cos(angle) * innerTick).toFloat(),
          y = center.y + (sin(angle) * innerTick).toFloat(),
        )
        val end = Offset(
          x = center.x + (cos(angle) * outer).toFloat(),
          y = center.y + (sin(angle) * outer).toFloat(),
        )

        val isLit = (isTransmitting || isReceiving) &&
          (i.toFloat() / tickCount <= (0.25f + audioLevel * 0.75f))
        val tickColor = when {
          isLit && isTransmitting -> TransmitGlow
          isLit && isReceiving -> ReceiveCyan
          isMajor -> ringAccent
          else -> BevelLine
        }

        drawLine(
          color = tickColor,
          start = start,
          end = end,
          strokeWidth = if (isMajor) 2.5.dp.toPx() else 1.2.dp.toPx(),
          cap = StrokeCap.Round,
        )
      }
    }

    val capBrush = when {
      isTransmitting -> Brush.radialGradient(
        colors = listOf(TransmitGlow, TransmitAmber, TransmitDeep),
      )
      isReceiving -> Brush.radialGradient(
        colors = listOf(ReceiveDeep.copy(alpha = 0.95f), CarbonElevated, CarbonSurface),
      )
      isConnected -> Brush.radialGradient(
        colors = listOf(Color(0xFF28313C), CarbonElevated, CarbonSurface),
      )
      else -> Brush.radialGradient(
        colors = listOf(CarbonElevated.copy(alpha = 0.78f), CarbonSurface),
      )
    }

    val capBorderColor = when {
      isTransmitting -> TransmitGlow
      isReceiving -> ReceiveCyan
      isConnected -> BevelStrong
      else -> AlertRed.copy(alpha = 0.5f)
    }

    Box(
      modifier = Modifier
        .size(buttonSize)
        .scale(pressScale)
        .clip(CircleShape)
        .background(capBrush)
        .border(
          width = if (isTransmitting || isReceiving) 4.dp else 2.5.dp,
          color = capBorderColor,
          shape = CircleShape,
        )
        .testTag("ptt_button")
        .semantics { contentDescription = cdPtt }
        .pointerInput(Unit) {
          awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            if (!latestConnected) {
              haptics.performHapticFeedback(HapticFeedbackType.LongPress)
              latestStart()
              waitForUpOrCancellation()
              return@awaitEachGesture
            }
            if (!latestHasMic) {
              latestRequestMic()
              waitForUpOrCancellation()
              return@awaitEachGesture
            }

            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            latestStart()
            waitForUpOrCancellation()
            latestStop()
          }
        },
      contentAlignment = Alignment.Center,
    ) {
      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier.padding(20.dp),
      ) {
        Icon(
          imageVector = when {
            !isConnected -> Icons.Rounded.WifiOff
            isTransmitting -> Icons.Rounded.Mic
            isReceiving -> Icons.Rounded.GraphicEq
            else -> Icons.Rounded.Mic
          },
          contentDescription = null,
          tint = when {
            isTransmitting -> CarbonBg
            isReceiving -> ReceiveCyan
            !isConnected -> AlertRed
            else -> TextPrimary
          },
          modifier = Modifier.size(62.dp),
        )

        Spacer(modifier = Modifier.height(10.dp))

        Text(
          text = when {
            !isConnected -> stringResource(R.string.status_disconnected)
            isTransmitting -> stringResource(R.string.ptt_transmitting)
            isReceiving -> stringResource(R.string.ptt_channel_busy_button)
            else -> stringResource(R.string.ptt_hold_to_talk)
          },
          style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
          color = when {
            isTransmitting -> CarbonBg
            isReceiving -> ReceiveCyan
            !isConnected -> TextSecondary
            else -> TextPrimary
          },
          textAlign = TextAlign.Center,
        )

        if (isConnected && !isTransmitting) {
          Spacer(modifier = Modifier.height(4.dp))
          CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(
              text = if (isReceiving) "BUSY" else "PTT",
              style = MaterialTheme.typography.labelSmall.copy(
                letterSpacing = 2.4.sp,
                fontWeight = FontWeight.Bold,
              ),
              color = if (isReceiving) ReceiveCyan.copy(alpha = 0.85f) else TextMuted,
              modifier = Modifier.alpha(0.9f),
            )
          }
        }
      }
    }
  }
}

private fun formatElapsed(ms: Long): String {
  val totalSeconds = ms / 1000L
  val minutes = totalSeconds / 60L
  val seconds = totalSeconds % 60L
  val tenths = (ms % 1000L) / 100L
  return String.format(Locale.US, "%02d:%02d.%d", minutes, seconds, tenths)
}
